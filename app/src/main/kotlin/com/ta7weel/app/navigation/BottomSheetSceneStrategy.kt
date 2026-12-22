package com.ta7weel.app.navigation

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetState
import androidx.compose.runtime.Composable
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavMetadataKey
import androidx.navigation3.runtime.get
import androidx.navigation3.runtime.metadata
import androidx.navigation3.scene.OverlayScene
import androidx.navigation3.scene.Scene
import androidx.navigation3.scene.SceneStrategy
import androidx.navigation3.scene.SceneStrategyScope
import com.ta7weel.core.designsystem.component.Ta7weelBottomSheet
import com.ta7weel.core.designsystem.component.rememberSheetState

/** Shows an entry in a bottom sheet, with the screen it came from still visible behind it. */
class BottomSheetSceneStrategy<T : Any> : SceneStrategy<T> {
    override fun SceneStrategyScope<T>.calculateScene(entries: List<NavEntry<T>>): Scene<T>? {
        val front = entries.lastOrNull() ?: return null
        if (front.metadata[SheetKey] == null || entries.size < 2) return null
        return BottomSheetScene(front, entries.dropLast(1), onBack)
    }

    object SheetKey : NavMetadataKey<Unit>

    companion object {
        fun sheet(): Map<String, Any> = metadata { put(SheetKey, Unit) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
private class BottomSheetScene<T : Any>(
    private val entry: NavEntry<T>,
    override val previousEntries: List<NavEntry<T>>,
    private val onBack: () -> Unit
) : OverlayScene<T> {
    private var sheet: SheetState? = null

    override val key: Any = entry.contentKey
    override val entries: List<NavEntry<T>> = listOf(entry)
    override val overlaidEntries: List<NavEntry<T>> = previousEntries

    override val content: @Composable () -> Unit = {
        val state = rememberSheetState()
        sheet = state
        Ta7weelBottomSheet(onDismissRequest = onBack, state = state) { entry.Content() }
    }

    /** Lets the sheet slide away when a button inside it closes it. */
    override suspend fun onRemove() {
        sheet?.hide()
    }

    override fun equals(other: Any?): Boolean =
        other is BottomSheetScene<*> && entry == other.entry && previousEntries == other.previousEntries

    override fun hashCode(): Int = 31 * entry.hashCode() + previousEntries.hashCode()
}
