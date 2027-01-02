package com.ta7weel.core.settings

import android.content.Context
import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.dataStoreFile
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import org.json.JSONException
import org.json.JSONObject

/** The user's settings. Create one for the whole app, because two would overwrite each other. */
class SettingsStore(context: Context, scope: CoroutineScope = CoroutineScope(Dispatchers.IO + SupervisorJob())) {
    private val store = DataStoreFactory.create(
        serializer = AppSettingsSerializer,
        // A damaged file must not stop the app from opening.
        corruptionHandler = ReplaceFileCorruptionHandler { AppSettings() },
        scope = scope,
        produceFile = { context.dataStoreFile(FILE_NAME) }
    )

    val settings: Flow<AppSettings> = store.data

    suspend fun update(change: (AppSettings) -> AppSettings) {
        store.updateData { change(it) }
    }

    companion object {
        /** In the folder `files/datastore`. The backup rules name this file. */
        const val FILE_NAME = "settings.json"
    }
}

/** A value that is missing or makes no sense becomes its default, and the others are kept. */
internal object AppSettingsSerializer : Serializer<AppSettings> {
    private const val SAVE_FOLDER = "save_folder"
    private const val WIFI_ONLY = "wifi_only"
    private const val PARALLEL_DOWNLOADS = "parallel_downloads"
    private const val KEEP_LOCATION = "keep_location"
    private const val LINK_HISTORY = "link_history"
    private const val UPDATE_DOWNLOADER = "update_downloader"
    private const val BLOCK_ADS = "block_ads"
    private const val KEEP_VISITED = "keep_visited"

    override val defaultValue = AppSettings()

    override suspend fun readFrom(input: InputStream): AppSettings {
        val json = try {
            JSONObject(input.readBytes().decodeToString())
        } catch (e: JSONException) {
            throw CorruptionException("The settings file is damaged", e)
        }
        return AppSettings(
            saveFolder = (json.opt(SAVE_FOLDER) as? String)?.ifEmpty { null },
            wifiOnly = json.optBoolean(WIFI_ONLY, defaultValue.wifiOnly),
            parallelDownloads = json.optInt(PARALLEL_DOWNLOADS)
                .takeIf { it in AppSettings.PARALLEL_DOWNLOADS } ?: defaultValue.parallelDownloads,
            keepLocation = json.optBoolean(KEEP_LOCATION, defaultValue.keepLocation),
            linkHistory = LinkHistory.entries.find { it.name == json.optString(LINK_HISTORY) }
                ?: defaultValue.linkHistory,
            updateDownloader = json.optBoolean(UPDATE_DOWNLOADER, defaultValue.updateDownloader),
            blockAds = json.optBoolean(BLOCK_ADS, defaultValue.blockAds),
            keepVisited = json.optBoolean(KEEP_VISITED, defaultValue.keepVisited)
        )
    }

    override suspend fun writeTo(t: AppSettings, output: OutputStream) {
        val json = JSONObject()
            .put(SAVE_FOLDER, t.saveFolder)
            .put(WIFI_ONLY, t.wifiOnly)
            .put(PARALLEL_DOWNLOADS, t.parallelDownloads)
            .put(KEEP_LOCATION, t.keepLocation)
            .put(LINK_HISTORY, t.linkHistory.name)
            .put(UPDATE_DOWNLOADER, t.updateDownloader)
            .put(BLOCK_ADS, t.blockAds)
            .put(KEEP_VISITED, t.keepVisited)
        output.write(json.toString().encodeToByteArray())
    }
}
