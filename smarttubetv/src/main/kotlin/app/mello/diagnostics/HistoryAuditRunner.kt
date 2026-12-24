package app.mello.diagnostics

import android.content.Context
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import app.tubio.expressive.historyPage
import app.tubio.expressive.Continuation
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.service.VideoStateService
import com.liskovsoft.youtubeapi.common.models.impl.mediagroup.HistoryAudit
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager
import org.json.JSONArray
import org.json.JSONObject

/** Project one page at a time through the same mapper as Library. Never store IDs or tokens. */
object HistoryAuditRunner {
    @Synchronized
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
        val owner = com.liskovsoft.youtubeapi.service.internal.MelloProfiles.current()
        var unavailable = 0
        var shownByCurrentLibrary = 0
        var appDropped = 0
        try {
            val service = YouTubeServiceManager.instance().contentService
            var page: MediaGroup? = service.history
            var pageIndex = 0
            val continuation = Continuation()
            while (page != null) {
                if (Thread.currentThread().isInterrupted) { stop = "cancelled"; break }
                pageIndex++
                progress("History page $pageIndex")
                if (!com.liskovsoft.youtubeapi.service.internal.MelloProfiles.isCurrent(owner)) {
                    stop = "profileChanged"
                    break
                }
                val added = historyPage(page)
                unavailable += added.count { it.isUnplayable }
                appDropped += (page.mediaItems?.size ?: 0) - added.size
                shownByCurrentLibrary += added.size
                when (continuation.received(page.nextPageKey)) {
                    Continuation.Result.END -> break
                    Continuation.Result.REPEATED -> { stop = "repeatedContinuation"; break }
                    Continuation.Result.MORE -> Unit
                }
                if (Thread.currentThread().isInterrupted) { stop = "cancelled"; break }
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
            result.put("unavailable", unavailable)
            result.put("pages", pages)
        }
        result.put("localHistory", JSONObject().apply {
            put("entries", runCatching { VideoStateService.instance(context).states.size }.getOrDefault(-1))
            put("cap", VideoStateService.RESUME_CACHE_SIZE)
        })
        return result
    }
}
