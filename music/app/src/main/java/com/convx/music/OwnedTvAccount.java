/* Mello · Tubio/Convx integration. GPL-3.0. */
package com.convx.music;

import android.content.Context;
import com.convx.music.ui.tv.TubioBridge.AccountItem;
import com.convx.music.ui.tv.TubioBridge.AccountProvider;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicReference;

/**
 * A menu, callback or repository must never look up whichever TV provider happens
 * to be current on completion. This wrapper is bound once, before the first lookup,
 * and cannot be retargeted, including on an A -> B -> A switch.
 *
 * The host provider independently checks its exact profile lease. This layer
 * controls admission and delivery, not transport cancellation of an admitted call.
 */
public final class OwnedTvAccount implements AccountProvider, AutoCloseable {
    public interface Current { boolean now(); }

    /**
     * The host must opt in only after its own transport carries the ORIGINAL
     * opaque profile lease across queueing, retries and dispatch, not simply
     * samples the active account at interceptor entry. This is a contract, not
     * a settings switch. Today's C3 provider is intentionally not opted in.
     */
    public interface OriginBoundProvider extends AccountProvider {
        boolean isOriginCurrent();
    }

    private final Current lease;
    private final boolean guest;
    private final AtomicReference<AccountProvider> bound;

    public OwnedTvAccount(Current lease, boolean guest, AccountProvider provider) {
        this.lease = lease;
        this.guest = guest;
        this.bound = new AtomicReference<>(valid() ? provider : null);
    }

    private boolean valid() {
        try {
            return lease != null && lease.now();
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    public boolean canOfferProfile() {
        return bound.get() != null && valid();
    }

    private boolean accepts(AccountProvider provider) {
        return provider != null && provider == bound.get() && valid();
    }

    public boolean canUseRemote() {
        AccountProvider provider = bound.get();
        if (guest || !accepts(provider) || !(provider instanceof OriginBoundProvider)) return false;
        try {
            return ((OriginBoundProvider) provider).isOriginCurrent() && accepts(provider);
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    private AccountProvider authorize() {
        AccountProvider provider = bound.get();
        if (!canUseRemote() || !accepts(provider) || !provider.isSignedIn() || !canUseRemote())
            throw new CancellationException("Music account unavailable");
        return provider;
    }

    private <T> T deliver(AccountProvider provider, T result) {
        if (!accepts(provider) || !canUseRemote()) throw new CancellationException("Music account changed");
        return result;
    }

    /** Host-local status only. This is not permission to dispatch a remote call. */
    @Override public boolean isSignedIn() {
        AccountProvider provider = bound.get();
        return !guest && accepts(provider) && provider.isSignedIn() && accepts(provider);
    }

    /** The sole operation allowed for a confirmed Guest is explicit device sign-in. */
    @Override public void openSignIn(Context context) {
        AccountProvider provider = bound.get();
        if (accepts(provider)) provider.openSignIn(context);
    }

    @Override public List<AccountItem> likedSongs() {
        AccountProvider provider = authorize();
        return deliver(provider, provider.likedSongs());
    }

    @Override public List<AccountItem> playlists() {
        AccountProvider provider = authorize();
        return deliver(provider, provider.playlists());
    }

    @Override public List<AccountItem> playlistTracks(String id) {
        AccountProvider provider = authorize();
        return deliver(provider, provider.playlistTracks(id));
    }

    @Override public void setLiked(String id, boolean liked) {
        AccountProvider provider = authorize();
        provider.setLiked(id, liked);
        deliver(provider, null);
    }

    @Override public void addToPlaylist(String playlist, String id) {
        AccountProvider provider = authorize();
        provider.addToPlaylist(playlist, id);
        deliver(provider, null);
    }

    @Override public void setSubscribed(String id, boolean subscribed) {
        AccountProvider provider = authorize();
        provider.setSubscribed(id, subscribed);
        deliver(provider, null);
    }

    @Override public void close() { bound.set(null); }
}
