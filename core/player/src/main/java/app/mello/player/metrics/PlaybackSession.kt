package app.mello.player.metrics

/**
 * Engine-neutral playback measurements for one open of one video. Both the legacy ExoPlayer 2.10
 * engine and the Media3 engine feed it, so their numbers are comparable. It never holds a video
 * ID, title, URL, token or account: only the source kind, codec facts and timings.
 *
 * Times are elapsed-realtime milliseconds supplied by the caller (testable without a clock).
 */
class PlaybackSession(
    val engine: String,
    val label: String,
    private val openedAtMs: Long,
) {
    val response = ResponseShape()
    var httpStatus: Int? = null
    private var loadFailures = 0
    private var lastLoadCause: String? = null
    private var codecFailure: String? = null

    fun onLoadFailure(error: Throwable, status: Int?) {
        loadFailures++
        lastLoadCause = error.javaClass.simpleName
        if (status != null) httpStatus = status
    }

    fun onCodecFailure(video: Boolean, error: Throwable) {
        codecFailure = (if (video) "video/" else "audio/") + error.javaClass.simpleName
    }

    private var failureStage: String? = null
    private var causes = emptyList<String>()

    // Allow only type names, never Throwable.message, response body, headers or stack text.
    fun failed(stage: String, error: Throwable) {
        failureStage = stage
        causes = generateSequence(error) { it.cause }.take(8).map { it.javaClass.simpleName }.toList()
    }

    var sourceKind: String = "unknown"
    var videoDecoder: String? = null
    var audioDecoder: String? = null
    var videoCodec: String? = null
    var audioCodec: String? = null
    var width: Int = 0
    var height: Int = 0
    var frameRate: Float = 0f
    var droppedFrames: Long = 0
        private set
    var ttffMs: Long = -1
        private set
    var rebuffers: Int = 0
        private set
    var rebufferMs: Long = 0
        private set
    val seekLatenciesMs = mutableListOf<Long>()
    val errors = mutableListOf<String>()
    var closedAtMs: Long = -1
        private set
    var pssKb: Long = -1

    private var bufferingSinceMs = -1L
    private var seekSinceMs = -1L

    fun onFirstFrame(nowMs: Long) {
        if (ttffMs < 0) ttffMs = nowMs - openedAtMs
        if (seekSinceMs >= 0) {
            seekLatenciesMs += nowMs - seekSinceMs
            seekSinceMs = -1
        }
    }

    /** Buffering after the first frame and not caused by a seek is a rebuffer. */
    fun onBuffering(nowMs: Long) {
        if (ttffMs >= 0 && seekSinceMs < 0 && bufferingSinceMs < 0) bufferingSinceMs = nowMs
    }

    fun onReady(nowMs: Long) {
        if (bufferingSinceMs >= 0) {
            rebuffers++
            rebufferMs += nowMs - bufferingSinceMs
            bufferingSinceMs = -1
        }
        if (seekSinceMs >= 0) {
            seekLatenciesMs += nowMs - seekSinceMs
            seekSinceMs = -1
        }
    }

    fun onSeek(nowMs: Long) {
        bufferingSinceMs = -1
        seekSinceMs = nowMs
    }

    fun onDroppedFrames(count: Int) {
        droppedFrames += count
    }

    /** An error code name (e.g. ERROR_CODE_IO_BAD_HTTP_STATUS), never its message: messages carry URLs. */
    fun onError(codeName: String) {
        errors += codeName
    }

    fun close(nowMs: Long) {
        if (closedAtMs < 0) {
            // A pending seek at teardown never reached READY. Do not invent a latency.
            seekSinceMs = -1
            onReady(nowMs)
            closedAtMs = nowMs
        }
    }

    fun seekLatencyMedianMs(): Long = percentile(seekLatenciesMs, 50)
    fun seekLatencyP90Ms(): Long = percentile(seekLatenciesMs, 90)

    fun toMap(): Map<String, Any?> = linkedMapOf(
        "engine" to engine,
        "label" to label,
        "source" to sourceKind,
        "videoCodec" to videoCodec,
        "audioCodec" to audioCodec,
        "videoDecoder" to videoDecoder,
        "audioDecoder" to audioDecoder,
        "resolution" to if (width > 0) "${width}x$height" else null,
        "fps" to if (frameRate > 0) frameRate else null,
        "ttffMs" to ttffMs,
        "rebuffers" to rebuffers,
        "rebufferMs" to rebufferMs,
        "droppedFrames" to droppedFrames,
        "seeks" to seekLatenciesMs.size,
        "seekMedianMs" to seekLatencyMedianMs(),
        "seekP90Ms" to seekLatencyP90Ms(),
        "pssKb" to pssKb,
        "durationMs" to if (closedAtMs >= 0) closedAtMs - openedAtMs else null,
        "errors" to errors.toList(),
        "loadFailures" to loadFailures,
        "lastLoadCause" to lastLoadCause,
        "codecFailure" to codecFailure,
        "failureStage" to failureStage,
        "causes" to causes,
        "httpStatus" to httpStatus,
        "ump" to response.snapshot(),
    )

    companion object {
        @JvmStatic
        fun percentile(values: List<Long>, p: Int): Long {
            if (values.isEmpty()) return -1
            val sorted = values.sorted()
            val index = ((p / 100.0) * (sorted.size - 1) + 0.5).toInt().coerceIn(0, sorted.size - 1)
            return sorted[index]
        }
    }
}

/** Per-open UMP shape across audio/video loaders. Unknown types are counted in aggregate. */
class ResponseShape {
    private val counts = linkedMapOf<String, Int>()
    @Synchronized fun record(type: Int) {
        val key = when (type) {
            20 -> "headers"
            21 -> "media"
            22 -> "ends"
            35 -> "policies"
            42 -> "formats"
            43 -> "redirects"
            44 -> "errors"
            46 -> "reloads"
            58 -> "protection"
            else -> "other"
        }
        counts[key] = (counts[key] ?: 0) + 1
    }
    @Synchronized fun snapshot(): Map<String, Int> = counts.toMap()
}
