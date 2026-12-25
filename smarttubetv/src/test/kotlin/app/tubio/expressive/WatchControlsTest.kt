package app.tubio.expressive

import org.junit.Test

/** No device, network, user account or real media required. Android host coverage is separate. */
class WatchControlsTest {
    @Test fun moreAndLeafBackUseOneOwnerOnBothSurfaces() {
        for (short in listOf(false, true)) {
            val cursor = WatchCursor()
            val gate = WatchPressGate()
            val options = WatchOptions()
            val actions = watchMoreActions(short, true, true, false, false, false)
            cursor.show(short)
            check(cursor.handle(WatchKey.CONFIRM, 0, false) == WatchButton.PLAY)
            repeat(20) { cursor.handle(WatchKey.RIGHT, 0, false) }
            check(cursor.handle(WatchKey.CONFIRM, 0, false) == WatchButton.MORE)
            var writes = 0
            options.more("v", actions) { button ->
                check(button == WatchButton.AUDIO)
                options.request("v", button) {
                    check(options.offer("v", button, "Audio language", listOf("Hindi", "English"), 1) {
                        writes++
                    })
                }
            }
            val root = checkNotNull(options.state)
            check(root.title == "More controls" && root.focus == 0 && root.checked == -1)
            val audio = actions.indexOfFirst { it.button == WatchButton.AUDIO }
            repeat(audio) { options.move(WatchKey.DOWN) }
            val first = checkNotNull(options.state)
            check(options.select("v", first, audio) == WatchPick.APPLIED)
            val leaf = checkNotNull(options.state)
            check(leaf.focus == 1 && leaf.kind == WatchButton.AUDIO)
            fun back() {
                check(gate.down(2, WatchKey.BACK, false, true, "v", cursor.region, true) == WatchRoute.HANDLE)
                options.back()
                gate.suspendGestures()
                check(gate.down(2, WatchKey.BACK, true, true, "v", cursor.region, options.state != null) == WatchRoute.CONSUME)
                check(gate.release(2))
            }
            back()
            check(options.state?.focus == audio && options.state?.kind == WatchButton.MORE)
            check(options.select("v", leaf, 0) == WatchPick.STALE)
            check(options.select("v", first, audio) == WatchPick.STALE)
            check(writes == 0)
            back()
            check(options.state == null && writes == 0)
            check(cursor.handle(WatchKey.CONFIRM, 0, false) == WatchButton.MORE)
            if (short) {
                check(gate.down(2, WatchKey.BACK, false, true, "v", cursor.region, false) == WatchRoute.NATIVE)
                check(!gate.release(2))
            }
        }
    }

    @Test fun seekFocusHasExplicitExitAndBoundedRemoteSteps() {
        val cursor = WatchCursor()
        cursor.show(false)
        cursor.handle(WatchKey.UP, 0, false)
        check(cursor.handle(WatchKey.UP, 0, false) == WatchButton.HIDE)
        check(cursor.handle(WatchKey.CONFIRM, 0, false) == WatchButton.PLAY)
        cursor.handle(WatchKey.DOWN, 0, false)
        check(cursor.region == WatchRegion.TRANSPORT)
        check(seekDigit(5, 90_000) == 45_000L)
        check(seekDigit(9, -1) == null)
        check(seekStep(3_000, 80_000, false, 0) == 0L)
        check(seekStep(5_000, 80_000, true, 6) == 35_000L)
        check(seekStep(50_000, 80_000, true, 16) == 80_000L)
    }

    @Test fun moreKeepsAdvancedOptionsAndEveryVisibleActionIsUnique() {
        for (bits in 0 until 64) {
            fun flag(i: Int) = (bits and (1 shl i)) != 0
            val actions = watchMoreActions(flag(0), flag(1), flag(2), flag(3), flag(4), flag(5))
            val buttons = actions.map { it.button }
            check(buttons.size == buttons.distinct().size)
            check(buttons.first() == WatchButton.MODE && buttons.last() == WatchButton.SETTINGS)
            check(watchSettingsRows(flag(1), flag(2), flag(3), "1080p", "1×", true, "Autoplay on")
                .last().button == WatchButton.ADVANCED)
            check((WatchButton.AUDIO in buttons) == flag(1))
            check((WatchButton.CHAPTERS in buttons) == (flag(2) && !flag(3)))
            if (flag(0)) {
                check(buttons.containsAll(listOf(WatchButton.SPEED, WatchButton.CC, WatchButton.QUALITY)))
                check(buttons.none { it in shortActions })
            } else {
                check(buttons.containsAll(listOf(WatchButton.COMMENTS, WatchButton.SHARE, WatchButton.DISLIKE, WatchButton.SUBSCRIBE)))
                check(actions.first { it.button == WatchButton.SUBSCRIBE }.title == if (flag(4)) "Unsubscribe" else "Subscribe")
                check(actions.first { it.button == WatchButton.DISLIKE }.title == if (flag(5)) "Remove dislike" else "Dislike")
                check(actions.first { it.button == WatchButton.COMMENTS }.title == if (flag(3)) "Live chat" else "Comments")
            }
        }
        check(!watchHasDubs(sequenceOf(null, "", "  ", "und", "UND", "en", " EN ")))
        check(watchHasDubs(sequenceOf("und", "en", "En", "hi")))
        check(watchHasDubs(sequenceOf("en-US", "en-GB")))
    }

    @Test fun nestedCommitIsSingleUseAndCannotCrossMedia() {
        for (button in listOf(WatchButton.QUALITY, WatchButton.MODE, WatchButton.CHAPTERS,
            WatchButton.AUDIO, WatchButton.CC, WatchButton.SPEED)) {
            val options = WatchOptions()
            val writes = mutableListOf<Int>()
            fun nested(): WatchOptionState {
                options.more("v", listOf(WatchAction(button, button.name))) { picked ->
                    check(picked == button)
                    options.request("v", button) {
                        check(options.offer("v", button, button.name, listOf("A", "B", "C"), 1) {
                            check(options.state == null)
                            writes.add(it)
                        })
                    }
                }
                val panel = checkNotNull(options.state)
                check(options.select("v", panel, 0) == WatchPick.APPLIED)
                return checkNotNull(options.state)
            }
            val old = nested()
            check(options.select("other", old, 2) == WatchPick.STALE)
            options.back()
            check(options.state == null && writes.isEmpty())
            val accepted = nested()
            check(options.select("v", old, 2) == WatchPick.STALE)
            check(options.select("v", accepted, 2) == WatchPick.APPLIED)
            options.back()
            check(writes == listOf(2) && options.state == null)
            check(options.select("v", accepted, 2) == WatchPick.STALE)
        }
    }

    @Test fun settingsUnderMoreBacksOutOneLayerAtATime() {
        val options = WatchOptions()
        val rows = watchSettingsRows(true, false, false, "1080p", "1×", false, "Autoplay on")
        check(rows.map { it.button }.let { it.size == it.distinct().size && WatchButton.CHAPTERS !in it })
        fun leaf(button: WatchButton) = options.request("v", button) {
            check(options.offer("v", button, button.name, listOf("A", "B"), 0) {})
        }
        fun settings() = options.sheet("v", WatchButton.SETTINGS, "Playback settings", rows, null, ::leaf)
        options.more("v", listOf(WatchAction(WatchButton.MODE, "Mode"), WatchAction(WatchButton.SETTINGS, "Settings"))) {
            check(it == WatchButton.SETTINGS)
            settings()
        }
        check(options.select("v", checkNotNull(options.state), 1) == WatchPick.APPLIED)
        check(options.state?.kind == WatchButton.SETTINGS && options.parentKind == WatchButton.MORE)
        check(options.select("v", checkNotNull(options.state), 3) == WatchPick.APPLIED)
        check(options.state?.kind == WatchButton.SPEED && options.parentKind == WatchButton.SETTINGS)
        options.back()
        check(options.state?.kind == WatchButton.SETTINGS && options.state?.focus == 3)
        options.back()
        check(options.state?.kind == WatchButton.MORE && options.state?.focus == 1)
        options.back()
        check(options.state == null)

        options.sheet("v", WatchButton.SETTINGS, "Playback settings", rows, WatchButton.SPEED, ::leaf)
        check(options.state?.focus == 3 && options.parentKind == null)
    }

    @Test fun failedChoiceReportsOnlyTheExceptionType() {
        val options = WatchOptions()
        options.sheet("v", WatchButton.SETTINGS, "Playback settings",
            listOf(WatchAction(WatchButton.QUALITY, "Quality")), null) { error("https://private.example/token") }
        check(options.select("v", checkNotNull(options.state), 0) == WatchPick.FAILED)
        check(options.lastFailure == "IllegalStateException" && options.state == null)
    }

    @Test fun commentsSitBesideLikeInTheTransport() {
        check(watchTransport.indexOf(WatchButton.COMMENTS) == watchTransport.indexOf(WatchButton.LIKE) + 1)
        check(watchTransport.first() == WatchButton.PLAY && watchTransport.last() == WatchButton.MORE)
    }

    @Test fun nestedSheetFailureAndCancelledRepeatDoNotEscape() {
        val options = WatchOptions()
        val gate = WatchPressGate()
        val cursor = WatchRegion.SHORT
        options.more("v", listOf(WatchAction(WatchButton.MODE, "Mode"))) {
            options.request("v", WatchButton.MODE) {
                options.offer("v", WatchButton.MODE, "mode", listOf("Auto", "Pause"), 0) {}
            }
            error("controller changed")
        }
        val root = checkNotNull(options.state)
        check(gate.down(3, WatchKey.DOWN, false, true, "v", cursor, true) == WatchRoute.HANDLE)
        gate.suspendGestures()
        check(options.select("v", root, 0) == WatchPick.FAILED)
        options.back()
        check(options.state == null)
        check(gate.down(3, WatchKey.DOWN, true, true, "v", cursor, true) == WatchRoute.CONSUME)
        check(gate.release(3))
    }

    @Test fun nativeReturnStaysWithTheShortAndNeverLikes() {
        val cursor = WatchCursor()
        val bookmark = WatchNativeReturn()
        for (button in listOf(WatchButton.MORE, WatchButton.COMMENTS, WatchButton.SHARE)) {
            cursor.show(true)
            bookmark.remember("v", button, nativeShown = true, short = true)
            bookmark.restore("v", cursor)
            check(shortActions[cursor.index] == button)
            cursor.show(true)
            bookmark.restore("v", cursor)
            check(shortActions[cursor.index] == WatchButton.PLAY)
            bookmark.remember("v", button, nativeShown = true, short = true)
            cursor.show(false)
            bookmark.restore("v", cursor)
            check(watchTransport[cursor.index] == WatchButton.PLAY)
        }
        cursor.show(true)
        repeat(20) { cursor.handle(WatchKey.RIGHT, 2, false) }
        cursor.reconcile(listOf("x", "y"), emptyList(), false, false)
        check(shortActions[cursor.index] == WatchButton.PLAY)
    }

    @Test fun sameNamedProfilesAndReplayedVideoIdsNeverRestoreOldMenus() {
        data class Named(val name: String)
        val first = Named("Alex")
        val second = Named("Alex")
        val video = Named("v")
        check(first == second && first !== second)
        val scope = WatchScope(video, first)
        check(scope.owns(video) && !scope.owns(Named("v")))
        check(scope.accepts(first))
        check(!scope.accepts(second) && !scope.accepts(first))
        val guest = WatchScope(video, null)
        check(guest.accepts(null))
        check(!guest.accepts(first) && !guest.accepts(null))
        val rapid = WatchScope(video, first)
        rapid.revoke() // A -> B -> A before next frame, even if roster returns the original instance
        check(!rapid.accepts(first))
        val returning = WatchScope(video, second)
        check(!returning.accepts(null))
    }

    @Test fun focusRevealMovesOnlyClippedTilesAndSurvivesLargeText() {
        for (tile in 1..95 step 3) for (offset in -120..120) {
            val delta = watchReveal(offset, tile, 6, 106)
            check(offset - delta >= 6 && offset + tile - delta <= 106)
            if (offset >= 6 && offset + tile <= 106) check(delta == 0)
            if (offset < 6) check(offset - delta == 6)
            if (offset + tile > 106) check(offset + tile - delta == 106)
        }
        check(watchReveal(18, 150, 6, 106) == 12)
        check(watchReveal(0, 25, 20, 10) == 0)
    }
}
