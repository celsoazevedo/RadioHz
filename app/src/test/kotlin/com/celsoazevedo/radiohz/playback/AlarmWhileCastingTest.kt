package com.celsoazevedo.radiohz.playback

import android.content.ComponentName
import androidx.media3.common.C
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import com.celsoazevedo.radiohz.AlarmResetReceiver
import com.celsoazevedo.radiohz.data.FakeAlarmRepository
import com.celsoazevedo.radiohz.data.model.Alarm
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.playback.cast.CastFailure
import com.celsoazevedo.radiohz.playback.cast.CastPlayback
import com.celsoazevedo.radiohz.playback.cast.FakeCastOutput
import com.celsoazevedo.radiohz.testing.DebugLogLines
import com.celsoazevedo.radiohz.testing.SampleData
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters

/**
 * An alarm that rings while a Cast device is chosen (docs/playback.md, alarms): it rings on this
 * phone, whichever sound it has, and the device is left. Each runs with coroutines that post, as
 * the app's do, and that start and resume at once, as the alarms' other tests (`AlarmsTest`).
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
class AlarmWhileCastingTest(post: Boolean) {
    @get:Rule
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    @get:Rule val log = DebugLogLines()

    private val cast = FakeCastOutput()
    private val rig =
        PlayerRig(cast, main = if (post) Dispatchers.Main else Dispatchers.Main.immediate)
    private val player = rig.player
    private val station = rig.station("/live")
    private val other =
        rig.station("/other", id = SampleData.meadowTalk.id, name = SampleData.meadowTalk.name)
    private val table = FakeAlarmRepository(rig.stations)
    private val zone = ZoneId.systemDefault()
    private val seven = SampleData.NOW.atZone(zone).toLocalDate().plusDays(1).atTime(7, 0)
    private var now: Instant = seven.minusHours(8).atZone(zone).toInstant()

    private val alarms =
        Alarms(rig.context, ComponentName(rig.context, AlarmResetReceiver::class.java)) { now }
            .apply {
                connect(
                    AlarmSources(
                        table,
                        MutableStateFlow(true),
                        rig.stations,
                        player = { rig.player },
                        playerIfBuilt = { rig.player },
                        rig.scope,
                    ),
                )
            }

    init {
        listOf("/live", "/other").forEach {
            rig.server.answer(it, audio(repeated(fixture("lc.aac"), 20)))
        }
    }

    @After fun tearDown() = rig.close()

    private fun plan() = AlarmStore(rig.context).read()

    private fun choose() {
        cast.choose(FakeCastOutput.TELEVISION)
        rig.passTime(0)
    }

    private fun throughPhone() {
        rig.settings.settings.update { it.copy(castThroughPhone = true) }
        rig.passTime(0)
    }

    /** [station] playing on the television. */
    private fun castStation(station: Station) {
        choose()
        player.playStation(station.id)
        rig.runUntil { cast.media != null }
        cast.playback(CastPlayback.Playing)
        rig.runUntilStatus(PlayerStatus.Playing)
    }

    /**
     * At seven, at the alarm volume at once, and without an end of its own: a wait for the station
     * can move Robolectric's clock past it.
     */
    private fun alarm(stationId: String = station.id) =
        Alarm(stationId = stationId, hour = 7, minute = 0, riseSeconds = 0, playMinutes = null)

    /** Has an alarm with [station] in the plan. */
    private fun save() {
        val id = runBlocking { table.save(alarm()) }
        val saved = table.current.value.single { it.id == id }
        rig.runUntil { plan().times.any { it.alarm == saved.copy(stationId = "") } }
    }

    private fun ringAtSeven() {
        save()
        now = seven.atZone(zone).toInstant()
        ring()
    }

    private fun ring() {
        alarms.ring(null)
        rig.runUntil { alarms.ringing.value?.station != null }
    }

    /**
     * The alarm's station sounds on the phone, on the alarm stream, and the device is left; and so
     * it stays whatever the device says late.
     */
    private fun assertRingsHere() {
        assertSoundsHere()
        for (late in
            listOf(
                { cast.playback(CastPlayback.Paused) },
                { cast.playback(CastPlayback.Idle) },
                { cast.fail(CastFailure.ConnectionLost) },
            )) {
            late()
            rig.passTime(0)
            assertNotNull(alarms.ringing.value)
            assertTrue(player.wantsToPlay.value)
        }
        assertSoundsHere()
    }

    private fun assertSoundsHere() {
        assertTrue(
            "The phone plays the station",
            rig.holdsSoon {
                alarms.ringing.value!!.phoneSound == false &&
                    rig.exo.playWhenReady &&
                    player.state.value.status == PlayerStatus.Playing &&
                    player.state.value.item?.stationId() == station.id
            },
        )
        assertEquals(C.USAGE_ALARM, rig.exo.audioAttributes.usage)
        assertEquals(1f, rig.exo.volume)
        assertLeft()
    }

    private fun PlayerItem.stationId() = (this as? PlayerItem.LiveStation)?.station?.id

    private fun assertLeft() {
        assertNull(cast.state.value.device)
        assertEquals("leave", cast.calls.last())
    }

    @Test
    fun theAlarmsStationRingsOnThePhoneAndTheDeviceIsLeft() {
        log.on()
        choose()
        ringAtSeven()
        assertRingsHere()
        assertNull("Nothing was given to the device", cast.media)
        assertEquals(1, log.lines("alarms: the Cast device is left").size)
    }

    /** As in the evening before: the device stays chosen after a pause from the app. */
    @Test
    fun aStationPausedOnTheDeviceIsReplacedOnThePhone() {
        castStation(other)
        player.pause()
        ringAtSeven()
        assertRingsHere()
        assertEquals("load ${other.name}", cast.calls.last { it.startsWith("load") })
    }

    @Test
    fun aStationPlayingOnTheDeviceIsReplacedOnThePhone() {
        castStation(other)
        ringAtSeven()
        assertRingsHere()
    }

    @Test
    fun castingThatEndedJustBeforeDoesNotEndTheAlarm() {
        castStation(other)
        save()
        now = seven.atZone(zone).toInstant()
        alarms.ring(null)
        cast.fail(CastFailure.ConnectionLost)
        rig.runUntil { alarms.ringing.value?.station != null }
        assertTrue(rig.holdsSoon { rig.exo.playWhenReady })
        assertNotNull(alarms.ringing.value)
        assertEquals(station.id, player.state.value.item?.stationId())
    }

    /** Android's output menu, or the Cast sheet, can choose one at any time. */
    @Test
    fun aDeviceChosenWhileTheAlarmRingsIsLeftAtOnce() {
        for (through in listOf(false, true)) {
            if (through) throughPhone()
            now = seven.minusHours(8).atZone(zone).toInstant()
            ringAtSeven()
            rig.runUntilStatus(PlayerStatus.Playing)
            choose()
            assertRingsHere()
            assertNull(cast.media)
            alarms.stop()
            rig.runUntil { alarms.ringing.value == null && plan().untold.isEmpty() }
        }
    }

    @Test
    fun aSnoozeThatRingsAgainLeavesTheDeviceChosenMeanwhile() {
        ringAtSeven()
        rig.runUntilStatus(PlayerStatus.Playing)
        alarms.snooze()
        rig.runUntil { plan().untold.isEmpty() && plan().times.isNotEmpty() }
        choose()
        assertNotNull(cast.state.value.device)

        now = plan().times.single().at
        ring()

        assertRingsHere()
    }

    /** Without a network the phone's sound takes the station's place. */
    @Test
    fun thePhonesSoundInTheStationsPlaceLeavesTheDevice() {
        choose()
        rig.online.value = false
        ringAtSeven()
        rig.runUntil { alarms.ringing.value!!.phoneSound == true }
        assertLeft()
        assertNull(cast.media)
    }

    /** Try it, whose station can go within its minute. */
    @Test
    fun thePhonesSoundAloneEndsWhatTheDevicePlays() {
        castStation(other)
        alarms.ringTrial(alarm("gone"))
        rig.runUntil { alarms.ringing.value!!.phoneSound == true }
        rig.passTime(0)
        assertLeft()
        assertFalse(player.wantsToPlay.value)
        assertNotNull(alarms.ringing.value)
    }

    @Test
    fun tryItRingsOnThePhone() {
        choose()
        alarms.ringTrial(alarm())
        rig.runUntil { alarms.ringing.value?.station != null }
        assertRingsHere()
    }

    /** The app ended as the alarm rang: the plan has its guard, and the phone's sound rings. */
    @Test
    fun anAlarmRungAgainAfterTheAppEndedLeavesTheDevice() {
        save()
        now = seven.atZone(zone).toInstant()
        AlarmStore(rig.context).write(plan().ring(now, zone, fired = null)!!.first)
        castStation(other)

        now += GUARD_AHEAD
        alarms.ringAgain()
        rig.runUntil { alarms.ringing.value!!.phoneSound == true }
        rig.passTime(0)

        assertLeft()
        assertFalse(player.wantsToPlay.value)
        assertNotNull(alarms.ringing.value)
    }

    /** Its own station plays already, through the phone: it goes on, and so does its recording. */
    @Test
    fun theAlarmsOwnStationGoesOnHereWithItsRecording() {
        throughPhone()
        castStation(station)
        rig.recorder.state.value = RecordingState.Available
        player.startRecording()
        assertEquals(0f, rig.exo.volume)

        ringAtSeven()

        assertRingsHere()
        assertEquals(RecordingState.InProgress, player.state.value.recording)
        assertEquals(1, rig.server.requests.size)
    }

    /** Heard here from the alarm on, it is counted so, though Media3 played it all along. */
    @Test
    fun theAlarmsOwnStationThatGoesOnHereIsStillCountedAsHeard() {
        throughPhone()
        castStation(station)
        rig.runUntil { "start" in rig.historyWrites }

        ringAtSeven()
        assertSoundsHere()
        rig.passTime(HEARD_EVERY_MS)

        assertEquals(listOf("start", "end", "start", "heard"), rig.historyWrites)
    }

    /** The device fetched it itself: the phone connects to it. */
    @Test
    fun theAlarmsOwnStationFetchedByTheDeviceGoesOnHere() {
        castStation(station)
        assertFalse(rig.exo.playWhenReady)
        ringAtSeven()
        assertRingsHere()
    }

    /** As without casting: the recording of another station stops, and its file is kept. */
    @Test
    fun aRecordingOfAnotherStationCastEnds() {
        throughPhone()
        castStation(other)
        rig.recorder.state.value = RecordingState.Available
        player.startRecording()

        ringAtSeven()

        assertRingsHere()
        assertTrue("stop" in rig.recorder.calls.dropWhile { it != "start ${other.id}" })
        assertEquals(RecordingState.NotKnownYet, player.state.value.recording)
    }

    @Test
    fun keptListeningTheStationGoesOnOnThePhone() {
        choose()
        ringAtSeven()
        assertRingsHere()

        alarms.keepListening()
        rig.runUntil { alarms.ringing.value == null }
        rig.passTime(0)

        assertTrue(player.wantsToPlay.value)
        assertTrue(rig.exo.playWhenReady)
        assertEquals(1f, rig.exo.volume)
        assertEquals(C.USAGE_MEDIA, rig.exo.audioAttributes.usage)
        assertNull(cast.state.value.device)
        assertNull(cast.media)
    }

    /** Through the phone, only the device is heard, also after an alarm set the phone's sound. */
    @Test
    fun aDeviceChosenAfterTheAlarmPlaysAlone() {
        throughPhone()
        choose()
        ringAtSeven()
        rig.runUntil { alarms.ringing.value!!.canKeep }
        alarms.keepListening()
        rig.runUntil { alarms.ringing.value == null }

        choose()
        rig.runUntil { cast.media != null }
        cast.playback(CastPlayback.Playing)
        rig.passTime(0)

        assertEquals(FakeCastOutput.TELEVISION, cast.state.value.device)
        assertTrue(rig.exo.playWhenReady)
        assertEquals(0f, rig.exo.volume)
    }

    companion object {
        @JvmStatic @Parameters(name = "post={0}") fun posts() = listOf(true, false)
    }
}
