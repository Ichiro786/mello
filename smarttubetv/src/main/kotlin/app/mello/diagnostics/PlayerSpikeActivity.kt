package app.mello.diagnostics

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.os.Debug
import android.view.Gravity
import android.view.KeyEvent
import android.view.SurfaceView
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackSelectionParameters
import app.mello.player.engine.MelloPlayerEngine
import app.mello.player.source.SourceKind
import app.mello.player.source.SourcePolicy
import com.liskovsoft.googlecommon.common.helpers.DefaultHeaders
import com.liskovsoft.sharedutils.okhttp.OkHttpManager
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData
import com.liskovsoft.smartyoutubetv2.tv.BuildConfig
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager
import com.liskovsoft.youtubeapi.service.internal.MediaServiceData
import io.reactivex.android.schedulers.AndroidSchedulers
import io.reactivex.disposables.Disposable
import io.reactivex.schedulers.Schedulers

/**
 * Phase 1 spike route: the Media3 engine (core:player) playing the bench set. Diagnostics builds
 * only; it adds nothing to the normal UI and reports no watch history. Back stops the run.
 */
class PlayerSpikeActivity : Activity(), BenchScript.Target {
    private lateinit var surface: SurfaceView
    private lateinit var status: TextView
    private lateinit var engine: MelloPlayerEngine
    private var script: BenchScript? = null
    private var request: Disposable? = null
    private var pending: app.mello.player.metrics.PlaybackSession? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!BuildConfig.MELLO_DIAGNOSTICS) {
            finish()
            return
        }
        surface = SurfaceView(this)
        status = TextView(this).apply {
            setTextColor(Color.WHITE)
            setBackgroundColor(0x99000000.toInt())
            textSize = 16f
            setPadding(24, 12, 24, 12)
        }
        setContentView(FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(surface, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(status, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START))
        })
        engine = MelloPlayerEngine(this, OkHttpManager.instance().client, DefaultHeaders.APP_USER_AGENT, bufferProfileFromSettings())
        engine.attach(this, surface)
        val entries = BenchSet.forRun(DiagnosticsStore.benchSet(this))
        script = BenchScript(entries, this, { status.text = "Media3 · " + it }, { finish() }).also { it.start() }
    }

    private fun bufferProfileFromSettings() = when (PlayerData.instance(this).videoBufferType) {
        PlayerData.BUFFER_LOW -> MelloPlayerEngine.BufferProfile.LOW
        PlayerData.BUFFER_HIGH -> MelloPlayerEngine.BufferProfile.HIGH
        PlayerData.BUFFER_HIGHEST -> MelloPlayerEngine.BufferProfile.HIGHEST
        else -> MelloPlayerEngine.BufferProfile.MEDIUM
    }

    private fun policyFor(mode: String?): SourcePolicy {
        val tweaks = PlayerTweaksData.instance(this)
        val base = SourcePolicy(
            legacyCodecsForced = PlayerData.instance(this).isLegacyCodecsForced,
            hlsStreamsForced = tweaks.isHlsStreamsForced,
            dashUrlStreamsForced = tweaks.isDashUrlStreamsForced,
            highBitrateFormatsEnabled = tweaks.isHighBitrateFormatsEnabled,
            sabrLiveEnabled = MediaServiceData.instance().isSabrLiveEnabled,
        )
        return when (mode) {
            "hls" -> base.copy(hlsStreamsForced = true, dashUrlStreamsForced = false)
            "dash" -> base.copy(hlsStreamsForced = false, dashUrlStreamsForced = true)
            else -> base
        }
    }

    private var frameListener: androidx.media3.common.Player.Listener? = null
    override fun detach() {
        frameListener?.let { engine.player().removeListener(it) }
        frameListener = null
    }

    override fun open(entry: BenchEntry, onFirstFrame: () -> Unit) {
        pending = app.mello.player.metrics.PlaybackSession("media3", entry.label, android.os.SystemClock.elapsedRealtime())
        val params = TrackSelectionParameters.Builder()
        when (entry.mode) {
            "avc" -> params.setPreferredVideoMimeType(MimeTypes.VIDEO_H264)
            "vp9" -> params.setPreferredVideoMimeType(MimeTypes.VIDEO_VP9)
            "captions" -> params.setPreferredTextLanguage("en")
        }
        engine.player().trackSelectionParameters = params.build()
        request?.dispose()
        request = YouTubeServiceManager.instance().mediaItemService.getFormatInfoObserve(entry.videoId)
            .subscribeOn(Schedulers.io())
            .observeOn(AndroidSchedulers.mainThread())
            .subscribe({ info ->
                val policy = policyFor(entry.mode)
                val forceSabr = entry.mode == "sabr"
                if (forceSabr && !info.containsSabrFormats()) {
                    pending?.onError("SABR_UNAVAILABLE")
                    status.text = "Media3 · SABR unavailable"
                    return@subscribe
                }
                frameListener = object : androidx.media3.common.Player.Listener {
                    override fun onRenderedFirstFrame() {
                        if (frameListener !== this) return
                        detach()
                        onFirstFrame()
                    }
                }.also { engine.player().addListener(it) }
                val kind = engine.open(info, policy, entry.label, forceSabr = forceSabr)
                if (kind == SourceKind.UNPLAYABLE || kind == SourceKind.NONE_RETRY) status.text = "Media3 · ${entry.label}: $kind"
                pending = null
            }, { e ->
                status.text = "Media3 · ${entry.label}: response failed (${e.javaClass.simpleName})"
                pending?.failed("formats", e)
                pending?.onError("FORMAT_REQUEST_FAILED")
            })
    }


    override fun isLive() = engine.player().isCurrentMediaItemDynamic

    override fun positionMs() = engine.player().currentPosition

    override fun durationMs() = engine.player().duration.takeIf { it > 0 } ?: 0

    override fun seekTo(positionMs: Long) = engine.player().seekTo(positionMs)

    override fun finishEntry() {
        detach()
        request?.dispose()
        pending?.let {
            if (it.errors.isEmpty()) it.onError("FORMAT_TIMEOUT")
            it.close(android.os.SystemClock.elapsedRealtime())
            DiagnosticsStore.addSession(this, it.toMap())
        }
        pending = null
        engine.session?.let {
            if (it.ttffMs < 0 && it.errors.isEmpty()) it.onError("FIRST_FRAME_TIMEOUT")
        }
        engine.session?.pssKb = Debug.getPss().toLong()
        engine.closeSession()?.let { DiagnosticsStore.addSession(this, it.toMap()) }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            finish()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onStop() {
        super.onStop()
        // A spike run is foreground only: leaving it ends the run.
        if (!isFinishing) finish()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (!::engine.isInitialized) return
        script?.stop()
        request?.dispose()
        engine.closeSession()?.let { DiagnosticsStore.addSession(this, it.toMap()) }
        engine.release()
    }
}
