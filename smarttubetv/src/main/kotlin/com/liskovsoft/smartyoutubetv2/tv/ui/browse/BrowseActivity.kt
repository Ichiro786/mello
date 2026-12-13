package com.liskovsoft.smartyoutubetv2.tv.ui.browse

import android.os.Bundle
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
class BrowseActivity : LeanbackActivity() {
    private var browse: ExpressiveBrowse? = null

    public override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            // This fragment still binds BrowsePresenter, consumes pending section launches,
            // performs CrashRestorer playback recovery and hosts protected-profile fallback.
            setContentView(R.layout.fragment_main)
            if (BuildConfig.EXPRESSIVE_TV) {
                val navigation = ViewModelProvider(this)[BrowseNavigation::class.java]
                browse = ExpressiveBrowse(this, navigation.session)
            }
        } catch (missingLifecycle: NoClassDefFoundError) {
            MessageHelpers.showMessage(this, missingLifecycle.message)
        }
    }

    override fun onResume() {
        super.onResume()
        browse?.onResume()
    }

    override fun onPause() {
        browse?.onPause()
        super.onPause()
    }

    override fun initTheme() {
        val themeId = MainUIData.instance(this).colorScheme.browseThemeResId
        if (themeId > 0) setTheme(themeId)
    }
}
