package dev.riichistyle.manager;

import android.content.*;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.*;

public final class ReleaseProvider extends ContentProvider {
    static final String BASE = "content://dev.riichistyle.manager.updates/";
    static final String MIME = "application/vnd.android.package-archive";
    public boolean onCreate() { return true; }
    private File apk(Uri uri) {
        String name = uri.getLastPathSegment();
        if (name == null || !name.matches("release-[0-9a-f-]{36}\\.apk") || !uri.toString().equals(BASE + name))
            throw new SecurityException();
        return new File(getContext().getCacheDir(), name);
    }
    public String getType(Uri uri) { apk(uri); return MIME; }
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) throw new SecurityException();
        return ParcelFileDescriptor.open(apk(uri), ParcelFileDescriptor.MODE_READ_ONLY);
    }
    public MatrixCursor query(Uri uri, String[] cols, String where, String[] args, String sort) {
        File f = apk(uri);
        if (cols == null) cols = new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor c = new MatrixCursor(cols);
        MatrixCursor.RowBuilder row = c.newRow();
        for (String col : cols) row.add(OpenableColumns.SIZE.equals(col) ? Long.valueOf(f.length()) :
                OpenableColumns.DISPLAY_NAME.equals(col) ? f.getName() : null);
        return c;
    }
    public Uri insert(Uri u, ContentValues v) { throw new UnsupportedOperationException(); }
    public int delete(Uri u, String w, String[] a) { throw new UnsupportedOperationException(); }
    public int update(Uri u, ContentValues v, String w, String[] a) { throw new UnsupportedOperationException(); }
}
