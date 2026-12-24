package com.ta7weel.engine.media

import android.graphics.Color
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * The formula of `StandardColors.kt` again, in Kotlin. Where a device already draws HDR a little wrong, this says what
 * has to come out of the engine then.
 */
internal fun standardColorByHand(shown: Int, curve: Curve): Int {
    val stored = listOf(Color.red(shown), Color.green(shown), Color.blue(shown)).map { it / 255.0 }
    val light = (if (curve == Curve.Pq) stored.map(::fromPq) else fromHlg(stored)).map { it / 203 }
    val wide = listOf(
        1.660491 * light[0] - 0.587641 * light[1] - 0.072850 * light[2],
        -0.124550 * light[0] + 1.132900 * light[1] - 0.008349 * light[2],
        -0.018151 * light[0] - 0.100579 * light[1] + 1.118730 * light[2]
    ).map { it.coerceAtLeast(0.0) }
    val most = wide.max().coerceAtLeast(0.000001)
    val squeezed = if (most < 0.8) most else 0.8 + 0.2 * (1 - exp((0.8 - most) / 0.2))
    val (red, green, blue) = wide.map { ((it * squeezed / most).pow(1 / 2.4) * 255).roundToInt().coerceIn(0, 255) }
    return Color.rgb(red, green, blue)
}

private fun fromPq(stored: Double): Double {
    val p = stored.pow(1 / 78.84375)
    return 10_000 * ((p - 0.8359375).coerceAtLeast(0.0) / (18.8515625 - 18.6875 * p)).pow(1 / 0.1593017578125)
}

private fun fromHlg(stored: List<Double>): List<Double> {
    val scene = stored.map {
        if (it <= 0.5) it * it / 3 else (exp((it - 0.55991073) / 0.17883277) + 0.28466892) / 12
    }
    val brightness = 0.2627 * scene[0] + 0.6780 * scene[1] + 0.0593 * scene[2]
    return scene.map { 1000 * brightness.coerceAtLeast(0.000001).pow(0.2) * it }
}
