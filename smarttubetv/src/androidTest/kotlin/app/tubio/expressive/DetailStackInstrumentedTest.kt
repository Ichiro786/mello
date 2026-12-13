package app.tubio.expressive

import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.liskovsoft.mediaserviceinterfaces.ContentService
import com.liskovsoft.mediaserviceinterfaces.MediaItemService
import com.liskovsoft.mediaserviceinterfaces.ServiceManager
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemMetadata
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup
import io.reactivex.Observable
import io.reactivex.subjects.PublishSubject
import java.lang.reflect.Proxy
import java.util.concurrent.atomic.AtomicReference
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Disposable guest fixture. Only service I/O is substituted. This exercises
 * the actual adapter, Rx scheduling, VideoGroup mapping, visits and delegation,
 * not the player Activity, rendering or a live YouTube account.
 */
@RunWith(AndroidJUnit4::class)
class DetailStackInstrumentedTest {
    private val runner get() = InstrumentationRegistry.getInstrumentation()

    private fun <T> main(body: () -> T): T {
        val result = AtomicReference<Result<T>>()
        runner.runOnMainSync { result.set(runCatching(body)) }
        return result.get().getOrThrow()
    }

    private fun until(body: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 5_000
        while (!main(body)) {
            check(SystemClock.elapsedRealtime() < deadline) { "Timed out waiting for detail visit" }
            runner.waitForIdleSync()
            SystemClock.sleep(15)
        }
    }

    private inline fun <reified T> endpoint(noinline answer: (String, Array<out Any?>) -> Any?): T {
        return Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { self, method, args ->
            when (method.name) {
                "equals" -> self === args?.firstOrNull()
                "hashCode" -> System.identityHashCode(self)
                "toString" -> "Disposable detail service"
                else -> answer(method.name, args ?: emptyArray()) ?: when (method.returnType) {
                    Int::class.javaPrimitiveType -> 0
                    Boolean::class.javaPrimitiveType -> false
                    Long::class.javaPrimitiveType -> 0L
                    Double::class.javaPrimitiveType -> 0.0
                    else -> null
                }
            }
        } as T
    }

    private fun item(id: String?, playlist: String? = null, index: Int = 0, nested: Boolean = false) =
        endpoint<MediaItem> { name, _ ->
            when (name) {
                "getVideoId" -> id
                "getType" -> if (id == null) MediaItem.TYPE_PLAYLIST else MediaItem.TYPE_VIDEO
                "getTitle" -> id ?: "Playlist $playlist"
                "getPlaylistId" -> playlist
                "getPlaylistIndex" -> index
                "getParams" -> "fixture-params"
                "hasUploads" -> nested
                "getDurationMs" -> 60000L
                "getPercentWatched" -> 4
                else -> null
            }
        }

    private fun group(type: Int, elements: List<MediaItem>, next: String? = null) =
        endpoint<MediaGroup> { name, _ ->
            when (name) {
                "getType" -> type
                "getTitle" -> "Fixture"
                "getMediaItems" -> elements
                "getNextPageKey" -> next
                "isEmpty" -> elements.isEmpty()
                else -> null
            }
        }

    @Test fun oldOwnerCannotPublishAndNestedWatchHandoffKeepsExactCard() {
        val old = PublishSubject.create<List<MediaGroup>>()
        val independent = PublishSubject.create<Int>()
        val unrelated = independent.subscribe()
        val opening = item(null, "p", nested = true)
        val channel = group(MediaGroup.TYPE_CHANNEL, listOf(item("one"), opening))
        val page = group(MediaGroup.TYPE_CHANNEL_UPLOADS, listOf(item("same", "p")), next = "first")
        val repeated = item("same", "p", index = 1)
        val more = group(MediaGroup.TYPE_CHANNEL_UPLOADS, listOf(repeated), next = "first")
        val content = endpoint<ContentService> { name, args ->
            when (name) {
                "getChannelObserve" -> when (args.single()) {
                    "ownerA" -> old
                    "ownerB" -> Observable.just(listOf(channel))
                    else -> error("Unexpected channel")
                }
                "getGroupObserve" -> {
                    check(args.single() === opening)
                    Observable.just(page)
                }
                "continueGroupObserve" -> {
                    check(args.single() === page)
                    Observable.just(more)
                }
                else -> error("Unexpected call: $name")
            }
        }
        val services = endpoint<ServiceManager> { name, _ -> check(name == "getContentService"); content }
        val stack = main { DetailStack({ true }, DetailSource { services }) }
        try {
            val stale = main {
                check(stack.open(null, Video().apply { channelId = "ownerA" }))
                requireNotNull(stack.top)
            }
            until { old.hasObservers() }
            val parent = main {
                check(stack.back(stale))
                check(stack.open(null, Video().apply { channelId = "ownerB" }))
                requireNotNull(stack.top)
            }
            until { parent.rows.isNotEmpty() && !parent.loading }
            old.onNext(listOf(page))
            old.onComplete()
            runner.waitForIdleSync()
            val child = main {
                check(!old.hasObservers() && independent.hasObservers())
                check(stack.active(parent) && !stack.back(stale))
                check(stale.rows.isEmpty() && parent.rows.single().cards.size == 2)
                parent.focus(DetailCursor(0, 1))
                val source = parent.rows.single().cards[1]
                check(source.mediaItem === opening)
                stack.activate(parent, source) { error("Playlist escaped to classic") }
                requireNotNull(stack.top).also { check(it !== parent && it.origin.video === source) }
            }
            until { child.rows.isNotEmpty() }
            main {
                val shelf = child.rows.single()
                check(shelf.moreLabel != null)
                child.focus(DetailCursor(0, 1))
                shelf.more()
                shelf.more()
            }
            until { child.rows.single().cards.size == 2 }
            main {
                val shelf = child.rows.single()
                check(shelf.moreLabel == null)
                val video = shelf.cards[child.cursor.cell]
                check(video.mediaItem === repeated && video.playlistIndex == 1)
                check(video.group === shelf.cards[0].group && video.group.mediaGroup === more)
                var launch: TvAction? = null
                stack.activate(child, video) { launch = it }
                check((launch as TvAction.Open).video === video)
                check(stack.top === child && child.rows.single().cards[child.cursor.cell] === video)
                check(!stack.back(child))
                check(stack.top === parent && parent.rows.single().cards[parent.cursor.cell].mediaItem === opening)
                check(stack.back(parent) && stack.top == null)
            }
        } finally {
            main { stack.close() }
            unrelated.dispose()
        }
    }

    @Test fun metadataReloadNestedItemAndLoadedGroupUseTheirOwnTransports() {
        val page = group(MediaGroup.TYPE_CHANNEL_UPLOADS, listOf(item("first")))
        val empty = group(MediaGroup.TYPE_CHANNEL_UPLOADS, emptyList())
        val metadata = endpoint<MediaItemMetadata> { name, _ ->
            check(name == "getSuggestions")
            listOf(empty, page)
        }
        val content = endpoint<ContentService> { name, args ->
            check(name == "getGroupObserve" && (args.single() == "reload" || args.single() is MediaItem))
            Observable.just(page)
        }
        val videos = endpoint<MediaItemService> { name, args ->
            check(name == "getMetadataObserve" && args.toList() == listOf("seed", "p", 0, "params"))
            Observable.just(metadata)
        }
        val services = endpoint<ServiceManager> { name, _ ->
            when (name) {
                "getContentService" -> content
                "getMediaItemService" -> videos
                else -> error("Unexpected service")
            }
        }
        val source = DetailSource { services }
        val samples = listOf(
            Video().apply { videoId = "seed"; playlistId = "p"; playlistParams = "params" },
            Video().apply { playlistId = "p2"; reloadPageKey = "reload" },
            Video().apply { channelId = "creator" },
            Video.from(item(null, "p3", nested = true)),
        )
        samples.forEach { sample ->
            val result = source.load(DetailOrigin(sample, DetailTarget.Uploads)).blockingFirst()
            check(result.rows.single() === page)
        }
        main {
            val loaded = VideoGroup.from(group(MediaGroup.TYPE_CHANNEL, listOf(
                item(null, "LM"), item("keep", "LM"),
            )))
            val stack = DetailStack({ true }, DetailSource { error("Loaded group was fetched again") })
            try {
                check(stack.open(null, loaded.videos[0]))
                val visit = requireNotNull(stack.top)
                check(visit.rows.single().cards.single() === loaded.videos[1])
                check(loaded.videos.size == 2)
            } finally {
                stack.close()
            }
        }
    }
}
