package app.tubio.expressive

import org.junit.Test

class MelloChoicesTest {
    @Test fun staleDeniedAndCancelledChoicesCannotWrite() {
        var writes = 0
        val menu = MelloChoices("test", "", listOf(MelloChoice("one") { writes++ }), 25)
        check(menu.initial == 0)
        check(!menu.confirm(-1, true))
        check(!menu.confirm(0, false))
        menu.cancel()
        check(!menu.confirm(0, true))
        check(writes == 0)
    }

    @Test fun activeRadioDoesNotReselectOrTriggerOtherCallbacks() {
        var writes = 0
        fun menu() = MelloChoices("test", "", listOf(
            MelloChoice("same", checked = false) { writes += 100 },
            MelloChoice("same", checked = true) { writes++ },
        ), 1)
        val first = menu()
        check(first.initial == 1 && first.confirm(1, true))
        check(!first.confirm(0, true) && writes == 0)
        val second = menu()
        check(second.confirm(0, true) && !second.confirm(0, true))
        check(writes == 100)
    }

    @Test fun checkedToggleCanBeTurnedOffExactlyOnce() {
        var state = true
        val menu = MelloChoices("test", "", listOf(
            MelloChoice("flag", checked = true, toggle = true) { state = !state },
        ))
        check(menu.confirm(0, true) && !state)
        check(!menu.confirm(0, true) && !state)
    }
}
