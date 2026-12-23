package com.ta7weel.feature.convert

import com.ta7weel.engine.api.PagePick
import com.ta7weel.engine.api.Turn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PageListTest {
    private val five = PageList.of(List(5) { PagePick(0, it) })

    private fun PageList.select(vararg pages: Int) = pages.fold(this) { list, page -> list.toggle(page) }
    private val PageList.order get() = items.map { it.pick.page }

    @Test
    fun selectedPagesMoveTogetherAndStopAtTheEnds() {
        val list = five.select(1, 2, 4)
        assertEquals(listOf(1, 2, 0, 4, 3), list.moveEarlier().order)
        assertEquals(listOf(1, 2, 4, 0, 3), list.moveEarlier().moveEarlier().order)
        assertEquals(listOf(1, 2, 4, 0, 3), (1..9).fold(list) { all, _ -> all.moveEarlier() }.order)
        assertEquals(listOf(0, 3, 1, 2, 4), list.moveLater().order)
    }

    @Test
    fun aDraggedPagePushesTheOthersAside() {
        assertEquals(listOf(1, 2, 3, 0, 4), five.move(0, 3).order)
        assertEquals(listOf(3, 0, 1, 2, 4), five.move(3, 0).order)
        assertEquals(five, five.move(2, 2))
        assertEquals(five, five.move(9, 2))
    }

    @Test
    fun turnsAddUpAndEndWhereTheyBegan() {
        val once = five.select(1).turnSelected()
        assertEquals(Turn.Right, once.items[1].pick.turn)
        assertTrue(once.isChanged)
        assertFalse(once.turnSelected().turnSelected().turnSelected().isChanged)
    }

    @Test
    fun atLeastOnePageStays() {
        assertEquals(listOf(0, 2), five.select(1, 3, 4).removeSelected().order)
        val all = five.selectAll(true)
        assertEquals(all, all.removeSelected())
    }

    @Test
    fun aNewFileStartsAtTheSelectedPagesAndCanBeUndone() {
        val list = five.select(2, 4).startFileAtSelected()
        assertEquals(listOf(2, 4), list.items.filter { it.pick.startsFile }.map { it.id })
        assertTrue(list.selectedStart)
        assertEquals(five.items.map { it.pick }, list.startFileAtSelected().items.map { it.pick })
        assertFalse("The first page starts one anyway", five.select(0).canStartFile)
    }

    @Test
    fun everythingCanBeUndone() {
        val changed = five.select(0, 1).removeSelected().move(4, 2).turnSelected()
        assertTrue(changed.isChanged)
        assertEquals(five, changed.reset())
        assertFalse("Selecting changes nothing", five.selectAll(true).isChanged)
    }
}
