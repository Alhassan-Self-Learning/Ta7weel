package com.ta7weel.app

import android.content.Context
import com.ta7weel.core.network.AddressGuard
import com.ta7weel.core.network.WebClient

/** Neither the release build nor the one that measures it knows a test server. */
@Suppress("UnusedParameter")
internal fun webClient(context: Context, guard: AddressGuard, version: String) = WebClient(guard, version)
