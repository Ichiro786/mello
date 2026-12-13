package app.tubio.expressive

import android.app.Activity
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.FrameMetrics
import android.view.Surface
import android.view.Window
import com.google.android.exoplayer2.ExoPlaybackException
import com.google.android.exoplayer2.Format
import com.google.android.exoplayer2.Player
import com.google.android.exoplayer2.analytics.AnalyticsListener
import com.google.android.exoplayer2.analytics.AnalyticsListener.EventTime

/**
 * On-device measurement for the TV checklist. Everything here is counters and durations:
 * no titles, video IDs, account names, URLs or codes are recorded or logged.
 * Read with: adb logcat -s MelloPerf
 */
object MelloPerf {
    const val TAG = "MelloPerf"
    private const val KEEP = 8

    private val lock = Any()
    private val ui = ArrayDeque<String>()
    private val playback = ArrayDeque<String>()
    private var coldStartLogged = false

    private fun remember(list: ArrayDeque<String>, line: String) {
        synchronized(lock) {
            list.addLast(line)
            while (list.size > KEEP) list.removeFirst()
        }
        Log.i(TAG, line)
    }

    /** Last few summaries, newest last, for Settings > About. */
    fun report(): List<String> = synchronized(lock) { (ui + playback).toList() }

    /** Called once when the first Compose Home frame has been drawn. */
    @JvmStatic fun firstFrame() {
        if (coldStartLogged || Build.VERSION.SDK_INT < 24) return
        coldStartLogged = true
        val ms = SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime()
        remember(ui, "cold start → first frame ${ms} ms")
    }

    // ---------------- UI frames ----------------

    private val frameThread by lazy { HandlerThread("MelloPerfFrames").also { it.start() } }

    /** Attach to a window for its visible lifetime; call [FrameMonitor.stop] in onPause. */
    @JvmStatic fun frameMonitor(activity: Activity, label: String): FrameMonitor? {
        if (Build.VERSION.SDK_INT < 24) return null
        return FrameMonitor(activity.window, label, refreshMs(activity)).also { it.start() }
    }

    private fun refreshMs(activity: Activity): Double {
        val hz = runCatching {
            @Suppress("DEPRECATION") activity.windowManager.defaultDisplay.refreshRate
        }.getOrDefault(60f).takeIf { it in 20f..240f } ?: 60f
        return 1000.0 / hz
    }

    class FrameMonitor internal constructor(
        private val window: Window, private val label: String, refreshMs: Double,
    ) {
        private val stats = FrameStats(refreshMs)
        private val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            if (Build.VERSION.SDK_INT >= 24 && metrics.getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 0L) {
                stats.add(metrics.getMetric(FrameMetrics.TOTAL_DURATION) / 1_000_000.0)
            }
        }

        internal fun start() {
            if (Build.VERSION.SDK_INT >= 24) runCatching {
                window.addOnFrameMetricsAvailableListener(listener, Handler(frameThread.looper))
            }
        }

        fun stop() {
            if (Build.VERSION.SDK_INT >= 24) runCatching { window.removeOnFrameMetricsAvailableListener(listener) }
            stats.summary()?.let { remember(ui, "$label $it") }
        }
    }

    // ---------------- Playback ----------------

    @JvmStatic fun playbackListener(): AnalyticsListener = PlaybackListener()

    private class PlaybackListener : AnalyticsListener {
        private val session = PlaybackSession()
        private var lastState = Player.STATE_IDLE

        private fun flush() {
            session.summary()?.let { remember(playback, it) }
        }

        override fun onTimelineChanged(eventTime: EventTime, reason: Int) {
            if (reason == Player.TIMELINE_CHANGE_REASON_RESET) {
                flush()
                session.start(eventTime.realtimeMs)
            }
        }

        override fun onPlayerStateChanged(eventTime: EventTime, playWhenReady: Boolean, playbackState: Int) {
            val now = eventTime.realtimeMs
            if (playbackState == Player.STATE_BUFFERING && (lastState == Player.STATE_IDLE || lastState == Player.STATE_ENDED)) {
                flush()
                session.start(now)
            }
            when (playbackState) {
                Player.STATE_BUFFERING -> session.buffering(now)
                Player.STATE_READY -> session.ready(now)
                Player.STATE_ENDED, Player.STATE_IDLE -> flush()
            }
            lastState = playbackState
        }

        override fun onRenderedFirstFrame(eventTime: EventTime, surface: Surface?) = session.firstFrame(eventTime.realtimeMs)
        override fun onSeekStarted(eventTime: EventTime) = session.seekStarted(eventTime.realtimeMs)
        // A seek inside the buffer never leaves READY, so close it when the player reports it.
        override fun onSeekProcessed(eventTime: EventTime) {
            if (lastState == Player.STATE_READY) session.ready(eventTime.realtimeMs)
        }
        override fun onDroppedVideoFrames(eventTime: EventTime, droppedFrames: Int, elapsedMs: Long) = session.dropped(droppedFrames)
        override fun onDecoderInitialized(eventTime: EventTime, trackType: Int, decoderName: String, initializationDurationMs: Long) {
            if (trackType == com.google.android.exoplayer2.C.TRACK_TYPE_VIDEO) session.decoder(decoderName, initializationDurationMs)
        }
        override fun onDecoderInputFormatChanged(eventTime: EventTime, trackType: Int, format: Format) {
            if (trackType == com.google.android.exoplayer2.C.TRACK_TYPE_VIDEO) session.format(format.height, format.frameRate)
        }
        override fun onPlayerError(eventTime: EventTime, error: ExoPlaybackException) {
            session.error(error.type)
            flush()
        }
    }
}

/** Frame-time accumulator. Pure, unit tested. Not thread-safe: fed from one frame thread. */
class FrameStats(private val refreshMs: Double) {
    private val times = ArrayList<Double>(512)

    @Synchronized fun add(ms: Double) {
        if (times.size < 20_000 && ms >= 0) times.add(ms)
    }

    /** Frames over 1.5 vsync count as janky (missed at least one refresh). */
    @Synchronized fun summary(): String? {
        if (times.size < 10) return null
        val sorted = times.sorted()
        fun p(q: Double) = sorted[((sorted.size - 1) * q).toInt()]
        val janky = sorted.count { it > refreshMs * 1.5 }
        val pct = janky * 100.0 / sorted.size
        return "frames=%d janky=%d (%.1f%%) p50=%.1fms p90=%.1fms p99=%.1fms".format(
            sorted.size, janky, pct, p(.5), p(.9), p(.99))
    }
}

/** One playback attempt, from prepare to the next prepare, end or error. Pure, unit tested. */
class PlaybackSession {
    private var start = -1L
    private var firstFrame = -1L
    private var seekAt = -1L
    private val seeks = ArrayList<Long>()
    private var bufferingAt = -1L
    private var rebuffers = 0
    private var rebufferMs = 0L
    private var dropped = 0
    private var decoder: String? = null
    private var decoderInitMs = -1L
    private var height = 0
    private var fps = -1f
    private var error = -1

    fun start(now: Long) {
        start = now; firstFrame = -1; seekAt = -1; seeks.clear(); bufferingAt = -1
        rebuffers = 0; rebufferMs = 0; dropped = 0; decoder = null; decoderInitMs = -1
        height = 0; fps = -1f; error = -1
    }

    fun firstFrame(now: Long) { if (start >= 0 && firstFrame < 0) firstFrame = now }
    fun seekStarted(now: Long) { seekAt = now }
    fun dropped(count: Int) { dropped += count }
    fun decoder(name: String, initMs: Long) { decoder = name; decoderInitMs = initMs }
    fun format(height: Int, fps: Float) { this.height = height; this.fps = fps }
    fun error(type: Int) { error = type }

    /** Buffering after the first frame and outside a seek is a rebuffer (a stall the viewer sees). */
    fun buffering(now: Long) {
        if (firstFrame >= 0 && seekAt < 0 && bufferingAt < 0) bufferingAt = now
    }

    fun ready(now: Long) {
        if (seekAt >= 0) {
            seeks.add(now - seekAt)
            seekAt = -1
        }
        if (bufferingAt >= 0) {
            rebuffers++
            rebufferMs += now - bufferingAt
            bufferingAt = -1
        }
    }

    fun summary(): String? {
        if (start < 0) return null
        val ttff = if (firstFrame >= 0) "${firstFrame - start} ms" else "none"
        val seek = if (seeks.isEmpty()) "-" else "${seeks.size}× median ${seeks.sorted()[seeks.size / 2]} ms"
        val codec = decoder?.let { "$it (init ${decoderInitMs} ms)" } ?: "-"
        val video = if (height > 0) "${height}p" + (if (fps > 0) "@${fps.toInt()}" else "") else "-"
        val err = if (error >= 0) " error=type$error" else ""
        start = -1
        return "playback ttff=$ttff rebuffers=$rebuffers (${rebufferMs} ms) dropped=$dropped seeks=$seek video=$video decoder=$codec$err"
    }
}
