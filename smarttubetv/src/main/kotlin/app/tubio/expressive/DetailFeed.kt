package app.tubio.expressive

import android.view.Choreographer
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup
import io.reactivex.Observable
import io.reactivex.android.schedulers.AndroidSchedulers
import io.reactivex.disposables.SerialDisposable
import io.reactivex.schedulers.Schedulers
import java.util.ArrayDeque
import java.util.concurrent.TimeUnit

private fun <T : Any> detailRequest(source: () -> Observable<T>): Observable<T> =
    Observable.defer { source() }.subscribeOn(Schedulers.io()).timeout(25, TimeUnit.SECONDS)
        .observeOn(AndroidSchedulers.mainThread())

/** Each shelf owns its cursor, cancellation and strong playback group. */
internal class DetailRow(
    initial: VideoGroup,
    private val source: DetailSource,
    private val borrowedFrom: Video?,
    private val live: () -> Boolean,
) {
    private val request = SerialDisposable()
    private val pages = DetailPages()
    private var group = initial
    private var detached = false
    val list = LazyListState()
    val title = initial.title.orEmpty()
    val cards = mutableStateListOf<Video>()
    var moreLabel by mutableStateOf<String?>(null)
        private set
    val count get() = cards.size + if (moreLabel != null) 1 else 0

    init {
        append(initial, 0)
    }

    private fun append(current: VideoGroup, first: Int) {
        val added = current.videos.orEmpty().drop(first).filter {
            it !== borrowedFrom && !it.isContinuation && !it.getTitle().isNullOrBlank()
        }
        cards.addAll(added)
        pages.advance(current.mediaGroup?.nextPageKey)
        moreLabel = if (pages.next != null) "Load more" else null
    }

    fun more(auto: Boolean = false, skipped: Int = 0) {
        if (request.isDisposed || !live() || (auto && pages.failed)) return
        val previous = group.mediaGroup ?: return
        if (!pages.start()) return
        moreLabel = "Loading…"
        var emitted = false
        fun valid() = !request.isDisposed && live()
        request.set(detailRequest { source.more(previous) }.take(1).subscribe({ media ->
            if (!valid()) return@subscribe
            emitted = true
            // Never mutate the caller's already loaded Liked Music group. Its
            // original items remain held by DetailOrigin for Back and playback.
            val fresh = borrowedFrom != null && !detached
            val start = if (fresh) 0 else group.size
            group = if (fresh) VideoGroup.from(media) else VideoGroup.from(group, media)
            detached = true
            val before = cards.size
            append(group, start)
            // Skip a bounded run of blocked-only pages. Otherwise an explicit
            // Load more cell remains reachable even in an empty shelf.
            if (before == cards.size && pages.next != null && skipped < 2) more(auto, skipped + 1)
        }, {
            if (valid()) {
                pages.fail()
                moreLabel = "Retry"
            }
        }, {
            if (valid() && !emitted) {
                pages.advance(null)
                moreLabel = null
            }
        }))
    }

    fun close() = request.dispose()
}

/** Keep visited shelves and both scroll axes alive while Watch or a child is open. */
internal class DetailVisit(
    val origin: DetailOrigin,
    private val source: DetailSource,
    private val owner: (DetailVisit) -> Boolean,
) {
    private val load = SerialDisposable()
    private val sorting = SerialDisposable()
    private var generation = 0
    private val incoming = ArrayDeque<MediaGroup>()
    private var scheduled = false
    private var completed = false
    private var preferFirstCard = true
    val rows = mutableStateListOf<DetailRow>()
    val list = LazyListState()
    var cursor by mutableStateOf(DetailCursor())
        private set
    var lastCard = DetailCursor(0)
        private set
    var channel by mutableStateOf(origin.channel)
        private set
    var grid by mutableStateOf(origin.grid)
        private set
    var loading by mutableStateOf(true)
        private set
    var failed by mutableStateOf(false)
        private set
    var sortLoading by mutableStateOf(false)
        private set
    var sortGroups by mutableStateOf<List<MediaGroup>?>(null)
        private set
    var sortFailed by mutableStateOf(false)
        private set

    private fun live() = !load.isDisposed && owner(this)
    fun focus(at: DetailCursor) {
        preferFirstCard = false
        cursor = at
        if (at.shelf >= 0) lastCard = at
    }

    private fun accept(group: VideoGroup, borrowed: Boolean = false) {
        val row = DetailRow(group, source, if (borrowed) origin.video else null, ::live)
        if (row.count == 0) {
            row.close()
            return
        }
        if (rows.isEmpty()) {
            grid = origin.grid || group.mediaGroup?.type == MediaGroup.TYPE_CHANNEL_UPLOADS
        } else grid = false
        rows.add(row)
        if (preferFirstCard) focus(DetailCursor(rows.lastIndex))
    }

    // The channel API emits whole sections at once. Do not block a remote
    // press while constructing every offscreen card on a low-end television.
    private val frame = Choreographer.FrameCallback {
        scheduled = false
        if (live()) {
            incoming.poll()?.let { accept(VideoGroup.from(it)) }
            drain()
        }
    }

    private fun drain() {
        if (incoming.isNotEmpty() && !scheduled) {
            scheduled = true
            Choreographer.getInstance().postFrameCallback(frame)
        } else if (incoming.isEmpty() && completed) loading = false
    }

    private fun clear() {
        generation++
        load.set(null)
        sorting.set(null)
        sortGroups = null
        sortLoading = false
        if (scheduled) Choreographer.getInstance().removeFrameCallback(frame)
        scheduled = false
        incoming.clear()
        rows.forEach { it.close() }
        rows.clear()
    }

    fun start() {
        if (!live()) return
        clear()
        val ticket = generation
        fun valid() = ticket == generation && live()
        cursor = DetailCursor()
        lastCard = DetailCursor(0)
        preferFirstCard = true
        loading = true
        completed = false
        failed = false
        if (origin.target == DetailTarget.Uploads && origin.load == DetailLoad.Loaded) {
            origin.originalGroup?.let { accept(it, borrowed = true) }
            loading = false
            return
        }
        load.set(detailRequest { source.load(origin) }.subscribe({ batch ->
            if (valid()) {
                batch.channel?.let { channel = it }
                incoming.addAll(batch.rows)
                drain()
            }
        }, {
            if (valid()) {
                failed = true
                completed = true
                drain()
            }
        }, {
            if (valid()) {
                completed = true
                drain()
            }
        }))
    }

    fun loadSorting() {
        val key = channel ?: return
        if (!live() || sortLoading) return
        val ticket = generation
        sortLoading = true
        sortFailed = false
        sorting.set(detailRequest { source.sorting(key) }
            .take(1).defaultIfEmpty(emptyList()).subscribe({ groups ->
                if (ticket == generation && live()) {
                    sortLoading = false
                    sortGroups = groups.filter { !it.title.isNullOrBlank() }
                }
            }, {
                if (ticket == generation && live()) {
                    sortFailed = true
                    sortLoading = false
                    sortGroups = emptyList()
                }
            }))
    }

    fun dismissSort() {
        sorting.set(null)
        sortLoading = false
        sortGroups = null
    }

    fun close() {
        clear()
        load.dispose()
        sorting.dispose()
    }
}

internal class DetailStack(
    ownsProfile: () -> Boolean, private val source: DetailSource = DetailSource(),
) {
    private val visits = DetailTrail<DetailVisit>(ownsProfile) { it.close() }
    var top by mutableStateOf<DetailVisit?>(null)
        private set

    fun active(visit: DetailVisit?) = visits.active(visit)

    /** A stale command is consumed, not delegated to the old presenter. */
    fun open(parent: DetailVisit?, video: Video): Boolean {
        if (!active(parent)) return true
        val target = video.detailTarget()
        if (target == DetailTarget.Delegate) return false
        return push(parent, DetailOrigin(video, target))
    }

    fun activate(parent: DetailVisit?, video: Video, delegate: (TvAction) -> Unit) {
        if (!open(parent, video) && active(parent)) delegate(TvAction.Open(video))
    }

    fun push(parent: DetailVisit?, origin: DetailOrigin): Boolean {
        val visit = DetailVisit(origin, source, visits::contains)
        if (!visits.push(parent, visit)) {
            visit.close()
            return false
        }
        top = visit
        visit.start()
        return true
    }

    fun back(visit: DetailVisit): Boolean {
        if (!visits.pop(visit)) return false
        top = visits.current
        return top == null
    }

    fun close() {
        visits.close()
        top = null
    }
}
