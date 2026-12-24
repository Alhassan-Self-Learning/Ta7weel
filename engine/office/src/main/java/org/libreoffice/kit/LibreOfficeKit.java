package org.libreoffice.kit;

import android.content.res.AssetManager;
import java.nio.ByteBuffer;

/**
 * The door to the library of LibreOffice. It looks for these classes and methods by name, so nothing here may be
 * renamed. Only what Ta7weel uses is declared.
 */
public final class LibreOfficeKit {
    private LibreOfficeKit() {}

    public static native boolean initializeNative(
            String dataFolder, String cacheFolder, String apk, AssetManager assets);

    public static native ByteBuffer getLibreOfficeKitHandle();

    /** Sets a variable such as "TZ=Asia/Muscat". */
    public static native void putenv(String variable);
}
