/*
 * Mello · Tubio/Convx Music integration, GPL-3.0.
 */
package com.convx.music.di;

import com.convx.music.playback.PlaybackSnapshotOwner;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;

/** Per-lease authorization; namespace is a stable file selector, never proof of validity. */
public final class MusicStoreLease {
    private final PlaybackSnapshotOwner owner;
    private final String partition;
    private final String generation = UUID.randomUUID().toString();
    private final AtomicBoolean retired = new AtomicBoolean();

    private MusicStoreLease(PlaybackSnapshotOwner owner, String partition) {
        this.owner = owner;
        this.partition = partition;
    }

    static MusicStoreLease capture(PlaybackSnapshotOwner source) {
        if (source == null || source.isStandalone()) return null;
        String key = source.currentStorageNamespace();
        if (key == null) return null;
        MusicStoreLease selected = new MusicStoreLease(source, key);
        return selected.isCurrent() ? selected : null;
    }

    public boolean isCurrent() {
        return !retired.get() && partition.equals(owner.currentStorageNamespace()) && !retired.get();
    }

    boolean accepts(PlaybackSnapshotOwner incoming) {
        return owner.sameAuthority(incoming) && isCurrent();
    }

    void revoke() { retired.set(true); }
    public void requireCurrent() {
        if (!isCurrent()) throw new CancellationException("Music owner retired");
    }

    public String getGeneration() { return generation; }
    public String getNamespace() { return partition; }

    /** Name resolution is allocation-only; filesystem checks occur in the worker opening the file. */
    public File roomTarget(File noBackup) {
        requireCurrent();
        return new File(directory(noBackup), "library.db");
    }

    private File directory(File noBackup) {
        if (noBackup == null) throw new IllegalArgumentException("No private storage");
        return new File(new File(noBackup, "mello-music-v1"), partition);
    }

    public File checkedRoom(File noBackup) throws IOException {
        return checked(noBackup, "library.db", "", "-journal", "-shm", "-wal");
    }

    public File checkedPreferences(File noBackup) throws IOException {
        return checked(noBackup, "settings.preferences_pb", "", ".tmp", ".bak", ".lock");
    }

    private File checked(File noBackup, String name, String... suffixes) throws IOException {
        requireCurrent();
        if (noBackup == null || !noBackup.isDirectory() || Files.isSymbolicLink(noBackup.toPath())) {
            throw new IOException("Missing private storage");
        }
        File parent = directory(noBackup);
        ensureDirectory(parent.getParentFile());
        ensureDirectory(parent);
        for (String suffix : suffixes) {
            File path = new File(parent, name + suffix);
            if (Files.isSymbolicLink(path.toPath()) || (path.exists() && !path.isFile())) {
                throw new IOException("Invalid music store path");
            }
        }
        requireCurrent();
        return new File(parent, name);
    }

    private static void ensureDirectory(File dir) throws IOException {
        if (Files.isSymbolicLink(dir.toPath()) || (!dir.isDirectory() && !dir.mkdir() && !dir.isDirectory())
                || Files.isSymbolicLink(dir.toPath())) {
            throw new IOException("Music directory unavailable");
        }
    }
}
