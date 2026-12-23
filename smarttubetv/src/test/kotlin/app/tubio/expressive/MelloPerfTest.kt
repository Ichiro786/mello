package app.tubio.expressive

import org.junit.Test

class MelloPerfTest {
    @Test fun firstFrameRebufferAndSeekAreSeparated() {
        val s = PlaybackSession()
        s.start(1_000)
        s.buffering(1_000)          // initial load is not a rebuffer
        s.ready(1_600)
        s.firstFrame(1_700)
        s.seekStarted(5_000)
        s.buffering(5_000)          // seek buffering is not a rebuffer
        s.ready(5_350)
        s.buffering(9_000)          // a stall the viewer sees
        s.ready(9_400)
        s.dropped(3); s.dropped(2)
        s.decoder("OMX.test.vp9", 40)
        s.format(1080, 30f)
        val line = s.summary()!!
        check("ttff=700 ms" in line) { line }
        check("rebuffers=1 (400 ms)" in line) { line }
        check("dropped=5" in line) { line }
        check("seeks=1× median 350 ms" in line) { line }
        check("video=1080p@30" in line) { line }
        check(s.summary() == null) { "a session is reported once" }
    }

    @Test fun sessionWithoutAFrameReportsNone() {
        val s = PlaybackSession()
        check(s.summary() == null)
        s.start(0); s.error(1)
        val line = s.summary()!!
        check("ttff=none" in line && "error=type1" in line) { line }
    }

    @Test fun frameStatsCountsMissedVsyncs() {
        val f = FrameStats(1000.0 / 60)
        check(f.summary() == null)
        repeat(90) { f.add(8.0) }
        repeat(10) { f.add(40.0) }
        val line = f.summary()!!
        check("frames=100 janky=10 (10.0%)" in line) { line }
        check("p50=8.0ms" in line && "p99=40.0ms" in line) { line }
    }
}
