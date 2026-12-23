package com.ta7weel.core.files

import com.ta7weel.core.model.FileFormat
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FormatDetectorTest {
    private fun detect(content: ByteArray, name: String = "file", type: String? = null) =
        FormatDetector.detect(name, type) { content.inputStream() }

    private fun hex(text: String) = text.split(" ").map { it.toInt(16).toByte() }.toByteArray()

    private fun media(start: String) = start.toByteArray(Charsets.ISO_8859_1) + ByteArray(600)

    private fun iso(vararg brands: String) = media(
        "\u0000\u0000\u0000" + (16 + 4 * (brands.size - 1)).toChar() + "ftyp" + brands.first() +
            "\u0000\u0000\u0000\u0000" +
            brands.drop(1).joinToString("")
    )

    private fun zip(vararg entries: Pair<String, String>) = ByteArrayOutputStream().also { bytes ->
        ZipOutputStream(bytes).use { zip ->
            entries.forEach { (name, content) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray())
            }
        }
    }.toByteArray()

    @Test
    fun recognisesImages() {
        assertEquals(FileFormat.Jpeg, detect(hex("FF D8 FF E1 00")))
        assertEquals(FileFormat.Png, detect(hex("89 50 4E 47 0D 0A 1A 0A 00")))
        assertEquals(FileFormat.Gif, detect(media("GIF89a")))
        assertEquals(FileFormat.WebP, detect(media("RIFF\u0001\u0001\u0001\u0001WEBPVP8 ")))
        assertEquals(FileFormat.Bmp, detect(media("BM\u0001\u0001\u0001\u0001\u0000\u0000\u0000\u0000")))
        assertEquals(FileFormat.Tiff, detect(media("II*\u0000")))
        assertEquals(FileFormat.Heic, detect(iso("heic", "mif1", "heic")))
        assertEquals(FileFormat.Heic, detect(iso("mif1", "mif1", "heic")))
        assertEquals(FileFormat.Avif, detect(iso("mif1", "mif1", "avif")))
        assertEquals(FileFormat.Svg, detect("<?xml version=\"1.0\"?>\n<svg xmlns=\"\"/>".toByteArray()))
    }

    @Test
    fun recognisesVideoAndAudio() {
        assertEquals(FileFormat.Mp4, detect(iso("isom", "iso2", "mp41")))
        assertEquals(FileFormat.Mov, detect(iso("qt  ")))
        assertEquals(FileFormat.ThreeGp, detect(iso("3gp4")))
        assertEquals(FileFormat.M4a, detect(iso("M4A ", "mp42")))
        assertEquals(FileFormat.WebM, detect(media("\u001AE\u00DF\u00A3\u0001\u0042\u0082\u0084webm")))
        assertEquals(FileFormat.Mkv, detect(media("\u001AE\u00DF\u00A3\u0001\u0042\u0082\u0088matroska")))
        assertEquals(FileFormat.Avi, detect(media("RIFF\u0001\u0001\u0001\u0001AVI LIST")))
        assertEquals(FileFormat.Flv, detect(media("FLV\u0001\u0005")))
        assertEquals(FileFormat.Mpeg, detect(hex("00 00 01 BA 44 00")))
        assertEquals(FileFormat.MpegTs, detect(ByteArray(600) { if (it % 188 == 0) 0x47 else 0 }))
        assertEquals(FileFormat.Opus, detect(media("OggS" + "\u0000".repeat(24) + "OpusHead")))
        assertEquals(FileFormat.Ogg, detect(media("OggS" + "\u0000".repeat(24) + "\u0001vorbis")))
        assertEquals(FileFormat.Wav, detect(media("RIFF\u0001\u0001\u0001\u0001WAVEfmt ")))
        assertEquals(FileFormat.Flac, detect(media("fLaC")))
        assertEquals(FileFormat.Amr, detect(media("#!AMR\n")))
        assertEquals(FileFormat.Mp3, detect(media("ID3\u0004")))
        assertEquals(FileFormat.Mp3, detect(hex("FF FB 90 64 00"), "song.mp3"))
        assertEquals(FileFormat.Aac, detect(hex("FF F1 50 80 00")))
        val windowsMedia = hex("30 26 B2 75 8E 66 CF 11 00")
        assertEquals(FileFormat.Wmv, detect(windowsMedia))
        assertEquals(FileFormat.Wma, detect(windowsMedia, "song.wma"))
    }

    @Test
    fun recognisesDocuments() {
        assertEquals(FileFormat.Pdf, detect(media("%PDF-1.7")))
        assertEquals(FileFormat.Pdf, detect(media("\n\n%PDF-1.7")))
        assertEquals(FileFormat.Docx, detect(zip("[Content_Types].xml" to "<x/>", "word/document.xml" to "")))
        assertEquals(FileFormat.Pptx, detect(zip("docProps/app.xml" to "x", "ppt/presentation.xml" to "")))
        assertEquals(FileFormat.Xlsx, detect(zip("_rels/.rels" to "x", "xl/workbook.xml" to "")))
        assertEquals(
            FileFormat.Odt,
            detect(zip("mimetype" to "application/vnd.oasis.opendocument.text", "content.xml" to ""))
        )
        assertEquals(FileFormat.Doc, detect(hex("D0 CF 11 E0 A1 B1 1A E1 00"), "old.doc"))
        assertEquals(FileFormat.Xls, detect(hex("D0 CF 11 E0 A1 B1 1A E1 00"), type = "application/vnd.ms-excel"))
    }

    @Test
    fun recognisesOfficeFilesOfOtherPrograms() {
        assertEquals(FileFormat.Docx, detect(zip("word/document2.xml" to "")))
        val large = "x".repeat(5 * 1024 * 1024)
        assertEquals(FileFormat.Pptx, detect(zip("ppt/media/a.png" to large, "ppt/presentation.xml" to "")))
        assertEquals(FileFormat.Xlsx, detect(zip(*Array(120) { "xl/worksheets/$it.xml" to "" })))
        assertNull("Only a folder with that name", detect(zip("word/media/a.png" to "")))
        // With a password, a new file lies inside of an old one.
        assertEquals(FileFormat.Docx, detect(hex("D0 CF 11 E0 A1 B1 1A E1 00"), "locked.docx"))
        assertNull(detect(hex("D0 CF 11 E0 A1 B1 1A E1 00"), "setup.msi"))
    }

    @Test
    fun tellsKindsOfTextApart() {
        assertEquals(FileFormat.Txt, detect("ملاحظات المحاضرة".toByteArray()))
        assertEquals(FileFormat.Csv, detect("a,b\n1,2".toByteArray(), "table.csv"))
        assertEquals(FileFormat.Markdown, detect("# Title".toByteArray(), "notes.md"))
        assertEquals(FileFormat.Html, detect("  <!DOCTYPE html><html>".toByteArray(), "page.txt"))
        assertEquals(FileFormat.Txt, detect("نص".toByteArray(Charsets.UTF_16), "a.txt"))
        assertEquals(FileFormat.Txt, detect("نص قديم".toByteArray(charset("windows-1256")), "a.txt"))
        // The limit on how much is read can fall in the middle of a letter.
        assertEquals(FileFormat.Txt, detect(("a" + "ع".repeat(9000)).toByteArray()))
    }

    @Test
    fun theContentWinsOverTheName() {
        assertEquals(FileFormat.Png, detect(hex("89 50 4E 47 0D 0A 1A 0A 00"), "photo.jpg", "image/jpeg"))
        assertEquals(FileFormat.Html, detect("<!doctype html><html>".toByteArray(), "video.mp4", "video/mp4"))
        assertNull(detect("Not found".toByteArray(), "video.mp4", "video/mp4"))
    }

    @Test
    fun admitsWhatItDoesNotKnow() {
        assertNull(detect(ByteArray(0), "empty.jpg"))
        assertNull(detect(hex("7F 45 4C 46 02 01 01 00"), "photo.jpg"))
        assertNull(detect(zip("AndroidManifest.xml" to "x", "classes.dex" to "x"), "app.docx"))
        assertNull(detect(zip("word/document.xml" to "x").copyOf(20), "cut.docx"))
    }

    @Test(timeout = 10_000)
    fun givesUpOnAnArchiveThatExpandsWithoutEnd() {
        val bomb = ByteArrayOutputStream().also { bytes ->
            ZipOutputStream(bytes).use { zip ->
                zip.putNextEntry(ZipEntry("a"))
                val zeros = ByteArray(1024 * 1024)
                repeat(200) { zip.write(zeros) }
                zip.putNextEntry(ZipEntry("word/document.xml"))
            }
        }.toByteArray()
        assertNull(detect(bomb, "bomb.docx"))
    }
}
