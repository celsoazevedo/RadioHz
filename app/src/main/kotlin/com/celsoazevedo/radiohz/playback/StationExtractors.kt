package com.celsoazevedo.radiohz.playback

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.mp3.Mp3Extractor
import androidx.media3.extractor.ogg.OggExtractor
import androidx.media3.extractor.ts.AdtsExtractor

/**
 * Media3's own extractors for a station's progressive stream, with those of MP3, ADTS and Ogg
 * wrapped so that the audio gets a new format where the stream changes its format within one
 * connection ([ChangingMp3Extractor], [ChangingAdtsExtractor], [ChainedOggExtractor])
 * (docs/playback.md, formats).
 */
@OptIn(UnstableApi::class)
internal class StationExtractors : ExtractorsFactory {
    private val media3 = DefaultExtractorsFactory()

    override fun createExtractors(): Array<Extractor> = media3.createExtractors().changing()

    // Media3 orders its extractors by the response's type and the address.
    override fun createExtractors(
        uri: Uri,
        responseHeaders: Map<String, List<String>>,
    ): Array<Extractor> = media3.createExtractors(uri, responseHeaders).changing()

    // Media3 makes a new array each time.
    private fun Array<Extractor>.changing(): Array<Extractor> = apply {
        forEachIndexed { i, extractor ->
            when (extractor) {
                is Mp3Extractor -> this[i] = ChangingMp3Extractor(extractor)
                is AdtsExtractor -> this[i] = ChangingAdtsExtractor()
                is OggExtractor -> this[i] = ChainedOggExtractor()
            }
        }
    }
}
