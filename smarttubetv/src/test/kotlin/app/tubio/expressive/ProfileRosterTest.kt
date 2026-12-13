package app.tubio.expressive

import org.junit.Assert.assertEquals
import org.junit.Test

class ProfileRosterTest {
    private data class Demo(val display: String)
    private val a = Demo("Same")
    private val b = Demo("Same")
    private val items = listOf(a, b)

    private fun ProfileRoster<Demo>.actions(vararg slots: Int, current: List<Demo> = items): List<String> {
        val events = mutableListOf<String>()
        for (slot in slots) choose(
            slot, current,
            guest = { events.add("guest") },
            account = { events.add(if (it === a) "a" else if (it === b) "b" else "unknown") },
            add = { events.add("add") },
            stale = { events.add("stale") },
        )
        return events
    }

    @Test fun guestAndAddAreReachableWithoutAccounts() {
        fun empty() = ProfileRoster<Demo>(emptyList()) { false }
        assertEquals(0, empty().selectedIndex)
        assertEquals(listOf("guest"), empty().actions(0, current = emptyList()))
        assertEquals(listOf("add"), empty().actions(1, 1, current = emptyList()))
    }

    @Test fun duplicateTitlesChooseExactObjectOnce() {
        val first = ProfileRoster(items) { it === a }
        assertEquals(1, first.selectedIndex)
        assertEquals(listOf("b"), first.actions(-1, 4, 2, 2, 1))
        val second = ProfileRoster(items) { it === b }
        assertEquals(2, second.selectedIndex)
        assertEquals(listOf("a"), second.actions(1))
    }

    @Test fun staleRosterNeverSelectsReplacement() {
        for (changed in listOf(listOf(b, a), listOf(a), listOf(a, b.copy()), items + a)) {
            for (slot in 0..3) {
                val roster = ProfileRoster(items) { false }
                assertEquals(listOf("stale"), roster.actions(slot, slot, current = changed))
            }
        }
    }

    @Test fun backgroundSelectionChangeOrAmbiguityIsStale() {
        var active = a
        val roster = ProfileRoster(items) { it === active }
        active = b
        assertEquals(listOf("stale"), roster.actions(0))
        assertEquals(listOf("stale"), ProfileRoster(items) { true }.actions(2))
    }

    @Test fun resumeRefreshesSelectionAndSlotRange() {
        val live = items.toMutableList()
        val before = ProfileRoster(live) { it === a }
        live.removeAt(0)
        assertEquals(listOf("stale"), before.actions(1, current = live))
        val after = ProfileRoster(live) { it === b }
        assertEquals(1, after.selectedIndex)
        assertEquals(listOf("add"), after.actions(2, current = live))
    }
}
