/**
 * Tubio Music (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.convx.music.ui.tubio

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/* ---------------------------------- Search ---------------------------------- */

fun LazyListScope.searchResults(
    model: TubioViewModel,
    actions: TubioActions,
    search: Load<SearchData>,
    chip: SearchChip,
) {
    val data = search.data
    if (data == null) {
        item("search-wait") { if (search.error != null) TubioStatus(search.error) else TubioSkeletonRow() }
        return
    }
    fun wants(target: SearchChip) = chip == SearchChip.ALL || chip == target
    fun shelf(target: SearchChip, key: String, title: String, items: List<MusicItem>) {
        if (wants(target) && items.isNotEmpty()) item(key) { ShelfRow("search/$key", Shelf(title, items)) }
    }

    item("chips") { Chips(model, data, chip) }
    shelf(SearchChip.ARTISTS, "artists", "Artists", data.artists)
    if (wants(SearchChip.SONGS) && data.songs.isNotEmpty()) {
        val songs = data.songs.take(if (chip == SearchChip.SONGS) 20 else 8)
        item("songs-title") { SectionTitle("Songs") }
        trackList("search/songs", songs) { song, _ -> song.song?.let(actions::playSong) }
        item("songs-gap") { Spacer(Modifier.height(26.dp)) }
    }
    shelf(SearchChip.ALBUMS, "albums", "Albums", data.albums)
    shelf(SearchChip.VIDEOS, "videos", "Music Videos", data.videos)
    shelf(SearchChip.PLAYLISTS, "playlists", "Playlists", data.playlists)
    if (data.songs.isEmpty() && data.artists.isEmpty() && data.albums.isEmpty() &&
        data.videos.isEmpty() && data.playlists.isEmpty()
    ) {
        item("none") { TubioStatus("No results for “${model.submittedQuery}”.") }
    }
}

@Composable
private fun Chips(model: TubioViewModel, data: SearchData, chip: SearchChip) {
    Row(
        Modifier.padding(start = PAGE_START, top = 4.dp, bottom = 20.dp).focusSection(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SearchChip.entries.forEach { entry ->
            val count = when (entry) {
                SearchChip.ALL -> null
                SearchChip.SONGS -> data.songs.size
                SearchChip.ARTISTS -> data.artists.size
                SearchChip.ALBUMS -> data.albums.size
                SearchChip.VIDEOS -> data.videos.size
                SearchChip.PLAYLISTS -> data.playlists.size
            }
            Chip(
                if (count == null) entry.label else "${entry.label} ($count)",
                selected = chip == entry,
                key = "chip/${entry.name}",
                isDefault = entry == SearchChip.ALL,
            ) { model.chip = entry }
        }
    }
}

@Composable
private fun Chip(label: String, selected: Boolean, key: String, isDefault: Boolean, onClick: () -> Unit) {
    val colors = LocalTubioColors.current
    var focused by remember { mutableStateOf(false) }
    androidx.compose.foundation.layout.Box(
        Modifier
            .tubioFocusable(radius = 16.dp, key = key, isDefault = isDefault, onFocus = { focused = it }, onClick = onClick)
            .height(32.dp)
            .clip(CircleShape)
            .background(
                when {
                    selected -> colors.pillWhite
                    focused -> Color(0x29FFFFFF)
                    else -> Color(0x14FFFFFF)
                },
            )
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        TText(
            label,
            tubioText(12.5f, FontWeight.Medium),
            color = if (selected) colors.onWhite else if (focused) colors.textPrimary else colors.textSecondary,
        )
    }
}

/* ---------------------------------- Library ---------------------------------- */

fun LazyListScope.libraryContent(model: TubioViewModel, actions: TubioActions, state: Load<LibraryData>) {
    val data = state.data
    if (data == null) {
        item("library-wait") {
            if (state.error != null) TubioStatus(state.error) else TubioStatus("Loading your Music library…", loading = true)
        }
        return
    }
    if (actions.repository.embedded) {
        item("profile-services") {
            TText(
                if (actions.repository.accountSyncAvailable) {
                    "Web history sync, Last.fm, ListenBrainz and Discord are off on this TV."
                } else {
                    "Likes, playlists, follows and history stay on this TV. Last.fm, ListenBrainz and Discord are off."
                },
                tubioText(13f),
                Modifier.padding(start = PAGE_START, end = PAGE_END, bottom = 14.dp),
                color = LocalTubioColors.current.textSecondary,
                maxLines = 2,
            )
        }
    }
    if (!data.signedIn) {
        item("sign-in") {
            HintStrip(
                if (actions.repository.embedded) "Link a TV profile with a QR code."
                else "Sign in with Google to sync your Liked Songs and YouTube playlists into ${musicBrand(LocalContext.current)} Music.",
                "Sign in",
            ) { actions.signIn() }
        }
    }
    if (data.liked.isNotEmpty()) {
        item("liked-title") { LikedHeader { actions.playList("Liked Songs", data.liked) } }
        trackList("lib/liked", data.liked.take(15)) { _, index -> actions.playList("Liked Songs", data.liked, index) }
        item("liked-gap") { Spacer(Modifier.height(26.dp)) }
    }
    item("playlists-title") {
        PlaylistsHeader { actions.show(Overlay.NamePlaylist { actions.createPlaylist(it) }) }
    }
    if (data.playlists.isEmpty()) {
        item("no-playlists") { TubioStatus("No playlists saved yet.") }
    } else {
        val rows = data.playlists.chunked(4)
        items(rows.size, key = { "playlists/$it" }) { index ->
            Row(
                Modifier.padding(start = PAGE_START, bottom = if (index == rows.lastIndex) 30.dp else 20.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                rows[index].forEach { PlaylistCard(it) { actions.open(it) } }
            }
        }
    }
    if (data.recent.isNotEmpty()) {
        item("recent") { ShelfRow("lib/recent", Shelf("Recently Played", data.recent)) }
    }
}

@Composable
private fun LikedHeader(onPlay: () -> Unit) {
    Row(
        Modifier.padding(start = PAGE_START, end = PAGE_END, bottom = 12.dp).fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TubioGlyph(TubioIcon.Heart, 18.dp, LocalTubioColors.current.textPrimary, filled = true)
        TText("Liked Songs", tubioText(19f, FontWeight.SemiBold, spacing = -0.3f), Modifier.weight(1f))
        TubioPill("Play Liked", icon = TubioIcon.Play, iconFilled = true, selected = true, height = 40.dp, key = "lib/play", onClick = onPlay)
    }
}

@Composable
private fun PlaylistsHeader(onNew: () -> Unit) {
    Row(
        Modifier.padding(start = PAGE_START, end = PAGE_END, bottom = 12.dp).fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TText("Your Playlists", tubioText(19f, FontWeight.SemiBold, spacing = -0.3f), Modifier.weight(1f))
        TubioPill("New playlist", icon = TubioIcon.Plus, key = "lib/new", onClick = onNew)
    }
}

@Composable
private fun PlaylistCard(item: MusicItem, onClick: () -> Unit) {
    val actions = LocalTubioActions.current
    var focused by remember { mutableStateOf(false) }
    Column(
        Modifier
            .width(248.dp)
            .tubioFocusable(
                radius = 12.dp,
                key = "lib/playlist/${item.id}",
                ring = false,
                scale = 1.05f,
                onFocus = { focused = it },
                onLongClick = { actions.menu(item) },
                onClick = onClick,
            ),
    ) {
        androidx.compose.foundation.layout.Box(Modifier.focusRing(focused, 12.dp, offset = 0.dp)) {
            TubioArt(item.thumb, 248.dp, 140.dp, placeholder = TubioIcon.Queue)
        }
        Spacer(Modifier.height(8.dp))
        TText(item.title, tubioText(14f, FontWeight.Medium))
        TText(item.subtitle, tubioText(12.5f), color = LocalTubioColors.current.textSecondary)
    }
}

/* ---------------------------------- Stats ---------------------------------- */

fun LazyListScope.statsContent(actions: TubioActions, state: Load<StatsData>) {
    val data = state.data
    if (data == null) {
        item("stats-wait") {
            if (state.error != null) TubioStatus(state.error) else TubioStatus("Loading…", loading = true)
        }
        return
    }
    if (data.totalPlays == 0) {
        item("stats-none") {
            TubioStatus("Play music in ${musicBrand(LocalContext.current)} Music to see your listening time, top songs, and top artists.")
        }
        return
    }
    item("summary") {
        Row(
            Modifier.padding(start = PAGE_START, top = 4.dp, bottom = 28.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            StatCard("Tracks Played", data.totalPlays.toString())
            StatCard("Listening Time", listeningTime(data.totalSeconds))
            StatCard("Top Artist", data.topArtists.firstOrNull()?.title ?: "—")
        }
    }
    if (data.topArtists.isNotEmpty()) {
        item("top-artists") { ShelfRow("stats/artists", Shelf("Top Artists", data.topArtists)) }
    }
    if (data.topSongs.isNotEmpty()) {
        item("top-songs-title") { SectionTitle("Most Played Songs") }
        trackList("stats/songs", data.topSongs) { _, index -> actions.playList("Most Played", data.topSongs, index) }
    }
}

private fun listeningTime(seconds: Long): String = when {
    seconds < 60 -> "${seconds}s"
    seconds < 3600 -> "${seconds / 60}m"
    seconds % 3600 < 60 -> "${seconds / 3600}h"
    else -> "${seconds / 3600}h ${(seconds % 3600) / 60}m"
}

@Composable
private fun StatCard(label: String, value: String) {
    Column(
        Modifier.width(337.dp).glass(RoundedCornerShape(16.dp)).padding(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        TText(label.uppercase(), tubioText(12f, FontWeight.SemiBold, spacing = 0.7f), color = LocalTubioColors.current.textSecondary)
        TText(value, tubioText(26f, FontWeight.SemiBold, spacing = -0.5f))
    }
}
