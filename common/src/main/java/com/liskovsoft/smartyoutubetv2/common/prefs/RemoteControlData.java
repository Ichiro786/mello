package com.liskovsoft.smartyoutubetv2.common.prefs;

import com.liskovsoft.youtubeapi.service.internal.MelloProfiles;
import android.annotation.SuppressLint;
import android.content.Context;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.prefs.common.DataChangeBase;

import java.util.UUID;

public class RemoteControlData extends DataChangeBase {
    private static final String DEVICE_LINK_DATA = "mello_device_link_v1";
    @SuppressLint("StaticFieldLeak")
    private static RemoteControlData sInstance;
    private final Context mContext;
    private final AppPrefs mAppPrefs;
    private boolean mIsDeviceLinkEnabled;
    private boolean mIsFinishOnDisconnectEnabled;
    private boolean mIsConnectMessagesEnabled;
    private boolean mIsRemoteHistoryDisabled;
    private Video mLastVideo;
    private boolean mIsConnectedBefore;
    // A phone pairing is not a local account identity. Never replay a video across a lock,
    // owner change or process death, even if the new owner has the same display name.
    private Object mSession;

    private boolean bindSession() {
        Object owner = MelloProfiles.current();
        if (mSession != owner) {
            mSession = owner;
            mLastVideo = null;
            mIsConnectedBefore = false;
        }
        return owner != null;
    }
    private boolean mIsDialEnabled;
    private String mDialUdn;

    private RemoteControlData(Context context) {
        mContext = context;
        mAppPrefs = AppPrefs.instance(mContext);
        restoreState();
    }

    public static synchronized RemoteControlData instance(Context context) {
        if (sInstance == null) {
            sInstance = new RemoteControlData(context.getApplicationContext());
        }

        return sInstance;
    }

    public synchronized void enableDeviceLink(boolean select) {
        Object owner = mAppPrefs.profileSession();
        if (!save(owner, select, mIsFinishOnDisconnectEnabled, mIsConnectMessagesEnabled, mIsRemoteHistoryDisabled, mIsDialEnabled, mDialUdn)) return;
        mIsDeviceLinkEnabled = select;
        onDataChange();
    }

    public synchronized boolean isDeviceLinkEnabled() {
        // Merge device link and background service (saves memory)
        return mAppPrefs.profileSession() != null && mIsDeviceLinkEnabled;
    }

    public synchronized void enableFinishOnDisconnect(boolean enable) {
        Object owner = mAppPrefs.profileSession();
        if (!save(owner, mIsDeviceLinkEnabled, enable, mIsConnectMessagesEnabled, mIsRemoteHistoryDisabled, mIsDialEnabled, mDialUdn)) return;
        mIsFinishOnDisconnectEnabled = enable;
        onDataChange();
    }

    public synchronized boolean isFinishOnDisconnectEnabled() {
        return mAppPrefs.profileSession() != null && mIsFinishOnDisconnectEnabled;
    }

    public synchronized void enableConnectMessages(boolean enable) {
        Object owner = mAppPrefs.profileSession();
        if (!save(owner, mIsDeviceLinkEnabled, mIsFinishOnDisconnectEnabled, enable, mIsRemoteHistoryDisabled, mIsDialEnabled, mDialUdn)) return;
        mIsConnectMessagesEnabled = enable;
        onDataChange();
    }

    public synchronized boolean isConnectMessagesEnabled() {
        return mAppPrefs.profileSession() != null && mIsConnectMessagesEnabled;
    }

    public synchronized void disableRemoteHistory(boolean disable) {
        Object owner = mAppPrefs.profileSession();
        if (!save(owner, mIsDeviceLinkEnabled, mIsFinishOnDisconnectEnabled, mIsConnectMessagesEnabled, disable, mIsDialEnabled, mDialUdn)) return;
        mIsRemoteHistoryDisabled = disable;
        onDataChange();
    }

    public synchronized boolean isRemoteHistoryDisabled() {
        return mAppPrefs.profileSession() == null || mIsRemoteHistoryDisabled;
    }

    public synchronized Video getLastVideo() {
        return bindSession() && mLastVideo != null && mLastVideo.isCurrentProfile() ? mLastVideo : null;
    }

    public synchronized void setLastVideo(Video video) {
        if (!bindSession() || (video != null && video.profileSession() != mSession)) return;
        mLastVideo = video;
    }

    public synchronized void enableDial(boolean enable) {
        Object owner = mAppPrefs.profileSession();
        if (!save(owner, mIsDeviceLinkEnabled, mIsFinishOnDisconnectEnabled, mIsConnectMessagesEnabled, mIsRemoteHistoryDisabled, enable, mDialUdn)) return;
        mIsDialEnabled = enable;
        onDataChange();
    }

    public synchronized boolean isDialEnabled() {
        return mAppPrefs.profileSession() != null && mIsDialEnabled;
    }

    /**
     * The lounge listener (background service) is needed for "Link with TV code" and for casting over DIAL.
     */
    public synchronized boolean isRemoteListeningEnabled() {
        return mAppPrefs.profileSession() != null && (mIsDeviceLinkEnabled || mIsDialEnabled);
    }

    /**
     * Stable unique device name for DIAL discovery.
     */
    public synchronized String getDialUdn() {
        if (mDialUdn == null) {
            Object owner = mAppPrefs.profileSession();
            if (owner == null) return null;
            String udn = UUID.randomUUID().toString();
            if (!save(owner, mIsDeviceLinkEnabled, mIsFinishOnDisconnectEnabled,
                    mIsConnectMessagesEnabled, mIsRemoteHistoryDisabled, mIsDialEnabled, udn)) return null;
            mDialUdn = udn;
            onDataChange();
        }
        return mDialUdn;
    }

    public synchronized void setConnectedBefore(boolean connected) {
        setConnectedBefore(MelloProfiles.current(), connected);
    }

    public synchronized void setConnectedBefore(Object owner, boolean connected) {
        if (!bindSession() || owner != mSession) return;
        mIsConnectedBefore = connected;
        if (!connected) mLastVideo = null;
    }

    public synchronized boolean isConnectedBefore() {
        return bindSession() && mIsConnectedBefore;
    }

    private void restoreState() {
        String data = MelloProfiles.readDeviceSettings(DEVICE_LINK_DATA);
        if (data == null) data = mAppPrefs.readLegacySettings("device_link_data");

        String[] split = Helpers.splitData(data);

        // null
        // null
        mIsDeviceLinkEnabled = Helpers.parseBoolean(split, 2, false);
        mIsFinishOnDisconnectEnabled = Helpers.parseBoolean(split, 3, false);
        mIsConnectMessagesEnabled = Helpers.parseBoolean(split, 4, false);
        mIsRemoteHistoryDisabled = Helpers.parseBoolean(split, 5, false);
        // Legacy slots 6 and 7 lack an owner and are never read.
        mIsDialEnabled = Helpers.parseBoolean(split, 8, true);
        mDialUdn = Helpers.parseStr(split, 9);
        // Preserve an existing explicit DIAL-off value, including older settings for
        // which the default marker is absent. Construction must not write on startup.
    }

    // Stage complete values instead of mutating and then trying to persist fields.
    // A rejected or revoked mutation must never hitch a ride on the next valid edit.
    private boolean save(Object owner, boolean link, boolean finish, boolean messages,
                         boolean historyDisabled, boolean dial, String udn) {
        return MelloProfiles.isCurrent(owner) && MelloProfiles.writeDeviceSettings(owner, DEVICE_LINK_DATA,
                Helpers.mergeData(null, null, link, finish, messages, historyDisabled,
                        null, null, dial, udn, true));
    }
}
