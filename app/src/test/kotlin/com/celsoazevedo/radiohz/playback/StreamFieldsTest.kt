package com.celsoazevedo.radiohz.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The fields some stations write their song information as (docs/playback.md, song artwork). */
class StreamFieldsTest {
    @Test
    fun aFieldIsWhatStandsBetweenItsQuotes() {
        val text = "R.E.M. - text=\"Losing My Religion\" song_spot=\"F\" amgArtworkURL=\"\""

        assertEquals("Losing My Religion", quotedField(text, "text"))
        assertEquals("F", quotedField(text, "song_spot"))
        assertEquals("", quotedField(text, "amgArtworkURL"))
    }

    /** iHeart also sends its fields as the value of another, with the same quotes. */
    @Test
    fun aFieldInsideAnotherIsRead() {
        val text = "title=\"Commas\",artist=\"FUTURE\",url=\"song_spot=\"F\" MediaBaseId=\"0\"\""

        assertEquals("FUTURE", quotedField(text, "artist"))
        assertEquals("F", quotedField(text, "song_spot"))
        assertEquals("0", quotedField(text, "MediaBaseId"))
    }

    @Test
    fun aFieldWhoseNameOnlyEndsInTheNameIsAnother() {
        assertNull(quotedField("subtitle=\"Live\" sub_title=\"Live\"", "title"))
        assertEquals("So What", quotedField("subtitle=\"Live\" title=\"So What\"", "title"))
    }

    @Test
    fun aFieldThatIsMissingOrDoesNotEndIsNone() {
        assertNull(quotedField("Miles Davis - So What", "text"))
        assertNull(quotedField("text='So What'", "text"))
        assertNull(quotedField("text=\"So What", "text"))
        assertNull(quotedField("", "text"))
    }
}
