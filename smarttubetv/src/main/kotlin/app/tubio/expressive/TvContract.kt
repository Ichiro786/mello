package app.tubio.expressive

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video

enum class TvPage { Home, Search, Subscriptions, Library, Music, More, Settings, Shorts }

/** Immutable per frame; the Activity is only a context handle, never mutated by pages. */
@androidx.compose.runtime.Immutable
data class TvUiState(
    val activity: Activity,
    val page: TvPage,
    val restoreEpoch: Int = 0,
    val dataEpoch: Int = 0,
    val youtubeBranding: Boolean = false,
    // Non-saveable checks: a feed can span playback; a click must use the current frame.
    val ownsProfile: () -> Boolean,
    val acceptsAction: () -> Boolean,
)

sealed interface TvAction {
    data object Rail : TvAction
    data object LegacySearch : TvAction
    data object LegacySettings : TvAction
    data object LegacyMusic : TvAction
    data object LegacyProfile : TvAction
    data object LegacyHome : TvAction
    data object Close : TvAction
    data class LegacySection(val sectionId: Int) : TvAction
    data class Open(val video: Video) : TvAction
    data class Navigate(val page: TvPage) : TvAction
    data class SetYoutubeBranding(val enabled: Boolean) : TvAction
}

object TvColors {
    val Background = Color(0xff0b0a09)
    val Surface1 = Color(0xff151311)
    val Surface2 = Color(0xff1d1a17)
    val Surface3 = Color(0xff27231f)
    val Surface4 = Color(0xff332e29)
    val Text = Color(0xfff5efe8)
    val Secondary = Color(0xffc9bfb4)
    val Muted = Color(0xff9c9187)
    val Ring = Color(0xfffff1e2)
    val Apricot = Color(0xfff4be8a)
    val AccentContainer = Color(0xff5a3e24)
    val Selected = Color(0xff3a322a)
    val Coral = Color(0xffff6e5a)
}

@Composable
fun TvArtwork(url: String?, modifier: Modifier = Modifier, description: String? = null) {
    if (url.isNullOrBlank()) {
        Box(modifier.background(TvColors.Surface2))
    } else {
        AsyncImage(
            model = url,
            contentDescription = description,
            contentScale = ContentScale.Crop,
            modifier = modifier.background(TvColors.Surface2),
        )
    }
}

/** The design grid is 960 x 540 dp (1080p at 2x). Fit it to the real panel. */
internal fun tvDesignDensity(widthPx: Int, heightPx: Int): Float {
    if (widthPx <= 0 || heightPx <= 0) return 2f
    return minOf(widthPx / 960f, heightPx / 540f).coerceIn(.5f, 6f)
}

/**
 * Lays Mello out on the 960 x 540 grid whatever density the host Activity reports.
 * The classic "interface size" preference rewrites the Activity density for legacy
 * views; it must not shrink couch-distance Compose targets. Font scale is kept.
 */
@Composable
internal fun TvDesignViewport(content: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val base = LocalDensity.current
        val target = tvDesignDensity(constraints.maxWidth, constraints.maxHeight)
        val density = remember(base, target) { Density(target, base.fontScale) }
        CompositionLocalProvider(LocalDensity provides density) {
            Box(Modifier.fillMaxSize()) { content() }
        }
    }
}

/** Android's animator scale, plus Mello's own Accessibility toggle. Cheap to read per frame. */
object MelloMotion {
    private const val KEY = "reduce_motion"
    @Volatile private var userReduced = false

    @JvmStatic fun load(context: android.content.Context) {
        userReduced = context.getSharedPreferences("selka_appearance", android.content.Context.MODE_PRIVATE)
            .getBoolean(KEY, false)
    }

    fun userReduced() = userReduced

    fun setUserReduced(context: android.content.Context, reduced: Boolean) {
        userReduced = reduced
        context.getSharedPreferences("selka_appearance", android.content.Context.MODE_PRIVATE)
            .edit().putBoolean(KEY, reduced).apply()
    }

    @JvmStatic fun animate(): Boolean = android.animation.ValueAnimator.areAnimatorsEnabled() && !userReduced
}
