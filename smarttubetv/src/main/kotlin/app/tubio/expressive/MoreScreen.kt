package app.tubio.expressive

import android.animation.ValueAnimator
import android.text.format.DateFormat
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup
import com.liskovsoft.smartyoutubetv2.common.app.presenters.SearchPresenter
import com.liskovsoft.smartyoutubetv2.common.prefs.AccountsData
import com.liskovsoft.smartyoutubetv2.common.prefs.GeneralData
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager
import io.reactivex.android.schedulers.AndroidSchedulers
import io.reactivex.schedulers.Schedulers
import kotlinx.coroutines.delay
import java.util.Date

private const val RESULTS_COLUMNS = 4

private data class MoreFeature(
    val glyph: MoreGlyph, val description: String, val fill: Color,
)
private val features = listOf(
    MoreFeature(MoreGlyph.Shorts, "Quick hits, sized for the big screen", Color(0xFF392A23)),
    MoreFeature(MoreGlyph.Live, "Streams happening right now", Color(0xFF1E2929)),
    MoreFeature(MoreGlyph.Gaming, "Let’s plays, speedruns and reviews", Color(0xFF262131)),
)
private val shortcuts = listOf(MoreGlyph.Podcasts, MoreGlyph.Learning, MoreGlyph.Sports,
    MoreGlyph.Trending, MoreGlyph.Settings)

// Hold the groups with their cards because Video only has a weak reference to its group.
private class MoreFeed {
    val groups = mutableListOf<VideoGroup>()
    private val seen = HashSet<String>()
    val cards = mutableStateListOf<Video>()
    var preview by mutableStateOf(emptyList<Video>())
        private set
    var loading by mutableStateOf(true)
    var failed by mutableStateOf(false)

    fun append(batch: List<VideoGroup>) {
        val fresh = ArrayList<Video>()
        // Keep the first five live-first, preserving feed order without re-sorting
        // or copying every previously received item on each emission.
        val picks = preview.toMutableList()
        for (group in batch) {
            val before = fresh.size
            for (video in group.videos) {
                val id = video.videoId
                if (video.isContinuation || video.isUnplayable || id.isNullOrBlank() || !seen.add(id)) continue
                fresh.add(video)
                if (video.isLive) {
                    val insert = picks.indexOfFirst { !it.isLive }
                    if (insert >= 0) {
                        picks.add(insert, video)
                        if (picks.size > 5) picks.removeAt(5)
                        continue
                    }
                }
                if (picks.size < 5) picks.add(video)
            }
            if (fresh.size > before) groups.add(group)
        }
        if (fresh.isNotEmpty()) {
            cards.addAll(fresh)
            preview = picks
        }
    }
}

@Composable
private fun rememberMoreFeed(state: TvUiState, category: MoreGlyph, attempt: Int): MoreFeed {
    val feed = remember(state.dataEpoch, category, attempt) { MoreFeed() }
    DisposableEffect(feed) {
        val service = YouTubeServiceManager.instance().contentService
        val result = when (category) {
            MoreGlyph.Live -> service.liveObserve
            MoreGlyph.Sports -> service.sportsObserve
            MoreGlyph.Trending -> service.trendingObserve
            else -> service.gamingObserve
        }
        val request = result.subscribeOn(Schedulers.io())
            // VideoGroup touches profile-specific prefs and progress; preserve presenter threading.
            .observeOn(AndroidSchedulers.mainThread())
            .map { rows -> rows.filterNotNull().map { VideoGroup.from(it) } }
            .subscribe({ feed.append(it) }, {
                feed.failed = true
                feed.loading = false
            }, { feed.loading = false })
        onDispose { request.dispose() }
    }
    return feed
}

@Composable
fun ExpressiveMore(state: TvUiState, dispatch: (TvAction) -> Unit) {
    val activity = state.activity
    if (!AccountsData.instance(activity).isPasswordAccepted || GeneralData.instance(activity).isChildModeEnabled) {
        LaunchedEffect(activity, state.dataEpoch) { dispatch(TvAction.LegacyHome) }
        return
    }
    var section by rememberSaveable(state.dataEpoch) { mutableStateOf<MoreGlyph?>(null) }
    var attempt by remember(state.dataEpoch) { mutableIntStateOf(0) }
    var last by rememberSaveable(state.dataEpoch) { mutableIntStateOf(0) }
    val active = section
    val feed = rememberMoreFeed(state, active ?: MoreGlyph.Gaming, attempt)
    if (active != null) {
        key(active) {
            MoreResults(state, active, feed, dispatch,
                onRetry = { attempt++ }, onReturn = { section = null })
        }
        return
    }
    val videos = feed.preview
    val targets = remember { List(13) { FocusRequester() } }
    fun select(item: MoreGlyph) {
        when (item) {
            MoreGlyph.Settings -> dispatch(TvAction.Navigate(TvPage.Settings))
            MoreGlyph.Shorts -> dispatch(TvAction.Navigate(TvPage.Shorts))
            // No native podcasts or learning section exists in ContentService.
            MoreGlyph.Podcasts, MoreGlyph.Learning -> SearchPresenter.instance(activity).startSearch(item.name)
            else -> section = item
        }
    }
    LaunchedEffect(state.restoreEpoch, state.dataEpoch) {
        val retryVisible = videos.isEmpty() && !feed.loading
        val safeLast = if (last in 0..7 || last - 8 in videos.indices || (last == 8 && retryVisible)) last else 0
        targets[safeLast].requestFocus()
    }
    fun at(index: Int) = Modifier.focusRequester(targets[index])
        .onFocusChanged { if (it.isFocused) last = index }
        .onPreviewKeyEvent { e ->
            val key = e.nativeKeyEvent
            when (key.keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> if (index == 0 || index == 3 || index == 8) {
                    if (key.action == KeyEvent.ACTION_DOWN && key.repeatCount == 0) dispatch(TvAction.Rail)
                    true
                } else false
                KeyEvent.KEYCODE_DPAD_RIGHT -> index == 2 || index == 7 ||
                    (index >= 8 && index - 8 >= videos.lastIndex)
                KeyEvent.KEYCODE_DPAD_UP -> index < 3
                KeyEvent.KEYCODE_DPAD_DOWN -> index >= 8 || (index >= 3 && videos.isEmpty() && feed.loading)
                else -> false
            }
        }

    Column(Modifier.fillMaxSize().padding(top = 24.dp, end = 48.dp)) {
        Row(Modifier.fillMaxWidth().height(32.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("More", color = TvColors.Text, fontSize = 28.sp, lineHeight = 32.sp,
                fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f))
            MoreClock(state)
        }
        Spacer(Modifier.height(19.dp))
        Row(Modifier.fillMaxWidth().padding(end = 8.dp).height(190.dp).focusGroup(), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            features.forEachIndexed { i, feature ->
                MoreTile(at(i).weight(1f).fillMaxHeight(), feature.fill, true, { select(feature.glyph) }) {
                    MoreArt(feature.glyph, Modifier.fillMaxSize())
                    if (feature.glyph == MoreGlyph.Live) {
                        MoreBadge("● LIVE", true, Modifier.align(Alignment.TopEnd).padding(20.dp))
                    }
                    Column(Modifier.align(Alignment.BottomStart).padding(start = 17.dp, end = 10.dp, bottom = 16.dp)) {
                        Box(Modifier.size(30.dp).background(Color(0x66000000), RoundedCornerShape(10.dp)),
                            contentAlignment = Alignment.Center) {
                            MoreIcon(feature.glyph, TvColors.Text, Modifier.size(18.dp))
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(feature.glyph.name, color = Color.White, fontSize = 25.sp,
                            lineHeight = 30.sp, fontWeight = FontWeight.ExtraBold)
                        Spacer(Modifier.height(3.dp))
                        Text(feature.description, color = TvColors.Secondary, fontSize = 12.sp,
                            lineHeight = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        Spacer(Modifier.height(30.dp))
        Row(Modifier.fillMaxWidth().height(60.dp).padding(end = 13.dp).focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(15.dp)) {
            shortcuts.forEachIndexed { i, glyph ->
                MoreTile(at(i + 3).weight(1f).fillMaxHeight(), TvColors.Surface2, false, { select(glyph) }) {
                    Row(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(30.dp).background(TvColors.Surface4, RoundedCornerShape(10.dp)),
                            contentAlignment = Alignment.Center) {
                            MoreIcon(glyph, if (glyph == MoreGlyph.Settings) TvColors.Apricot else TvColors.Secondary,
                                Modifier.size(18.dp))
                        }
                        Spacer(Modifier.width(10.dp))
                        Text(glyph.name, color = TvColors.Text, fontSize = 15.sp, lineHeight = 18.sp,
                            fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        Text(if (videos.any { it.isLive }) "Live in Gaming" else "Gaming", color = TvColors.Secondary,
            fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(3.dp))
        if (videos.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(end = 24.dp).focusGroup(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                videos.forEachIndexed { i, video ->
                    MoreVideo(video, at(i + 8).weight(1f)) { dispatch(TvAction.Open(video)) }
                }
                repeat(5 - videos.size) { Spacer(Modifier.weight(1f)) }
            }
        } else if (feed.loading) {
            Row(Modifier.fillMaxWidth().padding(end = 24.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                repeat(5) {
                    Spacer(Modifier.weight(1f).aspectRatio(16f / 9f).background(TvColors.Surface2, RoundedCornerShape(8.dp)))
                }
            }
        } else {
            MoreRetry(feed.failed, at(8)) { targets[2].requestFocus(); attempt++ }
        }
    }
}

@Composable
private fun MoreClock(state: TvUiState) {
    val clock = remember(state.restoreEpoch) { DateFormat.getTimeFormat(state.activity) }
    var time by remember(clock) { mutableStateOf(clock.format(Date())) }
    LaunchedEffect(clock) {
        while (true) {
            delay(60_000L - System.currentTimeMillis() % 60_000L)
            time = clock.format(Date())
        }
    }
    Text(time, color = TvColors.Secondary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
}

@Composable
private fun MoreResults(
    state: TvUiState,
    section: MoreGlyph,
    feed: MoreFeed,
    dispatch: (TvAction) -> Unit,
    onRetry: () -> Unit,
    onReturn: () -> Unit,
) {
    val back = remember { FocusRequester() }
    val retry = remember { FocusRequester() }
    var returnToRetry by remember { mutableStateOf(false) }
    val grid = rememberLazyGridState()
    var focusedVideo by rememberSaveable { mutableStateOf<String?>(null) }
    val requesters = remember { mutableMapOf<String, FocusRequester>() }
    var inResults by remember { mutableStateOf(false) }
    BackHandler(enabled = inResults, onBack = onReturn)
    fun Modifier.leftToRail() = onPreviewKeyEvent { event ->
        val key = event.nativeKeyEvent
        if (key.keyCode != KeyEvent.KEYCODE_DPAD_LEFT) false
        else {
            if (key.action == KeyEvent.ACTION_DOWN && key.repeatCount == 0) dispatch(TvAction.Rail)
            true
        }
    }
    LaunchedEffect(state.restoreEpoch) {
        val target = if (returnToRetry && feed.cards.isEmpty() && !feed.loading) retry
            else focusedVideo?.let { requesters[it] }
        if (target == null || !target.requestFocus()) back.requestFocus()
    }
    Column(Modifier.fillMaxSize().onFocusChanged { inResults = it.hasFocus }.focusGroup()
        .padding(top = 24.dp, end = 48.dp, bottom = 18.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(15.dp),
            verticalAlignment = Alignment.CenterVertically) {
            MoreTile(Modifier.focusRequester(back).height(38.dp).width(90.dp).leftToRail()
                .focusProperties {
                    up = FocusRequester.Cancel
                    if (feed.cards.isEmpty() && feed.loading) down = FocusRequester.Cancel
                }
                .onFocusChanged {
                    if (it.isFocused) {
                        focusedVideo = null
                        returnToRetry = false
                    }
                },
                TvColors.Surface2, false, onReturn) {
                Text("‹  More", color = TvColors.Text, fontSize = 14.sp, modifier = Modifier.align(Alignment.Center))
            }
            Text(section.name, color = TvColors.Text, fontSize = 28.sp, lineHeight = 32.sp,
                fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f))
            MoreClock(state)
        }
        if (feed.cards.isEmpty()) {
            Spacer(Modifier.height(22.dp))
            if (feed.loading) Text("Loading…", color = TvColors.Secondary)
            else MoreRetry(feed.failed, Modifier.focusRequester(retry).leftToRail()
                .onFocusChanged { if (it.isFocused) returnToRetry = true }
                .focusProperties {
                    up = back
                    down = FocusRequester.Cancel
                }) { back.requestFocus(); onRetry() }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(RESULTS_COLUMNS), state = grid,
                contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 22.dp, bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                itemsIndexed(feed.cards, key = { _, v -> v.videoId }) { index, video ->
                    val id = video.videoId
                    val requester = remember(id) { FocusRequester() }
                    DisposableEffect(id) {
                        requesters[id] = requester
                        onDispose { if (requesters[id] === requester) requesters.remove(id) }
                    }
                    MoreVideo(video, Modifier.fillMaxWidth().focusRequester(requester)
                        .then(if (index % RESULTS_COLUMNS == 0) Modifier.leftToRail() else Modifier)
                        .focusProperties {
                            if (index < RESULTS_COLUMNS) up = back
                            if (index / RESULTS_COLUMNS == feed.cards.lastIndex / RESULTS_COLUMNS) {
                                down = FocusRequester.Cancel
                            }
                        }
                        .onFocusChanged { if (it.isFocused) focusedVideo = id }) { dispatch(TvAction.Open(video)) }
                }
            }
        }
    }
}

@Composable
private fun MoreRetry(failed: Boolean, modifier: Modifier, onRetry: () -> Unit) {
    MoreTile(modifier.height(42.dp).width(260.dp), TvColors.Surface2, false, onRetry) {
        Text(if (failed) "Couldn’t load videos. Try again" else "No videos available. Refresh",
            color = TvColors.Text, fontSize = 13.sp, modifier = Modifier.align(Alignment.Center))
    }
}

@Composable
private fun MoreTile(
    modifier: Modifier, fill: Color, feature: Boolean, activate: () -> Unit,
    content: @Composable BoxScope.() -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val progress = moreFocus(focused)
    val radius = if (feature) 20.dp else 14.dp
    Box(
        modifier.zIndex(if (focused) 1f else 0f).moreSelectable({ focused = it }, activate)
            .moreLift(progress, radius.value, if (feature) .05f else .025f)
            .clip(RoundedCornerShape(radius)).background(if (!feature && focused) TvColors.Surface3 else fill),
        content = content,
    )
}

@Composable
private fun MoreVideo(video: Video, modifier: Modifier, activate: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val progress = moreFocus(focused)
    val radius = 10f
    Column(modifier.zIndex(if (focused) 1f else 0f).moreSelectable({ focused = it }, activate)) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)
            .moreLift(progress, radius, .05f).clip(RoundedCornerShape(radius.dp))) {
            TvArtwork(video.getCardImageUrl() ?: video.bgImageUrl, Modifier.fillMaxSize())
            if (video.isLive && !video.isUpcoming) {
                MoreBadge("● LIVE", true, Modifier.align(Alignment.TopStart).padding(6.dp))
            } else if (!video.badge.isNullOrBlank()) {
                MoreBadge(video.badge, false, Modifier.align(Alignment.BottomEnd).padding(5.dp))
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(video.getTitle().orEmpty(), fontWeight = FontWeight.SemiBold,
            color = TvColors.Text, fontSize = 11.5.sp, lineHeight = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(video.getSecondTitle()?.toString() ?: video.getAuthor().orEmpty(), color = TvColors.Muted,
            fontSize = 10.sp, lineHeight = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun MoreBadge(label: String, live: Boolean, modifier: Modifier) {
    Text(label, color = if (live) TvColors.Background else TvColors.Text,
        fontSize = 10.sp, lineHeight = 12.sp, maxLines = 1, fontWeight = FontWeight.Bold,
        modifier = modifier.background(if (live) TvColors.Coral else Color(0xD0000000), RoundedCornerShape(5.dp))
            .padding(horizontal = 5.dp, vertical = 2.dp))
}

@Composable
private fun Modifier.moreSelectable(focus: (Boolean) -> Unit, open: () -> Unit): Modifier =
    onFocusChanged { focus(it.isFocused) }.clickable(
        interactionSource = remember { MutableInteractionSource() }, indication = null,
        role = Role.Button, onClick = open,
    )

@Composable
private fun moreFocus(focused: Boolean) = animateFloatAsState(
    if (focused) 1f else 0f, tween(if (ValueAnimator.areAnimatorsEnabled()) 115 else 0,
        easing = CubicBezierEasing(.05f, .7f, .1f, 1f)), label = "Category focus",
)

// Read the animated state only in the layer/draw phases. Neither the card's
// text nor its artwork and clip shape should recompose on every focus frame.
private fun Modifier.moreLift(progress: State<Float>, radius: Float, lift: Float): Modifier =
    graphicsLayer {
        scaleX = 1f + lift * progress.value
        scaleY = scaleX
    }.drawBehind {
        val alpha = progress.value.coerceIn(0f, 1f)
        if (alpha > 0f) {
            val d = 3.dp.toPx()
            drawRoundRect(
                color = TvColors.Ring.copy(alpha = alpha), topLeft = Offset(-d, -d),
                size = Size(size.width + 2 * d, size.height + 2 * d),
                cornerRadius = CornerRadius(radius.dp.toPx() + d), style = Stroke(2.dp.toPx()),
            )
        }
    }
