package com.liskovsoft.smartyoutubetv2.common.utils;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * In-app bridge between Tubio Video UI and the integrated Convx / Tubio Music experience.
 */
public final class TubioMusicLauncher {
    public interface Bridge {
        boolean openMusic(@NonNull Context context, @Nullable String videoId, @Nullable String playlistId);

        void pauseMusic(@NonNull Context context);

        /** True while Tubio Music is on screen, or is playing with no video player open: casts then go to music. */
        boolean isMusicActive(@NonNull Context context);

        /** Remote (phone cast) transport control. Any thread. */
        void musicCommand(int command, long argument);

        /** Reads the music player's state on the main thread. */
        void musicState(@NonNull StateCallback callback);
    }

    public interface StateCallback {
        void onState(@Nullable String videoId, long positionMs, long durationMs, boolean playing);
    }

    public static final int CMD_PLAY = 1;
    public static final int CMD_PAUSE = 2;
    public static final int CMD_NEXT = 3;
    public static final int CMD_PREVIOUS = 4;
    public static final int CMD_SEEK = 5;
    public static final int CMD_STOP = 6;

    public static final String EXTRA_FROM_TUBIO = "app.tubio.extra.FROM_TUBIO";
    public static final String EXTRA_TUBIO_PACKAGE = "app.tubio.extra.TUBIO_PACKAGE";
    public static final String EXTRA_VIDEO_ID = "app.tubio.extra.VIDEO_ID";
    public static final String EXTRA_PLAYLIST_ID = "app.tubio.extra.PLAYLIST_ID";

    private static volatile Bridge sBridge;

    private TubioMusicLauncher() {
    }

    public static void setBridge(@Nullable Bridge bridge) {
        sBridge = bridge;
    }

    public static boolean isInstalled(@NonNull Context context) {
        return sBridge != null;
    }

    public static boolean launch(@NonNull Context context) {
        return launch(context, null, null);
    }

    public static boolean launch(
            @NonNull Context context,
            @Nullable String videoId,
            @Nullable String playlistId
    ) {
        Bridge bridge = sBridge;
        if (bridge == null) {
            return false;
        }
        return bridge.openMusic(context, videoId, playlistId);
    }

    public static void pauseMusic(@NonNull Context context) {
        Bridge bridge = sBridge;
        if (bridge != null) {
            bridge.pauseMusic(context);
        }
    }

    public static void openMusicOrPrompt(
            @NonNull Context context,
            @Nullable Runnable fallbackToBuiltInMusic
    ) {
        if (!launch(context) && fallbackToBuiltInMusic != null) {
            fallbackToBuiltInMusic.run();
        }
    }

    public static boolean isMusicActive(@NonNull Context context) {
        Bridge bridge = sBridge;
        return bridge != null && bridge.isMusicActive(context);
    }

    public static void musicCommand(int command, long argument) {
        Bridge bridge = sBridge;
        if (bridge != null) {
            bridge.musicCommand(command, argument);
        }
    }

    public static void musicState(@NonNull StateCallback callback) {
        Bridge bridge = sBridge;
        if (bridge != null) {
            bridge.musicState(callback);
        }
    }
}
