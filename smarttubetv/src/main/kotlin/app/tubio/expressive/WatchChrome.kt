package app.tubio.expressive

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.produceState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Keep the 960 × 540 TV layout proportional on compact hosts without shrinking font settings. */
@Composable
internal fun WatchViewport(content: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val base = LocalDensity.current
        val ratio = minOf(maxWidth.value / 960f, maxHeight.value / 540f, 1.15f).coerceAtLeast(.1f)
        val density = remember(base, ratio) { Density(base.density * ratio, base.fontScale) }
        CompositionLocalProvider(LocalDensity provides density) {
            Box(Modifier.fillMaxSize()) { content() }
        }
    }
}

/**
 * Whole-overlay show and hide: a short rise and fade. ModulateAlpha avoids a full-screen offscreen buffer,
 * which a weak GPU cannot fill at 60 fps.
 */
@Composable
internal fun WatchReveal(shown: Boolean, animate: Boolean, content: @Composable () -> Unit) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(shown, animate) {
        val target = if (shown) 1f else 0f
        if (animate) progress.animateTo(target, MelloSprings.panel(true)) else progress.snapTo(target)
    }
    val present by remember { derivedStateOf { progress.value > 0f } }
    if (!shown && !present) return
    Box(Modifier.fillMaxSize().graphicsLayer {
        val visible = progress.value.coerceIn(0f, 1f)
        alpha = visible
        translationY = (1f - visible) * 18.dp.toPx()
        compositingStrategy = CompositingStrategy.ModulateAlpha
    }) { content() }
}

/** WatchBridge owns remote navigation; expose its cursor, never a second Android focus owner. */
internal fun Modifier.watchTarget(label: String, focused: Boolean = false, click: () -> Unit) =
    focusProperties { canFocus = false }.semantics {
        contentDescription = label
        selected = focused
    }.clickable(onClick = click)

internal fun watchTime(milliseconds: Long): String {
    val t = milliseconds.coerceAtLeast(0L) / 1000
    val seconds = (t % 60).toString().padStart(2, '0')
    val minutes = (t / 60 % 60).toString()
    return if (t < 3600) "$minutes:$seconds" else "${t / 3600}:${minutes.padStart(2, '0')}:$seconds"
}

// The progress bar uses the exact position; only its text changes at whole seconds.
@Composable
private fun watchTimeText(milliseconds: Long, countdown: Boolean = false): String =
    remember(milliseconds.coerceAtLeast(0L) / 1000L, countdown) {
        if (countdown) "Autoplay in " + watchTime(milliseconds) else watchTime(milliseconds)
    }

@Composable
internal fun WatchLabel(
    value: String, size: Int, color: Color = TvColors.Text, weight: Int = 500,
    modifier: Modifier = Modifier, lines: Int = 1
) {
    Text(value, modifier, color, fontSize = size.sp, fontWeight = FontWeight(weight),
        lineHeight = (size * 1.24f).sp, maxLines = lines, overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun WatchAvatar(author: String, modifier: Modifier = Modifier) {
    val initials = remember(author) {
        author.split(' ').filter(String::isNotBlank).take(2).joinToString("") { it.take(1).uppercase() }
    }
    Box(modifier.clip(CircleShape).background(TvColors.AccentContainer), contentAlignment = Alignment.Center) {
        WatchLabel(initials, 11, weight = 720)
    }
}

/** Transparent overlay: the native Exo surface and its timed subtitle view remain mounted. */
@Composable
internal fun ExpressiveWatch(ui: WatchState, action: (WatchButton) -> Unit, open: (WatchTile) -> Unit, seek: (Long) -> Unit) {
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().fillMaxHeight(.31f).background(Brush.verticalGradient(
            listOf(Color.Black.copy(alpha = .80f), Color.Transparent))))
        Row(Modifier.fillMaxWidth().padding(start = 48.dp, end = 48.dp, top = 30.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            WatchAvatar(ui.author, Modifier.size(30.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (ui.author.isNotBlank()) WatchLabel(ui.author, 12, TvColors.Secondary, 650)
                WatchLabel(ui.title, 23, weight = 720, lines = 2)
                if (ui.detail.isNotBlank()) WatchLabel(ui.detail, 11, TvColors.Secondary)
            }
            WatchLabel(ui.time, 13, TvColors.Secondary, modifier = Modifier.padding(top = 3.dp))
        }
        if (ui.sheet) {
            Column(Modifier.align(Alignment.BottomCenter)) {
                WatchProgress(ui, seek, Modifier.padding(start = 48.dp, end = 48.dp, bottom = 4.dp))
                WatchUpNext(ui, action, open)
            }
        } else {
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(.6f), Color.Black.copy(.85f))))
                    .padding(start = 48.dp, end = 48.dp, top = 55.dp, bottom = 28.dp)
            ) {
                val chapter = ui.chapters.indexOfLast { it.first <= ui.position }
                if (chapter >= 0) {
                    WatchLabel("Chapter ${chapter + 1} · ${ui.chapters[chapter].second}", 12, weight = 650)
                }
                if (ui.region == WatchRegion.SEEK) {
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        Column(Modifier.offset(x = (maxWidth - 130.dp) * ui.progress)
                            .width(130.dp).background(TvColors.Surface2, RoundedCornerShape(10.dp))
                            .padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            ui.preview?.takeUnless { it.isRecycled }?.let {
                                Image(it.asImageBitmap(), null, Modifier.fillMaxWidth().aspectRatio(16 / 9f))
                            }
                            WatchLabel(watchTimeText(ui.position), 14, TvColors.Ring, 720)
                        }
                    }
                }
                WatchProgress(ui, seek)
                Row(Modifier.fillMaxWidth().height(58.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    watchTransport.forEachIndexed { i, button ->
                        if (i == 3) Spacer(Modifier.weight(1f))
                        WatchControl(ui, button, ui.options == null && ui.region == WatchRegion.TRANSPORT && ui.index == i, action)
                    }
                }
                Row(Modifier.fillMaxWidth().height(25.dp).watchTarget("Up next") { action(WatchButton.SHELF) },
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    WatchLabel("⌄   Up next", 11, TvColors.Secondary)
                    ui.suggestions.firstOrNull()?.let { first ->
                        TvArtwork(first.image, Modifier.size(32.dp, 18.dp).clip(RoundedCornerShape(3.dp)))
                        WatchLabel(first.title, 11, modifier = Modifier.weight(1f, fill = false))
                        if (first.author.isNotBlank()) {
                            WatchLabel("· " + first.author, 11, TvColors.Secondary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WatchProgress(ui: WatchState, seek: (Long) -> Unit, modifier: Modifier = Modifier) {
    val onSeek by rememberUpdatedState(seek)
    // Interpolate the visible clock from an engine event. Never query the player on a timer.
    val position by produceState(ui.position, ui.position, ui.advancing, ui.speedFactor, ui.duration) {
        value = ui.position
        val started = android.os.SystemClock.elapsedRealtime()
        while (ui.advancing && value < ui.duration) {
            kotlinx.coroutines.delay(500)
            value = (ui.position + ((android.os.SystemClock.elapsedRealtime() - started) *
                ui.speedFactor).toLong()).coerceAtMost(ui.duration)
        }
    }
    val focused = ui.options == null && ui.region == WatchRegion.SEEK
    Column(modifier.fillMaxWidth()) {
        Canvas(Modifier.fillMaxWidth().height(22.dp).pointerInput(ui.duration) {
            detectTapGestures { point ->
                if (size.width > 0 && ui.duration > 0) onSeek((ui.duration * (point.x / size.width)).toLong())
            }
        }.semantics {
            contentDescription = "Seek"
            selected = focused
        }) {
            val y = size.height / 2
            val width = if (focused) 6.dp.toPx() else 4.dp.toPx()
            val x = if (ui.duration > 0) size.width * (position.toFloat() / ui.duration).coerceIn(0f, 1f) else 0f
            drawLine(Color.White.copy(.32f), Offset(0f, y), Offset(size.width, y), width, StrokeCap.Round)
            if (ui.duration > 0L) {
                drawLine(TvColors.Coral, Offset(0f, y), Offset(x, y), width, StrokeCap.Round)
                ui.chapters.forEach { chapter ->
                    if (chapter.first > 0 && chapter.first < ui.duration) {
                        val marker = size.width * (chapter.first.toFloat() / ui.duration)
                        drawLine(TvColors.Background, Offset(marker, y - width / 2), Offset(marker, y + width / 2), 2.dp.toPx())
                    }
                }
                drawCircle(if (focused) TvColors.Ring else Color.Black.copy(.55f),
                    if (focused) 9.dp.toPx() else 6.dp.toPx(), Offset(x, y))
                drawCircle(TvColors.Coral, if (focused) 6.dp.toPx() else 4.dp.toPx(), Offset(x, y))
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            WatchLabel(watchTimeText(position), 12, weight = 650)
            if (ui.live) WatchLabel("● LIVE", 11, TvColors.Coral, 720)
            else if (ui.duration > 0) WatchLabel(watchTimeText(ui.duration), 12, TvColors.Secondary, 650)
        }
    }
}

@Composable
internal fun WatchControl(
    ui: WatchState, button: WatchButton, focus: Boolean,
    action: (WatchButton) -> Unit, visualOnly: Boolean = false
) {
    val active = when (button) {
        WatchButton.LIKE -> ui.liked
        WatchButton.DISLIKE -> ui.disliked
        WatchButton.CC -> ui.cc
        else -> false
    }
    val label = when (button) {
        WatchButton.CC -> "CC"
        WatchButton.QUALITY -> ui.quality
        WatchButton.SPEED -> ui.speed
        else -> null
    }
    val description = when (button) {
        WatchButton.PLAY -> if (ui.playing) "Pause" else "Play"
        WatchButton.FORWARD -> "Forward 10 seconds"
        WatchButton.REWIND -> "Rewind 10 seconds"
        WatchButton.QUALITY -> "Quality: " + ui.quality
        WatchButton.CC -> "Captions"
        WatchButton.SPEED -> "Speed: " + ui.speed
        WatchButton.LIKE -> "Like"
        WatchButton.DISLIKE -> "Dislike"
        WatchButton.COMMENTS -> "Comments"
        WatchButton.SHARE -> "Share"
        WatchButton.MORE -> "More"
        WatchButton.SETTINGS -> "Playback settings"
        else -> button.name.lowercase()
    }
    val fg = if (focus) TvColors.Surface2 else if (active) TvColors.Apricot else TvColors.Text
    val bg = when {
        focus -> TvColors.Ring
        active -> TvColors.AccentContainer
        ui.region == WatchRegion.SHORT -> TvColors.Surface2
        else -> Color.White.copy(.14f)
    }
    val large = button == WatchButton.PLAY && ui.region != WatchRegion.SHORT
    val size = if (large) 46 else if (ui.region == WatchRegion.SHORT) 40 else 33
    val scale = animateFloatAsState(if (focus && !ui.reducedMotion) 1.05f else 1f,
        MelloSprings.focus(!ui.reducedMotion), label = "Transport focus")
    Box(
        Modifier.height(size.dp).widthIn(min = size.dp)
            .graphicsLayer { scaleX = scale.value; scaleY = scale.value }
            .clip(if (focus) RoundedCornerShape(13.dp) else CircleShape)
            .background(bg)
            .then(if (visualOnly) Modifier else Modifier.watchTarget(description, focus) { action(button) })
            .padding(horizontal = if (label != null) 11.dp else 0.dp),
        contentAlignment = Alignment.Center
    ) {
        if (label != null) WatchLabel(label, 12, fg, 700)
        else WatchGlyph(button, ui.playing, fg)
    }
}

@Composable
private fun WatchGlyph(button: WatchButton, playing: Boolean, fg: Color) {
    Canvas(Modifier.size(18.dp)) {
        val u = size.width / 24
        fun pt(x: Int, y: Int) = Offset(x * u, y * u)
        fun path(vararg points: Pair<Int, Int>): Path = Path().apply {
            points.forEachIndexed { i, (x, y) -> if (i == 0) moveTo(x*u, y*u) else lineTo(x*u, y*u) }
            close()
        }
        val stroke = Stroke(1.7f * u)
        when (button) {
            WatchButton.PLAY -> if (playing) {
                listOf(5, 14).forEach {
                    drawRoundRect(fg, pt(it, 4), Size(5*u, 16*u), CornerRadius(u, u))
                }
            } else drawPath(path(6 to 3, 21 to 12, 6 to 21), fg)
            WatchButton.REWIND, WatchButton.FORWARD -> rotate(if (button == WatchButton.REWIND) 180f else 0f) {
                drawPath(path(3 to 5, 12 to 12, 3 to 19), fg)
                drawPath(path(12 to 5, 21 to 12, 12 to 19), fg)
            }
            WatchButton.LIKE, WatchButton.DISLIKE -> rotate(if (button == WatchButton.DISLIKE) 180f else 0f) {
                drawPath(path(4 to 10, 8 to 10, 12 to 3, 14 to 3, 14 to 9, 21 to 9, 21 to 12, 19 to 20, 4 to 20), fg, style = stroke)
                drawLine(fg, pt(8, 10), pt(8, 20), 1.6f * u)
            }
            WatchButton.SETTINGS -> {
                listOf(6 to 15, 12 to 8, 18 to 13).forEach { (y, x) ->
                    drawLine(fg, pt(3, y), pt(21, y), 1.7f * u)
                    drawCircle(fg, 2.6f * u, pt(x, y))
                }
            }
            WatchButton.COMMENTS -> drawPath(path(3 to 4, 21 to 4, 21 to 17, 9 to 17, 3 to 21), fg, style = stroke)
            WatchButton.SHARE -> drawPath(path(3 to 19, 6 to 12, 13 to 8, 13 to 4, 21 to 11, 13 to 18, 13 to 14, 8 to 15), fg, style = stroke)
            else -> listOf(5, 12, 19).forEach { drawCircle(fg, 2*u, pt(12, it)) }
        }
    }
}

@Composable
private fun WatchUpNext(ui: WatchState, action: (WatchButton) -> Unit, open: (WatchTile) -> Unit) {
    val list = rememberLazyListState()
    val glide = rememberGlide(list)
    LaunchedEffect(ui.index, ui.region, ui.fromAuthor, ui.suggestions) {
        if (ui.region != WatchRegion.RECOMMENDATIONS || ui.index !in ui.suggestions.indices) return@LaunchedEffect
        val info = list.layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.index == ui.index }
        if (item == null) {
            // Restore an off-screen selection without flying past every previous tile.
            list.scrollToItem(ui.index)
        } else {
            val low = info.viewportStartOffset + info.beforeContentPadding
            val high = info.viewportEndOffset - info.afterContentPadding
            val delta = watchReveal(item.offset, item.size, low, high)
            if (delta != 0) {
                if (ui.reducedMotion) glide.jump(list, delta.toFloat()) else glide.by(list, delta.toFloat())
            }
        }
    }
    Column(Modifier.fillMaxWidth().height(280.dp)
        .background(TvColors.Background.copy(.94f), RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 48.dp).height(58.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            WatchLabel("Up next", 18, weight = 720)
            if (ui.mode == "Autoplay on" && ui.duration > ui.position && !ui.live) {
                WatchLabel(watchTimeText(ui.duration - ui.position, countdown = true), 11, TvColors.Secondary)
            }
            Spacer(Modifier.weight(1f))
            val filters = remember(ui.mode, ui.canFilter, ui.author) {
                buildList {
                    add(WatchButton.MODE to ui.mode)
                    if (ui.canFilter) add(WatchButton.CHANNEL to "From ${ui.author}")
                    add(WatchButton.RELATED to "Related")
                }
            }
            filters.forEachIndexed { index, (button, label) ->
                val focused = ui.options == null && ui.region == WatchRegion.FILTERS && index == ui.index
                val selected = button == WatchButton.MODE || button == WatchButton.CHANNEL && ui.fromAuthor ||
                    button == WatchButton.RELATED && !ui.fromAuthor
                val shape = RoundedCornerShape(18.dp)
                Box(Modifier.widthIn(max = 180.dp).then(if (focused) Modifier.border(2.dp, TvColors.Ring, shape) else Modifier)
                    .padding(3.dp).clip(shape).background(if (selected) TvColors.Text else TvColors.Surface2)
                    .watchTarget(label, focused) { action(button) }.padding(horizontal = 12.dp, vertical = 5.dp)) {
                    WatchLabel(label, 11, if (selected) TvColors.Surface1 else TvColors.Secondary, 650)
                }
            }
        }
        LazyRow(Modifier.fillMaxWidth(), state = list, horizontalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(start = 48.dp, end = 48.dp, top = 6.dp, bottom = 6.dp)) {
            itemsIndexed(ui.suggestions, key = { _, v -> v.video.videoId }, contentType = { _, _ -> "tile" }) { i, item ->
                val focused = ui.options == null && ui.region == WatchRegion.RECOMMENDATIONS && ui.index == i
                val lift = animateFloatAsState(if (focused && !ui.reducedMotion) 1.05f else 1f,
                    MelloSprings.focus(!ui.reducedMotion), label = "Up next focus")
                Column(Modifier.width(192.dp).watchTarget(item.title, focused) { open(item) }) {
                    val shape = RoundedCornerShape(if (focused) 14.dp else 8.dp)
                    Box(Modifier.fillMaxWidth().height(108.dp).graphicsLayer { scaleX = lift.value; scaleY = lift.value }
                        .clip(shape)) {
                        TvArtwork(item.image, Modifier.fillMaxSize())
                        if (!item.badge.isNullOrBlank()) WatchLabel(item.badge, 10, weight = 650,
                            modifier = Modifier.align(Alignment.BottomEnd).padding(5.dp)
                                .background(Color.Black.copy(.8f), RoundedCornerShape(5.dp)).padding(4.dp, 2.dp))
                        if (focused) Box(Modifier.fillMaxSize().border(2.dp, TvColors.Ring, shape))
                    }
                    Spacer(Modifier.height(7.dp))
                    Column(Modifier.fillMaxWidth().background(if (focused) TvColors.Surface3 else Color.Transparent,
                        RoundedCornerShape(10.dp)).padding(5.dp)) {
                        WatchLabel(item.title, 13, weight = 600, lines = 2)
                        WatchLabel(item.subtitle, 11, if (focused) TvColors.Secondary else TvColors.Muted)
                    }
                }
            }
        }
    }
}

/** Layer remains in the player view; no second window, decoder or caption renderer. */
@Composable
internal fun WatchQuickOptions(
    menu: WatchOptionState, reducedMotion: Boolean, dismiss: () -> Unit, select: (Int) -> Unit
) {
    key(menu.kind, menu.labels) {
        val list = rememberLazyListState(initialFirstVisibleItemIndex = (menu.focus - 1).coerceAtLeast(0))
        val glide = rememberGlide(list)
        val enter = remember { Animatable(if (reducedMotion) 1f else 0f) }
        LaunchedEffect(Unit) { enter.animateTo(1f, MelloSprings.panel(!reducedMotion)) }
        LaunchedEffect(menu.focus) {
            val info = list.layoutInfo
            val row = info.visibleItemsInfo.firstOrNull { it.index == menu.focus }
            if (row == null) list.scrollToItem(menu.focus)
            else {
                val delta = watchReveal(row.offset, row.size, info.viewportStartOffset, info.viewportEndOffset)
                if (delta != 0) {
                    if (reducedMotion) glide.jump(list, delta.toFloat()) else glide.by(list, delta.toFloat())
                }
            }
        }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterEnd) {
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(
                listOf(Color.Black.copy(.12f), Color.Black.copy(.60f))
            )).watchTarget("Dismiss") { dismiss() })
            Column(Modifier.padding(end = 42.dp).width(318.dp).fillMaxHeight(.84f)
                .graphicsLayer { translationX = (1f - enter.value) * 36.dp.toPx() }
                .clip(RoundedCornerShape(26.dp)).background(TvColors.Surface1).padding(15.dp)) {
                Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    WatchLabel(menu.title, 19, weight = 720, modifier = Modifier.weight(1f).semantics { heading() })
                    WatchLabel("${menu.focus + 1} / ${menu.labels.size}", 11, TvColors.Apricot, 650)
                }
                LazyColumn(Modifier.weight(1f), state = list, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    itemsIndexed(menu.labels) { i, label ->
                        val focused = i == menu.focus
                        val checked = i == menu.checked
                        val shape = RoundedCornerShape(if (focused) 17.dp else 9.dp)
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 42.dp)
                                .then(if (focused) Modifier.border(2.dp, TvColors.Ring, shape) else Modifier)
                                .padding(3.dp).clip(shape)
                                .background(if (focused) TvColors.Selected else TvColors.Surface2)
                                .watchTarget(label, focused) { select(i) }.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            WatchLabel(label, 13, if (focused) TvColors.Text else TvColors.Secondary,
                                if (checked) 700 else 600, Modifier.weight(1f), lines = 2)
                            if (checked) WatchLabel("✓", 15, TvColors.Apricot, 700, Modifier.padding(start = 8.dp))
                            else if (focused && (menu.kind == WatchButton.MORE || menu.kind == WatchButton.SETTINGS)) {
                                WatchLabel("OK", 10, TvColors.Apricot, 700, Modifier.padding(start = 8.dp))
                            }
                        }
                    }
                }
                WatchLabel("↑ ↓  Move      OK  Select      Back  Return", 11, TvColors.Secondary, 550,
                    Modifier.padding(start = 8.dp, top = 12.dp, bottom = 3.dp))
            }
        }
    }
}
