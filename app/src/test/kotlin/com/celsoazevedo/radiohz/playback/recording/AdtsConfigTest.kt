package com.celsoazevedo.radiohz.playback.recording

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** AudioSpecificConfig to ADTS fields, for each way a stream can signal AAC and HE-AAC. */
class AdtsConfigTest {
    @Test
    fun aacLcIsTakenAsItIs() {
        // Object type 2, 44.1 kHz (index 4), stereo: what FFmpeg writes for lc.aac in fMP4.
        assertEquals(AdtsConfig(2, 4, 2), parse("1210"))
    }

    @Test
    fun implicitHeAacIsTheLcCore() {
        // he.aac in ADTS: AAC-LC at the 22.05 kHz core rate (index 7).
        assertEquals(AdtsConfig(2, 7, 2), parse("1390"))
    }

    @Test
    fun backwardCompatibleExplicitHeAacKeepsTheLeadingLcFields() {
        // What AudioToolbox writes into MP4: AAC-LC 22.05 kHz stereo, then sync extension 0x2B7
        // with SBR at 44.1 kHz. And for HE-AAC v2, a further sync extension 0x548 for PS.
        assertEquals(AdtsConfig(2, 7, 2), parse("139056e5a0"))
        assertEquals(AdtsConfig(2, 7, 1), parse("138856e5a54880"))
    }

    @Test
    fun hierarchicalExplicitHeAacUsesTheCoreObjectTypeAndCoreRate() {
        // Object type 5 (SBR), core index 7, stereo, extension index 4, then object type 2.
        assertEquals(AdtsConfig(2, 7, 2), parse("2b920800"))
        // Object type 29 (PS), core index 7, mono, extension index 4, then object type 2.
        assertEquals(AdtsConfig(2, 7, 1), parse("eb8a0800"))
    }

    @Test
    fun explicitSamplingFrequencyMapsToItsIndex() {
        // Object type 2, index 15, 24-bit 44100 (0x00AC44), stereo.
        assertEquals(
            AdtsConfig(2, 4, 2),
            parse(bitsToHex("00010" + "1111" + bin(44100, 24) + "0010")),
        )
        // 44000 Hz is not in the table, so ADTS cannot carry it.
        assertNull(parse(bitsToHex("00010" + "1111" + bin(44000, 24) + "0010")))
    }

    @Test
    fun objectTypesAdtsCannotNameAreRefused() {
        // xHE-AAC (USAC, 42): escape 31, then 42 - 32 = 10 in 6 bits.
        assertNull(parse(bitsToHex("11111" + bin(10, 6) + "0100" + "0010")))
        // AAC-ELD (39).
        assertNull(parse(bitsToHex("11111" + bin(7, 6) + "0100" + "0010")))
        // SBR over AAC-ELD core.
        assertNull(parse(bitsToHex("00101" + "0111" + "0010" + "0100" + "11111" + bin(7, 6))))
    }

    @Test
    fun channelLayoutsAdtsCannotNameAreRefused() {
        // Channel configuration 0 (layout in a program config element) and 8 or above.
        assertNull(parse(bitsToHex("00010" + "0100" + "0000")))
        assertNull(parse(bitsToHex("00010" + "0100" + "1011")))
    }

    @Test
    fun truncatedConfigIsRefused() {
        assertNull(parse("12"))
        assertNull(parse(""))
    }

    @Test
    fun coreSampleRateComesFromTheIndex() {
        assertEquals(22050, AdtsConfig(2, 7, 2).sampleRate)
        assertEquals(48000, AdtsConfig(2, 3, 2).sampleRate)
    }

    private fun parse(hex: String) = AdtsConfig.fromAudioSpecificConfig(hex.hexToByteArray())

    private fun bin(value: Int, width: Int) = value.toString(2).padStart(width, '0')

    private fun bitsToHex(bits: String): String {
        val padded = bits.padEnd((bits.length + 7) / 8 * 8, '0')
        return padded.chunked(8).joinToString("") { "%02x".format(it.toInt(2)) }
    }
}
