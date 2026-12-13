package app.tubio.expressive;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

import static android.view.KeyEvent.*;

/** Disposable, offline CI fixture only. Uses device input, never invokes a UI callback directly. */
public final class TvGuestSmoke {
    private final Instrumentation inst;
    private final Context app;
    private final Intent tv;
    private final Instrumentation.ActivityMonitor monitor;
    private static final String PACKAGE = "app.tubio.debug";
    private static final String BROWSE = "com.liskovsoft.smartyoutubetv2.tv.ui.browse.BrowseActivity";

    public TvGuestSmoke(Instrumentation instrumentation) {
        inst = instrumentation;
        app = inst.getTargetContext();
        tv = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
                .setPackage(PACKAGE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        monitor = inst.addMonitor(BROWSE, null, false);
    }

    private boolean alias(String name) {
        List<ResolveInfo> list = app.getPackageManager().queryIntentActivities(tv, 0);
        return list.size() == 1
                && ("app.tubio.expressive." + name + "Launcher").equals(list.get(0).activityInfo.name)
                && "com.liskovsoft.smartyoutubetv2.tv.ui.main.SplashActivity"
                    .equals(list.get(0).activityInfo.targetActivity);
    }

    private void expect(String name, BooleanSupplier condition) {
        long deadline = SystemClock.elapsedRealtime() + 12000;
        do {
            if (condition.getAsBoolean()) {
                Log.i("SelkaSmoke", "PASS " + name);
                return;
            }
            SystemClock.sleep(180);
        } while (SystemClock.elapsedRealtime() < deadline);
        throw new AssertionError("Timed out: " + name);
    }

    // Compose often puts input focus on a parent and exposes the text on descendants.
    private static boolean contains(AccessibilityNodeInfo node, String label, boolean needFocus) {
        if (node == null) return false;
        // A focused AndroidComposeView is not evidence that its entire subtree has input focus.
        boolean below = needFocus && !(node.isFocused() && node.isClickable());
        if (!below && node.isVisibleToUser() && (label.equals(String.valueOf(node.getText()))
                || label.equals(String.valueOf(node.getContentDescription())))) return true;
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child == null) continue;
            try {
                if (contains(child, label, below)) return true;
            } finally { child.recycle(); }
        }
        return false;
    }

    private boolean sees(String label, boolean focused) {
        AccessibilityNodeInfo root = inst.getUiAutomation().getRootInActiveWindow();
        if (root == null) return false;
        try {
            return PACKAGE.contentEquals(String.valueOf(root.getPackageName()))
                    && contains(root, label, focused);
        } finally { root.recycle(); }
    }

    private void press(int key) { inst.sendKeyDownUpSync(key); }

    private void move(int key, String label) {
        press(key);
        expect(keyCodeToString(key) + " -> " + label, () -> sees(label, true));
    }

    private View view(Activity activity, String name) {
        return activity.findViewById(app.getResources().getIdentifier(name, "id", PACKAGE));
    }

    private boolean host(boolean compose, Activity previous) {
        AtomicBoolean ok = new AtomicBoolean();
        inst.runOnMainSync(() -> {
            Activity a = monitor.getLastActivity();
            if (a == null || a == previous || a.isDestroyed() || !a.hasWindowFocus()) return;
            View overlay = view(a, "expressive_browse_host");
            ViewGroup legacy = (ViewGroup) view(a, "main_frame");
            if (legacy == null) return;
            if (compose) {
                ok.set(overlay != null && overlay.isShown() && overlay.hasFocus() && !legacy.isShown()
                        && legacy.getDescendantFocusability() == ViewGroup.FOCUS_BLOCK_DESCENDANTS);
            } else {
                ok.set(overlay == null && legacy.isShown()
                        && legacy.getDescendantFocusability() != ViewGroup.FOCUS_BLOCK_DESCENDANTS
                        && legacy.getImportantForAccessibility() != View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            }
        });
        return ok.get();
    }

    public void run(String fixture, String lane) {
        if (!"tv-smoke".equals(lane) && !"tv-watch".equals(lane))
            throw new AssertionError("Invalid TV verification lane");
        if (!PACKAGE.equals(app.getPackageName()) || !"1".equals(fixture)
                || !("ranchu".equals(Build.HARDWARE) || "goldfish".equals(Build.HARDWARE))
                || app.checkSelfPermission("android.permission.INTERNET") != PackageManager.PERMISSION_DENIED)
            throw new AssertionError("Not the disposable offline TV fixture");
        try {
            expect("only Selka alias", () -> alias("Selka"));
            app.startActivity(tv);
            expect("Guest focused in first-run picker", () -> sees("Guest", true));
            press(KEYCODE_DPAD_CENTER);
            expect("guest Home", () -> host(true, null) && sees("Switch profile: Guest", false));
            if ("tv-watch".equals(lane)) {
                new TvWatchAttachment(inst).run();
                return;
            }
            move(KEYCODE_DPAD_LEFT, "Home");
            for (String label : new String[]{"Search", "Subscriptions", "Library", "Music", "More", "Settings"})
                move(KEYCODE_DPAD_DOWN, label);
            move(KEYCODE_DPAD_CENTER, "SponsorBlock");
            move(KEYCODE_DPAD_UP, "Appearance");
            move(KEYCODE_DPAD_RIGHT, "Branding");
            press(KEYCODE_DPAD_CENTER);
            expect("YouTube-style alias and label", () -> alias("YoutubeStyle") && sees("YouTube-style", true));
            press(KEYCODE_DPAD_CENTER);
            expect("Selka restored", () -> alias("Selka") && sees("Selka", true));
            move(KEYCODE_BACK, "Appearance");
            move(KEYCODE_DPAD_UP, "Playback");
            move(KEYCODE_DPAD_RIGHT, "Playback mode");
            move(KEYCODE_BACK, "Playback");
            move(KEYCODE_DPAD_LEFT, "Settings");
            move(KEYCODE_BACK, "Playback");
            move(KEYCODE_DPAD_LEFT, "Settings");
            Activity old = monitor.getLastActivity();
            inst.runOnMainSync(old::recreate);
            expect("recreated Settings, rail closed", () -> host(true, old)
                    && sees("Switch profile: Guest", false) && sees("Playback", true));
            press(KEYCODE_BACK);
            expect("Home after Back", () -> host(true, old) && sees("All", false)
                    && !sees("SponsorBlock", false));
            press(KEYCODE_BACK);
            expect("legacy visible and accessible", () -> host(false, old));
        } finally { inst.removeMonitor(monitor); }
    }
}
