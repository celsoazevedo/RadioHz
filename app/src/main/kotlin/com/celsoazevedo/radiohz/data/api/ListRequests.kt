package com.celsoazevedo.radiohz.data.api

import com.celsoazevedo.radiohz.data.model.Language
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.data.model.SearchSort
import java.net.URLEncoder
import java.util.Locale

/*
 * The station search query behind each list (docs/data.md, requests), in the fixed order that lets
 * users share the server's cache of each exact address. The offset and limit follow these. The
 * lists only a search asks for are found by this order in their keys (StationDao.SEARCHES).
 */

/**
 * The query parameters of [list] before `offset` and `limit`, in their fixed order. [asTyped] asks
 * a search with its text as typed rather than its words joined: the fallback ([hasFallback]).
 */
internal fun listQuery(list: ListKey, asTyped: Boolean = false): List<Pair<String, String>> =
    when (list) {
        is ListKey.PopularInCountry -> listOf(country(list.country.code)) + popular()
        ListKey.PopularWorldwide -> popular()
        is ListKey.PopularInLanguage -> language(list.language) + popular()
        ListKey.MostVoted -> listOf(HIDE_BROKEN) + BY_VOTES
        ListKey.NewStations -> listOf(HIDE_BROKEN) + BY_CHANGE
        is ListKey.Genre -> tag(list.tag) + popular()
        is ListKey.Search ->
            buildList {
                searchName(list.text, asTyped)?.let { add("name" to it) }
                list.country?.let { add(country(it.code)) }
                list.language?.let { addAll(language(it)) }
                list.tag?.let { addAll(tag(it)) }
                add(HIDE_BROKEN)
                when (list.sort) {
                    SearchSort.Popular -> addAll(BY_CLICKS)
                    SearchSort.Name -> addAll(BY_NAME)
                }
            }
    }

/**
 * The `name` sent for a search's [text], or null for none. radio-browser matches it with SQL's
 * `LIKE` and does not escape it, so `%` stands for any run of characters (docs/data.md, search):
 * the words joined by `%` find the names that hold each of them, in the order typed. The `%` and
 * `_` the user typed are removed first, so that they are never wildcards. [asTyped] gives the text
 * instead, trimmed, without them.
 */
private fun searchName(text: String, asTyped: Boolean): String? {
    val words = searchWords(text)
    if (words.isEmpty()) return null
    return if (asTyped) text.replace(WILDCARDS, "").trim() else words.joinToString("%")
}

/** The words of a search's [text]: split on white space, without `%` and `_`. */
internal fun searchWords(text: String): List<String> =
    text.replace(WILDCARDS, "").split(WHITE_SPACE).filter { it.isNotEmpty() }

/**
 * Whether [list] is a search of two or more words, whose first page, when it is empty, is asked for
 * once more with the text as typed, in case radio-browser no longer reads `%` as a wildcard.
 */
internal fun hasFallback(list: ListKey): Boolean =
    list is ListKey.Search && searchWords(list.text).size > 1

/** The characters radio-browser's name match reads as wildcards. */
private val WILDCARDS = Regex("[%_]")

/**
 * A run of white space of any kind: the ASCII kinds and every Unicode space separator, such as the
 * no-break space. Written out, as Android's ICU refuses the JDK's Unicode flag `(?U)`.
 */
private val WHITE_SPACE = Regex("[\\s\\p{Z}]+")

/**
 * The list key as stored in the `lists` table: its query without offset and limit, each name and
 * value encoded as a form is, so no value can hold the `&` or `=` that join them. It names the
 * request exactly, so equal requests share one cached list and different ones never do.
 */
internal fun storedKey(list: ListKey): String =
    listQuery(list).joinToString("&") { (name, value) -> "${encoded(name)}=${encoded(value)}" }

/** The charset is given by name: the overload taking a Charset needs Android 13. */
private fun encoded(text: String): String = URLEncoder.encode(text, "UTF-8")

private fun country(code: String) = "countrycode" to code.uppercase(Locale.ROOT)

private fun language(language: Language) =
    listOf("language" to language.name.lowercase(Locale.ROOT), "languageExact" to "true")

private fun tag(tag: String) = listOf("tag" to tag.lowercase(Locale.ROOT), "tagExact" to "true")

private fun popular() = listOf(HIDE_BROKEN) + BY_CLICKS

private val HIDE_BROKEN = "hidebroken" to "true"

/** Popular: most clicked first. Not by votes, which are easy to manipulate: see [BY_VOTES]. */
private val BY_CLICKS = listOf("order" to "clickcount", "reverse" to "true")

/** Most voted, a list of its own, shown as what it is: most votes first. */
private val BY_VOTES = listOf("order" to "votes", "reverse" to "true")

/** New: changed last first, which puts a station just added first. */
private val BY_CHANGE = listOf("order" to "changetimestamp", "reverse" to "true")

private val BY_NAME = listOf("order" to "name", "reverse" to "false")
