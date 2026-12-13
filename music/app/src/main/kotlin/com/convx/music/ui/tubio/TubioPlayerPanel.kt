/**
 * Tubio Music (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.convx.music.ui.tubio

import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.convx.music.constants.DataSaverEnabledKey
import com.convx.music.db.entities.LyricsEntity
import com.convx.music.extensions.metadata
import com.convx.music.lyrics.LyricsEntry
import com.convx.music.lyrics.LyricsUtils
import com.convx.music.models.MediaMetadata
import com.convx.music.playback.PlayerConnection
import com.convx.music.utils.dataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.map
import java.util.Date

@Composable
private fun QueueClock() {
    val context = LocalContext.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000 - System.currentTimeMillis() % 60_000)
            now = System.currentTimeMillis()
        }
    }
    TText(DateFormat.getTimeFormat(context).format(Date(now)), tubioText(17f, FontWeight.Medium),
        color = PlayerInk.secondary)
}

/** The currently playing item stays pinned while the upcoming tracks scroll. */
@Composable
internal fun PlayerQueue(
    connection: PlayerConnection,
    controls: FocusRequester,
    currentRow: FocusRequester,
    modifier: Modifier,
) {
    val actions = LocalTubioActions.current
    val windows by connection.queueWindows.collectAsState()
    val current by connection.currentWindowIndex.collectAsState()
    val title by connection.queueTitle.collectAsState()
    val song by connection.mediaMetadata.collectAsState()
    val playing by connection.isPlaying.collectAsState()
    // Each queue emission is a fresh list. Keep a view, not a copy of every remaining track.
    val upcoming = remember(windows, current) {
        windows.subList((current + 1).coerceIn(0, windows.size), windows.size)
    }
    val list = rememberLazyListState()
    LaunchedEffect(current, song?.id) {
        list.scrollToItem(0)
    }
    Column(modifier.padding(top = 15.dp, bottom = 70.dp)) {
        Box(Modifier.align(Alignment.End)) { QueueClock() }
        Row(
            Modifier.fillMaxWidth().padding(start = 10.dp, top = 8.dp, end = 10.dp, bottom = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            TText("Queue", tubioText(23f, FontWeight.Bold), color = PlayerInk.primary)
            title?.takeIf { it.isNotBlank() }?.let {
                TText("From “$it”", tubioText(14f), Modifier.weight(1f), PlayerInk.secondary)
            }
        }
        song?.let { item ->
            QueueRow(
                item, "pl/current", controls, currentRow, playing = playing,
                onLongClick = { actions.menu(item.toItem()) },
                onClick = { connection.togglePlayPause() },
            )
        }
        LazyColumn(
            modifier = Modifier.heightIn(max = 340.dp).fillMaxWidth(),
            contentPadding = PaddingValues(vertical = 3.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp), state = list,
        ) {
            itemsIndexed(upcoming, key = { _, window -> "${window.firstPeriodIndex}:${window.mediaItem.mediaId}" }) { _, window ->
                val item = window.mediaItem.metadata ?: return@itemsIndexed
                // The list is in shuffle order. Do not pass the *visual* index to Media3.
                val queueIndex = window.firstPeriodIndex
                QueueRow(
                    item, "queue/$queueIndex/${item.id}", controls,
                    onLongClick = { actions.menu(item.toItem(), queueIndex) },
                    onClick = {
                        currentRow.requestFocus()
                        connection.playQueueItem(queueIndex)
                    },
                )
            }
        }
        Spacer(Modifier.weight(1f))
        val artists = remember(upcoming) {
            upcoming.asSequence().mapNotNull { it.mediaItem.metadata?.artistLine()?.takeIf(String::isNotBlank) }
                .distinct().take(3).toList()
        }
        Column(Modifier.padding(horizontal = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val radio = title?.contains("radio", ignoreCase = true) == true
            TText(if (radio) "UP NEXT FROM RADIO" else "UP NEXT",
                tubioText(15f, FontWeight.Bold, .6f), color = PlayerInk.accent)
            TText(if (artists.isEmpty()) "Nothing queued yet." else artists.joinToString(),
                tubioText(15f), color = PlayerInk.secondary, maxLines = 2)
        }
    }
}

@Composable
private fun QueueRow(
    item: MediaMetadata,
    id: String,
    controls: FocusRequester,
    currentRow: FocusRequester? = null,
    playing: Boolean = false,
    onLongClick: () -> Unit,
    onClick: () -> Unit,
) {
    val selected = currentRow != null
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier.fillMaxWidth().focusProperties { left = controls }
            .tubioFocusable(
                radius = 16.dp, key = id, requester = currentRow, scale = 1f, ring = false,
                onFocus = { focused = it }, onLongClick = onLongClick, onClick = onClick,
            )
            .focusRing(focused, 16.dp, (-3).dp, PlayerInk.focus)
            .clip(shape)
            .background(if (selected || focused) PlayerInk.selected else Color.Transparent)
            .padding(horizontal = 11.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        TubioArt(item.thumbnailUrl, 48.dp, radius = 12.dp)
        Column(Modifier.weight(1f)) {
            TText(item.title, tubioText(16f, if (selected) FontWeight.Bold else FontWeight.Medium),
                color = PlayerInk.primary)
            TText(item.artistLine(), tubioText(14f), color = PlayerInk.secondary)
        }
        if (selected && playing) {
            Canvas(Modifier.size(14.dp)) {
                for (index in 0..2) {
                    val x = size.width * (index + 0.5f) / 3f
                    drawLine(PlayerInk.coral, Offset(x, size.height * (if (index == 1) .05f else .4f)),
                        Offset(x, size.height), 2.5.dp.toPx(), StrokeCap.Round)
                }
            }
        } else if (selected) {
            TubioGlyph(TubioIcon.Pause, 14.dp, PlayerInk.coral, filled = true, stroke = 0f)
        } else if (item.duration > 0) {
            TText(formatClock(item.duration.toLong()), tubioText(14f), color = PlayerInk.secondary)
        }
    }
}

@Composable
internal fun PlayerLyrics(
    connection: PlayerConnection,
    song: MediaMetadata,
    showControls: () -> Unit,
    showQueue: () -> Unit,
) {
    val context = LocalContext.current
    val dataSaver by remember(context) { context.dataStore.data.map { it[DataSaverEnabledKey] == true } }
        .collectAsState(initial = false)
    val entity by connection.currentLyrics.collectAsState(initial = null)
    val text = remember(entity, song.id) { entity?.takeIf { it.id == song.id }?.lyrics?.trim() }
    // Rich LRC regex parsing and per-word timing can delay the first focus frame on ARMv7.
    val timed = text?.startsWith("[") == true
    var parsed by remember(text) { mutableStateOf<List<LyricsEntry>?>(null) }
    LaunchedEffect(text) {
        val source = text ?: return@LaunchedEffect
        if (timed) parsed = withContext(Dispatchers.Default) {
            LyricsUtils.parseLyrics(source).filter { it.text.isNotBlank() && !it.isBackground }
        }
    }
    val synced = parsed.orEmpty()
    var browsing by remember(song.id) { mutableStateOf(false) }
    val body = remember { FocusRequester() }
    val header = remember { FocusRequester() }

    Column(Modifier.fillMaxSize().padding(start = 117.dp, end = 63.dp, top = 37.dp, bottom = 48.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TubioArt(song.thumbnailUrl, 64.dp, radius = 16.dp)
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                TText(song.title, tubioText(23f, FontWeight.Bold), color = PlayerInk.primary)
                TText(song.artistLine(), tubioText(16f), color = PlayerInk.secondary)
            }
            PlayerButton("lyrics/follow", "Follow lyrics", TubioIcon.Playlists, label = "Lyrics", size = 38,
                requester = header, modifier = Modifier.focusProperties { down = body }) { body.requestFocus() }
            Spacer(Modifier.width(8.dp))
            PlayerButton("lyrics/queue", "Queue", TubioIcon.Queue, label = "Queue", size = 38,
                modifier = Modifier.focusProperties { down = body }, onClick = showQueue)
        }
        Spacer(Modifier.height(42.dp))
        Box(Modifier.fillMaxWidth().weight(1f)) {
            val plain = when {
                text == null && dataSaver -> "Lyrics unavailable while Data Saver is on."
                text == null || (timed && parsed == null) -> "Looking for lyrics…"
                text == LyricsEntity.LYRICS_NOT_FOUND || text.isBlank() -> "No lyrics available for this track."
                else -> text
            }
            key(song.id) {
                LyricsBody(connection, song.id, synced, plain, body, header, showControls) { browsing = it }
            }
        }
        Spacer(Modifier.height(32.dp))
        PlayerTimeline(connection, song, compact = true, okLabel = if (browsing) "Seek to line" else "Show controls")
    }
}

/**
 * One remote focus target for the viewport. Auto-follow must never send the key focus off-screen.
 * Down browses the lines; OK seeks a timed selection, otherwise it restores transport controls.
 */
@Composable
private fun LyricsBody(
    connection: PlayerConnection,
    songId: String,
    lines: List<LyricsEntry>,
    plain: String,
    body: FocusRequester,
    header: FocusRequester,
    showControls: () -> Unit,
    onBrowsing: (Boolean) -> Unit,
) {
    val list = rememberLazyListState()
    val texts = remember(lines, plain) { if (lines.isNotEmpty()) lines.map { it.text } else plain.lines() }
    var active by remember(lines) { mutableIntStateOf(-1) }
    var selected by remember(texts) { mutableIntStateOf(-1) }
    LaunchedEffect(selected, texts) { onBrowsing(selected >= 0 && lines.isNotEmpty()) }
    val lead = with(LocalDensity.current) { 139.dp.roundToPx() }
    LaunchedEffect(connection, lines, songId) {
        if (lines.isNotEmpty()) {
            connection.playbackSnapshot.collect { snapshot ->
                if (snapshot.track?.id == songId) {
                    active = LyricsUtils.findCurrentLineIndex(lines, snapshot.positionMs)
                }
            }
        }
    }
    val target = (if (selected >= 0) selected else active).coerceAtLeast(0)
    LaunchedEffect(target, texts, lead) {
        when {
            target == 0 -> list.scrollToItem(0)
            // Do not animate through an entire song on open or after a seek.
            kotlin.math.abs(target - list.firstVisibleItemIndex) > 6 -> list.scrollToItem(target, -lead)
            else -> list.animateScrollToItem(target, -lead)
        }
    }
    LazyColumn(
        Modifier.fillMaxSize()
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.DirectionDown -> {
                        selected = if (selected < 0) active.coerceAtLeast(0) else minOf(texts.lastIndex, selected + 1)
                        true
                    }
                    Key.DirectionUp -> {
                        if (selected > 0) {
                            selected--
                        } else {
                            selected = -1
                            header.requestFocus()
                        }
                        true
                    }
                    Key.DirectionRight -> {
                        selected = -1
                        header.requestFocus()
                        true
                    }
                    Key.DirectionLeft -> if (selected >= 0) {
                        selected = -1
                        true
                    } else false
                    else -> false
                }
            }
            .tubioFocusable(
                radius = 12.dp, key = "lyrics/body", requester = body, isDefault = true,
                scale = 1f, ring = false,
            ) {
                val line = lines.getOrNull(selected)
                if (line == null) {
                    showControls()
                } else {
                    connection.seekTo(line.time)
                    connection.play()
                    selected = -1
                }
            },
        state = list, contentPadding = PaddingValues(bottom = 285.dp),
        verticalArrangement = Arrangement.spacedBy(17.dp),
    ) {
        itemsIndexed(texts) { index, line ->
            val isActive = index == active
            val tint = when {
                index == selected || isActive -> Color.White
                lines.isEmpty() || index == active + 1 -> PlayerInk.accent
                index < active -> Color(0xFF7D7290)
                else -> Color(0xFFA89DBB)
            }
            val style = if (isActive) {
                tubioText(51f, FontWeight.Black, -.5f).copy(lineHeight = 62.sp)
            } else {
                tubioText(40f, FontWeight.Bold, -.4f).copy(lineHeight = 51.sp)
            }
            TText(
                line.ifBlank { " " }, style, Modifier.fillMaxWidth()
                    .focusRing(index == selected, 12.dp, (-3).dp, PlayerInk.focus)
                    .padding(horizontal = if (index == selected) 10.dp else 0.dp),
                color = tint, maxLines = Int.MAX_VALUE,
            )
        }
    }
}
