package com.celsoazevedo.radiohz.data

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/**
 * The app's version name, as the build sets it, for example "0.1.0". The User-Agent sends it and
 * About shows it.
 */
fun appVersionName(context: Context): String {
    val packages = context.packageManager
    val info =
        if (Build.VERSION.SDK_INT >= 33) {
            packages.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION") packages.getPackageInfo(context.packageName, 0)
        }
    return checkNotNull(info.versionName) { "The app has no version name" }
}
