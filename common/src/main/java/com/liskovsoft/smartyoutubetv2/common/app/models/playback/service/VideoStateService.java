package com.liskovsoft.smartyoutubetv2.common.app.models.playback.service;

import com.liskovsoft.youtubeapi.service.internal.MelloProfiles;
import android.annotation.SuppressLint;
import android.content.Context;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.prefs.AppPrefs;
import com.liskovsoft.smartyoutubetv2.common.prefs.AppPrefs.ProfileChangeListener;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class VideoStateService implements ProfileChangeListener {
    @SuppressLint("StaticFieldLeak")
    private static VideoStateService sInstance;
    private static final int LOW_RAM_STATE_MAX_SIZE = 50;
    private static final int HIGH_RAM_STATE_MAX_SIZE = 300;
    private Object mOwner;
    private final List<State> mStates;
    private final AppPrefs mPrefs;
    private static final String DELIM = "&si;";
    private boolean mIsHistoryBroken;
    private long mSessionStartTimeMs;

    private VideoStateService(Context context) {
        mPrefs = AppPrefs.instance(context);
        mPrefs.addListener(this);
        mStates = Helpers.createSafeLRUList(
                Utils.isEnoughRam() ? HIGH_RAM_STATE_MAX_SIZE : LOW_RAM_STATE_MAX_SIZE);
        restoreState();
    }

    public static synchronized VideoStateService instance(Context context) {
        if (sInstance == null && context != null) {
            sInstance = new VideoStateService(context.getApplicationContext());
        }

        return sInstance;
    }

    private boolean active() {
        if (mOwner != mPrefs.profileSession()) restoreState();
        return MelloProfiles.isCurrent(mOwner);
    }

    public synchronized List<State> getStates() {
        return active() ? Collections.unmodifiableList(new ArrayList<>(mStates)) : Collections.emptyList();
    }

    public synchronized @Nullable State getLastState() {
        return active() && !mStates.isEmpty() ? mStates.get(mStates.size() - 1) : null;
    }

    public synchronized State getByVideoId(String videoId) {
        if (videoId != null && active()) {
            for (State state : mStates) {
                if (Helpers.equals(videoId, state.video.videoId)) return state;
            }
        }
        return null;
    }

    public synchronized void removeByVideoId(String videoId) {
        removeForSession(mPrefs.profileSession(), videoId);
    }

    public synchronized void removeForSession(Object owner, String videoId) {
        if (videoId == null || !active() || owner != mOwner) return;
        Helpers.removeIf(mStates, state -> Helpers.equals(state.video.videoId, videoId));
        persistState();
    }

    public synchronized boolean isEmpty() {
        return !active() || mStates.isEmpty();
    }

    public synchronized void save(State state) {
        if (state == null || state.video == null || !active() || state.video.profileSession() != mOwner) return;
        mStates.add(state);
        persistState();
    }

    public synchronized void clear() {
        clearForSession(mPrefs.profileSession());
    }

    public synchronized void clearForSession(Object owner) {
        if (!active() || owner != mOwner) return;
        mStates.clear();
        persistState();
    }

    public synchronized void setHistoryBroken(boolean isBroken) {
        setHistoryBrokenForSession(mPrefs.profileSession(), isBroken);
    }

    public synchronized void setHistoryBrokenForSession(Object owner, boolean isBroken) {
        if (!active() || owner != mOwner || isBroken == mIsHistoryBroken) return;
        mIsHistoryBroken = isBroken;
        persistState();
    }

    public synchronized boolean isHistoryBroken() { return active() && mIsHistoryBroken; }

    public synchronized long getSessionStartTimeMs() {
        return active() ? mSessionStartTimeMs : 0;
    }

    private void restoreState() {
        mStates.clear();
        mIsHistoryBroken = false;
        mSessionStartTimeMs = System.currentTimeMillis();
        mOwner = mPrefs.profileSession();
        if (mOwner == null) return;
        String[] split = Helpers.splitData(mPrefs.getStateUpdaterData(mOwner));
        setStateDataSafe(Helpers.parseStr(split, 0));
        mIsHistoryBroken = Helpers.parseBoolean(split, 1);
        if (!MelloProfiles.isCurrent(mOwner)) {
            mOwner = null;
            mStates.clear();
            mIsHistoryBroken = false;
        }
    }

    public synchronized void persistNow() {
        // Never run the old callback against a different profile's mutable state.
        if (MelloProfiles.isCurrent(mOwner)) persistState();
    }

    private void persistState() {
        if (!MelloProfiles.isCurrent(mOwner)) return;
        String serialized = getStateData();
        mPrefs.setStateUpdaterData(mOwner, mIsHistoryBroken ? Helpers.mergeData(serialized, true) : serialized);
    }

    public static class State {
        private static final String DELIM = "&sf;";
        public final Video video;
        public final long positionMs;
        public final long durationMs;
        public final float speed;
        public final long timestamp = System.currentTimeMillis();

        public State(Video video, long positionMs) {
            this(video, positionMs, -1);
        }

        public State(Video video, long positionMs, long durationMs) {
            this(video, positionMs, durationMs, 1.0f);
        }

        public State(Video video, long positionMs, long durationMs, float speed) {
            this.video = video;
            this.positionMs = positionMs;
            this.durationMs = durationMs;
            this.speed = speed;
        }

        public static State from(String spec) {
            if (spec == null) {
                return null;
            }

            String[] split = Helpers.split(spec, DELIM);

            String videoId = Helpers.parseStr(split, 0);
            long positionMs = Helpers.parseLong(split, 1);
            long durationMs = Helpers.parseLong(split, 2);
            float speed = Helpers.parseFloat(split, 3);

            Video video = Video.fromString(videoId);

            // backward compatibility
            if (video == null) {
                video = new Video();
                video.videoId = videoId;
            }

            if (durationMs == -1) {
                durationMs = video.getDurationMs();
            }

            if (durationMs > 0) {
                video.percentWatched = (positionMs * 100f) / durationMs;
            }

            return new State(video, positionMs, durationMs, speed);
        }

        @NonNull
        @Override
        public String toString() {
            return Helpers.merge(DELIM, video, positionMs, durationMs, speed);
        }

        @Override
        public boolean equals(@Nullable Object obj) {
            if (obj instanceof State) {
                return Helpers.equals(video, ((State) obj).video);
            }

            return false;
        }
    }

    @Override
    public synchronized void onProfileChanged() {
        if (mOwner != mPrefs.profileSession()) restoreState();
    }

    private void setStateDataSafe(String data) {
        try {
            setStateData(data);
        } catch (RuntimeException malformed) {
            mStates.clear();
        }
    }

    private void setStateData(String data) {
        if (data != null) {
            String[] split = Helpers.split(data, DELIM);

            for (String spec : split) {
                State state = State.from(spec);

                if (state != null) {
                    mStates.add(state);
                }
            }
        }
    }

    private String getStateData() {
        StringBuilder sb = new StringBuilder();

        for (State state : mStates) {
            if (sb.length() != 0) {
                sb.append(DELIM);
            }

            sb.append(state);
        }

        return sb.toString();
    }
}
