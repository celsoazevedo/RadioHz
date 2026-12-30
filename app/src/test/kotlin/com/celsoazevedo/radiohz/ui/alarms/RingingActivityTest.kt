package com.celsoazevedo.radiohz.ui.alarms

import android.app.Application
import android.content.ComponentName
import android.graphics.Color
import android.view.ContextThemeWrapper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The window of the ringing alarm's page before the page is drawn. */
@RunWith(AndroidJUnit4::class)
class RingingActivityTest {
    @Test @Config(qualifiers = "notnight") fun blackInLightMode() = assertBlack()

    @Test @Config(qualifiers = "night") fun blackInDarkMode() = assertBlack()

    /** Android takes the colour of the window it shows as the activity starts from its theme. */
    private fun assertBlack() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val page = ComponentName(app, RingingActivity::class.java)
        val theme = app.packageManager.getActivityInfo(page, 0).themeResource
        val window =
            ContextThemeWrapper(app, theme)
                .obtainStyledAttributes(intArrayOf(android.R.attr.windowBackground))
        assertEquals(Color.BLACK, window.getColor(0, Color.TRANSPARENT))
        window.recycle()
    }
}
