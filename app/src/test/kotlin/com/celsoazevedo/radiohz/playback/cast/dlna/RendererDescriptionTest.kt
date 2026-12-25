package com.celsoazevedo.radiohz.playback.cast.dlna

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.playback.cast.CastKind
import java.net.InetAddress
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Reading devices' descriptions, untidy ones and hostile ones. */
@RunWith(AndroidJUnit4::class)
class RendererDescriptionTest {
    private val address = InetAddress.getByAddress(byteArrayOf(192.toByte(), 168.toByte(), 1, 5))
    private val location = "http://192.168.1.5:80/upnp/desc.xml".toHttpUrl()

    private fun read(xml: String) = read(xml.toByteArray())

    private fun read(xml: ByteArray) = parseRenderer(xml, location, address)

    private fun service(name: String, control: String, version: Int = 1) =
        "<service><serviceType>urn:schemas-upnp-org:service:$name:$version</serviceType>" +
            "<controlURL>$control</controlURL></service>"

    private fun device(
        inside: String = service("AVTransport", "/c"),
        name: String = "Kitchen",
        type: String = "MediaRenderer:1",
        more: String = "",
    ) =
        "<device><deviceType>urn:schemas-upnp-org:device:$type</deviceType>" +
            "<friendlyName>$name</friendlyName><UDN>uuid:$name</UDN>" +
            "<serviceList>$inside</serviceList>$more</device>"

    private fun control(xml: String) = read(xml)?.transport?.control?.toString()

    @Test
    fun aRendererIsReadWithItsServices() {
        val renderer =
            checkNotNull(
                read(
                    "<root>" +
                        device(
                            service("AVTransport", "/a", version = 3) +
                                service("RenderingControl", "r") +
                                service("Unheard-of", "/x"),
                            more = "<modelName> TV  9 </modelName>",
                        ) +
                        "</root>",
                ),
            )
        assertEquals("Kitchen", renderer.device.name)
        assertEquals("TV 9", renderer.device.model)
        assertEquals("uuid:Kitchen", renderer.device.id)
        assertEquals(CastKind.Dlna, renderer.device.kind)
        assertEquals("urn:schemas-upnp-org:service:AVTransport:3", renderer.transport.type)
        assertEquals("http://192.168.1.5/upnp/r", renderer.rendering?.control.toString())
        assertNull(renderer.connections)
    }

    @Test
    fun aNestedRendererHasItsOwnServicesAndTheRoomsName() {
        val nested = device(service("AVTransport", "/MediaRenderer/c"), name = "Renderer")
        val xml =
            "<root>" +
                device(
                    inside = service("ZoneGroup", "/z"),
                    name = "192.168.1.5 - Speaker",
                    type = "ZonePlayer:1",
                    more =
                        "<manufacturer>Sonos, Inc.</manufacturer><roomName>Bathroom</roomName>" +
                            "<deviceList>$nested</deviceList>",
                ) +
                "</root>"
        val renderer = checkNotNull(read(xml))
        assertEquals("Bathroom", renderer.device.name)
        assertEquals("uuid:Renderer", renderer.device.id)
        assertTrue(renderer.sonos)
    }

    @Test
    fun relativeAddressesAreReadFromTheirBase() {
        fun at(base: String, control: String) =
            control("<root>$base${device(service("AVTransport", control))}</root>")
        assertEquals("http://192.168.1.5/upnp/c", at("", "c"))
        assertEquals("http://192.168.1.5/c", at("", "/c"))
        assertEquals("http://192.168.1.5:8080/c", at("", "http://192.168.1.5:8080/c"))
        val base = "<URLBase>http://192.168.1.5:9000/x/</URLBase>"
        assertEquals("http://192.168.1.5:9000/x/c", at(base, "c"))
        // A base that is wrong is not used.
        assertEquals("http://192.168.1.5/c", at("<URLBase>http://10.0.0.1/</URLBase>", "/c"))
        assertEquals("http://192.168.1.5/c", at("<URLBase></URLBase>", "/c"))
    }

    @Test
    fun aServiceOnAnotherHostIsNotUsed() {
        listOf(
                "http://192.168.1.1/admin?reboot",
                "http://example.com/",
                "//example.com/c",
                "http://a@192.168.1.5/c",
                "file:///c",
                "",
            )
            .forEach { assertNull(it, read("<root>${device(service("AVTransport", it))}</root>")) }
        val volumeElsewhere =
            service("AVTransport", "/c") + service("RenderingControl", "http://192.168.1.1/")
        assertNull(checkNotNull(read("<root>${device(volumeElsewhere)}</root>")).rendering)
    }

    @Test
    fun untidyXmlIsRead() {
        val good = "<root>${device()}</root>"
        val marked = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + good.toByteArray()
        assertNotNull(read(marked))
        assertNotNull(read("\r\n  <?xml version=\"1.0\"?>\n$good\u0000\u0000 rubbish </root> <"))
        assertNotNull(read(good.toByteArray(Charsets.UTF_16)))
        val prefixed = good.replace("<device>", "<d:device>").replace("</device>", "</d:device>")
        assertNotNull(read(prefixed))
        val name = read("<root>${device(name = "Bang & Olufsen &amp; Co")}</root>")?.device?.name
        assertEquals("Bang & Olufsen & Co", name)
        val latin =
            "<?xml version=\"1.0\" encoding=\"ISO-8859-1\"?><root>${device(name = "Küche")}</root>"
        assertEquals("Küche", read(latin.toByteArray(Charsets.ISO_8859_1))?.device?.name)
    }

    @Test
    fun hostileXmlIsRefused() {
        val doubling =
            "<!DOCTYPE r [<!ENTITY a \"aaaaaaaaaa\"><!ENTITY b \"&a;&a;&a;&a;&a;&a;&a;&a;\">" +
                "<!ENTITY c \"&b;&b;&b;&b;&b;&b;&b;&b;\">]>"
        assertNull(read("$doubling<root>${device(name = "&c;")}</root>"))
        val file = "<!DocType r [<!ENTITY f SYSTEM \"file:///etc/hosts\">]>"
        assertNull(read("$file<root>${device(name = "&f;")}</root>"))
        assertNull(read((file + "<root>${device()}</root>").toByteArray(Charsets.UTF_16)))
        assertNull(read("<root>" + "<a>".repeat(40) + device() + "</a>".repeat(40) + "</root>"))
        assertNull(read("<root>" + "<a/>".repeat(10_000) + device() + "</root>"))
        assertNull(read("<root>" + device().dropLast(40)))
        assertNull(read(""))
        assertNull(read("not XML"))
        assertNull(read(ByteArray(1_000) { it.toByte() }))
    }

    @Test
    fun namesAreCleanedAndShort() {
        fun name(raw: String) = checkNotNull(read("<root>${device(name = raw)}</root>")).device.name
        assertEquals("TV gnp.exe", name("TV&#x202E; gnp.exe\u200B"))
        assertEquals(60, name("a".repeat(5_000)).length)
        // Nothing to show: the address it has.
        assertEquals("192.168.1.5", name("&#x200B;"))
        assertNotNull(read("<root>${device(name = "x\ny")}</root>"))
    }

    @Test
    fun aServicesTypeIsOneOfUpnpsOwnSinceItIsSentBack() {
        val type = "urn:schemas-upnp-org:service:AVTransport:1"
        val broken = "<root>${device()}</root>".replace(type, "$type&#13;&#10;X-Header: 1")
        assertNull(read(broken))
    }

    @Test
    fun theVolumesStepsAreRead() {
        fun range(least: String, most: String) =
            parseVolumeRange(
                ("<scpd><serviceStateTable><stateVariable><name>Volume</name>" +
                        "<allowedValueRange><minimum>$least</minimum><maximum>$most</maximum>" +
                        "</allowedValueRange></stateVariable></serviceStateTable></scpd>")
                    .toByteArray(),
            )
        assertEquals(0..50, range("0", "50"))
        assertNull(range("0", "0"))
        assertNull(range("5", "-5"))
        assertNull(range("0", "99999999999"))
        assertNull(range("0", "9999999"))
        assertNull(parseVolumeRange("<scpd/>".toByteArray()))
    }
}
