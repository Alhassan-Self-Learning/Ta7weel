package com.ta7weel.feature.convert

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.ta7weel.core.database.HistoryDatabase
import com.ta7weel.core.database.PresetDatabase
import com.ta7weel.core.files.InputFile
import com.ta7weel.core.files.InputReader
import com.ta7weel.core.files.Publisher
import com.ta7weel.core.files.StagingArea
import com.ta7weel.core.jobs.JobEnvironment
import com.ta7weel.core.jobs.JobSettings
import com.ta7weel.core.jobs.JobSystem
import com.ta7weel.core.jobs.NewJob
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.MediaKind
import com.ta7weel.core.settings.SettingsStore
import com.ta7weel.engine.api.Capability
import com.ta7weel.engine.api.CapabilityCache
import com.ta7weel.engine.api.ConversionOptions
import com.ta7weel.engine.api.ConversionPlanner
import com.ta7weel.engine.api.ConvertRequest
import com.ta7weel.engine.api.Converter
import com.ta7weel.engine.api.EngineEvent
import com.ta7weel.engine.api.EngineId
import com.ta7weel.engine.api.Estimate
import com.ta7weel.engine.api.InputRef
import com.ta7weel.engine.api.Kept
import com.ta7weel.engine.api.MediaInfo
import com.ta7weel.engine.api.PageFile
import com.ta7weel.engine.api.PageViewer
import com.ta7weel.engine.api.PagesResult
import com.ta7weel.engine.api.Passwords
import com.ta7weel.engine.api.Quality
import com.ta7weel.engine.api.Route
import com.ta7weel.engine.api.Trim
import com.ta7weel.engine.api.Turn
import com.ta7weel.engine.api.VideoCodec
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** What the sheet offers, and what it starts with. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ConvertViewModelTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val history = HistoryDatabase.open(context)
    private val presetDatabase = PresetDatabase.open(context)
    private val presets = PresetStore(presetDatabase)
    private val scope = CoroutineScope(Dispatchers.IO + Job())
    private val settings = SettingsStore(context, scope)
    private val checked = CompletableDeferred<Unit>()
    private val video = MediaInfo(1920, 1080, durationMs = 90_000, canTrim = true, hasSound = true)

    private val converter = object : Converter {
        override val id = EngineId.Image

        override suspend fun capabilities(): Set<Capability> {
            checked.await()
            val sources = setOf(FileFormat.Jpeg, FileFormat.Heic, FileFormat.Gif)
            // A phone that cannot write HEIC.
            return listOf(FileFormat.Png, FileFormat.WebP, FileFormat.Jpeg)
                .map { Capability(id, it, sources) }.toSet()
        }

        override suspend fun probe(input: InputRef) = MediaInfo(1, 1, moving = input.format == FileFormat.Gif)
        override fun convert(request: ConvertRequest): Flow<EngineEvent> = emptyFlow()
    }

    /** What each file holds, by its address. */
    private val media = mutableMapOf<Uri, MediaInfo>()
    private val estimated = mutableListOf<Selection>()

    private val mediaConverter = object : Converter {
        override val id = EngineId.Media

        override suspend fun capabilities(): Set<Capability> {
            val videos = setOf(FileFormat.Mp4, FileFormat.Mkv, FileFormat.Mov)
            return setOf(
                Capability(id, FileFormat.Wav, videos + FileFormat.Opus),
                Capability(id, FileFormat.M4a, videos + FileFormat.Opus),
                Capability(id, FileFormat.Mp4, videos, videoCodecs = setOf(VideoCodec.H264))
            )
        }

        override suspend fun probe(input: InputRef) = media[input.uri]

        override suspend fun estimate(input: InputRef, target: FileFormat, options: ConversionOptions): Estimate? {
            estimated += Selection(target, options)
            return media[input.uri]?.let { Estimate(it.durationMs ?: 0, losesQuality = options.shortestSide != null) }
        }

        override fun convert(request: ConvertRequest): Flow<EngineEvent> = emptyFlow()
    }

    private val documents = object : Converter {
        override val id = EngineId.Document

        override suspend fun capabilities(): Set<Capability> = setOf(
            Capability(id, FileFormat.Pdf, setOf(FileFormat.Heic, FileFormat.Txt, FileFormat.Pdf)),
            Capability(id, FileFormat.Txt, setOf(FileFormat.Pdf)),
            Capability(id, FileFormat.Png, setOf(FileFormat.Pdf))
        )

        override suspend fun probe(input: InputRef): MediaInfo? = null
        override fun convert(request: ConvertRequest): Flow<EngineEvent> = emptyFlow()
    }

    private val office = object : Converter {
        override val id = EngineId.Office
        private val texts = setOf(FileFormat.Docx, FileFormat.Odt)

        override suspend fun capabilities(): Set<Capability> = setOf(
            Capability(id, FileFormat.Html, texts),
            Capability(id, FileFormat.Txt, texts),
            Capability(id, FileFormat.Csv, setOf(FileFormat.Xlsx)),
            // Like the ODT of a phone without LibreOffice.
            Capability(id, FileFormat.Pdf, setOf(FileFormat.Docx, FileFormat.Doc, FileFormat.Xlsx))
        )

        override suspend fun probe(input: InputRef): MediaInfo? = null
        override fun convert(request: ConvertRequest): Flow<EngineEvent> = emptyFlow()
    }

    /** Ta7weel's own codecs, which not every phone can run. */
    private var ownCodecs = false
    private val own = object : Converter {
        override val id = EngineId.Ffmpeg
        override fun joins(target: FileFormat) = target == FileFormat.Gif || target == FileFormat.WebP

        override suspend fun capabilities(): Set<Capability> {
            if (!ownCodecs) return emptySet()
            val videos = setOf(FileFormat.Mp4, FileFormat.Mkv, FileFormat.Avi)
            val photos = setOf(FileFormat.Jpeg, FileFormat.Heic)
            return setOf(
                Capability(id, FileFormat.Mp3, videos + FileFormat.Opus, Route.OwnCodec, kept = Kept.TitleAndCover),
                Capability(id, FileFormat.Gif, videos + photos + FileFormat.Gif, Route.OwnCodec),
                Capability(id, FileFormat.WebP, videos + photos, Route.OwnCodec),
                Capability(
                    id,
                    FileFormat.Mp4,
                    videos + FileFormat.Gif,
                    Route.OwnCodec,
                    videoCodecs = setOf(VideoCodec.H264)
                )
            )
        }

        override suspend fun probe(input: InputRef) = media[input.uri]
        override fun convert(request: ConvertRequest): Flow<EngineEvent> = emptyFlow()
    }

    /** The name of a file says what is wrong with it. Every PDF has three pages. */
    private val viewer = object : PageViewer {
        var open = 0

        override suspend fun open(input: InputRef, password: String?): PagesResult {
            val name = input.uri.lastPathSegment.orEmpty()
            return when {
                "damaged" in name -> PagesResult.Failed(ErrorCode.DamagedFile)

                "locked" in name && password != "right" -> PagesResult.Locked(wrong = password != null)

                "restricted" in name && password == "nonsense" -> PagesResult.Locked(wrong = true)

                else -> PagesResult.Open(
                    object : PageFile {
                        init {
                            open++
                        }

                        override val pages = if (input.format == FileFormat.Pdf) 3 else 1
                        override val mayChange = "restricted" !in name || password == "owner"
                        override val mayCopy = true
                        override suspend fun picture(page: Int, width: Int): Bitmap? = null

                        override fun close() {
                            open--
                        }
                    }
                )
            }
        }
    }
    private val passwords = Passwords()

    private val planner = ConversionPlanner(
        listOf(converter, mediaConverter, documents, office, own),
        object : CapabilityCache {
            override suspend fun load(): Set<Capability>? = null
            override suspend fun save(capabilities: Set<Capability>) = Unit
        }
    )

    private val jobs = JobSystem.create(
        context = context,
        database = history,
        staging = StagingArea(context),
        publisher = Publisher(context),
        inputs = InputReader(context),
        works = emptySet(),
        environment = object : JobEnvironment {
            override val settings = flowOf(JobSettings())
            override fun localizedContext() = context
            override fun formatCount(value: Int) = "$value"
            override fun formatPercent(value: Int) = "$value"
            override fun openActivity() = Intent()
        }
    )

    private val model by lazy { ConvertViewModel(jobs, planner, presets, settings, viewer, passwords) }

    @Before
    fun prepare() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun close() {
        scope.cancel()
        history.close()
        presetDatabase.close()
        Dispatchers.resetMain()
    }

    private fun files(vararg formats: FileFormat) =
        formats.map { InputFile(Uri.EMPTY, "a", 1, it) { error("Nothing is read here") } }

    private fun mediaFile(format: FileFormat, info: MediaInfo?): InputFile {
        val address = Uri.parse("content://media/${media.size}")
        info?.let { media[address] = it }
        return InputFile(address, "a", 1, format) { error("Nothing is read here") }
    }

    private suspend fun lookAtMedia(vararg files: InputFile, preset: String? = null): Choices.Ready {
        checked.complete(Unit)
        model.look(files.toList(), preset)
        return ready { it.estimate != null }
    }

    private suspend fun ready(condition: (Choices.Ready) -> Boolean) = withTimeout(10_000) {
        model.choices.first { it is Choices.Ready && condition(it) } as Choices.Ready
    }

    private suspend fun look(vararg formats: FileFormat, preset: String? = null): Choices {
        checked.complete(Unit)
        model.look(files(*formats), preset)
        return withTimeout(10_000) { model.choices.first { it != Choices.Loading } }
    }

    private suspend fun lookReady(vararg formats: FileFormat, preset: String? = null) =
        look(*formats, preset = preset) as Choices.Ready

    @Test
    fun `nothing is offered before the phone has been checked`() = runBlocking {
        model.look(files(FileFormat.Heic), null)
        assertEquals(Choices.Loading, model.choices.value)
        assertEquals(
            listOf(FileFormat.Jpeg, FileFormat.WebP, FileFormat.Png, FileFormat.Pdf),
            lookReady(FileFormat.Heic).targets
        )
    }

    @Test
    fun `the first suggestion is a new format, and the same one stays possible`() = runBlocking {
        assertEquals(Selection(FileFormat.Jpeg, ConversionOptions()), lookReady(FileFormat.Heic).selection)
        val photos = lookReady(FileFormat.Jpeg)
        assertEquals(FileFormat.WebP, photos.selection.target)
        assertTrue(FileFormat.Jpeg in photos.targets)
    }

    @Test
    fun `files that do not go together, or that nothing reads, get a message of their own`() = runBlocking {
        assertEquals(Choices.Mixed, look(FileFormat.Jpeg, FileFormat.Mp4))
        assertEquals(Choices.Unsupported(listOf(FileFormat.Avi)), look(FileFormat.Avi))
        assertEquals(Choices.Unsupported(listOf(FileFormat.Tiff)), look(FileFormat.Jpeg, FileFormat.Tiff))
    }

    @Test
    fun `a moving picture is noticed`() = runBlocking {
        look(FileFormat.Jpeg, FileFormat.Gif)
        val ready = withTimeout(10_000) { model.choices.first { (it as Choices.Ready).moving } } as Choices.Ready
        assertEquals("New for one of the two", FileFormat.Jpeg, ready.selection.target)
    }

    @Test
    fun `the last choice comes back without the place and the turning`() = runBlocking {
        val options =
            ConversionOptions(Quality.Small, 1600, 500_000, Turn.Left, keepLocation = true, keepDetails = true)
        presets.rememberChoice(MediaKind.Image, Selection(FileFormat.Png, options))
        assertEquals(
            Selection(FileFormat.Png, options.copy(turn = Turn.None, keepLocation = false)),
            lookReady(FileFormat.Heic).selection
        )
        assertTrue("It is not a preset", presets.presets.first().all { it in PresetStore.builtIn })
    }

    @Test
    fun `the setting decides about the place`() = runBlocking {
        settings.update { it.copy(keepLocation = true) }
        assertTrue(lookReady(FileFormat.Heic).selection.options.keepLocation)
    }

    @Test
    fun `a preset is used as it is, until something is changed`() = runBlocking {
        val small = PresetStore.builtIn.first { it.selection.options.longestSide != null }
        val ready = lookReady(FileFormat.Jpeg, preset = small.id)
        assertEquals(small.selection, ready.selection)
        assertEquals(small, ready.preset)
        model.choose(ready.selection.copy(target = FileFormat.Png))
        assertNull((model.choices.value as Choices.Ready).preset)
    }

    @Test
    fun `a video starts with MP4 when it is something new, and says how large it gets`() = runBlocking {
        val ready = lookAtMedia(mediaFile(FileFormat.Mkv, video))
        assertEquals(listOf(FileFormat.Mp4, FileFormat.M4a, FileFormat.Wav), ready.targets)
        assertEquals(FileFormat.Mp4, ready.selection.target)
        assertEquals(video, ready.media)
        assertEquals(listOf(VideoCodec.H264), ready.videoCodecs)
        assertEquals(Estimate(90_000, losesQuality = false), ready.estimate)
        model.choose(ready.selection.copy(options = ConversionOptions(shortestSide = 720)))
        assertEquals(Estimate(90_000, losesQuality = true), ready { it.estimate != null }.estimate)
    }

    @Test
    fun `an MP4 can stay an MP4, to be made smaller or cut`() = runBlocking {
        val ready = lookAtMedia(mediaFile(FileFormat.Mp4, video))
        assertEquals(FileFormat.M4a, ready.selection.target)
        assertTrue(FileFormat.Mp4 in ready.targets)
    }

    @Test
    fun `no sound is offered from a silent video, and no video without a picture`() = runBlocking {
        assertEquals(
            listOf(FileFormat.Mp4),
            lookAtMedia(mediaFile(FileFormat.Mkv, video.copy(hasSound = false))).targets
        )
        val onlySound = video.copy(width = 0, height = 0)
        assertEquals(listOf(FileFormat.M4a, FileFormat.Wav), lookAtMedia(mediaFile(FileFormat.Mp4, onlySound)).targets)
    }

    @Test
    fun `several videos are added up, and nothing is said about one of them`() = runBlocking {
        val hdr = video.copy(durationMs = 5_000, hdr = true)
        val ready = lookAtMedia(mediaFile(FileFormat.Mkv, video), mediaFile(FileFormat.Mov, hdr))
        assertEquals(95_000L, ready.estimate?.bytes)
        assertNull(ready.media)
        assertTrue(ready.hdr)
    }

    @Test
    fun `a file that cannot be looked into gets no estimate and no wrong promise`() = runBlocking {
        checked.complete(Unit)
        model.look(listOf(mediaFile(FileFormat.Mkv, null)), null)
        val ready = ready { true }
        assertEquals(3, ready.targets.size)
        assertNull(ready.media)
        assertNull(ready.estimate)
    }

    @Test
    fun `the part that was cut out and the silence are not kept for the next video`() = runBlocking {
        val options = ConversionOptions(shortestSide = 720, mute = true, trim = Trim(5_000, 9_000))
        presets.rememberChoice(MediaKind.Video, Selection(FileFormat.Mp4, options))
        val ready = lookAtMedia(mediaFile(FileFormat.Mkv, video))
        assertEquals(Selection(FileFormat.Mp4, ConversionOptions(shortestSide = 720)), ready.selection)
        val preset = PresetStore.builtIn.first { it.id == "videos-720p" }
        val cut = Selection(preset.selection.target, preset.selection.options.copy(trim = Trim(1_000)))
        lookAtMedia(mediaFile(FileFormat.Mkv, video), preset = preset.id)
        model.choose(cut)
        assertEquals("Cutting does not change the preset", preset, ready { it.selection == cut }.preset)
        model.savePreset("Mine")
        val saved = withTimeout(10_000) { presets.presets.first { it.size > PresetStore.builtIn.size } }.first()
        assertNull(saved.selection.options.trim)
    }

    @Test
    fun `sound is estimated without what was chosen for the video`() = runBlocking {
        lookAtMedia(mediaFile(FileFormat.Mkv, video))
        val options = ConversionOptions(Quality.Small, maxBytes = 16_000_000, mute = true, trim = Trim(1_000))
        model.choose(Selection(FileFormat.M4a, options))
        ready { it.selection.target == FileFormat.M4a && it.estimate != null }
        assertEquals(
            Selection(FileFormat.M4a, ConversionOptions(Quality.Small, trim = Trim(1_000))),
            estimated.last()
        )
    }

    @Test
    fun `a preset can be saved, used and deleted`() = runBlocking {
        lookReady(FileFormat.Heic)
        val selection = Selection(FileFormat.WebP, ConversionOptions(maxBytes = 200_000))
        model.choose(selection)
        model.savePreset("  For the blog ")
        val saved = withTimeout(10_000) { presets.presets.first { it.size > PresetStore.builtIn.size } }.first()
        assertEquals("For the blog" to selection, saved.name to saved.selection)
        withTimeout(10_000) { model.choices.first { (it as Choices.Ready).preset == saved } }
        presets.markUsed(PresetStore.builtIn.last())
        assertEquals(PresetStore.builtIn.last(), presets.presets.first().first())
        assertNotNull(presets.find(saved.id))
        model.deletePreset()
        withTimeout(10_000) { presets.presets.first { it.size == PresetStore.builtIn.size } }
        assertNull(
            withTimeout(10_000) {
                model.choices.first { (it as Choices.Ready).preset == null } as Choices.Ready
            }.preset
        )
    }

    @Test
    fun `a voice note starts with MP3 and says that its title stays`() = runBlocking {
        ownCodecs = true
        checked.complete(Unit)
        model.look(listOf(mediaFile(FileFormat.Opus, MediaInfo(0, 0, durationMs = 3_000, hasSound = true))), null)
        val ready = ready { true }
        assertEquals(FileFormat.Mp3, ready.selection.target)
        assertEquals(Kept.TitleAndCover, ready.kept[FileFormat.Mp3])
        assertEquals("The phone's own way", Kept.Nothing, ready.kept[FileFormat.M4a])
    }

    @Test
    fun `an old video becomes an MP4, a GIF or its sound`() = runBlocking {
        ownCodecs = true
        val old = mediaFile(FileFormat.Avi, video)
        checked.complete(Unit)
        model.look(listOf(old), null)
        val ready = ready { true }
        assertEquals(listOf(FileFormat.Mp4, FileFormat.Mp3, FileFormat.Gif, FileFormat.WebP), ready.targets)
        assertFalse(ready.isMoving)
        val options =
            ConversionOptions(maxBytes = 90_000, mute = true, trim = Trim(5), framesPerSecond = 10, moving = true)
        model.choose(Selection(FileFormat.Gif, options))
        val gif = ready { it.selection.target == FileFormat.Gif }
        assertTrue(gif.isMoving)
        val told = ConversionOptions.fromJson(started(old).single().options)
        assertEquals("Only what can be seen", ConversionOptions(trim = Trim(5), framesPerSecond = 10), told)
    }

    @Test
    fun `a GIF that moves becomes a video, and one that does not is a picture`() = runBlocking {
        ownCodecs = true
        val ready = lookReady(FileFormat.Gif)
        assertEquals(FileFormat.Mp4, ready.selection.target)
        assertTrue(ready.moving)
        assertFalse("It is one already", FileFormat.Gif in ready.targets)
        val photo = lookReady(FileFormat.Heic)
        assertTrue(photo.targets.none { it == FileFormat.Gif || it == FileFormat.Mp4 })
    }

    @Test
    fun `several photos become one that moves, or each its own`() = runBlocking {
        ownCodecs = true
        val files = arrayOf(file("a.jpg", FileFormat.Jpeg), file("b.heic", FileFormat.Heic))
        val ready = lookAt(*files)
        assertTrue(ready.canMove)
        model.choose(Selection(FileFormat.WebP, ConversionOptions(quality = Quality.Small)))
        assertEquals(2, started(*files).size)
        model.choose(Selection(FileFormat.WebP, ConversionOptions(moving = true, pictureMs = 1_000)))
        val job = started(*files).single()
        assertEquals("a.jpg" to 1, job.inputName to job.joined.size)
        model.choose(Selection(FileFormat.Gif, ConversionOptions(turn = Turn.Left)))
        assertEquals(ConversionOptions(moving = true), ConversionOptions.fromJson(started(*files).single().options))
    }

    private fun file(name: String, format: FileFormat = FileFormat.Pdf) =
        InputFile(Uri.parse("content://org.example/$name"), name, 10, format) { "x".byteInputStream() }

    private suspend fun lookAt(vararg files: InputFile): Choices.Ready {
        checked.complete(Unit)
        model.look(files.toList(), null)
        return settled()
    }

    private suspend fun settled() = withTimeout(10_000) {
        model.choices.first { it is Choices.Ready && it.document?.isOpening != true } as Choices.Ready
    }

    /** What the button hands to the job system. */
    private fun started(vararg files: InputFile): List<NewJob> =
        model.newJobs(model.choices.value as Choices.Ready, files.toList()) { "$it, joined" }

    private fun optionsOf(job: NewJob) = checkNotNull(ConversionOptions.fromJson(job.options)).document

    @Test
    fun `several PDFs become one, in the order of their pages`() = runBlocking {
        val files = arrayOf(file("a.pdf"), file("b.pdf"))
        val ready = lookAt(*files)
        assertEquals(FileFormat.Pdf, ready.selection.target)
        assertEquals(6, checkNotNull(ready.document).pages.total)
        model.arrange { it.toggle(0).removeSelected().move(5, 1) }
        val job = started(*files).single()
        assertEquals("b.pdf, joined", job.inputName)
        assertEquals(files.toList(), listOf(job.copyOf) + job.joined)
        assertEquals(listOf(1 to 2, 0 to 1, 0 to 2, 1 to 0, 1 to 1), optionsOf(job).pages?.map { it.file to it.page })
        assertEquals(20L, job.inputSize)
    }

    @Test
    fun `one PDF is offered as something else first, and its pages can be chosen for that too`() = runBlocking {
        val pdf = file("a.pdf")
        assertEquals(FileFormat.Png, lookAt(pdf).selection.target)
        model.arrange { it.toggle(1).removeSelected() }
        val job = started(pdf).single()
        assertEquals(listOf(0, 2), optionsOf(job).pages?.map { it.page })
        assertEquals(pdf to emptyList<InputFile>(), job.copyOf to job.joined)
    }

    @Test
    fun `untouched pages are not listed, and never become part of a preset`() = runBlocking {
        val files = arrayOf(file("a.pdf"), file("b.pdf"))
        lookAt(*files)
        assertNull(optionsOf(started(*files).single()).pages)
        model.arrange { it.toggle(0).turnSelected() }
        assertEquals(6, optionsOf(started(*files).single()).pages?.size)
        assertNull(settled().selection.options.document.pages)
    }

    @Test
    fun `a locked file waits for its password, and the job gets only a key`() = runBlocking {
        val files = arrayOf(file("a.pdf"), file("locked.pdf"))
        var ready = lookAt(*files)
        assertFalse(ready.canStart)
        val question = checkNotNull(ready.document?.question(FileFormat.Pdf))
        assertEquals(PasswordQuestion(1, "locked.pdf", wrong = false, forRights = false), question)

        model.unlock(question, "guess")
        ready = settled()
        assertEquals(true, ready.document?.question(FileFormat.Pdf)?.wrong)
        assertFalse(ready.canStart)

        model.unlock(question, "right")
        ready = settled()
        assertTrue(ready.canStart)
        assertEquals(6, ready.document?.pages?.total)
        val job = started(*files).single()
        val keys = optionsOf(job).passwordKeys
        assertNull(keys[0])
        assertEquals("right", passwords.find(checkNotNull(keys[1])))
        assertFalse("right" in job.options)
    }

    @Test
    fun `what the author forbids needs the password of the owner`() = runBlocking {
        val pdf = file("restricted.pdf")
        val ready = lookAt(pdf)
        assertTrue("Making a picture is allowed", ready.canStart)
        model.choose(ready.selection.copy(target = FileFormat.Pdf))
        assertFalse(settled().canStart)
        val question = checkNotNull(settled().document?.question(FileFormat.Pdf))
        assertTrue(question.forRights && !question.wrong)
        for (wrong in listOf("reader", "nonsense")) {
            model.unlock(question, wrong)
            assertEquals(wrong, true, settled().document?.question(FileFormat.Pdf)?.wrong)
        }
        model.choose(ready.selection)
        assertTrue("The file still opens", settled().canStart)
        model.choose(ready.selection.copy(target = FileFormat.Pdf))
        model.unlock(question, "owner")
        assertTrue(settled().canStart)
    }

    @Test
    fun `a damaged file is left out, and alone it is named`() = runBlocking {
        val files = arrayOf(file("damaged.pdf"), file("a.pdf"), file("b.pdf"))
        val ready = lookAt(*files)
        assertEquals(listOf("damaged.pdf"), ready.document?.failed?.map { it.name })
        assertNull(ready.document?.problem)
        model.arrange { it.move(it.items.last().id, it.items.first().id) }
        val job = started(*files).single()
        assertEquals(listOf("a.pdf", "b.pdf"), (listOf(job.copyOf) + job.joined).map { it?.name })
        assertEquals(listOf(1, 0, 0, 0, 1, 1), optionsOf(job).pages?.map { it.file })
        assertEquals(ErrorCode.DamagedFile, lookAt(file("damaged.pdf")).document?.problem)
    }

    @Test
    fun `photos go into one PDF, or each into its own`() = runBlocking {
        val files = arrayOf(file("a.heic", FileFormat.Heic), file("b.heic", FileFormat.Heic))
        val ready = lookAt(*files)
        assertEquals("A photo is still a photo first", FileFormat.Jpeg, ready.selection.target)
        val pdf = ready.selection.copy(target = FileFormat.Pdf)
        model.choose(pdf)
        assertTrue(settled().joinsAll)
        val each = pdf.copy(options = pdf.options.copy(document = pdf.options.document.copy(everyPage = true)))
        model.choose(each)
        assertEquals(listOf("a.heic", "b.heic"), started(*files).map { it.inputName })
    }

    @Test
    fun `texts become one PDF each, and a photo can go between PDFs`() = runBlocking {
        assertNull(lookAt(file("a.txt", FileFormat.Txt), file("b.txt", FileFormat.Txt)).document)
        val mixed = lookAt(file("a.pdf"), file("b.heic", FileFormat.Heic))
        assertEquals(listOf(FileFormat.Pdf), mixed.targets)
        assertEquals(4, mixed.document?.pages?.total)
        assertEquals(Choices.Mixed, look(FileFormat.Txt, FileFormat.Heic))
    }

    @Test
    fun `an office file becomes a PDF first, and as text it says what is lost`() = runBlocking {
        val report = lookReady(FileFormat.Docx)
        assertEquals(listOf(FileFormat.Pdf, FileFormat.Txt, FileFormat.Html), report.targets)
        assertEquals(FileFormat.Pdf, report.selection.target)
        assertNull("A PDF keeps the looks", report.textOnly)
        assertFalse(report.hasQuality())
        assertTrue(report.canStart)
        fun Choices.Ready.with(target: FileFormat) = copy(selection = selection.copy(target = target))
        assertEquals(R.string.convert_text_only, report.with(FileFormat.Html).textOnly)
        val table = lookReady(FileFormat.Xlsx)
        assertEquals(listOf(FileFormat.Pdf, FileFormat.Csv), table.targets)
        assertEquals(R.string.convert_values_only, table.with(FileFormat.Csv).textOnly)
        assertEquals(listOf(FileFormat.Pdf), lookReady(FileFormat.Doc).targets)
        assertEquals(
            "A report and a table",
            listOf(FileFormat.Pdf),
            lookReady(FileFormat.Docx, FileFormat.Xlsx).targets
        )
    }

    @Test
    fun `without LibreOffice an office file says at once that only its text is kept`() = runBlocking {
        val report = lookReady(FileFormat.Docx, FileFormat.Odt)
        assertEquals(listOf(FileFormat.Txt, FileFormat.Html), report.targets)
        assertEquals(R.string.convert_text_only, report.textOnly)
        assertNull(lookReady(FileFormat.Txt).textOnly)
        assertEquals(Choices.Mixed, look(FileFormat.Odt, FileFormat.Xlsx))
    }

    @Test
    fun `no file stays open`() = runBlocking {
        lookAt(file("a.pdf"), file("b.pdf"))
        assertEquals(2, viewer.open)
        lookAt(file("c.pdf"))
        withTimeout(10_000) { while (viewer.open != 1) delay(10) }
        lookAt(file("a.txt", FileFormat.Txt))
        withTimeout(10_000) { while (viewer.open != 0) delay(10) }
    }
}
