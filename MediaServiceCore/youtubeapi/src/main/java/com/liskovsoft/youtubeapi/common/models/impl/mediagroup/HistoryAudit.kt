package com.liskovsoft.youtubeapi.common.models.impl.mediagroup

/**
 * Mello Phase 0 History audit. While a [Recorder] is set, each History page reports how many items
 * the server sent and why any were dropped. Counts only: no IDs, titles or channels leave here.
 */
object HistoryAudit {
    const val RAW = "raw"
    const val NULL_ITEM = "null"
    const val EMPTY_ITEM = "empty"
    const val SHORTS_SERVER_FLAG = "shortsHiddenServerFlag"
    const val SHORTS_HEURISTIC = "shortsHiddenHeuristic"
    const val LIVE_HIDDEN = "liveHidden"
    const val UPCOMING_HIDDEN = "upcomingHidden"
    const val WATCHED_HIDDEN = "watchedHidden"
    const val MIX_HIDDEN = "mixHidden"
    const val KEPT = "kept"
    const val KEPT_SHORTS = "keptShorts"
    const val KEPT_BLANK_TITLE = "keptBlankTitle"

    fun interface Recorder {
        fun onPage(counts: Map<String, Int>, hasNextPage: Boolean, shortsHidden: Boolean)
    }

    @JvmStatic
    @Volatile
    var recorder: Recorder? = null
}
