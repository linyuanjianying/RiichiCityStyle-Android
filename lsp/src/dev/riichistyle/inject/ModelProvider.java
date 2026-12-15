package dev.riichistyle.inject;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.Process;

import java.io.File;
import java.io.FileNotFoundException;

import dev.riichistyle.manager.ModelStore;

/** Read-only bridge: the module app serves the active custom model to the game process. */
public final class ModelProvider extends ContentProvider {
    public static final String AUTHORITY = "dev.riichistyle.inject.modelstore";

    private void authorize() {
        int uid = Binder.getCallingUid();
        if (uid == Process.myUid()) return;
        String calling = null;
        try {
            calling = getContext().getPackageManager().getNameForUid(uid);
        } catch (RuntimeException ignored) { }
        if (!ModuleInfo.TARGET_PACKAGE.equals(calling)) {
            throw new SecurityException("model store is restricted to the game");
        }
    }

    @Override public boolean onCreate() { return true; }

    @Override public Cursor query(Uri uri, String[] projection, String selection,
                                  String[] selectionArgs, String sortOrder) {
        authorize();
        return null;
    }

    @Override public String getType(Uri uri) { return "application/octet-stream"; }

    @Override public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException("read only");
    }

    @Override public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("read only");
    }

    @Override public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("read only");
    }

    @Override public Bundle call(String method, String arg, Bundle extras) {
        authorize();
        Bundle out = new Bundle();
        if (!"active".equals(method) || arg == null) return out;
        int players;
        try { players = Integer.parseInt(arg); }
        catch (NumberFormatException invalid) { return out; }
        if (players != 3 && players != 4) return out;
        Context context = getContext();
        String engine = ModelStore.activeEngine(context, players);
        if (engine.isEmpty()) return out;
        File file = ModelStore.activeFile(context, players);
        if (file == null || !file.isFile()) return out;
        out.putString("engine", engine);
        out.putLong("size", file.length());
        out.putLong("mtime", file.lastModified());
        return out;
    }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        authorize();
        if (mode != null && (mode.contains("w") || mode.contains("t"))) {
            throw new SecurityException("read only");
        }
        String path = uri.getPath();
        if (path == null || !path.startsWith("/model/")) throw new FileNotFoundException("unknown model");
        int players;
        try { players = Integer.parseInt(path.substring("/model/".length())); }
        catch (NumberFormatException invalid) { throw new FileNotFoundException("unknown model"); }
        if (players != 3 && players != 4) throw new FileNotFoundException("unknown model");
        File file = ModelStore.activeFile(getContext(), players);
        if (file == null || !file.isFile()) throw new FileNotFoundException("no active custom model");
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }
}
