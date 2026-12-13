/*
 * Mello · Tubio/Convx Music integration, GPL-3.0.
 */
package com.convx.music.db;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;

/**
 * Room's generated @Transaction methods invoke resolveArtistId on the generated DAO instance,
 * not on the public MusicDatabase facade. The generated instance, not equality, a remote ID,
 * or the display name, selects its own bucket. No lookup/write can create a bucket.
 */
final class ArtistLookup {
    private static final ArrayList<Bucket> buckets = new ArrayList<>();

    private static final class Bucket {
        final WeakReference<Object> identity;
        final HashMap<String, String> artists = new HashMap<>();
        Bucket(Object dao) { identity = new WeakReference<>(dao); }
    }

    private static Bucket find(Object dao) {
        for (Iterator<Bucket> it = buckets.iterator(); it.hasNext();) {
            Bucket bucket = it.next();
            Object current = bucket.identity.get();
            if (current == null) it.remove();
            else if (current == dao) return bucket;
        }
        return null;
    }

    static synchronized void attach(Object dao) {
        if (dao == null || find(dao) != null) throw new IllegalStateException("Invalid Music DAO");
        buckets.add(new Bucket(dao));
    }

    static synchronized void detach(Object dao) {
        Bucket bucket = find(dao);
        if (bucket != null) {
            buckets.remove(bucket);
            bucket.artists.clear();
        }
    }

    static synchronized String resolve(Object dao, String name) {
        Bucket bucket = find(dao);
        return bucket == null ? null : bucket.artists.get(name);
    }

    static synchronized void remember(Object dao, String name, String id) {
        Bucket bucket = find(dao);
        if (bucket != null) bucket.artists.put(name, id);
    }

    /** Compatible with old invalidation sites. Removal is safe across buckets, copying is not. */
    static synchronized void invalidate(String name, String id) {
        for (Bucket bucket : buckets) {
            if (name != null) bucket.artists.remove(name);
            else if (id != null) bucket.artists.values().removeIf(id::equals);
            else bucket.artists.clear();
        }
    }
}
