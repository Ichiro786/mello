package com.liskovsoft.smartyoutubetv2.common.prefs;

import android.annotation.SuppressLint;
import android.content.Context;
import com.liskovsoft.youtubeapi.service.internal.MelloProfiles;
import com.liskovsoft.youtubeapi.service.YouTubeSignInService;

/** Credential material never goes through the legacy display-name keyed password map. */
public class AccountsData implements com.liskovsoft.smartyoutubetv2.common.misc.MediaServiceManager.AccountChangeListener {
    @Override public void onAccountChanged(com.liskovsoft.mediaserviceinterfaces.oauth.Account account) {
        // The owner authority, not a late notification, revokes all former access.
    }

    private static final String SELECT_ON_BOOT = "mello_profiles_on_boot";
    @SuppressLint("StaticFieldLeak")
    private static AccountsData sInstance;
    private final AppPrefs mPrefs;

    private AccountsData(Context context) {
        mPrefs = AppPrefs.instance(context.getApplicationContext());
    }

    public static synchronized AccountsData instance(Context context) {
        if (sInstance == null) sInstance = new AccountsData(context);
        return sInstance;
    }

    public void selectAccountOnBoot(boolean select) { mPrefs.putBoolean(SELECT_ON_BOOT, select); }
    public boolean isSelectAccountOnBootEnabled() { return mPrefs.getBoolean(SELECT_ON_BOOT, true); }

    /** Compatibility with existing callers that check presence. This is NOT a usable PIN. */
    public String getAccountPassword() { return MelloProfiles.hasLock() ? "protected" : null; }

    public boolean isPasswordAccepted() {
        return MelloProfiles.selection() != null && (!MelloProfiles.hasLock() || MelloProfiles.current() != null);
    }

    public void setPasswordAccepted(boolean accepted) {
        // No boolean assertion can grant access.
        if (!accepted && MelloProfiles.lock()) YouTubeSignInService.instance().protectionChanged();
    }

    public boolean protect(Object selection, String value) {
        if (!MelloProfiles.protect(selection, value)) return false;
        YouTubeSignInService.instance().protectionChanged();
        return true;
    }

    public boolean verify(Object selection, String value, boolean removeLock) {
        if (!MelloProfiles.unlock(selection, value, removeLock)) return false;
        YouTubeSignInService.instance().protectionChanged();
        return true;
    }
}
