/**
 * Convx Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.convx.music.playback
import com.convx.music.models.toMediaMetadata
import com.convx.music.di.MusicCacheResources
import com.convx.music.TubioMusicRuntime
import androidx.media3.exoplayer.scheduler.Requirements
import kotlinx.coroutines.withContext
import timber.log.Timber
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest

import android.content.Context
import android.net.ConnectivityManager
import androidx.core.content.getSystemService
import androidx.core.net.toUri
import androidx.media3.database.DatabaseProvider
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.offline.DefaultDownloadIndex
import androidx.media3.exoplayer.offline.DefaultDownloaderFactory
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadNotificationHelper
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import com.convx.music.constants.AudioQuality
import com.convx.music.constants.AudioQualityKey
import com.convx.music.db.MusicDatabase
import com.convx.music.db.entities.FormatEntity
import com.convx.music.db.entities.SongEntity
import com.convx.music.ui.utils.resize
import com.convx.music.constants.SaveDownloadsToMusicFolderKey
import com.convx.music.utils.YTPlayerUtils
import com.convx.music.utils.enumPreference
import com.convx.music.utils.get
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import com.convx.music.utils.dataStore
import java.util.Locale
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.time.LocalDateTime
import java.util.concurrent.Executor

@UnstableApi
class DownloadUtil internal constructor(
    context: Context,
    val database: MusicDatabase,
    val databaseProvider: DatabaseProvider,
    val downloadCache: SimpleCache,
    val playerCache: SimpleCache,
    private val lyricsHelper: com.convx.music.lyrics.LyricsHelper,
    private val resources: MusicCacheResources,
) {
    internal val lease = resources.lease
    private val owner = resources.owner
    private val catalog = if (lease != null) DownloadCatalog() else DownloadDuplicates
    private val awaitingService = mutableSetOf<String>() // application looper only
    private fun active(): Boolean = lease?.isCurrent != false
    internal fun ownsDownloads(): Boolean = lease?.isCurrent == true
    private fun requireActive() {
        if (!active()) throw CancellationException("Music owner retired")
    }

    private fun exportEnabled(): Boolean =
        // A public MediaStore file cannot be made profile-private after export.
        owner == null && appContext.dataStore.get(SaveDownloadsToMusicFolderKey, true)

    private val connectivityManager = context.getSystemService<ConnectivityManager>()!!
    private val audioQuality by enumPreference(context, AudioQualityKey, AudioQuality.AUTO)
    private val songUrlCache = java.util.concurrent.ConcurrentHashMap<String, Pair<String, Long>>()
    private val appContext: Context = context
    private val pendingUpgrades = java.util.concurrent.ConcurrentHashMap<String, FormatEntity>()

    private val job = SupervisorJob()
    private val scope = CoroutineScope(job + Dispatchers.IO)

    private val _downloads = MutableStateFlow<Map<String, Download>>(emptyMap())
    val downloads: kotlinx.coroutines.flow.StateFlow<Map<String, Download>> = _downloads
    private val downloadStateLock = Any()
    // Merge callbacks that arrive while the initial index is loading.
    private var initialIndexChanges: MutableMap<String, Download?>? = mutableMapOf()

    private val dataSourceFactory =
        ResolvingDataSource.Factory(
            CacheDataSource
                .Factory()
                .setCache(playerCache)
                .setUpstreamDataSourceFactory(
                    DataSource.Factory {
                        HlsJoinDataSource(
                            YTPlayerUtils.httpClient,
                            RangedUpstreamDataSource(OkHttpDataSource.Factory(YTPlayerUtils.httpClient)),
                            if (lease == null) java.io.File(appContext.cacheDir, "hlsjoin")
                            else resources.path("hlsjoin"),
                        )
                    },
                ),
        ) { dataSpec ->
            requireActive()
            val mediaId = dataSpec.key ?: error("No media id")
            // A quality upgrade is stored under "<id>#hq" and resolves the same video at the best quality.
            val videoId = mediaId.removeSuffix(UPGRADE_SUFFIX)
            val upgrade = videoId != mediaId

            // Open-ended downloads must resolve beyond a cached header.
            if (dataSpec.length >= 0 && playerCache.isCached(mediaId, dataSpec.position, dataSpec.length)) {
                return@Factory dataSpec
            }

            songUrlCache[mediaId]?.takeIf { it.second > System.currentTimeMillis() }?.let {
                return@Factory dataSpec.withStream(it.first)
            }

            val preferAac = exportEnabled()
            val playbackData = resolvePlaybackData(videoId, preferAac, if (upgrade) AudioQuality.HIGH else audioQuality)
            requireActive()
            // The stored format and song row keep describing the current copy until the upgrade completes.
            if (upgrade) pendingUpgrades[videoId] = formatEntity(videoId, playbackData)
            else saveResolvedMetadata(mediaId, playbackData)
            val streamUrl = downloadStreamUrl(playbackData)

            songUrlCache[mediaId] =
                streamUrl to System.currentTimeMillis() + (playbackData.streamExpiresInSeconds * 1000L)
            dataSpec.withStream(streamUrl)
        }

    private fun resolvePlaybackData(
        mediaId: String,
        preferAac: Boolean,
        quality: AudioQuality = audioQuality,
    ): YTPlayerUtils.PlaybackData =
        runBlocking(Dispatchers.IO) {
            requireActive()
            YTPlayerUtils.playerResponseForPlayback(
                mediaId,
                audioQuality = quality,
                connectivityManager = connectivityManager,
                context = appContext,
                allowLossless = true,
                preferAac = preferAac,
            )
        }.getOrThrow()

    private fun formatEntity(mediaId: String, playbackData: YTPlayerUtils.PlaybackData): FormatEntity {
        val format = playbackData.format
        return FormatEntity(
            id = mediaId,
            itag = format.itag,
            mimeType = format.mimeType.substringBefore(';'),
            codecs = format.mimeType.split("codecs=").getOrNull(1)?.removeSurrounding("\"") ?: "mp4a.40.2",
            bitrate = format.bitrate,
            sampleRate = format.audioSampleRate,
            contentLength = format.contentLength ?: 0L,
            loudnessDb = playbackData.audioConfig?.loudnessDb,
            perceptualLoudnessDb = playbackData.audioConfig?.perceptualLoudnessDb,
            playbackUrl = playbackData.playbackTracking?.videostatsPlaybackUrl?.baseUrl,
        )
    }

    /** Room's query executor outlives the download coroutine; include admitted writes in drain. */
    private fun queueMetadata(work: MusicDatabase.() -> Unit) {
        if (!active()) return
        database.query {
            if (lease?.enter() == false) return@query
            try {
                if (active()) work()
            } finally {
                lease?.leave()
            }
        }
    }

    private fun saveResolvedMetadata(mediaId: String, playbackData: YTPlayerUtils.PlaybackData) {
        queueMetadata {
            if (!active()) return@queueMetadata
            upsert(formatEntity(mediaId, playbackData))

            val existing = getSongByIdBlocking(mediaId)?.song
            val thumbnailUrl = existing?.thumbnailUrl ?: playbackData.videoDetails?.thumbnail?.thumbnails
                ?.lastOrNull()?.url?.resize(1200, 1200)
            val updatedSong = if (existing != null) {
                existing.copy(thumbnailUrl = thumbnailUrl)
            } else {
                SongEntity(
                    id = mediaId,
                    title = playbackData.videoDetails?.title ?: "Unknown",
                    duration = playbackData.videoDetails?.lengthSeconds?.toIntOrNull() ?: 0,
                    thumbnailUrl = thumbnailUrl,
                    isDownloaded = false,
                )
            }

            if (!active()) return@queueMetadata
            upsert(updatedSong)
            prefetchThumbnail(updatedSong.thumbnailUrl)
        }
    }

    private fun prefetchThumbnail(url: String?) {
        if (url == null || !active()) return

        // Cache the original bytes on disk without retaining a full-size decoded bitmap.
        val request = ImageRequest.Builder(appContext)
            .data(url)
            .diskCacheKey(url)
            .size(256)
            .memoryCachePolicy(CachePolicy.DISABLED)
            .diskCachePolicy(CachePolicy.ENABLED)
            .build()
        if (owner == null) SingletonImageLoader.get(appContext).enqueue(request)
        else if (owner.isCurrent()) {
            try {
                TubioMusicRuntime.embeddedImages(owner).enqueue(request)
            } catch (_: CancellationException) {
                // The ImageLoader was retired between the check and enqueue.
            }
        }
    }

    private fun downloadStreamUrl(playbackData: YTPlayerUtils.PlaybackData): String = when {
        playbackData.isHlsStream || playbackData.isDashStream -> HlsJoinDataSource.uriFor(playbackData.streamUrl).toString()
        playbackData.isSaavnStream || playbackData.isTidalStream || playbackData.isSpineStream -> playbackData.streamUrl
        else -> "${playbackData.streamUrl}&range=0-${playbackData.format.contentLength ?: 10_000_000}"
    }

    // Separate joined HLS bytes from any cached YouTube rendition.
    private fun DataSpec.withStream(url: String): DataSpec =
        if (url.startsWith(HlsJoinDataSource.SCHEME + ":")) {
            // "#hlsjoin2": joins cached before seek indexes were written must not be reused.
            buildUpon().setUri(url.toUri()).setKey("$key#hlsjoin2")
                .setFlags(flags or DataSpec.FLAG_DONT_CACHE_IF_LENGTH_UNKNOWN).build()
        } else withUri(url.toUri())

    val downloadNotificationHelper =
        DownloadNotificationHelper(context, ExoDownloadService.CHANNEL_ID)

    private val downloadIndex = DefaultDownloadIndex(databaseProvider)

    private val listener = object : DownloadManager.Listener {
        override fun onInitialized(downloadManager: DownloadManager) {
            if (ownsDownloads()) resumeAuthorizedDownloads()
        }

        override fun onRequirementsStateChanged(
            downloadManager: DownloadManager,
            requirements: Requirements,
            notMetRequirements: Int,
        ) {
            if (notMetRequirements == 0 && ownsDownloads()) resumeAuthorizedDownloads()
        }

        override fun onDownloadChanged(
            downloadManager: DownloadManager,
            download: Download,
            finalException: Exception?,
        ) {
            if (!active()) return
            if (ownsDownloads() && awaitingService.remove(download.request.id)) resumeAuthorizedDownloads()
            publishDownload(download.request.id, download)

            if (download.state == Download.STATE_FAILED) {
                // A retry must resolve a fresh URL after a CDN error or expired signature.
                songUrlCache.remove(download.request.id)
                if (lease != null) OwnedDownloadService.failed(appContext, this@DownloadUtil)
                else Timber.e(
                    finalException,
                    "Download failed: id=%s title=%s reason=%d",
                    download.request.id,
                    Util.fromUtf8Bytes(download.request.data),
                    download.failureReason,
                )
            }

            // An upgrade copy never touches the song's own downloaded flag.
            if (download.request.id.endsWith(UPGRADE_SUFFIX)) {
                val base = download.request.id.removeSuffix(UPGRADE_SUFFIX)
                when (download.state) {
                    Download.STATE_COMPLETED -> scope.launch { finishUpgrade(base) }
                    Download.STATE_FAILED -> pendingUpgrades.remove(base)
                }
                return
            }

            val shared = download.request.storageKey() != download.request.id
            when (download.state) {
                Download.STATE_COMPLETED -> scope.launch {
                    if (!active()) return@launch
                    database.updateDownloadedInfo(download.request.id, true, LocalDateTime.now())
                    if (!active()) return@launch
                    if (shared) {
                        shareFormat(download.request.id, download.request.storageKey())
                        return@launch
                    }
                    registerDuplicate(download.request.id)
                    if (exportEnabled()) {
                        exportToMusicFolder(download.request.id)
                    }
                }
                Download.STATE_FAILED,
                Download.STATE_STOPPED,
                Download.STATE_REMOVING -> scope.launch {
                    if (!active()) return@launch
                    database.updateDownloadedInfo(download.request.id, false, null)
                }
            }
        }

        override fun onDownloadRemoved(downloadManager: DownloadManager, download: Download) {
            if (!active()) return
            awaitingService.remove(download.request.id)
            songUrlCache.remove(download.request.id)
            catalog.unregister(download.request.id)
            publishDownload(download.request.id, null)
        }
    }

    @OptIn(DelicateCoroutinesApi::class)
    private val sharedKeys = SharedKeyDownloaderFactory(
        DefaultDownloaderFactory(
            CacheDataSource.Factory().setCache(downloadCache).setUpstreamDataSourceFactory(dataSourceFactory),
            Executor(Runnable::run),
        ),
        downloadIndex,
    )

    internal val downloadManager: DownloadManager = DownloadManager(
        context, downloadIndex, lease?.let { OwnedDownloaderFactory(sharedKeys, it) } ?: sharedKeys,
    ).apply {
        maxParallelDownloads = 3
        if (lease == null) addListener(
            ExoDownloadService.TerminalStateNotificationHelper(
                context, downloadNotificationHelper, ExoDownloadService.NOTIFICATION_ID + 1,
            ),
        )
        addListener(listener)
    }

    internal fun analysisCache(live: () -> Boolean): AudioCache =
        if (lease == null) AudioCache.standalone else AudioCache(lease, live)

    internal fun attachOwner() {
        if (ownsDownloads()) OwnedDownloadService.register(appContext, this)
    }

    internal fun resumeAuthorizedDownloads() {
        if (ownsDownloads()) OwnedDownloadService.request(appContext, this)
    }

    internal fun pauseForeground() {
        if (lease != null) downloadManager.pauseDownloads()
    }

    internal fun cancelPending() {
        if (!ownsDownloads()) return
        downloadManager.currentDownloads.toList().forEach { download ->
            if (!ownsDownloads()) return
            if (download.state == Download.STATE_DOWNLOADING || download.state == Download.STATE_QUEUED ||
                download.state == Download.STATE_RESTARTING) {
                downloadManager.removeDownload(download.request.id)
            }
        }
    }

    init {
        scope.launch(Dispatchers.IO) {
            val result = mutableMapOf<String, Download>()
            if (!active()) return@launch
            val cursor = downloadIndex.getDownloads()
            cursor.use { c ->
                while (c.moveToNext()) {
                    if (!active()) return@launch
                    result[c.download.request.id] = c.download
                }
            }
            synchronized(downloadStateLock) {
                if (!active()) return@launch
                initialIndexChanges?.forEach { (id, download) ->
                    if (download == null) result.remove(id) else result[id] = download
                }
                initialIndexChanges = null
                _downloads.value = result
            }
            result.values.forEach { item ->
                if (!active()) return@launch
                if (item.state == Download.STATE_COMPLETED && !item.request.id.endsWith(UPGRADE_SUFFIX)) {
                    restoreCompleted(item)
                }
            }
        }
    }

    /** The storage key a song plays from: its own id unless its download shares another song's file. */
    fun cacheKeyFor(songId: String): String =
        if (active()) _downloads.value[songId]?.request?.storageKey() ?: songId else songId

    /** A process/owner may have left between Media3 committing and the Room callback. */
    private suspend fun restoreCompleted(item: Download) {
        val id = item.request.id
        val song = database.song(id).first() ?: return
        if (!active() || _downloads.value[id] !== item) return
        if (ownsDownloads() && !song.song.isDownloaded) {
            val date = LocalDateTime.ofInstant(
                java.time.Instant.ofEpochMilli(item.updateTimeMs), java.time.ZoneId.systemDefault(),
            )
            database.updateDownloadedInfo(id, true, date)
        }
        if (!active() || _downloads.value[id] !== item) return
        if (item.request.storageKey() == id) {
            catalog.register(id, song.song.title, song.artists.firstOrNull()?.name, song.song.duration)
        }
    }

    private suspend fun registerDuplicate(songId: String) {
        val song = database.song(songId).first() ?: return
        if (!active()) return
        catalog.register(songId, song.song.title, song.artists.firstOrNull()?.name, song.song.duration)
    }

    private suspend fun shareFormat(songId: String, ownerId: String) {
        database.format(ownerId).first()?.let { previous ->
            if (active()) queueMetadata { if (active()) upsert(previous.copy(id = songId)) }
        }
    }

    private fun publishDownload(id: String, download: Download?) = synchronized(downloadStateLock) {
        if (!active()) return@synchronized
        initialIndexChanges?.set(id, download)
        _downloads.update { current ->
            if (download == null) current - id else current + (id to download)
        }
    }

    fun getDownload(songId: String): Flow<Download?> = downloads.map { if (active()) it[songId] else null }.distinctUntilChanged()

    /** Queues a best-quality copy of a downloaded song; the current copy stays until it is complete. */
    fun upgradeQuality(songId: String) {
        if (!active()) return
        scope.launch {
            val title = database.songTitle(songId).orEmpty()
            val key = songId + UPGRADE_SUFFIX
            if (!active()) return@launch
            enqueue(DownloadRequest.Builder(key, key.toUri()).setCustomCacheKey(key).setData(title.toByteArray()).build())
        }
    }

    /** Commands always retain this utility and its original graph, never a "current" service lookup. */
    fun enqueue(request: DownloadRequest) {
        if (lease == null) {
            DownloadService.sendAddDownload(appContext, ExoDownloadService::class.java, request, false)
            return
        }
        scope.launch(Dispatchers.Main.immediate) {
            if (!ownsDownloads()) return@launch
            awaitingService.add(request.id)
            downloadManager.addDownload(request)
        }
    }

    fun remove(songId: String) {
        if (lease == null) {
            DownloadService.sendRemoveDownload(appContext, ExoDownloadService::class.java, songId, false)
            return
        }
        scope.launch(Dispatchers.Main.immediate) {
            if (!ownsDownloads()) return@launch
            downloadManager.removeDownload(songId)
        }
    }

    /** Swaps the finished upgrade in only when it is better than what is stored; otherwise drops it. */
    private suspend fun finishUpgrade(songId: String) {
        if (!active()) return
        val key = songId + UPGRADE_SUFFIX
        val better = pendingUpgrades.remove(songId)
        val current = database.format(songId).first()
        if (!active()) return
        if (better == null || (current != null && better.bitrate <= current.bitrate)) {
            remove(key)
            return
        }
        queueMetadata { if (active()) upsert(better) }
        if (!active()) return
        downloadCache.removeResource(songId)
        if (exportEnabled()) exportToMusicFolder(songId, key)
    }

    private suspend fun exportToMusicFolder(songId: String, cacheKey: String = songId) {
        val song = database.song(songId).first() ?: return
        check(owner == null)
        val format = database.format(songId).first()
        val lyrics = database.lyrics(songId).first()?.lyrics
            ?: optionalSidecar { lyricsHelper.getLyrics(song.toMediaMetadata()).lyrics }
        val video = if (song.song.isLocal) null else optionalSidecar { YTPlayerUtils.videoStream(songId) }
        currentCoroutineContext().ensureActive()
        DownloadExporter.export(
            context = appContext,
            cache = downloadCache,
            pkg = DownloadExporter.Package(
                songId = cacheKey,
                title = song.song.title,
                artist = song.artists.joinToString { it.name },
                album = song.album?.title,
                audioMimeType = format?.mimeType,
                lyrics = lyrics?.takeUnless { it == com.convx.music.db.entities.LyricsEntity.LYRICS_NOT_FOUND },
                coverUrl = song.song.thumbnailUrl,
                video = video,
            ),
        )
    }

    private suspend fun <T> optionalSidecar(fetch: suspend () -> T): T? = try {
        fetch()
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        null
    }

    /** The embedded graph, not a transient service/activity, owns this utility. */
    fun release() {
        if (lease == null) scope.cancel()
    }

    internal suspend fun retireDownloads() {
        check(lease != null && !lease.isCurrent)
        job.cancel()
        synchronized(downloadStateLock) {
            initialIndexChanges = null
            _downloads.value = emptyMap()
        }
        withContext(Dispatchers.Main.immediate) {
            downloadManager.removeListener(listener)
            try {
                OwnedDownloadService.unregister(appContext, this@DownloadUtil)
            } finally {
                downloadManager.pauseDownloads()
                downloadManager.release()
                awaitingService.clear()
            }
        }
        job.join()
    }

    // Only after all Media3 Task threads and audio readers have drained.
    internal fun clearDownloads() {
        check(lease != null && !lease.isCurrent)
        catalog.clear()
        songUrlCache.clear()
        pendingUpgrades.clear()
    }
}

/** Cache key suffix for a quality-upgrade copy of a download. */
const val UPGRADE_SUFFIX = "#hq"
