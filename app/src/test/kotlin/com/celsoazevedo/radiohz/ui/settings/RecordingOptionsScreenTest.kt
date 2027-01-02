package com.celsoazevedo.radiohz.ui.settings

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.ComponentActivity
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.ConvertedFormat
import com.celsoazevedo.radiohz.data.model.KeepFor
import com.celsoazevedo.radiohz.data.model.Mode
import com.celsoazevedo.radiohz.data.model.RecordingConversion
import com.celsoazevedo.radiohz.data.model.RecordingLimit
import com.celsoazevedo.radiohz.data.model.RecordingPlace
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.playback.RecordingStorage
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.testing.screenReaderStops
import com.celsoazevedo.radiohz.ui.components.LocalSnackbarHostState
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.theme.RadioHzTheme
import com.celsoazevedo.radiohz.ui.theme.SchemeStyle
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Each state and action of Settings › Recording options (docs/features/settings-and-menu.md,
 * recording options): a row for each choice, with its value, opening the shared window of its
 * choices, and the Continue after a pause switch with its note.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class RecordingOptionsScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val graph = TestAppGraph().withSampleData()

    private val navigator = RecordingNavigator()

    private fun show(style: SchemeStyle = SchemeStyle.Light) =
        compose.showSettingsPage(graph, Destination.RecordingOptions, navigator, style = style)

    /** The row named [name], which says its value under it. */
    private fun row(name: String) = compose.onNode(hasClickAction() and hasText(name))

    /** The switch named [name]. */
    private fun switch(name: String) = compose.onNode(isToggleable() and hasText(name))

    /** The choice [text] in the window open, a radio button. */
    private fun choice(text: String) =
        compose.onNode(hasText(text) and isSelectable() and hasAnyAncestor(isDialog()))

    private val settings: Settings
        get() = graph.settings.settings.value

    /** The picker the page last asked for, which Robolectric holds rather than opens. */
    private fun picker() = shadowOf(compose.activity).nextStartedActivityForResult

    /** The folder picker answers with [address]. */
    private fun answer(
        picker: org.robolectric.shadows.ShadowActivity.IntentForResult,
        address: String,
    ) {
        compose.runOnUiThread {
            shadowOf(compose.activity)
                .receiveResult(
                    picker.intent,
                    Activity.RESULT_OK,
                    Intent().setData(Uri.parse(address)),
                )
        }
        compose.waitForIdle()
    }

    @Test
    fun showsEachChoiceWithItsValue() {
        show()

        compose.onNodeWithText("Recording options").assert(isHeading())
        row("Keep recordings").assert(hasText("Forever")).assertIsDisplayed()
        row("Save recordings to").assert(hasText("On this device · Music/RadioHz"))
        row("Recording limit").assert(hasText("No limit"))
        switch("Continue after a pause").assertIsOff()
        compose.onNodeWithText(CONTINUE_NOTE).assertIsDisplayed()
        compose.onNodeWithText(CONVERTING_EXPLAINED).assertIsDisplayed()
        row("Recording format").assert(hasText("Automatic"))
        row("Converted format").assert(hasText("Opus"))
        row("Bitrate").assert(hasText("96 kbps"))
        compose.assertAccessible()
    }

    /**
     * The title, then each row in turn, its name, its value and what a tap does; Continue after a
     * pause, after Recording limit, as one switch with its note; and the note on converting before
     * Recording format.
     */
    @Test
    @Config(qualifiers = "en-rGB-w411dp-h2000dp-xhdpi")
    fun readsInOrder() {
        show()

        assertEquals(
            listOf(
                "Back [button] {click}",
                "Recording options [heading]",
                "Keep recordings, Forever {click: Open}",
                "Save recordings to, On this device · Music/RadioHz {click: Open}",
                "Recording limit, No limit {click: Open}",
                "Continue after a pause, $CONTINUE_NOTE [switch, off] {click}",
                CONVERTING_EXPLAINED,
                "Recording format, Automatic {click: Open}",
                "Converted format, Opus {click: Open}",
                "Bitrate, 96 kbps {click: Open}",
            ),
            compose.screenReaderStops(),
        )
    }

    @Test
    fun isAccessibleInDarkAndPureBlack() {
        show(SchemeStyle.Dark)
        compose.assertAccessible()
        row("Keep recordings").performClick()
        compose.assertAccessible()
    }

    @Test
    fun backReturns() {
        show()

        compose.onNodeWithContentDescription("Back").performClick()

        assertEquals(listOf(RecordingNavigator.BACK), navigator.calls)
    }

    /**
     * Keep recordings opens its window, the periods as one group of radio buttons; Forever applies
     * at once, another period asks first, and Cancel there changes nothing.
     */
    @Test
    fun keepRecordingsAsksBeforeAPeriodThatDeletes() {
        show()

        row("Keep recordings").performClick()
        compose.onNode(hasText("Keep recordings") and isHeading()).assertIsDisplayed()
        choice("Forever").assertIsSelected()
        compose.assertAccessible()
        choice("1 month").performClick()
        compose.onNodeWithText("Delete older recordings?").assertIsDisplayed()
        compose
            .onNodeWithText(
                "Recordings older than 1 month will be deleted from this device, now and from then on.",
            )
            .assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(KeepFor.Forever, settings.keepRecordings)

        val old =
            SampleData.recordingAac.copy(id = 90, startedAt = Instant.parse("2020-01-01T00:00:00Z"))
        graph.recordingIndex.put(old)
        row("Keep recordings").performClick()
        choice("1 year").performClick()
        compose.onNode(hasText("Delete") and hasClickAction()).performClick()
        compose.waitForIdle()

        assertEquals(KeepFor.OneYear, settings.keepRecordings)
        assertTrue(graph.recordingIndex.current.none { it.id == old.id })
        row("Keep recordings").assert(hasText("1 year"))

        row("Keep recordings").performClick()
        choice("Forever").performClick()
        compose.waitForIdle()

        assertEquals(KeepFor.Forever, settings.keepRecordings)
        compose.onAllNodes(isDialog()).assertCountEquals(0)
    }

    /**
     * Recording limit opens its window, the lengths as one group of radio buttons in their order,
     * the one in use selected; a length applies at once and closes the window, and Cancel changes
     * nothing.
     */
    @Test
    fun recordingLimitAppliesAtOnce() {
        show()

        row("Recording limit").performClick()
        compose.onNode(hasText("Recording limit") and isHeading()).assertIsDisplayed()
        assertEquals(
            listOf("6 hours", "12 hours", "24 hours", "48 hours", "No limit"),
            compose
                .onAllNodes(isSelectable() and hasAnyAncestor(isDialog()))
                .fetchSemanticsNodes()
                .map { it.config[SemanticsProperties.Text].single().text },
        )
        choice("No limit").assertIsSelected()
        choice("6 hours").assertIsNotSelected()
        compose.assertAccessible()
        choice("12 hours").performClick()
        compose.waitForIdle()

        compose.onAllNodes(isDialog()).assertCountEquals(0)
        assertEquals(RecordingLimit.TwelveHours, settings.recordingLimit)
        row("Recording limit").assert(hasText("12 hours"))

        row("Recording limit").performClick()
        choice("12 hours").assertIsSelected()
        choice("48 hours").performClick()
        compose.waitForIdle()
        assertEquals(RecordingLimit.FortyEightHours, settings.recordingLimit)

        row("Recording limit").performClick()
        compose.onNodeWithText("Cancel").performClick()
        compose.waitForIdle()
        compose.onAllNodes(isDialog()).assertCountEquals(0)
        assertEquals(RecordingLimit.FortyEightHours, settings.recordingLimit)
        row("Recording limit").assert(hasText("48 hours"))
    }

    /** A limit changed elsewhere, as by an import, shows on its row. */
    @Test
    fun theRecordingLimitStoredShowsOnItsRow() {
        graph.settings.settings.value = Settings(recordingLimit = RecordingLimit.SixHours)
        show()

        row("Recording limit").assert(hasText("6 hours"))
        graph.settings.settings.value = Settings(recordingLimit = RecordingLimit.TwentyFourHours)
        compose.waitForIdle()
        row("Recording limit").assert(hasText("24 hours"))
    }

    /** The recording format, the converted format and its bitrate each apply at once. */
    /**
     * Continue after a pause reads as one switch, the whole row toggling it; off by default, it is
     * written at once.
     */
    @Test
    fun continueAfterAPauseTurnsOnAndOff() {
        show()

        switch("Continue after a pause")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
            .assertIsOff()
        compose.onNodeWithText(CONTINUE_NOTE).performClick()
        compose.waitForIdle()

        assertTrue(settings.continueAfterPause)
        switch("Continue after a pause").assertIsOn()

        switch("Continue after a pause").performClick()
        compose.waitForIdle()

        assertFalse(settings.continueAfterPause)
        switch("Continue after a pause").assertIsOff()
    }

    @Test
    fun theFormatWindowsApplyAtOnce() {
        show()

        row("Recording format").performClick()
        choice("Automatic").assertIsSelected().assert(hasText("Converts only when needed"))
        choice("Always convert")
            .assertIsNotSelected()
            .assert(hasText("Converts every recording"))
            .performClick()
        compose.waitForIdle()
        row("Recording format").assert(hasText("Always convert"))

        row("Converted format").performClick()
        compose
            .onNodeWithText("Converting uses more battery and may slightly reduce quality.")
            .assertIsDisplayed()
        mapOf(
                "Opus" to "Open, small, good quality",
                "AAC" to "Plays almost everywhere",
                "FLAC" to "Lossless, large files",
            )
            .forEach { (format, description) ->
                compose.onNode(hasText(description) and isSelectable()).assert(hasText(format))
            }
        choice("Opus").assertIsSelected()
        compose.assertAccessible()
        choice("AAC").performClick()
        compose.waitForIdle()
        row("Bitrate").assert(hasText("128 kbps"))

        row("Bitrate").performClick()
        choice("128 kbps").assertIsSelected()
        choice("160 kbps").performClick()
        compose.waitForIdle()

        assertEquals(RecordingConversion.AlwaysConvert, settings.recordingConversion)
        assertEquals(ConvertedFormat.Aac, settings.convertedFormat)
        assertEquals(160, settings.aacBitrate)
        assertEquals(96, settings.opusBitrate)
        row("Bitrate").assert(hasText("160 kbps"))
    }

    /** FLAC is lossless: no bitrate, whose row goes as FLAC is chosen. */
    @Test
    fun flacHasNoBitrate() {
        show()
        row("Bitrate").assertIsDisplayed()

        row("Converted format").performClick()
        choice("FLAC").performClick()
        compose.waitForIdle()

        row("Converted format").assert(hasText("FLAC"))
        row("Bitrate").assertDoesNotExist()
    }

    /**
     * Only the formats the phone can encode are offered; a stored one it cannot shows as the one
     * used in its place.
     */
    @Test
    fun onlyTheFormatsThePhoneCanEncodeAreOffered() {
        graph.player.converted = listOf(ConvertedFormat.Aac, ConvertedFormat.Flac)
        show()

        row("Converted format").assert(hasText("AAC"))
        row("Bitrate").assert(hasText("128 kbps"))
        row("Converted format").performClick()
        choice("Opus").assertDoesNotExist()
        choice("AAC").assertIsSelected()
    }

    @Test
    fun withNoEncoderThereAreNoFormats() {
        graph.player.converted = emptyList()
        show()

        row("Keep recordings").assertIsDisplayed()
        compose.onNodeWithText(CONVERTING_EXPLAINED).assertDoesNotExist()
        row("Recording format").assertDoesNotExist()
        row("Converted format").assertDoesNotExist()
        row("Bitrate").assertDoesNotExist()
    }

    /**
     * Save recordings to: the phone and Choose a folder always, an SD card and a USB drive while
     * one is there, each with the folder under it; a choice applies at once.
     */
    @Test
    fun thePlacesOfferedAreThoseThereAndAChoiceAppliesAtOnce() {
        show()
        row("Save recordings to").performClick()
        compose.onNode(hasText("Save recordings to") and isHeading()).assertIsDisplayed()
        choice("On this device").assertIsSelected().assert(hasText("Music/RadioHz"))
        choice("SD card").assertDoesNotExist()
        choice("Choose a folder…").assertIsNotSelected()
        compose.onNodeWithText("Cancel").performClick()

        graph.player.storage = RecordingStorage(sdCard = true, usbDrive = true)
        graph.settings.settings.value = Settings(recordingPlace = RecordingPlace.UsbDrive)
        compose.waitForIdle()
        row("Save recordings to").assert(hasText("USB drive · Music/RadioHz"))

        row("Save recordings to").performClick()
        choice("USB drive").assertIsSelected()
        compose.assertAccessible()
        choice("SD card").performClick()
        compose.waitForIdle()

        assertEquals(RecordingPlace.SdCard, settings.recordingPlace)
        row("Save recordings to").assert(hasText("SD card · Music/RadioHz"))
    }

    /** The place chosen that is not there stays, and says so, on its row and in the window. */
    @Test
    fun aPlaceChosenThatIsNotThereSaysSo() {
        graph.player.storage = RecordingStorage(place = RecordingPlace.SdCard, available = false)
        graph.settings.settings.value = Settings(recordingPlace = RecordingPlace.SdCard)
        show()

        row("Save recordings to").assert(hasText("Not available"))
        row("Save recordings to").performClick()
        choice("SD card").assertIsSelected().assert(hasText("Not available"))
    }

    /**
     * An SD card taken out or put in while another app is in front shows when the app comes back.
     */
    @Test
    fun theStorageThereIsReadAgainWhenTheAppComesBack() {
        graph.player.storage = RecordingStorage(place = RecordingPlace.SdCard, sdCard = true)
        graph.settings.settings.value = Settings(recordingPlace = RecordingPlace.SdCard)
        show()
        row("Save recordings to").assert(hasText("SD card · Music/RadioHz"))

        compose.leaveTheAppAndComeBack {
            graph.player.storage =
                RecordingStorage(place = RecordingPlace.SdCard, available = false)
        }
        row("Save recordings to").assert(hasText("Not available"))

        compose.leaveTheAppAndComeBack {
            graph.player.storage =
                RecordingStorage(place = RecordingPlace.SdCard, sdCard = true, usbDrive = true)
        }
        row("Save recordings to").assert(hasText("SD card · Music/RadioHz")).performClick()
        choice("USB drive").assertIsNotSelected()
    }

    /** Opening the page reads the storage once, and coming back to it once more. */
    @Test
    fun theStorageIsReadOnceOnOpeningAndOnceOnComingBack() {
        show()
        assertEquals("on opening", 1, graph.player.storageReads)

        compose.leaveTheAppAndComeBack {}

        assertEquals("once back", 2, graph.player.storageReads)
    }

    /**
     * Choose a folder… opens the system's folder picker, at the folder chosen before; a folder the
     * player takes is chosen and named; one it refuses says so.
     */
    @Test
    fun chooseAFolderOpensThePickerAndAFolderTakenIsNamed() {
        show()

        row("Save recordings to").performClick()
        choice("Choose a folder…").performClick()
        val picker = picker()
        assertEquals(Intent.ACTION_OPEN_DOCUMENT_TREE, picker.intent.action)
        compose.onNode(isDialog()).assertDoesNotExist()
        graph.player.takesFolders = false
        answer(picker, "content://com.example.cloud/tree/a")
        compose
            .onNodeWithText("Choose a folder on this device, an SD card or a USB drive.")
            .assertIsDisplayed()
        assertEquals(RecordingPlace.Phone, settings.recordingPlace)
        compose.mainClock.advanceTimeBy(15_000)
        compose.waitForIdle()

        graph.player.takesFolders = true
        graph.player.storage = RecordingStorage(place = RecordingPlace.Folder, folderName = "Radio")
        row("Save recordings to").performClick()
        choice("Choose a folder…").performClick()
        answer(picker(), FOLDER)

        assertEquals(FOLDER, settings.recordingFolder)
        row("Save recordings to").assert(hasText("Radio"))
        row("Save recordings to").performClick()
        choice("Choose a folder…").assertIsSelected().assert(hasText("Radio"))
        choice("Choose a folder…").performClick()
        assertEquals(
            Uri.parse(FOLDER),
            picker()
                .intent
                .getParcelableExtra(DocumentsContract.EXTRA_INITIAL_URI, Uri::class.java),
        )
    }

    @Test
    fun aPhoneWithNoFolderPickerSaysSo() {
        shadowOf(compose.activity.application).checkActivities(true)
        show()

        row("Save recordings to").performClick()
        choice("Choose a folder…").performClick()

        compose.onNodeWithText("This device has no app for choosing files").assertIsDisplayed()
    }

    /**
     * A window open, and the question of Keep recordings, are kept through a rotation, and so is
     * Continue after a pause switched on.
     */
    @Test
    fun aWindowAndTheQuestionComeBackAfterRotation() {
        val model = RecordingOptionsViewModel(graph.settings, graph.recordings, graph.player)
        val tester = StateRestorationTester(compose)
        tester.setContent {
            RadioHzTheme(mode = Mode.Light) {
                CompositionLocalProvider(LocalSnackbarHostState provides SnackbarHostState()) {
                    Surface { RecordingOptionsScreen(model, RecordingNavigator()) }
                }
            }
        }
        switch("Continue after a pause").performClick()
        row("Converted format").performClick()

        tester.emulateSavedInstanceStateRestore()

        switch("Continue after a pause").assertIsOn()
        choice("Opus").assertIsSelected()
        compose.onNodeWithText("Cancel").performClick()
        row("Keep recordings").performClick()
        choice("3 months").performClick()

        tester.emulateSavedInstanceStateRestore()

        compose.onNodeWithText("Delete older recordings?").assertIsDisplayed()
    }

    private companion object {
        const val FOLDER =
            "content://com.android.externalstorage.documents/tree/primary%3AMusic%2FRadio"
        const val CONTINUE_NOTE =
            "Keeps recording to the same file after a pause or a long loss of network. When " +
                "off, the recording ends instead."
        const val CONVERTING_EXPLAINED =
            "Recordings keep the station's own audio format when possible. Otherwise, they are " +
                "converted to the format you choose below. To force a conversion of every " +
                "recording, choose \"Always convert\"."
    }
}
