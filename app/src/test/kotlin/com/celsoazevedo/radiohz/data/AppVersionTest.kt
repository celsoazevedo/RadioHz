package com.celsoazevedo.radiohz.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The version name About shows and the User-Agent sends, from the package manager. */
@RunWith(AndroidJUnit4::class)
class AppVersionTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun theVersionNameComesFromTheBuild() {
        assertEquals("0.3.0", appVersionName(context))
    }

    @Test
    @Config(sdk = [29])
    fun theVersionNameIsReadTheSameBeforeAndroid13() {
        assertEquals("0.3.0", appVersionName(context))
    }
}
