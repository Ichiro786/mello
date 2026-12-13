/**
 * Tubio Music (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.convx.music.ui.tubio

import androidx.compose.runtime.Immutable
import com.convx.music.db.entities.Playlist
import com.convx.music.db.entities.Song
import com.convx.music.models.MediaMetadata
import com.convx.music.models.toMediaMetadata
import com.convx.music.ui.tv.TubioBridge
import com.music.innertube.models.AlbumItem
import com.music.innertube.models.ArtistItem
import com.music.innertube.models.PlaylistItem
import com.music.innertube.models.SongItem
import com.music.innertube.models.YTItem

enum class Kind { SONG, VIDEO, ALBUM, ARTIST, PLAYLIST }

/** One thing on screen, whether it came from YouTube Music or the local library. */
@Immutable
data class MusicItem(
    val id: String,
    val kind: Kind,
    val title: String,
    val subtitle: String,
    val thumb: String?,
    val song: MediaMetadata? = null,
    /** Playlist id that plays an album or playlist. */
    val playlistId: String? = null,
    /** Stored in the local database (local playlists). */
    val local: Boolean = false,
    val editable: Boolean = false,
    /** A playlist of the signed-in Tubio account, read through the host app. */
    val account: Boolean = false,
) {
    val isTrack: Boolean get() = song != null
    val durationText: String? get() = song?.duration?.takeIf { it > 0 }?.let { formatClock(it.toLong()) }
}

data class Shelf(val title: String, val items: List<MusicItem>)

fun formatClock(seconds: Long): String {
    val s = seconds.coerceAtLeast(0)
    val hours = s / 3600
    val rest = "%d:%02d".format((s % 3600) / 60, s % 60)
    return if (hours > 0) "%d:%02d:%02d".format(hours, (s % 3600) / 60, s % 60) else rest
}

fun MediaMetadata.artistLine(): String = artists.joinToString { it.name }

fun MediaMetadata.toItem(): MusicItem = MusicItem(
    id = id,
    kind = if (isVideoSong) Kind.VIDEO else Kind.SONG,
    title = title,
    subtitle = artistLine(),
    thumb = thumbnailUrl,
    song = this,
)

fun Song.toItem(): MusicItem = toMediaMetadata().toItem()

fun YTItem.toItem(): MusicItem = when (this) {
    is SongItem -> toMediaMetadata().toItem()
    is AlbumItem -> MusicItem(
        id = browseId,
        kind = Kind.ALBUM,
        title = title,
        subtitle = listOfNotNull(artists?.joinToString { it.name }, year?.toString()).joinToString(" · "),
        thumb = thumbnail,
        playlistId = playlistId,
    )
    is ArtistItem -> MusicItem(id = id, kind = Kind.ARTIST, title = title, subtitle = "", thumb = thumbnail)
    is PlaylistItem -> MusicItem(
        id = id,
        kind = Kind.PLAYLIST,
        title = title,
        subtitle = listOfNotNull(author?.name, songCountText).joinToString(" · "),
        thumb = thumbnail,
        playlistId = id,
        editable = isEditable,
    )
}

fun Playlist.toItem(): MusicItem = MusicItem(
    id = playlist.id,
    kind = Kind.PLAYLIST,
    title = playlist.name,
    subtitle = if (songCount == 1) "1 song" else "$songCount songs",
    thumb = thumbnails.firstOrNull(),
    playlistId = playlist.browseId,
    local = true,
    editable = playlist.isEditable,
)

fun TubioBridge.AccountItem.toSong(): MusicItem = MediaMetadata(
    id = id,
    title = title,
    // The TV client's second line reads "Artist • views • age".
    artists = listOf(MediaMetadata.Artist(id = null, name = subtitle.substringBefore('•').trim())),
    duration = durationSeconds,
    thumbnailUrl = thumbnail,
).toItem()

fun TubioBridge.AccountItem.toPlaylist(): MusicItem = MusicItem(
    id = id,
    kind = Kind.PLAYLIST,
    title = title,
    subtitle = subtitle,
    thumb = thumbnail,
    editable = true,
    account = true,
)
