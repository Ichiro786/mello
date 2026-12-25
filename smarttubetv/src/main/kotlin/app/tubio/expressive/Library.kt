package app.tubio.expressive

import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video
import com.liskovsoft.smartyoutubetv2.common.prefs.GeneralData
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager

private val libraryTabs = linkedMapOf(
    LIB_HISTORY to "History", LIB_LATER to "Watch later", LIB_LIKED to "Liked videos", LIB_PLAYLISTS to "Playlists",
)

@Composable
fun ExpressiveLibrary(state: TvUiState, dispatch: (TvAction) -> Unit) {
    key(state.dataEpoch) {
        val signed = YouTubeServiceManager.instance().signInService.isSigned && !state.collectionLocked()
        val historyEnabled = GeneralData.instance(state.activity).historyState != GeneralData.HISTORY_DISABLED
        var tab by rememberSaveable { mutableStateOf(LIB_HISTORY) }
        val focus = rememberCollectionFocus(state, tab)
        val index = collectionFeed(state, "playlist-index", signed) { playlistsObserve }
        val playlists = remember(index?.items) {
            index?.items.orEmpty().filter { it.collectionKey !in libraryTabs && !it.collectionKey.startsWith("collection:") }
                .distinctBy(Video::collectionKey)
        }
        val selection = remember(playlists, tab) {
            if (tab in libraryTabs) null else playlists.firstOrNull { it.collectionKey == tab }
        }
        val local = remember(state.restoreEpoch, tab, historyEnabled) {
            if (historyEnabled && tab == LIB_HISTORY) state.localLibraryHistory() else emptyList()
        }
        val canLoad = signed && tab != LIB_PLAYLISTS && (tab != LIB_HISTORY || historyEnabled) &&
            (tab in libraryTabs || selection != null)
        val collection = collectionFeed(state, "library:$tab", canLoad) {
            if (tab == LIB_HISTORY) historyObserve else playlistSource(tab, selection)
        }
        // Video.equals is ID-based; include the resume epoch to reflect new watch progress.
        val resume = if (tab == LIB_HISTORY) state.restoreEpoch else 0
        val cards = remember(local, collection?.items, resume) {
            val remote = collection?.items.orEmpty()
            if (tab == LIB_HISTORY) {
                if (!signed || (remote.isEmpty() && (collection?.loading == true || collection?.failed == true))) local
                else remote
            } else remote.filter { !it.videoId.isNullOrBlank() }.distinctBy { it.videoId }
        }

        Row(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxHeight().width(214.dp).padding(top = 22.dp)) {
                Text("Library", color=TvColors.Text, fontWeight=FontWeight.ExtraBold,
                    fontSize=28.sp, lineHeight=36.sp, maxLines=1)
                LazyColumn(
                    Modifier.fillMaxSize().offset(x=(-6).dp).focusRestorer().focusGroup(),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    contentPadding = PaddingValues(top=12.dp, start=6.dp, end=18.dp, bottom=28.dp),
                ) {
                    for ((key, label) in libraryTabs) {
                        item(key = key) {
                            val count = when {
                                key == LIB_PLAYLISTS && playlists.isNotEmpty() -> playlists.size
                                key == tab && cards.isNotEmpty() -> cards.size
                                else -> null
                            }
                            LibraryChoice(key, label, tab == key, focus, dispatch,
                                count = count?.toString()?.plus(if (key == LIB_PLAYLISTS && index?.canContinue == true ||
                                    key != LIB_PLAYLISTS && collection?.canContinue == true) "+" else "")) {
                                tab = key
                            }
                        }
                    }
                    if (playlists.isNotEmpty()) item {
                        Text("YOUR PLAYLISTS", Modifier.padding(start=12.dp, top=12.dp, bottom=3.dp),
                            fontWeight=FontWeight.SemiBold, fontSize=11.sp, lineHeight=16.sp, color=TvColors.Muted)
                    }
                    itemsIndexed(playlists, key = { _, p -> p.collectionKey }) { n, playlist ->
                        LibraryChoice(playlist.collectionKey, playlist.getTitle().orEmpty(),
                            tab == playlist.collectionKey, focus, dispatch, playlist = playlist,
                            onVisit = { if (n >= playlists.size - 3 && index?.failed == false) index.more() }) {
                            tab = playlist.collectionKey
                        }
                    }
                    if (index?.failed == true) item {
                        CollectionButton("Retry playlists", focus, "index-retry") {
                            if (index.canContinue) index.more() else index.reload()
                        }
                    }
                }
            }
            key(tab) {
                Column(Modifier.weight(1f).fillMaxHeight()
                    .background(TvColors.Surface1, RoundedCornerShape(topStart = 24.dp))
                    .verticalScroll(rememberScrollState()).padding(top = 24.dp, bottom = 28.dp)) {
                    val heading = libraryTabs[tab] ?: selection?.getTitle() ?: "Playlist"
                    val canPlay = remember(cards) { cards.any { !it.isUnplayable && !it.isUpcoming } }
                    val summary = remember(cards, collection?.canContinue, playlists.size, tab, resume) {
                        when {
                            tab == LIB_PLAYLISTS -> if (playlists.isEmpty()) "" else "${playlists.size} playlists"
                            cards.isNotEmpty() -> librarySummary(cards, collection?.canContinue == true)
                            else -> ""
                        }
                    }
                    val sidebar = { if (!focus.request(tab)) focus.request(LIB_HISTORY); Unit }
                    Row(Modifier.fillMaxWidth().height(57.dp).padding(start = 30.dp, end=48.dp),
                        verticalAlignment=Alignment.CenterVertically, horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(heading, fontSize=23.sp, lineHeight=28.sp, color=TvColors.Text, fontWeight=FontWeight.Bold,
                                maxLines=1, overflow=TextOverflow.Ellipsis)
                            if (summary.isNotBlank()) Text(summary, fontSize=11.sp, lineHeight=16.sp,
                                color=TvColors.Secondary, maxLines=1, overflow=TextOverflow.Ellipsis)
                        }
                        if (canPlay) {
                            CollectionButton(if (collection?.canContinue == true) "Play loaded" else "Play all",
                                focus, "lib:play", primary=true, large=true, glyph="play", onKey = {
                                    if (it == Key.DirectionLeft) { sidebar(); true } else false
                                }) { startLibraryQueue(cards, false, dispatch) }
                            CollectionButton("Shuffle", focus, "lib:shuffle", large=true, glyph="shuffle") {
                                startLibraryQueue(cards, true, dispatch)
                            }
                        }
                        CollectionTime()
                    }
                    Spacer(Modifier.height(8.dp))
                    if (collection?.incomplete == true) {
                        CollectionNotice("The server repeated a page. Results may be incomplete.", "Refresh",
                            focus, "lib:repeat", sidebar, collection::reload)
                    }
                    if (cards.isNotEmpty()) {
                        val (started, saved) = remember(cards, resume) {
                            if (tab == LIB_HISTORY) emptyList<Video>() to cards
                            else cards.partition { !it.isLive && !it.isUpcoming && it.percentWatched > 0f && it.percentWatched <= 95f }
                        }
                        if (started.isNotEmpty()) {
                            LibraryShelf("Pick up where you left off", "started:$tab", started, focus, dispatch, sidebar,
                                if (saved.isEmpty()) collection else null)
                        }
                        if (saved.isNotEmpty()) {
                            LibraryShelf(if (tab != LIB_HISTORY) "Saved"
                                else if (collection?.items.isNullOrEmpty()) "On this TV" else "Recently watched", "saved:$tab", saved,
                                focus, dispatch, sidebar, collection)
                        }
                        if (collection?.failed == true && collection.canContinue.not()) {
                            CollectionButton("Retry syncing", focus, "lib:sync") { collection.reload() }
                        }
                    } else Column(Modifier.padding(start=26.dp, end=38.dp)) {
                        when {
                            !signed -> CollectionNotice(if (tab == LIB_HISTORY) "No history on this TV yet." else "Sign in to open $heading.",
                                "Switch profile", focus, "lib:profile", sidebar) { dispatch(TvAction.LegacyProfile) }
                            tab == LIB_HISTORY && !historyEnabled -> CollectionNotice("Watch history is disabled.",
                                "Settings", focus, "lib:settings", sidebar) { dispatch(TvAction.Navigate(TvPage.Settings)) }
                            tab == LIB_PLAYLISTS -> PlaylistGrid(playlists, focus, index, sidebar, dispatch) { tab = it }
                            collection?.loading == true || (selection == null && tab !in libraryTabs && index?.loading == true) ->
                                MelloLoadingRow("Loading…")
                            collection?.failed == true -> CollectionNotice(if (isOnline(state.activity)) "Couldn’t load $heading." else "You’re offline. Check the TV’s connection.", "Retry", focus,
                                "lib:retry", sidebar, collection::reload)
                            collection?.canContinue == true -> CollectionNotice("No videos on this page.",
                                "Load more", focus, "lib:more", sidebar, collection::more)
                            else -> CollectionNotice("Nothing here yet.", "Refresh", focus, "lib:refresh", sidebar) {
                                collection?.reload()
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryChoice(
    id: String, label: String, active: Boolean, focus: CollectionFocus, dispatch: (TvAction) -> Unit,
    count: String? = null, playlist: Video? = null, onVisit: () -> Unit = {}, choose: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val corners = if (focused) 12.dp else 20.dp
    Box(Modifier.fillMaxWidth(), contentAlignment=Alignment.CenterStart) {
        if (active) Box(Modifier.offset(x=(-6).dp).size(3.dp, 14.dp).background(TvColors.Apricot, RoundedCornerShape(3.dp)))
        Row(Modifier.height(if (playlist == null) 36.dp else 40.dp).fillMaxWidth()
            .collectionRing(focused, corners)
            .background(if (active) TvColors.Selected else if (focused) TvColors.Surface3 else androidx.compose.ui.graphics.Color.Transparent,
                RoundedCornerShape(corners))
            .semantics { selected = active }
            .collectionTarget(focus, id, { if (it && !focused) onVisit(); focused=it },
                { if (it == Key.DirectionLeft) { dispatch(TvAction.Rail); true } else false }, choose)
            .padding(horizontal=if (playlist == null) 12.dp else 6.dp),
            verticalAlignment=Alignment.CenterVertically, horizontalArrangement=Arrangement.spacedBy(9.dp)) {
            if (playlist == null) CollectionIcon(id, if (active) TvColors.Apricot else TvColors.Secondary)
            else TvArtwork(playlist.getCardImageUrl(), Modifier.size(44.dp, 27.dp).clip(RoundedCornerShape(5.dp)))
            Column(Modifier.weight(1f)) {
                Text(label, fontSize=if (playlist == null) 13.sp else 12.sp, lineHeight=15.sp,
                    fontWeight=if (active || focused) FontWeight.Bold else FontWeight.Medium,
                    color=if (active || focused || playlist != null) TvColors.Text else TvColors.Secondary,
                    maxLines=1, overflow=TextOverflow.Ellipsis)
                if (playlist != null) Text(playlist.getSecondTitle()?.toString() ?: playlist.badge.orEmpty(),
                    color=TvColors.Muted, fontSize=10.sp, lineHeight=13.sp, maxLines=1, overflow=TextOverflow.Ellipsis)
            }
            if (count != null) Text(count, fontSize=11.sp, color=TvColors.Muted)
        }
    }
}

@Composable
private fun LibraryShelf(
    title: String, id: String, videos: List<Video>, focus: CollectionFocus,
    dispatch: (TvAction) -> Unit, sidebar: () -> Unit, collection: CollectionFeed?,
) {
    var expanded by rememberSaveable(id) { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(start = 30.dp, end = 38.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), fontSize = 16.sp, lineHeight = 19.sp,
            fontWeight = FontWeight.Bold, color = TvColors.Secondary)
        CollectionButton("View all", focus, "$id:all", onKey = {
            if (it == Key.DirectionLeft) { sidebar(); true } else false
        }) { expanded = true }
    }
    if (expanded) Dialog(onDismissRequest = { expanded = false },
        properties = DialogProperties(usePlatformDefaultWidth = false)) {
        TvDesignViewport {
            val first = remember { FocusRequester() }
            val gridFocus = remember { CollectionFocus() }
            Column(Modifier.fillMaxSize().background(TvColors.Background).padding(30.dp)) {
                Text(title, color = TvColors.Text, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                LazyVerticalGrid(columns = GridCells.Fixed(4),
                    contentPadding = PaddingValues(12.dp), horizontalArrangement = Arrangement.spacedBy(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(videos.size, key = { "$it:${videos[it].videoId}" }, contentType = { "video" }) { n ->
                        val video = videos[n]
                        var selected by remember { mutableStateOf(false) }
                        if (n >= videos.size - 4 && collection?.canContinue == true && !collection.failed) {
                            LaunchedEffect(videos.size) { collection.more() }
                        }
                        val anchor = if (n == 0) Modifier.focusRequester(first) else Modifier
                        CollectionCard(video, selected, anchor.collectionTarget(gridFocus, "$id:$n", { selected = it }) {
                            if (!video.isUnplayable) {
                                expanded = false
                                dispatch(TvAction.Open(video))
                            }
                        })
                    }
                    if (collection?.failed == true) item {
                        CollectionButton("Retry", gridFocus, "$id:retry") {
                            if (collection.canContinue) collection.more() else collection.reload()
                        }
                    }
                }
            }
            LaunchedEffect(Unit) { withFrameNanos { }; first.requestFocus() }
        }
    }
    CollectionShelf(id, videos, 180.dp, 30.dp, focus, dispatch, sidebar,
        onEnd = { collection?.more() }, retry=collection?.let { it.failed && it.canContinue } == true)
}

@Composable
private fun PlaylistGrid(
    lists: List<Video>, focus: CollectionFocus, source: CollectionFeed?, sidebar: () -> Unit,
    dispatch: (TvAction) -> Unit, choose: (String) -> Unit,
) {
    if (lists.isEmpty()) {
        when {
            source?.loading == true -> MelloLoadingRow("Loading…")
            source?.failed == true -> CollectionNotice("Couldn’t load playlists.", "Retry", focus,
                "lib:playlists:retry", sidebar, source::reload)
            else -> CollectionNotice("No playlists here yet.", "Refresh", focus, "lib:refresh", sidebar) {
                source?.reload()
            }
        }
        return
    }
    LazyRow(horizontalArrangement=Arrangement.spacedBy(14.dp), contentPadding=PaddingValues(7.dp)) {
        itemsIndexed(lists, key = { _, p -> p.collectionKey }) { n, p ->
            var focused by remember { mutableStateOf(false) }
            Column(Modifier.width(163.dp).collectionTarget(focus, "grid:${p.collectionKey}", {
                if (it && !focused && n >= lists.size - 3) source?.more()
                focused=it
            }, { if (n == 0 && it == Key.DirectionLeft) { sidebar(); true } else false }) {
                if (!focus.request(p.collectionKey)) sidebar()
                choose(p.collectionKey)
            }) {
                TvArtwork(p.getCardImageUrl(), Modifier.fillMaxWidth().aspectRatio(16f/9f)
                    .collectionRing(focused, 10.dp).clip(RoundedCornerShape(10.dp)))
                Text(p.getTitle().orEmpty(), color=TvColors.Text, fontSize=13.sp, fontWeight=FontWeight.Bold,
                    modifier=Modifier.padding(top=8.dp), maxLines=2, lineHeight=17.sp, overflow=TextOverflow.Ellipsis)
            }
        }
    }
}

private fun librarySummary(videos: List<Video>, partial: Boolean): String = buildList<String> {
    add("${videos.size}${if (partial) "+" else ""} videos")
    if (!partial && videos.all { it.durationMs > 0 && !it.isLive }) {
        val minutes = videos.sumOf { it.durationMs } / 60_000
        if (minutes > 0) add(if (minutes < 60) "$minutes min" else "${minutes/60} h ${minutes%60} min")
    }
    val started = videos.count { it.percentWatched > 0f && it.percentWatched <= 95f }
    if (started > 0) add("$started started")
}.joinToString(" · ")
