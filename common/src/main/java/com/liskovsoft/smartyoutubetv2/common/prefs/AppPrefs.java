package com.liskovsoft.smartyoutubetv2.common.prefs;

import com.liskovsoft.youtubeapi.service.internal.MelloProfiles;
import android.annotation.SuppressLint;
import android.content.Context;

import com.liskovsoft.mediaserviceinterfaces.oauth.Account;
import com.liskovsoft.sharedutils.misc.WeakHashSet;
import com.liskovsoft.sharedutils.prefs.SharedPreferencesBase;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.service.SidebarService;
import com.liskovsoft.smartyoutubetv2.common.misc.MediaServiceManager;
import com.liskovsoft.smartyoutubetv2.common.misc.MediaServiceManager.AccountChangeListener;

public class AppPrefs extends SharedPreferencesBase implements AccountChangeListener {
    private static final String TAG = AppPrefs.class.getSimpleName();
    private static final String PREFS_DIR = "app_prefs";
    @SuppressLint("StaticFieldLeak")
    private static AppPrefs sInstance;
    private static final String MULTI_PROFILES = "multi_profiles";
    private static final String STATE_UPDATER_DATA = "state_updater_data";
    private static final String CHANNEL_GROUP_DATA = "channel_group_data";
    private static final String SIDEBAR_DATA = "sidebar_data";
    private static final String VIEW_MANAGER_DATA = "view_manager_data";
    private static final String WEB_PROXY_URI = "web_proxy_uri";
    private static final String WEB_PROXY_ENABLED = "web_proxy_enabled";
    private String mBootResolution;
    private final WeakHashSet<ProfileChangeListener> mListeners = new WeakHashSet<>();

    public interface ProfileChangeListener {
        void onProfileChanged();
    }

    private AppPrefs(Context context) {
        //super(context, R.xml.app_prefs); // IndexOutOfBoundsException on Google Streamer
        super(context);

        MelloProfiles.prepare(context);
        initProfiles();
    }

    private void initProfiles() {
        MediaServiceManager.instance().addAccountListener(this);
    }

    @Override
    public void onAccountChanged(Account account) {
        if (account != MediaServiceManager.instance().getSelectedAccount()) return;
        onProfileChanged();
    }

    public static AppPrefs instance(Context context) {
        if (sInstance == null) {
            sInstance = new AppPrefs(context);
        }

        return sInstance;
    }

    public boolean isMultiProfilesEnabled() {
        return getBoolean(MULTI_PROFILES, false);
    }

    public void enableMultiProfiles(boolean enabled) {
        if (isMultiProfilesEnabled() == enabled) {
            return;
        }

        putBoolean(MULTI_PROFILES, enabled);
        onProfileChanged();
        //selectAccount(enabled ? MediaServiceManager.instance().getSelectedAccount() : null);
    }

    public String getBootResolution() {
        return mBootResolution;
    }

    public void setBootResolution(String resolution) {
        mBootResolution = resolution;
    }

    public Object profileSession() {
        return MelloProfiles.current();
    }

    public String getStateUpdaterData() { return getStateUpdaterData(profileSession()); }
    public String getStateUpdaterData(Object owner) { return MelloProfiles.read(owner, STATE_UPDATER_DATA); }
    public void setStateUpdaterData(String data) { setStateUpdaterData(profileSession(), data); }
    public void setStateUpdaterData(Object owner, String data) { MelloProfiles.write(owner, STATE_UPDATER_DATA, data); }

    public String getChannelGroupData() { return MelloProfiles.read(profileSession(), CHANNEL_GROUP_DATA); }
    public void setChannelGroupData(String data) { MelloProfiles.write(profileSession(), CHANNEL_GROUP_DATA, data); }

    public String getSidebarData() { return getSidebarData(profileSession()); }
    public String getSidebarData(Object owner) { return MelloProfiles.read(owner, SIDEBAR_DATA); }
    public void setSidebarData(String data) { setSidebarData(profileSession(), data); }
    public void setSidebarData(Object owner, String data) { MelloProfiles.write(owner, SIDEBAR_DATA, data); }

    public String getProfileData(String key) {
        if (isMultiProfilesEnabled()) return MelloProfiles.read(profileSession(), "setting." + key);
        if ("mello_general_v1".equals(key)) return MelloProfiles.readDeviceSettings(key);
        return getData(key);
    }

    public void setProfileData(String key, String data) { setProfileData(profileSession(), key, data); }

    void setProfileData(Object owner, String key, String data) {
        if (!MelloProfiles.isCurrent(owner)) return;
        if (isMultiProfilesEnabled()) MelloProfiles.write(owner, "setting." + key, data);
        else if ("mello_general_v1".equals(key)) MelloProfiles.writeDeviceSettings(owner, key, data);
        else setData(key, data);
    }

    // Read only device restrictions. SharedPreferencesBase.getData() would migrate and remove
    // the old preference even on a read. Never use a name-derived key or write this source.
    String readLegacySettings(String key) {
        if (!"general_data".equals(key) && !"device_link_data".equals(key)) return null;
        java.io.File dir = com.liskovsoft.sharedutils.helpers.FileHelpers.getFilesDir(getContext());
        if (dir == null) return null;
        java.io.File old = new java.io.File(dir, PREFS_DIR + "/" + key);
        String data = com.liskovsoft.sharedutils.helpers.FileHelpers.getFileContents(old);
        return data != null ? data : getString(key, null);
    }

    public String getWebProxyUri() {
        return getString(WEB_PROXY_URI, "");
    }

    public void setWebProxyUri(String uri) {
        putString(WEB_PROXY_URI, uri);
    }

    public boolean isWebProxyEnabled() {
        return getBoolean(WEB_PROXY_ENABLED, false);
    }

    public void setWebProxyEnabled(boolean enabled) {
        putBoolean(WEB_PROXY_ENABLED, enabled);
    }

    private void onProfileChanged() {
        mListeners.forEach(ProfileChangeListener::onProfileChanged);
    }

    public void addListener(ProfileChangeListener listener) {
        if (!mListeners.contains(listener)) {
            if (listener instanceof GeneralData) {
                mListeners.add(0, listener); // data classes should be called before regular listeners
            } else if (listener instanceof SidebarService) {
                mListeners.add(mListeners.isEmpty() ? 0 : 1, listener); // data classes should be called before regular listeners
            } else {
                mListeners.add(listener);
            }
        }
    }

    public void removeListener(ProfileChangeListener listener) {
        mListeners.remove(listener);
    }

    @Override
    protected String getPrefsDir() {
        return PREFS_DIR;
    }
}
