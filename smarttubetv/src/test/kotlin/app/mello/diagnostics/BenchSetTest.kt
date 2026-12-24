package app.mello.diagnostics

import org.junit.Test

class BenchSetTest {
    @Test fun defaultSetIsValidAndCoversTheModes() {
        val entries = BenchSet.parse(BenchSet.DEFAULT)
        check(entries.size == 6)
        check(entries.mapNotNull { it.mode }.toSet() == setOf("avc", "vp9", "sabr", "captions", "dash", "hls"))
    }

    @Test fun commentsBlankLinesAndBadIdsAreSkipped() {
        val entries = BenchSet.parse("# note\n\nok abcdefghijk VP9\nshort abc\nnomode ABCDEFGHIJ_\n")
        check(entries == listOf(BenchEntry("ok", "abcdefghijk", "vp9"), BenchEntry("nomode", "ABCDEFGHIJ_", null))) { entries }
    }
}
