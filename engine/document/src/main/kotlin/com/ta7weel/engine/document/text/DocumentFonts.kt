package com.ta7weel.engine.document.text

import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import android.util.Base64
import java.io.InputStream
import java.nio.ByteBuffer

/**
 * The letters of a new PDF. They come from the app, so that a PDF looks the same whichever phone made it.
 *
 * What neither font has, such as emoji and Chinese, is taken from the phone.
 */
class DocumentFonts(
    private val latin: () -> InputStream,
    private val latinBold: () -> InputStream,
    private val arabic: () -> InputStream,
    private val arabicBold: () -> InputStream
) {
    internal val regular: Typeface by lazy { typeface(latin, arabic) }
    internal val bold: Typeface by lazy { typeface(latinBold, arabicBold) }
    internal val mono: Typeface get() = Typeface.MONOSPACE

    private fun typeface(first: () -> InputStream, second: () -> InputStream): Typeface =
        Typeface.CustomFallbackBuilder(family(first)).addCustomFallback(family(second))
            .setSystemFallback("sans-serif")
            .build()

    private fun family(open: () -> InputStream): FontFamily {
        val bytes = open().use { it.readBytes() }
        val direct = ByteBuffer.allocateDirect(bytes.size).put(bytes).apply { flip() }
        return FontFamily.Builder(Font.Builder(direct).build()).build()
    }

    /** The same fonts for a web page, inside the page itself, because a page may not load anything. */
    internal fun css(): String {
        fun face(name: String, weight: Int, open: () -> InputStream): String {
            val data = Base64.encodeToString(open().use { it.readBytes() }, Base64.NO_WRAP)
            return "@font-face{font-family:$name;font-weight:$weight;src:url(data:font/ttf;base64,$data)}"
        }
        return face("Ta7weelLatin", 400, latin) + face("Ta7weelLatin", 600, latinBold) +
            face("Ta7weelArabic", 400, arabic) + face("Ta7weelArabic", 600, arabicBold) +
            "html{font-family:Ta7weelLatin,Ta7weelArabic,sans-serif}"
    }
}
