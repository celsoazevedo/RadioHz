package com.celsoazevedo.radiohz.data.validation

import java.util.UUID
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The station ID check, and why request addresses are built from path segments. */
class StationIdTest {
    private val server = "https://de1.api.radio-browser.info/".toHttpUrl()

    @Test
    fun acceptsLowerCaseUuids() {
        for (id in
            listOf(
                "960e57c5-0601-11e8-ae97-52543be04c81",
                "00000000-0000-0000-0000-000000000000",
            )) {
            assertEquals(id, stationIdOrNull(id))
        }
    }

    @Test
    fun refusesAnythingElse() {
        for (raw in
            listOf(
                null,
                "",
                "960E57C5-0601-11E8-AE97-52543BE04C81",
                "960e57c5060111e8ae9752543be04c81",
                "{960e57c5-0601-11e8-ae97-52543be04c81}",
                " 960e57c5-0601-11e8-ae97-52543be04c81",
                "960e57c5-0601-11e8-ae97-52543be04c81\n",
                "960e57c5-0601-11e8-ae97-52543be04c8",
                "960e57c5-0601-11e8-ae97-52543be04c81a",
                "960e57c5-0601-11e8-ae97-52543be04c8g",
                "..",
                ".",
                "../vote/960e57c5-0601-11e8-ae97-52543be04c81",
                "960e57c5-0601-11e8-ae97-52543be04c81/../../vote",
                "%2e%2e",
                "960e57c5-0601-11e8-ae97-52543be04c81?x=1",
                "960e57c5-0601-11e8-ae97-52543be04c81#x",
                "９６０e57c5-0601-11e8-ae97-52543be04c81",
            )) {
            assertNull(raw, stationIdOrNull(raw))
        }
    }

    /**
     * The form of a station the user added is that of `UUID.randomUUID`, version 4 and variant 1;
     * radio-browser's older IDs (version 1), Icecast copies' (version 3) and other variants are
     * not.
     */
    @Test
    fun theStationsTheUserAddsHaveRandomUuids() {
        repeat(1_000) {
            val id = UUID.randomUUID().toString()
            assertTrue(id, isOwnStationId(id))
        }
        for (id in
            listOf(
                "960e57c5-0601-11e8-ae97-52543be04c81",
                UUID.nameUUIDFromBytes("https://stream.example/live".toByteArray()).toString(),
                "d1a54d2e-623e-4970-cb11-35f7b56c5ec3",
                "d1a54d2e-623e-4970-7b11-35f7b56c5ec3",
                "D1A54D2E-623E-4970-AB11-35F7B56C5EC3",
                "d1a54d2e-623e-4970-ab11-35f7b56c5ec",
            )) {
            assertFalse(id, isOwnStationId(id))
        }
    }

    /**
     * The play report, built as the data layer must build it. Whatever passes the check stays one
     * path segment, so an ID can never change which endpoint is called.
     */
    @Test
    fun anAcceptedIdCanNeverChangeTheRequestPath() {
        val hostile =
            listOf(
                "../vote/x",
                "..",
                ".",
                "%2e%2e",
                "x/../../vote/x",
                "x?vote=1",
                "x#y",
                "960e57c5-0601-11e8-ae97-52543be04c81",
            )
        for (raw in hostile) {
            val id = stationIdOrNull(raw) ?: continue
            val url = server.newBuilder().addPathSegments("json/url").addPathSegment(id).build()
            assertEquals(listOf("json", "url", id), url.pathSegments)
            assertNull(url.query)
        }
    }

    /** Why the check is needed even with path segments: `..` as a segment removes one. */
    @Test
    fun withoutTheCheckADotDotSegmentChangesThePath() {
        val joined = "${server}json/url/../vote/x".toHttpUrl()
        assertEquals(listOf("json", "vote", "x"), joined.pathSegments)
        val segment = server.newBuilder().addPathSegments("json/url").addPathSegment("..").build()
        assertEquals(listOf("json", ""), segment.pathSegments)
        // A slash inside a segment is encoded, so it stays in its segment.
        val slash =
            server.newBuilder().addPathSegments("json/url").addPathSegment("../vote/x").build()
        assertEquals(listOf("json", "url", "../vote/x"), slash.pathSegments)
    }
}
