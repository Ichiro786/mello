/* Mello · synthetic-only JVM contract. No web client or real account is used. */
package com.convx.music;

import android.content.Context;
import com.convx.music.ui.tv.TubioBridge.AccountItem;
import com.convx.music.ui.tv.TubioBridge.AccountProvider;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import static org.junit.Assert.*;

public final class OwnedTvAccountTest {
    private static class QrOnly implements AccountProvider {
        int probes, qr, reads, changes;
        Runnable duringCheck = () -> {}, duringRead = () -> {}, duringEdit = () -> {};
        @Override public boolean isSignedIn() { probes++; duringCheck.run(); return true; }
        @Override public void openSignIn(Context ignored) { qr++; }
        @Override public List<AccountItem> likedSongs() {
            reads++; duringRead.run(); return Collections.emptyList();
        }
        @Override public List<AccountItem> playlists() { return likedSongs(); }
        @Override public List<AccountItem> playlistTracks(String ignored) { return likedSongs(); }
        @Override public void setLiked(String id, boolean state) { changes++; duringEdit.run(); }
        @Override public void addToPlaylist(String p, String id) { setLiked(id, true); }
        @Override public void setSubscribed(String id, boolean state) { setLiked(id, state); }
    }

    private static final class Synthetic extends QrOnly implements OwnedTvAccount.OriginBoundProvider {
        boolean allowed = true;
        @Override public boolean isOriginCurrent() { return allowed; }
    }

    @Test public void qrAndLocalStatusSurviveButNoUnboundCallCanDispatch() {
        QrOnly qr = new QrOnly();
        OwnedTvAccount account = new OwnedTvAccount(() -> true, false, qr);
        assertTrue(account.isSignedIn());
        account.openSignIn(null);
        assertTrue(account.canOfferProfile());
        assertFalse(account.canUseRemote());
        denied(account::likedSongs);
        denied(account::playlists);
        denied(() -> account.playlistTracks("same"));
        denied(() -> account.setLiked("same", true));
        denied(() -> account.addToPlaylist("same", "same"));
        denied(() -> account.setSubscribed("same", true));
        assertEquals(1, qr.qr);
        assertEquals(1, qr.probes);
        assertEquals(0, qr.reads + qr.changes);
    }

    @Test public void transportRevocationIsIndependentOfStatusAndProfile() {
        Synthetic provider = new Synthetic();
        OwnedTvAccount account = new OwnedTvAccount(() -> true, false, provider);
        assertTrue(account.canUseRemote());
        provider.duringCheck = () -> provider.allowed = false;
        denied(() -> account.setSubscribed("same", true));
        assertEquals(0, provider.changes);
        assertFalse(account.canUseRemote());
        assertTrue(account.isSignedIn());
        provider.allowed = true;
        provider.duringCheck = () -> {};
        provider.duringRead = () -> provider.allowed = false;
        denied(account::likedSongs);
        assertEquals(1, provider.reads);
        assertFalse(account.canUseRemote());
    }

    private static void denied(Runnable call) {
        try { call.run(); fail("stale access allowed"); } catch (CancellationException expected) {}
    }

    private static void deniedAll(OwnedTvAccount account) {
        assertFalse(account.isSignedIn());
        denied(account::likedSongs);
        denied(account::playlists);
        denied(() -> account.playlistTracks("same"));
        denied(() -> account.setLiked("same", true));
        denied(() -> account.addToPlaylist("same", "same"));
        denied(() -> account.setSubscribed("same", true));
    }

    @Test public void heldMenuNeverRetargetsSameLabelOrAba() {
        Object original = new String("same label");
        AtomicReference<Object> active = new AtomicReference<>(original);
        Synthetic a = new Synthetic();
        OwnedTvAccount old = new OwnedTvAccount(() -> active.get() == original, false, a);
        assertTrue(old.isSignedIn());
        old.likedSongs(); old.playlists(); old.playlistTracks("same");
        old.setLiked("same", true); old.addToPlaylist("same", "same"); old.setSubscribed("same", false);
        int initial = a.probes;
        for (int i=0;i<48;i++) {
            active.set(new String("same label"));
            deniedAll(old);
            old.openSignIn(null);
        }
        assertEquals(initial, a.probes);
        assertEquals(3, a.changes);
        assertEquals(3, a.reads);
        assertEquals(0, a.qr);
        Synthetic next = new Synthetic();
        Object lease = active.get();
        OwnedTvAccount current = new OwnedTvAccount(() -> active.get() == lease, false, next);
        current.setLiked("same", false);
        assertEquals(1, next.changes);
    }

    @Test public void guestCanOpenQrButCannotUseProviderAuthority() {
        Synthetic provider = new Synthetic();
        OwnedTvAccount guest = new OwnedTvAccount(() -> true, true, provider);
        assertTrue(guest.canOfferProfile());
        deniedAll(guest);
        guest.openSignIn(null);
        assertEquals(1, provider.qr);
        assertEquals(0, provider.probes + provider.reads + provider.changes);
        guest.close(); guest.close(); guest.openSignIn(null);
        deniedAll(guest);
        assertFalse(guest.canOfferProfile());
        assertEquals(1, provider.qr);
    }

    @Test public void lockedMissingOrThrowingSourceFailsClosed() {
        Synthetic provider = new Synthetic();
        OwnedTvAccount[] unavailable = {
            new OwnedTvAccount(() -> true, false, null),
            new OwnedTvAccount(() -> false, false, provider),
            new OwnedTvAccount(() -> { throw new IllegalStateException("retired"); }, false, provider),
        };
        for (OwnedTvAccount account : unavailable) {
            deniedAll(account);
            account.openSignIn(null);
            assertFalse(account.canOfferProfile());
        }
        assertEquals(0, provider.qr + provider.probes + provider.reads + provider.changes);
    }

    @Test public void revocationWhileAuthorizingHasNoSideEffect() {
        Synthetic provider = new Synthetic();
        OwnedTvAccount account = new OwnedTvAccount(() -> true, false, provider);
        provider.duringCheck = account::close;
        denied(() -> account.setLiked("same", true));
        assertEquals(1, provider.probes);
        assertEquals(0, provider.changes);
    }

    @Test public void revokedResultsNeverReachSuccessor() {
        Synthetic provider = new Synthetic();
        OwnedTvAccount first = new OwnedTvAccount(() -> true, false, provider);
        provider.duringRead = first::close;
        denied(first::likedSongs);
        assertEquals(1, provider.reads);
        OwnedTvAccount next = new OwnedTvAccount(() -> true, false, provider);
        provider.duringEdit = next::close;
        denied(() -> next.setSubscribed("same", true));
        // Admission already happened, so don't claim transport retraction or retry.
        assertEquals(1, provider.changes);
        deniedAll(next);
        assertEquals(1, provider.changes);
    }
}
