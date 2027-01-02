package com.celsoazevedo.radiohz.testing

import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Proves that every Android jar in robolectricSdk (app/build.gradle.kts) is resolved and usable:
 * API 36, the default, one below the target (docs/testing.md says why), API 29, the minimum, and
 * API 30 and 31. Behaviour that differs across an API threshold up to 36 (30, 31, 33 or 34) is
 * tested on 29 and 36, and the wallpaper colours' (31) on 30 and 31 too, so that moving the
 * threshold by one shows.
 */
@RunWith(AndroidJUnit4::class)
class RobolectricSdkTest {
    @Test
    fun runsOnAndroid16ByDefault() {
        assertEquals(36, Build.VERSION.SDK_INT)
    }

    @Test
    @Config(sdk = [29])
    fun runsOnTheMinimumLevel() {
        assertEquals(29, Build.VERSION.SDK_INT)
    }

    @Test
    @Config(sdk = [30])
    fun runsOnAndroid11() {
        assertEquals(30, Build.VERSION.SDK_INT)
    }

    @Test
    @Config(sdk = [31])
    fun runsOnAndroid12() {
        assertEquals(31, Build.VERSION.SDK_INT)
    }
}
