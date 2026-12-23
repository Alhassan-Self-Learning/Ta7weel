package com.ta7weel.engine.office

import android.util.Xml
import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.model.ErrorCode
import java.io.InputStream
import java.util.concurrent.CancellationException
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException

/**
 * Reads one part from its start to its end, without keeping it in memory.
 *
 * A document type that declares anything of its own is refused, so nothing can name an outside file or an entity that
 * grows. Old OpenOffice files only give the name of theirs. That is harmless, because nothing is ever loaded.
 */
internal class XmlPart(input: InputStream, private val checkStop: () -> Unit) {
    private val parser: XmlPullParser = Xml.newPullParser()
    private var events = 0

    init {
        guarded {
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
            parser.setInput(input, null)
        }
        do {
            val event = next()
        } while (event != XmlPullParser.START_TAG)
    }

    /** The current element, without its prefix. Different versions of a format use different prefixes. */
    val name: String get() = parser.name

    /** [space] is a piece of the namespace, for elements that have two attributes of the same name. */
    fun attribute(name: String, space: String = ""): String? = (0 until parser.attributeCount)
        .find { parser.getAttributeName(it) == name && space in parser.getAttributeNamespace(it).orEmpty() }
        ?.let(parser::getAttributeValue)

    /** The id of a [Relation]. */
    fun relationId(name: String = "id"): String? = attribute(name, "/relationships")

    /**
     * Goes through the current element. [onElement] gets the name of each element directly inside, and may go through
     * it with another call. Whatever it leaves is skipped.
     */
    fun read(onText: (String) -> Unit = {}, onElement: (String) -> Unit) {
        while (true) {
            when (next()) {
                XmlPullParser.START_TAG -> {
                    val level = parser.depth
                    onElement(parser.name)
                    while (parser.eventType != XmlPullParser.END_TAG || parser.depth != level) next()
                }

                XmlPullParser.END_TAG -> return

                XmlPullParser.TEXT, XmlPullParser.CDSECT, XmlPullParser.ENTITY_REF ->
                    onText(parser.text ?: throw damaged("An entity is not known"))
            }
        }
    }

    /** All text of the current element, at any depth. */
    fun text(): String = StringBuilder().also(::addText).toString()

    private fun addText(all: StringBuilder) {
        read(onText = { all.append(it) }) { addText(all) }
    }

    private fun next(): Int {
        if (++events and 0xFFF == 0) checkStop()
        val event = guarded { parser.nextToken() }
        when {
            event == XmlPullParser.DOCDECL && '[' in (parser.text ?: "[") -> throw damaged(ENTITIES)
            event == XmlPullParser.END_DOCUMENT -> throw damaged("A part ends early")
            parser.depth > DEEPEST -> throw damaged("A part is nested too deeply")
        }
        return event
    }

    private inline fun <T> guarded(block: () -> T): T = try {
        block()
    } catch (e: XmlPullParserException) {
        throw damaged("A part is not XML", e)
    } catch (e: CancellationException) {
        // The stream below stops the work this way.
        throw e
    } catch (e: RuntimeException) {
        // Android's parser stumbles over some kinds of nonsense.
        throw damaged("A part is not XML", e)
    }

    private fun damaged(message: String, cause: Throwable? = null) = FileProblem(ErrorCode.DamagedFile, message, cause)

    companion object {
        const val ENTITIES = "A part declares entities"

        /** Tables inside tables inside text boxes stay below 100. The thread has room for this many calls. */
        private const val DEEPEST = 256
    }
}
