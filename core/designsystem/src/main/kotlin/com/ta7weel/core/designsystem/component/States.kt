package com.ta7weel.core.designsystem.component

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ta7weel.core.designsystem.R
import com.ta7weel.core.designsystem.theme.Spacing

/** Nothing here yet. Says what will appear and how to make it appear. */
@Composable
fun EmptyState(
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: () -> Unit = {}
) {
    MessageState(title, body, broken = false, modifier) {
        if (actionLabel != null) QuietButton(actionLabel, onAction)
    }
}

/** Something went wrong. Says what, and offers the one step that helps. */
@Composable
fun ErrorState(
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: () -> Unit = {}
) {
    MessageState(title, body, broken = true, modifier) {
        if (actionLabel != null) QuietButton(actionLabel, onAction)
    }
}

@Composable
private fun MessageState(
    title: String,
    body: String,
    broken: Boolean,
    modifier: Modifier,
    action: @Composable () -> Unit
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = Spacing.xl, vertical = Spacing.xxl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.l)
    ) {
        HollowCapsule(broken)
        Column(
            modifier = Modifier.widthIn(max = 340.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Spacing.xs)
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() }
            )
            Text(
                body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
        action()
    }
}

/** Rows that are still being read from the phone. */
@Composable
fun LoadingState(modifier: Modifier = Modifier, rows: Int = 4) {
    val label = stringResource(R.string.ds_loading)
    val pulse by rememberInfiniteTransition(label = "loading").animateFloat(
        initialValue = 1f,
        targetValue = 0.45f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 900), RepeatMode.Reverse),
        label = "pulse"
    )
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clearAndSetSemantics { contentDescription = label }
            .graphicsLayer { alpha = pulse },
        verticalArrangement = Arrangement.spacedBy(Spacing.xl)
    ) {
        repeat(rows) { row ->
            Column(
                modifier = Modifier.padding(horizontal = Spacing.l),
                verticalArrangement = Arrangement.spacedBy(Spacing.m)
            ) {
                Placeholder(Modifier.fillMaxWidth(if (row % 2 == 0) 0.72f else 0.54f).height(18.dp))
                Placeholder(Modifier.size(width = 112.dp, height = 24.dp))
            }
        }
    }
}

@Composable
private fun Placeholder(modifier: Modifier) {
    Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.shapes.small))
}

/** A line about the state of the phone that affects this screen, such as no connection. [actions] are what helps. */
@Composable
fun Notice(
    text: String,
    @DrawableRes icon: Int,
    modifier: Modifier = Modifier,
    actions: List<RowAction> = emptyList()
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
    ) {
        Row(
            modifier = Modifier.padding(Spacing.m),
            horizontalArrangement = Arrangement.spacedBy(Spacing.m)
        ) {
            Icon(painterResource(icon), contentDescription = null, Modifier.size(22.dp))
            Column {
                Text(text, style = MaterialTheme.typography.bodyMedium)
                if (actions.isNotEmpty()) {
                    FlowRow { actions.forEach { InlineButton(it.label, it.onClick) } }
                }
            }
        }
    }
}
