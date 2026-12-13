package app.tubio.expressive;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import java.lang.reflect.Field;
import java.util.concurrent.atomic.AtomicReference;

/** Disposable, non-minified guest test only. Verify the real host; do not simulate media. */
final class TvWatchAttachment {
    private static final String TV = "com.liskovsoft.smartyoutubetv2.tv.";
    private static final String PLAYER = TV + "ui.playback.PlaybackActivity";
    private static final String COMPOSE = "androidx.compose.ui.platform.ComposeView";
    private final Instrumentation inst;

    TvWatchAttachment(Instrumentation inst) { this.inst = inst; }

    // Deliberately bind to the actual bridge layer rather than any ComposeView on screen.
    // If these fixture-only selectors drift, fail closed. No product test hooks.
    private static Object field(Object owner, String name) throws ReflectiveOperationException {
        Field f = owner.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(owner);
    }

    private static final class Host {
        final Activity activity;
        final View root;
        final View layer;
        Host(Activity activity, View root, View layer) {
            this.activity = activity;
            this.root = root;
            this.layer = layer;
        }
    }

    private static Host inspect(Activity activity, Host prior) throws ReflectiveOperationException {
        if (activity == null || activity.isFinishing() || activity.isDestroyed() ||
                !activity.hasWindowFocus() || !PLAYER.equals(activity.getClass().getName())) return null;
        if (prior != null && (prior.activity == activity || !prior.activity.isDestroyed() ||
                prior.layer.getParent() != null || prior.layer.isAttachedToWindow())) return null;
        Object bridge = field(activity, "expressiveWatch");
        Object fragment = field(activity, "mPlaybackFragment");
        if (bridge == null || fragment == null || field(bridge, "player") != fragment) return null;
        if (!Boolean.TRUE.equals(fragment.getClass().getMethod("isResumed").invoke(fragment))) return null;
        Object parent = fragment.getClass().getMethod("getView").invoke(fragment);
        if (!(parent instanceof ViewGroup)) return null;
        ViewGroup root = (ViewGroup) parent;
        View layer = (View) field(bridge, "layer");
        if (layer == null || !COMPOSE.equals(layer.getClass().getName()) ||
                layer.getParent() != root || !layer.isAttachedToWindow() || !layer.isShown() ||
                !layer.isLaidOut() || layer.getWidth() <= 0 || layer.getHeight() <= 0 ||
                !Boolean.TRUE.equals(layer.getClass().getMethod("getHasComposition").invoke(layer))) return null;
        if (prior != null && (layer == prior.layer || root == prior.root)) return null;
        return new Host(activity, root, layer);
    }

    private Host await(Instrumentation.ActivityMonitor monitor, Host prior) {
        long deadline = SystemClock.elapsedRealtime() + 12000;
        AtomicReference<Host> host = new AtomicReference<>();
        AtomicReference<ReflectiveOperationException> failure = new AtomicReference<>();
        do {
            inst.runOnMainSync(() -> {
                try { host.set(inspect(monitor.getLastActivity(), prior)); }
                catch (ReflectiveOperationException e) { failure.set(e); }
            });
            if (failure.get() != null) throw new AssertionError("Watch selectors changed", failure.get());
            if (host.get() != null) return host.get();
            SystemClock.sleep(100);
        } while (SystemClock.elapsedRealtime() < deadline);
        throw new AssertionError(prior == null ? "No attached Watch composition" :
                "Watch layer not replaced cleanly after Activity recreation");
    }

    void run() {
        try {
            Class<?> flags = inst.getTargetContext().getClassLoader().loadClass(TV + "BuildConfig");
            if (!flags.getField("EXPRESSIVE_TV").getBoolean(null) ||
                    !flags.getField("EXPRESSIVE_WATCH").getBoolean(null))
                throw new AssertionError("Expected Watch-on target APK");
        } catch (ReflectiveOperationException e) { throw new AssertionError("Check target flags", e); }
        Instrumentation.ActivityMonitor monitor = inst.addMonitor(PLAYER, null, false);
        try {
            inst.getTargetContext().startActivity(new Intent().setClassName(inst.getTargetContext(), PLAYER)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            Host initial = await(monitor, null);
            Log.i("SelkaSmoke", "PASS Watch layer attached to PlaybackFragment");
            inst.runOnMainSync(initial.activity::recreate);
            await(monitor, initial);
            Log.i("SelkaSmoke", "PASS Watch layer replaced after Activity recreation");
        } finally {
            inst.removeMonitor(monitor);
        }
    }
}
