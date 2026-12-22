package com.ta7weel.core.designsystem.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import com.ta7weel.core.designsystem.theme.Spacing

/** One thing known about a file or a job, such as its size. */
@Immutable
data class Fact(val label: String, val value: String)

/** Names on one side and values on the other. A long pair wraps onto two lines. */
@Composable
fun FactList(facts: List<Fact>, modifier: Modifier = Modifier) {
    Column(modifier) {
        facts.forEachIndexed { index, fact ->
            if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = Spacing.m)
                    .semantics(mergeDescendants = true) {},
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    fact.label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(end = Spacing.l)
                )
                Text(fact.value, style = MaterialTheme.typography.titleSmall)
            }
        }
    }
}
