package dev.riichistyle.manager;

import java.io.*;
import java.net.URI;
import java.security.MessageDigest;

public class ReleaseTest {
    static void reject(Runnable r) {
        try { r.run(); } catch (IllegalArgumentException expected) { return; }
        throw new AssertionError();
    }
    private static void localUpdate() throws Exception {
        String version = "0.1.3-android.25";
        ReleaseInfo.checkUpgrade(version, 25, 24);
        reject(() -> ReleaseInfo.checkUpgrade(null, 25, 24));
        reject(() -> ReleaseInfo.checkUpgrade("v" + version, 25, 24));
        reject(() -> ReleaseInfo.checkUpgrade(version, 25, 25));
        reject(() -> ReleaseInfo.checkUpgrade(version, 25, 26));
        reject(() -> ReleaseInfo.checkUpgrade(version, 26, 24));
        byte[] abc = {97,98,99};
        ByteArrayOutputStream target = new ByteArrayOutputStream();
        String digest = ReleaseInfo.copyApk(new ByteArrayInputStream(abc), target, () -> {});
        if (!digest.equals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
                || !java.util.Arrays.equals(abc, target.toByteArray())) throw new AssertionError();
        String arm = ReleaseInfo.asset(version), universal = ReleaseInfo.asset(version,true);
        String sourceName = "RiichiCityStyle-" + version + "-manager-source.zip";
        String other = digest.substring(0,63) + "0";
        String list = other + "  " + arm + "\r\n" + digest + " *" + universal + "\r\n" + other + "  " + sourceName + "\r\n";
        // Match the three LF-terminated records written by tests/verify_manager.py.
        String sourceDigest = digest.substring(0,63) + "1";
        String exported = digest + "  " + arm + "\n" + other + "  " + universal + "\n"
                + sourceDigest + "  " + sourceName + "\n";
        if (!ReleaseInfo.verifyLocalDigest(exported,version,digest)
                || !ReleaseInfo.verifyLocalDigest(exported,version,other))
            throw new AssertionError("release manifest must accept either APK");
        reject(() -> ReleaseInfo.verifyLocalDigest(exported,version,sourceDigest));
        reject(() -> ReleaseInfo.verifyLocalDigest(exported + sourceDigest + "  " + sourceName + "\n",version,digest));
        if (ReleaseInfo.verifyLocalDigest("",version,digest)) throw new AssertionError();
        for (String valid : new String[]{digest, "sha256:" + digest.toUpperCase(java.util.Locale.ROOT),
                " " + digest + "\n", digest + "  " + arm, list})
            if (!ReleaseInfo.verifyLocalDigest(valid,version,digest)) throw new AssertionError();
        StringBuilder boundary=new StringBuilder(digest);
        while(boundary.length()<ReleaseInfo.MAX_DIGEST_INPUT)boundary.append(' ');
        if(!ReleaseInfo.verifyLocalDigest(boundary.toString(),version,digest))throw new AssertionError("4096-character digest");
        if(!ReleaseInfo.matchesLocalSnapshot("","",4,4)
                || ReleaseInfo.matchesLocalSnapshot("digest","other",4,4)
                || ReleaseInfo.matchesLocalSnapshot("digest","digest",4,6)
                || ReleaseInfo.matchesLocalSnapshot(new String(new char[4097]),new String(new char[4097]),4,4)
                || ReleaseInfo.matchesLocalSnapshot(null,"",4,4))throw new AssertionError("digest snapshot");
        for (String invalid : new String[]{null," ",other,digest + "0",digest.substring(1),digest + "\0",
                digest + "  " + sourceName, list + digest + "  " + arm, list.replace(version,"0.1.3-android.24"),
                list.replace(digest,other),list + "bogus",digest + "  ../" + arm,new String(new char[4097])})
            reject(() -> ReleaseInfo.verifyLocalDigest(invalid,version,digest));
        target.reset();
        try {
            ReleaseInfo.copyApk(new ByteArrayInputStream(new byte[0]), target, () -> {});
            throw new AssertionError("empty input");
        } catch (IllegalArgumentException expected) { }
        int[] checks = {0};
        try {
            ReleaseInfo.copyApk(new ByteArrayInputStream(abc), target, () -> {
                if (++checks[0] == 2) throw new InterruptedIOException();
            });
            throw new AssertionError("cancelled after read");
        } catch (InterruptedIOException expected) { }
        if (target.size() != 0) throw new AssertionError("write after cancellation");
        if (ReleaseInfo.MAX_APK != 256 * 1024 * 1024) throw new AssertionError();
        for (int extra = 0; extra <= 1; extra++) {
            final int length = ReleaseInfo.MAX_APK + extra;
            InputStream apkStream = new InputStream() {
                int remaining = length;
                public int read() { throw new AssertionError("expected bulk reads"); }
                public int read(byte[] block, int offset, int requested) {
                    if (remaining == 0) return -1;
                    int n = Math.min(requested, remaining);
                    remaining -= n;
                    return n; // buffer is initially zero and never modified
                }
            };
            final int[] written = {0};
            OutputStream sink = new OutputStream() {
                public void write(int value) { throw new AssertionError("expected bulk writes"); }
                public void write(byte[] block, int offset, int count) { written[0] += count; }
            };
            try {
                ReleaseInfo.copyApk(apkStream, sink, () -> {});
                if (extra != 0) throw new AssertionError("oversize input accepted");
            } catch (IllegalArgumentException expected) {
                if (extra == 0) throw expected;
            }
            if (written[0] != ReleaseInfo.MAX_APK) throw new AssertionError("wrong size");
        }
    }
    public static void main(String[] args) throws Exception {
        localUpdate();
        String tag = "v0.1.3-android.5";
        String url = "https://github.com/linyuanjianying/RiichiCityStyle-Android/releases/download/" + tag + "/RiichiCityStyle-0.1.3-android.5.apk";
        String sha = "sha256:ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";
        ReleaseInfo r = new ReleaseInfo(tag, url, 3, sha);
        String universal = url.replace(".apk", "-universal.apk");
        new ReleaseInfo(tag, universal, 3, sha, true);
        reject(() -> new ReleaseInfo(tag, url, 3, sha, true));
        reject(() -> new ReleaseInfo(tag, universal, 3, sha, false));
        if (r.code != 5 || !r.version.equals(tag.substring(1))) throw new AssertionError();
        MessageDigest hash = MessageDigest.getInstance("SHA-256");
        hash.update(new byte[]{97,98,99});
        r.verify(3, hash);
        reject(() -> r.verify(3, hash));
        reject(() -> r.verify(2, hash));
        reject(() -> new ReleaseInfo(tag, url, 3, null));
        reject(() -> new ReleaseInfo(tag, url + ".zip", 3, sha));
        reject(() -> ReleaseInfo.version(tag + "-beta"));
        reject(() -> ReleaseInfo.prefix("https://user@example.org"));
        reject(() -> ReleaseInfo.route(URI.create("http://github.com"), ""));
        reject(() -> ReleaseInfo.route(URI.create("https://github.com.evil.org"), ""));
        String p = ReleaseInfo.prefix("https://example.org");
        ReleaseInfo.route(URI.create(p + url), p);
        ReleaseInfo.route(URI.create(url), "");
        System.out.println("ReleaseTest OK");
    }
}
