package app.tubio.expressive

/**
 * Match VideoActionPresenter before inspecting the upload transport. A normal
 * video often has a playlist AND a channel; opening its creator instead of
 * playing the original object would lose position, queue and playlist params.
 */
internal enum class DetailTarget { Channel, Uploads, Delegate }
internal enum class DetailLoad { Loaded, Item, Reload, Metadata }

internal fun detailTarget(
    playable: Boolean, playlistBadge: Boolean, channel: Boolean, insideUploads: Boolean,
    playlist: Boolean, nested: Boolean, music: Boolean, standaloneReload: Boolean,
): DetailTarget = when {
    playable && !playlistBadge -> DetailTarget.Delegate
    channel || (insideUploads && nested) -> DetailTarget.Channel
    playlist || nested || standaloneReload ->
        if (music) DetailTarget.Delegate else DetailTarget.Uploads
    else -> DetailTarget.Delegate
}

internal fun detailLoad(
    loadedLikedMusic: Boolean, nested: Boolean, channelItem: Boolean, reload: Boolean,
): DetailLoad = when {
    loadedLikedMusic -> DetailLoad.Loaded
    nested || channelItem -> DetailLoad.Item
    reload -> DetailLoad.Reload
    else -> DetailLoad.Metadata
}

/**
 * Reference ownership, never equality by title/video id. The same playlist may
 * be reopened after Back; callbacks of the old visit no longer own any slot.
 */
internal class DetailTrail<T : Any>(
    private val ownerValid: () -> Boolean,
    private val dispose: (T) -> Unit,
) {
    private val chain = ArrayList<T>()
    private var closed = false
    val current: T? get() = chain.lastOrNull()

    fun active(node: T?): Boolean = !closed && node === current && ownerValid()
    fun contains(node: T): Boolean = !closed && chain.any { it === node } && ownerValid()

    fun push(parent: T?, next: T): Boolean {
        if (!active(parent) || chain.size >= 8 || chain.any { it === next }) return false
        chain.add(next)
        return true
    }

    fun pop(node: T): Boolean {
        if (!active(node)) return false
        // Remove before cancellation: disposal can itself synchronously notify.
        dispose(chain.removeAt(chain.lastIndex))
        return true
    }

    fun close() {
        closed = true
        while (chain.isNotEmpty()) dispose(chain.removeAt(chain.lastIndex))
    }
}

/** A failed cursor remains retryable. Never consume it at request start. */
internal class DetailPages {
    private val seen = HashSet<String>()
    var next: String? = null
        private set
    var loading = false
        private set
    var failed = false
        private set

    fun advance(token: String?) {
        next?.let { seen.add(it) }
        next = token?.takeIf { it.isNotBlank() && it !in seen }
        loading = false
        failed = false
    }

    fun start(): Boolean {
        if (next == null || loading) return false
        loading = true
        failed = false
        return true
    }

    fun fail() {
        loading = false
        failed = true
    }
}

internal enum class DetailDirection { Left, Right, Up, Down }

/** -1 denotes the fixed action strip. A grid is one logical shelf. */
internal data class DetailCursor(val shelf: Int = -1, val cell: Int = 0) {
    fun clamp(actions: Int, counts: List<Int>): DetailCursor {
        val size = counts.getOrNull(shelf) ?: 0
        if (size <= 0) return DetailCursor(-1, cell.coerceIn(0, (actions - 1).coerceAtLeast(0)))
        return DetailCursor(shelf, cell.coerceIn(0, size - 1))
    }

    fun move(
        direction: DetailDirection, actions: Int, counts: List<Int>, columns: Int,
        lastCard: DetailCursor = DetailCursor(0),
    ): DetailCursor {
        val from = clamp(actions, counts)
        if (from != this) return from.move(direction, actions, counts, columns, lastCard)
        if (shelf < 0) {
            return when (direction) {
                DetailDirection.Down -> {
                    val target = lastCard.clamp(actions, counts)
                    if (target.shelf >= 0) target
                    else counts.indexOfFirst { it > 0 }.takeIf { it >= 0 }?.let { DetailCursor(it) } ?: this
                }
                DetailDirection.Left -> copy(cell = (cell - 1).coerceAtLeast(0))
                DetailDirection.Right -> copy(cell = cell + 1).clamp(actions, counts)
                DetailDirection.Up -> this
            }
        }
        val grid = columns > 0 && counts.size == 1
        val last = counts[shelf] - 1
        return when (direction) {
            DetailDirection.Left -> if (cell == 0 || (grid && cell % columns == 0)) this else copy(cell = cell - 1)
            DetailDirection.Right -> if (cell == last || (grid && cell % columns == columns - 1)) this else copy(cell = cell + 1)
            DetailDirection.Up -> when {
                grid && cell >= columns -> copy(cell = cell - columns)
                else -> (shelf - 1 downTo 0).firstOrNull { counts[it] > 0 }
                    ?.let { DetailCursor(it, cell.coerceAtMost(counts[it] - 1)) } ?: DetailCursor()
            }
            DetailDirection.Down -> when {
                grid && cell / columns < last / columns -> copy(cell = (cell + columns).coerceAtMost(last))
                else -> (shelf + 1..counts.lastIndex).firstOrNull { counts[it] > 0 }
                    ?.let { DetailCursor(it, cell.coerceAtMost(counts[it] - 1)) } ?: this
            }
        }
    }
}
