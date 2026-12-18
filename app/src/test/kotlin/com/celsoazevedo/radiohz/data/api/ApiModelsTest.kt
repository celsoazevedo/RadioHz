package com.celsoazevedo.radiohz.data.api

import com.celsoazevedo.radiohz.data.db.CountryEntity
import com.celsoazevedo.radiohz.data.db.LanguageEntity
import com.celsoazevedo.radiohz.data.model.RadioBrowserDetails
import com.celsoazevedo.radiohz.data.savedResponse
import com.celsoazevedo.radiohz.data.validation.MAX_ADDRESS_LENGTH
import com.celsoazevedo.radiohz.data.validation.TextCap
import com.celsoazevedo.radiohz.data.validation.cleanText
import java.time.Instant
import java.util.Locale
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * docs/data.md, untidy data and station IDs: what is stored from each station radio-browser sends.
 */
class ApiModelsTest {
    private val valid =
        ApiStation(
            stationuuid = "d1a54d2e-623e-4970-ab11-35f7b56c5ec3",
            name = "Classic Vinyl HD",
            url = "https://icecast.walmradio.com:8443/classic",
            urlResolved = "https://icecast.walmradio.com:8443/classic",
            homepage = "https://walmradio.com/classic",
            favicon = "https://icecast.walmradio.com:8443/classic.jpg",
            tags = "jazz,swing",
            countrycode = "US",
            state = "New York",
            codec = "MP3",
            bitrate = 320,
            hls = 0,
        )

    @Test
    fun aSavedPageParsesWithFieldsTheAppDoesNotKnow() {
        val stations = decode("stations-country-gb-popular-p1.json")

        assertEquals(50, stations.size)
        assertEquals(50, stations.mapNotNull(ApiStation::toEntity).size)
    }

    /** Broken stations, empty `url_resolved` and `codec`, and a `favicon` of `null` (saved). */
    @Test
    fun untidyStationsFromTheDirectoryAreKept() {
        val entities = decode("stations-random-100-with-broken.json").mapNotNull { it.toEntity() }

        assertEquals(100, entities.size)
        assertTrue(entities.any { it.urlResolved.isEmpty() && it.url.isNotEmpty() })
        assertTrue(entities.none { it.favicon == "null" })
    }

    @Test
    fun theStoredFieldsAreTakenAsSent() {
        val entity = valid.toEntity()!!

        assertEquals("d1a54d2e-623e-4970-ab11-35f7b56c5ec3", entity.id)
        assertEquals("Classic Vinyl HD", entity.name)
        assertEquals("https://icecast.walmradio.com:8443/classic", entity.url)
        assertEquals("https://icecast.walmradio.com:8443/classic", entity.urlResolved)
        assertEquals("https://walmradio.com/classic", entity.homepage)
        assertEquals("https://icecast.walmradio.com:8443/classic.jpg", entity.favicon)
        assertEquals("jazz,swing", entity.tags)
        assertEquals("US", entity.countryCode)
        assertEquals("New York", entity.state)
        assertEquals("MP3", entity.codec)
        assertEquals(320, entity.bitrate)
        assertFalse(entity.hls)
        assertTrue(valid.copy(hls = 1).toEntity()!!.hls)
    }

    @Test
    fun aRowWhoseIdIsNotAStationIdIsRefused() {
        for (id in listOf(null, "", "../vote/960e57c5", "D1A54D2E-623E-4970-AB11-35F7B56C5EC3")) {
            assertNull(id, valid.copy(stationuuid = id).toEntity())
        }
    }

    @Test
    fun aRowWithNoUsableStreamAddressIsRefused() {
        assertNull(valid.copy(url = "", urlResolved = "").toEntity())
        assertNull(valid.copy(url = "rtsp://stream.example", urlResolved = null).toEntity())
    }

    @Test
    fun anEmptyResolvedAddressIsKeptEmptySoThePlainOneIsUsed() {
        val entity = valid.copy(urlResolved = "").toEntity()!!

        assertEquals("", entity.urlResolved)
        assertEquals("https://icecast.walmradio.com:8443/classic", entity.url)
    }

    @Test
    fun aLogoAddressThatIsEmptyNullOrNotHttpMeansNoLogo() {
        for (favicon in
            listOf("", "null", "ftp://logo.example/a.png", "data:image/png;base64,AA")) {
            assertEquals(favicon, "", valid.copy(favicon = favicon).toEntity()!!.favicon)
        }
        assertEquals(
            "http://logo.example/a.png",
            valid.copy(favicon = "http://logo.example/a.png").toEntity()!!.favicon,
        )
    }

    @Test
    fun addressesLongerThanTheCapAreDropped() {
        val long = "https://example.com/" + "a".repeat(MAX_ADDRESS_LENGTH)

        val entity = valid.copy(homepage = long, favicon = long, url = long).toEntity()!!

        assertEquals("", entity.homepage)
        assertEquals("", entity.favicon)
        assertEquals("", entity.url)
    }

    @Test
    fun textHasControlAndDirectionCharactersRemovedAndSpaceCollapsed() {
        val entity =
            valid
                .copy(name = "  Radio\u202E\u0000  One\t\nFM ", state = "\u2066Lisboa\u2069")
                .toEntity()!!

        assertEquals("Radio One FM", entity.name)
        assertEquals("Lisboa", entity.state)
    }

    /** A name that shows nothing is stored empty, as a station sent with no name is. */
    @Test
    fun aNameWithNothingVisibleIsStoredEmpty() {
        for (name in
            listOf("\u200B\u2060", "\u3164\u3164", "\uDB40\uDC41\uDB40\uDC42", "\u0301\u200D")) {
            assertEquals("", valid.copy(name = name).toEntity()!!.name)
        }
    }

    /**
     * Every text of every station and language in the saved responses from radio-browser, in Latin,
     * Cyrillic, Greek, Arabic, Chinese and Japanese, is stored as sent, with only its white space
     * tidied.
     */
    @Test
    fun savedTextIsStoredAsSent() {
        for (file in STATION_FILES) {
            for (station in decode(file)) {
                val entity = station.toEntity() ?: continue
                assertEquals(tidy(station.name), entity.name)
                assertEquals(tidy(station.tags?.lowercase(Locale.ROOT)), entity.tags)
                assertEquals(tidy(station.state), entity.state)
                assertEquals(tidy(station.codec), entity.codec)
            }
        }
        for (language in decodeLanguages(savedResponse("languages-top200.json"))) {
            assertEquals(tidy(language.name), cleanText(language.name, TextCap.Language))
        }
    }

    /** [raw] with its white space trimmed and each run made one space. */
    private fun tidy(raw: String?) = raw.orEmpty().trim().replace(Regex(" +"), " ")

    @Test
    fun textIsCappedInWholeCharacters() {
        val entity =
            valid
                .copy(
                    name = "n".repeat(401),
                    tags = "t".repeat(801),
                    codec = "c".repeat(33),
                    state = "s".repeat(101),
                )
                .toEntity()!!

        assertEquals(400, entity.name.length)
        assertEquals(800, entity.tags.length)
        assertEquals(32, entity.codec.length)
        assertEquals(100, entity.state.length)
    }

    @Test
    fun tagsAreKeptInLowerCase() {
        assertEquals("jazz,smooth jazz", valid.copy(tags = "Jazz,Smooth Jazz").toEntity()!!.tags)
    }

    @Test
    fun theCountryCodeIsTwoLettersInUpperCaseOrEmpty() {
        assertEquals("GB", valid.copy(countrycode = "gb").toEntity()!!.countryCode)
        for (code in listOf(null, "", "GBR", "1A", "U\u0000")) {
            assertEquals(code, "", valid.copy(countrycode = code).toEntity()!!.countryCode)
        }
    }

    /**
     * Lower case can be longer than upper case: U+0130 (I with a dot) becomes two characters. The
     * cap still holds for what is stored.
     */
    @Test
    fun textInLowerCaseIsStillWithinItsCap() {
        val tags = valid.copy(tags = "\u0130".repeat(800)).toEntity()!!.tags
        val name = listOf(ApiLanguage("\u0130".repeat(100), "tr", 1)).toEntities().single().name

        assertTrue(tags.codePointCount(0, tags.length) <= 800)
        assertTrue(name.codePointCount(0, name.length) <= 100)
    }

    /** Letters outside ASCII whose case changes into ASCII letters are not codes. */
    @Test
    fun codesAreAsciiLettersBeforeTheirCaseChanges() {
        // Sharp s becomes SS, the ff ligature FF, dotless i becomes I, the Kelvin sign k.
        for (code in listOf("\u00df", "\ufb00", "\u0131d")) {
            assertEquals(code, "", valid.copy(countrycode = code).toEntity()!!.countryCode)
        }
        assertEquals(
            emptyList<LanguageEntity>(),
            listOf(ApiLanguage("korean", "\u212Ao", 1)).toEntities(),
        )
    }

    @Test
    fun aMissingOrNegativeBitrateIsZero() {
        assertEquals(0, valid.copy(bitrate = null).toEntity()!!.bitrate)
        assertEquals(0, valid.copy(bitrate = -5).toEntity()!!.bitrate)
        // Bits per second wrongly entered are stored as sent; the label divides them.
        assertEquals(128000, valid.copy(bitrate = 128000).toEntity()!!.bitrate)
    }

    @Test
    fun aStoredStationReadsBackAsTheSame() {
        val entity = valid.toEntity()!!

        assertEquals(entity, entity.toApiStation().toEntity())
    }

    @Test
    fun savedLanguagesKeepOnlyThoseWithACode() {
        val languages = decodeLanguages(savedResponse("languages-top200.json"))
        val stored = languages.toEntities()

        assertEquals(languages.count { it.iso639 != null }, stored.size)
        assertTrue(LanguageEntity("en", "english") in stored)
        assertTrue(stored.none { it.name == "american english" })
    }

    @Test
    fun oneLanguageIsKeptPerCodeTheOneWithTheMostStations() {
        val languages =
            listOf(
                ApiLanguage("portugues", "pt", 10),
                ApiLanguage("Portuguese", "PT", 1932),
                ApiLanguage("brazilian portuguese", null, 500),
                ApiLanguage("klingon", "tlh1", 3),
                ApiLanguage("", "xx", 3),
            )

        assertEquals(listOf(LanguageEntity("pt", "portuguese")), languages.toEntities())
    }

    @Test
    fun savedCountriesKeepRadioBrowsersOrderMostStationsFirst() {
        val countries =
            JSON.decodeFromString(
                ListSerializer(ApiCountry.serializer()),
                savedResponse("countries.json"),
            )
        val stored = countries.toEntities()

        assertEquals(234, stored.size)
        assertEquals(
            listOf("US", "DE", "FR", "BR", "RU"),
            stored.take(5).map(CountryEntity::code),
        )
    }

    @Test
    fun aCountryIsKeptOnceWhereItFirstComesWithAnUpperCaseCodeAndOnlyWithACode() {
        val countries =
            listOf(
                ApiCountry("pt"),
                ApiCountry("PT"),
                ApiCountry(null),
                ApiCountry("PRT"),
                ApiCountry("Ka"),
                ApiCountry("es"),
            )

        assertEquals(listOf(CountryEntity("PT"), CountryEntity("ES")), countries.toEntities())
    }

    // A station's details (docs/data.md, requests): the fields of its record the app does not
    // store.

    @Test
    fun aSavedRecordGivesItsDetails() {
        val record =
            JSON.decodeFromString(
                    ListSerializer(ApiStationDetails.serializer()),
                    savedResponse("stations-byuuid-batch.json"),
                )
                .single { it.stationuuid == "4ad5bdc7-01e5-47c9-a1f9-751671b4707e" }

        assertEquals(
            RadioBrowserDetails(
                languages = "english",
                votes = 512,
                clicks = 319,
                lastCheckPassed = true,
                lastCheck = Instant.parse("2026-12-02T04:21:44Z"),
                lastPassedCheck = Instant.parse("2026-12-02T04:21:44Z"),
                lastChange = Instant.parse("2026-04-18T09:00:31Z"),
                latitude = 51.50890605912723,
                longitude = -0.12720108032226565,
            ),
            record.toDetails(),
        )
    }

    @Test
    fun aRecordWithNoFieldsGivesNoDetails() {
        assertEquals(
            RadioBrowserDetails("", null, null, null, null, null, null, null, null),
            ApiStationDetails().toDetails(),
        )
    }

    /** The languages are cleaned and capped as tags are. */
    @Test
    fun theLanguagesAreCleanedAndCappedAsTagsAre() {
        val languages = " english,\u202Efrench\n" + "x".repeat(900)

        val kept = details(language = languages).languages

        assertEquals(cleanText(languages, TextCap.Tags), kept)
        assertTrue(kept.startsWith("english,french x"))
        assertEquals(TextCap.Tags.maxLength, kept.length)
    }

    /** A count is kept when it is not negative and fits an Int. */
    @Test
    fun aCountIsKeptOnlyWhenItIsNotNegativeAndFits() {
        assertEquals(0, details(votes = 0).votes)
        assertEquals(Int.MAX_VALUE, details(clickcount = Int.MAX_VALUE.toLong()).clicks)
        assertNull(details(votes = -1).votes)
        assertNull(details(clickcount = Int.MAX_VALUE + 1L).clicks)
    }

    @Test
    fun theLastCheckPassedIsOneOrZeroAndNothingElse() {
        assertEquals(true, details(lastcheckok = 1).lastCheckPassed)
        assertEquals(false, details(lastcheckok = 0).lastCheckPassed)
        assertNull(details(lastcheckok = 2).lastCheckPassed)
        assertNull(details(lastcheckok = -1).lastCheckPassed)
    }

    /** A time is kept when it parses as ISO 8601 with its offset and is at most 40 characters. */
    @Test
    fun aTimeIsKeptOnlyWhenItParsesAndIsShort() {
        assertEquals(
            Instant.parse("2026-12-02T03:21:44Z"),
            details(lastCheckTime = "2026-12-02T04:21:44+01:00").lastCheck,
        )
        assertNull(details(lastCheckTime = "2026-12-02 04:21:44").lastCheck)
        assertNull(details(lastCheckOkTime = "yesterday").lastPassedCheck)
        assertNull(details(lastChangeTime = "").lastChange)
        val padded = "2026-12-02T04:21:44.000000000000000000000Z"
        assertTrue(padded.length > 40)
        assertNull(details(lastChangeTime = padded).lastChange)
    }

    /** The coordinates are kept as a pair, each a finite number within its range. */
    @Test
    fun theCoordinatesAreKeptOnlyAsAPairWithinTheirRanges() {
        val kept = details(latitude = -90.0, longitude = 180.0)
        assertEquals(-90.0, kept.latitude!!, 0.0)
        assertEquals(180.0, kept.longitude!!, 0.0)

        for ((north, east) in
            listOf(
                51.5 to null,
                null to -0.1,
                90.5 to 0.0,
                0.0 to -180.5,
                Double.NaN to 0.0,
                0.0 to Double.POSITIVE_INFINITY,
            )) {
            val left = details(latitude = north, longitude = east)
            assertNull("$north, $east", left.latitude)
            assertNull("$north, $east", left.longitude)
        }
    }

    private fun details(
        language: String? = null,
        votes: Long? = null,
        clickcount: Long? = null,
        lastcheckok: Int? = null,
        lastCheckTime: String? = null,
        lastCheckOkTime: String? = null,
        lastChangeTime: String? = null,
        latitude: Double? = null,
        longitude: Double? = null,
    ): RadioBrowserDetails =
        ApiStationDetails(
                language = language,
                votes = votes,
                clickcount = clickcount,
                lastcheckok = lastcheckok,
                lastCheckTime = lastCheckTime,
                lastCheckOkTime = lastCheckOkTime,
                lastChangeTime = lastChangeTime,
                latitude = latitude,
                longitude = longitude,
            )
            .toDetails()

    private fun decode(name: String): List<ApiStation> =
        JSON.decodeFromString(ListSerializer(ApiStation.serializer()), savedResponse(name))

    private fun decodeLanguages(json: String): List<ApiLanguage> =
        JSON.decodeFromString(ListSerializer(ApiLanguage.serializer()), json)

    private companion object {
        val JSON = Json { ignoreUnknownKeys = true }

        val STATION_FILES =
            listOf(
                "stations-byuuid-batch.json",
                "stations-country-gb-popular-p1.json",
                "stations-country-gb-popular-p2.json",
                "stations-random-100-with-broken.json",
                "stations-search-name-with-filters.json",
                "stations-tag-jazz.json",
                "stations-new.json",
            )
    }
}
