package com.ta7weel.feature.activity

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings

/** Phones whose battery managers go further than Android itself, and need steps of their own. */
enum class PhoneMaker {
    Xiaomi,
    Samsung,
    Other;

    companion object {
        val current: PhoneMaker get() = of(Build.MANUFACTURER)

        fun of(manufacturer: String): PhoneMaker = when (manufacturer.lowercase()) {
            // Redmi and Poco phones mostly say Xiaomi too, but not all of them.
            "xiaomi", "redmi", "poco" -> Xiaomi

            "samsung" -> Samsung

            else -> Other
        }
    }
}

/** A page in the phone's own settings that helps. */
enum class PhoneSetting { AppInfo, XiaomiBattery, XiaomiAutostart, SamsungBattery, IgnoreOptimization }

/**
 * The page itself first, then the nearest one that every phone has.
 *
 * The makers never published the addresses of their own pages, and move them between versions.
 */
internal fun PhoneSetting.intents(packageName: String, appName: String): List<Intent> {
    val own = when (this) {
        PhoneSetting.AppInfo -> null

        PhoneSetting.XiaomiBattery -> Intent()
            .setComponent(
                ComponentName("com.miui.powerkeeper", "com.miui.powerkeeper.ui.HiddenAppsConfigActivity")
            )
            .putExtra("package_name", packageName)
            .putExtra("package_label", appName)

        PhoneSetting.XiaomiAutostart -> Intent().setComponent(
            ComponentName(
                "com.miui.securitycenter",
                "com.miui.permcenter.autostart.AutoStartManagementActivity"
            )
        )

        PhoneSetting.SamsungBattery -> Intent("com.samsung.android.sm.ACTION_BATTERY")
            .setPackage("com.samsung.android.lool")

        PhoneSetting.IgnoreOptimization -> Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
    }
    val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
    return listOfNotNull(own, details, Intent(Settings.ACTION_SETTINGS))
}

internal fun Context.openPhoneSetting(setting: PhoneSetting) {
    val appName = applicationInfo.loadLabel(packageManager).toString()
    for (intent in setting.intents(packageName, appName)) {
        try {
            startActivity(intent)
            return
        } catch (_: ActivityNotFoundException) {
            // Not on this phone. The next one is more general.
        } catch (_: SecurityException) {
            // There, but closed to other apps.
        }
    }
}
