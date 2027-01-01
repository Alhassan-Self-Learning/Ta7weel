package com.ta7weel.app

import androidx.compose.runtime.saveable.SaverScope
import com.ta7weel.app.navigation.Destination
import com.ta7weel.app.navigation.Navigator
import com.ta7weel.app.navigation.Route
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigatorTest {
    private val navigator = Navigator()

    @Test
    fun goingBackLeadsHomeFirst() {
        navigator.select(Destination.Library)
        navigator.open(Route.FileDetail("a"))
        assertEquals(listOf(Route.Convert, Route.Library, Route.FileDetail("a")), navigator.backStack)
        navigator.back()
        assertEquals(listOf(Route.Convert, Route.Library), navigator.backStack)
        navigator.back()
        assertEquals(listOf(Route.Convert), navigator.backStack)
    }

    @Test
    fun eachDestinationRemembersItsPlace() {
        navigator.select(Destination.Activity)
        navigator.open(Route.JobDetail("a"))
        navigator.select(Destination.Library)
        navigator.select(Destination.Activity)
        assertEquals(Route.JobDetail("a"), navigator.backStack.last())
        navigator.select(Destination.Activity)
        assertEquals(Route.Activity, navigator.backStack.last())
    }

    @Test
    fun anotherDetailReplacesTheOpenOne() {
        navigator.select(Destination.Activity)
        navigator.open(Route.JobDetail("a"))
        navigator.open(Route.JobDetail("b"))
        navigator.open(Route.JobDetail("b"))
        assertEquals(listOf(Route.Convert, Route.Activity, Route.JobDetail("b")), navigator.backStack)
    }

    /** The page stays open behind the list of tasks, and behind the sheet with its videos. */
    @Test
    fun theBrowserIsOpenUntilItIsLeft() {
        navigator.open(Route.Browser)
        navigator.open(Route.Intake())
        navigator.select(Destination.Activity)
        assertTrue(navigator.isOpen(Route.Browser))
        val saved = with(Navigator.Saver) { SaverScope { true }.save(navigator) }
        assertTrue(checkNotNull(Navigator.Saver.restore(checkNotNull(saved))).isOpen(Route.Browser))
        navigator.select(Destination.Convert)
        navigator.back()
        assertEquals(Route.Browser, navigator.backStack.last())
        navigator.back()
        assertFalse(navigator.isOpen(Route.Browser))
    }

    @Test
    fun survivesBeingClosedByAndroid() {
        navigator.select(Destination.Library)
        navigator.open(Route.FileDetail("folder/with slash"))
        navigator.open(Route.Settings)
        val saved = with(Navigator.Saver) { SaverScope { true }.save(navigator) }
        val restored = checkNotNull(Navigator.Saver.restore(checkNotNull(saved)))
        assertEquals(navigator.backStack, restored.backStack)
        assertEquals(Destination.Library, restored.current)
    }
}
