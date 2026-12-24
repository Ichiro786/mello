package app.tubio.expressive

import android.animation.ValueAnimator
import android.view.InputDevice
import android.view.KeyEvent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video
import com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs.menu.VideoMenuPresenter

private enum class DetailAction(val label: String) {
    Back("Back"), Search("Search"), Sort("Sort"), Options("Options"),
    Retry("Retry"), Classic("Classic view"),
}

/** A separate focus window keeps the source page mounted, but never interactive behind a detail. */
@Composable
internal fun DetailHost(
    state: TvUiState,
    stack: DetailStack,
    delegate: (TvAction) -> Unit,
    restore: () -> Unit,
) {
    val visit = stack.top ?: return
    fun active() = state.acceptsAction() && stack.active(visit)
    fun back() {
        if (!active()) return
        if (visit.sortLoading) visit.dismissSort()
        else if (stack.back(visit)) restore()
    }
    Dialog(
        onDismissRequest = ::back,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        key(visit) {
            var searching by remember { mutableStateOf(false) }
            val origin = visit.origin
            val video = origin.video
            val id = visit.channel
            fun child(next: DetailOrigin) {
                if (active() && !stack.push(visit, next)) {
                    Toast.makeText(state.activity, "Go back a level before opening another view", Toast.LENGTH_SHORT).show()
                }
            }
            fun options(item: Video) {
                if (active()) VideoMenuPresenter.instance(state.activity).showMenu(item)
            }
            val actions = buildList {
                add(DetailAction.Back)
                if (!id.isNullOrBlank() && !visit.grid && !video.isPlaylistAsChannel) {
                    add(DetailAction.Search)
                    add(DetailAction.Sort)
                }
                add(DetailAction.Options)
                if (!visit.loading && (visit.failed || visit.rows.isEmpty())) {
                    add(DetailAction.Retry)
                    if (origin.query == null && origin.sorted == null &&
                        (video.hasPlaylist() || video.hasNestedItems() || video.hasChannel())) {
                        add(DetailAction.Classic)
                    }
                }
            }

            fun activate(at: DetailCursor) {
                if (!active() || searching || visit.sortLoading || visit.sortGroups != null) return
                visit.focus(at)
                if (at.shelf < 0) {
                    when (actions.getOrNull(at.cell)) {
                        DetailAction.Back -> back()
                        DetailAction.Search -> searching = true
                        DetailAction.Sort -> visit.loadSorting()
                        DetailAction.Options -> options(video)
                        DetailAction.Retry -> visit.start()
                        DetailAction.Classic -> delegate(TvAction.Open(video))
                        null -> Unit
                    }
                    return
                }
                val row = visit.rows.getOrNull(at.shelf) ?: return
                val item = row.cards.getOrNull(at.cell)
                if (item == null) row.more()
                else stack.activate(visit, item, delegate)
            }

            DetailContent(
                visit, state.restoreEpoch, actions, searching || visit.sortLoading || visit.sortGroups != null,
                ::active, ::activate, ::options,
            )
            if (searching && !id.isNullOrBlank()) {
                ChannelKeyboard(video.getTitle().orEmpty(), onBack = { searching = false }) { query ->
                    if (active()) {
                        searching = false
                        child(DetailOrigin(video, DetailTarget.Channel, id, query = query))
                    }
                }
            }
            visit.sortGroups?.let { groups ->
                val menu = remember(groups, visit.sortFailed, state.restoreEpoch) {
                    val choices = groups.map { group ->
                        MelloChoice(group.title.orEmpty()) {
                            visit.dismissSort()
                            child(DetailOrigin(video, DetailTarget.Channel, id, sorted = group))
                        }
                    }
                    val retry = MelloChoice("Retry") {
                        visit.dismissSort()
                        visit.loadSorting()
                    }
                    MelloChoices("Sort channel", when {
                        visit.sortFailed -> "Couldn’t load sort options."
                        choices.isEmpty() -> "No other sort orders are available."
                        else -> "Choose a view. Back returns to this channel."
                    }, when {
                        visit.sortFailed -> listOf(retry)
                        choices.isEmpty() -> listOf(MelloChoice("Back") { visit.dismissSort() })
                        else -> choices
                    })
                }
                MelloChoiceDialog(menu, onBack = { menu.cancel(); visit.dismissSort() },
                    onPick = { menu.confirm(it, active()) })
            }
        }
    }
}

@Composable
private fun ChannelKeyboard(title: String, onBack: () -> Unit, submit: (String) -> Unit) {
    Dialog(onDismissRequest = onBack, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val input = remember { SearchInput() }
        val keys = remember { List(34) { FocusRequester() } }
        fun search() {
            val text = input.value.trim()
            if (text.isNotEmpty()) submit(text) else keys[0].requestFocus()
        }
        Column(Modifier.padding(18.dp).widthIn(max = 400.dp).fillMaxWidth().heightIn(max = 410.dp)
            .background(TvColors.Surface1, RoundedCornerShape(24.dp)).padding(20.dp)
            .onPreviewKeyEvent {
                val key = it.nativeKeyEvent
                when {
                    key.action != KeyEvent.ACTION_DOWN -> false
                    key.keyCode == KeyEvent.KEYCODE_DEL -> { input.delete(); true }
                    key.keyCode == KeyEvent.KEYCODE_ENTER &&
                        key.device?.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC -> {
                        if (key.repeatCount == 0) search()
                        true
                    }
                    key.isPrintingKey && !key.isCtrlPressed && !key.isAltPressed && key.unicodeChar > 0 -> {
                        input.insert(String(Character.toChars(key.unicodeChar)))
                        true
                    }
                    else -> false
                }
            }) {
            Text("Search $title", color = TvColors.Text, fontWeight = FontWeight.Bold,
                fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(12.dp))
            SearchKeyboard(input, emptyList(), keys, {}, null, ::search, onBack,
                Modifier.fillMaxWidth().weight(1f))
        }
        LaunchedEffect(Unit) { keys[0].requestFocus() }
    }
}

// Reveal only the clipped edge. Held keys snap; normal steps keep the short
// directional motion used by other shelves. The list owns the real offsets.
private suspend fun LazyListState.revealDetail(glide: Glide, index: Int, instant: Boolean) {
    val layout = layoutInfo
    val visible = layout.visibleItemsInfo.firstOrNull { it.index == index }
    if (visible == null) {
        scrollToItem(index)
        return
    }
    val edge = layout.viewportEndOffset - layout.afterContentPadding
    val delta = when {
        visible.offset < 0 -> visible.offset
        visible.offset + visible.size > edge -> visible.offset + visible.size - edge
        else -> 0
    }
    if (delta != 0) {
        if (instant) glide.jump(this, delta.toFloat()) else glide.by(this, delta.toFloat())
    }
}

@Composable
private fun DetailContent(
    visit: DetailVisit, restore: Int, actions: List<DetailAction>, covered: Boolean,
    active: () -> Boolean, activate: (DetailCursor) -> Unit, options: (Video) -> Unit,
) {
    val anchor = remember { FocusRequester() }
    val counts = visit.rows.map { it.count }
    val cursor = visit.cursor.clamp(actions.size, counts)
    val motion = remember(restore) { MelloMotion.animate() }
    var held by remember { mutableStateOf(false) }
    LaunchedEffect(restore, covered) {
        if (!covered) {
            withFrameNanos { }
            if (active()) anchor.requestFocus()
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(TvColors.Background)) {
        val columns = if (visit.grid) (maxWidth.value / 218f).toInt().coerceIn(3, 6) else 0
        val cardWidth = (maxWidth.value / 4.65f).coerceIn(168f, 248f).dp
        val show = visit.rows.getOrNull(cursor.shelf)
        val vertical = if (columns > 0 && show != null) cursor.cell / columns else cursor.shelf
        val glide = rememberGlide(visit.list)
        LaunchedEffect(vertical, columns) {
            if (vertical >= 0) visit.list.revealDetail(glide, vertical, held || !motion)
        }
        // Prefetch one page near the end. A failure remains a deliberate retry;
        // a run of filtered pages cannot spin under automatic prefetch.
        LaunchedEffect(show, cursor.cell) {
            if (show != null && cursor.cell >= show.cards.size - 3 && show.cards.isNotEmpty()) {
                show.more(auto = true)
            }
        }

        Column(Modifier.fillMaxSize().focusRequester(anchor).onPreviewKeyEvent {
            val key = it.nativeKeyEvent
            if (covered || !active()) return@onPreviewKeyEvent false
            val direction = when (key.keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> DetailDirection.Left
                KeyEvent.KEYCODE_DPAD_RIGHT -> DetailDirection.Right
                KeyEvent.KEYCODE_DPAD_UP -> DetailDirection.Up
                KeyEvent.KEYCODE_DPAD_DOWN -> DetailDirection.Down
                else -> null
            }
            when {
                direction != null -> {
                    if (key.action == KeyEvent.ACTION_DOWN) {
                        held = key.repeatCount > 0
                        visit.focus(visit.cursor.move(direction, actions.size, counts, columns, visit.lastCard))
                    }
                    true
                }
                key.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || key.keyCode == KeyEvent.KEYCODE_ENTER ||
                    key.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                    if (key.action == KeyEvent.ACTION_DOWN && key.repeatCount == 0) {
                        activate(visit.cursor.clamp(actions.size, counts))
                    }
                    true
                }
                key.keyCode == KeyEvent.KEYCODE_MENU -> {
                    if (key.action == KeyEvent.ACTION_DOWN && key.repeatCount == 0) {
                        options(show?.cards?.getOrNull(cursor.cell) ?: visit.origin.video)
                    }
                    true
                }
                else -> false
            }
        }.focusable()) {
            DetailHeader(visit, actions, cursor, activate)
            if (visit.rows.isEmpty()) {
                Box(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 36.dp),
                    contentAlignment = Alignment.Center) {
                    val message = when {
                        visit.loading -> "Loading…"
                        visit.failed -> "Couldn’t load videos. Choose Retry or go back."
                        visit.origin.query != null -> "No matches in this channel."
                        else -> "No videos are available here."
                    }
                    if (visit.loading) MelloLoadingRow(message, fontSize = 17.sp)
                    else Text(message, color = TvColors.Secondary, fontSize = 17.sp)
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    state = visit.list, contentPadding = PaddingValues(vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (columns > 0) {
                        val row = visit.rows[0]
                        val count = row.count
                        items((count + columns - 1) / columns, key = { it }, contentType = { "line" }) { line ->
                            Row(Modifier.fillMaxWidth().padding(horizontal = 36.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                                repeat(columns) { column ->
                                    val index = line * columns + column
                                    if (index < count) {
                                        DetailTile(row, DetailCursor(0, index), cursor, Modifier.weight(1f), activate)
                                    } else Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    } else {
                        items(visit.rows.size, key = { it }, contentType = { "shelf" }) { index ->
                            DetailShelf(visit.rows[index], index, cursor, cardWidth, held || !motion, activate)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailHeader(
    visit: DetailVisit, actions: List<DetailAction>, cursor: DetailCursor, activate: (DetailCursor) -> Unit,
) {
    val origin = visit.origin
    val video = origin.video
    val creator = origin.target == DetailTarget.Channel && !video.isPlaylistAsChannel
    val eyebrow = when {
        origin.query != null -> "SEARCH  /  ${origin.query}"
        origin.sorted != null -> "SORT  /  ${origin.sorted.title.orEmpty()}"
        creator -> "CHANNEL"
        else -> "PLAYLIST"
    }
    val art = video.getCardImageUrl()
    val title = video.getTitle()?.takeIf { it.isNotBlank() } ?: if (creator) "Channel" else "Playlist"
    val meta = when {
        visit.sortLoading -> "Loading sort options…"
        visit.failed && visit.rows.isNotEmpty() -> "Some items couldn’t load"
        creator -> video.subscriberCount?.takeIf { it.isNotBlank() }
        else -> video.getAuthor()?.takeIf { it.isNotBlank() && it != title }
    }
    Column(Modifier.fillMaxWidth()
        .background(Brush.horizontalGradient(listOf(TvColors.Surface3, TvColors.Surface1)),
            RoundedCornerShape(bottomStart = 26.dp, bottomEnd = 26.dp))
        .padding(start = 36.dp, top = 19.dp, end = 36.dp, bottom = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(if (creator) 52.dp else 90.dp, 52.dp)
                .clip(if (creator) CircleShape else RoundedCornerShape(12.dp))
                .background(TvColors.AccentContainer), contentAlignment = Alignment.Center) {
                if (art.isNullOrBlank()) {
                    Text(title.trim().take(1).uppercase(), color = TvColors.Ring, fontWeight = FontWeight.Bold,
                        fontSize = 22.sp)
                } else TvArtwork(art, Modifier.matchParentSize())
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(eyebrow, color = TvColors.Apricot, fontSize = 10.sp, lineHeight = 13.sp,
                    letterSpacing = 1.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(title, color = TvColors.Text, fontSize = 24.sp, lineHeight = 28.sp,
                    fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() })
                if (!meta.isNullOrBlank()) Text(meta, color = TvColors.Secondary, fontSize = 12.sp,
                    lineHeight = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(24.dp))
            CollectionTime()
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            actions.forEachIndexed { index, action ->
                val point = DetailCursor(-1, index)
                val focus = cursor == point
                val tint = if (focus) TvColors.Background else TvColors.Text
                Row(Modifier.height(32.dp)
                    .background(if (focus) TvColors.Ring else TvColors.Surface4,
                        if (focus) RoundedCornerShape(12.dp) else CircleShape)
                    .homeAction(action.label, focus) { activate(point) }.padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (action == DetailAction.Back) {
                        MoreIcon(MoreGlyph.ChevronLeft, tint, Modifier.size(14.dp))
                        Spacer(Modifier.width(5.dp))
                    }
                    Text(action.label, color = tint, fontSize = 13.sp, maxLines = 1,
                        fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun DetailShelf(
    row: DetailRow, index: Int, cursor: DetailCursor, width: Dp,
    instant: Boolean, activate: (DetailCursor) -> Unit,
) {
    if (row.count == 0) return
    val focused = cursor.shelf == index
    val glide = rememberGlide(row.list)
    LaunchedEffect(focused, cursor.cell) {
        if (focused) row.list.revealDetail(glide, cursor.cell, instant)
    }
    Column {
        if (row.title.isNotBlank()) {
            Text(row.title, Modifier.padding(start = 36.dp, end = 36.dp), color = TvColors.Text,
                fontSize = 18.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        LazyRow(state = row.list, horizontalArrangement = Arrangement.spacedBy(18.dp),
            contentPadding = PaddingValues(horizontal = 36.dp, vertical = 12.dp)) {
            items(row.count, key = { "$it:${row.cards.getOrNull(it)?.videoId}" },
                contentType = { if (it < row.cards.size) "video" else "more" }) { cell ->
                DetailTile(row, DetailCursor(index, cell), cursor, Modifier.width(width), activate)
            }
        }
    }
}

@Composable
private fun DetailTile(
    row: DetailRow, point: DetailCursor, cursor: DetailCursor, modifier: Modifier,
    activate: (DetailCursor) -> Unit,
) {
    val focused = point == cursor
    val video = row.cards.getOrNull(point.cell)
    val label = video?.getTitle() ?: row.moreLabel ?: return
    val target = modifier.homeAction(label, focused) { activate(point) }
    if (video != null) {
        CollectionCard(video, focused, target)
    } else {
        Column(target) {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).browseArtworkFocus(focused)
                .background(if (focused) TvColors.AccentContainer else TvColors.Surface2),
                contentAlignment = Alignment.Center) {
                Text(label, color = TvColors.Ring, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(67.dp))
        }
    }
}
