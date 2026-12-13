package com.liskovsoft.smartyoutubetv2.common.app.presenters.service;

import com.liskovsoft.youtubeapi.service.internal.MelloProfiles;
import android.annotation.SuppressLint;
import android.content.Context;

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.prefs.AppPrefs;
import com.liskovsoft.smartyoutubetv2.common.prefs.AppPrefs.ProfileChangeListener;
import com.liskovsoft.smartyoutubetv2.common.prefs.GeneralData;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class SidebarService implements ProfileChangeListener {
    @SuppressLint("StaticFieldLeak")
    private static SidebarService sInstance;
    private final Context mContext;
    private List<Video> mPinnedItems;
    private Object mOwner;
    private final Map<Integer, Integer> mDefaultSections = new LinkedHashMap<>();
    private final AppPrefs mPrefs;
    private boolean mIsSettingsSectionEnabled;
    private int mBootSectionId;
    private final static int RESERVED_ID = 100;

    private SidebarService(Context context) {
        mContext = context.getApplicationContext();
        mPrefs = AppPrefs.instance(context);
        mPrefs.addListener(this);
        initSections();
        restoreState();
    }

    public static SidebarService instance(Context context) {
        if (sInstance == null && context != null) {
            sInstance = new SidebarService(context.getApplicationContext());
        }

        return sInstance;
    }

    public synchronized Collection<Video> getPinnedItems() {
        if (mOwner != mPrefs.profileSession()) restoreState();
        return Collections.unmodifiableList(new java.util.ArrayList<>(mPinnedItems));
    }

    public synchronized int addPinnedItem(Video item) {
        if (mOwner != mPrefs.profileSession()) restoreState();
        if (item == null || !item.isCurrentProfile() || item.profileSession() != mOwner || mPinnedItems.contains(item)) {
            return -1;
        }

        int idx = Helpers.indexOfFirst(mPinnedItems, obj -> obj.getId() > RESERVED_ID);

        if (idx != -1) {
            mPinnedItems.add(idx, item);
        } else {
            mPinnedItems.add(item);
        }
        persistState();

        return idx;
    }

    public synchronized void removePinnedItem(Video item) {
        if (mOwner != mPrefs.profileSession()) restoreState();
        if (item == null || !item.isCurrentProfile() || item.profileSession() != mOwner) return;
        mPinnedItems.remove(item);
        persistState();
    }

    public synchronized void enableSection(int sectionId, boolean enabled) {
        if (mOwner != mPrefs.profileSession()) restoreState();
        setSection(sectionId, enabled);
    }

    private void setSection(int sectionId, boolean enabled) {
        if (enabled) {
            if (sectionId == MediaGroup.TYPE_SETTINGS) {
                mIsSettingsSectionEnabled = true; // prevent Settings lock
            }

            //Video item = new Video();
            //item.sectionId = sectionId;
            //
            //if (mPinnedItems.contains(item)) { // don't reorder if item already exists
            //    return;
            //}

            Video section = Helpers.findFirst(mPinnedItems, item -> item != null && item.sectionId == sectionId);

            if (section != null) { // don't reorder if item already exists
                return;
            }

            Video item = new Video();
            item.sectionId = sectionId;

            int index = getDefaultSectionIndex(sectionId);

            if (index == -1 || index > mPinnedItems.size()) {
                mPinnedItems.add(item);
            } else {
                mPinnedItems.add(index, item);
            }
        } else {
            Helpers.removeIf(mPinnedItems, item -> item == null || item.sectionId == sectionId);
        }

        persistState();
    }

    public synchronized Map<Integer, Integer> getDefaultSections() {
        return mDefaultSections;
    }

    private int getDefaultSectionIndex(int sectionId) {
        int index = -1;

        Collection<Integer> values = mDefaultSections.values();

        for (int item : values) {
            index++;
            if (item == sectionId) {
                break;
            }
        }

        return index;
    }

    /**
     * Contains sections and pinned items!
     */
    public synchronized boolean isSectionPinned(int sectionId) {
        if (mOwner != mPrefs.profileSession()) restoreState();
        Video section = Helpers.findFirst(mPinnedItems, item -> getSectionId(item) == sectionId);
        return section != null; // by default enable all pinned items
    }

    public synchronized int getSectionIndex(int sectionId) {
        if (mOwner != mPrefs.profileSession()) restoreState();
        // 1) Distinguish section from pinned item
        // 2) Add pinned items after the sections

        int index = findPinnedItemIndex(sectionId);

        return index;
    }

    public synchronized void renameSection(int sectionId, String newTitle) {
        if (mOwner != mPrefs.profileSession()) restoreState();
        int index = findPinnedItemIndex(sectionId);
        if (index != -1) {
            Video video = mPinnedItems.get(index);
            video.title = newTitle;
            persistState();
        }
    }

    public synchronized void moveSectionUp(int sectionId) {
        if (mOwner != mPrefs.profileSession()) restoreState();
        shiftSection(sectionId, -1);
    }

    public synchronized void moveSectionDown(int sectionId) {
        if (mOwner != mPrefs.profileSession()) restoreState();
        shiftSection(sectionId, 1);
    }

    public synchronized boolean canMoveSectionUp(int sectionId) {
        if (mOwner != mPrefs.profileSession()) restoreState();
        return canShiftSection(sectionId, -1);
    }

    public synchronized boolean canMoveSectionDown(int sectionId) {
        if (mOwner != mPrefs.profileSession()) restoreState();
        return canShiftSection(sectionId, 1);
    }

    private boolean canShiftSection(int sectionId, int shift) {
        int index = findPinnedItemIndex(sectionId);

        if (index != -1) {
            return  index + shift >= 0 && index + shift < mPinnedItems.size();
        }

        return false;
    }

    private void shiftSection(int sectionId, int shift) {
        if (!canShiftSection(sectionId, shift)) {
            return;
        }

        int index = findPinnedItemIndex(sectionId);

        if (index != -1) {
            Video current = mPinnedItems.get(index);
            mPinnedItems.remove(current);

            mPinnedItems.add(index + shift, current);
            persistState();
        }
    }

    private int findPinnedItemIndex(int sectionId) {
        int index = -1;

        for (Video item : mPinnedItems) {
            // Distinguish pinned items by hashCode or extra field (default section)!
            if (getSectionId(item) == sectionId) {
                index = mPinnedItems.indexOf(item);
                break;
            }
        }

        return index;
    }

    public synchronized void setBootSectionId(int sectionId) {
        if (mOwner != mPrefs.profileSession()) restoreState();
        mBootSectionId = sectionId;

        persistState();
    }

    public synchronized int getBootSectionId() {
        if (mOwner != mPrefs.profileSession()) restoreState();
        return mBootSectionId;
    }

    public synchronized void enableSettingsSection(boolean enabled) {
        if (mOwner != mPrefs.profileSession()) restoreState();
        mIsSettingsSectionEnabled = enabled;

        persistState();
    }

    public synchronized boolean isSettingsSectionEnabled() {
        if (mOwner != mPrefs.profileSession()) restoreState();
        return mIsSettingsSectionEnabled;
    }

    private int getSectionId(Video item) {
        if (item == null) {
            return -1;
        }

        return item.sectionId == -1 ? item.getId() : item.sectionId;
    }

    private void initSections() {
        mDefaultSections.put(R.string.header_notifications, MediaGroup.TYPE_NOTIFICATIONS);
        mDefaultSections.put(R.string.header_home, MediaGroup.TYPE_HOME);
        mDefaultSections.put(R.string.header_shorts, MediaGroup.TYPE_SHORTS);
        mDefaultSections.put(R.string.header_trending, MediaGroup.TYPE_TRENDING);
        mDefaultSections.put(R.string.header_kids_home, MediaGroup.TYPE_KIDS_HOME);
        mDefaultSections.put(R.string.header_sports, MediaGroup.TYPE_SPORTS);
        mDefaultSections.put(R.string.tubio_header_live, MediaGroup.TYPE_LIVE);
        mDefaultSections.put(R.string.header_gaming, MediaGroup.TYPE_GAMING);
        mDefaultSections.put(R.string.header_news, MediaGroup.TYPE_NEWS);
        mDefaultSections.put(R.string.header_music, MediaGroup.TYPE_MUSIC);
        mDefaultSections.put(R.string.header_channels, MediaGroup.TYPE_CHANNEL_UPLOADS);
        mDefaultSections.put(R.string.header_subscriptions, MediaGroup.TYPE_SUBSCRIPTIONS);
        mDefaultSections.put(R.string.header_history, MediaGroup.TYPE_HISTORY);
        mDefaultSections.put(R.string.header_blocked_channels, MediaGroup.TYPE_BLOCKED_CHANNELS);
        mDefaultSections.put(R.string.header_playlists, MediaGroup.TYPE_USER_PLAYLISTS);
        mDefaultSections.put(R.string.my_videos, MediaGroup.TYPE_MY_VIDEOS);
        mDefaultSections.put(R.string.playback_queue_category_title, MediaGroup.TYPE_PLAYBACK_QUEUE);
        mDefaultSections.put(R.string.header_settings, MediaGroup.TYPE_SETTINGS);
    }

    /**
     * TUBIO: essentials only. Everything else is reachable from the "More" tab
     * (or can be re-enabled in the sidebar settings).
     */
    private void initPinnedItems() {
        int[] essentials = new int[] {
                MediaGroup.TYPE_HOME,
                MediaGroup.TYPE_SUBSCRIPTIONS,
                MediaGroup.TYPE_HISTORY,
                MediaGroup.TYPE_USER_PLAYLISTS,
                TubioSections.MORE,
                MediaGroup.TYPE_SETTINGS
        };

        for (int sectionId : essentials) {
            addSectionLast(sectionId);
        }
    }

    private void addSectionLast(int sectionId) {
        Video item = new Video();
        item.sectionId = sectionId;
        mPinnedItems.add(item);
    }

    /**
     * Existing users: the "More" tab must always be present, otherwise hidden sections would be unreachable.
     * Placed right before Settings.
     */
    private void ensureMoreSection() {
        if (Helpers.findFirst(mPinnedItems, item -> item != null && item.sectionId == TubioSections.MORE) != null) {
            return;
        }

        Video more = new Video();
        more.sectionId = TubioSections.MORE;

        int settingsIdx = Helpers.indexOfFirst(mPinnedItems, item -> item != null && item.sectionId == MediaGroup.TYPE_SETTINGS);

        if (settingsIdx != -1) {
            mPinnedItems.add(settingsIdx, more);
        } else {
            mPinnedItems.add(more);
        }
    }

    private void cleanupPinnedItems() {
        Helpers.removeDuplicates(mPinnedItems);

        Helpers.removeIf(mPinnedItems, item -> {
            if (item == null) {
                return true;
            }

            item.videoId = null;

            // Fix id collision between pinned and default sections
            if (item.getId() < RESERVED_ID && item.getId() >= -1 && item.sectionId == -1) {
                return true;
            }

            return !item.hasPlaylist() && item.channelId == null && item.sectionId == -1 && item.channelGroupId == null && !item.hasReloadPageKey();
        });
    }

    private void restoreState() {
        mOwner = mPrefs.profileSession();
        String data = mPrefs.getSidebarData(mOwner);

        String[] split = Helpers.splitData(data);

        mPinnedItems = Helpers.parseList(split, 0, Video::fromString);
        mBootSectionId = Helpers.parseInt(split, 1, MediaGroup.TYPE_HOME);
        mIsSettingsSectionEnabled = Helpers.parseBoolean(split, 2, true);

        if (mPinnedItems.isEmpty()) {
            initPinnedItems();
        }

        // Backward compatibility
        setSection(MediaGroup.TYPE_SETTINGS, true);
        ensureMoreSection();

        cleanupPinnedItems();
    }

    public synchronized void persistState() {
        mPrefs.setSidebarData(mOwner, Helpers.mergeData(mPinnedItems, mBootSectionId, mIsSettingsSectionEnabled));
    }

    @Override
    public synchronized void onProfileChanged() {
        restoreState();
    }
}
