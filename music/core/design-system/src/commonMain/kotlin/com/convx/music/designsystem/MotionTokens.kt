package com.convx.music.designsystem

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.unit.IntOffset
import kotlin.math.exp

/** Shared timing and curves for Convx navigation, artwork morphs, and selection motion. */
object MotionTokens {
    const val ArtworkMillis = 350
    const val SharedArtworkMillis = 500
    const val PushMillis = 260
    const val PageEnterMillis = 300
    const val PageExitMillis = 220
    const val AppearExitMillis = 400
    const val SwapEnterMillis = 200
    const val SwapExitMillis = 160
    const val SwapInitialScale = 0.3f
    const val PlayerMorphEnterMillis = 340
    const val PlayerMorphExitMillis = 260
    const val PlayerMorphStiffness = 950f
    const val PlayerSheetStiffness = 360f
    const val PlayerSheetLandingDamping = 0.72f
    const val PlayerLandingDamping = 0.5f
    const val PlayerLandingStiffness = 140f
    const val PlayerLandingMaxDipDp = 22f
    const val PlayerLandingSquash = 0.14f
    const val PlayerLandingSpread = 0.04f
    const val SelectStiffness = 750f
    const val SelectDamping = 0.76f
    const val PressStiffness = 1220f
    const val PressDamping = 0.75f
    const val AppearStiffness = 450f
    const val AppearDamping = Spring.DampingRatioNoBouncy
    const val TabMorphStiffness = 380f
    const val TabMorphDamping = 0.85f
    const val TabPuckStiffness = 380f
    const val TabPuckDamping = 0.6f
    const val TvFocusStiffness = 420f
    const val TvFocusDamping = 0.8f
    const val TvFocusAlphaStiffness = 500f
    const val TvFocusAlphaDamping = 0.9f
    const val PushParallax = 0.30f
    const val PushDimAlpha = 0.85f

    const val PushBezierX1 = 0.32f
    const val PushBezierY1 = 0.72f
    const val PushBezierX2 = 0f
    const val PushBezierY2 = 1f

    private const val ArtworkEndpoint = 9f
    private val ArtworkNormalization = 1f / (1f - (1f + ArtworkEndpoint) * exp(-ArtworkEndpoint))
    private val ArtworkEasing: Easing = Easing(::artworkProgress)
    val PushEasing: Easing = CubicBezierEasing(PushBezierX1, PushBezierY1, PushBezierX2, PushBezierY2)
    val PlayerMorphEasing: Easing = CubicBezierEasing(0.3f, 0.5f, 0.4f, 1f)
    val SwapEasing: Easing = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)

    fun <T> artwork(): FiniteAnimationSpec<T> = tween(ArtworkMillis, easing = ArtworkEasing)

    fun <T> sharedArtwork(): FiniteAnimationSpec<T> = tween(SharedArtworkMillis, easing = ArtworkEasing)

    fun <T> push(): FiniteAnimationSpec<T> = tween(PushMillis, easing = PushEasing)

    fun <T> select(): FiniteAnimationSpec<T> = spring(
        dampingRatio = SelectDamping,
        stiffness = SelectStiffness,
    )

    fun <T> press(): FiniteAnimationSpec<T> = spring(
        dampingRatio = PressDamping,
        stiffness = PressStiffness,
    )

    fun <T> appear(): FiniteAnimationSpec<T> = spring(
        dampingRatio = AppearDamping,
        stiffness = AppearStiffness,
    )

    fun <T> appearExit(): FiniteAnimationSpec<T> = tween(AppearExitMillis, easing = PushEasing)

    fun <T> swapEnter(): FiniteAnimationSpec<T> = tween(SwapEnterMillis, easing = SwapEasing)

    fun <T> swapExit(): FiniteAnimationSpec<T> = tween(SwapExitMillis, easing = SwapEasing)

    fun <T> tvFocusScale(): FiniteAnimationSpec<T> = spring(
        dampingRatio = TvFocusDamping,
        stiffness = TvFocusStiffness,
    )

    fun <T> tvFocusAlpha(): FiniteAnimationSpec<T> = spring(
        dampingRatio = TvFocusAlphaDamping,
        stiffness = TvFocusAlphaStiffness,
    )

    fun <T> playerMorph(): FiniteAnimationSpec<T> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = PlayerMorphStiffness,
    )

    fun <T> playerMorphEnter(): FiniteAnimationSpec<T> =
        tween(PlayerMorphEnterMillis, easing = PlayerMorphEasing)

    fun <T> playerMorphExit(): FiniteAnimationSpec<T> =
        tween(PlayerMorphExitMillis, easing = PlayerMorphEasing)

    fun <T> playerSheetOpen(): FiniteAnimationSpec<T> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = PlayerSheetStiffness,
    )

    fun <T> playerSheetClose(landing: Boolean = false): FiniteAnimationSpec<T> = spring(
        dampingRatio = if (landing) PlayerSheetLandingDamping else Spring.DampingRatioNoBouncy,
        stiffness = PlayerSheetStiffness,
    )

    fun collectionPush(): FiniteAnimationSpec<IntOffset> = spring(
        dampingRatio = 1f,
        stiffness = 380f,
        visibilityThreshold = IntOffset(1, 1),
    )

    fun <T> tabMorph(): FiniteAnimationSpec<T> = spring(
        dampingRatio = TabMorphDamping,
        stiffness = TabMorphStiffness,
    )

    fun <T> tabPuck(): FiniteAnimationSpec<T> = spring(
        dampingRatio = TabPuckDamping,
        stiffness = TabPuckStiffness,
    )

    fun parallaxOffset(fullWidth: Int): Int = -(fullWidth * PushParallax).toInt()

    fun artworkProgress(fraction: Float): Float {
        if (!fraction.isFinite()) return 1f
        if (fraction <= 0f) return 0f
        if (fraction >= 1f) return 1f
        val position = ArtworkEndpoint * fraction
        return (1f - (1f + position) * exp(-position)) * ArtworkNormalization
    }
}
