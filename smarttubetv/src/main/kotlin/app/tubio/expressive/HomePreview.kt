package app.tubio.expressive

import android.app.Activity
import android.content.Context
import android.view.TextureView
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.ComposeView
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import android.widget.FrameLayout
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import app.mello.player.engine.MelloPlayerEngine
import app.mello.player.source.SourcePolicy
import com.liskovsoft.googlecommon.common.helpers.DefaultHeaders
import com.liskovsoft.sharedutils.okhttp.OkHttpManager
import com.liskovsoft.smartyoutubetv2.common.misc.FormatInfoPrefetcher
import com.liskovsoft.smartyoutubetv2.common.utils.TubioMusicLauncher
import io.reactivex.android.schedulers.AndroidSchedulers
import io.reactivex.disposables.Disposable
import io.reactivex.schedulers.Schedulers
import kotlinx.coroutines.delay

internal fun Context.previewPreferences() = getSharedPreferences("mello_preview", Context.MODE_PRIVATE)

/** Held by BrowseActivity. Stop synchronously before transferring the decoder to Watch. */
internal class HomePreview(private val activity: Activity) {
    private var request: Disposable? = null
    private var engine: MelloPlayerEngine? = null
    private var owner: TextureView? = null
    var watching by mutableStateOf(false)
    var available by mutableStateOf(false)
        private set

    private var origin: Pair<Rect, HomeTile>? = null
    fun rememberCard(rect: Rect, tile: HomeTile) { origin = rect to tile }
    fun forgetCard(tile: HomeTile) { if (origin?.second === tile) origin = null }

    fun expand(host: FrameLayout, videoId: String?) {
        val (rect, tile) = origin ?: return
        origin = null
        if (!MelloMotion.animate() || tile.videoId != videoId || tile.thumbnail == null || rect.isEmpty) return
        val cover = ComposeView(activity)
        host.addView(cover, FrameLayout.LayoutParams(-1, -1))
        cover.setContent {
            val progress = remember { Animatable(0f) }
            LaunchedEffect(Unit) {
                try {
                    progress.animateTo(1f, spring(dampingRatio = 1f, stiffness = if (MelloDevice.low) 600f else 360f))
                } finally {
                    cover.post { host.removeView(cover) }
                }
            }
            TvArtwork(tile.thumbnail, Modifier.fillMaxSize().graphicsLayer {
                val remaining = 1f - progress.value
                scaleX = 1f - remaining * (1f - rect.width / size.width)
                scaleY = 1f - remaining * (1f - rect.height / size.height)
                translationX = (rect.center.x - size.width / 2) * remaining
                translationY = (rect.center.y - size.height / 2) * remaining
                alpha = (remaining * 6f).coerceIn(0f, 1f)
            })
        }
    }

    fun allow(value: Boolean) {
        available = value
        if (!value) stop()
    }

    fun start(view: TextureView, id: String, valid: () -> Boolean) {
        if (!available || !valid() || !activity.hasWindowFocus() ||
            TubioMusicLauncher.isMusicActive(activity) || MelloPerf.legacyPlayer()?.isPlaying == true) return
        stop()
        owner = view
        request = FormatInfoPrefetcher.fetch(id).subscribeOn(Schedulers.io())
            .observeOn(AndroidSchedulers.mainThread()).subscribe({ info ->
                if (owner !== view || !view.isShown || !available || !valid()) return@subscribe
                val preview = MelloPlayerEngine(activity, OkHttpManager.instance().client,
                    DefaultHeaders.APP_USER_AGENT, MelloPlayerEngine.BufferProfile.LOW)
                engine = preview
                try {
                    val p = preview.player()
                    p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                        .setMaxVideoSize(854, 480).setMaxVideoBitrate(1_200_000)
                        .build()
                    p.setVideoTextureView(view)
                    p.volume = 0f
                    p.addListener(object : Player.Listener {
                        override fun onRenderedFirstFrame() {
                            if (owner !== view || !valid()) return
                            view.alpha = 1f
                            if (activity.previewPreferences().getBoolean("sound", true)) p.volume = 1f
                        }
                        override fun onPlayerError(error: PlaybackException) = stop(view)
                        override fun onPlaybackStateChanged(playbackState: Int) {
                            if (playbackState == Player.STATE_ENDED) stop(view)
                        }
                    })
                    preview.open(info, SourcePolicy(), "preview")
                } catch (_: Exception) {
                    stop(view)
                }
            }, { stop(view) })
    }

    fun stop(view: TextureView? = null) {
        if (view != null && owner !== view) return
        owner?.alpha = 0f
        owner = null
        request?.dispose()
        request = null
        val previous = engine
        engine = null
        previous?.release()
    }
}

internal val LocalPreview = staticCompositionLocalOf<HomePreview?> { null }

@Composable
internal fun PreviewSurface(id: String, valid: () -> Boolean) {
    val preview = LocalPreview.current ?: return
    val parent = LocalView.current
    if (!preview.available || !parent.context.previewPreferences().getBoolean("enabled", true)) return
    val stillValid by rememberUpdatedState(valid)
    var ready by remember(id) { mutableStateOf(false) }
    LaunchedEffect(id) {
        // Building a decoder stalls a weak processor, so wait until the viewer has clearly stopped.
        delay(if (MelloDevice.low) 1_400 else 850)
        ready = parent.isShown && stillValid()
    }
    if (!ready) return
    val view = remember(id) { TextureView(parent.context).apply { alpha = 0f } }
    AndroidView(factory = { view }, modifier = Modifier.fillMaxSize())
    DisposableEffect(id, view) {
        preview.start(view, id) { stillValid() }
        onDispose { preview.stop(view) }
    }
    LaunchedEffect(view) {
        delay(30_000)
        preview.stop(view)
    }
}
