package com.celsoazevedo.radiohz.playback.cast

import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.CastFormat
import com.celsoazevedo.radiohz.data.model.RecordingFormat
import com.celsoazevedo.radiohz.playback.CastSent
import com.celsoazevedo.radiohz.playback.GIVE_UP_AFTER_MS
import com.celsoazevedo.radiohz.playback.HEARD_EVERY_MS
import com.celsoazevedo.radiohz.playback.PlayerMessage
import com.celsoazevedo.radiohz.playback.PlayerRig
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.playback.RELAY_KNOWN_WITHIN_MS
import com.celsoazevedo.radiohz.playback.RELAY_PLAYS_AFTER_MS
import com.celsoazevedo.radiohz.playback.RELAY_REFUSED_AFTER_MS
import com.celsoazevedo.radiohz.playback.RecordingState
import com.celsoazevedo.radiohz.playback.audio
import com.celsoazevedo.radiohz.playback.cast.RelayEnd.Why.ConversionFailed
import com.celsoazevedo.radiohz.playback.cast.RelayEnd.Why.FormatChanged
import com.celsoazevedo.radiohz.playback.fixture
import com.celsoazevedo.radiohz.playback.repeated
import com.celsoazevedo.radiohz.testing.DebugLogLines
import com.celsoazevedo.radiohz.testing.SampleData
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.update
import mockwebserver3.MockResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Casting through the phone: it plays the station unheard, and the device plays the relay. */
@RunWith(AndroidJUnit4::class)
class CastThroughPhoneTest {
    @get:Rule val log = DebugLogLines(fromTheStart = true)

    @get:Rule
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private val cast = FakeCastOutput()
    private val relay = FakeRelay()
    private val rig = PlayerRig(cast, relay)
    private val player = rig.player
    private val station = rig.station("/live")

    init {
        rig.server.answer("/live", audio(repeated(fixture("lc.aac"), 20)))
        rig.settings.settings.update { it.copy(castThroughPhone = true) }
        rig.passTime(0)
    }

    @After fun tearDown() = rig.close()

    private fun status() = player.state.value.status

    private fun choose(device: CastDevice = FakeCastOutput.TELEVISION) {
        cast.choose(device)
        rig.passTime(0)
    }

    private fun loads() = cast.calls.count { it.startsWith("load") }

    /** The station playing on [device] through the phone. */
    private fun castStation(device: CastDevice = FakeCastOutput.TELEVISION) {
        choose(device)
        player.playStation(station.id)
        rig.runUntil { cast.media != null }
        cast.playback(CastPlayback.Playing)
        rig.runUntilStatus(PlayerStatus.Playing)
    }

    @Test
    fun theDevicePlaysTheRelayAndThePhoneIsSilent() {
        choose()
        player.playStation(station.id)
        rig.runUntil { cast.media != null }
        assertEquals("http://relay.example/1", cast.media?.url)
        assertEquals("audio/aac", cast.media?.contentType)
        assertTrue(rig.exo.playWhenReady)
        assertEquals(0f, rig.exo.volume)
        assertEquals("Not until the device sounds", PlayerStatus.Connecting, status())
        cast.playback(CastPlayback.Playing)
        rig.runUntilStatus(PlayerStatus.Playing)
    }

    /**
     * The device is given the stream once the relay knows what it sends, while the phone still
     * buffers, so that it starts its player meanwhile.
     */
    @Test
    fun theDeviceIsGivenTheStreamWhileThePhoneBuffers() {
        rig.server.answer(
            "/slow",
            audio(repeated(fixture("lc.aac"), 20))
                .newBuilder()
                .throttleBody(64, 1, TimeUnit.SECONDS)
                .build(),
        )
        val slow = rig.station("/slow", id = SampleData.meadowTalk.id)
        choose()
        player.playStation(slow.id)
        rig.runUntil { cast.media != null }
        assertFalse("The phone does not play yet", rig.exo.isPlaying)
    }

    /** The player says what the device is sent: converted, as it is, or nothing, the station's. */
    @Test
    fun thePlayerSaysWhatTheDeviceIsSent() {
        castStation()
        assertEquals(CastSent.Converted(RecordingFormat.Aac, 256), player.state.value.castSent)

        // Another choice starts the stream again, which the relay now sends as it is.
        relay.sends = COPY
        rig.settings.settings.update { it.copy(castFormat = CastFormat.Opus) }
        rig.runUntil { player.state.value.castSent == CastSent.AsItIs(RecordingFormat.Mp3) }

        rig.settings.settings.update { it.copy(castThroughPhone = false) }
        rig.runUntil { player.state.value.castSent == CastSent.FromStation }
    }

    /**
     * The picture is the relay's: the device would fetch the logo's own address by itself, and so
     * tell which station plays.
     */
    @Test
    fun theDeviceIsGivenTheStationsPictureByThePhone() {
        rig.stations.put(station.copy(favicon = "https://radio.example/logo.png"))
        rig.castPicture = { it.name.toByteArray() }
        castStation()
        assertEquals("http://relay.example/picture/${station.name}", cast.media?.imageUrl)
        assertEquals("About ${station.name}", cast.media?.subtitle)
    }

    /** With none, the logo's own address is not given in its place. */
    @Test
    fun withoutAPictureTheDeviceIsGivenNone() {
        rig.stations.put(station.copy(favicon = "https://radio.example/logo.png"))
        castStation()
        assertEquals(null, cast.media?.imageUrl)
    }

    /** A logo that is slow to come does not hold the station back for long. */
    @Test
    fun aPictureThatDoesNotComeIsNotWaitedForLong() {
        rig.castPicture = { awaitCancellation() }
        castStation()
        assertEquals(null, cast.media?.imageUrl)
        assertEquals(1, loads())
    }

    /** Paused while the picture was on its way, the station does not start on the device. */
    @Test
    fun aPictureThatComesAfterAPauseStartsNothing() {
        val picture = CompletableDeferred<ByteArray?>()
        rig.castPicture = { picture.await() }
        choose()
        player.playStation(station.id)
        rig.runUntil { relay.running }
        player.pause()
        picture.complete(byteArrayOf(1))
        rig.passTime(0)
        assertEquals(0, loads())
    }

    /** Moved to the phone in Android's output menu, what it reads unheard is heard, as it is. */
    @Test
    fun movedToThePhoneTheStationIsHeardOnTheSameConnection() {
        castStation()
        cast.state.value = CastState(movedHere = true)
        rig.runUntil { rig.exo.volume == 1f }
        assertTrue(rig.exo.playWhenReady)
        assertEquals(PlayerStatus.Playing, status())
        assertEquals(1, rig.server.requests.size)
    }

    /** Media3, which plays on, says nothing of it: History has a session of what is heard here. */
    @Test
    fun movedToThePhoneTheStationIsStillCountedAsHeard() {
        castStation()
        rig.runUntil { "start" in rig.historyWrites }
        cast.state.value = CastState(movedHere = true)
        rig.runUntil { rig.exo.volume == 1f }
        rig.passTime(HEARD_EVERY_MS)
        assertEquals(PlayerStatus.Playing, status())
        assertEquals(listOf("start", "end", "start", "heard"), rig.historyWrites)
        assertEquals("One play, moved", listOf(station.id), rig.stations.reportedPlays)
    }

    /** The phone's connection goes on, and so does its recording. */
    @Test
    fun choosingADeviceKeepsTheConnectionAndTheRecording() {
        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)
        rig.recorder.state.value = RecordingState.Available
        player.startRecording()
        assertEquals(1f, rig.exo.volume)
        choose()
        rig.runUntil { cast.media != null }
        cast.playback(CastPlayback.Playing)
        rig.runUntilStatus(PlayerStatus.Playing)
        assertEquals(0f, rig.exo.volume)
        assertEquals(1, rig.server.requests.size)
        assertEquals(RecordingState.InProgress, player.state.value.recording)
    }

    /**
     * Recording while the device fetches the station itself: the station goes through the phone.
     */
    @Test
    fun recordingWhileCastingGoesThroughThePhone() {
        rig.settings.settings.update { it.copy(castThroughPhone = false) }
        choose()
        player.playStation(station.id)
        rig.runUntil { cast.media != null }
        assertEquals(station.urlResolved, cast.media?.url)
        assertEquals(RecordingState.Available, player.state.value.recording)

        player.startRecording()
        rig.runUntil { cast.media?.url == "http://relay.example/1" }
        assertEquals(0f, rig.exo.volume)
        rig.recorder.state.value = RecordingState.Available
        rig.runUntil { player.state.value.recording == RecordingState.InProgress }
    }

    /**
     * Only once the phone reads the station does it know that its format cannot be recorded: the
     * device fetches the station itself again, and Record is disabled, with the reason.
     */
    @Test
    fun aStationThatCannotBeRecordedGoesBackToTheDevice() {
        rig.settings.settings.update { it.copy(castThroughPhone = false) }
        choose()
        player.playStation(station.id)
        rig.runUntil { cast.media != null }
        player.startRecording()
        rig.runUntil { cast.media?.url == "http://relay.example/1" }

        rig.recorder.state.value = RecordingState.UnsupportedFormat
        assertTrue(rig.holdsSoon { cast.media?.url == station.urlResolved })
        assertFalse(relay.running)
        assertFalse(rig.exo.playWhenReady)
        cast.playback(CastPlayback.Playing)
        rig.runUntilStatus(PlayerStatus.Playing)
        assertEquals(RecordingState.UnsupportedFormat, player.state.value.recording)
        assertTrue(rig.recorder.calls.none { it.startsWith("start") })
    }

    /** Nor does the phone read it on beside a device that cannot reach the phone. */
    @Test
    fun aStationThatCannotBeRecordedIsNotReadBesideTheDevice() {
        rig.settings.settings.update { it.copy(castThroughPhone = false) }
        relay.canStart = false
        choose()
        player.playStation(station.id)
        rig.runUntil { cast.media != null }
        player.startRecording()
        rig.runUntil { rig.exo.isPlaying && loads() == 2 }

        rig.recorder.state.value = RecordingState.UnsupportedFormat
        rig.runUntil { !rig.exo.playWhenReady && loads() == 3 }
        assertEquals(station.urlResolved, cast.media?.url)
        assertEquals(RecordingState.UnsupportedFormat, player.state.value.recording)
    }

    /** A device chosen while recording gets the station through the phone, switch or not. */
    @Test
    fun aDeviceChosenWhileRecordingGetsTheStationThroughThePhone() {
        rig.settings.settings.update { it.copy(castThroughPhone = false) }
        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)
        rig.recorder.state.value = RecordingState.Available
        player.startRecording()
        choose()
        rig.runUntil { cast.media != null }
        assertEquals("http://relay.example/1", cast.media?.url)
        assertEquals(1, rig.server.requests.size)
        assertEquals(RecordingState.InProgress, player.state.value.recording)
    }

    /** Switched off while recording, nothing changes until another station plays. */
    @Test
    fun switchedOffWhileRecordingTheStationStaysThroughThePhone() {
        castStation()
        rig.recorder.state.value = RecordingState.Available
        player.startRecording()
        rig.settings.settings.update { it.copy(castThroughPhone = false) }
        rig.passTime(1_000)
        assertEquals(1, loads())
        assertEquals(RecordingState.InProgress, player.state.value.recording)

        player.playStation(rig.station("/live", id = SampleData.meadowTalk.id).id)
        rig.runUntil { cast.media?.url?.startsWith("http://relay.example") == false }
    }

    /**
     * A device that never reaches the phone while it is used only for a recording fetches the
     * station itself, and the phone reads it on, unheard, for the recording.
     */
    @Test
    fun aDeviceThatCannotReachThePhoneFetchesTheStationBesideIt() {
        rig.settings.settings.update { it.copy(castThroughPhone = false) }
        relay.asksAtOnce = false
        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)
        rig.recorder.state.value = RecordingState.Available
        player.startRecording()
        choose()
        rig.runUntil { cast.media != null }
        rig.passTime(RELAY_REFUSED_AFTER_MS)
        rig.runUntil { cast.media?.url == station.urlResolved }
        assertEquals(0f, rig.exo.volume)
        assertTrue(rig.exo.playWhenReady)
        assertEquals(RecordingState.InProgress, player.state.value.recording)
        assertEquals(CastSent.FromStation, player.state.value.castSent)
    }

    /**
     * Through the phone by Settings' choice, a device that never reaches it is left: the station
     * plays on here, recording and all, and the message says why.
     */
    @Test
    fun throughThePhoneByChoiceADeviceThatCannotReachItIsLeft() {
        relay.asksAtOnce = false
        choose()
        player.playStation(station.id)
        rig.runUntil { cast.media != null && rig.exo.isPlaying }
        rig.recorder.state.value = RecordingState.Available
        player.startRecording()
        rig.passTime(RELAY_REFUSED_AFTER_MS)
        rig.runUntil { "leave" in cast.calls }
        rig.runUntil { rig.exo.volume == 1f }
        assertTrue(rig.exo.playWhenReady)
        assertEquals(RecordingState.InProgress, player.state.value.recording)
        rig.runUntil { rig.messages.pending.value == setOf(PlayerMessage.CastingPlaysHere) }
    }

    /** It first sounds here, which is when it counts as heard, and as played by the user. */
    @Test
    fun aStationThatPlaysHereInPlaceOfADeviceThatCannotReachThePhoneCountsAsHeard() {
        relay.asksAtOnce = false
        choose()
        player.playStation(station.id)
        rig.runUntil { cast.media != null && rig.exo.isPlaying }
        assertEquals(emptyList<String>(), rig.stations.reportedPlays)
        rig.passTime(RELAY_REFUSED_AFTER_MS)
        rig.runUntil { rig.exo.volume == 1f }
        rig.passTime(HEARD_EVERY_MS)
        assertEquals(PlayerStatus.Playing, status())
        assertEquals(listOf("start", "heard"), rig.historyWrites)
        assertEquals(listOf(station.id), rig.stations.reportedPlays)
    }

    @Test
    fun pauseStopsTheRelayAndPlayStartsAnother() {
        castStation()
        player.pause()
        rig.passTime(0)
        assertEquals("pause", cast.calls.last())
        assertFalse(relay.running)
        assertFalse(rig.exo.playWhenReady)
        assertEquals(PlayerStatus.Paused, status())
        cast.playback(CastPlayback.Paused)
        rig.passTime(0)
        player.play()
        rig.runUntil { loads() == 2 }
        assertEquals("http://relay.example/2", cast.media?.url)
    }

    @Test
    fun theTelevisionsRemotePausesThePhoneAndPlaysItAgain() {
        castStation()
        cast.playback(CastPlayback.Paused)
        rig.runUntilStatus(PlayerStatus.Paused)
        assertFalse(relay.running)
        assertFalse(rig.exo.playWhenReady)
        cast.playback(CastPlayback.Playing)
        rig.runUntil { loads() == 2 }
        cast.playback(CastPlayback.Playing)
        rig.runUntilStatus(PlayerStatus.Playing)
    }

    /** From a new start each time, as the phone's address may have changed. */
    @Test
    fun aDeviceThatDropsTheRelayIsGivenItAgainAfterWaitsThatDouble() {
        castStation()
        for ((n, wait) in listOf(1_000L, 2_000L).withIndex()) {
            cast.playback(CastPlayback.Ended)
            rig.runUntilStatus(PlayerStatus.Reconnecting)
            assertFalse(relay.running)
            rig.passTime(wait - 1)
            assertEquals(n + 1, loads())
            rig.passTime(1)
            rig.runUntil { loads() == n + 2 }
        }
        assertEquals("The phone's connection went on", 1, rig.server.requests.size)
        cast.playback(CastPlayback.Playing)
        rig.runUntilStatus(PlayerStatus.Playing)
    }

    /**
     * The relay ends a stream sent as it is where the station changes its format. The phone knows,
     * whatever the device makes of it: a DLNA device only says that it is stopped, which otherwise
     * is someone's doing there and pauses the station.
     */
    @Test
    fun aStreamThatEndedByItselfIsFollowedByAnotherOnADlnaDevice() {
        castStation(FakeCastOutput.RECEIVER)
        relay.end(FormatChanged)
        rig.passTime(0)
        assertEquals(PlayerStatus.Reconnecting, status())
        cast.playback(CastPlayback.Idle)
        rig.passTime(1_000)
        rig.runUntil { loads() == 2 }
        assertEquals("http://relay.example/2", cast.media?.url)
        cast.playback(CastPlayback.Playing)
        rig.runUntilStatus(PlayerStatus.Playing)
        assertEquals("The phone's connection went on", 1, rig.server.requests.size)
    }

    /** A Chromecast says too that the stream ended, and is given one new stream for the two. */
    @Test
    fun aStreamThatEndedByItselfIsFollowedByOneOnAChromecast() {
        castStation()
        relay.end(FormatChanged)
        rig.passTime(0)
        cast.playback(CastPlayback.Ended)
        rig.passTime(1_000)
        rig.runUntil { loads() == 2 }
        cast.playback(CastPlayback.Playing)
        rig.passTime(60_000)
        assertEquals(2, loads())
        assertEquals(2, relay.starts)
        assertEquals(PlayerStatus.Playing, status())
    }

    /**
     * The content types [device] is given as the relay ends each stream before it plays, as where
     * the phone cannot convert the station: the first, and those after each of the three.
     */
    private fun sentAsEachStreamEndsBeforeItPlays(device: CastDevice): List<String?> {
        relay.sends = OPUS
        choose(device)
        player.playStation(station.id)
        rig.runUntil { cast.media != null }
        val sent = mutableListOf(cast.media?.contentType)
        repeat(3) {
            relay.end(ConversionFailed)
            // Longer than the wait of any of the three.
            rig.passTime(4_000)
            rig.runUntil { loads() == sent.size + 1 }
            sent += cast.media?.contentType
        }
        return sent
    }

    /** As with a device that plays none of them, the first comes again after the last. */
    @Test
    fun aStreamThatEndsBeforeAChromecastPlaysItIsFollowedByTheNextInLine() {
        assertEquals(
            listOf("audio/ogg", "audio/aac", "audio/wav", "audio/ogg"),
            sentAsEachStreamEndsBeforeItPlays(FakeCastOutput.TELEVISION),
        )
    }

    @Test
    fun aStreamThatEndsBeforeADlnaDevicePlaysItIsFollowedByTheNextInLine() {
        assertEquals(
            listOf("audio/ogg", "audio/aac", "audio/L16;rate=44100;channels=2", "audio/ogg"),
            sentAsEachStreamEndsBeforeItPlays(FakeCastOutput.RECEIVER),
        )
    }

    /** The device can play what it is sent, and the station goes on in its new format. */
    @Test
    fun aStationThatChangesItsFormatIsSentTheSameWayAgain() {
        for (device in listOf(FakeCastOutput.TELEVISION, FakeCastOutput.RECEIVER)) {
            relay.sends = COPY
            castStation(device)
            // While the device plays it, and then before it has begun to.
            repeat(2) {
                val before = loads()
                relay.end(FormatChanged)
                rig.passTime(4_000)
                rig.runUntil { loads() == before + 1 }
                assertEquals("audio/mpeg", cast.media?.contentType)
            }
        }
    }

    /**
     * The station is not yet with the device, which waits for its picture, as the stream in [sends]
     * ends for the reason [why]; returns the content type the device is then given first.
     */
    private fun givenAfterAnEndBeforeThePicture(
        sends: RelayOutput,
        why: RelayEnd.Why,
    ): String? {
        val picture = CompletableDeferred<ByteArray?>()
        rig.castPicture = { picture.await() }
        relay.sends = sends
        choose()
        player.playStation(station.id)
        rig.runUntil { relay.running }
        rig.passTime(0)
        relay.end(why)
        picture.complete(null)
        rig.passTime(1_000)
        rig.runUntil { loads() == 1 }
        assertEquals(2, relay.starts)
        return cast.media?.contentType
    }

    @Test
    fun aConversionThatFailsBeforeItIsGivenIsFollowedByTheNextInLine() {
        assertEquals("audio/aac", givenAfterAnEndBeforeThePicture(OPUS, ConversionFailed))
    }

    @Test
    fun aStationThatChangesItsFormatBeforeItIsGivenIsSentTheSameWay() {
        assertEquals("audio/mpeg", givenAfterAnEndBeforeThePicture(COPY, FormatChanged))
    }

    /** However long the device played it: the phone cannot go on making it. */
    @Test
    fun aConversionThatFailsWhileTheDevicePlaysIsFollowedByTheNextInLine() {
        relay.sends = OPUS
        castStation()
        val sent = mutableListOf(cast.media?.contentType)
        repeat(2) {
            rig.passTime(RELAY_PLAYS_AFTER_MS)
            relay.end(ConversionFailed)
            rig.passTime(1_000)
            rig.runUntil { loads() == sent.size + 1 }
            sent += cast.media?.contentType
            cast.playback(CastPlayback.Playing)
            rig.passTime(0)
        }
        assertEquals(listOf("audio/ogg", "audio/aac", "audio/wav"), sent)
    }

    /** What the device says after a pause, as that the stream it no longer gets has ended. */
    @Test
    fun aPausedStationIsNotSentAgainWhateverTheDeviceSays() {
        castStation()
        player.pause()
        rig.passTime(0)
        for (playback in listOf(CastPlayback.Ended, CastPlayback.Failed)) {
            cast.playback(playback)
            rig.passTime(60_000)
            assertFalse(relay.running)
        }
        assertEquals(1, loads())
        assertEquals(PlayerStatus.Paused, status())
    }

    @Test
    fun aRelayThatWaitsToBeTriedAgainIsNotHurriedByTheDevice() {
        castStation()
        cast.playback(CastPlayback.Failed)
        rig.runUntilStatus(PlayerStatus.Reconnecting)
        cast.setVolume(0.2f)
        rig.passTime(0)
        cast.playback(CastPlayback.Idle)
        rig.passTime(999)
        assertFalse(relay.running)
        assertEquals(1, loads())
        assertEquals(PlayerStatus.Reconnecting, status())
        rig.passTime(1)
        rig.runUntil { loads() == 2 }
    }

    @Test
    fun aDeviceThatNeverPlaysTheRelayIsAnErrorAfterTwoMinutes() {
        choose()
        player.playStation(station.id)
        rig.runUntil { cast.media != null }
        rig.passTime(GIVE_UP_AFTER_MS)
        rig.runUntilStatus(PlayerStatus.Error)
        assertFalse(relay.running)
        assertFalse(rig.exo.playWhenReady)
    }

    /** No address on the device's network: the relay is tried again, as Wi-Fi may come back. */
    @Test
    fun aRelayThatCannotStartIsTriedAgain() {
        relay.canStart = false
        choose()
        player.playStation(station.id)
        rig.runUntil { rig.exo.isPlaying }
        assertEquals(0, loads())
        relay.canStart = true
        rig.passTime(1_000)
        rig.runUntil { loads() == 1 }
    }

    @Test
    fun castingThatEndsLeavesThePhonePausedAndNoLongerSilent() {
        castStation()
        cast.leave()
        rig.runUntilStatus(PlayerStatus.Paused)
        assertFalse(relay.running)
        assertFalse(rig.exo.playWhenReady)
        assertEquals(1f, rig.exo.volume)
    }

    @Test
    fun theSettingChangesHowTheStationIsCastAtOnce() {
        castStation()
        rig.settings.settings.update { it.copy(castThroughPhone = false) }
        rig.runUntil { cast.media?.url == station.urlResolved }
        assertFalse(relay.running)
        assertFalse(rig.exo.playWhenReady)
        cast.playback(CastPlayback.Playing)
        rig.runUntilStatus(PlayerStatus.Playing)
        // Record moves the station through the phone again.
        assertEquals(RecordingState.Available, player.state.value.recording)

        rig.settings.settings.update { it.copy(castThroughPhone = true) }
        rig.runUntil { cast.media?.url == "http://relay.example/2" }
        assertEquals(0f, rig.exo.volume)
    }

    /** Turning it on for a station the device could not play, either way, tries it again. */
    @Test
    fun turnedOnAfterAnErrorItPlaysTheStation() {
        rig.settings.settings.update { it.copy(castThroughPhone = false) }
        choose()
        player.playStation(station.id)
        rig.runUntil { cast.media != null }
        cast.playback(CastPlayback.Failed)
        rig.runUntil { cast.media?.url == "http://relay.example/1" }
        rig.passTime(GIVE_UP_AFTER_MS)
        rig.runUntilStatus(PlayerStatus.Error)
        val loads = loads()
        rig.settings.settings.update { it.copy(castThroughPhone = true) }
        rig.runUntil { loads() == loads + 1 }
        assertEquals("http://relay.example/2", cast.media?.url)
        cast.playback(CastPlayback.Playing)
        rig.runUntilStatus(PlayerStatus.Playing)
    }

    /** A station that gave no stream was never the device's: turning it on tries it that way. */
    @Test
    fun turnedOnWhereNoStreamWasFoundItPlaysTheStation() {
        rig.settings.settings.update { it.copy(castThroughPhone = false) }
        rig.server.answer("/list.m3u") { MockResponse.Builder().code(404).build() }
        choose()
        player.playStation(rig.station("/list.m3u").id)
        rig.runUntilStatus(PlayerStatus.Connecting)
        rig.passTime(GIVE_UP_AFTER_MS)
        rig.runUntilStatus(PlayerStatus.Error)
        assertEquals("Never given to the device", 0, loads())
        rig.server.answer("/list.m3u") {
            MockResponse.Builder().body(rig.server.url("/live")).build()
        }
        rig.settings.settings.update { it.copy(castThroughPhone = true) }
        rig.runUntil { cast.media?.url == "http://relay.example/1" }
    }

    // What is sent

    /** The station given to the television in [sent], which has not played it yet. */
    private fun give(sent: RelayOutput) {
        relay.sends = sent
        choose()
        cast.link(CastLink.Connected)
        player.playStation(station.id)
        rig.runUntil { cast.media != null }
    }

    /** One that says it cannot play the station's own audio is sent AAC at once, unasked. */
    @Test
    fun aDeviceThatDoesNotPlayTheStationsAudioIsSentAac() {
        give(COPY)
        assertEquals("audio/mpeg", cast.media?.contentType)
        cast.playback(CastPlayback.Failed)
        rig.runUntil { loads() == 2 }
        assertEquals("audio/aac", cast.media?.contentType)
        cast.playback(CastPlayback.Playing)
        rig.runUntilStatus(PlayerStatus.Playing)
        assertEquals("The phone's connection went on", 1, rig.server.requests.size)

        // The next station too, without another try, on this device alone.
        player.pause()
        rig.passTime(0)
        player.play()
        rig.runUntil { loads() == 3 }
        assertEquals("audio/aac", cast.media?.contentType)
        cast.leave()
        cast.choose(FakeCastOutput.TELEVISION.copy(id = "another"))
        player.play()
        rig.runUntil { loads() == 4 }
        assertEquals("audio/mpeg", cast.media?.contentType)
    }

    /** Some neither play it nor say so. */
    @Test
    fun aDeviceThatSaysNothingIsSentAacAfterTwentySeconds() {
        give(COPY)
        rig.passTime(RELAY_REFUSED_AFTER_MS - 1)
        assertEquals(1, loads())
        rig.passTime(1)
        rig.runUntil { loads() == 2 }
        assertEquals("audio/aac", cast.media?.contentType)
        // AAC is given all the time there is.
        rig.passTime(RELAY_REFUSED_AFTER_MS)
        assertEquals(2, loads())
    }

    /** The time counts from when the device is connected. */
    @Test
    fun aDeviceStillConnectingHasNotRefused() {
        give(COPY)
        cast.link(CastLink.Connecting)
        rig.passTime(2 * RELAY_REFUSED_AFTER_MS)
        cast.link(CastLink.Connected)
        rig.passTime(RELAY_REFUSED_AFTER_MS - 1)
        assertEquals(1, loads())
        rig.passTime(1)
        rig.runUntil { loads() == 2 }
    }

    /** It plays the format, so what ended it was something else, and it is sent the same again. */
    @Test
    fun aDeviceThatPlayedForAWhileIsSentTheSameAgain() {
        give(COPY)
        cast.playback(CastPlayback.Playing)
        rig.runUntilStatus(PlayerStatus.Playing)
        rig.passTime(RELAY_PLAYS_AFTER_MS)
        cast.playback(CastPlayback.Ended)
        rig.runUntilStatus(PlayerStatus.Reconnecting)
        rig.passTime(1_000)
        rig.runUntil { loads() == 2 }
        assertEquals("audio/mpeg", cast.media?.contentType)
    }

    /** Played for a moment only, as by one that finds out late, it counts as not played. */
    @Test
    fun aDeviceThatStopsAtOnceIsSentAac() {
        give(COPY)
        cast.playback(CastPlayback.Playing)
        rig.runUntilStatus(PlayerStatus.Playing)
        cast.playback(CastPlayback.Ended)
        rig.runUntil { loads() == 2 }
        assertEquals("audio/aac", cast.media?.contentType)
    }

    /**
     * With AAC and uncompressed audio not played either, the format was not why: the first is tried
     * again.
     */
    @Test
    fun whenNothingPlaysTheFormatIsNotBlamed() {
        give(COPY)
        cast.playback(CastPlayback.Failed)
        rig.runUntil { loads() == 2 }
        cast.playback(CastPlayback.Failed)
        rig.runUntil { loads() == 3 }
        assertEquals("audio/wav", cast.media?.contentType)
        cast.playback(CastPlayback.Failed)
        rig.passTime(1_000)
        rig.runUntil { loads() == 4 }
        assertEquals("audio/mpeg", cast.media?.contentType)
    }

    /**
     * One that does not play AAC is sent the station uncompressed, and so from then on; it is given
     * all the time there is, as nothing comes after it.
     */
    @Test
    fun aDeviceThatDoesNotPlayAacIsSentUncompressedAudio() {
        give(RelayOutput.Safe)
        cast.playback(CastPlayback.Failed)
        rig.runUntil { loads() == 2 }
        assertEquals("audio/wav", cast.media?.contentType)
        rig.runUntil { player.state.value.castSent == CastSent.Uncompressed }
        rig.passTime(RELAY_REFUSED_AFTER_MS)
        assertEquals(2, loads())
        cast.playback(CastPlayback.Playing)
        rig.runUntilStatus(PlayerStatus.Playing)

        player.pause()
        rig.passTime(0)
        player.play()
        rig.runUntil { loads() == 3 }
        assertEquals("audio/wav", cast.media?.contentType)
    }

    /**
     * A DLNA device that lists what it plays, with uncompressed audio and without AAC, gets the
     * first in place of the second, as L16.
     */
    @Test
    fun aDlnaDeviceThatListsNoAacIsSentUncompressedAudioInstead() {
        relay.sends = COPY
        cast.choose(FakeCastOutput.RECEIVER)
        cast.state.update { it.copy(listsPcmNotAac = true) }
        rig.passTime(0)
        player.playStation(station.id)
        rig.runUntil { cast.media != null }
        assertEquals("audio/mpeg", cast.media?.contentType)
        cast.playback(CastPlayback.Failed)
        rig.runUntil { loads() == 2 }
        assertEquals("audio/L16;rate=44100;channels=2", cast.media?.contentType)
    }

    /**
     * A stream that ended by itself before the device was given it, as one the phone cannot make.
     */
    @Test
    fun aRelayThatEndsBeforeItIsGivenIsStartedAgain() {
        relay.endsAtOnce = true
        choose()
        player.playStation(station.id)
        rig.runUntil { rig.exo.isPlaying }
        rig.passTime(0)
        assertEquals(0, loads())
        relay.endsAtOnce = false
        // Known to have ended once it still knows nothing, then started again after a second.
        rig.passTime(RELAY_KNOWN_WITHIN_MS)
        rig.passTime(1_000)
        rig.runUntil { loads() == 1 }
    }

    /** The next in line follows at once, without the time a relay has to know what it sends. */
    @Test
    fun aConversionThatFailsBeforeItsAddressIsKnownIsFollowedByTheNextInLine() {
        relay.sends = OPUS
        relay.endsInStart = ConversionFailed
        choose()
        player.playStation(station.id)
        assertTrue("Another was given at once", rig.holdsSoon { loads() == 1 })
        assertEquals("audio/aac", cast.media?.contentType)
        assertEquals(2, relay.starts)
    }

    /**
     * The format chosen changes while the station plays through the phone: the new stream is known
     * at the next frame read, and given then, without being taken for one that ended and started
     * again with growing waits.
     */
    @Test
    fun aNewFormatWhileThePhonePlaysIsGivenAtTheNextFrame() {
        castStation()
        relay.knownAtNextFrame = true
        rig.settings.settings.update { it.copy(castFormat = CastFormat.Opus) }
        rig.runUntil { relay.starts == 2 }
        // Not known before the phone reads its next frame, a moment later.
        rig.passTime(500)
        relay.nextFrame()
        rig.runUntil { cast.media?.url == "http://relay.example/2" }
        cast.playback(CastPlayback.Playing)
        rig.passTime(RELAY_KNOWN_WITHIN_MS * 3)
        assertEquals(2, relay.starts)
        assertEquals(PlayerStatus.Playing, status())
    }

    /** Another format or bitrate starts another stream at once, tried on every device again. */
    @Test
    fun aNewChoiceOfWhatIsSentHoldsAtOnce() {
        give(COPY)
        cast.playback(CastPlayback.Failed)
        rig.runUntil { loads() == 2 }
        cast.playback(CastPlayback.Playing)
        rig.runUntilStatus(PlayerStatus.Playing)

        rig.settings.settings.update { it.copy(castFormat = CastFormat.Opus, castOpusBitrate = 96) }
        rig.runUntil { loads() == 3 }
        assertEquals(CastSound(CastFormat.Opus, opusKbps = 96), relay.sound)
        assertEquals("audio/mpeg", cast.media?.contentType)
        assertEquals("The phone's connection went on", 1, rig.server.requests.size)
    }

    private companion object {
        val COPY = RelayOutput.Encoded(RecordingFormat.Mp3, converted = false)
        val OPUS = RelayOutput.Encoded(RecordingFormat.Opus, converted = true)
    }
}
