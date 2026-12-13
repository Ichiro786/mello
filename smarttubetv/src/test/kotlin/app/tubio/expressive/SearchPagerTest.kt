package app.tubio.expressive

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.junit.Test

/** Deterministic JVM checks with an in-memory source. No TV, API, or test scheduler. */
class SearchPagerTest {
    @Test fun submitStartsOneQueryAndStopsAtRepeatedCursor() = runBlocking {
        val requests = mutableListOf<String?>()
        val pager = SearchPager<String, String>(this, true, { it }) { cursor, existing ->
            requests += cursor
            when (cursor) {
                null -> SearchPage(listOf("first"), "a")
                "a" -> SearchPage(emptyList(), "b")
                else -> {
                    check(existing == listOf("first"))
                    SearchPage(listOf("second"), "a")
                }
            }
        }
        pager.start(preview = true)
        pager.submit()
        pager.start(preview = false)
        yield()
        check(pager.state.value.videos == listOf("first"))
        pager.nextPage()
        pager.nextPage()
        yield()
        pager.nextPage()
        yield()
        check(requests == listOf(null, "a", "b"))
        check(pager.state.value == SearchState(videos = listOf("first", "second")))
        pager.close()
    }

    @Test fun errorKeepsCardsAndRetriesTheSamePage() = runBlocking {
        var attempts = 0
        val pager = SearchPager<String, String>(this, true, { it }) { cursor, _ ->
            if (cursor == null) SearchPage(listOf("first"), "next") else {
                check(cursor == "next")
                if (++attempts == 1) error("offline")
                SearchPage(listOf("second"), null)
            }
        }
        pager.start(false)
        yield()
        pager.nextPage()
        yield()
        check(pager.state.value == SearchState(videos = listOf("first"), appendFailed = true))
        pager.nextPage()
        yield()
        check(pager.state.value == SearchState(videos = listOf("first", "second")))
        pager.close()
    }

    @Test fun failureAndBlankQueryAreDifferentStates() = runBlocking {
        val failed = SearchPager<String, String>(this, true, { it }) { _, _ -> error("offline") }
        failed.start(false)
        val blank = SearchPager<String, String>(this, false, { it }) { _, _ -> error("unexpected") }
        blank.start(true)
        yield()
        check(failed.state.value == SearchState<String>(failed = true))
        check(blank.state.value == SearchState<String>())
        failed.close()
        blank.close()
    }

    @Test fun profileChangeRejectsLateResponse() = runBlocking {
        val release = CompletableDeferred<Unit>()
        val old = SearchPager<String, String>(this, true, { it }) { _, _ ->
            // Model a blocking transport which returns after the account was switched.
            withContext(NonCancellable) { release.await() }
            SearchPage(listOf("previous profile"), null)
        }
        old.start(false)
        yield()
        old.close()
        release.complete(Unit)
        yield()
        check(old.state.value == SearchState<String>())
    }

    @Test fun keyboardCancelsAppendWithoutLosingResultOrRestorePosition() = runBlocking {
        val release = CompletableDeferred<Unit>()
        var attempts = 0
        val pager = SearchPager<String, String>(this, true, { it }) { cursor, _ ->
            if (cursor == null) SearchPage(listOf("a", "b"), "next") else {
                if (++attempts == 1) {
                    withContext(NonCancellable) { release.await() }
                    SearchPage(listOf("stale"), null)
                } else SearchPage(listOf("c"), null)
            }
        }
        pager.start(false)
        yield()
        pager.nextPage()
        yield()
        check(pager.state.value.appending)
        pager.cancelAppend()
        release.complete(Unit)
        yield()
        check(pager.state.value == SearchState(videos = listOf("a", "b")))
        check(restoredSearchIndex(1, pager.state.value.videos.size) == 1)
        check(restoredSearchIndex(9, 2) == 1)
        check(restoredSearchIndex(9, 0) == 0)
        pager.nextPage()
        yield()
        check(pager.state.value == SearchState(videos = listOf("a", "b", "c")))
        pager.close()
    }

    @Test fun consecutiveHiddenPagesHaveABoundedRecoveryBudget() = runBlocking {
        val pager = SearchPager<String, Int>(this, true, { it.toString() }) { cursor, _ ->
            when (cursor) {
                null -> SearchPage(listOf("first"), 1)
                4 -> SearchPage(listOf("visible"), null)
                else -> SearchPage(emptyList(), cursor + 1)
            }
        }
        pager.start(false)
        yield()
        pager.nextPage()
        yield()
        check(pager.state.value == SearchState(videos = listOf("first"), appendFailed = true))
        pager.nextPage()
        yield()
        check(pager.state.value == SearchState(videos = listOf("first", "visible")))
        pager.close()
    }
}
