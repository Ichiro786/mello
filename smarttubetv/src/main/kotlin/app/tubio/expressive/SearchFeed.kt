package app.tubio.expressive

import androidx.compose.runtime.*
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import com.liskovsoft.mediaserviceinterfaces.data.SearchOptions
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup
import com.liskovsoft.smartyoutubetv2.common.prefs.SearchData
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

// These synchronous service calls can outlive their coroutine. Keep abandoned
// previews bounded and leave a separate slot for fast, small tag responses.
private val searchRequests = Dispatchers.IO.limitedParallelism(2)
private val suggestionRequests = Dispatchers.IO.limitedParallelism(1)

internal enum class SearchFilter(val label: String, val mask: Int) {
    ALL("All", 0),
    VIDEOS("Videos", SearchOptions.TYPE_VIDEO),
    LIVE("Live", SearchOptions.FEATURE_LIVE),
    CHANNELS("Channels", SearchOptions.TYPE_CHANNEL),
    PLAYLISTS("Playlists", SearchOptions.TYPE_PLAYLIST),
    WEEK("This week", SearchOptions.UPLOAD_DATE_THIS_WEEK)
}

@Composable
internal fun searchSuggestions(query: String, prefs: SearchData): List<String> {
    val hidden = prefs.isSearchHistoryDisabled
    if (query.isBlank() && (hidden || prefs.isPopularSearchesDisabled || !prefs.isTrendingSearchesEnabled)) {
        return emptyList()
    }
    // Start with no old suggestions, even in the first frame after a privacy change.
    val suggestions by key(query, hidden) {
        produceState(emptyList<String>()) {
            delay(200)
            value = try {
                withContext(suggestionRequests) {
                    YouTubeServiceManager.instance().contentService.getSearchTags(query).orEmpty().asSequence()
                        .filterNotNull().filter { it.isNotBlank() && (!hidden || it.startsWith(query, true)) }
                        .distinct().take(5).toList()
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                // Suggestions are optional. Results can still load independently.
                emptyList()
            }
        }
    }
    return suggestions
}

/** Tubio boundary. VideoGroup applies the active profile's block list and watch progress.
 * Video keeps a weak group reference, so keep accepted groups alive with this session. */
internal fun searchPager(
    scope: CoroutineScope,
    query: String,
    filter: SearchFilter,
    privateSearch: Boolean,
): SearchPager<Video, MediaGroup> {
    val service = YouTubeServiceManager.instance().contentService
    val groups = mutableListOf<VideoGroup>()
    return SearchPager<Video, MediaGroup>(scope, query.isNotBlank(), { it.nextPageKey }) { cursor, existing ->
        if (cursor == null) {
            val result = withContext(searchRequests) {
                try {
                    checkNotNull(service.getSearch(query, filter.mask)).filterNotNull()
                } finally {
                    // Tubio saves locally before network I/O, even on failure.
                    if (privateSearch) service.removeSearchTag(query)
                }
            }
            result.forEach { groups.add(VideoGroup.from(it)) }
            val videos = groups.asSequence().flatMap { it.videos.asSequence() }
                .filterNot { it.isContinuation }.distinct().toList()
            SearchPage(videos, result.firstOrNull { !it.nextPageKey.isNullOrBlank() })
        } else {
            val next = withContext(searchRequests) { checkNotNull(service.continueGroup(cursor)) }
            val batch = VideoGroup.from(next)
            val seen = existing.toHashSet()
            val added = batch.videos.filter { !it.isContinuation && seen.add(it) }
            if (added.isNotEmpty()) groups.add(batch)
            SearchPage(added, next)
        }
    }
}
