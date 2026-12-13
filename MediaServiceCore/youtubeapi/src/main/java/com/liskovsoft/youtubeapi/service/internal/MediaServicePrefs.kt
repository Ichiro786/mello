package com.liskovsoft.youtubeapi.service.internal

import android.annotation.SuppressLint
import com.liskovsoft.mediaserviceinterfaces.SignInService.OnAccountChange
import com.liskovsoft.mediaserviceinterfaces.oauth.Account
import com.liskovsoft.sharedutils.misc.WeakHashSet
import com.liskovsoft.sharedutils.prefs.SharedPreferencesBase
import com.liskovsoft.youtubeapi.app.AppService
import com.liskovsoft.youtubeapi.service.YouTubeSignInService

private const val PREF_NAME = "yt_service_prefs"

@SuppressLint("StaticFieldLeak")
internal object MediaServicePrefs: SharedPreferencesBase(AppService.instance().context, PREF_NAME), OnAccountChange {
    private val mListeners = WeakHashSet<ProfileChangeListener>()

    interface ProfileChangeListener {
        fun onProfileChanged()
    }

    init {
        val signInService = YouTubeSignInService.instance()
        signInService.addOnAccountChange(this)
    }

    override fun onAccountChanged(account: Account?) {
        notifyListeners()
    }

    private fun notifyListeners() {
        mListeners.forEach { it.onProfileChanged() }
    }

    fun addListener(listener: ProfileChangeListener) {
        mListeners.add(listener)
    }

    fun getProfileData(key: String): String? = getProfileData(MelloProfiles.current(), key)

    fun getProfileData(owner: Any?, key: String): String? =
        MelloProfiles.read(owner, "provider.$key")

    fun setProfileData(key: String, data: String?) {
        setProfileData(MelloProfiles.current(), key, data)
    }

    fun setProfileData(owner: Any?, key: String, data: String?) {
        MelloProfiles.write(owner, "provider.$key", data)
    }

    override fun getPrefsDir(): String = PREF_NAME
}