package app.tubio.expressive

import android.app.Activity
import android.content.Context
import android.os.Debug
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
import com.google.android.exoplayer2.SimpleExoPlayer
import com.liskovsoft.smartyoutubetv2.common.misc.MelloSourceMix
import com.liskovsoft.smartyoutubetv2.tv.BuildConfig
import java.lang.ref.WeakReference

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
    @Volatile private var coldStart: String? = null

    private fun remember(list: ArrayDeque<String>, line: String) {
        synchronized(lock) {
            list.addLast(line)
            while (list.size > KEEP) list.removeFirst()
        }
        // Log.println: release builds strip Log.i/d/v (proguard-rules.pro). These lines are counters only.
        Log.println(Log.INFO, TAG, line)
    }

    private val running = mutableListOf<FrameMonitor>()
    private val events = sortedMapOf<String, Int>()

    /** Which layer or route handled an action. Fixed labels and exception class names only. */
    @JvmStatic fun count(name: String) {
        synchronized(lock) { events[name] = (events[name] ?: 0) + 1 }
        Log.println(Log.INFO, TAG, "event $name")
    }

    /** Device facts, then the last few summaries (newest last), then windows still being measured. */
    fun report(): List<String> {
        val live = synchronized(lock) { running.toList() }.mapNotNull { it.live() }
        return synchronized(lock) {
            val counted = events.entries.takeIf { it.isNotEmpty() }
                ?.joinToString(" ", "events ") { "${it.key}=${it.value}" }
            listOfNotNull(MelloDevice.describe(), coldStart, counted) + ui + playback
        } + live
    }

    /** Called once when the first Compose Home frame has been drawn. */
    @JvmStatic fun firstFrame() {
        if (coldStart != null || Build.VERSION.SDK_INT < 24) return
        val ms = SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime()
        val line = "cold start → first frame ${ms} ms"
        coldStart = line
        Log.println(Log.INFO, TAG, line)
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

        internal fun live(): String? = stats.summary()?.let { "$label (running) $it" }

        internal fun start() {
            synchronized(lock) { running.add(this) }
            if (Build.VERSION.SDK_INT >= 24) runCatching {
                window.addOnFrameMetricsAvailableListener(listener, Handler(frameThread.looper))
            }
        }

        fun stop() {
            if (Build.VERSION.SDK_INT >= 24) runCatching { window.removeOnFrameMetricsAvailableListener(listener) }
            // Drain pending samples and compute percentiles away from navigation and player startup.
            synchronized(lock) { running.remove(this) }
            Handler(frameThread.looper).post {
                stats.summary()?.let { remember(ui, "$label $it pss=${Debug.getPss() / 1024}MB") }
                if (label == "browse") MelloDevice.observeFrames(stats.frames, stats.janky)
            }
        }
    }

    // ---------------- Playback ----------------

    @JvmStatic fun playbackListener(): AnalyticsListener = PlaybackListener(null)

    /** Diagnostics builds also keep each session, in the engine-neutral form shared with Media3. */
    @JvmStatic fun playbackListener(context: Context?): AnalyticsListener = PlaybackListener(context?.applicationContext)

    /** The bench names the next legacy session after its reference entry; user playback is "user". */
    @Volatile internal var nextFrame: (() -> Unit)? = null
    @Volatile @JvmStatic var nextLabel: String? = null

    /** The legacy player, for the bench's scripted seeks. Weak: the player owns its lifetime. */
    @Volatile private var legacyPlayer: WeakReference<SimpleExoPlayer>? = null
    @JvmStatic fun attachLegacyPlayer(player: SimpleExoPlayer?) { legacyPlayer = player?.let { WeakReference(it) } }
    @JvmStatic fun legacyPlayer(): SimpleExoPlayer? = legacyPlayer?.get()

    /** The legacy session in progress (diagnostics builds), read by the bench. */
    @Volatile @JvmStatic var currentShared: app.mello.player.metrics.PlaybackSession? = null
        private set

    private class PlaybackListener(private val context: Context?) : AnalyticsListener {
        private val session = PlaybackSession()
        private var frameCallback: WeakReference<() -> Unit>? = null
        private var shared: app.mello.player.metrics.PlaybackSession? = null
        private var lastState = Player.STATE_IDLE

        private fun startShared(now: Long) {
            if (context == null || !BuildConfig.MELLO_DIAGNOSTICS) return
            shared = app.mello.player.metrics.PlaybackSession("legacy", nextLabel ?: "user", now).also {
                it.sourceKind = MelloSourceMix.lastKind()
                currentShared = it
            }
            frameCallback = nextFrame?.let { WeakReference(it) }
            nextLabel = null
        }

        private fun flush() {
            session.summary()?.let { remember(playback, it) }
            val s = shared ?: return
            shared = null
            if (currentShared === s) currentShared = null
            s.close(SystemClock.elapsedRealtime())
            val application = context ?: return
            app.mello.diagnostics.DiagnosticsStore.enqueue(application, s)
        }

        override fun onTimelineChanged(eventTime: EventTime, reason: Int) {
            if (reason == Player.TIMELINE_CHANGE_REASON_RESET) {
                flush()
                session.start(eventTime.realtimeMs)
                startShared(eventTime.realtimeMs)
            }
        }

        override fun onPlayerStateChanged(eventTime: EventTime, playWhenReady: Boolean, playbackState: Int) {
            val now = eventTime.realtimeMs
            if (shared == null && playbackState == Player.STATE_BUFFERING && (lastState == Player.STATE_IDLE || lastState == Player.STATE_ENDED)) {
                flush()
                session.start(now)
                startShared(now)
            }
            when (playbackState) {
                Player.STATE_BUFFERING -> { session.buffering(now); shared?.onBuffering(now) }
                Player.STATE_READY -> { session.ready(now); shared?.onReady(now) }
                Player.STATE_ENDED, Player.STATE_IDLE -> flush()
            }
            lastState = playbackState
        }

        override fun onRenderedFirstFrame(eventTime: EventTime, surface: Surface?) {
            session.firstFrame(eventTime.realtimeMs)
            shared?.onFirstFrame(eventTime.realtimeMs)
            val callback = frameCallback?.get()
            frameCallback = null
            if (callback != null && callback === nextFrame && shared != null) {
                nextFrame = null
                callback()
            }
        }
        override fun onSeekStarted(eventTime: EventTime) {
            session.seekStarted(eventTime.realtimeMs)
            shared?.onSeek(eventTime.realtimeMs)
        }
        // A seek inside the buffer never leaves READY, so close it when the player reports it.
        override fun onSeekProcessed(eventTime: EventTime) {
            if (lastState == Player.STATE_READY) {
                session.ready(eventTime.realtimeMs)
                shared?.onReady(eventTime.realtimeMs)
            }
        }
        override fun onDroppedVideoFrames(eventTime: EventTime, droppedFrames: Int, elapsedMs: Long) {
            session.dropped(droppedFrames)
            shared?.onDroppedFrames(droppedFrames)
        }
        override fun onDecoderInitialized(eventTime: EventTime, trackType: Int, decoderName: String, initializationDurationMs: Long) {
            if (trackType == com.google.android.exoplayer2.C.TRACK_TYPE_VIDEO) {
                session.decoder(decoderName, initializationDurationMs)
                shared?.videoDecoder = decoderName
            } else if (trackType == com.google.android.exoplayer2.C.TRACK_TYPE_AUDIO) {
                shared?.audioDecoder = decoderName
            }
        }
        override fun onDecoderInputFormatChanged(eventTime: EventTime, trackType: Int, format: Format) {
            if (trackType == com.google.android.exoplayer2.C.TRACK_TYPE_VIDEO) {
                session.format(format.height, format.frameRate)
                shared?.apply {
                    videoCodec = format.codecs ?: format.sampleMimeType
                    width = format.width
                    height = format.height
                    frameRate = format.frameRate
                }
            } else if (trackType == com.google.android.exoplayer2.C.TRACK_TYPE_AUDIO) {
                shared?.audioCodec = format.codecs ?: format.sampleMimeType
            }
        }
        override fun onPlayerError(eventTime: EventTime, error: ExoPlaybackException) {
            session.error(error.type)
            // The 2.10 type only (SOURCE/RENDERER/UNEXPECTED...): its message can carry URLs.
            shared?.onError("TYPE_" + error.type)
            flush()
        }
    }
}

/** Bounded frame-time accumulator. Samples and sorting use primitive arrays. */
class FrameStats(private val refreshMs: Double) {
    private var times = DoubleArray(512)
    private var size = 0

    val frames: Int
        @Synchronized get() = size
    /** Frames over 1.5 vsync (missed at least one refresh). */
    val janky: Int
        @Synchronized get() = (0 until size).count { times[it] > refreshMs * 1.5 }

    @Synchronized fun add(ms: Double) {
        if (size == 20_000 || !ms.isFinite() || ms < 0) return
        if (size == times.size) times = times.copyOf(minOf(20_000, times.size * 2))
        times[size++] = ms
    }

    /** Frames over 1.5 vsync count as janky (missed at least one refresh). */
    @Synchronized fun summary(): String? {
        if (size < 10) return null
        val sorted = times.copyOf(size).apply { sort() }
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
