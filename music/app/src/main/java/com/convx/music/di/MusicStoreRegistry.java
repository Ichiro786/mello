/*
 * Mello · Tubio/Convx Music integration, GPL-3.0.
 */
package com.convx.music.di;

import com.convx.music.playback.MusicLifetime;
import com.convx.music.playback.PlaybackSnapshotOwner;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * One graph per live embedded lease. Capture, resource startup and the dispatched drain
 * run on Android's main thread. The handoff hook may run on a profile worker. It never
 * takes this registry's startup monitor, inspects an owner, or performs Android cleanup.
 */
public final class MusicStoreRegistry<T extends MusicStoreRegistry.Resources> {
    public interface Resources {
        /** Bootstrap. No files/jobs may be opened by the constructor before publication. */
        void start();
        /** Complete exactly once, only after every captured resource is closed. */
        void retire(Completion completion);
    }
    @FunctionalInterface public interface Completion { void complete(boolean ok); }
    @FunctionalInterface public interface Factory<R> { R create(MusicStoreLease lease); }

    private static final class Slot<R> {
        final MusicStoreLease lease;
        final AtomicBoolean queued = new AtomicBoolean();
        volatile R graph;
        volatile boolean ready;
        Slot(MusicStoreLease lease) { this.lease = lease; }
    }

    private final MusicLifetime.Post main;
    private final AtomicReference<Slot<T>> active = new AtomicReference<>();
    private final AtomicBoolean failed = new AtomicBoolean();

    public MusicStoreRegistry(MusicLifetime.Post main) {
        this.main = main;
    }

    public synchronized T capture(PlaybackSnapshotOwner incoming, Factory<T> factory) {
        if (failed.get() || !MusicLifetime.canOpenEmbedded()) return null;
        Slot<T> existing = active.get();
        if (existing != null) {
            return existing.ready && existing.lease.accepts(incoming) ? existing.graph : null;
        }
        MusicStoreLease lease = MusicStoreLease.capture(incoming);
        if (lease == null) return null;
        Slot<T> next = new Slot<>(lease);
        active.set(next);
        // A switch may have started between capture and publication. No resources exist yet.
        if (!lease.isCurrent()) {
            active.compareAndSet(next, null);
            return null;
        }
        try {
            next.graph = factory.create(lease);
            if (lease.isCurrent()) {
                next.graph.start();
                next.ready = true;
            }
            return next.ready && lease.isCurrent() ? next.graph : null;
        } catch (RuntimeException failure) {
            if (lease.isCurrent()) {
                // Scope setup itself failed. It is not safe to retry against partial resources.
                failed.set(true);
                lease.revoke();
                enqueue(next);
            }
            // If selection changed, the revocation path owns teardown and its ordering.
            return null;
        }
    }

    /** Host's synchronous revocation hook. Put the graph drain after the playback/UI posts. */
    public boolean revokeEmbedded() {
        Slot<T> retiring = active.get();
        if (retiring != null) retiring.lease.revoke();
        if (!MusicLifetime.revokeEmbedded()) {
            // An old consumer may still own the player. Never race it by reusing the graph.
            failed.set(true);
            return false;
        }
        boolean posted = retiring == null || enqueue(retiring);
        return posted && !failed.get();
    }

    /** Late AppPrefs notification: never retire the new valid owner. */
    public void refresh() {
        MusicLifetime.refresh();
        Slot<T> previous = active.get();
        if (previous != null && !previous.lease.isCurrent()) {
            previous.lease.revoke();
            enqueue(previous);
        }
    }

    private boolean enqueue(Slot<T> target) {
        if (!target.queued.compareAndSet(false, true)) return !failed.get();
        try {
            if (main.enqueue(() -> beginDrain(target))) return true;
        } catch (RuntimeException rejected) {
            // No safe dispatch. Leave the captured graph barred for this process.
        }
        failed.set(true);
        return false;
    }

    private synchronized void beginDrain(Slot<T> target) {
        if (active.get() != target) return;
        if (!MusicLifetime.canOpenEmbedded()) {
            failed.set(true);
            return;
        }
        T graph = target.graph;
        if (graph == null) {
            active.compareAndSet(target, null);
            return;
        }
        try {
            final AtomicBoolean completed = new AtomicBoolean();
            graph.retire(ok -> {
                if (!completed.compareAndSet(false, true)) return;
                if (!ok) failed.set(true);
                target.graph = null;
                active.compareAndSet(target, null);
            });
        } catch (RuntimeException failure) {
            failed.set(true);
        }
    }
}
