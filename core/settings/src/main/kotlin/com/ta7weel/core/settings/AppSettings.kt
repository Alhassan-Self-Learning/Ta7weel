package com.ta7weel.core.settings

/** How long the address of a finished download stays in the history. */
enum class LinkHistory(val days: Int?) {
    Off(0),
    OneDay(1),
    SevenDays(7),
    ThirtyDays(30),
    Forever(null)
}

/** Everything the user can set, apart from theme and language. See docs/decisions/0006 for those. */
data class AppSettings(
    /** Address of the folder the user picked for finished files. Null means the shared media folders. */
    val saveFolder: String? = null,
    val wifiOnly: Boolean = false,
    val parallelDownloads: Int = DEFAULT_PARALLEL_DOWNLOADS,
    /** Off removes the place a photo was taken from converted copies. */
    val keepLocation: Boolean = false,
    val linkHistory: LinkHistory = LinkHistory.ThirtyDays,
    /** Whether the part that reads posts may replace itself with a newer official version. */
    val updateDownloader: Boolean = true,
    /** Whether pages in the browser load without advertisements and trackers. */
    val blockAds: Boolean = true,
    /** Whether the browser keeps a list of the pages that were visited. */
    val keepVisited: Boolean = false
) {
    init {
        require(parallelDownloads in PARALLEL_DOWNLOADS) { "$parallelDownloads downloads at once" }
    }

    companion object {
        val PARALLEL_DOWNLOADS = 1..4
        private const val DEFAULT_PARALLEL_DOWNLOADS = 2
    }
}
