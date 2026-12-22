package com.ta7weel.feature.intake

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.testing.NoNetworkRule
import java.net.Socket
import java.net.URL
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** A trap that catches nothing would let every other test pass. */
@RunWith(AndroidJUnit4::class)
class NoNetworkRuleTest {
    @get:Rule
    val network = NoNetworkRule()

    @Test
    fun catchesEveryWayToConnect() {
        assertThrows(Exception::class.java) { URL("https://www.youtube.com/watch?v=a").openStream() }
        assertEquals(1, network.takeAttempts().size)
        assertThrows(Exception::class.java) { Socket() }
        assertThrows(Exception::class.java) { Socket("127.0.0.1", 9) }
        assertEquals(listOf("a socket", "a socket"), network.takeAttempts())
        network.assertUnused()
    }
}
