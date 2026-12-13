/**
 * Tubio Music (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.convx.music.ui.tubio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** Blurred banner, back pill, cover and actions shared by artist, album and playlist pages. */
@Composable
private fun DetailHero(
    art: String?,
    roundArt: Boolean,
    onBack: () -> Unit,
    meta: @Composable ColumnScope.() -> Unit,
) {
    val colors = LocalTubioColors.current
    Box(Modifier.fillMaxWidth()) {
        TubioBackdrop(
            art,
            alpha = 0.36f,
            scrim = listOf(colors.canvas.copy(alpha = 0.3f), colors.canvas),
            modifier = Modifier.matchParentSize(),
        )
        Column(Modifier.padding(start = PAGE_START, end = PAGE_END, top = 40.dp, bottom = 28.dp)) {
            TubioPill("Back", icon = TubioIcon.Back, key = "back", onClick = onBack)
            if (art != null) {
                Spacer(Modifier.height(24.dp))
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    TubioArt(art, 168.dp, radius = if (roundArt) 84.dp else 14.dp)
                    Column(Modifier.weight(1f), content = meta)
                }
            }
        }
    }
}

@Composable
private fun DetailActions(tracks: List<MusicItem>, title: String, playLabel: String, extra: @Composable () -> Unit = {}) {
    val actions = LocalTubioActions.current
    Row(
        Modifier.focusSection(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (tracks.isNotEmpty()) {
            TubioPill(
                playLabel,
                icon = TubioIcon.Play,
                iconFilled = true,
                selected = true,
                height = 46.dp,
                padding = 26.dp,
                textSize = 15f,
                key = "play",
                isDefault = true,
            ) { actions.playList(title, tracks) }
        }
        if (tracks.size > 1) {
            TubioPill("Shuffle", icon = TubioIcon.Shuffle, height = 40.dp, padding = 18.dp, key = "shuffle") {
                actions.playList(title, tracks, shuffle = true)
            }
        }
        extra()
    }
}

@Composable
private fun <T : Any> DetailPage(
    state: Load<T>,
    onBack: () -> Unit,
    content: @Composable (T) -> Unit,
) {
    val data = state.data
    if (data == null) {
        Column(Modifier.padding(start = PAGE_START, top = 40.dp)) {
            TubioPill("Back", icon = TubioIcon.Back, key = "back", onClick = onBack)
            Row(
                Modifier.padding(top = 24.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (state.error == null) TubioSpinner()
                TText(state.error ?: "Loading…", tubioText(14f), color = LocalTubioColors.current.textSecondary, maxLines = 3)
            }
        }
    } else {
        content(data)
    }
}

@Composable
fun ArtistScreen(model: TubioViewModel, id: String, onBack: () -> Unit) {
    val actions = LocalTubioActions.current
    val colors = LocalTubioColors.current
    val scope = rememberCoroutineScope()
    val state = model.page("artist/$id") { actions.repository.artist(id) }.value
    var subscribed by remember(id) { mutableStateOf(false) }
    LaunchedEffect(id) { subscribed = actions.repository.isSubscribed(id) }

    DetailPage(state, onBack) { artist ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 90.dp)) {
            item("hero") {
                DetailHero(artist.avatar, roundArt = true, onBack) {
                    artist.eyebrow?.let {
                        TText(it.uppercase(), tubioText(12f, FontWeight.SemiBold, spacing = 0.7f), color = colors.textSecondary)
                        Spacer(Modifier.height(6.dp))
                    }
                    TText(artist.name, tubioText(36f, FontWeight.SemiBold))
                    Spacer(Modifier.height(10.dp))
                    artist.description?.let {
                        TText(it, tubioText(13f), color = colors.textSecondary, maxLines = 2)
                        Spacer(Modifier.height(14.dp))
                    }
                    DetailActions(artist.topSongs, artist.name, "Play") {
                        TubioPill(
                            if (subscribed) "Subscribed" else "Subscribe",
                            selected = !subscribed,
                            height = 40.dp,
                            padding = 20.dp,
                            key = "subscribe",
                        ) {
                            scope.launch { runCatching { subscribed = actions.repository.toggleSubscribe(artist) } }
                        }
                    }
                }
            }
            if (artist.topSongs.isNotEmpty()) {
                item("songs-title") { SectionTitle("Top Songs") }
                trackList("artist/songs", artist.topSongs) { _, index -> actions.playList(artist.name, artist.topSongs, index) }
                item("songs-gap") { Spacer(Modifier.height(26.dp)) }
            }
            items(artist.shelves.size, key = { "shelf/$it" }) { index ->
                ShelfRow("artist/${artist.shelves[index].title}", artist.shelves[index])
            }
        }
    }
}

/** Album, YouTube playlist or local playlist. */
@Composable
fun CollectionScreen(model: TubioViewModel, key: String, load: suspend () -> CollectionData, onBack: () -> Unit) {
    val actions = LocalTubioActions.current
    val colors = LocalTubioColors.current
    val state = model.page(key) { load() }.value

    DetailPage(state, onBack) { data ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 90.dp)) {
            item("hero") {
                DetailHero(data.thumb, roundArt = false, onBack) {
                    TText(data.eyebrow.uppercase(), tubioText(12f, FontWeight.SemiBold, spacing = 0.7f), color = colors.textSecondary)
                    Spacer(Modifier.height(6.dp))
                    TText(data.title, tubioText(36f, FontWeight.SemiBold), maxLines = 2)
                    Spacer(Modifier.height(6.dp))
                    val line = listOfNotNull(data.artistName, data.year).joinToString(" · ")
                    if (line.isNotEmpty()) TText(line, tubioText(14f), color = colors.textSecondary)
                    Spacer(Modifier.height(16.dp))
                    DetailActions(data.tracks, data.title, "Play All") {
                        data.artistId?.let { artistId ->
                            TubioPill("Go to artist", icon = TubioIcon.Artist, height = 40.dp, padding = 18.dp, key = "artist") {
                                model.push(Screen.Artist(artistId))
                            }
                        }
                    }
                }
            }
            if (data.tracks.isEmpty()) {
                item("empty") { TubioStatus("No songs here yet.") }
            }
            trackList("tracks", data.tracks) { _, index -> actions.playList(data.title, data.tracks, index) }
        }
    }
}

@Composable
fun MoodScreen(model: TubioViewModel, screen: Screen.MoodPage, onBack: () -> Unit) {
    val actions = LocalTubioActions.current
    val state = model.page("mood/${screen.browseId}/${screen.params}") {
        actions.repository.mood(screen.browseId, screen.params)
    }.value

    DetailPage(state, onBack) { shelves ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 40.dp, bottom = 90.dp)) {
            item("head") {
                Column(Modifier.padding(start = PAGE_START, bottom = 28.dp)) {
                    TubioPill("Back", icon = TubioIcon.Back, key = "back", onClick = onBack)
                    Spacer(Modifier.height(18.dp))
                    TText(screen.title, tubioText(36f, FontWeight.SemiBold), Modifier.width(800.dp))
                }
            }
            items(shelves.size, key = { "shelf/$it" }) { index ->
                ShelfRow("mood/${shelves[index].title}", shelves[index], defaultFirst = index == 0)
            }
        }
    }
}
