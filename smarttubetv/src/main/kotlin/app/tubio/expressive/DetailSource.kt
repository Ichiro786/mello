package app.tubio.expressive

import com.liskovsoft.mediaserviceinterfaces.ServiceManager
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SimpleMediaItem
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager
import io.reactivex.Observable

/** The original instance is the only playback/menu object. Keep its weak group alive. */
internal class DetailOrigin(
    val video: Video,
    val target: DetailTarget,
    val channel: String? = video.channelId?.takeIf { it.isNotBlank() },
    val query: String? = null,
    val sorted: MediaGroup? = null,
) {
    val originalGroup: VideoGroup? = video.group
    val load = detailLoad(
        loadedLikedMusic = video.playlistId == Video.PLAYLIST_LIKED_MUSIC &&
            !originalGroup?.videos.isNullOrEmpty(),
        nested = video.hasNestedItems(), channelItem = video.isChannel,
        reload = !video.getReloadPageKey().isNullOrBlank(),
    )
    val grid get() = target == DetailTarget.Uploads || query != null || sorted != null
}

internal fun Video.detailTarget() = detailTarget(
    playable = hasVideo(), playlistBadge = isBadgePlaylistInChannel,
    channel = hasChannel(), insideUploads = belongsToChannelUploads(),
    playlist = hasPlaylist(), nested = hasNestedItems(), music = belongsToMusic(),
    // Never steal a chapter or saved query because a parent has a reload key.
    standaloneReload = !isChapter && searchQuery == null && !reloadPageKey.isNullOrBlank(),
)

internal class DetailBatch(val rows: List<MediaGroup>, val channel: String? = null)

/**
 * Obtain cold sources directly. ChannelUploadsPresenter.obtainUploadsObservable
 * calls disposeActions() on a shared singleton; calling that here can cancel a
 * completely unrelated player, menu or classic browse load.
 */
internal class DetailSource(
    private val provider: () -> ServiceManager = { YouTubeServiceManager.instance() },
) {
    private val service get() = provider()
    private val content get() = service.contentService

    fun load(origin: DetailOrigin): Observable<DetailBatch> {
        val video = origin.video
        val id = origin.channel
        fun single(group: MediaGroup) = DetailBatch(listOf(group), id)
        if (origin.sorted != null) return more(origin.sorted).map { single(it) }
        if (origin.query != null && id != null) {
            return content.getChannelSearchObserve(id, origin.query).map { single(it) }
        }
        if (origin.target == DetailTarget.Uploads) {
            return when (origin.load) {
                DetailLoad.Loaded -> Observable.empty() // consumed synchronously by the visit
                DetailLoad.Item -> content.getGroupObserve(video.mediaItem ?: SimpleMediaItem.from(video))
                    .map { single(it) }
                DetailLoad.Reload -> content.getGroupObserve(video.getReloadPageKey()).map { single(it) }
                DetailLoad.Metadata -> service.mediaItemService
                    .getMetadataObserve(video.videoId, video.playlistId, 0, video.playlistParams)
                    .map { metadata ->
                        val playlist = metadata.suggestions.orEmpty().firstOrNull { !it.mediaItems.isNullOrEmpty() }
                        DetailBatch(listOfNotNull(playlist))
                    }
            }
        }
        // The channel endpoint may emit many batches of shelves. A bare channel
        // MediaItem carries params that would be lost by passing only its id.
        val media = video.mediaItem
        if (id != null) {
            val source = if (!video.hasVideo() && !video.hasReloadPageKey() && media != null && media.channelId == id) {
                content.getChannelObserve(media)
            } else content.getChannelObserve(id)
            return source.map { DetailBatch(it, id) }
        }
        // Nested channel under Uploads: extract the owner from the underlying
        // group. For collaborations prefer the matching author, not the guest.
        return content.getGroupObserve(media ?: SimpleMediaItem.from(video)).concatMap { group ->
            val author = video.getAuthor()
            val items = group.mediaItems.orEmpty()
            val first = items.firstOrNull { !author.isNullOrBlank() && it.author?.startsWith(author) == true }
                ?: items.firstOrNull()
            val fallback = DetailBatch(listOf(group))
            val resolved = group.channelId?.takeIf { it.isNotBlank() } ?: first?.channelId
            fun creator(key: String?): Observable<DetailBatch> =
                if (key.isNullOrBlank()) Observable.just(fallback)
                else content.getChannelObserve(key).map { DetailBatch(it, key) }.defaultIfEmpty(fallback)
            if (!resolved.isNullOrBlank() || first?.videoId == null) creator(resolved)
            else service.mediaItemService.getMetadataObserve(first)
                .concatMap { creator(it.channelId) }.defaultIfEmpty(fallback)
        }
    }

    fun more(group: MediaGroup): Observable<MediaGroup> = content.continueGroupObserve(group)
    fun sorting(id: String): Observable<List<MediaGroup>> = content.getChannelSortingOptionsObserve(id)
}
