/**
 * Tubio Music (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.convx.music.ui.tubio

import android.content.Context
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.media3.common.Player
import com.convx.music.db.MusicDatabase
import com.convx.music.db.entities.Playlist
import com.convx.music.db.entities.PlaylistEntity
import com.convx.music.extensions.toMediaItem
import com.convx.music.models.MediaMetadata
import com.convx.music.playback.PlayerConnection
import com.convx.music.playback.queues.ListQueue
import com.convx.music.playback.queues.YouTubeQueue
import com.convx.music.ui.tv.TubioBridge
import com.music.innertube.YouTube
import com.music.innertube.models.WatchEndpoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

data class MenuAction(val label: String, val icon: TubioIcon, val checked: Boolean = false, val run: () -> Unit)

/** What floats above the current screen. Back closes it first. */
sealed interface Overlay {
    data class Menu(val title: String, val actions: List<MenuAction>) : Overlay
    data class NamePlaylist(val onName: (String) -> Unit) : Overlay
}

/** Logs the time from pressing OK on a song until its audio starts. */
private class StartTimer(private val player: Player, private val id: String) : Player.Listener {
    private val pressed = SystemClock.elapsedRealtime()

    override fun onEvents(player: Player, events: Player.Events) {
        if (player.isPlaying && player.currentMediaItem?.mediaId == id) {
            Log.i("TubioMusic", "audio start ${SystemClock.elapsedRealtime() - pressed} ms ($id)")
            this.player.removeListener(this)
        } else if (SystemClock.elapsedRealtime() - pressed > 60_000) {
            this.player.removeListener(this)
        }
    }
}

/** Everything a screen does with content: open it, play it, or offer its actions. */
class TubioActions(
    private val context: Context,
    private val scope: CoroutineScope,
    private val model: TubioViewModel,
    val repository: TubioRepository,
    private val database: MusicDatabase,
    connection: () -> PlayerConnection?,
) {
    private val boundConnection = connection
    private fun connection(): PlayerConnection? = if (repository.isCurrent()) boundConnection() else null
    var overlay by mutableStateOf<Overlay?>(null)
        private set

    private var openedFrom: String? = null

    fun closeOverlay() {
        if (overlay == null) return
        overlay = null
        model.top.focus.restore(openedFrom)
    }

    fun show(next: Overlay) {
        if (!repository.isCurrent()) return
        if (overlay == null) openedFrom = model.top.focus.lastKey
        overlay = next
    }

    private fun toast(text: String) {
        if (repository.isCurrent()) Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
    }

    private fun attempt(block: suspend () -> Unit) {
        scope.launch {
            if (!repository.isCurrent()) return@launch
            runCatching { block() }.onFailure {
                if (it is kotlinx.coroutines.CancellationException) throw it
                if (!repository.isCurrent()) return@launch
                Timber.w("Music action unavailable")
                toast("That didn't work. Check the connection and try again.")
            }
        }
    }

    /** OK on an item. Songs start a radio from the song; lists use [playList]. */
    fun open(item: MusicItem) {
        if (!repository.isCurrent()) return
        when (item.kind) {
            Kind.SONG, Kind.VIDEO -> item.song?.let(::playSong)
            Kind.ARTIST -> model.push(Screen.Artist(item.id))
            Kind.ALBUM -> model.push(Screen.Album(item.id))
            Kind.PLAYLIST -> model.push(
                when {
                    item.local -> Screen.LocalPlaylist(item.id, item.title)
                    item.account -> Screen.AccountPlaylist(item.id, item.title)
                    else -> Screen.Playlist(item.id)
                },
            )
        }
    }

    fun playSong(song: MediaMetadata) {
        val player = connection() ?: return
        if (player.mediaMetadata.value?.id == song.id) {
            player.play()
        } else {
            player.player.addListener(StartTimer(player.player, song.id))
            player.playQueue(YouTubeQueue(WatchEndpoint(videoId = song.id), song), force = true)
        }
        openPlayer()
    }

    /** Plays [tracks] as the queue, starting at [index]. */
    fun playList(title: String?, tracks: List<MusicItem>, index: Int = 0, shuffle: Boolean = false) {
        val player = connection() ?: return
        var songs = tracks.mapNotNull { it.song }
        if (songs.isEmpty()) return
        var start = tracks.getOrNull(index)?.song?.let(songs::indexOf)?.coerceAtLeast(0) ?: 0
        if (shuffle) {
            songs = songs.shuffled()
            start = 0
        }
        player.player.addListener(StartTimer(player.player, songs[start].id))
        player.playQueue(ListQueue(title, songs.map { it.toMediaItem() }, start), force = true)
        openPlayer()
    }

    fun openPlayer() {
        if (repository.isCurrent()) model.push(Screen.Player)
    }

    fun startRadio(song: MediaMetadata) {
        val player = connection() ?: return
        if (player.mediaMetadata.value?.id == song.id) {
            player.startRadioSeamlessly()
            toast("Radio started")
        } else {
            player.playQueue(YouTubeQueue.radio(song), force = true)
        }
        openPlayer()
    }

    /** Tubio's own TV sign-in (QR code and device code). */
    fun signIn() {
        val provider = repository.profile ?: return toast("Reopen Music to access your TV profile.")
        if (provider.isSignedIn()) toast("Signed in with your ${musicBrand(context)} profile") else provider.openSignIn(context)
    }

    /** Called when music mode comes back to the front, for example from signing in. */
    fun refreshAccount() {
        if (repository.isCurrent()) model.refresh("library") { repository.library() }
    }

    fun toggleLike(videoId: String, liked: Boolean) {
        if (!repository.isCurrent()) return
        connection()?.toggleLike()
        scope.launch { repository.likeOnAccount(videoId, !liked) }
    }

    fun watchVideo(videoId: String) {
        if (repository.isCurrent()) TubioBridge.openVideoInTubio(context, videoId)
    }

    /** Hold-OK menu. [queueIndex] is set for rows of the Up Next list. */
    fun menu(item: MusicItem, queueIndex: Int? = null) {
        val song = item.song
        val actions = buildList {
            if (song != null) {
                add(MenuAction("Play", TubioIcon.Play) {
                    if (queueIndex != null) connection()?.playQueueItem(queueIndex) else playSong(song)
                })
                add(MenuAction("Play next", TubioIcon.ListNext) {
                    connection()?.playNext(song.toMediaItem())
                    toast("Plays next")
                })
                add(MenuAction("Add to queue", TubioIcon.ListAdd) {
                    connection()?.addToQueue(song.toMediaItem())
                    toast("Added to queue")
                })
                if (queueIndex != null) {
                    add(MenuAction("Remove from queue", TubioIcon.Remove) { connection()?.removeQueueItem(queueIndex) })
                }
                add(MenuAction("Save to playlist", TubioIcon.Save) { saveToPlaylist(song) })
                add(MenuAction("Start radio", TubioIcon.Radio) { startRadio(song) })
                song.artists.firstOrNull { it.id != null }?.let { artist ->
                    add(MenuAction("Go to ${artist.name}", TubioIcon.Artist) { model.push(Screen.Artist(artist.id!!)) })
                }
                song.album?.let { album ->
                    add(MenuAction("Go to album", TubioIcon.Album) { model.push(Screen.Album(album.id)) })
                }
                if (!song.isLocalFile) add(MenuAction("Watch video in ${musicBrand(context)}", TubioIcon.Video) { watchVideo(song.id) })
            } else {
                add(MenuAction("Open", TubioIcon.Album) { open(item) })
                if (item.kind != Kind.ARTIST) {
                    add(MenuAction("Play", TubioIcon.Play) {
                        attempt { playList(item.title, repository.albumTracks(item)) }
                    })
                    add(MenuAction("Shuffle", TubioIcon.Shuffle) {
                        attempt { playList(item.title, repository.albumTracks(item), shuffle = true) }
                    })
                    add(MenuAction("Add to queue", TubioIcon.ListAdd) {
                        attempt {
                            val songs = repository.albumTracks(item).mapNotNull { it.song?.toMediaItem() }
                            connection()?.addToQueue(songs)
                            toast("Added to queue")
                        }
                    })
                } else {
                    add(MenuAction("Play", TubioIcon.Play) {
                        attempt { playList(item.title, repository.artist(item.id).topSongs) }
                    })
                }
            }
        }
        show(Overlay.Menu(item.title, actions))
    }

    fun saveToPlaylist(song: MediaMetadata) {
        attempt {
            val local = withContext(Dispatchers.IO) { database.playlistsByCreateDateAsc().first() }
                .filter { it.playlist.isEditable }
            val remote = if (repository.accountSyncAvailable && repository.signedIn) {
                repository.library().playlists.filter { it.editable && !it.local }
            } else {
                emptyList()
            }
            val actions = buildList {
                add(MenuAction("New playlist", TubioIcon.Plus) {
                    show(Overlay.NamePlaylist { name -> createPlaylist(name, song) })
                })
                remote.forEach { playlist ->
                    add(MenuAction(playlist.title, TubioIcon.Playlists) {
                        attempt {
                            if (playlist.account) {
                                repository.addToAccountPlaylist(playlist.id, song.id)
                            } else {
                                // Legacy web playlists are never an authority on embedded TV.
                                check(!repository.embedded && repository.isCurrent())
                                YouTube.addToPlaylist(playlist.id, song.id).getOrThrow()
                            }
                            toast("Saved to ${playlist.title}")
                        }
                    })
                }
                local.reversed().forEach { playlist ->
                    add(MenuAction(playlist.playlist.name, TubioIcon.Playlists) { addTo(playlist, song) })
                }
            }
            show(Overlay.Menu("Save to playlist", actions))
        }
    }

    private fun addTo(playlist: Playlist, song: MediaMetadata) {
        attempt {
            withContext(Dispatchers.IO) {
                if (database.checkInPlaylist(playlist.id, song.id) == 0) {
                    database.insert(song)
                    database.addSongToPlaylist(playlist, listOf(song.id))
                    if (!repository.embedded && repository.isCurrent()) {
                        playlist.playlist.browseId?.let { YouTube.addToPlaylist(it, song.id) }
                    }
                }
            }
            toast("Saved to ${playlist.playlist.name}")
        }
    }

    fun createPlaylist(name: String, song: MediaMetadata? = null) {
        attempt {
            val entity = PlaylistEntity(name = name, bookmarkedAt = java.time.LocalDateTime.now(), isLocal = true)
            val created = withContext(Dispatchers.IO) {
                database.insert(entity)
                database.playlist(entity.id).first()
            }
            if (!repository.isCurrent()) return@attempt
            if (song != null && created != null) addTo(created, song) else toast("Playlist created")
            model.refresh("library") { repository.library() }
        }
    }
}

val LocalTubioActions = staticCompositionLocalOf<TubioActions> { error("No TubioActions") }
