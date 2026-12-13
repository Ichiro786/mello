package app.tubio.expressive

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.semantics.*
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/** A single modal window owns Back and D-pad even as its nested content changes. */
@Composable
internal fun MelloChoiceDialog(
    menu: MelloChoices,
    onBack: () -> Unit,
    onPick: (Int) -> Unit,
) {
    Dialog(onDismissRequest = onBack, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        key(menu.title) { ChoicePanel(menu, onBack, onPick) }
    }
}

@Composable
private fun ChoicePanel(menu: MelloChoices, onBack: () -> Unit, onPick: (Int) -> Unit) {
    val first = menu.initial
    val list = rememberLazyListState(initialFirstVisibleItemIndex = first)
    val target = remember { FocusRequester() }
    val rows = menu.rows
    Column(
        Modifier.padding(24.dp).widthIn(max = 510.dp).fillMaxWidth()
            .background(TvColors.Surface1, RoundedCornerShape(26.dp))
            .onPreviewKeyEvent { event ->
                val key = event.nativeKeyEvent
                when (key.keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        if (key.action == KeyEvent.ACTION_DOWN && key.repeatCount == 0) onBack()
                        true
                    }
                    KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_NUMPAD_ENTER ->
                        key.action == KeyEvent.ACTION_DOWN && key.repeatCount > 0
                    else -> false
                }
            }.padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Text(menu.title, color = TvColors.Text, fontWeight = FontWeight.Bold, fontSize = 21.sp,
            lineHeight = 25.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.semantics { heading() })
        Text(menu.hint, color = TvColors.Secondary, fontSize = 12.sp, lineHeight = 16.sp,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        // Language lists may contain hundreds of entries. Never build all the
        // controls eagerly, and never key rows by a translated display label.
        LazyColumn(
            state = list,
            modifier = Modifier.weight(1f, fill = false).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            itemsIndexed(rows, key = { i, _ -> i }) { index, row ->
                val radio = row.checked != null && !row.toggle
                val focus = if (index == first) Modifier.focusRequester(target) else Modifier
                SettingsRow(
                    modifier = focus.focusProperties {
                        if (index == 0) up = FocusRequester.Cancel
                        if (index == rows.lastIndex) down = FocusRequester.Cancel
                    }.semantics {
                        if (radio) selected = row.checked == true
                        if (row.toggle) toggleableState = ToggleableState(row.checked == true)
                    },
                    fill = if (row.checked == true) TvColors.Selected else TvColors.Surface1,
                    role = when {
                        row.toggle -> Role.Switch
                        radio -> Role.RadioButton
                        else -> Role.Button
                    },
                    onClick = { onPick(index) },
                ) {
                    if (row.note.isNotBlank()) SettingsLabel(row.label, row.note, Modifier.weight(1f))
                    else Text(row.label, color = TvColors.Text, fontSize = 14.sp, lineHeight = 18.sp,
                        maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(10.dp))
                    when {
                        row.toggle -> {
                            val on = row.checked == true
                            Box(Modifier.size(34.dp, 19.dp).background(
                                if (on) TvColors.Apricot else TvColors.Surface4, CircleShape,
                            ).padding(3.dp),
                                contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart) {
                                Spacer(Modifier.size(13.dp).background(
                                    if (on) TvColors.Background else TvColors.Muted, CircleShape,
                                ))
                            }
                        }
                        radio -> {
                            val tint = if (row.checked == true) TvColors.Apricot else TvColors.Secondary
                            Box(Modifier.size(16.dp).border(2.dp, tint, CircleShape),
                                contentAlignment = Alignment.Center) {
                                if (row.checked == true) Spacer(Modifier.size(8.dp).background(tint, CircleShape))
                            }
                        }
                        else -> MoreIcon(MoreGlyph.Chevron, TvColors.Secondary, Modifier.size(16.dp))
                    }
                }
            }
        }
        Text("OK   Select      Back   Return", color = TvColors.Muted, fontSize = 11.sp)
    }
    LaunchedEffect(menu) {
        if (rows.isEmpty()) return@LaunchedEffect
        // Retain the viewport on repeated marker toggles; ensure the new
        // selected item has actually entered composition before focusing.
        if (list.layoutInfo.visibleItemsInfo.none { it.index == first }) list.scrollToItem(first)
        withFrameNanos { }
        if (list.layoutInfo.visibleItemsInfo.any { it.index == first }) target.requestFocus()
    }
}
