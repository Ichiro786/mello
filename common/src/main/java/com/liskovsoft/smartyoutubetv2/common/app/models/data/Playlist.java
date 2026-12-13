package com.liskovsoft.smartyoutubetv2.common.app.models.data;

import com.liskovsoft.youtubeapi.service.internal.MelloProfiles;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Manages a playlist of videos.
 */
public class Playlist {
    private static final int LOW_RAM_PLAYLIST_MAX_SIZE = 50;
    private static final int HIGH_RAM_PLAYLIST_MAX_SIZE = 300;
    private final int mPlaylistMaxSize;
    private final List<Video> mPlaylist;
    private final List<Video> mSyncedItems;
    private int mCurrentIndex;
    private static Playlist sInstance;

    private final Object mOwner;

    private Playlist(Object owner) {
        mOwner = owner;
        mPlaylist = new ArrayList<>();
        mSyncedItems = new ArrayList<>();
        mCurrentIndex = -1;
        mPlaylistMaxSize = Utils.isEnoughRam() ? HIGH_RAM_PLAYLIST_MAX_SIZE : LOW_RAM_PLAYLIST_MAX_SIZE;
    }

    public static synchronized Playlist instance() {
        Object owner = MelloProfiles.current();
        if (sInstance == null || sInstance.mOwner != owner) {
            if (sInstance != null) sInstance.revoke();
            sInstance = new Playlist(owner);
        }
        return sInstance;
    }

    private synchronized void revoke() {
        mPlaylist.clear();
        mSyncedItems.clear();
        mCurrentIndex = -1;
    }

    private boolean active() {
        if (MelloProfiles.isCurrent(mOwner)) return true;
        revoke();
        return false;
    }

    private boolean accepts(Video video) {
        return active() && video != null && video.profileSession() == mOwner;
    }

    /**
     * Clears the videos from the playlist.
     */
    public synchronized void clear() {
        mPlaylist.clear();
        mCurrentIndex = -1;
    }

    public synchronized void clearPosition() {
        if (!active()) return;
        mCurrentIndex = -1;
    }

    /**
     * Used to sync list with remotely added items
     */
    public synchronized void addAll(List<Video> videos) {
        if (videos == null || !active()) return;
        for (Video item : videos) if (!accepts(item)) return;
        mPlaylist.removeAll(videos);
        mPlaylist.addAll(videos);
    }

    /**
     * Adds a video to the end of the playlist.
     *
     * @param video to be added to the playlist.
     */
    public synchronized void add(Video video) {
        if (!accepts(video)) return;
        if (Video.isEmpty(video)) {
            return;
        }

        Video current = getCurrent();

        // Skip add currently playing item
        // And replace to correct position sync in fragments
        if (video.equals(current)) {
            replace(current, video);
            return;
        }

        boolean isLastElement = !mPlaylist.isEmpty() && video.equals(mPlaylist.get(mPlaylist.size() - 1));

        remove(video);

        mPlaylist.add(video);

        // Replacing last element? Increase index then.
        if (isLastElement) {
            mCurrentIndex++;
        }

        // Video opened from the browser or suggestions.
        // In this case remove all next items.
        trimPlaylist();
        stripPrevItem();
    }

    public synchronized void next(Video video) {
        if (!accepts(video)) return;
        if (Video.isEmpty(video)) {
            return;
        }

        remove(video);

        int nextIdx = mPlaylist.size() > mCurrentIndex ? mCurrentIndex + 1 : mPlaylist.size() - 1;

        // IndexOutOfBoundsException fix
        if (nextIdx < 0) {
            return;
        }

        mPlaylist.add(nextIdx, video);

        // Video opened from the browser or suggestions.
        // In this case remove all next items.
        trimPlaylist();
        stripPrevItem();
    }

    public synchronized void remove(Video video) {
        if (!accepts(video)) return;
        if (Video.isEmpty(video)) {
            return;
        }

        // Skip remove currently playing item
        //if (video.equals(getCurrent())) {
        //    return;
        //}

        int index = mPlaylist.indexOf(video);

        // If contains
        if (index >= 0) {
            mPlaylist.remove(video);

            // Shift video stack index if needed
            // Don't remove current index. Except this is the last element.
            // Give a chance to replace current element.
            if (index < mCurrentIndex) {
                mCurrentIndex--;
            }

            // Index out of bounds as the result of previous operation.
            // Select last element in this case.
            if (mCurrentIndex >= mPlaylist.size()) {
                mCurrentIndex = mPlaylist.size() - 1;
            }
        }
    }

    public synchronized boolean contains(Video video) {
        if (!accepts(video)) return false;
        if (Video.isEmpty(video)) {
            return false;
        }

        return mPlaylist.contains(video);
    }

    public synchronized boolean containsAfterCurrent(Video video) {
        if (!accepts(video)) return false;
        if (Video.isEmpty(video)) {
            return false;
        }

        List<Video> afterCurrent = getAllAfterCurrent();

        return afterCurrent != null && afterCurrent.contains(video);
    }

    ///**
    // * Trim playlist if one exceeds needed size or current element not last in the list
    // */
    //private void trimPlaylist() {
    //    int fromIndex = 0;
    //    int toIndex = mCurrentIndex + 1;
    //
    //    boolean isLastElement = mCurrentIndex == (mPlaylist.size() - 1);
    //    boolean playlistTooBig = mPlaylist.size() > PLAYLIST_MAX_SIZE;
    //
    //    if (playlistTooBig) {
    //        fromIndex = mPlaylist.size() - PLAYLIST_MAX_SIZE;
    //    }
    //
    //    if (!isLastElement || playlistTooBig) {
    //        mPlaylist = mPlaylist.subList(fromIndex, toIndex);
    //        mCurrentIndex = mPlaylist.size() - 1;
    //    }
    //}

    /**
     * Moves to the next video in the playlist. If already at the end of the playlist, null will
     * be returned and the position will not change.
     *
     * @return The next video in the playlist.
     */
    public synchronized Video getNext() {
        if (!active()) return null;
        if (mCurrentIndex >= 0 && (mCurrentIndex + 1) < mPlaylist.size()) {
            return mPlaylist.get(mCurrentIndex + 1);
        }

        return null;
    }

    /**
     * Moves to the previous video in the playlist. If the playlist is already at the beginning,
     * null will be returned and the position will not change.
     *
     * @return The previous video in the playlist.
     */
    public synchronized Video getPrevious() {
        if (!active()) return null;
        if ((mCurrentIndex - 1) >= 0) {
            return mPlaylist.get(mCurrentIndex - 1);
        }

        return null;
    }

    public synchronized void setCurrent(Video video) {
        if (!accepts(video)) return;
        if (Video.isEmpty(video)) {
            return;
        }

        int currentPosition = mPlaylist.indexOf(video);

        if (currentPosition >= 0) {
            mCurrentIndex = currentPosition;
        } else {
            add(video);
            mCurrentIndex = mPlaylist.size() - 1;
        }
    }

    public synchronized Video getCurrent() {
        if (!active()) return null;
        if (mCurrentIndex < mPlaylist.size() && mCurrentIndex >= 0) {
            return mPlaylist.get(mCurrentIndex);
        }

        return null;
    }

    public synchronized List<Video> getAll() {
        if (!active()) return Collections.emptyList();
        return Collections.unmodifiableList(new ArrayList<>(mPlaylist));
    }

    public synchronized List<Video> getAllReversed() {
        if (!active()) return Collections.emptyList();
        List<Video> reversed = new ArrayList<>(mPlaylist.size());
        for (int i = mPlaylist.size() - 1; i >= 0; i--) {
            reversed.add(mPlaylist.get(i));
        }

        return reversed;
    }

    public synchronized List<Video> getChangedItems() {
        if (!active()) return Collections.emptyList();
        return Collections.unmodifiableList(new ArrayList<>(mSyncedItems));
    }

    public synchronized boolean hasNext() {
        return getNext() != null;
    }

    public synchronized List<Video> getAllAfterCurrent() {
        if (!active()) return Collections.emptyList();
        if (mCurrentIndex == -1) {
            return new ArrayList<>(mPlaylist);
        }

        int fromIndex = mCurrentIndex + 1;
        if (fromIndex > 0 && fromIndex < mPlaylist.size()) {
            return new ArrayList<>(mPlaylist.subList(fromIndex, mPlaylist.size()));
        }

        return null;
    }

    public synchronized void removeAllAfterCurrent() {
        if (!active()) return;
        if (mCurrentIndex == -1) {
            return;
        }

        int fromIndex = mCurrentIndex + 1;
        int size = mPlaylist.size();
        if (fromIndex > 0 && fromIndex < size) {
            //mPlaylist = mPlaylist.subList(0, fromIndex);
            mPlaylist.subList(fromIndex, size).clear();
        }
    }

    /**
     * Trim playlist if one exceeds needed size or current element not last in the list
     */
    private void trimPlaylist() {
        int size = mPlaylist.size();
        boolean playlistTooBig = size > mPlaylistMaxSize;

        if (playlistTooBig) {
            int toIndex = size - mPlaylistMaxSize;
            mPlaylist.subList(0, toIndex).clear();
            mCurrentIndex -= toIndex;
        }
    }

    /**
     * Do some cleanup to prevent possible OOM exception
     */
    private void stripPrevItem() {
        if (mCurrentIndex == -1) {
            return;
        }

        int prevPosition = mCurrentIndex - 1;

        if (prevPosition < mPlaylist.size() && prevPosition >= 0) {
            Video prevItem = mPlaylist.get(prevPosition);
            if (prevItem != null) {
                //prevItem.mediaItem = null; // Don't remove: stores feedback tokens
                prevItem.nextMediaItem = null;
                prevItem.shuffleMediaItem = null;
            }
        }
    }

    private void replace(Video origin, Video newItem) {
        int index = mPlaylist.indexOf(origin);

        if (index != -1) {
            mPlaylist.set(index, newItem);
        }
    }

    public synchronized void onNewSession() {
        mSyncedItems.clear();
    }

    /**
     * Since all items are clones (saves memory) we need to sync sometimes.
     */
    public synchronized void sync(Video origin) {
        if (!accepts(origin)) return;
        if (origin == null) {
            return;
        }

        // Sync to maintain order. Item may be cloned.
        for (Video video : mPlaylist) {
            if (video.equals(origin)) {
                video.sync(origin);
                break;
            }
        }

        // Replace if exists. Item may be cloned.
        mSyncedItems.remove(origin);
        mSyncedItems.add(origin);
    }
}