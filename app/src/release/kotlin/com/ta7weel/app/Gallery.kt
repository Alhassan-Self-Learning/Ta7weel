package com.ta7weel.app

import android.content.Context

/** Release builds have no component gallery. */
@Suppress("UnusedParameter")
internal fun galleryOpener(context: Context): (() -> Unit)? = null
