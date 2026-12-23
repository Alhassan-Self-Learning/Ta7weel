package com.ta7weel.feature.intake

/**
 * The types Ta7weel appears for in the share menu, and the ones the file picker offers.
 *
 * The manifest of the app lists the same ones, because Android reads them there. A test compares the two.
 */
val usableTypes: List<String> = listOf(
    "image/*",
    "video/*",
    "audio/*",
    // Some apps still call OGG files this.
    "application/ogg",
    "application/pdf",
    // Not `text/*`, which would include contacts and calendars.
    "text/plain",
    "text/markdown",
    "text/csv",
    "text/comma-separated-values",
    "text/html",
    "application/msword",
    "application/vnd.ms-excel",
    "application/vnd.ms-powerpoint",
    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    "application/vnd.openxmlformats-officedocument.presentationml.presentation",
    "application/vnd.oasis.opendocument.text",
    "application/vnd.oasis.opendocument.spreadsheet"
)
