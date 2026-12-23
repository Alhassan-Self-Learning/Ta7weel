package com.ta7weel.core.model

/** Apps and other programs. Ta7weel never saves one, wherever it comes from. */
object UnsafeFiles {
    private val extensions = setOf(
        "apk", "apks", "apkm", "xapk", "aab", "dex", "jar", "so",
        "exe", "msi", "msix", "appx", "scr", "bat", "cmd", "ps1", "vbs", "reg", "dll", "lnk",
        "dmg", "pkg", "ipa", "deb", "rpm", "appimage", "sh", "elf"
    )
    private val mimeTypes = setOf(
        "application/vnd.android.package-archive",
        "application/java-archive",
        "application/x-msdownload",
        "application/x-msdos-program",
        "application/x-ms-installer",
        "application/x-msi",
        "application/vnd.microsoft.portable-executable",
        "application/x-dosexec",
        "application/x-executable",
        "application/x-elf",
        "application/x-sharedlib",
        "application/x-mach-binary",
        "application/x-apple-diskimage",
        "application/vnd.debian.binary-package",
        "application/x-rpm",
        "application/x-sh",
        "application/x-shellscript",
        "application/x-bat"
    )
    private val starts = listOf(
        // Linux and Android, Android's own code, macOS and iOS, and scripts.
        byteArrayOf(0x7F, 0x45, 0x4C, 0x46),
        "dex\n".encodeToByteArray(),
        bytes(0xFE, 0xED, 0xFA, 0xCE),
        bytes(0xFE, 0xED, 0xFA, 0xCF),
        bytes(0xCE, 0xFA, 0xED, 0xFE),
        bytes(0xCF, 0xFA, 0xED, 0xFE),
        bytes(0xCA, 0xFE, 0xBA, 0xBE),
        "#!/".encodeToByteArray()
    )

    /** Parts that only an app for Android or a Java program has. */
    val archiveParts = setOf("AndroidManifest.xml", "classes.dex", "META-INF/MANIFEST.MF")

    fun isUnsafe(name: String?, mimeType: String?): Boolean =
        name?.substringAfterLast('.', "")?.trim()?.lowercase() in extensions || mimeType?.lowercase() in mimeTypes

    /** [head] is the start of the file. */
    fun isUnsafe(head: ByteArray): Boolean = isWindowsProgram(head) ||
        starts.any { start -> head.size >= start.size && start.indices.all { head[it] == start[it] } }

    /** A text can begin with the same two letters, but it has no zeros. */
    private fun isWindowsProgram(head: ByteArray) =
        head.size > 64 && head[0] == 'M'.code.toByte() && head[1] == 'Z'.code.toByte() &&
            head.take(64).any { it == 0.toByte() }

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }
}
