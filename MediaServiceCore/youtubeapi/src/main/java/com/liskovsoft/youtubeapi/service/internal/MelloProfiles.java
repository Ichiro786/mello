package com.liskovsoft.youtubeapi.service.internal;

import com.liskovsoft.googlecommon.service.oauth.YouTubeAccount;
import com.liskovsoft.mediaserviceinterfaces.oauth.Account;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * The sole owner authority for this fresh Mello installation. A row is minted for a user-approved
 * local enrollment; it is not a claim about a permanent YouTube channel identifier. Re-signing
 * never guesses which old row to adopt. All typed rows, their local IDs and the selected ID commit
 * atomically. No externally supplied identifier or account clone is accepted as a session.
 */
public final class MelloProfiles {
    private static final int VERSION = 2;
    private static final int MAX_ROWS = 128;
    private static final String GUEST = "guest";
    private static final String UNDECIDED = "";
    private static final int SALT_BYTES = 16;
    private static final int VERIFIER_BYTES = 32;
    private static final int ROUNDS = 120_000;

    private static MelloProfileFiles disk;
    private static volatile Snapshot state;
    private static boolean initialized;
    private static String installation;
    private static volatile boolean unavailable;
    private static Runnable failureListener;
    private MelloProfiles() {}

    private static final class Row {
        final String id;
        final YouTubeAccount account;
        final byte[] lock;
        Row(String id, YouTubeAccount account, byte[] lock) {
            this.id = id;
            this.account = account;
            this.lock = lock;
        }
    }

    private static final class Snapshot {
        final String owner;
        final List<Row> rows;
        final List<Account> accounts;
        final Row selected;
        final Object ticket = new Object();
        final Object lease;
        final java.util.Map<String, String> transport = new java.util.concurrent.ConcurrentHashMap<>();

        Snapshot(String owner, List<Row> input, boolean unlocked) throws IOException {
            if (input.size() > MAX_ROWS) throw new IOException("Too many local records");
            Set<String> ids = new HashSet<>();
            List<Row> copy = new ArrayList<>(input.size());
            List<Account> visible = new ArrayList<>(input.size());
            Row match = null;
            for (Row row : input) {
                UUID uuid = UUID.fromString(row.id);
                if (uuid.version() != 4 || uuid.variant() != 2 || !uuid.toString().equals(row.id) || !ids.add(row.id)) {
                    throw new IOException("Invalid owner");
                }
                boolean select = owner.equals(row.id);
                Row fresh = new Row(row.id, row.account.localCopy(select), row.lock);
                copy.add(fresh);
                visible.add(fresh.account);
                if (select) match = fresh;
            }
            if (match == null && !owner.equals(GUEST) && !owner.equals(UNDECIDED)) {
                throw new IOException("Unresolved owner");
            }
            this.owner = owner;
            this.rows = Collections.unmodifiableList(copy);
            this.accounts = Collections.unmodifiableList(visible);
            this.selected = match;
            // A null selection is NOT evidence of a confirmed guest.
            this.lease = GUEST.equals(owner) || (match != null && (match.lock == null || unlocked))
                    ? new Object() : null;
        }

        Row exact(Account account) {
            if (account != null) for (Row row : rows) if (row.account == account) return row;
            return null;
        }

        byte[] encode() throws IOException {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (DataOutputStream out = new DataOutputStream(bytes)) {
                out.writeInt(VERSION);
                out.writeUTF(installation);
                out.writeUTF(owner);
                out.writeInt(rows.size());
                for (Row row : rows) {
                    out.writeUTF(row.id);
                    out.writeBoolean(row.lock != null);
                    if (row.lock != null) out.write(row.lock);
                    row.account.writeLocalRecord(out);
                }
            }
            return bytes.toByteArray();
        }

        static Snapshot decode(byte[] bytes) throws IOException {
            try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes))) {
                if (in.readInt() != VERSION) throw new IOException("Unsupported catalogue version");
                String install = in.readUTF();
                UUID uuid = UUID.fromString(install);
                if (!uuid.toString().equals(install) || uuid.version() != 4 || uuid.variant() != 2)
                    throw new IOException("Invalid installation");
                installation = install;
                String owner = in.readUTF();
                int count = in.readInt();
                if (count < 0 || count > MAX_ROWS) throw new IOException("Invalid row count");
                List<Row> rows = new ArrayList<>(count);
                for (int i = 0; i < count; i++) {
                    String id = in.readUTF();
                    byte[] lock = null;
                    if (in.readBoolean()) {
                        lock = new byte[SALT_BYTES + VERIFIER_BYTES];
                        in.readFully(lock);
                    }
                    rows.add(new Row(id, YouTubeAccount.readLocalRecord(in), lock));
                }
                if (in.read() != -1) throw new IOException("Unexpected trailing bytes");
                return new Snapshot(owner, rows, false);
            }
        }
    }

    /** Establish the storage boundary before any synchronous preference read on cold start. */
    public static void prepare(android.content.Context context) {
        if (context != null) initialize(context.getApplicationContext().getNoBackupFilesDir());
    }

    static synchronized boolean initialize(File noBackup) {
        if (initialized) return false;
        initialized = true;
        try {
            disk = new MelloProfileFiles(noBackup);
            byte[] stored = disk.catalog();
            if (stored == null) {
                installation = UUID.randomUUID().toString();
                return commit(UNDECIDED, Collections.emptyList(), false);
            }
            state = Snapshot.decode(stored);
            return true;
        } catch (IOException | RuntimeException failed) {
            return failClosed();
        }
    }

    public static boolean isUnavailable() { return unavailable; }

    static synchronized void observeFailure(Runnable listener) {
        failureListener = listener;
    }

    /**
     * Optional in-process listener for the embedded Music integration only.
     * Invoked after lease invalidation, before publication under MelloProfiles.class.
     * May only mark objects revoked and enqueue non-inline teardown. Never call back into
     * the profile manager, execute player operations, touch disk or await the main thread.
     */
    @FunctionalInterface public interface MusicRevocation {
        boolean revoke();
    }

    private static MusicRevocation musicRevocation;

    public static synchronized void installMusicRevocation(MusicRevocation listener) {
        if (listener == null) throw new IllegalArgumentException("Missing Music listener");
        if (musicRevocation != null && musicRevocation != listener) {
            throw new IllegalStateException("Music listener already installed");
        }
        musicRevocation = listener;
    }

    private static boolean invalidateMusicOwner() {
        Snapshot previous = state;
        state = null;
        if (previous == null || previous.lease == null || musicRevocation == null) return true;
        try {
            return musicRevocation.revoke();
        } catch (RuntimeException failed) {
            return false;
        }
    }

    private static boolean failClosed() {
        // Never make a failed disk write look like a successful active profile. Revocation
        // and request-header detachment are synchronous; UI teardown can run after locks exit.
        Snapshot previous = state;
        invalidateMusicOwner();
        if (previous != null) previous.transport.clear();
        if (unavailable) return false;
        unavailable = true;
        Runnable listener = failureListener;
        if (listener != null) {
            Thread worker = new Thread(listener, "Mello-profile-revoked");
            worker.setDaemon(true);
            worker.start();
        }
        return false;
    }

    static synchronized void seal(MelloProfileFiles source) {
        if (disk == source) failClosed();
    }

    private static boolean commit(String owner, List<Row> rows, boolean unlocked) {
        // Revoke before publishing ANY update. No read, write, delayed observer or old UI
        // confirmation can address this transaction or the next lease, including A -> B -> A.
        if (!invalidateMusicOwner()) return failClosed();
        try {
            if (unavailable || disk == null || !disk.healthy()) return failClosed();
            Snapshot next = new Snapshot(owner, rows, unlocked);
            disk.saveCatalog(next.encode());
            if (!disk.healthy()) return failClosed();
            state = next;
            return true;
        } catch (IOException | RuntimeException failed) {
            return failClosed();
        }
    }

    static synchronized boolean enroll(Object ticket, List<YouTubeAccount> incoming) {
        Snapshot old = state;
        if (old == null || ticket != old.ticket || incoming == null || incoming.isEmpty() ||
                incoming.size() > MAX_ROWS - old.rows.size()) return false;
        List<Row> rows = new ArrayList<>(old.rows);
        String target = null;
        for (YouTubeAccount account : incoming) {
            if (account == null || account.isEmpty() || account.getRefreshToken() == null ||
                    account.getRefreshToken().isEmpty() || old.exact(account) != null) return false;
            String id = UUID.randomUUID().toString();
            if (account.isSelected()) {
                if (target != null) return false;
                target = id;
            }
            rows.add(new Row(id, account, null));
        }
        // Never interpret an arbitrary first account as a confirmed selection.
        return commit(target == null ? UNDECIDED : target, rows, false);
    }

    static synchronized boolean select(Account requested) {
        Snapshot old = state;
        if (old == null) return false;
        Row target = old.exact(requested);
        if (requested != null && target == null) return false;
        String id = target != null ? target.id : GUEST;
        if (old.owner.equals(id)) return false;
        return commit(id, old.rows, false);
    }

    static synchronized boolean remove(Account requested) {
        Snapshot old = state;
        if (old == null) return false;
        Row target = old.exact(requested);
        if (target == null) return false;
        List<Row> rows = new ArrayList<>(old.rows);
        rows.remove(target);
        // Removed rows (including their credential) no longer exist in the catalogue. Their
        // separately owned state remains sealed and is never reassigned to another enrollment.
        return commit(target == old.selected ? UNDECIDED : old.owner, rows,
                old.lease != null && target != old.selected);
    }

    static List<Account> accounts() {
        Snapshot s = state;
        return s == null ? Collections.emptyList() : s.accounts;
    }

    static Account selected() {
        Snapshot s = state;
        return s == null || s.selected == null ? null : s.selected.account;
    }

    public static Object current() {
        Snapshot s = state;
        return s == null ? null : s.lease;
    }

    /**
     * Opaque local partition for owner-specific app-private stores. Not a permission, login
     * identity or a substitute for checking the original lease on each deferred operation.
     */
    public static String storageNamespace(Object lease) {
        Snapshot s = state;
        if (s == null || lease == null || s.lease != lease) return null;
        return GUEST.equals(s.owner) ? "g_" + installation : "p_" + s.owner;
    }

    public static Object selection() {
        Snapshot s = state;
        return s == null ? null : s.ticket;
    }

    public static boolean isCurrent(Object lease) { return lease != null && current() == lease; }

    public static boolean isGuest() {
        Snapshot s = state;
        return s != null && GUEST.equals(s.owner);
    }

    /** Transport state is never shared by adjacent selections or surviving a lock. */
    public static java.util.Map<String, String> transportHeaders() {
        Snapshot s = state;
        return s != null && s.lease != null && s.selected != null
                ? s.transport : new java.util.concurrent.ConcurrentHashMap<>();
    }

    private static boolean deviceKey(String key) {
        return "mello_general_v1".equals(key) || "mello_device_link_v1".equals(key);
    }

    /** Device-level safety preferences must be readable even before opening the picker. */
    public static synchronized String readDeviceSettings(String key) {
        if (state == null || !deviceKey(key)) return null;
        try { return disk.read("device", "setting." + key); }
        catch (IOException | RuntimeException failed) { failClosed(); return null; }
    }

    public static synchronized boolean writeDeviceSettings(Object lease, String key, String value) {
        if (!isCurrent(lease) || !deviceKey(key) || value == null) return false;
        if (!MelloProfileFiles.accepts(key, value)) return failClosed();
        try { disk.put("device", "setting." + key, value); return true; }
        catch (IOException | RuntimeException failed) { return failClosed(); }
    }

    public static synchronized String read(Object lease, String key) {
        if (!isCurrent(lease) || !MelloProfileFiles.accepts(key, null)) return null;
        try { return disk.read(state.owner, key); }
        catch (IOException | RuntimeException failed) { failClosed(); return null; }
    }

    /** Returns acceptance into the single-writer queue, NOT a filesystem durability guarantee. */
    public static synchronized boolean write(Object lease, String key, String value) {
        if (!isCurrent(lease)) return false;
        if (!MelloProfileFiles.accepts(key, value)) {
            if ("setting.mello_general_v1".equals(key)) return failClosed();
            return false;
        }
        try { disk.put(state.owner, key, value); return true; }
        catch (IOException | RuntimeException failed) { return failClosed(); }
    }

    public static boolean hasLock() {
        Snapshot s = state;
        return s != null && s.selected != null && s.selected.lock != null;
    }

    public static synchronized boolean lock() {
        if (!hasLock() || state.lease == null) return false;
        Snapshot before = state;
        if (!invalidateMusicOwner()) return failClosed();
        try { state = new Snapshot(before.owner, before.rows, false); return true; }
        catch (IOException | RuntimeException failed) { return failClosed(); }
    }

    private static byte[] verifier(String input, byte[] salt) throws GeneralSecurityException {
        PBEKeySpec spec = new PBEKeySpec(input.toCharArray(), salt, ROUNDS, VERIFIER_BYTES * 8);
        try { return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded(); }
        finally { spec.clearPassword(); }
    }

    public static boolean unlock(Object ticket, String input, boolean removeLock) {
        Snapshot s = state;
        if (s == null || ticket != s.ticket || input == null || input.isEmpty() ||
                s.selected == null || s.selected.lock == null) return false;
        byte[] stored = s.selected.lock;
        try {
            byte[] actual = verifier(input, Arrays.copyOf(stored, SALT_BYTES));
            if (!MessageDigest.isEqual(actual, Arrays.copyOfRange(stored, SALT_BYTES, stored.length))) return false;
            synchronized (MelloProfiles.class) {
                if (s != state) return false;
                if (removeLock) return updateLock(s, null);
                Snapshot next = new Snapshot(s.owner, s.rows, true);
                if (!invalidateMusicOwner()) return failClosed();
                state = next;
                return true;
            }
        } catch (GeneralSecurityException | IOException | RuntimeException failed) {
            return false;
        }
    }

    public static boolean protect(Object ticket, String input) {
        Snapshot s = state;
        if (s == null || ticket != s.ticket || input == null || input.isEmpty() ||
                s.selected == null || s.selected.lock != null || s.lease == null) return false;
        try {
            byte[] salt = new byte[SALT_BYTES];
            new SecureRandom().nextBytes(salt);
            byte[] encoded = Arrays.copyOf(salt, SALT_BYTES + VERIFIER_BYTES);
            System.arraycopy(verifier(input, salt), 0, encoded, SALT_BYTES, VERIFIER_BYTES);
            synchronized (MelloProfiles.class) {
                return s == state && updateLock(s, encoded);
            }
        } catch (GeneralSecurityException | RuntimeException failed) {
            return false;
        }
    }

    private static boolean updateLock(Snapshot s, byte[] lock) {
        List<Row> rows = new ArrayList<>(s.rows);
        rows.set(rows.indexOf(s.selected), new Row(s.owner, s.selected.account, lock));
        return commit(s.owner, rows, true);
    }
}
