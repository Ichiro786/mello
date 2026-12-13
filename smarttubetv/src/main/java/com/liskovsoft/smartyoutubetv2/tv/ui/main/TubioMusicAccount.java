package com.liskovsoft.smartyoutubetv2.tv.ui.main;

import com.liskovsoft.youtubeapi.service.internal.MelloProfiles;
import android.content.Context;

import androidx.annotation.NonNull;

import com.convx.music.ui.tv.TubioBridge;
import com.liskovsoft.mediaserviceinterfaces.ContentService;
import com.liskovsoft.mediaserviceinterfaces.ServiceManager;
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.YTSignInPresenter;
import com.liskovsoft.smartyoutubetv2.tv.ui.signin.SignInActivity;
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Collections;
import java.util.HashMap;

/**
 * The current Tubio profile's account for Tubio Music: the same TV QR sign-in as the video side,
 * and the account's liked music and playlists through the TV client.
 */
final class TubioMusicAccount implements TubioBridge.AccountProvider {
    private static final int MAX_PAGES = 4;
    /** Opening a playlist needs the item it was listed with. */
    private final Object mOwner = MelloProfiles.current();
    private volatile Map<String, MediaItem> mPlaylists = Collections.emptyMap();

    static TubioMusicAccount forCurrentProfile() { return new TubioMusicAccount(); }

    private boolean current() {
        if (MelloProfiles.isCurrent(mOwner)) return true;
        mPlaylists = Collections.emptyMap();
        return false;
    }

    private void requireSignedIn() {
        if (!isSignedIn()) throw new IllegalStateException("Music profile changed. Reopen Music.");
    }

    private static ServiceManager service() {
        return YouTubeServiceManager.instance();
    }

    @Override
    public boolean isSignedIn() {
        return current() && service().getSignInService().isSigned() && current();
    }

    @Override
    public void openSignIn(@NonNull Context context) {
        if (!current()) return;
        SignInActivity.openedFromMusic();
        YTSignInPresenter.instance(context).start();
    }

    @NonNull
    @Override
    public List<TubioBridge.AccountItem> likedSongs() {
        if (!isSignedIn()) return Collections.emptyList();
        // The first row of the music section is the account's liked music.
        List<MediaGroup> rows = service().getContentService().getMusicObserve().blockingFirst();
        return !current() || rows == null || rows.isEmpty() ? new ArrayList<>() : songs(rows.get(0));
    }

    @NonNull
    @Override
    public List<TubioBridge.AccountItem> playlists() {
        if (!isSignedIn()) return Collections.emptyList();
        mPlaylists = Collections.emptyMap();
        Map<String, MediaItem> fresh = new HashMap<>();
        List<TubioBridge.AccountItem> result = new ArrayList<>();
        MediaGroup group = service().getContentService().getPlaylistsObserve().blockingFirst();

        if (!current() || group == null || group.getMediaItems() == null) {
            return result;
        }

        for (MediaItem item : group.getMediaItems()) {
            String id = item.getPlaylistId() != null ? item.getPlaylistId() : item.getReloadPageKey();

            if (id != null) {
                if (!current()) return Collections.emptyList();
                if (fresh.put(id, item) != null) return Collections.emptyList();
                result.add(toAccountItem(id, item));
            }
        }

        if (!current()) return Collections.emptyList();
        mPlaylists = Collections.unmodifiableMap(fresh);
        return current() ? result : Collections.emptyList();
    }

    @NonNull
    @Override
    public List<TubioBridge.AccountItem> playlistTracks(@NonNull String playlistId) {
        if (!isSignedIn()) return Collections.emptyList();
        // Never re-resolve an old menu's naked playlist ID in a new account.
        MediaItem playlist = mPlaylists.get(playlistId);
        if (playlist == null || !current()) return Collections.emptyList();
        return songs(service().getContentService().getGroup(playlist));
    }

    @Override
    public void setLiked(@NonNull String videoId, boolean liked) {
        requireSignedIn();
        MediaItem item = Video.from(videoId).toMediaItem();
        requireSignedIn();

        if (liked) {
            service().getMediaItemService().setLike(item);
        } else {
            service().getMediaItemService().removeLike(item);
        }
    }

    @Override
    public void addToPlaylist(@NonNull String playlistId, @NonNull String videoId) {
        requireSignedIn();
        MediaItem playlist = mPlaylists.get(playlistId);
        if (playlist == null || !playlistId.equals(playlist.getPlaylistId())) {
            throw new IllegalStateException("Select a playlist from this account.");
        }
        requireSignedIn();
        service().getMediaItemService().addToPlaylistObserve(playlistId, videoId).blockingSubscribe();
    }

    @Override
    public void setSubscribed(@NonNull String channelId, boolean subscribed) {
        requireSignedIn();
        if (subscribed) {
            service().getMediaItemService().subscribe(channelId);
        } else {
            service().getMediaItemService().unsubscribe(channelId);
        }
    }

    private List<TubioBridge.AccountItem> songs(MediaGroup group) {
        if (!current()) return Collections.emptyList();
        List<TubioBridge.AccountItem> result = new ArrayList<>();
        ContentService content = service().getContentService();

        for (int page = 0; group != null && group.getMediaItems() != null && page < MAX_PAGES; page++) {
            for (MediaItem item : group.getMediaItems()) {
                if (item.getVideoId() != null) {
                    result.add(toAccountItem(item.getVideoId(), item));
                }
            }

            if (!current()) return Collections.emptyList();
            group = page + 1 < MAX_PAGES ? content.continueGroup(group) : null;
        }

        return current() ? result : Collections.emptyList();
    }

    private static TubioBridge.AccountItem toAccountItem(String id, MediaItem item) {
        CharSequence second = item.getSecondTitle();

        return new TubioBridge.AccountItem(
                id,
                item.getTitle() != null ? item.getTitle() : "",
                second != null ? second.toString() : "",
                item.getCardImageUrl(),
                (int) (item.getDurationMs() / 1000));
    }
}
