/*
 * Mello · derived from the Tubio/Convx playback integration, GPL-3.0.
 */
package com.convx.music.playback;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * One service or activity, one lease. A switch revokes callbacks synchronously but never
 * calls Android player/UI code or waits for it under the host's profile lock. No account
 * identifier, disk partition or credential is part of a notification or a session ID.
 */
public final class MusicLifetime implements AutoCloseable {
    @FunctionalInterface public interface Post {
        /** Android implementation must enqueue, never inline, the supplied task. */
        boolean enqueue(Runnable work);
    }

    private static final String OPEN_PREFIX = "com.convx.music.action.OPEN_GENERATION.";
    private static final CopyOnWriteArrayList<MusicLifetime> OPEN = new CopyOnWriteArrayList<>();
    private static final AtomicBoolean FAILED = new AtomicBoolean();

    private final PlaybackSnapshotOwner owner;
    private final Post main;
    private final Runnable teardown;
    private final String generation = UUID.randomUUID().toString();
    private final AtomicBoolean revoked = new AtomicBoolean();
    private final AtomicBoolean closed = new AtomicBoolean();

    private MusicLifetime(PlaybackSnapshotOwner owner, Post main, Runnable teardown) {
        this.owner = owner;
        this.main = main;
        this.teardown = teardown;
    }

    /** Called on the main thread. Do not start a replacement while old resources drain. */
    public static MusicLifetime attach(PlaybackSnapshotOwner owner, Post main, Runnable teardown) {
        MusicLifetime life = new MusicLifetime(owner, main, teardown);
        if (!life.isActive() || (!owner.isStandalone() && !canOpenEmbedded())) {
            life.closed.set(true);
            return life;
        }
        OPEN.add(life);
        // Revocation may have happened between checking and publishing the registration.
        if (!life.isActive()) life.close();
        return life;
    }

    public static boolean canOpenEmbedded() {
        if (FAILED.get()) return false;
        for (MusicLifetime existing : OPEN) {
            if (!existing.owner.isStandalone() && !existing.isActive()) return false;
        }
        return true;
    }

    /** Profile handoff hook. Iteration uses a snapshot, not the registration write lock.
     * The caller has already cleared the profile authority; do not read it from this hook. */
    public static boolean revokeEmbedded() {
        boolean ok = true;
        for (MusicLifetime life : OPEN) {
            if (!life.owner.isStandalone()) ok &= life.revoke();
        }
        return ok && !FAILED.get();
    }

    /** Defensive late listener: a queued notification cannot revoke a fresh registration. */
    public static void refresh() {
        for (MusicLifetime life : OPEN) {
            if (!life.owner.isCurrent()) life.revoke();
        }
    }

    private boolean revoke() {
        if (closed.get() || !revoked.compareAndSet(false, true)) return true;
        try {
            if (main.enqueue(() -> {
                if (!closed.get()) {
                    try {
                        teardown.run();
                    } catch (RuntimeException failed) {
                        fail();
                    }
                }
            })) return true;
        } catch (RuntimeException failed) {
            // Host can no longer guarantee completion. Leave the old generation sealed.
        }
        FAILED.set(true);
        return false;
    }

    public boolean isActive() {
        return !closed.get() && !revoked.get() && (owner.isStandalone() || !FAILED.get()) &&
                owner.isCurrent();
    }

    /** Rejects a posted operation if the service was replaced, even within the same owner. */
    public boolean acceptsTarget(MusicLifetime current) {
        return current == this && isActive();
    }

    public String getGeneration() { return generation; }
    public boolean acceptsSession(String id) { return generation.equals(id) && isActive(); }
    public String getOpenAction() { return OPEN_PREFIX + generation; }

    public static boolean acceptsLaunch(String action, MusicLifetime current) {
        if (action == null || !action.startsWith(OPEN_PREFIX)) return true;
        return current != null && current.isActive() && action.equals(current.getOpenAction());
    }

    /**
     * Media3 1.7.1 tags its notification media buttons with /{session ID}/{elapsed time}.
     * A data-free hardware key is not a tagged notification. Reject unknown data shapes.
     * Do not use this route identity as a controller authentication decision.
     */
    public boolean acceptsButton(List<String> path) {
        return isActive() && (path == null || (path.size() == 2 && generation.equals(path.get(0))
                && path.get(1) != null && path.get(1).matches("[0-9]{1,20}")));
    }

    public void fail() {
        if (!owner.isStandalone()) FAILED.set(true);
        close();
    }

    /** Call only after this target has detached. A queued teardown never follows a successor. */
    @Override public void close() {
        if (closed.compareAndSet(false, true)) OPEN.remove(this);
    }
}
