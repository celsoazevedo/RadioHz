package com.celsoazevedo.radiohz.playback.cast.dlna

import java.io.IOException
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.time.Duration
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** The device refused an action, with UPnP's [error] number when it gave one. */
internal class RefusedException(val error: Int?) : IOException("Refused, ${errorForLog(error)}")

/** The [error] number of a refusal as the debug log writes it. */
internal fun errorForLog(error: Int?): String =
    if (error == null) "no error number" else "error $error"

/** What a renderer does, in UPnP's terms. */
internal enum class Transport {
    Playing,

    /** Connecting or buffering. */
    Moving,
    Paused,
    Stopped,

    /** Stopped, with nothing to play: its player is closed, or was never given anything. */
    Empty,

    /** A state of the maker's own, which says nothing. */
    Unknown;

    val isStopped
        get() = this == Stopped || this == Empty
}

/** What a renderer does, and whether it says that something went wrong. */
internal class TransportStatus(val transport: Transport, val error: Boolean)

/**
 * The actions of [renderer] that the app uses, each one request over [client], which fails with
 * [RefusedException] when the device refuses it. [quick] is how long a question may take, [slow] an
 * order: a television may fetch the stream before it answers.
 */
internal class RendererControl(
    private val client: LocalClient,
    private val renderer: Renderer,
    private val quick: Duration,
    private val slow: Duration,
) {
    /** The volume's steps, read when first needed. */
    private var volumes: IntRange? = null

    suspend fun setAddress(offer: Offer) {
        act(
            renderer.transport,
            "SetAVTransportURI",
            slow,
            "CurrentURI" to offer.url,
            "CurrentURIMetaData" to offer.metadata,
        )
    }

    suspend fun play() {
        act(renderer.transport, "Play", slow, "Speed" to "1")
    }

    suspend fun pause() {
        act(renderer.transport, "Pause", slow)
    }

    suspend fun stop() {
        act(renderer.transport, "Stop", slow)
    }

    suspend fun status(): TransportStatus {
        val answer = act(renderer.transport, "GetTransportInfo", quick)
        val state =
            answer?.find("CurrentTransportState")?.text ?: throw IOException("No state given")
        val status = answer.find("CurrentTransportStatus")?.text.orEmpty()
        return TransportStatus(transportOf(state), "ERROR" in status.uppercase())
    }

    /** The address the device says it plays or would play; empty when it has none. */
    suspend fun address(): String =
        act(renderer.transport, "GetMediaInfo", quick)?.find("CurrentURI")?.text.orEmpty()

    /** What the device says it can play; empty when it does not say. */
    suspend fun formats(): List<PlayableFormat> {
        val service = renderer.connections ?: return emptyList()
        val answer = act(service, "GetProtocolInfo", quick, instance = false)
        return parseFormats(answer?.find("Sink")?.text.orEmpty())
    }

    /** The volume, from 0 to 1; null when the device has none to change. */
    suspend fun volume(): Float? {
        val service = renderer.rendering ?: return null
        val now =
            act(service, "GetVolume", quick, "Channel" to "Master")
                ?.find("CurrentVolume")
                ?.text
                ?.toIntOrNull() ?: return null
        val steps = steps(service)
        return ((now - steps.first).toFloat() / (steps.last - steps.first)).coerceIn(0f, 1f)
    }

    /** Sets the volume to [level], from 0 to 1, where the device had [before]. */
    suspend fun setVolume(level: Float, before: Float?) {
        val service = renderer.rendering ?: return
        val step = volumeStep(level, before, steps(service))
        act(service, "SetVolume", slow, "Channel" to "Master", "DesiredVolume" to "$step")
    }

    private suspend fun steps(service: RendererService): IntRange =
        volumes ?: (describedSteps(service) ?: DEFAULT_STEPS).also { volumes = it }

    private suspend fun describedSteps(service: RendererService): IntRange? {
        val request = Request.Builder().url(service.description ?: return null).build()
        return try {
            val answer = client.send(request, MAX_DESCRIPTION, quick)
            if (answer.code == 200) parseVolumeRange(answer.body) else null
        } catch (_: IOException) {
            // Most devices have the usual steps.
            null
        }
    }

    /** Has the device do [action], and returns its answer, or null when it cannot be read. */
    private suspend fun act(
        service: RendererService,
        action: String,
        patience: Duration,
        vararg values: Pair<String, String>,
        instance: Boolean = true,
    ): XmlNode? {
        val all = if (instance) listOf("InstanceID" to "0") + values else values.toList()
        val request =
            Request.Builder()
                .url(service.control)
                // Some devices take the header only with its quotes.
                .header("SOAPACTION", "\"${service.type}#$action\"")
                .post(soapRequest(service.type, action, all).toRequestBody(SOAP))
                .build()
        val answer = client.send(request, MAX_ANSWER, patience)
        val xml = parseDeviceXml(answer.body)
        // An error comes with a status of 500, and from some with one of 200.
        val error = xml?.find("errorCode")?.text?.toIntOrNull()
        if (answer.code !in 200..299 || error != null || xml?.find("Fault") != null) {
            throw RefusedException(error)
        }
        return xml
    }

    private companion object {
        val SOAP = "text/xml; charset=\"utf-8\"".toMediaType()

        /** A list of formats runs to tens of kilobytes. */
        const val MAX_ANSWER = 128L * 1024
        val DEFAULT_STEPS = 0..100
    }
}

/** The request for [action] of a service of type [type], with [values] by name, in order. */
internal fun soapRequest(
    type: String,
    action: String,
    values: List<Pair<String, String>>,
): ByteArray {
    val inside = values.joinToString("") { (name, value) -> "<$name>${xmlText(value)}</$name>" }
    return ("<?xml version=\"1.0\" encoding=\"utf-8\"?>" +
            "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" " +
            "s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body>" +
            "<u:$action xmlns:u=\"$type\">$inside</u:$action></s:Body></s:Envelope>")
        .toByteArray()
}

/** [state] as a device writes it: makers add their own, as LG's `LG_TRANSITIONING`. */
internal fun transportOf(state: String): Transport {
    val name = state.uppercase()
    return when {
        "TRANSITION" in name || "BUFFERING" in name -> Transport.Moving
        name == "PLAYING" -> Transport.Playing
        name.startsWith("PAUSED") -> Transport.Paused
        name == "STOPPED" -> Transport.Stopped
        name == "NO_MEDIA_PRESENT" -> Transport.Empty
        else -> Transport.Unknown
    }
}

/**
 * [level], from 0 to 1, as one of [steps]. A change too small for the device's steps, from
 * [before], moves by one, or its volume could never be changed by the phone's buttons.
 */
internal fun volumeStep(level: Float, before: Float?, steps: IntRange): Int {
    val size = steps.last - steps.first
    val near = steps.first + (level * size).roundToInt()
    if (before == null || abs(level - before) < 0.001f) return near.coerceIn(steps)
    val was = steps.first + (before * size).roundToInt()
    val moved = if (near != was) near else if (level > before) was + 1 else was - 1
    return moved.coerceIn(steps)
}
