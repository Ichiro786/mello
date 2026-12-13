package app.tubio.expressive

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video

enum class TvPage { Home, Search, Subscriptions, Library, Music, More, Settings, Shorts }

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
