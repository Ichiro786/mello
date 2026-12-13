package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import com.liskovsoft.youtubeapi.service.internal.MelloProfiles;
import android.content.Context;
import android.database.ContentObserver;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import androidx.annotation.Nullable;
import com.liskovsoft.mediaserviceinterfaces.ServiceManager;
import com.liskovsoft.mediaserviceinterfaces.RemoteControlService;
import com.liskovsoft.mediaserviceinterfaces.data.Command;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.BasePlayerController;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager.PlayerConstants;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager.PlayerUI;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem;
import com.liskovsoft.smartyoutubetv2.common.prefs.common.DataChangeBase.OnDataChange;
import com.liskovsoft.smartyoutubetv2.common.prefs.RemoteControlData;
import com.liskovsoft.smartyoutubetv2.common.utils.CastSource;
import com.liskovsoft.smartyoutubetv2.common.utils.TubioMusicLauncher;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager;
import io.reactivex.disposables.Disposable;
import java.util.List;
import java.util.Locale;

public class RemoteController extends BasePlayerController implements OnDataChange {
    private static final String TAG = RemoteController.class.getSimpleName();
    private static final long APP_INIT_DELAY_MS = 2_000; // TUBIO: was 10s, a phone cast right after launch was lost
    private static final long RETRY_MIN_MS = 3_000;
    private static final long RETRY_MAX_MS = 60_000;
    private long mRetryDelayMs = RETRY_MIN_MS;
    private final Runnable mRelisten = this::relisten;
    private final Runnable mStartListeningInt = this::startListeningInt;
    private final RemoteControlService mRemoteControlService;
    private final RemoteControlData mRemoteControlData;
    private Disposable mListeningAction;
    private Disposable mPostStartPlayAction;
    private Disposable mPostStateAction;
    private Disposable mPostVolumeAction;
    private boolean mConnected;
    private Object mListeningOwner;

    public void profileChanged() {
        if (MelloProfiles.isCurrent(mListeningOwner)) return;
        stopListening();
        mRetryDelayMs = RETRY_MIN_MS;
        tryListening();
    }
    private long mNewVideoPositionMs;
    private Disposable mActionDown;
    private Disposable mActionUp;
    private ContentObserver mVolumeObserver;
    private long mVolumeSelfChangeMs;

    public RemoteController(Context context) {
        // Start receiving a commands as early as possible
        ServiceManager service = YouTubeServiceManager.instance();
        mRemoteControlService = service.getRemoteControlService();
        mRemoteControlData = RemoteControlData.instance(context);
        mRemoteControlData.setOnChange(this);
        tryListening();
    }

    @Override
    public void onDataChange() {
        tryListening();
    }

    @Override
    public void onNewVideo(Video item) {
        if (item != null && item.isCurrentProfile() && item.profileSession() == mListeningOwner) {
            Log.d(TAG, "Open video. Is remote connected: %s", mConnected);
            item.isRemote = mConnected;
        }
    }

    @Override
    public void onInit() {
        tryListening();
    }

    @Override
    public void onViewResumed() {
        tryListening();
    }

    @Override
    public void onVideoLoaded(Video item) {
        if (getPlayer() == null || item == null || !item.isCurrentProfile() || item.profileSession() != mListeningOwner) {
            return;
        }

        if (mNewVideoPositionMs > 0) {
            getPlayer().setPositionMs(mNewVideoPositionMs);
            mNewVideoPositionMs = 0;
        }

        postStartPlaying(item, getPlayer().getPlayWhenReady() ? RemoteControlService.STATE_PLAYING : RemoteControlService.STATE_PAUSED);
        if (mConnected) {
            mRemoteControlData.setLastVideo(item);
        }
    }

    @Override
    public void onPlay() {
        postPlayState(RemoteControlService.STATE_PLAYING);
    }

    @Override
    public void onPause() {
        postPlayState(RemoteControlService.STATE_PAUSED);
    }

    @Override
    public void onPlayEnd() {
        switch (getPlayerData().getPlaybackMode()) {
            // The IDLE state just hangs phone's current video (spinning circle)
            case PlayerConstants.PLAYBACK_MODE_CLOSE:
            case PlayerConstants.PLAYBACK_MODE_PAUSE:
            case PlayerConstants.PLAYBACK_MODE_ALL:
                postPlayState(RemoteControlService.STATE_PAUSED);
                break;
            case PlayerConstants.PLAYBACK_MODE_ONE:
                postStartPlaying(getVideo(), RemoteControlService.STATE_PLAYING);
                break;
        }
    }

    @Override
    public void onTrackSelected(FormatItem track) {
        if (track.getType() == FormatItem.TYPE_SUBTITLE) {
            if (getPlayer() == null) {
                return;
            }
            Log.d(TAG, "Subtitle track changed, %s", track);
            // Post subtitle change immediately when user select subtitle track.
            postSubtitleChange(track.getFormatId(), track.getLanguage());
        }
    }

    @Override
    public void onEngineReleased() {
        // The IDLE state just hangs phone's current video (spinning circle)
        postPlayState(RemoteControlService.STATE_PAUSED);
        // Below doesn't work on Vanced
        //postStartPlaying(null);
    }

    @Override
    public void onFinish() {
        // User action detected. Hide remote playlist.
        mConnected = false;
    }

    private void postStartPlaying(@Nullable Video item, int state) {
        if (isRemoteDisabled()) {
            return;
        }

        String videoId = null;
        long positionMs = -1;
        long durationMs = -1;

        if (item != null && getPlayer() != null) {
            videoId = item.videoId;
            positionMs = getPlayer().getPositionMs();
            durationMs = getPlayer().getDurationMs();
        }

        postStartPlaying(videoId, positionMs, durationMs, state);
    }

    private void postStartPlaying(String videoId, long positionMs, long durationMs, int state) {
        if (isRemoteDisabled()) {
            return;
        }

        RxHelper.disposeActions(mPostStartPlayAction);

        mPostStartPlayAction = RxHelper.execute(
                mRemoteControlService.postStartPlayingObserve(videoId, positionMs, durationMs, state)
        );
    }

    private void postState(long positionMs, long durationMs, int state) {
        if (isRemoteDisabled()) {
            return;
        }

        RxHelper.disposeActions(mPostStateAction);

        mPostStateAction = RxHelper.execute(
                mRemoteControlService.postStateChangeObserve(positionMs, durationMs, state)
        );
    }

    private void postVolumeChange(int volume) {
        if (isRemoteDisabled()) {
            return;
        }

        RxHelper.disposeActions(mPostVolumeAction);

        mPostVolumeAction = RxHelper.execute(
                mRemoteControlService.postVolumeChangeObserve(volume)
        );
    }

    private void postSubtitleChange(String vssId, String languageCode) {
        if (isRemoteDisabled()) {
            return;
        }

        RxHelper.disposeActions(mPostStateAction);
        mPostStateAction = RxHelper.execute(
                mRemoteControlService.postSubtitleChangeObserve(vssId, languageCode)
        );
    }

    private void postPlayState(int state) {
        if (getPlayer() == null) {
            return;
        }

        postState(getPlayer().getPositionMs(), getPlayer().getDurationMs(), state);
    }

    private void postSeek(long positionMs) {
        postState(positionMs, getPlayer().getDurationMs(), getPlayer().isPlaying() ? RemoteControlService.STATE_PLAYING : RemoteControlService.STATE_PAUSED);
    }

    private void postIdle() {
        postState(-1, -1, RemoteControlService.STATE_IDLE);
    }

    private void tryListening() {
        Object owner = MelloProfiles.current();
        if (mListeningOwner != owner) stopListening();
        if (owner != null && mRemoteControlData.isRemoteListeningEnabled()) {
            mListeningOwner = owner;
            startListening();
        } else {
            stopListening();
        }
    }

    private void startListening() {
        if (mListeningAction != null && !mListeningAction.isDisposed()) {
            return;
        }

        Utils.postDelayed(mStartListeningInt, APP_INIT_DELAY_MS);
    }

    private void startListeningInt() {
        Object owner = mListeningOwner;
        if (!MelloProfiles.isCurrent(owner) || !mRemoteControlData.isRemoteListeningEnabled()) return;
        if (mListeningAction != null && !mListeningAction.isDisposed()) {
            return;
        }

        // TUBIO: the session used to end for good on any error (with an error toast) or when the lounge loop stopped,
        // and phones could no longer cast until the app was reopened. Now it reconnects with a backoff.
        mListeningAction = mRemoteControlService.getCommandObserve()
                .subscribe(
                        command -> {
                            if (owner != mListeningOwner || !MelloProfiles.isCurrent(owner)) return;
                            mRetryDelayMs = RETRY_MIN_MS;
                            processCommand(command);
                        },
                        error -> {
                            if (owner != mListeningOwner || !MelloProfiles.isCurrent(owner)) return;
                            Log.e(TAG, "startListening error: %s", error.getMessage());
                            scheduleRelisten();
                        },
                        () -> {
                            if (owner != mListeningOwner || !MelloProfiles.isCurrent(owner)) return;
                            Log.d(TAG, "Remote session has been closed. Reconnecting...");
                            scheduleRelisten();
                        }
                );
    }

    private void scheduleRelisten() {
        if (!MelloProfiles.isCurrent(mListeningOwner) || !mRemoteControlData.isRemoteListeningEnabled()) {
            return;
        }

        long delayMs = mRetryDelayMs;
        mRetryDelayMs = Math.min(mRetryDelayMs * 2, RETRY_MAX_MS);
        Utils.removeCallbacks(mRelisten);
        Utils.postDelayed(mRelisten, delayMs);
    }

    private void relisten() {
        if (mRemoteControlData.isRemoteListeningEnabled()) {
            startListeningInt();
        }
    }

    private void stopListening() {
        mListeningOwner = null;
        mConnected = false;
        mNewVideoPositionMs = 0;
        RxHelper.disposeActions(mActionDown, mActionUp);
        RxHelper.disposeActions(mListeningAction, mPostStartPlayAction, mPostStateAction, mPostVolumeAction);
        unregisterVolumeObserver();
        Utils.removeCallbacks(mStartListeningInt, mRelisten);
    }

    /**
     * TUBIO: casts from the YouTube Music app go to Tubio Music, casts from YouTube go to the video player
     * (see {@link CastSource}). When the sender is unknown, music gets the cast only while it is on screen.
     * Returns true when the command was handled by music.
     */
    private boolean processByMusic(Command command) {
        Object owner = mListeningOwner;
        if (!MelloProfiles.isCurrent(owner)) return false;
        Context context = getContext();
        int type = command.getType();
        if (context == null || !TubioMusicLauncher.isInstalled(context)) {
            return false;
        }

        int source = CastSource.current(context);
        boolean opening = type == Command.TYPE_OPEN_VIDEO || type == Command.TYPE_SUBTITLES;
        boolean toMusic;
        if (source == CastSource.MUSIC) {
            // A new song always opens music; transport commands go to music unless a video player is showing
            toMusic = opening || getPlayer() == null;
        } else if (source == CastSource.VIDEO) {
            toMusic = false;
        } else {
            toMusic = getPlayer() == null && TubioMusicLauncher.isMusicActive(context);
        }
        if (!toMusic) {
            return false;
        }

        switch (type) {
            case Command.TYPE_OPEN_VIDEO:
            case Command.TYPE_SUBTITLES:
                if (command.getVideoId() == null) {
                    return false;
                }
                TubioMusicLauncher.launch(context, command.getVideoId(), command.getPlaylistId());
                if (command.getCurrentTimeMs() > 1_000) {
                    Utils.postDelayed(() -> {
                        if (MelloProfiles.isCurrent(owner) && owner == mListeningOwner)
                            TubioMusicLauncher.musicCommand(TubioMusicLauncher.CMD_SEEK, command.getCurrentTimeMs());
                    }, 2_500);
                }
                break;
            case Command.TYPE_PLAY:
                TubioMusicLauncher.musicCommand(TubioMusicLauncher.CMD_PLAY, 0);
                break;
            case Command.TYPE_PAUSE:
                TubioMusicLauncher.musicCommand(TubioMusicLauncher.CMD_PAUSE, 0);
                break;
            case Command.TYPE_NEXT:
                TubioMusicLauncher.musicCommand(TubioMusicLauncher.CMD_NEXT, 0);
                break;
            case Command.TYPE_PREVIOUS:
                TubioMusicLauncher.musicCommand(TubioMusicLauncher.CMD_PREVIOUS, 0);
                break;
            case Command.TYPE_SEEK:
                TubioMusicLauncher.musicCommand(TubioMusicLauncher.CMD_SEEK, command.getCurrentTimeMs());
                break;
            case Command.TYPE_STOP:
                TubioMusicLauncher.musicCommand(TubioMusicLauncher.CMD_STOP, 0);
                break;
            case Command.TYPE_GET_STATE:
                break;
            default:
                return false;
        }

        // Tell the phone what music is doing (after the command had a moment to apply)
        Utils.postDelayed(() -> {
            if (MelloProfiles.isCurrent(owner) && owner == mListeningOwner) postMusicState();
        }, opening ? 1_800 : 300);
        return true;
    }

    private void postMusicState() {
        Object owner = mListeningOwner;
        TubioMusicLauncher.musicState((videoId, positionMs, durationMs, playing) -> {
            if (!MelloProfiles.isCurrent(owner) || owner != mListeningOwner) return;
            int state = playing ? RemoteControlService.STATE_PLAYING : RemoteControlService.STATE_PAUSED;
            if (videoId != null) {
                postStartPlaying(videoId, positionMs, durationMs, state);
            } else {
                postState(positionMs, durationMs, state);
            }
        });
    }

    private void processCommand(Command command) {
        Object owner = mListeningOwner;
        if (!MelloProfiles.isCurrent(owner)) return;
        switch (command.getType()) {
            case Command.TYPE_IDLE:
            case Command.TYPE_UNDEFINED:
            case Command.TYPE_UPDATE_PLAYLIST:
                break;
            case Command.TYPE_STOP:
            case Command.TYPE_DISCONNECTED:
                mConnected = false;
                break;
            default:
                mConnected = true;
        }

        Log.d(TAG, "Is remote connected: %s, command type: %s", mConnected, command.getType());

        if (processByMusic(command)) {
            return;
        }

        switch (command.getType()) {
            case Command.TYPE_OPEN_VIDEO:
                if (getPlayer() != null) {
                    getPlayer().showOverlay(false);
                }
                movePlayerToForeground();
                Video newVideo = Video.from(command.getVideoId());
                newVideo.remotePlaylistId = command.getPlaylistId();
                newVideo.playlistIndex = command.getPlaylistIndex();
                newVideo.isRemote = true;
                mNewVideoPositionMs = command.getCurrentTimeMs();
                openNewVideo(newVideo);
                break;
            case Command.TYPE_SUBTITLES:
                if (getPlayer() != null) {
                    getPlayer().showOverlay(false);
                }
                movePlayerToForeground();
                Video subsVideo = Video.from(command.getVideoId());
                if (Helpers.equals(getVideo(), subsVideo)) {
                    subsVideo = getVideo();
                }
                subsVideo.remotePlaylistId = command.getPlaylistId();
                subsVideo.playlistIndex = command.getPlaylistIndex();
                subsVideo.isRemote = true;
                mNewVideoPositionMs = command.getCurrentTimeMs();

                String langCode = command.getSubLanguageCode();
                if (langCode != null && !langCode.trim().isEmpty() && getPlayer() != null) {
                    List<FormatItem> subs = getPlayer().getSubtitleFormats();
                    if (subs != null) {
                        FormatItem selected = null;
                        for (FormatItem item : subs) {
                            Locale languageLocale = new Locale(langCode);
                            String currentLocale = languageLocale.getDisplayLanguage().toLowerCase();
                            if (item.getLanguage() != null && item.getLanguage().toLowerCase().contains(currentLocale)) {
                                selected = item;
                                break;
                            }
                        }

                        if (selected != null) {
                            getPlayer().setFormat(selected);
                        }
                    }
                    getPlayer().showSubtitles(true);
                    getPlayer().setButtonState(R.id.lb_control_closed_captioning, PlayerUI.BUTTON_ON);
                    //getMainController().onButtonClicked(R.id.lb_control_closed_captioning, PlayerUI.BUTTON_OFF);
                 } else if (getPlayer() != null) {
                    getPlayer().showSubtitles(false);
                    getPlayer().setButtonState(R.id.lb_control_closed_captioning, PlayerUI.BUTTON_OFF);
                    //getMainController().onButtonClicked(R.id.lb_control_closed_captioning, PlayerUI.BUTTON_ON);
                 }
                 openNewVideo(subsVideo);
                 break;
            case Command.TYPE_UPDATE_PLAYLIST:
                if (getPlayer() != null && mConnected) {
                    Video video = getVideo();
                    // Ensure that remote playlist already playing
                    if (video != null && video.remotePlaylistId != null) {
                        video.remotePlaylistId = command.getPlaylistId();
                        video.playlistParams = null;
                        video.isRemote = true;
                        getController(SuggestionsController.class).loadSuggestions(video);
                    }
                }
                break;
            case Command.TYPE_SEEK:
                if (getPlayer() != null) {
                    getPlayer().showOverlay(false);
                    movePlayerToForeground();
                    getPlayer().setPositionMs(command.getCurrentTimeMs());
                    postSeek(command.getCurrentTimeMs());
                } else {
                    openNewVideo(getVideo());
                }
                break;
            case Command.TYPE_PLAY:
                if (getPlayer() != null) {
                    movePlayerToForeground();
                    getPlayer().setPlayWhenReady(true);
                    //postStartPlaying(getController().getVideo(), true);
                    postPlayState(RemoteControlService.STATE_PLAYING);
                } else {
                    // Already connected
                    openNewVideo(getVideo() != null ? getVideo() : mRemoteControlData.getLastVideo());
                }
                break;
            case Command.TYPE_PAUSE:
                if (getPlayer() != null) {
                    movePlayerToForeground();
                    getPlayer().setPlayWhenReady(false);
                    //postStartPlaying(getController().getVideo(), false);
                    postPlayState(RemoteControlService.STATE_PAUSED);
                } else {
                    // Already connected
                    openNewVideo(getVideo() != null ? getVideo() : mRemoteControlData.getLastVideo());
                }
                break;
            case Command.TYPE_NEXT:
                if (getMainController() != null) {
                    movePlayerToForeground();
                    getController(VideoLoaderController.class).loadNext();
                } else {
                    openNewVideo(getVideo());
                }
                break;
            case Command.TYPE_PREVIOUS:
                if (getMainController() != null && getPlayer() != null) {
                    movePlayerToForeground();
                    // Switch immediately. Skip position reset logic.
                    getController(VideoLoaderController.class).loadPrevious();
                } else {
                    openNewVideo(getVideo());
                }
                break;
            case Command.TYPE_GET_STATE:
                if (getPlayer() != null) {
                    getViewManager().moveAppToForeground();
                    postStartPlaying(getVideo(), getPlayer().isPlaying() ? RemoteControlService.STATE_PLAYING : RemoteControlService.STATE_PAUSED);
                } else {
                    postStartPlaying(null, RemoteControlService.STATE_PAUSED);
                }
                break;
            case Command.TYPE_VOLUME:
                int volume = command.getVolume();

                if (command.getDelta() != -1) { // using phone volume sliders
                    volume = Utils.getVolume(getContext(), getPlayer()) + command.getDelta();
                }

                Utils.setVolume(getContext(), getPlayer(), volume);
                mVolumeSelfChangeMs = System.currentTimeMillis();

                if (command.getDelta() != -1) { // using phone volume sliders
                    postVolumeChange(Utils.getVolume(getContext(), getPlayer()));
                } else {
                    postVolumeChange(volume);
                }
                break;
            case Command.TYPE_STOP:
                // Close player
                if (getPlayer() != null) {
                    getPlayer().finish();
                }
                //// Finish the app
                //if (getActivity() != null) {
                //    ViewManager.instance(getActivity()).properlyFinishTheApp(getActivity());
                //}
                break;
            case Command.TYPE_CONNECTED:
                //movePlayerToForeground();
                // NOTE: there are possible false calls when mobile client unloaded from the memory.
                //if (getActivity() != null && mRemoteControlData.isFinishOnDisconnectEnabled()) {
                //    // NOTE: It's not a good idea to remember connection state (mConnected) at this point.
                //    Utils.moveAppToForeground(getActivity());
                //    MessageHelpers.showLongMessage(getActivity(), getActivity().getString(R.string.device_connected, command.getDeviceName()));
                //}
                //if (mRemoteControlData.isConnectMessagesEnabled()) {
                //    MessageHelpers.showLongMessage(getActivity(), getActivity().getString(R.string.device_connected, command.getDeviceName()));
                //}
                registerVolumeObserver();
                mRemoteControlData.setConnectedBefore(owner, true);
                break;
            case Command.TYPE_DISCONNECTED:
                // NOTE: there are possible false calls when mobile client unloaded from the memory.
                if (getContext() != null && mRemoteControlData.isFinishOnDisconnectEnabled()) {
                    // NOTE: It's not a good idea to remember connection state (mConnected) at this point.
                    MessageHelpers.showLongMessage(getContext(), getContext().getString(R.string.device_disconnected, command.getDeviceName()));
                    Utils.properlyFinishTheApp(getContext());
                }
                //if (mRemoteControlData.isConnectMessagesEnabled()) {
                //    MessageHelpers.showLongMessage(getContext(), getContext().getString(R.string.device_disconnected, command.getDeviceName()));
                //}
                unregisterVolumeObserver();
                mRemoteControlData.setConnectedBefore(owner, false);
                break;
            case Command.TYPE_IDLE:
                // Already connected
                if (isConnectedBefore()) {
                    registerVolumeObserver();
                }
                break;
            case Command.TYPE_DPAD:
                int key = KeyEvent.KEYCODE_UNKNOWN;
                boolean isLongAction = false;
                switch (command.getKey()) {
                    case Command.KEY_UP:
                        key = KeyEvent.KEYCODE_DPAD_UP;
                        break;
                    case Command.KEY_DOWN:
                        key = KeyEvent.KEYCODE_DPAD_DOWN;
                        break;
                    case Command.KEY_LEFT:
                        key = KeyEvent.KEYCODE_DPAD_LEFT;
                        isLongAction = true; // enable fast seeking
                        break;
                    case Command.KEY_RIGHT:
                        key = KeyEvent.KEYCODE_DPAD_RIGHT;
                        isLongAction = true; // enable fast seeking
                        break;
                    case Command.KEY_ENTER:
                        key = KeyEvent.KEYCODE_DPAD_CENTER;
                        break;
                    case Command.KEY_BACK:
                        key = KeyEvent.KEYCODE_BACK;
                        break;
                }
                if (key != KeyEvent.KEYCODE_UNKNOWN) {
                    RxHelper.disposeActions(mActionDown, mActionUp);

                    final int resultKey = key;

                    if (isLongAction) {
                        mActionDown = RxHelper.runAsync(() -> {
                            if (MelloProfiles.isCurrent(owner) && owner == mListeningOwner)
                                Utils.sendKey(new KeyEvent(KeyEvent.ACTION_DOWN, resultKey));
                        });
                        mActionUp = RxHelper.runAsync(() -> {
                            if (MelloProfiles.isCurrent(owner) && owner == mListeningOwner)
                                Utils.sendKey(new KeyEvent(KeyEvent.ACTION_UP, resultKey));
                        }, 500);
                    } else {
                        mActionDown = RxHelper.runAsync(() -> {
                            if (MelloProfiles.isCurrent(owner) && owner == mListeningOwner) Utils.sendKey(resultKey);
                        });
                    }
                }
                break;
            case Command.TYPE_VOICE:
                if (command.isVoiceStarted()) {
                    getSearchPresenter().startVoice();
                } else {
                    getSearchPresenter().forceFinish();
                }
                break;
        }
    }

    private void openNewVideo(Video newVideo) {
        if (newVideo == null || !newVideo.isCurrentProfile() || newVideo.profileSession() != mListeningOwner) return;
        if (Video.equals(getVideo(), newVideo) && getViewManager().isPlayerInForeground() && getPlayer() != null) { // same video already playing
            if (mNewVideoPositionMs > 0) {
                getPlayer().setPositionMs(mNewVideoPositionMs);
                mNewVideoPositionMs = 0;
            }
            postStartPlaying(getVideo(), getPlayer().isPlaying() ? RemoteControlService.STATE_PLAYING : RemoteControlService.STATE_PAUSED);
        } else if (newVideo != null) {
            newVideo.isRemote = true;
            getPlaybackPresenter().openVideo(newVideo);
        }
    }

    private void movePlayerToForeground() {
        getViewManager().movePlayerToForeground();
        // Device wake fix when player isn't started yet or been closed
        if (getPlayer() == null || !Utils.checkActivity(getActivity())) {
            //new Handler(Looper.myLooper()).postDelayed(() -> getViewManager().movePlayerToForeground(), 5_000);
            Object owner = mListeningOwner;
            Utils.postDelayed(() -> {
                if (MelloProfiles.isCurrent(owner) && owner == mListeningOwner) getViewManager().movePlayerToForeground();
            }, 5_000);
        }
    }

    private void registerVolumeObserver() {
        if (mVolumeObserver != null) {
            return;
        }

        Object owner = mListeningOwner;
        mVolumeObserver = new ContentObserver(Utils.sHandler) {
            @Override
            public void onChange(boolean selfChange) {
                if (owner != mListeningOwner || !MelloProfiles.isCurrent(owner)) return;
                if (System.currentTimeMillis() - mVolumeSelfChangeMs > 1_000) {
                    postVolumeChange(Utils.getVolume(getContext(), getPlayer()));
                }
            }
        };
        Utils.registerAudioObserver(getContext(), mVolumeObserver);

        postVolumeChange(Utils.getVolume(getContext(), getPlayer()));
    }

    private void unregisterVolumeObserver() {
        if (mVolumeObserver != null) {
            Utils.unregisterAudioObserver(getContext(), mVolumeObserver);
            mVolumeObserver = null;
        }
    }

    private boolean isConnectedBefore() {
        return mConnected || mRemoteControlData.isConnectedBefore();
    }

    private boolean isRemoteDisabled() {
        return !MelloProfiles.isCurrent(mListeningOwner) || !mRemoteControlData.isRemoteListeningEnabled() || !isConnectedBefore() || isEmbedPlayer();
    }
}
