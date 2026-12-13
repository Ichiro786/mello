package app.tubio.expressive

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager

private const val CREATOR_ALL = "all"
private enum class UploadFilter(val label: String) {
    ALL("All videos"), LIVE("Live"), UNWATCHED("Unwatched");

    fun retain(v: Video) = !v.videoId.isNullOrBlank() && when (this) {
        ALL -> true
        LIVE -> v.isLive && !v.isUpcoming
        UNWATCHED -> v.percentWatched <= 0f
    }
}

@Composable
fun ExpressiveSubscriptions(state: TvUiState, dispatch: (TvAction) -> Unit) {
    key(state.dataEpoch) {
        val signed = YouTubeServiceManager.instance().signInService.isSigned && !state.collectionLocked()
        var filter by rememberSaveable { mutableStateOf(UploadFilter.ALL) }
        val focus = rememberCollectionFocus(state, if (signed) CREATOR_ALL else "sub-sign-in",
            if (signed) "subs:${filter.name}" else "sub-sign-in")
        var creator by remember { mutableStateOf(CREATOR_ALL) }
        val channels = collectionFeed(state, "creators", signed) { subscribedChannelsObserve }
        val feed = collectionFeed(state, "subscriptions", signed) { subscriptionsObserve }
        val creators = remember(channels?.items) {
            channels?.items.orEmpty().filter { it.mediaItem != null && (it.channelId != null || it.reloadPageKey != null) }
                .distinctBy(Video::creatorKey)
        }
        val selected = remember(creators, creator) {
            if (creator == CREATOR_ALL) null else creators.firstOrNull { it.creatorKey == creator }
        }
        val uploads = collectionFeed(state, "creator:$creator", selected != null) {
            getGroupObserve(requireNotNull(selected?.mediaItem))
        }
        val all = remember(feed?.items, filter) {
            feed?.items.orEmpty().filter(filter::retain).distinctBy { it.videoId }
        }
        val chosen = remember(uploads?.items, filter) {
            uploads?.items.orEmpty().filter(filter::retain).distinctBy { it.videoId }
        }
        val liveChannels = remember(feed?.items) {
            buildSet<String> {
                for (video in feed?.items.orEmpty()) {
                    if (!video.isLive || video.isUpcoming) continue
                    video.channelId?.let { add(it) }
                    video.getAuthor()?.let { add(it) }
                }
            }
        }
        val showRail = { dispatch(TvAction.Rail) }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 22.dp, bottom = 28.dp)) {
            Row(Modifier.fillMaxWidth().height(36.dp).padding(end = 47.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Subscriptions", Modifier.weight(1f), color = TvColors.Text, fontWeight = FontWeight.ExtraBold,
                    fontSize = 28.sp, lineHeight = 33.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (signed) for (choice in UploadFilter.entries) {
                    CollectionButton(choice.label, focus, "subs:${choice.name}", active = filter == choice,
                        onKey = { key ->
                            when {
                                key == Key.DirectionLeft && choice == UploadFilter.ALL -> { showRail(); true }
                                key == Key.DirectionDown -> focus.request(creator) || focus.request(CREATOR_ALL)
                                else -> false
                            }
                        }) { filter = choice }
                }
                Spacer(Modifier.width(5.dp))
                CollectionTime()
            }
            if (!signed) {
                CollectionNotice("Sign in to see your subscriptions.", "Switch profile", focus,
                    "sub-sign-in", showRail) { dispatch(TvAction.LegacyProfile) }
                return@Column
            }

            Spacer(Modifier.height(4.dp))
            LazyRow(
                Modifier.fillMaxWidth().offset(x = (-8).dp).focusRestorer().focusGroup(),
                contentPadding = PaddingValues(top = 6.dp, bottom = 5.dp, end = 32.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                item(key = CREATOR_ALL) {
                    CreatorAvatar(null, selected == null, false, focus,
                        { key ->
                            if (key == Key.DirectionLeft) { showRail(); true }
                            else key == Key.DirectionUp && focus.request("subs:${filter.name}")
                        }) { creator = CREATOR_ALL }
                }
                itemsIndexed(creators, key = { _, channel -> channel.creatorKey }) { index, channel ->
                    // The TV guide may supply only a reload token, not a channel ID.
                    val live = channel.isLive || channel.channelId in liveChannels ||
                        (channel.channelId == null && channel.getTitle() in liveChannels)
                    CreatorAvatar(channel, channel.creatorKey == creator, live, focus,
                        { key -> key == Key.DirectionUp && focus.request("subs:${filter.name}") },
                        onVisit = { if (index >= creators.size - 3) channels?.more() }) {
                        creator = channel.creatorKey
                    }
                }
                if (channels?.failed == true) item {
                    CollectionButton("Retry creators", focus, "retry-creators") {
                        if (channels.canContinue) channels.more() else channels.reload()
                    }
                }
            }

            val toCreators = { focus.request(creator) || focus.request(CREATOR_ALL) }
            if (selected != null && uploads != null) {
                key(creator, filter) {
                    SubscriptionsRow(selected.getTitle().orEmpty(), chosen, uploads, "creator:$creator",
                        focus, dispatch, toCreators, selected)
                }
                Row(Modifier.padding(start = 5.dp, top = 2.dp, bottom = 9.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("↑  Back to creators", color = TvColors.Muted, fontSize = 11.sp, lineHeight = 14.sp)
                    Text("↓  Everyone’s uploads", color = TvColors.Muted, fontSize = 11.sp, lineHeight = 14.sp)
                }
            }
            if (feed != null) key(filter) {
                SubscriptionsRow("Latest from everyone", all, feed, "all:${filter.name}", focus, dispatch,
                    if (selected == null) toCreators else null)
            }
        }
    }
}

@Composable
private fun SubscriptionsRow(
    title: String, cards: List<Video>, feed: CollectionFeed, id: String,
    focus: CollectionFocus, dispatch: (TvAction) -> Unit, onUp: (() -> Boolean)?,
    channel: Video? = null,
) {
    Row(Modifier.fillMaxWidth().padding(end = 40.dp).height(27.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, color = TvColors.Text, fontWeight = FontWeight.Bold, fontSize = 18.sp,
            lineHeight = 21.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max=385.dp))
        if (channel != null) {
            val count = cards.count { it.hasNewContent }
            val summary = listOfNotNull(if (count > 0) "$count new" else null, channel.subscriberCount)
                .joinToString(" · ")
            if (summary.isNotBlank()) Text(summary, color = TvColors.Secondary, fontSize = 11.sp, maxLines = 1)
            // A real route to the entire channel, not a fabricated notification setting.
            CollectionButton("All uploads", focus, "$id:open") { dispatch(TvAction.Open(channel)) }
        }
    }
    val rail = { dispatch(TvAction.Rail) }
    when {
        cards.isNotEmpty() -> CollectionShelf(id, cards, 192.dp, 9.dp, focus, dispatch, rail, feed::more, onUp, feed.failed)
        feed.loading -> Text("Loading…", Modifier.padding(vertical = 10.dp), color = TvColors.Secondary, fontSize = 14.sp)
        feed.canContinue -> CollectionNotice("No matches in these uploads.", "Load more", focus, "$id:more", rail, feed::more)
        feed.failed -> CollectionNotice("Couldn’t load uploads.", "Retry", focus, "$id:retry", rail, feed::reload)
        else -> CollectionNotice("No matching uploads.", "Open subscriptions", focus, "$id:legacy", rail) {
            dispatch(TvAction.LegacySection(MediaGroup.TYPE_SUBSCRIPTIONS))
        }
    }
}

@Composable
private fun CreatorAvatar(
    channel: Video?, chosen: Boolean, live: Boolean, focus: CollectionFocus,
    onKey: (Key) -> Boolean, onVisit: () -> Unit = {}, onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val active = focused || (chosen && channel != null)
    val name = channel?.getTitle() ?: "All"
    val initials = remember(name) { name.split(' ').filter { it.isNotBlank() }.take(2).joinToString("") { it.take(1) }.uppercase() }
    Column(Modifier.width(76.dp).height(88.dp).semantics { selected = chosen }
        .collectionTarget(focus, channel?.creatorKey ?: CREATOR_ALL, {
            if (it && !focused) onVisit()
            focused = it
        }, onKey, onClick),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.height(66.dp).width(65.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(56.dp)
                .browseArtworkFocus(active, ring = when {
                    focused -> TvColors.Ring
                    live -> TvColors.Coral
                    active -> TvColors.Apricot
                    else -> null
                }, avatar = true)
                .background(if (channel == null) TvColors.Surface2 else TvColors.Selected),
                contentAlignment = Alignment.Center) {
                when {
                    channel == null -> CollectionIcon("all", TvColors.Secondary)
                    !channel.getCardImageUrl().isNullOrBlank() -> TvArtwork(channel.getCardImageUrl(), Modifier.matchParentSize())
                    else -> Text(initials, color = TvColors.Text, fontSize = 21.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }
            if (live) Text("LIVE", modifier = Modifier.align(Alignment.BottomCenter)
                .background(TvColors.Coral, RoundedCornerShape(4.dp)).padding(horizontal = 4.dp),
                fontWeight = FontWeight.Bold, fontSize = 9.sp, lineHeight = 12.sp, color = Color.Black)
            if (channel?.hasNewContent == true) Box(Modifier.align(Alignment.TopEnd).offset((-4).dp, 4.dp)
                .size(13.dp).background(TvColors.Apricot, CircleShape)
                .border(2.dp, TvColors.Background, CircleShape))
        }
        Text(name, fontSize=11.sp, lineHeight=15.sp, maxLines=1, overflow=TextOverflow.Ellipsis,
            color = if (active) TvColors.Text else TvColors.Secondary,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal)
    }
}
