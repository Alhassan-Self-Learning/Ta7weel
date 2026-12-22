package com.ta7weel.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FileFormatTest {
    @Test
    fun findsTheFormatANameClaims() {
        assertEquals(FileFormat.Jpeg, FileFormat.fromName("IMG_1.JPEG"))
        assertEquals(FileFormat.Mp4, FileFormat.fromName("محاضرة 4.mp4"))
        assertEquals(FileFormat.MpegTs, FileFormat.fromName("a.b.ts"))
        assertNull(FileFormat.fromName("no extension"))
        assertNull(FileFormat.fromName("Chapter 1.5"))
    }

    @Test
    fun everyExtensionBelongsToOneFormat() {
        FileFormat.entries.forEach { assertEquals(it, FileFormat.fromName("file.${it.extension}")) }
    }
}
