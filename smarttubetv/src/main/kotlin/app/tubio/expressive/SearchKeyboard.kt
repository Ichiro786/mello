package app.tubio.expressive

import android.view.KeyEvent as AndroidKey
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The TV keyboard owns the caret; a platform IME must never cover the preview. */
internal class SearchInput(text: String = "", position: Int = text.length) {
    var value by mutableStateOf(text)
        private set
    var cursor by mutableIntStateOf(position.coerceIn(0, text.length))
        private set
    fun replace(text: String) {
        value = text.take(200).dropLastWhile { it.isHighSurrogate() }
        cursor = value.length
    }
    fun insert(text: String) {
        if (value.length + text.length > 200) return
        value = value.replaceRange(cursor, cursor, text)
        cursor += text.length
    }
    fun delete() {
        if (cursor == 0) return
        val start = Character.offsetByCodePoints(value, cursor, -1)
        value = value.removeRange(start, cursor)
        cursor = start
    }
    fun move(delta: Int): Boolean {
        if ((delta < 0 && cursor == 0) || (delta > 0 && cursor == value.length)) return false
        cursor = Character.offsetByCodePoints(value, cursor, delta)
        return true
    }

    companion object {
        val Saver = listSaver<SearchInput, Any>(
            save = { listOf(it.value, it.cursor) },
            restore = { SearchInput(it[0] as String, it[1] as Int) }
        )
    }
}

internal fun Modifier.searchKeys(handler: (Int) -> Boolean) = onPreviewKeyEvent {
    val event = it.nativeKeyEvent
    event.action == AndroidKey.ACTION_DOWN && handler(event.keyCode)
}

internal enum class SearchGlyph(val spoken: String) {
    Search("Search"), Voice("Voice search"), Edit("Edit query"), Delete("Backspace"), Space("Space")
}

@Composable
private fun Glyph(glyph: SearchGlyph, tint: Color, size: Dp) {
    Canvas(Modifier.size(size)) {
        val u = this.size.minDimension / 24f
        val stroke = Stroke(2f * u, cap = StrokeCap.Round)
        fun point(x: Int, y: Int) = Offset(x * u, y * u)
        fun line(x: Int, y: Int, right: Int, bottom: Int) {
            drawLine(tint, point(x, y), point(right, bottom), stroke.width, cap = StrokeCap.Round)
        }
        when (glyph) {
            SearchGlyph.Search -> {
                drawCircle(tint, 7 * u, point(10, 10), style = stroke)
                line(15, 15, 21, 21)
            }
            SearchGlyph.Voice -> {
                drawRoundRect(tint, point(9, 2), Size(6 * u, 12 * u), CornerRadius(3 * u), style = stroke)
                drawArc(tint, 0f, 180f, false, point(5, 4),
                    Size(14 * u, 14 * u), style = stroke)
                line(12, 18, 12, 22)
            }
            SearchGlyph.Edit -> {
                drawRect(tint, point(2, 5), Size(20 * u, 14 * u), style = stroke)
                for (x in 6..18 step 4) for (y in 9..12 step 3) {
                    drawCircle(tint, u, point(x, y))
                }
                line(8, 15, 16, 15)
            }
            SearchGlyph.Delete -> {
                val path = Path().apply {
                    moveTo(2 * u, 12 * u)
                    lineTo(8 * u, 4 * u)
                    lineTo(22 * u, 4 * u)
                    lineTo(22 * u, 20 * u)
                    lineTo(8 * u, 20 * u)
                    close()
                }
                drawPath(path, tint, style = stroke)
                line(11, 9, 17, 15)
                line(11, 15, 17, 9)
            }
            SearchGlyph.Space -> {
                line(3, 10, 3, 15)
                line(3, 15, 21, 15)
                line(21, 15, 21, 10)
            }
        }
    }
}

@Composable
internal fun SearchButton(
    label: String,
    modifier: Modifier = Modifier,
    glyph: SearchGlyph? = null,
    selected: Boolean = false,
    key: Boolean = false,
    function: Boolean = false,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(if (key && !focused) 10.dp else 28.dp)
    val background = when {
        focused && key -> TvColors.Ring
        selected -> TvColors.Text
        glyph == SearchGlyph.Voice -> TvColors.AccentContainer
        function || focused -> TvColors.Surface3
        else -> TvColors.Surface2
    }
    val color = when {
        (focused && key) || selected -> TvColors.Surface2
        glyph == SearchGlyph.Voice -> Color(0xFFFFDFC3)
        function || !key -> TvColors.Secondary
        else -> TvColors.Text
    }
    Row(
        modifier.onFocusChanged { focused = it.isFocused }
            .then(if (focused && !key) Modifier.border(2.dp, TvColors.Ring, shape) else Modifier)
            .background(background, shape)
            .then(if (glyph != null && label.isEmpty()) Modifier.semantics { contentDescription = glyph.spoken } else Modifier)
            .clickable(onClick = onClick)
            .padding(horizontal = if (key || label.isEmpty()) 0.dp else 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (glyph != null) {
            Glyph(glyph, color, if (label.isEmpty()) 16.dp else 11.dp)
            if (label.isNotEmpty()) Spacer(Modifier.width(5.dp))
        }
        if (label.isNotEmpty()) {
            Text(label, color = color, maxLines = 1,
                fontSize = if (!key) 11.sp else if (function) 13.sp else 16.sp,
                lineHeight = if (key) 20.sp else 14.sp,
                fontWeight = if (key && !function) FontWeight.Medium else FontWeight.SemiBold)
        }
    }
}

@Composable
internal fun QueryPill(input: SearchInput, editing: Boolean, modifier: Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier.height(44.dp).onFocusChanged { focused = it.isFocused }
            .then(if (focused) Modifier.border(2.dp, TvColors.Ring, CircleShape) else Modifier)
            .background(TvColors.Surface2, CircleShape)
            .clickable(onClick = onClick).padding(horizontal = if (editing) 16.dp else 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Glyph(SearchGlyph.Search, TvColors.Secondary, if (editing) 15.dp else 13.dp)
        Spacer(Modifier.width(if (editing) 9.dp else 6.dp))
        val value = input.value
        if (editing) {
            // Preserve the visible end near the caret instead of ellipsizing the typed prefix.
            val previous = value.take(input.cursor).takeLast(16).dropWhile { it.isLowSurrogate() }
            val next = value.drop(input.cursor)
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Text(previous, Modifier.weight(1f, fill = false), color = TvColors.Text,
                    maxLines = 1, fontSize = 18.sp, overflow = TextOverflow.StartEllipsis)
                Box(Modifier.width(2.dp).height(20.dp).background(TvColors.Apricot))
                if (next.isNotEmpty() || value.isEmpty()) {
                    Text(if (value.isEmpty()) "Search" else next,
                        Modifier.widthIn(max = if (previous.isEmpty()) 190.dp else 76.dp),
                        fontSize = 18.sp, maxLines = 1,
                        color = if (value.isEmpty()) TvColors.Muted else TvColors.Text,
                        overflow = TextOverflow.Ellipsis)
                }
            }
        } else {
            Text(value, color = TvColors.Text, fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private val alphabet = "abcdefghijklmnopqrstuvwxyz'-".toList()
private val symbols = "1234567890.,!?@#%&*+=:/_()[]".toList()

@Composable
internal fun SearchKeyboard(
    input: SearchInput,
    suggestions: List<String>,
    keys: List<FocusRequester>,
    onKeyFocused: (Int) -> Unit,
    onVoice: (() -> Unit)?,
    onResults: () -> Unit,
    onRail: () -> Unit,
    modifier: Modifier = Modifier
) {
    var numeric by rememberSaveable { mutableStateOf(false) }
    val letters = if (numeric) symbols else alphabet
    fun Modifier.handle(index: Int, leftEdge: Boolean, rightEdge: Boolean) =
        focusRequester(keys[index]).onFocusChanged {
            if (it.isFocused) onKeyFocused(index)
        }.searchKeys { code ->
            when {
                code == AndroidKey.KEYCODE_DPAD_LEFT && leftEdge -> { onRail(); true }
                code == AndroidKey.KEYCODE_DPAD_RIGHT && rightEdge -> { onResults(); true }
                else -> false
            }
        }
    Column(modifier) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QueryPill(input, true, Modifier.weight(1f).focusRequester(keys[32]).onFocusChanged {
                if (it.isFocused) onKeyFocused(32)
            }.searchKeys { code ->
                when (code) {
                    AndroidKey.KEYCODE_DPAD_LEFT -> {
                        if (!input.move(-1)) onRail()
                        true
                    }
                    AndroidKey.KEYCODE_DPAD_RIGHT -> input.move(1)
                    else -> false
                }
            }) { if (input.value.isNotBlank()) onResults() else keys[0].requestFocus() }
            SearchButton("", Modifier.size(44.dp).handle(33, false, true),
                if (onVoice == null) SearchGlyph.Search else SearchGlyph.Voice, onClick = onVoice ?: onResults)
        }
        Spacer(Modifier.height(20.dp))
        repeat(4) { row ->
            Row(Modifier.height(36.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(7) { col ->
                    val index = row * 7 + col
                    val character = letters[index].toString()
                    SearchButton(character, Modifier.weight(1f).fillMaxHeight().handle(index, col == 0, col == 6), key = true) {
                        input.insert(character)
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
        }
        Row(Modifier.height(36.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SearchButton(if (numeric) "ABC" else "123", Modifier.weight(1f).fillMaxHeight().handle(28, true, false),
                key = true, function = true) { numeric = !numeric }
            SearchButton("", Modifier.weight(2.2f).fillMaxHeight().handle(29, false, false), SearchGlyph.Space,
                key = true, function = true) { input.insert(" ") }
            SearchButton("", Modifier.weight(1f).fillMaxHeight().handle(30, false, false), SearchGlyph.Delete,
                key = true, function = true) { input.delete() }
            SearchButton("Clear", Modifier.weight(1f).fillMaxHeight().handle(31, false, true),
                key = true, function = true) { input.replace("") }
        }
        Spacer(Modifier.height(9.dp))
        if (suggestions.isNotEmpty()) {
            Text("SUGGESTIONS", color = TvColors.Muted, fontWeight = FontWeight.SemiBold,
                fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 0.5.sp)
            Spacer(Modifier.height(3.dp))
        }
        suggestions.forEachIndexed { index, suggestion ->
            var focused by remember { mutableStateOf(false) }
            val prefix = input.value.commonPrefixWith(suggestion, ignoreCase = true).length
            Row(Modifier.fillMaxWidth().height(32.dp)
                .handle(34 + index, true, true).onFocusChanged { focused = it.isFocused }
                .background(if (focused) TvColors.Ring else Color.Transparent, CircleShape)
                .clickable {
                    input.replace(suggestion)
                    onResults()
                }.graphicsLayer { translationX = if (focused) 8.dp.toPx() else 0f },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Glyph(SearchGlyph.Search, if (focused) TvColors.Surface2 else TvColors.Muted, 12.dp)
                Spacer(Modifier.width(9.dp))
                Text(buildAnnotatedString {
                    append(suggestion.take(prefix))
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold,
                        color = if (focused) TvColors.Surface2 else TvColors.Text)) {
                        append(suggestion.drop(prefix))
                    }
                }, fontSize = 13.sp, color = if (focused) TvColors.Surface2 else TvColors.Secondary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.weight(1f))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(" ➜ ", color = TvColors.Text, fontWeight = FontWeight.Bold, fontSize = 10.sp, lineHeight = 14.sp,
                modifier = Modifier.background(TvColors.Surface3, RoundedCornerShape(4.dp)))
            Text("  Move to results     ", color = TvColors.Secondary, fontSize = 11.sp, lineHeight = 14.sp)
            Text(if (onVoice == null) " Back " else " Mic ", color = TvColors.Text, fontSize = 10.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.background(TvColors.Surface3, RoundedCornerShape(4.dp)))
            Text(if (onVoice == null) "  Cancel" else "  Voice search", color = TvColors.Secondary, fontSize = 11.sp, lineHeight = 14.sp)
        }
    }
}
