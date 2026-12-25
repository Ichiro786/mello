package app.tubio.expressive

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateTo
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlin.math.sign

/**
 * The one motion vocabulary. Springs start moving on the first frame after a key (no tween ramp or delay)
 * and settle; values are only read in graphicsLayer and draw blocks, so nothing is remeasured per frame.
 */
internal object MelloSprings {
    /** Focus lift: quick, with a small overshoot. */
    fun focus(animate: Boolean): AnimationSpec<Float> =
        if (animate) spring(dampingRatio = .8f, stiffness = 900f, visibilityThreshold = .002f) else snap()

    /** Panels and sheets: no overshoot, so text never wobbles. */
    fun panel(animate: Boolean): AnimationSpec<Float> =
        if (animate) spring(dampingRatio = 1f, stiffness = 700f, visibilityThreshold = .002f) else snap()

    val scrollStiffness: Float get() = if (MelloDevice.low) 760f else 500f
}

/**
 * D-pad scrolling that keeps its speed when the next press retargets it. A plain animateScrollBy restarted
 * per key starts from rest each time, which reads as input lag when the viewer taps quickly.
 */
internal class Glide {
    private var velocity = 0f

    suspend fun by(list: LazyListState, distance: Float, stiffness: Float = MelloSprings.scrollStiffness) {
        if (distance == 0f) return
        // Momentum only carries forward; a reversal starts from rest instead of drifting the old way first.
        val start = if (velocity.sign == distance.sign) velocity else 0f
        var travelled = 0f
        list.scroll {
            AnimationState(0f, start).animateTo(distance, spring(1f, stiffness, visibilityThreshold = .5f)) {
                travelled += scrollBy(value - travelled)
                this@Glide.velocity = this.velocity
            }
            // Only reached when the glide finished; a cancelled one keeps its velocity for the next key.
            this@Glide.velocity = 0f
        }
    }

    /** A held key jumps; the next single press must not inherit stale momentum. */
    suspend fun jump(list: LazyListState, distance: Float) {
        velocity = 0f
        list.scrollBy(distance)
    }
}

@Composable
internal fun rememberGlide(list: LazyListState): Glide = remember(list) { Glide() }
