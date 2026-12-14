package app.mello.player.source

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.ResolvingDataSource

/**
 * The request changes the ExoPlayer 2.10 fork made inside its DataSpec and DASH chunk source,
 * done here with a stock Media3 [ResolvingDataSource] instead of a forked Media3.
 *
 * - Ranged reads from googlevideo.com carry the range as a `range=` query, not a Range header
 *   (the throttle fix; yt-dlp issue 6369). SABR POSTs read from 0 and are left alone.
 * - Caption requests carry the visitor cookie, as the fork's DefaultDashChunkSource did. The
 *   cookie is a request header only: it is never logged or exported.
 */
class YouTubeRequests(private val visitorCookie: String?) : ResolvingDataSource.Resolver {

    override fun resolveDataSpec(dataSpec: DataSpec): DataSpec {
        var spec = dataSpec
        if (isRangedGoogleVideoRead(spec)) {
            spec = withRangeQuery(spec)
        }
        if (!visitorCookie.isNullOrEmpty() && isCaptionRequest(spec.uri)) {
            spec = spec.withAdditionalHeaders(mapOf("Cookie" to visitorCookie))
        }
        return spec
    }

    companion object {
        @JvmStatic
        fun isRangedGoogleVideoRead(spec: DataSpec): Boolean {
            val host = spec.uri.host ?: return false
            return host.endsWith(".googlevideo.com") &&
                spec.httpMethod == DataSpec.HTTP_METHOD_GET &&
                !(spec.position == 0L && spec.length == C.LENGTH_UNSET.toLong())
        }

        @JvmStatic
        fun withRangeQuery(spec: DataSpec): DataSpec {
            val end = if (spec.length == C.LENGTH_UNSET.toLong()) "" else (spec.position + spec.length - 1).toString()
            val uri = Uri.parse(spec.uri.toString() + "&range=" + spec.position + "-" + end)
            // Position 0 / unset length: no Range header, and a 200 answer is not skipped into (the 2.10 EOF fix).
            return spec.buildUpon()
                .setUri(uri)
                .setUriPositionOffset(0)
                .setPosition(0)
                .setLength(C.LENGTH_UNSET.toLong())
                .build()
        }

        @JvmStatic
        fun isCaptionRequest(uri: Uri): Boolean =
            uri.path?.contains("/api/timedtext") == true
    }
}
