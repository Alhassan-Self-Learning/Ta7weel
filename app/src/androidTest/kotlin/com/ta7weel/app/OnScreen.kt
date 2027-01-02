package com.ta7weel.app

import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.test.platform.app.InstrumentationRegistry

/**
 * What Ta7weel shows now, in all its windows. It is read inside the app, because reading it from outside takes
 * longer than what [ShareOnDeviceTest] measures.
 */
internal object OnScreen {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    /** The texts that are laid out and inside the window. Only on the main thread. */
    fun visibleTexts(): List<String> = roots().flatMap { root ->
        root.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false)
            .filter { it.isInside(root.view) }
            .flatMap { it.texts() }
    }

    fun waitFor(text: String, seconds: Int = 20) = waitUntil("\"$text\" on screen", seconds) {
        onMain { text in visibleTexts() }
    }

    /** A dialog is a window above the others, so its button is the [last] one with a text. */
    fun click(text: String, last: Boolean = false) = onMain {
        val buttons = roots().flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true) }
            .filter { text in it.texts() && SemanticsActions.OnClick in it.config }
        val button = if (last) buttons.last() else buttons.first()
        checkNotNull(button.config[SemanticsActions.OnClick].action).invoke()
    }

    /** For a button that is only a picture. */
    fun clickDescribed(description: String) = onMain {
        val button = roots().flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true) }.first {
            description in it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() &&
                SemanticsActions.OnClick in it.config
        }
        checkNotNull(button.config[SemanticsActions.OnClick].action).invoke()
    }

    /** Presses the button of the keyboard that belongs to the only text field on the screen. */
    fun enter() = onMain {
        val field = roots().flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true) }
            .single { SemanticsActions.OnImeAction in it.config }
        checkNotNull(field.config[SemanticsActions.OnImeAction].action).invoke()
    }

    /** Writes into the only text field on the screen. */
    fun type(text: String) = onMain {
        val field = roots().flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true) }
            .single { SemanticsActions.SetText in it.config }
        checkNotNull(field.config[SemanticsActions.SetText].action).invoke(AnnotatedString(text))
    }

    fun waitUntil(what: String, seconds: Int, condition: () -> Boolean) {
        val end = System.nanoTime() + seconds * 1_000_000_000L
        while (!condition()) {
            if (System.nanoTime() > end) {
                throw AssertionError("Not within $seconds s: $what. On screen: ${onMain { visibleTexts() }}")
            }
            Thread.sleep(50)
        }
    }

    fun <T> onMain(block: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(block) }
        return checkNotNull(result).getOrThrow()
    }

    private fun roots(): List<ViewRootForTest> = WindowInspector.getGlobalWindowViews().flatMap { it.composeRoots() }

    private fun View.composeRoots(): List<ViewRootForTest> = when (this) {
        is ViewRootForTest -> listOf(this)
        is ViewGroup -> (0 until childCount).flatMap { getChildAt(it).composeRoots() }
        else -> emptyList()
    }

    private fun SemanticsNode.isInside(view: View): Boolean {
        val top = positionInRoot.y
        return size.height > 0 && top >= 0 && top + size.height <= view.height
    }

    private fun SemanticsNode.texts() = config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
}
