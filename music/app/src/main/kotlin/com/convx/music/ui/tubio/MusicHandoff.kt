/**
 * Selka / Tubio Music (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */
package com.convx.music.ui.tubio

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * One incoming video or playlist sent to Music. Requests are identities: two presses on
 * the same video are two requests. Only the UI thread may dispatch or cancel a request.
 */
internal class MusicHandoff private constructor(val videoId: String?, val playlistId: String?) {
    private var finished = false

    fun cancel() {
        finished = true
    }

    /**
     * Metadata is an optimisation, not a prerequisite for YouTubeQueue. The connection may
     * disappear while loading it. In that case do not consume anything: wait for the rebind.
     */
    suspend fun <T : Any> dispatch(
        isCurrent: () -> Boolean,
        preload: suspend (String) -> T?,
        start: (T?) -> Unit,
    ): Boolean {
        if (finished || !isCurrent()) return false
        val item = try {
            videoId?.let { preload(it) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        currentCoroutineContext().ensureActive()
        if (finished || !isCurrent()) return false
        start(item)
        finished = true
        return true
    }

    companion object {
        private val allowed = Regex("[A-Za-z0-9_-]+")

        private fun clean(raw: String?, max: Int): String? =
            raw?.trim()?.takeIf { it.length in 4..max && allowed.matches(it) }

        fun resolve(
            extraVideo: String?,
            extraPlaylist: String?,
            linkVideo: String?,
            linkPlaylist: String?,
        ): MusicHandoff? {
            val video = clean(extraVideo, 32) ?: clean(linkVideo, 32)
            val playlist = clean(extraPlaylist, 128) ?: clean(linkPlaylist, 128)
            return if (video == null && playlist == null) null else MusicHandoff(video, playlist)
        }
    }
}
