package app.tubio.expressive

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform

/** Page 12's category illustrations are vector art, not a screenshot or network placeholders. */
internal enum class MoreGlyph {
    Shorts, Live, Gaming, Podcasts, Learning, Sports, Trending, Settings,
    Playback, Appearance, SponsorBlock, Accessibility, Account, About, Chevron, ChevronLeft,
}

@Composable
internal fun MoreIcon(glyph: MoreGlyph, tint: Color, modifier: Modifier) {
    Canvas(modifier) {
        withTransform({ scale(size.width / 24f, size.height / 24f, Offset.Zero) }) {
            val pen = Stroke(1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            fun line(vararg p: Float) {
                drawPath(polygon(*p, closed = false), tint, style = pen)
            }
            fun circle(x: Float, y: Float, r: Float) = drawCircle(tint, r, Offset(x, y), style = pen)
            fun arc(x: Float, y: Float, r: Float, start: Float, sweep: Float) =
                drawArc(tint, start, sweep, false, Offset(x - r, y - r), Size(r * 2, r * 2), style = pen)
            when (glyph) {
                MoreGlyph.Shorts -> {
                    drawRoundRect(tint, Offset(6.5f, 2f), Size(11f, 20f), CornerRadius(3f), style = pen)
                    drawPath(polygon(10f, 8f, 15f, 12f, 10f, 16f), tint)
                }
                MoreGlyph.Live -> {
                    circle(12f, 12f, 1.8f)
                    for (r in listOf(6f, 10f)) {
                        arc(12f, 12f, r, -45f, 90f)
                        arc(12f, 12f, r, 135f, 90f)
                    }
                }
                MoreGlyph.Gaming -> {
                    drawPath(Path().apply {
                        moveTo(8f, 7f); lineTo(16f, 7f)
                        cubicTo(20f, 7f, 21f, 11f, 22f, 17f)
                        cubicTo(22f, 21f, 19f, 20f, 16f, 16f)
                        lineTo(8f, 16f); cubicTo(5f, 20f, 2f, 21f, 2f, 17f)
                        cubicTo(3f, 11f, 4f, 7f, 8f, 7f); close()
                    }, tint, style = pen)
                    line(6f, 11.5f, 10f, 11.5f); line(8f, 9.5f, 8f, 13.5f)
                    drawCircle(tint, 1f, Offset(15f, 12.5f))
                    drawCircle(tint, 1f, Offset(18f, 10.5f))
                }
                MoreGlyph.Podcasts -> {
                    arc(12f, 10f, 5.5f, 136f, 268f); arc(12f, 10f, 2.6f, 145f, 250f)
                    line(12f, 10f, 12f, 21f)
                }
                MoreGlyph.Learning -> {
                    line(2f, 9f, 12f, 4f, 22f, 9f, 12f, 14f, 2f, 9f)
                    line(6f, 11f, 6f, 16f, 12f, 19f, 18f, 16f, 18f, 11f)
                }
                MoreGlyph.Sports -> {
                    circle(12f, 12f, 9f); line(3f, 12f, 21f, 12f); line(12f, 3f, 12f, 21f)
                }
                MoreGlyph.Trending -> {
                    line(3f, 17f, 9f, 11f, 13f, 15f, 21f, 7f); line(15f, 7f, 21f, 7f, 21f, 13f)
                }
                MoreGlyph.Settings -> {
                    circle(12f, 12f, 3.5f)
                    for (i in 0..7) {
                        withTransform({ rotate(i * 45f, Offset(12f, 12f)) }) { line(12f, 2f, 12f, 5f) }
                    }
                }
                MoreGlyph.Playback -> {
                    circle(12f, 12f, 9f); line(10f, 8f, 16f, 12f, 10f, 16f, 10f, 8f)
                }
                MoreGlyph.Appearance -> {
                    drawPath(Path().apply {
                        moveTo(12f, 21f); cubicTo(0f, 21f, 0f, 3f, 12f, 3f)
                        cubicTo(22f, 3f, 24f, 14f, 16f, 13f)
                        cubicTo(9f, 12f, 18f, 21f, 12f, 21f); close()
                    }, tint, style = pen)
                    for (p in listOf(Offset(7f, 12f), Offset(10f, 8f), Offset(15f, 8f))) {
                        drawCircle(tint, 1.3f, p)
                    }
                }
                MoreGlyph.SponsorBlock -> {
                    line(12f, 3f, 19f, 6f, 18.5f, 14f, 16f, 18f, 12f, 21f, 8f, 18f, 5.5f, 14f, 5f, 6f, 12f, 3f)
                    line(9f, 12f, 11f, 14f, 16f, 9f)
                }
                MoreGlyph.Accessibility -> {
                    circle(12f, 5f, 2f); line(3f, 9f, 12f, 10f, 21f, 9f)
                    line(12f, 10f, 12f, 14f); line(8f, 21f, 12f, 14f, 16f, 21f)
                }
                MoreGlyph.Account -> { circle(12f, 7f, 4f); arc(12f, 21f, 8f, 180f, 180f) }
                MoreGlyph.About -> {
                    circle(12f, 12f, 9f); line(12f, 11f, 12f, 16f); drawCircle(tint, 1f, Offset(12f, 8f))
                }
                MoreGlyph.Chevron -> line(9f, 6f, 15f, 12f, 9f, 18f)
                MoreGlyph.ChevronLeft -> line(15f, 6f, 9f, 12f, 15f, 18f)
            }
        }
    }
}

private fun polygon(vararg p: Float, closed: Boolean = true) = Path().apply {
    moveTo(p[0], p[1])
    for (i in 2 until p.size step 2) lineTo(p[i], p[i + 1])
    if (closed) close()
}

@Composable
internal fun MoreArt(glyph: MoreGlyph, modifier: Modifier) {
    Canvas(modifier) {
        withTransform({ scale(size.width / 260f, size.height / 190f, Offset.Zero) }) {
            when (glyph) {
                MoreGlyph.Shorts -> shortsArt()
                MoreGlyph.Live -> liveArt()
                MoreGlyph.Gaming -> gamingArt()
                else -> Unit
            }
        }
    }
}

private fun DrawScope.shortsArt() {
    val ink = Color(0xFF1D1A2A)
    val terracotta = Color(0xFFC86B3F)
    drawRoundRect(ink, Offset(74f, 40f), Size(46f, 81f), CornerRadius(10f))
    drawCircle(Color(0xFFC28E05), 4f, Offset(82f, 50f))
    drawCircle(Color(0xFFAC2D43), 2.5f, Offset(99f, 48f))
    drawCircle(Color(0xFFB26508), 5f, Offset(112f, 55f))
    drawCircle(Color(0xFFC28E05), 3f, Offset(86f, 65f))
    drawOval(Color(0xFF303038), Offset(78f, 89f), Size(38f, 14f))
    drawOval(Color(0xFF46433F), Offset(81f, 89f), Size(32f, 10f))
    repeat(5) {
        drawRoundRect(if (it % 2 == 0) terracotta else Color(0xFFFFC65A),
            Offset(84f + 5f * it, 90f + 2f * (it % 2)), Size(4f, 2f), CornerRadius(1f))
    }
    repeat(2) {
        val x = 90f + 12f * it
        drawPath(Path().apply {
            moveTo(x, 88f); cubicTo(x + 2f, 81f, x - 2f, 80f, x + 1f, 73f)
        }, Color(0xFF777182), style = Stroke(1.3f))
    }
    drawRoundRect(
        Brush.verticalGradient(listOf(Color(0xFFF1E4CE), Color(0xFFB69B80)), 20f, 127f),
        Offset(128f, 20f), Size(60f, 107f), CornerRadius(13f),
    )
    drawOval(Color(0xFF403A3A), Offset(131f, 97f), Size(54f, 16f))
    drawOval(Color(0xFF655954), Offset(132f, 97f), Size(52f, 12f))
    drawPath(Path().apply {
        moveTo(152f, 67f); cubicTo(157f, 79f, 141f, 82f, 147f, 103f)
        lineTo(169f, 103f); cubicTo(175f, 82f, 159f, 79f, 164f, 67f); close()
    }, terracotta)
    drawOval(Color(0xFF93401F), Offset(152f, 65f), Size(13f, 3f))
    val hand = Color(0xFFE5B48D)
    drawPath(polygon(133f, 88f, 136f, 79f, 143f, 79f, 148f, 87f, 145f, 90f, 139f, 87f), hand)
    drawPath(polygon(171f, 88f, 176f, 81f, 182f, 82f, 185f, 92f, 179f, 90f, 173f, 93f), hand)
    drawRoundRect(Color(0xFF18769F), Offset(196f, 50f), Size(46f, 82f), CornerRadius(10f))
    drawRoundRect(Color(0xFF91D1F3), Offset(196f, 50f), Size(46f, 46f), CornerRadius(10f))
    drawRect(Color(0xFF91D1F3), Offset(196f, 82f), Size(46f, 11f))
    drawPath(polygon(196f, 92f, 203f, 91f, 226f, 93f, 242f, 91f, 242f, 96f, 196f, 96f), Color.White)
    drawRoundRect(Color(0xFFFFC858), Offset(205f, 104f), Size(28f, 4f), CornerRadius(2f))
    drawOval(Color(0xFFD59A58), Offset(212f, 96f), Size(15f, 8f))
    drawCircle(Color(0xFFD59A58), 3f, Offset(224f, 95f))
    drawCircle(ink, 1.3f, Offset(226f, 94f))
}

private fun DrawScope.liveArt() {
    val night = Color(0xFF081225)
    clipPath(Path().apply { addOval(androidx.compose.ui.geometry.Rect(110f, -20f, 290f, 160f)) }) {
        drawRect(Brush.verticalGradient(listOf(night, Color(0xFF123052)), 0f, 154f))
        val ribbon = Path().apply {
            moveTo(107f, 58f); cubicTo(185f, 78f, 189f, 0f, 271f, 23f)
        }
        for (width in listOf(54f, 43f, 30f, 20f, 12f)) {
            drawPath(ribbon, Color(0xFF25E68B).copy(alpha = 0.19f), style = Stroke(width))
        }
        drawPath(Path().apply {
            moveTo(113f, 61f); cubicTo(188f, 61f, 184f, 12f, 265f, 32f)
        }, Color(0x887C77ED), style = Stroke(12f))
        drawPath(polygon(105f, 105f, 130f, 95f, 143f, 103f, 159f, 100f, 170f, 103f,
            181f, 95f, 193f, 98f, 205f, 108f, 215f, 100f, 226f, 104f, 245f, 119f,
            263f, 120f, 262f, 161f, 105f, 161f), Color(0xFF1D2A39))
        drawPath(polygon(118f, 120f, 150f, 122f, 175f, 132f, 190f, 128f, 201f, 136f,
            215f, 130f, 227f, 136f, 243f, 132f, 260f, 128f, 260f, 161f, 118f, 161f),
            Color(0xFFE6F0F7))
        for (x in listOf(166f, 177f, 221f, 236f)) {
            drawPath(polygon(x - 5f, 153f, x, 128f, x + 5f, 153f), night)
        }
        drawCircle(Color.White, .6f, Offset(191f, 10f))
    }
}

private fun DrawScope.gamingArt() {
    val sky = Color(0xFF9FDBFA)
    clipPath(Path().apply {
        addRoundRect(androidx.compose.ui.geometry.RoundRect(115f, 15f, 245f, 88f, 13f, 13f))
    }) {
        drawRect(Color(0xFF65B841))
        repeat(20) { x ->
            repeat(9) { y ->
                if ((x + y) % 2 == 0) drawRect(Color(0xFF77C653), Offset(115f + x * 7f, 15f + y * 7f), Size(7f, 7f))
            }
        }
        drawRect(Color(0xFFEDD899), Offset(115f, 78f), Size(130f, 12f))
        drawRect(ColourBlue, Offset(115f, 72f), Size(130f, 8f))
        drawRect(Color(0xFFDB805D), Offset(135f, 34f), Size(30f, 24f))
        drawPath(polygon(131f, 35f, 151f, 21f, 171f, 35f), Color(0xFF8F3E2B))
        drawRect(sky, Offset(139f, 41f), Size(7f, 7f))
        drawRect(sky, Offset(158f, 41f), Size(7f, 7f))
        drawRect(Color(0xFF663C2C), Offset(146f, 47f), Size(8f, 12f))
        repeat(6) { x ->
            repeat(3) { y ->
                val p = Offset(186f + x * 7f, 53f + y * 6f)
                drawRect(Color(0xFF7A4620), p, Size(6f, 5f))
                drawRect(Color(0xFFF8C544), p + Offset(1f, 1f), Size(2f, 2f))
            }
        }
    }
    drawRoundRect(Color(0xFF192334), Offset(105f, 75f), Size(100f, 56f), CornerRadius(10f))
    drawRoundRect(Color(0xFF1D3454), Offset(105f, 75f), Size(100f, 50f), CornerRadius(10f))
    val colors = listOf(Color(0xFF24BFB6), Color(0xFFEC3446), Color(0xFFFFB905))
    colors.forEachIndexed { i, c ->
        val x = 128f + 27f * i
        val w = if (i == 1) 16f else 10f
        val h = w * 1.4f
        drawPath(polygon(x, 103f - h, x + w, 103f, x, 103f + h, x - w, 103f), c)
        drawPath(polygon(x, 103f - h, x + w, 103f, x, 103f), Color.White.copy(alpha = .48f))
    }
}

private val ColourBlue = Color(0xFF4B99CF)
