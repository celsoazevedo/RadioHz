package com.celsoazevedo.radiohz.data.validation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The address check for untrusted data (docs/quality.md, network). */
class WebAddressTest {
    @Test
    fun acceptsHttpAndHttpsAddresses() {
        val cases =
            mapOf(
                "https://stream.example.org/live.mp3" to "https://stream.example.org/live.mp3",
                "http://ice1.example.com:8000/;stream.mp3" to
                    "http://ice1.example.com:8000/;stream.mp3",
                "  HTTPS://Example.ORG/Logo.png  " to "https://example.org/Logo.png",
                "http://bücher.example/radio" to "http://xn--bcher-kva.example/radio",
                // Characters that are unsafe to show are percent-encoded, never kept as they are.
                "http://example.org/\u202Egpj.exe" to "http://example.org/%E2%80%AEgpj.exe",
            )
        for ((raw, expected) in cases) {
            assertEquals(raw, expected, webAddressOrNull(raw)?.toString())
        }
    }

    @Test
    fun refusesWhatIsNotAnHttpOrHttpsAddressWithAHost() {
        for (raw in
            listOf(
                null,
                "",
                "   ",
                "null",
                "example.org/stream",
                "//example.org/stream",
                "/stream.mp3",
                "file:///sdcard/x.mp3",
                "content://media/external/audio/1",
                "ftp://example.org/x",
                "rtsp://example.org/live",
                "javascript:alert(1)",
                "data:audio/mp3;base64,AAAA",
                "http://",
                "http://exa mple.org/",
                "http://example.org:0/",
                "http://example.org:65536/",
                "http://[fe80::1%25en0]/",
                "http://exa\u0000mple.org/",
            )) {
            assertNull(raw, webAddressOrNull(raw))
        }
    }

    @Test
    fun capsTheLength() {
        val base = "https://example.org/"
        val atCap = base + "a".repeat(MAX_ADDRESS_LENGTH - base.length)
        assertEquals(atCap, webAddressOrNull(atCap)?.toString())
        assertNull(webAddressOrNull(atCap + "a"))
        // The cap also holds for the stored, canonical form: a space becomes three characters.
        val spaces = base + " ".repeat(700) + "x"
        assertNull(webAddressOrNull(spaces))
        assertNull(webAddressOrNull("https://example.org/" + "a".repeat(1_000_000)))
    }

    /** What the app stores: the canonical form, or empty for none, never null. */
    @Test
    fun webAddressIsTheCanonicalFormOrEmpty() {
        assertEquals("https://example.org/Logo.png", webAddress("  HTTPS://Example.ORG/Logo.png  "))
        for (raw in listOf(null, "", "example.org/stream", "file:///sdcard/x.mp3")) {
            assertEquals("$raw", "", webAddress(raw))
        }
    }
}
