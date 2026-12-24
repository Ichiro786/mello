package app.mello.player.metrics

import android.os.SystemClock
import androidx.media3.common.Format
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.analytics.AnalyticsListener

/** Feeds a [PlaybackSession] from a Media3 player. */
class Media3SessionListener(private val session: PlaybackSession) : AnalyticsListener {
    private fun now() = SystemClock.elapsedRealtime()

    override fun onRenderedFirstFrame(eventTime: AnalyticsListener.EventTime, output: Any, renderTimeMs: Long) =
        session.onFirstFrame(now())

    override fun onPlaybackStateChanged(eventTime: AnalyticsListener.EventTime, state: Int) {
        when (state) {
            Player.STATE_BUFFERING -> session.onBuffering(now())
            Player.STATE_READY -> session.onReady(now())
        }
    }

    override fun onPositionDiscontinuity(
        eventTime: AnalyticsListener.EventTime,
        oldPosition: Player.PositionInfo,
        newPosition: Player.PositionInfo,
        reason: Int,
    ) {
        if (reason == Player.DISCONTINUITY_REASON_SEEK) session.onSeek(now())
    }

    override fun onDroppedVideoFrames(eventTime: AnalyticsListener.EventTime, droppedFrames: Int, elapsedMs: Long) =
        session.onDroppedFrames(droppedFrames)

    override fun onVideoDecoderInitialized(
        eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long,
    ) {
        session.videoDecoder = decoderName
    }

    override fun onAudioDecoderInitialized(
        eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long,
    ) {
        session.audioDecoder = decoderName
    }

    override fun onVideoInputFormatChanged(eventTime: AnalyticsListener.EventTime, format: Format, decoderReuseEvaluation: DecoderReuseEvaluation?) {
        session.videoCodec = format.codecs ?: format.sampleMimeType
        session.width = format.width
        session.height = format.height
        session.frameRate = format.frameRate
    }

    override fun onAudioInputFormatChanged(eventTime: AnalyticsListener.EventTime, format: Format, decoderReuseEvaluation: DecoderReuseEvaluation?) {
        session.audioCodec = format.codecs ?: format.sampleMimeType
    }

    override fun onLoadError(
        eventTime: AnalyticsListener.EventTime,
        loadEventInfo: androidx.media3.exoplayer.source.LoadEventInfo,
        mediaLoadData: androidx.media3.exoplayer.source.MediaLoadData,
        error: java.io.IOException, wasCanceled: Boolean,
    ) {
        // Load retries are independent of terminal playback errors. Never keep DataSpec or headers.
        val status = generateSequence<Throwable>(error) { it.cause }.take(8)
            .filterIsInstance<androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException>()
            .firstOrNull()?.responseCode
        session.onLoadFailure(error, status)
        mediaLoadData.trackFormat?.let(::recordFormat)
    }

    override fun onAudioCodecError(eventTime: AnalyticsListener.EventTime, audioCodecError: Exception) =
        session.onCodecFailure(false, audioCodecError)

    override fun onVideoCodecError(eventTime: AnalyticsListener.EventTime, videoCodecError: Exception) =
        session.onCodecFailure(true, videoCodecError)

    override fun onPlayerError(eventTime: AnalyticsListener.EventTime, error: PlaybackException) {
        session.onError(error.errorCodeName)
        session.failed("player", error)
        generateSequence<Throwable>(error) { it.cause }.take(8)
            .filterIsInstance<androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException>()
            .firstOrNull()?.let { session.httpStatus = it.responseCode }
        (error as? androidx.media3.exoplayer.ExoPlaybackException)?.rendererFormat?.let(::recordFormat)
    }

    private fun recordFormat(format: Format) {
        if (format.width > 0) {
            session.videoCodec = format.codecs ?: format.sampleMimeType
            session.width = format.width
            session.height = format.height
        } else if (format.channelCount > 0) {
            session.audioCodec = format.codecs ?: format.sampleMimeType
        }
    }
}
