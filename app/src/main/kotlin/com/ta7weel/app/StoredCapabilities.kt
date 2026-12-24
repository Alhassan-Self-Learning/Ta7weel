package com.ta7weel.app

import android.content.Context
import android.os.Build
import com.ta7weel.core.database.EncoderCapabilityDao
import com.ta7weel.core.database.EncoderCapabilityEntity
import com.ta7weel.core.model.FileFormat
import com.ta7weel.engine.api.Capability
import com.ta7weel.engine.api.CapabilityCache
import com.ta7weel.engine.api.EngineId
import com.ta7weel.engine.api.Kept
import com.ta7weel.engine.api.Route
import com.ta7weel.engine.api.VideoCodec
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Keeps what the phone can do beside the history, one row for each format. Neither of them is ever backed up. */
internal class StoredCapabilities(private val dao: EncoderCapabilityDao, private val version: String) :
    CapabilityCache {
    override suspend fun load(): Set<Capability>? {
        val rows = dao.findFor(version)
        return rows.mapNotNull(::read).toSet().takeIf { it.isNotEmpty() && it.size == rows.size }
    }

    override suspend fun save(capabilities: Set<Capability>) = dao.replaceAll(
        capabilities.map { capability ->
            val limits = JSONObject()
                .put(VERSION, 1)
                .put(SOURCES, JSONArray(capability.sources.map { it.name }))
                .put(ROUTE, capability.route.name)
                .put(VIDEO_CODECS, JSONArray(capability.videoCodecs.map { it.name }))
                .put(KEPT, capability.kept.name)
            EncoderCapabilityEntity("${capability.engine.name}/${capability.target.name}", limits.toString(), version)
        }
    )

    /** Null for anything that this version of the app did not write. The phone is then checked again. */
    private fun read(row: EncoderCapabilityEntity): Capability? = try {
        val (engine, target) = row.codec.split('/')
        val limits = JSONObject(row.limits)
        Capability(
            engine = EngineId.valueOf(engine),
            target = FileFormat.valueOf(target),
            sources = limits.names(SOURCES).map(FileFormat::valueOf).toSet(),
            route = Route.valueOf(limits.getString(ROUTE)),
            videoCodecs = limits.names(VIDEO_CODECS).map(VideoCodec::valueOf).toSet(),
            kept = Kept.valueOf(limits.getString(KEPT))
        )
    } catch (_: JSONException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: IndexOutOfBoundsException) {
        null
    }

    private fun JSONObject.names(key: String): List<String> =
        getJSONArray(key).let { names -> (0 until names.length()).map(names::getString) }

    companion object {
        private const val VERSION = "version"
        private const val SOURCES = "sources"
        private const val ROUTE = "route"
        private const val VIDEO_CODECS = "video_codecs"
        private const val KEPT = "kept"

        /** Changes with every update of Android and of Ta7weel, because both can bring other codecs. */
        fun versionOf(context: Context): String {
            val app = context.packageManager.getPackageInfo(context.packageName, 0)
            return "${Build.FINGERPRINT} ${app.longVersionCode} ${app.lastUpdateTime}"
        }
    }
}
