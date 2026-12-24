package app.tubio.expressive

import android.animation.ValueAnimator
import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import android.view.View
import android.view.accessibility.AccessibilityManager
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.convx.music.ui.tubio.TubioGlyph
import com.convx.music.ui.tubio.TubioIcon
import com.convx.music.ui.tv.TubioBridge
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import com.liskovsoft.mediaserviceinterfaces.oauth.Account
import com.liskovsoft.smartyoutubetv2.common.app.presenters.BrowsePresenter
import com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs.AccountSelectionPresenter
import com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs.VideoActionPresenter
import com.liskovsoft.smartyoutubetv2.common.app.presenters.service.SidebarService
import com.liskovsoft.smartyoutubetv2.common.misc.MediaServiceManager
import com.liskovsoft.smartyoutubetv2.common.prefs.AccountsData
import com.liskovsoft.smartyoutubetv2.common.prefs.GeneralData
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData
import com.liskovsoft.smartyoutubetv2.common.utils.TubioMusicLauncher
import com.liskovsoft.smartyoutubetv2.tv.R

object ExpressiveBranding {
    private fun prefs(context: Context) =
        context.getSharedPreferences("selka_appearance", Context.MODE_PRIVATE)

    @JvmStatic fun youtubeStyle(context: Context) = prefs(context).getBoolean("youtube_style", false)

    @JvmStatic fun markPreview(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean("expressive_enabled", enabled).apply()
        MelloMotion.load(context)
    }

    fun setYoutubeStyle(context: Context, enabled: Boolean): Boolean {
        val pm = context.packageManager
        val selka = ComponentName(context, "app.tubio.expressive.SelkaLauncher")
        val youtube = ComponentName(context, "app.tubio.expressive.YoutubeStyleLauncher")
        val on = if (enabled) youtube else selka
        val off = if (enabled) selka else youtube
        val flags = PackageManager.DONT_KILL_APP
        val beforeOn = pm.getComponentEnabledSetting(on)
        return try {
            if (Build.VERSION.SDK_INT >= 33) {
                pm.setComponentEnabledSettings(listOf(
                    PackageManager.ComponentEnabledSetting(on, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, flags),
                    PackageManager.ComponentEnabledSetting(off, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, flags),
                ))
            } else {
                pm.setComponentEnabledSetting(on, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, flags)
                pm.setComponentEnabledSetting(off, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, flags)
            }
            prefs(context).edit().putBoolean("youtube_style", enabled).apply()
            true
        } catch (e: RuntimeException) {
            runCatching { pm.setComponentEnabledSetting(on, beforeOn, flags) }
            Toast.makeText(context, "Branding could not change", Toast.LENGTH_SHORT).show()
            false
        }
    }

    @JvmStatic fun showInAppSplash(activity: Activity) {
        val splash = ComposeView(activity).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                Box(
                    Modifier.fillMaxSize().background(if (youtubeStyle(activity)) Color.Black else TvColors.Background),
                    contentAlignment = Alignment.Center,
                ) {
                    BrandMark(youtubeStyle(activity), showName = true, large = true)
                }
            }
        }
        activity.setContentView(splash)
    }
}

/** Compose owns the root. Inflate a compatibility host only for unsupported entry points. */
internal class ExpressiveBrowse(
    private val activity: Activity,
    private val session: BrowseSession<Account>,
    private val container: FrameLayout,
) {
    private var overlay: ComposeView? = null
    val isMounted get() = overlay != null
    private var booted = false
    private var presentation by mutableStateOf<BrowsePresentation?>(null)
    private var resumed = false
    private var frames: MelloPerf.FrameMonitor? = null

    fun onResume() {
        resumed = true
        if (frames == null) frames = MelloPerf.frameMonitor(activity, "browse")
        val next = session.resume(
            allowed = isBrowseAllowed(),
            selectedProfile = { AccountSelectionPresenter.instance(activity).selectedAccount },
            takeMusicReturn = { TubioBridge.consumeTvDestination() },
        )
        if (next == null) {
            remove()
            return
        }
        val section = BrowsePresenter.instance(activity).takeBootstrapSection().let {
            if (!booted && it < 0) SidebarService.instance(activity).bootSectionId else it
        }
        booted = true
        val page = when (section) {
            MediaGroup.TYPE_HOME -> TvPage.Home
            MediaGroup.TYPE_SEARCH -> TvPage.Search
            MediaGroup.TYPE_HISTORY, MediaGroup.TYPE_USER_PLAYLISTS -> TvPage.Library
            MediaGroup.TYPE_SUBSCRIPTIONS -> TvPage.Subscriptions
            MediaGroup.TYPE_SHORTS -> TvPage.Shorts
            MediaGroup.TYPE_SETTINGS -> if (isSettingsAllowed()) TvPage.Settings else null
            else -> null
        }
        if (section >= 0 && page == null) {
            removePermanently()
            BrowsePresenter.instance(activity).selectSection(section)
            return
        }
        presentation = if (page != null && (section != MediaGroup.TYPE_HOME || next.screen.page == TvPage.Home))
            session.move(next, BrowseRoute.Screen(page)) ?: next else next
        if (overlay == null) attach()
    }

    fun onPause() {
        resumed = false
        frames?.stop()
        frames = null
        session.pause()
    }

    private fun isBrowseAllowed() = canBrowse(
        passwordAccepted = AccountsData.instance(activity).isPasswordAccepted,
        childMode = GeneralData.instance(activity).isChildModeEnabled,
    )

    private fun isSettingsAllowed() = canOpenSettings(
        browseAllowed = isBrowseAllowed(),
        hasPin = GeneralData.instance(activity).settingsPassword != null,
        sectionEnabled = SidebarService.instance(activity).isSettingsSectionEnabled,
    )

    private fun attach() {
        container.findViewById<View>(R.id.main_frame)?.visibility = View.GONE
        val view = ComposeView(activity).also { host ->
            host.id = R.id.expressive_browse_host
            host.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            host.setContent {
                // Revoke first, then remount on main. A→B→A or Guest→B→Guest while
                // paused must not replay callbacks captured before the round trip.
                DisposableEffect(session, host) {
                    val service = MediaServiceManager.instance()
                    val listener = MediaServiceManager.AccountChangeListener {
                        session.accountChanged()
                        host.post {
                            if (resumed && overlay === host && host.isAttachedToWindow &&
                                !activity.isFinishing && !activity.isDestroyed) onResume()
                        }
                    }
                    service.addAccountListener(listener)
                    onDispose { service.removeAccountListener(listener) }
                }
                val state = presentation ?: return@setContent
                val owns: () -> Boolean = {
                    host.isAttachedToWindow && !activity.isFinishing && !activity.isDestroyed &&
                        session.owns(state.dataEpoch, MediaServiceManager.instance().selectedAccount) &&
                        isBrowseAllowed()
                }
                key(session.restoreScope, state.dataEpoch) {
                    ExpressiveShell(
                        activity, state.restoreEpoch, state.dataEpoch, state.screen,
                        ownsProfile = owns,
                        acceptsAction = { session.active(state) && owns() },
                        move = { target -> if (owns()) session.move(state, target)?.let { presentation = it } },
                        settingsAllowed = ::isSettingsAllowed,
                        legacy = { action ->
                            if (session.active(state) && (!isBrowseAllowed() || owns())) openLegacy(action)
                        },
                        needsClassicRoot = {
                            val access = activity.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
                            // Retain the existing escape for touch exploration and protected sessions.
                            // MotherActivity also calls finish itself for the Oculus workaround.
                            access?.isTouchExplorationEnabled == true || !isBrowseAllowed() ||
                                PlayerTweaksData.instance(activity).isOculusQuestFixEnabled
                        },
                        exitToLegacy = { if (session.active(state)) removePermanently() },
                        // LeanbackActivity owns the user's single/double/disabled exit policy.
                        requestExit = { if (session.active(state) && !activity.isFinishing) activity.finish() },
                    )
                }
            }
        }
        overlay = view
        container.addView(view, FrameLayout.LayoutParams(-1, -1))
    }

    private fun remove() {
        overlay?.let { (it.parent as? ViewGroup)?.removeView(it) }
        overlay = null
        val fallback = container.findViewById<View>(R.id.main_frame)
            ?: activity.layoutInflater.inflate(R.layout.fragment_main, container, false).also { container.addView(it) }
        fallback.visibility = View.VISIBLE
        fallback.requestFocus()
    }

    private fun removePermanently() {
        session.handOff()
        remove()
    }

    private fun openLegacy(action: TvAction) {
        if (!isBrowseAllowed()) {
            remove()
            return
        }
        when (action) {
            is TvAction.Open -> VideoActionPresenter.instance(activity).apply(action.video)
            TvAction.LegacyMusic -> if (!TubioMusicLauncher.launch(activity)) {
                android.widget.Toast.makeText(activity, "Music could not open", android.widget.Toast.LENGTH_SHORT).show()
            }
            TvAction.LegacyProfile -> AccountSelectionPresenter.instance(activity).show(true)
            TvAction.LegacySettings -> {
                // Legacy is responsible for the existing settings PIN and sidebar policy.
                removePermanently()
                if (SidebarService.instance(activity).isSettingsSectionEnabled) {
                    BrowsePresenter.instance(activity).selectSection(MediaGroup.TYPE_SETTINGS)
                }
            }
            TvAction.LegacyHome -> {
                removePermanently()
                BrowsePresenter.instance(activity).selectSection(MediaGroup.TYPE_HOME)
            }
            else -> Unit
        }
    }
}

@Composable
private fun ExpressiveShell(
    activity: Activity,
    externalRestore: Int,
    dataEpoch: Int,
    screen: BrowseRoute.Screen,
    ownsProfile: () -> Boolean,
    acceptsAction: () -> Boolean,
    move: (BrowseRoute.Screen) -> Unit,
    settingsAllowed: () -> Boolean,
    legacy: (TvAction) -> Unit,
    needsClassicRoot: () -> Boolean,
    exitToLegacy: () -> Unit,
    requestExit: () -> Unit,
) {
    val page = screen.page
    // Only the rail reads this in composition. Opening the drawer must not recompose
    // the feed, and a returning Activity must never leave a scrim over restored focus.
    val railOpen = remember(externalRestore, dataEpoch) { mutableStateOf(false) }
    var searchSeed by remember { mutableStateOf<String?>(null) }
    var localRestore by rememberSaveable { mutableIntStateOf(0) }
    var youtubeStyle by remember { mutableStateOf(ExpressiveBranding.youtubeStyle(activity)) }
    val saved = rememberSaveableStateHolder()
    val details = remember(activity, dataEpoch, page) { DetailStack(ownsProfile) }
    DisposableEffect(details) { onDispose { details.close() } }

    fun closeRail() {
        railOpen.value = false
        localRestore++
    }
    fun follow(route: BrowseRoute) {
        when (route) {
            BrowseRoute.LegacyRoot -> return exitToLegacy()
            BrowseRoute.RequestExit -> return requestExit()
            BrowseRoute.LegacySettings -> return legacy(TvAction.LegacySettings)
            BrowseRoute.Music -> legacy(TvAction.LegacyMusic)
            BrowseRoute.DismissRail -> Unit
            is BrowseRoute.Screen -> move(route)
        }
        closeRail()
    }
    fun navigate(destination: TvPage, fromMoreTile: Boolean = false) {
        follow(browseRoute(destination, fromMoreTile, settingsAllowed))
    }
    fun back() = follow(browseBack(page, screen.settingsFromMore, railOpen.value, needsClassicRoot))
    val dispatch: (TvAction) -> Unit = dispatch@{ action ->
        if (!acceptsAction() && action !is TvAction.LegacySettings && action !is TvAction.LegacyHome) return@dispatch
        if (details.top != null) return@dispatch
        when (action) {
            is TvAction.Open -> if (needsClassicRoot()) legacy(action) else details.activate(null, action.video, legacy)
            is TvAction.Search -> {
                searchSeed = action.query
                navigate(TvPage.Search)
            }
            TvAction.Rail -> railOpen.value = true
            TvAction.Close -> back()
            is TvAction.Navigate -> navigate(action.page, fromMoreTile = page == TvPage.More)
            is TvAction.SetYoutubeBranding -> if (settingsAllowed()) {
                if (ExpressiveBranding.setYoutubeStyle(activity, action.enabled)) youtubeStyle = action.enabled
            }
            else -> legacy(action)
        }
    }

    LaunchedEffect(page, dataEpoch, externalRestore) {
        if (page == TvPage.Settings && !settingsAllowed()) legacy(TvAction.LegacySettings)
    }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        MelloPerf.firstFrame()
    }
    MaterialTheme(
        colorScheme = darkColorScheme(
            background = TvColors.Background, surface = TvColors.Surface1,
            onSurface = TvColors.Text, onBackground = TvColors.Text,
            surfaceVariant = TvColors.Surface2, onSurfaceVariant = TvColors.Secondary,
            primary = TvColors.Apricot, onPrimary = TvColors.Background,
            primaryContainer = TvColors.AccentContainer, onPrimaryContainer = TvColors.Ring,
            secondaryContainer = TvColors.Selected,
        )
    ) {
        BackHandler { back() }
        TvDesignViewport {
        val homeCache = remember(dataEpoch) { HomeCache() }
        val preview = (activity as? com.liskovsoft.smartyoutubetv2.tv.ui.browse.BrowseActivity)?.preview
        Box(Modifier.fillMaxSize().background(TvColors.Background)) {
            // One instance per real input change: a fresh object every shell frame (rail,
            // detail overlay) would make every page recompose instead of skipping.
            val restore = externalRestore + localRestore
            val state = remember(activity, page, restore, dataEpoch, youtubeStyle, ownsProfile, acceptsAction) {
                TvUiState(activity, page, restore, dataEpoch, youtubeStyle, ownsProfile, acceptsAction)
            }
            Box(Modifier.fillMaxSize().padding(start = 88.dp)) {
                saved.SaveableStateProvider(page.name) {
                    when (page) {
                        TvPage.Home -> CompositionLocalProvider(LocalPreview provides preview, LocalHomeCache provides homeCache) {
                            ExpressiveHome(state, dispatch)
                        }
                        TvPage.Search -> ExpressiveSearch(state, dispatch, searchSeed) { searchSeed = null }
                        TvPage.Subscriptions -> ExpressiveSubscriptions(state, dispatch)
                        TvPage.Library -> ExpressiveLibrary(state, dispatch)
                        TvPage.More -> ExpressiveMore(state, dispatch)
                        TvPage.Settings -> if (settingsAllowed()) ExpressiveSettings(state, dispatch)
                        TvPage.Shorts -> ExpressiveShorts(state, dispatch)
                        TvPage.Music -> Unit
                    }
                }
            }
            TvRail(state, railOpen, ::closeRail, { navigate(it) }) {
                closeRail()
                legacy(TvAction.LegacyProfile)
            }
            // The originating page remains mounted, with the same card and scroll position.
            DetailHost(state, details, legacy) { localRestore++ }
        }
        }
    }
}

private val mainDestinations = listOf(
    TvPage.Home to TubioIcon.Home,
    TvPage.Search to TubioIcon.Search,
    TvPage.Subscriptions to TubioIcon.Video,
    TvPage.Library to TubioIcon.Library,
    TvPage.Music to TubioIcon.Music,
    TvPage.More to TubioIcon.More,
)

@Composable
private fun TvRail(
    state: TvUiState,
    open: MutableState<Boolean>,
    close: () -> Unit,
    select: (TvPage) -> Unit,
    profile: () -> Unit,
) {
    val expanded = open.value
    val current = remember { FocusRequester() }
    val railPage = if (state.page == TvPage.Shorts) TvPage.More else state.page
    val name = remember(state.dataEpoch, state.restoreEpoch) {
        AccountSelectionPresenter.instance(state.activity).selectedAccount?.name
            ?.trim()?.takeIf { it.isNotEmpty() } ?: "Guest"
    }
    val reveal = remember { Animatable(0f) }
    LaunchedEffect(expanded) {
        if (!expanded) {
            reveal.snapTo(0f)
            return@LaunchedEffect
        }
        current.requestFocus()
        if (MelloMotion.animate()) reveal.animateTo(1f, tween(300))
        else reveal.snapTo(1f)
    }
    if (expanded) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .67f))
            .focusProperties { canFocus = false }
            .clickable(interactionSource = remember { MutableInteractionSource() },
                indication = null, onClick = close))
    }

    // The 960 x 540 design grid maps to 1920 x 1080 at 2x. Keep targets, glyphs,
    // spacing and labels in proportion on shorter TVs; stay inside the 88dp gutter.
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val scale = minOf(maxWidth.value / 960f, maxHeight.value / 540f, 1.15f)
        val density = LocalDensity.current
        val railDensity = remember(scale, density) {
            Density(density.density * scale.coerceAtLeast(.1f), density.fontScale)
        }
        CompositionLocalProvider(LocalDensity provides railDensity) {
            val panel = if (expanded) {
                Modifier.width(200.dp)
                    // Read animation in draw, not measurement: no per-frame text reflow.
                    .drawWithContent {
                        val edge = 80.dp.toPx()
                        clipRect(right = edge + (size.width - edge) * reveal.value) {
                            this@drawWithContent.drawContent()
                        }
                    }
                    .background(TvColors.Surface1, RoundedCornerShape(topEnd = 20.dp, bottomEnd = 20.dp))
            } else Modifier.width(80.dp).background(TvColors.Background)
            Column(
                panel.fillMaxHeight().padding(top = 24.dp, bottom = 32.dp)
                    .onPreviewKeyEvent { event ->
                        if (!expanded || event.type != KeyEventType.KeyDown) false
                        else when (event.key) {
                            Key.DirectionRight -> { close(); true }
                            Key.DirectionLeft -> true
                            else -> false
                        }
                    }
                    // Late feed results must not reclaim focus underneath the scrim.
                    // Right, Back and OK clear open before the page restores its target.
                    .focusProperties { onExit = { if (open.value) cancelFocusChange() } }
                    .focusGroup(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.width(if (expanded) 150.dp else 28.dp).height(34.dp),
                    contentAlignment = Alignment.CenterStart) {
                    BrandMark(state.youtubeBranding, expanded)
                }
                Spacer(Modifier.height(26.dp))
                mainDestinations.forEachIndexed { index, (page, icon) ->
                    if (index > 0) Spacer(Modifier.height(8.dp))
                    RailDestination(
                        page.name, icon, expanded, railPage == page,
                        modifier = if (railPage == page) Modifier.focusRequester(current) else Modifier,
                        first = index == 0, onEnter = { open.value = true },
                    ) { if (!expanded) open.value = true else select(page) }
                }
                Spacer(Modifier.weight(1f))
                RailDestination(
                    "Settings", TubioIcon.Settings, expanded, railPage == TvPage.Settings,
                    modifier = if (railPage == TvPage.Settings) Modifier.focusRequester(current) else Modifier,
                    onEnter = { open.value = true },
                ) { if (!expanded) open.value = true else select(TvPage.Settings) }
                Spacer(Modifier.height(6.dp))
                RailDestination(name, TubioIcon.Artist, expanded, false,
                    isProfile = true, onEnter = { open.value = true }) {
                    if (!expanded) open.value = true else profile()
                }
            }
        }
    }
}

@Composable
private fun RailDestination(
    label: String,
    icon: TubioIcon,
    expanded: Boolean,
    active: Boolean,
    modifier: Modifier = Modifier,
    first: Boolean = false,
    isProfile: Boolean = false,
    onEnter: () -> Unit,
    click: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val fg = when {
        focused -> TvColors.Background
        active -> TvColors.Apricot
        else -> TvColors.Secondary
    }
    val plate = when {
        focused -> TvColors.Ring
        active -> TvColors.Selected
        else -> Color.Transparent
    }
    Row(
        modifier.width(if (expanded) 176.dp else 40.dp).height(40.dp)
            .focusProperties {
                if (first) up = FocusRequester.Cancel
                if (isProfile) down = FocusRequester.Cancel
            }
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused && !expanded) onEnter()
            }
            .background(plate, if (focused) RoundedCornerShape(14.dp) else CircleShape)
            .semantics {
                selected = active
                if (!expanded) contentDescription = if (isProfile) "Switch profile: $label" else label
            }
            .clickable(interactionSource = remember { MutableInteractionSource() },
                indication = null, onClick = click),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(if (expanded) 46.dp else 40.dp), contentAlignment = Alignment.Center) {
            if (isProfile) {
                Box(Modifier.size(30.dp).background(TvColors.Surface4, CircleShape),
                    contentAlignment = Alignment.Center) {
                    TubioGlyph(icon, 18.dp, TvColors.Text)
                }
            } else TubioGlyph(icon, 22.dp, fg)
        }
        if (expanded) {
            Column(Modifier.weight(1f)) {
                Text(label, color = fg, fontSize = 15.sp, lineHeight = 18.sp,
                    fontWeight = if (active || focused) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (isProfile) Text("Switch profile", color = fg, fontSize = 11.5.sp, lineHeight = 14.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (active) Box(Modifier.size(5.dp).background(fg, CircleShape))
            Spacer(Modifier.width(12.dp))
        }
    }
}

@Composable
internal fun BrandMark(youtube: Boolean, showName: Boolean, large: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (large) 13.dp else 8.dp)) {
        val side = if (large) 71.dp else 28.dp
        if (youtube) {
            Canvas(Modifier.size(side, if (large) 49.dp else 17.dp)) {
                drawRoundRect(Color(0xffff0033), cornerRadius = CornerRadius(size.height * .22f))
                drawPath(Path().apply {
                    moveTo(size.width * .42f, size.height * .23f)
                    lineTo(size.width * .42f, size.height * .77f)
                    lineTo(size.width * .69f, size.height * .5f)
                    close()
                }, Color.White)
            }
        } else {
            Image(
                painter = painterResource(R.drawable.selka_mark),
                contentDescription = if (showName) null else stringResource(R.string.expressive_selka_name),
                modifier = Modifier.size(side),
            )
        }
        if (showName) Text(
            if (youtube) "YouTube" else "Mello", color = TvColors.Text,
            fontSize = if (large) 36.sp else 18.sp, fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}
