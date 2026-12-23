package com.ta7weel.feature.library

import com.ta7weel.core.database.OutputEntity
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters

/**
 * Puts files in the order of [view], with a title above each period. A list by size or by name has no periods.
 *
 * [files] are the newest first and already searched. Runs away from the main thread.
 */
internal fun libraryItems(
    files: List<OutputEntity>,
    view: LibraryView,
    now: ZonedDateTime,
    weekStart: DayOfWeek
): List<LibraryItem> {
    val shown = if (view.filter.kind == null) files else files.filter { it.kind == view.filter.kind }
    return when (view.sort) {
        LibrarySort.Newest -> grouped(shown, now, weekStart)
        LibrarySort.Oldest -> grouped(shown.asReversed(), now, weekStart)
        LibrarySort.Largest -> shown.sortedByDescending { it.size }.map(LibraryItem::File)
        LibrarySort.Name -> shown.sortedBy { it.searchName }.map(LibraryItem::File)
    }
}

private fun grouped(files: List<OutputEntity>, now: ZonedDateTime, weekStart: DayOfWeek): List<LibraryItem> {
    val today = now.toLocalDate()
    val firstOfWeek = today.with(TemporalAdjusters.previousOrSame(weekStart))
    return buildList(files.size + files.size / 16) {
        var last: Period? = null
        // Files of one day follow each other, so each day is only looked at once.
        var lastDay: LocalDate? = null
        for (file in files) {
            val day = Instant.ofEpochMilli(file.createdAt).atZone(now.zone).toLocalDate()
            if (day != lastDay) {
                lastDay = day
                val period = when {
                    // A file from the future means that the clock was changed.
                    day >= today -> Period.Today

                    day >= firstOfWeek -> Period.ThisWeek

                    day.year == today.year && day.month == today.month -> Period.ThisMonth

                    else -> Period.Month(day.withDayOfMonth(1).atStartOfDay(now.zone).toInstant().toEpochMilli())
                }
                if (period != last) add(LibraryItem.Header(period))
                last = period
            }
            add(LibraryItem.File(file))
        }
    }
}
