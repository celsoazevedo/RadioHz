package com.celsoazevedo.radiohz.ui.settings

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.paging.testing.asSnapshot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.BackupRepository
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.CountryChoice
import com.celsoazevedo.radiohz.data.model.IcecastStatus
import com.celsoazevedo.radiohz.data.model.KeepFor
import com.celsoazevedo.radiohz.data.model.Mode
import com.celsoazevedo.radiohz.data.model.RecordingConversion
import com.celsoazevedo.radiohz.data.model.RecordingPlace
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.data.model.Theme
import com.celsoazevedo.radiohz.playback.FakeRadioPlayer.Command
import com.celsoazevedo.radiohz.playback.RecordingStorage
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.testing.screenReaderStops
import com.celsoazevedo.radiohz.testing.string
import com.celsoazevedo.radiohz.ui.components.TRANSFER_PROGRESS_TAG
import com.celsoazevedo.radiohz.ui.format.countryName
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.theme.SchemeStyle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Each state and action of the Settings page (docs/features/settings-and-menu.md, settings). */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class SettingsScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val graph = TestAppGraph().withSampleData()

    private val navigator = RecordingNavigator()

    private val documents = FakeDocuments()

    private fun show(backup: BackupRepository = graph.backup) {
        graph.logoStore.usedBytes.value = 12_300_000
        graph.logoStore.keptBytes = 1_200_000
        compose.showSettingsPage(
            graph,
            navigator = navigator,
            documents = documents,
            backup = backup,
        )
    }

    private fun item(text: String) = compose.onNode(hasClickAction() and hasText(text))

    /** The file picker the page last asked for, which Robolectric holds rather than opens. */
    private fun picker() = shadowOf(compose.activity).nextStartedActivityForResult

    /** The picker answers with [address], or is closed without a document when it is null. */
    private fun answer(
        picker: org.robolectric.shadows.ShadowActivity.IntentForResult,
        address: String?,
    ) {
        compose.runOnUiThread {
            shadowOf(compose.activity)
                .receiveResult(
                    picker.intent,
                    if (address == null) Activity.RESULT_CANCELED else Activity.RESULT_OK,
                    address?.let { Intent().setData(Uri.parse(it)) },
                )
        }
        compose.waitForIdle()
    }

    @Test
    fun showsItsItemsInGroups() {
        show()

        compose.onNodeWithText("Settings").assert(isHeading())
        compose.onNodeWithText("General").assert(isHeading()).assertIsDisplayed()
        item("Appearance").assertIsDisplayed()
        compose.onNodeWithText("Blue · System").assertIsDisplayed()
        // The app has more than one language, so it offers them.
        item("Language").assertIsDisplayed()
        compose.onNodeWithText("Automatic · English (United Kingdom)").assertIsDisplayed()
        item("Country").assertIsDisplayed()
        compose.onNodeWithText("Automatic · United Kingdom").assertIsDisplayed()
        item("Start page").assertIsDisplayed()
        compose.onNode(hasText("History") and isHeading()).assertIsDisplayed()
        item("Delete history").assertIsDisplayed()
        item("Clear listening history").assertDoesNotExist()
        compose.onNode(hasText("Recording") and isHeading()).performScrollTo().assertIsDisplayed()
        item("Recording options").performScrollTo().assertIsDisplayed()
        item("Delete recordings").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("App data").performScrollTo().assert(isHeading())
        compose.onNodeWithText("Storage").assertDoesNotExist()
        item("Clear cache").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("12MB used").assertIsDisplayed()
        item("Export backup").performScrollTo().assertIsDisplayed()
        item("Import backup").performScrollTo().assertIsDisplayed()
        compose.assertAccessible()
    }

    /**
     * Automatic names the translation Android shows the app's text from for the phone's language
     * and region (docs/settings.md, Language).
     */
    @Test
    @Config(qualifiers = "+en-rUS")
    fun automaticNamesUsEnglishInTheUnitedStates() = assertAutomatic("English (United States)")

    @Test
    @Config(qualifiers = "+es-rES")
    fun automaticNamesSpanishInSpain() = assertAutomatic("Español")

    @Test
    @Config(qualifiers = "+pt-rBR")
    fun automaticNamesBrazilianPortugueseInBrazil() = assertAutomatic("Português (Brasil)")

    @Test
    @Config(qualifiers = "+es-rMX")
    fun automaticNamesLatinAmericanSpanishInMexico() = assertAutomatic("Español (Latinoamérica)")

    @Test
    @Config(qualifiers = "+fr-rCA")
    fun automaticNamesCanadianFrenchInCanada() = assertAutomatic("Français (Canada)")

    private fun assertAutomatic(language: String) {
        show()
        compose
            .onNodeWithText(string(R.string.settings_language_automatic, language))
            .assertIsDisplayed()
    }

    /**
     * TalkBack's headings, which its heading navigation goes through: the page's title, then each
     * group's heading in the order the groups stand, General over the first.
     */
    // Tall enough that every group's heading is on the screen, where TalkBack reaches it.
    @Test
    @Config(qualifiers = "+h1800dp")
    fun readsTheTitleAndEachGroupsHeadingInOrder() {
        show()

        val stops = compose.screenReaderStops()

        assertEquals(
            listOf(
                "Settings [heading]",
                "General [heading]",
                "History [heading]",
                "Recording [heading]",
                "Alarms [heading]",
                "Cast [heading]",
                "App data [heading]",
            ),
            stops.filter { it.endsWith(" [heading]") },
        )
        val general = stops.indexOf("General [heading]")
        assertEquals("Appearance", stops[general + 1].substringBefore(","))
    }

    /**
     * The Recording group, after History: the switch with its note, Recording options while it is
     * on, summing up its choices, which opens its page, and Delete recordings.
     */
    @Test
    fun theRecordingGroupSumsUpItsOptions() {
        show()

        compose
            .onNodeWithText(
                "Your recordings are kept for the time chosen in \"Keep recordings\". To delete " +
                    "them, use \"Delete recordings\".",
            )
            .performScrollTo()
            .assertIsDisplayed()
        item("Recording options")
            .performScrollTo()
            .assert(hasText("Forever · On this device · Automatic"))
            .performClick()

        assertEquals(listOf<Any>(Destination.RecordingOptions), navigator.calls)
    }

    /** The summary names the place chosen, or the folder's name, or which is not there. */
    @Test
    fun theSummaryNamesThePlace() {
        graph.settings.settings.value =
            Settings(
                keepRecordings = KeepFor.SixMonths,
                recordingConversion = RecordingConversion.AlwaysConvert,
                recordingPlace = RecordingPlace.SdCard,
            )
        graph.player.storage = RecordingStorage(place = RecordingPlace.SdCard, available = false)
        show()
        item("Recording options")
            .performScrollTo()
            .assert(hasText("6 months · SD card not available · Always convert"))

        graph.player.storage = RecordingStorage(place = RecordingPlace.Folder, folderName = "Radio")
        graph.settings.settings.value =
            graph.settings.settings.value.copy(recordingPlace = RecordingPlace.Folder)
        compose.waitForIdle()

        item("Recording options").assert(hasText("6 months · Radio · Always convert"))
    }

    /**
     * An SD card taken out or put in while another app is in front shows when the app comes back.
     */
    @Test
    fun theSummarySaysWhetherTheCardIsThereWhenTheAppComesBack() {
        graph.settings.settings.value = Settings(recordingPlace = RecordingPlace.SdCard)
        graph.player.storage = RecordingStorage(place = RecordingPlace.SdCard, sdCard = true)
        show()
        item("Recording options").performScrollTo().assert(hasText("Forever · SD card · Automatic"))

        compose.leaveTheAppAndComeBack {
            graph.player.storage =
                RecordingStorage(place = RecordingPlace.SdCard, available = false)
        }
        item("Recording options").assert(hasText("Forever · SD card not available · Automatic"))

        compose.leaveTheAppAndComeBack {
            graph.player.storage = RecordingStorage(place = RecordingPlace.SdCard, sdCard = true)
        }
        item("Recording options").assert(hasText("Forever · SD card · Automatic"))
    }

    /** Opening the page reads the storage once, and coming back to it once more. */
    @Test
    fun theStorageIsReadOnceOnOpeningAndOnceOnComingBack() {
        show()
        assertEquals("on opening", 1, graph.player.storageReads)

        compose.leaveTheAppAndComeBack {}

        assertEquals("once back", 2, graph.player.storageReads)
    }

    /** A phone that cannot convert has no recording format to sum up. */
    @Test
    fun withNoEncoderTheSummaryHasNoFormat() {
        graph.player.converted = emptyList()
        show()

        item("Recording options").performScrollTo().assert(hasText("Forever · On this device"))
    }

    /**
     * Delete recordings asks first; Cancel deletes nothing; Delete deletes every saved recording
     * through the player, keeping the one in progress, and says how many. Then there are none, and
     * it says so and cannot be tapped.
     */
    @Test
    fun deleteRecordingsAsksThenDeletesTheSavedOnes() {
        show()
        val saved = graph.recordingIndex.current.filterNot { it.inProgress }

        item("Delete recordings").performScrollTo().performClick()
        compose.onNodeWithText("Delete all recordings?").assertIsDisplayed()
        compose
            .onNodeWithText(
                "Your recordings will be deleted from where they are saved. This cannot be undone.",
            )
            .assertIsDisplayed()
        compose.assertAccessible()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(SampleData.recordings, graph.recordingIndex.current)

        item("Delete recordings").performClick()
        compose
            .onNode(hasText("Delete") and hasClickAction() and hasAnyAncestor(isDialog()))
            .performClick()
        compose.waitForIdle()

        compose.onNodeWithText("${saved.size} recordings deleted").assertIsDisplayed()
        assertEquals(
            SampleData.recordings.filter { it.inProgress },
            graph.recordingIndex.current,
        )
        compose
            .onNode(hasText("Delete recordings") and hasText("No saved recordings"))
            .assertHasNoClickAction()
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Disabled))
    }

    @Test
    fun isAccessibleInDark() {
        graph.logoStore.usedBytes.value = 12_300_000
        compose.showSettingsPage(graph, style = SchemeStyle.Dark)
        compose.assertAccessible()
    }

    @Test
    fun isAccessibleInPureBlack() {
        graph.logoStore.usedBytes.value = 12_300_000
        compose.showSettingsPage(graph, style = SchemeStyle.Black)
        compose.assertAccessible()
    }

    /** Right to left, the country Automatic gives is named in the phone's language. */
    @Test
    @Config(qualifiers = "ar-rXB-w411dp-h891dp-xhdpi")
    fun theCountryIsNamedInThePhonesLanguage() {
        show()

        val name = countryName(Country("GB"), compose.activity.resources.configuration.locales[0])
        assertNotEquals("United Kingdom", name)
        compose
            .onNodeWithText(compose.activity.getString(R.string.settings_country_automatic, name))
            .assertIsDisplayed()
    }

    @Test
    fun theItemsShowTheChosenAppearanceAndCountry() {
        graph.settings.settings.value =
            Settings(
                theme = Theme.Graphite,
                mode = Mode.Dark,
                country = CountryChoice.Chosen(Country("PT")),
            )
        show()

        compose.onNodeWithText("Graphite · Dark").assertIsDisplayed()
        compose.onNodeWithText("Portugal").assertIsDisplayed()
    }

    /** While the wallpaper colours are on, Appearance names them in place of the theme kept. */
    @Test
    fun appearanceShowsTheWallpaperColoursInPlaceOfTheTheme() {
        graph.settings.settings.value =
            Settings(theme = Theme.Graphite, wallpaperColours = true, mode = Mode.Dark)
        show()

        compose.onNodeWithText("Wallpaper colours · Dark").assertIsDisplayed()
        compose.onNodeWithText("Graphite · Dark").assertDoesNotExist()
    }

    @Test
    fun automaticWithNoCountryFoundSaysAutomatic() {
        graph.settings.automaticCountry.value = null
        show()

        compose
            .onNode(hasText("Automatic") and hasClickAction() and !isSelectable())
            .assertIsDisplayed()
    }

    @Test
    fun appearanceLanguageAndCountryOpenTheirPagesAndBackReturns() {
        show()

        item("Appearance").performClick()
        item("Language").performClick()
        item("Country").performClick()
        compose.onNodeWithContentDescription("Back").performClick()

        assertEquals(
            listOf(
                Destination.Appearance,
                Destination.Language,
                Destination.Country,
                RecordingNavigator.BACK,
            ),
            navigator.calls,
        )
    }

    /** Delete history opens the window History's title bar opens, all ticked, then asks. */
    @Test
    fun deleteHistoryOpensTheWindowThenAsks() {
        show()

        item("Delete history").performClick()
        listOf("Listening history", "Tracks", "Recordings").forEach {
            compose.onNode(hasText(it) and hasAnyAncestor(isDialog())).assertIsOn()
        }
        compose.assertAccessible()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(4, sessions())

        item("Delete history").performClick()
        compose.onNode(hasText("Recordings") and hasAnyAncestor(isDialog())).performClick()
        compose
            .onNode(hasText("Delete") and hasClickAction() and hasAnyAncestor(isDialog()))
            .performClick()
        compose
            .onNodeWithText(
                "Your listening history and tracks will be deleted from this device. This cannot " +
                    "be undone.",
            )
            .assertIsDisplayed()
        compose.assertAccessible()
        compose
            .onNode(hasText("Delete") and hasClickAction() and hasAnyAncestor(isDialog()))
            .performClick()

        compose.onNodeWithText("History deleted").assertIsDisplayed()
        assertEquals(1, sessions())
        assertEquals(0, tracks())
    }

    @Test
    fun clearCacheDoesNotAskAndSaysTheSpaceBeforeAndAfter() {
        show()

        item("Clear cache").performScrollTo().performClick()

        compose
            .onNodeWithText(
                "Cache cleared: 12MB before, 1.2MB now. Logos of favourites are kept.",
            )
            .assertIsDisplayed()
        compose.onNodeWithText("1.2MB used").assertIsDisplayed()
        assertEquals(1, graph.cache.clears)
    }

    /** With an Icecast directory's list stored, Clear cache says it will be downloaded again. */
    @Test
    fun clearCacheSaysTheIcecastListWillBeDownloadedAgain() {
        graph.icecast.status.value = IcecastStatus(updatedAt = SampleData.NOW)
        show()

        item("Clear cache").performScrollTo().performClick()

        compose
            .onNodeWithText(
                "Cache cleared: 12MB before, 1.2MB now. Logos of favourites are kept. " +
                    "The Icecast directory's list will be downloaded again.",
            )
            .assertIsDisplayed()
    }

    /** Export backup and Import backup each open their page. */
    @Test
    fun exportBackupAndImportBackupOpenTheirPages() {
        show()

        item("Export backup").performScrollTo().performClick()
        item("Import backup").performScrollTo().performClick()

        assertEquals(
            listOf<Any>(Destination.ExportBackup, Destination.ImportBackup),
            navigator.calls,
        )
    }

    /**
     * A transfer running shows under its item, what it does and how far it has gone over a progress
     * indicator, whichever page started it, and the items still open their pages. The item is no
     * live region, which would read each new share done: the frame announces the transfer once as
     * it starts (TransferOutcomesTest).
     */
    @Test
    fun aTransferRunningShowsUnderItsItem() {
        show()
        // The page's end in view, so that the line opening under Export backup shows.
        item("Import backup").performScrollTo()

        val scope = CoroutineScope(SupervisorJob())
        val held = graph.backup.runningExport(scope, 45)
        compose.waitForIdle()

        compose.onNodeWithText("Exporting · 45%").assertIsDisplayed()
        compose.onNodeWithTag(TRANSFER_PROGRESS_TAG, useUnmergedTree = true).assertIsDisplayed()
        compose
            .onNodeWithText("Export backup")
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.LiveRegion))
        item("Export backup").assertHasClickAction()
        item("Import backup").assertHasClickAction()
        compose.assertAccessible()

        held.complete(Unit)
        compose.waitUntil { graph.backup.transfer.value == null }
        compose.waitForIdle()
        scope.cancel()
        compose.onNodeWithText("Exporting", substring = true).assertDoesNotExist()
        compose.onNodeWithTag(TRANSFER_PROGRESS_TAG, useUnmergedTree = true).assertDoesNotExist()
    }

    /** The space used follows the cache while the page is open, as logos are stored. */
    @Test
    fun theSpaceUsedFollowsTheCache() {
        show()

        graph.logoStore.usedBytes.value = 15_000_000
        compose.waitForIdle()

        compose.onNodeWithText("15MB used").performScrollTo().assertIsDisplayed()
    }

    /**
     * Delete history of listening history and tracks, and Clear cache, while a station plays: the
     * page says each is done, and of the player asks only that it forget the stations recorded.
     */
    @Test
    fun deletingHistoryAndClearingTheCacheWhilePlaying() {
        graph.player.state.value = SampleData.playing
        show()

        item("Delete history").performClick()
        compose.onNode(hasText("Recordings") and hasAnyAncestor(isDialog())).performClick()
        repeat(2) {
            compose
                .onNode(hasText("Delete") and hasClickAction() and hasAnyAncestor(isDialog()))
                .performClick()
        }
        compose.onNodeWithText("History deleted").assertIsDisplayed()
        assertEquals(1, sessions())
        assertEquals(0, tracks())

        // To the page's end, so that Clear cache stands clear of the message at the bottom.
        item("Import backup").performScrollTo()
        item("Clear cache").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("1.2MB used").assertIsDisplayed()
        assertEquals(1, graph.cache.clears)
        assertEquals(listOf(Command.ForgetStationConversions), graph.player.commands)
    }

    private fun sessions() = runBlocking { graph.history.sessions().asSnapshot().size }

    private fun tracks() = runBlocking { graph.history.tracks(null).asSnapshot().size }
}
