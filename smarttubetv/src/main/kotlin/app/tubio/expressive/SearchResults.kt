package app.tubio.expressive

import android.view.KeyEvent as AndroidKey
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video
import com.liskovsoft.smartyoutubetv2.common.misc.FormatInfoPrefetcher
import java.util.Locale

@Composable
internal fun SearchResults(
    videos: List<Video>,
    feed: SearchState<Video>,
    preview: Boolean,
    grid: LazyGridState,
    position: Int,
    target: FocusRequester,
    onPosition: (Int) -> Unit,
    onEdit: () -> Unit,
    onOpen: (Video) -> Unit,
    onRetry: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier
) {
    val columns = if (preview) 2 else 3
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        state = grid,
        modifier = modifier.fillMaxSize(),
        userScrollEnabled = !preview,
        // Pad inside the lazy viewport so that the lifted ring is not clipped.
        contentPadding = PaddingValues(
            start = if (preview) 32.dp else 12.dp,
            end = if (preview) 39.dp else 47.dp,
            top = 9.dp, bottom = 28.dp
        ),
        verticalArrangement = Arrangement.spacedBy(if (preview) 14.dp else 12.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (videos.isEmpty() && feed.videos.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(when {
                        feed.loading -> "Searching…"
                        feed.failed -> "Couldn’t load results"
                        else -> "No results found"
                    }, color = TvColors.Secondary, fontSize = 15.sp)
                    if (feed.failed && !preview) {
                        SearchButton("Try again", Modifier.height(32.dp), onClick = onRetry)
                    }
                }
            }
        }
        itemsIndexed(videos, key = { index, video -> "$index:${video.videoId}" },
            contentType = { _, _ -> "video" }) { index, video ->
            val cardModifier = if (preview) Modifier else {
                val focus = if (index == position) Modifier.focusRequester(target) else Modifier
                focus.searchKeys { key ->
                    if (key == AndroidKey.KEYCODE_DPAD_LEFT && index % columns == 0) {
                        onEdit()
                        true
                    } else false
                }.onFocusChanged {
                    if (it.isFocused) {
                        onPosition(index)
                        FormatInfoPrefetcher.onVideoFocused(video)
                        if (index >= videos.size - 5 && !feed.appending && !feed.appendFailed) {
                            onNext()
                        }
                    }
                }
            }
            SearchResultCard(video, preview, cardModifier) { onOpen(video) }
        }
        if (!preview && (feed.appending || feed.appendFailed)) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                if (feed.appending) {
                    Text("Loading more…", fontSize = 12.sp, color = TvColors.Muted)
                } else {
                    SearchButton("Retry more results", Modifier.height(30.dp)) {
                        onNext()
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchResultCard(video: Video, preview: Boolean, modifier: Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val duration = remember(video.badge, video.durationMs) {
        val seconds = video.durationMs / 1000
        when {
            !video.badge.isNullOrBlank() -> video.badge
            seconds <= 0 -> ""
            seconds < 3600 -> String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60)
            else -> String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
        }
    }
    val metadata = video.getSecondTitle()?.toString().orEmpty().ifBlank { video.getAuthor().orEmpty() }
    Column(
        modifier.fillMaxWidth().zIndex(if (focused) 1f else 0f)
            .then(if (preview) Modifier else Modifier.onFocusChanged { focused = it.isFocused }.clickable(onClick = onClick))
    ) {
        // Preview cards never receive focus; they need only one static clip.
        val frame = if (preview) Modifier.clip(RoundedCornerShape(8.dp)) else Modifier.browseArtworkFocus(focused)
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).then(frame)) {
            TvArtwork(video.getCardImageUrl() ?: video.bgImageUrl, Modifier.fillMaxSize())
            if (video.isLive) {
                Text("● LIVE", color = TvColors.Background, fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.align(Alignment.TopStart).padding(5.dp)
                        .background(TvColors.Coral, RoundedCornerShape(5.dp)).padding(horizontal = 5.dp, vertical = 2.dp))
            } else if (duration.isNotBlank()) {
                Text(duration, color = TvColors.Text, fontWeight = FontWeight.SemiBold,
                    fontSize = 10.sp, lineHeight = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(5.dp)
                        .background(Color.Black.copy(alpha = 0.78f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 5.dp, vertical = 2.dp))
            }
            if (video.percentWatched in 0.1f..100f) {
                Box(Modifier.align(Alignment.BottomStart)
                    .fillMaxWidth(video.percentWatched / 100f).height(2.dp).background(TvColors.Coral))
            }
        }
        Spacer(Modifier.height(8.dp))
        Column(
            Modifier.fillMaxWidth().height(55.dp)
                .drawBehind {
                    if (focused) {
                        val x = 5.dp.toPx()
                        drawRoundRect(TvColors.Surface3, Offset(-x, 0f), Size(size.width + x * 2, size.height),
                            CornerRadius(10.dp.toPx()))
                    }
                }
                .padding(vertical = 3.dp)
        ) {
            Text(video.getTitle().orEmpty(), color = TvColors.Text, maxLines = 2, minLines = 2,
                fontWeight = FontWeight.SemiBold,
                fontSize = 12.5.sp, lineHeight = 16.sp, overflow = TextOverflow.Ellipsis)
            val subtitle = remember(metadata, video.isLive) {
                androidx.compose.ui.text.buildAnnotatedString {
                    val split = if (video.isLive) maxOf(metadata.lastIndexOf('•'), metadata.lastIndexOf('·')) else -1
                    append(metadata)
                    if (split != -1 && split + 1 < metadata.length) {
                        addStyle(androidx.compose.ui.text.SpanStyle(color = TvColors.Coral, fontWeight = FontWeight.Bold),
                            split + 1, metadata.length)
                    }
                }
            }
            Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 10.5.sp,
                lineHeight = 14.sp, color = if (focused) TvColors.Secondary else TvColors.Muted)
        }
    }
}

@Composable
internal fun SearchChannel(video: Video, modifier: Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Row(modifier.height(52.dp).fillMaxWidth().onFocusChanged { focused = it.isFocused }
        .background(TvColors.Surface1, CircleShape)
        .then(if (focused) Modifier.border(2.dp, TvColors.Ring, CircleShape) else Modifier)
        .clickable(onClick = onClick).padding(start = 7.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        val art = Modifier.size(42.dp).then(
            if (video.isLive) Modifier.border(2.dp, TvColors.Coral, CircleShape).padding(4.dp) else Modifier
        ).clip(CircleShape)
        if (!video.getCardImageUrl().isNullOrBlank()) {
            TvArtwork(video.getCardImageUrl(), art)
        } else {
            Box(art.background(TvColors.Selected), contentAlignment = Alignment.Center) {
                Text(video.getTitle().orEmpty().take(2).uppercase(), fontSize = 13.sp, color = TvColors.Text)
            }
        }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(video.getTitle().orEmpty(), color = TvColors.Text, fontSize = 14.sp, lineHeight = 17.sp,
                fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(video.getSecondTitle()?.toString().orEmpty().ifBlank { "Channel" },
                color = TvColors.Muted, fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        // Channel search results don't reliably supply subscription state. Never invent it.
        Text(if (video.isSubscribed) "Subscribed" else "View channel",
            Modifier.background(TvColors.Text, CircleShape).padding(horizontal = 13.dp, vertical = 7.dp),
            color = TvColors.Surface2, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}
