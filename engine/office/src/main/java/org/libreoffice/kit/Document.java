package org.libreoffice.kit;

import java.nio.ByteBuffer;

/** A document that LibreOffice has opened. See {@link LibreOfficeKit} for the names. */
public final class Document {
    private final ByteBuffer handle;

    Document(ByteBuffer handle) {
        this.handle = handle;
    }

    /** Zero when it did not work. */
    public native int saveAs(String url, String format, String options);
}
