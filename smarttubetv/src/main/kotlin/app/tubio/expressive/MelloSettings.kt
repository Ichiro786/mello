package app.tubio.expressive

import android.app.Activity
import android.widget.Toast
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionCategory
import com.liskovsoft.smartyoutubetv2.common.prefs.MainUIData
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData
import com.liskovsoft.smartyoutubetv2.common.prefs.SponsorBlockData
import com.liskovsoft.smartyoutubetv2.common.utils.AppDialogUtil
import kotlin.math.abs

internal enum class MelloSettingGroup(val title: String, val summary: String) {
    Video("Video and sound", "Quality, playback speed, zoom and sleep timer"),
    Captions("Subtitles and audio", "Subtitle style, position and audio language"),
    Appearance("Display options", "Colors, menu size and grid size in classic views"),
    Scale("Classic interface size", "Adjust menus and cards in classic views"),
    Sponsor("Advanced", "Timeline markers, short segments and more"),
}

private class SettingsSheet(
    val menu: MelloChoices,
    val parentRow: Int = -1,
    val reload: ((Int) -> MelloChoices)? = null,
)

/** Use the exact option callbacks; UI positions are never persisted as preference constants. */
internal fun melloRadio(
    title: String, hint: String, group: OptionCategory, afterWrite: () -> Unit,
): MelloChoices {
    check(group.type == OptionCategory.TYPE_RADIO_LIST)
    // The upstream "don't remember" predicate also matches per-channel mode.
    // The specific mode is last, so just one radio is highlighted.
    val options = group.options.filter { !it.title.isNullOrBlank() }
    val selected = options.indexOfLast { it.isSelected }
    val rows = options.mapIndexed { index, option ->
        MelloChoice(option.title.toString(), option.description?.toString().orEmpty(),
            checked = index == selected) {
            option.onSelect(true)
            afterWrite()
        }
    }
    return MelloChoices(title, hint, rows, selected)
}

private fun displaySize(activity: Activity, grid: Boolean, accessibility: Boolean): MelloChoices {
    val prefs = MainUIData.instance(activity)
    val scales = when {
        // Preserve the exact two supported sets from the upstream UI presenters.
        grid && accessibility -> listOf(50, 60, 70, 80, 90, 100, 110, 120, 135, 140, 150)
        grid -> listOf(50, 60, 70, 80, 90, 100, 110, 120, 125, 130, 135, 140, 150)
        accessibility -> (60..120 step 5).toList()
        else -> listOf(40, 50) + (60..140 step 5).toList()
    }
    val original = if (grid) prefs.getVideoGridScale() else prefs.getUIScale()
    val selected = scales.indexOfFirst { abs(it / 100f - original) < 0.001f }
    return MelloChoices(
        if (grid) "Classic card size" else "Classic menu size",
        "Changes classic controls after reopening the app. Mello keeps its TV layout.",
        scales.mapIndexed { index, value ->
            MelloChoice("$value%", checked = index == selected) {
                if (grid) prefs.setVideoGridScale(value / 100f) else prefs.setUIScale(value / 100f)
                prefs.persistNow()
                Toast.makeText(activity, "Reopen the app to apply the new size", Toast.LENGTH_SHORT).show()
            }
        }, selected,
    )
}

private fun displayColors(activity: Activity): MelloChoices {
    val prefs = MainUIData.instance(activity)
    val schemes = prefs.colorSchemes
    val selected = schemes.indexOf(prefs.colorScheme)
    return MelloChoices(
        "Classic colors", "Applies to classic views after the app restarts.",
        schemes.mapIndexed { index, scheme ->
            MelloChoice(activity.getString(scheme.nameResId), checked = index == selected) {
                prefs.setColorScheme(scheme)
                prefs.persistNow()
                Toast.makeText(activity, "Reopen the app to apply the new color", Toast.LENGTH_SHORT).show()
            }
        }, selected,
    )
}

private fun markerChoices(activity: Activity, focused: Int): MelloChoices {
    val prefs = SponsorBlockData.instance(activity)
    val rows = prefs.allCategories.mapNotNull { category ->
        val title = prefs.getLocalizedRes(category)?.let { activity.getString(it) } ?: return@mapNotNull null
        val on = prefs.isColorMarkerEnabled(category)
        MelloChoice(title, checked = on, toggle = true) {
            if (on) prefs.disableColorMarker(category) else prefs.enableColorMarker(category)
        }
    }
    return MelloChoices("Timeline markers", "Choose which segments to mark, independently of skipping.", rows, focused)
}

private fun settingsSheet(
    activity: Activity, group: MelloSettingGroup, initial: Int,
    show: (SettingsSheet) -> Unit, classic: (() -> Unit)?,
): SettingsSheet {
    val rows = mutableListOf<MelloChoice>()

    fun link(label: String, note: String, read: (Int) -> MelloChoices) {
        val index = rows.size
        rows.add(MelloChoice(label, note) {
            val next = read(0)
            if (next.rows.isNotEmpty()) show(SettingsSheet(next, index, read))
            else Toast.makeText(activity, "No options available on this TV", Toast.LENGTH_SHORT).show()
        })
    }

    fun radio(label: String, note: String, player: Boolean = true, read: () -> OptionCategory) {
        // Build locale, supported-format and style lists only on explicit activation.
        link(label, note) {
            melloRadio(label, note, read()) { if (player) PlayerData.instance(activity).persistNow() }
        }
    }

    when (group) {
        MelloSettingGroup.Video -> {
            radio("Video quality presets", "Set a default format. Available choices depend on this TV.") {
                AppDialogUtil.createVideoPresetsCategory(activity)
            }
            radio("Playback speed", "Set the preferred speed for playback.") {
                AppDialogUtil.createSpeedListCategory(activity, null)
            }
            radio("Remember speed", "Choose where your speed preference applies.") {
                AppDialogUtil.createRememberSpeedCategory(activity)
            }
            radio("Video sizing", "Keep the original size, fit the screen or zoom in.") {
                AppDialogUtil.createVideoZoomCategory(activity)
            }
            radio("Player volume", "Levels above 100% can distort loud audio.") {
                AppDialogUtil.createAudioVolumeCategory(activity)
            }
            radio("Sleep timer", "Stop playback after the selected interval.") {
                AppDialogUtil.createSleepTimerCategory(activity)
            }
        }
        MelloSettingGroup.Captions -> {
            radio("Audio language", "Prefer this language when the video offers it.") {
                AppDialogUtil.createAudioLanguageCategory(activity)
            }
            val option = AppDialogUtil.createSubtitleChannelOption(activity)
            rows.add(MelloChoice("Remember subtitles by channel",
                "Keep separate caption preferences for each channel.", option.isSelected, toggle = true) {
                option.onSelect(!option.isSelected)
                PlayerData.instance(activity).persistNow()
            })
            radio("Subtitle style", "Choose a text and background style.") {
                AppDialogUtil.createSubtitleStylesCategory(activity)
            }
            radio("Subtitle size", "Scale caption text independently of menus.") {
                AppDialogUtil.createSubtitleSizeCategory(activity)
            }
            radio("Subtitle position", "Set the vertical position of the captions.") {
                AppDialogUtil.createSubtitlePositionCategory(activity)
            }
        }
        MelloSettingGroup.Appearance, MelloSettingGroup.Scale -> {
            val scale = group == MelloSettingGroup.Scale
            if (!scale) link("Classic colors", "Choose colors for the compatibility interface.") {
                displayColors(activity)
            }
            link("Classic menu size", "Applies to menus in the compatibility interface.") {
                displaySize(activity, grid = false, accessibility = scale)
            }
            link("Classic card size", "Adjust the grid in the compatibility interface.") {
                displaySize(activity, grid = true, accessibility = scale)
            }
        }
        MelloSettingGroup.Sponsor -> {
            val prefs = SponsorBlockData.instance(activity)
            link("Timeline markers", "Show or hide markers for each category.") { markerChoices(activity, it) }
            radio("Ignore short segments", "Don't skip segments shorter than this duration.", player = false) {
                AppDialogUtil.createIgnoreShortSegmentsCategory(activity)
            }
            rows.add(MelloChoice("Paid content notice", "Show a notice for videos with paid promotions.",
                prefs.isPaidContentNotificationEnabled, toggle = true) {
                prefs.setPaidContentNotificationEnabled(!prefs.isPaidContentNotificationEnabled)
            })
            rows.add(MelloChoice("Skip each segment once", "Allow replay after manually seeking back.",
                prefs.isDontSkipSegmentAgainEnabled, toggle = true) {
                prefs.setDontSkipSegmentAgainEnabled(!prefs.isDontSkipSegmentAgainEnabled)
            })
        }
    }
    if (classic != null) {
        val title = when (group) {
            MelloSettingGroup.Video -> "Remote controls and advanced playback"
            MelloSettingGroup.Appearance -> "Language, country and advanced display"
            else -> "Server and service options"
        }
        rows.add(MelloChoice(title, "Open in classic settings", activate = classic))
    }
    return SettingsSheet(MelloChoices(group.title, group.summary, rows, initial))
}

@Composable
internal fun MelloSettingsButton(
    state: TvUiState,
    group: MelloSettingGroup,
    modifier: Modifier = Modifier,
    onLocked: () -> Unit,
    refresh: () -> Unit = {},
    classic: (() -> Unit)? = null,
) {
    val activity = state.activity
    val target = remember { FocusRequester() }
    var open by remember(state.dataEpoch, state.restoreEpoch) { mutableStateOf<SettingsSheet?>(null) }
    var restoring by remember(state.dataEpoch, state.restoreEpoch) { mutableStateOf(false) }

    fun permit(): Boolean {
        if (!state.acceptsAction()) return false
        if (!protectedSettings(activity)) return true
        open = null
        onLocked()
        return false
    }
    fun root(index: Int) {
        open = settingsSheet(activity, group, index, show = { open = it },
            classic = classic?.let { launch ->
                { open = null; launch() }
            })
    }
    fun back(from: SettingsSheet) {
        if (open !== from) return
        from.menu.cancel()
        if (!permit()) { open = null; return }
        if (from.parentRow >= 0) root(from.parentRow)
        else { open = null; restoring = true }
    }

    SettingsRow(
        modifier = modifier.focusRequester(target),
        onClick = { if (open == null && permit()) root(0) },
    ) {
        SettingsLabel(group.title, group.summary, Modifier.weight(1f))
        Spacer(Modifier.width(5.dp))
        MoreIcon(MoreGlyph.Chevron, TvColors.Secondary, Modifier.size(15.dp))
    }
    LaunchedEffect(restoring) {
        if (restoring) {
            withFrameNanos { }
            if (state.acceptsAction()) target.requestFocus()
            restoring = false
        }
    }
    val shown = open ?: return
    MelloChoiceDialog(shown.menu, onBack = { back(shown) }) { index ->
        if (open === shown && permit() && shown.menu.confirm(index, allowed = true)) {
            // A nested action or classic handoff already replaced the visible menu.
            if (open === shown && permit()) {
                refresh()
                when {
                    shown.parentRow < 0 -> root(index)
                    shown.menu.rows[index].toggle && shown.reload != null ->
                        open = SettingsSheet(shown.reload.invoke(index), shown.parentRow, shown.reload)
                    else -> root(shown.parentRow)
                }
            }
        }
    }
}
