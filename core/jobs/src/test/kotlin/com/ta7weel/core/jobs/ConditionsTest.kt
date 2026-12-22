package com.ta7weel.core.jobs

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.PowerManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowNetworkCapabilities

@RunWith(AndroidJUnit4::class)
class ConditionsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun severeHeatCountsUntilThePhoneIsAlmostCool() {
        val statuses = listOf(
            PowerManager.THERMAL_STATUS_MODERATE to false,
            PowerManager.THERMAL_STATUS_SEVERE to true,
            PowerManager.THERMAL_STATUS_MODERATE to true,
            PowerManager.THERMAL_STATUS_CRITICAL to true,
            PowerManager.THERMAL_STATUS_LIGHT to false,
            PowerManager.THERMAL_STATUS_MODERATE to false
        )
        assertEquals(statuses.map { it.second }, statuses.map { it.first }.runningFold(false, ::isTooHot).drop(1))
    }

    @Test
    fun theNetworkAndTheHeatAreFollowed() = runBlocking {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val power = context.getSystemService(PowerManager::class.java)
        val active = checkNotNull(manager.activeNetwork)
        shadowOf(manager).setNetworkCapabilities(active, capabilities(metered = true))
        shadowOf(power).setCurrentThermalStatus(PowerManager.THERMAL_STATUS_NONE)
        val seen = mutableListOf<Conditions>()
        val watching = launch(Dispatchers.Unconfined, CoroutineStart.UNDISPATCHED) {
            watchConditions(context).collect { seen += it }
        }
        fun tell(change: (ConnectivityManager.NetworkCallback) -> Unit) =
            shadowOf(manager).networkCallbacks.toList().forEach(change)
        tell { it.onCapabilitiesChanged(active, capabilities(metered = false)) }
        tell { it.onLost(active) }
        assertEquals(listOf(NetworkState.Metered, NetworkState.Unmetered, NetworkState.None), seen.map { it.network })
        watching.cancel()
        assertEquals("Nobody listens any more", 0, shadowOf(manager).networkCallbacks.size)
    }

    private fun capabilities(metered: Boolean): NetworkCapabilities = ShadowNetworkCapabilities.newInstance().also {
        shadowOf(it).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        if (!metered) shadowOf(it).addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }
}
