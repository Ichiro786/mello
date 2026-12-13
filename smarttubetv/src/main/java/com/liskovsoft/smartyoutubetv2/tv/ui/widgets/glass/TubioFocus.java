package com.liskovsoft.smartyoutubetv2.tv.ui.widgets.glass;

import android.view.View;

/**
 * TUBIO DESIGN SYSTEM: focus motion backed by Convx / Tubio Music [ConvxMotion].
 * Hardware-accelerated spring physics matching Music's selection springs, never duplicating curves.
 */
public final class TubioFocus {
    public static final float SCALE_CARD = 1.08f;
    public static final float SCALE_BUTTON = 1.12f;
    public static final float SCALE_PILL = 1.04f;

    private TubioFocus() {
    }

    /**
     * Animate a focus change. Call from OnFocusChangeListener.
     */
    public static void animate(View view, boolean focused, float scale) {
        ConvxMotion.animateFocus(view, focused, scale);
    }

    /**
     * Attach a scale-on-focus behaviour, preserving any existing listener passed in.
     */
    public static void attach(View view, float scale, View.OnFocusChangeListener chained) {
        if (view == null) {
            return;
        }

        view.setOnFocusChangeListener((v, hasFocus) -> {
            animate(v, hasFocus, scale);
            if (chained != null) {
                chained.onFocusChange(v, hasFocus);
            }
        });
    }

    public static void attach(View view, float scale) {
        attach(view, scale, null);
    }
}
