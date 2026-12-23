package com.ta7weel.app

import android.annotation.SuppressLint
import android.content.Context
import com.ta7weel.core.database.HistoryDatabase
import com.ta7weel.core.designsystem.R as DesignR
import com.ta7weel.engine.api.ConversionPlanner
import com.ta7weel.engine.api.PageViewer
import com.ta7weel.engine.api.Passwords
import com.ta7weel.engine.document.DocumentConverter
import com.ta7weel.engine.document.PhonePageViewer
import com.ta7weel.engine.document.text.DocumentFonts
import com.ta7weel.engine.ffmpeg.FfmpegConverter
import com.ta7weel.engine.image.ImageConverter
import com.ta7weel.engine.media.MediaConverter
import com.ta7weel.engine.office.OfficeConverter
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
    fun conversionPlanner(
        @ApplicationContext context: Context,
        database: HistoryDatabase,
        passwords: Passwords
    ): ConversionPlanner {
        val ffmpeg = FfmpegConverter(context)
        return ConversionPlanner(
            converters = listOf(
                ImageConverter.create(context, openers = listOf(ffmpeg.tiff)),
                MediaConverter(context),
                DocumentConverter.create(context, documentFonts(context), passwords),
                OfficeConverter(context),
                ffmpeg
            ),
            cache = StoredCapabilities(database.encoderCapabilities(), StoredCapabilities.versionOf(context))
        )
    }

    @Provides
    @Singleton
    fun passwords() = Passwords()

    @Provides
    @Singleton
    fun pageViewer(@ApplicationContext context: Context): PageViewer = PhonePageViewer(context)

    /** The letters of the app itself are the letters of the PDFs it writes. A font opens like any other raw file. */
    @SuppressLint("ResourceType")
    private fun documentFonts(context: Context) = DocumentFonts(
        latin = { context.resources.openRawResource(DesignR.font.plex_sans_regular) },
        latinBold = { context.resources.openRawResource(DesignR.font.plex_sans_semibold) },
        arabic = { context.resources.openRawResource(DesignR.font.plex_sans_arabic_regular) },
        arabicBold = { context.resources.openRawResource(DesignR.font.plex_sans_arabic_semibold) }
    )
}
