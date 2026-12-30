package com.celsoazevedo.radiohz.ui.player

import android.app.Application
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.NetworkCapabilities
import android.os.Build
import android.provider.Settings as AndroidSettings
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.RecordingFormat
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.playback.CastSent
import com.celsoazevedo.radiohz.playback.FakeRadioPlayer.Command
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.playback.SongState
import com.celsoazevedo.radiohz.playback.StreamCodec
import com.celsoazevedo.radiohz.playback.StreamFormat
import com.celsoazevedo.radiohz.playback.cast.CastDevice
import com.celsoazevedo.radiohz.playback.cast.CastFailure
import com.celsoazevedo.radiohz.playback.cast.CastKind
import com.celsoazevedo.radiohz.playback.cast.CastLink
import com.celsoazevedo.radiohz.playback.cast.CastState
import com.celsoazevedo.radiohz.playback.cast.FakeCastOutput.Companion.RECEIVER
import com.celsoazevedo.radiohz.playback.cast.FakeCastOutput.Companion.TELEVISION
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.announcedWhile
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.testing.assertNoTextCutOff
import com.celsoazevedo.radiohz.testing.assertNoWordBroken
import com.celsoazevedo.radiohz.testing.recreate
import com.celsoazevedo.radiohz.testing.screenReaderOn
import com.celsoazevedo.radiohz.testing.screenReaderStops
import com.celsoazevedo.radiohz.testing.useKeyboard
import com.celsoazevedo.radiohz.testing.useTouch
import com.celsoazevedo.radiohz.ui.FrameTags
import com.celsoazevedo.radiohz.ui.RadioHzApp
import com.celsoazevedo.radiohz.ui.components.showComponents
import com.celsoazevedo.radiohz.ui.theme.SchemeStyle
import java.net.InetAddress
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowNetwork
import org.robolectric.shadows.ShadowNetworkCapabilities
import org.robolectric.util.ReflectionHelpers

/**
 * The Cast button and its sheet over Now playing: the devices found, each state of the connection,
 * what failed, Play through this device, the volume, and Android 17's permission.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class CastSheetTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    /** The station playing as the device chosen, if any, fetches it itself. */
    private val playing = SampleData.playing.copy(castSent = CastSent.FromStation)

    private val graph = TestAppGraph().apply { player.state.value = playing }

    private val cast = graph.player.cast

    /** The error of a station that the device cast to fetched itself. */
    private val couldNotPlay =
        SampleData.playing.copy(
            status = PlayerStatus.Error,
            castSent = CastSent.FromStation,
        )

    private val sdk = Build.VERSION.SDK_INT

    /** Has the app run as on Android 17, whose permission the button asks for. */
    private fun onAndroid17() = androidVersion(37)

    private fun androidVersion(version: Int) =
        ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", version)

    @After fun restoreAndroidVersion() = androidVersion(sdk)

    private fun show(style: SchemeStyle = SchemeStyle.Light, pane: Boolean = false) =
        compose.showNowPlaying(graph, style = style, pane = pane)

    private fun tapCast() {
        compose.onNodeWithContentDescription("Cast").performClick()
        compose.waitForIdle()
    }

    /** Shows Now playing with the sheet open. */
    private fun open(style: SchemeStyle = SchemeStyle.Light) {
        show(style)
        tapCast()
        assertOpen()
    }

    /** Shows Now playing while casting to [device], with the sheet open. */
    private fun openCasting(
        device: CastDevice = TELEVISION,
        style: SchemeStyle = SchemeStyle.Light,
    ) {
        cast.choose(device)
        show(style)
        castingTo(device.name).onFirst().performClick()
        compose.waitForIdle()
        assertOpen()
    }

    private fun assertOpen() = compose.onNode(isDialog()).assertExists()

    private fun assertClosed() = compose.onNode(isDialog()).assertDoesNotExist()

    private fun inSheet(matcher: SemanticsMatcher) =
        compose.onNode(matcher and hasAnyAncestor(isDialog()))

    private fun text(text: String) = inSheet(hasText(text))

    private fun row(name: String) = inSheet(hasClickAction() and hasText(name))

    /** What says that the app casts to [name] and opens the sheet: the Cast button and the chip. */
    private fun castingTo(name: String) =
        compose.onAllNodesWithContentDescription("Casting to $name")

    private fun openOptions() {
        row("Options and connection").performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun back() {
        inSheet(hasContentDescription("Back")).performClick()
        compose.waitForIdle()
    }

    private fun throughPhone() = inSheet(isToggleable() and hasText("Play through this device"))

    // Choosing a device

    /** Both kinds in one list, by name, each with its model and its kind under it. */
    @Test
    fun theDevicesFoundAreListedByNameWithTheirKind() {
        cast.devices.value =
            listOf(TELEVISION, RECEIVER, CastDevice("x", "kitchen", null, CastKind.Dlna))
        open()

        row("Hi-fi").assertIsDisplayed()
        assertEquals(
            listOf(
                "Hi-fi, RX-V6A · DLNA {click: Cast}",
                "kitchen, DLNA {click: Cast}",
                "Television, Chromecast · Google Cast {click: Cast}",
            ),
            compose.screenReaderStops().filter { it.endsWith("{click: Cast}") },
        )
        compose.assertAccessible()
    }

    @Test
    fun aDeviceChosenIsCastTo() {
        open()

        row("Television").performClick()

        assertEquals(TELEVISION, cast.state.value.device)
        assertOpen()
        text("Playing on Television").assertIsDisplayed()
        text("Looking for more devices").assertDoesNotExist()
        castingTo("Television").assertCountEquals(2)
    }

    /** A recording goes on through this device on the device chosen: nothing is asked. */
    @Test
    fun choosingADeviceWhileRecordingAsksNothing() {
        graph.player.state.value = SampleData.recording
        open()

        row("Television").performClick()

        compose.onNodeWithText(ENDS_RECORDING).assertDoesNotExist()
        assertEquals(TELEVISION, cast.state.value.device)
    }

    /**
     * Switched off while recording, the recording goes on through this device: nothing is asked.
     */
    @Test
    fun switchingItOffWhileRecordingAsksNothing() {
        graph.player.state.value = SampleData.recording
        graph.settings.settings.value = graph.settings.settings.value.copy(castThroughPhone = true)
        open()
        row("Television").performClick()

        openOptions()
        throughPhone().performScrollTo().performClick()

        compose.onNodeWithText(ENDS_RECORDING).assertDoesNotExist()
        throughPhone().assertIsOff()
        assertFalse(graph.settings.settings.value.castThroughPhone)
    }

    /** The app looks for devices only while the sheet lists them on screen. */
    @Test
    fun devicesAreLookedForOnlyWhileTheSheetListsThem() {
        show()
        assertFalse(cast.searching)

        tapCast()
        assertTrue(cast.searching)
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        assertFalse("While the app is away", cast.searching)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        assertTrue(cast.searching)

        row("Television").performClick()
        compose.waitForIdle()
        assertTrue("While casting, for a device to move to", cast.searching)
        openOptions()
        assertFalse("On the options page", cast.searching)
        back()
        assertTrue(cast.searching)

        row("Stop casting").performScrollTo().performClick()
        compose.waitForIdle()
        assertClosed()
        assertFalse("While the sheet is closed", cast.searching)
    }

    @Test
    fun whileNoneIsFoundItSaysWhatDevicesNeed() {
        cast.devices.value = emptyList()
        open()

        text("Looking for devices").assertIsDisplayed()
        text(NONE_YET).assertIsDisplayed()
        compose.assertAccessible()

        cast.devices.value = listOf(TELEVISION)
        text(NONE_YET).assertDoesNotExist()
        text("Looking for more devices").assertIsDisplayed()
    }

    /** Google's library cannot work there, and nothing says it is looking; DLNA still lists. */
    @Test
    fun withoutGooglePlayServicesItSaysSoAndStillListsDlna() {
        cast.devices.value = emptyList()
        cast.fail(CastFailure.NotAvailable)
        open()

        text("Google Cast needs Google Play services, which this device does not have.")
            .assertIsDisplayed()
        text("Looking for devices").assertDoesNotExist()
        text(NONE_YET).assertDoesNotExist()

        cast.devices.value = listOf(RECEIVER)
        row("Hi-fi").assertIsDisplayed()
    }

    /** A line of explanation starts and ends in line with the text in the cards around it. */
    private fun assertInLineWithTheCards(note: Int) {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val line = text(app.getString(note)).getUnclippedBoundsInRoot()
        val card = row(app.getString(R.string.cast_options)).getUnclippedBoundsInRoot()
        val rightToLeft = app.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
        val inset = if (rightToLeft) card.right - line.right else line.left - card.left
        assertEquals("In from the card's edge", 16f, inset.value, 1f)
    }

    private fun assertNotAvailableIsInLine() {
        cast.devices.value = listOf(RECEIVER)
        cast.fail(CastFailure.NotAvailable)
        show(pane = compose.activity.resources.configuration.screenWidthDp >= 1200)
        compose
            .onNodeWithContentDescription(compose.activity.getString(R.string.cast_button))
            .performClick()
        compose.waitForIdle()
        assertInLineWithTheCards(R.string.cast_not_available)
    }

    @Test fun withoutGooglePlayServicesTheLineIsInLineWithTheCards() = assertNotAvailableIsInLine()

    @Test
    @Config(qualifiers = "en-rGB-w360dp-h640dp-xhdpi", fontScale = 2f)
    fun withoutGooglePlayServicesTheLineIsInLineAtLargeText() = assertNotAvailableIsInLine()

    @Test
    @Config(qualifiers = "en-rGB-w1280dp-h800dp-xhdpi")
    fun withoutGooglePlayServicesTheLineIsInLineInALargeWindow() = assertNotAvailableIsInLine()

    @Test
    @Config(qualifiers = "ar-ldrtl-w411dp-h891dp-xhdpi")
    fun withoutGooglePlayServicesTheLineIsInLineRightToLeft() = assertNotAvailableIsInLine()

    // The connection

    /** The card says where the station plays, and how the connection to the device is. */
    @Test
    fun theCardSaysWhereTheStationPlays() {
        fun says(line: String, status: PlayerStatus = PlayerStatus.Playing) {
            graph.player.state.value = playing.copy(status = status)
            text(line).assertIsDisplayed()
        }
        open()
        text("Harbour Jazz").assertIsDisplayed()
        says("Playing on this device")
        says("Paused on this device", PlayerStatus.Paused)
        says("On this device", PlayerStatus.Connecting)

        cast.choose(TELEVISION)
        says("Connected to Television", PlayerStatus.Connecting)
        says("Playing on Television")
        text("Connected to Television").assertDoesNotExist()
        says("Paused on Television", PlayerStatus.Paused)
        cast.link(CastLink.Reconnecting)
        says("Reconnecting to Television")
        cast.link(CastLink.Connecting)
        says("Connecting to Television")
    }

    /** A saved recording plays on the device, through this one, as a station does. */
    @Test
    fun aSavedRecordingIsSaidToPlayOnTheDevice() {
        cast.choose(TELEVISION)
        graph.player.state.value = SampleData.playingRecording
        show()
        castingTo(TELEVISION_THROUGH_HERE).onFirst().performClick()
        compose.waitForIdle()

        text("Playing on Television").assertIsDisplayed()
        graph.player.state.value = SampleData.playingRecording.copy(status = PlayerStatus.Paused)
        text("Paused on Television").assertIsDisplayed()
    }

    /** Each change is announced, from a region that is there before what it says changes. */
    @Test
    fun eachChangeOfTheConnectionIsAnnounced() {
        graph.player.state.value = playing.copy(song = SongState.NotKnownYet)
        screenReaderOn()
        open()

        fun heard(change: () -> Unit) = compose.announcedWhile(change).flatten()

        assertEquals(
            listOf("Connecting to Television"),
            heard { cast.state.value = CastState(TELEVISION, CastLink.Connecting) },
        )
        assertEquals(listOf("Playing on Television"), heard { cast.link(CastLink.Connected) })
        assertEquals(
            listOf("Reconnecting to Television"),
            heard { cast.link(CastLink.Reconnecting) },
        )
        assertEquals(
            setOf("Playing on this device", "The connection to Television was lost"),
            heard { cast.fail(CastFailure.ConnectionLost) }.toSet(),
        )
    }

    /** As casting starts through this device, the song that goes on playing is not read again. */
    @Test
    fun theChipComesWithoutTheSongBeingReadAgain() {
        graph.settings.settings.value = graph.settings.settings.value.copy(castThroughPhone = true)
        graph.player.state.value = SampleData.playing
        screenReaderOn()
        show()

        assertEquals(
            emptyList<String>(),
            compose.announcedWhile { cast.choose(TELEVISION) }.flatten(),
        )
        castingTo(TELEVISION_THROUGH_HERE).assertCountEquals(2)
    }

    /** Pause and Play act on the station wherever it plays. */
    @Test
    fun theCardPausesAndPlays() {
        openCasting()
        row("Pause").performClick()
        graph.player.state.value = playing.copy(status = PlayerStatus.Paused)
        row("Play").performClick()

        assertEquals(listOf(Command.Pause, Command.Play), graph.player.commands)
    }

    /** While casting, the other devices are listed, not the one cast to, and a tap moves there. */
    @Test
    fun aTapOnAnotherDeviceMovesThere() {
        cast.devices.value = listOf(TELEVISION, RECEIVER)
        openCasting()

        text("Move to").assertExists()
        row("Television").assertDoesNotExist()
        row("Hi-fi").performScrollTo().performClick()

        assertEquals(RECEIVER, cast.state.value.device)
        text("Playing on Hi-fi").assertExists()
        row("Hi-fi").assertDoesNotExist()
        row("Television").assertExists()
    }

    @Test
    fun withNoOtherDeviceThereIsNothingToMoveTo() {
        cast.devices.value = listOf(TELEVISION)
        openCasting()

        text("Move to").assertDoesNotExist()
        text("Looking for devices").assertDoesNotExist()
    }

    /** What failed shows in the sheet it happened in, and not again once that was closed. */
    @Test
    fun aFailureShowsOnlyInTheSheetItHappenedIn() {
        open()
        row("Television").performClick()
        cast.fail(CastFailure.CouldNotConnect)
        text("Could not connect to Television").assertIsDisplayed()
        row("Television").assertIsDisplayed()
        compose.assertAccessible()

        // The scrim around the sheet.
        compose.onNodeWithContentDescription("Close sheet").performClick()
        compose.waitForIdle()
        assertClosed()
        tapCast()

        text("Could not connect to Television").assertDoesNotExist()
        row("Television").assertIsDisplayed()
    }

    /** A VPN may keep the app from the devices around it, which only its own app can change. */
    @Test
    fun aDeviceOutOfReachWithAVpnOnTellsOfTheVpn() {
        val hint = hasText("Your VPN may be blocking this", substring = true)
        val connections =
            shadowOf(compose.activity.getSystemService(ConnectivityManager::class.java))
        val vpn = ShadowNetwork.newInstance(7)
        connections.addNetwork(vpn, null)
        connections.setNetworkCapabilities(
            vpn,
            ShadowNetworkCapabilities.newInstance().also {
                shadowOf(it).addTransportType(NetworkCapabilities.TRANSPORT_VPN)
            },
        )
        connections.setLinkProperties(vpn, LinkProperties())
        open()
        inSheet(hint).assertDoesNotExist()
        row("Television").performClick()
        cast.fail(CastFailure.CouldNotConnect)
        inSheet(hint).assertIsDisplayed()

        connections.removeNetwork(vpn)
        row("Television").performClick()
        compose.waitForIdle()
        cast.fail(CastFailure.CouldNotConnect)
        inSheet(hint).assertDoesNotExist()
    }

    /** Casting that ended while the sheet was closed was told of in a message. */
    @Test
    fun aFailureWhileTheSheetWasClosedDoesNotShowInIt() {
        cast.choose(TELEVISION)
        show()
        cast.fail(CastFailure.ConnectionLost)
        compose.waitForIdle()
        tapCast()

        text("The connection to Television was lost").assertDoesNotExist()
    }

    @Test
    fun stopCastingLeavesTheDeviceAndClosesTheSheet() {
        openCasting()

        row("Stop casting").performScrollTo().performClick()

        assertEquals(listOf("leave"), cast.calls)
        assertClosed()
        compose.onNodeWithContentDescription("Cast").assertIsDisplayed()
    }

    // Play through this device

    /** One switch, the setting's, both while choosing and while casting. */
    @Test
    fun theSwitchStoresTheSetting() {
        open()
        openOptions()
        throughPhone().performScrollTo().assertIsOff().performClick()
        throughPhone().assertIsOn()
        assertTrue(graph.settings.settings.value.castThroughPhone)
        inSheet(hasClickAction() and hasText("Audio format")).assert(hasText("Automatic"))

        back()
        row("Television").performClick()
        openOptions()
        throughPhone().performScrollTo().assertIsOn().performClick()
        throughPhone().assertIsOff()
        assertFalse(graph.settings.settings.value.castThroughPhone)
    }

    /**
     * What casting leaves out: less while the station goes through this device, as it does for a
     * recording whatever the setting says.
     */
    @Test
    fun theLimitsAreThoseOfTheWayTheStationPlays() {
        openCasting()
        openOptions()
        text(LIMITS).assertExists()

        graph.player.state.value = playing.copy(castSent = CastSent.Uncompressed)
        compose.waitForIdle()

        text(LIMITS).assertDoesNotExist()
        text("About this connection").assertExists()
        throughPhone().assertIsOff()
    }

    /** Not casting, and through this device, there is nothing to tell under the switch. */
    @Test
    fun throughThisDeviceNothingIsToldBeforeCasting() {
        open()
        openOptions()
        text("While casting").assertExists()

        throughPhone().performScrollTo().performClick()

        text("While casting").assertDoesNotExist()
        text(LIMITS).assertDoesNotExist()
    }

    /** A station the device could not play: playing through this device is offered at once. */
    @Test
    fun aStationTheDeviceCouldNotPlayOffersThisDevice() {
        openCasting()
        text("Television could not play this station").assertDoesNotExist()

        graph.player.state.value = couldNotPlay
        text("Television could not play this station").assertIsDisplayed()
        compose.assertAccessible()
        row("Play through this device").performClick()

        assertTrue(graph.settings.settings.value.castThroughPhone)
        text("Television could not play this station").assertDoesNotExist()
    }

    /** Through this device it could not play it either: there is nothing more to offer. */
    @Test
    fun aStationTheDeviceCouldNotPlayThroughThisDeviceEitherOffersNothing() {
        openCasting()

        graph.player.state.value = couldNotPlay.copy(castSent = null)

        text("Television could not play this station").assertIsDisplayed()
        text("This device can convert the station and send it on.").assertDoesNotExist()
        row("Play through this device").assertDoesNotExist()
        compose.assertAccessible()
    }

    /** The hint is of the device: an error on this device alone does not name it. */
    @Test
    fun anErrorWhileNoDeviceIsChosenNamesNoDevice() {
        graph.player.state.value = playing.copy(status = PlayerStatus.Error)
        open()

        compose.onAllNodesWithText("could not play this station", substring = true).run {
            assertTrue(fetchSemanticsNodes().isEmpty())
        }
    }

    // The volume

    /** The slider says "Volume" once, and the device hears the level it is left at. */
    @Test
    fun theVolumeIsReadOnceAndSet() {
        openCasting()

        assertEquals(1, compose.screenReaderStops().count { "Volume" in it })
        inSheet(hasContentDescription("Volume")).performSemanticsAction(
            SemanticsActions.SetProgress,
        ) {
            assertTrue(it(0.75f))
        }

        assertEquals(0.75f, cast.state.value.volume)
    }

    /** The slider would keep the keyboard's focus, and its ring, once the user goes on by touch. */
    @Test
    fun theVolumeTakesTheFocusFromTheKeyboardOnly() {
        openCasting()
        val volume = inSheet(hasContentDescription("Volume"))
        compose.useKeyboard(volume)
        volume.performSemanticsAction(SemanticsActions.RequestFocus)
        volume.assertIsFocused()

        compose.useTouch(volume)
        volume.assertIsNotFocused()
    }

    @Test
    fun aVolumeThatCannotBeChangedDoesNotShow() {
        openCasting()
        cast.state.value = cast.state.value.copy(volume = null)

        inSheet(hasContentDescription("Volume")).assertDoesNotExist()
        text("Playing on Television").assertIsDisplayed()
    }

    // The connection's security

    /** Back and Escape go up a level: from the options to the devices. */
    @Test
    fun theOptionsAreAPageOfTheSheet() {
        openCasting()
        openOptions()
        text("Options and connection").assertIsDisplayed()
        text("Television").assertIsDisplayed()
        compose.assertAccessible()

        compose.runOnUiThread {
            val sheet = ShadowDialog.getLatestDialog() as ComponentDialog
            sheet.onBackPressedDispatcher.onBackPressed()
        }
        compose.waitForIdle()
        assertOpen()
        row("Stop casting").assertIsDisplayed()
    }

    @Test
    fun aDlnaConnectionSaysItIsNotEncrypted() {
        openCasting(RECEIVER)
        openOptions()
        text(DLNA_OPEN).assertExists()

        cast.choose(TELEVISION)
        text(DLNA_OPEN).assertDoesNotExist()
    }

    /**
     * The connection says whether it is encrypted, and the device what it is, genuine only once it
     * proved to be, and where it is on the network once known.
     */
    @Test
    fun theConnectionAndTheDeviceSayWhatTheyAre() {
        compose.showComponents {
            CastConnection(CastKind.Chromecast)
            CastConnection(CastKind.Dlna)
            CastDeviceRow(TELEVISION, verified = null, address = null)
            CastDeviceRow(TELEVISION, verified = false, address = null)
            CastDeviceRow(TELEVISION, true, InetAddress.getByName("192.168.1.19"))
            CastDeviceRow(RECEIVER, null, InetAddress.getByName("192.168.1.30"))
        }
        assertEquals(
            listOf(
                "Connection, Encrypted",
                "Connection, Not encrypted",
                "Device, Google Cast",
                "Device, Google Cast",
                "Device, Genuine Google Cast device · 192.168.1.19",
                "Device, DLNA · 192.168.1.30",
            ),
            compose.screenReaderStops(),
        )
    }

    /**
     * The sound says whether the device fetches the station, or gets it as it is, converted, or
     * uncompressed.
     */
    @Test
    fun theSoundSaysWhatTheDeviceIsSent() {
        val station = SampleData.harbourJazz
        compose.showComponents {
            CastSoundRow(CastSent.FromStation, station, null)
            CastSoundRow(CastSent.FromStation, station.copy(codec = "", bitrate = 0), null)
            CastSoundRow(
                CastSent.AsItIs(RecordingFormat.Mp3),
                station,
                StreamFormat(StreamCodec.Mp3, 192_000),
            )
            CastSoundRow(CastSent.Converted(RecordingFormat.Aac, 256), station, null)
            CastSoundRow(CastSent.Converted(RecordingFormat.Flac, 0), station, null)
            CastSoundRow(CastSent.Uncompressed, station, null)
        }
        assertEquals(
            listOf(
                "Sound, From the station: MP3 128 kbps",
                "Sound, From the station",
                "Sound, Original: MP3 192 kbps",
                "Sound, Converted to AAC 256 kbps",
                "Sound, Converted to FLAC",
                "Sound, Converted to uncompressed audio",
            ),
            compose.screenReaderStops(),
        )
    }

    /** While casting, the options tell what the device is sent. */
    @Test
    fun theOptionsTellWhatTheDeviceIsSent() {
        openCasting()
        graph.player.state.value = graph.player.state.value.copy(castSent = CastSent.FromStation)
        openOptions()
        inSheet(hasText("Sound")).performScrollTo().assertIsDisplayed()
        text("From the station: MP3 128 kbps").assertExists()
    }

    /** The sheet itself says so too, without its options opened. */
    @Test
    fun aDeviceThatDidNotProveItselfIsToldOfInTheSheet() {
        openCasting()
        text(NOT_VERIFIED).assertDoesNotExist()

        cast.state.value = cast.state.value.copy(verified = false)

        text(NOT_VERIFIED).assertExists()
    }

    // The permission, on Android 17

    /** The code of the request for the permission. */
    private var asked: Int? = null

    private fun requested() = shadowOf(compose.activity).lastRequestedPermission

    /**
     * Answers the permission asked for, on the activity shown now, as Android does: by the
     * activity's callback, deprecated for apps to use, which Android still calls.
     */
    @Suppress("DEPRECATION")
    private fun answer(given: Boolean) {
        val asked = checkNotNull(asked)
        val app = shadowOf(ApplicationProvider.getApplicationContext<Application>())
        if (given) app.grantPermissions(PERMISSION) else app.denyPermissions(PERMISSION)
        val result =
            if (given) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED
        compose.runOnUiThread {
            compose.activity.onRequestPermissionsResult(
                asked,
                arrayOf(PERMISSION),
                intArrayOf(result),
            )
        }
        compose.waitForIdle()
    }

    /** Taps Cast, which asks for the permission. */
    private fun tapAndBeAsked() {
        assertNull("Asked before the button was tapped", requested())
        tapCast()
        assertEquals(listOf(PERMISSION), requested().requestedPermissions.toList())
        asked = requested().requestCode
        assertClosed()
        assertFalse(cast.searching)
    }

    @Test
    fun thePermissionIsAskedForWhenCastIsTappedAndGivenTheSheetOpens() {
        onAndroid17()
        show()
        tapAndBeAsked()

        answer(given = true)

        assertOpen()
        assertTrue(cast.searching)
        row("Television").assertIsDisplayed()
    }

    /** Refused, the sheet says why; given in the Android settings, it looks at once. */
    @Test
    fun refusedItOpensTheAndroidSettingsAndLooksOnceGivenThere() {
        onAndroid17()
        show()
        tapAndBeAsked()
        answer(given = false)

        text(PERMISSION_TEXT).assertIsDisplayed()
        assertInLineWithTheCards(R.string.cast_permission)
        text("Looking for devices").assertDoesNotExist()
        row("Television").assertDoesNotExist()
        assertFalse(cast.searching)
        // The checks ask Compose for what only Android 17's own classes, not here, can give.
        restoreAndroidVersion()
        compose.assertAccessible()
        onAndroid17()

        row("Open Android settings").performClick()
        val opened = shadowOf(compose.activity).nextStartedActivity
        assertEquals(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, opened.action)
        assertEquals("package:${compose.activity.packageName}", opened.dataString)

        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        shadowOf(ApplicationProvider.getApplicationContext<Application>())
            .grantPermissions(PERMISSION)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitForIdle()

        text(PERMISSION_TEXT).assertDoesNotExist()
        assertTrue(cast.searching)
        row("Television").assertIsDisplayed()
    }

    @Test
    fun belowAndroid17NothingIsAsked() {
        open()

        assertNull(requested())
    }

    // Rotation

    /** The activity's content: one lambda, by which Compose finds what it saved. */
    private val content: @Composable () -> Unit = { RadioHzApp(graph) }

    /** Shows the whole app with Now playing open. */
    private fun showApp() {
        compose.runOnUiThread { compose.activity.setContent(content = content) }
        compose.waitForIdle()
        compose.onNodeWithTag(FrameTags.MINI_PLAYER).performClick()
        compose.waitForIdle()
    }

    @Test
    fun rotationKeepsTheSheetAndWhatFailedInIt() {
        showApp()
        tapCast()
        row("Television").performClick()
        cast.fail(CastFailure.CouldNotConnect)
        compose.waitForIdle()

        compose.recreate(content, "w891dp-h411dp-land")

        assertOpen()
        text("Could not connect to Television").assertExists()
        assertTrue(cast.searching)
    }

    /** An answer given after the activity was created again still opens the sheet. */
    @Test
    fun aPermissionAnsweredAfterARotationIsNotLost() {
        onAndroid17()
        showApp()
        tapAndBeAsked()

        compose.recreate(content, "w891dp-h411dp-land")
        assertClosed()
        answer(given = true)

        assertOpen()
        assertTrue(cast.searching)
    }

    /** The same in the pane, on a tablet held sideways. */
    @Test
    @Config(qualifiers = "en-rGB-w1280dp-h800dp-xhdpi")
    fun inThePaneRotationKeepsTheSheet() {
        compose.runOnUiThread { compose.activity.setContent(content = content) }
        compose.waitForIdle()
        tapCast()
        assertOpen()

        compose.recreate(content)

        assertOpen()
    }

    /**
     * Cast switched off under the open sheet, as by a backup imported meanwhile: the sheet and the
     * button go, the app stops looking for devices, and on again the sheet stays closed.
     */
    @Test
    fun switchedOffUnderTheOpenSheetItCloses() {
        showApp()
        tapCast()
        assertTrue(cast.searching)

        graph.settings.settings.value = Settings(cast = false)
        compose.waitForIdle()

        assertClosed()
        assertFalse(cast.searching)
        compose.onNodeWithContentDescription("Cast").assertDoesNotExist()

        graph.settings.settings.value = Settings()
        compose.waitForIdle()

        assertClosed()
        tapCast()
        assertOpen()
    }

    // Reading and layout

    @Test
    fun theButtonSaysWhetherAndWhereTheAppCasts() {
        show()
        compose.onNodeWithContentDescription("Cast").assertIsDisplayed()

        cast.choose(TELEVISION)

        castingTo("Television").onFirst().assertIsDisplayed()
        compose.onNodeWithContentDescription("Cast").assertDoesNotExist()
    }

    /**
     * The button and the chip, and the card in the sheet, say that the station goes to the device
     * through this one, from before the player knows what it sends; the card says nothing of it
     * while the device fetches the station itself.
     */
    @Test
    fun whatGoesThroughThisDeviceIsSaid() {
        fun sent(sent: CastSent?) {
            graph.player.state.value = playing.copy(castSent = sent)
            compose.waitForIdle()
        }
        cast.choose(TELEVISION)
        sent(CastSent.FromStation)
        show()
        castingTo("Television").assertCountEquals(2)
        castingTo(TELEVISION_THROUGH_HERE).assertCountEquals(0)

        sent(null)
        castingTo(TELEVISION_THROUGH_HERE).assertCountEquals(2)
        sent(CastSent.Converted(RecordingFormat.Aac, 256))
        castingTo(TELEVISION_THROUGH_HERE).assertCountEquals(2)
        castingTo("Television").assertCountEquals(0)
        compose.assertAccessible()

        castingTo(TELEVISION_THROUGH_HERE).onFirst().performClick()
        compose.waitForIdle()
        inSheet(hasContentDescription("Casting to $TELEVISION_THROUGH_HERE")).assertIsDisplayed()
        sent(CastSent.FromStation)
        compose
            .onNode(
                hasContentDescription("Casting to", substring = true) and
                    hasAnyAncestor(isDialog()),
            )
            .assertDoesNotExist()
    }

    /** The chip names the device under the station, opens the sheet, and goes when casting ends. */
    @Test
    fun theChipNamesTheDeviceAndOpensTheSheet() {
        show()
        compose.onNodeWithText("Television").assertDoesNotExist()

        cast.choose(TELEVISION)
        castingTo("Television").assertCountEquals(2)
        compose.assertAccessible()
        compose.onNodeWithText("Television").performClick()
        compose.waitForIdle()
        assertOpen()
        row("Stop casting").performClick()
        compose.waitForIdle()

        compose.onNodeWithText("Television").assertDoesNotExist()
    }

    /** A saved recording has no chip, and the button says that it goes through this device. */
    @Test
    fun aSavedRecordingHasNoChip() {
        cast.choose(TELEVISION)
        graph.player.state.value = SampleData.playingRecording
        show()

        castingTo(TELEVISION_THROUGH_HERE).assertCountEquals(1)
    }

    /** What a screen reader reads while casting, in order. */
    @Test
    fun theSheetReadsInOrder() {
        cast.devices.value = listOf(TELEVISION, RECEIVER)
        openCasting()

        assertEquals(
            listOf(
                "Harbour Jazz [heading]",
                "Playing on Television",
                "Volume",
                "Pause [button]",
                "Stop casting [button]",
                "Move to [heading]",
                "Hi-fi, RX-V6A · DLNA",
                "Options and connection, Play through this device, details",
            ),
            compose.screenReaderStops().takeLast(8).map {
                if (it.startsWith("Volume")) "Volume" else it.substringBefore(" {")
            },
        )
        compose.assertAccessible()
    }

    @Test
    fun darkIsAccessible() {
        openCasting(RECEIVER, SchemeStyle.Dark)
        graph.player.state.value = couldNotPlay

        compose.assertAccessible()
    }

    /** At 200% nothing is cut off, and what does not fit is reached by scrolling. */
    @Test
    @Config(qualifiers = "en-rGB-w360dp-h640dp-xhdpi", fontScale = 2f)
    fun largeTextIsWhole() {
        openCasting(RECEIVER.copy(name = "The television in the living room upstairs"))
        graph.player.state.value = couldNotPlay

        compose.assertNoTextCutOff()
        compose.assertNoWordBroken()
        row("Stop casting").performScrollTo().assertIsDisplayed()

        openOptions()
        compose.assertNoTextCutOff()
        compose.assertNoWordBroken()
    }

    /** Right to left, the sheet starts at the right, and a name keeps its own direction. */
    @Test
    @Config(qualifiers = "ar-ldrtl-w411dp-h891dp-xhdpi")
    fun rightToLeftNamesAreIsolated() {
        cast.devices.value = listOf(TELEVISION, RECEIVER)
        cast.choose(TELEVISION)
        show()

        // The label in Arabic, around the name as the app isolates it.
        val casting =
            ApplicationProvider.getApplicationContext<Application>()
                .getString(R.string.cast_button_on, "\u2068Television\u2069")
        compose
            .onAllNodesWithContentDescription(casting)
            .onFirst()
            .assertIsDisplayed()
            .performClick()
        compose.waitForIdle()

        val sheet = compose.onNode(isDialog()).getBoundsInRoot()
        // The card's margin and padding, the logo and the space after it.
        val name = text("Harbour Jazz").getBoundsInRoot()
        assertEquals((12 + 16 + 44 + 12).toFloat(), (sheet.right - name.right).value, 1f)
        compose.assertAccessible()
    }

    private companion object {
        const val TELEVISION_THROUGH_HERE = "Television through this device"
        const val PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"
        const val PERMISSION_TEXT =
            "To find devices to cast to, the app needs the \"Nearby devices\" permission. You " +
                "can allow it in the Android settings."
        const val LIMITS = "Song titles"
        const val NONE_YET = "They must be on, and on the same network as this device."
        const val NOT_VERIFIED = "Could not confirm that this is a genuine Google Cast device"
        const val ENDS_RECORDING = "Stop the recording?"
        const val DLNA_OPEN = "Not encrypted"
    }
}
