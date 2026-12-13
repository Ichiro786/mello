package app.tubio.expressive

/** Runs under JUnit and directly with Kotlin/JVM, without an Android runtime or network. */
internal object HomeSnapshotChecks {
    private val first = HomeTile("a", "First", null, "Creator • 12 views", null, 3_605_000, 40f, false, false)
    private val second = first.copy(key = "b", title = "Second")
    private fun shelf(vararg tiles: HomeTile) = HomeShelf("all:1", "Recommended", tiles.toList(), false)

    fun selectionAndActions() {
        val original = shelf(first, second)
        val updated = original.withProgress("b", 48f)
        check(updated !== original && updated.cards[0] === original.cards[0])
        check(original.withProgress("absent", 0f) === original)
        check(original.withProgress("b", 40f) === original)
        check(original.withProgress("b", Float.NaN) === original)
        check(original.position("b", 1) == 1)
        check(original.position("b", -1) == 1)
        check(shelf(second, first).position("b", 1) == 0)
        check(shelf(first).position("b", 1) == 0)
        check(original.accepts(original, 1, "b"))
        check(!updated.accepts(original, 1, "b"))
        check(!original.accepts(original, 1, "a"))
        check(!original.accepts(original, -1, "a"))
        check(!original.accepts(original, 2, "b"))
        check(original.cards[1].progress == .4f && updated.cards[1].progress == .48f)
    }

    fun rendering() {
        check(first.duration() == "1:00:05")
        check(first.copy(durationMs = 62_000).duration() == "1:02")
        check(first.copy(durationMs = 0).duration() == "")
        check(first.copy(badge = "Soon").duration() == "Soon")
        check(first.copy(live = true, badge = "1:02").duration() == "Live")
        check(first.subtitle(false) == "Creator · 12 views")
        check(first.copy(durationMs = 3_600_000, detail = "Creator").subtitle(true) == "36 min left · Creator")
        check(first.copy(percentWatched = Float.NaN).progress == 0f)
        check(first.copy(percentWatched = -1f).progress == 0f)
        check(first.copy(percentWatched = 101f).progress == 1f)
    }

    fun history() {
        for (n in 0 until 32) {
            val all = n and 1 != 0
            val enabled = n and 2 != 0
            val child = n and 4 != 0
            val accepted = n and 8 != 0
            val signedIn = n and 16 != 0
            val mode = homeHistory(all, enabled, child, accepted, signedIn)
            val visible = all && enabled && !child && accepted
            check((mode != HomeHistory.Hidden) == visible)
            check((mode == HomeHistory.LocalAndRemote) == (visible && signedIn))
        }
        for (flags in 0 until 16) {
            for (progress in listOf(-1f, 0f, 0.1f, 50f, 94.99f, 95f, 100f, Float.NaN)) {
                val allowed = eligibleForResume(flags and 1 != 0, flags and 2 != 0,
                    flags and 4 != 0, flags and 8 != 0, progress)
                check(allowed == (flags == 0 && progress in listOf(0.1f, 50f, 94.99f)))
            }
        }
    }
}
