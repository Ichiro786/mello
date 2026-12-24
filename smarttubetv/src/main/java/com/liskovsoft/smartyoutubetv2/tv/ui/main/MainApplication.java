package com.liskovsoft.smartyoutubetv2.tv.ui.main;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Build.VERSION;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.multidex.MultiDexApplication;
import androidx.work.Configuration;

import app.tubio.expressive.ExpressiveBranding;
import com.liskovsoft.smartyoutubetv2.tv.BuildConfig;

import com.convx.music.TubioMusicRuntime;
import com.convx.music.playback.PlaybackSnapshotOwner;
import com.liskovsoft.youtubeapi.service.internal.MelloProfiles;
import com.convx.music.ui.tv.TubioBridge;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.BrowseSection;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.BrowsePresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.PlaybackPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.views.AddDeviceView;
import com.liskovsoft.smartyoutubetv2.common.app.views.AppDialogView;
import com.liskovsoft.smartyoutubetv2.common.app.views.BrowseView;
import com.liskovsoft.smartyoutubetv2.common.app.views.ProfilePickerView;
import com.liskovsoft.smartyoutubetv2.tv.ui.profiles.ProfilePickerActivity;
import com.liskovsoft.smartyoutubetv2.common.app.views.ChannelUploadsView;
import com.liskovsoft.smartyoutubetv2.common.app.views.ChannelView;
import com.liskovsoft.smartyoutubetv2.common.app.views.PlaybackView;
import com.liskovsoft.smartyoutubetv2.common.app.views.SearchView;
import com.liskovsoft.smartyoutubetv2.common.app.views.SignInView;
import com.liskovsoft.smartyoutubetv2.common.app.views.SplashView;
import com.liskovsoft.smartyoutubetv2.common.app.views.ViewManager;
import com.liskovsoft.smartyoutubetv2.common.app.views.WebBrowserView;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.ExoMediaSourceFactory;
import com.liskovsoft.smartyoutubetv2.common.prefs.NetworkData;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;
import com.liskovsoft.smartyoutubetv2.common.utils.TubioMusicLauncher;
import com.liskovsoft.smartyoutubetv2.tv.ui.adddevice.AddDeviceActivity;
import com.liskovsoft.smartyoutubetv2.tv.ui.browse.BrowseActivity;
import com.liskovsoft.smartyoutubetv2.tv.ui.channel.ChannelActivity;
import com.liskovsoft.smartyoutubetv2.tv.ui.channeluploads.ChannelUploadsActivity;
import com.liskovsoft.smartyoutubetv2.tv.ui.dialogs.AppDialogActivity;
import com.liskovsoft.smartyoutubetv2.tv.ui.dialogs.AppDialogActivityOpaque;
import com.liskovsoft.smartyoutubetv2.tv.ui.playback.PlaybackActivity;
import com.liskovsoft.smartyoutubetv2.tv.ui.search.tags.SearchTagsActivity;
import com.liskovsoft.smartyoutubetv2.tv.ui.signin.SignInActivity;
import com.liskovsoft.smartyoutubetv2.tv.ui.webbrowser.WebBrowserActivity;
import com.liskovsoft.smartyoutubetv2.tv.ui.widgets.glass.ConvxMotion;

import org.conscrypt.Conscrypt;

import java.lang.Thread.UncaughtExceptionHandler;
import java.security.Provider;
import java.security.Security;

public class MainApplication extends MultiDexApplication implements Configuration.Provider, PlaybackSnapshotOwner.Source { // fix: Didn't find class "com.google.firebase.provider.FirebaseInitProvider"
    static {
        // fix YouTube bandwidth throttling (best - false)???
        // false is better for streams (less buffering)
        System.setProperty("http.keepAlive", "false");
        // fix ipv6 infinite video buffering???
        // Better to remove this fix at all. Users complain about infinite loading.
        //System.setProperty("java.net.preferIPv6Addresses", "true");
        // Another IPv6 fix (no effect)
        // https://stackoverflow.com/questions/1920623/sometimes-httpurlconnection-getinputstream-executes-too-slowly
        //System.setProperty("java.net.preferIPv4Stack" , "true");
    }

    @Override
    public void onCreate() {
        super.onCreate();

        // ByeByeDPI fix
        // https://android-review.googlesource.com/c/platform/external/conscrypt/+/89408/
        // NOTE: Android 10+ (API 29+) uses system Conscrypt TLS; custom Security providers are unnecessary
        // NOTE: May cause 'Unexpected playback error null'
        //if (Build.VERSION.SDK_INT < 29 && Conscrypt.isAvailable()) {
        //    Security.insertProviderAt(Conscrypt.newProvider(), 1);
        //}

        // Important: Initialize the native Conscrypt provider BEFORE reading any configs/SharedPreferences.
        // Otherwise, early disk I/O shifts the ClassLoader on some Android TV devices, causing silent JNI linking errors.
        Provider conscryptProvider = null;
        try {
            conscryptProvider = Conscrypt.newProvider();
        } catch (Throwable e) {
            // UnsatisfiedLinkError
        }

        if (conscryptProvider != null && NetworkData.instance(this).isConscryptEnabled()) {
            try {
                Security.insertProviderAt(conscryptProvider, 1);
            } catch (Throwable e) {
                // UnsatisfiedLinkError
            }
        }

        ExpressiveBranding.markPreview(this, BuildConfig.EXPRESSIVE_TV);
        app.tubio.expressive.MelloDevice.install(this);
        setupGlobalExceptionHandler();
        setupMusicIntegration();
        setupViewManager();
        // A live stream with only a SABR URL is asked its head over it, before the player exists (e.g. a prefetch)
        ExoMediaSourceFactory.installSabrLiveHead();
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        TubioMusicRuntime.onTrimMemory(this, level);
    }

    // Music does not depend on the TV account module. No lease is captured at app startup.
    @Override public Object currentMusicLease() { return MelloProfiles.current(); }
    @Override public boolean isMusicLeaseCurrent(Object lease) { return MelloProfiles.isCurrent(lease); }
    @Override public String musicStorageNamespace(Object lease) { return MelloProfiles.storageNamespace(lease); }

    private void setupMusicIntegration() {
        TubioBridge.setEmbeddedCallbacks(new TubioBridge.EmbeddedCallbacks() {
            @Override
            public void openVideo(@NonNull Context context, @NonNull String videoId) {
                PlaybackPresenter.instance(context).openVideo(videoId);
            }

            @Override
            public void pauseVideo(@NonNull Context context) {
                PlaybackView playbackView = PlaybackPresenter.instance(context).getView();
                if (playbackView != null && playbackView.isPlaying()) {
                    playbackView.setPlayWhenReady(false);
                }
            }

            @Override
            public int[] paletteColors(@NonNull Context context) {
                return resolveMusicPalette(context);
            }

            @Override
            public void linkPhone(@NonNull Context context) {
                com.liskovsoft.smartyoutubetv2.common.app.presenters.settings.RemoteControlSettingsPresenter.instance(context)
                        .linkWithCode(com.liskovsoft.smartyoutubetv2.common.utils.CastSource.MUSIC);
            }

            @Override
            public boolean hideLogo(@NonNull Context context) {
                return com.liskovsoft.smartyoutubetv2.common.prefs.MainUIData.instance(context)
                        .isUiTweakEnabled(com.liskovsoft.smartyoutubetv2.common.prefs.MainUIData.UI_TWEAK_HIDE_LOGO);
            }
        });

        MelloMusicAccounts.install(this);

        TubioMusicLauncher.setBridge(new TubioMusicLauncher.Bridge() {
            @Override
            public boolean openMusic(@NonNull Context context, String videoId, String playlistId) {
                PlaybackView playbackView = PlaybackPresenter.instance(context).getView();
                if (playbackView != null && playbackView.isPlaying()) {
                    playbackView.setPlayWhenReady(false);
                }

                Intent intent = new Intent(context, com.convx.music.ui.tubio.TubioMusicActivity.class);
                intent.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                if (!(context instanceof Activity)) {
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                }
                intent.putExtra(TubioBridge.EXTRA_FROM_TUBIO, true);
                intent.putExtra(TubioBridge.EXTRA_TUBIO_PACKAGE, getPackageName());
                if (videoId != null && !videoId.trim().isEmpty()) {
                    intent.putExtra(TubioBridge.EXTRA_VIDEO_ID, videoId.trim());
                }
                if (playlistId != null && !playlistId.trim().isEmpty()) {
                    intent.putExtra(TubioBridge.EXTRA_PLAYLIST_ID, playlistId.trim());
                }
                context.startActivity(intent);
                if (context instanceof Activity) {
                    ConvxMotion.applyPageEnterTransition((Activity) context);
                }
                return true;
            }

            @Override
            public void pauseMusic(@NonNull Context context) {
                TubioMusicRuntime.pausePlayback();
            }

            @Override
            public boolean isMusicActive(@NonNull Context context) {
                if (com.convx.music.ui.tubio.TubioMusicActivity.getVisible()) {
                    return true;
                }
                // Music playing in the background and no video on screen: a phone cast is meant for music
                PlaybackView playbackView = PlaybackPresenter.instance(context).getView();
                return TubioMusicRuntime.isPlaying() && (playbackView == null || !playbackView.isPlaying());
            }

            @Override
            public void musicCommand(int command, long argument) {
                TubioMusicRuntime.remoteCommand(command, argument);
            }

            @Override
            public void musicState(@NonNull TubioMusicLauncher.StateCallback callback) {
                TubioMusicRuntime.remoteState((videoId, positionMs, durationMs, playing) -> {
                    callback.onState(videoId, positionMs, durationMs, playing);
                    return kotlin.Unit.INSTANCE;
                });
            }
        });

        TubioMusicRuntime.init(this);
    }

    /**
     * Resolves the user's Tubio colour scheme so Tubio Music matches the rest of the app.
     * Order matches TubioBridge.EmbeddedCallbacks.paletteColors.
     */
    private static int[] resolveMusicPalette(Context context) {
        try {
            int themeResId = com.liskovsoft.smartyoutubetv2.common.prefs.MainUIData.instance(context)
                    .getColorScheme().paletteThemeResId;
            android.view.ContextThemeWrapper themed = new android.view.ContextThemeWrapper(context, com.liskovsoft.smartyoutubetv2.tv.R.style.Tubio_Palette);
            if (themeResId != 0) {
                themed.getTheme().applyStyle(themeResId, true);
            }
            int[] attrs = {
                    com.liskovsoft.smartyoutubetv2.tv.R.attr.tubioBackground, com.liskovsoft.smartyoutubetv2.tv.R.attr.tubioGlassFill, com.liskovsoft.smartyoutubetv2.tv.R.attr.tubioGlassFillLight,
                    com.liskovsoft.smartyoutubetv2.tv.R.attr.tubioPanelFill, com.liskovsoft.smartyoutubetv2.tv.R.attr.tubioCapsuleFill, com.liskovsoft.smartyoutubetv2.tv.R.attr.tubioAccent
            };
            int[] result = new int[attrs.length];
            for (int i = 0; i < attrs.length; i++) {
                android.content.res.TypedArray a = themed.obtainStyledAttributes(new int[] {attrs[i]});
                result[i] = a.getColor(0, 0);
                a.recycle();
            }
            return result;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Lazy WorkManager init (auto-init is removed in the manifest).<br/>
     * Fix: 'IllegalStateException: Cannot initialize WorkManager in direct boot mode' thrown at process start on some Android 9 devices.
     * With the lazy init the exception is thrown from WorkManager.getInstance() where it's caught by SafeWorkManager.
     */
    @NonNull
    @Override
    public Configuration getWorkManagerConfiguration() {
        return new Configuration.Builder().build();
    }

    private void setupViewManager() {
        ViewManager viewManager = ViewManager.instance(this);

        Class<? extends AppDialogActivity> dialogClass = getDialogClass();

        viewManager.setRoot(BrowseActivity.class);
        viewManager.register(SplashView.class, SplashActivity.class); // no parent, because it's root activity
        viewManager.register(BrowseView.class, BrowseActivity.class); // no parent, because it's root activity
        viewManager.register(PlaybackView.class, PlaybackActivity.class, BrowseActivity.class);
        viewManager.register(AppDialogView.class, dialogClass, BrowseActivity.class);
        viewManager.register(SearchView.class, SearchTagsActivity.class, BrowseActivity.class);
        viewManager.register(SignInView.class, SignInActivity.class, BrowseActivity.class);
        viewManager.register(AddDeviceView.class, AddDeviceActivity.class, BrowseActivity.class);
        viewManager.register(ProfilePickerView.class, ProfilePickerActivity.class, BrowseActivity.class);
        viewManager.register(ChannelView.class, ChannelActivity.class, BrowseActivity.class);
        viewManager.register(ChannelUploadsView.class, ChannelUploadsActivity.class, BrowseActivity.class);
        viewManager.register(WebBrowserView.class, WebBrowserActivity.class, BrowseActivity.class);
    }

    /**
     * Fix for the 'IllegalStateException: Only fullscreen opaque activities can request orientation'
     */
    private static Class<? extends AppDialogActivity> getDialogClass() {
        Class<? extends AppDialogActivity> dialogClass;

        if (VERSION.SDK_INT == 26
                && Helpers.equalsAny(Helpers.getCrashlyticsDeviceName(),
                "4S806_Z51S1 (Panasonic)",
                "5S72Z_G20S (Panasonic)",
                "9S60Z_ZQ21S (Panasonic)",
                "Android Smart TV (MStar)",
                "Xgimi TV (Xgimi Technology Co.,Ltd)",
                "XGIMI TV (Xgimi Technology Co.,Ltd)"
        )) {
            // The fix: Only fullscreen opaque activities can request orientation
            dialogClass = AppDialogActivityOpaque.class;
        } else {
            dialogClass = AppDialogActivity.class;
        }
        return dialogClass;
    }

    private void setupGlobalExceptionHandler() {
        UncaughtExceptionHandler defaultHandler = Thread.getDefaultUncaughtExceptionHandler();

        if (defaultHandler == null) {
            return;
        }

        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            // Returning from this handler kills only the throwing thread. On the main thread that
            // leaves a dead Looper and a frozen app (then an ANR), so only background threads may
            // be ignored; the main thread always reaches the platform handler and restarts cleanly.
            if (t != Looper.getMainLooper().getThread() && shouldIgnore(e)) {
                android.util.Log.w("MainApplication", "Ignored background exception: " + e.getClass().getName());
                return;
            }

            applyCrashFixes(e);
            //e = wrapWithAdditionalInfo(e);

            defaultHandler.uncaughtException(t, e);
        });
    }

    private boolean shouldIgnore(Throwable e) {
        // IllegalStateException: Not allowed to start service Intent { act=android.service.voice.VoiceInteractionService
        // cmp=com.google.android.katniss/.search.serviceapi.KatnissVoiceInteractionService (has extras) }:
        // app is in background uid UidRecord{40e7240 u0a19 CEM idle change:cached procs:1 seq(0,0,0)}

        // java.lang.NoSuchMethodError: No interface method addListener(Ljava/lang/Runnable;Ljava/util/concurrent/Executor;)V
        // in class Lcom/google/common/util/concurrent/ListenableFuture; or its super classes
        // (declaration of 'com.google.common.util.concurrent.ListenableFuture' appears in /system/framework/libsetting.jar)

        // org.chromium.base.JniAndroid$UncaughtExceptionException
        // 1) Caused by java.lang.InterruptedException
        // 2) Caused by java.lang.SecurityException: The calling process has already registered an InputDevicesChangedListener.

        // IllegalArgumentException: Missing android.support.FILE_PROVIDER_PATHS meta-data (Shield Android TV 95%, MiTV-AFKR0 5%)

        // RuntimeException: Error receiving broadcast Intent { act=android.hardware.usb.action.USB_DEVICE_ATTACHED flg=0x10 }
        // Caused by NullPointerException: Attempt to invoke virtual method 'int android.hardware.usb.UsbDevice.getInterfaceCount()' on a null object reference

        return Helpers.containsAny(e.getMessage(),
                "KatnissVoiceInteractionService", "ListenableFuture", "Missing android.support.FILE_PROVIDER_PATHS meta-data",
                "Error receiving broadcast Intent { act=android.hardware.usb.action.USB_DEVICE_ATTACHED flg=0x10 }")
                || e.getClass().getName().startsWith("org.chromium");
    }

    private Throwable wrapWithAdditionalInfo(Throwable e) {
        if (Helpers.equalsAny(e.getMessage(),
                "parameter must be a descendant of this view",
                "Attempt to invoke virtual method 'android.view.ViewGroup$LayoutParams android.view.View.getLayoutParams()' on a null object reference")) {
            Class<?> view = ViewManager.instance(getApplicationContext()).getTopView();
            BrowseSection section = null;

            if (view == BrowseView.class) {
                section = BrowsePresenter.instance(getApplicationContext()).getCurrentSection();
            }

            e = new RuntimeException("A crash in the view " + view.getSimpleName() + ", section id " + (section != null ? section.getId() : "-1"), e);
        }
        return e;
    }

    private void applyCrashFixes(Throwable e) {
        if (e instanceof OutOfMemoryError || e.getCause() instanceof OutOfMemoryError) {
            Class<?> view = ViewManager.instance(getApplicationContext()).getTopView();
            if (view == PlaybackView.class) {
                PlayerTweaksData tweaksData = PlayerTweaksData.instance(getApplicationContext());
                PlayerData playerData = PlayerData.instance(getApplicationContext());
                int playerDataSource = tweaksData.getPlayerDataSource();
                int videoBufferType = playerData.getVideoBufferType();
                if (playerDataSource == PlayerTweaksData.PLAYER_DATA_SOURCE_OKHTTP) {
                    tweaksData.setPlayerDataSource(PlayerTweaksData.PLAYER_DATA_SOURCE_DEFAULT);
                    tweaksData.persistNow();
                } else if (videoBufferType == PlayerData.BUFFER_HIGH || videoBufferType == PlayerData.BUFFER_HIGHEST) {
                    playerData.setVideoBufferType(PlayerData.BUFFER_MEDIUM);
                    playerData.persistNow();
                }
            }
        }
    }
}
