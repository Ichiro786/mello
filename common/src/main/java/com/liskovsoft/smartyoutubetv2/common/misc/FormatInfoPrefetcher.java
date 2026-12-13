package com.liskovsoft.smartyoutubetv2.common.misc;

import com.liskovsoft.youtubeapi.service.internal.MelloProfiles;
import android.os.Handler;
import android.os.Looper;

import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager;

import io.reactivex.Observable;
import io.reactivex.disposables.Disposable;

/**
 * TUBIO: faster video start.<br/>
 * When the user rests on a video card, the stream info (the slowest part of opening a video: several API calls)
 * is fetched in the background. FormatInfoWrapper caches the last result per videoId and its lookup is synchronized,
 * so a click during an in-flight prefetch simply waits for it instead of starting over.<br/>
 * Debounced: scrolling through a row fires nothing; only a card that stays focused is prefetched.<br/>
 * On a click the fetch starts right away, while the player screen and its engine are still being created.<br/>
 * Every player fetch goes through {@link #fetch(String)}: a fetch that was dropped while it waited for its turn
 * (an older prefetch, a skipped video) is never run. Opening a video drops the prefetch of any other one.
 */
public final class FormatInfoPrefetcher {
    private static final String TAG = FormatInfoPrefetcher.class.getSimpleName();
    private static final long DWELL_MS = 400; // the fetch itself takes ~0.6s on TV boxes now
    private static final Handler sHandler = new Handler(Looper.getMainLooper());
    /**
     * Disposing a running fetch interrupts it, but a fetch waiting on the lock of FormatInfoWrapper can't be interrupted:
     * it would take the lock and start its requests anyway. Taking this one first lets a dropped fetch see it's dropped
     * and skip, with no request sent.
     */
    private static final Object sGate = new Object();
    private static Video sPending;
    private static final long REPEAT_MS = 30_000;
    private static String sLastVideoId;
    private static long sLastTimeMs;
    private static Disposable sAction;
    private static final Runnable sPrefetch = FormatInfoPrefetcher::run;

    private FormatInfoPrefetcher() {
    }

    /**
     * Call on every focused (selected) video card.
     */
    public static void onVideoFocused(Video video) {
        sHandler.removeCallbacks(sPrefetch);

        if (!isPrefetchable(video)) {
            sPending = null;
            return;
        }

        sPending = video;
        sHandler.postDelayed(sPrefetch, DWELL_MS);
    }

    /**
     * The video is being opened but the player can't load it yet (its screen and engine are being created).
     * Start the fetch now so the two overlap. The player's own fetch then waits for it and takes the cached result.
     */
    public static void prefetchNow(Video video) {
        sHandler.removeCallbacks(sPrefetch);
        sPending = null;

        if (video == null || !video.isCurrentProfile() || video.videoId == null || video.isUpcoming) {
            return;
        }

        start(video.videoId);
    }

    /**
     * The player starts the fetch of this video: drop the prefetch of any other video, so it doesn't run ahead of it.
     */
    public static void onVideoOpened(Video video) {
        sHandler.removeCallbacks(sPrefetch);
        sPending = null;

        if (video == null || !video.isCurrentProfile() || !Helpers.equals(video.videoId, sLastVideoId)) {
            RxHelper.disposeActions(sAction);
            sLastVideoId = null;
        }
    }

    /**
     * Stop a pending prefetch (e.g. the screen is closing).
     */
    public static void profileChanged() {
        cancel();
        RxHelper.disposeActions(sAction);
        sLastVideoId = null;
        sLastTimeMs = 0;
    }

    public static void cancel() {
        sHandler.removeCallbacks(sPrefetch);
        sPending = null;
    }

    /**
     * The stream info of the video, fetched in turn with the other player fetches. Not run when disposed before its turn.
     */
    public static Observable<MediaItemFormatInfo> fetch(String videoId) {
        Object owner = MelloProfiles.current();
        return RxHelper.create(emitter -> {
            MediaItemFormatInfo formatInfo;

            synchronized (sGate) {
                if (!MelloProfiles.isCurrent(owner)) {
                    emitter.onComplete();
                    return;
                }
                if (emitter.isDisposed()) {
                    Log.d(TAG, "Skip the dropped fetch of %s", videoId);
                    return;
                }

                formatInfo = YouTubeServiceManager.instance().getMediaItemService().getFormatInfo(videoId);
            }

            if (!MelloProfiles.isCurrent(owner)) {
                emitter.onComplete();
            } else if (formatInfo != null) {
                emitter.onNext(formatInfo);
                emitter.onComplete();
            } else {
                emitter.tryOnError(new IllegalStateException("Format info is null: " + videoId));
            }
        });
    }

    private static void run() {
        Video video = sPending;
        sPending = null;

        // Same card again shortly after: the request is in flight or cached. Re-firing would cancel it.
        if (video == null || !video.isCurrentProfile() || (video.videoId.equals(sLastVideoId) && System.currentTimeMillis() - sLastTimeMs < REPEAT_MS)) {
            return;
        }

        start(video.videoId);
    }

    private static void start(String videoId) {
        // Same video, still in flight: keep it. Its result lands in the cache
        if (videoId.equals(sLastVideoId) && RxHelper.isAnyActionRunning(sAction)) {
            return;
        }

        RxHelper.disposeActions(sAction);

        sLastVideoId = videoId;
        sLastTimeMs = System.currentTimeMillis();
        sAction = fetch(videoId).subscribe(
                formatInfo -> {},
                error -> Log.e(TAG, "Prefetch error: %s", error.getMessage())
        );
    }

    private static boolean isPrefetchable(Video video) {
        return video != null && video.isCurrentProfile()
                && video.videoId != null
                && !video.isUpcoming
                && !video.isLive; // live info expires fast and is cheap to skip
    }
}
