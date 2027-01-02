package com.ta7weel.app

import android.content.Context
import com.ta7weel.core.settings.AppearanceSettings
import com.ta7weel.core.settings.BrowserPlaces
import com.ta7weel.core.settings.PlaceStore
import com.ta7weel.core.settings.SettingsStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object SettingsModule {
    @Provides
    @Singleton
    fun appearanceSettings(@ApplicationContext context: Context) = AppearanceSettings(context)

    @Provides
    @Singleton
    fun settingsStore(@ApplicationContext context: Context) = SettingsStore(context)

    @Provides
    @Singleton
    fun browserPlaces(@ApplicationContext context: Context) =
        BrowserPlaces(PlaceStore.bookmarks(context), PlaceStore.visited(context))
}
