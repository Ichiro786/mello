package com.liskovsoft.smartyoutubetv2.common.app.presenters;

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import io.reactivex.Observable;

/**
 * TUBIO: signed out, YouTube returns no Home feed (no access token), so the Guest Home was empty.<br/>
 * When the Home feed brings no videos, the rows of the public sections that work without an account follow it.
 */
final class GuestHomeFallback {
    private static final int[] FALLBACK_SECTIONS = {
            MediaGroup.TYPE_MUSIC, MediaGroup.TYPE_GAMING, MediaGroup.TYPE_NEWS, MediaGroup.TYPE_SPORTS, MediaGroup.TYPE_LIVE
    };

    private GuestHomeFallback() {
    }

    static Observable<List<MediaGroup>> wrap(Observable<List<MediaGroup>> home, Map<Integer, Observable<List<MediaGroup>>> rowMapping) {
        AtomicBoolean hasVideos = new AtomicBoolean();

        Observable<List<MediaGroup>> fallback = Observable.defer(() -> {
            if (hasVideos.get()) {
                return Observable.empty();
            }

            List<Observable<List<MediaGroup>>> sources = new ArrayList<>();
            for (int sectionId : FALLBACK_SECTIONS) {
                Observable<List<MediaGroup>> rows = rowMapping.get(sectionId);
                if (rows != null) {
                    sources.add(rows.onErrorResumeNext(Observable.empty()));
                }
            }

            return Observable.concat(sources);
        });

        Observable<List<MediaGroup>> source = home != null ? home.onErrorResumeNext(Observable.empty()) : Observable.empty();

        return source
                .doOnNext(groups -> {
                    if (groups == null) {
                        return;
                    }
                    for (MediaGroup group : groups) {
                        if (group != null && !group.isEmpty()) {
                            hasVideos.set(true);
                            break;
                        }
                    }
                })
                .concatWith(fallback);
    }
}
