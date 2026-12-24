package app.tubio.expressive

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import android.view.KeyEvent as AndroidKey
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.liskovsoft.smartyoutubetv2.common.misc.FormatInfoPrefetcher
import com.liskovsoft.smartyoutubetv2.common.prefs.AccountsData
import com.liskovsoft.smartyoutubetv2.common.prefs.SearchData

/** PDF 3–4. Keep the input and both grids alive across keyboard/results transitions. */
@Composable
fun ExpressiveSearch(state: TvUiState, dispatch: (TvAction) -> Unit, seed: String? = null, consumed: () -> Unit = {}) {
    if (!AccountsData.instance(state.activity).isPasswordAccepted) return
    key(state.dataEpoch) {
        SearchContent(state, dispatch, seed, consumed)
    }
}

@Composable
private fun SearchContent(state: TvUiState, dispatch: (TvAction) -> Unit, seed: String?, consumed: () -> Unit) {
    val prefs = SearchData.instance(state.activity)
    val privateSearch = prefs.isSearchHistoryDisabled
    val input = if (privateSearch) remember { SearchInput() } else rememberSaveable(saver = SearchInput.Saver) { SearchInput() }
    val query = input.value.trim()
    var expanded by rememberSaveable { mutableStateOf(false) }
    var filter by rememberSaveable { mutableStateOf(SearchFilter.ALL) }
    var selectedKey by rememberSaveable { mutableIntStateOf(0) }
    var index by rememberSaveable { mutableIntStateOf(0) }
    var retry by remember { mutableIntStateOf(0) }
    var focused by remember { mutableStateOf(false) }
    var restoreResult by remember { mutableStateOf(false) }
    var channelFocused by rememberSaveable { mutableStateOf(false) }
    val editing = !expanded || query.isEmpty()
    val keyboard = remember { List(39) { FocusRequester() } }
    val edit = remember { FocusRequester() }
    val filterStart = remember { FocusRequester() }
    val channelTarget = remember { FocusRequester() }
    val result = remember { FocusRequester() }
    val grid = rememberLazyGridState()
    val previewGrid = rememberLazyGridState()
    val suggestions = if (editing) searchSuggestions(query, prefs) else emptyList()
    val scope = rememberCoroutineScope()
    val pager = remember(query, filter, retry, privateSearch) { searchPager(scope, query, filter, privateSearch) }
    // Reset the collected snapshot immediately on query/filter changes. Account changes
    // replace the entire SearchContent scope via the outer dataEpoch key.
    val feed by key(pager) { pager.state.collectAsState() }
    val channel = remember(feed.videos, editing, filter) {
        if (!editing && filter == SearchFilter.ALL) feed.videos.firstOrNull { it.isChannel } else null
    }
    val videos = remember(feed.videos, channel) {
        if (channel == null) feed.videos else feed.videos.filterNot { it === channel }
    }
    // Do not subscribe the entire search screen to every D-pad move. The requester
    // is needed only when coming back from playback, the rail or the keyboard.
    val position = if (restoreResult && !editing) restoredSearchIndex(index, videos.size) else -1

    fun showKeyboard() {
        FormatInfoPrefetcher.cancel()
        expanded = false
        restoreResult = false
    }
    fun showResults() {
        if (input.value.isNotBlank()) {
            channelFocused = false
            expanded = true
            restoreResult = true
        }
    }
    LaunchedEffect(seed) {
        if (!seed.isNullOrBlank()) {
            input.replace(seed)
            filter = SearchFilter.ALL
            showResults()
            consumed()
        }
    }
    fun openRail() {
        FormatInfoPrefetcher.cancel()
        restoreResult = false
        dispatch(TvAction.Rail)
    }
    val recognition = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { response ->
        if (response.resultCode == Activity.RESULT_OK) {
            val spoken = response.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull { it.isNotBlank() }
            if (spoken != null) {
                input.replace(spoken)
                showResults()
            }
        }
    }
    fun voice() {
        try {
            recognition.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PROMPT, "Search")
            })
        } catch (_: ActivityNotFoundException) {
            showKeyboard()
        } catch (_: SecurityException) {
            showKeyboard()
        }
    }

    BackHandler(enabled = !editing && focused) { showKeyboard() }
    DisposableEffect(Unit) {
        onDispose { FormatInfoPrefetcher.cancel() }
    }
    DisposableEffect(pager) {
        pager.start(preview = editing)
        onDispose { pager.close() }
    }
    DisposableEffect(pager, editing) {
        if (!editing) pager.submit()
        onDispose { if (!editing) pager.cancelAppend() }
    }
    var lastQuery by remember { mutableStateOf(query) }
    LaunchedEffect(query) {
        if (query != lastQuery) {
            lastQuery = query
            index = 0
            channelFocused = false
            grid.scrollToItem(0)
            if (query.isEmpty()) expanded = false
        }
    }
    LaunchedEffect(editing, state.restoreEpoch) {
        if (editing) {
            val target = selectedKey.takeIf { it < 34 + suggestions.size } ?: 0
            keyboard[target].requestFocus()
        } else {
            // During a load there is always an actionable target, even with zero matches.
            if (videos.isEmpty() && channel == null) filterStart.requestFocus()
            restoreResult = true
        }
    }
    LaunchedEffect(restoreResult, editing, feed.loading, videos.size) {
        if (!restoreResult || editing || feed.loading) return@LaunchedEffect
        if (channel != null && (channelFocused || videos.isEmpty())) {
            channelTarget.requestFocus()
        } else if (videos.isNotEmpty()) {
            if (grid.layoutInfo.visibleItemsInfo.none { it.index == position }) {
                grid.scrollToItem(position)
            }
            withFrameNanos { }
            if (restoreResult && !runCatching { result.requestFocus() }.getOrDefault(false)) filterStart.requestFocus()
        } else {
            filterStart.requestFocus()
        }
        restoreResult = false
    }

    Row(
        Modifier.fillMaxSize().onFocusChanged { focused = it.hasFocus }.focusGroup()
            .onPreviewKeyEvent { key ->
                val native = key.nativeKeyEvent
                when {
                    native.action != AndroidKey.ACTION_DOWN -> false
                    native.keyCode == AndroidKey.KEYCODE_VOICE_ASSIST ||
                        native.keyCode == AndroidKey.KEYCODE_SEARCH -> {
                        if (native.repeatCount == 0) voice()
                        true
                    }
                    native.keyCode == AndroidKey.KEYCODE_DEL -> {
                        showKeyboard()
                        input.delete()
                        true
                    }
                    native.keyCode == AndroidKey.KEYCODE_ENTER && editing &&
                        native.device?.keyboardType == android.view.InputDevice.KEYBOARD_TYPE_ALPHABETIC && query.isNotBlank() -> {
                        showResults()
                        true
                    }
                    native.isPrintingKey && !native.isCtrlPressed && !native.isAltPressed &&
                        native.unicodeChar > 0 -> {
                        showKeyboard()
                        input.insert(String(Character.toChars(native.unicodeChar)))
                        true
                    }
                    else -> false
                }
            }
    ) {
        if (editing) {
            SearchKeyboard(
                input, suggestions, keyboard, { selectedKey = it }, ::voice, ::showResults, ::openRail,
                Modifier.width(320.dp).fillMaxHeight().padding(top = 28.dp, bottom = 30.dp)
            )
            Spacer(Modifier.width(32.dp))
            Column(
                Modifier.weight(1f).fillMaxHeight().background(TvColors.Surface1, RoundedCornerShape(topStart = 24.dp))
                    .padding(top = 29.dp)
            ) {
                Row(Modifier.padding(start = 32.dp, end = 39.dp).height(23.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("Top results", color = TvColors.Text, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    if (query.isNotEmpty()) {
                        Text("  for “$query”", color = TvColors.Muted, fontSize = 11.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (query.isEmpty()) {
                    Text("Type a search or use the microphone.", color = TvColors.Secondary, fontSize = 13.sp,
                        modifier = Modifier.padding(start = 32.dp, top = 14.dp))
                } else {
                    SearchResults(videos, feed, true, previewGrid, 0, result, {}, {}, {}, {}, {})
                }
            }
        } else {
            Column(Modifier.width(180.dp).padding(top = 28.dp)) {
                QueryPill(input, false, Modifier.fillMaxWidth().searchKeys {
                    if (it == AndroidKey.KEYCODE_DPAD_LEFT) { openRail(); true } else false
                }, ::showKeyboard)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SearchButton("Edit", Modifier.height(28.dp).focusRequester(edit).searchKeys {
                        if (it == AndroidKey.KEYCODE_DPAD_LEFT) { openRail(); true } else false
                    }, SearchGlyph.Edit, onClick = ::showKeyboard)
                    SearchButton("Voice", Modifier.height(28.dp), SearchGlyph.Voice, onClick = ::voice)
                }
                Spacer(Modifier.height(13.dp))
                Text("Press ← to bring the keyboard back.\nYour query and cursor are kept.",
                    color = TvColors.Muted, fontSize = 11.sp, lineHeight = 17.sp)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f).fillMaxHeight().padding(top = 28.dp)) {
                Row(Modifier.padding(start = 12.dp, end = 47.dp),
                    horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    SearchFilter.entries.forEach { item ->
                        val chip = if (item == SearchFilter.ALL) Modifier.focusRequester(filterStart).searchKeys {
                            it == AndroidKey.KEYCODE_DPAD_LEFT && edit.requestFocus()
                        } else Modifier
                        SearchButton(item.label, chip.height(24.dp), selected = item == filter) {
                            if (item != filter) {
                                FormatInfoPrefetcher.cancel()
                                index = 0
                                channelFocused = false
                                filter = item
                                grid.requestScrollToItem(0)
                            }
                            restoreResult = false
                        }
                    }
                }
                Spacer(Modifier.height(18.dp))
                if (channel != null) {
                    SearchChannel(channel, Modifier.padding(start = 12.dp, end = 47.dp)
                        .focusRequester(channelTarget).onFocusChanged { if (it.isFocused) channelFocused = true }
                        .searchKeys {
                            if (it == AndroidKey.KEYCODE_DPAD_LEFT) { showKeyboard(); true } else false
                        }) { dispatch(TvAction.Open(channel)) }
                    Spacer(Modifier.height(13.dp))
                }
                SearchResults(videos, feed, false, grid, position, result,
                    onPosition = { index = it; channelFocused = false },
                    onEdit = ::showKeyboard,
                    onOpen = { dispatch(TvAction.Open(it)) },
                    onRetry = { retry++; restoreResult = true },
                    onNext = pager::nextPage)
            }
        }
    }
}
