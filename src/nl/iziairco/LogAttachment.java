package nl.iziairco;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

public final class LogAttachment extends ContentProvider {
    static final String DIRECTORY = "shared-logs";

    @Override public boolean onCreate() { return true; }
    @Override public String getType(Uri uri) { return updateName(uri) ? AppUpdates.MIME : "text/plain"; }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        File file = resolve(uri);
        if (!"r".equals(mode) || file == null) throw new FileNotFoundException();
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] args, String order) {
        File file = resolve(uri);
        String[] columns = projection == null
            ? new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE} : projection;
        MatrixCursor cursor = new MatrixCursor(columns);
        if (file != null && file.isFile()) {
            MatrixCursor.RowBuilder row = cursor.newRow();
            for (String column : columns) {
                row.add(OpenableColumns.DISPLAY_NAME.equals(column) ? file.getName()
                    : OpenableColumns.SIZE.equals(column) ? file.length() : null);
            }
        }
        return cursor;
    }

    private File resolve(Uri uri) {
        if (uri.getPathSegments().size() != 1) return null;
        String name = uri.getLastPathSegment();
        if (updateName(uri)) {
            String pending = getContext().getSharedPreferences("airco", 0).getString("update.file", null);
            return name.equals(pending) ? new File(new File(getContext().getCacheDir(), AppUpdates.DIRECTORY), name) : null;
        }
        if (name == null || !name.matches("iziAirco-log-[0-9a-f]{32}\\.txt")) return null;
        return new File(new File(getContext().getCacheDir(), DIRECTORY), name);
    }

    private static boolean updateName(Uri uri) {
        String name = uri.getLastPathSegment();
        return uri.getPathSegments().size() == 1 && name != null && name.matches("iziairco-[0-9]+\\.apk");
    }

    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String where, String[] args) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String where, String[] args) { throw new UnsupportedOperationException(); }
}
