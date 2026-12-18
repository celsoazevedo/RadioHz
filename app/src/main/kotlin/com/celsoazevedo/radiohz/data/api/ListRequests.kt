package com.celsoazevedo.radiohz.data.api

import com.celsoazevedo.radiohz.data.model.Language
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.data.model.SearchSort
import java.net.URLEncoder
import java.util.Locale

/*
 * The station search query behind each list (docs/data.md, requests), in the fixed order that lets
 * users share the server's cache of each exact address. The offset and limit follow these.
 */

/** The query parameters of [list] before `offset` and `limit`, in their fixed order. */
internal fun listQuery(list: ListKey): List<Pair<String, String>> =
    when (list) {
        is ListKey.PopularInCountry -> listOf(country(list.country.code)) + popular()
        ListKey.PopularWorldwide -> popular()
        is ListKey.PopularInLanguage -> language(list.language) + popular()
        ListKey.MostVoted -> listOf(HIDE_BROKEN) + BY_VOTES
        ListKey.NewStations -> listOf(HIDE_BROKEN) + BY_CHANGE
        is ListKey.Genre -> tag(list.tag) + popular()
        is ListKey.Search ->
            buildList {
                list.text.trim().takeIf { it.isNotEmpty() }?.let { add("name" to it) }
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
