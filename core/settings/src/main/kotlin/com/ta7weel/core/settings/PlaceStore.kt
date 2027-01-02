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
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** A page of the browser that is kept on the phone. */
data class Place(val address: String, val title: String)

/**
 * A list of pages, the newest first: the bookmarks, or the pages that were visited. The second one only gets
 * something when the user has asked for it in [AppSettings.keepVisited].
 *
 * Create each of the two once for the whole app, because two would overwrite each other.
 */
class PlaceStore private constructor(context: Context, fileName: String, scope: CoroutineScope) {
    private val store = DataStoreFactory.create(
        serializer = PlacesSerializer,
        corruptionHandler = ReplaceFileCorruptionHandler { emptyList() },
        scope = scope,
        produceFile = { context.dataStoreFile(fileName) }
    )

    val places: Flow<List<Place>> = store.data

    /** An address that is there already moves to the front. */
    suspend fun add(place: Place) {
        store.updateData { old -> (listOf(place) + old.filter { it.address != place.address }).take(MOST) }
    }

    suspend fun remove(address: String) {
        store.updateData { old -> old.filter { it.address != address } }
    }

    suspend fun clear() {
        store.updateData { emptyList() }
    }

    companion object {
        const val MOST = 500

        /** In the folder `files/datastore`. The backup rules name neither, so the pages stay on this phone. */
        const val BOOKMARKS = "bookmarks.json"
        private const val VISITED = "visited.json"

        private fun ownScope() = CoroutineScope(Dispatchers.IO + SupervisorJob())

        fun bookmarks(context: Context, scope: CoroutineScope = ownScope()) = PlaceStore(context, BOOKMARKS, scope)

        fun visited(context: Context, scope: CoroutineScope = ownScope()) = PlaceStore(context, VISITED, scope)
    }
}

/** The two lists of the browser. */
class BrowserPlaces(val bookmarks: PlaceStore, val visited: PlaceStore)

private object PlacesSerializer : Serializer<List<Place>> {
    private const val ADDRESS = "address"
    private const val TITLE = "title"

    override val defaultValue = emptyList<Place>()

    override suspend fun readFrom(input: InputStream): List<Place> {
        val json = try {
            JSONArray(input.readBytes().decodeToString())
        } catch (e: JSONException) {
            throw CorruptionException("The list of pages is damaged", e)
        }
        return (0 until json.length()).mapNotNull(json::optJSONObject)
            .map { Place(it.optString(ADDRESS), it.optString(TITLE)) }
            .filter { it.address.isNotEmpty() }
    }

    override suspend fun writeTo(t: List<Place>, output: OutputStream) {
        val json = JSONArray(t.map { JSONObject().put(ADDRESS, it.address).put(TITLE, it.title) })
        output.write(json.toString().encodeToByteArray())
    }
}
