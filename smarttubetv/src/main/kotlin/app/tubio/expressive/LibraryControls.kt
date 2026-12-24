package app.tubio.expressive

import android.animation.ValueAnimator
import android.text.format.DateFormat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.*
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video
import kotlinx.coroutines.delay
import java.util.Date
import java.util.Locale

/** Only retain requesters for cards currently in composition. */
internal class CollectionFocus {
    var last: String? = null
    val targets = mutableMapOf<String, FocusRequester>()
    fun request(id: String?): Boolean {
        val target = id?.let { targets[it] } ?: return false
        return target.requestFocus(FocusDirection.Enter)
    }
}

@Composable
internal fun rememberCollectionFocus(
    state: TvUiState, initial: String, fallback: String = LIB_HISTORY,
): CollectionFocus {
    val focus = remember(state.activity, state.dataEpoch) { CollectionFocus() }
    LaunchedEffect(focus, state.restoreEpoch) {
        withFrameNanos { }
        if (!focus.request(focus.last) && !focus.request(initial)) {
            // A lazy entry might be off-screen or still loading after recreation.
            focus.request(fallback)
        }
    }
    return focus
}

@Composable
internal fun Modifier.collectionTarget(
    focus: CollectionFocus,
    id: String,
    onFocused: (Boolean) -> Unit,
    onKey: (Key) -> Boolean = { false },
    activate: () -> Unit,
): Modifier {
    val requester = remember(id) { FocusRequester() }
    DisposableEffect(focus, id, requester) {
        focus.targets[id] = requester
        onDispose { if (focus.targets[id] === requester) focus.targets.remove(id) }
    }
    return this.focusRequester(requester)
        .onFocusChanged {
            if (it.isFocused) focus.last = id
            onFocused(it.isFocused)
        }
        .onPreviewKeyEvent { it.type == KeyEventType.KeyDown && onKey(it.key) }
        .clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null, onClick = activate,
        )
}

internal fun Modifier.collectionRing(show: Boolean, radius: Dp, tint: Color = TvColors.Ring) =
    if (!show) this else drawBehind {
        val extra = 3.5.dp.toPx()
        drawRoundRect(
            tint, Offset(-extra, -extra),
            Size(size.width + extra * 2, size.height + extra * 2),
            CornerRadius(radius.toPx() + extra), style = Stroke(2.dp.toPx()),
        )
    }

/**
 * Sample focus animation in the drawing/layer phases only. Rounded artwork still
 * morphs over 150 ms, but text, title formatting and Coil aren't recomposed on
 * each animation frame. A separate outer layer keeps the ring outside the clip.
 */
@Composable
internal fun Modifier.browseArtworkFocus(
    active: Boolean,
    ring: Color? = if (active) TvColors.Ring else null,
    avatar: Boolean = false,
): Modifier {
    val motion = MelloMotion.animate()
    val transition = animateFloatAsState(if (active) 1f else 0f, MelloSprings.focus(motion), label = "Browse focus")
    // Weak devices swap between two fixed shapes; only capable ones morph the corner every frame.
    val morph = motion && !MelloDevice.low
    val fixed = remember(active, avatar) {
        RoundedCornerShape(if (avatar) (if (active) 18.dp else 28.dp) else (if (active) 14.dp else 8.dp))
    }
    fun radius(): Dp {
        val t = if (morph) transition.value else if (active) 1f else 0f
        return if (avatar) (28f - t * 10f).dp else (8f + t * 6f).dp
    }
    val outline = if (ring == null) Modifier else Modifier.drawBehind {
        val extra = 3.5.dp.toPx()
        drawRoundRect(
            ring, Offset(-extra, -extra),
            Size(size.width + extra * 2, size.height + extra * 2),
            CornerRadius(radius().toPx() + extra), style = Stroke(2.dp.toPx()),
        )
    }
    return graphicsLayer {
        scaleX = if (motion) 1f + .05f * transition.value else 1f
        scaleY = scaleX
    }.then(outline).graphicsLayer {
        shape = if (morph) RoundedCornerShape(radius()) else fixed
        clip = true
    }
}

@Composable
internal fun CollectionTime() {
    val context = LocalContext.current
    val formatter = remember(context) { DateFormat.getTimeFormat(context) }
    var label by remember { mutableStateOf(formatter.format(Date())) }
    LaunchedEffect(formatter) {
        while (true) {
            delay(60_000L - System.currentTimeMillis() % 60_000L)
            label = formatter.format(Date())
        }
    }
    Text(label, color = TvColors.Secondary, fontSize = 13.sp, maxLines = 1)
}

@Composable
internal fun CollectionButton(
    label: String,
    focus: CollectionFocus,
    id: String,
    active: Boolean = false,
    primary: Boolean = false,
    large: Boolean = false,
    glyph: String? = null,
    onKey: (Key) -> Boolean = { false },
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val background = when {
        primary -> TvColors.Apricot
        active -> TvColors.Text
        focused || large -> TvColors.Surface3
        else -> TvColors.Surface2
    }
    val foreground = when {
        primary || active -> TvColors.Background
        large || focused -> TvColors.Text
        else -> TvColors.Secondary
    }
    val corners = if (focused) 10.dp else 20.dp
    Row(
        Modifier.height(if (large) 31.dp else 25.dp)
            .collectionRing(focused, corners).background(background, RoundedCornerShape(corners))
            .semantics { selected = active }
            .collectionTarget(focus, id, { focused = it }, onKey, onClick)
            .padding(horizontal = if (large) 13.dp else 11.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (glyph != null) CollectionIcon(glyph, foreground)
        Text(label, color = foreground, fontSize = if (large) 13.sp else 12.sp,
            fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun CollectionNotice(
    text: String, action: String, focus: CollectionFocus, id: String,
    onLeft: () -> Unit, onClick: () -> Unit,
) {
    Column(Modifier.padding(vertical = 14.dp, horizontal = 5.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(text, fontSize = 14.sp, color = TvColors.Secondary, maxLines = 2)
        CollectionButton(action, focus, id, primary = true, large = true, onKey = {
            if (it == Key.DirectionLeft) { onLeft(); true } else false
        }, onClick = onClick)
    }
}

@Composable
internal fun CollectionIcon(id: String, tint: Color) {
    Canvas(Modifier.size(14.dp)) {
        val k = size.minDimension / 24f
        fun xy(x: Int, y: Int) = Offset(x * k, y * k)
        fun line(x: Int, y: Int, x1: Int, y1: Int) = drawLine(tint, xy(x,y), xy(x1,y1), 2*k)
        fun polygon(vararg p: Pair<Int, Int>, fill: Boolean = false) {
            val path = Path().apply {
                moveTo(p.first().first*k, p.first().second*k)
                p.drop(1).forEach { (x,y) -> lineTo(x*k,y*k) }
                close()
            }
            if (fill) drawPath(path,tint) else drawPath(path,tint,style = Stroke(1.8f*k))
        }
        when (id) {
            LIB_HISTORY, LIB_LATER -> {
                if (id == LIB_HISTORY) {
                    drawArc(tint,195f,330f,false,xy(3,3),Size(18*k,18*k),style=Stroke(2*k))
                    line(2,3,2,10); line(2,10,8,10)
                } else drawCircle(tint,9*k,style=Stroke(2*k))
                line(12,6,12,12); line(12,12,16,15)
            }
            LIB_LIKED -> {
                line(3,10,3,21)
                polygon(6 to 10,11 to 4,11 to 2,14 to 2,15 to 5,14 to 9,21 to 9,19 to 20,6 to 20)
            }
            LIB_PLAYLISTS -> {
                line(2,5,20,5); line(2,10,20,10); line(2,15,11,15)
                polygon(14 to 13,21 to 17,14 to 21,fill=true)
            }
            "play" -> polygon(6 to 4,19 to 12,6 to 20,fill=true)
            "shuffle" -> {
                line(3,5,7,5); line(7,5,16,19); line(16,19,21,19)
                line(3,19,7,19); line(7,19,10,14); line(14,10,17,5); line(17,5,21,5)
                listOf(5,19).forEach { y -> line(18,y-3,21,y); line(18,y+3,21,y) }
            }
            else -> for (x in listOf(1,14)) for (y in listOf(1,14))
                drawRoundRect(tint, xy(x,y),Size(9*k,9*k),CornerRadius(3*k),style=Stroke(2*k))
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private object CollectionAnchor : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        // A weak TV should not move an entire shelf when the next card and its
        // focus ring are already visible. Keep the design's anchor on larger devices.
        if (!MelloDevice.low || size >= containerSize) return offset - size * 0.06f
        val inset = minOf(size * 0.06f, (containerSize - size) / 2f)
        return when {
            offset < inset -> offset - inset
            offset + size > containerSize - inset -> offset + size - (containerSize - inset)
            else -> 0f
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun CollectionShelf(
    id: String, cards: List<Video>, width: Dp, inset: Dp,
    focus: CollectionFocus, dispatch: (TvAction) -> Unit,
    onLeft: () -> Unit, onEnd: () -> Unit,
    onUp: (() -> Boolean)? = null,
    retry: Boolean = false,
) {
    val gap = if (width > 185.dp) 14.dp else 16.dp
    CompositionLocalProvider(LocalBringIntoViewSpec provides CollectionAnchor) {
        LazyRow(
            Modifier.fillMaxWidth().focusRestorer().focusGroup(),
            contentPadding = PaddingValues(start = inset, end = 26.dp, top = 7.dp, bottom = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(gap),
        ) {
            itemsIndexed(cards, key = { n, item -> "$id:$n:${item.videoId}" }) { index, item ->
                val name = "$id:$index:${item.videoId}"
                var focused by remember { mutableStateOf(false) }
                val modifier = Modifier.width(width).zIndex(if (focused) 1f else 0f)
                    .collectionTarget(focus, name, { now ->
                        if (now && !focused && index >= cards.size - 4 && !retry) onEnd()
                        focused = now
                    }, { key ->
                        when {
                            index == 0 && key == Key.DirectionLeft -> { onLeft(); true }
                            key == Key.DirectionUp && onUp != null -> onUp()
                            else -> false
                        }
                    }) { if (!item.isUnplayable) dispatch(TvAction.Open(item)) }
                CollectionCard(item, focused, modifier)
            }
            if (retry) item { CollectionButton("Retry", focus, "$id:retry", onClick = onEnd) }
        }
    }
}

@Composable
internal fun CollectionCard(video: Video, focused: Boolean, modifier: Modifier) {
    val progress = (video.percentWatched / 100f).coerceIn(0f, 1f)
    val live = video.isLive && !video.isUpcoming
    val watched = progress > .95f
    Column(modifier) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)
            .browseArtworkFocus(focused)) {
            TvArtwork(video.getCardImageUrl(), Modifier.matchParentSize())
            if (watched) Box(Modifier.matchParentSize().background(Color.Black.copy(alpha=.53f)))
            val badge = when {
                video.isUnplayable -> "Unavailable"
                video.isShorts -> "Shorts"
                live -> "• LIVE"
                watched -> "✓ Watched"
                video.hasNewContent -> "NEW"
                else -> null
            }
            if (badge != null) {
                val shade = if (live) TvColors.Coral else if (watched) Color.Black.copy(alpha=.8f) else TvColors.Apricot
                Text(badge, fontSize = 10.sp, lineHeight = 13.sp, fontWeight = FontWeight.Bold,
                    color = if (watched && !live) TvColors.Secondary else TvColors.Background,
                    modifier = Modifier.padding(6.dp).background(shade, RoundedCornerShape(5.dp)).padding(horizontal=5.dp, vertical=1.dp))
            }
            val duration = remember(video.badge, video.durationMs) {
                video.badge?.takeIf { it.isNotBlank() } ?: durationLabel(video.durationMs)
            }
            if (duration != null && !live) {
                Text(duration, fontSize = 10.sp, lineHeight = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                    color = TvColors.Text, modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp)
                        .background(Color.Black.copy(alpha=.78f),RoundedCornerShape(4.dp)).padding(horizontal=4.dp, vertical=1.dp))
            }
            if (progress > 0f && !live) {
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color.White.copy(alpha=.25f))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(progress).background(if (watched) TvColors.Muted else TvColors.Coral))
                }
            }
        }
        Spacer(Modifier.height(9.dp))
        // The focus plate is drawn outward and the text keeps one size, so focus moves never relayout.
        Column(Modifier.fillMaxWidth().height(58.dp)
            .drawBehind {
                if (focused) {
                    val x = 5.dp.toPx()
                    drawRoundRect(TvColors.Surface3, Offset(-x, 0f), Size(size.width + x * 2, size.height),
                        CornerRadius(10.dp.toPx()))
                }
            }.padding(vertical = 3.dp)) {
            Text(video.getTitle().orEmpty(), color = if (watched && !focused) TvColors.Muted else TvColors.Text,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val details = if (progress > 0f && !watched && video.durationMs > 0L && !live) {
                val left = kotlin.math.ceil(video.durationMs * (1.0 - progress) / 60000.0).toInt()
                val remaining = if (left < 60) "$left min left" else "${left / 60} h ${left % 60} min left"
                listOfNotNull(video.getAuthor()?.takeIf(String::isNotBlank), remaining).joinToString(" · ")
            } else video.getSecondTitle()?.toString()?.takeIf(String::isNotBlank) ?: video.getAuthor().orEmpty()
            Text(details, fontSize = 11.sp, lineHeight = 15.sp, color = if (focused) TvColors.Secondary else TvColors.Muted,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private fun durationLabel(ms: Long): String? {
    if (ms <= 0) return null
    val s = ms / 1000
    return if (s >= 3600) String.format(Locale.ROOT,"%d:%02d:%02d",s/3600,s/60%60,s%60)
    else String.format(Locale.ROOT,"%d:%02d",s/60,s%60)
}
