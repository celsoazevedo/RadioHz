package com.celsoazevedo.radiohz.data.validation

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** The longest web address the app accepts, in characters, before and after parsing. */
const val MAX_ADDRESS_LENGTH = 2000

/**
 * Checks one untrusted web address (a stream, playlist entry, logo, website or anything from a
 * backup): it must parse, be `http` or `https`, have a host, and be at most [MAX_ADDRESS_LENGTH]
 * characters. Returns the parsed address, or null if any check fails.
 *
 * The result is an [HttpUrl], which by construction has only those two schemes and always a host,
 * and is what OkHttp requests take, so callers pass the checked address on, not the raw string.
 * Store its `toString()`, the canonical form. Whether the host may be contacted is decided later,
 * at connection time, by the HTTP client factory.
 */
fun webAddressOrNull(raw: String?): HttpUrl? {
    if (raw == null || raw.length > MAX_ADDRESS_LENGTH) return null
    val url = raw.trim().toHttpUrlOrNull() ?: return null
    return url.takeIf { it.host.isNotEmpty() && it.toString().length <= MAX_ADDRESS_LENGTH }
}

/**
 * [raw] as a web address in its canonical form, as the app stores it, or empty when it is not one.
 */
fun webAddress(raw: String?): String = webAddressOrNull(raw)?.toString().orEmpty()
