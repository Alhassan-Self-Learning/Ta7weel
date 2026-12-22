package com.ta7weel.core.designsystem.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

object Spacing {
    val xs = 4.dp
    val s = 8.dp
    val m = 12.dp
    val l = 16.dp
    val xl = 24.dp
    val xxl = 32.dp

    /** The space between content and the edge of the screen. */
    val screen = 20.dp
}

object Sizes {
    /** The smallest area a finger can reliably hit. */
    val touch = 48.dp

    /** The height of the main button on a screen. */
    val mainButton = 56.dp

    /** From this width the app shows two panes and a side rail. An unfolded phone is wide enough. */
    val twoPaneWidth = 600.dp

    /** Text and forms stop growing here, so lines stay readable on a tablet. */
    val readableWidth = 640.dp
}

internal val Ta7weelShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(32.dp)
)
