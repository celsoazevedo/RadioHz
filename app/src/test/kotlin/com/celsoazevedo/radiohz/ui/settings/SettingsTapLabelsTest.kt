package com.celsoazevedo.radiohz.ui.settings

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.CastFormat
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.screenReaderStops
import com.celsoazevedo.radiohz.ui.navigation.Destination
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Each row of Settings and the menu pages says what a tap on it does, which screen readers read
 * after the row (docs/features/settings-and-menu.md, accessibility).
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class SettingsTapLabelsTest {
    @get:Rule val compose = createComposeRule()

    private val graph = TestAppGraph().withSampleData()

    /** The stop of the row whose text starts with [headline]: its text and what it offers. */
    private fun stop(headline: String): String {
        val stops = compose.screenReaderStops()
        return stops.singleOrNull { it.startsWith(headline) } ?: error("$headline in $stops")
    }

    private fun assertSays(headline: String, label: String) {
        val stop = stop(headline)
        assertTrue(stop, stop.endsWith("{click: $label}"))
    }

    @Test
    fun theRowsThatOpenAPageSayOpen() {
        compose.showSettingsPage(graph)

        assertSays("Appearance", "Open")
        assertSays("Country", "Open")
        assertSays("Playback", "Open")
    }

    @Test
    fun theRowsThatClearSayClear() {
        graph.logoStore.usedBytes.value = 12_300_000
        compose.showSettingsPage(graph)

        assertSays("Clear cache", "Clear")
    }

    @Test
    fun deleteHistoryAndTheRecordingRowsSayTheyOpen() {
        compose.showSettingsPage(graph)

        assertSays("Delete history", "Open")
        assertSays("Recording options", "Open")
        assertSays("Delete recordings", "Open")
        assertSays("Alarm defaults", "Open")
        assertSays("Cast options", "Open")
    }

    @Test
    fun playbacksRowsSayTheyOpen() {
        compose.showSettingsPage(graph, Destination.Playback)

        listOf("Buffer before playing", "Keep trying for").forEach { assertSays(it, "Open") }
    }

    @Test
    fun recordingOptionsRowsSayTheyOpen() {
        compose.showSettingsPage(graph, Destination.RecordingOptions)

        listOf(
                "Keep recordings",
                "Save recordings to",
                "Recording limit",
                "Recording format",
                "Converted format",
                "Bitrate",
            )
            .forEach { assertSays(it, "Open") }
    }

    @Test
    fun theStationFormsLogoRowsSayTheyOpen() {
        compose.showSettingsPage(graph, Destination.StationForm())

        assertSays("From this device", "Open")
        assertSays("From the web", "Open")
    }

    @Test
    fun exportAndImportOpenTheirPages() {
        compose.showSettingsPage(graph)

        assertSays("Export backup", "Open")
        assertSays("Import backup", "Open")
    }

    @Test fun onExportBackup() = assertEveryRowSaysWhatATapDoes(Destination.ExportBackup)

    @Test fun onImportBackup() = assertEveryRowSaysWhatATapDoes(Destination.ImportBackup)

    /**
     * Every stop on [page] that a tap acts on either names what the tap does or has a role whose
     * action screen readers already word, as a button, a radio button or a switch.
     */
    private fun assertEveryRowSaysWhatATapDoes(page: Destination) {
        compose.showSettingsPage(graph, page)

        val unnamed = compose.screenReaderStops().filter { it.endsWith("{click}") && "[" !in it }

        assertEquals("Rows whose tap is not named", emptyList<String>(), unnamed)
    }

    @Test fun onSettings() = assertEveryRowSaysWhatATapDoes(Destination.Settings)

    /** With the audio format and bitrate shown. */
    @Test
    fun onCastOptions() {
        graph.settings.settings.value =
            Settings(castThroughPhone = true, castFormat = CastFormat.Opus)
        assertEveryRowSaysWhatATapDoes(Destination.CastOptions)
        listOf("Audio format", "Bitrate").forEach { assertSays(it, "Open") }
    }

    @Test fun onAppearance() = assertEveryRowSaysWhatATapDoes(Destination.Appearance)

    @Test fun onLanguage() = assertEveryRowSaysWhatATapDoes(Destination.Language)

    @Test fun onCountry() = assertEveryRowSaysWhatATapDoes(Destination.Country)

    @Test fun onPlayback() = assertEveryRowSaysWhatATapDoes(Destination.Playback)

    @Test fun onRecordingOptions() = assertEveryRowSaysWhatATapDoes(Destination.RecordingOptions)

    @Test fun onAlarmDefaults() = assertEveryRowSaysWhatATapDoes(Destination.AlarmDefaults)

    @Test fun onStationForm() = assertEveryRowSaysWhatATapDoes(Destination.StationForm())

    @Test
    fun onEditStation() {
        graph.stations.put(StationEditScreenTest.RIVERSIDE)
        graph.stationEdits.put(StationEditScreenTest.RIVERSIDE_EDIT)
        assertEveryRowSaysWhatATapDoes(Destination.EditStation(StationEditScreenTest.RIVERSIDE.id))
    }

    @Test fun onHelp() = assertEveryRowSaysWhatATapDoes(Destination.Help)

    @Test fun onAbout() = assertEveryRowSaysWhatATapDoes(Destination.About)

    @Test fun onLicences() = assertEveryRowSaysWhatATapDoes(Destination.Licences)
}
