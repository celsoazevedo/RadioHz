package com.celsoazevedo.radiohz.playback.recording

import androidx.annotation.OptIn
import androidx.media3.common.util.ParsableBitArray
import androidx.media3.common.util.UnstableApi

/**
 * The three fields of an ADTS header that describe the stream (ISO/IEC 13818-7 and 14496-3): the
 * AAC object type, the sampling frequency index and the channel configuration.
 *
 * For HE-AAC these describe the AAC-LC core: object type 2 at half the output sample rate. SBR and
 * PS cannot be named in the 2-bit ADTS profile field, so ADTS always signals them implicitly, and
 * decoders (Android's, FFmpeg's, Media3's) find them in the frames.
 */
internal data class AdtsConfig(
    val objectType: Int,
    val samplingIndex: Int,
    val channelConfig: Int,
) {
    init {
        require(objectType in 1..4) { "ADTS can carry object types 1 to 4, not $objectType" }
        require(samplingIndex in 0..12) { "No ADTS sampling index $samplingIndex" }
        require(channelConfig in 1..7) { "ADTS channel configuration must be 1 to 7" }
    }

    /** The core sample rate in hertz: what each frame's 1024 samples are counted against. */
    val sampleRate: Int
        get() = SAMPLING_RATES[samplingIndex]

    @OptIn(UnstableApi::class)
    companion object {
        /** ISO/IEC 14496-3 table 1.18, by sampling frequency index. */
        val SAMPLING_RATES =
            intArrayOf(
                96000,
                88200,
                64000,
                48000,
                44100,
                32000,
                24000,
                22050,
                16000,
                12000,
                11025,
                8000,
                7350,
            )

        private const val OBJECT_TYPE_ESCAPE = 31
        private const val OBJECT_TYPE_SBR = 5
        private const val OBJECT_TYPE_PS = 29
        private const val SAMPLING_INDEX_EXPLICIT = 15

        /**
         * Reads the ADTS fields from an AudioSpecificConfig (ISO/IEC 14496-3 1.6.2.1), or returns
         * null if ADTS cannot carry the stream.
         *
         * The three ways a stream can signal HE-AAC all give the same header:
         * - implicit (the config says AAC-LC at the core rate): used as it is;
         * - explicit, hierarchical (object type 5 or 29 first, then the extension sampling
         *   frequency, then the core object type): the core object type and the first sampling
         *   index, which is the core rate, are used;
         * - explicit, backward compatible (AAC-LC first, then a sync extension after the
         *   GASpecificConfig): only the leading AAC-LC fields are read.
         *
         * Returns null for object types ADTS cannot name (such as xHE-AAC or AAC-ELD), a sampling
         * rate outside the table, and channel configuration 0 (layout given in a program config
         * element) or above 7.
         */
        fun fromAudioSpecificConfig(config: ByteArray): AdtsConfig? {
            val bits = ParsableBitArray(config)
            return try {
                var objectType = bits.objectType()
                var samplingIndex = bits.samplingIndex()
                val channelConfig = bits.readBits(4)
                if (objectType == OBJECT_TYPE_SBR || objectType == OBJECT_TYPE_PS) {
                    // The extension sampling frequency is the output rate; the core rate stays.
                    bits.samplingIndex()
                    objectType = bits.objectType()
                }
                if (samplingIndex == null || samplingIndex !in 0..12) return null
                if (objectType !in 1..4 || channelConfig !in 1..7) return null
                AdtsConfig(objectType, samplingIndex, channelConfig)
            } catch (_: RuntimeException) {
                // Past the end: Media3 throws IndexOutOfBoundsException or IllegalStateException.
                null
            }
        }

        private fun ParsableBitArray.objectType(): Int {
            val type = readBits(5)
            return if (type == OBJECT_TYPE_ESCAPE) 32 + readBits(6) else type
        }

        /** The sampling index; an explicit 24-bit frequency is mapped back to its index if any. */
        private fun ParsableBitArray.samplingIndex(): Int? {
            val index = readBits(4)
            if (index != SAMPLING_INDEX_EXPLICIT) return index
            val frequency = readBits(24)
            return SAMPLING_RATES.indexOf(frequency).takeIf { it >= 0 }
        }
    }
}
