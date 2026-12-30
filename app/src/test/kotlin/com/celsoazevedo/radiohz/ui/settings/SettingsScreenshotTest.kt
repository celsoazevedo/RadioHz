package com.celsoazevedo.radiohz.ui.settings

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.BuildConfig
import com.celsoazevedo.radiohz.data.BackupType
import com.celsoazevedo.radiohz.data.TransferOutcome
import com.celsoazevedo.radiohz.data.export
import com.celsoazevedo.radiohz.data.model.CastFormat
import com.celsoazevedo.radiohz.data.model.ConvertedFormat
import com.celsoazevedo.radiohz.data.model.IcecastStatus
import com.celsoazevedo.radiohz.data.model.Mode
import com.celsoazevedo.radiohz.data.model.RecordingPlace
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.data.model.StationEdit
import com.celsoazevedo.radiohz.data.model.StationSource
import com.celsoazevedo.radiohz.playback.RecordingStorage
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.assertNoTextCutOff
import com.celsoazevedo.radiohz.ui.RadioHzApp
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.theme.SchemeStyle
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import java.io.ByteArrayOutputStream
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The key screens of Settings and the menu (docs/testing.md, screenshots), on a phone in light
 * unless named otherwise, with the sample data. Baselines live in src/test/screenshots/settings.
 */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-mdpi")
class SettingsScreenshotTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val graph = TestAppGraph().withSampleData()

    private fun show(page: Destination, style: SchemeStyle = SchemeStyle.Light) {
        graph.logoStore.usedBytes.value = 12_300_000
        compose.showSettingsPage(graph, page, style = style)
    }

    /**
     * Stores a station the user added, with a fixed ID, so that its logo's colour, which comes from
     * the ID, is the same on each run.
     */
    private fun own(n: Int, name: String, address: String) {
        graph.stations.put(
            SampleData.harbourJazz.copy(
                id = "00000000-0000-4000-8000-%012d".format(Locale.ROOT, n),
                name = name,
                url = address,
                urlResolved = "",
                favicon = "",
                source = StationSource.Own,
            ),
        )
    }

    /** Riverside's name edited, and an image from the device as its logo, as the design's. */
    private val riversideImage =
        StationEditScreenTest.RIVERSIDE_EDIT.copy(favicon = "own-logo:" + "0".repeat(64))

    private fun capture(name: String) {
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("settings/$name.png")
        compose.assertNoTextCutOff()
    }

    /** The whole screen, with a dialog open over the page. */
    private fun captureScreen(name: String) {
        compose.waitForIdle()
        captureScreenRoboImage("settings/$name.png")
        compose.assertNoTextCutOff()
    }

    @Test
    fun settings() {
        show(Destination.Settings)
        capture("settings")
    }

    @Test
    fun settingsDark() {
        graph.settings.settings.value = Settings(mode = Mode.Dark)
        show(Destination.Settings, SchemeStyle.Dark)
        capture("settings_dark")
    }

    @Test
    fun settingsPureBlack() {
        graph.settings.settings.value = Settings(mode = Mode.Dark, pureBlack = true)
        show(Destination.Settings, SchemeStyle.Black)
        capture("settings_black")
    }

    @Test
    @Config(fontScale = 2f)
    fun settingsLargeText() {
        show(Destination.Settings)
        capture("settings_200")
    }

    /** The Recording group at 200%, scrolled to: its switches and their notes. */
    @Test
    @Config(fontScale = 2f)
    fun settingsRecordingLargeText() {
        show(Destination.Settings)
        compose.onNode(hasClickAction() and hasText("Delete recordings")).performScrollTo()
        capture("settings_recording_200")
    }

    /** The Alarms group, scrolled to. */
    @Test
    fun settingsAlarms() {
        show(Destination.Settings)
        compose.onNode(hasClickAction() and hasText("Import backup")).performScrollTo()
        capture("settings_alarms")
    }

    /** Cast off: Cast options is hidden. */
    @Test
    fun settingsCastOff() {
        graph.settings.settings.value = Settings(cast = false)
        show(Destination.Settings)
        compose.onNode(hasClickAction() and hasText("Import backup")).performScrollTo()
        capture("settings_cast_off")
    }

    /** An export under way: how far it has gone, over its progress indicator. */
    @Test
    fun settingsExporting() {
        val scope = CoroutineScope(Dispatchers.IO)
        val hold = graph.backup.runningExport(scope, 45)
        try {
            show(Destination.Settings)
            capture("settings_exporting")
        } finally {
            hold.complete(Unit)
            scope.cancel()
        }
    }

    /** History and Recording off: Keep history and Recording options are hidden. */
    @Test
    fun settingsSwitchesOff() {
        graph.settings.settings.value = Settings(history = false, recording = false)
        show(Destination.Settings)
        capture("settings_switches_off")
    }

    /** Automatic first, with what it does under it, then the tabs. */
    @Test
    fun startPageWindow() {
        showStartPageWindow()
        captureScreen("settings_start_page")
    }

    @Test
    fun startPageWindowDark() {
        graph.settings.settings.value = Settings(mode = Mode.Dark)
        showStartPageWindow(SchemeStyle.Dark)
        captureScreen("settings_start_page_dark")
    }

    @Test
    @Config(fontScale = 2f)
    fun startPageWindowLargeText() {
        showStartPageWindow()
        captureScreen("settings_start_page_200")
    }

    @Test
    @Config(qualifiers = "+ldrtl")
    fun startPageWindowRightToLeft() {
        showStartPageWindow()
        captureScreen("settings_start_page_rtl")
    }

    private fun showStartPageWindow(style: SchemeStyle = SchemeStyle.Light) {
        show(Destination.Settings, style)
        compose.onNode(hasClickAction() and hasText("Start page")).performClick()
    }

    /**
     * Automatic first, with what it does under it, then the app's languages, each named in itself:
     * those of the debug build, with the pseudo-locales en-XA and ar-XB.
     */
    @Test
    fun language() {
        show(Destination.Language)
        captureScreen("settings_language")
    }

    @Test
    fun languageDark() {
        graph.settings.settings.value = Settings(mode = Mode.Dark)
        show(Destination.Language, SchemeStyle.Dark)
        captureScreen("settings_language_dark")
    }

    @Test
    @Config(fontScale = 2f)
    fun languageLargeText() {
        show(Destination.Language)
        captureScreen("settings_language_200")
    }

    @Test
    @Config(qualifiers = "+ldrtl")
    fun languageRightToLeft() {
        show(Destination.Language)
        captureScreen("settings_language_rtl")
    }

    /** Delete recordings' question. */
    @Test
    fun deleteRecordingsQuestion() {
        show(Destination.Settings)
        compose
            .onNode(hasClickAction() and hasText("Delete recordings"))
            .performScrollTo()
            .performClick()
        compose.onNodeWithText("Delete all recordings?").assertExists()
        captureScreen("settings_delete_recordings")
    }

    @Test
    fun recordingOptions() {
        show(Destination.RecordingOptions)
        capture("recording_options")
    }

    @Test
    fun recordingOptionsDark() {
        graph.settings.settings.value = Settings(mode = Mode.Dark)
        show(Destination.RecordingOptions, SchemeStyle.Dark)
        capture("recording_options_dark")
    }

    @Test
    fun recordingOptionsPureBlack() {
        graph.settings.settings.value = Settings(mode = Mode.Dark, pureBlack = true)
        show(Destination.RecordingOptions, SchemeStyle.Black)
        capture("recording_options_black")
    }

    @Test
    @Config(fontScale = 2f)
    fun recordingOptionsLargeText() {
        show(Destination.RecordingOptions)
        capture("recording_options_200")
    }

    @Test
    @Config(qualifiers = "+ldrtl")
    fun recordingOptionsRightToLeft() {
        show(Destination.RecordingOptions)
        capture("recording_options_rtl")
    }

    /** An SD card chosen and taken out, with FLAC chosen: no bitrate. */
    @Test
    fun recordingOptionsNotAvailable() {
        graph.player.storage = RecordingStorage(place = RecordingPlace.SdCard, available = false)
        graph.settings.settings.value =
            Settings(recordingPlace = RecordingPlace.SdCard, convertedFormat = ConvertedFormat.Flac)
        show(Destination.RecordingOptions)
        capture("recording_options_not_available")
    }

    /** The places' window, the SD card chosen and not there. */
    @Test
    fun recordingOptionsPlaces() {
        graph.player.storage =
            RecordingStorage(place = RecordingPlace.SdCard, available = false, usbDrive = true)
        graph.settings.settings.value = Settings(recordingPlace = RecordingPlace.SdCard)
        show(Destination.RecordingOptions)
        compose.onNode(hasClickAction() and hasText("Save recordings to")).performClick()
        captureScreen("recording_options_places")
    }

    /** Recording limit's window: the lengths, then No limit, the one in use. */
    @Test
    fun recordingOptionsRecordingLimit() {
        show(Destination.RecordingOptions)
        compose.onNode(hasClickAction() and hasText("Recording limit")).performClick()
        captureScreen("recording_options_recording_limit")
    }

    /** The recording formats' window, each one's line under it. */
    @Test
    fun recordingOptionsRecordingFormat() {
        show(Destination.RecordingOptions)
        compose.onNode(hasClickAction() and hasText("Recording format")).performClick()
        captureScreen("recording_options_recording_format")
    }

    /** The converted formats' window, its note over them and each one's description under it. */
    @Test
    fun recordingOptionsConvertedFormat() {
        showConvertedFormatWindow()
        captureScreen("recording_options_converted_format")
    }

    @Test
    fun recordingOptionsConvertedFormatDark() {
        graph.settings.settings.value = Settings(mode = Mode.Dark)
        showConvertedFormatWindow(SchemeStyle.Dark)
        captureScreen("recording_options_converted_format_dark")
    }

    @Test
    @Config(fontScale = 2f)
    fun recordingOptionsConvertedFormatLargeText() {
        showConvertedFormatWindow()
        captureScreen("recording_options_converted_format_200")
    }

    @Test
    @Config(qualifiers = "+ldrtl")
    fun recordingOptionsConvertedFormatRightToLeft() {
        showConvertedFormatWindow()
        captureScreen("recording_options_converted_format_rtl")
    }

    private fun showConvertedFormatWindow(style: SchemeStyle = SchemeStyle.Light) {
        show(Destination.RecordingOptions, style)
        compose.onNode(hasClickAction() and hasText("Converted format")).performClick()
    }

    @Test
    fun playback() {
        show(Destination.Playback)
        capture("playback")
    }

    /** With Song artwork on, and Only on Wi-Fi under it. */
    @Test
    fun playbackDark() {
        graph.settings.settings.value = Settings(mode = Mode.Dark, songArtwork = true)
        show(Destination.Playback, SchemeStyle.Dark)
        capture("playback_dark")
    }

    /** With Song artwork on, and Only on Wi-Fi under it. */
    @Test
    @Config(fontScale = 2f)
    fun playbackLargeText() {
        graph.settings.settings.value = Settings(songArtwork = true)
        show(Destination.Playback)
        capture("playback_200")
    }

    /** With Song artwork on, and Only on Wi-Fi under it. */
    @Test
    @Config(qualifiers = "+ldrtl")
    fun playbackRightToLeft() {
        graph.settings.settings.value = Settings(songArtwork = true)
        show(Destination.Playback)
        capture("playback_rtl")
    }

    /** Buffer before playing's window: its note over the choices, each one's line under it. */
    @Test
    fun playbackBuffer() {
        showPlaybackWindow("Buffer before playing")
        captureScreen("playback_buffer")
    }

    @Test
    fun playbackBufferDark() {
        graph.settings.settings.value = Settings(mode = Mode.Dark)
        showPlaybackWindow("Buffer before playing", SchemeStyle.Dark)
        captureScreen("playback_buffer_dark")
    }

    @Test
    @Config(fontScale = 2f)
    fun playbackBufferLargeText() {
        showPlaybackWindow("Buffer before playing")
        captureScreen("playback_buffer_200")
    }

    @Test
    @Config(qualifiers = "+ldrtl")
    fun playbackBufferRightToLeft() {
        showPlaybackWindow("Buffer before playing")
        captureScreen("playback_buffer_rtl")
    }

    /** Keep trying for's window, Until you stop it with its line under it. */
    @Test
    fun playbackKeepTrying() {
        showPlaybackWindow("Keep trying for")
        captureScreen("playback_keep_trying")
    }

    private fun showPlaybackWindow(row: String, style: SchemeStyle = SchemeStyle.Light) {
        show(Destination.Playback, style)
        compose.onNode(hasClickAction() and hasText(row)).performClick()
    }

    @Test
    fun alarmDefaults() {
        show(Destination.AlarmDefaults)
        capture("alarm_defaults")
    }

    @Test
    fun alarmDefaultsDark() {
        graph.settings.settings.value = Settings(mode = Mode.Dark)
        show(Destination.AlarmDefaults, SchemeStyle.Dark)
        capture("alarm_defaults_dark")
    }

    @Test
    @Config(fontScale = 2f)
    fun alarmDefaultsLargeText() {
        show(Destination.AlarmDefaults)
        capture("alarm_defaults_200")
    }

    /** Play through this device off, as at first: the page is its switch alone. */
    @Test
    fun castOptions() {
        show(Destination.CastOptions)
        capture("cast_options")
    }

    /** With every row it can show. */
    @Test
    fun castOptionsThroughThisDevice() {
        showCastOptionsThroughThisDevice()
        capture("cast_options_through_this_device")
    }

    @Test
    fun castOptionsDark() {
        showCastOptionsThroughThisDevice(SchemeStyle.Dark)
        capture("cast_options_dark")
    }

    @Test
    @Config(fontScale = 2f)
    fun castOptionsLargeText() {
        showCastOptionsThroughThisDevice()
        capture("cast_options_200")
    }

    @Test
    @Config(qualifiers = "+ldrtl")
    fun castOptionsRightToLeft() {
        showCastOptionsThroughThisDevice()
        capture("cast_options_rtl")
    }

    /** Audio format's window: its note over the choices, each one's line under it. */
    @Test
    fun castOptionsAudioFormat() {
        showCastOptionsThroughThisDevice()
        compose.onNode(hasClickAction() and hasText("Audio format")).performClick()
        captureScreen("cast_options_audio_format")
    }

    private fun showCastOptionsThroughThisDevice(style: SchemeStyle = SchemeStyle.Light) {
        graph.settings.settings.value =
            Settings(castThroughPhone = true, castFormat = CastFormat.Opus)
        show(Destination.CastOptions, style)
    }

    @Test
    fun keepRecordingsQuestion() {
        show(Destination.RecordingOptions)
        compose.onNode(hasClickAction() and hasText("Keep recordings")).performClick()
        compose.onNode(hasText("3 months") and hasAnyAncestor(isDialog())).performClick()
        compose.onNodeWithText("Delete older recordings?").assertExists()
        captureScreen("recording_options_keep_recordings")
    }

    @Test
    fun deleteHistoryWindow() {
        show(Destination.Settings)
        compose.onNode(hasClickAction() and hasText("Delete history")).performClick()
        captureScreen("settings_delete_history")
    }

    @Test
    fun exportBackup() {
        graph.backup.phoneCounts =
            mapOf(
                BackupType.Favourites to 12,
                BackupType.OwnStations to 3,
                BackupType.StationEdits to 2,
                BackupType.Alarms to 2,
                BackupType.History to 340,
                BackupType.Tracks to 1_200,
            )
        show(Destination.ExportBackup)
        capture("export_backup")
    }

    @Test
    fun importBackup() {
        show(Destination.ImportBackup)
        capture("import_backup")
    }

    /** Import backup with a file chosen, then its question. */
    @Test
    fun importBackupWithAFileChosenAndItsQuestion() {
        val documents = FakeDocuments()
        documents.files[BACKUP] = runBlocking {
            ByteArrayOutputStream().also { graph.backup.export { it } }.toByteArray()
        }
        graph.backup.outcomeShown(TransferOutcome.Exported)
        compose.showSettingsPage(graph, Destination.ImportBackup, documents = documents)
        compose.onNode(hasClickAction() and hasText("Choose a file")).performClick()
        val picker = shadowOf(compose.activity).nextStartedActivityForResult
        compose.runOnUiThread {
            shadowOf(compose.activity)
                .receiveResult(
                    picker.intent,
                    Activity.RESULT_OK,
                    Intent().setData(Uri.parse(BACKUP)),
                )
        }
        compose.waitForIdle()
        capture("import_backup_chosen")

        compose
            .onNode(hasClickAction() and hasText("Import") and !hasAnyAncestor(isDialog()))
            .performScrollTo()
            .performClick()
        compose.onNodeWithText("Import this backup?").assertExists()
        captureScreen("import_backup_question")
    }

    @Test
    fun appearance() {
        show(Destination.Appearance)
        capture("appearance")
    }

    @Test
    fun country() {
        show(Destination.Country)
        capture("country")
    }

    /** A search typed: the line has gone, and the bar and the list have its room. */
    @Test
    fun countrySearching() {
        show(Destination.Country)
        compose.onNode(hasSetTextAction()).performTextInput("ir")
        capture("country_searching")
    }

    @Test
    fun countryDark() {
        graph.settings.settings.value = Settings(mode = Mode.Dark)
        show(Destination.Country, SchemeStyle.Dark)
        capture("country_dark")
    }

    @Test
    @Config(fontScale = 2f)
    fun countryLargeText() {
        show(Destination.Country)
        capture("country_200")
    }

    @Test
    @Config(qualifiers = "+ldrtl")
    fun countryRightToLeft() {
        show(Destination.Country)
        capture("country_rtl")
    }

    @Test
    fun help() {
        show(Destination.Help)
        capture("help")
    }

    @Test
    fun about() {
        show(Destination.About)
        captureAbout("about")
    }

    @Test
    fun aboutDark() {
        graph.settings.settings.value = Settings(mode = Mode.Dark)
        show(Destination.About, SchemeStyle.Dark)
        captureAbout("about_dark")
    }

    @Test
    @Config(fontScale = 2f)
    fun aboutLargeText() {
        show(Destination.About)
        captureAbout("about_200")
    }

    @Test
    @Config(qualifiers = "+ldrtl")
    fun aboutRightToLeft() {
        graph.settings.debugLog.value = true
        show(Destination.About)
        captureAbout("about_rtl")
    }

    /**
     * At 200% on a small phone, the narrowest window, the header and every row show whole, Export
     * debug log among them, with the debug log on, and Radio Browser's address, one word, keeps its
     * icon and wraps after its hyphen. Tall enough for the whole page.
     */
    @Test
    @Config(qualifiers = "en-rGB-w320dp-h2000dp-mdpi", fontScale = 2f)
    fun aboutLargeTextOnASmallPhone() {
        graph.settings.debugLog.value = true
        show(Destination.About)
        captureAbout("about_small_200")
    }

    /**
     * Compares About with its baseline on the FOSS version, whose name its header shows. The Google
     * Play version, which shows its own, only draws the page: `HelpAndAboutScreenTest` reads its
     * header.
     */
    private fun captureAbout(name: String) {
        assumeTrue(BuildConfig.FLAVOR == "foss")
        capture(name)
    }

    @Test
    fun licences() {
        show(Destination.Licences)
        capture("licences")
    }

    @Test
    fun licenceText() {
        show(Destination.LicenceText("Apache-2.0"))
        capture("licence_text")
    }

    @Test
    fun sources() {
        own(1, "Harbour Jazz", "https://jazz.example/live.pls")
        own(2, "Zephyr Radio", "https://zephyr.example/stream")
        show(Destination.Sources)
        capture("sources")
    }

    @Test
    fun sourcesDeleteQuestion() {
        own(1, "Harbour Jazz", "https://jazz.example/live")
        show(Destination.Sources)
        compose.onNodeWithContentDescription("More options for Harbour Jazz").performClick()
        compose.onNodeWithText("Delete").performClick()
        captureScreen("sources_delete")
    }

    /**
     * Sources with the Icecast directory on: its rows, and Last updated with its time and Update,
     * or, while an update runs ([updating]), "Updating" and the progress indicator in the button.
     */
    private fun showIcecast(updating: Boolean, style: SchemeStyle = SchemeStyle.Light) {
        graph.settings.settings.value = Settings(icecastDirectory = true)
        graph.icecast.status.value = IcecastStatus(updatedAt = SampleData.NOW, updating = updating)
        own(1, "Harbour Jazz", "https://jazz.example/live")
        show(Destination.Sources, style)
    }

    @Test
    fun sourcesWithTheIcecastDirectory() {
        showIcecast(updating = false)
        capture("sources_icecast")
    }

    @Test
    fun sourcesWithTheIcecastDirectoryUpdating() {
        showIcecast(updating = true)
        capture("sources_icecast_updating")
    }

    @Test
    fun sourcesWithTheIcecastDirectoryDark() {
        showIcecast(updating = false, SchemeStyle.Dark)
        capture("sources_icecast_dark")
    }

    @Test
    fun sourcesWithTheIcecastDirectoryUpdatingDark() {
        showIcecast(updating = true, SchemeStyle.Dark)
        capture("sources_icecast_updating_dark")
    }

    @Test
    @Config(fontScale = 2f)
    fun sourcesWithTheIcecastDirectoryLargeText() {
        showIcecast(updating = false)
        compose.onNodeWithText("Last updated").performScrollTo()
        capture("sources_icecast_200")
    }

    @Test
    @Config(fontScale = 2f)
    fun sourcesWithTheIcecastDirectoryUpdatingLargeText() {
        showIcecast(updating = true)
        compose.onNodeWithText("Last updated").performScrollTo()
        capture("sources_icecast_updating_200")
    }

    @Test
    @Config(qualifiers = "+ldrtl")
    fun sourcesWithTheIcecastDirectoryRightToLeft() {
        showIcecast(updating = false)
        capture("sources_icecast_rtl")
    }

    @Test
    @Config(qualifiers = "+ldrtl")
    fun sourcesWithTheIcecastDirectoryUpdatingRightToLeft() {
        showIcecast(updating = true)
        capture("sources_icecast_updating_rtl")
    }

    /**
     * Sources with the Icecast directory on, the list stored while the page shows: Last updated
     * with the new time, and Update gone, its room kept.
     */
    private fun showIcecastUpdated(style: SchemeStyle = SchemeStyle.Light) {
        graph.settings.settings.value = Settings(icecastDirectory = true)
        own(1, "Harbour Jazz", "https://jazz.example/live")
        show(Destination.Sources, style)
        compose.waitForIdle()
        graph.icecast.status.value = IcecastStatus(updatedAt = SampleData.NOW)
    }

    @Test
    fun sourcesWithTheIcecastDirectoryUpdated() {
        showIcecastUpdated()
        capture("sources_icecast_updated")
    }

    @Test
    fun sourcesWithTheIcecastDirectoryUpdatedDark() {
        showIcecastUpdated(SchemeStyle.Dark)
        capture("sources_icecast_updated_dark")
    }

    @Test
    @Config(fontScale = 2f)
    fun sourcesWithTheIcecastDirectoryUpdatedLargeText() {
        showIcecastUpdated()
        compose.onNodeWithText("Last updated").performScrollTo()
        capture("sources_icecast_updated_200")
    }

    @Test
    @Config(qualifiers = "+ldrtl")
    fun sourcesWithTheIcecastDirectoryUpdatedRightToLeft() {
        showIcecastUpdated()
        capture("sources_icecast_updated_rtl")
    }

    @Test
    fun sourcesUpdateTheList() {
        graph.settings.settings.value = Settings(icecastDirectory = true)
        show(Destination.Sources)
        compose.onNode(hasClickAction() and hasText("Update the list")).performClick()
        captureScreen("sources_icecast_update")
    }

    @Test
    fun stationForm() {
        show(Destination.StationForm())
        capture("station_form")
    }

    /** Save with the required fields empty: each says what it needs. */
    @Test
    fun stationFormErrors() {
        show(Destination.StationForm())
        compose
            .onNode(hasClickAction() and hasText("Save station"))
            .performScrollTo()
            .performClick()
        capture("station_form_errors")
    }

    @Test
    fun stationFormUnplayable() {
        graph.playable["https://jazz.example/live"] = false
        show(Destination.StationForm())
        compose.onNode(hasSetTextAction() and hasText("Name")).performTextInput("Harbour Jazz")
        compose
            .onNode(hasSetTextAction() and hasText("Stream address"))
            .performTextInput("https://jazz.example/live")
        compose
            .onNode(hasClickAction() and hasText("Save station"))
            .performScrollTo()
            .performClick()
        captureScreen("station_form_unplayable")
    }

    @Test
    fun addStation() {
        show(Destination.AddStation)
        capture("add_station")
    }

    @Test
    fun addStationDark() {
        show(Destination.AddStation, SchemeStyle.Dark)
        capture("add_station_dark")
    }

    @Test
    fun addStationPureBlack() {
        show(Destination.AddStation, SchemeStyle.Black)
        capture("add_station_black")
    }

    @Test
    @Config(fontScale = 2f)
    fun addStationLargeText() {
        show(Destination.AddStation)
        capture("add_station_200")
    }

    @Test
    @Config(qualifiers = "+ldrtl")
    fun addStationRightToLeft() {
        show(Destination.AddStation)
        capture("add_station_rtl")
    }

    /** The whole app on a phone held sideways: the page beside the rail. */
    @Test
    @Config(qualifiers = "en-rGB-w891dp-h411dp")
    fun addStationMedium() {
        graph.player.state.value = SampleData.playing
        showAddStationInTheApp()
        compose.onRoot().captureRoboImage("settings/add_station_medium.png")
    }

    /** The whole app at 1280 by 800 dp: the page between the rail and the Now playing pane. */
    @Test
    @Config(qualifiers = "en-rGB-w1280dp-h800dp")
    fun addStationExpanded() {
        graph.player.state.value = SampleData.playing
        showAddStationInTheApp()
        compose.onRoot().captureRoboImage("settings/add_station_expanded.png")
    }

    /** Opens Add a station from the page's app menu, in the whole app. */
    private fun showAddStationInTheApp() {
        compose.setContent { RadioHzApp(graph) }
        // The page's three-dot button; the Now playing pane has its own.
        compose.onAllNodesWithContentDescription("More options").onFirst().performClick()
        compose.onNodeWithText("Add a station").performClick()
        compose.waitForIdle()
        compose.assertNoTextCutOff()
    }

    @Test
    fun sourcesDark() {
        own(1, "Harbour Jazz", "https://jazz.example/live")
        show(Destination.Sources, SchemeStyle.Dark)
        capture("sources_dark")
    }

    @Test
    @Config(fontScale = 2f)
    fun stationFormLargeText() {
        show(Destination.StationForm())
        capture("station_form_200")
    }

    @Test
    fun stationFormDark() {
        show(Destination.StationForm(), SchemeStyle.Dark)
        capture("station_form_dark")
    }

    @Test
    fun stationFormPureBlack() {
        show(Destination.StationForm(), SchemeStyle.Black)
        capture("station_form_black")
    }

    @Test
    @Config(qualifiers = "+ldrtl")
    fun stationFormRightToLeft() {
        show(Destination.StationForm())
        capture("station_form_rtl")
    }

    /** A station the user added, edited, with an image from the device as its logo. */
    @Test
    fun stationFormWithAnImage() {
        val id = runBlocking {
            graph.ownStations.add(
                "Harbour Jazz",
                "https://jazz.example/live",
                "own-logo:" + "0".repeat(64),
                "https://jazz.example",
            )
        }
        show(Destination.StationForm(id))
        capture("station_form_image")
    }

    /** The whole app on a phone held sideways: the form beside the rail. */
    @Test
    @Config(qualifiers = "en-rGB-w891dp-h411dp")
    fun stationFormMedium() {
        graph.player.state.value = SampleData.playing
        showAddStationInTheApp()
        compose.onNodeWithText("Enter its address").performClick()
        compose.waitForIdle()
        compose.assertNoTextCutOff()
        compose.onRoot().captureRoboImage("settings/station_form_medium.png")
    }

    /** The form filled in, before Save. */
    @Test
    fun stationFormFilled() {
        show(Destination.StationForm())
        fillStationForm()
        capture("station_form_filled")
    }

    /** Filled in at 200%: the logo's buttons one under the other. */
    @Test
    @Config(fontScale = 2f)
    fun stationFormFilledLargeText() {
        show(Destination.StationForm())
        fillStationForm()
        capture("station_form_filled_200")
    }

    private fun fillStationForm() {
        compose.onNode(hasSetTextAction() and hasText("Name")).performTextInput("Harbour Jazz")
        compose
            .onNode(hasSetTextAction() and hasText("Stream address"))
            .performTextInput("https://jazz.example/live")
        compose
            .onNode(hasSetTextAction() and hasText("Website (optional)"))
            .performTextInput("https://jazz.example")
    }

    /** A station the user added, edited, with a web address as its logo. */
    @Test
    fun stationFormWithAWebLogo() {
        val id = runBlocking {
            graph.ownStations.add(
                "Harbour Jazz",
                "https://jazz.example/live",
                "https://jazz.example/logo.png",
                "https://jazz.example",
            )
        }
        show(Destination.StationForm(id))
        capture("station_form_web_logo")
    }

    /** From the web's window, with an address it refused. */
    @Test
    fun stationFormFromTheWeb() {
        show(Destination.StationForm())
        compose
            .onNode(hasClickAction() and hasText("From the web"))
            .performScrollTo()
            .performClick()
        compose
            .onNode(hasSetTextAction() and hasAnyAncestor(isDialog()))
            .performTextInput("jazz.example/logo.png")
        compose.onNode(hasClickAction() and hasText("Use")).performClick()
        captureScreen("station_form_from_the_web")
    }

    @Test
    fun stationFormFromTheWebDark() {
        show(Destination.StationForm(), SchemeStyle.Dark)
        compose
            .onNode(hasClickAction() and hasText("From the web"))
            .performScrollTo()
            .performClick()
        captureScreen("station_form_from_the_web_dark")
    }

    /** Edit station for a station from Radio Browser with no logo, nothing edited. */
    @Test fun editStation() = showEditStation("edit_station")

    @Test fun editStationDark() = showEditStation("edit_station_dark", style = SchemeStyle.Dark)

    @Test @Config(fontScale = 2f) fun editStationLargeText() = showEditStation("edit_station_200")

    @Test
    @Config(qualifiers = "+ldrtl")
    fun editStationRightToLeft() = showEditStation("edit_station_rtl")

    /**
     * Its name edited, and an image from the device as its logo: the source's line and the reset
     * buttons, and Use Radio Browser's details.
     */
    @Test fun editStationEdited() = showEditStation("edit_station_edited", riversideImage)

    @Test
    fun editStationEditedDark() =
        showEditStation("edit_station_edited_dark", riversideImage, SchemeStyle.Dark)

    @Test
    @Config(fontScale = 2f)
    fun editStationEditedLargeText() = showEditStation("edit_station_edited_200", riversideImage)

    @Test
    @Config(qualifiers = "+ldrtl")
    fun editStationEditedRightToLeft() = showEditStation("edit_station_edited_rtl", riversideImage)

    /** A station from the Icecast directory, every field edited, as the design's last phone. */
    @Test
    fun editStationIcecast() =
        showEditStation("edit_station_icecast", StationEditScreenTest.NIGHT_OWL_EDIT)

    @Test
    fun editStationIcecastDark() =
        showEditStation(
            "edit_station_icecast_dark",
            StationEditScreenTest.NIGHT_OWL_EDIT,
            SchemeStyle.Dark,
        )

    @Test
    @Config(fontScale = 2f)
    fun editStationIcecastLargeText() =
        showEditStation("edit_station_icecast_200", StationEditScreenTest.NIGHT_OWL_EDIT)

    @Test
    @Config(qualifiers = "+ldrtl")
    fun editStationIcecastRightToLeft() =
        showEditStation("edit_station_icecast_rtl", StationEditScreenTest.NIGHT_OWL_EDIT)

    /** Edit station for the station [edit] edits, Riverside without one, captured as [name]. */
    private fun showEditStation(
        name: String,
        edit: StationEdit? = null,
        style: SchemeStyle = SchemeStyle.Light,
    ) {
        graph.stations.put(StationEditScreenTest.RIVERSIDE, StationEditScreenTest.NIGHT_OWL)
        edit?.let(graph.stationEdits::put)
        show(Destination.EditStation(edit?.stationId ?: StationEditScreenTest.RIVERSIDE.id), style)
        capture(name)
    }

    @Test
    fun appearanceDark() {
        graph.settings.settings.value = Settings(mode = Mode.Dark)
        show(Destination.Appearance, SchemeStyle.Dark)
        capture("appearance_dark")
    }

    @Test
    fun appearancePureBlack() {
        graph.settings.settings.value = Settings(mode = Mode.Dark, pureBlack = true)
        show(Destination.Appearance, SchemeStyle.Black)
        capture("appearance_black")
    }

    /** The mode buttons stack, since their labels no longer fit side by side. */
    @Test
    @Config(fontScale = 2f)
    fun appearanceLargeText() {
        show(Destination.Appearance)
        capture("appearance_200")
    }

    /** Right to left: the swatches run from the right, and the mode buttons from System there. */
    @Test
    @Config(qualifiers = "+ldrtl")
    fun appearanceRightToLeft() {
        show(Destination.Appearance)
        capture("appearance_rtl")
    }

    /**
     * Wallpaper colours on, in the whole app, so that the page takes the phone's colours as it does
     * on a phone: the swatches dimmed, still showing Blue, the theme kept.
     */
    @Test
    fun appearanceWithTheWallpaperColours() {
        graph.settings.settings.value = Settings(wallpaperColours = true)
        compose.setContent { RadioHzApp(graph) }
        compose.onAllNodesWithContentDescription("More options").onFirst().performClick()
        compose.onNodeWithText("Settings").performClick()
        compose.onNode(hasText("Appearance") and hasClickAction()).performClick()
        capture("appearance_wallpaper_colours")
    }

    @Test
    @Config(qualifiers = "+ldrtl")
    fun settingsRightToLeft() {
        show(Destination.Settings)
        capture("settings_rtl")
    }

    /** The whole app at 1280 by 800 dp: Settings between the rail and the Now playing pane. */
    @Test
    @Config(qualifiers = "en-rGB-w1280dp-h800dp")
    fun settingsExpanded() {
        graph.player.state.value = SampleData.playing
        graph.logoStore.usedBytes.value = 12_300_000
        compose.setContent { RadioHzApp(graph) }
        // The page's three-dot button; the Now playing pane has its own.
        compose.onAllNodesWithContentDescription("More options").onFirst().performClick()
        compose.onNodeWithText("Settings").performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("settings/settings_expanded.png")
    }

    /** The whole app at 1280 by 800 dp: Recording options between the rail and the pane. */
    @Test
    @Config(qualifiers = "en-rGB-w1280dp-h800dp")
    fun recordingOptionsExpanded() {
        graph.player.state.value = SampleData.playing
        compose.setContent { RadioHzApp(graph) }
        compose.onAllNodesWithContentDescription("More options").onFirst().performClick()
        compose.onNodeWithText("Settings").performClick()
        compose
            .onNode(hasClickAction() and hasText("Recording options"))
            .performScrollTo()
            .performClick()
        compose.waitForIdle()
        compose.assertNoTextCutOff()
        compose.onRoot().captureRoboImage("settings/recording_options_expanded.png")
    }

    private companion object {
        const val BACKUP = "content://documents/backup.json"
    }
}
