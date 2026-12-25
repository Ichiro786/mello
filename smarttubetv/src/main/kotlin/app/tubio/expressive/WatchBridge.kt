package app.tubio.expressive

import android.animation.ValueAnimator
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers.CommentsController
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers.HQDialogController
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager.PlayerConstants
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager.PlayerUI
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionCategory
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter
import com.liskovsoft.smartyoutubetv2.common.app.presenters.PlaybackPresenter
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem
import com.liskovsoft.smartyoutubetv2.common.prefs.AccountsData
import com.liskovsoft.smartyoutubetv2.common.prefs.AppPrefs
import com.liskovsoft.smartyoutubetv2.common.prefs.GeneralData
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData
import com.liskovsoft.smartyoutubetv2.common.utils.AppDialogUtil
import com.liskovsoft.smartyoutubetv2.tv.R
import com.liskovsoft.smartyoutubetv2.tv.ui.common.LeanbackActivity
import com.liskovsoft.smartyoutubetv2.tv.ui.playback.PlaybackFragment
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager
import io.reactivex.android.schedulers.AndroidSchedulers
import io.reactivex.disposables.Disposable
import io.reactivex.schedulers.Schedulers

internal data class WatchTile(
    val video: Video, val title: String, val subtitle: String,
    val image: String?, val badge: String?, val author: String
)
internal data class WatchState(
    val title: String, val author: String, val detail: String,
    val position: Long, val duration: Long, val playing: Boolean,
    val live: Boolean, val quality: String, val speed: String,
    val cc: Boolean, val liked: Boolean, val disliked: Boolean,
    val subscribed: Boolean, val subscriberCount: String, val likes: String,
    val description: String, val chapters: List<Pair<Long, String>>,
    val suggestions: List<WatchTile>, val mode: String, val fromAuthor: Boolean,
    val canFilter: Boolean, val region: WatchRegion, val index: Int,
    val reducedMotion: Boolean, val time: String, val options: WatchOptionState?, val owner: WatchScope,
    val advancing: Boolean, val speedFactor: Float, val preview: android.graphics.Bitmap? = null,
) {
    val progress: Float get() = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val sheet: Boolean get() = region == WatchRegion.RECOMMENDATIONS || region == WatchRegion.FILTERS
}

/** A visual cursor bookmark only. Never keep a native callback, view, or key press. */
internal class WatchNativeReturn {
    private class Bookmark(val video: String, val button: WatchButton, val short: Boolean)
    private var pending: Bookmark? = null

    fun remember(videoId: String?, button: WatchButton?, nativeShown: Boolean, short: Boolean = false) {
        clear()
        if (!nativeShown || videoId.isNullOrBlank() || button == null) return
        val valid = if (short) {
            button == WatchButton.MORE || button == WatchButton.COMMENTS || button == WatchButton.SHARE
        } else {
            button == WatchButton.QUALITY || button == WatchButton.CC ||
                button == WatchButton.SPEED || button == WatchButton.MORE ||
                button == WatchButton.SETTINGS || button == WatchButton.COMMENTS
        }
        if (valid) pending = Bookmark(videoId, button, short)
    }

    fun clear() { pending = null }

    fun restore(videoId: String?, cursor: WatchCursor) {
        val mark = pending ?: return
        clear()
        if (mark.video != videoId) return
        if (mark.short && cursor.region == WatchRegion.SHORT) cursor.focusShort(mark.button)
        if (!mark.short && cursor.region == WatchRegion.TRANSPORT) cursor.focusTransport(mark.button)
    }
}

/**
 * D-pad chrome for both foreground Browse and the background-capable activity.
 * PlaybackFragment owns the one video surface, captions, transport and media session.
 */
class WatchBridge(
    private val activity: LeanbackActivity,
    private val player: PlaybackFragment
) : DefaultLifecycleObserver {
    private val handler = Handler(Looper.getMainLooper())
    private val presenter = PlaybackPresenter.instance(activity)
    private val dialogs = AppDialogPresenter.instance(activity)
    private val accessibility = activity.getSystemService(AccessibilityManager::class.java)
    private var root: ViewGroup? = null
    private var captions: View? = null
    private var captionOrigin: Float? = null
    private var shown by mutableStateOf(false)
    private var frame by mutableStateOf<WatchState?>(null)
    private val cursor = WatchCursor()
    private val region get() = cursor.region
    private val index get() = cursor.index
    private val presses = WatchPressGate()
    private var pendingOk: Long? = null
    private var confirm: (() -> Unit)? = null
    private var comments by mutableStateOf<CommentsPanel?>(null)
    private var commentsKey: String? = null
    private var commentsRequest: Disposable? = null
    private var repliesRequest: Disposable? = null
    private var pill by mutableStateOf<SeekPill?>(null)
    private var quickPress: Long? = null
    private val hidePill = Runnable { pill = null }
    /** A lone press on a hidden overlay still ends on the seek bar; a second press cancels this. */
    private val expandSeek = Runnable {
        val video = player.video
        if (!shown && video != null && eligible() && sameVideo(video)) {
            show(video)
            nativeReturn.restore(video.videoId, cursor)
            cursor.seek()
            refresh()
        }
    }
    private val holdOk = Runnable {
        if (confirm != null && shown && eligible() && options.state == null && comments == null) {
            confirm = null
            activate(WatchButton.MORE)
        }
    }

    private fun cancelConfirm() {
        handler.removeCallbacks(holdOk)
        confirm = null
    }
    private val options = WatchOptions()
    private val nativeReturn = WatchNativeReturn()
    private var videoId: String? = null
    private val signIn = YouTubeServiceManager.instance().signInService
    @Volatile private var scope: WatchScope? = null
    private val profileChange = AppPrefs.ProfileChangeListener {
        // Invalidate synchronously even if the listener is invoked off the main thread.
        scope?.revoke()
        if (Looper.myLooper() == Looper.getMainLooper()) discardRevoked()
        else handler.post { discardRevoked() }
    }
    private var deadline = 0L
    private var readNextAt = 0L
    private var suggestions = emptyList<WatchTile>()
    private var chapters = emptyList<Pair<Long, String>>()
    private var clockMinute = -1L
    private var clock = ""
    private var fromAuthor = false
    private var active = false
    private var matching = emptyList<WatchTile>()
    private var matchedAuthor: String? = null
    private var layer: ComposeView? = null
    private var menuOwner by mutableStateOf<WatchScope?>(null)

    private fun createLayer() = ComposeView(activity).apply {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        setContent {
            menuOwner?.let { ticket ->
                val menus = remember(ticket) {
                    val current = {
                        ticket === scope && ticket.accepts(signIn.selectedAccount) &&
                            player.video?.let(::sameVideo) == true
                    }
                    SettingsOptions(activity, current, {
                        active && player.isResumed && current() && usesComposeControls()
                    }, searchable = false)
                }
                menus.Host()
            }
            val ui = frame
            if (ui != null) {
                val owner = ui.owner
                val action: (WatchButton) -> Unit = remember(owner) {
                    { button -> if (scope === owner) activate(button) }
                }
                val launch: (WatchTile) -> Unit = remember(owner) {
                    { tile -> if (scope === owner) open(tile) }
                }
                WatchReveal(shown, !ui.reducedMotion) {
                    WatchViewport {
                        val panel = comments
                        when {
                            panel != null -> WatchCommentsPanel(panel, !ui.reducedMotion,
                                { if (scope === owner) closeComments() }) { if (scope === owner) pickComment(it) }
                            ui.region == WatchRegion.SHORT -> ExpressiveShorts(ui, action, launch)
                            else -> ExpressiveWatch(ui, action, launch) { position ->
                                if (scope === owner && eligible() && options.state == null) scrub(position)
                            }
                        }
                        ui.options?.let { menu ->
                            WatchQuickOptions(menu, ui.reducedMotion, { closeOptions(menu) }) {
                                selectOption(menu, it)
                            }
                        }
                    }
                }
            }
            pill?.let { WatchViewport { WatchSeekPill(it, MelloMotion.animate()) } }
        }
    }

    private val update = Runnable { invalidateWatch() }
    private val timeout = Runnable { invalidateWatch() }
    private var seekTarget: Long? = null
    private var previewSerial = 0
    private var previewBitmap: android.graphics.Bitmap? = null
    private val commitSeek = Runnable {
        val target = seekTarget
        seekTarget = null
        if (target != null && eligible() && player.video?.let(::sameVideo) == true) {
            player.setPositionMs(target)
            renewTimeout()
        }
        invalidateWatch()
    }

    private fun clearPill() {
        handler.removeCallbacks(expandSeek)
        handler.removeCallbacks(hidePill)
        pill = null
    }

    private fun clearSeek() {
        clearPill()
        handler.removeCallbacks(commitSeek)
        seekTarget = null
        previewSerial++
        previewBitmap = null
    }

    private fun scrub(target: Long) {
        if (player.durationMs <= 0) return
        cursor.seek()
        stage(target)
        renewTimeout()
        refresh()
    }

    /** Ten seconds with only the pill. No overlay, no focus change, one player seek after the last press. */
    private fun quickSeek(forward: Boolean) {
        val next = nextSeekPill(pill, forward, SystemClock.uptimeMillis())
        handler.removeCallbacks(expandSeek)
        handler.removeCallbacks(hidePill)
        stage(seekStep(seekTarget ?: player.positionMs, player.durationMs, forward, 0),
            if (next.pillOnly) CHAIN_COMMIT_MS else DOUBLE_TAP_MS)
        pill = next
        if (next.pillOnly) MelloPerf.count("double_tap_seek")
        else handler.postDelayed(expandSeek, DOUBLE_TAP_MS)
        handler.postDelayed(hidePill, PILL_CHAIN_MS)
    }

    /** Debounce the player seek and fetch its storyboard frame. */
    private fun stage(target: Long, commitAfter: Long = 300L) {
        seekTarget = target.coerceIn(0L, player.durationMs)
        val serial = ++previewSerial
        handler.removeCallbacks(commitSeek)
        handler.postDelayed(commitSeek, commitAfter)
        val provider = player.watchPreviews()
        val positions = provider?.seekPositions
        if (positions != null && positions.isNotEmpty()) {
            val found = positions.binarySearch(target)
            val at = if (found >= 0) found else (-found - 2).coerceIn(positions.indices)
            provider.getThumbnail(at, object : androidx.leanback.widget.PlaybackSeekDataProvider.ResultCallback() {
                override fun onThumbnailLoaded(bitmap: android.graphics.Bitmap?, index: Int) {
                    if (serial == previewSerial && eligible()) {
                        previewBitmap = bitmap
                        if (shown && region == WatchRegion.SEEK) refresh()
                    }
                }
            })
        }
    }

    init {
        AppPrefs.instance(activity).addListener(profileChange)
        player.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onDestroy(owner: LifecycleOwner) {
                AppPrefs.instance(activity).removeListener(profileChange)
                owner.lifecycle.removeObserver(this)
            }
        })
        // The activity owns key releases, but each fragment view needs a fresh composition.
        player.viewLifecycleOwnerLiveData.observe(player) { owner: LifecycleOwner? ->
            val view = player.view as? ViewGroup ?: return@observe
            if (owner == null || view === root) return@observe
            root = view
            captions = view.findViewById(R.id.leanback_subtitles)
            val overlay = createLayer()
            layer = overlay
            view.addView(overlay, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            owner.lifecycle.addObserver(this)
        }
    }

    override fun onResume(owner: LifecycleOwner) {
        active = true
        player.setWatchObserver {
            readNextAt = 0
            handler.removeCallbacks(update)
            handler.post(update)
        }
        handler.post(update)
    }

    override fun onPause(owner: LifecycleOwner) {
        active = false
        player.setWatchObserver(null)
        handler.removeCallbacks(update)
        dismiss(immediate = true)
    }

    override fun onDestroy(owner: LifecycleOwner) {
        player.setWatchObserver(null)
        handler.removeCallbacks(update)
        active = false
        dismiss(immediate = true)
        nativeReturn.clear()
        layer?.let { root?.removeView(it) }
        menuOwner = null
        layer = null
        captions = null
        root = null
        videoId = null
        suggestions = emptyList()
        matching = emptyList()
        chapters = emptyList()
        owner.lifecycle.removeObserver(this)
    }

    private fun discardRevoked() {
        if (scope?.revoked != true) return
        menuOwner = null
        dismiss(immediate = true)
        nativeReturn.clear()
        suggestions = emptyList()
        chapters = emptyList()
        matching = emptyList()
        matchedAuthor = null
        readNextAt = 0
    }

    // PlayerKeyTranslator owns custom remaps. A nonstandard OK action must also stay native.
    private fun defaultDpad() = GeneralData.instance(activity).run {
        !isRemapDpadLeftToVolumeEnabled && dpadUpDownAction == GeneralData.ACTION_UNDEFINED &&
            PlayerData.instance(activity).getOKButtonBehavior() == PlayerData.OK_ONLY_UI
    }

    private fun usesComposeControls() = accessibility?.isTouchExplorationEnabled != true &&
        defaultDpad() && AccountsData.instance(activity).isPasswordAccepted &&
        !GeneralData.instance(activity).isChildModeEnabled && !activity.isInPictureInPictureMode

    private fun eligible(): Boolean {
        if (!active || root == null || !player.isAdded || !player.isResumed || player.view !== root ||
            !activity.hasWindowFocus() || activity.isFinishing || activity.isDestroyed || !usesComposeControls() ||
            !player.isEngineInitialized || player.isEngineBlocked || !player.containsMedia() ||
            player.isOverlayShown || player.isPopoverShown || dialogs.isDialogShown ||
            presenter.player !== player) return false
        val current = player.video ?: return false
        if (!current.isCurrentProfile() || !current.hasVideo() || current.videoId.isNullOrBlank()) return false
        val existing = scope
        if (existing != null && existing.owns(current) && !existing.accepts(signIn.selectedAccount)) {
            if (shown || frame != null) discardRevoked()
            return false
        }
        return true
    }

    private fun sameVideo(video: Video): Boolean {
        val current = scope ?: return false
        return video.isCurrentProfile() && current.owns(video) && !current.revoked &&
            videoId == video.videoId && (region == WatchRegion.SHORT) == video.isShorts
    }

    private fun reset(video: Video) {
        bind(video)
        show(video)
    }

    /** Take ownership of a new video without showing anything. */
    private fun bind(video: Video) {
        handler.removeCallbacks(timeout)
        clearSeek()
        dropComments()
        nativeReturn.clear()
        options.close()
        cancelConfirm()
        presses.suspendGestures()
        frame = null
        matchedAuthor = null
        scope = WatchScope(video, signIn.selectedAccount)
        menuOwner = scope
        videoId = video.videoId
        fromAuthor = false
        suggestions = emptyList()
        chapters = emptyList()
        readNextAt = 0L
        cursor.show(video.isShorts)
    }

    private fun show(video: Video) {
        clearPill()
        cursor.show(video.isShorts)
        shown = true
        renewTimeout()
    }

    private fun renewTimeout() {
        val seconds = PlayerData.instance(activity).uiHideTimeoutSec
        handler.removeCallbacks(timeout)
        if (seconds > 0) handler.postDelayed(timeout, seconds * 1000L)
        deadline = if (seconds > 0) SystemClock.uptimeMillis() + seconds * 1000L else Long.MAX_VALUE
    }

    private fun restoreCaptions() {
        captionOrigin?.let { captions?.translationY = it }
        captionOrigin = null
    }

    private fun dismiss(immediate: Boolean = false) {
        clearSeek()
        dropComments()
        handler.removeCallbacks(timeout)
        options.close()
        cancelConfirm()
        presses.suspendGestures()
        shown = false
        if (immediate) frame = null
        restoreCaptions()
    }

    private fun refresh() {
        if (!eligible()) {
            if (shown || frame != null) dismiss(immediate = true)
            return
        }
        val video = player.video ?: return
        if (!sameVideo(video)) reset(video)
        if (!shown && video.isShorts) {
            show(video)
            nativeReturn.restore(video.videoId, cursor)
        }
        if (!shown) return
        val now = SystemClock.uptimeMillis()
        if ((region == WatchRegion.TRANSPORT || region == WatchRegion.SEEK) &&
            options.state == null && comments == null && player.isPlaying && now >= deadline) {
            dismiss()
            return
        }
        if (now >= readNextAt) {
            readRows(video)
            matchedAuthor = null
            readNextAt = now + if (suggestions.isEmpty()) 1500L else 8000L
        }
        val author = video.getAuthor().orEmpty()
        if (matchedAuthor != author) {
            matchedAuthor = author
            matching = if (author.isBlank()) emptyList() else suggestions.filter { it.author == author }
        }
        if (matching.isEmpty()) fromAuthor = false
        val shelf = if (fromAuthor) matching else suggestions
        val old = frame
        if (old != null && (old.suggestions !== shelf || old.canFilter != matching.isNotEmpty())) {
            // An explicit filter change starts at the first tile. An adapter update instead
            // follows the selected video, even when another item was inserted before it.
            val before = if (old.fromAuthor == fromAuthor) old.suggestions else emptyList()
            cursor.reconcile(before.map { it.video.videoId.orEmpty() }, shelf.map { it.video.videoId.orEmpty() },
                old.canFilter, matching.isNotEmpty())
        }
        val height = player.videoFormat?.height ?: 0
        val quality = when {
            height >= 4320 -> "8K"
            height >= 2160 -> "4K"
            height > 0 -> "${height}p"
            else -> "Auto"
        }
        val mode = if (video.finishOnEnded) PlayerConstants.PLAYBACK_MODE_CLOSE
            else PlayerData.instance(activity).playbackMode
        val modeLabel = when (mode) {
            PlayerConstants.PLAYBACK_MODE_ALL -> "Autoplay on"
            PlayerConstants.PLAYBACK_MODE_ONE -> "Repeat one"
            PlayerConstants.PLAYBACK_MODE_SHUFFLE -> "Shuffle"
            PlayerConstants.PLAYBACK_MODE_LIST -> "Play list"
            PlayerConstants.PLAYBACK_MODE_REVERSE_LIST -> "Reverse list"
            else -> "Autoplay off"
        }
        val position = seekTarget ?: player.positionMs.coerceAtLeast(0)
        val duration = player.durationMs.coerceAtLeast(0)
        val speed = player.speed.toString().removeSuffix(".0") + "×"
        val minute = System.currentTimeMillis() / 60_000L
        if (minute != clockMinute) {
            clockMinute = minute
            clock = android.text.format.DateFormat.getTimeFormat(activity).format(java.util.Date())
        }
        frame = WatchState(
            video.titleFull.orEmpty(), author, video.secondTitleFull?.toString().orEmpty(),
            position, duration, player.playWhenReady, video.isLive, quality, speed,
            enabled(R.id.lb_control_closed_captioning), enabled(R.id.action_thumbs_up),
            enabled(R.id.action_thumbs_down), video.isSubscribed,
            video.subscriberCount.orEmpty(), video.likeCount.orEmpty(), video.description.orEmpty(),
            chapters, shelf, modeLabel, fromAuthor, matching.isNotEmpty(), region, index,
            !MelloMotion.animate(), clock, options.state, scope ?: return,
            player.isPlaying && seekTarget == null, player.speed, previewBitmap.takeIf { region == WatchRegion.SEEK }
        )
        // Lift the original caption renderer, not a copy of its text.
        val root = this.root ?: return
        val captions = this.captions
        if (region != WatchRegion.SHORT && comments == null && captions != null) {
            val original = captionOrigin ?: captions.translationY.also { captionOrigin = it }
            captions.translationY = original - root.height * (if (frame?.sheet == true) .51f else .24f)
        } else restoreCaptions()
    }

    private fun readRows(video: Video) {
        val rows = mutableListOf<Video>()
        val markers = mutableListOf<Pair<Long, String>>()
        // Read only the first few existing rows; never start another recommendation request.
        for (i in 0..4) {
            val group = player.getSuggestionsByIndex(i) ?: break
            val videos = group.videos.orEmpty()
            // Chapters can run much longer than a normal suggestion shelf.
            val slice = if (videos.firstOrNull()?.isChapter == true) videos else videos.take(24)
            for (v in slice) {
                if (!v.isCurrentProfile()) continue
                if (v.isChapter) {
                    if (v.startTimeMs >= 0) markers.add(v.startTimeMs to v.getTitle().orEmpty())
                }
                else if (v.hasVideo() && v.videoId != video.videoId && !v.isUpcoming && !v.isUnplayable &&
                    (!video.isShorts || v.isShorts)) rows.add(v)
            }
        }
        if (video.isShorts) {
            val group = video.group?.videos.orEmpty()
            val at = group.indexOfFirst { it.videoId == video.videoId }
            if (at >= 0) rows.addAll(0, group.asSequence().drop(at + 1)
                .filter { it.isCurrentProfile() && it.isShorts && it.hasVideo() && !it.isUpcoming && !it.isUnplayable }.take(2).toList())
        }
        val next = video.nextMediaItem?.let { Video.from(it) }
            ?.takeIf { it.isCurrentProfile() && it.profileSession() === video.profileSession() }
        if (next != null && next.hasVideo() && !next.isUpcoming && !next.isUnplayable && next.videoId != video.videoId &&
            (!video.isShorts || next.isShorts)) rows.add(0, next)
        chapters = markers.distinctBy { it.first }.sortedBy { it.first }
        suggestions = rows.distinctBy { it.videoId }.take(32).map {
            WatchTile(it, it.titleFull.orEmpty(), it.secondTitleFull?.toString().orEmpty(), it.getCardImageUrl(), it.badge, it.getAuthor().orEmpty())
        }
    }

    private fun enabled(id: Int) = player.getButtonState(id) == PlayerUI.BUTTON_ON
    private fun click(id: Int) = presenter.onButtonClicked(id, player.getButtonState(id))

    private fun open(tile: WatchTile) {
        if (!shown || options.state != null || !eligible() || player.video?.let(::sameVideo) != true) return
        val current = frame?.suggestions?.firstOrNull { it.video === tile.video } ?: return
        if (!current.video.isCurrentProfile()) return
        dismiss(immediate = true)
        presenter.onSuggestionItemClicked(current.video)
    }

    private fun cursorAction(): WatchButton? = when (region) {
        WatchRegion.TRANSPORT -> watchTransport.getOrNull(index)
        WatchRegion.SHORT -> shortActions.getOrNull(index)
        else -> null
    }

    private fun rememberNativeReturn(button: WatchButton?) {
        if (root == null || player.view !== root || player.video?.let(::sameVideo) != true) return
        nativeReturn.remember(videoId, button,
            dialogs.isDialogShown || player.isPopoverShown || player.isOverlayShown, region == WatchRegion.SHORT)
    }

    private fun moreActions(): List<WatchAction> {
        val video = player.video ?: return emptyList()
        val hasDubs = watchHasDubs(player.audioFormats.orEmpty().asSequence()
            .filter { it.type == FormatItem.TYPE_AUDIO }.map { it.language })
        return watchMoreActions(video.isShorts, hasDubs, chapters.isNotEmpty(), video.isLive,
            video.isSubscribed, enabled(R.id.action_thumbs_down))
    }

    private fun showMore(source: String) {
        val actions = moreActions()
        options.more(source, actions) { command ->
            // Metadata can change while the sheet is open. Never invert an account action.
            val initial = actions.firstOrNull { it.button == command }
            val current = moreActions().firstOrNull { it.button == command }
            if (current == null || current != initial) showMore(source)
            else activate(command, fromMore = true)
        }
        cancelConfirm()
        presses.suspendGestures()
    }

    private fun settingsRows(): List<WatchAction> {
        val video = player.video ?: return emptyList()
        val hasDubs = watchHasDubs(player.audioFormats.orEmpty().asSequence()
            .filter { it.type == FormatItem.TYPE_AUDIO }.map { it.language })
        val ui = frame
        return watchSettingsRows(hasDubs, chapters.isNotEmpty(), video.isLive, ui?.quality ?: "Auto",
            ui?.speed ?: "1×", enabled(R.id.lb_control_closed_captioning), ui?.mode ?: "Autoplay off")
    }

    /** Drawn in the player layer, so it opens without a window, an Activity or pausing the screen below. */
    private fun showSettings(focus: WatchButton? = null) {
        val source = videoId ?: return
        options.sheet(source, WatchButton.SETTINGS, "Playback settings", settingsRows(), focus) { command ->
            activate(command, fromMore = true)
        }
        cancelConfirm()
        presses.suspendGestures()
        if (options.state != null) MelloPerf.count("settings_panel")
    }

    private fun openComments(): Boolean {
        val controller = presenter.getController(CommentsController::class.java) ?: return false
        val key = controller.commentsKey
        if (key.isNullOrBlank() || controller.liveChatKey != null) return false
        dropComments()
        commentsKey = key
        comments = CommentsPanel()
        handler.removeCallbacks(timeout)
        cancelConfirm()
        presses.suspendGestures()
        loadComments(key)
        MelloPerf.count("comments_panel")
        return true
    }

    private fun loadComments(key: String) {
        commentsRequest?.dispose()
        val owner = scope
        fun update(change: (CommentsPanel) -> CommentsPanel) {
            val panel = comments
            if (scope === owner && panel != null) comments = change(panel)
        }
        commentsRequest = YouTubeServiceManager.instance().commentsService.getCommentsObserve(key)
            .subscribeOn(Schedulers.io()).observeOn(AndroidSchedulers.mainThread())
            .subscribe({ group -> update { it.page(commentEntries(group), group.nextCommentsKey) } },
                { update { it.fail() } },
                { update { if (it.loading) it.page(emptyList(), null) else it } })
    }

    private fun loadReplies(parent: String, key: String) {
        repliesRequest?.dispose()
        val owner = scope
        repliesRequest = YouTubeServiceManager.instance().commentsService.getCommentsObserve(key)
            .subscribeOn(Schedulers.io()).observeOn(AndroidSchedulers.mainThread())
            .subscribe({ group ->
                val panel = comments
                if (scope === owner && panel != null) comments = panel.replies(parent, commentEntries(group))
            }, { /* The comment stays open; OK twice retries. */ })
    }

    /** Move and select only. The video keeps playing and nothing takes Android focus. */
    private fun commentKey(key: WatchKey, panel: CommentsPanel) {
        when (key) {
            WatchKey.BACK, WatchKey.LEFT -> closeComments()
            WatchKey.UP, WatchKey.DOWN -> {
                var moved = panel.move(if (key == WatchKey.UP) -1 else 1)
                val next = moved.next
                if (moved.wantsMore && next != null) {
                    moved = moved.copy(loading = true)
                    loadComments(next)
                }
                comments = moved
            }
            WatchKey.CONFIRM -> pickComment(panel.focus)
            WatchKey.RIGHT -> Unit
        }
    }

    private fun pickComment(row: Int) {
        val panel = comments ?: return
        if (!shown || !eligible() || player.video?.let(::sameVideo) != true) return
        if (row >= panel.footer) {
            if (panel.failed) {
                val key = panel.next ?: commentsKey ?: return
                comments = panel.copy(loading = true, failed = false, focus = panel.footer)
                loadComments(key)
            } else if (!(panel.loading && panel.entries.isEmpty())) {
                closeComments()
                click(R.id.action_chat)
                rememberNativeReturn(WatchButton.COMMENTS)
            }
            return
        }
        repliesRequest?.dispose()
        val updated = panel.copy(focus = row).toggle()
        comments = updated
        val opened = updated.entries.getOrNull(updated.focus)
        val replies = opened?.repliesKey
        if (opened != null && updated.open == opened.id && replies != null) loadReplies(opened.id, replies)
    }

    private fun dropComments() {
        commentsRequest?.dispose()
        repliesRequest?.dispose()
        commentsRequest = null
        repliesRequest = null
        commentsKey = null
        comments = null
    }

    private fun closeComments() {
        if (comments == null) return
        dropComments()
        cancelConfirm()
        presses.suspendGestures()
        renewTimeout()
        refresh()
    }

    private fun offerQuality(source: String) {
        val controller = presenter.getController(HQDialogController::class.java)
        // The synthetic 'disable video' row belongs in Advanced, not the quick picker.
        val rows = controller?.videoFormatOptions.orEmpty().filter { item ->
            val format = UiOptionItem.toFormat(item)
            format != null && format.type == FormatItem.TYPE_VIDEO && !format.isDefault &&
                format.track != null && !item.title.isNullOrBlank()
        }
        if (rows.isEmpty()) return
        val labels = rows.map { it.title.toString() } + "Playback settings"
        options.offer(source, WatchButton.QUALITY, "Quality", labels, rows.indexOfFirst { it.isSelected }) { row ->
            val choice = rows.getOrNull(row)
            val track = choice?.let { UiOptionItem.toFormat(it)?.track }
            // A stream reload may rebuild the list while retaining the same Video object.
            if (choice == null || track == null || player.videoFormats.orEmpty().none { it.track === track }) {
                showSettings(WatchButton.QUALITY)
            } else {
                choice.onSelect(true) // HQDialogController owns presets, persistence, reload and hiding controls
            }
        }
    }

    private fun offerCategory(source: String, kind: WatchButton, group: OptionCategory) {
        val items = group.options.orEmpty().toList()
        options.offer(source, kind, group.title?.toString().orEmpty(),
            items.map { it.title?.toString().orEmpty() }, items.indexOfFirst { it.isSelected }) {
            items[it].onSelect(true)
        }
    }

    private fun offerMode(source: String) = offerCategory(source, WatchButton.MODE,
        AppDialogUtil.createPlaybackModeCategory(activity) {
            player.setButtonState(R.id.action_repeat, PlayerData.instance(activity).playbackMode)
        })

    private fun offerChapters(source: String) {
        val duration = player.durationMs
        val entries = chapters.filter { it.first in 0L until duration }
        if (entries.isEmpty() || player.video?.isLive != false) return
        val labels = entries.mapIndexed { i, (ms, title) ->
            watchTime(ms) + "   " + title.ifBlank { "Chapter ${i + 1}" }
        }
        options.offer(source, WatchButton.CHAPTERS, "Chapters", labels,
            entries.indexOfLast { it.first <= player.positionMs }) { row ->
            val target = entries[row]
            if (target in chapters && player.video?.isLive == false && target.first in 0L until player.durationMs) {
                player.setPositionMs(target.first)
            }
        }
    }

    private fun requestOptions(button: WatchButton) {
        val source = videoId ?: return
        options.request(source, button) {
            when (button) {
                WatchButton.QUALITY -> offerQuality(source)
                WatchButton.MODE -> offerMode(source)
                WatchButton.CHAPTERS -> offerChapters(source)
                WatchButton.CC -> presenter.onButtonClicked(R.id.tubio_player_popover_subtitles, PlayerUI.BUTTON_OFF)
                WatchButton.SPEED -> presenter.onButtonClicked(R.id.tubio_player_popover_speed, PlayerUI.BUTTON_OFF)
                WatchButton.AUDIO -> presenter.onButtonClicked(R.id.tubio_player_action_audio, PlayerUI.BUTTON_OFF)
                WatchButton.ZOOM -> offerCategory(source, button, AppDialogUtil.createVideoZoomCategory(activity) {
                    player.setResizeMode(PlayerData.instance(activity).resizeMode)
                    player.setZoomPercents(PlayerData.instance(activity).zoomPercents)
                })
                WatchButton.SLEEP -> offerCategory(source, button, AppDialogUtil.createSleepTimerCategory(activity))
                WatchButton.BUFFER -> offerCategory(source, button,
                    AppDialogUtil.createVideoBufferCategory(activity) { player.restartEngine() })
                else -> Unit
            }
        }
        if (options.state != null) {
            cancelConfirm()
            presses.suspendGestures()
        } else if (eligible() && player.video?.let(::sameVideo) == true) {
            // Missing/expired formats and uncommon choices retain a real native route.
            when (button) {
                WatchButton.QUALITY, WatchButton.AUDIO -> click(R.id.lb_control_high_quality)
                WatchButton.MODE -> presenter.onButtonLongClicked(R.id.action_repeat, player.getButtonState(R.id.action_repeat))
                WatchButton.CHAPTERS -> player.showSuggestions(true)
                else -> Unit // the native CC/speed request was already delivered
            }
        }
    }

    /** Called by PlaybackFragment only when a controller supplies a quick menu. */
    fun acceptPopover(anchor: Int, title: String?, items: List<OptionItem>?): Boolean {
        val button = when (anchor) {
            R.id.lb_control_closed_captioning -> WatchButton.CC
            R.id.action_video_speed -> WatchButton.SPEED
            R.id.tubio_player_action_audio -> WatchButton.AUDIO
            else -> return false
        }
        if (!options.accepts(videoId, button) || !shown || !eligible() ||
            player.video?.let(::sameVideo) != true || items.isNullOrEmpty()) return false
        val rows = items.toList()
        fun tracks() = when (button) {
            WatchButton.AUDIO -> player.audioFormats.orEmpty().map { it.track }
            WatchButton.CC -> player.subtitleFormats.orEmpty().map { it.track }
            else -> emptyList()
        }
        val atOpen = tracks()
        val taken = options.offer(videoId, button, title.orEmpty(),
            rows.map { it.title?.toString().orEmpty() }, rows.indexOfFirst { it.isSelected }) {
            val current = tracks()
            if (atOpen.size != current.size || atOpen.indices.any { i -> atOpen[i] !== current[i] }) {
                player.showControls(true)
            } else rows[it].onSelect(true)
        }
        if (taken) presses.suspendGestures()
        return taken
    }

    private fun closeOptions(menu: WatchOptionState) {
        if (menu !== options.state) return
        options.back()
        cancelConfirm()
        presses.suspendGestures()
        renewTimeout()
        refresh()
    }

    private fun selectOption(menu: WatchOptionState, row: Int) {
        if (menu !== options.state) return
        if (!shown || !eligible() || player.video?.let(::sameVideo) != true) {
            dismiss(immediate = true)
            return
        }
        cancelConfirm()
        presses.suspendGestures()
        renewTimeout()
        val origin = cursorAction()
        val under = options.parentKind
        when (options.select(videoId, menu, row)) {
            WatchPick.APPLIED -> {
                // A choice made inside Playback settings returns there with the new value shown.
                if (under == WatchButton.SETTINGS && menu.kind != WatchButton.SETTINGS &&
                    menu.kind != WatchButton.CHAPTERS && options.state == null && shown && eligible()) {
                    refresh()
                    showSettings(menu.kind)
                }
                if (options.state == null) rememberNativeReturn(origin)
            }
            WatchPick.STALE -> Unit
            WatchPick.FAILED -> {
                MelloPerf.count("menu_failed_${menu.kind}_${options.lastFailure}")
                dismiss(immediate = true)
                if (eligible() && player.video?.let(::sameVideo) == true) player.showControls(true)
                rememberNativeReturn(origin)
                return
            }
        }
        refresh()
    }

    private fun activate(button: WatchButton, fromMore: Boolean = false) {
        if (!shown || options.state != null || !eligible() || player.video?.let(::sameVideo) != true) return
        if (!fromMore && comments == null) {
            if (region == WatchRegion.TRANSPORT) cursor.focusTransport(button)
            if (region == WatchRegion.SHORT) cursor.focusShort(button)
        }
        val origin = cursorAction()
        renewTimeout()
        when (button) {
            WatchButton.PLAY -> {
                val play = !player.playWhenReady
                player.setPlayWhenReady(play)
                if (play) presenter.onPlayClicked() else presenter.onPauseClicked()
            }
            WatchButton.REWIND -> player.rewind()
            WatchButton.FORWARD -> player.fastForward()
            WatchButton.PREVIOUS -> player.skipToPrevious()
            WatchButton.NEXT -> player.skipToNext()
            WatchButton.LIKE -> click(R.id.action_thumbs_up)
            WatchButton.DISLIKE -> click(R.id.action_thumbs_down)
            WatchButton.SUBSCRIBE -> click(R.id.action_subscribe)
            // Live chat, a disabled thread or metadata still loading keep the existing handling.
            WatchButton.COMMENTS -> if (!openComments()) click(R.id.action_chat)
            WatchButton.SHARE -> click(R.id.action_share)
            WatchButton.CC, WatchButton.SPEED, WatchButton.QUALITY, WatchButton.MODE,
            WatchButton.AUDIO, WatchButton.CHAPTERS, WatchButton.ZOOM, WatchButton.SLEEP,
            WatchButton.BUFFER -> requestOptions(button)
            WatchButton.SETTINGS -> showSettings()
            WatchButton.MORE -> showMore(videoId ?: return)
            WatchButton.ADVANCED -> {
                click(R.id.lb_control_high_quality)
                MelloPerf.count(if (dialogs.view is AppDialogPresenter.Embedded) "advanced_settings_embedded"
                    else "advanced_settings_native")
            }
            WatchButton.HIDE -> { dismiss(); return }
            WatchButton.CHANNEL -> { fromAuthor = true; cursor.shelf(reset = true) }
            WatchButton.RELATED -> { fromAuthor = false; cursor.shelf(reset = true) }
            WatchButton.SHELF -> {
                if (suggestions.isEmpty()) {
                    android.widget.Toast.makeText(activity, "No related videos yet", android.widget.Toast.LENGTH_SHORT).show()
                    return
                }
                cursor.shelf()
            }
        }
        if (options.state == null) rememberNativeReturn(origin)
        refresh()
    }

    // A tickle during preparation must not reveal Leanback and then lock out Compose.
    fun requestControls(): Boolean {
        if (!eligible()) return usesComposeControls() && !player.isOverlayShown && !player.isPopoverShown
        if (!shown) player.video?.let(::show)
        handler.removeCallbacks(update)
        handler.post(update)
        return true
    }

    fun invalidateWatch() {
        if (active) refresh()
    }

    fun back(): Boolean {
        if (!shown || !eligible()) return false
        val menu = options.state
        clearSeek()
        if (comments != null) closeComments()
        else if (menu != null) closeOptions(menu)
        else if (cursor.back()) refresh() else dismiss()
        return true
    }

    fun dispatch(event: KeyEvent): Boolean {
        val id = (event.deviceId.toLong() shl 32) or (event.keyCode.toLong() and 0xffffffffL)
        if (event.action == KeyEvent.ACTION_UP) {
            if (quickPress == id) quickPress = null
            if (pendingOk != id) return presses.release(id)
            pendingOk = null
            val click = confirm
            cancelConfirm()
            if (!event.isCanceled && eligible()) click?.invoke()
            return true
        }
        if (event.action != KeyEvent.ACTION_DOWN) return false
        // A release can be lost to a window change; a fresh press is never part of the old hold.
        if (event.repeatCount == 0 && quickPress == id) quickPress = null
        if (event.repeatCount > 0 && pendingOk == id) return true
        cancelConfirm()
        val code = event.keyCode
        val digit = code - KeyEvent.KEYCODE_0
        val shortcut = when (code) {
            KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_MEDIA_NEXT -> WatchButton.NEXT
            KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_MEDIA_PREVIOUS -> WatchButton.PREVIOUS
            KeyEvent.KEYCODE_CAPTIONS, KeyEvent.KEYCODE_C -> WatchButton.CC
            KeyEvent.KEYCODE_Q -> WatchButton.QUALITY
            KeyEvent.KEYCODE_MENU -> WatchButton.MORE
            KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> WatchButton.PLAY
            else -> null
        }
        if ((shortcut != null || digit in 0..9) && eligible() && options.state == null) {
            // Behind the comments sheet only transport keys act.
            if (comments != null && shortcut != WatchButton.PLAY && shortcut != WatchButton.NEXT &&
                shortcut != WatchButton.PREVIOUS) return true
            if (event.repeatCount == 0) {
                presses.down(id, WatchKey.CONFIRM, false, true, videoId, null)
                val current = player.video ?: return true
                if (!sameVideo(current)) reset(current) else if (!shown) show(current)
                refresh()
                if (shortcut != null) activate(shortcut)
                else if (!current.isShorts) seekDigit(digit, player.durationMs)?.let(::scrub)
            }
            return true
        }
        val key = when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> WatchKey.LEFT
            KeyEvent.KEYCODE_DPAD_RIGHT -> WatchKey.RIGHT
            KeyEvent.KEYCODE_DPAD_UP -> WatchKey.UP
            KeyEvent.KEYCODE_DPAD_DOWN -> WatchKey.DOWN
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_C -> WatchKey.CONFIRM
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_BUTTON_B -> WatchKey.BACK
            else -> return false // Media keys, including hardware play/pause, belong to the player.
        }
        // Holding an arrow that started on a hidden overlay opens the seek bar and accelerates there.
        if (event.repeatCount > 0 && quickPress == id) {
            if (eligible() && player.video?.let(::sameVideo) == true) {
                if (!shown) expandSeek.run()
                if (shown && region == WatchRegion.SEEK && options.state == null && comments == null) {
                    scrub(seekStep(seekTarget ?: player.positionMs, player.durationMs,
                        key == WatchKey.RIGHT, event.repeatCount))
                }
            }
            return true
        }
        val video = if (eligible()) player.video else null
        if (key == WatchKey.CONFIRM && event.repeatCount == 0 && video != null && shown &&
            options.state == null && comments == null && sameVideo(video)) {
            // Delay the short action until release so a hold cannot also like or pause a video.
            val originalRegion = region
            val originalIndex = index
            val originalOwner = scope
            pendingOk = id
            renewTimeout()
            confirm = {
                if (scope === originalOwner && shown && originalRegion == region && originalIndex == index &&
                    options.state == null && player.video?.let(::sameVideo) == true) {
                    val tile = cursor.tileIndex()
                    if (tile != null) frame?.suggestions?.getOrNull(tile)?.let(::open)
                    else cursor.handle(WatchKey.CONFIRM, frame?.suggestions?.size ?: 0, frame?.canFilter == true)
                        ?.let { activate(it) } ?: refresh()
                }
            }
            if (!GeneralData.instance(activity).isOkButtonLongPressDisabled) {
                handler.postDelayed(holdOk, android.view.ViewConfiguration.getLongPressTimeout().toLong())
            }
            return true
        }
        if (video == null && (shown || frame != null)) dismiss(immediate = true)
        val visible = shown && frame != null && video != null && sameVideo(video)
        when (presses.down(id, key, event.repeatCount > 0, video != null,
            video?.videoId, region.takeIf { visible }, menu = options.state != null || comments != null)) {
            WatchRoute.NATIVE -> return false
            WatchRoute.CONSUME -> return true
            WatchRoute.WAKE -> {
                val current = video ?: return true
                if (!current.isShorts) {
                    // Up hides, so it never summons a hidden overlay.
                    if (key == WatchKey.UP) return true
                    if ((key == WatchKey.LEFT || key == WatchKey.RIGHT) && player.durationMs > 0) {
                        if (!sameVideo(current)) bind(current)
                        quickPress = id
                        quickSeek(key == WatchKey.RIGHT)
                        return true
                    }
                }
                if (sameVideo(current)) {
                    show(current)
                    // Only a new, eligible down may restore the highlight. Never activate it here.
                    nativeReturn.restore(current.videoId, cursor)
                } else reset(current)
                refresh()
                if (!current.isShorts) when (key) {
                    WatchKey.DOWN -> { cursor.seek(); refresh() }
                    WatchKey.CONFIRM -> activate(WatchButton.PLAY)
                    else -> Unit
                }
                return true
            }
            WatchRoute.HANDLE -> Unit
        }
        val ui = frame ?: return true
        renewTimeout()
        val menu = options.state
        if (menu != null) {
            when (key) {
                WatchKey.BACK, WatchKey.LEFT -> closeOptions(menu)
                WatchKey.CONFIRM -> selectOption(menu, menu.focus)
                else -> {
                    options.move(key)
                    if (menu !== options.state) frame = ui.copy(options = options.state)
                }
            }
            return true
        }
        val panel = comments
        if (panel != null) {
            commentKey(key, panel)
            return true
        }
        if (key == WatchKey.BACK) {
            clearSeek()
            if (cursor.back()) refresh() else dismiss()
            return true
        }
        val tile = if (key == WatchKey.CONFIRM) cursor.tileIndex() else null
        if (tile != null) {
            ui.suggestions.getOrNull(tile)?.let { open(it) }
            return true
        }
        if (region == WatchRegion.SEEK && (key == WatchKey.LEFT || key == WatchKey.RIGHT)) {
            scrub(seekStep(seekTarget ?: player.positionMs, player.durationMs,
                key == WatchKey.RIGHT, event.repeatCount))
            return true
        }
        val command = cursor.handle(key, ui.suggestions.size, ui.canFilter)
        if (command != null) activate(command) else refresh()
        return true
    }
}
