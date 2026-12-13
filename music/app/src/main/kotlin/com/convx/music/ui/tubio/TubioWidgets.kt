/**
 * Tubio Music (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.convx.music.ui.tubio

import android.graphics.Bitmap
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.transformations
import coil3.size.Size
import coil3.transform.Transformation
import com.convx.music.ui.utils.resize

private val iconCache = HashMap<TubioIcon, List<Path>>()

private fun TubioIcon.compose(): List<Path> =
    iconCache.getOrPut(this) { paths.map { PathParser().parsePathString(it).toPath() } }

@Composable
fun TubioGlyph(icon: TubioIcon, size: Dp, tint: Color, filled: Boolean = false, stroke: Float = 2f) {
    val paths = remember(icon) { icon.compose() }
    Canvas(Modifier.size(size)) {
        val factor = this.size.width / 24f
        scale(factor, factor, pivot = androidx.compose.ui.geometry.Offset.Zero) {
            paths.forEach { path ->
                if (filled) drawPath(path, tint, style = Fill)
                if (stroke > 0f) {
                    drawPath(path, tint, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
        }
    }
}

@Composable
fun TText(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = LocalTubioColors.current.textPrimary,
    maxLines: Int = 1,
    align: TextAlign? = null,
) {
    Text(
        text = text,
        style = style,
        color = color,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        textAlign = align,
        modifier = modifier,
    )
}

/** Solid translucent fill with the 1px rim (.glass-surface on TV). */
@Composable
fun Modifier.glass(shape: Shape): Modifier {
    val colors = LocalTubioColors.current
    return clip(shape).background(colors.glass).border(1.dp, colors.rim, shape)
}

/** A pill button: glass by default, solid white when [selected]. */
@Composable
fun TubioPill(
    text: String,
    modifier: Modifier = Modifier,
    icon: TubioIcon? = null,
    selected: Boolean = false,
    height: Dp = 34.dp,
    padding: Dp = 15.dp,
    textSize: Float = 13f,
    iconFilled: Boolean = false,
    key: String? = null,
    isDefault: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = LocalTubioColors.current
    val shape = CircleShape
    val content = if (selected) colors.onWhite else colors.textPrimary
    Row(
        modifier
            .tubioFocusable(radius = height, key = key, isDefault = isDefault, onClick = onClick)
            .height(height)
            .then(if (selected) Modifier.clip(shape).background(colors.pillWhite) else Modifier.glass(shape))
            .padding(horizontal = padding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        if (icon != null) TubioGlyph(icon, 15.dp, content, filled = iconFilled, stroke = if (iconFilled) 0f else 2f)
        TText(text, tubioText(textSize, if (selected) FontWeight.SemiBold else FontWeight.Medium), color = content)
    }
}

@Composable
fun TubioCircle(
    icon: TubioIcon,
    modifier: Modifier = Modifier,
    size: Dp = 46.dp,
    iconSize: Dp = 17.dp,
    tint: Color = LocalTubioColors.current.textPrimary,
    filled: Boolean = false,
    fill: Color? = null,
    key: String? = null,
    onClick: () -> Unit,
) {
    Box(
        modifier
            .tubioFocusable(radius = size, key = key, onClick = onClick)
            .size(size)
            .then(if (fill == null) Modifier.glass(CircleShape) else Modifier.clip(CircleShape).background(fill)),
        contentAlignment = Alignment.Center,
    ) {
        TubioGlyph(icon, iconSize, tint, filled = filled)
    }
}

/** Artwork at the size it is shown, so lists never decode full covers. */
@Composable
fun TubioArt(
    url: String?,
    width: Dp,
    height: Dp = width,
    radius: Dp = 12.dp,
    modifier: Modifier = Modifier,
    placeholder: TubioIcon = TubioIcon.Music,
) {
    val colors = LocalTubioColors.current
    val context = LocalContext.current
    val density = LocalDensity.current
    val widthPx = with(density) { width.roundToPx() }
    val heightPx = with(density) { height.roundToPx() }
    var failed by remember(url) { mutableStateOf(url.isNullOrBlank()) }
    Box(
        modifier.size(width, height).clip(RoundedCornerShape(radius)).background(colors.card),
        contentAlignment = Alignment.Center,
    ) {
        if (failed) {
            TubioGlyph(placeholder, minOf(width, height) * 0.3f, colors.textMuted)
        } else {
            val request = remember(url, widthPx, heightPx) {
                ImageRequest.Builder(context)
                    .data(url!!.resize(widthPx, heightPx))
                    .size(widthPx, heightPx)
                    .build()
            }
            val loader = LocalTubioActions.current.repository.artwork(context) ?: return@Box
            AsyncImage(
                imageLoader = loader,
                model = request,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                onError = { failed = true },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** One-time box blur of a thumbnail-sized bitmap: the soft backdrop without any runtime blur. */
private object SoftBlur : Transformation() {
    override val cacheKey = "tubio-soft-blur"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        val w = input.width
        val h = input.height
        val pixels = IntArray(w * h)
        val scratch = IntArray(pixels.size)
        input.getPixels(pixels, 0, w, 0, 0, w, h)
        repeat(3) {
            pass(pixels, scratch, w, h, horizontal = true)
            pass(scratch, pixels, w, h, horizontal = false)
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    // Slide the same 7-tap clamped window instead of fetching all 7 pixels per output.
    private fun pass(src: IntArray, out: IntArray, w: Int, h: Int, horizontal: Boolean) {
        val length = if (horizontal) w else h
        val count = if (horizontal) h else w
        val stride = if (horizontal) 1 else w
        for (line in 0 until count) {
            val base = if (horizontal) line * w else line
            var r = 0
            var g = 0
            var b = 0
            for (d in -3..3) {
                val pixel = src[base + d.coerceIn(0, length - 1) * stride]
                r += (pixel ushr 16) and 255
                g += (pixel ushr 8) and 255
                b += pixel and 255
            }
            for (i in 0 until length) {
                out[base + i * stride] = (0xFF shl 24) or ((r / 7) shl 16) or ((g / 7) shl 8) or (b / 7)
                if (i == length - 1) break
                val old = src[base + (i - 3).coerceAtLeast(0) * stride]
                val next = src[base + (i + 4).coerceAtMost(length - 1) * stride]
                r += ((next ushr 16) and 255) - ((old ushr 16) and 255)
                g += ((next ushr 8) and 255) - ((old ushr 8) and 255)
                b += (next and 255) - (old and 255)
            }
        }
    }
}

@Composable
fun TubioBackdrop(
    url: String?,
    alpha: Float,
    scrim: List<Color>,
    modifier: Modifier = Modifier,
    saturation: Float = 1.4f,
) {
    val context = LocalContext.current
    Box(modifier) {
        if (!url.isNullOrBlank()) {
            val request = remember(url) {
                ImageRequest.Builder(context)
                    .data(url.resize(120, 120))
                    .size(48, 48)
                    .allowHardware(false)
                    .transformations(SoftBlur)
                    .build()
            }
            val filter = remember(saturation) {
                ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(saturation) })
            }
            val loader = LocalTubioActions.current.repository.artwork(context) ?: return@Box
            AsyncImage(
                imageLoader = loader,
                model = request,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                colorFilter = filter,
                alpha = alpha,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(scrim)))
    }
}

@Composable
fun TubioSpinner(size: Dp = 18.dp) {
    val angle by rememberInfiniteTransition(label = "spin").animateFloat(
        0f,
        360f,
        infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Restart),
        label = "angle",
    )
    Box(Modifier.graphicsLayer { rotationZ = angle }) { TubioGlyph(TubioIcon.Album, size, LocalTubioColors.current.textSecondary) }
}

@Composable
fun TubioStatus(text: String, loading: Boolean = false, modifier: Modifier = Modifier) {
    Row(
        modifier.padding(start = PAGE_START, end = PAGE_END, top = 24.dp, bottom = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (loading) TubioSpinner()
        TText(text, tubioText(14f), color = LocalTubioColors.current.textSecondary, maxLines = 3)
    }
}

@Composable
fun TubioSkeletonRow() {
    val colors = LocalTubioColors.current
    Row(
        Modifier.padding(start = PAGE_START, top = 20.dp, bottom = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        repeat(6) { Box(Modifier.width(176.dp).height(176.dp).clip(RoundedCornerShape(12.dp)).background(colors.skeleton)) }
    }
}
