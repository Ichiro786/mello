package app.tubio.expressive

import com.liskovsoft.smartyoutubetv2.tv.BuildConfig
import android.animation.ValueAnimator
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.liskovsoft.mediaserviceinterfaces.data.SponsorSegment
import com.liskovsoft.sharedutils.helpers.AppInfoHelpers
import com.liskovsoft.smartyoutubetv2.common.app.presenters.service.SidebarService
import com.liskovsoft.smartyoutubetv2.common.app.presenters.settings.AccountSettingsPresenter
import com.liskovsoft.smartyoutubetv2.common.app.presenters.settings.MainUISettingsPresenter
import com.liskovsoft.smartyoutubetv2.common.app.presenters.settings.PlayerSettingsPresenter
import com.liskovsoft.smartyoutubetv2.common.app.presenters.settings.SponsorBlockSettingsPresenter
import com.liskovsoft.smartyoutubetv2.common.prefs.AccountsData
import com.liskovsoft.smartyoutubetv2.common.prefs.GeneralData
import com.liskovsoft.smartyoutubetv2.common.prefs.SponsorBlockData
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager

private enum class Setting(val label: String, val icon: MoreGlyph) {
    Playback("Playback", MoreGlyph.Playback),
    Appearance("Appearance", MoreGlyph.Appearance),
    Sponsor("SponsorBlock", MoreGlyph.SponsorBlock),
    Accessibility("Accessibility", MoreGlyph.Accessibility),
    Account("Account", MoreGlyph.Account),
    About("About Mello", MoreGlyph.About),
}

internal fun protectedSettings(activity: Activity): Boolean {
    val prefs = GeneralData.instance(activity)
    return !canOpenSettings(
        browseAllowed = canBrowse(AccountsData.instance(activity).isPasswordAccepted, prefs.isChildModeEnabled),
        hasPin = prefs.settingsPassword != null,
        sectionEnabled = SidebarService.instance(activity).isSettingsSectionEnabled,
    )
}

/** Mirrors SettingsGridFragment's lock: protected profiles always use the original unlock flow. */
@Composable
fun ExpressiveSettings(state: TvUiState, dispatch: (TvAction) -> Unit) {
    val activity = state.activity
    if (protectedSettings(activity)) {
        LaunchedEffect(activity, state.dataEpoch) { dispatch(TvAction.LegacySettings) }
        return
    }
    val latest by rememberUpdatedState(state)
    val options = remember(activity, state.dataEpoch) {
        SettingsOptions(activity, { latest.ownsProfile() },
            { latest.acceptsAction() && !protectedSettings(activity) })
    }
    options.Host()
    val categories = remember { Setting.entries.map { FocusRequester() } }
    val content = remember { FocusRequester() }
    var active by rememberSaveable(state.dataEpoch) { mutableIntStateOf(Setting.Playback.ordinal) }
    val inPanel = remember { mutableStateOf(false) }
    var pendingEntry by remember(state.dataEpoch) { mutableStateOf(false) }
    val current = Setting.entries[active]
    val prefs = remember(activity) { SponsorBlockData.instance(activity) }
    var sb by remember(activity, state.dataEpoch, state.restoreEpoch) { mutableStateOf(readBlockState(prefs)) }
    val version = remember(activity) { AppInfoHelpers.getAppVersionName(activity) }
    val profile = remember(state.dataEpoch, state.restoreEpoch) {
        val service = YouTubeServiceManager.instance().signInService
        val count = service.accounts?.size ?: 0
        val name = service.selectedAccount?.name ?: "Signed out"
        if (count > 1) "$name · $count profiles" else name
    }

    fun update(action: () -> Unit) {
        if (!state.acceptsAction()) return
        if (protectedSettings(activity)) { dispatch(TvAction.LegacySettings); return }
        action()
        sb = readBlockState(prefs)
    }
    LaunchedEffect(state.restoreEpoch, state.dataEpoch) {
        if (!inPanel.value) categories[active].requestFocus()
    }
    // A direct click can select a category and enter it in the same event. Wait for its
    // controls to attach instead of focusing the outgoing category's first control.
    LaunchedEffect(pendingEntry) {
        if (pendingEntry) {
            pendingEntry = false
            content.requestFocus()
        }
    }
    PanelBackHandler(inPanel) { categories[active].requestFocus() }
    Row(Modifier.fillMaxSize().padding(top = 24.dp, end = 48.dp, bottom = 24.dp)) {
        Column(Modifier.fillMaxWidth(.28f).focusGroup()) {
            Text("Settings", color = TvColors.Text, fontSize = 32.sp, lineHeight = 38.sp,
                fontWeight = FontWeight.ExtraBold, maxLines = 1, modifier = Modifier.semantics { heading() })
            Spacer(Modifier.height(14.dp))
            Setting.entries.forEachIndexed { i, item ->
                val secondary = when (item) {
                    Setting.Playback -> "Autoplay, buffer, quality"
                    Setting.Appearance -> "Branding, theme, scale"
                    Setting.Sponsor -> sb.summary
                    Setting.Accessibility -> "Captions, motion, scale"
                    Setting.Account -> profile
                    Setting.About -> "Version $version"
                }
                val isSelected = i == active
                fun enterPanel() {
                    if (isSelected) content.requestFocus()
                    else {
                        active = i
                        pendingEntry = true
                    }
                }
                Box(Modifier.fillMaxWidth().height(62.dp), contentAlignment = Alignment.CenterStart) {
                    if (isSelected) Spacer(Modifier.offset(x = (-7).dp)
                        .size(4.dp, 22.dp).background(TvColors.Apricot, CircleShape))
                    SettingsRow(
                        modifier = Modifier.focusRequester(categories[i])
                            .onFocusChanged { if (it.isFocused) active = i }
                            .semantics { selected = isSelected }
                            .onPreviewKeyEvent { event ->
                                val key = event.nativeKeyEvent
                                when (key.keyCode) {
                                    KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                        if (key.action == KeyEvent.ACTION_DOWN && key.repeatCount == 0) {
                                            if (key.keyCode == KeyEvent.KEYCODE_DPAD_LEFT) dispatch(TvAction.Rail)
                                            else enterPanel()
                                        }
                                        true
                                    }
                                    KeyEvent.KEYCODE_DPAD_UP -> i == 0
                                    KeyEvent.KEYCODE_DPAD_DOWN -> i == Setting.entries.lastIndex
                                    else -> false
                                }
                            },
                        fill = if (isSelected) TvColors.Selected else Color.Transparent,
                        onClick = { enterPanel() },
                    ) {
                        MoreIcon(item.icon, if (isSelected) TvColors.Apricot else TvColors.Secondary,
                            Modifier.size(22.dp))
                        Spacer(Modifier.width(12.dp))
                        SettingsLabel(item.label, secondary, Modifier.weight(1f))
                        MoreIcon(MoreGlyph.Chevron, if (isSelected) TvColors.Apricot else TvColors.Muted, Modifier.size(18.dp))
                    }
                }
            }
        }
        Spacer(Modifier.width(26.dp))
        Column(
            Modifier.fillMaxSize().background(TvColors.Surface1, RoundedCornerShape(24.dp))
                .onFocusChanged { inPanel.value = it.hasFocus }.focusGroup()
                .padding(start = 32.dp, end = 32.dp, top = 21.dp, bottom = 9.dp),
        ) {
            Text(current.label, color = TvColors.Text, fontSize = 26.sp, lineHeight = 32.sp,
                fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.semantics { heading() })
            Spacer(Modifier.height(4.dp))
            key(current) {
                if (current == Setting.Sponsor) {
                    SponsorSettings(
                        sb, content,
                        onToggle = { update { prefs.setSponsorBlockEnabled(!prefs.isSponsorBlockEnabled) } },
                        onChange = { category, step -> update {
                            prefs.setAction(category, nextSponsorAction(prefs.getAction(category), step))
                        } },
                        advanced = { modifier ->
                            MelloSettingsButton(state, MelloSettingGroup.Sponsor, modifier,
                                onLocked = { dispatch(TvAction.LegacySettings) },
                                refresh = { sb = readBlockState(prefs) },
                                classic = {
                                    SponsorBlockSettingsPresenter.instance(activity).show {
                                        if (state.ownsProfile()) sb = readBlockState(prefs)
                                    }
                                })
                        },
                        onBack = { categories[active].requestFocus() },
                    )
                } else {
                    SettingDetails(current, state, content, dispatch, version, options,
                        onBack = { categories[active].requestFocus() })
                }
            }
        }
    }
}

// Isolate focus changes from the category and detail content.
@Composable
private fun PanelBackHandler(inPanel: State<Boolean>, onBack: () -> Unit) {
    BackHandler(enabled = inPanel.value, onBack = onBack)
}

private fun Modifier.returnOnLeft(onBack: () -> Unit): Modifier = onPreviewKeyEvent {
    val key = it.nativeKeyEvent
    if (key.keyCode != KeyEvent.KEYCODE_DPAD_LEFT) false
    else {
        if (key.action == KeyEvent.ACTION_DOWN && key.repeatCount == 0) onBack()
        true
    }
}

@Composable
private fun ColumnScope.SettingDetails(
    item: Setting,
    state: TvUiState,
    first: FocusRequester,
    dispatch: (TvAction) -> Unit,
    version: String?,
    options: SettingsOptions,
    onBack: () -> Unit,
) {
    val activity = state.activity
    val description = when (item) {
        Setting.Playback -> "Set what plays next and how much video to load ahead."
        Setting.Appearance -> "Switch the look without changing your account or player."
        Setting.Accessibility -> "Adjust captions, audio language and motion."
        Setting.Account -> "Sign in or choose a profile for this TV."
        Setting.About -> "Mello $version for Android TV. Built on the open-source SmartTube and Tubio projects; see the full settings for licenses. Independent of YouTube and Google."
        Setting.Sponsor -> return
    }
    Text(description, color = TvColors.Secondary, fontSize = 14.sp, lineHeight = 20.sp)
    Spacer(Modifier.height(16.dp))
    Column(Modifier.weight(1f).fillMaxWidth().returnOnLeft(onBack)
        .verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        @Composable
        fun Link(label: String, description: String, primary: Boolean = true, run: () -> Unit) {
            SettingsRow(
                modifier = if (primary) Modifier.focusRequester(first) else Modifier,
                onClick = {
                    if (state.acceptsAction()) {
                        if (protectedSettings(activity)) dispatch(TvAction.LegacySettings) else run()
                    }
                },
            ) {
                SettingsLabel(label, description, Modifier.weight(1f))
                MoreIcon(MoreGlyph.Chevron, TvColors.Secondary, Modifier.size(15.dp))
            }
        }
        when (item) {
            Setting.Playback -> {
                PlaybackRows(state, first,
                    isAllowed = { state.acceptsAction() && !protectedSettings(activity) },
                    onLocked = { if (state.acceptsAction()) dispatch(TvAction.LegacySettings) })
                val previews = remember(activity) { activity.previewPreferences() }
                @Composable
                fun PreviewToggle(key: String, label: String, note: String) {
                    var on by remember(key) { mutableStateOf(previews.getBoolean(key, true)) }
                    SettingsRow(
                        modifier = Modifier.semantics { toggleableState = ToggleableState(on) },
                        role = Role.Switch, onClick = {
                            if (state.acceptsAction() && !protectedSettings(activity)) {
                                on = !on
                                previews.edit().putBoolean(key, on).apply()
                            }
                        },
                    ) { focused ->
                        SettingsLabel(label, note, Modifier.weight(1f))
                        SettingPill(if (on) "On" else "Off", focused, arrows = false)
                    }
                }
                PreviewToggle("enabled", "Home previews", "Play after pausing on a video · This TV")
                PreviewToggle("sound", "Preview sound", "Listen while the focused card plays")
                Link("Search all settings", "Find a group, then search its options", false, options::openDirectory)
                MelloSettingsButton(state, MelloSettingGroup.Video,
                    onLocked = { dispatch(TvAction.LegacySettings) },
                    classic = { PlayerSettingsPresenter.instance(activity).show() })
            }
            Setting.Appearance -> {
                SettingsRow(modifier = Modifier.focusRequester(first), onClick = {
                    if (state.acceptsAction()) {
                        if (protectedSettings(activity)) dispatch(TvAction.LegacySettings)
                        else dispatch(TvAction.SetYoutubeBranding(!state.youtubeBranding))
                    }
                }) { focused ->
                    SettingsLabel("Branding", "Logo, splash screen and TV icon", Modifier.weight(1f))
                    SettingPill(if (state.youtubeBranding) "YouTube-style" else "Mello", focused, arrows = false)
                }
                MelloSettingsButton(state, MelloSettingGroup.Appearance,
                    onLocked = { dispatch(TvAction.LegacySettings) },
                    classic = { MainUISettingsPresenter.instance(activity).show() })
            }
            Setting.Accessibility -> {
                MelloSettingsButton(state, MelloSettingGroup.Captions, Modifier.focusRequester(first),
                    onLocked = { dispatch(TvAction.LegacySettings) })
                var userReduced by remember(state.restoreEpoch) { mutableStateOf(MelloMotion.userReduced()) }
                val systemReduced = remember(state.restoreEpoch) { !ValueAnimator.areAnimatorsEnabled() }
                SettingsRow(
                    modifier = Modifier.semantics { toggleableState = ToggleableState(userReduced || systemReduced) },
                    role = Role.Switch,
                    onClick = {
                        if (state.acceptsAction()) {
                            if (protectedSettings(activity)) dispatch(TvAction.LegacySettings)
                            else {
                                userReduced = !userReduced
                                MelloMotion.setUserReduced(activity, userReduced)
                            }
                        }
                    },
                ) { focused ->
                    SettingsLabel("Reduce motion",
                        if (systemReduced) "On · Android animations are turned off"
                        else "Crossfades instead of lifts, slides and zooms", Modifier.weight(1f))
                    SettingPill(if (userReduced || systemReduced) "On" else "Off", focused, arrows = false)
                }
                Link("Android accessibility", "Animation scale, captions and text size for the whole TV", false) {
                    try {
                        activity.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    } catch (_: ActivityNotFoundException) {
                        Toast.makeText(activity, "Open accessibility in your TV’s system settings", Toast.LENGTH_SHORT).show()
                    } catch (_: SecurityException) {
                        Toast.makeText(activity, "The system restricts access to accessibility settings", Toast.LENGTH_SHORT).show()
                    }
                }
                MelloSettingsButton(state, MelloSettingGroup.Scale,
                    onLocked = { dispatch(TvAction.LegacySettings) })
            }
            Setting.Account -> {
                Link("Switch profile", "Choose a profile, use Guest or sign in") {
                    dispatch(TvAction.LegacyProfile)
                }
                Link("Manage accounts", "Account options and sign-in settings", false) {
                    AccountSettingsPresenter.instance(activity).show()
                }
            }
            Setting.About -> {
                Link("All settings", "Search groups, advanced controls and licenses", run = options::openDirectory)
                if (BuildConfig.MELLO_DIAGNOSTICS) {
                    Link("Diagnostics", "Device report, History audit and player measurements", false) {
                        activity.startActivity(android.content.Intent(activity, app.mello.diagnostics.DiagnosticsActivity::class.java))
                    }
                }
            }
            Setting.Sponsor -> Unit
        }
    }
    FooterHelp(false)
}

@Composable
internal fun SettingsRow(
    modifier: Modifier = Modifier,
    fill: Color = TvColors.Surface2,
    onClick: () -> Unit,
    role: Role = Role.Button,
    content: @Composable RowScope.(Boolean) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val surface = if (focused) TvColors.Surface3 else fill
    Row(
        modifier.fillMaxWidth().height(56.dp)
            .onFocusChanged { focused = it.isFocused }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null, role = role, onClick = onClick,
            )
            .drawBehind {
                // One stable drawing node. No clip layer or outline bitmap for every focused row.
                val radius = 15.dp.toPx()
                if (surface != Color.Transparent) drawRoundRect(surface, cornerRadius = CornerRadius(radius))
                if (focused) {
                    val d = 1.dp.toPx()
                    drawRoundRect(TvColors.Ring, Offset(d, d),
                        Size(size.width - 2 * d, size.height - 2 * d),
                        CornerRadius(radius - d), style = Stroke(2 * d))
                }
            }
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        content(focused)
    }
}

@Composable
internal fun SettingsLabel(label: String, note: String, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.Center) {
        Text(label, fontSize = 16.5.sp, color = TvColors.Text, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, lineHeight = 21.sp)
        Text(note, fontSize = 12.5.sp, color = TvColors.Secondary, maxLines = 1,
            overflow = TextOverflow.Ellipsis, lineHeight = 16.sp)
    }
}

private data class Segment(val key: String, val label: String, val detail: String, val color: Color)
private val segments = listOf(
    Segment(SponsorSegment.CATEGORY_SPONSOR, "Sponsor", "Paid promotions by the creator", Color(0xFF44D793)),
    Segment(SponsorSegment.CATEGORY_SELF_PROMO, "Self-promotion", "Merch, Patreon and other plugs", Color(0xFFFBD648)),
    Segment(SponsorSegment.CATEGORY_INTERACTION, "Interaction reminder", "Like and subscribe requests", Color(0xFFBF85FA)),
    Segment(SponsorSegment.CATEGORY_INTRO, "Intro animation", "Title cards and intro sequences", Color(0xFF63C7ED)),
    Segment(SponsorSegment.CATEGORY_OUTRO, "Endcards and credits", "Outros after the content ends", Color(0xFF7F8EF3)),
    Segment(SponsorSegment.CATEGORY_PREVIEW_RECAP, "Preview and recap", "Previews and previous scenes", Color(0xFF54CEC5)),
    Segment(SponsorSegment.CATEGORY_MUSIC_OFF_TOPIC, "Non-music", "Non-music sections of music videos", Color(0xFFFFA348)),
    Segment(SponsorSegment.CATEGORY_POI_HIGHLIGHT, "Highlight", "Community-selected highlights", Color(0xFFFFA8D5)),
    Segment(SponsorSegment.CATEGORY_FILLER, "Filler", "Off-topic tangents and jokes", Color(0xFF946EFF)),
)

private val sponsorActions = listOf(
    SponsorBlockData.ACTION_DO_NOTHING to "Do nothing",
    SponsorBlockData.ACTION_SKIP_ONLY to "Skip automatically",
    SponsorBlockData.ACTION_SKIP_WITH_TOAST to "Skip and notify",
    SponsorBlockData.ACTION_SHOW_DIALOG to "Show skip button",
)

internal fun nextSponsorAction(current: Int, step: Int): Int {
    val i = sponsorActions.indexOfFirst { it.first == current }
    return sponsorActions[Math.floorMod(i + step, sponsorActions.size)].first
}

private data class BlockState(val enabled: Boolean, val markers: Boolean, val values: Map<String, Int>) {
    val summary: String get() {
        if (!enabled) return "Off"
        val n = values.values.count { it == SponsorBlockData.ACTION_SKIP_ONLY || it == SponsorBlockData.ACTION_SKIP_WITH_TOAST }
        return if (n == 1) "On · 1 auto-skip rule" else "On · $n auto-skip rules"
    }
}

private fun readBlockState(prefs: SponsorBlockData) = BlockState(
    prefs.isSponsorBlockEnabled, prefs.isColorMarkersEnabled,
    segments.associate { it.key to prefs.getAction(it.key) },
)

@Composable
private fun ColumnScope.SponsorSettings(
    block: BlockState,
    first: FocusRequester,
    onToggle: () -> Unit,
    onChange: (String, Int) -> Unit,
    advanced: @Composable (Modifier) -> Unit,
    onBack: () -> Unit,
) {
    Text("Choose what to skip using timestamps shared by the SponsorBlock community.",
        fontSize = 13.sp, lineHeight = 18.sp, color = TvColors.Secondary, maxLines = 2,
        overflow = TextOverflow.Ellipsis)
    Spacer(Modifier.height(10.dp))
    SettingsRow(
        modifier = Modifier.focusRequester(first)
            .semantics { toggleableState = ToggleableState(block.enabled) }
            .returnOnLeft(onBack)
            .focusProperties { up = FocusRequester.Cancel },
        onClick = onToggle, role = Role.Switch,
    ) {
        val note = when {
            !block.enabled -> "Turn on to apply your saved actions"
            block.markers -> "Segments are marked on the timeline"
            else -> "Timeline marks are disabled"
        }
        SettingsLabel("Use SponsorBlock", note, Modifier.weight(1f))
        Box(Modifier.size(42.dp, 24.dp).background(
            if (block.enabled) TvColors.Apricot else TvColors.Surface4, CircleShape,
        ).padding(3.dp), contentAlignment = if (block.enabled) Alignment.CenterEnd else Alignment.CenterStart) {
            Spacer(Modifier.size(18.dp).background(if (block.enabled) Color(0xFF422408) else TvColors.Muted, CircleShape))
        }
    }
    Text("WHAT TO DO WITH EACH SEGMENT", color = TvColors.Muted, fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = .35.sp,
        modifier = Modifier.padding(start = 12.dp, top = 11.dp, bottom = 5.dp))
    LazyColumn(
        Modifier.weight(1f).fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        itemsIndexed(segments, key = { _, segment -> segment.key }) { index, segment ->
            val value = block.values[segment.key]
            val label = sponsorActions.firstOrNull { it.first == value }?.second ?: "Not set"
            SettingsRow(
                modifier = Modifier.focusProperties {
                    if (index == 0) up = first
                }.onPreviewKeyEvent {
                    val key = it.nativeKeyEvent
                    val step = when (key.keyCode) {
                        KeyEvent.KEYCODE_DPAD_LEFT -> -1
                        KeyEvent.KEYCODE_DPAD_RIGHT -> 1
                        else -> return@onPreviewKeyEvent false
                    }
                    if (key.action == KeyEvent.ACTION_DOWN && key.repeatCount == 0) onChange(segment.key, step)
                    true
                },
                fill = Color.Transparent,
                onClick = { onChange(segment.key, 1) },
            ) { focused ->
                Spacer(Modifier.size(8.dp, 20.dp).background(segment.color, CircleShape))
                Spacer(Modifier.width(11.dp))
                SettingsLabel(segment.label, segment.detail, Modifier.weight(1f))
                SettingPill(label, focused, arrows = true)
            }
        }
        item(key = "advanced") {
            advanced(Modifier.returnOnLeft(onBack).focusProperties { down = FocusRequester.Cancel })
        }
    }
    FooterHelp(true)
}

@Composable
private fun SettingPill(label: String, focused: Boolean, arrows: Boolean) {
    val ink = if (focused) TvColors.Surface1 else TvColors.Text
    // Keep the action width and label wrapping fixed when focus enters or leaves.
    Row(Modifier.padding(start = 8.dp)
        .background(if (focused) TvColors.Text else TvColors.Surface3, CircleShape)
        .padding(horizontal = if (arrows) 6.dp else 11.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (arrows) Box(Modifier.size(14.dp)) {
            if (focused) MoreIcon(MoreGlyph.ChevronLeft, ink, Modifier.fillMaxSize())
        }
        Text(label, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, color = ink, maxLines = 1)
        if (arrows) Box(Modifier.size(14.dp)) {
            if (focused) MoreIcon(MoreGlyph.Chevron, ink, Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun FooterHelp(segments: Boolean) {
    Row(Modifier.fillMaxWidth().height(28.dp).padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        @Composable
        fun Hint(key: String, action: String) {
            Text(key, fontSize = 11.5.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold, color = TvColors.Text,
                modifier = Modifier.background(TvColors.Surface3, RoundedCornerShape(4.dp))
                    .padding(horizontal = 5.dp, vertical = 2.dp))
            Text(action, fontSize = 12.5.sp, color = TvColors.Secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.width(3.dp))
        }
        if (segments) {
            Hint("← →", "Change")
            Hint("↑ ↓", "Move")
        }
        Hint("Back", "Categories")
    }
}
