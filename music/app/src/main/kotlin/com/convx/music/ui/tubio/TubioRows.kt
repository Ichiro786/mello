/**
 * Tubio Music (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.convx.music.ui.tubio

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** A group the D-pad returns to at the item it left. */
@OptIn(ExperimentalComposeUiApi::class)
fun Modifier.focusSection(): Modifier = focusRestorer().focusGroup()

@Composable
fun SectionTitle(title: String, modifier: Modifier = Modifier) {
    TText(
        title,
        tubioText(19f, FontWeight.SemiBold, spacing = -0.3f),
        modifier = modifier.padding(start = PAGE_START, end = PAGE_END, bottom = 12.dp),
    )
}

/** One card of the Quick Picks grid. */
@Composable
fun QuickTile(item: MusicItem, width: Dp, key: String, isDefault: Boolean, onClick: () -> Unit) {
    val actions = LocalTubioActions.current
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier
            .width(width)
            .tubioFocusable(
                radius = 14.dp,
                key = key,
                isDefault = isDefault,
                scale = 1.04f,
                onLongClick = { actions.menu(item) },
                onClick = onClick,
            )
            .height(65.dp)
            .glass(shape)
            .padding(horizontal = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        TubioArt(item.thumb, 48.dp, radius = 9.dp)
        Column(Modifier.weight(1f)) {
            TText(item.title, tubioText(14f, FontWeight.Medium))
            TText(item.subtitle, tubioText(12.5f), color = LocalTubioColors.current.textSecondary)
        }
    }
}

/** A numbered song row. */
@Composable
fun TrackRow(item: MusicItem, number: Int, key: String, isDefault: Boolean = false, onClick: () -> Unit) {
    val actions = LocalTubioActions.current
    val colors = LocalTubioColors.current
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier
            .padding(start = PAGE_START, end = PAGE_END, bottom = 4.dp)
            .fillMaxWidth()
            .tubioFocusable(
                radius = 12.dp,
                key = key,
                isDefault = isDefault,
                scale = 1.01f,
                ringOffset = 0.dp,
                onFocus = { focused = it },
                onLongClick = { actions.menu(item) },
                onClick = onClick,
            )
            .clip(shape)
            .background(if (focused) Color(0x24FFFFFF) else Color.Transparent)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        TText(number.toString(), tubioText(13f), modifier = Modifier.width(22.dp), color = colors.textMuted)
        TubioArt(item.thumb, 44.dp, radius = 8.dp)
        Column(Modifier.weight(1f)) {
            TText(item.title, tubioText(14f, FontWeight.Medium))
            TText(item.subtitle, tubioText(12.5f), color = colors.textSecondary)
        }
        item.durationText?.let { TText(it, tubioText(12f), color = colors.textSecondary) }
        TubioGlyph(TubioIcon.Play, 16.dp, colors.textSecondary)
    }
}

fun LazyListScope.trackList(
    section: String,
    tracks: List<MusicItem>,
    defaultFirst: Boolean = false,
    onPlay: (MusicItem, Int) -> Unit,
) {
    items(tracks.size, key = { "$section/$it/${tracks[it].id}" }) { index ->
        val item = tracks[index]
        TrackRow(item, index + 1, "$section/$index/${item.id}", defaultFirst && index == 0) { onPlay(item, index) }
    }
}

/** Square (or 16:9 for videos) card; artists are round and centred. */
@Composable
fun MusicCard(item: MusicItem, wide: Boolean, key: String, isDefault: Boolean = false, onClick: () -> Unit) {
    val actions = LocalTubioActions.current
    val colors = LocalTubioColors.current
    var focused by remember { mutableStateOf(false) }
    val artist = item.kind == Kind.ARTIST
    val width = when {
        wide -> 264.dp
        artist -> 152.dp
        else -> 176.dp
    }
    val artWidth = if (artist) 124.dp else width
    val artHeight = if (wide) 148.dp else artWidth
    val radius = if (artist) 62.dp else 12.dp
    Column(
        Modifier
            .width(width)
            .tubioFocusable(
                radius = radius,
                key = key,
                isDefault = isDefault,
                ring = false,
                onFocus = { focused = it },
                onLongClick = { actions.menu(item) },
                onClick = onClick,
            ),
        horizontalAlignment = if (artist) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        Box(Modifier.focusRing(focused, radius, offset = 0.dp)) {
            TubioArt(
                item.thumb,
                artWidth,
                artHeight,
                radius = radius,
                placeholder = if (artist) TubioIcon.Artist else TubioIcon.Music,
            )
        }
        Spacer(Modifier.height(9.dp))
        val align = if (artist) TextAlign.Center else null
        TText(item.title, tubioText(14f, FontWeight.Medium), align = align)
        if (item.subtitle.isNotEmpty()) {
            TText(item.subtitle, tubioText(12.5f), color = colors.textSecondary, align = align)
        }
    }
}

/** A titled horizontal row. Focus returns to the card it left. */
@Composable
fun ShelfRow(section: String, shelf: Shelf, defaultFirst: Boolean = false, title: Boolean = true) {
    val actions = LocalTubioActions.current
    val wide = shelf.title.contains("video", true) || shelf.title.contains("live performance", true)
    Column(Modifier.padding(bottom = 20.dp)) {
        if (title) SectionTitle(shelf.title)
        LazyRow(
            modifier = Modifier.fillMaxWidth().focusSection(),
            contentPadding = PaddingValues(start = PAGE_START, end = PAGE_END, top = 6.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            itemsIndexed(shelf.items, key = { index, item -> "$index/${item.id}" }) { index, item ->
                MusicCard(item, wide && item.isTrack, "$section/$index/${item.id}", defaultFirst && index == 0) {
                    actions.open(item)
                }
            }
        }
    }
}
