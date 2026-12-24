package app.tubio.expressive

import android.animation.ValueAnimator
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers.HQDialogController
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager.PlayerConstants
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager.PlayerUI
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
                button == WatchButton.SPEED || button == WatchButton.MORE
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
    private val holdOk = Runnable {
        if (confirm != null && shown && eligible() && options.state == null) {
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
                val motion = if (ui.reducedMotion) snap<Float>() else spring<Float>(dampingRatio = 1f, stiffness = 540f)
                AnimatedVisibility(shown,
                    enter = fadeIn(motion) + scaleIn(motion, initialScale = .975f),
                    exit = fadeOut(motion) + scaleOut(motion, targetScale = .985f)) {
                    WatchViewport {
                        if (ui.region == WatchRegion.SHORT) ExpressiveShorts(ui, action, launch)
                        else ExpressiveWatch(ui, action, launch) { position ->
                            if (scope === owner && eligible() && options.state == null) scrub(position)
                        }
                        ui.options?.let { menu ->
                            WatchQuickOptions(menu, ui.reducedMotion, { closeOptions(menu) }) {
                                selectOption(menu, it)
                            }
                        }
                    }
                }
            }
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

    private fun clearSeek() {
        handler.removeCallbacks(commitSeek)
        seekTarget = null
        previewSerial++
        previewBitmap = null
    }

    private fun scrub(target: Long) {
        if (player.durationMs <= 0) return
        cursor.seek()
        seekTarget = target.coerceIn(0L, player.durationMs)
        val serial = ++previewSerial
        handler.removeCallbacks(commitSeek)
        handler.postDelayed(commitSeek, 300)
        val provider = player.watchPreviews()
        val positions = provider?.seekPositions
        if (positions != null && positions.isNotEmpty()) {
            val found = positions.binarySearch(target)
            val at = if (found >= 0) found else (-found - 2).coerceIn(positions.indices)
            provider.getThumbnail(at, object : androidx.leanback.widget.PlaybackSeekDataProvider.ResultCallback() {
                override fun onThumbnailLoaded(bitmap: android.graphics.Bitmap?, index: Int) {
                    if (serial == previewSerial && eligible() && shown && region == WatchRegion.SEEK) {
                        previewBitmap = bitmap
                        refresh()
                    }
                }
            })
        }
        renewTimeout()
        refresh()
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
        handler.removeCallbacks(timeout)
        clearSeek()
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
        show(video)
    }

    private fun show(video: Video) {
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
            options.state == null && player.isPlaying && now >= deadline) {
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
        if (region != WatchRegion.SHORT && captions != null) {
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

    private fun offerQuality(source: String) {
        val controller = presenter.getController(HQDialogController::class.java)
        // The synthetic 'disable video' row belongs in Advanced, not the quick picker.
        val rows = controller?.videoFormatOptions.orEmpty().filter { item ->
            val format = UiOptionItem.toFormat(item)
            format != null && format.type == FormatItem.TYPE_VIDEO && !format.isDefault &&
                format.track != null && !item.title.isNullOrBlank()
        }
        if (rows.isEmpty()) return
        val labels = rows.map { it.title.toString() } + "All playback settings"
        options.offer(source, WatchButton.QUALITY, "Quality", labels, rows.indexOfFirst { it.isSelected }) { row ->
            val choice = rows.getOrNull(row)
            val track = choice?.let { UiOptionItem.toFormat(it)?.track }
            // A stream reload may rebuild the list while retaining the same Video object.
            if (choice == null || track == null || player.videoFormats.orEmpty().none { it.track === track }) {
                click(R.id.lb_control_high_quality)
            } else {
                choice.onSelect(true) // HQDialogController owns presets, persistence, reload and hiding controls
            }
        }
    }

    private fun offerMode(source: String) {
        val group = AppDialogUtil.createPlaybackModeCategory(activity) {
            player.setButtonState(R.id.action_repeat, PlayerData.instance(activity).playbackMode)
        }
        val items = group.options.toList()
        options.offer(source, WatchButton.MODE, group.title.toString(),
            items.map { it.title?.toString().orEmpty() }, items.indexOfFirst { it.isSelected }) {
            items[it].onSelect(true)
        }
    }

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
        when (options.select(videoId, menu, row)) {
            WatchPick.APPLIED -> if (options.state == null) rememberNativeReturn(origin)
            WatchPick.STALE -> Unit
            WatchPick.FAILED -> {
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
        if (!fromMore) {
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
            WatchButton.COMMENTS -> click(R.id.action_chat)
            WatchButton.SHARE -> click(R.id.action_share)
            WatchButton.CC, WatchButton.SPEED, WatchButton.QUALITY, WatchButton.MODE,
            WatchButton.AUDIO, WatchButton.CHAPTERS -> requestOptions(button)
            WatchButton.MORE -> showMore(videoId ?: return)
            WatchButton.ADVANCED -> click(R.id.lb_control_high_quality)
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
        if (menu != null) closeOptions(menu)
        else if (cursor.back()) refresh() else dismiss()
        return true
    }

    fun dispatch(event: KeyEvent): Boolean {
        val id = (event.deviceId.toLong() shl 32) or (event.keyCode.toLong() and 0xffffffffL)
        if (event.action == KeyEvent.ACTION_UP) {
            if (pendingOk != id) return presses.release(id)
            pendingOk = null
            val click = confirm
            cancelConfirm()
            if (!event.isCanceled && eligible()) click?.invoke()
            return true
        }
        if (event.action != KeyEvent.ACTION_DOWN) return false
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
        val video = if (eligible()) player.video else null
        if (key == WatchKey.CONFIRM && event.repeatCount == 0 && video != null && shown &&
            options.state == null && sameVideo(video)) {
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
            video?.videoId, region.takeIf { visible }, menu = options.state != null)) {
            WatchRoute.NATIVE -> return false
            WatchRoute.CONSUME -> return true
            WatchRoute.WAKE -> {
                val current = video ?: return true
                if (sameVideo(current)) {
                    show(current)
                    // Only a new, eligible down may restore the highlight. Never activate it here.
                    nativeReturn.restore(current.videoId, cursor)
                } else reset(current)
                refresh()
                if (!current.isShorts) when (key) {
                    WatchKey.DOWN -> { cursor.seek(); refresh() }
                    WatchKey.LEFT, WatchKey.RIGHT -> scrub(seekStep(player.positionMs, player.durationMs, key == WatchKey.RIGHT, 0))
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
