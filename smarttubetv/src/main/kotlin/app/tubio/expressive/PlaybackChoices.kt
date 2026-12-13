package app.tubio.expressive

/**
 * One immutable view of a player radio preference. Focusing a choice or cancelling
 * does not write; only an explicit activation can run the underlying callback.
 * UI indices are never passed to PlayerData as preference values.
 */
internal class PlaybackChoices(
    val title: String,
    val labels: List<String>,
    val selectedIndex: Int,
    private val onSelect: (Int) -> Unit,
) {
    val summary: String get() = labels.getOrNull(selectedIndex) ?: "Not set"
    val initialFocus: Int get() = if (selectedIndex in labels.indices) selectedIndex else 0

    fun select(index: Int, allowed: Boolean): Boolean {
        if (!allowed || index !in labels.indices || index == selectedIndex) return false
        onSelect(index)
        return true
    }
}
