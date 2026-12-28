package com.celsoazevedo.radiohz.playback.cast

import com.celsoazevedo.radiohz.data.model.RecordingFormat
import com.celsoazevedo.radiohz.playback.cast.dlna.RefusedException
import com.celsoazevedo.radiohz.playback.recording.PcmForm
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * How the debug log writes what casting is of (docs/features/settings-and-menu.md, the debug log).
 */
class CastLogTest {
    @Test
    fun whatTheRelaySendsIsNamedAndSaidToBeConvertedOrKept() {
        val converted = RelayOutput.Encoded(RecordingFormat.Aac, converted = true)
        val kept = RelayOutput.Encoded(RecordingFormat.Mp3, converted = false)
        assertEquals("Aac (converted)", converted.forLog())
        assertEquals("Mp3 (kept)", kept.forLog())
        assertEquals("Wav", RelayOutput.Pcm(PcmForm.Wav, 44_100).forLog())
        assertEquals("L16", RelayOutput.Pcm(PcmForm.L16, 48_000).forLog())
    }

    @Test
    fun aDeviceHasItsModelWhereItGivesOne() {
        assertEquals("Kitchen (One)", CastDevice("1", "Kitchen", "One").forLog())
        assertEquals("Kitchen", CastDevice("1", "Kitchen", model = null).forLog())
    }

    @Test
    fun aRefusalHasItsNumberOrSaysThatThereIsNone() {
        assertEquals("Refused, error 718", RefusedException(718).message)
        assertEquals("Refused, no error number", RefusedException(null).message)
    }
}
