package com.ta7weel.feature.convert

import androidx.compose.runtime.Immutable
import com.ta7weel.engine.api.PagePick
import com.ta7weel.engine.api.Turn

/** One page of the new file. [id] stays the same wherever the page goes. */
@Immutable
internal data class PageItem(val id: Int, val pick: PagePick, val selected: Boolean = false)

/** The pages of the new file, in the order the user gave them. Every change makes a new list. */
@Immutable
internal data class PageList(
    val items: List<PageItem> = emptyList(),
    private val original: List<PagePick> = emptyList()
) {
    val selected get() = items.count { it.selected }
    val total get() = original.size
    val isChanged get() = items.map { it.pick } != original

    /** Whether the selected pages start a new file already, so that one button can do both. */
    val selectedStart get() = items.any { it.selected } && items.none { it.selected && !it.pick.startsFile }

    /** The first page starts a file by itself. */
    val canStartFile get() = items.drop(1).any { it.selected }

    fun toggle(id: Int) = change { if (it.id == id) it.copy(selected = !it.selected) else it }

    fun selectAll(selected: Boolean) = change { it.copy(selected = selected) }

    fun turnSelected() = changeSelected { it.copy(turn = Turn.entries[(it.turn.ordinal + 1) % Turn.entries.size]) }

    fun startFileAtSelected(): PageList {
        val starts = !selectedStart
        return changeSelected { it.copy(startsFile = starts) }
    }

    /** At least one page always stays, because there is no file without one. */
    fun removeSelected(): PageList {
        val rest = items.filterNot { it.selected }
        return if (rest.isEmpty()) this else copy(items = rest)
    }

    /** Moves each selected page one place to the front. Those that are there already stay. */
    fun moveEarlier() = copy(items = items.shifted())

    fun moveLater() = copy(items = items.reversed().shifted().reversed())

    private fun List<PageItem>.shifted(): List<PageItem> {
        val list = toMutableList()
        for (index in 1 until list.size) {
            if (list[index].selected && !list[index - 1].selected) {
                list[index] = list[index - 1].also { list[index - 1] = list[index] }
            }
        }
        return list
    }

    /** Puts a page where another one is now. The pages in between make room. */
    fun move(id: Int, toPlaceOf: Int): PageList {
        val from = items.indexOfFirst { it.id == id }
        val to = items.indexOfFirst { it.id == toPlaceOf }
        if (from < 0 || to < 0 || from == to) return this
        return copy(items = items.toMutableList().apply { add(to, removeAt(from)) })
    }

    fun reset() = of(original)

    private fun changeSelected(change: (PagePick) -> PagePick) =
        change { if (it.selected) it.copy(pick = change(it.pick)) else it }

    private fun change(change: (PageItem) -> PageItem) = copy(items = items.map(change))

    companion object {
        fun of(picks: List<PagePick>) = PageList(picks.mapIndexed { id, pick -> PageItem(id, pick) }, picks)
    }
}
