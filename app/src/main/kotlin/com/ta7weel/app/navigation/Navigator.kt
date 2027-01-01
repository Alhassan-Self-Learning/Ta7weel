package com.ta7weel.app.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue

/**
 * Where the user is. Each destination remembers its own open screens, and going back from Activity or
 * Library leads home before it leaves the app.
 */
@Stable
class Navigator private constructor(current: Destination, private val stacks: Map<Destination, MutableList<Route>>) {
    constructor() : this(Destination.Convert, Destination.entries.associateWith { mutableStateListOf(it.start) })

    var current: Destination by mutableStateOf(current)
        private set

    /** Every screen from home to the one in front. */
    val backStack: List<Route> by derivedStateOf {
        val own = stacks.getValue(this.current)
        if (this.current == Destination.Convert) own.toList() else listOf(Route.Convert) + own
    }

    /** Choosing the destination that is already open returns to its first screen. */
    fun select(destination: Destination) {
        if (destination == current) {
            stacks.getValue(destination).let { while (it.size > 1) it.removeAt(it.lastIndex) }
        }
        current = destination
    }

    /** Opens the list of jobs itself, whatever was open there before. */
    fun showJobs() {
        select(Destination.Activity)
        select(Destination.Activity)
    }

    /** Opens [route] in front. A detail replaces the detail that is already open, as in a list beside it. */
    fun open(route: Route) {
        val stack = stacks.getValue(current)
        if (stack.last() == route) return
        if (stack.size > 1 && stack.last()::class == route::class) stack.removeAt(stack.lastIndex)
        stack.add(route)
    }

    /** Also when another destination is in front of it. */
    fun isOpen(route: Route): Boolean = stacks.values.any { route in it }

    fun back() {
        val stack = stacks.getValue(current)
        if (stack.size > 1) stack.removeAt(stack.lastIndex) else current = Destination.Convert
    }

    companion object {
        /** The current destination, then one line of routes for each destination. */
        val Saver: Saver<Navigator, Any> = listSaver(
            save = { navigator ->
                listOf(navigator.current.name) +
                    Destination.entries.map {
                        navigator.stacks.getValue(it).joinToString("\n", transform = Route::encode)
                    }
            },
            restore = { saved ->
                Navigator(
                    Destination.valueOf(saved.first()),
                    Destination.entries.zip(saved.drop(1)).associate { (destination, routes) ->
                        destination to mutableStateListOf(*routes.lines().map(Route::decode).toTypedArray())
                    }
                )
            }
        )
    }
}

@Composable
fun rememberNavigator(): Navigator = rememberSaveable(saver = Navigator.Saver) { Navigator() }
