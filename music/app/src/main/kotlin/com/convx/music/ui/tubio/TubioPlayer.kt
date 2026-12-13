/**
 * Tubio Music (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.convx.music.ui.tubio

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import com.convx.music.models.MediaMetadata
import com.convx.music.playback.PlaybackRepeatMode
import com.convx.music.playback.PlayerConnection
import kotlinx.coroutines.flow.collect

/** Music uses the deep violet variant on pp. 10–11; dimensions use TubioDesignScale's 1280×720 grid. */
internal object PlayerInk {
    val canvas = Color(0xFF100D18)
    val panel = Color(0xFF1B1424)
    val button = Color(0xFF251D32)
    val selected = Color(0xFF30263F)
    val accent = Color(0xFFD9CDF5)
    val primary = Color(0xFFF5EFE8)
    val secondary = Color(0xFFC9BFB4)
    val focus = Color(0xFFFFF1E2)
    val coral = Color(0xFFFF6E5A)
    val apricot = Color(0xFFF4BE8A)
}

@Composable
fun PlayerScreen(model: TubioViewModel, connection: PlayerConnection?, onBack: () -> Unit) {
    val actions = LocalTubioActions.current
    val song = connection?.mediaMetadata?.collectAsState()?.value
    val memory = LocalFocusMemory.current
    var lyrics by rememberSaveable { mutableStateOf(false) }
    val play = remember { FocusRequester() }
    val queue = remember { FocusRequester() }
    val lyricsButton = remember { FocusRequester() }
    val rail = remember { FocusRequester() }

    Box(Modifier.fillMaxSize().background(PlayerInk.canvas)) {
        if (connection == null || song == null) {
            val error = connection?.error?.collectAsState()?.value
            Column(
                Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                if (error == null) TubioSpinner()
                TText(if (error == null) "Loading…" else "Unable to play this track.", tubioText(18f))
                TubioPill("Back", icon = TubioIcon.Back, key = "pl/back", isDefault = true, onClick = onBack)
            }
            return@Box
        }

        fun closeLyrics(target: String) {
            lyrics = false
            memory.restore(target)
        }

        BackHandler(enabled = lyrics && actions.overlay == null) { closeLyrics("pl/lyrics") }
        if (lyrics) {
            // A separate focus memory prevents the lyrics list taking over the transport's restore target.
            CompositionLocalProvider(LocalFocusMemory provides remember { FocusMemory() }) {
                PlayerLyrics(
                    connection, song,
                    showControls = { closeLyrics("pl/play") },
                    showQueue = { closeLyrics("pl/current") },
                )
            }
        } else {
            Row(Modifier.fillMaxSize().padding(start = 96.dp, end = 63.dp)) {
                Column(
                    Modifier.width(841.dp).fillMaxHeight()
                        .background(PlayerInk.panel, RoundedCornerShape(topEnd = 42.dp, bottomEnd = 42.dp))
                        .padding(start = 43.dp, end = 35.dp, top = 117.dp),
                ) {
                    Row(Modifier.fillMaxWidth().height(374.dp)) {
                        val playbackState by connection.playbackState.collectAsState()
                        Box(contentAlignment = Alignment.Center) {
                            TubioArt(
                                song.thumbnailUrl, 374.dp, radius = 38.dp,
                                modifier = Modifier.shadow(20.dp, RoundedCornerShape(38.dp)),
                            )
                            if (playbackState == Player.STATE_BUFFERING) TubioSpinner(30.dp)
                        }
                        Spacer(Modifier.width(42.dp))
                        SongInfo(song, connection, lyricsButton, queue, rail) { lyrics = true }
                    }
                    Spacer(Modifier.height(26.dp))
                    PlayerTimeline(connection, song, compact = false, seekUp = lyricsButton, seekDown = play)
                    Spacer(Modifier.height(23.dp))
                    Transport(connection, play, rail, queue)
                }
                Spacer(Modifier.width(32.dp))
                PlayerQueue(connection, play, queue, Modifier.weight(1f).fillMaxHeight())
            }
            PlayerRail(model, rail, play)
        }
    }
}

@Composable
private fun SongInfo(
    song: MediaMetadata,
    connection: PlayerConnection,
    lyricsButton: FocusRequester,
    queue: FocusRequester,
    rail: FocusRequester,
    openLyrics: () -> Unit,
) {
    val actions = LocalTubioActions.current
    val brand = musicBrand(LocalContext.current)
    val stored by connection.currentSong.collectAsState(initial = null)
    val record = stored?.takeIf { it.id == song.id }?.song
    val liked = record?.liked ?: song.liked
    val artistId = song.artists.firstOrNull { it.id != null }?.id
    val detail = listOfNotNull(song.album?.title, record?.year?.toString()).joinToString(" · ")
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        TText("NOW PLAYING", tubioText(15f, FontWeight.Bold, 1.4f), color = PlayerInk.accent)
        Spacer(Modifier.height(8.dp))
        TText(
            song.title, tubioText(50f, FontWeight.Black, -1.1f).copy(lineHeight = 55.sp),
            color = PlayerInk.primary, maxLines = 3,
        )
        Spacer(Modifier.height(9.dp))
        val artistTarget = if (artistId == null) Modifier else {
            Modifier.focusProperties { left = rail; right = queue }
                .tubioFocusable(8.dp, "pl/artist", scale = 1f, ringOffset = 2.dp) {
                    actions.open(MusicItem(artistId, Kind.ARTIST, song.artistLine(), "", null))
                }
        }
        TText(song.artistLine(), tubioText(22f, FontWeight.Medium), artistTarget, PlayerInk.primary)
        if (detail.isNotBlank()) TText(detail, tubioText(16f), color = PlayerInk.secondary)
        Spacer(Modifier.height(17.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PlayerButton("pl/lyrics", "Lyrics", TubioIcon.Playlists, label = "Lyrics",
                modifier = Modifier.focusProperties { left = rail }, requester = lyricsButton, onClick = openLyrics)
            PlayerButton("pl/like", if (liked) "Unlike" else "Like", TubioIcon.Heart,
                filled = liked, tint = PlayerInk.coral) { actions.toggleLike(song.id, liked) }
            PlayerButton("pl/more", "More options", icon = null, modifier = Modifier.focusProperties { right = queue }) {
                showPlayerMenu(actions, connection, song, brand)
            }
        }
    }
}

private fun showPlayerMenu(actions: TubioActions, connection: PlayerConnection, song: MediaMetadata, brand: String) {
    val sleep = connection.sleepTimer.state.value
    val muted = connection.isMuted.value
    fun speedLabel(speed: Float) = if (speed % 1f == 0f) "${speed.toInt()}×" else "${speed}×"
    val speed = connection.player.playbackParameters.speed
    val timer = when {
        sleep.pauseWhenTrackEnds -> "End of track"
        sleep.isActive -> formatClock((connection.sleepTimer.remainingMillis() ?: 0L) / 1000)
        else -> "Off"
    }
    val menu = buildList {
        if (!song.isLocalFile) {
            add(MenuAction("Watch video in $brand", TubioIcon.Video) { actions.watchVideo(song.id) })
            add(MenuAction("Start radio", TubioIcon.Radio) { actions.startRadio(song) })
        }
        add(MenuAction("Save to playlist", TubioIcon.Save) { actions.saveToPlaylist(song) })
        add(MenuAction(if (muted) "Unmute" else "Mute", if (muted) TubioIcon.Volume else TubioIcon.Muted) {
            connection.toggleMute()
        })
        add(MenuAction("Playback speed · ${speedLabel(speed)}", TubioIcon.Speed) {
            val speeds = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f).map { rate ->
                MenuAction(speedLabel(rate), TubioIcon.Speed, checked = rate == speed) {
                    connection.player.setPlaybackSpeed(rate)
                }
            }
            actions.show(Overlay.Menu("Playback speed", speeds))
        })
        add(MenuAction("Sleep timer · $timer", TubioIcon.Sleep) {
            val options = buildList {
                add(MenuAction("Off", TubioIcon.Sleep, checked = !sleep.isActive) { connection.sleepTimer.clear() })
                listOf(15, 30, 45, 60).forEach { minutes ->
                    add(MenuAction("$minutes min", TubioIcon.Sleep) { connection.sleepTimer.start(minutes) })
                }
                add(MenuAction("End of track", TubioIcon.Sleep, checked = sleep.pauseWhenTrackEnds) {
                    connection.sleepTimer.start(-1)
                })
            }
            actions.show(Overlay.Menu("Sleep timer", options))
        })
    }
    actions.show(Overlay.Menu(song.title, menu))
}

@Composable
private fun Transport(
    connection: PlayerConnection,
    play: FocusRequester,
    rail: FocusRequester,
    queue: FocusRequester,
) {
    val playing by connection.isPlaying.collectAsState()
    val shuffle by connection.shuffleModeEnabled.collectAsState()
    val repeat by connection.repeatMode.collectAsState()
    Row(
        Modifier.fillMaxWidth().focusSection(),
        horizontalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlayerButton("pl/shuffle", "Shuffle", TubioIcon.Shuffle, size = 48, selected = shuffle,
            modifier = Modifier.focusProperties { left = rail }) { connection.setShuffleEnabled(!shuffle) }
        PlayerButton("pl/prev", "Previous track", TubioIcon.SkipBack, size = 48, filled = true) {
            connection.seekToPrevious()
        }
        PlayerButton(
            "pl/play", if (playing) "Pause" else "Play", if (playing) TubioIcon.Pause else TubioIcon.Play,
            size = 76, filled = true, requester = play, isDefault = true,
        ) { connection.togglePlayPause() }
        PlayerButton("pl/next", "Next track", TubioIcon.SkipForward, size = 48, filled = true) {
            connection.seekToNext()
        }
        PlayerButton(
            "pl/repeat", "Repeat", if (repeat == Player.REPEAT_MODE_ONE) TubioIcon.RepeatOne else TubioIcon.Repeat,
            size = 48, selected = repeat != Player.REPEAT_MODE_OFF, modifier = Modifier.focusProperties { right = queue },
        ) {
            connection.setRepeatMode(
                when (repeat) {
                    Player.REPEAT_MODE_OFF -> PlaybackRepeatMode.ALL
                    Player.REPEAT_MODE_ALL -> PlaybackRepeatMode.ONE
                    else -> PlaybackRepeatMode.OFF
                },
            )
        }
    }
}

@Composable
internal fun PlayerButton(
    id: String,
    description: String,
    icon: TubioIcon?,
    modifier: Modifier = Modifier,
    label: String? = null,
    size: Int = 35,
    selected: Boolean = false,
    filled: Boolean = false,
    tint: Color = PlayerInk.primary,
    requester: FocusRequester? = null,
    isDefault: Boolean = false,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val level by animateFloatAsState(if (focused) 1f else 0f, tween(150), label = "player focus")
    val background = when {
        focused -> PlayerInk.focus
        selected -> Color(0xFF5A3E24)
        size == 48 -> PlayerInk.button
        size == 38 && id == "lyrics/queue" -> PlayerInk.panel
        else -> PlayerInk.selected
    }
    val foreground = if (focused) PlayerInk.canvas else if (selected) PlayerInk.apricot else tint
    Row(
        modifier
            .semantics { contentDescription = description }
            .tubioFocusable(radius = (size / 2).dp, key = id, isDefault = isDefault, requester = requester,
                ring = false, scale = 1f, onFocus = { focused = it }, onClick = onClick)
            .graphicsLayer {
                // Decouple the focus morph from composition and reuse this layer to clip the plate.
                val progress = level
                scaleX = 1f + progress * .05f
                scaleY = scaleX
                shape = RoundedCornerShape((50 - 18 * progress).toInt())
                clip = true
            }
            .height(size.dp)
            .then(if (label == null) Modifier.width(size.dp) else Modifier)
            .background(background)
            .padding(horizontal = if (label == null) 0.dp else 15.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
    ) {
        if (icon == null) {
            Canvas(Modifier.size(15.dp)) {
                for (index in 1..3) drawCircle(foreground, 1.7.dp.toPx(), Offset(center.x, this.size.height * index / 4))
            }
        } else {
            val glyphSize = when (size) { 76 -> 24.dp; 48 -> 18.dp; else -> 14.dp }
            val stroke = if (icon == TubioIcon.Pause || icon == TubioIcon.Play) 0f else 2f
            TubioGlyph(icon, glyphSize, foreground, filled = filled, stroke = stroke)
        }
        if (label != null) TText(label, tubioText(14f, FontWeight.SemiBold), color = foreground)
    }
}

/** Reuse the connection's clock; only redraw the track between whole-second label changes. */
@Composable
internal fun PlayerTimeline(
    connection: PlayerConnection,
    song: MediaMetadata,
    compact: Boolean,
    seekUp: FocusRequester? = null,
    seekDown: FocusRequester? = null,
    okLabel: String = "Show controls",
) {
    val fallback = (song.duration * 1000L).coerceAtLeast(0L)
    var position by remember(connection, song.id) { mutableLongStateOf(0L) }
    var duration by remember(connection, song.id) { mutableLongStateOf(fallback) }
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(connection, song.id, fallback) {
        connection.playbackSnapshot.collect { snapshot ->
            if (snapshot.track?.id == song.id) {
                position = snapshot.positionMs.coerceAtLeast(0L)
                duration = snapshot.durationMs?.takeIf { it > 0L } ?: fallback
            }
        }
    }
    val seek = if (compact) Modifier else Modifier
        .semantics { contentDescription = "Seek, left or right ten seconds" }
        .focusProperties {
            if (seekUp != null) up = seekUp
            if (seekDown != null) down = seekDown
        }
        .onFocusChanged { focused = it.isFocused }
        .onPreviewKeyEvent { event ->
            val step = when (event.key) {
                Key.DirectionLeft -> -10_000L
                Key.DirectionRight -> 10_000L
                else -> return@onPreviewKeyEvent false
            }
            if (event.type == KeyEventType.KeyDown && duration > 0) {
                position = (position + step).coerceIn(0L, duration)
                connection.seekTo(position)
            }
            true
        }
        .focusable()
    val timeStyle = tubioText(15f)
    val total = remember(duration) { if (duration > 0L) formatClock(duration / 1000) else "–:––" }
    val seconds by remember(connection, song.id) { derivedStateOf { position / 1000L } }
    val elapsed = remember(seconds) { formatClock(seconds) }
    val track: @Composable (Modifier) -> Unit = { modifier ->
        Canvas(modifier.height(20.dp).then(seek)) {
            val stroke = (if (focused) 8.dp else if (compact) 4.dp else 5.dp).toPx()
            val fraction = if (duration == 0L) 0f else (position.toFloat() / duration).coerceIn(0f, 1f)
            val edge = size.width * fraction
            drawLine(Color(0xFF44394F), Offset(0f, center.y), Offset(size.width, center.y), stroke, StrokeCap.Round)
            if (edge > 0) drawLine(PlayerInk.coral, Offset(0f, center.y), Offset(edge, center.y), stroke, StrokeCap.Round)
            if (!compact) drawCircle(if (focused) PlayerInk.focus else PlayerInk.coral,
                if (focused) 10.dp.toPx() else 6.dp.toPx(), Offset(edge, center.y))
        }
    }
    if (compact) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(17.dp)) {
            TText(elapsed, timeStyle, color = PlayerInk.secondary)
            track(Modifier.weight(1f))
            TText(total, timeStyle, color = PlayerInk.secondary)
            Spacer(Modifier.width(2.dp))
            TText("OK", tubioText(13f, FontWeight.Bold),
                Modifier.background(Color(0xFF332E29), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp))
            TText(okLabel, timeStyle, color = PlayerInk.secondary)
        }
    } else {
        track(Modifier.fillMaxWidth())
        Row(Modifier.fillMaxWidth()) {
            TText(elapsed, timeStyle, Modifier.weight(1f), color = PlayerInk.secondary)
            TText(total, timeStyle, color = PlayerInk.secondary)
        }
    }
}
