package com.ta7weel.core.model

enum class MediaKind { Image, Video, Audio, Document }

/**
 * Every format Ta7weel can recognise. Which of them can be written depends on the engine and the phone.
 *
 * The database stores the names of these values, so renaming one needs a migration.
 */
enum class FileFormat(
    val label: String,
    val kind: MediaKind,
    val extension: String,
    val mimeType: String,
    private val otherExtensions: Set<String> = emptySet(),
    private val otherMimeTypes: Set<String> = emptySet()
) {
    Jpeg("JPEG", MediaKind.Image, "jpg", "image/jpeg", setOf("jpeg", "jpe", "jfif")),
    Png("PNG", MediaKind.Image, "png", "image/png"),
    WebP("WebP", MediaKind.Image, "webp", "image/webp"),
    Heic("HEIC", MediaKind.Image, "heic", "image/heic", setOf("heif", "hif")),
    Avif("AVIF", MediaKind.Image, "avif", "image/avif"),
    Gif("GIF", MediaKind.Image, "gif", "image/gif"),
    Bmp("BMP", MediaKind.Image, "bmp", "image/bmp"),
    Tiff("TIFF", MediaKind.Image, "tiff", "image/tiff", setOf("tif")),
    Svg("SVG", MediaKind.Image, "svg", "image/svg+xml"),

    Mp4("MP4", MediaKind.Video, "mp4", "video/mp4", setOf("m4v")),
    Mov("MOV", MediaKind.Video, "mov", "video/quicktime", setOf("qt")),
    Mkv("MKV", MediaKind.Video, "mkv", "video/x-matroska"),
    WebM("WebM", MediaKind.Video, "webm", "video/webm"),
    ThreeGp("3GP", MediaKind.Video, "3gp", "video/3gpp", setOf("3g2", "3gpp")),
    Avi("AVI", MediaKind.Video, "avi", "video/x-msvideo"),
    Flv("FLV", MediaKind.Video, "flv", "video/x-flv"),
    Wmv("WMV", MediaKind.Video, "wmv", "video/x-ms-wmv", setOf("asf")),
    Mpeg("MPEG", MediaKind.Video, "mpg", "video/mpeg", setOf("mpeg", "vob")),
    MpegTs("MPEG-TS", MediaKind.Video, "ts", "video/mp2t", setOf("mts", "m2ts")),

    Mp3("MP3", MediaKind.Audio, "mp3", "audio/mpeg", otherMimeTypes = setOf("audio/mp3")),
    M4a("M4A", MediaKind.Audio, "m4a", "audio/mp4", setOf("m4b"), setOf("audio/x-m4a")),
    Aac("AAC", MediaKind.Audio, "aac", "audio/aac"),
    Opus("Opus", MediaKind.Audio, "opus", "audio/ogg"),
    Ogg("OGG", MediaKind.Audio, "ogg", "audio/ogg", setOf("oga")),
    Flac("FLAC", MediaKind.Audio, "flac", "audio/flac"),
    Wav("WAV", MediaKind.Audio, "wav", "audio/x-wav"),
    Amr("AMR", MediaKind.Audio, "amr", "audio/amr"),
    Wma("WMA", MediaKind.Audio, "wma", "audio/x-ms-wma"),

    Pdf("PDF", MediaKind.Document, "pdf", "application/pdf"),
    Txt("TXT", MediaKind.Document, "txt", "text/plain", setOf("text", "log")),
    Markdown("Markdown", MediaKind.Document, "md", "text/markdown", setOf("markdown")),
    Csv("CSV", MediaKind.Document, "csv", "text/csv", otherMimeTypes = setOf("text/comma-separated-values")),
    Html("HTML", MediaKind.Document, "html", "text/html", setOf("htm", "xhtml")),
    Docx(
        "DOCX",
        MediaKind.Document,
        "docx",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
    ),
    Pptx(
        "PPTX",
        MediaKind.Document,
        "pptx",
        "application/vnd.openxmlformats-officedocument.presentationml.presentation"
    ),
    Xlsx("XLSX", MediaKind.Document, "xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
    Odt("ODT", MediaKind.Document, "odt", "application/vnd.oasis.opendocument.text"),
    Ods("ODS", MediaKind.Document, "ods", "application/vnd.oasis.opendocument.spreadsheet"),
    Doc("DOC", MediaKind.Document, "doc", "application/msword"),
    Ppt("PPT", MediaKind.Document, "ppt", "application/vnd.ms-powerpoint"),
    Xls("XLS", MediaKind.Document, "xls", "application/vnd.ms-excel")
    ;

    companion object {
        /** Files of Word, PowerPoint, Excel and their relatives. As text or tables they lose their looks. */
        val office = setOf(Docx, Pptx, Odt, Xlsx, Ods, Doc, Ppt, Xls)

        /** The format a name claims to be. The content decides what a file really is. */
        fun fromName(name: String): FileFormat? {
            val extension = name.substringAfterLast('.', "").lowercase()
            if (extension.isEmpty()) return null
            return entries.find { it.extension == extension } ?: entries.find { extension in it.otherExtensions }
        }

        fun fromMimeType(mimeType: String?): FileFormat? {
            val type = mimeType?.lowercase() ?: return null
            return entries.find { it.mimeType == type || type in it.otherMimeTypes }
        }
    }
}
