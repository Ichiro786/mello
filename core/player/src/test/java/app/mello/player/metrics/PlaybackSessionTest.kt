package app.mello.player.metrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class PlaybackSessionTest {
    @Test fun measuresTtffRebuffersSeeksAndDrops() {
        val s = PlaybackSession("media3", "avc-vod", openedAtMs = 1_000)
        s.onBuffering(1_010) // before the first frame: start-up, not a rebuffer
        s.onReady(1_500)
        s.onFirstFrame(1_600)
        s.onBuffering(5_000)
        s.onReady(5_400)
        s.onSeek(6_000)
        s.onBuffering(6_001) // a seek's buffering is seek latency, not a rebuffer
        s.onReady(6_250)
        s.onDroppedFrames(3)
        s.onDroppedFrames(2)
        s.close(9_000)

        assertEquals(600, s.ttffMs)
        assertEquals(1, s.rebuffers)
        assertEquals(400, s.rebufferMs)
        assertEquals(listOf(250L), s.seekLatenciesMs)
        assertEquals(5, s.droppedFrames)
        assertEquals(8_000L, s.toMap()["durationMs"])
    }

    @Test fun reportCarriesNoIdentifiers() {
        val s = PlaybackSession("legacy", "vp9-vod", 0)
        s.onError("ERROR_CODE_IO_BAD_HTTP_STATUS")
        val keys = s.toMap().keys
        // Words, not substrings: "videoDecoder" is fine, "videoId", "url" or "title" are not.
        val words = keys.flatMap { k -> k.split(Regex("(?=[A-Z])")).map { it.lowercase() } }
        assertFalse(words.any { it in setOf("id", "url", "uri", "title", "account", "email", "token", "cookie") })
    }

    @Test fun failureReportsTypesAndPartCountsOnly() {
        val session = PlaybackSession("media3", "sabr", 0)
        session.response.record(20)
        repeat(2) { session.response.record(21) }
        session.response.record(12345)
        session.failed("player", IllegalStateException("secret", java.io.IOException("private")))
        session.onSeek(5)
        session.close(35)
        val report = session.toMap()
        assertEquals(listOf("IllegalStateException", "IOException"), report["causes"])
        assertEquals(mapOf("headers" to 1, "media" to 2, "other" to 1), report["ump"])
        assertFalse(report.toString().contains("secret"))
        assertFalse(report.toString().contains("private"))
        assertEquals(0, report["seeks"])
    }

    @Test fun recoverableFailuresRemainSeparateAndRedacted() {
        val session = PlaybackSession("media3", "sabr", 0)
        session.onLoadFailure(java.io.IOException("sensitive"), 503)
        session.onLoadFailure(java.io.EOFException("sensitive"), null)
        session.onCodecFailure(true, IllegalStateException("sensitive"))
        val report = session.toMap()
        assertEquals(2, report["loadFailures"])
        assertEquals("EOFException", report["lastLoadCause"])
        assertEquals(503, report["httpStatus"])
        assertEquals("video/IllegalStateException", report["codecFailure"])
        assertFalse(report.toString().contains("sensitive"))
        assertEquals(null, report["failureStage"])
    }

    @Test fun percentiles() {
        assertEquals(-1L, PlaybackSession.percentile(emptyList(), 50))
        assertEquals(3L, PlaybackSession.percentile(listOf(5L, 1L, 3L), 50))
        assertEquals(9L, PlaybackSession.percentile((1L..10L).toList(), 90))
        assertEquals(10L, PlaybackSession.percentile((1L..10L).toList(), 100))
    }
}
