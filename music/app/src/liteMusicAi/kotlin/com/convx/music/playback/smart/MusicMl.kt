package com.convx.music.playback.smart

import android.content.Context
import androidx.media3.common.util.UnstableApi
import com.convx.music.playback.AudioCache

/** Exactly one implementation is part of the Music build. */
@Suppress("UNUSED_PARAMETER")
@UnstableApi
internal object MusicMl {
    const val available = false

    fun createTrackAnalysis(context: Context, cache: AudioCache): MusicTrackAnalysis? =
        null

    suspend fun afterFirstDraw(context: Context) = Unit
}
