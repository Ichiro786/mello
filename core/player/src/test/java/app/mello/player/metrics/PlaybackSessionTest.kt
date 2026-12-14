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
        assertFalse(keys.any { it.contains("id", ignoreCase = true) || it.contains("url", ignoreCase = true) || it.contains("title", ignoreCase = true) })
    }

    @Test fun percentiles() {
        assertEquals(-1, PlaybackSession.percentile(emptyList(), 50))
        assertEquals(3, PlaybackSession.percentile(listOf(5, 1, 3), 50))
        assertEquals(10, PlaybackSession.percentile((1L..10L).toList(), 90))
    }
}
