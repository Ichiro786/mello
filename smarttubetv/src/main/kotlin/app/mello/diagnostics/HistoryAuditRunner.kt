package app.mello.diagnostics

import android.content.Context
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.service.VideoStateService
import com.liskovsoft.smartyoutubetv2.common.utils.Utils
import com.liskovsoft.youtubeapi.common.models.impl.mediagroup.HistoryAudit
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager
import org.json.JSONArray
import org.json.JSONObject

/**
 * Phase 0 History completeness baseline. Pages the signed-in History to the end (or a cap) and
 * counts, per page, what the server sent and why items are hidden: in youtubeapi (Shorts setting,
 * server flag vs duration heuristic, live/upcoming/watched/mix filters) and in the current Compose
 * Library (continuations, blank titles, duplicates/blocked channels, the "3 empty pages" stop).
 * Counts only. Run it on a background thread.
 */
object HistoryAuditRunner {
    const val PAGE_CAP = 150

    fun run(context: Context, progress: (String) -> Unit): JSONObject {
        val pages = JSONArray()
        val totals = linkedMapOf<String, Int>()
        var shortsHidden: Boolean? = null
        HistoryAudit.recorder = HistoryAudit.Recorder { counts, hasNext, hidden ->
            synchronized(totals) {
                shortsHidden = hidden
                counts.forEach { (k, v) -> totals[k] = (totals[k] ?: 0) + v }
                pages.put(JSONObject().apply {
                    counts.forEach { (k, v) -> put(k, v) }
                    put("hasNextPage", hasNext)
                })
            }
        }
        val result = JSONObject()
        var stop = "exhausted"
        var uiStopPage = -1
        var shownByCurrentLibrary = 0
        var appDropped = 0
        try {
            val service = YouTubeServiceManager.instance().contentService
            var page: MediaGroup? = service.history
            var group: VideoGroup? = null
            var pageIndex = 0
            var emptyRun = 0
            val seenKeys = HashSet<String>()
            while (page != null) {
                pageIndex++
                progress("History page $pageIndex")
                val before = group?.size ?: 0
                group = if (group == null) VideoGroup.from(page) else VideoGroup.from(group, page)
                val all = group.videos ?: emptyList()
                val tail = all.subList(before, all.size)
                val added = tail.count { !it.isContinuation && !it.getTitle().isNullOrBlank() }
                appDropped += (page.mediaItems?.size ?: 0) - added
                if (uiStopPage < 0) {
                    shownByCurrentLibrary += added
                    // LibraryFeed: a page that adds nothing is followed by at most 2 more requests.
                    emptyRun = if (added == 0) emptyRun + 1 else 0
                    if (emptyRun > 2) uiStopPage = pageIndex
                }
                val key = page.nextPageKey
                if (key.isNullOrEmpty()) { stop = "exhausted"; break }
                if (!seenKeys.add(key)) { stop = "repeatedContinuation"; break }
                if (pageIndex >= PAGE_CAP) { stop = "pageCap"; break }
                page = service.continueGroup(page)
                if (page == null) { stop = "emptyContinuation"; break }
            }
            result.put("pagesFetched", pageIndex)
        } catch (e: Throwable) {
            stop = if (e.javaClass.simpleName.contains("Sign", true) || e.message?.contains("sign", true) == true) "notSignedIn" else "error:" + e.javaClass.simpleName
        } finally {
            HistoryAudit.recorder = null
        }
        synchronized(totals) {
            result.put("stopReason", stop)
            result.put("shortsHiddenSetting", shortsHidden)
            result.put("totals", JSONObject(totals as Map<*, *>))
            result.put("droppedByAppLayer", appDropped)
            result.put("currentLibraryWouldShow", shownByCurrentLibrary)
            result.put("currentLibraryStopsAtPage", uiStopPage)
            result.put("pages", pages)
        }
        result.put("localHistory", JSONObject().apply {
            put("entries", runCatching { VideoStateService.instance(context).states.size }.getOrDefault(-1))
            put("cap", if (Utils.isEnoughRam()) 300 else 50)
            put("enoughRamRule", "Java heap max > 350 MB")
        })
        return result
    }
}
