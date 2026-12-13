package app.tubio.expressive

import android.content.Context
import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData
import com.liskovsoft.smartyoutubetv2.common.utils.AppDialogUtil

internal enum class PlaybackSetting {
    Mode, Buffer;

    // Share the classic screen's localized options and exact preference callbacks.
    // In particular, Low is not 0, and play-continuously is not the first enum value.
    fun read(context: Context): PlaybackChoices {
        val group = when (this) {
            Mode -> AppDialogUtil.createPlaybackModeCategory(context)
            Buffer -> AppDialogUtil.createVideoBufferCategory(context)
        }
        return PlaybackChoices(
            group.title.toString(),
            group.options.map { it.title.toString() },
            group.options.indexOfFirst { it.isSelected },
        ) { index ->
            // UiOptionItem invokes the writer even on false, so never "uncheck" old rows.
            group.options[index].onSelect(true)
            // PlayerData normally debounces writes for 10s and cancels them on profile changes.
            PlayerData.instance(context).persistNow()
        }
    }
}

@Composable
internal fun PlaybackRows(
    state: TvUiState,
    first: FocusRequester,
    isAllowed: () -> Boolean,
    onLocked: () -> Unit,
) {
    val activity = state.activity
    val buffer = remember { FocusRequester() }
    var revision by remember { mutableIntStateOf(0) }
    // Don't keep an open choice across a profile change or a trip through classic settings.
    var open by remember(state.dataEpoch, state.restoreEpoch) { mutableStateOf<PlaybackSetting?>(null) }
    var returnTo by remember(state.dataEpoch, state.restoreEpoch) { mutableStateOf<PlaybackSetting?>(null) }

    fun target(item: PlaybackSetting) = if (item == PlaybackSetting.Mode) first else buffer
    LaunchedEffect(returnTo) {
        returnTo?.let {
            target(it).requestFocus()
            returnTo = null
        }
    }
    PlaybackSetting.entries.forEach { item ->
        val choices = remember(activity, state.dataEpoch, state.restoreEpoch, revision, item) { item.read(activity) }
        SettingsRow(
            modifier = Modifier.focusRequester(target(item)).focusProperties {
                if (item == PlaybackSetting.Mode) up = FocusRequester.Cancel
            },
            onClick = { if (isAllowed()) open = item else onLocked() },
        ) {
            SettingsLabel(choices.title, choices.summary, Modifier.weight(1f))
            MoreIcon(MoreGlyph.Chevron, TvColors.Secondary, Modifier.size(16.dp))
        }
        if (open == item) {
            PlaybackPicker(item, choices) { index ->
                // Ignore a repeated OK while the first dismissal is already pending.
                if (open == item) {
                    open = null
                    val allowed = isAllowed()
                    if (allowed) {
                        if (index != null && choices.select(index, allowed)) revision++
                        returnTo = item
                    } else onLocked()
                }
            }
        }
    }
}

@Composable
private fun PlaybackPicker(
    item: PlaybackSetting,
    choices: PlaybackChoices,
    finish: (Int?) -> Unit,
) {
    // A modal window confines D-pad focus and Back without altering the host rail.
    Dialog(
        onDismissRequest = { finish(null) },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        val selectedTarget = remember { FocusRequester() }
        Column(
            Modifier.padding(24.dp).widthIn(max = 506.dp).fillMaxWidth()
                .background(TvColors.Surface1, RoundedCornerShape(24.dp))
                .onPreviewKeyEvent { event ->
                    val key = event.nativeKeyEvent
                    if (key.keyCode != KeyEvent.KEYCODE_DPAD_LEFT) false
                    else {
                        if (key.action == KeyEvent.ACTION_DOWN && key.repeatCount == 0) finish(null)
                        true
                    }
                }
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(choices.title, fontSize = 21.sp, fontWeight = FontWeight.Bold, color = TvColors.Text,
                modifier = Modifier.semantics { heading() })
            val help = when (item) {
                PlaybackSetting.Mode -> "Choose what happens when a video ends."
                PlaybackSetting.Buffer -> "Larger buffers use more memory. Applies when the player starts."
            }
            Text(help, fontSize = 12.sp, lineHeight = 16.sp, color = TvColors.Secondary)
            Column(
                Modifier.weight(1f, fill = false).fillMaxWidth()
                    .verticalScroll(rememberScrollState()).selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                // Both lists are small (7/4). Keep even off-screen radio targets attached
                // so a saved selection can receive focus immediately on short displays.
                choices.labels.forEachIndexed { index, label ->
                    val checked = choices.selectedIndex == index
                    val focus = if (index == choices.initialFocus) Modifier.focusRequester(selectedTarget) else Modifier
                    SettingsRow(
                        modifier = focus.focusProperties {
                            if (index == 0) up = FocusRequester.Cancel
                            if (index == choices.labels.lastIndex) down = FocusRequester.Cancel
                        }.semantics { selected = checked },
                        fill = if (checked) TvColors.Selected else TvColors.Surface1,
                        role = Role.RadioButton, onClick = { finish(index) },
                    ) {
                        val tint = if (checked) TvColors.Apricot else TvColors.Secondary
                        Box(Modifier.size(16.dp).border(2.dp, tint, CircleShape), contentAlignment = Alignment.Center) {
                            if (checked) Spacer(Modifier.size(8.dp).background(tint, CircleShape))
                        }
                        Spacer(Modifier.width(12.dp))
                        Text(label, fontSize = 14.sp, lineHeight = 18.sp, color = TvColors.Text,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Text("OK   Select      Back   Cancel", color = TvColors.Secondary, fontSize = 11.sp)
        }
        LaunchedEffect(choices) {
            if (choices.labels.isNotEmpty()) selectedTarget.requestFocus()
        }
    }
}
