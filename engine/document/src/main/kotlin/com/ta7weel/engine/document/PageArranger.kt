package com.ta7weel.engine.document

import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.engine.api.PagePick
import com.ta7weel.engine.document.PdfFiles.Companion.mayChange
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSObject
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionGoTo
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineNode
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDNonTerminalField
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDTerminalField
import java.io.File
import java.io.IOException
import java.util.concurrent.CancellationException

/** Joins PDFs, and changes the order, the direction and the number of their pages. Nothing on a page is touched. */
internal class PageArranger(private val files: PdfFiles, private val checkStop: () -> Unit) {
    /**
     * Writes all [sources] into one file, and returns its number of pages.
     *
     * [pages] says which ones and in which order. Null takes all. Forms, bookmarks and links stay.
     */
    fun join(
        sources: List<LocalPdf>,
        pages: List<PagePick>?,
        output: File,
        onPart: (Int, Int) -> Unit = { _, _ -> }
    ): Int {
        // A file with several inputs is built up from an empty one. A single one is changed as it is.
        val document = if (sources.size == 1) openToChange(sources.single()) else files.new()
        document.use {
            val starts = mutableListOf(0)
            if (sources.size > 1) {
                val merger = PDFMergerUtility().apply { isIgnoreAcroFormErrors = true }
                sources.forEachIndexed { index, source ->
                    openToChange(source).use { merger.append(document, it) }
                    starts += document.numberOfPages
                    onPart(index + 1, sources.size)
                }
            }
            if (pages != null) {
                val all = document.pages.toList()
                val order = pages.map { pick ->
                    val index = starts[pick.file] + pick.page
                    val end = starts.getOrElse(pick.file + 1) { all.size }
                    if (index >= end) throw IOException("The PDF has no page ${pick.page}")
                    all[index] to pick.turn.degrees
                }
                if (order.map { it.first } != all || order.any { it.second != 0 }) document.rearrange(all, order)
            }
            files.save(document, output)
            return document.numberOfPages
        }
    }

    private fun openToChange(pdf: LocalPdf): PDDocument = files.open(pdf).also {
        if (!it.currentAccessPermission.mayChange) {
            it.close()
            throw FileProblem(ErrorCode.NotAllowed, "The author allows no changes")
        }
    }

    private fun PDFMergerUtility.append(document: PDDocument, more: PDDocument) = try {
        appendDocument(document, more)
    } catch (e: CancellationException) {
        throw e
    } catch (e: RuntimeException) {
        throw FileProblem(ErrorCode.DamagedFile, "The PDF cannot be joined", e)
    }

    private fun PDDocument.rearrange(all: List<PDPage>, order: List<Pair<PDPage, Int>>) {
        all.forEach { it.ownWhatItInherits() }
        val kept = order.map { (page, _) -> page.cosObject }.toSet()
        val removed = all.map { it.cosObject }.filterNot { it in kept }
        val tree = COSDictionary().apply {
            setItem(COSName.TYPE, COSName.PAGES)
            setItem(COSName.KIDS, COSArray().apply { order.forEach { (page, _) -> add(page.cosObject) } })
            setInt(COSName.COUNT, order.size)
        }
        order.forEach { (page, degrees) ->
            page.rotation = (page.rotation + degrees) % 360
            page.cosObject.setItem(COSName.PARENT, tree)
        }
        val catalog = documentCatalog.cosObject
        // Its page numbers belong to the old order.
        catalog.removeItem(COSName.PAGE_LABELS)
        if (removed.isNotEmpty()) forget(removed.toSet())
        catalog.setItem(COSName.PAGES, tree)
    }

    /**
     * Makes sure that nothing of the removed pages is left in the file.
     *
     * A bookmark or a link can still point to such a page, and would bring the whole page along.
     */
    private fun PDDocument.forget(removed: Set<COSDictionary>) {
        val catalog = documentCatalog
        catalog.documentOutline?.let { old ->
            val new = PDDocumentOutline()
            copyBookmarks(old, new, removed)
            catalog.documentOutline = new.takeIf { it.hasChildren() }
        }
        catalog.acroForm?.let { form ->
            val goneWidgets = removed.flatMap(::annotationsOf).toSet()
            val gone = form.fieldTree.filterIsInstance<PDTerminalField>()
                .filter { field -> field.widgets.isNotEmpty() && field.widgets.all { it.cosObject in goneWidgets } }
            gone.forEach { field ->
                val parent: PDNonTerminalField? = field.parent
                val siblings = parent?.cosObject?.getDictionaryObject(COSName.KIDS) as? COSArray
                    ?: form.cosObject.getDictionaryObject(COSName.FIELDS) as? COSArray
                siblings?.removeObject(field.cosObject)
            }
        }
        // Holds the text of all pages once more for screen readers, and has no simple way to leave some out.
        listOf(COSName.STRUCT_TREE_ROOT, COSName.OPEN_ACTION).forEach(catalog.cosObject::removeItem)
        removed.forEach { page ->
            page.keySet().filterNot { it == COSName.TYPE || it == COSName.MEDIA_BOX }.forEach(page::removeItem)
        }
    }

    private fun annotationsOf(page: COSDictionary): List<COSDictionary> =
        (page.getDictionaryObject(COSName.ANNOTS) as? COSArray)?.mapNotNull {
            it.resolved() as? COSDictionary
        }.orEmpty()

    private fun PDDocument.copyBookmarks(from: PDOutlineNode, to: PDOutlineNode, removed: Set<COSDictionary>) {
        for (item in from.children()) {
            val copy = PDOutlineItem().apply {
                title = item.title
                isBold = item.isBold
                isItalic = item.isItalic
            }
            copyBookmarks(item, copy, removed)
            val page = pageOf(item)
            when {
                (page != null && page.cosObject !in removed) || (page == null && item.action != null) -> {
                    item.cosObject.getItem(COSName.DEST)?.let { copy.cosObject.setItem(COSName.DEST, it) }
                    item.cosObject.getItem(COSName.A)?.let { copy.cosObject.setItem(COSName.A, it) }
                }

                // A chapter whose first page is gone still leads to its sections.
                !copy.hasChildren() -> continue
            }
            to.addLast(copy)
        }
    }

    private fun PDDocument.pageOf(item: PDOutlineItem): PDPage? = try {
        item.findDestinationPage(this)
    } catch (_: IOException) {
        null
    }

    /** Writes a new file for each list in [parts]. */
    fun split(
        source: LocalPdf,
        parts: List<List<PagePick>>,
        newFile: () -> File,
        onPart: (Int, Int) -> Unit
    ): List<File> = openToChange(source).use { document ->
        val all = document.pages.toList()
        all.forEach { it.ownWhatItInherits() }
        parts.mapIndexed { index, picks ->
            checkStop()
            val file = newFile()
            files.new().use { part ->
                part.documentInformation = document.documentInformation
                val copies = picks.associate { pick ->
                    val page = all.getOrNull(pick.page) ?: throw IOException("The PDF has no page ${pick.page}")
                    page.cosObject to part.importPage(page).apply {
                        resources = page.resources
                        rotation = (page.rotation + pick.turn.degrees) % 360
                    }
                }
                copies.values.forEach { it.standAlone(document, copies) }
                files.save(part, file)
            }
            onPart(index + 1, parts.size)
            file
        }
    }

    /** Cuts the ties to the original file. Any of them would bring all of its pages along. */
    private fun PDPage.standAlone(original: PDDocument, copies: Map<COSDictionary, PDPage>) {
        listOf("StructParents", "B", "Tabs").forEach { cosObject.removeItem(COSName.getPDFName(it)) }
        val new = COSArray()
        annotationsOf(cosObject).forEach { annotation ->
            val copy = COSDictionary(annotation)
            listOf("Parent", "Popup", "IRT", "StructParent").forEach { copy.removeItem(COSName.getPDFName(it)) }
            copy.setItem(COSName.P, cosObject)
            when (annotation.getCOSName(COSName.SUBTYPE)?.name) {
                "Popup" -> return@forEach
                "Link" -> if (!follow(copy, original, copies)) return@forEach
            }
            new.add(copy)
        }
        cosObject.setItem(COSName.ANNOTS, new)
    }

    /** Leads a link to the copy of its page. False when that page is not in this file. */
    private fun follow(annotation: COSDictionary, original: PDDocument, copies: Map<COSDictionary, PDPage>): Boolean {
        val link = PDAnnotationLink(annotation)
        val destination = try {
            link.destination ?: (link.action as? PDActionGoTo)?.destination ?: return link.action != null
        } catch (_: IOException) {
            return false
        }
        val item = PDOutlineItem().apply { setDestination(destination) }
        val page = original.pageOf(item)?.let { copies[it.cosObject] } ?: return false
        annotation.removeItem(COSName.A)
        annotation.setItem(
            COSName.DEST,
            COSArray().apply {
                add(page.cosObject)
                add(COSName.getPDFName("Fit"))
            }
        )
        return true
    }

    /** A page can take its size, direction and fonts from the group it is in. It is about to leave that group. */
    private fun PDPage.ownWhatItInherits() {
        val size = mediaBox
        val visible = cropBox
        val turned = rotation
        val used = resources
        mediaBox = size
        cropBox = visible
        rotation = turned
        if (used != null) resources = used
    }

    private fun COSBase.resolved(): COSBase? = (this as? COSObject)?.`object` ?: this
}
