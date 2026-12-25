package app.tubio.expressive

import org.junit.Test

class WatchLayersTest {
    private fun entry(id: String, replies: String? = null) =
        CommentEntry(id, "a", null, "", "text", "", if (replies == null) "" else "2", replies)

    @Test fun doubleTapBecomesPillOnlyAndAccumulates() {
        val first = nextSeekPill(null, true, 1_000)
        check(!first.pillOnly && first.label == "+10s")
        val second = nextSeekPill(first, true, 1_000 + DOUBLE_TAP_MS)
        check(second.pillOnly && second.label == "+20s")
        val third = nextSeekPill(second, true, second.at + PILL_CHAIN_MS)
        check(third.pillOnly && third.label == "+30s")
        val reversed = nextSeekPill(third, false, third.at + 100)
        check(reversed.pillOnly && reversed.label == "−10s")
        val later = nextSeekPill(reversed, false, reversed.at + PILL_CHAIN_MS + 1)
        check(!later.pillOnly && later.label == "−10s")
    }

    @Test fun slowSecondPressIsNotADoubleTap() {
        val first = nextSeekPill(null, false, 0)
        val second = nextSeekPill(first, false, DOUBLE_TAP_MS + 1)
        check(!second.pillOnly && second.seconds == 10)
    }

    @Test fun commentsPageOnceAndStopAtTheEnds() {
        var panel = CommentsPanel()
        check(panel.move(1).focus == 0 && !panel.wantsMore)
        panel = panel.page(listOf(entry("1"), entry("2"), entry("2")), "next")
        check(panel.entries.map { it.id } == listOf("1", "2") && panel.wantsMore)
        panel = panel.page(listOf(entry("2"), entry("3")), "next")
        check(panel.entries.size == 3 && panel.next == null) { "a repeated key must not loop" }
        check(panel.move(10).focus == panel.footer && panel.move(-10).focus == 0)
    }

    @Test fun oneThreadIsOpenAndRepliesKeepTheFocusedRow() {
        var panel = CommentsPanel().page(listOf(entry("1", "r1"), entry("2", "r2")), null).toggle()
        check(panel.open == "1")
        panel = panel.move(1).replies("1", listOf(entry("a"), entry("b")))
        check(panel.entries.map { it.id } == listOf("1", "a", "b", "2"))
        check(panel.entries[panel.focus].id == "2")
        val collapsed = panel.move(-1).toggle()
        check(collapsed.open == null && collapsed.entries.size == 2 && collapsed.focus == 0)
        val other = panel.toggle()
        check(other.open == "2" && other.entries.size == 2 && other.focus == 1)
        check(other.replies("1", listOf(entry("late"))) == other) { "a stale reply page is ignored" }
    }
}
