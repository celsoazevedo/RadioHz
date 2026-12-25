package com.celsoazevedo.radiohz.playback.cast.dlna

import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Reading the answers to a search, which anyone on the network can send. */
class SsdpTest {
    private val network = listOf("192.168.1.5", "192.168.1.6").map { InetAddress.getByName(it) }

    private fun place(datagram: String) =
        parseSsdpAnswer(datagram.toByteArray()) { it in network }?.location

    @Test
    fun anAnswerGivesThePlaceHoweverItIsWritten() {
        assertEquals(
            "http://192.168.1.5:49152/desc.xml",
            place(searchAnswer("http://192.168.1.5:49152/desc.xml")).toString(),
        )
        val untidy =
            "HTTP/1.0 200\nst:urn:schemas-upnp-org:service:AVTransport:1\n" +
                "a line of nothing\nLOCATION :  http://192.168.1.5/d x.xml  "
        assertEquals("http://192.168.1.5/d%20x.xml", place(untidy).toString())
        assertEquals(
            "http://192.168.1.5/",
            place("HTTP/1.1 200 OK\r\nLocation: http://192.168.1.5").toString(),
        )
    }

    @Test
    fun aPlaceMayBeOnAnyDeviceOfTheNetwork() {
        val answer = searchAnswer("http://192.168.1.6/desc.xml").toByteArray()
        val place = parseSsdpAnswer(answer) { it in network }
        assertEquals("http://192.168.1.6/desc.xml", place?.location.toString())
        assertEquals(network[1], place?.address)
    }

    @Test
    fun aPlaceThatIsNotOnADeviceOfTheNetworkIsDropped() {
        listOf(
                "http://192.168.2.6/desc.xml",
                "http://127.0.0.1/desc.xml",
                "http://example.com/desc.xml",
                "http://192.168.1.5.example.com/desc.xml",
                "http://192.168.1.5@example.com/desc.xml",
                "http://user:word@192.168.1.5/desc.xml",
                "http://3232235781/desc.xml",
                "http://[fe80::1]/desc.xml",
                "ftp://192.168.1.5/desc.xml",
                "file:///etc/hosts",
                "content://192.168.1.5/x",
                "/desc.xml",
                "",
                "http://192.168.1.5/" + "a".repeat(3_000),
            )
            .forEach { assertNull(it, place(searchAnswer(it))) }
    }

    @Test
    fun whatIsNotARenderersAnswerIsDropped() {
        val good = "http://192.168.1.5/desc.xml"
        assertNull(place(""))
        assertNull(place("\u0000".repeat(100)))
        assertNull(place("HTTP/1.1 200 OK"))
        assertNull(place("HTTP/1.1 404 Not Found\r\nLOCATION: $good\r\n\r\n"))
        assertNull(place("NOTIFY * HTTP/1.1\r\nLOCATION: $good\r\n\r\n"))
        assertNull(place("M-SEARCH * HTTP/1.1\r\nLOCATION: $good\r\n\r\n"))
        assertNull(place(searchAnswer(good, target = "upnp:rootdevice")))
        // The headers end at the first empty line, and there is an end to them.
        assertNull(place("HTTP/1.1 200 OK\r\n\r\nLOCATION: $good\r\n"))
        assertNull(place("HTTP/1.1 200 OK\r\n" + "A: b\r\n".repeat(100) + "LOCATION: $good\r\n"))
    }

    @Test
    fun theQuestionNamesNeitherTheAppNorThePhone() {
        assertEquals(
            "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\n" +
                "MX: 2\r\nST: urn:x\r\n\r\n",
            String(ssdpQuestion("urn:x")),
        )
    }
}
