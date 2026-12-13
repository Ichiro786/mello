package app.tubio.expressive

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal data class SearchState<T>(
    val videos: List<T> = emptyList(),
    val loading: Boolean = false,
    val failed: Boolean = false,
    val appending: Boolean = false,
    val appendFailed: Boolean = false,
)

internal data class SearchPage<T, C>(val added: List<T>, val next: C?)

/**
 * One session per account, query, filter and retry. Commands and publication run
 * on the screen's main scope; fetch owns IO and returns only new, visible cards.
 * Nothing here owns an Activity, requester or grid. A grid can disappear while
 * editing without losing its pages, and closing a session cancels both jobs.
 */
internal class SearchPager<T, C : Any>(
    private val scope: CoroutineScope,
    private val hasQuery: Boolean,
    private val tokenOf: (C) -> String?,
    private val fetch: suspend (cursor: C?, existing: List<T>) -> SearchPage<T, C>,
) {
    private val mutable = MutableStateFlow(SearchState<T>(loading = hasQuery))
    val state = mutable.asStateFlow()
    private val submitted = CompletableDeferred<Unit>()
    private val visited = hashSetOf<String>()
    private var cursor: C? = null
    private var initial: Job? = null
    private var append: Job? = null
    private var closed = false

    fun start(preview: Boolean) {
        if (!hasQuery || closed || initial != null) return
        initial = scope.launch {
            try {
                if (preview) withTimeoutOrNull(550L) { submitted.await() }
                val page = fetch(null, emptyList())
                currentCoroutineContext().ensureActive()
                cursor = page.next
                mutable.value = SearchState(videos = page.added)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
                mutable.value = SearchState(failed = true)
            }
        }
    }

    fun submit() {
        submitted.complete(Unit)
    }

    fun nextPage() {
        val before = state.value
        if (closed || before.loading || before.appending || cursor == null) return
        mutable.value = before.copy(appending = true, appendFailed = false)
        append = scope.launch {
            try {
                // A duplicate/blocked page may still have a good continuation.
                for (attempt in 1..3) {
                    val current = cursor ?: break
                    val token = tokenOf(current)
                    if (token.isNullOrBlank() || token in visited) {
                        cursor = null
                        break
                    }
                    val page = fetch(current, before.videos)
                    currentCoroutineContext().ensureActive()
                    visited.add(token)
                    cursor = page.next?.takeUnless { tokenOf(it).isNullOrBlank() || tokenOf(it) in visited }
                    if (page.added.isNotEmpty()) {
                        mutable.value = SearchState(videos = before.videos + page.added)
                        return@launch
                    }
                }
                mutable.value = before.copy(appending = false, appendFailed = cursor != null)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
                mutable.value = before.copy(appending = false, appendFailed = true)
            }
        }
    }

    /** Going back to the keyboard cancels only grid pagination, not the original query. */
    fun cancelAppend() {
        append?.cancel()
        append = null
        if (state.value.appending) mutable.value = state.value.copy(appending = false)
    }

    fun close() {
        closed = true
        initial?.cancel()
        cancelAppend()
        submitted.cancel()
        cursor = null
        visited.clear()
        mutable.value = SearchState()
    }
}

// The result grid may omit a channel hero or contain fewer items after reloading.
internal fun restoredSearchIndex(saved: Int, count: Int): Int = saved.coerceIn(0, (count - 1).coerceAtLeast(0))
