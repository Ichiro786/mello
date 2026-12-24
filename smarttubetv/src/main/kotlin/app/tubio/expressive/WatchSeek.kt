package app.tubio.expressive

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** A second press within this window turns a seek into the pill-only gesture. */
internal const val DOUBLE_TAP_MS = 350L
/** While the pill is on screen, further presses keep adding to it. */
internal const val PILL_CHAIN_MS = 800L
/** Taps closer together than this end in one player seek. */
internal const val CHAIN_COMMIT_MS = 500L

/**
 * The only feedback for a quick seek on a hidden overlay. [pillOnly] is false for a lone first press,
 * which still opens the seek bar afterwards.
 */
internal data class SeekPill(
    val forward: Boolean, val seconds: Int, val pillOnly: Boolean, val at: Long, val serial: Int
) {
    val label: String get() = (if (forward) "+" else "−") + seconds + "s"
}

/** Pure, unit tested. */
internal fun nextSeekPill(previous: SeekPill?, forward: Boolean, now: Long): SeekPill {
    val chained = previous != null &&
        now - previous.at <= (if (previous.pillOnly) PILL_CHAIN_MS else DOUBLE_TAP_MS)
    val seconds = if (chained && previous.forward == forward) previous.seconds + 10 else 10
    return SeekPill(forward, seconds, pillOnly = chained, at = now, serial = (previous?.serial ?: 0) + 1)
}

/** Small, on the side that was pressed. Everything animates in layer and draw scopes. */
@Composable
internal fun WatchSeekPill(pill: SeekPill, animate: Boolean) {
    val progress = remember { Animatable(1f) }
    val fade = remember { Animatable(1f) }
    LaunchedEffect(pill.serial) {
        fade.snapTo(1f)
        if (!animate) return@LaunchedEffect
        progress.snapTo(0f)
        progress.animateTo(1f, MelloSprings.focus(true))
        delay(PILL_CHAIN_MS - 320)
        fade.animateTo(0f, MelloSprings.panel(true))
    }
    Box(Modifier.fillMaxSize().padding(horizontal = 72.dp),
        contentAlignment = if (pill.forward) Alignment.CenterEnd else Alignment.CenterStart) {
        Row(
            Modifier.graphicsLayer {
                val scale = .9f + .1f * progress.value
                scaleX = scale
                scaleY = scale
                alpha = fade.value.coerceIn(0f, 1f)
                compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
            }.background(Color.Black.copy(alpha = .72f), RoundedCornerShape(30.dp))
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Canvas(Modifier.size(30.dp, 22.dp)) {
                // Two chevrons sweeping in the direction of travel.
                val direction = if (pill.forward) 1f else -1f
                val shift = (1f - progress.value) * -8.dp.toPx() * direction
                val half = size.height * .36f
                for (step in 0..1) {
                    val tip = center.x + shift + direction * (step * 9.dp.toPx() - 1.dp.toPx())
                    val tail = tip - direction * 7.dp.toPx()
                    val color = TvColors.Ring.copy(alpha = if (step == 0) .55f else 1f)
                    drawLine(color, Offset(tail, center.y - half), Offset(tip, center.y), 3.dp.toPx(), StrokeCap.Round)
                    drawLine(color, Offset(tip, center.y), Offset(tail, center.y + half), 3.dp.toPx(), StrokeCap.Round)
                }
            }
            WatchLabel(pill.label, 18, TvColors.Ring, 700)
        }
    }
}
