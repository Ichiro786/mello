package app.tubio.expressive

import androidx.compose.runtime.*
import com.liskovsoft.mediaserviceinterfaces.ContentService
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Playlist
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.service.VideoStateService
import com.liskovsoft.smartyoutubetv2.common.prefs.AccountsData
import com.liskovsoft.smartyoutubetv2.common.prefs.BlockedChannelData
import com.liskovsoft.smartyoutubetv2.common.prefs.GeneralData
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager
import io.reactivex.Observable
import io.reactivex.android.schedulers.AndroidSchedulers
import io.reactivex.disposables.SerialDisposable
import io.reactivex.schedulers.Schedulers
import java.util.concurrent.TimeUnit

internal const val LIB_HISTORY = "history"
internal const val LIB_LATER = "VLWL"
internal const val LIB_LIKED = "VLLL"
internal const val LIB_PLAYLISTS = "playlists"

internal val Video.collectionKey: String
    get() = channelId?.takeIf { it.startsWith("VL") }
        ?: playlistId?.takeIf { it.isNotBlank() }?.let { "VL$it" }
        ?: channelId ?: reloadPageKey ?: "collection:$id"

internal val Video.creatorKey: String
    get() = channelId ?: reloadPageKey ?: "creator:$id"

internal fun TvUiState.collectionLocked() =
    !AccountsData.instance(activity).isPasswordAccepted || GeneralData.instance(activity).isChildModeEnabled

/** Preserve provider order and repeated watches. Drop the heavy renderer tree after
 * projection. Playback can resolve a stream by video ID as it does for local history. */
internal fun historyPage(page: MediaGroup): List<Video> {
    val blocked = BlockedChannelData.instance(com.liskovsoft.sharedutils.prefs.GlobalPreferences.context())
    return page.mediaItems.orEmpty().mapNotNull { item ->
        val video = Video.from(item) ?: return@mapNotNull null
        if (blocked.containsChannel(video.channelId, video.getAuthor())) return@mapNotNull null
        video.isUnplayable = video.videoId.isNullOrBlank() || video.isEmpty
        if (video.getTitle().isNullOrBlank()) {
            video.title = if (video.isUnplayable) "Unavailable video" else "Untitled video"
        }
        video.mediaItem = null
        video
    }
}

/** Never run a library request outside the active account or retain a stream after leaving a tab. */
internal class CollectionFeed(
    private val history: Boolean,
    private val ownsProfile: () -> Boolean,
    private val source: ContentService.() -> Observable<MediaGroup>,
) {
    private val service = YouTubeServiceManager.instance().contentService
    // Only one request is allowed in flight. Do not retain one disposable per page.
    private val work = SerialDisposable()
    // Video keeps only a weak reference to its group. Hold the group for continuation and playback.
    private var group: VideoGroup? = null
    private val consumed = mutableSetOf<String>()
    private var cursor: MediaGroup? = null
    var incomplete by mutableStateOf(false)
        private set
    var items by mutableStateOf(emptyList<Video>())
        private set
    var loading by mutableStateOf(true)
        private set
    var failed by mutableStateOf(false)
        private set
    var canContinue by mutableStateOf(false)
        private set

    fun reload() {
        work.set(null)
        consumed.clear()
        cursor = null
        incomplete = false
        group = null
        items = emptyList()
        request(null)
    }

    fun more() {
        if (canContinue && !loading) request(cursor ?: return)
    }

    private fun request(previous: MediaGroup?) {
        if (work.isDisposed || !ownsProfile()) return
        val token = previous?.nextPageKey
        loading = true
        failed = false
        var emitted = false
        work.set(Observable.defer {
            if (previous == null) service.source() else service.continueGroupObserve(previous)
        }.subscribeOn(Schedulers.io()).take(1).timeout(25, TimeUnit.SECONDS)
            .map { page -> page to if (history) historyPage(page) else emptyList() }
            .observeOn(AndroidSchedulers.mainThread())
            .subscribe({ (page, historyItems) ->
                emitted = true
                if (!ownsProfile()) return@subscribe
                if (token != null) consumed.add(token)
                cursor = page
                val next = page.nextPageKey
                incomplete = !next.isNullOrBlank() && next in consumed
                canContinue = !next.isNullOrBlank() && !incomplete
                val added = if (history) historyItems else {
                    val firstNew = group?.size ?: 0
                    val current = group?.let { VideoGroup.from(it, page) } ?: VideoGroup.from(page)
                    group = current
                    val all = current.videos
                    all.subList(firstNew, all.size).filter {
                        !it.isContinuation && !it.getTitle().isNullOrBlank()
                    }
                }
                if (added.isNotEmpty()) items = items + added
                loading = false
                // No fixed empty-page cutoff. A token is consumed only after success.
                if (added.isEmpty() && canContinue) request(page)
            }, {
                failed = true
                loading = false
            }, {
                // An empty playlist completes without emitting a MediaGroup.
                if (!emitted) {
                    loading = false
                    failed = previous != null
                    canContinue = previous != null
                }
            }))
    }

    fun close() = work.dispose()
}

@Composable
internal fun collectionFeed(
    state: TvUiState,
    id: String,
    enabled: Boolean = true,
    source: ContentService.() -> Observable<MediaGroup>,
): CollectionFeed? {
    if (!enabled || state.collectionLocked()) return null
    val feed = remember(state.activity, state.dataEpoch, id) { CollectionFeed(id == "library:$LIB_HISTORY", state.ownsProfile, source) }
    DisposableEffect(feed) {
        feed.reload()
        onDispose { feed.close() }
    }
    return feed
}

internal fun ContentService.playlistSource(id: String, playlist: Video?): Observable<MediaGroup> {
    // Some versions of the TV response expose only a reload token, not a channel ID.
    val item = playlist?.mediaItem
    if (item != null && item.channelId.isNullOrBlank() && !item.reloadPageKey.isNullOrBlank()) {
        return getGroupObserve(item)
    }
    val groups = if (item != null && !item.channelId.isNullOrBlank()) getChannelObserve(item) else getChannelObserve(id)
    return groups.flatMapIterable { rows -> rows.filterNotNull() }.filter { !it.isEmpty }
}

/** Keep guest history usable offline, without exposing blocked, incognito or disabled history. */
internal fun TvUiState.localLibraryHistory(): List<Video> {
    if (collectionLocked() || GeneralData.instance(activity).historyState == GeneralData.HISTORY_DISABLED) {
        return emptyList()
    }
    val blocked = BlockedChannelData.instance(activity)
    val seen = hashSetOf<String>()
    return VideoStateService.instance(activity).states.toList().asReversed().mapNotNull { entry ->
        val original = entry.video ?: return@mapNotNull null
        val id = original.videoId
        if (original.incognito || id.isNullOrBlank() || id in seen || original.getTitle().isNullOrBlank()) {
            return@mapNotNull null
        }
        val creator = original.getAuthor()
        if (blocked.containsChannel(original.channelId, creator)) return@mapNotNull null
        seen.add(id)
        original.copy().apply {
            badge = original.badge
            author = creator
            isShorts = original.isShorts
            sync(entry)
        }
    }
}

/** Use the existing in-memory playback queue, never mutate a saved YouTube playlist. */
internal fun startLibraryQueue(videos: List<Video>, shuffle: Boolean, dispatch: (TvAction) -> Unit) {
    val playable = videos.filter { !it.videoId.isNullOrBlank() && !it.isUnplayable && !it.isUpcoming }
    if (playable.isEmpty()) return
    val queue = if (shuffle) playable.shuffled() else playable
    val first = queue.first()
    Playlist.instance().apply {
        addAll(queue)
        setCurrent(first)
    }
    first.fromQueue = true
    dispatch(TvAction.Open(first))
}
