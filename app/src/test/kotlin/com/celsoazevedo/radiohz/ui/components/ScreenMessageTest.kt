package com.celsoazevedo.radiohz.ui.components

import android.content.Context
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.testing.announcedWhile
import com.celsoazevedo.radiohz.testing.screenReaderOn
import com.celsoazevedo.radiohz.ui.format.formatCount
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * A screen's one-off message in the app's snackbar ([ScreenMessage], [SnackbarMessage]): a string,
 * or a count with its noun, announced as it shows, for the snackbar's short duration with no
 * action, and replaced by a new one; and the messages after a delete in History and Recordings, in
 * the singular and the plural.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB")
class ScreenMessageTest {
    @get:Rule val compose = createComposeRule()

    private val resources = ApplicationProvider.getApplicationContext<Context>().resources

    @Test
    fun theMessagesAfterADeleteSayHowManyInTheSingularAndThePlural() {
        val sessions = R.plurals.history_delete_sessions_message
        val table =
            listOf(
                Triple(sessions, 1, "1 item deleted from listening history"),
                Triple(sessions, 3, "3 items deleted from listening history"),
                Triple(R.plurals.history_delete_tracks_message, 1, "1 song deleted"),
                Triple(R.plurals.history_delete_tracks_message, 1250, "1,250 songs deleted"),
                Triple(R.plurals.recordings_delete_selected_message, 1, "1 recording deleted"),
                Triple(R.plurals.recordings_delete_selected_message, 3, "3 recordings deleted"),
            )

        table.forEach { (noun, count, expected) ->
            assertEquals(expected, formatCount(resources, noun, count))
        }
    }

    @Test
    fun aMessageShowsForTheShortDurationWithNoActionAndANewOneReplacesIt() {
        val snackbars = SnackbarHostState()
        var message by mutableStateOf<ScreenMessage?>(null)
        var shown = 0
        compose.showComponents(snackbars = snackbars) {
            SnackbarMessage(message) {
                shown++
                message = null
            }
        }

        compose.runOnIdle {
            message = ScreenMessage.Count(R.plurals.history_delete_tracks_message, 3)
        }
        compose.waitForIdle()
        val visuals = checkNotNull(snackbars.currentSnackbarData).visuals
        assertEquals("3 songs deleted", visuals.message)
        assertNull(visuals.actionLabel)
        assertEquals(SnackbarDuration.Short, visuals.duration)

        compose.runOnIdle { message = ScreenMessage.Text(R.string.recordings_delete_message) }
        compose.waitForIdle()
        assertEquals("Recording deleted", snackbars.currentSnackbarData?.visuals?.message)
        assertEquals(0, shown)

        compose.runOnIdle { snackbars.currentSnackbarData?.dismiss() }
        compose.waitForIdle()
        assertNull(snackbars.currentSnackbarData)
        assertEquals(1, shown)
    }

    @Test
    fun aMessageIsAnnouncedOnceAsItShows() {
        screenReaderOn()
        var message by mutableStateOf<ScreenMessage?>(null)
        compose.showComponents { SnackbarMessage(message) { message = null } }

        val heard = compose.announcedWhile {
            compose.runOnIdle { message = ScreenMessage.Text(R.string.recordings_delete_message) }
        }

        assertEquals(heard.toString(), 1, heard.count { said -> "Recording deleted" in said })
    }
}
