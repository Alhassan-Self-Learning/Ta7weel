package com.ta7weel.app

import android.content.Context
import com.ta7weel.core.database.HistoryDatabase
import com.ta7weel.core.files.StagingArea
import com.ta7weel.core.network.WebClient
import com.ta7weel.core.settings.SettingsStore
import com.ta7weel.engine.download.FileTransfer
import com.ta7weel.engine.download.StreamDownload
import com.ta7weel.source.api.LinkClassifier
import com.ta7weel.source.api.LinkGuard
import com.ta7weel.source.api.OpenSources
import com.ta7weel.source.direct.DirectResolver
import com.ta7weel.source.open.OpenPlatforms
import dagger.Lazy
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DownloadModule {
    /** The only way to the internet, for every source and every download. */
    @Provides
    @Singleton
    fun webClient(@ApplicationContext context: Context, classifier: Lazy<LinkClassifier>): WebClient = webClient(
        context = context,
        guard = LinkGuard(classifier::get),
        version = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
    )

    /** One for the whole app, because it remembers which platform asked for a break. */
    @Provides
    @Singleton
    fun openSources(web: WebClient, classifier: Lazy<LinkClassifier>): OpenSources =
        OpenPlatforms.create(web, classifier::get)

    @Provides
    internal fun downloadWork(
        @ApplicationContext context: Context,
        classifier: Lazy<LinkClassifier>,
        web: WebClient,
        database: HistoryDatabase,
        staging: StagingArea,
        settings: SettingsStore
    ) = DownloadWork(
        classifier = classifier::get,
        direct = DirectResolver(web, classifier::get),
        files = FileTransfer(web),
        streams = StreamDownload(context, web),
        jobs = database.jobs(),
        staging = staging,
        settings = settings
    )
}
