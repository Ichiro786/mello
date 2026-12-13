/**
 * Tubio Music (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.convx.music.ui.tubio

import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.core.view.doOnPreDraw
import androidx.lifecycle.lifecycleScope
import com.convx.music.R
import com.convx.music.TubioMusicRuntime
import com.convx.music.db.MusicDatabase
import com.convx.music.playback.MusicService
import com.convx.music.playback.MusicLifetime
import com.convx.music.playback.PlaybackSnapshotOwner
import com.convx.music.playback.PlaybackServiceConnector
import com.convx.music.playback.PlayerConnection
import com.convx.music.ui.tv.TubioBridge
import com.convx.music.ui.tv.handleTvMediaKeyEvent
import com.convx.music.di.MusicStoreClient
import com.convx.music.di.MusicStoreScope
import com.convx.music.di.MusicStores
import com.convx.music.di.musicInject

/**
 * Tubio Music: the native TV version of Tubio Desktop's music frontend, running on the Convx
 * engine (player service, InnerTube, library database, lyrics).
 */
class TubioMusicActivity : ComponentActivity(), MusicStoreClient {
    override var musicStoreScope: MusicStoreScope? = null
        private set
    private val database: MusicDatabase by musicInject()
    private val playbackServiceConnector: PlaybackServiceConnector by musicInject()
    private val model: TubioViewModel by viewModels()

    internal var playerConnection by mutableStateOf<PlayerConnection?>(null)
        private set

    /** Keep the request across service detach/reattach without mutating the source intent. */
    internal var pendingHandoff by mutableStateOf<MusicHandoff?>(null)
        private set

    private fun receiveMusic(intent: Intent?) {
        pendingHandoff?.cancel()
        val link = intent?.data?.takeIf { it.isHierarchical }
        pendingHandoff = MusicHandoff.resolve(
            intent?.getStringExtra(TubioBridge.EXTRA_VIDEO_ID),
            intent?.getStringExtra(TubioBridge.EXTRA_PLAYLIST_ID),
            link?.getQueryParameter("v"),
            link?.getQueryParameter("list"),
        )
    }

    internal fun finishHandoff(request: MusicHandoff) {
        if (pendingHandoff !== request) return
        request.cancel()
        pendingHandoff = null
    }

    override fun onSaveInstanceState(outState: Bundle) {
        // Don't replay an already delivered or cancelled bridge intent after recreation.
        outState.putBoolean(HANDOFF_PENDING, pendingHandoff != null)
        super.onSaveInstanceState(outState)
    }

    private var actions: TubioActions? = null
    private var activityStarted = false
    private var pendingBind: Runnable? = null

    private lateinit var lifetime: MusicLifetime
    private val retainedOwner: MusicActivityOwner by viewModels()
    private var bindRequested = false
    private var retired = false

    internal fun isOwnerActive(): Boolean =
        !retired && ::lifetime.isInitialized && lifetime.isActive

    // Keep only the in-process lease for a pending configuration-change handoff. Never
    // replay an old request from saved state after process death or a selection change.
    internal class MusicActivityOwner : androidx.lifecycle.ViewModel() {
        var first: PlaybackSnapshotOwner? = null
    }

    private fun detachPlayback() {
        activityStarted = false
        pendingBind?.let(window.decorView::removeCallbacks)
        pendingBind = null
        if (bindRequested) {
            bindRequested = false
            playbackServiceConnector.unbind(this)
        }
        playerConnection = null
    }

    private fun retire() {
        if (retired) return
        retired = true
        if (visibleLifetime === lifetime) visibleLifetime = null
        window.decorView.visibility = View.INVISIBLE
        pendingHandoff?.cancel()
        pendingHandoff = null
        try {
            detachPlayback()
            lifetime.close()
        } catch (failure: RuntimeException) {
            lifetime.fail()
        } finally {
            finish()
        }
    }

    override fun onDestroy() {
        try {
            detachPlayback()
            if (::lifetime.isInitialized) {
                if (visibleLifetime === lifetime) visibleLifetime = null
                lifetime.close()
            }
        } finally {
            super.onDestroy()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val owner = PlaybackSnapshotOwner.bind(
            application as? PlaybackSnapshotOwner.Source,
            TubioBridge.isEmbedded || packageName == getString(R.string.tubio_music_package_id),
        )
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        lifetime = MusicLifetime.attach(owner, { work -> main.post(work) }, { retire() })
        if (!isOwnerActive() || !MusicService.acceptsNotification(intent?.action)) return retire()
        val previous = retainedOwner.first
        if (!owner.isStandalone && ((savedInstanceState != null && previous == null) ||
                previous?.isCurrent == false)
        ) return retire()
        musicStoreScope = MusicStores.capture(this, owner)
        if (!owner.isStandalone && (musicStoreScope == null || !isOwnerActive())) return retire()
        retainedOwner.first = owner
        TubioBridge.pauseVideoPlayback(this)
        window.decorView.layoutDirection = View.LAYOUT_DIRECTION_LTR
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (savedInstanceState?.getBoolean(HANDOFF_PENDING, true) != false) receiveMusic(intent)

        val colors = TubioColors.fromPalette(TubioBridge.embeddedCallbacks?.paletteColors(this))
        setContent {
            TubioDesignScale(colors) {
                val actions = remember {
                    TubioActions(this, lifecycleScope, model, TubioRepository(database, musicStoreScope), database) { playerConnection }
                        .also { actions = it }
                }
                TubioRoot(this, model, actions)
            }
        }
        window.decorView.doOnPreDraw {
            window.decorView.post {
                android.os.Looper.myQueue().addIdleHandler {
                    if (isOwnerActive()) TubioMusicRuntime.initializeAfterFirstDraw(application)
                    false
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (!isOwnerActive()) return retire()
        activityStarted = true
        if (MusicService.isRunning) {
            bindPlayback()
        } else {
            val bind = Runnable {
                pendingBind = null
                if (activityStarted && isOwnerActive()) bindPlayback()
            }
            pendingBind = bind
            window.decorView.postDelayed(bind, 32L)
        }
    }

    override fun onResume() {
        super.onResume()
        if (!isOwnerActive()) return retire()
        visibleLifetime = lifetime
        actions?.refreshAccount()
    }

    override fun onPause() {
        if (visibleLifetime === lifetime) visibleLifetime = null
        super.onPause()
    }

    override fun onStop() {
        detachPlayback()
        super.onStop()
    }

    private fun bindPlayback() {
        if (!isOwnerActive()) return
        bindRequested = true
        playbackServiceConnector.bind(this, lifecycleScope) { connection ->
            playerConnection = connection?.takeIf { isOwnerActive() && it.service.hasLiveOwner() }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (!isOwnerActive()) return retire()
        if (!MusicService.acceptsNotification(intent.action)) return
        setIntent(intent)
        TubioBridge.pauseVideoPlayback(this)
        receiveMusic(intent)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (!isOwnerActive()) return true
        val connection = playerConnection?.takeIf { it.service.hasLiveOwner() }
        if (connection != null && handleTvMediaKeyEvent(
                nativeEvent = event,
                onPlayPause = { connection.togglePlayPause() },
                onPlay = { connection.play() },
                onPause = { connection.pause() },
                onNext = { connection.seekToNext() },
                onPrevious = { connection.seekToPrevious() },
                onStop = { connection.player.stop() },
            )
        ) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun finish() {
        super.finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(R.anim.convx_page_pop_enter, R.anim.convx_page_pop_exit)
    }

    companion object {
        private const val HANDOFF_PENDING = "music.handoff.pending"

        /** True while Tubio Music is the foreground screen; phone casts are routed to it then. */
        @Volatile private var visibleLifetime: MusicLifetime? = null

        @JvmStatic
        val visible: Boolean get() = visibleLifetime?.isActive == true
    }
}
