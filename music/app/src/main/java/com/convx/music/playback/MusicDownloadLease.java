/*
 * Mello · Tubio/Convx integration, GPL-3.0.
 */
package com.convx.music.playback;

import java.io.Closeable;
import java.io.File;
import java.util.Collections;
import java.util.Set;
import java.util.IdentityHashMap;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Objects;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.regex.Pattern;

/**
 * The disk partition is stable across visits. The in-process admission and notification
 * address are not. A stopped service, retired manager or old intent may never look up a
 * fresh owner by profile name, by an account id, or by "who is signed in now".
 */
public final class MusicDownloadLease {
    private static final Pattern NAMESPACE = Pattern.compile(
            "[pg]_[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}");
    private final BooleanSupplier live;
    private final String route = "mello-music://download/" + UUID.randomUUID();
    private volatile boolean retired;
    private int tasks;
    private final Set<Closeable> readers = Collections.newSetFromMap(new IdentityHashMap<>());

    public MusicDownloadLease(BooleanSupplier live) {
        this.live = Objects.requireNonNull(live);
    }

    public boolean isCurrent() {
        // Never call the host under the local drain monitor.
        return !retired && live.getAsBoolean() && !retired;
    }

    public String getRoute() {
        return route;
    }

    public boolean accepts(String address) {
        return route.equals(address) && isCurrent();
    }

    /** Media3 Tasks are real threads and may outlive DownloadManager.release(). */
    public boolean enter() {
        if (!isCurrent()) return false;
        synchronized (this) {
            if (retired) return false;
            tasks++;
            return true;
        }
    }

    public synchronized void leave() {
        if (tasks == 0) throw new IllegalStateException("Unbalanced media operation");
        if (--tasks == 0) notifyAll();
    }

    public synchronized void retire() {
        retired = true;
    }

    public boolean addReader(Closeable reader) {
        if (!isCurrent()) return false;
        synchronized (this) {
            return !retired && readers.add(Objects.requireNonNull(reader));
        }
    }

    public synchronized void removeReader(Closeable reader) {
        readers.remove(reader);
    }

    /** Called on IO. Never run a potentially blocking delegate.close while holding the monitor. */
    public void closeReaders() throws IOException {
        final Closeable[] closing;
        synchronized (this) {
            if (!retired) throw new IllegalStateException("Lease still live");
            closing = readers.toArray(new Closeable[0]);
            readers.clear();
        }
        IOException failure = null;
        for (Closeable reader : closing) {
            try {
                reader.close();
            } catch (IOException problem) {
                if (failure == null) failure = problem;
                else failure.addSuppressed(problem);
            }
        }
        if (failure != null) throw failure;
    }

    /** IO thread, after detaching listeners and telling the manager to cancel. No timeout bypass. */
    public synchronized void awaitDrained() throws InterruptedException {
        if (!retired) throw new IllegalStateException("Lease still live");
        while (tasks != 0) wait();
    }

    public static File directory(File noBackupRoot, String namespace) throws IOException {
        if (namespace == null || !NAMESPACE.matcher(namespace).matches()) {
            throw new IllegalArgumentException("Invalid private media partition");
        }
        File root = noBackupRoot.getCanonicalFile();
        if (!root.isDirectory()) throw new IOException("Missing private files directory");
        return child(child(child(root, "mello-music-v1"), namespace), "media3");
    }

    private static File child(File parent, String name) throws IOException {
        File file = checkedFile(parent, name);
        if (!file.isDirectory() && !file.mkdir() && !file.isDirectory()) {
            throw new IOException("Could not create private media directory");
        }
        return checkedFile(parent, name);
    }

    /** Accept only one fixed, internal path component. No relative, encoded, or linked paths. */
    public static File checkedFile(File parent, String name) throws IOException {
        if (name == null || !name.matches("[a-z][a-z0-9_.-]*")) {
            throw new IllegalArgumentException("Invalid media file name");
        }
        File file = new File(parent, name);
        if (Files.isSymbolicLink(file.toPath()) || !file.equals(file.getCanonicalFile())) {
            throw new IOException("Invalid private media path");
        }
        return file;
    }

    /** A single embedded graph can be active, independent of standalone Media3's static helper. */
    public static final class Registry<T> {
        private MusicDownloadLease lease;
        private T target;

        public void publish(MusicDownloadLease owner, T value) {
            if (!owner.isCurrent()) throw new IllegalStateException("Retired download graph");
            synchronized (this) {
                if (target != null || owner.retired) throw new IllegalStateException("Download graph busy");
                lease = owner;
                target = Objects.requireNonNull(value);
            }
        }

        public T resolve(String address) {
            final MusicDownloadLease owner;
            final T value;
            synchronized (this) {
                owner = lease;
                value = target;
            }
            if (owner == null || !owner.accepts(address)) return null;
            synchronized (this) {
                return lease == owner && target == value && !owner.retired ? value : null;
            }
        }

        public synchronized void unpublish(MusicDownloadLease owner, T value) {
            if (lease == owner && target == value) {
                lease = null;
                target = null;
            }
        }
    }
}
