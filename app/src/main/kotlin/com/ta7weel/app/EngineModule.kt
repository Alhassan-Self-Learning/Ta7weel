package com.ta7weel.app

import android.content.Context
import com.ta7weel.core.database.HistoryDatabase
import com.ta7weel.engine.api.ConversionPlanner
import com.ta7weel.engine.image.ImageConverter
import com.ta7weel.engine.media.MediaConverter
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object EngineModule {
    /** Every engine that converts files comes into this list. Screens and jobs need no change for a new one. */
    @Provides
    @Singleton
    fun conversionPlanner(@ApplicationContext context: Context, database: HistoryDatabase) = ConversionPlanner(
        converters = listOf(ImageConverter.create(context), MediaConverter(context)),
        cache = StoredCapabilities(database.encoderCapabilities(), StoredCapabilities.versionOf(context))
    )
}
