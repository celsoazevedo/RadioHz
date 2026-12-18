package com.celsoazevedo.radiohz.data.api

import com.celsoazevedo.radiohz.data.db.CountryEntity
import com.celsoazevedo.radiohz.data.db.LanguageEntity
import com.celsoazevedo.radiohz.data.db.StationEntity
import com.celsoazevedo.radiohz.data.db.StoredSource
import com.celsoazevedo.radiohz.data.model.RadioBrowserDetails
import com.celsoazevedo.radiohz.data.validation.TextCap
import com.celsoazevedo.radiohz.data.validation.cleanText
import com.celsoazevedo.radiohz.data.validation.stationIdOrNull
import com.celsoazevedo.radiohz.data.validation.webAddressOrNull
import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException
import java.util.Locale
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * A station as radio-browser sends it, limited to the stored fields (docs/data.md, stored station
 * fields); other fields are ignored. Every field is optional here, so a missing one is handled by
 * [toEntity] rather than failing the whole response. The backup file uses the same shape, so a
 * station from a backup passes the same checks as one from the network.
 */
@Serializable
internal data class ApiStation(
    val stationuuid: String? = null,
    val name: String? = null,
    val url: String? = null,
    @SerialName("url_resolved") val urlResolved: String? = null,
    val homepage: String? = null,
    val favicon: String? = null,
    val tags: String? = null,
    val countrycode: String? = null,
    val state: String? = null,
    val codec: String? = null,
    val bitrate: Int? = null,
    val hls: Int? = null,
)

/**
 * The station as stored, after the checks of docs/data.md (untidy data), or null when the row is
 * refused: its `stationuuid` is not a station ID, or it has no usable stream address at all. Text
 * is cleaned and capped; an address that fails the address checks is stored empty, so a `favicon`
 * that is empty, `null` or not `http(s)` means no logo.
 */
internal fun ApiStation.toEntity(): StationEntity? {
    val id = stationIdOrNull(stationuuid) ?: return null
    val url = address(url)
    val urlResolved = address(urlResolved)
    if (url.isEmpty() && urlResolved.isEmpty()) return null
    return StationEntity(
        id = id,
        name = cleanText(name, TextCap.StationName),
        url = url,
        urlResolved = urlResolved,
        homepage = address(homepage),
        favicon = address(favicon),
        tags = cleanText(tags?.lowercase(Locale.ROOT), TextCap.Tags),
        countryCode = countryCodeOrEmpty(countrycode),
        state = cleanText(state, TextCap.State),
        codec = cleanText(codec, TextCap.Format),
        bitrate = (bitrate ?: 0).coerceAtLeast(0),
        hls = hls == 1,
        source = StoredSource.RADIO_BROWSER,
    )
}

/** The stored station in the shape [toEntity] reads, for the backup file. */
internal fun StationEntity.toApiStation() =
    ApiStation(
        stationuuid = id,
        name = name,
        url = url,
        urlResolved = urlResolved,
        homepage = homepage,
        favicon = favicon,
        tags = tags,
        countrycode = countryCode,
        state = state,
        codec = codec,
        bitrate = bitrate,
        hls = if (hls) 1 else 0,
    )

/**
 * The fields of a station as radio-browser sends it that the app does not store, for the station's
 * details page (docs/data.md, stored station fields). Every field is optional, as in [ApiStation].
 */
@Serializable
internal data class ApiStationDetails(
    val stationuuid: String? = null,
    val language: String? = null,
    val votes: Long? = null,
    val clickcount: Long? = null,
    val lastcheckok: Int? = null,
    @SerialName("lastchecktime_iso8601") val lastCheckTime: String? = null,
    @SerialName("lastcheckoktime_iso8601") val lastCheckOkTime: String? = null,
    @SerialName("lastchangetime_iso8601") val lastChangeTime: String? = null,
    @SerialName("geo_lat") val latitude: Double? = null,
    @SerialName("geo_long") val longitude: Double? = null,
)

/**
 * The details, each checked: the languages cleaned and capped as tags are; counts that are not
 * negative and fit an [Int]; times that parse as ISO 8601; a latitude and a longitude only as a
 * pair, each within its range. A field that does not pass is left out.
 */
internal fun ApiStationDetails.toDetails(): RadioBrowserDetails {
    val north = latitude?.takeIf { it.isFinite() && it in -90.0..90.0 }
    val east = longitude?.takeIf { it.isFinite() && it in -180.0..180.0 }
    val pair = north != null && east != null
    return RadioBrowserDetails(
        languages = cleanText(language, TextCap.Tags),
        votes = count(votes),
        clicks = count(clickcount),
        lastCheckPassed =
            when (lastcheckok) {
                1 -> true
                0 -> false
                else -> null
            },
        lastCheck = time(lastCheckTime),
        lastPassedCheck = time(lastCheckOkTime),
        lastChange = time(lastChangeTime),
        latitude = north.takeIf { pair },
        longitude = east.takeIf { pair },
    )
}

private fun count(raw: Long?): Int? = raw?.takeIf { it in 0..Int.MAX_VALUE }?.toInt()

private fun time(raw: String?): Instant? =
    raw?.takeIf { it.length <= MAX_TIME_LENGTH }
        ?.let {
            try {
                OffsetDateTime.parse(it).toInstant()
            } catch (_: DateTimeParseException) {
                null
            }
        }

/** Longer than any ISO 8601 time radio-browser sends: "2026-12-13T18:32:05Z" has 20 characters. */
private const val MAX_TIME_LENGTH = 40

/** One entry of radio-browser's language list. */
@Serializable
internal data class ApiLanguage(
    val name: String? = null,
    @SerialName("iso_639") val iso639: String? = null,
    val stationcount: Int? = null,
)

/**
 * The languages to store (docs/data.md, reference lists): entries with an ISO 639 code, one per
 * code, the one with the most stations; its name, in lower case, is what queries send.
 */
internal fun List<ApiLanguage>.toEntities(): List<LanguageEntity> = mapNotNull { language ->
    val code = language.iso639?.trim()?.takeIf { LANGUAGE_CODE.matches(it) }?.lowercase(Locale.ROOT)
    val name = cleanText(language.name?.lowercase(Locale.ROOT), TextCap.Language)
    if (code == null || name.isEmpty()) null else Triple(code, name, language.stationcount ?: 0)
}
    .groupBy { it.first }
    .map { (code, entries) -> LanguageEntity(code, entries.maxBy { it.third }.second) }

/** One entry of radio-browser's country list. */
@Serializable internal data class ApiCountry(@SerialName("iso_3166_1") val code: String? = null)

/**
 * The countries to store (docs/data.md, reference lists), in radio-browser's order, most stations
 * first: entries with an ISO 3166-1 code, each code once, where it first comes.
 */
@JvmName("countryEntities")
internal fun List<ApiCountry>.toEntities(): List<CountryEntity> = map {
    countryCodeOrEmpty(it.code)
}
    .filter { it.isNotEmpty() }
    .distinct()
    .map(::CountryEntity)

/**
 * An ISO 3166-1 alpha-2 code in upper case, or empty when [raw] is not one. Used for every country
 * code that enters the app. The letters are checked before their case changes, since some letters
 * outside ASCII change case into ASCII ones.
 */
internal fun countryCodeOrEmpty(raw: String?): String =
    raw?.trim()?.takeIf { COUNTRY_CODE.matches(it) }?.uppercase(Locale.ROOT).orEmpty()

private fun address(raw: String?): String = webAddressOrNull(raw)?.toString().orEmpty()

private val COUNTRY_CODE = Regex("[A-Za-z]{2}")

/** ISO 639-1 codes have two letters, ISO 639-2 and 639-3 codes three. */
private val LANGUAGE_CODE = Regex("[A-Za-z]{2,3}")
