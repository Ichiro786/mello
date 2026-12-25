package app.tubio.expressive

import android.animation.ValueAnimator
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import coil3.compose.AsyncImage
import com.liskovsoft.smartyoutubetv2.common.app.presenters.YTSignInPresenter
import com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs.AccountSelectionPresenter
import com.liskovsoft.smartyoutubetv2.common.prefs.AccountsData
import com.liskovsoft.smartyoutubetv2.common.prefs.GeneralData
import com.liskovsoft.smartyoutubetv2.common.prefs.ProfilePresentation
import com.liskovsoft.youtubeapi.service.internal.MelloProfiles as ProfileAuthority
import com.liskovsoft.smartyoutubetv2.tv.R
import com.liskovsoft.smartyoutubetv2.tv.ui.profiles.ProfilePickerActivity

/** Fresh, non-saveable roster on every resume. Only this boundary can see service objects. */
object MelloProfiles {
    private fun allowed(host: ProfilePickerActivity) = canBrowse(
        AccountsData.instance(host).isPasswordAccepted, GeneralData.instance(host).isChildModeEnabled,
    )

    @JvmStatic
    fun show(host: ProfilePickerActivity, classic: Runnable): Boolean {
        if (!allowed(host)) return false
        val binding = ProfilePresentation()
        val roster = ProfileRoster(AccountSelectionPresenter.instance(host).accounts) { it.isSelected }
        val selected = binding.highlight(roster.selectedIndex)
        val cards = roster.items.mapIndexed { index, account ->
            ProfileCard(
                ProfilePresentation.label(roster.items, index, host.getString(R.string.mello_profiles_unnamed, index + 1)),
                account.avatarImageUrl,
            )
        }
        val view = ComposeView(host)
        view.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
        view.setContent {
            MelloProfilePicker(cards, selected) { slot ->
                // Don't accept a held key from the last picker after sign-in or a profile lock.
                if (!view.isAttachedToWindow || host.isFinishing || host.isDestroyed ||
                    !host.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
                ) return@MelloProfilePicker
                if (!binding.isCurrent || !allowed(host)) {
                    classic.run()
                    return@MelloProfilePicker
                }
                val presenter = AccountSelectionPresenter.instance(host)
                roster.choose(
                    index = slot,
                    current = presenter.accounts,
                    guest = {
                        presenter.selectAccount(null)
                        if (ProfileAuthority.isUnavailable()) classic.run() else host.finish()
                    },
                    account = { account ->
                        if (!account.isSelected) presenter.selectAccount(account)
                        if (ProfileAuthority.isUnavailable()) classic.run() else host.finish()
                    },
                    add = { YTSignInPresenter.instance(host).start() },
                    stale = { classic.run() },
                )
            }
        }
        host.setContentView(view)
        return true
    }
}

internal data class ProfileCard(val title: String, val avatarUrl: String? = null)

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun MelloProfilePicker(accounts: List<ProfileCard>, selectedIndex: Int, onChoose: (Int) -> Unit) {
    MaterialTheme(colorScheme = darkColorScheme(primary = TvColors.Apricot, background = TvColors.Background)) {
        BoxWithConstraints(
            Modifier.fillMaxSize().background(TvColors.Background)
                .testTag("mello_profiles").semantics { testTagsAsResourceId = true },
            contentAlignment = Alignment.Center,
        ) {
            val compact = maxWidth < 670.dp || maxHeight < 350.dp || LocalDensity.current.fontScale > 1.4f
            val edge = if (compact) 20.dp else maxWidth * .065f
            Row(
                Modifier.padding(horizontal = edge, vertical = if (compact) 16.dp else 36.dp)
                    .widthIn(max = if (compact) 540.dp else 940.dp).fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!compact) {
                    Column(Modifier.weight(.92f)) {
                        ProfileArt()
                        Spacer(Modifier.height(24.dp))
                        ProfileHeading(false)
                        Spacer(Modifier.height(10.dp))
                        Text(stringResource(R.string.mello_profiles_hint), color = TvColors.Secondary,
                            fontSize = 17.sp, lineHeight = 23.sp)
                    }
                    Spacer(Modifier.width(34.dp))
                }
                Column(Modifier.weight(1.08f)) {
                    if (compact) {
                        ProfileHeading(true)
                        Spacer(Modifier.height(12.dp))
                    }
                    key(accounts, selectedIndex) {
                        ProfileChoices(accounts, selectedIndex, onChoose)
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfileHeading(compact: Boolean) {
    Text(
        stringResource(R.string.mello_profiles_title), Modifier.semantics { heading() },
        color = TvColors.Text, fontWeight = FontWeight.Bold,
        fontSize = if (compact) 24.sp else 40.sp, lineHeight = if (compact) 28.sp else 43.sp,
        letterSpacing = (-.8).sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
    )
}

/** Small local M3-style flower/person illustration. No filters or endless TV idle animation. */
@Composable
private fun ProfileArt() {
    Canvas(Modifier.size(92.dp)) {
        val r = size.minDimension / 2
        repeat(10) { i ->
            rotate(36f * i) {
                drawCircle(TvColors.Apricot, .31f * r, Offset(r, .31f * r))
            }
        }
        drawCircle(TvColors.Apricot, .73f * r)
        drawCircle(TvColors.Background, .20f * r, Offset(r, .76f * r))
        drawArc(TvColors.Background, 180f, 180f, true, Offset(.59f * r, 1.06f * r),
            androidx.compose.ui.geometry.Size(.82f * r, .68f * r))
    }
}

@Composable
private fun ProfileChoices(accounts: List<ProfileCard>, selectedIndex: Int, onChoose: (Int) -> Unit) {
    val active = selectedIndex.takeIf { it in 0..accounts.size } ?: -1
    val focus = active.coerceAtLeast(0)
    val last = accounts.size + 1
    val targets = remember(last) { List(last + 1) { FocusRequester() } }
    val scroll = rememberScrollState()
    val move = remember { MelloMotion.animate() }
    Column(Modifier.verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (slot in 0..last) {
            val item = accounts.getOrNull(slot - 1)
            val title = when (slot) {
                0 -> stringResource(R.string.tubio_profiles_guest)
                last -> stringResource(R.string.tubio_profiles_add)
                else -> item?.title?.trim()?.takeIf { it.isNotEmpty() }
                    ?: stringResource(R.string.mello_profiles_unnamed, slot)
            }
            val note = when (slot) {
                0 -> stringResource(R.string.mello_profiles_guest_hint)
                last -> stringResource(R.string.mello_profiles_add_hint)
                else -> null
            }
            val tag = when (slot) {
                0 -> "mello_profile_guest"
                last -> "mello_profile_add"
                else -> "mello_profile_account_${slot - 1}"
            }
            ProfileTile(
                title, note, item?.avatarUrl, slot, slot == last, slot == active, move,
                Modifier.testTag(tag).focusRequester(targets[slot]).focusProperties {
                    up = targets.getOrNull(slot - 1) ?: FocusRequester.Cancel
                    down = targets.getOrNull(slot + 1) ?: FocusRequester.Cancel
                },
            ) { onChoose(slot) }
        }
    }
    LaunchedEffect(focus, targets) { targets[focus].requestFocus() }
}

@Composable
private fun ProfileTile(
    title: String, note: String?, url: String?, slot: Int, add: Boolean, current: Boolean,
    move: Boolean, modifier: Modifier, onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val corner by animateDpAsState(
        if (focused) 36.dp else 18.dp, tween(if (move && !MelloDevice.low) 150 else 0), label = "profile shape",
    )
    val shape = RoundedCornerShape(corner)
    val ink = if (focused) TvColors.Background else TvColors.Text
    val fill = when {
        focused -> TvColors.Apricot
        current -> TvColors.Selected
        else -> TvColors.Surface2
    }
    Row(
        modifier.fillMaxWidth().heightIn(min = 78.dp)
            .onFocusChanged { focused = it.isFocused }
            .semantics { if (!add) selected = current }
            .clickable(
                interactionSource = remember { MutableInteractionSource() }, indication = null,
                role = Role.Button, onClick = onClick,
            )
            .background(fill, shape)
            .then(if (focused) Modifier.border(2.dp, TvColors.Ring, shape) else Modifier)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(13.dp),
    ) {
        val accent = when (slot % 4) {
            1 -> Color(0xffd6c5ff)
            2 -> Color(0xffb8ebda)
            3 -> Color(0xffffc0b3)
            else -> Color(0xffbddfff)
        }
        Box(
            Modifier.size(48.dp).clip(CircleShape)
                .background(if (slot == 0 || add) TvColors.Surface4 else accent)
                .clearAndSetSemantics { },
            contentAlignment = Alignment.Center,
        ) {
            when {
                add -> Canvas(Modifier.size(22.dp)) {
                    drawLine(TvColors.Text, Offset(0f, center.y), Offset(size.width, center.y),
                        2.4.dp.toPx(), StrokeCap.Round)
                    drawLine(TvColors.Text, Offset(center.x, 0f), Offset(center.x, size.height),
                        2.4.dp.toPx(), StrokeCap.Round)
                }
                slot == 0 -> MoreIcon(MoreGlyph.Account, TvColors.Text, Modifier.size(27.dp))
                else -> {
                    Text(title.substring(0, Character.offsetByCodePoints(title, 0, 1)).uppercase(),
                        color = TvColors.Background, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                        maxLines = 1)
                    if (!url.isNullOrBlank()) AsyncImage(
                        model = url, contentDescription = null, contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
        Column(Modifier.weight(1f)) {
            Text(title, color = ink, fontSize = 18.sp, lineHeight = 23.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (note != null) Text(note, color = if (focused) ink else TvColors.Secondary,
                fontSize = 13.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (current) {
            Text(stringResource(R.string.mello_profiles_current),
                Modifier.background(if (focused) TvColors.Background else TvColors.AccentContainer, CircleShape)
                    .padding(horizontal = 9.dp, vertical = 5.dp),
                color = TvColors.Ring, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        } else MoreIcon(MoreGlyph.Chevron, ink, Modifier.size(19.dp))
    }
}
