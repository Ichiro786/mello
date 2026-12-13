package com.liskovsoft.smartyoutubetv2.tv.ui.widgets.glass;

import android.os.Build.VERSION;
import android.view.Window;
import android.view.WindowManager;

/**
 * TUBIO DESIGN SYSTEM: real blur-behind for dialog windows, only where it's cheap and supported
 * (API 31+ with cross-window blur enabled). Everywhere else it's a no-op and the dense glass fill carries the look.
 */
public final class GlassWindow {
    private GlassWindow() {
    }

    public static boolean isBlurSupported(Window window) {
        if (window == null || VERSION.SDK_INT < 31) {
            return false;
        }

        WindowManager wm = window.getWindowManager();
        return wm != null && wm.isCrossWindowBlurEnabled();
    }

    /**
     * Blur whatever is behind this window (e.g. the video under a settings panel).
     */
    public static void applyBlurBehind(Window window, int radiusPx) {
        if (!isBlurSupported(window)) {
            return;
        }

        window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
        WindowManager.LayoutParams lp = window.getAttributes();
        lp.setBlurBehindRadius(radiusPx);
        window.setAttributes(lp);
    }
}
