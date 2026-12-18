package com.celsoazevedo.radiohz.data.api

import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.Language
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.data.model.SearchSort
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * docs/data.md, requests: every list is one station search, with its parameters in one fixed order
 * so users share the server's cache of each exact address. Offset and limit follow (tested with the
 * client in RadioBrowserApiTest).
 */
class ListRequestsTest {
    @Test
    fun popularInACountryAsksForTheMostClickedWorkingStationsWithTheCodeInUpperCase() {
        assertEquals(
            "countrycode=PT&hidebroken=true&order=clickcount&reverse=true",
            storedKey(ListKey.PopularInCountry(Country("pt"))),
        )
    }

    @Test
    fun popularWorldwideAsksForTheMostClickedNotTheMostVoted() {
        assertEquals(
            "hidebroken=true&order=clickcount&reverse=true",
            storedKey(ListKey.PopularWorldwide),
        )
    }

    /** Every country's stations in the language, by its exact name, as the language filter asks. */
    @Test
    fun popularInALanguageAsksForTheMostClickedWorkingStationsInItsExactNameInLowerCase() {
        assertEquals(
            "language=portuguese&languageExact=true&hidebroken=true&order=clickcount&reverse=true",
            storedKey(ListKey.PopularInLanguage(Language("pt", "Portuguese"))),
        )
    }

    @Test
    fun mostVotedAsksForTheWorkingStationsWithTheMostVotesFirst() {
        assertEquals(
            "hidebroken=true&order=votes&reverse=true",
            storedKey(ListKey.MostVoted),
        )
    }

    @Test
    fun newStationsAskForTheWorkingStationsChangedLastFirst() {
        assertEquals(
            "hidebroken=true&order=changetimestamp&reverse=true",
            storedKey(ListKey.NewStations),
        )
    }

    @Test
    fun aGenreAsksForItsExactTagInLowerCase() {
        assertEquals(
            "tag=jazz&tagExact=true&hidebroken=true&order=clickcount&reverse=true",
            storedKey(ListKey.Genre("Jazz")),
        )
    }

    @Test
    fun aSearchWithEveryFilterKeepsTheFixedOrder() {
        val search =
            ListKey.Search(
                text = "radio",
                country = Country("DE"),
                language = Language("de", "German"),
                tag = "Rock",
                sort = SearchSort.Popular,
            )

        assertEquals(
            listOf(
                "name" to "radio",
                "countrycode" to "DE",
                "language" to "german",
                "languageExact" to "true",
                "tag" to "rock",
                "tagExact" to "true",
                "hidebroken" to "true",
                "order" to "clickcount",
                "reverse" to "true",
            ),
            listQuery(search),
        )
    }

    @Test
    fun aSearchLeavesOutTheNameWithoutTextAndTheFiltersThatAreNotSet() {
        assertEquals(
            "countrycode=PT&tag=jazz&tagExact=true&hidebroken=true&order=clickcount&reverse=true",
            storedKey(ListKey.Search(country = Country("PT"), tag = "jazz")),
        )
    }

    @Test
    fun theNameSortIsByNameAToZ() {
        assertEquals(
            "name=jazz&hidebroken=true&order=name&reverse=false",
            storedKey(ListKey.Search(text = "jazz", sort = SearchSort.Name)),
        )
    }

    @Test
    fun searchTextIsSentTrimmedAndBlankTextIsNoName() {
        assertEquals(
            "name=jazz&hidebroken=true&order=clickcount&reverse=true",
            storedKey(ListKey.Search(text = "  jazz ")),
        )
        assertEquals(
            "tag=jazz&tagExact=true&hidebroken=true&order=clickcount&reverse=true",
            storedKey(ListKey.Search(text = "   ", tag = "jazz")),
        )
    }

    /**
     * Results are cached like any list, keyed by the query and filters (docs/data.md, search): each
     * request has its own cached list, and equal requests share one.
     */
    @Test
    fun eachRequestHasItsOwnStoredKey() {
        val keys =
            listOf(
                ListKey.PopularWorldwide,
                ListKey.PopularInCountry(Country("PT")),
                ListKey.PopularInLanguage(Language("pt", "portuguese")),
                ListKey.MostVoted,
                ListKey.NewStations,
                ListKey.Genre("jazz"),
                ListKey.Search(text = "jazz"),
                ListKey.Search(text = "jazz", sort = SearchSort.Name),
                ListKey.Search(text = "jazz", tag = "jazz"),
            )
        assertEquals(keys.size, keys.map(::storedKey).toSet().size)
        assertEquals(storedKey(ListKey.Genre("jazz")), storedKey(ListKey.Search(tag = "jazz")))
        val portuguese = Language("pt", "portuguese")
        assertEquals(
            storedKey(ListKey.PopularInLanguage(portuguese)),
            storedKey(ListKey.Search(language = portuguese)),
        )
    }

    /** Names and values are encoded, so no search text can spell the key of another list. */
    @Test
    fun searchTextHoldingTheKeysSeparatorsGivesAKeyOfItsOwn() {
        assertNotEquals(
            storedKey(ListKey.Search(text = "a", country = Country("PT"))),
            storedKey(ListKey.Search(text = "a&countrycode=PT")),
        )
        assertEquals(
            "name=a%26countrycode%3DPT+%2B+r%C3%A1dio&hidebroken=true&order=clickcount&reverse=true",
            storedKey(ListKey.Search(text = "a&countrycode=PT + rádio")),
        )
    }
}
