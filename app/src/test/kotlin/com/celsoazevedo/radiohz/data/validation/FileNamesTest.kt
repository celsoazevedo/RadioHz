package com.celsoazevedo.radiohz.data.validation

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Recording file names (docs/playback.md, file name). */
class FileNamesTest {
    private val start = LocalDateTime.of(2026, 12, 6, 21, 14)

    @Test
    fun followsTheDocumentedForm() {
        assertEquals(
            "20261206-2114_KEXP_90.3_FM.aac",
            recordingFileName(start, "KEXP 90.3 FM", "aac"),
        )
        assertEquals(
            "20260105-0907_Antena_1.mp3",
            recordingFileName(LocalDateTime.of(2026, 1, 5, 9, 7), "  Antena   1 ", "mp3"),
        )
    }

    @Test
    fun removesUnsafeControlAndDirectionCharacters() {
        val cases =
            mapOf(
                // A right-to-left override would show "..._Radiogpj.exe.aac" as ending in ".exe".
                "Radio\u202Egpj.exe" to "20261206-2114_Radiogpj.exe.aac",
                "AC/DC: <Best> \"Hits\" | 100% *?\\" to "20261206-2114_ACDC_Best_Hits_100%.aac",
                "../../etc/passwd" to "20261206-2114_....etcpasswd.aac",
                "Rock\u0000\u0007\tFM\n" to "20261206-2114_Rock_FM.aac",
                "\u2066Jazz\u2069\u200F" to "20261206-2114_Jazz.aac",
                "Rádio Comercial 🎵" to "20261206-2114_Rádio_Comercial_🎵.aac",
            )
        for ((name, expected) in cases) {
            assertEquals(name, expected, recordingFileName(start, name, "aac"))
        }
    }

    /**
     * The time always comes first and the extension last, so no station name can make a hidden
     * file, a path, a name Windows reserves for a device, or one ending in a dot or a space.
     */
    @Test
    fun theTimeAndTheExtensionFrameEveryName() {
        val cases =
            mapOf(
                "." to "20261206-2114_..aac",
                ".." to "20261206-2114_...aac",
                ".hidden" to "20261206-2114_.hidden.aac",
                "CON" to "20261206-2114_CON.aac",
                "NUL.txt" to "20261206-2114_NUL.txt.aac",
                "com1" to "20261206-2114_com1.aac",
                "Radio. . " to "20261206-2114_Radio._..aac",
                "a\\..\\b" to "20261206-2114_a..b.aac",
            )
        for ((name, expected) in cases) {
            assertEquals(name, expected, recordingFileName(start, name, "aac"))
        }
    }

    /**
     * Characters that only hide are removed, as from any text, so no name ends in an invisible
     * character; at most 8 marks follow one letter, even with an unsafe character between them.
     */
    @Test
    fun removesCharactersThatOnlyHideAndExtraMarks() {
        val mark = "\u0301"
        val cases =
            mapOf(
                "Radio\u200B\uFEFF\u2060\uDB40\uDC41 FM\u200B" to "20261206-2114_Radio_FM.aac",
                "x" + mark.repeat(10) + "/" + mark.repeat(10) to
                    "20261206-2114_x" + mark.repeat(8) + ".aac",
            )
        for ((name, expected) in cases) {
            assertEquals(name, expected, recordingFileName(start, name, "aac"))
        }
    }

    /** The name is in Unicode's composed form (NFC), even where a removed character stood. */
    @Test
    fun theNameIsInComposedForm() {
        val cases =
            mapOf(
                "Ra\u0301dio" to "20261206-2114_R\u00E1dio.aac",
                "Cafe\u200B\u0301" to "20261206-2114_Caf\u00E9.aac",
                "Cafe/\u0301" to "20261206-2114_Caf\u00E9.aac",
            )
        for ((name, expected) in cases) {
            assertEquals(name, expected, recordingFileName(start, name, "aac"))
        }
    }

    @Test
    fun aNameThatShowsNothingLeavesTheTimeAlone() {
        for (name in listOf("\u200B\u3164", "\u0301\u0302 \u200D", "\uDB40\uDC41")) {
            assertEquals("20261206-2114.mp3", recordingFileName(start, name, "mp3"))
        }
    }

    @Test
    fun aNameWithNothingUsableLeavesTheTimeAlone() {
        for (name in listOf("", "   ", "\u202E/:*?", "\u0000")) {
            assertEquals("20261206-2114.mp3", recordingFileName(start, name, "mp3"))
        }
    }

    @Test
    fun theWholeNameStaysWithinTheByteLimit() {
        val names =
            listOf(
                "a".repeat(1000),
                "é".repeat(1000), // two bytes each
                "日本".repeat(500), // three bytes each
                "🎵".repeat(500), // four bytes each
                "e\u0301".repeat(500), // a letter and a combining accent
                "👩\u200D💻".repeat(100), // emoji joined sequences
                "a b ".repeat(500),
            )
        for (name in names) {
            val fileName = recordingFileName(start, name, "aac")
            val bytes = fileName.toByteArray(Charsets.UTF_8).size
            assertTrue("$bytes bytes: $fileName", bytes <= MAX_FILE_NAME_BYTES)
            assertTrue(fileName, fileName.endsWith(".aac") && !fileName.endsWith("_.aac"))
            // Nothing is split: the name survives a round trip through UTF-8 unchanged.
            assertEquals(fileName, String(fileName.toByteArray(Charsets.UTF_8), Charsets.UTF_8))
        }
        // The budget is used: a long ASCII name fills it exactly.
        assertEquals(
            MAX_FILE_NAME_BYTES,
            recordingFileName(start, "a".repeat(1000), "aac").length,
        )
    }

    @Test
    fun aCombiningAccentAtTheLimitIsDroppedWithItsLetter() {
        // 235 bytes less "20261206-2114_" (14) and ".aac" (4) leaves 217 for the name.
        val name = "a".repeat(216) + "e\u0301"
        assertEquals(
            "20261206-2114_" + "a".repeat(216) + ".aac",
            recordingFileName(start, name, "aac"),
        )
    }
}
