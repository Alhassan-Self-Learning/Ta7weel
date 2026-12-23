package com.ta7weel.app

import android.media.MediaCodecInfo.CodecCapabilities
import android.media.MediaCodecInfo.CodecProfileLevel
import android.media.MediaFormat
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.work.testing.WorkManagerTestInitHelper
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.MediaCodecInfoBuilder
import org.robolectric.shadows.MediaCodecInfoBuilder.CodecCapabilitiesBuilder
import org.robolectric.shadows.ShadowMediaCodecList
import org.robolectric.shadows.ShadowNetworkCapabilities

/** The real application, on a phone that reads HEIC, with mobile data and a WorkManager that does not outlive the test. */
class TestApplication : Ta7weelApplication() {
    override fun onCreate() {
        ShadowMediaCodecList.addCodec(
            MediaCodecInfoBuilder.newBuilder().setName("test.hevc.decoder").setCapabilities(
                CodecCapabilitiesBuilder.newBuilder()
                    .setMediaFormat(MediaFormat().apply { setString(MediaFormat.KEY_MIME, "video/hevc") })
                    .setProfileLevels(
                        arrayOf(
                            CodecProfileLevel().apply {
                                profile = CodecProfileLevel.HEVCProfileMain
                                level = CodecProfileLevel.HEVCMainTierLevel4
                            }
                        )
                    )
                    .setColorFormats(intArrayOf(CodecCapabilities.COLOR_FormatYUV420Flexible))
                    .build()
            ).build()
        )
        WorkManagerTestInitHelper.initializeTestWorkManager(this)
        val mobileData = ShadowNetworkCapabilities.newInstance()
        shadowOf(mobileData).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        val manager = getSystemService(ConnectivityManager::class.java)
        shadowOf(manager).setNetworkCapabilities(manager.activeNetwork, mobileData)
        super.onCreate()
    }
}
