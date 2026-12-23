package com.ta7weel.app

import com.ta7weel.core.database.EncoderCapabilityDao
import com.ta7weel.core.database.EncoderCapabilityEntity
import com.ta7weel.core.model.FileFormat
import com.ta7weel.engine.api.Capability
import com.ta7weel.engine.api.EngineId
import com.ta7weel.engine.api.Kept
import com.ta7weel.engine.api.Route
import com.ta7weel.engine.api.VideoCodec
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class StoredCapabilitiesTest {
    private val dao = object : EncoderCapabilityDao {
        var rows = emptyList<EncoderCapabilityEntity>()
        override suspend fun findFor(systemBuild: String) = rows.filter { it.systemBuild == systemBuild }
        override suspend fun insert(capabilities: List<EncoderCapabilityEntity>) {
            rows = rows + capabilities
        }
        override suspend fun deleteAll() {
            rows = emptyList()
        }
    }
    private val photos = setOf(FileFormat.Heic, FileFormat.Jpeg)
    private val found = setOf(
        Capability(EngineId.Image, FileFormat.Jpeg, photos),
        Capability(EngineId.Image, FileFormat.WebP, photos, Route.OwnCodec, kept = Kept.Title),
        Capability(EngineId.Media, FileFormat.Mp4, setOf(FileFormat.Mkv), videoCodecs = setOf(VideoCodec.Hevc))
    )

    @Test
    fun `what the phone can do comes back as it was`() = runTest {
        assertNull("Nothing known yet", StoredCapabilities(dao, "Android 16").load())
        StoredCapabilities(dao, "Android 16").save(found)
        assertEquals(found, StoredCapabilities(dao, "Android 16").load())
    }

    @Test
    fun `an update of Android or of the app has the phone checked again`() = runTest {
        StoredCapabilities(dao, "Android 16").save(found)
        assertNull(StoredCapabilities(dao, "Android 17").load())
        StoredCapabilities(dao, "Android 17").save(found.take(1).toSet())
        assertEquals("The old answer is gone", 1, dao.rows.size)
    }

    @Test
    fun `a row that cannot be read has the phone checked again`() = runTest {
        val store = StoredCapabilities(dao, "Android 16")
        store.save(found)
        val good = dao.rows
        listOf(
            good.first().copy(codec = "Image"),
            good.first().copy(codec = "Other/Jpeg"),
            good.first().copy(limits = "{}"),
            good.first().copy(limits = "")
        ).forEach { bad ->
            dao.rows = good.drop(1) + bad
            assertNull("$bad", store.load())
        }
    }
}
