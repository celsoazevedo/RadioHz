package com.celsoazevedo.radiohz.playback.recording

import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.PhoneClock
import com.celsoazevedo.radiohz.playback.PlayerRig
import com.celsoazevedo.radiohz.playback.audio
import com.celsoazevedo.radiohz.playback.fixture
import com.celsoazevedo.radiohz.playback.repeated
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.TimeZone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The recorder names a recording by the local time it started (docs/playback.md, file name), in the
 * phone's time zone of that moment, also after the zone changed while the process lived, as the
 * playback service keeps it for days. The recorder has the clock the app gives it, which reads the
 * phone's zone on each call.
 */
@RunWith(AndroidJUnit4::class)
class RecorderClockTest {
    @get:Rule
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private val zone: TimeZone = TimeZone.getDefault()
    private lateinit var real: RealRecorder
    private lateinit var rig: PlayerRig<MediaStoreRecorder>

    @After
    fun restore() {
        rig.close()
        real.close()
        TimeZone.setDefault(zone)
    }

    @Test
    fun aRecordingIsNamedInThePhonesTimeZoneAfterItChanged() {
        TimeZone.setDefault(TimeZone.getTimeZone(BEFORE.id))
        real = RealRecorder(clock = PhoneClock)
        rig = PlayerRig(real::make)
        rig.server.answer("/live.aac", audio(repeated(fixture("lc.aac"), 10)))
        rig.play(rig.station("/live.aac", name = "Tone FM"))

        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Tokyo"))
        val row = rig.startRecording()

        val name = rig.recordings.fileName(row.id)
        assertNotEquals("Named in UTC", fileName(row.startedAt, ZoneOffset.UTC), name)
        assertNotEquals("Named in the zone of before", fileName(row.startedAt, BEFORE), name)
        assertEquals(fileName(row.startedAt, ZoneId.of("Asia/Tokyo")), name)
    }

    /** The name the rule gives a recording of Tone FM that started at [startedAt] in [zone]. */
    private fun fileName(startedAt: Instant, zone: ZoneId) =
        DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")
            .format(LocalDateTime.ofInstant(startedAt, zone)) + "_Tone_FM.aac"

    private companion object {
        /** The zone before the change: neither UTC nor Tokyo's offset, all year. */
        val BEFORE: ZoneId = ZoneId.of("America/New_York")
    }
}
