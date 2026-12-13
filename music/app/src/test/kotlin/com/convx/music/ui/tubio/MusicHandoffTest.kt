package com.convx.music.ui.tubio

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Test

class MusicHandoffTest {
    private fun video() = checkNotNull(MusicHandoff.resolve("video_1", "PL-list", null, null))

    @Test fun parseBothFieldsIndependently() {
        val request = checkNotNull(MusicHandoff.resolve(" video_1 ", "invalid/playlist", "other", " PL-list "))
        check(request.videoId == "video_1" && request.playlistId == "PL-list")
        val fallback = checkNotNull(MusicHandoff.resolve(null, null, "video_link", "PL_link"))
        check(fallback.videoId == "video_link" && fallback.playlistId == "PL_link")
        check(MusicHandoff.resolve(null, null, null, null) == null)
        check(MusicHandoff.resolve("abc", "bad?id", "a".repeat(33), "a".repeat(129)) == null)
        check(MusicHandoff.resolve("a".repeat(32), "a".repeat(128), null, null) != null)
    }

    @Test fun playlistOnlyDoesNotFetchSong() = runBlocking {
        val request = checkNotNull(MusicHandoff.resolve(null, "PL-list", null, null))
        var starts = 0
        var fetches = 0
        check(request.dispatch<String>({ true }, { fetches++; it }) {
            check(it == null)
            starts++
        })
        check(starts == 1 && fetches == 0)
    }

    @Test fun serviceDisconnectAndRebindKeepsBothIds() = runBlocking {
        val request = video()
        val started = mutableListOf<String?>()
        var connected = true
        check(!request.dispatch({ connected }, { connected = false; it }) { started.add(it) })
        check(started.isEmpty())
        connected = true
        check(request.videoId == "video_1" && request.playlistId == "PL-list")
        check(request.dispatch({ connected }, { it }) { started.add(it) })
        check(!request.dispatch({ connected }, { it }) { started.add(it) })
        check(started == listOf("video_1"))
    }

    @Test fun cancelledOrReplacedRequestCannotStart() = runBlocking {
        val old = video()
        val replacement = video()
        check(!old.dispatch({ true }, { old.cancel(); it }) { error("cancelled start") })
        check(!old.dispatch({ true }, { it }) { error("cancelled retry") })
        check(replacement.dispatch({ true }, { it }) { check(it == "video_1") })
    }

    @Test fun cancelledLookupDoesNotConsumeTheRequest() = runBlocking {
        val request = video()
        val result = runCatching {
            request.dispatch<String>({ true }, { throw CancellationException("disconnect") }) { error("stale") }
        }
        check(result.exceptionOrNull() is CancellationException)
        check(request.dispatch({ true }, { it }) { check(it == "video_1") })
    }

    @Test fun optionalMetadataCanFailAndQueueStartCanRetry() = runBlocking {
        val request = video()
        val result = runCatching {
            request.dispatch<String>({ true }, { it }) { error("service unavailable") }
        }
        check(result.isFailure)
        check(request.dispatch<String>({ true }, { throw java.io.IOException("metadata unavailable") }) {
            check(it == null)
        })
    }
}
