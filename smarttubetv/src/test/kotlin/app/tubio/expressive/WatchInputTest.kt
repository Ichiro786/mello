package app.tubio.expressive

import org.junit.Test

class WatchInputTest {
    @Test fun oneOwnerThroughKeyUp() = WatchInputChecks.ownership()
    @Test fun repeatStaysOnOriginalSurface() = WatchInputChecks.repeatIsolation()
    @Test fun returningToSeekCannotReviveAHeldArrow() = WatchInputChecks.seekRoundTripDuringHold()
    @Test fun overlappingPressesKeepOwnersButNotStaleRepeats() = WatchInputChecks.overlappingOwnership()
    @Test fun seekAndShelfReturnToOrigin() = WatchInputChecks.navigation()
    @Test fun reconcileIdsAndExpiredFilters() = WatchInputChecks.refreshedShelves()
    @Test fun shortsBoundariesAndBack() = WatchInputChecks.shorts()
    @Test fun nativeMenusStayNativeAndBackDoesNotLeak() = WatchInputChecks.nativeMenuOwnership()
    @Test fun speedAndCaptionFocusAndOneShotCommit() = WatchInputChecks.menuFocusAndCommit()
    @Test fun staleOrFailedControllerChoiceDoesNotRetry() = WatchInputChecks.menuFailureAndVideoChange()

    @Test fun nativeReturnWaitsForFreshWakeAndNeverReplaysConfirm() {
        val gate = WatchPressGate()
        val cursor = WatchCursor()
        val bookmark = WatchNativeReturn()
        for (button in listOf(WatchButton.QUALITY, WatchButton.CC, WatchButton.SPEED, WatchButton.MORE)) {
            cursor.show(false)
            cursor.focusTransport(button)
            check(gate.down(1, WatchKey.CONFIRM, false, true, "a", cursor.region) == WatchRoute.HANDLE)
            check(cursor.handle(WatchKey.CONFIRM, 0, false) == button)
            bookmark.remember("a", button, true)
            gate.suspendGestures()
            check(gate.down(1, WatchKey.CONFIRM, true, false, null, null) == WatchRoute.CONSUME)
            check(gate.release(1))
            check(gate.down(2, WatchKey.BACK, false, false, null, null) == WatchRoute.NATIVE)
            check(gate.down(2, WatchKey.BACK, true, true, "a", null) == WatchRoute.NATIVE)
            check(!gate.release(2))
            check(gate.down(1, WatchKey.CONFIRM, false, true, "a", null) == WatchRoute.WAKE)
            cursor.show(false)
            bookmark.restore("a", cursor)
            check(watchTransport[cursor.index] == button)
            check(gate.down(1, WatchKey.CONFIRM, true, true, "a", cursor.region) == WatchRoute.CONSUME)
            check(gate.release(1))
            cursor.show(false)
            bookmark.restore("a", cursor)
            check(watchTransport[cursor.index] == WatchButton.PLAY)
        }
    }

    @Test fun nativeReturnCannotLeakAcrossMediaViewsOrNoOpChoices() {
        val cursor = WatchCursor()
        val bookmark = WatchNativeReturn()
        fun expectPlay(video: String = "a") {
            cursor.show(false)
            bookmark.restore(video, cursor)
            check(watchTransport[cursor.index] == WatchButton.PLAY)
        }
        bookmark.remember("a", WatchButton.QUALITY, true)
        expectPlay("b")
        expectPlay()
        bookmark.remember("a", WatchButton.MORE, true)
        cursor.show(true)
        bookmark.restore("a", cursor)
        check(cursor.region == WatchRegion.SHORT && shortActions[cursor.index] == WatchButton.PLAY)
        expectPlay()
        bookmark.remember("a", WatchButton.CC, true)
        bookmark.clear()
        expectPlay()
        bookmark.remember("a", WatchButton.SPEED, false)
        expectPlay()
        bookmark.remember("a", WatchButton.LIKE, true)
        expectPlay()
        bookmark.remember("", WatchButton.MORE, true)
        expectPlay("")
    }
}
