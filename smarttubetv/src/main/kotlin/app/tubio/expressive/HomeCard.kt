package app.tubio.expressive

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.snap
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex

internal val homeEase = CubicBezierEasing(.05f, .7f, .1f, 1f)

private fun State<Float>.focusRadius(): Dp = (8f + value * 6f).dp

internal fun Modifier.homeRing(active: Boolean, radius: Dp, gap: Dp = 2.dp, morph: State<Float>? = null): Modifier =
    if (!active) this else drawBehind {
        val d = gap.toPx() + 1.dp.toPx()
        drawRoundRect(
            color = TvColors.Ring,
            topLeft = Offset(-d, -d),
            size = Size(size.width + 2 * d, size.height + 2 * d),
            cornerRadius = CornerRadius((morph?.focusRadius() ?: radius).toPx() + d),
            style = Stroke(2.dp.toPx())
        )
    }

/** The shelf is the hardware focus target, but each tile has a named accessibility action. */
@Composable
internal fun Modifier.homeAction(name: String, active: Boolean, onOpen: () -> Unit): Modifier {
    val latest by rememberUpdatedState(onOpen)
    return clearAndSetSemantics {
        role = Role.Button
        focused = active
        contentDescription = name
        onClick { latest(); true }
    }.pointerInput(Unit) { detectTapGestures(onTap = { latest() }) }
}

/** Geometry is fixed across focus states; lift never changes a sibling's position. */
@Composable
internal fun HomeCard(
    tile: HomeTile, compact: Boolean, active: Boolean, reduced: Boolean, lean: Boolean, previewAllowed: Boolean, onOpen: () -> Unit
) {
    // Read the animation only in draw/layer callbacks: no per-frame text formatting,
    // recomposition of the card, or remeasurement of its title while the image lifts.
    val amount = animateFloatAsState(
        if (active) 1f else 0f,
        if (reduced) snap() else spring(dampingRatio = .84f, stiffness = 620f),
        label = "Home focus"
    )
    val preview = LocalPreview.current
    if (active) DisposableEffect(tile) { onDispose { preview?.forgetCard(tile) } }
    val corner = if (active) 14.dp else 8.dp
    val morph = if (lean || reduced) null else amount
    val fixedShape = remember(corner) { RoundedCornerShape(corner) }
    val title = tile.title
    val subtitle = remember(tile, compact) { tile.subtitle(compact) }
    val live = tile.live
    val duration = remember(tile) { tile.duration() }
    val progress = tile.progress
    val description = remember(title, subtitle, duration) {
        listOf(title, subtitle, duration).filter { it.isNotEmpty() }.joinToString(", ")
    }
    Column(
        Modifier.width(if (compact) 150.dp else 192.dp)
            .zIndex(if (active) 1f else 0f)
            .homeAction(description, active, onOpen)
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(16 / 9f)
                .then(if (active) Modifier.onGloballyPositioned { preview?.rememberCard(it.boundsInWindow(), tile) } else Modifier)
                .graphicsLayer {
                    val lift = if (reduced) 1f else 1f + amount.value * .05f
                    scaleX = lift
                    scaleY = lift
                }
                .homeRing(active, corner, morph = morph)
                .graphicsLayer {
                    clip = true
                    shape = if (morph != null) RoundedCornerShape(morph.focusRadius()) else fixedShape
                }
        ) {
            TvArtwork(tile.thumbnail, Modifier.fillMaxSize())
            if (active && previewAllowed && !live && !tile.upcoming && !tile.videoId.isNullOrBlank()) {
                PreviewSurface(tile.videoId) { active && previewAllowed }
            }
            if (live || duration.isNotBlank()) {
                Text(
                    if (live) "● LIVE" else duration,
                    color = if (live) TvColors.Background else TvColors.Text,
                    fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(if (live) Alignment.TopStart else Alignment.BottomEnd)
                        .padding(6.dp)
                        .background(if (live) TvColors.Coral else Color(0xc9000000), RoundedCornerShape(5.dp))
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                )
            }
            if (!live && progress > 0f) {
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp).background(Color(0x59ffffff))) {
                    Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(TvColors.Coral))
                }
            }
        }
        Spacer(Modifier.height(if (compact) 6.dp else 12.dp))
        Column(Modifier.fillMaxWidth()
            .then(if (active && !reduced) Modifier.offset(y = 2.dp) else Modifier)
            .drawBehind {
                if (active) {
                    val x = if (compact) 8.dp.toPx() else 12.dp.toPx()
                    val y = if (compact) 3.dp.toPx() else 5.dp.toPx()
                    drawRoundRect(TvColors.Surface3, Offset(-x, -y),
                        Size(size.width + 2 * x, size.height + 2 * y), CornerRadius(11.dp.toPx()))
                }
            }) {
            Text(
                title, color = if (active) Color.White else TvColors.Text,
                fontWeight = if (lean) FontWeight.SemiBold else if (active) FontWeight.Bold else FontWeight.Medium,
                fontSize = if (compact) 11.sp else if (lean) 12.5.sp else if (active) 13.sp else 12.sp,
                lineHeight = if (compact) 14.sp else 16.sp,
                minLines = if (compact) 1 else 2,
                maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis
            )
            Text(subtitle, color = if (active) TvColors.Secondary else TvColors.Muted,
                fontSize = 10.sp, lineHeight = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
