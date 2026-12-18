package com.celsoazevedo.radiohz.data.model

import kotlinx.serialization.Serializable

/**
 * A country, by its ISO 3166-1 alpha-2 [code] in upper case. Its name is shown from the code in the
 * phone's language.
 */
@Serializable data class Country(val code: String)

/**
 * A language with stations. It is shown from its ISO 639 [code] in the phone's language, and
 * queried by [name], radio-browser's own lower-case name for it.
 */
@Serializable data class Language(val code: String, val name: String)
