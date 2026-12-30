package com.celsoazevedo.radiohz.playback

import androidx.annotation.OptIn
import androidx.media3.common.Metadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.icy.IcyInfo
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.id3.UrlLinkFrame
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.songOf
import com.google.common.collect.ImmutableList
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The song the app makes of song information as hundreds of stations send it
 * (`app/src/test/resources/stream-metadata/`), through both steps the player takes: [songText], and
 * [songOf] for the station. On Robolectric for Android's own XML parser.
 */
@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class SongTextsTest {
    /** docs/playback.md, song information, and docs/data.md, history: what the rules change. */
    @Test fun theRulesReadWhatStationsSend() = assertSongs("songs-read.jsonl", atLeast = 400)

    /** Ordinary texts, and those that only look like a rule's case, are left as they are. */
    @Test fun theRulesLeaveOtherTextsAlone() = assertSongs("songs-kept.jsonl", atLeast = 300)

    private fun assertSongs(name: String, atLeast: Int) {
        val lines =
            checkNotNull(javaClass.getResourceAsStream("/stream-metadata/$name"))
                .bufferedReader()
                .useLines { lines -> lines.map { Json.parseToJsonElement(it).jsonObject }.toList() }
        assertTrue("$name holds ${lines.size} texts", lines.size >= atLeast)

        val wrong = lines.mapNotNull { line ->
            val station = line.text("station")
            val website = line.text("website")
            val song = songOf(songText(metadata(line)), station, website)
            // A song built again from its own text is the same song (docs/data.md, history).
            val again = songOf(song?.text, station, website)
            val now = song?.text.orEmpty()
            if (now == line.text("song") && again == song) null else "$now, for $line"
        }

        assertEquals(emptyList<String>(), wrong)
    }

    private fun metadata(line: JsonObject): Metadata {
        val frames =
            line["frames"]
                ?: return Metadata(
                    IcyInfo(
                        ByteArray(0),
                        line.text("title"),
                        line["url"]?.jsonPrimitive?.content,
                    ),
                )
        return Metadata(
            frames.jsonArray.map { frame ->
                val (id, description, value) = frame.jsonArray.map { it.jsonPrimitive.content }
                if (id.startsWith("W")) UrlLinkFrame(id, description, value)
                else TextInformationFrame(id, description.ifEmpty { null }, ImmutableList.of(value))
            },
        )
    }

    private fun JsonObject.text(key: String): String = getValue(key).jsonPrimitive.content
}
