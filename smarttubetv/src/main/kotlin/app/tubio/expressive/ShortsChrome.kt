package app.tubio.expressive

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Portrait playback uses the same surface as Watch. The side columns leave a transparent 9:16
 * opening through the full height; never put a still thumbnail over the decoder or crop captions.
 * Up/down skip Shorts, left/right traverse the visible actions, OK activates the current one.
 */
@Composable
internal fun ExpressiveShorts(ui: WatchState, action: (WatchButton) -> Unit, open: (WatchTile) -> Unit) {
    val focused = shortActions.getOrNull(ui.index).takeIf { ui.options == null }
    Row(Modifier.fillMaxSize()) {
        Column(
            Modifier.weight(1f).fillMaxHeight().background(TvColors.Background)
                .padding(start = 88.dp, end = 23.dp, top = 34.dp, bottom = 36.dp)
        ) {
            WatchLabel("SHORTS", 11, TvColors.Apricot, 720)
            Spacer(Modifier.height(22.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                WatchAvatar(ui.author, Modifier.size(31.dp))
                Column(Modifier.weight(1f)) {
                    WatchLabel(ui.author, 13, weight = 680)
                    if (ui.subscriberCount.isNotBlank()) WatchLabel(ui.subscriberCount, 10, TvColors.Muted)
                }
                val shape = RoundedCornerShape(16.dp)
                val subscribe = if (ui.subscribed) "Subscribed" else "Subscribe"
                Box(
                    Modifier.then(if (focused == WatchButton.SUBSCRIBE) Modifier.border(2.dp, TvColors.Ring, shape) else Modifier)
                        .padding(3.dp).clip(shape)
                        .background(if (ui.subscribed) TvColors.Selected else TvColors.Text)
                        .watchTarget(subscribe, focused == WatchButton.SUBSCRIBE) { action(WatchButton.SUBSCRIBE) }
                        .padding(10.dp, 6.dp)
                ) {
                    WatchLabel(subscribe, 10, if (ui.subscribed) TvColors.Apricot else TvColors.Surface2, 650)
                }
            }
            Spacer(Modifier.height(15.dp))
            WatchLabel(ui.title, 22, weight = 720, lines = 3)
            Spacer(Modifier.height(8.dp))
            if (ui.description.isNotBlank()) WatchLabel(ui.description, 12, TvColors.Secondary, lines = 5)
            if (ui.detail.isNotBlank()) {
                Spacer(Modifier.height(12.dp))
                WatchLabel(ui.detail, 11, TvColors.Secondary, lines = 2)
            }
            Spacer(Modifier.weight(1f))
            WatchLabel("↑   Previous short", 11, TvColors.Secondary, modifier = Modifier
                .watchTarget("Previous short") { action(WatchButton.PREVIOUS) }.padding(vertical = 4.dp))
            WatchLabel("↓   Next short", 11, TvColors.Secondary, modifier = Modifier
                .watchTarget("Next short") { action(WatchButton.NEXT) }.padding(vertical = 4.dp))
        }
        Box(Modifier.fillMaxHeight().aspectRatio(9f / 16f, matchHeightConstraintsFirst = true)
            .watchTarget(if (ui.playing) "Pause" else "Play", focused == WatchButton.PLAY) {
                action(WatchButton.PLAY)
            }) {
            if (focused == WatchButton.PLAY || !ui.playing) {
                // Keep the center clear during playback; the whole portrait remains one tap target.
                Box(Modifier.align(if (ui.playing) Alignment.BottomStart else Alignment.Center).padding(14.dp)) {
                    WatchControl(ui, WatchButton.PLAY, focused == WatchButton.PLAY, action, visualOnly = true)
                }
            }
            Box(Modifier.fillMaxWidth().align(Alignment.BottomCenter).height(3.dp).background(Color.White.copy(.22f))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(ui.progress).background(TvColors.Coral))
            }
        }
        Row(Modifier.weight(1f).fillMaxHeight().background(TvColors.Background).padding(end = 48.dp)) {
            Column(
                Modifier.width(80.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                shortActions.drop(2).forEach { button ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        WatchControl(ui, button, focused == button, action)
                        val title = when (button) {
                            WatchButton.LIKE -> ui.likes.ifBlank { if (ui.liked) "Liked" else "Like" }
                            WatchButton.DISLIKE -> "Dislike"
                            WatchButton.COMMENTS -> "Comments"
                            WatchButton.SHARE -> "Share"
                            else -> "More"
                        }
                        WatchLabel(title, 10, TvColors.Secondary, 600)
                    }
                }
            }
            Column(Modifier.weight(1f).fillMaxHeight().padding(vertical = 28.dp)) {
                // The existing CommentsController owns comment loading, pagination and account state.
                // No duplicate metadata request, placeholder users or made-up counts in this panel.
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(TvColors.Surface1)
                    .watchTarget("Open comments") { action(WatchButton.COMMENTS) }
                    .padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    WatchLabel("Comments", 16, weight = 680)
                    WatchLabel("Open comments  ›", 12, TvColors.Apricot, 620)
                }
                Spacer(Modifier.weight(1f))
                if (ui.suggestions.isNotEmpty()) {
                    WatchLabel("UP NEXT", 11, TvColors.Muted, 650)
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ui.suggestions.take(2).forEachIndexed { index, tile ->
                            val focus = ui.options == null && ui.index == shortActions.size + index
                            val shape = RoundedCornerShape(if (focus) 15.dp else 12.dp)
                            Box(Modifier.weight(1f).aspectRatio(9f/16f).clip(shape)
                                .watchTarget(tile.title, focus) { open(tile) }) {
                                TvArtwork(tile.image, Modifier.fillMaxSize())
                                WatchLabel(tile.title, 10, weight = 650, lines = 2, modifier = Modifier
                                    .align(Alignment.BottomStart).fillMaxWidth()
                                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(.92f))))
                                    .padding(start = 8.dp, end = 8.dp, top = 26.dp, bottom = 9.dp))
                                if (focus) Box(Modifier.fillMaxSize().border(2.dp, TvColors.Ring, shape))
                            }
                        }
                        if (ui.suggestions.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}
