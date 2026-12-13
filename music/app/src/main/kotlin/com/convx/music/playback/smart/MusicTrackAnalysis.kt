package com.convx.music.playback.smart

import android.net.Uri

/** Boundary with optional model-based Smart Auto DJ. Ordinary playback does not require it. */
internal interface MusicTrackAnalysis {
    fun analysisFor(trackId: String): TrackAnalysis
    fun request(trackId: String, uri: Uri, durationSeconds: Double)
    fun cancelPending()
    fun release()
}

/** An old saved preference cannot enable Smart Auto DJ in a Lite build. */
internal fun smartAutoDjAllowed(crossfadeEnabled: Boolean, requested: Boolean): Boolean =
    MusicMl.available && crossfadeEnabled && requested
