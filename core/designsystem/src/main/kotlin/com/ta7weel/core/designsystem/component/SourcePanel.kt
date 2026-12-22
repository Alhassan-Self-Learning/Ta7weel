package com.ta7weel.core.designsystem.component

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.ta7weel.core.designsystem.theme.Spacing
import com.ta7weel.core.designsystem.theme.Ta7weelTheme

private val TargetWidth = 44.dp
private val PointDepth = 26.dp
private val SeamGap = 6.dp

/**
 * The capsule at the size of a panel: the user's files are the copper half, and the green half waits.
 * The home screen's one large button.
 */
@Composable
fun SourcePanel(
    title: String,
    supporting: String,
    @DrawableRes icon: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = Ta7weelTheme.formatColors
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.background,
        contentColor = colors.onSourceContainer
    ) {
        Column(
            modifier = Modifier
                .drawBehind {
                    val depth = PointDepth.toPx()
                    val seam = size.width - TargetWidth.toPx() - depth
                    drawInReadingDirection {
                        drawPath(
                            chevronPath(0f, seam, size, notched = false, pointed = true, depth),
                            colors.sourceContainer
                        )
                        drawPath(
                            chevronPath(
                                seam + SeamGap.toPx(),
                                size.width,
                                size,
                                notched = true,
                                pointed = false,
                                depth
                            ),
                            colors.target
                        )
                    }
                }
                .heightIn(min = 188.dp)
                .padding(start = Spacing.xl, top = Spacing.xl, bottom = Spacing.xl)
                .padding(end = TargetWidth + PointDepth + Spacing.s),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Icon(painterResource(icon), contentDescription = null, Modifier.size(40.dp))
            Column(Modifier.padding(top = Spacing.xl)) {
                Text(title, style = MaterialTheme.typography.headlineMedium)
                Text(supporting, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
