package com.ta7weel.app

import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.work.testing.WorkManagerTestInitHelper
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowNetworkCapabilities

/** The real application, on a phone with mobile data and a WorkManager that does not outlive the test. */
class TestApplication : Ta7weelApplication() {
    override fun onCreate() {
        WorkManagerTestInitHelper.initializeTestWorkManager(this)
        val mobileData = ShadowNetworkCapabilities.newInstance()
        shadowOf(mobileData).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        val manager = getSystemService(ConnectivityManager::class.java)
        shadowOf(manager).setNetworkCapabilities(manager.activeNetwork, mobileData)
        super.onCreate()
    }
}
