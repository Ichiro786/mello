package app.tubio.expressive

/** Pure JVM checks for overlay/Leanback ownership, including changing hosts mid-press. */
internal object WatchInputChecks {
    fun ownership() {
        val gate = WatchPressGate()
        val bar = WatchRegion.TRANSPORT
        for (key in WatchKey.values()) {
            // A native menu handles the initial key; even once closed, its repeats and up remain native.
            check(gate.down(1, key, false, false, null, null) == WatchRoute.NATIVE)
            check(gate.down(1, key, true, true, "a", bar) == WatchRoute.NATIVE)
            check(!gate.release(1))
            val wake = gate.down(1, key, false, true, "a", null)
            if (key == WatchKey.BACK) {
                check(wake == WatchRoute.NATIVE && !gate.release(1))
                check(gate.down(1, key, false, true, "a", WatchRegion.SHORT) == WatchRoute.NATIVE)
                check(!gate.release(1))
            } else {
                check(wake == WatchRoute.WAKE)
                check(gate.down(1, key, true, true, "a", bar) == WatchRoute.CONSUME)
                check(gate.release(1))
            }
            check(gate.down(1, key, false, true, "a", bar) == WatchRoute.HANDLE)
            val repeatable = key == WatchKey.LEFT || key == WatchKey.RIGHT
            val expected = if (repeatable) WatchRoute.HANDLE else WatchRoute.CONSUME
            check(gate.down(1, key, true, true, "a", bar) == expected)
            check(gate.down(1, key, true, false, null, null) == WatchRoute.CONSUME)
            check(gate.down(1, key, true, true, "a", bar) == WatchRoute.CONSUME)
            check(gate.release(1) && !gate.release(1))
        }
    }

    fun repeatIsolation() {
        val gate = WatchPressGate()
        val seek = WatchRegion.SEEK
        val right = WatchKey.RIGHT
        check(gate.down(1, right, false, true, "a", seek) == WatchRoute.HANDLE)
        check(gate.down(2, right, false, true, "a", seek) == WatchRoute.HANDLE)
        check(gate.release(1))
        check(gate.down(2, right, true, true, "a", seek) == WatchRoute.HANDLE)
        check(gate.down(2, right, true, true, "b", seek) == WatchRoute.CONSUME)
        check(gate.down(2, right, false, true, "b", seek) == WatchRoute.HANDLE) // lost up
        check(gate.down(2, right, true, true, "b", WatchRegion.TRANSPORT) == WatchRoute.CONSUME)
        check(gate.down(2, right, false, true, "b", seek) == WatchRoute.HANDLE)
        gate.suspendGestures()
        check(gate.down(2, right, true, true, "b", seek) == WatchRoute.CONSUME)
        check(gate.release(2))
    }

    fun seekRoundTripDuringHold() {
        val gate = WatchPressGate()
        val cursor = WatchCursor()
        cursor.show(false)
        cursor.handle(WatchKey.UP, 0, false)
        check(cursor.region == WatchRegion.SEEK)
        fun down(id: Long, key: WatchKey, repeat: Boolean = false) =
            gate.down(id, key, repeat, true, "a", cursor.region)

        check(down(1, WatchKey.RIGHT) == WatchRoute.HANDLE)
        check(cursor.handle(WatchKey.RIGHT, 0, false) == WatchButton.FORWARD)
        check(down(2, WatchKey.BACK) == WatchRoute.HANDLE)
        check(cursor.back() && gate.release(2))
        check(cursor.region == WatchRegion.TRANSPORT)
        check(down(3, WatchKey.UP) == WatchRoute.HANDLE)
        cursor.handle(WatchKey.UP, 0, false)
        check(gate.release(3) && cursor.region == WatchRegion.SEEK)
        // No RIGHT repeat was delivered on the transport bar. Returning must not
        // revive the old seek, nor should its release reach the underlying player.
        check(down(1, WatchKey.RIGHT, true) == WatchRoute.CONSUME)
        check(gate.release(1) && !gate.release(1))
        check(down(1, WatchKey.RIGHT) == WatchRoute.HANDLE)
        check(down(1, WatchKey.RIGHT, true) == WatchRoute.HANDLE)
        check(gate.release(1))
    }

    fun overlappingOwnership() {
        val gate = WatchPressGate()
        val seek = WatchRegion.SEEK
        fun hold() = gate.down(1, WatchKey.LEFT, false, true, "a", seek)
        fun repeatLeft() = gate.down(1, WatchKey.LEFT, true, true, "a", seek)
        // Same-surface independent remotes must not cancel one another.
        check(hold() == WatchRoute.HANDLE)
        check(gate.down(2, WatchKey.LEFT, false, true, "a", seek) == WatchRoute.HANDLE)
        check(repeatLeft() == WatchRoute.HANDLE && gate.release(2))
        // Native dialog, remap and touch exploration all report ineligible to this gate.
        check(gate.down(3, WatchKey.DOWN, false, false, null, null) == WatchRoute.NATIVE)
        check(gate.down(3, WatchKey.DOWN, true, true, "a", seek) == WatchRoute.NATIVE)
        check(!gate.release(3))
        check(repeatLeft() == WatchRoute.CONSUME && gate.release(1))
        // Pausing, replacing a fragment view, or dismissing a popover explicitly
        // suspends gestures even when the next visible frame has identical metadata.
        check(hold() == WatchRoute.HANDLE)
        gate.suspendGestures()
        check(repeatLeft() == WatchRoute.CONSUME && gate.release(1))
        check(hold() == WatchRoute.HANDLE)
        check(gate.down(2, WatchKey.DOWN, false, true, "a", seek, menu = true) == WatchRoute.HANDLE)
        check(gate.release(2))
        check(repeatLeft() == WatchRoute.CONSUME && gate.release(1))
    }

    fun navigation() {
        val cursor = WatchCursor()
        fun press(key: WatchKey) = cursor.handle(key, 3, true)
        cursor.show(false)
        check(press(WatchKey.CONFIRM) == WatchButton.PLAY)
        repeat(3) { press(WatchKey.RIGHT) }
        check(press(WatchKey.CONFIRM) == WatchButton.CC)
        press(WatchKey.UP)
        check(press(WatchKey.RIGHT) == WatchButton.FORWARD)
        check(press(WatchKey.LEFT) == WatchButton.REWIND)
        check(cursor.back() && cursor.index == 3)
        check(press(WatchKey.DOWN) == WatchButton.SHELF)
        cursor.shelf()
        press(WatchKey.RIGHT)
        press(WatchKey.UP)
        check(press(WatchKey.CONFIRM) == WatchButton.MODE)
        press(WatchKey.RIGHT)
        check(press(WatchKey.CONFIRM) == WatchButton.CHANNEL)
        press(WatchKey.DOWN)
        check(cursor.tileIndex() == 1)
        check(cursor.back() && cursor.index == 3 && !cursor.back())
        cursor.shelf()
        check(cursor.tileIndex() == 1)
        cursor.shelf(reset = true)
        check(cursor.tileIndex() == 0)
    }

    fun refreshedShelves() {
        val cursor = WatchCursor()
        val items = listOf("a", "b", "c")
        val changed = listOf("d", "c", "b", "a")
        cursor.show(false)
        cursor.shelf()
        cursor.handle(WatchKey.RIGHT, 3, true)
        cursor.reconcile(items, changed, true, true)
        check(cursor.tileIndex() == 2)
        cursor.handle(WatchKey.UP, 4, true)
        cursor.handle(WatchKey.RIGHT, 4, true)
        cursor.reconcile(changed, items, true, false)
        check(cursor.handle(WatchKey.CONFIRM, 3, false) == WatchButton.RELATED)
        cursor.reconcile(items, items, false, true)
        check(cursor.handle(WatchKey.CONFIRM, 3, true) == WatchButton.RELATED)
        cursor.handle(WatchKey.DOWN, 3, true)
        check(cursor.tileIndex() == 1)
        cursor.reconcile(items, listOf("c"), true, false)
        check(cursor.tileIndex() == 0)
        cursor.handle(WatchKey.UP, 1, false)
        cursor.reconcile(listOf("c"), emptyList(), false, false)
        check(cursor.region == WatchRegion.TRANSPORT && cursor.tileIndex() == null)
    }

    fun shorts() {
        val cursor = WatchCursor()
        cursor.show(true)
        check(cursor.handle(WatchKey.CONFIRM, 9, false) == WatchButton.PLAY)
        check(cursor.handle(WatchKey.UP, 9, false) == WatchButton.PREVIOUS)
        check(cursor.handle(WatchKey.DOWN, 9, false) == WatchButton.NEXT)
        repeat(20) { cursor.handle(WatchKey.RIGHT, 9, false) }
        check(cursor.tileIndex() == 1 && !cursor.back())
        cursor.reconcile(listOf("a", "b"), listOf("b", "a"), false, false)
        check(cursor.tileIndex() == 0)
        cursor.reconcile(listOf("b", "a"), emptyList(), false, false)
        check(cursor.tileIndex() == null && cursor.index in shortActions.indices)
        cursor.show(false)
        check(cursor.region == WatchRegion.TRANSPORT && cursor.index == 0)
    }

    fun nativeMenuOwnership() {
        val options = WatchOptions()
        val speed = WatchButton.SPEED
        val rows = listOf("1×", "1.25×", "More")
        fun offer(video: String = "a", button: WatchButton = speed) =
            options.offer(video, button, "Speed", rows, 1) { error("Opening must not apply") }
        check(!offer()) // native call without Compose request
        options.request("a", speed) {
            check(!offer("b"))
            check(!offer(button = WatchButton.CC))
            check(!options.offer("a", speed, "Speed", emptyList(), 0) {})
            check(!options.offer("a", speed, "Speed", listOf(""), 0) {})
        }
        check(!offer() && options.state == null) // late result stays native
        options.request("a", speed) {
            check(offer())
            check(!offer()) // second popup cannot overwrite the first
        }
        val gate = WatchPressGate()
        val bar = WatchRegion.TRANSPORT
        check(gate.down(1, WatchKey.DOWN, false, true, "a", bar, true) == WatchRoute.HANDLE)
        check(gate.down(1, WatchKey.DOWN, true, true, "a", bar, true) == WatchRoute.HANDLE)
        check(gate.down(1, WatchKey.DOWN, true, true, "a", bar, false) == WatchRoute.CONSUME)
        check(gate.release(1))
        check(gate.down(2, WatchKey.BACK, false, true, "a", bar, true) == WatchRoute.HANDLE)
        options.close()
        check(gate.down(2, WatchKey.BACK, true, true, "a", bar, false) == WatchRoute.CONSUME)
        check(gate.release(2))
    }

    fun menuFocusAndCommit() {
        val options = WatchOptions()
        val cursor = WatchCursor()
        for (button in listOf(WatchButton.CC, WatchButton.SPEED)) {
            val calls = mutableListOf<Int>()
            val labels = if (button == WatchButton.CC) listOf("Off", "Hindi", "Style")
                else listOf("1×", "1.34×", "More")
            fun open() {
                cursor.focusTransport(button)
                options.request("a", button) {
                    check(options.offer("a", button, "Title", labels, 1) {
                        check(options.state == null) // controller may open a dialog now
                        calls.add(it)
                    })
                }
            }
            open()
            val first = checkNotNull(options.state)
            check(first.focus == 1 && first.checked == 1)
            repeat(4) { options.move(WatchKey.UP) }
            check(options.state?.focus == 0 && options.state?.checked == 1)
            options.close() // Back
            check(calls.isEmpty() && cursor.handle(WatchKey.CONFIRM, 0, false) == button)
            open()
            check(options.select("a", first, 1) == WatchPick.STALE)
            repeat(4) { options.move(WatchKey.DOWN) }
            val current = checkNotNull(options.state)
            check(current.focus == 2 && current.checked == 1)
            check(options.select("a", current, 42) == WatchPick.STALE)
            check(options.select("a", current, current.focus) == WatchPick.APPLIED)
            check(options.select("a", current, current.focus) == WatchPick.STALE)
            check(calls == listOf(2) && cursor.handle(WatchKey.CONFIRM, 0, false) == button)
        }
    }

    fun menuFailureAndVideoChange() {
        val options = WatchOptions()
        var calls = 0
        fun open(): WatchOptionState {
            options.request("a", WatchButton.CC) {
                check(options.offer("a", WatchButton.CC, "Captions", listOf("Off", "Style"), -1) {
                    calls++
                    error("Track expired")
                })
            }
            return checkNotNull(options.state)
        }
        val stale = open()
        check(stale.checked == -1 && stale.focus == 0)
        check(options.select("b", stale, 0) == WatchPick.STALE && calls == 0 && options.state == null)
        val failed = open()
        check(options.select("a", failed, 0) == WatchPick.FAILED)
        check(options.select("a", failed, 0) == WatchPick.STALE && calls == 1 && options.state == null)
    }
}
