package app.tubio.expressive

import org.junit.Test

class PlaybackChoicesTest {
    @Test fun captureSelectionWithoutWritingOnOpenCancelOrReselect() {
        val writes = mutableListOf<Int>()
        val picker = PlaybackChoices("Buffer", listOf("Low", "Medium", "High", "Highest"), 2) { writes.add(it) }
        check(picker.initialFocus == 2)
        check(picker.summary == "High")
        check(!picker.select(2, allowed = true))
        check(!picker.select(0, allowed = false))
        check(!picker.select(-1, allowed = true))
        check(!picker.select(4, allowed = true))
        check(writes.isEmpty())
        check(picker.select(0, allowed = true))
        check(writes == listOf(0))
    }

    @Test fun missingSelectionIsNotAnImplicitWrite() {
        val writes = mutableListOf<Int>()
        val menu = PlaybackChoices("Mode", listOf("Play all", "Repeat"), -1) { writes.add(it) }
        check(menu.initialFocus == 0)
        check(menu.summary == "Not set")
        check(writes.isEmpty())
        check(menu.select(0, allowed = true))
        check(writes == listOf(0))
        val empty = PlaybackChoices("Mode", emptyList(), -1) { error("No options to activate") }
        check(!empty.select(0, allowed = true))
    }
}
