package com.ta7weel.app

import android.content.Context
import androidx.core.content.edit
import com.ta7weel.core.network.AddressGuard
import com.ta7weel.core.network.PublicAddress
import com.ta7weel.core.network.WebClient
import java.net.InetAddress
import okhttp3.Dns

/**
 * Lets the emulator tests download from a server on the same machine, which has only a private address.
 *
 * One made-up name leads to one address, for as long as a test wants. Every other rule stays as it is. Only
 * the debug build and the rehearsal have this, and there only tests and adb can turn it on.
 */
internal object TestServer {
    const val HOST = "files.ta7weel.test"
    private const val FILE = "test_server"
    private const val ADDRESS = "address"

    /** Kept, because the tests kill the app and restart the phone. Null turns it off. */
    fun set(context: Context, address: String?) =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit(commit = true) { putString(ADDRESS, address) }

    fun address(context: Context): InetAddress? = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        .getString(ADDRESS, null)?.let(InetAddress::getByName)
}

internal fun webClient(context: Context, guard: AddressGuard, version: String) = WebClient(
    guard = guard,
    version = version,
    lookUp = { name ->
        TestServer.address(context)?.takeIf { name == TestServer.HOST }?.let(::listOf) ?: Dns.SYSTEM.lookup(name)
    },
    isAllowed = { PublicAddress.isPublic(it) || it == TestServer.address(context) }
)
