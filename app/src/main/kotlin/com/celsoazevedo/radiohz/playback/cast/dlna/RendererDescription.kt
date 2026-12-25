package com.celsoazevedo.radiohz.playback.cast.dlna

import com.celsoazevedo.radiohz.data.validation.MAX_ADDRESS_LENGTH
import com.celsoazevedo.radiohz.data.validation.webAddressOrNull
import com.celsoazevedo.radiohz.playback.cast.CastDevice
import com.celsoazevedo.radiohz.playback.cast.CastKind
import com.celsoazevedo.radiohz.playback.cast.castDeviceText
import java.net.InetAddress
import okhttp3.HttpUrl

/** One of a device's services: its type, with its version, and where it takes actions. */
internal class RendererService(
    val type: String,
    val control: HttpUrl,
    /** Where it describes itself, when it says. */
    val description: HttpUrl?,
)

/** A media renderer, as it describes itself. */
internal class Renderer(
    val device: CastDevice,
    /** Whether it is one of Sonos's, which take a radio station's address in a way of their own. */
    val sonos: Boolean,
    val transport: RendererService,
    /** Its volume, when it has one. */
    val rendering: RendererService?,
    /** What it can play, when it says. */
    val connections: RendererService?,
)

/**
 * The renderer that [xml] describes, read from [location] on the device at [address], or null when
 * there is none with a service to play on. The device itself, or one nested in it, may be the
 * renderer: in a Sonos player it is nested. Every address must be on [address] ([onDevice]): a
 * service elsewhere is left out.
 */
internal fun parseRenderer(xml: ByteArray, location: HttpUrl, address: InetAddress): Renderer? {
    val root = parseDeviceXml(xml) ?: return null
    // Older descriptions give the address theirs are relative to, at times a wrong one.
    val base = onDevice(root.child("URLBase")?.text, location, address) ?: location
    val devices = root.all().filter { it.name == "device" }.toList()
    val (device, transport) =
        devices
            .sortedByDescending { ":MediaRenderer:" in it.child("deviceType")?.text.orEmpty() }
            .firstNotNullOfOrNull { device ->
                device.service("AVTransport", base, address)?.let { device to it }
            } ?: return null
    val outer = devices.first()
    fun text(name: String) =
        castDeviceText(device.child(name)?.text) ?: castDeviceText(outer.child(name)?.text)
    val model = text("modelName") ?: text("manufacturer")
    return Renderer(
        device =
            CastDevice(
                id = lastingId(device.child("UDN")?.text) ?: location.toString(),
                // Sonos puts the room, the name its owner knows it by, in a field of its own.
                name = text("roomName") ?: text("friendlyName") ?: model ?: location.host,
                model = model,
                kind = CastKind.Dlna,
            ),
        sonos = text("manufacturer").orEmpty().startsWith("Sonos", ignoreCase = true),
        transport = transport,
        rendering = device.service("RenderingControl", base, address),
        connections = device.service("ConnectionManager", base, address),
    )
}

private fun XmlNode.service(name: String, base: HttpUrl, address: InetAddress): RendererService? =
    child("serviceList")?.children?.firstNotNullOfOrNull { service ->
        val type = service.child("serviceType")?.text.orEmpty()
        val control = onDevice(service.child("controlURL")?.text, base, address)
        if (control == null || !SERVICE.matches(type) || type.split(':')[3] != name) null
        else {
            val description = onDevice(service.child("SCPDURL")?.text, base, address)
            RendererService(type, control, description)
        }
    }

/** The types the app speaks to, and so all it ever puts back into a request. */
private val SERVICE = Regex("urn:schemas-upnp-org:service:[A-Za-z]{1,32}:[0-9]{1,2}")

/**
 * [raw], from the base of [base] when it is relative, if it is a web address on the device that
 * answered at [address], as numbers; null otherwise. So no device can send the phone to another.
 */
internal fun onDevice(raw: String?, base: HttpUrl?, address: InetAddress): HttpUrl? {
    if (raw.isNullOrBlank() || raw.length > MAX_ADDRESS_LENGTH) return null
    val url = if (base == null) webAddressOrNull(raw) else base.resolve(raw.trim())
    return url?.takeIf {
        it.host == address.hostAddress && it.username.isEmpty() && it.password.isEmpty()
    }
}

private fun lastingId(raw: String?): String? = raw?.takeIf { ID.matches(it) }

/** A device's lasting ID: `uuid:` and a UUID by the rules, and nearly anything in fact. */
private val ID = Regex("uuid:[!-~]{1,100}")

/** The steps of a device's volume, from its service's description [xml]; null when it has none. */
internal fun parseVolumeRange(xml: ByteArray): IntRange? {
    val variable =
        parseDeviceXml(xml)?.all()?.find {
            it.name == "stateVariable" && it.child("name")?.text == "Volume"
        }
    val range = variable?.child("allowedValueRange") ?: return null
    val least = range.child("minimum")?.text?.toIntOrNull() ?: 0
    val most = range.child("maximum")?.text?.toIntOrNull() ?: return null
    return (least..most).takeIf { least >= 0 && most in least + 1..MOST_VOLUME }
}

/** The type of a volume is a 16-bit number. */
private const val MOST_VOLUME = 65_535
