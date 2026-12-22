package com.ta7weel.core.designsystem.gallery

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Density
import com.ta7weel.core.designsystem.R
import com.ta7weel.core.designsystem.component.OptionChip
import com.ta7weel.core.designsystem.component.ScreenLayout
import com.ta7weel.core.designsystem.component.SectionTitle
import com.ta7weel.core.designsystem.theme.Spacing
import com.ta7weel.core.designsystem.theme.Ta7weelTheme

/** Every component on one screen, for checking them on a real phone. Debug builds only. */
@Composable
fun GalleryScreen(onBack: () -> Unit) {
    val systemDark = isSystemInDarkTheme()
    var dark by rememberSaveable { mutableStateOf(systemDark) }
    var large by rememberSaveable { mutableStateOf(false) }
    val density = LocalDensity.current
    val shown = if (large) Density(density.density, fontScale = 2f) else density

    Ta7weelTheme(darkTheme = dark) {
        Surface {
            ScreenLayout(stringResource(R.string.ds_gallery_title), onBack = onBack) {
                Row(
                    modifier = Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.s),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.s)
                ) {
                    OptionChip(stringResource(R.string.ds_gallery_dark), dark, { dark = !dark })
                    OptionChip(stringResource(R.string.ds_gallery_large), large, { large = !large })
                }
                CompositionLocalProvider(LocalDensity provides shown) {
                    LazyColumn(
                        modifier = Modifier.navigationBarsPadding(),
                        contentPadding = PaddingValues(Spacing.screen),
                        verticalArrangement = Arrangement.spacedBy(Spacing.xxl)
                    ) {
                        items(specimens, key = { it.name }) { specimen ->
                            Column(verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
                                SectionTitle(specimen.name)
                                specimen.content()
                            }
                        }
                    }
                }
            }
        }
    }
}
