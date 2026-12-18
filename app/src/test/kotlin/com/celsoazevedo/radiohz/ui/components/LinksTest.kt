package com.celsoazevedo.radiohz.ui.components

import android.app.Application
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/** Opening a web link: only `http` and `https`, and nothing harmful without a browser. */
@RunWith(AndroidJUnit4::class)
class LinksTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()

    @Test
    fun opensAWebAddressInTheBrowser() {
        openWebPage(app, " https://stations.example/fip ")

        val started = shadowOf(app).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, started.action)
        assertEquals("https://stations.example/fip", started.dataString)
        assertEquals(setOf(Intent.CATEGORY_BROWSABLE), started.categories)
        assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK, started.flags and Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    @Test
    fun opensNothingButHttpAndHttps() {
        for (address in
            listOf(
                "",
                "javascript:alert(1)",
                "file:///data/data/com.celsoazevedo.radiohz/files/x",
                "content://media/external/audio/media/1",
                "intent://scan/#Intent;scheme=zxing;end",
                "ftp://stations.example/",
                "stations.example",
            )) {
            openWebPage(app, address)

            assertNull(address, shadowOf(app).nextStartedActivity)
        }
    }

    @Test
    fun anotherAppsScreenStartsInATaskOfItsOwnFromTheApplication() {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain")

        startOtherApp(app, Intent.createChooser(send, null))

        val started = shadowOf(app).nextStartedActivity
        assertEquals(Intent.ACTION_CHOOSER, started.action)
        assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK, started.flags and Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    @Test
    fun anotherAppsScreenThatNothingCanShowIsLeftAsItWas() {
        shadowOf(app).checkActivities(true)

        startOtherApp(app, Intent(Intent.ACTION_VIEW).setDataAndType(null, "audio/x-none"))

        assertNull(shadowOf(app).nextStartedActivity)
    }

    @Test
    fun aPhoneWithoutABrowserIsLeftAsItWas() {
        // Robolectric now fails to start an activity nothing can handle, as Android does.
        shadowOf(app).checkActivities(true)

        openWebPage(app, "https://stations.example/fip")

        assertNull(shadowOf(app).nextStartedActivity)
    }
}
