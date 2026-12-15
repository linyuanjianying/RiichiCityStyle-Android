package dev.riichistyle.inject;

import android.app.Application;
import android.content.Context;
import android.os.Build;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.IXposedHookZygoteInit;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * LSPosed / LSPatch entry point.
 *
 * The module activates inside the 麻雀一番街 (com.riichicity.happywoods) process.
 * It hooks Application.attach to obtain the Application context safely, loads
 * the native bridge (libriichiinject.so), and waits for the Unity / Lua runtime
 * to map before installing inline hooks on Lua chunk loading and Unity
 * TextAsset script getters. Nothing on disk is modified and nothing is sent to
 * the game server.
 */
public final class ModuleEntry implements IXposedHookZygoteInit, IXposedHookLoadPackage {

    public static final String TARGET_PACKAGE = ModuleInfo.TARGET_PACKAGE;
    public static final String TAG = "RiichiInject";
    public static final String MODULE_VERSION = ModuleInfo.MODULE_VERSION;
    private static final String PAYLOAD_ASSET = "assets/local_cosmetics.lua";
    private static final String NATIVE_LIB = "riichiinject";

    private static volatile String sModulePath;
    private static final AtomicBoolean sAttachHooked = new AtomicBoolean(false);
    private static final AtomicBoolean sWorkerStarted = new AtomicBoolean(false);

    @Override
    public void initZygote(StartupParam startupParam) {
        if (startupParam != null && startupParam.modulePath != null) {
            sModulePath = startupParam.modulePath;
            log("initZygote module=" + sModulePath);
        }
    }

    @Override
    public void handleLoadPackage(final XC_LoadPackage.LoadPackageParam lpparam) {
        if (lpparam == null || !TARGET_PACKAGE.equals(lpparam.packageName)) {
            return;
        }
        if (lpparam.processName != null && !TARGET_PACKAGE.equals(lpparam.processName)) {
            return;
        }
        log("handleLoadPackage package=" + lpparam.packageName + " process=" + lpparam.processName);
        installApplicationHook();
    }

    private static void installApplicationHook() {
        if (!sAttachHooked.compareAndSet(false, true)) {
            return;
        }
        try {
            XposedHelpers.findAndHookMethod(
                Application.class,
                "attach",
                Context.class,
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (param.hasThrowable()) return;
                        Object self = param.thisObject;
                        if (!(self instanceof Application)) return;
                        Application app = (Application) self;
                        if (!TARGET_PACKAGE.equals(app.getPackageName())) return;
                        if (Build.VERSION.SDK_INT >= 28
                                && !TARGET_PACKAGE.equals(Application.getProcessName())) {
                            return;
                        }
                        try {
                            app.registerActivityLifecycleCallbacks(new TableWindow(resolveModulePath()));
                        } catch (RuntimeException | LinkageError error) {
                            logError("table controls unavailable", error);
                        }
                        try {
                            startWorker(app);
                            log("native worker requested");
                        } catch (RuntimeException | LinkageError error) {
                            logError("native worker start failed", error);
                        }
                    }
                }
            );
            log("Application.attach hook installed");
        } catch (Throwable t) {
            logError("failed to hook Application.attach", t);
        }
    }

    private static void startWorker(final Application app) {
        if (!sWorkerStarted.compareAndSet(false, true)) {
            return;
        }
        final String modulePath = resolveModulePath();
        Thread worker = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    inject(app, modulePath);
                } catch (Throwable t) {
                    logError("background injection worker failed", t);
                }
            }
        }, "riichi-inject-worker");
        worker.setDaemon(true);
        worker.start();
    }

    private static String resolveModulePath() {
        if (sModulePath != null && !sModulePath.isEmpty()) {
            return sModulePath;
        }
        try {
            java.security.CodeSource cs = ModuleEntry.class.getProtectionDomain().getCodeSource();
            if (cs != null && cs.getLocation() != null) {
                return new File(cs.getLocation().toURI()).getAbsolutePath();
            }
        } catch (Throwable ignored) {
        }
        // Fallback: inspect /proc/self/maps for our APK path
        RandomAccessFile raf = null;
        try {
            raf = new RandomAccessFile("/proc/self/maps", "r");
            String line;
            while ((line = raf.readLine()) != null) {
                if (line.contains("dev.riichistyle.inject") && line.endsWith(".apk")) {
                    int idx = line.indexOf('/');
                    if (idx >= 0) {
                        return line.substring(idx).trim();
                    }
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (raf != null) {
                try { raf.close(); } catch (Throwable ignored) { }
            }
        }
        return null;
    }

    private static void inject(Application app, String modulePath) throws Exception {
        String payload = readPayload(modulePath);
        if (payload == null || payload.isEmpty()) {
            log("payload asset missing");
            return;
        }
        log("payload loaded: " + payload.length() + " chars");

        if (!loadNativeBridge(app, modulePath)) {
            log("unable to load libriichiinject.so");
            return;
        }
        try {
            log("native self-check: " + nativeSelfCheck());
        } catch (Throwable ignored) {
        }

        // Poll until libil2cpp.so or Lua runtime is mapped. Wait until the mapping
        // has been stable for a few seconds so IL2CPP metadata registration is no
        // longer racing our TextAsset method lookup.
        final long deadline = System.currentTimeMillis() + 90_000L;
        long mappedSince = 0L;
        while (System.currentTimeMillis() < deadline) {
            if (runtimeLibraryMapped()) {
                long now = System.currentTimeMillis();
                if (mappedSince == 0L) mappedSince = now;
                if (now - mappedSince >= 2_500L) {
                    int r = nativeInstall(payload);
                    if (r == 0) {
                        Thread.sleep(1_200L);
                        nativeInstall(payload);
                        log("injection active: " + nativeSelfCheck());
                        return;
                    }
                }
            } else {
                mappedSince = 0L;
            }
            Thread.sleep(200L);
        }
        log("timed out waiting for Unity/Lua runtime");
    }

    private static boolean loadNativeBridge(Application app, String modulePath) {
        try {
            System.loadLibrary(NATIVE_LIB);
            log("loaded native bridge via System.loadLibrary");
            return true;
        } catch (Throwable ignored) {
        }
        if (modulePath == null) {
            return false;
        }
        try {
            File lib = extractNativeLib(modulePath, app);
            if (lib != null) {
                System.load(lib.getAbsolutePath());
                log("loaded native bridge via extracted file: " + lib.getAbsolutePath());
                return true;
            }
        } catch (Throwable t) {
            logError("extractNativeLib failed", t);
        }
        return false;
    }

    private static boolean runtimeLibraryMapped() {
        RandomAccessFile raf = null;
        try {
            raf = new RandomAccessFile("/proc/self/maps", "r");
            String line;
            while ((line = raf.readLine()) != null) {
                if (line.contains("libil2cpp.so") || line.contains("libtolua.so")
                        || line.contains("libxlua.so") || line.contains("liblua")) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (raf != null) {
                try { raf.close(); } catch (Throwable ignored) { }
            }
        }
        return false;
    }

    private static File extractNativeLib(String modulePath, Application app) throws Exception {
        ZipFile zip = new ZipFile(modulePath);
        try {
            String abi = preferredAbi();
            String entryName = "lib/" + abi + "/lib" + NATIVE_LIB + ".so";
            ZipEntry entry = zip.getEntry(entryName);
            if (entry == null) {
                log("missing zip entry " + entryName);
                return null;
            }
            File dir = app.getCodeCacheDir();
            if (dir == null) {
                dir = app.getCacheDir();
            }
            if (dir == null) {
                return null;
            }
            File out = new File(dir, "lib" + NATIVE_LIB + "-" + abi + ".so");
            InputStream in = zip.getInputStream(entry);
            FileOutputStream fos = new FileOutputStream(out);
            try {
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) {
                    fos.write(buf, 0, n);
                }
                fos.getFD().sync();
            } finally {
                try { fos.close(); } catch (Throwable ignored) { }
                try { in.close(); } catch (Throwable ignored) { }
            }
            out.setReadable(true, false);
            out.setExecutable(true, false);
            return out;
        } finally {
            try { zip.close(); } catch (Throwable ignored) { }
        }
    }

    private static String preferredAbi() {
        if (Build.SUPPORTED_ABIS != null) {
            for (String abi : Build.SUPPORTED_ABIS) {
                if ("arm64-v8a".equals(abi)) {
                    return abi;
                }
            }
        }
        return "arm64-v8a";
    }

    private static String readPayload(String modulePath) throws Exception {
        if (modulePath != null) {
            ZipFile zip = new ZipFile(modulePath);
            try {
                ZipEntry entry = zip.getEntry(PAYLOAD_ASSET);
                if (entry != null) {
                    InputStream in = zip.getInputStream(entry);
                    try {
                        return readAllUtf8(in);
                    } finally {
                        try { in.close(); } catch (Throwable ignored) { }
                    }
                }
            } finally {
                try { zip.close(); } catch (Throwable ignored) { }
            }
        }
        InputStream clStream = ModuleEntry.class.getClassLoader().getResourceAsStream(PAYLOAD_ASSET);
        if (clStream != null) {
            try {
                return readAllUtf8(clStream);
            } finally {
                try { clStream.close(); } catch (Throwable ignored) { }
            }
        }
        return null;
    }

    private static String readAllUtf8(InputStream in) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream(24 * 1024);
        byte[] buf = new byte[16 * 1024];
        int n;
        while ((n = in.read(buf)) > 0) {
            bos.write(buf, 0, n);
        }
        return new String(bos.toByteArray(), "UTF-8");
    }

    private static void log(String message) {
        Log.i(TAG, message);
        try {
            XposedBridge.log(TAG + ": " + message);
        } catch (Throwable ignored) {
        }
    }

    private static void logError(String message, Throwable t) {
        Log.e(TAG, message, t);
        try {
            XposedBridge.log(TAG + ": " + message);
            if (t != null) XposedBridge.log(t);
        } catch (Throwable ignored) {
        }
    }

    static native int nativeInstall(String payload);
    static native String nativeSelfCheck();
}
