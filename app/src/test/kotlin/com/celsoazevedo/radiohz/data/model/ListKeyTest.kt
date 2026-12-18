package com.celsoazevedo.radiohz.data.model

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** docs/data.md, search: a search needs 3 or more characters of text, or a filter. */
class ListKeyTest {
    @Test
    fun textAloneMakesASearchFromThreeCharacters() {
        ListKey.Search(text = "fip")

        assertThrows(IllegalArgumentException::class.java) { ListKey.Search(text = "fi") }
    }

    @Test
    fun anyFilterAloneMakesASearch() {
        ListKey.Search(country = Country("PT"))
        ListKey.Search(language = Language("pt", "portuguese"))
        ListKey.Search(tag = "jazz")
        ListKey.Search(text = "fi", tag = "jazz")
    }

    @Test
    fun emptyTextWithNoFilterIsNotASearch() {
        assertThrows(IllegalArgumentException::class.java) { ListKey.Search() }
        assertThrows(IllegalArgumentException::class.java) {
            ListKey.Search(sort = SearchSort.Name)
        }
    }

    /** A saved key that breaks the rule cannot come back from saved state either. */
    @Test
    fun anInvalidSearchCannotBeRestored() {
        val json = """{"type":"${ListKey.Search::class.qualifiedName}","text":""}"""

        val failure = runCatching { Json.decodeFromString<ListKey>(json) }.exceptionOrNull()

        assertTrue("Restored an invalid search", failure is IllegalArgumentException)
        assertEquals(
            ListKey.Search(tag = "jazz"),
            Json.decodeFromString<ListKey>(
                Json.encodeToString<ListKey>(ListKey.Search(tag = "jazz")),
            ),
        )
    }
}
