package org.example.sharing;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Random;

/** The files of the other app. Ta7weel can read one only for as long as it was given permission. */
public class SharedFiles extends ContentProvider {
    /** More than Ta7weel can have read before its sheet closes. */
    public static final String BIG_PHOTO = "big.jpg";

    private static final int BIG = 40_000_000;
    private static final int NORMAL = 200_000;

    public static Uri address(String name) {
        return Uri.parse("content://org.example.sharing/" + name);
    }

    /** Real first bytes and then noise. The same name always gives the same content. */
    public static byte[] content(String name) {
        byte[] start = name.endsWith(".pdf")
            ? "%PDF-1.7\n".getBytes(StandardCharsets.US_ASCII)
            : new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0};
        byte[] content = new byte[name.equals(BIG_PHOTO) ? BIG : NORMAL];
        new Random(name.hashCode()).nextBytes(content);
        System.arraycopy(start, 0, content, 0, start.length);
        return content;
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public String getType(Uri uri) {
        return uri.getLastPathSegment().endsWith(".pdf") ? "application/pdf" : "image/jpeg";
    }

    @Override
    public Cursor query(Uri uri, String[] columns, String selection, String[] arguments, String order) {
        String name = uri.getLastPathSegment();
        MatrixCursor cursor = new MatrixCursor(new String[] {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
        cursor.addRow(new Object[] {name, name.equals(BIG_PHOTO) ? BIG : NORMAL});
        return cursor;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        try {
            return ParcelFileDescriptor.open(stored(uri.getLastPathSegment()), ParcelFileDescriptor.MODE_READ_ONLY);
        } catch (FileNotFoundException e) {
            throw e;
        } catch (IOException e) {
            throw new FileNotFoundException(e.toString());
        }
    }

    private synchronized File stored(String name) throws IOException {
        File file = new File(getContext().getCacheDir(), "shared-" + name);
        if (file.exists()) return file;
        File part = new File(getContext().getCacheDir(), "part");
        try (FileOutputStream output = new FileOutputStream(part)) {
            output.write(content(name));
        }
        if (!part.renameTo(file)) throw new IOException("Could not keep " + name);
        return file;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] arguments) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] arguments) {
        return 0;
    }
}
