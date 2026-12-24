package com.liskovsoft.smartyoutubetv2.tv.ui.browse

import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.OnBackPressedCallback
import com.liskovsoft.smartyoutubetv2.common.app.presenters.PlaybackPresenter
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager.PlayerConstants
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData
import com.liskovsoft.smartyoutubetv2.tv.ui.playback.PlaybackFragment
import app.tubio.expressive.WatchBridge
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import app.tubio.expressive.BrowseSession
import app.tubio.expressive.ExpressiveBrowse
import com.liskovsoft.mediaserviceinterfaces.oauth.Account
import com.liskovsoft.sharedutils.helpers.MessageHelpers
import com.liskovsoft.smartyoutubetv2.common.prefs.MainUIData
import com.liskovsoft.smartyoutubetv2.tv.BuildConfig
import com.liskovsoft.smartyoutubetv2.tv.R
import com.liskovsoft.smartyoutubetv2.tv.ui.common.LeanbackActivity

/** Retain logical navigation only. Never retain the Activity, overlay or presenter. */
internal class BrowseNavigation : ViewModel() {
    val session = BrowseSession<Account>()
}

/** Keep the ViewManager root and the manifest component stable across both UIs. */
class BrowseActivity : LeanbackActivity(), PlaybackPresenter.WatchHost {
    internal val preview by lazy { app.tubio.expressive.HomePreview(this) }
    private lateinit var watchHost: FrameLayout
    private var watch: PlaybackFragment? = null
    private var chrome: WatchBridge? = null
    private val back = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            if (chrome?.back() != true) closeWatch()
        }
    }

    override fun isWatching() = watch != null

    override fun showWatch(): Boolean {
        if (isWatching()) return true
        // Background audio and PiP still require the system lifecycle of PlaybackActivity.
        if (!lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) || isFinishing || supportFragmentManager.isStateSaved ||
            PlayerData.instance(this).backgroundMode != PlayerConstants.BACKGROUND_MODE_DEFAULT ||
            browse?.isMounted != true) return false
        val fragment = PlaybackFragment()
        attachWatch(fragment)
        supportFragmentManager.beginTransaction().add(R.id.mello_watch_host, fragment, "watch").commitNow()
        preview.expand(watchHost, PlaybackPresenter.instance(this).video?.videoId)
        return true
    }

    private fun attachWatch(fragment: PlaybackFragment) {
        preview.allow(false)
        preview.watching = true
        watch = fragment
        watchHost.visibility = View.VISIBLE
        watchHost.bringToFront()
        browse?.onPause()
        findViewById<View>(R.id.expressive_browse_host)?.visibility = View.INVISIBLE
        chrome = WatchBridge(this, fragment)
        back.isEnabled = true
    }

    fun watchControls() = chrome

    fun closeWatch() {
        val fragment = watch ?: return
        watch = null
        back.isEnabled = false
        chrome = null
        fragment.onFinish()
        supportFragmentManager.beginTransaction().remove(fragment).commitNowAllowingStateLoss()
        val presenter = PlaybackPresenter.instance(this)
        if (presenter.view === fragment) presenter.setView(null)
        watchHost.visibility = View.GONE
        preview.watching = false
        preview.allow(hasWindowFocus())
        if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) browse?.onResume()
        findViewById<View>(R.id.expressive_browse_host)?.visibility = View.VISIBLE
    }

    override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean {
        if (event.actionMasked == android.view.MotionEvent.ACTION_DOWN) chrome?.requestControls()
        return super.dispatchTouchEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: android.view.MotionEvent): Boolean {
        watch?.onDispatchGenericMotionEvent(event)
        return super.dispatchGenericMotionEvent(event)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (chrome?.dispatch(event) == true) return true
        if (watch != null && event.keyCode == KeyEvent.KEYCODE_BACK && watch?.isOverlayShown != true) {
            if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) closeWatch()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        preview.allow(hasFocus && !isWatching() && browse?.isMounted == true)
        chrome?.invalidateWatch()
    }

    private var browse: ExpressiveBrowse? = null

    public override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            if (BuildConfig.EXPRESSIVE_TV) {
                // A Compose-only launch must never inflate the Home-loading BrowseFragment.
                val root = FrameLayout(this)
                setContentView(root)
                watchHost = FrameLayout(this).apply {
                    id = R.id.mello_watch_host
                    visibility = View.GONE
                }
                root.addView(watchHost, ViewGroup.LayoutParams(-1, -1))
                val navigation = ViewModelProvider(this)[BrowseNavigation::class.java]
                browse = ExpressiveBrowse(this, navigation.session, root)
                onBackPressedDispatcher.addCallback(this, back)
                (supportFragmentManager.findFragmentByTag("watch") as? PlaybackFragment)?.let(::attachWatch)
            } else setContentView(R.layout.fragment_main)
        } catch (missingLifecycle: NoClassDefFoundError) {
            MessageHelpers.showMessage(this, missingLifecycle.message)
        }
    }

    override fun onResume() {
        super.onResume()
        if (browse != null) PlaybackPresenter.bindHost(this)
        if (!isWatching()) browse?.onResume()
        preview.allow(hasWindowFocus() && !isWatching() && browse?.isMounted == true)
    }

    override fun onPause() {
        preview.allow(false)
        PlaybackPresenter.unbindHost(this)
        browse?.onPause()
        super.onPause()
    }

    override fun initTheme() {
        val themeId = MainUIData.instance(this).colorScheme.browseThemeResId
        if (themeId > 0) setTheme(themeId)
    }
}
