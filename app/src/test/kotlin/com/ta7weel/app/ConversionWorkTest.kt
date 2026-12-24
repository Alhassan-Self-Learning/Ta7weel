package com.ta7weel.app

import android.net.Uri
import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.engine.api.Capability
import com.ta7weel.engine.api.ConversionOptions
import com.ta7weel.engine.api.ConvertRequest
import com.ta7weel.engine.api.Converter
import com.ta7weel.engine.api.EngineEvent
import com.ta7weel.engine.api.EngineId
import com.ta7weel.engine.api.InputRef
import com.ta7weel.engine.api.MediaInfo
import java.io.File
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class ConversionWorkTest {
    private class Engine(override val id: EngineId, private vararg val events: EngineEvent) : Converter {
        var tries = 0

        override suspend fun capabilities() = emptySet<Capability>()

        override suspend fun probe(input: InputRef): MediaInfo? = null

        override fun convert(request: ConvertRequest) = flowOf(*events).also { tries++ }
    }

    private val percents = mutableListOf<Int>()
    private var requests = 0
    private val done = EngineEvent.Output(durationMs = 3000)
    private val second = Engine(EngineId.Ffmpeg, EngineEvent.Progress(50), done)

    private fun failing(code: ErrorCode) =
        Engine(EngineId.Media, EngineEvent.Progress(10), EngineEvent.Failed(code, "First"))

    private suspend fun convert(vararg engines: Converter) = engines.toList().convertInTurn({ percents += it }) {
        requests++
        ConvertRequest(InputRef(Uri.EMPTY, FileFormat.Mkv), FileFormat.Mp4, ConversionOptions(), File("result"))
    }

    private suspend fun problem(vararg engines: Converter): ErrorCode? = try {
        convert(*engines)
        null
    } catch (e: FileProblem) {
        e.code
    }

    @Test
    fun `the first engine is enough when it works`() = runTest {
        assertEquals(done, convert(Engine(EngineId.Media, done), second))
        assertEquals(1 to 0, requests to second.tries)
    }

    @Test
    fun `another engine gets a fresh try with a file that the first does not know`() = runTest {
        for (code in listOf(ErrorCode.UnsupportedFormat, ErrorCode.DamagedFile, ErrorCode.NoSound)) {
            assertEquals("$code", done, convert(failing(code), second))
        }
        assertEquals("Every try has its own request", 6, requests)
        assertEquals(listOf(10, 50), percents.take(2))
    }

    @Test
    fun `a full phone or a crash is not tried again`() = runTest {
        assertEquals(ErrorCode.NotEnoughSpace, problem(failing(ErrorCode.NotEnoughSpace), second))
        assertEquals(ErrorCode.Unknown, problem(failing(ErrorCode.Unknown), second))
        assertEquals(0, second.tries)
    }

    @Test
    fun `the reason of the engine that knew the file is the one that counts`() = runTest {
        val unknown = failing(ErrorCode.UnsupportedFormat)
        val damaged = failing(ErrorCode.DamagedFile)
        assertEquals(ErrorCode.DamagedFile, problem(unknown, damaged))
        assertEquals(ErrorCode.DamagedFile, problem(damaged, unknown))
    }

    @Test
    fun `an engine that ends without a word is a fault of ours`() = runTest {
        try {
            convert(Engine(EngineId.Media, EngineEvent.Progress(10)), second)
            fail("Nothing came out")
        } catch (e: IllegalStateException) {
            assertEquals("The engine ended without a result", e.message)
        }
    }
}
