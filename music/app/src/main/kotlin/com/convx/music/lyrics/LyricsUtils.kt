/**
 * Convx Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.convx.music.lyrics

object LyricsUtils {
    fun parseLyrics(lyrics: String): List<LyricsEntry> = TimedLyricsParser.parse(lyrics)

    fun findCurrentLineIndex(
        lines: List<LyricsEntry>,
        position: Long,
    ): Int {
        // Binary search over the time-sorted LRC lines instead of a linear scan.
        // Finds the first line whose time is >= position + 300ms; the current
        // line is the one before it.
        var low = 0
        var high = lines.size - 1
        var firstPast = lines.size
        val target = position + 300L
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (lines[mid].time >= target) {
                firstPast = mid
                high = mid - 1
            } else {
                low = mid + 1
            }
        }
        return if (firstPast == 0) -1 else firstPast - 1
    }
}
