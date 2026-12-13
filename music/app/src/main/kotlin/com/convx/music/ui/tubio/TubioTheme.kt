/**
 * Tubio Music (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.convx.music.ui.tubio

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Tubio Desktop's tokens (tokens.css, tv.css): solid translucent glass, no blur, no accent colour. */
@Immutable
data class TubioColors(
    val canvas: Color = Color(0xFF050505),
    val card: Color = Color(0xFF121318),
    val skeleton: Color = Color(0xFF181A20),
    val glassTop: Color = Color(0xF030323A),
    val glassBottom: Color = Color(0xF01E1F25),
) {
    val glass: Brush get() = Brush.linearGradient(listOf(glassTop, glassBottom))
    val rim = Color(0x29FFFFFF)
    val textPrimary = Color(0xFFF5F5F7)
    val textSecondary = Color(0x9EF5F5F7)
    val textMuted = Color(0x6BF5F5F7)
    val onWhite = Color(0xFF0C0D10)
    val pillWhite = Color(0xFFF5F5F7)
    val liked = Color(0xFFFF6B8B)

    companion object {
        private const val GRAPHITE_BACKGROUND = 0xFF0B0B0D.toInt()

        /**
         * Graphite (Tubio's default) uses the desktop colours as they are. Any other Tubio colour
         * scheme keeps its own background and glass, so the setting still applies to music.
         */
        fun fromPalette(palette: IntArray?): TubioColors {
            if (palette == null || palette.size < 2 || palette[0] == GRAPHITE_BACKGROUND) return TubioColors()
            val glass = Color(palette[1]).copy(alpha = 0.94f)
            return TubioColors(canvas = Color(palette[0]), glassTop = glass, glassBottom = glass)
        }
    }
}

val LocalTubioColors = staticCompositionLocalOf { TubioColors() }

/** The desktop layout is drawn on a 1280x720 grid; one dp here is one CSS pixel there. */
const val DESIGN_WIDTH = 1280f

/** Left edge of page content: rail margin + rail + gutter (--page-x). */
val PAGE_START = 116.dp
val PAGE_END = 124.dp

@Composable
fun TubioDesignScale(colors: TubioColors, content: @Composable () -> Unit) {
    val metrics = LocalContext.current.resources.displayMetrics
    val widthPx = maxOf(metrics.widthPixels, metrics.heightPixels)
    CompositionLocalProvider(
        LocalDensity provides Density(widthPx / DESIGN_WIDTH, 1f),
        LocalTubioColors provides colors,
        content = content,
    )
}

fun tubioText(size: Float, weight: FontWeight = FontWeight.Normal, spacing: Float = 0f): TextStyle =
    TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = weight,
        fontSize = size.sp,
        lineHeight = (size * 1.32f).sp,
        letterSpacing = spacing.sp,
        platformStyle = PlatformTextStyle(includeFontPadding = false),
    )
