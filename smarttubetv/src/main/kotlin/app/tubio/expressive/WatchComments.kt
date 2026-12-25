package app.tubio.expressive

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.liskovsoft.mediaserviceinterfaces.data.CommentGroup

internal data class CommentEntry(
    val id: String, val author: String, val avatar: String?, val date: String, val text: String,
    val likes: String, val replies: String, val repliesKey: String?, val parent: String? = null
)

/**
 * The comments sheet, navigated by the watch cursor like every other layer: no Android focus and no
 * second window. Immutable; the row after the last comment is Retry or the classic view.
 */
internal data class CommentsPanel(
    val entries: List<CommentEntry> = emptyList(), val focus: Int = 0, val open: String? = null,
    val loading: Boolean = true, val failed: Boolean = false, val next: String? = null
) {
    val footer: Int get() = entries.size

    fun move(delta: Int) = copy(focus = (focus + delta).coerceIn(0, footer))

    val wantsMore: Boolean get() = !loading && !failed && next != null && focus >= entries.size - 3

    fun page(more: List<CommentEntry>, next: String?): CommentsPanel {
        val known = entries.mapTo(HashSet()) { it.id }
        return copy(entries = entries + more.filter { known.add(it.id) }, loading = false,
            failed = false, next = next?.takeIf { it != this.next })
    }

    fun fail() = copy(loading = false, failed = true)

    /**
     * OK on a comment opens its full text (and replies); only one thread is open. OK again, or on one of
     * its replies, closes it and returns to the comment.
     */
    fun toggle(): CommentsPanel {
        val entry = entries.getOrNull(focus) ?: return this
        val id = entry.parent ?: entry.id
        val closed = entries.filter { it.parent == null }
        val target = closed.indexOfFirst { it.id == id }.coerceAtLeast(0)
        return copy(entries = closed, focus = target, open = if (open == id) null else id)
    }

    fun replies(parent: String, list: List<CommentEntry>): CommentsPanel {
        val at = entries.indexOfFirst { it.id == parent }
        if (open != parent || at < 0 || entries.any { it.parent == parent }) return this
        val known = entries.mapTo(HashSet()) { it.id }
        val added = list.filter { known.add(it.id) }.map { it.copy(parent = parent, repliesKey = null) }
        val merged = entries.subList(0, at + 1) + added + entries.subList(at + 1, entries.size)
        val moved = if (focus > at) focus + added.size else focus
        return copy(entries = merged, focus = moved)
    }
}

internal fun commentEntries(group: CommentGroup?): List<CommentEntry> = group?.comments.orEmpty()
    .filter { !it.isEmpty && !it.message.isNullOrBlank() }
    .mapIndexed { index, item ->
        CommentEntry(
            id = item.id?.takeIf { it.isNotBlank() } ?: "${item.authorName}:${item.message.hashCode()}:$index",
            author = item.authorName.orEmpty(), avatar = item.authorPhoto, date = item.publishedDate.orEmpty(),
            text = item.message.orEmpty(), likes = item.likeCount.orEmpty(), replies = item.replyCount.orEmpty(),
            repliesKey = item.nestedCommentsKey?.takeIf { it.isNotBlank() && !item.replyCount.isNullOrBlank() },
        )
    }

@Composable
internal fun WatchCommentsPanel(panel: CommentsPanel, animate: Boolean, dismiss: () -> Unit, pick: (Int) -> Unit) {
    val list = rememberLazyListState()
    val glide = rememberGlide(list)
    LaunchedEffect(panel.focus, panel.open, panel.entries.size) {
        val info = list.layoutInfo
        val row = info.visibleItemsInfo.firstOrNull { it.index == panel.focus }
        if (row == null) list.scrollToItem(panel.focus)
        else {
            val delta = watchReveal(row.offset, row.size, info.viewportStartOffset, info.viewportEndOffset)
            if (delta != 0) {
                if (animate) glide.by(list, delta.toFloat()) else glide.jump(list, delta.toFloat())
            }
        }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterEnd) {
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(
            listOf(Color.Transparent, Color.Black.copy(.45f)))).watchTarget("Close comments") { dismiss() })
        Column(Modifier.padding(end = 28.dp).width(390.dp).fillMaxHeight(.92f)
            .background(TvColors.Surface1, RoundedCornerShape(26.dp)).padding(14.dp)) {
            WatchLabel("Comments", 19, weight = 720,
                modifier = Modifier.padding(start = 8.dp, top = 3.dp, bottom = 10.dp).semantics { heading() })
            LazyColumn(Modifier.weight(1f), state = list, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                itemsIndexed(panel.entries, key = { _, v -> v.id }, contentType = { _, v -> v.parent == null }) { i, entry ->
                    val open = panel.open != null && (panel.open == entry.id || panel.open == entry.parent)
                    CommentRow(entry, i == panel.focus, open) { pick(i) }
                }
                item(key = "footer", contentType = "footer") {
                    val focused = panel.focus == panel.footer
                    Column(Modifier.fillMaxWidth().commentPlate(focused)
                        .watchTarget(if (panel.failed) "Retry" else "Classic view", focused) { pick(panel.footer) }
                        .padding(horizontal = 12.dp, vertical = 9.dp)) {
                        when {
                            panel.loading && panel.entries.isEmpty() -> WatchLabel("Loading comments…", 12, TvColors.Secondary)
                            panel.failed -> WatchLabel("Couldn’t load comments · OK to retry", 12, TvColors.Apricot, 650)
                            else -> {
                                if (panel.entries.isEmpty()) WatchLabel("No comments yet", 12, TvColors.Secondary)
                                else if (panel.loading) WatchLabel("Loading more…", 12, TvColors.Secondary)
                                WatchLabel("Open classic view to like or reply", 11, TvColors.Muted)
                            }
                        }
                    }
                }
            }
            WatchLabel("↑ ↓  Move      OK  Expand      Back  Close", 11, TvColors.Secondary, 550,
                Modifier.padding(start = 8.dp, top = 10.dp))
        }
    }
}

/** Drawn, not laid out: moving focus must not remeasure a long comment. */
private fun Modifier.commentPlate(focused: Boolean) = drawBehind {
    if (focused) {
        val radius = CornerRadius(14.dp.toPx())
        drawRoundRect(TvColors.Selected, cornerRadius = radius)
        drawRoundRect(TvColors.Ring, cornerRadius = radius, style = Stroke(2.dp.toPx()))
    }
}

@Composable
private fun CommentRow(entry: CommentEntry, focused: Boolean, open: Boolean, click: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = if (entry.parent != null) 26.dp else 0.dp).commentPlate(focused)
        .watchTarget("${entry.author}: ${entry.text}", focused, click).padding(horizontal = 10.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        val avatar = Modifier.size(24.dp).clip(CircleShape)
        if (entry.avatar.isNullOrBlank()) WatchAvatar(entry.author, avatar)
        else TvArtwork(entry.avatar, avatar)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            WatchLabel(listOf(entry.author, entry.date).filter { it.isNotBlank() }.joinToString(" · "), 10, TvColors.Muted)
            WatchLabel(entry.text, 12, lines = if (open) 16 else 3)
            val meta = listOfNotNull(
                entry.likes.takeIf { it.isNotBlank() }?.let { "♡ $it" },
                entry.replies.takeIf { it.isNotBlank() && entry.parent == null }?.let {
                    if (it.all(Char::isDigit)) "$it replies" else it
                },
            ).joinToString("   ")
            if (meta.isNotEmpty()) WatchLabel(meta, 10, TvColors.Apricot, 600)
        }
    }
}
