package com.liskovsoft.smartyoutubetv2.common.utils;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * TUBIO: which phone app is casting to this TV. YouTube Music casts open Tubio Music, YouTube casts open the video player.
 * <p>
 * The cast protocol doesn't say who is sending, so the source is tagged where the phone connects:
 * a cast-button launch (DIAL) carries a theme ("m" = YouTube Music, "cl" = YouTube), and linking with a TV code
 * is tagged by the screen the code was opened from (Tubio or Tubio Music).
 */
public final class CastSource {
    public static final int UNKNOWN = 0;
    public static final int VIDEO = 1;
    public static final int MUSIC = 2;

    private static final String PREFS = "tubio_cast_source";
    private static final String KEY = "source";
    private static volatile int sCurrent = -1;

    private CastSource() {
    }

    /** The source of the most recent phone connection. */
    public static int current(Context context) {
        if (sCurrent < 0) {
            sCurrent = prefs(context).getInt(KEY, UNKNOWN);
        }
        return sCurrent;
    }

    public static void tag(Context context, int source) {
        sCurrent = source;
        prefs(context).edit().putInt(KEY, source).apply();
    }

    /** DIAL launch theme from the phone: "m" is YouTube Music, anything else is YouTube. */
    public static void tagFromDialTheme(Context context, String theme) {
        tag(context, "m".equals(theme) ? MUSIC : VIDEO);
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
