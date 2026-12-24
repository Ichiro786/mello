package app.mello.player.engine

import android.app.ActivityManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.SurfaceView
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.text.TextOutput
import androidx.media3.exoplayer.text.TextRenderer
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import app.mello.player.metrics.Media3SessionListener
import app.mello.player.metrics.PlaybackSession
import app.mello.player.source.MediaSourceBuilder
import app.mello.player.source.SourceKind
import app.mello.player.source.SourcePolicy
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo
import okhttp3.OkHttpClient

/**
 * The one Media3 player of the app. Fullscreen, card preview and Shorts are surfaces that borrow
 * it in turn ([attach]); there is never a second decoder pipeline, which matters on 2 GB TVs.
 *
 * Phase 1 spike: driven only by the gated diagnostics route.
 */
class MelloPlayerEngine(
    context: Context,
    private val client: OkHttpClient,
    private val userAgent: String,
    val bufferProfile: BufferProfile = BufferProfile.MEDIUM,
) {
    private val appContext = context.applicationContext
    private val bandwidthMeter = DefaultBandwidthMeter.getSingletonInstance(appContext)
    private var player: ExoPlayer? = null
    private var owner: Any? = null
    var session: PlaybackSession? = null
        private set
    private var sessionListener: Media3SessionListener? = null

    /** Buffer sizes; the same steps as the legacy PlayerData buffer setting so both engines compare. */
    enum class BufferProfile(val minMs: Int, val maxMs: Int, val backBufferMs: Int, val targetBytesFromRam: Boolean) {
        LOW(5_000, 5_000, 0, false),
        MEDIUM(30_000, 30_000, 0, false),
        HIGH(50_000, 50_000, 50_000, false),
        HIGHEST(50_000, 100_000, 50_000, true),
    }

    fun player(): ExoPlayer = player ?: create().also { player = it }

    /** Gives the player to a surface owner; the previous owner loses it. */
    fun attach(owner: Any, surface: SurfaceView) {
        this.owner = owner
        player().setVideoSurfaceView(surface)
    }

    fun detach(owner: Any, surface: SurfaceView) {
        if (this.owner === owner) {
            player?.clearVideoSurfaceView(surface)
            this.owner = null
        }
    }

    /** Opens a response. Returns the chosen source kind; null source kinds are not playable now. */
    fun open(info: MediaItemFormatInfo, policy: SourcePolicy, label: String, startPositionMs: Long = 0, forceSabr: Boolean = false): SourceKind {
        closeSession()
        val started = android.os.SystemClock.elapsedRealtime()
        val s = PlaybackSession("media3", label, started)
        session = s
        val built = try {
            MediaSourceBuilder(appContext, client, userAgent, bandwidthMeter).build(info, policy, forceSabr)
        } catch (e: Exception) {
            s.failed("source", e)
            s.onError("SOURCE_BUILD_FAILED")
            return SourceKind.NONE_RETRY
        }
        s.sourceKind = built.kind.name
        (built.source as? app.mello.player.sabr.SabrMediaSource)?.manifest?.responseShape = s.response
        val p = player()
        sessionListener = Media3SessionListener(s).also { p.addAnalyticsListener(it) }
        val source = built.source ?: run {
            s.onError(built.kind.name)
            return built.kind
        }
        if (startPositionMs > 0) p.setMediaSource(source, startPositionMs)
        else p.setMediaSource(source) // Let live manifests choose the live edge.
        p.prepare()
        p.playWhenReady = true
        return built.kind
    }

    fun closeSession(): PlaybackSession? {
        val s = session ?: return null
        s.close(android.os.SystemClock.elapsedRealtime())
        sessionListener?.let { player?.removeAnalyticsListener(it) }
        sessionListener = null
        session = null
        player?.stop()
        return s
    }

    fun release() {
        closeSession()
        player?.release()
        player = null
        owner = null
    }

    private fun create(): ExoPlayer {
        val renderers = object : DefaultRenderersFactory(appContext) {
            override fun buildTextRenderers(
                context: Context, output: TextOutput, outputLooper: Looper, extensionRendererMode: Int, out: ArrayList<Renderer>,
            ) {
                // SABR captions are whole WebVTT files sideloaded as one sample, parsed by the renderer.
                out.add(TextRenderer(output, outputLooper).apply { experimentalSetLegacyDecodingEnabled(true) })
            }
        }.setEnableDecoderFallback(true)
            .setMediaCodecSelector(MediaCodecSelector.DEFAULT)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)

        val load = DefaultLoadControl.Builder()
            .setBufferDurationsMs(bufferProfile.minMs, bufferProfile.maxMs, 1_000, 3_000)
            .apply {
                if (bufferProfile.backBufferMs > 0) setBackBuffer(bufferProfile.backBufferMs, true)
                if (bufferProfile.targetBytesFromRam) setTargetBufferBytes(targetBytes(appContext))
            }
            .build()

        return ExoPlayer.Builder(appContext, renderers)
            .setLoadControl(load)
            .setBandwidthMeter(bandwidthMeter)
            .setLooper(Looper.getMainLooper())
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
                /* handleAudioFocus= */ true,
            )
            .build()
    }

    companion object {
        /** RAM / 18, as the legacy engine; 196 MB where RAM is unknown. */
        @JvmStatic
        fun targetBytes(context: Context): Int {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val info = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
            val bytes = info.totalMem / 18
            return if (bytes <= 0 || bytes > Int.MAX_VALUE) 196_000_000 else bytes.toInt()
        }
    }
}
