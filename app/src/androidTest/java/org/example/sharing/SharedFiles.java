package org.example.sharing;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Random;

/** The files of the other app. Ta7weel can read one only for as long as it was given permission. */
public class SharedFiles extends ContentProvider {
    /** More than Ta7weel can have read before its sheet closes. */
    public static final String BIG_PHOTO = "big.jpg";

    /** Ends in the middle of the picture. */
    public static final String DAMAGED_PHOTO = "damaged.jpg";

    /** Only its first line. Every other PDF is one of the document samples. */
    public static final String DAMAGED_PDF = "report.pdf";

    public static final String WORD = "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
    public static final String EXCEL = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    private static final int BIG = 40_000_000;
    private static final int NORMAL = 200_000;
    private static final int LARGEST_PART = 65_000;

    public static final int WIDTH = 320;
    public static final int HEIGHT = 240;

    public static Uri address(String name) {
        return Uri.parse("content://org.example.sharing/" + name);
    }

    /** What the photo with this name shows. Nearly every name has a colour of its own. */
    public static int color(String name) {
        Random random = new Random(name.hashCode() * 31L);
        return Color.rgb(40 + random.nextInt(180), 40 + random.nextInt(180), 40 + random.nextInt(180));
    }

    /** The same name always gives the same content. */
    private byte[] content(String name) throws IOException {
        if (name.equals(DAMAGED_PDF)) return "%PDF-1.7\n".getBytes(StandardCharsets.US_ASCII);
        if (name.endsWith(".pdf")) return sample("documents/" + name);
        if (name.endsWith(".docx") || name.endsWith(".xlsx")) return sample("office/" + name);
        if (name.endsWith(".mp4") || name.endsWith(".flac")) return sample("samples/" + name);
        ByteArrayOutputStream small = new ByteArrayOutputStream();
        Bitmap picture = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888);
        picture.eraseColor(color(name));
        picture.compress(Bitmap.CompressFormat.JPEG, 90, small);
        byte[] photo = small.toByteArray();

        // The parts in front hold noise for an app that does not exist. The picture comes after them, so it can only
        // be decoded when every byte has arrived.
        ByteArrayOutputStream file = new ByteArrayOutputStream();
        file.write(photo, 0, 2);
        Random random = new Random(name.hashCode());
        int size = name.equals(BIG_PHOTO) ? BIG : NORMAL;
        while (file.size() < size) {
            byte[] noise = new byte[LARGEST_PART];
            random.nextBytes(noise);
            file.write(new byte[] {(byte) 0xFF, (byte) 0xE9});
            file.write((noise.length + 2) >> 8);
            file.write((noise.length + 2) & 0xFF);
            file.write(noise);
        }
        int length = name.equals(DAMAGED_PHOTO) ? photo.length * 2 / 3 : photo.length;
        file.write(photo, 2, length - 2);
        return file.toByteArray();
    }

    private byte[] sample(String path) throws IOException {
        ByteArrayOutputStream content = new ByteArrayOutputStream();
        try (InputStream input = getContext().getAssets().open(path)) {
            byte[] part = new byte[LARGEST_PART];
            for (int read = input.read(part); read >= 0; read = input.read(part)) content.write(part, 0, read);
        }
        return content.toByteArray();
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public String getType(Uri uri) {
        String name = uri.getLastPathSegment();
        if (name.endsWith(".docx")) return WORD;
        if (name.endsWith(".xlsx")) return EXCEL;
        if (name.endsWith(".mp4")) return "video/mp4";
        if (name.endsWith(".flac")) return "audio/flac";
        return name.endsWith(".pdf") ? "application/pdf" : "image/jpeg";
    }

    @Override
    public Cursor query(Uri uri, String[] columns, String selection, String[] arguments, String order) {
        String name = uri.getLastPathSegment();
        MatrixCursor cursor = new MatrixCursor(new String[] {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
        try {
            cursor.addRow(new Object[] {name, stored(name).length()});
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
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
