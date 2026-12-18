package com.celsoazevedo.radiohz.data.validation

/**
 * Checks a station ID (radio-browser's `stationuuid`) from the API, a backup or a media session
 * request: returns it if it is a lower-case UUID, otherwise null. Callers refuse the row or the
 * request when this is null.
 *
 * Only hexadecimal digits and hyphens can pass, so an accepted ID can never be `.` or `..` or hold
 * a `/`, `?` or `#`. Request addresses still add it with `HttpUrl.Builder.addPathSegment`, never by
 * joining strings.
 */
fun stationIdOrNull(raw: String?): String? = raw?.takeIf { STATION_ID.matches(it) }

private val STATION_ID = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")

/**
 * Whether the station ID [id] has the form the app gives a station the user adds: a random UUID
 * (`UUID.randomUUID`, version 4 of RFC 4122, variant 1). An ID of another form may be another
 * source's station: radio-browser gave its older stations time-based UUIDs (version 1), and an
 * Icecast copy has a name-based one (version 3). Radio-browser gives its newer stations random
 * UUIDs too, so the form cannot tell those from the user's.
 */
fun isOwnStationId(id: String): Boolean = OWN_STATION_ID.matches(id)

private val OWN_STATION_ID =
    Regex("[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}")
