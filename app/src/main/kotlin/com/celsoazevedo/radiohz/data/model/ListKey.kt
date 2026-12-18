package com.celsoazevedo.radiohz.data.model

import kotlinx.serialization.Serializable

/**
 * Identifies one cached station list: the request behind it (docs/data.md, requests), and so the
 * rows it holds, when it was fetched and when it was last opened. Serializable because the full
 * list's navigation key carries it.
 */
@Serializable
sealed interface ListKey {
    /** "Popular in <country>": most clicked in [country]. */
    @Serializable data class PopularInCountry(val country: Country) : ListKey

    /** "Popular worldwide": most clicked everywhere. */
    @Serializable data object PopularWorldwide : ListKey

    /** "Popular in <language>": most clicked in [language], from every country. */
    @Serializable data class PopularInLanguage(val language: Language) : ListKey

    /** "Most voted": most votes everywhere, by radio-browser's vote count. */
    @Serializable data object MostVoted : ListKey

    /**
     * "New stations": every station, the one changed last first. radio-browser keeps no time a
     * station was added, and a station added is changed then, so the newest come first.
     */
    @Serializable data object NewStations : ListKey

    /** A genre: most clicked with the exact lower-case [tag]. */
    @Serializable data class Genre(val tag: String) : ListKey

    /**
     * A search by name, with the filters that are set and a sort. It needs 3 or more characters of
     * [text], or at least one filter: "jazz in Portugal" has no text. Empty [text] leaves the name
     * out of the request.
     */
    @Serializable
    data class Search(
        val text: String = "",
        val country: Country? = null,
        val language: Language? = null,
        val tag: String? = null,
        val sort: SearchSort = SearchSort.Popular,
    ) : ListKey {
        init {
            require(text.length >= MIN_TEXT || country != null || language != null || tag != null) {
                "A search needs $MIN_TEXT or more characters of text, or a filter"
            }
        }

        companion object {
            /** The shortest text that makes a search on its own. */
            const val MIN_TEXT = 3
        }
    }
}

/** The sorts a search offers. */
@Serializable
enum class SearchSort {
    /** Most clicked first. */
    Popular,

    /** By name, A to Z. */
    Name,
}
