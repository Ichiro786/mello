/* Mello · GPL-3.0. No real accounts, media, network or device identifiers. */
package com.convx.music.playback;

import androidx.media3.exoplayer.offline.Downloader;
import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

public final class MusicDownloadLeaseTest {
    private static void check(boolean condition) {
        if (!condition) throw new AssertionError();
    }

    private static final class Graph {
        final MusicDownloadLease lease;
        int cancelCount;
        Graph(AtomicReference<Object> owner, Object captured) {
            lease = new MusicDownloadLease(() -> captured != null && owner.get() == captured);
        }
        void cancel() {
            if (lease.isCurrent()) cancelCount++;
        }
    }

    @org.junit.Test public void staleNotificationCannotSelectTheNewGraph() {
        AtomicReference<Object> owner = new AtomicReference<>(new Object());
        MusicDownloadLease.Registry<Graph> registry = new MusicDownloadLease.Registry<>();
        Graph a = new Graph(owner, owner.get());
        registry.publish(a.lease, a);
        String old = a.lease.getRoute();
        check(registry.resolve(null) == null && registry.resolve(old + "#retry") == null);
        registry.resolve(old).cancel();
        check(a.cancelCount == 1);
        Graph delayed = registry.resolve(old);
        owner.set(null); // PIN lock. Even before main-thread teardown, a callback must stop here.
        check(registry.resolve(old) == null && !a.lease.enter());
        delayed.cancel();
        check(a.cancelCount == 1);
        a.lease.retire();
        owner.set(new Object());
        Graph b = new Graph(owner, owner.get());
        try {
            registry.publish(b.lease, b);
            throw new AssertionError("Skipped old graph teardown");
        } catch (IllegalStateException expected) { /* reservation still held */ }
        registry.unpublish(a.lease, a);
        registry.publish(b.lease, b);
        registry.unpublish(a.lease, a);
        check(registry.resolve(old) == null && registry.resolve(b.lease.getRoute()) == b);
        b.lease.retire();
        registry.unpublish(b.lease, b);
        owner.set(new Object()); // back to the same profile with a fresh lease
        Graph again = new Graph(owner, owner.get());
        registry.publish(again.lease, again);
        check(!old.equals(again.lease.getRoute()));
        check(registry.resolve(old) == null && registry.resolve(b.lease.getRoute()) == null);
        check(new MusicDownloadLease.Registry<Graph>().resolve(again.lease.getRoute()) == null);
        delayed.cancel();
        registry.resolve(again.lease.getRoute()).cancel();
        check(a.cancelCount == 1 && b.cancelCount == 0 && again.cancelCount == 1);
    }

    @org.junit.Test public void preLockJobsMustDrainBeforeResourceClose() throws Exception {
        AtomicBoolean current = new AtomicBoolean(true);
        MusicDownloadLease lease = new MusicDownloadLease(current::get);
        AtomicInteger readers = new AtomicInteger();
        Closeable[] holder = new Closeable[1];
        holder[0] = () -> {
            check(!Thread.holdsLock(lease));
            lease.removeReader(holder[0]);
            readers.incrementAndGet();
        };
        check(lease.addReader(holder[0]));
        check(lease.enter());
        check(lease.enter());
        current.set(false);
        check(!lease.enter());
        check(!lease.addReader(() -> { throw new AssertionError(); }));
        lease.retire();
        lease.closeReaders();
        lease.closeReaders();
        check(readers.get() == 1);
        CountDownLatch waiting = new CountDownLatch(1);
        CountDownLatch closed = new CountDownLatch(1);
        Thread io = new Thread(() -> {
            waiting.countDown();
            try {
                lease.awaitDrained();
                closed.countDown();
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
        });
        io.setDaemon(true);
        io.start();
        check(waiting.await(5, TimeUnit.SECONDS));
        lease.leave();
        check(!closed.await(60, TimeUnit.MILLISECONDS));
        lease.leave();
        check(closed.await(5, TimeUnit.SECONDS));
        current.set(true); // a retired ticket never revives even if an external check regresses
        check(!lease.isCurrent() && !lease.enter() && !lease.accepts(lease.getRoute()));
        try {
            lease.leave();
            throw new AssertionError("Unbalanced drain");
        } catch (IllegalStateException expected) { /* expected */ }
    }

    @org.junit.Test public void ownerPartitionSurvivesReentryAndGuestIsDistinct() throws Exception {
        File root = Files.createTempDirectory("mello-media-private-").toFile().getCanonicalFile();
        String first = "p_" + UUID.randomUUID();
        String other = "p_" + UUID.randomUUID();
        String guest = "g_" + first.substring(2);
        File dir = MusicDownloadLease.directory(root, first);
        File index = MusicDownloadLease.checkedFile(dir, "index.db");
        check(index.createNewFile());
        check(MusicDownloadLease.checkedFile(MusicDownloadLease.directory(root, first), "index.db").isFile());
        for (String n : new String[]{other, guest}) {
            check(!MusicDownloadLease.checkedFile(MusicDownloadLease.directory(root, n), "index.db").exists());
        }
        for (String bad : new String[]{null, "", "guest", first.toUpperCase(java.util.Locale.ROOT),
                "../" + first, first + "/", first + "\n", first + "/../../shared"}) {
            try {
                MusicDownloadLease.directory(root, bad);
                throw new AssertionError("Invalid partition accepted");
            } catch (IllegalArgumentException expected) { /* expected */ }
        }
        try {
            MusicDownloadLease.checkedFile(dir, "../downloads");
            throw new AssertionError("Traversal");
        } catch (IllegalArgumentException expected) { /* expected */ }
        // Exercise the symlink rejection on POSIX runners, without creating or opening a real DB.
        if (File.separatorChar == '/') {
            File link = new File(dir, "downloads");
            Files.createSymbolicLink(link.toPath(), root.toPath());
            try {
                MusicDownloadLease.checkedFile(dir, "downloads");
                throw new AssertionError("Linked directory");
            } catch (IOException expected) { /* expected */ }
            Files.delete(link.toPath());
        }
        try (java.util.stream.Stream<java.nio.file.Path> files = Files.walk(root.toPath())) {
            for (java.nio.file.Path path : files.sorted(java.util.Comparator.reverseOrder())
                    .toArray(java.nio.file.Path[]::new)) Files.delete(path);
        }
    }

    @org.junit.Test public void newGuestAndFailedCleanupStayClosed() throws Exception {
        AtomicReference<Object> guest = new AtomicReference<>(new Object());
        Graph first = new Graph(guest, guest.get());
        guest.set(new Object());
        Graph next = new Graph(guest, guest.get());
        check(!first.lease.isCurrent() && next.lease.isCurrent());
        check(!next.lease.accepts(first.lease.getRoute()));
        AtomicBoolean closed = new AtomicBoolean();
        check(next.lease.addReader(() -> { throw new IOException("fixture"); }));
        check(next.lease.addReader(() -> closed.set(true)));
        next.lease.retire();
        try {
            next.lease.closeReaders();
            throw new AssertionError("Suppressed close failure");
        } catch (IOException expected) {
            check(closed.get());
        }
        check(!next.lease.isCurrent());
    }

    @org.junit.Test public void activeDownloaderDeliversAndLateResolverIsCancelled() throws Exception {
        AtomicBoolean current = new AtomicBoolean(true);
        MusicDownloadLease lease = new MusicDownloadLease(current::get);
        AtomicInteger progress = new AtomicInteger();
        AtomicInteger removals = new AtomicInteger();
        AtomicInteger cancels = new AtomicInteger();
        AtomicReference<Throwable> result = new AtomicReference<>();
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch response = new CountDownLatch(1);
        CountDownLatch delivered = new CountDownLatch(1);
        Downloader delegate = new Downloader() {
            @Override public void download(ProgressListener listener) throws IOException, InterruptedException {
                listener.onProgress(12L, 3L, 25f);
                entered.countDown();
                response.await();
                listener.onProgress(12L, 6L, 50f);
                delivered.countDown();
                throw new IOException("Late resolver response");
            }
            @Override public void remove() { removals.incrementAndGet(); }
            @Override public void cancel() { cancels.incrementAndGet(); }
        };
        Downloader wrapped = OwnedDownloaderFactory.watch(delegate, lease);
        wrapped.remove();
        check(removals.get() == 1);
        Thread transfer = new Thread(() -> {
            try {
                wrapped.download((length, bytes, percent) -> progress.incrementAndGet());
                result.set(new AssertionError("Reported success for a revoked transfer"));
            } catch (Exception exception) {
                result.set(exception);
            }
        });
        transfer.setDaemon(true);
        transfer.start();
        check(entered.await(5, TimeUnit.SECONDS));
        current.set(false);
        lease.retire();
        response.countDown();
        check(delivered.await(5, TimeUnit.SECONDS));
        check(progress.get() == 1);
        wrapped.cancel();
        transfer.join(5_000L);
        check(!transfer.isAlive());
        check(result.get() instanceof InterruptedException);
        check(cancels.get() == 1);
        wrapped.remove();
        check(removals.get() == 1);
        lease.awaitDrained();
    }

    @org.junit.Test public void liveSuccessAndGenuineFailureAreNotSwallowed() throws Exception {
        MusicDownloadLease lease = new MusicDownloadLease(() -> true);
        AtomicInteger count = new AtomicInteger();
        Downloader wrapped = OwnedDownloaderFactory.watch(new Downloader() {
            @Override public void download(ProgressListener listener) throws IOException {
                if (count.incrementAndGet() == 1) throw new IOException("fixture");
                listener.onProgress(2L, 2L, 100f);
            }
            @Override public void cancel() {}
            @Override public void remove() {}
        }, lease);
        try {
            wrapped.download(null);
            throw new AssertionError("Live failure suppressed");
        } catch (IOException expected) {
            check("fixture".equals(expected.getMessage()));
        }
        wrapped.download((length, bytes, percent) -> check(length == 2 && bytes == 2 && percent == 100f));
        check(count.get() == 2);
        lease.retire();
        lease.awaitDrained();
    }

    public static void main(String[] args) throws Exception {
        MusicDownloadLeaseTest test = new MusicDownloadLeaseTest();
        test.staleNotificationCannotSelectTheNewGraph();
        test.preLockJobsMustDrainBeforeResourceClose();
        test.ownerPartitionSurvivesReentryAndGuestIsDistinct();
        test.newGuestAndFailedCleanupStayClosed();
        test.activeDownloaderDeliversAndLateResolverIsCancelled();
        test.liveSuccessAndGenuineFailureAreNotSwallowed();
        System.out.println("PASS 6 MusicDownloadLease contract tests");
    }
}
