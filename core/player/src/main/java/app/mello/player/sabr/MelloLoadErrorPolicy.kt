package app.mello.player.sabr

import androidx.media3.common.C
import androidx.media3.common.ParserException
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.Loader
import app.mello.player.sabr.parser.exceptions.SabrBackoffError
import app.mello.player.sabr.parser.exceptions.SabrPoTokenError
import app.mello.player.sabr.parser.exceptions.SabrReloadPlayerError
import java.io.FileNotFoundException

/**
 * Media3 version of the app's DashDefaultLoadErrorHandlingPolicy and
 * SabrDefaultLoadErrorHandlingPolicy (common/exoplayer/errors), so both engines retry and fail
 * the same way:
 * - a track is excluded only for HTTP 404 or 410;
 * - parse errors, missing files and loader bugs are fatal; others retry after 0, 1, 2 ... 5 s;
 * - "Wait 5 sec" waits 5 s;
 * - a SABR reload, backoff or PoToken error is fatal at once, so the app reloads the video.
 */
class MelloLoadErrorPolicy : DefaultLoadErrorHandlingPolicy() {

    override fun getFallbackSelectionFor(
        fallbackOptions: LoadErrorHandlingPolicy.FallbackOptions,
        loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo,
    ): LoadErrorHandlingPolicy.FallbackSelection? {
        val e = loadErrorInfo.exception
        if (e is InvalidResponseCodeException && (e.responseCode == 404 || e.responseCode == 410) &&
            fallbackOptions.isFallbackAvailable(LoadErrorHandlingPolicy.FALLBACK_TYPE_TRACK)
        ) {
            return LoadErrorHandlingPolicy.FallbackSelection(
                LoadErrorHandlingPolicy.FALLBACK_TYPE_TRACK, DEFAULT_TRACK_EXCLUSION_MS,
            )
        }
        return null
    }

    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long =
        retryDelayMs(loadErrorInfo.exception, loadErrorInfo.errorCount)

    companion object {
        /** Pure decision, unit tested. */
        @JvmStatic
        fun retryDelayMs(exception: Throwable, errorCount: Int): Long {
            if (exception.message?.contains("Wait 5 sec") == true) return 5_000
            when (exception.cause) {
                is SabrReloadPlayerError, is SabrBackoffError, is SabrPoTokenError -> return C.TIME_UNSET
            }
            return if (exception is ParserException || exception is FileNotFoundException ||
                exception is Loader.UnexpectedLoaderException
            ) {
                C.TIME_UNSET
            } else {
                minOf((errorCount - 1) * 1000L, 5000L)
            }
        }
    }
}
