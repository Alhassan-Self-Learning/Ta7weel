package com.ta7weel.app

import android.content.Context

/** For the release build, and the one that measures it. Neither has a component gallery. */
@Suppress("UnusedParameter")
internal fun galleryOpener(context: Context): (() -> Unit)? = null
