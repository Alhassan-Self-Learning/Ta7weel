package com.ta7weel.app

import android.content.Context
import com.ta7weel.core.settings.AppearanceSettings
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
}
