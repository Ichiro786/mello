/**
 * Tubio Music (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.convx.music.ui.tubio

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp

private const val SEARCH_HINT = "Search songs, artists, albums, playlists…"

/** The hub: header (title, search, tabs) scrolling away over the selected section. */
@Composable
fun HubScreen(model: TubioViewModel) {
    val actions = LocalTubioActions.current
    val repository = actions.repository
    val home = model.page("home") { repository.home() }.value
    val query = model.submittedQuery
    val search = query?.let { model.page("search/$it") { repository.search(it) }.value }
    // Read here so each section can hand the list its own lazy rows.
    val tab = model.tab.takeIf { query == null }
    val explore = if (tab == HubTab.EXPLORE) model.page("explore") { repository.explore() }.value else null
    val library = if (tab == HubTab.LIBRARY) model.page("library") { repository.library() }.value else null
    val stats = if (tab == HubTab.STATS) model.page("stats") { repository.stats() }.value else null

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 90.dp),
    ) {
        item("header") {
            val art = remember(home.data) {
                home.data?.let { data ->
                    data.quickPicks.firstOrNull { !it.thumb.isNullOrBlank() }?.thumb
                        ?: data.shelves.firstNotNullOfOrNull { shelf ->
                            shelf.items.firstOrNull { !it.thumb.isNullOrBlank() }?.thumb
                        }
                }
            }
            HubHeader(model, art, searching = search?.loading == true)
        }
        if (search != null) searchResults(model, actions, search, model.chip)
        if (tab == HubTab.HOME) homeContent(actions, home)
        if (explore != null) exploreContent(model, actions, explore)
        if (library != null) libraryContent(model, actions, library)
        if (stats != null) statsContent(actions, stats)
    }
}

@Composable
private fun HubHeader(model: TubioViewModel, art: String?, searching: Boolean) {
    val colors = LocalTubioColors.current
    val actions = LocalTubioActions.current
    Box(Modifier.fillMaxWidth().height(240.dp)) {
        TubioBackdrop(
            art,
            alpha = 0.36f,
            scrim = listOf(colors.canvas.copy(alpha = 0.25f), colors.canvas),
            modifier = Modifier.matchParentSize(),
        )
        Column(Modifier.padding(start = PAGE_START, top = 47.dp)) {
            TText("${musicBrand(LocalContext.current).uppercase()} MUSIC", tubioText(12f, FontWeight.SemiBold, spacing = 0.7f), color = colors.textSecondary)
            Spacer(Modifier.height(8.dp))
            TText(model.tab.title, tubioText(38f, FontWeight.SemiBold, spacing = -0.9f))
            Spacer(Modifier.height(17.dp))
            Row(Modifier.focusSection(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HubTab.entries.forEach { tab ->
                    TubioPill(
                        tab.label,
                        icon = tab.icon,
                        selected = model.tab == tab && model.submittedQuery == null,
                        key = "tab/${tab.name}",
                    ) {
                        model.selectTab(tab)
                        // Library and stats change while you listen.
                        if (tab == HubTab.LIBRARY) model.refresh("library") { actions.repository.library() }
                        if (tab == HubTab.STATS) model.refresh("stats") { actions.repository.stats() }
                    }
                }
            }
        }
        SearchField(
            model,
            searching,
            Modifier.align(Alignment.TopEnd).padding(end = PAGE_END).offset(y = 72.dp),
        )
    }
}

/** A pill until OK is pressed; then a text field with the TV keyboard. */
@Composable
private fun SearchField(model: TubioViewModel, searching: Boolean, modifier: Modifier) {
    val colors = LocalTubioColors.current
    val memory = LocalFocusMemory.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val field = remember { FocusRequester() }
    var editing by remember { mutableStateOf(false) }

    LaunchedEffect(model.editSearch) {
        if (model.editSearch) {
            model.editSearch = false
            editing = true
        }
    }

    val shape = CircleShape
    val body: @Composable (Modifier) -> Unit = { outer ->
        Row(
            outer.width(360.dp).height(40.dp).glass(shape).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            TubioGlyph(TubioIcon.Search, 15.dp, colors.textSecondary)
            Box(Modifier.weight(1f)) {
                if (editing) {
                    BasicTextField(
                        value = model.query,
                        onValueChange = { model.query = it },
                        singleLine = true,
                        textStyle = tubioText(13.5f).copy(color = colors.textPrimary),
                        cursorBrush = SolidColor(Color.White),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = {
                            keyboard?.hide()
                            editing = false
                            model.submitSearch()
                            // Let the first result take focus.
                            memory.touched = false
                            memory.restore()
                        }),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(field)
                            .onPreviewKeyEvent {
                                if (it.type == KeyEventType.KeyDown && it.key == Key.DirectionDown) {
                                    editing = false
                                    focusManager.moveFocus(FocusDirection.Down)
                                    true
                                } else {
                                    false
                                }
                            },
                    )
                }
                if (model.query.isEmpty()) TText(SEARCH_HINT, tubioText(13.5f), color = colors.textSecondary)
                if (!editing && model.query.isNotEmpty()) TText(model.query, tubioText(13.5f))
            }
            if (searching) TubioSpinner(15.dp)
        }
    }

    if (editing) {
        body(modifier.focusRing(true, 20.dp))
        LaunchedEffect(Unit) {
            withFrameNanos { }
            runCatching { field.requestFocus() }
            keyboard?.show()
        }
    } else {
        body(modifier.tubioFocusable(radius = 20.dp, key = "search", scale = 1.02f) { editing = true })
    }
}

private fun LazyListScope.homeContent(actions: TubioActions, home: Load<HomeData>) {
    val data = home.data
    if (data == null) {
        if (home.error != null) {
            item("home-error") { TubioStatus(home.error) }
        } else {
            item("home-loading") { TubioSkeletonRow() }
        }
        return
    }
    if (data.quickPicks.isNotEmpty()) {
        item("picks-title") { SectionTitle("Quick Picks") }
        val rows = data.quickPicks.chunked(3)
        items(rows.size, key = { "picks/$it" }) { rowIndex ->
            // Three equal columns across the 1040dp content width, 10dp apart.
            Row(
                Modifier.padding(start = PAGE_START, bottom = if (rowIndex == rows.lastIndex) 30.dp else 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                rows[rowIndex].forEachIndexed { column, item ->
                    QuickTile(item, 340.dp, "picks/${item.id}", isDefault = rowIndex == 0 && column == 0) {
                        item.song?.let(actions::playSong)
                    }
                }
            }
        }
    }
    items(data.shelves.size, key = { "shelf/$it" }) { index ->
        ShelfRow("home/${data.shelves[index].title}", data.shelves[index], defaultFirst = data.quickPicks.isEmpty() && index == 0)
    }
}

private fun LazyListScope.exploreContent(model: TubioViewModel, actions: TubioActions, state: Load<ExploreData>) {
    val data = state.data
    if (data == null) {
        item("explore-wait") { if (state.error != null) TubioStatus(state.error) else TubioSkeletonRow() }
        return
    }
    if (data.moods.isNotEmpty()) {
        item("moods-title") { SectionTitle("Moods & Genres") }
        val rows = data.moods.chunked(5)
        items(rows.size, key = { "moods/$it" }) { index ->
            Row(
                Modifier.padding(start = PAGE_START, bottom = if (index == rows.lastIndex) 30.dp else 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                rows[index].forEach { mood ->
                    MoodTile(mood) { model.push(Screen.MoodPage(mood.title, mood.browseId, mood.params)) }
                }
            }
        }
    }
    if (data.newReleases.isNotEmpty()) {
        item("new") { ShelfRow("explore/new", Shelf("New Albums & Singles", data.newReleases)) }
    }
    if (data.trending.isNotEmpty()) {
        item("trending-title") { SectionTitle("Charts & Trending") }
        trackList("explore/trending", data.trending) { _, index -> actions.playList("Charts", data.trending, index) }
        item("trending-gap") { Spacer(Modifier.height(26.dp)) }
    }
    if (data.newVideos.isNotEmpty()) {
        item("videos") { ShelfRow("explore/videos", Shelf("New Music Videos", data.newVideos)) }
    }
}

@Composable
private fun MoodTile(mood: Mood, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    val stripe = Color(mood.color or 0xFF000000L)
    Box(
        Modifier
            .width(200.dp)
            .tubioFocusable(radius = 12.dp, key = "mood/${mood.title}", scale = 1.05f, onClick = onClick)
            .height(46.dp)
            .glass(shape)
            .drawBehind { drawRect(stripe, size = Size(4.dp.toPx(), size.height)) }
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        TText(mood.title, tubioText(13.5f, FontWeight.Medium))
    }
}

/** Dim strip used for sign-in hints. */
@Composable
fun HintStrip(text: String, action: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier
            .padding(start = PAGE_START, end = PAGE_END, bottom = 22.dp)
            .fillMaxWidth()
            .clip(shape)
            .background(Color(0x14FFFFFF))
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // The button comes first so Down from the tabs lands on it.
        TubioPill(action, icon = TubioIcon.SignIn, key = "hint/$action", onClick = onClick)
        TText(text, tubioText(13f), Modifier.weight(1f), color = LocalTubioColors.current.textSecondary, maxLines = 2)
    }
}
