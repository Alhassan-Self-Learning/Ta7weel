package com.ta7weel.app

import android.content.Context
import com.ta7weel.core.database.HistoryDatabase
import com.ta7weel.core.files.StagingArea
import com.ta7weel.core.network.WebClient
import com.ta7weel.core.settings.SettingsStore
import com.ta7weel.engine.download.FileTransfer
import com.ta7weel.engine.download.PartsJoiner
import com.ta7weel.engine.download.StreamDownload
import com.ta7weel.source.api.LinkClassifier
import com.ta7weel.source.api.LinkGuard
import com.ta7weel.source.api.OpenSources
import com.ta7weel.source.direct.DirectResolver
import com.ta7weel.source.open.OpenPlatforms
import com.ta7weel.source.social.SocialDownloads
import dagger.Lazy
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import kotlinx.coroutines.flow.first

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
    fun openSources(web: WebClient, classifier: Lazy<LinkClassifier>, social: SocialDownloads): OpenSources =
        OpenPlatforms.create(web, classifier::get, social.sources)

    /** One for the whole app, because it keeps one copy of yt-dlp up to date. */
    @Provides
    @Singleton
    fun socialDownloads(
        @ApplicationContext context: Context,
        web: WebClient,
        settings: SettingsStore
    ): SocialDownloads = SocialDownloads.create(context, web) { settings.settings.first().updateDownloader }

    @Provides
    internal fun downloadWork(
        @ApplicationContext context: Context,
        classifier: Lazy<LinkClassifier>,
        web: WebClient,
        social: SocialDownloads,
        database: HistoryDatabase,
        staging: StagingArea,
        settings: SettingsStore
    ) = DownloadWork(
        classifier = classifier::get,
        direct = DirectResolver(web, classifier::get),
        files = FileTransfer(web),
        streams = StreamDownload(context, web),
        posts = PostDownload(social, PartsJoiner(context), staging, settings),
        jobs = database.jobs(),
        staging = staging,
        settings = settings
    )
}
