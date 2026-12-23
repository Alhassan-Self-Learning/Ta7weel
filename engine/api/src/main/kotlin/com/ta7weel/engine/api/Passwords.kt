package com.ta7weel.engine.api

import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * The passwords of locked files, in memory and nowhere else. Create one for the whole app.
 *
 * What a job stores is only the key. After the app was closed the key opens nothing, and the user is asked again.
 */
class Passwords {
    private val known = ConcurrentHashMap<String, String>()

    fun keep(password: String): String = UUID.randomUUID().toString().also { known[it] = password }

    fun find(key: String): String? = known[key]
}
