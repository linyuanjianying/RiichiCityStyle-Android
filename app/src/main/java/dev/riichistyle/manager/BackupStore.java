package dev.riichistyle.manager;

import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;

/** Per-document, immutable backups. All operations run on one worker. */
final class BackupStore {
    private final Path root;
    BackupStore(Path root) { this.root = root; }

    static final class Entry {
        final Path dir;
        final String source, name, version, sha;
        final long size, time;
        Entry(Path dir, String source, String name, String version, String sha, long size, long time) {
            this.dir = dir; this.source = source; this.name = name; this.version = version;
            this.sha = sha; this.size = size; this.time = time;
        }
        Path data() { return dir.resolve("original"); }
    }

    static final class Fingerprint {
        final String sha;
        final long size;
        Fingerprint(String sha, long size) { this.sha = sha; this.size = size; }
    }

    static Fingerprint inspect(InputStream stream, OutputStream out) throws IOException {
        if (stream == null) throw new IOException("无法打开源文件");
        MessageDigest md;
        try { md = MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException ex) { throw new AssertionError(ex); }
        byte[] buf = new byte[65536];
        long size = 0;
        int n;
        while ((n = stream.read(buf)) != -1) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
            if (n == 0) continue;
            md.update(buf, 0, n);
            if (out != null) out.write(buf, 0, n);
            size += n;
        }
        if (size == 0) throw new IOException("文件为空，未保存");
        StringBuilder hex = new StringBuilder(64);
        for (byte b : md.digest()) hex.append(Character.forDigit((b >>> 4) & 15, 16)).append(Character.forDigit(b & 15, 16));
        return new Fingerprint(hex.toString(), size);
    }

    private static Entry read(Path dir) throws IOException {
        try (DataInputStream m = new DataInputStream(Files.newInputStream(dir.resolve("record")))) {
            if (m.readInt() != 0x52435301) throw new IOException("备份格式未知");
            Entry e = new Entry(dir, m.readUTF(), m.readUTF(), m.readUTF(), m.readUTF(), m.readLong(), m.readLong());
            if (!e.sha.matches("[0-9a-f]{64}") || e.size <= 0 || m.read() != -1) throw new IOException("备份记录损坏");
            return e;
        }
    }

    List<Entry> list() throws IOException {
        Files.createDirectories(root);
        ArrayList<Entry> all = new ArrayList<>();
        try (DirectoryStream<Path> items = Files.newDirectoryStream(root, "copy-*")) {
            for (Path dir : items) {
                try { all.add(read(dir)); }
                catch (IOException ex) { /* A bad record must not hide unrelated backups. */ }
            }
        }
        all.sort((a,b) -> Long.compare(b.time, a.time));
        return all;
    }

    static boolean same(Entry entry, String source, Fingerprint current) {
        return entry.source.equals(source) && current.sha.equals(entry.sha) && current.size == entry.size;
    }

    static void verify(Entry entry) throws IOException {
        try (InputStream in = Files.newInputStream(entry.data())) {
            if (!same(entry, entry.source, inspect(in, null))) throw new IOException("校验失败，备份内容已变化");
        }
    }

    synchronized Entry save(InputStream input, String source, String name, String version, Fingerprint expected) throws IOException {
        Files.createDirectories(root);
        Path stage = Files.createTempDirectory(root, "pending-");
        boolean stored = false;
        try {
            Fingerprint actual;
            try (FileOutputStream out = new FileOutputStream(stage.resolve("original").toFile())) {
                actual = inspect(input, out);
                out.getFD().sync();
            }
            if (!expected.sha.equals(actual.sha) || expected.size != actual.size)
                throw new IOException("源文件已变化，请重新查看状态");
            for (Entry old : list()) {
                if (same(old, source, actual)) {
                    try { verify(old); return old; }
                    catch (IOException damaged) { /* Preserve damaged backup, write a new one. */ }
                }
            }
            try (DataOutputStream meta = new DataOutputStream(Files.newOutputStream(stage.resolve("record")))) {
                meta.writeInt(0x52435301);
                meta.writeUTF(source); meta.writeUTF(name); meta.writeUTF(version); meta.writeUTF(actual.sha);
                meta.writeLong(actual.size); meta.writeLong(System.currentTimeMillis());
            }
            verify(read(stage));
            Path dest = root.resolve("copy-" + UUID.randomUUID());
            Files.move(stage, dest, StandardCopyOption.ATOMIC_MOVE);
            stored = true;
            return read(dest);
        } finally {
            if (!stored) {
                Files.deleteIfExists(stage.resolve("record"));
                Files.deleteIfExists(stage.resolve("original"));
                Files.deleteIfExists(stage);
            }
        }
    }

    interface Destination { OutputStream create() throws IOException; }
    static void restore(Entry entry, String destination, Destination target) throws IOException {
        if (entry.source.equals(destination)) throw new IOException("请另选新文件，不能覆盖源文件");
        verify(entry);
        try (InputStream in = Files.newInputStream(entry.data()); OutputStream out = target.create()) {
            if (out == null) throw new IOException("无法创建目标文件");
            if (!same(entry, entry.source, inspect(in, out))) throw new IOException("导出过程中备份发生变化");
        }
    }
}
