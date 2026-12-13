package com.liskovsoft.smartyoutubetv2.tv.ui.playback;

import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;

import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;

/**
 * Process-local, one-use continuation for a configuration change. The Bundle holds a local
 * Binder, never a bare media ID. A lost process returns no local ticket: a new selection must
 * not reconstitute the previous owner's playback. Explicit user opens do not use this path.
 * Keep neither a Player/Activity nor a playlist/account in the saved state.
 */
final class PlaybackResume extends Binder {
    private static final String KEY = "mello.playback.localResume";
    private Video saved;

    private PlaybackResume(Video snapshot) {
        saved = snapshot;
    }

    static void save(Bundle out, Video current, long positionMs, boolean incognito) {
        out.remove(KEY);
        if (current == null || !current.isCurrentProfile() || current.videoId == null ||
                current.videoId.trim().isEmpty()) return;

        // Capture a small independent object now, not Video.from(savedId) after an account change.
        Video snapshot = Video.from(current.videoId);
        if (snapshot.profileSession() != current.profileSession() || !snapshot.isCurrentProfile()) return;
        snapshot.finishOnEnded = current.finishOnEnded;
        snapshot.incognito = current.incognito || incognito;
        snapshot.isShorts = current.isShorts;
        snapshot.pendingPosMs = !current.isLive && positionMs > 0 ? positionMs : -1L;
        out.putBinder(KEY, new PlaybackResume(snapshot));
    }

    static PlaybackResume read(Bundle in) {
        IBinder binder = in != null ? in.getBinder(KEY) : null;
        // A remote/dead BinderProxy, an older bare ID or a missing ticket is not resumable.
        return binder instanceof PlaybackResume ? (PlaybackResume) binder : null;
    }

    synchronized Video take(boolean explicitOpen) {
        Video snapshot = saved;
        saved = null;
        if (explicitOpen || snapshot == null || !snapshot.isCurrentProfile()) return null;
        return snapshot;
    }
}
