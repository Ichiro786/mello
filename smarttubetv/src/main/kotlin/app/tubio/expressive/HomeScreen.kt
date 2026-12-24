package app.tubio.expressive

import android.animation.ValueAnimator
import android.app.ActivityManager
import android.os.Process
import android.view.KeyEvent
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.offset
import kotlin.math.abs
import kotlinx.coroutines.delay
import java.util.Date

/**
 * One persistent D-pad target: moving or recycling a lazy item cannot hand focus
 * to the underlying legacy fragment. Save video IDs, not transient row offsets.
 */
private class HomeCursor {
    private data class Selection(val key: String, val hint: Int)
    var shelf by mutableStateOf("")
    var chip by mutableStateOf(homeSources.first())
    var inChips by mutableStateOf(false)
    private val last = mutableStateMapOf<String, Selection>()
    // Only read by scroll effects when a selected index changes, never persisted.
    var repeating = false
    // Layout positions are per frame, not part of the persisted selection.
    val visibleStrips = mutableMapOf<String, LazyListState>()

    fun row(rows: List<HomeShelf>): Int {
        val saved = rows.indexOfFirst { it.key == shelf }
        if (saved >= 0) return saved
        val first = rows.indexOfFirst { !it.compact }
        return if (first >= 0) first else 0
    }

    fun column(row: HomeShelf): Int {
        val selection = last[row.key] ?: return 0
        // Constant-time on held keys and appended pages. Restore by ID after a reorder.
        return row.position(selection.key, selection.hint)
    }

    fun select(row: HomeShelf, index: Int) {
        inChips = false
        shelf = row.key
        last[row.key] = Selection(row.cards[index].key, index)
    }

    fun vertical(rows: List<HomeShelf>, delta: Int) {
        if (rows.isEmpty()) {
            inChips = delta < 0
            return
        }
        if (inChips && delta < 0) return
        val origin = row(rows)
        val next = if (inChips) 0 else origin + delta
        if (next < 0) {
            inChips = true
            return
        }
        val target = rows.getOrNull(next) ?: return
        // Unvisited rows take the nearest column; visited rows keep their own card.
        val originColumn = column(rows[origin])
        val originItem = visibleStrips[rows[origin].key]?.layoutInfo?.visibleItemsInfo
            ?.firstOrNull { it.index == originColumn }
        val column = when {
            last.containsKey(target.key) -> column(target)
            inChips || originItem == null -> 0
            else -> visibleStrips[target.key]?.layoutInfo?.visibleItemsInfo?.minByOrNull {
                abs((it.offset + it.size / 2) - (originItem.offset + originItem.size / 2))
            }?.index ?: 0
        }
        select(target, column.coerceIn(target.cards.indices))
    }

    companion object {
        val Saver = listSaver<HomeCursor, String>(
            save = { cursor ->
                listOf(cursor.shelf, cursor.chip, cursor.inChips.toString()) +
                    cursor.last.entries.flatMap { listOf(it.key, it.value.key) }
            },
            restore = { items ->
                HomeCursor().apply {
                    shelf = items[0]
                    chip = items[1]
                    inChips = items[2].toBoolean()
                    items.drop(3).chunked(2).forEach { last[it[0]] = Selection(it[1], -1) }
                }
            }
        )
    }
}

@Composable
fun ExpressiveHome(state: TvUiState, dispatch: (TvAction) -> Unit) {
    val cursor = rememberSaveable(state.dataEpoch, saver = HomeCursor.Saver) { HomeCursor() }
    var topic by rememberSaveable(state.dataEpoch) { mutableStateOf(homeSources.first()) }
    var retry by remember { mutableIntStateOf(0) }
    // Keep All mounted while changing filters, preserving the exact original feed.
    // Prefer actual server topics to fixed example searches that write to search history.
    val all = rememberHomeFeed(state, "All", retry)
    val extra = remember(all.shelves, topic) {
        val names = all.shelves.asSequence()
            .filterNot { it.compact || it.key == HOME_LIVE }
            .map { it.title }.filter { it.length in 2..23 }
            .filterNot { it in homeSources || it == "Recommended for you" }
            .distinct().take(5).toList()
        if (topic !in homeSources && topic !in names) names + topic else names
    }
    val chips = remember(extra) { homeSources.take(4) + extra + homeSources.drop(4) }
    val chipIndex = chips.indexOf(cursor.chip).coerceAtLeast(0)
    val feed = if (topic !in homeSources || topic == "All") all else rememberHomeFeed(state, topic, retry)
    val rows = remember(feed.shelves, topic) {
        if (topic in homeSources) feed.shelves else feed.shelves.filter { it.title == topic }
    }
    val requester = remember { FocusRequester() }
    var active by remember { mutableStateOf(false) }
    val reduced = remember(state.restoreEpoch) { !MelloMotion.animate() }
    // The ARMv7 preview has a 32-bit process even on some 64-bit chipsets. Favor
    // smaller redraws there and on TVs the OS classifies as low-RAM.
    val lean = remember(state.activity) {
        !Process.is64Bit() || state.activity.getSystemService(ActivityManager::class.java)?.isLowRamDevice == true
    }
    val rowIndex = cursor.row(rows)
    val current = rows.getOrNull(rowIndex)
    var expanded by remember(state.dataEpoch, topic) { mutableStateOf<String?>(null) }
    var pressed by remember(state.dataEpoch, topic) { mutableStateOf<Pair<String, String>?>(null) }
    val holdsEnabled = remember(state.restoreEpoch) {
        !com.liskovsoft.smartyoutubetv2.common.prefs.GeneralData.instance(state.activity).isOkButtonLongPressDisabled
    }
    val onShelf = active && !cursor.inChips && expanded == null
    val grid = expanded?.let { key -> rows.firstOrNull { it.key == key } }
    LaunchedEffect(expanded, grid == null) {
        if (expanded != null && grid == null) expanded = null
        else if (expanded == null && active) requester.requestFocus()
    }
    if (grid != null) {
        HomeGrid(grid, cursor, reduced, lean, feed, onClose = {
            expanded = null
        }) { item ->
            expanded = null
            cursor.select(grid, item)
            feed.open(grid, item, dispatch)
        }
    }

    LaunchedEffect(state.restoreEpoch) {
        withFrameNanos { }
        requester.requestFocus()
    }
    if (onShelf && current != null) HomeSelectionEffects(cursor, current, feed)

    fun selectTopic(index: Int) {
        cursor.inChips = true
        cursor.chip = chips[index]
        topic = chips[index]
    }

    fun confirm() {
        if (cursor.inChips) {
            selectTopic(chips.indexOf(cursor.chip).coerceAtLeast(0))
        } else if (rows.isNotEmpty()) {
            // Key events can outrun composition on slow TVs. Use the live cursor, not
            // the card captured on the last frame, even if OK follows Right immediately.
            val row = rows[cursor.row(rows)]
            val col = cursor.column(row)
            cursor.select(row, col)
            feed.open(row, col, dispatch)
        } else if (!feed.loading) {
            if (feed.locked) dispatch(TvAction.LegacyHome) else retry++
        }
    }

    fun moveHorizontal(step: Int) {
        if (cursor.inChips) {
            val next = chips.indexOf(cursor.chip).coerceAtLeast(0) + step
            if (next < 0) dispatch(TvAction.Rail)
            else cursor.chip = chips[next.coerceAtMost(chips.lastIndex)]
        } else {
            val row = rows.getOrNull(cursor.row(rows))
            val next = if (row == null) step else cursor.column(row) + step
            if (next < 0) dispatch(TvAction.Rail)
            else if (row != null && next in row.cards.indices) cursor.select(row, next)
            else if (row != null) feed.more(row)
        }
    }

    Box(Modifier.fillMaxSize()
        .focusRequester(requester)
        .onFocusChanged {
            active = it.isFocused
            if (!active) pressed = null
        }
        .onPreviewKeyEvent { input ->
            val event = input.nativeKeyEvent
            val ok = event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || event.keyCode == KeyEvent.KEYCODE_ENTER ||
                event.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER
            if (ok && onShelf && rows.isNotEmpty()) {
                val row = rows[cursor.row(rows)]
                val key = row.key to row.cards[cursor.column(row)].key
                when {
                    event.action == KeyEvent.ACTION_UP -> {
                        val activate = !event.isCanceled && pressed == key
                        pressed = null
                        if (activate) confirm()
                    }
                    event.repeatCount == 0 -> pressed = key
                    holdsEnabled && pressed == key && (event.isLongPress || event.eventTime - event.downTime >= 500) -> {
                        pressed = null
                        expanded = row.key
                    }
                }
                return@onPreviewKeyEvent true
            }
            if (event.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
            pressed = null
            cursor.repeating = event.repeatCount > 0
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> moveHorizontal(-1)
                KeyEvent.KEYCODE_DPAD_RIGHT -> moveHorizontal(1)
                KeyEvent.KEYCODE_DPAD_UP -> cursor.vertical(rows, -1)
                KeyEvent.KEYCODE_DPAD_DOWN -> cursor.vertical(rows, 1)
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER ->
                    if (event.repeatCount == 0) confirm()
                KeyEvent.KEYCODE_INFO -> if (event.repeatCount == 0 && onShelf && rows.isNotEmpty()) {
                    expanded = rows[cursor.row(rows)].key
                }
                KeyEvent.KEYCODE_MENU -> if (event.repeatCount == 0 && !cursor.inChips && rows.isNotEmpty()) {
                    val row = rows[cursor.row(rows)]
                    feed.showMenu(row, cursor.column(row))
                }
                else -> return@onPreviewKeyEvent false
            }
            true
        }
        .focusable()
    ) {
        Column(Modifier.fillMaxSize()) {
            HomeTopics(state, chips, topic, chipIndex, active && cursor.inChips, reduced, ::selectTopic)
            if (rows.isEmpty()) {
                val subject = if (topic == "All") "Home" else topic
                // Connectivity is read once per load result or retry, never per frame.
                val online = remember(feed.loading, retry) { isOnline(state.activity) }
                val status = melloStatus(feed.loading, failed = !feed.loading, locked = feed.locked, online = online)
                val (message, action) = melloStatusCopy(status, subject)
                Box(Modifier.fillMaxSize().padding(end = 88.dp), contentAlignment = Alignment.Center) {
                    if (status == MelloStatus.Loading) MelloLoadingRow(message)
                    else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(message, fontSize = 17.sp, color = TvColors.Text, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(14.dp))
                        Text(action ?: "Retry", fontSize = 15.sp, fontWeight = FontWeight.Bold,
                            color = if (onShelf) TvColors.Background else TvColors.Text,
                            modifier = Modifier.homeAction("$message ${action ?: ""}", onShelf, ::confirm)
                                .homeRing(onShelf, 20.dp)
                                .background(if (onShelf) TvColors.Ring else TvColors.Surface2, CircleShape)
                                .padding(horizontal = 22.dp, vertical = 9.dp))
                    }
                }
            } else key(topic, state.dataEpoch) {
                val list = rememberLazyListState()
                LaunchedEffect(rowIndex, current?.key, cursor.inChips) {
                    val atTop = rowIndex == 1 && rows.first().compact
                    val index = if (cursor.inChips || atTop) 0 else rowIndex
                    list.showHomeItem(index, reduced || cursor.repeating, lean)
                }
                LazyColumn(
                    state = list, userScrollEnabled = true,
                    modifier = Modifier.fillMaxSize().homeBleed(),
                    contentPadding = PaddingValues(bottom = 28.dp)
                ) {
                    itemsIndexed(rows, key = { _, row -> row.key }, contentType = { _, row -> row.compact }) { index, row ->
                        HomeShelfRow(row, cursor, onShelf && index == rowIndex, reduced, lean,
                            !list.isScrollInProgress, holdsEnabled, viewAll = { expanded = row.key }) { item ->
                            cursor.select(row, item)
                            feed.open(row, item, dispatch)
                        }
                    }
                }
            }
        }
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(24.dp)
            .background(Brush.verticalGradient(listOf(Color.Transparent, TvColors.Background.copy(alpha = .88f)))))
    }
}

/** Isolate horizontal focus from the screen and do not launch page jobs for every key. */
@Composable
private fun HomeSelectionEffects(cursor: HomeCursor, shelf: HomeShelf, feed: HomeFeed) {
    val index = cursor.column(shelf)
    val target = shelf.cards[index]
    DisposableEffect(feed, shelf.key, target.key, target.live, target.upcoming) {
        feed.focus(shelf, index)
        onDispose { feed.cancelFocus() }
    }
    if (shelf.canPage && index >= shelf.cards.size - 4) {
        LaunchedEffect(feed, shelf.key, shelf.cards.size) { feed.more(shelf) }
    }
}

/** Reserve overflow for the 5% lift, focus ring and title plate without moving the rail. */
private fun Modifier.homeBleed() = layout { child, constraints ->
    val inset = 16.dp.roundToPx()
    val measured = child.measure(constraints.offset(horizontal = inset))
    layout(measured.width - inset, measured.height) { measured.placeRelative(-inset, 0) }
}

/** Keep fully visible cards still. Only reveal the clipped edge, leaving room for focus. */
private fun homeRevealDistance(start: Int, size: Int, end: Int): Int = when {
    start < 0 -> start
    start + size > end -> start + size - end
    else -> 0
}

private suspend fun LazyListState.showHomeItem(
    index: Int, instant: Boolean, lean: Boolean, uniformCards: Boolean = false
) {
    val info = layoutInfo
    val items = info.visibleItemsInfo
    val item = items.firstOrNull { it.index == index }
    val edge = info.viewportEndOffset - info.afterContentPadding
    val distance = if (item != null) {
        // The full-motion design anchors at the leading edge. Constrained TVs
        // move only far enough to keep the selected card and its halo visible.
        if (uniformCards && !lean && !instant) item.offset else homeRevealDistance(item.offset, item.size, edge)
    } else {
        // The next card may be entirely off-screen. Its width is known for a uniform
        // shelf; avoid jumping a whole viewport when crossing that boundary.
        val neighbor = if (uniformCards) items.firstOrNull { abs(it.index - index) == 1 } else null
        if (neighbor == null) {
            scrollToItem(index)
            return
        }
        val start = neighbor.offset + (index - neighbor.index) * (neighbor.size + info.mainAxisItemSpacing)
        homeRevealDistance(start, neighbor.size, edge)
    }
    if (distance == 0) return
    if (instant) scrollBy(distance.toFloat())
    else animateScrollBy(distance.toFloat(), androidx.compose.animation.core.spring(dampingRatio = 1f, stiffness = if (lean) 760f else 480f))
}

@Composable
private fun HomeTopics(
    state: TvUiState,
    chips: List<String>,
    topic: String,
    index: Int,
    active: Boolean,
    reduced: Boolean,
    onChoose: (Int) -> Unit
) {
    val strip = rememberLazyListState()
    var time by remember { mutableStateOf("") }
    LaunchedEffect(state.restoreEpoch) {
        val formatter = android.text.format.DateFormat.getTimeFormat(state.activity)
        while (true) {
            val now = System.currentTimeMillis()
            time = formatter.format(Date(now))
            delay(60_000L - now % 60_000L)
        }
    }
    LaunchedEffect(index, active) {
        if (!active) return@LaunchedEffect
        strip.showHomeItem(index, reduced, lean = true)
    }
    Row(Modifier.fillMaxWidth().height(66.dp).padding(top = 14.dp, end = 48.dp),
        verticalAlignment = Alignment.CenterVertically) {
        LazyRow(
            modifier = Modifier.weight(1f).homeBleed().height(40.dp),
            state = strip, userScrollEnabled = true,
            contentPadding = PaddingValues(start = 16.dp, end = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically
        ) {
            itemsIndexed(chips, key = { _, label -> label }) { i, label ->
                val selected = topic == label
                val focused = active && i == index
                val shape = RoundedCornerShape(if (focused) 9.dp else 12.dp)
                Box(
                    Modifier.height(24.dp).homeAction(label, focused) { onChoose(i) }
                        .homeRing(focused, if (focused) 9.dp else 12.dp)
                        .background(when {
                            selected -> TvColors.Text
                            focused -> TvColors.Surface3
                            else -> TvColors.Surface2
                        }, shape)
                        .padding(horizontal = 11.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(label, color = when {
                        selected -> TvColors.Background
                        focused -> TvColors.Text
                        else -> TvColors.Secondary
                    }, maxLines = 1, fontSize = 11.5.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        Text(time, fontSize = 14.sp, lineHeight = 17.sp, color = TvColors.Secondary, maxLines = 1)
    }
}

@Composable
private fun HomeShelfRow(
    shelf: HomeShelf,
    cursor: HomeCursor,
    active: Boolean,
    reduced: Boolean,
    lean: Boolean,
    stationary: Boolean,
    holdsEnabled: Boolean,
    viewAll: () -> Unit,
    open: (Int) -> Unit
) {
    val compact = shelf.compact
    val index by remember(cursor, shelf) { derivedStateOf { cursor.column(shelf) } }
    val strip = rememberLazyListState(initialFirstVisibleItemIndex = index)
    DisposableEffect(shelf.key, cursor, strip) {
        cursor.visibleStrips[shelf.key] = strip
        onDispose { cursor.visibleStrips.remove(shelf.key) }
    }
    LaunchedEffect(index, active) {
        if (active) strip.showHomeItem(index, reduced || cursor.repeating, lean, uniformCards = true)
    }
    Column(Modifier.fillMaxWidth().height(if (compact) 161.dp else 217.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 48.dp).height(if (compact) 18.dp else 20.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Text(shelf.title, modifier = Modifier.weight(1f, fill = false),
                fontSize = if (compact) 15.sp else 17.sp,
                lineHeight = if (compact) 18.sp else 20.sp,
                fontWeight = FontWeight.Bold,
                color = if (compact) TvColors.Secondary else TvColors.Text,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (compact) Text("${shelf.cards.size} in progress", fontSize = 11.sp, lineHeight = 14.sp, color = TvColors.Muted)
            Text(if (!active) "View all" else if (holdsEnabled) "View all  ·  Hold OK" else "View all  ·  Info", color = if (active) TvColors.Apricot else TvColors.Muted,
                fontSize = 12.sp, lineHeight = 15.sp, modifier = Modifier.homeAction("View all", false, viewAll))
            if (shelf.key == HOME_LIVE) Box(Modifier.size(6.dp).background(TvColors.Coral, CircleShape))
        }
        LazyRow(
            state = strip, userScrollEnabled = true, modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(if (compact) 12.dp else 14.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 48.dp, top = if (compact) 6.dp else 7.dp)
        ) {
            itemsIndexed(shelf.cards, key = { _, tile -> tile.key }) { i, tile ->
                HomeCard(tile, compact, active && index == i, reduced, lean, stationary && !strip.isScrollInProgress) { open(i) }
            }
        }
    }
}


@Composable
private fun HomeGrid(
    shelf: HomeShelf, cursor: HomeCursor, reduced: Boolean, lean: Boolean, feed: HomeFeed,
    onClose: () -> Unit, open: (Int) -> Unit,
) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        TvDesignViewport {
            val start = remember(shelf.key) { cursor.column(shelf) }
            val anchor = remember { FocusRequester() }
            val grid = rememberLazyGridState(initialFirstVisibleItemIndex = start)
            Column(Modifier.fillMaxSize().background(TvColors.Background).padding(28.dp)) {
                Text(shelf.title, fontWeight = FontWeight.Bold, fontSize = 25.sp, color = TvColors.Text)
                LazyVerticalGrid(
                    columns = GridCells.Fixed(4), state = grid, contentPadding = PaddingValues(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    items(shelf.cards.size, key = { shelf.cards[it].key }) { i ->
                        var focused by remember { mutableStateOf(false) }
                        var armed by remember { mutableStateOf(false) }
                        val target = if (i == start) Modifier.focusRequester(anchor) else Modifier
                        Box(target.onFocusChanged {
                            focused = it.isFocused
                            if (focused) cursor.select(shelf, i) else armed = false
                        }.onPreviewKeyEvent { input ->
                            val key = input.nativeKeyEvent
                            if (key.keyCode != KeyEvent.KEYCODE_DPAD_CENTER &&
                                key.keyCode != KeyEvent.KEYCODE_ENTER && key.keyCode != KeyEvent.KEYCODE_NUMPAD_ENTER) false
                            else {
                                if (key.action == KeyEvent.ACTION_DOWN && key.repeatCount == 0) armed = true
                                if (key.action == KeyEvent.ACTION_UP) {
                                    if (armed && !key.isCanceled) open(i)
                                    armed = false
                                }
                                true
                            }
                        }.focusable()) {
                            HomeCard(shelf.cards[i], false, focused, reduced, lean, false) { open(i) }
                        }
                        if (shelf.canPage && i >= shelf.cards.size - 4) {
                            LaunchedEffect(shelf.cards.size) { feed.more(shelf) }
                        }
                    }
                }
            }
            LaunchedEffect(Unit) {
                withFrameNanos { }
                if (grid.layoutInfo.visibleItemsInfo.any { it.index == start }) anchor.requestFocus()
            }
        }
    }
}
