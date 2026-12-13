/**
 * Tubio Music (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.convx.music.ui.tubio

import android.view.KeyEvent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex

/**
 * Remembers which item of a screen had focus, so coming back (or closing a menu) lands there again.
 */
class FocusMemory {
    var lastKey: String? = null

    /** The last element of the page itself, ignoring the rail and the mini player. */
    var pageKey: String? = null

    /**
     * False until the remote is used on this screen. Until then the screen's default element may
     * claim focus, even after Android has parked focus on whatever came first.
     */
    var touched = false

    /** Bumped to ask the remembered item to take focus back. */
    var restoreTick by mutableIntStateOf(0)

    /**
     * The element a pending restore is aimed at. Kept apart from [lastKey], which Android overwrites
     * when it re-homes focus the moment a menu or page disappears.
     */
    var target: String? = null

    fun restore(key: String? = lastKey) {
        target = key
        restoreTick++
    }
}

val LocalFocusMemory = staticCompositionLocalOf { FocusMemory() }

const val RAIL_PREFIX = "rail/"
const val MINI_KEY = "mini"

private fun isConfirmKey(code: Int) =
    code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER ||
        code == KeyEvent.KEYCODE_NUMPAD_ENTER

/** The white ring from tv.css: 3px, 4px outside the element. */
fun Modifier.focusRing(visible: Boolean, radius: Dp, offset: Dp = 4.dp, color: Color = Color.White): Modifier =
    drawWithContent {
        drawContent()
        if (visible) {
            val width = 3.dp.toPx()
            val gap = offset.toPx() + width / 2
            val corner = (minOf(radius.toPx(), size.minDimension / 2) + gap).coerceAtLeast(0f)
            drawRoundRect(
                color = color,
                topLeft = Offset(-gap, -gap),
                size = Size(size.width + gap * 2, size.height + gap * 2),
                cornerRadius = CornerRadius(corner, corner),
                style = Stroke(width),
            )
        }
    }

/**
 * D-pad target: OK clicks, holding OK (or Menu) opens the item's actions.
 *
 * A click only fires when this element saw the key go down, so the OK release that follows a long
 * press never triggers the first row of the menu it opened.
 *
 * @param key identity used for focus memory
 * @param isDefault takes focus when the screen has no memory yet
 */
@Composable
fun Modifier.tubioFocusable(
    radius: Dp,
    key: String? = null,
    isDefault: Boolean = false,
    scale: Float = 1.07f,
    ring: Boolean = true,
    ringOffset: Dp = 4.dp,
    requester: FocusRequester? = null,
    onFocus: (Boolean) -> Unit = {},
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
): Modifier {
    val memory = LocalFocusMemory.current
    val target = requester ?: remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    var pressed by remember { mutableStateOf(false) }
    var longFired by remember { mutableStateOf(false) }
    val click by rememberUpdatedState(onClick)
    val longClick by rememberUpdatedState(onLongClick)
    // Fixed-size controls (rail, queue, lyrics and transport) need no animation or layer.
    val zoom = if (scale == 1f) Modifier else {
        val lift by animateFloatAsState(if (focused) scale else 1f, tween(120), label = "tubioLift")
        Modifier.graphicsLayer { scaleX = lift; scaleY = lift }
    }

    LaunchedEffect(memory.restoreTick, isDefault) {
        val wanted = if (!memory.touched) isDefault else key != null && (memory.target ?: memory.lastKey) == key
        if (wanted) {
            withFrameNanos { }
            runCatching { target.requestFocus() }
        }
    }

    return this
        .zIndex(if (focused) 1f else 0f)
        .then(zoom)
        .then(if (focused && ring) Modifier.focusRing(true, radius, ringOffset) else Modifier)
        .focusRequester(target)
        .onFocusChanged {
            focused = it.isFocused
            if (it.isFocused) {
                memory.lastKey = key ?: ""
                if (key != null && key != MINI_KEY && !key.startsWith(RAIL_PREFIX)) memory.pageKey = key
            }
            if (!it.isFocused) pressed = false
            onFocus(it.isFocused)
        }
        .onKeyEvent { event ->
            val native = event.nativeKeyEvent
            val code = native.keyCode
            if (native.action == KeyEvent.ACTION_DOWN) {
                memory.touched = true
                memory.target = null
            }
            if (code == KeyEvent.KEYCODE_MENU && longClick != null) {
                if (native.action == KeyEvent.ACTION_UP) longClick?.invoke()
                return@onKeyEvent true
            }
            if (!isConfirmKey(code)) return@onKeyEvent false
            if (native.action == KeyEvent.ACTION_DOWN) {
                if (native.repeatCount == 0 && !native.isLongPress) {
                    pressed = true
                    longFired = false
                } else if (!longFired && longClick != null) {
                    pressed = true
                    longFired = true
                    longClick?.invoke()
                }
            } else if (native.action == KeyEvent.ACTION_UP) {
                if (pressed && !longFired) click()
                pressed = false
            }
            true
        }
        .focusable()
        .pointerInput(Unit) {
            detectTapGestures(onTap = { click() }, onLongPress = { longClick?.invoke() })
        }
}

/** Keeps the focused element away from the screen edges when lists scroll (tv.css scroll-margin). */
@OptIn(ExperimentalFoundationApi::class)
object TubioBringIntoView : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val margin = containerSize * 0.17f
        val end = offset + size
        return when {
            size + margin * 2 > containerSize -> offset - (containerSize - size) / 2
            offset < margin -> offset - margin
            end > containerSize - margin -> end - (containerSize - margin)
            else -> 0f
        }
    }
}
