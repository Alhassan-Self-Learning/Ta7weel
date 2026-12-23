package com.ta7weel.feature.library

import com.ta7weel.core.database.OutputEntity
import com.ta7weel.core.model.FileFormat
import com.ta7weel.testing.SampleFiles
import java.time.DayOfWeek
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryItemsTest {
    private val zone = ZoneId.of("Asia/Muscat")

    /** A Wednesday. */
    private val now = ZonedDateTime.of(2026, 12, 23, 10, 0, 0, 0, zone)

    private fun file(name: String, savedAt: ZonedDateTime = now, size: Long = 1): OutputEntity =
        SampleFiles.file(name, name, FileFormat.Png, size, savedAt.toInstant().toEpochMilli())

    private fun items(
        files: List<OutputEntity>,
        view: LibraryView = LibraryView(),
        week: DayOfWeek = DayOfWeek.SUNDAY
    ) = libraryItems(files, view, now, week).map {
        when (it) {
            is LibraryItem.Header -> it.period
            is LibraryItem.File -> it.file.name
        }
    }

    private fun month(year: Int, month: Int) =
        Period.Month(ZonedDateTime.of(year, month, 1, 0, 0, 0, 0, zone).toInstant().toEpochMilli())

    @Test
    fun filesAreGroupedByTheCalendarOfThePhone() {
        val files = listOf(
            file("tomorrow.png", now.plusDays(1)),
            file("midnight.png", now.withHour(0)),
            file("yesterday.png", now.withHour(0).minusSeconds(1)),
            file("sunday.png", now.withDayOfMonth(20)),
            file("saturday.png", now.withDayOfMonth(19)),
            file("november.png", now.minusMonths(1)),
            file("older.png", now.minusMonths(1).minusDays(3)),
            file("last-year.png", now.minusYears(1))
        )
        val expected = listOf(
            Period.Today, "tomorrow.png", "midnight.png",
            Period.ThisWeek, "yesterday.png", "sunday.png",
            Period.ThisMonth, "saturday.png",
            month(2026, 11), "november.png", "older.png",
            month(2025, 12), "last-year.png"
        )
        assertEquals(expected, items(files))
        assertEquals(
            "The week starts on Monday in other countries",
            listOf(Period.ThisWeek, "yesterday.png", Period.ThisMonth, "sunday.png"),
            items(files, week = DayOfWeek.MONDAY).subList(3, 7)
        )
        assertEquals(
            listOf(month(2025, 12), "last-year.png", month(2026, 11), "older.png"),
            items(files, LibraryView(sort = LibrarySort.Oldest)).take(4)
        )
    }

    @Test
    fun aListBySizeOrNameHasNoPeriods() {
        val files = listOf(file("b.png", size = 2), file("أحمد.png", size = 3), file("A.png", size = 1))
        assertEquals(
            listOf("أحمد.png", "b.png", "A.png"),
            items(files, LibraryView(sort = LibrarySort.Largest))
        )
        assertEquals(listOf("A.png", "b.png", "أحمد.png"), items(files, LibraryView(sort = LibrarySort.Name)))
    }

    @Test
    fun aFilterLeavesNoEmptyPeriods() {
        val files = listOf(file("a.png"), file("b.mp3", now.minusYears(1)))
        assertEquals(
            listOf(month(2025, 12), "b.mp3"),
            items(files, LibraryView(filter = LibraryFilter.Audio))
        )
        assertEquals(emptyList<Any>(), items(files, LibraryView(filter = LibraryFilter.Videos)))
    }

    @Test
    fun keysStayDifferentWithThousandsOfFiles() {
        val files = List(5_000) { file("$it.png", now.minusHours(it * 5L)) }
        val all = libraryItems(files, LibraryView(), now, DayOfWeek.SUNDAY)
        assertEquals(all.size, all.map { it.key }.toSet().size)
        assertEquals(5_000, all.count { it is LibraryItem.File })
    }

    @Test
    fun onlyWhatWorksForAllFilesIsOffered() {
        val readable = setOf(FileFormat.Png)
        val picture = file("a.png")
        val sound = file("b.mp3")
        val gone = file("c.png").copy(missing = true)
        assertEquals(
            FileAction.entries - FileAction.RemoveFromList,
            actionsFor(listOf(picture), readable)
        )
        assertEquals("Nothing converts it yet", false, FileAction.ConvertAgain in actionsFor(listOf(sound), readable))
        assertEquals(
            listOf(FileAction.Share, FileAction.Move, FileAction.Delete),
            actionsFor(listOf(picture, sound), readable)
        )
        assertEquals(listOf(FileAction.RemoveFromList), actionsFor(listOf(gone), readable))
        assertEquals(listOf(FileAction.Delete), actionsFor(listOf(gone, picture), readable))
        assertEquals(emptyList<FileAction>(), actionsFor(emptyList(), readable))
    }

    @Test
    fun twoFormatsWithOneTypeAreToldApartByTheName() {
        assertEquals(FileFormat.Ogg, file("a.ogg").format)
        assertEquals(FileFormat.Opus, file("a.opus").format)
        assertEquals(
            "The type counts more than a wrong name",
            FileFormat.Mp3,
            file("a.mp3").copy(name = "a.ogg").format
        )
    }
}
