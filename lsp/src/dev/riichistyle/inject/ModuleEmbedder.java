package dev.riichistyle.inject;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;

import com.android.apksig.ApkVerifier;

import org.json.JSONObject;
import org.lsposed.patch.ApkPatcher;
import org.lsposed.patch.PatchSpec;
import org.lsposed.patch.util.Logger;
import org.lsposed.patch.util.ManifestParser;

import java.io.*;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.util.*;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** LSPatch v1.2 embedding engine ported from the 雀魂 assistant module. */
final class ModuleEmbedder {
    private ModuleEmbedder() {}
    static final String TARGET_PACKAGE = ModuleInfo.TARGET_PACKAGE;
    private static final String CONFIG = "assets/lspatch/config.json";
    private static final String ORIGINAL = "assets/lspatch/origin.apk";
    private static final String MODULES = "assets/lspatch/modules/";
    private static final Pattern MODULE_NAME = Pattern.compile("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+\\.apk");
    private static final long MAX_EXTRACTED = 4L * 1024 * 1024 * 1024;
    private static final long MAX_MODULE_BYTES = 512L * 1024 * 1024;

    static final class Failure extends IOException {
        Failure(String message) { super(message); }
        Failure(String message, Throwable cause) { super(message, cause); }
    }

    static final class Inputs {
        final File original;
        final List<File> modules;
        Inputs(File original, List<File> modules) { this.original = original; this.modules = modules; }
    }

    interface Progress { void phase(String phase); }

    static void require(boolean ok, String message) throws IOException {
        if (!ok) throw new Failure(message);
    }

    static String ready(Context context) {
        try {
            require(org.lsposed.lspatch.share.LSPConfig.instance.VERSION_CODE == 487, "LSPatch 版本不匹配");
            for (String name : new String[]{"lspatch/loader.dex", "lspatch/metaloader.dex",
                    "lspatch-signing.p12", "public.xml", "lspatch/so/" + "arm64-v8a" + "/liblspatch.so",
                    "lspatch/so/armeabi-v7a/liblspatch.so", "lspatch/so/x86/liblspatch.so",
                    "lspatch/so/x86_64/liblspatch.so"}) {
                try (InputStream in = context.getAssets().open(name)) {
                    require(in.read() >= 0, "缺少嵌入资源: " + name);
                }
            }
            KeyStore store = KeyStore.getInstance("PKCS12");
            try (InputStream in = context.getAssets().open("lspatch-signing.p12")) {
                store.load(in, "123456".toCharArray());
            }
            require(store.getKey("key0", "123456".toCharArray()) != null, "嵌入签名证书不可用");
            Class.forName("org.lsposed.patch.ApkPatcher");
            return "LSPatch 1.2 已就绪";
        } catch (Throwable failure) {
            return "LSPatch 不可用: " + contextLabel(failure);
        }
    }

    static String contextLabel(Throwable failure) {
        String message = failure.getMessage();
        return message == null || message.isEmpty() ? failure.getClass().getSimpleName() : message;
    }

    static String inspect(Context context) {
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(TARGET_PACKAGE, 0);
            ApplicationInfo app = info.applicationInfo;
            File source = new File(app.sourceDir);
            List<String> modules = new ArrayList<String>();
            boolean patched = false;
            try (ZipFile zip = new ZipFile(source)) {
                Enumeration<? extends ZipEntry> entries = zip.entries();
                while (entries.hasMoreElements()) {
                    String name = entries.nextElement().getName();
                    if (name.equals(CONFIG)) patched = true;
                    if (name.startsWith(MODULES) && MODULE_NAME.matcher(name.substring(MODULES.length())).matches()) {
                        modules.add(name.substring(MODULES.length(), name.length() - 4));
                    }
                }
            }
            String state;
            if (patched && modules.contains(context.getPackageName())) state = "已嵌入当前模块";
            else if (patched && !modules.isEmpty()) state = "已嵌入其他模块";
            else if (patched) state = "已嵌入 LSPatch 框架";
            else state = "未嵌入";
            String split = app.splitSourceDirs != null && app.splitSourceDirs.length > 0 ? " · 分包" : "";
            return "一番街 " + (info.versionName == null ? "" : info.versionName) + " · " + state + split;
        } catch (PackageManager.NameNotFoundException missing) {
            return "未安装一番街";
        } catch (Throwable failure) {
            return "嵌入状态不可读: " + contextLabel(failure);
        }
    }

    static Inputs prepareInputs(File source, File module, File workspace) throws IOException {
        require(workspace.isDirectory(), "工作目录不可用");
        List<File> preserved = new ArrayList<File>();
        File original = source;
        for (int depth = 0; depth <= 4; depth++) {
            ZipFile zip = new ZipFile(original);
            try {
                if (zip.getEntry(CONFIG) == null) {
                    List<File> modules = new ArrayList<File>();
                    modules.add(module);
                    modules.addAll(preserved);
                    return new Inputs(original, modules);
                }
                if (depth == 4) throw new Failure("嵌入层数过深");
                String ownName = "dev.riichistyle.inject.apk";
                Enumeration<? extends ZipEntry> entries = zip.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry entry = entries.nextElement();
                    String name = entry.getName();
                    if (!name.startsWith(MODULES)) continue;
                    String simple = name.substring(MODULES.length());
                    if (!MODULE_NAME.matcher(simple).matches()) continue;
                    if (simple.equals(ownName)) continue;
                    boolean seen = false;
                    for (File f : preserved) if (f.getName().equals(simple)) { seen = true; break; }
                    if (seen) continue;
                    long size = entry.getSize();
                    require(size > 0 && size <= MAX_MODULE_BYTES, "内嵌模块大小异常");
                    File destination = new File(workspace, simple);
                    extract(zip.getInputStream(entry), destination, MAX_MODULE_BYTES);
                    preserved.add(destination);
                }
                ZipEntry origin = zip.getEntry(ORIGINAL);
                require(origin != null && origin.getSize() > 0 && origin.getSize() <= MAX_EXTRACTED, "原始 APK 缺失");
                File destination = new File(workspace, "original-" + depth + ".apk");
                extract(zip.getInputStream(origin), destination, MAX_EXTRACTED);
                original = destination;
            } finally {
                try { zip.close(); } catch (IOException ignored) { }
            }
        }
        throw new Failure("嵌入层数过深");
    }

    private static long extract(InputStream source, File destination, long limit) throws IOException {
        try (InputStream input = source; OutputStream output = new FileOutputStream(destination)) {
            byte[] buffer = new byte[1024 * 1024];
            long total = 0;
            while (true) {
                int count = input.read(buffer);
                if (count < 0) break;
                total += count;
                if (total > limit) throw new Failure("解压内容过大");
                output.write(buffer, 0, count);
            }
            return total;
        }
    }

    private static Set<String> abis(File file, boolean module) throws IOException {
        Set<String> out = new LinkedHashSet<String>();
        try (ZipFile zip = new ZipFile(file)) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                String name = entries.nextElement().getName();
                if (!name.startsWith("lib/") || !name.endsWith(".so")) continue;
                String[] parts = name.split("/");
                if (parts.length >= 3) out.add(parts[1]);
            }
        }
        return out;
    }

    static void checkAbi(File original, File module) throws IOException {
        Set<String> target = abis(original, false);
        Set<String> ours = abis(module, true);
        String selected = null;
        for (String abi : Build.SUPPORTED_ABIS) if (target.contains(abi)) { selected = abi; break; }
        if (!target.isEmpty() && (selected == null || !ours.contains(selected))) {
            throw new Failure("模块 ABI 与目标设备不匹配");
        }
    }

    static File patch(File original, List<File> modules, File outputDir, String expectedPackage,
                      Progress progress) throws IOException {
        if (!outputDir.isDirectory() && !outputDir.mkdirs()) throw new Failure("输出目录不可用");
        Logger logger = new Logger() {
            @Override public void d(String msg) { }
            @Override public void i(String msg) { }
            @Override public void e(String msg) { android.util.Log.w("RiichiEmbed", msg == null ? "" : msg); }
            @Override public void stage(Logger.Stage stage, int index, int total) {
                if (progress != null) progress.phase(stage == null ? "" : stage.name());
            }
        };
        try {
            PatchSpec spec = PatchSpec.builder()
                    .apk(original)
                    .modules(modules)
                    .outputDir(outputDir)
                    .useManager(false)
                    .injectDex(true)
                    .sigBypassLevel(2)
                    .build();
            List<File> files = new ApkPatcher(logger, spec).patch();
            if (files == null || files.size() != 1) throw new Failure("嵌入输出数量错误");
            File file = files.get(0);
            verify(file, original, modules, expectedPackage);
            return file;
        } catch (IOException failure) {
            throw failure;
        } catch (Throwable failure) {
            throw new Failure("嵌入失败: " + contextLabel(failure), failure);
        }
    }

    static void verify(File file, File original, List<File> modules, String expectedPackage) throws IOException {
        try (ZipFile zip = new ZipFile(file)) {
            ZipEntry manifest = zip.getEntry("AndroidManifest.xml");
            require(manifest != null, "生成文件缺少 Manifest");
            String packageName;
            try (InputStream in = zip.getInputStream(manifest)) {
                packageName = ManifestParser.parseManifestFile(in).packageName;
            }
            require(expectedPackage.equals(packageName), "生成文件包名不一致");
            ZipEntry config = zip.getEntry(CONFIG);
            require(config != null, "生成文件缺少嵌入配置");
            String json;
            try (InputStream in = zip.getInputStream(config)) {
                json = readText(in, 1024 * 1024);
            }
            JSONObject parsed = new JSONObject(json);
            require(!parsed.optBoolean("useManager") && parsed.optBoolean("injectDex")
                    && parsed.optInt("sigBypassLevel") == 2, "嵌入配置不匹配");
            ZipEntry origin = zip.getEntry(ORIGINAL);
            require(origin != null && origin.getSize() == original.length(), "原始 APK 记录不匹配");
            require(sha256(zip.getInputStream(origin)).equals(sha256(new FileInputStream(original))),
                    "原始 APK 摘要不匹配");
            for (File module : modules) {
                String name = moduleName(module);
                ZipEntry entry = zip.getEntry(MODULES + name + ".apk");
                require(entry != null && entry.getSize() == module.length(), "模块未写入");
                require(sha256(zip.getInputStream(entry)).equals(sha256(new FileInputStream(module))),
                        "模块摘要不匹配");
            }
        } catch (org.json.JSONException failure) {
            throw new Failure("嵌入配置格式错误", failure);
        }
        try {
            ApkVerifier.Result result = new ApkVerifier.Builder(file)
                    .setMinCheckedPlatformVersion(29).build().verify();
            require(result.isVerified(), "生成 APK 签名校验失败");
        } catch (IOException failure) {
            throw failure;
        } catch (Exception failure) {
            throw new Failure("生成 APK 签名校验失败", failure);
        }
    }

    private static String moduleName(File module) throws IOException {
        try (ZipFile zip = new ZipFile(module)) {
            ZipEntry manifest = zip.getEntry("AndroidManifest.xml");
            require(manifest != null, "模块缺少 Manifest");
            try (InputStream in = zip.getInputStream(manifest)) {
                return ManifestParser.parseManifestFile(in).packageName;
            }
        }
    }

    static String sha256(InputStream input) throws IOException {
        MessageDigest digest;
        try { digest = MessageDigest.getInstance("SHA-256"); }
        catch (Exception e) { throw new IOException(e); }
        try (InputStream in = input) {
            byte[] buffer = new byte[1024 * 1024];
            int count;
            while ((count = in.read(buffer)) > 0) digest.update(buffer, 0, count);
        }
        StringBuilder out = new StringBuilder();
        for (byte value : digest.digest()) out.append(String.format("%02x", value & 0xff));
        return out.toString();
    }

    private static String readText(InputStream in, int limit) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int count;
        while ((count = in.read(buffer)) > 0) {
            if (out.size() + count > limit) throw new Failure("文本过长");
            out.write(buffer, 0, count);
        }
        return new String(out.toByteArray(), "UTF-8");
    }
}
