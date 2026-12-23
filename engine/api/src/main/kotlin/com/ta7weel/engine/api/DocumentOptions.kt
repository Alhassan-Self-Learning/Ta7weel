package com.ta7weel.engine.api

import org.json.JSONArray
import org.json.JSONObject

/** The page of a new PDF, in points. There are 72 in an inch. */
enum class Paper(val width: Int, val height: Int) {
    A4(595, 842),
    Letter(612, 792),

    /** Each page has the shape of its picture, and is about as large as A4. For text it is the same as A4. */
    Picture(595, 842)
}

enum class PageMargin(val points: Int) { None(0), Narrow(18), Wide(54) }

/** How many dots an inch of a page gets when it becomes a picture. */
enum class PageDetail(val dotsPerInch: Int) { Screen(96), Standard(150), Print(300) }

/** One page of the result. [file] and [page] count from zero. */
data class PagePick(
    val file: Int,
    val page: Int,
    /** Added to the way the page is turned already. */
    val turn: Turn = Turn.None,
    /** A new PDF starts with this page. */
    val startsFile: Boolean = false
)

/** The part of [ConversionOptions] that is about pages. */
data class DocumentOptions(
    val paper: Paper = Paper.A4,
    /** Null is the usual one: narrow for pictures and wide for text. */
    val margin: PageMargin? = null,
    val detail: PageDetail = PageDetail.Standard,
    /** Every page becomes a PDF of its own. */
    val everyPage: Boolean = false,
    /** Null takes every page of every file as it is. Belongs to one job, and never to a preset. */
    val pages: List<PagePick>? = null,
    /** For each file the key that [Passwords] knows, or null when it is not locked. Never the password itself. */
    val passwordKeys: List<String?> = emptyList()
) {
    internal fun toJson(): JSONObject = JSONObject()
        .put(PAPER, paper.name)
        .put(MARGIN, margin?.name)
        .put(DETAIL, detail.name)
        .put(EVERY_PAGE, everyPage)
        .put(PAGES, pages?.let(PagePicks::encode))
        .put(
            PASSWORD_KEYS,
            passwordKeys.takeIf {
                it.isNotEmpty()
            }?.let { keys -> JSONArray(keys.map { it.orEmpty() }) }
        )

    internal companion object {
        private const val PAPER = "paper"
        private const val MARGIN = "margin"
        private const val DETAIL = "detail"
        private const val EVERY_PAGE = "every_page"
        private const val PAGES = "pages"
        private const val PASSWORD_KEYS = "password_keys"

        fun fromJson(json: JSONObject?): DocumentOptions = json?.run {
            val keys = optJSONArray(PASSWORD_KEYS)
            DocumentOptions(
                paper = Paper.entries.find { it.name == optString(PAPER) } ?: Paper.A4,
                margin = PageMargin.entries.find { it.name == optString(MARGIN) },
                detail = PageDetail.entries.find { it.name == optString(DETAIL) } ?: PageDetail.Standard,
                everyPage = optBoolean(EVERY_PAGE),
                pages = optString(PAGES).ifEmpty { null }?.let(PagePicks::decode),
                passwordKeys = keys?.let { list -> List(list.length()) { list.getString(it).ifEmpty { null } } }
                    .orEmpty()
            )
        } ?: DocumentOptions()
    }
}

/**
 * Writes pages as runs, so that a book of a thousand pages stays one short word: `0:0-999`.
 *
 * `|` starts a new PDF, and `r90` turns.
 */
internal object PagePicks {
    private val run = Regex("(\\|)?(\\d{1,6}):(\\d{1,7})(?:-(\\d{1,7}))?(?:r(\\d{1,3}))?")

    fun encode(picks: List<PagePick>): String {
        val runs = mutableListOf<Pair<PagePick, Int>>()
        for (pick in picks) {
            val (first, count) = runs.lastOrNull() ?: (null to 0)
            if (first != null && !pick.startsFile &&
                pick == first.copy(page = first.page + count, startsFile = false)
            ) {
                runs[runs.lastIndex] = first to count + 1
            } else {
                runs += pick to 1
            }
        }
        return runs.joinToString(",") { (first, count) ->
            val start = if (first.startsFile) "|" else ""
            val end = if (count > 1) "-${first.page + count - 1}" else ""
            val turn = if (first.turn == Turn.None) "" else "r${first.turn.degrees}"
            "$start${first.file}:${first.page}$end$turn"
        }
    }

    /** Fails for a text that [encode] did not write. Taking other pages than the user chose would be worse. */
    fun decode(text: String): List<PagePick> = text.split(',').flatMap { part ->
        val match = requireNotNull(run.matchEntire(part)) { "Not a list of pages" }
        val (start, file, first, last, turn) = match.destructured
        val degrees = turn.ifEmpty { "0" }.toInt()
        val pages = first.toInt()..(last.ifEmpty { first }).toInt()
        require(pages.count() in 1..MOST_PAGES) { "Not a list of pages" }
        pages.map { page ->
            PagePick(
                file.toInt(),
                page,
                requireNotNull(Turn.entries.find { it.degrees == degrees }) { "Not a list of pages" },
                startsFile = start.isNotEmpty() && page == pages.first
            )
        }
    }

    private const val MOST_PAGES = 1_000_000
}
