package com.ta7weel.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.ta7weel.core.database.HistoryDatabase
import com.ta7weel.core.designsystem.format.ValueFormatter
import com.ta7weel.core.files.InputReader
import com.ta7weel.core.files.Publisher
import com.ta7weel.core.files.StagingArea
import com.ta7weel.core.jobs.JobEnvironment
import com.ta7weel.core.jobs.JobSettings
import com.ta7weel.core.jobs.JobSystem
import com.ta7weel.core.settings.LanguageSettings
import com.ta7weel.core.settings.SettingsStore
import com.ta7weel.engine.api.ConversionPlanner
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import kotlin.time.Duration.Companion.days
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

@Module
@InstallIn(SingletonComponent::class)
object JobsModule {
    @Provides
    @Singleton
    internal fun jobSystem(
        @ApplicationContext context: Context,
        database: HistoryDatabase,
        staging: StagingArea,
        publisher: Publisher,
        inputs: InputReader,
        settings: SettingsStore,
        planner: ConversionPlanner,
        downloads: DownloadWork
    ): JobSystem = JobSystem.create(
        context = context,
        database = database,
        staging = staging,
        publisher = publisher,
        inputs = inputs,
        works = testWorks() + ConversionWork(planner) + downloads,
        environment = AppJobEnvironment(context, settings)
    )
}

/** Gives the job system the settings, language and number style of the app. */
private class AppJobEnvironment(private val context: Context, store: SettingsStore) : JobEnvironment {
    override val settings = store.settings
        .map {
            JobSettings(
                saveFolder = it.saveFolder?.let(Uri::parse),
                wifiOnly = it.wifiOnly,
                parallelDownloads = it.parallelDownloads,
                keepLinksFor = it.linkHistory.days?.days
            )
        }
        .distinctUntilChanged()

    override fun localizedContext(): Context = LanguageSettings.wrap(context)

    override fun formatCount(value: Int): String = formatter().count(value)

    override fun formatPercent(value: Int): String = formatter().percent(value)

    private fun formatter() = ValueFormatter(localizedContext().resources.configuration.locales[0])

    override fun openActivity(): Intent = MainActivity.showJobs(context)
}
