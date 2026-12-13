package com.liskovsoft.youtubeapi.service.internal;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.zip.CRC32;

/**
 * A new app-private no-backup namespace. No SharedPreferences fallback, export or legacy import.
 * Accepted payloads are immutable strings. The writer can commit an already-authorised A snapshot
 * after a switch, but never looks up the new owner, mutable player, or active preference key.
 */
final class MelloProfileFiles {
    private static final java.util.regex.Pattern KEY = java.util.regex.Pattern.compile("[A-Za-z0-9_.-]{1,140}");
    private static final int MAX_BYTES = 8 * 1024 * 1024;
    private static final int MAGIC = 0x4D4C4F31; // MLO1
    private static final Executor WRITER = Executors.newSingleThreadExecutor(job -> {
        Thread t = new Thread(job, "Mello-profile-storage");
        t.setDaemon(true);
        return t;
    });
    private final File root;
    private final File catalog;
    private final Map<File, Pending> pending = new HashMap<>();
    private volatile boolean healthy = true;

    private static final class Pending {
        final String value;
        Pending(String value) { this.value = value; }
    }

    MelloProfileFiles(File noBackup) throws IOException {
        if (noBackup == null || !noBackup.isDirectory()) throw new IOException("Unavailable private storage");
        root = new File(noBackup, "mello-local-v1");
        catalog = new File(root, "catalog");
        if (!root.mkdir() && (!root.isDirectory() || !catalog.isFile())) {
            // Never silently regenerate a missing or damaged identity catalogue.
            throw new IOException("Missing profile catalogue");
        }
    }

    boolean healthy() { return healthy; }

    byte[] catalog() throws IOException { return catalog.exists() ? load(catalog) : null; }
    void saveCatalog(byte[] data) throws IOException { replace(catalog, data); }

    static boolean accepts(String key, String value) {
        if (key == null || !KEY.matcher(key).matches()) return false;
        if (value == null || value.length() <= MAX_BYTES / 3) return true;
        return value.length() <= MAX_BYTES && value.getBytes(StandardCharsets.UTF_8).length <= MAX_BYTES;
    }

    private File file(String owner, String key) {
        return new File(root, owner + "." + key + ".value");
    }

    synchronized String read(String owner, String key) throws IOException {
        if (!healthy) throw new IOException("Failed storage");
        File file = file(owner, key);
        Pending value = pending.get(file);
        if (value != null) return value.value;
        if (!file.exists()) return null;
        return new String(load(file), StandardCharsets.UTF_8);
    }

    synchronized void put(String owner, String key, String value) throws IOException {
        if (!healthy || (value != null && value.length() > MAX_BYTES)) throw new IOException("Rejected state");
        File file = file(owner, key);
        // Restrictive settings changes cannot be deferred behind the history writer: a quick
        // account switch followed by process death must not silently undo an opt-out or lock.
        if ("setting.mello_general_v1".equals(key) || "setting.mello_device_link_v1".equals(key)) {
            if (value == null) Files.deleteIfExists(file.toPath());
            else replace(file, value.getBytes(StandardCharsets.UTF_8));
            return;
        }
        Pending update = new Pending(value);
        if (pending.put(file, update) == null) WRITER.execute(() -> drain(file));
    }

    private void drain(File file) {
        try {
            while (true) {
                final Pending update;
                synchronized (this) {
                    update = pending.get(file);
                    if (update == null || !healthy) return;
                }
                if (update.value == null) Files.deleteIfExists(file.toPath());
                else replace(file, update.value.getBytes(StandardCharsets.UTF_8));
                synchronized (this) {
                    if (pending.get(file) == update) {
                        pending.remove(file);
                        return;
                    }
                }
            }
        } catch (IOException | RuntimeException failed) {
            healthy = false;
            synchronized (this) { pending.clear(); }
            MelloProfiles.seal(this);
        }
    }

    private static byte[] load(File file) throws IOException {
        try (DataInputStream in = new DataInputStream(new FileInputStream(file))) {
            if (in.readInt() != MAGIC) throw new IOException("Unknown file");
            int count = in.readInt();
            if (count < 0 || count > MAX_BYTES || file.length() != count + 12L) {
                throw new IOException("Invalid file length");
            }
            byte[] data = new byte[count];
            in.readFully(data);
            CRC32 crc = new CRC32();
            crc.update(data);
            if (in.readInt() != (int) crc.getValue() || in.read() != -1) {
                throw new IOException("Invalid file checksum");
            }
            return data;
        }
    }

    private static void replace(File file, byte[] data) throws IOException {
        if (data.length > MAX_BYTES) throw new IOException("State too large");
        File temp = new File(file.getParentFile(), file.getName() + ".next");
        try {
            CRC32 crc = new CRC32();
            crc.update(data);
            try (FileOutputStream stream = new FileOutputStream(temp);
                 DataOutputStream out = new DataOutputStream(stream)) {
                out.writeInt(MAGIC);
                out.writeInt(data.length);
                out.write(data);
                out.writeInt((int) crc.getValue());
                out.flush();
                stream.getFD().sync();
            }
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            if (temp.exists()) Files.deleteIfExists(temp.toPath());
        }
    }
}
