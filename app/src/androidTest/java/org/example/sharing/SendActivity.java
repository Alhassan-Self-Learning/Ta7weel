package org.example.sharing;

import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;
import android.os.SystemClock;
import java.util.ArrayList;

/**
 * Another app, with its own process and its own permissions, that shares what the test asks for.
 *
 * <p>It is written in Java because nothing of Ta7weel is in its process, not even Kotlin. It names Ta7weel's
 * package, as Android's share menu does after a choice, and leaves it to Android to find the part that accepts
 * the type.
 */
public class SendActivity extends Activity {
    public static final String RECEIVER = "receiver";
    public static final String TYPE = "type";
    public static final String FILES = "files";
    public static final String TEXT = "text";

    /** When the share began, on the clock that all apps have in common. */
    public static final String SENT_AT = "org.example.sharing.SENT_AT";

    private static final long SETTLE_MILLIS = 700;

    private boolean waiting = false;
    private boolean sent = false;

    @Override
    protected void onResume() {
        super.onResume();
        // The second time, whatever was opened has closed again.
        if (sent) {
            finish();
            return;
        }
        if (waiting) return;
        waiting = true;
        // The user shares from an app that is already on the screen, and not while it is still opening.
        getWindow().getDecorView().postDelayed(this::send, SETTLE_MILLIS);
    }

    private void send() {
        sent = true;
        Intent share = share();
        share.putExtra(SENT_AT, SystemClock.elapsedRealtimeNanos());
        startActivity(share);
    }

    private Intent share() {
        Intent asked = getIntent();
        Intent share = new Intent(Intent.ACTION_SEND);
        share.setPackage(asked.getStringExtra(RECEIVER));
        share.setType(asked.getStringExtra(TYPE));
        String text = asked.getStringExtra(TEXT);
        if (text != null) share.putExtra(Intent.EXTRA_TEXT, text);
        String[] names = asked.getStringArrayExtra(FILES);
        if (names == null) return share;

        ArrayList<Uri> files = new ArrayList<>();
        for (String name : names) files.add(SharedFiles.address(name));
        ClipData clip = ClipData.newRawUri(null, files.get(0));
        for (Uri file : files.subList(1, files.size())) clip.addItem(new ClipData.Item(file));
        share.setClipData(clip);
        share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        if (files.size() == 1) {
            share.putExtra(Intent.EXTRA_STREAM, files.get(0));
        } else {
            share.setAction(Intent.ACTION_SEND_MULTIPLE);
            share.putParcelableArrayListExtra(Intent.EXTRA_STREAM, files);
        }
        return share;
    }
}
