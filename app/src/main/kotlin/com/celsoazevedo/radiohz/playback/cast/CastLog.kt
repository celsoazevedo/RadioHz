package com.celsoazevedo.radiohz.playback.cast

import com.celsoazevedo.radiohz.data.DebugLog

/**
 * Adds [line] to the debug log, as of Chromecasts or of what all casting shares, without the
 * addresses in it ([withoutAddresses]). While the log is off, does nothing.
 */
internal fun castLog(line: String) {
    if (DebugLog.on.value) DebugLog.add("cast: ${withoutAddresses(line)}")
}

/** Adds [line] to the debug log, as of the relay, likewise. */
internal fun relayLog(line: String) {
    if (DebugLog.on.value) DebugLog.add("relay: ${withoutAddresses(line)}")
}

/** Adds [line] to the debug log, as of DLNA devices, likewise. */
internal fun dlnaLog(line: String) {
    if (DebugLog.on.value) DebugLog.add("DLNA: ${withoutAddresses(line)}")
}

/**
 * The device as the debug log writes it: "Living Room (Chromecast)", or the name alone. One that
 * gives no name is named after its ID, which the log leaves out.
 */
internal fun CastDevice.forLog(): String {
    val known = if (id in name) "a device with no name" else name
    return if (model == null) known else "$known ($model)"
}

/**
 * [line] with only the kind of each numeric address in it, IPv4 or IPv6: the user may attach the
 * log to a public issue, and an error quotes the device's address and the phone's, and what a
 * device is sent may name the phone. A public address goes too, as a home's devices have public
 * IPv6 ones. What only looks like an address goes as one, by the pattern alone: a device can send
 * any text, and Android would look one that is no address up as a name.
 *
 * Each pattern has one fixed text to put in: with a function to choose it, Kotlin starts a matcher
 * for each address, and Android copies the whole line for each, which takes seconds for a long one.
 */
private fun withoutAddresses(line: String): String =
    line.replace(IPV4, "(IPv4 address)").replace(IPV6, "(IPv6 address)")

private val IPV4 = Regex("""(?<![\w:])\d{1,3}(?:\.\d{1,3}){3}(?!\d)""")

/**
 * With its interface, whose name has at most 15 characters, after "%", or "%25" in a web address.
 */
private val IPV6 =
    Regex(
        """(?<![\w:])(?:(?:[0-9A-Fa-f]{1,4}:){7}[0-9A-Fa-f]{1,4}|""" +
            """[0-9A-Fa-f:]*::[0-9A-Fa-f:.]*)(?:%\w{1,17})?""",
    )
