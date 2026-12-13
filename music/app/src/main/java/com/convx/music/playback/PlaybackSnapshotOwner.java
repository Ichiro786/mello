/*
 * Mello · derived from the Tubio/Convx playback integration, GPL-3.0.
 */
package com.convx.music.playback;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.regex.Pattern;

/**
 * Captured once when a MusicService is created. A service must never start saving its live
 * queue under a different profile. The namespace is only a disk partition, not authority.
 * The host owns lease revocation; a new service must capture a new lease after a switch.
 */
public final class PlaybackSnapshotOwner {
    public interface Source {
        Object currentMusicLease();
        boolean isMusicLeaseCurrent(Object lease);
        String musicStorageNamespace(Object lease);
    }

    @FunctionalInterface
    public interface Access<T> {
        T run(File target) throws IOException;
    }

    // Both local rows and the explicit Guest partition are minted by the host. No display
    // name, remote ID, external input, or nullable account fallback is a directory name.
    private static final Pattern PARTITION = Pattern.compile(
            "[pg]_[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}");
    private static final Object DISK = new Object();
    private static final PlaybackSnapshotOwner DENIED = new PlaybackSnapshotOwner(null, null, null);
    private static final PlaybackSnapshotOwner STANDALONE = new PlaybackSnapshotOwner(null, null, null);
    private final Source source;
    private final Object lease;
    private final String partition;

    private PlaybackSnapshotOwner(Source source, Object lease, String partition) {
        this.source = source;
        this.lease = lease;
        this.partition = partition;
    }

    /** A missing provider in the embedded app is never an instruction to use standalone data. */
    public static PlaybackSnapshotOwner bind(Source source, boolean embedded) {
        if (source == null) return embedded ? DENIED : STANDALONE;
        try {
            Object lease = source.currentMusicLease();
            if (lease == null || !source.isMusicLeaseCurrent(lease)) return DENIED;
            String partition = source.musicStorageNamespace(lease);
            if (partition == null || !PARTITION.matcher(partition).matches()) return DENIED;
            PlaybackSnapshotOwner result = new PlaybackSnapshotOwner(source, lease, partition);
            return result.isCurrent() ? result : DENIED;
        } catch (RuntimeException unavailable) {
            return DENIED;
        }
    }

    public boolean isStandalone() { return this == STANDALONE; }

    public boolean isCurrent() {
        if (source == null) return isStandalone();
        try {
            return source.currentMusicLease() == lease && source.isMusicLeaseCurrent(lease);
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    /** Storage binding API. A same-name profile or A→B→A never revives a prior capability. */
    public boolean sameAuthority(PlaybackSnapshotOwner other) {
        return source != null && other != null && other.source == source && lease == other.lease
                && partition.equals(other.partition) && isCurrent() && other.isCurrent();
    }

    /** Never expose a namespace from a stale binding or one whose mapping changed. */
    public String currentStorageNamespace() {
        if (source == null || !isCurrent()) return null;
        try {
            return partition.equals(source.musicStorageNamespace(lease)) && isCurrent() ? partition : null;
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    /** Re-evaluate on the player thread after each suspension. An explicit play beats recovery. */
    public boolean canRestore(long startRequest, long latestRequest, int timelineSize) {
        return isStandalone() || (startRequest == 0 && latestRequest == startRequest &&
                timelineSize == 0 && isCurrent());
    }

    /** Worker only. Android AtomicFile requires external serialization, even across service
     * recreation. An admitted operation can finish only in its original partition. If the
     * owner changes during the operation, no result is returned to the caller. */
    public <T> T access(File noBackup, Access<T> action) throws IOException {
        if (source == null || !isCurrent()) return null;
        synchronized (DISK) {
            if (!isCurrent()) return null;
            if (noBackup == null || !noBackup.isDirectory()) throw new IOException("Storage unavailable");
            File base = directory(noBackup, "mello-music-v1");
            File parent = directory(base, partition);
            File target = new File(parent, "persistent_playback_snapshot.data");
            for (String suffix : new String[]{"", ".new", ".bak"}) {
                if (Files.isSymbolicLink(new File(parent, target.getName() + suffix).toPath())) {
                    throw new IOException("Invalid snapshot target");
                }
            }
            if (!isCurrent() || !partition.equals(source.musicStorageNamespace(lease)) || !isCurrent())
                return null;
            T result = action.run(target);
            return isCurrent() ? result : null;
        }
    }

    private static File directory(File root, String name) throws IOException {
        File child = new File(root, name);
        if (Files.isSymbolicLink(child.toPath()) || (!child.mkdir() && !child.isDirectory())) {
            throw new IOException("Music partition unavailable");
        }
        return child;
    }
}
