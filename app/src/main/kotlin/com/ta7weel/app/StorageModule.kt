package com.ta7weel.app

import android.content.Context
import com.ta7weel.core.database.HistoryDatabase
import com.ta7weel.core.database.PresetDatabase
import com.ta7weel.core.files.CrashReports
import com.ta7weel.core.files.InputReader
import com.ta7weel.core.files.Publisher
import com.ta7weel.core.files.StagingArea
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** One of each for the whole app. The job system is their main user. */
@Module
@InstallIn(SingletonComponent::class)
object StorageModule {
    @Provides
    @Singleton
    fun historyDatabase(@ApplicationContext context: Context) = HistoryDatabase.open(context)

    @Provides
    @Singleton
    fun presetDatabase(@ApplicationContext context: Context) = PresetDatabase.open(context)

    @Provides
    @Singleton
    fun stagingArea(@ApplicationContext context: Context) = StagingArea(context)

    @Provides
    @Singleton
    fun publisher(@ApplicationContext context: Context) = Publisher(context)

    @Provides
    @Singleton
    fun inputReader(@ApplicationContext context: Context) = InputReader(context)

    @Provides
    @Singleton
    fun crashReports(@ApplicationContext context: Context) = CrashReports(context)
}
