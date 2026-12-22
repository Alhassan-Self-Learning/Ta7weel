package com.ta7weel.app.navigation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavMetadataKey
import androidx.navigation3.runtime.get
import androidx.navigation3.runtime.metadata
import androidx.navigation3.scene.Scene
import androidx.navigation3.scene.SceneStrategy
import androidx.navigation3.scene.SceneStrategyScope
import com.ta7weel.core.designsystem.theme.Spacing

/** On a wide screen, shows a list and the open detail side by side. */
class TwoPaneSceneStrategy<T : Any> : SceneStrategy<T> {
    override fun SceneStrategyScope<T>.calculateScene(entries: List<NavEntry<T>>): Scene<T>? {
        val front = entries.lastOrNull() ?: return null
        val behind = entries.getOrNull(entries.lastIndex - 1)
        return when {
            front.metadata[DetailKey] != null && behind?.metadata?.get(ListKey) != null ->
                TwoPaneScene(behind, front, placeholder = null, previousEntries = entries.dropLast(1))

            front.metadata[ListKey] != null -> front.metadata[ListKey]?.placeholder?.let { placeholder ->
                TwoPaneScene(front, null, placeholder, previousEntries = entries.dropLast(1))
            }

            else -> null
        }
    }

    /** Marks a list. Without a [placeholder] the list has the whole screen until a detail opens. */
    class ListPane(val placeholder: (@Composable () -> Unit)?)

    object ListKey : NavMetadataKey<ListPane>

    object DetailKey : NavMetadataKey<Unit>

    companion object {
        fun listPane(placeholder: (@Composable () -> Unit)? = null): Map<String, Any> =
            metadata { put(ListKey, ListPane(placeholder)) }

        fun detailPane(): Map<String, Any> = metadata { put(DetailKey, Unit) }
    }
}

private data class TwoPaneScene<T : Any>(
    val list: NavEntry<T>,
    val detail: NavEntry<T>?,
    val placeholder: (@Composable () -> Unit)?,
    override val previousEntries: List<NavEntry<T>>
) : Scene<T> {
    /** The key belongs to the list, so opening another detail does not move the list. */
    override val key: Any = list.contentKey

    override val entries: List<NavEntry<T>> = listOfNotNull(list, detail)

    override val content: @Composable () -> Unit = {
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            Box(Modifier.weight(LIST_SHARE).fillMaxHeight()) { list.Content() }
            Surface(
                modifier = Modifier.weight(1f - LIST_SHARE).fillMaxHeight().padding(top = Spacing.s, end = Spacing.s),
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surfaceContainerLow
            ) {
                if (detail != null) detail.Content() else placeholder?.invoke()
            }
        }
    }

    private companion object {
        const val LIST_SHARE = 0.48f
    }
}
