package com.liskovsoft.smartyoutubetv2.common.misc;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Mello Phase 0: how the legacy engine opened each video (SABR, DASH, HLS, URL list...). Counts per
 * source kind and live/VOD only: never a video ID, title or URL. Read by the diagnostics report.
 */
public final class MelloSourceMix {
    private static final Map<String, Integer> sCounts = new LinkedHashMap<>();
    private static volatile String sLastKind = "unknown";

    private MelloSourceMix() {
    }

    public static synchronized void record(String kind, boolean live) {
        sLastKind = kind;
        String key = kind + (live ? "|live" : "|vod");
        Integer count = sCounts.get(key);
        sCounts.put(key, count == null ? 1 : count + 1);
    }

    /** The kind of the latest open, for the playback session that follows it. */
    public static String lastKind() {
        return sLastKind;
    }

    public static synchronized Map<String, Integer> snapshot() {
        return new LinkedHashMap<>(sCounts);
    }

    public static synchronized void restore(Map<String, Integer> counts) {
        for (Map.Entry<String, Integer> e : counts.entrySet()) {
            Integer count = sCounts.get(e.getKey());
            sCounts.put(e.getKey(), (count == null ? 0 : count) + e.getValue());
        }
    }
}
