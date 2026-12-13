package app.tubio.expressive;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.security.MessageDigest;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;

import static android.view.KeyEvent.*;

/** Guest androidTest only. Observes the existing player; does not replace renderers or listeners. */
final class TvWatchClip {
    private static final String ASSET = "selka-offline.mp4";
    private static final String SHA = "501ca507ec42bf73465ef236528a9d622c791d441dfd0877684535b74ca06ca9";
    private static final String VIDEO = "com.liskovsoft.smartyoutubetv2.common.app.models.data.Video";
    private static final String ID = "selka-local-fixture", TITLE = "Selka Offline Fixture";
    private final Instrumentation inst;
    private final Activity host;
    private final Predicate<String> visible;
    // The legacy controller stores only a WeakReference to Video. Keep this one alive.
    private Object fragment, engine, video, bridge;
    private long deadline;

    TvWatchClip(Instrumentation inst, Activity host, Predicate<String> visible) {
        this.inst = inst;
        this.host = host;
        this.visible = visible;
    }

    private static void require(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static Object field(Object owner, String name) throws ReflectiveOperationException {
        Field f = owner.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(owner);
    }

    private static Object call(Object owner, String method) throws ReflectiveOperationException {
        return owner.getClass().getMethod(method).invoke(owner);
    }

    private interface Query<T> { T read() throws ReflectiveOperationException; }

    private <T> T main(Query<T> query) {
        AtomicReference<T> result = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        inst.runOnMainSync(() -> {
            try { result.set(query.read()); }
            catch (ReflectiveOperationException | RuntimeException | AssertionError e) { failure.set(e); }
        });
        if (failure.get() != null) throw new AssertionError("Watch clip inspection failed", failure.get());
        return result.get();
    }

    private void load(File local) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream in = inst.getContext().getAssets().open(ASSET);
             FileOutputStream out = new FileOutputStream(local)) {
            byte[] bytes = new byte[8192];
            int n;
            while ((n = in.read(bytes)) != -1) {
                digest.update(bytes, 0, n);
                out.write(bytes, 0, n);
            }
        }
        StringBuilder sum = new StringBuilder();
        for (byte b : digest.digest()) sum.append(Integer.toHexString((b & 255) + 256).substring(1));
        require(SHA.contentEquals(sum), "Unexpected test media bytes");
        main(() -> {
            fragment = field(host, "mPlaybackFragment");
            bridge = field(host, "expressiveWatch");
            engine = field(fragment, "mPlayer");
            require(bridge != null && field(bridge, "player") == fragment && engine != null &&
                    (boolean) call(fragment, "isResumed") && !(boolean) call(fragment, "isEngineBlocked") &&
                    !(boolean) call(fragment, "containsMedia") && call(fragment, "getVideo") == null,
                    "Expected a fresh, idle Watch-on player");
            Class<?> type = host.getClassLoader().loadClass(VIDEO);
            video = type.getMethod("from", String.class).invoke(null, ID);
            type.getField("title").set(video, TITLE);
            Class<?> f = fragment.getClass();
            f.getMethod("setVideo", type).invoke(fragment, video);
            f.getMethod("openUrlList", List.class).invoke(fragment,
                    Collections.singletonList(Uri.fromFile(local).toString()));
            f.getMethod("setPlayWhenReady", boolean.class).invoke(fragment, true);
            f.getMethod("showControls", boolean.class).invoke(fragment, false);
            return null;
        });
    }

    private static final class Sample {
        long ms, duration;
        boolean playing, watch;
        int rendered, state, index;
        String region;
        public String toString() {
            return "state=" + state + " ms=" + ms + "/" + duration + " playWhenReady=" + playing +
                    " rendered=" + rendered + " watch=" + watch + " cursor=" + region + ":" + index;
        }
    }

    private Sample sample() {
        return main(() -> {
            require(host.hasWindowFocus() && field(host, "expressiveWatch") == bridge &&
                    field(fragment, "mPlayer") == engine && call(fragment, "getVideo") == video,
                    "Watch lost focus or player/media changed");
            require(call(engine, "getPlaybackError") == null, "Exo playback error");
            Sample s = new Sample();
            s.state = (int) call(engine, "getPlaybackState");
            s.playing = (boolean) call(fragment, "getPlayWhenReady");
            s.ms = (long) call(fragment, "getPositionMs");
            s.duration = (long) call(fragment, "getDurationMs");
            Object counters = call(engine, "getVideoDecoderCounters");
            if (counters != null) {
                call(counters, "ensureUpdated");
                s.rendered = (int) field(counters, "renderedOutputBufferCount");
            }
            Object cursor = field(bridge, "cursor");
            s.region = String.valueOf(field(cursor, "region"));
            s.index = (int) field(cursor, "index");
            s.watch = ID.equals(field(bridge, "videoId")) && !(boolean) call(fragment, "isOverlayShown");
            return s;
        });
    }

    private Sample await(String phase, Predicate<Sample> ok) {
        long end = Math.min(deadline, SystemClock.elapsedRealtime() + 12000);
        Sample s;
        do {
            s = sample();
            // Bundled ExoPlayer STATE_READY == 3. Neither READY nor position by itself proves decode.
            if (s.state == 3 && Math.abs(s.duration - 90000) <= 150 && s.watch && ok.test(s)) {
                Log.i("SelkaSmoke", "Clip " + phase + ": " + s);
                return s;
            }
            SystemClock.sleep(100);
        } while (SystemClock.elapsedRealtime() < end);
        throw new AssertionError("Clip timeout " + phase + ": " + s);
    }

    private void press(int key) {
        require(SystemClock.elapsedRealtime() < deadline, "Clip budget exceeded");
        inst.sendKeyDownUpSync(key);
    }

    void run() {
        Context target = inst.getTargetContext(), test = inst.getContext();
        require("app.tubio.debug".equals(target.getPackageName()) &&
                "app.tubio.debug.test".equals(test.getPackageName()) &&
                ("ranchu".equals(Build.HARDWARE) || "goldfish".equals(Build.HARDWARE)) &&
                Build.VERSION.SDK_INT == 28 &&
                target.checkSelfPermission("android.permission.INTERNET") == PackageManager.PERMISSION_DENIED &&
                test.getPackageManager().checkPermission("android.permission.INTERNET", test.getPackageName())
                        == PackageManager.PERMISSION_DENIED, "Not the disposable offline guest fixture");
        File local = null;
        deadline = SystemClock.elapsedRealtime() + 45000;
        try {
            local = File.createTempFile("selka-guest-", ".mp4", target.getCacheDir());
            load(local);
            Sample first = await("decoded", s -> s.playing && s.rendered >= 3 && s.ms > 0);
            await("advancing", s -> s.playing && s.rendered >= first.rendered + 3 && s.ms >= first.ms + 350);
            // Require visible Compose UI, not just a bridge reference or a native media key response.
            // The bridge automatically shows on first video; if expired, a single RIGHT wakes it.
            if (!visible.test("Forward 10 seconds")) press(KEYCODE_DPAD_RIGHT);
            Sample transport = await("transport", s -> s.playing && "TRANSPORT".equals(s.region)
                    && visible.test(TITLE) && visible.test("Pause") && visible.test("Forward 10 seconds"));
            if (transport.index == 1) press(KEYCODE_DPAD_LEFT);
            await("play focused", s -> s.index == 0 && "TRANSPORT".equals(s.region) && visible.test("Pause"));
            press(KEYCODE_DPAD_CENTER);
            Sample paused = await("paused", s -> !s.playing && visible.test("Play"));
            SystemClock.sleep(500);
            Sample hold = sample();
            require(!hold.playing && Math.abs(hold.ms - paused.ms) <= 100, "Media clock did not pause");
            press(KEYCODE_DPAD_UP);
            await("seek focus", s -> !s.playing && "SEEK".equals(s.region));
            press(KEYCODE_DPAD_RIGHT);
            Sample seek = await("seek +10s", s -> !s.playing && "SEEK".equals(s.region)
                    && Math.abs(s.ms - hold.ms - 10000) <= 750);
            press(KEYCODE_DPAD_DOWN);
            await("return to play", s -> s.index == 0 && !s.playing && "TRANSPORT".equals(s.region));
            press(KEYCODE_DPAD_CENTER);
            await("resumed", s -> s.playing && s.ms >= seek.ms + 350 && s.rendered >= seek.rendered + 3
                    && visible.test("Pause"));
            Log.i("SelkaSmoke", "PASS Watch local clip decoded, paused, sought and resumed");
        } catch (Exception e) {
            throw new AssertionError("Could not exercise offline clip", e);
        } finally {
            try {
                main(() -> call(host, "finishReally"));
            } finally {
                if (local != null) require(local.delete(), "Could not remove private clip");
            }
        }
    }
}
