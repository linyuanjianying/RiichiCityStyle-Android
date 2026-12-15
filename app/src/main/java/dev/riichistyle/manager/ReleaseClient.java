package dev.riichistyle.manager;

import android.content.Context;
import android.content.pm.*;
import android.os.Build;
import android.os.SystemClock;
import org.json.*;
import java.io.*;
import java.net.*;
import java.security.MessageDigest;
import java.util.*;
import static dev.riichistyle.manager.ReleaseInfo.require;

final class ReleaseClient {
    volatile boolean cancelled;
    private volatile HttpURLConnection active;
    private long deadline;

    void cancel() {
        cancelled = true;
        HttpURLConnection c = active;
        if (c != null) new Thread(c::disconnect).start();
    }

    private void check() throws IOException {
        if (cancelled || SystemClock.elapsedRealtime() > deadline) throw new IOException("已取消或超时");
    }

    interface Progress { void update(int percent); }

    private long fetch(ReleaseInfo apk, String proxy, OutputStream out, boolean probe, Progress progress) throws Exception {
        boolean api = apk == null;
        long limit = api ? 1048576 : probe ? Math.min(262144, apk.size) : apk.size;
        deadline = SystemClock.elapsedRealtime() + (api || probe ? 30000 : 900000);
        URI url = URI.create(api ? ReleaseInfo.API : proxy + apk.url);
        for (int redirect = 0; redirect <= 5; redirect++) {
            check();
            if (!api) ReleaseInfo.route(url, proxy);
            HttpURLConnection c = (HttpURLConnection) url.toURL().openConnection();
            active = c;
            try {
                c.setConnectTimeout(10000);
                c.setReadTimeout(15000);
                c.setUseCaches(false);
                c.setInstanceFollowRedirects(false);
                c.setRequestProperty("User-Agent", "RiichiCityStyle-Android");
                c.setRequestProperty("Accept-Encoding", "identity");
                if (probe) c.setRequestProperty("Range", "bytes=0-" + (limit - 1));
                int status = c.getResponseCode();
                if (api && status == 404) throw new IOException("暂未找到可访问的正式发布，无法更新");
                if (!api && (status == 301 || status == 302 || status == 303 || status == 307 || status == 308)) {
                    url = url.resolve(c.getHeaderField("Location"));
                    continue;
                }
                require(status == 200 || (probe && status == 206), "GitHub 或加速服务 HTTP " + status);
                MessageDigest hash = MessageDigest.getInstance("SHA-256");
                long count = 0;
                int last = -1;
                try (InputStream in = c.getInputStream()) {
                    byte[] buf = new byte[32768];
                    while (true) {
                        check();
                        int n = in.read(buf, 0, (int)Math.min(buf.length, limit - count + (probe ? 0 : 1)));
                        if (n < 0) break;
                        count += n;
                        require(count <= limit, "响应超过大小限制");
                        if (probe) {
                            if (count == limit) return count;
                            continue;
                        }
                        out.write(buf, 0, n);
                        hash.update(buf, 0, n);
                        int percent = (int)(100 * count / limit);
                        if (progress != null && percent != last) progress.update(last = percent);
                    }
                }
                require(!probe, "测速响应过短");
                if (!api) apk.verify(count, hash);
                return count;
            } finally {
                active = null;
                c.disconnect();
            }
        }
        throw new IOException("重定向次数过多");
    }

    ReleaseInfo latest() throws Exception {
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        fetch(null, "", data, false, null);
        JSONObject release = new JSONObject(data.toString("UTF-8"));
        require(!release.getBoolean("draft") && !release.getBoolean("prerelease"), "未找到正式发布");
        String tag = release.getString("tag_name");
        boolean universal = !Arrays.asList(Build.SUPPORTED_ABIS).contains("arm64-v8a");
        String name = ReleaseInfo.asset(tag,universal);
        JSONArray assets = release.getJSONArray("assets");
        for (int i = 0; i < assets.length(); i++) {
            JSONObject a = assets.getJSONObject(i);
            if (name.equals(a.getString("name")) && "uploaded".equals(a.getString("state")))
                return new ReleaseInfo(tag, a.getString("browser_download_url"), a.getLong("size"), a.optString("digest"), universal);
        }
        throw new IOException("正式发布中没有对应管理器 APK，无法更新");
    }

    long speed(ReleaseInfo info, String prefix) throws Exception {
        long start = SystemClock.elapsedRealtime();
        long bytes = fetch(info, prefix, null, true, null);
        return bytes * 1000 / 1024 / Math.max(1, SystemClock.elapsedRealtime() - start);
    }

    private static long code(PackageInfo p) {
        return Build.VERSION.SDK_INT >= 28 ? p.getLongVersionCode() : p.versionCode;
    }
    static long installed(Context c) throws Exception {
        return code(c.getPackageManager().getPackageInfo(c.getPackageName(), 0));
    }
    private static Set<Signature> signers(PackageInfo p) {
        Signature[] signatures = Build.VERSION.SDK_INT >= 28 ?
                (p.signingInfo == null ? null : p.signingInfo.getApkContentsSigners()) : p.signatures;
        require(signatures != null && signatures.length > 0, "无法读取签名");
        return new HashSet<>(Arrays.asList(signatures));
    }

    private static File cacheFile(Context c) {
        File dir = c.getCacheDir();
        File[] files = dir.listFiles();
        if (files != null) for (File old : files)
            if (old.getName().matches("release-[0-9a-f-]{36}\\.apk") && System.currentTimeMillis() - old.lastModified() > 86400000L) old.delete();
        return new File(dir, "release-" + UUID.randomUUID() + ".apk");
    }

    private String validate(Context c, File f, ReleaseInfo expected) throws Exception {
        check();
        PackageManager pm = c.getPackageManager();
        int flags = Build.VERSION.SDK_INT >= 28 ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
        PackageInfo local = pm.getPackageInfo(c.getPackageName(), flags);
        PackageInfo apk = pm.getPackageArchiveInfo(f.getPath(), flags);
        require(apk != null && "dev.riichistyle.manager".equals(apk.packageName) && local.packageName.equals(apk.packageName), "APK 无效或包名不符");
        ReleaseInfo.checkUpgrade(apk.versionName, code(apk), code(local));
        if (expected != null) require(code(apk) == expected.code && expected.version.equals(apk.versionName), "版本与发布信息不符");
        require(signers(apk).equals(signers(local)), "管理器签名不同");
        check();
        return apk.versionName;
    }

    static final class DigestMismatch extends IOException {
        DigestMismatch(IllegalArgumentException cause) { super("本地摘要不匹配", cause); }
    }

    static final class LocalUpdate {
        final File file;
        final String version, digest;
        final boolean digestMatched;
        LocalUpdate(File file, String version, String digest, boolean digestMatched) {
            this.file = file;
            this.version = version;
            this.digest = digest;
            this.digestMatched = digestMatched;
        }
    }

    LocalUpdate importUpdate(Context c, android.net.Uri uri, String expectedDigest) throws Exception {
        require(uri != null && "content".equals(uri.getScheme()) && uri.getAuthority() != null, "请选择一个 APK 文档");
        deadline = SystemClock.elapsedRealtime() + 300000L;
        check();
        File f = cacheFile(c);
        boolean keep = false;
        try {
            String digest;
            try (InputStream in = c.getContentResolver().openInputStream(uri);
                 FileOutputStream out = new FileOutputStream(f)) {
                require(in != null, "无法读取安装包");
                digest = ReleaseInfo.copyApk(in, out, this::check);
                out.getFD().sync();
            }
            String version=validate(c,f,null);
            final boolean digestMatched;
            try {
                digestMatched=ReleaseInfo.verifyLocalDigest(expectedDigest,version,digest);
            } catch (IllegalArgumentException invalid) {
                throw new DigestMismatch(invalid);
            }
            LocalUpdate result = new LocalUpdate(f, version, digest, digestMatched);
            check();
            keep = true;
            return result;
        } finally {
            if (!keep) f.delete();
        }
    }

    static final class Download {
        final File file;
        final String route;
        Download(File file,String route){this.file=file;this.route=route;}
    }

    Download download(Context c, ReleaseInfo info, String prefix, Progress progress) throws Exception {
        File f = cacheFile(c);
        try {
            try (OutputStream out = new FileOutputStream(f)) { fetch(info, prefix, out, false, progress); }
            catch (IOException | IllegalArgumentException failure) {
                if (prefix.isEmpty() || cancelled) throw failure;
                prefix = "";
                try (OutputStream out = new FileOutputStream(f)) { fetch(info, "", out, false, progress); }
            }
            validate(c, f, info);
            return new Download(f,prefix);
        } catch (Exception e) {
            f.delete();
            throw e;
        }
    }
}
