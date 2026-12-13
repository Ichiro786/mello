package app.tubio.expressive

/**
 * One-shot menu events. A retained lambda cannot confirm twice after the sheet
 * changes, and a choice index is never treated as a player/prefs value.
 */
internal class MelloChoice(
    val label: String,
    val note: String = "",
    val checked: Boolean? = null,
    val toggle: Boolean = false,
    val activate: () -> Unit,
)

internal class MelloChoices(
    val title: String,
    val hint: String,
    val rows: List<MelloChoice>,
    preferred: Int = 0,
) {
    val initial = preferred.takeIf { it in rows.indices } ?: 0
    private var consumed = false

    fun confirm(index: Int, allowed: Boolean): Boolean {
        if (!allowed || consumed) return false
        val row = rows.getOrNull(index) ?: return false
        consumed = true
        // Selecting the current radio value is a dismissal, not a write.
        if (row.checked != true || row.toggle) row.activate()
        return true
    }

    fun cancel() { consumed = true }
}
