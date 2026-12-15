package com.clue.menu;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * CLUE: serves the image Clue copied from the PC to Android's clipboard. Android's clipboard holds
 * an image as a content URI, and Clue has no FileProvider (no androidx), so this read-only provider
 * serves the PNGs {@link ClipboardImages} keeps in the cache. Not exported: the clipboard grants
 * the app that pastes a read permission for the one URI.
 */
public final class ClipboardImageProvider extends ContentProvider {
    /** The provider's authority for this build (the manifest's {@code ${applicationId}.clipboard}). */
    public static String authority(String applicationId) {
        return applicationId + ".clipboard";
    }

    /** The URI of a file in {@link ClipboardImages#directory}. */
    public static Uri uriFor(String applicationId, File image) {
        return new Uri.Builder().scheme("content").authority(authority(applicationId))
                .appendPath(image.getName()).build();
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    private File fileOf(Uri uri) throws FileNotFoundException {
        String name = uri.getLastPathSegment();
        if (uri.getPathSegments().size() != 1 || !ClipboardImages.isOurName(name)) {
            throw new FileNotFoundException(uri.toString());
        }
        File f = new File(ClipboardImages.directory(getContext()), name);
        if (!f.isFile()) {
            throw new FileNotFoundException(uri.toString());
        }
        return f;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) {
            throw new SecurityException("Read only");
        }
        return ParcelFileDescriptor.open(fileOf(uri), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public String getType(Uri uri) {
        return "image/png";
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        File f;
        try {
            f = fileOf(uri);
        } catch (FileNotFoundException e) {
            return null;
        }
        String[] cols = projection != null ? projection : new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor c = new MatrixCursor(cols, 1);
        Object[] row = new Object[cols.length];
        for (int i = 0; i < cols.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(cols[i])) {
                row[i] = f.getName();
            } else if (OpenableColumns.SIZE.equals(cols[i])) {
                row[i] = f.length();
            }
        }
        c.addRow(row);
        return c;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException();
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException();
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException();
    }
}
