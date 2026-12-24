package app.tubio.expressive

import java.lang.ref.WeakReference

internal enum class WatchRegion { TRANSPORT, SEEK, RECOMMENDATIONS, FILTERS, SHORT }
internal enum class WatchButton {
    PLAY, REWIND, FORWARD, CC, QUALITY, SPEED, LIKE, MORE,
    DISLIKE, COMMENTS, SHARE, SUBSCRIBE, PREVIOUS, NEXT, MODE, CHANNEL, RELATED, SHELF,
    AUDIO, CHAPTERS, ADVANCED, HIDE, SETTINGS, ZOOM, SLEEP, BUFFER
}

internal val watchTransport = listOf(
    WatchButton.PLAY, WatchButton.REWIND, WatchButton.FORWARD, WatchButton.CC,
    WatchButton.QUALITY, WatchButton.SPEED, WatchButton.LIKE, WatchButton.COMMENTS,
    WatchButton.SETTINGS, WatchButton.MORE
)
internal val shortActions = listOf(
    WatchButton.SUBSCRIBE, WatchButton.PLAY, WatchButton.LIKE, WatchButton.DISLIKE,
    WatchButton.COMMENTS, WatchButton.SHARE, WatchButton.MORE
)

internal enum class WatchKey { LEFT, RIGHT, UP, DOWN, CONFIRM, BACK }
internal enum class WatchRoute { NATIVE, WAKE, HANDLE, CONSUME }

/**
 * Keep one owner from key-down through key-up. A held key may outlive its view, the movie,
 * or a native dialog; a repeat must never become the first action on the following screen.
 * Physical IDs keep independent remotes and Enter/Center from releasing one another.
 */
internal class WatchPressGate {
    private class Press(val videoId: String?, val region: WatchRegion?, val menu: Boolean, var allowRepeat: Boolean)
    private val owned = mutableMapOf<Long, Press>()

    fun release(id: Long): Boolean = owned.remove(id) != null

    fun suspendGestures() {
        // Keep ownership for a late release; a new initial down always replaces an orphan.
        owned.values.forEach { it.allowRepeat = false }
    }

    fun down(
        id: Long, key: WatchKey, repeat: Boolean, eligible: Boolean,
        videoId: String?, region: WatchRegion?, menu: Boolean = false
    ): WatchRoute {
        if (!repeat) owned.remove(id)
        // A second key can leave and return to Seek between two repeats of a held arrow.
        // Observe every down, including a native key, not just the repeating key's events.
        // Keep each original owner until release; never re-arm an interrupted gesture.
        if (owned.isNotEmpty()) {
            for (press in owned.values) {
                if (!eligible || press.videoId != videoId || press.region != region || press.menu != menu) {
                    press.allowRepeat = false
                }
            }
        }
        if (repeat) {
            val press = owned[id] ?: return WatchRoute.NATIVE
            return if (press.allowRepeat) WatchRoute.HANDLE else WatchRoute.CONSUME
        }
        // Back leaves bare Shorts through the native host, but it MUST close a Compose sheet first.
        if (!eligible || (key == WatchKey.BACK && (region == null || (region == WatchRegion.SHORT && !menu)))) {
            return WatchRoute.NATIVE
        }
        val repeatable = if (menu) key == WatchKey.UP || key == WatchKey.DOWN
            else region != null && (key == WatchKey.LEFT || key == WatchKey.RIGHT)
        owned[id] = Press(videoId, region, menu, repeatable)
        return if (region == null) WatchRoute.WAKE else WatchRoute.HANDLE
    }
}

/** Pure navigation: no Android focus, stream, or presenter calls during key translation. */
internal class WatchCursor {
    fun seek() { region = WatchRegion.SEEK; index = 0 }

    var region = WatchRegion.TRANSPORT
        private set
    var index = 0
        private set
    private var transportIndex = 0
    private var recommendationIndex = 0

    fun show(short: Boolean) {
        transportIndex = 0
        recommendationIndex = 0
        region = if (short) WatchRegion.SHORT else WatchRegion.TRANSPORT
        // The first OK should pause, never publish an accidental like.
        index = if (short) shortActions.indexOf(WatchButton.PLAY) else 0
    }

    private fun transport() {
        region = WatchRegion.TRANSPORT
        index = transportIndex
    }

    fun focusTransport(button: WatchButton) {
        val target = watchTransport.indexOf(button)
        if (target < 0) return
        transportIndex = target
        transport()
    }

    fun focusShort(button: WatchButton) {
        if (region != WatchRegion.SHORT) return
        val target = shortActions.indexOf(button)
        if (target >= 0) index = target
    }

    fun shelf(reset: Boolean = false) {
        if (reset) recommendationIndex = 0
        region = WatchRegion.RECOMMENDATIONS
        index = recommendationIndex
    }

    fun back(): Boolean {
        if (region == WatchRegion.TRANSPORT || region == WatchRegion.SHORT) return false
        transport()
        return true
    }

    /** Keep the *video*, not the position, focused when the recommendation adapter changes. */
    fun reconcile(oldIds: List<String>, newIds: List<String>, hadChannel: Boolean, canFilter: Boolean) {
        if (region == WatchRegion.SHORT) {
            if (index >= shortActions.size) {
                val id = oldIds.getOrNull(index - shortActions.size)
                val moved = newIds.indexOf(id)
                index = if (moved in 0..1) shortActions.size + moved
                    else if (newIds.isEmpty()) shortActions.indexOf(WatchButton.PLAY)
                    else shortActions.lastIndex + newIds.size.coerceAtMost(2)
            }
            return
        }
        val previous = oldIds.getOrNull(recommendationIndex)
        val moved = newIds.indexOf(previous)
        recommendationIndex = if (moved >= 0) moved else recommendationIndex.coerceAtMost(newIds.lastIndex.coerceAtLeast(0))
        if (region == WatchRegion.RECOMMENDATIONS || region == WatchRegion.FILTERS) {
            if (newIds.isEmpty()) transport()
            else if (region == WatchRegion.RECOMMENDATIONS) index = recommendationIndex
            else if (index != 0 && hadChannel != canFilter) index = if (canFilter) 2 else 1
        }
    }

    /** Null means the cursor moved or hit an edge; tile activation is resolved by the owner. */
    fun handle(key: WatchKey, tileCount: Int, canFilter: Boolean): WatchButton? {
        val dx = when (key) { WatchKey.LEFT -> -1; WatchKey.RIGHT -> 1; else -> 0 }
        when (region) {
            WatchRegion.TRANSPORT -> when (key) {
                WatchKey.CONFIRM -> return watchTransport[index]
                WatchKey.DOWN -> return WatchButton.SHELF
                WatchKey.UP -> { region = WatchRegion.SEEK; index = 0 }
                else -> {
                    index = (index + dx).coerceIn(watchTransport.indices)
                    transportIndex = index
                }
            }
            WatchRegion.SEEK -> when (key) {
                WatchKey.LEFT -> return WatchButton.REWIND
                WatchKey.RIGHT -> return WatchButton.FORWARD
                WatchKey.UP -> return WatchButton.HIDE
                WatchKey.CONFIRM -> return WatchButton.PLAY
                WatchKey.DOWN -> transport()
                else -> Unit
            }
            WatchRegion.RECOMMENDATIONS -> when {
                key == WatchKey.UP -> { region = WatchRegion.FILTERS; index = 0 }
                tileCount <= 0 -> transport()
                else -> {
                    index = (index + dx).coerceIn(0, tileCount - 1)
                    recommendationIndex = index
                }
            }
            WatchRegion.FILTERS -> when (key) {
                WatchKey.CONFIRM -> return when {
                    index == 0 -> WatchButton.MODE
                    index == 1 && canFilter -> WatchButton.CHANNEL
                    else -> WatchButton.RELATED
                }
                WatchKey.UP -> transport()
                WatchKey.DOWN -> shelf()
                else -> index = (index + dx).coerceIn(0, if (canFilter) 2 else 1)
            }
            WatchRegion.SHORT -> when (key) {
                WatchKey.UP -> return WatchButton.PREVIOUS
                WatchKey.DOWN -> return WatchButton.NEXT
                WatchKey.CONFIRM -> return shortActions.getOrNull(index)
                else -> index = (index + dx).coerceIn(0, shortActions.lastIndex + tileCount.coerceIn(0, 2))
            }
        }
        return null
    }

    fun tileIndex(): Int? = when (region) {
        WatchRegion.SHORT -> (index - shortActions.size).takeIf { it >= 0 }
        WatchRegion.RECOMMENDATIONS -> index
        else -> null
    }
}

/** Bind a menu and its callbacks to an actual playback and account, not just display strings.
 * The app owns both references. Do not extend their lifetimes, including after a sign-out.
 */
internal class WatchScope(media: Any, account: Any?) {
    private val original = WeakReference(media)
    private val selected = account?.let { WeakReference(it) }
    @Volatile var revoked = false
        private set

    fun revoke() { revoked = true }
    fun owns(media: Any) = original.get() === media
    fun accepts(account: Any?): Boolean {
        if (selected == null) {
            if (account != null) revoke()
        } else if (account == null || selected.get() !== account) {
            revoke()
        }
        return !revoked
    }
}

internal data class WatchAction(val button: WatchButton, val title: String)

/** The film and the Short use the same secondary action panel. No fake or disabled entries. */
internal fun watchMoreActions(
    short: Boolean, hasDubs: Boolean, hasChapters: Boolean, live: Boolean,
    subscribed: Boolean, disliked: Boolean
): List<WatchAction> = buildList {
    add(WatchAction(WatchButton.MODE, "Playback mode"))
    if (hasChapters && !live) add(WatchAction(WatchButton.CHAPTERS, "Chapters"))
    if (short) {
        add(WatchAction(WatchButton.CC, "Captions"))
        add(WatchAction(WatchButton.QUALITY, "Quality"))
        add(WatchAction(WatchButton.SPEED, "Playback speed"))
    }
    if (hasDubs) add(WatchAction(WatchButton.AUDIO, "Audio language"))
    if (!short) {
        add(WatchAction(WatchButton.COMMENTS, if (live) "Live chat" else "Comments"))
        add(WatchAction(WatchButton.SHARE, "Share"))
        add(WatchAction(WatchButton.SUBSCRIBE, if (subscribed) "Unsubscribe" else "Subscribe"))
        add(WatchAction(WatchButton.DISLIKE, if (disliked) "Remove dislike" else "Dislike"))
    }
    add(WatchAction(WatchButton.SETTINGS, "Playback settings"))
}

/** The in-overlay settings sheet. Titles carry the current value so nothing has to be opened to read it. */
internal fun watchSettingsRows(
    hasDubs: Boolean, hasChapters: Boolean, live: Boolean,
    quality: String, speed: String, captions: Boolean, mode: String
): List<WatchAction> = buildList {
    add(WatchAction(WatchButton.QUALITY, "Quality · $quality"))
    if (hasDubs) add(WatchAction(WatchButton.AUDIO, "Audio language"))
    add(WatchAction(WatchButton.CC, "Subtitles · " + if (captions) "On" else "Off"))
    add(WatchAction(WatchButton.SPEED, "Playback speed · $speed"))
    add(WatchAction(WatchButton.MODE, "Playback mode · $mode"))
    if (hasChapters && !live) add(WatchAction(WatchButton.CHAPTERS, "Chapters"))
    add(WatchAction(WatchButton.ZOOM, "Zoom"))
    add(WatchAction(WatchButton.SLEEP, "Sleep timer"))
    add(WatchAction(WatchButton.BUFFER, "Video buffer"))
    add(WatchAction(WatchButton.ADVANCED, "All advanced settings"))
}

/** Match the controller's policy: multiple bitrates of one language are not multiple dubs. */
internal fun watchHasDubs(languages: Sequence<String?>): Boolean {
    var first: String? = null
    for (raw in languages) {
        val language = raw?.trim() ?: continue
        if (language.isEmpty() || language.equals("und", ignoreCase = true)) continue
        if (first == null) first = language
        else if (!language.equals(first, ignoreCase = true)) return true
    }
    return false
}

/** Immutable display snapshot. Presenter callbacks never enter Compose state. */
internal class WatchOptionState(
    val title: String, val labels: List<String>, val checked: Int, val focus: Int, val kind: WatchButton
) {
    fun at(index: Int) = WatchOptionState(title, labels, checked, index, kind)
}

internal enum class WatchPick { APPLIED, STALE, FAILED }

/**
 * One owner from request to acceptance. Controller popovers must arrive synchronously.
 * Sheets (More, Playback settings) open further sheets or leaf pickers; Back returns one layer at a time
 * to the exact row that opened it. Each transition gets a fresh object so stale pointer events can never
 * replay a callback.
 */
internal class WatchOptions {
    private class Parent(val menu: WatchOptionState, val select: (Int) -> Unit)
    private val parents = ArrayList<Parent>()
    private var source: String? = null
    private var pending: WatchButton? = null
    private var apply: ((Int) -> Unit)? = null
    var state: WatchOptionState? = null
        private set
    /** The sheet one Back press would return to. */
    val parentKind: WatchButton? get() = parents.lastOrNull()?.menu?.kind
    /** Exception type of the last failed choice, for diagnostics. Never a message: it can carry URLs. */
    var lastFailure: String? = null
        private set

    fun request(video: String, button: WatchButton, dispatch: () -> Unit) {
        if (pending != null || state != null || video.isBlank()) return
        when (button) {
            WatchButton.CC, WatchButton.SPEED, WatchButton.AUDIO, WatchButton.QUALITY,
            WatchButton.MODE, WatchButton.MORE, WatchButton.CHAPTERS, WatchButton.SETTINGS,
            WatchButton.ZOOM, WatchButton.SLEEP, WatchButton.BUFFER -> Unit
            else -> return
        }
        source = video
        pending = button
        try {
            dispatch()
        } finally {
            pending = null
            if (state == null) source = null
        }
    }

    fun accepts(video: String?, button: WatchButton) =
        source != null && source == video && pending == button && state == null

    fun offer(
        video: String?, button: WatchButton, title: String, labels: List<String>,
        checked: Int, onSelect: (Int) -> Unit
    ): Boolean {
        if (!accepts(video, button) || title.isBlank() || labels.isEmpty() || labels.any { it.isBlank() }) return false
        val selected = checked.takeIf { it in labels.indices } ?: -1
        state = WatchOptionState(title, labels.toList(), selected, selected.coerceAtLeast(0), button)
        apply = onSelect
        return true
    }

    fun more(video: String, actions: List<WatchAction>, activate: (WatchButton) -> Unit) =
        sheet(video, WatchButton.MORE, "More controls", actions, null, activate)

    fun sheet(
        video: String, kind: WatchButton, title: String, actions: List<WatchAction>,
        focus: WatchButton?, activate: (WatchButton) -> Unit
    ) {
        val snapshot = actions.toList()
        request(video, kind) {
            offer(video, kind, title, snapshot.map { it.title }, -1) {
                activate(snapshot[it].button)
            }
        }
        val at = snapshot.indexOfFirst { it.button == focus }
        if (at >= 0) state?.takeIf { it.kind == kind }?.let { state = it.at(at) }
    }

    fun move(key: WatchKey) {
        val old = state ?: return
        val delta = when (key) { WatchKey.UP -> -1; WatchKey.DOWN -> 1; else -> return }
        val next = (old.focus + delta).coerceIn(old.labels.indices)
        if (next != old.focus) state = old.at(next)
    }

    fun back() {
        val previous = parents.removeLastOrNull() ?: return close()
        state = previous.menu
        apply = previous.select
    }

    fun close() {
        state = null
        pending = null
        source = null
        apply = null
        parents.clear()
    }

    fun select(video: String?, expected: WatchOptionState, index: Int): WatchPick {
        if (expected !== state || index !in expected.labels.indices) return WatchPick.STALE
        if (video == null || source != video) {
            close()
            return WatchPick.STALE
        }
        val callback = apply ?: return WatchPick.STALE
        val below = parents.toList()
        close() // never invoke a callback with stale rows still armed
        return try {
            callback(index)
            val next = state
            val sheet = expected.kind == WatchButton.MORE || expected.kind == WatchButton.SETTINGS
            if (sheet && source == video && next != null && next.kind != expected.kind && next.kind != WatchButton.MORE) {
                parents.addAll(below)
                parents.add(Parent(expected.at(index), callback))
            }
            WatchPick.APPLIED
        } catch (e: RuntimeException) {
            // Never retry a partially applied preference or retain a half-open nested picker.
            lastFailure = e.javaClass.simpleName
            close()
            WatchPick.FAILED
        }
    }
}

/** Move only enough to reveal a clipped row or tile. Fully visible items cost no animation. */
internal fun watchReveal(offset: Int, size: Int, start: Int, end: Int): Int = when {
    end <= start || size <= 0 -> 0
    offset < start || size > end - start -> offset - start
    offset + size > end -> offset + size - end
    else -> 0
}

internal fun seekDigit(digit: Int, duration: Long): Long? =
    if (digit in 0..9 && duration > 0) duration / 10 * digit else null

internal fun seekStep(position: Long, duration: Long, forward: Boolean, repeats: Int): Long {
    val seconds = when {
        repeats >= 16 -> 60L
        repeats >= 6 -> 30L
        else -> 10L
    }
    return (position + (if (forward) seconds else -seconds) * 1000L).coerceIn(0, duration.coerceAtLeast(0))
}
