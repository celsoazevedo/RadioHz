package com.celsoazevedo.radiohz.playback.cast

import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** What Google's library is given to load (docs/features/player.md, casting). */
@RunWith(RobolectricTestRunner::class)
class CastMediaInfoTest {
    @Test
    fun aStationIsGivenWithItsNameAndTheLineUnderIt() {
        val info =
            mediaInfoOf(
                CastMedia(
                    "http://radio.example/one",
                    "audio/mpeg",
                    "one",
                    imageUrl = null,
                    subtitle = "Lisbon",
                ),
            )
        assertEquals("http://radio.example/one", info.contentId)
        assertEquals("audio/mpeg", info.contentType)
        assertEquals(MediaInfo.STREAM_TYPE_LIVE, info.streamType)
        val details = checkNotNull(info.metadata)
        assertEquals(MediaMetadata.MEDIA_TYPE_GENERIC, details.mediaType)
        assertEquals("one", details.getString(MediaMetadata.KEY_TITLE))
        assertEquals("Lisbon", details.getString(MediaMetadata.KEY_SUBTITLE))
        assertNull(details.getString(MediaMetadata.KEY_ARTIST))
    }

    /**
     * Google's player takes HLS for video, and shows a black picture without the station, unless it
     * is given a music track's details.
     */
    @Test
    fun anHlsStationIsGivenWithAMusicTracksDetails() {
        val info =
            mediaInfoOf(
                CastMedia(
                    "http://radio.example/two",
                    HLS_CONTENT_TYPE,
                    "two",
                    imageUrl = null,
                    hlsSegments = HlsSegments.Aac,
                    subtitle = "Lisbon",
                ),
            )
        assertEquals(HLS_CONTENT_TYPE, info.contentType)
        assertEquals("aac", info.hlsSegmentFormat)
        val details = checkNotNull(info.metadata)
        assertEquals(MediaMetadata.MEDIA_TYPE_MUSIC_TRACK, details.mediaType)
        assertEquals("two", details.getString(MediaMetadata.KEY_TITLE))
        assertEquals("Lisbon", details.getString(MediaMetadata.KEY_ARTIST))
    }
}
