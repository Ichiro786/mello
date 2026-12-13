package com.convx.music.playback.smart

import android.content.Context
import androidx.media3.common.util.UnstableApi
import com.convx.music.playback.AudioCache

/** Exactly one implementation is part of the Music build. */
@UnstableApi
internal object MusicMl {
    const val available = true

    fun createTrackAnalysis(context: Context, cache: AudioCache): MusicTrackAnalysis? =
        TrackAnalyzer(context, cache)

    suspend fun afterFirstDraw(context: Context) = DemucsModel.autoDownloadIfWanted(context)
}
