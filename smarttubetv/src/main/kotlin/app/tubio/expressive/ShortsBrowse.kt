package app.tubio.expressive

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.liskovsoft.mediaserviceinterfaces.data.CommentItem
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import com.liskovsoft.smartyoutubetv2.common.app.models.data.BrowseSection
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup
import com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs.menu.VideoMenuPresenter
import com.liskovsoft.smartyoutubetv2.common.prefs.AccountsData
import com.liskovsoft.smartyoutubetv2.common.prefs.GeneralData
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager
import io.reactivex.android.schedulers.AndroidSchedulers
import io.reactivex.disposables.CompositeDisposable
import io.reactivex.schedulers.Schedulers

/** Keep the VideoGroup strongly referenced: each Video only holds a weak link to its group. */
private class ShortsFeed {
    private val section = BrowseSection(MediaGroup.TYPE_SHORTS, "Shorts", BrowseSection.TYPE_SHORTS_GRID, 0)
    private val service = YouTubeServiceManager.instance().contentService
    private val pending = CompositeDisposable()
    private val visited = mutableSetOf<String>()
    private var group: VideoGroup? = null
    var items by mutableStateOf(emptyList<Video>())
        private set
    var started by mutableStateOf(false)
        private set
    var loading by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set

    fun load() {
        if (loading) return
        val previous = group
        val token = previous?.nextPageKey
        if (previous != null && (token.isNullOrBlank() || token in visited)) return
        started = true
        loading = true
        failed = false
        val request = if (previous == null) service.shortsObserve else service.continueGroupObserve(previous.mediaGroup)
        pending.add(request.subscribeOn(Schedulers.io()).observeOn(AndroidSchedulers.mainThread())
            .subscribe({ page ->
                token?.let { visited.add(it) }
                val current = group
                val latest = if (current == null) VideoGroup.from(page, section, 0) else VideoGroup.from(current, page)
                group = latest
                items = latest.videos.filter { it.hasVideo() && !it.isUpcoming && !it.isUnplayable && !it.isContinuation }
                    .distinctBy { it.videoId }
            }, {
                failed = true
                loading = false
            }, { loading = false }))
    }

    fun close() = pending.dispose()
}

/** Page 14 before playback. Artwork is a poster with a Play affordance, never a fake player. */
@Composable
fun ExpressiveShorts(state: TvUiState, dispatch: (TvAction) -> Unit) {
    val activity = state.activity
    val allowed = AccountsData.instance(activity).isPasswordAccepted && !GeneralData.instance(activity).isChildModeEnabled
    if (!allowed) {
        LaunchedEffect(Unit) { dispatch(TvAction.Close) }
        return
    }
    var attempt by remember { mutableIntStateOf(0) }
    val feed = remember(activity, state.dataEpoch, attempt) { ShortsFeed() }
    DisposableEffect(feed) {
        feed.load()
        onDispose { feed.close() }
    }
    val cards = feed.items
    var selectedId by rememberSaveable(state.dataEpoch) { mutableStateOf<String?>(null) }
    var target by rememberSaveable(state.dataEpoch) { mutableIntStateOf(0) }
    val selected = cards.indexOfFirst { it.videoId == selectedId }.coerceAtLeast(0)
    val current = cards.getOrNull(selected)
    val references = remember { List(5) { FocusRequester() } }
    val retry = remember { FocusRequester() }
    var loadingRail by remember { mutableStateOf(false) }
    val done = feed.started && !feed.loading && current == null
    val waiting = remember { FocusRequester() }
    var atFallback by remember { mutableStateOf(false) }
    val next = cards.asSequence().drop(selected + 1).take(2).toList()

    fun step(delta: Int) {
        val item = cards.getOrNull(selected + delta)
        if (item != null) selectedId = item.videoId
        if (selected + delta >= cards.size - 3) feed.load()
    }
    fun rail() {
        loadingRail = true
        dispatch(TvAction.Rail)
    }
    fun focus(i: Int) {
        if (i in 0..(2 + next.size)) references[i].requestFocus()
    }
    LaunchedEffect(state.restoreEpoch) { loadingRail = false }
    LaunchedEffect(current != null, done, state.restoreEpoch, state.dataEpoch) {
        if (!loadingRail) {
            if (current != null) focus(target.coerceIn(0, 2 + next.size))
            else if (done) retry.requestFocus()
            else waiting.requestFocus()
        }
    }
    LaunchedEffect(feed, selected, cards.size) {
        if (current != null && selected >= cards.size - 3 && !feed.failed) feed.load()
    }

    if (current == null) {
        Column(Modifier.fillMaxSize().padding(end = 88.dp)
            .onPreviewKeyEvent { e ->
                if (!atFallback && e.type == KeyEventType.KeyDown && e.key == Key.DirectionLeft) { rail(); true } else false
            }, verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally) {
            WatchLabel("Shorts", 24, weight = 720)
            if (!done) CircularProgressIndicator(Modifier.focusRequester(waiting).focusable(), color = TvColors.Apricot)
            else {
                WatchLabel(if (feed.failed) "Couldn’t load Shorts" else "No Shorts available", 14, TvColors.Secondary)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ShortsOption("Retry", retry) { attempt++ }
                    ShortsOption("Open original Shorts", null, { atFallback = it }) { dispatch(TvAction.LegacySection(MediaGroup.TYPE_SHORTS)) }
                }
            }
        }
        return
    }
    var actualFocus by remember { mutableIntStateOf(-1) }
    fun Modifier.option(index: Int, label: String, onClick: () -> Unit): Modifier =
        focusRequester(references[index]).onFocusChanged { focus ->
            if (focus.isFocused) { actualFocus = index; target = index }
            else if (actualFocus == index) actualFocus = -1
        }.semantics { contentDescription = label }.clickable(onClick = onClick)

    fun play(video: Video) {
        selectedId = video.videoId
        target = 0
        dispatch(TvAction.Open(video))
    }

    var showComments by remember(current.videoId) { mutableStateOf(false) }
    Row(Modifier.fillMaxSize().padding(top = 28.dp, bottom = 32.dp, end = 48.dp)
        .onPreviewKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (e.key) {
                Key.DirectionLeft -> when (actualFocus) {
                    0 -> rail()
                    1, 2 -> focus(0)
                    3 -> focus(1)
                    else -> focus(3)
                }
                Key.DirectionRight -> when (actualFocus) {
                    0 -> focus(1)
                    1 -> focus(2)
                    2 -> focus(3)
                    3 -> focus(4)
                }
                Key.DirectionUp -> when (actualFocus) {
                    0 -> step(-1)
                    2 -> focus(1)
                    3, 4 -> focus(2)
                }
                Key.DirectionDown -> when (actualFocus) {
                    0 -> step(1)
                    1 -> focus(2)
                    2 -> focus(3)
                }
                else -> return@onPreviewKeyEvent false
            }
            true
        }
    ) {
        Column(Modifier.weight(1f).fillMaxHeight().padding(top = 8.dp, end = 23.dp)) {
            WatchLabel("SHORTS", 12, TvColors.Apricot, 720)
            Spacer(Modifier.height(22.dp))
            val author = current.getAuthor().orEmpty()
            if (author.isNotBlank()) {
                Row(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
                    WatchAvatar(author, Modifier.size(32.dp))
                    Column {
                        WatchLabel(author, 13, weight = 680)
                        if (!current.subscriberCount.isNullOrBlank()) WatchLabel(current.subscriberCount, 10, TvColors.Muted)
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            WatchLabel(current.titleFull.orEmpty(), 22, weight = 720, lines = 4)
            Spacer(Modifier.height(10.dp))
            val detail = current.description?.takeIf { it.isNotBlank() } ?: current.secondTitleFull?.toString().orEmpty()
            WatchLabel(detail, 12, TvColors.Secondary, lines = 5)
            Spacer(Modifier.weight(1f))
            if (feed.failed) WatchLabel("Couldn’t load more. Press ↓ to retry.", 11, TvColors.Apricot)
            WatchLabel("↑   Previous short", 11, if (selected > 0) TvColors.Secondary else TvColors.Muted)
            Spacer(Modifier.height(7.dp))
            WatchLabel(if (feed.loading && next.isEmpty()) "Loading more…" else "↓   Next short", 11,
                if (next.isNotEmpty()) TvColors.Secondary else TvColors.Muted)
            Spacer(Modifier.height(8.dp))
        }
        val shape = RoundedCornerShape(20.dp)
        Box(Modifier.fillMaxHeight().aspectRatio(9f / 16f, matchHeightConstraintsFirst = true).clip(shape)
            .option(0, "Play ${current.titleFull.orEmpty()}") { play(current) }) {
            TvArtwork(current.getCardImageUrl(), Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(
                Color.Transparent, Color.Transparent, Color.Black.copy(.65f)))))
            WatchLabel("▶   Play", 13, if (actualFocus == 0) TvColors.Background else TvColors.Text, 680,
                Modifier.align(Alignment.BottomCenter).padding(bottom = 21.dp)
                    .background(if (actualFocus == 0) TvColors.Ring else TvColors.Surface2, RoundedCornerShape(20.dp))
                    .padding(horizontal = 17.dp, vertical = 9.dp))
            if (current.percentWatched in 0f..100f) Box(Modifier.align(Alignment.BottomStart)
                .fillMaxWidth(current.percentWatched / 100f).height(3.dp).background(TvColors.Coral))
            if (actualFocus == 0) Box(Modifier.fillMaxSize().border(2.dp, TvColors.Ring, shape))
        }
        Column(Modifier.width(92.dp).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center) {
            val focused = actualFocus == 1
            Box(Modifier.size(43.dp).clip(RoundedCornerShape(if (focused) 14.dp else 22.dp))
                .background(if (focused) TvColors.Ring else TvColors.Surface2)
                .option(1, "Video options") { VideoMenuPresenter.instance(activity).showMenu(current) },
                contentAlignment = Alignment.Center) {
                WatchLabel("•••", 13, if (focused) TvColors.Background else TvColors.Text, 700)
            }
            Spacer(Modifier.height(5.dp))
            WatchLabel("More", 10, TvColors.Secondary)
        }
        Column(Modifier.width(213.dp).fillMaxHeight()) {
            val panelShape = RoundedCornerShape(20.dp)
            ShortsComments(current, showComments,
                Modifier.fillMaxWidth().weight(1f).clip(panelShape).background(TvColors.Surface1)
                    .then(if (actualFocus == 2) Modifier.border(2.dp, TvColors.Ring, panelShape) else Modifier)
                    .option(2, "Show comments") { showComments = !showComments })
            if (next.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                WatchLabel("UP NEXT", 11, TvColors.Muted, 650)
                Spacer(Modifier.height(7.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                    next.forEachIndexed { i, item ->
                        val tileShape = RoundedCornerShape(13.dp)
                        Box(Modifier.size(101.dp, 177.dp).clip(tileShape)
                            .option(i + 3, "Play ${item.titleFull.orEmpty()}") { play(item) }) {
                            TvArtwork(item.getCardImageUrl(), Modifier.fillMaxSize())
                            WatchLabel(item.titleFull.orEmpty(), 10, weight = 650, lines = 2, modifier = Modifier
                                .align(Alignment.BottomStart).fillMaxWidth()
                                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(.9f))))
                                .padding(start = 8.dp, end = 8.dp, top = 28.dp, bottom = 9.dp))
                            if (actualFocus == i + 3) Box(Modifier.fillMaxSize().border(2.dp, TvColors.Ring, tileShape))
                        }
                    }
                }
            }
        }
    }
}

/** Only fetch the selected video's preview on explicit request. Swiping never triggers comments. */
@Composable
private fun ShortsComments(video: Video, expand: Boolean, modifier: Modifier) {
    var comments by remember(video.videoId) { mutableStateOf<List<CommentItem>?>(null) }
    var failed by remember(video.videoId) { mutableStateOf(false) }
    DisposableEffect(video.videoId, expand) {
        val disposables = CompositeDisposable()
        if (expand && comments == null) {
            failed = false
            val manager = YouTubeServiceManager.instance()
            val request = manager.mediaItemService.getMetadataObserve(video.videoId)
                .subscribeOn(Schedulers.io())
                .filter { it.videoId == video.videoId && !it.commentsKey.isNullOrBlank() }
                .take(1)
                .flatMap { manager.commentsService.getCommentsObserve(it.commentsKey) }
                .take(1).observeOn(AndroidSchedulers.mainThread())
            disposables.add(request.subscribe({ page ->
                comments = page.comments.orEmpty().filter { !it.message.isNullOrBlank() }.take(3)
            }, { failed = true }, { if (comments == null) comments = emptyList() }))
        }
        onDispose { disposables.dispose() }
    }
    Column(modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        WatchLabel("Comments", 16, weight = 680)
        when {
            !expand -> WatchLabel("Show comments  ›", 12, TvColors.Apricot, 650)
            failed -> WatchLabel("Couldn’t load comments", 11, TvColors.Secondary)
            comments == null -> CircularProgressIndicator(Modifier.size(25.dp), color = TvColors.Apricot)
            comments.isNullOrEmpty() -> WatchLabel("No comments available", 12, TvColors.Secondary)
            else -> comments.orEmpty().forEach { item ->
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    WatchAvatar(item.authorName.orEmpty(), Modifier.size(22.dp))
                    Column {
                        WatchLabel(item.authorName.orEmpty(), 10, TvColors.Muted)
                        WatchLabel(item.message.orEmpty(), 11, lines = 2)
                        val count = item.likeCount
                        if (!count.isNullOrBlank()) WatchLabel(count, 10, TvColors.Muted)
                    }
                }
            }
        }
    }
}

@Composable
private fun ShortsOption(label: String, requester: FocusRequester?, onFocus: (Boolean) -> Unit = {}, click: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(Modifier.then(if (requester == null) Modifier else Modifier.focusRequester(requester))
        .onFocusChanged { focused = it.isFocused; onFocus(focused) }.clip(RoundedCornerShape(18.dp))
        .background(if (focused) TvColors.Ring else TvColors.Surface2)
        .clickable(onClick = click).padding(16.dp, 9.dp)) {
        WatchLabel(label, 13, if (focused) TvColors.Background else TvColors.Text, 650)
    }
}
