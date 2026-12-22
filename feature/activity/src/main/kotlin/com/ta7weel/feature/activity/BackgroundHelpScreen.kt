package com.ta7weel.feature.activity

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.ta7weel.core.designsystem.component.QuietButton
import com.ta7weel.core.designsystem.component.ScreenLayout
import com.ta7weel.core.designsystem.format.rememberValueFormatter
import com.ta7weel.core.designsystem.theme.Sizes
import com.ta7weel.core.designsystem.theme.Spacing

/** One thing to change, and the page where that is done. */
private class HelpStep(
    @param:StringRes val title: Int,
    @param:StringRes val body: Int,
    @param:StringRes val button: Int,
    val setting: PhoneSetting
)

private val openApp = R.string.activity_help_open_app
private val openBattery = R.string.activity_help_open_battery

private val PhoneMaker.steps: List<HelpStep>
    get() = when (this) {
        PhoneMaker.Xiaomi -> listOf(
            HelpStep(
                R.string.activity_help_xiaomi_battery,
                R.string.activity_help_xiaomi_battery_body,
                openBattery,
                PhoneSetting.XiaomiBattery
            ),
            HelpStep(
                R.string.activity_help_xiaomi_autostart,
                R.string.activity_help_xiaomi_autostart_body,
                R.string.activity_help_open_autostart,
                PhoneSetting.XiaomiAutostart
            ),
            HelpStep(
                R.string.activity_help_xiaomi_unused,
                R.string.activity_help_xiaomi_unused_body,
                openApp,
                PhoneSetting.AppInfo
            )
        )

        PhoneMaker.Samsung -> listOf(
            HelpStep(
                R.string.activity_help_samsung_sleep,
                R.string.activity_help_samsung_sleep_body,
                openBattery,
                PhoneSetting.SamsungBattery
            ),
            HelpStep(
                R.string.activity_help_unrestricted,
                R.string.activity_help_unrestricted_body,
                openApp,
                PhoneSetting.AppInfo
            )
        )

        PhoneMaker.Other -> listOf(
            HelpStep(
                R.string.activity_help_unrestricted,
                R.string.activity_help_unrestricted_body,
                openApp,
                PhoneSetting.AppInfo
            )
        )
    }

/** What to change so that the phone lets Ta7weel finish. [offerStrongest] adds the last resort of Android itself. */
@Composable
fun BackgroundHelpScreen(
    maker: PhoneMaker,
    offerStrongest: Boolean,
    onBack: () -> Unit,
    onOpen: (PhoneSetting) -> Unit,
    modifier: Modifier = Modifier
) {
    val strongest = HelpStep(
        R.string.activity_help_optimization,
        R.string.activity_help_optimization_body,
        R.string.activity_help_open_optimization,
        PhoneSetting.IgnoreOptimization
    )
    val format = rememberValueFormatter()
    ScreenLayout(stringResource(R.string.activity_help_title), modifier, onBack = onBack) {
        Column(
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .widthIn(max = Sizes.readableWidth)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Spacing.screen)
                .padding(bottom = Spacing.xl),
            verticalArrangement = Arrangement.spacedBy(Spacing.l)
        ) {
            Text(stringResource(R.string.activity_help_body), style = MaterialTheme.typography.bodyLarge)
            (maker.steps + listOfNotNull(strongest.takeIf { offerStrongest })).forEachIndexed { index, step ->
                Step(format.count(index + 1), step) { onOpen(step.setting) }
            }
            Text(
                stringResource(R.string.activity_help_names),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun Step(number: String, step: HelpStep, onOpen: () -> Unit) {
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceBright) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(Spacing.l),
            horizontalArrangement = Arrangement.spacedBy(Spacing.l)
        ) {
            Text(
                number,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.primary
            )
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                Text(stringResource(step.title), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(step.body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                QuietButton(stringResource(step.button), onOpen)
            }
        }
    }
}
