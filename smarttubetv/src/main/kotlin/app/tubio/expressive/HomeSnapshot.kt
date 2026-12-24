package app.tubio.expressive

import kotlin.math.ceil

internal const val HOME_RESUME = "resume"
internal const val HOME_LIVE = "live"

/** Render-only Kotlin data. No mutable playback object, service, token or Activity crosses this boundary. */
internal data class HomeTile(
    val key: String,
    val title: String,
    val thumbnail: String?,
    val detail: String,
    val badge: String?,
    val durationMs: Long,
    val percentWatched: Float,
    val live: Boolean,
    val upcoming: Boolean,
    val videoId: String? = null,
) {
    val progress: Float get() = if (percentWatched.isFinite()) percentWatched.coerceIn(0f, 100f) / 100f else 0f

    fun duration(): String {
        if (live) return "Live"
        if (!badge.isNullOrBlank()) return badge
        val seconds = durationMs / 1000
        if (seconds <= 0) return ""
        fun two(value: Long) = if (value < 10) "0$value" else value.toString()
        return if (seconds < 3600) "${seconds / 60}:${two(seconds % 60)}"
        else "${seconds / 3600}:${two((seconds / 60) % 60)}:${two(seconds % 60)}"
    }

    fun subtitle(compact: Boolean): String {
        if (!compact) return detail.replace('•', '·')
        val minutes = ceil(durationMs * (1.0 - percentWatched / 100.0) / 60000.0).toInt()
        val remaining = when {
            minutes <= 0 -> null
            minutes < 60 -> "$minutes min left"
            minutes % 60 == 0 -> "${minutes / 60} h left"
            else -> "${minutes / 60} h ${minutes % 60} min left"
        }
        return listOfNotNull(remaining, detail.takeIf { it.isNotBlank() }).joinToString(" · ")
    }
}

/**
 * Identity is intentional. A new page, refreshed progress or account change
 * invalidates old click targets even when the same video IDs are present.
 */
internal class HomeShelf(
    val key: String,
    val title: String,
    val cards: List<HomeTile>,
    val canPage: Boolean,
) {
    val compact get() = key == HOME_RESUME

    fun position(videoKey: String, hint: Int): Int {
        if (cards.getOrNull(hint)?.key == videoKey) return hint
        return cards.indexOfFirst { it.key == videoKey }.coerceAtLeast(0)
    }

    fun withProgress(videoKey: String, percent: Float): HomeShelf {
        if (!percent.isFinite()) return this
        val index = cards.indexOfFirst { it.key == videoKey }
        if (index < 0 || cards[index].percentWatched == percent) return this
        val updated = buildList(cards.size) {
            addAll(cards)
            set(index, cards[index].copy(percentWatched = percent))
        }
        return HomeShelf(key, title, updated, canPage)
    }

    fun accepts(request: HomeShelf, index: Int, currentKey: String): Boolean =
        this === request && cards.getOrNull(index)?.key == currentKey
}

/** Guest progress is local only. Never request remote history for a hidden shelf. */
internal enum class HomeHistory { Hidden, Local, LocalAndRemote }

internal fun homeHistory(
    allTopics: Boolean,
    enabled: Boolean,
    childMode: Boolean,
    unlocked: Boolean,
    signedIn: Boolean,
): HomeHistory = when {
    !allTopics || !enabled || childMode || !unlocked -> HomeHistory.Hidden
    signedIn -> HomeHistory.LocalAndRemote
    else -> HomeHistory.Local
}

internal fun eligibleForResume(
    incognito: Boolean, shorts: Boolean, upcoming: Boolean, live: Boolean, percent: Float,
): Boolean = !incognito && !shorts && !upcoming && !live && percent > 0f && percent < 95f
