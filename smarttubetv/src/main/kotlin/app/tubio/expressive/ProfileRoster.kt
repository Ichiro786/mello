package app.tubio.expressive

/** UI positions are ephemeral: 0 guest, 1..N accounts, N+1 add. Never persist or look up by name. */
internal class ProfileRoster<T : Any>(accounts: List<T>, private val selected: (T) -> Boolean) {
    val items: List<T> = ArrayList(accounts)
    val selectedIndex = items.indexOfFirst(selected) + 1
    private var dispatched = false

    /** If a profile was removed/reordered, redraw rather than choosing the new occupant of its slot. */
    fun choose(
        index: Int,
        current: List<T>,
        guest: () -> Unit,
        account: (T) -> Unit,
        add: () -> Unit,
        stale: () -> Unit,
    ) {
        // Main thread only. A held OK or second accessibility tap cannot dispatch twice.
        if (dispatched || index !in 0..(items.size + 1)) return
        dispatched = true
        val live = ArrayList(current)
        when {
            items.size != live.size || items.indices.any { items[it] !== live[it] } -> stale()
            live.indices.any { selected(live[it]) != (it + 1 == selectedIndex) } -> stale()
            index == 0 -> guest()
            index > items.size -> add()
            else -> account(items[index - 1])
        }
    }
}
