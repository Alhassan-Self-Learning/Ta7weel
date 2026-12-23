package com.ta7weel.app

import android.content.Context
import com.ta7weel.core.network.AddressGuard
import com.ta7weel.core.network.WebClient

/** Release builds know no test server. */
@Suppress("UnusedParameter")
internal fun webClient(context: Context, guard: AddressGuard, version: String) = WebClient(guard, version)
