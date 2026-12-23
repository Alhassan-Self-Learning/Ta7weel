package org.libreoffice.kit;

import java.nio.ByteBuffer;

/** LibreOffice once it runs. See {@link LibreOfficeKit} for the names. */
public final class Office {
    /** The document has a password. LibreOffice waits until {@link #setDocumentPassword} is called. */
    public static final int SIGNAL_PASSWORD = 20;

    public static final int SIGNAL_PASSWORD_TO_CHANGE = 21;
    public static final long ASKS_FOR_PASSWORDS = 0b11;

    /** Hears what LibreOffice reports, on a thread of LibreOffice. */
    public interface Listener {
        void onSignal(int signal);
    }

    private final ByteBuffer handle;
    private final Listener listener;

    public Office(ByteBuffer handle, Listener listener) {
        this.handle = handle;
        this.listener = listener;
        bindMessageCallback();
    }

    private native void bindMessageCallback();

    public native void setOptionalFeatures(long features);

    /** Null as the password gives up. */
    public native void setDocumentPassword(String url, String password);

    private native ByteBuffer documentLoadNative(String url);

    /** Why the last call failed, in the words of LibreOffice. May hold the name of the file. */
    public native String getError();

    /** Null when LibreOffice cannot open it. */
    public Document load(String url) {
        ByteBuffer document = documentLoadNative(url);
        return document == null ? null : new Document(document);
    }

    @SuppressWarnings("unused") // LibreOffice calls it.
    private void messageRetrievedLOKit(int signal, String text) {
        listener.onSignal(signal);
    }
}
