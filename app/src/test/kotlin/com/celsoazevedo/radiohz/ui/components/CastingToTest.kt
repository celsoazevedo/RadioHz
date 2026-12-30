package com.celsoazevedo.radiohz.ui.components

import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.CastFormat
import com.celsoazevedo.radiohz.data.model.RecordingFormat
import com.celsoazevedo.radiohz.playback.CastSent
import com.celsoazevedo.radiohz.playback.PlayerItem
import com.celsoazevedo.radiohz.playback.PlayerRig
import com.celsoazevedo.radiohz.playback.PlayerState
import com.celsoazevedo.radiohz.playback.RecordingState
import com.celsoazevedo.radiohz.playback.audio
import com.celsoazevedo.radiohz.playback.cast.CastPlayback
import com.celsoazevedo.radiohz.playback.cast.FakeCastOutput
import com.celsoazevedo.radiohz.playback.cast.FakeCastOutput.Companion.TELEVISION
import com.celsoazevedo.radiohz.playback.cast.FakeRelay
import com.celsoazevedo.radiohz.playback.fixture
import com.celsoazevedo.radiohz.playback.repeated
import com.celsoazevedo.radiohz.testing.SampleData
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The icon of casting in each state, and that it holds while the player starts and moves on. */
@RunWith(AndroidJUnit4::class)
class CastingToTest {
    @get:Rule
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private val cast = FakeCastOutput()
    private val rig = PlayerRig(cast, FakeRelay())
    private val player = rig.player
    private val station = rig.station("/live")

    /** The icons shown while casting, each once until it changes, from the player's own states. */
    private val icons = mutableListOf<Int>()

    /** Whether the player said, while casting, that what it sends is not known yet. */
    private var wasUnknown = false

    init {
        rig.server.answer("/live", audio(repeated(fixture("lc.aac"), 20)))
        rig.scope.launch { player.state.collect(::onState) }
    }

    @After fun tearDown() = rig.close()

    private fun onState(state: PlayerState) {
        val shown = castingTo(cast.state.value.device, state.item, state.castSent) ?: return
        if (state.item != null && state.castSent == null) wasUnknown = true
        if (icons.lastOrNull() != shown.icon) icons += shown.icon
    }

    private fun throughPhone(on: Boolean) {
        rig.settings.settings.update { it.copy(castThroughPhone = on) }
        rig.passTime(0)
    }

    /** The station playing here, then on the television. */
    private fun castStation() {
        player.playStation(station.id)
        cast.choose(TELEVISION)
        rig.runUntil { cast.media != null && player.state.value.castSent != null }
        cast.playback(CastPlayback.Playing)
        rig.passTime(0)
    }

    @Test
    fun theIconSaysHowTheDeviceIsSentWhatPlays() {
        val live = SampleData.playing.item
        val saved = SampleData.playingRecording.item
        fun icon(sent: CastSent?, item: PlayerItem? = live) =
            castingTo(TELEVISION, item, sent)?.icon

        assertEquals(R.drawable.ic_cast_connected, icon(CastSent.FromStation))
        listOf(
                CastSent.AsItIs(RecordingFormat.Mp3),
                CastSent.Converted(RecordingFormat.Aac, 256),
                CastSent.Uncompressed,
                // The relay does not know yet.
                null,
            )
            .forEach { sent ->
                assertEquals("$sent", R.drawable.ic_cast_through_device, icon(sent))
                assertEquals("$sent", R.drawable.ic_cast_through_device, icon(sent, saved))
            }
        assertEquals("Nothing is loaded", R.drawable.ic_cast_connected, icon(null, item = null))
        assertNull("Not casting", castingTo(null, live, null))
    }

    @Test
    fun aStationTheDeviceFetchesItselfKeepsTheIconOfCasting() {
        castStation()

        assertEquals(CastSent.FromStation, player.state.value.castSent)
        assertEquals(listOf(R.drawable.ic_cast_connected), icons)
    }

    /** The icon is there from the start, before the relay knows, and as it starts again. */
    @Test
    fun throughThePhoneBySettingTheIconHoldsFromTheStart() {
        throughPhone(true)
        castStation()
        rig.settings.settings.update { it.copy(castFormat = CastFormat.Opus) }
        rig.runUntil { cast.calls.count { it.startsWith("load") } == 2 }

        assertTrue(wasUnknown)
        assertEquals(listOf(R.drawable.ic_cast_through_device), icons)
    }

    /** Record moves the station through the phone, whatever Settings says. */
    @Test
    fun aRecordingMadeWhileCastingChangesTheIconOnce() {
        castStation()
        player.startRecording()
        rig.runUntil { player.state.value.castSent is CastSent.Converted }
        rig.recorder.state.value = RecordingState.Available
        rig.runUntil { player.state.value.recording == RecordingState.InProgress }

        assertTrue(wasUnknown)
        assertEquals(
            listOf(R.drawable.ic_cast_connected, R.drawable.ic_cast_through_device),
            icons,
        )
    }

    /** The device could not play the station by itself, so it gets it through the phone. */
    @Test
    fun aStationTheDeviceCouldNotPlayChangesTheIconOnce() {
        castStation()
        cast.playback(CastPlayback.Failed)
        rig.runUntil { cast.calls.count { it.startsWith("load") } == 2 }

        assertEquals(
            listOf(R.drawable.ic_cast_connected, R.drawable.ic_cast_through_device),
            icons,
        )
    }

    @Test
    fun switchingTheSettingWhileCastingChangesTheIconEachTime() {
        castStation()
        throughPhone(true)
        rig.runUntil { player.state.value.castSent is CastSent.Converted }
        throughPhone(false)
        rig.runUntil { player.state.value.castSent == CastSent.FromStation }

        assertEquals(
            listOf(
                R.drawable.ic_cast_connected,
                R.drawable.ic_cast_through_device,
                R.drawable.ic_cast_connected,
            ),
            icons,
        )
    }
}
