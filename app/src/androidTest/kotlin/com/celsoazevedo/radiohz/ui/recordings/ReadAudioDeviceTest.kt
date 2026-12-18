package com.celsoazevedo.radiohz.ui.recordings

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.celsoazevedo.radiohz.data.model.Recording
import com.celsoazevedo.radiohz.data.model.RecordingFormat
import com.celsoazevedo.radiohz.data.model.RecordingPlace
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.playback.PHONE_VOLUME
import com.celsoazevedo.radiohz.testing.fixture
import java.io.File
import java.time.Instant
import kotlin.time.Duration.Companion.seconds
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A recording's details read its sample rate and channels from its file with Android's own
 * extractor (docs/features/recordings.md, a recording's details), which only a device has: each
 * format the app records, from the tone fixtures, and none for AAC or a file that is not there.
 */
@RunWith(AndroidJUnit4::class)
class ReadAudioDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val files = mutableListOf<File>()

    @After
    fun deleteFiles() {
        files.forEach { it.delete() }
    }

    /** A recording of [format] whose file holds the fixture [name]. */
    private fun recordingOf(name: String, format: RecordingFormat): Recording {
        val file = File(context.cacheDir, "read-audio-$name").apply { writeBytes(fixture(name)) }
        files += file
        return recording(Uri.fromFile(file).toString(), format)
    }

    @Test
    fun eachFormatGivesItsSampleRateAndChannels() {
        // fixture, format, what its headers give
        listOf(
                Triple("mp3-44k.mp3", RecordingFormat.Mp3, AudioDetails(44_100, 2)),
                Triple("mp3-22k.mp3", RecordingFormat.Mp3, AudioDetails(22_050, 1)),
                Triple("opus.ogg", RecordingFormat.Opus, AudioDetails(48_000, 2)),
                Triple("vorbis.ogg", RecordingFormat.Vorbis, AudioDetails(44_100, 2)),
                Triple("flac.flac", RecordingFormat.Flac, AudioDetails(44_100, 2)),
            )
            .forEach { (name, format, audio) ->
                assertEquals(name, audio, readAudio(context, recordingOf(name, format)))
            }
    }

    /** AAC's ADTS header names only HE-AAC's core, so nothing is read from it. */
    @Test
    fun aacGivesNothing() {
        assertNull(readAudio(context, recordingOf("he.aac", RecordingFormat.Aac)))
        assertNull(readAudio(context, recordingOf("lc.aac", RecordingFormat.Aac)))
    }

    @Test
    fun aFileThatIsNotThereGivesNothing() {
        val gone = File(context.cacheDir, "read-audio-gone.mp3")
        gone.delete()

        assertNull(
            readAudio(context, recording(Uri.fromFile(gone).toString(), RecordingFormat.Mp3)),
        )
        assertNull(
            readAudio(
                context,
                recording("content://media/external/audio/media/0", RecordingFormat.Mp3),
            ),
        )
    }

    private fun recording(uri: String, format: RecordingFormat) =
        Recording(
            id = 1,
            station =
                Station(
                    id = "00000000-0000-4000-8000-000000000001",
                    name = "Tone FM",
                    url = "https://stream.example/1",
                    urlResolved = "",
                    homepage = "",
                    favicon = "",
                    tags = "",
                    countryCode = "",
                    state = "",
                    codec = "",
                    bitrate = 0,
                    hls = false,
                ),
            startedAt = Instant.EPOCH,
            duration = 4.seconds,
            sizeBytes = 0,
            format = format,
            uri = uri,
            fileName = "tone",
            inProgress = false,
            place = RecordingPlace.Phone,
            volume = PHONE_VOLUME,
        )
}
