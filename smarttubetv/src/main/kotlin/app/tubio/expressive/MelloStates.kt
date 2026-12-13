package app.tubio.expressive

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** What a screen tells the viewer when it has no cards to show. Pure, so it is unit tested. */
enum class MelloStatus { Loading, Empty, Offline, Failed, Locked }

internal fun melloStatus(loading: Boolean, failed: Boolean, locked: Boolean, online: Boolean): MelloStatus = when {
    locked -> MelloStatus.Locked
    loading -> MelloStatus.Loading
    !online -> MelloStatus.Offline
    failed -> MelloStatus.Failed
    else -> MelloStatus.Empty
}

/** One sentence and one OK action for every empty state. The action is always reachable with OK. */
internal fun melloStatusCopy(status: MelloStatus, subject: String): Pair<String, String?> = when (status) {
    MelloStatus.Loading -> "Loading $subject…" to null
    MelloStatus.Offline -> "You’re offline. Check the TV’s connection." to "Retry"
    MelloStatus.Failed -> "Couldn’t load $subject." to "Retry"
    MelloStatus.Empty -> "Nothing here yet." to "Refresh"
    MelloStatus.Locked -> "Open classic $subject to continue." to "Open"
}

/** Network state is read on demand (an OK press or a failed load), never polled. */
internal fun isOnline(context: Context): Boolean {
    val cm = context.getSystemService(ConnectivityManager::class.java) ?: return true
    return try {
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    } catch (_: SecurityException) {
        true
    }
}

/**
 * A lightweight Material 3 Expressive loader: one 48-point path that morphs between a
 * scalloped "cookie" and a circle while it turns. The animation is read only in the draw
 * phase, so it never recomposes or remeasures its parent. Reduced motion draws one still shape.
 */
@Composable
internal fun MelloLoader(size: Dp = 28.dp, color: Color = TvColors.Apricot, modifier: Modifier = Modifier) {
    val animate = remember { MelloMotion.animate() }
    val morph: State<Float>
    val turn: State<Float>
    if (animate) {
        val transition = rememberInfiniteTransition(label = "Mello loader")
        morph = transition.animateFloat(0f, 1f, infiniteRepeatable(tween(650, easing = homeEase), RepeatMode.Reverse), label = "morph")
        turn = transition.animateFloat(0f, 360f, infiniteRepeatable(tween(2600, easing = LinearEasing)), label = "turn")
    } else {
        morph = remember { androidx.compose.runtime.mutableFloatStateOf(.6f) }
        turn = remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    }
    val path = remember { Path() }
    Canvas(modifier.size(size).semantics { contentDescription = "Loading" }) {
        val radius = this.size.minDimension / 2f
        val lobes = 7
        val depth = .14f * (1f - morph.value)
        path.reset()
        val steps = 48
        for (i in 0..steps) {
            val a = 2.0 * PI * i / steps
            val r = radius * (1f - depth + depth * cos(lobes * a).toFloat()) * (.86f + .14f * morph.value)
            val x = center.x + r * cos(a).toFloat()
            val y = center.y + r * sin(a).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        rotate(turn.value) { drawPath(path, color) }
    }
}

@Composable
internal fun MelloLoadingRow(label: String, modifier: Modifier = Modifier, fontSize: TextUnit = 15.sp) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        MelloLoader(22.dp)
        Text(label, color = TvColors.Secondary, fontSize = fontSize)
    }
}
