package app.tubio.expressive

import android.app.Activity
import android.os.SystemClock
import android.util.Log
import android.view.Choreographer
import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.liskovsoft.mediaserviceinterfaces.ContentService
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.service.VideoStateService
import com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs.menu.VideoMenuPresenter
import com.liskovsoft.smartyoutubetv2.common.misc.FormatInfoPrefetcher
import com.liskovsoft.smartyoutubetv2.common.prefs.AccountsData
import com.liskovsoft.smartyoutubetv2.common.prefs.BlockedChannelData
import com.liskovsoft.smartyoutubetv2.common.prefs.GeneralData
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager
import io.reactivex.Observable
import io.reactivex.android.schedulers.AndroidSchedulers
import io.reactivex.disposables.CompositeDisposable
import java.util.concurrent.TimeUnit

internal val homeSources = listOf("All", "Music", "Gaming", "Live", "Sports", "Trending", "News")

// Keep the playback group strongly held: Video only owns a weak reference.
private class HomeSource(
    val key: String,
    val title: String,
    val videos: List<Video>,
    val group: VideoGroup? = null,
) {
    var shelf = HomeShelf(
        key, title,
        buildList(videos.size) {
            for (video in videos) add(video.toHomeTile(key == HOME_RESUME))
        },
        !group?.nextPageKey.isNullOrBlank(),
    )

    fun resolve(request: HomeShelf, index: Int): Video? {
        val video = videos.getOrNull(index) ?: return null
        return video.takeIf { shelf.accepts(request, index, it.homeKey()) }
    }
}

private fun Video.toHomeTile(compact: Boolean): HomeTile {
    val detail = if (compact) getAuthor().orEmpty()
        else getSecondTitle()?.toString()?.takeIf { it.isNotBlank() } ?: getAuthor().orEmpty()
    return HomeTile(
        key = homeKey(), title = getTitle().orEmpty(), thumbnail = getCardImageUrl() ?: bgImageUrl,
        detail = detail, badge = badge, durationMs = durationMs, percentWatched = percentWatched,
        live = isLive && !isUpcoming, upcoming = isUpcoming, videoId = videoId?.takeUnless { isUnplayable || incognito },
    )
}

private fun Video.homeKey(): String = videoId?.takeIf { it.isNotBlank() }
    ?: playlistId?.takeIf { it.isNotBlank() } ?: channelId?.takeIf { it.isNotBlank() } ?: "item:$id"

private fun Video.browsable() = !isContinuation && !getTitle().isNullOrBlank() &&
    (!videoId.isNullOrBlank() || !playlistId.isNullOrBlank() || !channelId.isNullOrBlank())

/** Only the current profile's own real, partially watched videos belong on this shelf. */
private fun resumeCards(activity: Activity, remote: List<Video>): List<Video> {
    val blocked = BlockedChannelData.instance(activity)
    val local = VideoStateService.instance(activity).states.toList().asReversed().asSequence().mapNotNull { item ->
        val original = item.video ?: return@mapNotNull null
        if (original.incognito || original.isShorts || original.isLive || original.isUpcoming ||
            original.videoId.isNullOrBlank() || original.getTitle().isNullOrBlank()) return@mapNotNull null
        val creator = original.getAuthor()
        if (blocked.containsChannel(original.channelId, creator)) return@mapNotNull null
        // Do not mutate the player's own Video or the stored State when updating progress.
        original.copy().apply {
            badge = original.badge
            author = creator
            sync(item)
        }
    }
    return (local + remote.asSequence()).filter { !it.videoId.isNullOrBlank() }
        .distinctBy { it.videoId }
        .filter { it.browsable() &&
            eligibleForResume(it.incognito, it.isShorts, it.isUpcoming, it.isLive, it.percentWatched) }
        .take(30).toList()
}

private fun ContentService.source(topic: String, guest: Boolean): Observable<List<MediaGroup>> {
    fun Observable<List<MediaGroup>>.usable() =
        filter { batch -> batch.any { it != null && !it.isEmpty } }

    return when (topic) {
        "Music" -> musicObserve
        "Gaming" -> gamingObserve
        "Live" -> liveObserve
        "Sports" -> sportsObserve
        "Trending" -> trendingObserve
        "News" -> newsObserve
        else -> {
            // Same signed-out fallback as BrowsePresenter: YouTube often returns an empty Home.
            if (!guest) return homeObserve
            val alternatives = listOf(musicObserve, gamingObserve, newsObserve, sportsObserve, liveObserve)
                .map { it.usable().onErrorResumeNext(Observable.empty<List<MediaGroup>>()) }
            homeObserve.usable().onErrorResumeNext(Observable.empty<List<MediaGroup>>())
                .switchIfEmpty(Observable.concat(alternatives))
        }
    }
}

// Never persist recommendations or callbacks. The shell discards this cache on
// account epoch changes. Retain only the ordinary cards for the first viewport.
internal class HomeCache {
    class Rail(val key: String, val title: String, val videos: List<Video>)
    var rails: List<Rail> = emptyList()
}

internal val LocalHomeCache = staticCompositionLocalOf<HomeCache?> { null }

internal class HomeFeed(
    private val activity: Activity,
    private val topic: String,
    private val ownsProfile: () -> Boolean,
    private val cache: HomeCache?,
) {
    private val requests = CompositeDisposable()
    private val service = YouTubeServiceManager.instance().contentService
    private val signIn = YouTubeServiceManager.instance().signInService
    private val profile = signIn.selectedAccount
    private val rows = mutableListOf<HomeSource>()
    private var cached = emptyList<HomeSource>()
    private var openedVideoId: String? = null
    private var focused = false
    private var paused = false
    private val pending = mutableSetOf<String>()
    private val visited = mutableSetOf<String>()
    private var remoteHistory: List<Video> = emptyList()
    private var resume: HomeSource? = null
    private var live: HomeSource? = null
    private val waiting = ArrayDeque<MediaGroup>()
    private val frames = Choreographer.getInstance()
    private val drain = Choreographer.FrameCallback { consumeShelves() }
    private var finished = false
    private var publishedCount = 0
    var shelves by mutableStateOf(emptyList<HomeShelf>())
        private set
    var loading by mutableStateOf(true)
        private set
    var locked by mutableStateOf(false)
        private set

    private fun publish() {
        publishedCount = rows.size
        if (rows.isNotEmpty()) cached = emptyList()
        shelves = buildList(rows.size + 2) {
            if (rows.isEmpty() && cached.isNotEmpty()) {
                resume?.let { add(it.shelf) }
                addAll(cached.map { it.shelf })
                return@buildList
            }
            resume?.let { add(it.shelf) }
            if (rows.isNotEmpty()) add(rows.first().shelf)
            live?.let { add(it.shelf) }
            for (i in 1 until rows.size) add(rows[i].shelf)
        }
    }

    private fun permitted(): Boolean = !requests.isDisposed && ownsProfile() && profile === signIn.selectedAccount &&
        !activity.isFinishing && !activity.isDestroyed && AccountsData.instance(activity).isPasswordAccepted &&
        !GeneralData.instance(activity).isChildModeEnabled

    private fun source(shelf: HomeShelf): HomeSource? {
        if (paused || !permitted()) return null
        return when (shelf.key) {
            HOME_RESUME -> if (history() != HomeHistory.Hidden) resume else null
            HOME_LIVE -> live
            else -> rows.firstOrNull { it.shelf === shelf } ?: cached.firstOrNull { it.shelf === shelf }
        }?.takeIf { it.shelf === shelf }
    }

    fun open(shelf: HomeShelf, index: Int, dispatch: (TvAction) -> Unit) {
        val video = source(shelf)?.resolve(shelf, index) ?: return
        openedVideoId = video.videoId?.takeUnless { video.incognito || video.isLive || video.isUpcoming }
        dispatch(TvAction.Open(video))
    }

    fun showMenu(shelf: HomeShelf, index: Int) {
        val video = source(shelf)?.resolve(shelf, index) ?: return
        VideoMenuPresenter.instance(activity).showMenu(video)
    }

    fun focus(shelf: HomeShelf, index: Int) {
        val video = source(shelf)?.resolve(shelf, index) ?: return
        focused = true
        FormatInfoPrefetcher.onVideoFocused(video)
    }

    fun cancelFocus() {
        if (focused) FormatInfoPrefetcher.cancel()
        focused = false
    }

    fun pause() {
        paused = true
        cancelFocus()
    }

    fun resumeAfterPause() {
        // Adding a lifecycle observer immediately emits ON_RESUME for a resumed owner.
        // Don't load the history twice on the first frame.
        if (!paused) return
        paused = false
        if (!permitted()) {
            locked = true
            loading = false
            shelves = emptyList()
            close()
            return
        }
        // Refresh the original shelf as well as Continue watching. Never retain
        // the mutable player state or rebuild every card on every resume.
        val id = openedVideoId
        openedVideoId = null
        if (id != null && GeneralData.instance(activity).historyState != GeneralData.HISTORY_DISABLED) {
            val state = VideoStateService.instance(activity).getByVideoId(id)
            if (state != null && state.video != null && !state.video.incognito) {
                val duration = if (state.durationMs > 0) state.durationMs else state.video.durationMs
                if (duration > 0 && state.positionMs >= 0) {
                    val percent = state.positionMs * 100f / duration
                    for (row in rows) row.shelf = row.shelf.withProgress(id, percent)
                    if (topic != "All") publish()
                }
            }
        }
        refreshProgress()
    }

    private fun history(): HomeHistory {
        val general = GeneralData.instance(activity)
        return homeHistory(
            allTopics = topic == "All",
            enabled = general.historyState != GeneralData.HISTORY_DISABLED,
            childMode = general.isChildModeEnabled,
            unlocked = AccountsData.instance(activity).isPasswordAccepted,
            signedIn = signIn.isSigned,
        )
    }

    private fun refreshProgress() {
        if (topic != "All") return
        val access = history()
        if (access != HomeHistory.LocalAndRemote) remoteHistory = emptyList()
        val cards = if (access != HomeHistory.Hidden) resumeCards(activity, remoteHistory) else emptyList()
        resume = if (cards.isNotEmpty()) HomeSource(HOME_RESUME, "Continue watching", cards) else null
        publish()
    }

    fun load() {
        locked = !permitted()
        if (locked) {
            loading = false
            return
        }
        if (cache != null) {
            val blocked = BlockedChannelData.instance(activity)
            cached = cache.rails.mapNotNull { row ->
                val visible = row.videos.filter {
                    it.isCurrentProfile() && !blocked.containsChannel(it.channelId, it.getAuthor())
                }
                if (visible.isEmpty()) null else HomeSource(row.key, row.title, visible)
            }
        }
        val guest = !signIn.isSigned
        refreshProgress()
        if (history() == HomeHistory.LocalAndRemote) {
            requests.add(service.historyObserve.timeout(25, TimeUnit.SECONDS).observeOn(AndroidSchedulers.mainThread()).subscribe({ group ->
                if (!permitted() || history() != HomeHistory.LocalAndRemote) return@subscribe
                remoteHistory = VideoGroup.from(group).videos.toList()
                refreshProgress()
            }, { /* History is optional; local progress still works. */ }))
        }
        requests.add(service.source(topic, guest).timeout(25, TimeUnit.SECONDS).observeOn(AndroidSchedulers.mainThread()).subscribe({ batch ->
            if (rows.size >= 50 || !permitted()) return@subscribe
            val idle = waiting.isEmpty()
            batch.filterNotNullTo(waiting)
            if (idle && waiting.isNotEmpty()) frames.postFrameCallback(drain)
        }, { finish() }, { finish() }))
    }

    private fun finish() {
        finished = true
        if (waiting.isEmpty()) loading = false
    }

    // VideoGroup.from applies profile filters and reads the shared player history.
    // Preserve main-thread ordering, but never convert a whole 50-shelf batch in
    // one pass. Publish an initial viewport early, then coalesce later updates.
    private fun consumeShelves() {
        if (!permitted()) {
            waiting.clear()
            if (finished) loading = false
            return
        }
        val deadline = SystemClock.uptimeMillis() + 3L
        var processed = 0
        while (waiting.isNotEmpty() && processed < 4 && rows.size < 50) {
            val source = waiting.removeFirst()
            try {
                appendShelf(source)
            } catch (e: RuntimeException) {
                // This callback is no longer inside Rx. A malformed remote group
                // should not crash the TV or discard other usable shelves.
                Log.w("SelkaHome", "Skipping invalid shelf: ${e.javaClass.simpleName}")
            }
            processed++
            if (SystemClock.uptimeMillis() >= deadline) break
        }
        if (rows.size >= 50) waiting.clear()
        if (waiting.isEmpty() || (publishedCount < 3 && rows.size >= 3) || rows.size - publishedCount >= 8) {
            publish()
        }
        if (waiting.isNotEmpty()) frames.postFrameCallback(drain)
        else if (finished) loading = false
    }

    private fun appendShelf(source: MediaGroup) {
        if (source.isEmpty) return
        val group = VideoGroup.from(source, null, rows.size)
        val cards = group.videos.filter { it.browsable() }.distinctBy { it.homeKey() }
        if (cards.isEmpty()) return
        if (topic == "All") {
            val streams = cards.filter { it.isLive && !it.isUpcoming }
            val previous = live?.videos.orEmpty()
            if (streams.isNotEmpty() && previous.size < 30) {
                live = HomeSource(HOME_LIVE, "Live now", (previous + streams).distinctBy { it.homeKey() }.take(30))
            }
            if (streams.size == cards.size) return
        }
        val title = source.title?.takeIf { it.isNotBlank() }
            ?: if (topic == "All") "Recommended for you" else topic
        val key = "$topic:$title:" + rows.count { it.title == title }
        rows.add(HomeSource(key, title, cards, group))
    }

    /** Request one more page only as the viewer approaches the end of a remote shelf. */
    fun more(shelf: HomeShelf) {
        val group = source(shelf)?.group ?: return
        val token = group.nextPageKey?.takeIf { it.isNotBlank() } ?: return
        if (token in visited || !pending.add(shelf.key)) return
        requests.add(service.continueGroupObserve(group.mediaGroup)
            .timeout(25, TimeUnit.SECONDS)
            .observeOn(AndroidSchedulers.mainThread())
            .doFinally { pending.remove(shelf.key) }
            .subscribe({ next ->
                if (!permitted()) return@subscribe
                visited.add(token)
                VideoGroup.from(group, next)
                val index = rows.indexOfFirst { it.key == shelf.key }
                if (index != -1) {
                    val cards = group.videos.filter { it.browsable() }.distinctBy { it.homeKey() }
                    if (cards.isEmpty()) return@subscribe
                    rows[index] = HomeSource(shelf.key, shelf.title, cards, group)
                    publish()
                }
            }, { /* Keep the loaded cards accessible. A new focus event may retry. */ }))
    }

    fun close() {
        if (cache != null && rows.isNotEmpty() && permitted()) {
            cache.rails = rows.take(3).map { row ->
                HomeCache.Rail(row.key, row.title, row.videos.filterNot { it.incognito }.take(10))
            }
        }
        cached = emptyList()
        cancelFocus()
        frames.removeFrameCallback(drain)
        waiting.clear()
        requests.dispose()
        rows.clear()
        openedVideoId = null
        remoteHistory = emptyList()
        resume = null
        live = null
    }
}

@Composable
internal fun rememberHomeFeed(state: TvUiState, topic: String, retry: Int): HomeFeed {
    val activity = state.activity
    val cache = if (topic == "All") LocalHomeCache.current else null
    val preview = LocalPreview.current
    val feed = remember(activity, state.dataEpoch, topic, retry) { HomeFeed(activity, topic, state.ownsProfile, cache) }
    val covered = preview?.watching == true
    LaunchedEffect(feed, covered) {
        if (covered) feed.pause()
        else if ((activity as? LifecycleOwner)?.lifecycle?.currentState == Lifecycle.State.RESUMED) feed.resumeAfterPause()
    }
    DisposableEffect(feed) {
        feed.load()
        val owner = activity as? LifecycleOwner
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> feed.pause()
                Lifecycle.Event.ON_RESUME -> if (preview?.watching != true) feed.resumeAfterPause()
                else -> Unit
            }
        }
        owner?.lifecycle?.addObserver(observer)
        onDispose {
            owner?.lifecycle?.removeObserver(observer)
            feed.close()
        }
    }
    return feed
}
