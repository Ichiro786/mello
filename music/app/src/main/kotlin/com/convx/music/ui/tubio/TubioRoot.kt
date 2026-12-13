/**
 * Tubio Music (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.convx.music.ui.tubio

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key as keyCode
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.convx.music.playback.PlayerConnection
import com.convx.music.playback.queues.YouTubeQueue
import com.convx.music.ui.tv.TubioBridge
import com.music.innertube.models.WatchEndpoint
import kotlinx.coroutines.CancellationException

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TubioRoot(activity: TubioMusicActivity, model: TubioViewModel, actions: TubioActions) {
    val colors = LocalTubioColors.current
    val connection = activity.playerConnection
    val holder = rememberSaveableStateHolder()

    fun back() {
        val focus = model.top.focus
        when {
            actions.overlay != null -> actions.closeOverlay()
            model.stack.size > 1 -> model.pop()?.let { holder.removeState(it.key) }
            model.submittedQuery != null -> {
                model.clearSearch()
                focus.restore("search")
            }
            model.tab != HubTab.HOME -> {
                model.tab = HubTab.HOME
                focus.restore("tab/HOME")
            }
            else -> activity.finish()
        }
    }

    CompositionLocalProvider(
        LocalTubioActions provides actions,
        LocalBringIntoViewSpec provides TubioBringIntoView,
    ) {
        BackHandler { back() }
        Box(Modifier.fillMaxSize().background(colors.canvas)) {
            val pending = activity.pendingHandoff
            if (pending != null) {
                // Avoid fetching the hub and composing its rows behind an incoming track.
                key(pending) { OpeningMusic(activity, pending, connection, actions) }
                return@Box
            }
            val entry = model.top
            key(entry.key) {
                holder.SaveableStateProvider(entry.key) {
                    CompositionLocalProvider(LocalFocusMemory provides entry.focus) {
                        ScreenContent(entry.screen, model, connection) { back() }
                    }
                }
            }
            actions.overlay?.let { overlay ->
                key(overlay) { OverlayHost(overlay, onDismiss = actions::closeOverlay) }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun ScreenContent(screen: Screen, model: TubioViewModel, connection: PlayerConnection?, onBack: () -> Unit) {
    val actions = LocalTubioActions.current
    val repository = actions.repository
    when (screen) {
        Screen.Player -> PlayerScreen(model, connection, onBack)
        else -> Box(Modifier.fillMaxSize()) {
            // The page runs underneath the rail and the mini player, so the D-pad cannot find it
            // from them by geometry. They are pointed at it, and it returns to where it was left.
            val page = remember { FocusRequester() }
            Box(Modifier.fillMaxSize().focusRequester(page).focusRestorer().focusGroup()) {
                when (screen) {
                    Screen.Hub -> HubScreen(model)
                    is Screen.Artist -> ArtistScreen(model, screen.id, onBack)
                    is Screen.Album -> CollectionScreen(model, "album/${screen.id}", { repository.album(screen.id) }, onBack)
                    is Screen.Playlist -> CollectionScreen(model, "playlist/${screen.id}", { repository.playlist(screen.id) }, onBack)
                    is Screen.LocalPlaylist -> {
                        val key = "local/${screen.id}"
                        // Local playlists change as songs are saved to them.
                        LaunchedEffect(key) { model.refresh(key) { repository.localPlaylist(screen.id, screen.title) } }
                        CollectionScreen(model, key, { repository.localPlaylist(screen.id, screen.title) }, onBack)
                    }
                    is Screen.AccountPlaylist -> CollectionScreen(
                        model,
                        "account/${screen.id}",
                        { repository.accountPlaylist(screen.id, screen.title) },
                        onBack,
                    )
                    is Screen.MoodPage -> MoodScreen(model, screen, onBack)
                    Screen.Player -> Unit
                }
            }
            Rail(model, connection, page, Modifier.align(Alignment.CenterStart))
            if (connection != null) MiniPlayer(connection, page, Modifier.align(Alignment.BottomEnd), actions::openPlayer)
        }
    }
}

/** The floating rail of Tubio Desktop, with the destinations that exist inside music mode. */
@Composable
private fun Rail(model: TubioViewModel, connection: PlayerConnection?, page: FocusRequester, modifier: Modifier) {
    val context = LocalContext.current
    val actions = LocalTubioActions.current
    val memory = LocalFocusMemory.current
    val shape = CircleShape
    val brand = musicBrand(context)
    val hideLogo = remember { TubioBridge.embeddedCallbacks?.hideLogo(context) == true }
    Box(
        modifier
            .padding(start = 16.dp, top = 17.dp, bottom = 17.dp)
            .width(64.dp)
            .fillMaxHeight()
            .onPreviewKeyEvent {
                // Right goes back to exactly where you were; otherwise into the page's first element.
                val back = memory.pageKey
                if (back != null && it.keyCode == Key.DirectionRight && it.type == KeyEventType.KeyDown) {
                    memory.restore(back)
                    true
                } else {
                    false
                }
            }
            .clip(shape)
            .background(Color(0xE61E1F25))
            .border(1.dp, Color(0x24FFFFFF), shape),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(top = 16.dp).focusSection(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (!hideLogo) {
                MusicPlayerMark(brand, Modifier.size(36.dp))
            }
            Spacer(Modifier.height(16.dp))
            RailButton(TubioIcon.Search, "rail/search", page) {
                model.showHub()
                model.editSearch = true
            }
            RailButton(TubioIcon.Home, "rail/home", page) { TubioBridge.openTubio(context) }
            RailButton(TubioIcon.Music, "rail/music", page, active = true) {
                if (connection?.mediaMetadata?.value != null) actions.openPlayer() else model.selectTab(HubTab.HOME)
            }
            Spacer(Modifier.height(26.dp))
            RailButton(TubioIcon.History, "rail/history", page) { model.selectTab(HubTab.STATS) }
            RailButton(TubioIcon.Playlists, "rail/playlists", page) { model.selectTab(HubTab.LIBRARY) }
            Spacer(Modifier.height(26.dp))
            RailButton(TubioIcon.Compass, "rail/explore", page) { model.selectTab(HubTab.EXPLORE) }
            // Connect a phone with a TV code; casts from YouTube Music then play here
            RailButton(TubioIcon.Cast, "rail/link", page) { TubioBridge.embeddedCallbacks?.linkPhone(context) }
            RailButton(TubioIcon.Artist, "rail/account", page) { actions.signIn() }
        }
    }
}

@Composable
private fun RailButton(
    icon: TubioIcon,
    key: String,
    page: FocusRequester,
    active: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = LocalTubioColors.current
    Box(
        Modifier
            .padding(vertical = 7.dp)
            .focusProperties { right = page }
            .tubioFocusable(radius = 18.dp, key = key, ringOffset = 3.dp, onClick = onClick)
            .size(36.dp)
            .clip(CircleShape)
            .background(if (active) colors.pillWhite else Color(0x14FFFFFF)),
        contentAlignment = Alignment.Center,
    ) {
        TubioGlyph(icon, 22.dp, if (active) colors.onWhite else colors.textPrimary)
    }
}

/** The desktop's floating now-playing card; OK returns to the player. */
@Composable
private fun MiniPlayer(connection: PlayerConnection, page: FocusRequester, modifier: Modifier, onOpen: () -> Unit) {
    val song = connection.mediaMetadata.collectAsState().value ?: return
    val playing by connection.isPlaying.collectAsState()
    val colors = LocalTubioColors.current
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier
            .padding(end = 20.dp, bottom = 20.dp)
            .width(300.dp)
            .focusProperties {
                up = page
                left = page
            }
            .tubioFocusable(radius = 16.dp, key = MINI_KEY, scale = 1.04f, onClick = onOpen)
            .glass(shape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        TubioArt(song.thumbnailUrl, 44.dp, radius = 9.dp)
        Column(Modifier.weight(1f)) {
            TText(song.title, tubioText(13f, FontWeight.SemiBold))
            TText(song.artistLine(), tubioText(11.5f), color = colors.textSecondary)
        }
        TubioGlyph(if (playing) TubioIcon.Pause else TubioIcon.Play, 15.dp, colors.textPrimary, filled = true)
    }
}

/** A cancellable handoff, isolated from the previous page's saved focus and scroll state. */
@Composable
private fun OpeningMusic(
    activity: TubioMusicActivity,
    request: MusicHandoff,
    connection: PlayerConnection?,
    actions: TubioActions,
) {
    var retry by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    fun cancel() = activity.finishHandoff(request)
    BackHandler { cancel() }

    LaunchedEffect(connection, retry) {
        val player = connection ?: return@LaunchedEffect
        failed = false
        try {
            val sent = request.dispatch(
                isCurrent = {
                    activity.isOwnerActive() && player.service.hasLiveOwner() &&
                        activity.pendingHandoff === request && activity.playerConnection === player
                },
                preload = actions.repository::songFor,
            ) { preload ->
                player.playQueue(
                    YouTubeQueue(WatchEndpoint(videoId = request.videoId, playlistId = request.playlistId), preload),
                    force = true,
                )
            }
            if (sent && activity.isOwnerActive() && player.service.hasLiveOwner()) {
                activity.finishHandoff(request)
                actions.closeOverlay()
                actions.openPlayer()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        }
    }

    CompositionLocalProvider(LocalFocusMemory provides remember(failed) { FocusMemory() }) {
        Column(
            Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterVertically),
        ) {
            if (!failed) TubioSpinner(26.dp)
            val brand = musicBrand(LocalContext.current)
            TText(if (failed) "Couldn't open $brand Music." else "Opening $brand Music…",
                tubioText(22f, FontWeight.SemiBold))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                if (failed) {
                    TubioPill("Try again", selected = true, key = "handoff/retry", isDefault = true) { retry++ }
                }
                TubioPill("Cancel", icon = TubioIcon.Back, key = "handoff/cancel", isDefault = !failed) { cancel() }
            }
        }
    }
}
