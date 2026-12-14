package app.mello.player.source

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.dash.DefaultDashChunkSource
import androidx.media3.exoplayer.dash.manifest.DashManifestParser
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import app.mello.player.sabr.DefaultSabrChunkSource
import app.mello.player.sabr.MelloLoadErrorPolicy
import app.mello.player.sabr.SabrMediaSource
import app.mello.player.sabr.manifest.SabrManifestParser
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Builds the Media3 source for one player response. One network stack (OkHttp, the app's shared
 * client and connection pool); requests get the YouTube fixes from [YouTubeRequests].
 */
class MediaSourceBuilder(
    private val context: Context,
    private val client: OkHttpClient,
    private val userAgent: String,
    private val transferListener: TransferListener?,
) {
    /** Built source and what it is, for diagnostics (the kind only, never IDs or URLs). */
    class Built(val kind: SourceKind, val source: MediaSource?)

    /** [forceSabr]: bench mode only, plays the SABR source whenever the response carries one. */
    fun build(info: MediaItemFormatInfo, policy: SourcePolicy, forceSabr: Boolean = false): Built {
        val kind = if (forceSabr && info.containsSabrFormats()) SourceKind.SABR else SourceChoice.choose(FormatFacts.of(info), policy)
        val factory = dataSourceFactory(info, client)
        val errors = MelloLoadErrorPolicy()
        val source: MediaSource? = when (kind) {
            SourceKind.DASH_FORMATS -> dashFromFormats(info, factory, errors)
            SourceKind.MERGED_DASH_HLS -> MergingMediaSource(
                /* adjustPeriodTimeOffsets= */ true, /* clipDurations= */ true,
                dashFromFormats(info, factory, errors),
                hls(info.hlsManifestUrl, factory, errors),
            )
            SourceKind.SABR -> {
                // SABR answers within milliseconds when healthy; a stalled media network must fail
                // fast so the chunk source moves to the alternate one (as ExoMediaSourceFactory did).
                val sabrClient = client.newBuilder().readTimeout(SABR_READ_TIMEOUT_MS, TimeUnit.MILLISECONDS).build()
                SabrMediaSource.Factory(
                    DefaultSabrChunkSource.Factory(dataSourceFactory(info, sabrClient), MAX_SEGMENTS_PER_LOAD),
                    null,
                ).setLoadErrorHandlingPolicy(errors)
                    .createMediaSource(SabrManifestParser().parse(info))
            }
            SourceKind.LIVE_DASH_URL -> DashMediaSource.Factory(DefaultDashChunkSource.Factory(factory, MAX_SEGMENTS_PER_LOAD), factory)
                .setLoadErrorHandlingPolicy(errors)
                .createMediaSource(MediaItem.Builder().setUri(info.dashManifestUrl).setMimeType(MimeTypes.APPLICATION_MPD).build())
            SourceKind.LIVE_HLS -> hls(info.hlsManifestUrl, factory, errors)
            SourceKind.URL_LIST -> info.createUrlList()?.firstOrNull()?.let { url ->
                // The first URL is the highest resolution; the legacy engine played only that one too.
                ProgressiveMediaSource.Factory(factory).setLoadErrorHandlingPolicy(errors)
                    .createMediaSource(MediaItem.fromUri(url))
            }
            SourceKind.UNPLAYABLE, SourceKind.NONE_RETRY -> null
        }
        return Built(kind, source)
    }

    private fun dataSourceFactory(info: MediaItemFormatInfo, httpClient: OkHttpClient): DataSource.Factory {
        val http = OkHttpDataSource.Factory(httpClient).setUserAgent(userAgent).setTransferListener(transferListener)
        val resolving = ResolvingDataSource.Factory(http, YouTubeRequests(info.visitorCookie))
        return DefaultDataSource.Factory(context, resolving)
    }

    /**
     * DASH from the response's formats. The 2.10 engine had a forked parser (DashManifestParser2)
     * that built the manifest object directly; Media3 reads the MPD the youtubeapi MPD builder
     * writes for the same formats, with the stock parser.
     */
    private fun dashFromFormats(info: MediaItemFormatInfo, factory: DataSource.Factory, errors: MelloLoadErrorPolicy): MediaSource {
        val manifest = info.createMpdStream().use { DashManifestParser().parse(DASH_FORMATS_URI, it) }
        return DashMediaSource.Factory(DefaultDashChunkSource.Factory(factory, MAX_SEGMENTS_PER_LOAD), null)
            .setLoadErrorHandlingPolicy(errors)
            .createMediaSource(manifest, MediaItem.Builder().setUri(DASH_FORMATS_URI).setMimeType(MimeTypes.APPLICATION_MPD).build())
    }

    private fun hls(url: String, factory: DataSource.Factory, errors: MelloLoadErrorPolicy): MediaSource =
        HlsMediaSource.Factory(factory).setLoadErrorHandlingPolicy(errors)
            .createMediaSource(MediaItem.Builder().setUri(url).setMimeType(MimeTypes.APPLICATION_M3U8).build())

    companion object {
        const val SABR_READ_TIMEOUT_MS = 4_000L
        const val MAX_SEGMENTS_PER_LOAD = 1
        private val DASH_FORMATS_URI: Uri = Uri.parse("https://mello.invalid/formats.mpd")
    }
}
