package com.celsoazevedo.radiohz.ui.settings

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.ui.components.asListState
import com.celsoazevedo.radiohz.ui.components.stateForPage
import java.io.InputStream
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream

/**
 * A library the app ships with and its licences, as the build's licence check lists it in
 * [LICENCES_ASSET]: one JSON array of these, with the fields the check writes. [name] is absent
 * when the library's own metadata gives none. [notices] are not in the list: they are the string
 * resources of the library's [Notice]s, added when the list is read.
 */
@Serializable
data class Library(
    val groupId: String,
    val artifactId: String,
    val version: String,
    val name: String? = null,
    val spdxLicenses: List<SpdxLicence> = emptyList(),
    val unknownLicenses: List<UnknownLicence> = emptyList(),
    @Transient val notices: List<Int> = emptyList(),
) {
    /** The name shown: its own, or its artifact's. */
    val shownName: String
        get() = name?.takeIf { it.isNotBlank() } ?: artifactId

    /** Its licences' names, each as the check gives it. */
    val licenceNames: List<String>
        get() = spdxLicenses.map { it.name } + unknownLicenses.mapNotNull { it.name ?: it.url }
}

/**
 * A licence the check knows, by its SPDX [identifier], such as "Apache-2.0", which also names its
 * text in the app ([licenceTextAsset]), and its [name], such as "Apache License 2.0". The check
 * writes both for every such licence, so a list without either is not read.
 */
@Serializable data class SpdxLicence(val identifier: String, val name: String)

/**
 * A licence the check could not match to an SPDX identifier. The only ones that ship are Google's
 * terms for the Google libraries of the play flavour, which the app cannot carry as a text: they
 * are shown by [name] with a link to their [url] ([linkedLicences]).
 */
@Serializable data class UnknownLicence(val name: String? = null, val url: String? = null)

/**
 * A notice that the licence of a part of a library requires every copy of the app to show, which
 * the library's own metadata, and so the build's list, does not give (docs/release.md, what a
 * release carries): its [text], a string resource, shown with the library [groupId]:[artifactId],
 * and the part's [licences] where they are not the library's own, which then join the library's.
 */
data class Notice(
    val groupId: String,
    val artifactId: String,
    @StringRes val text: Int,
    val licences: List<SpdxLicence> = emptyList(),
)

/**
 * The notices of the parts of libraries that the app ships, checked by hand when a library is added
 * or updated; `LicenceTextsTest` fails when one names a library the app does not ship.
 */
internal val NOTICES =
    listOf(
        // The protobuf runtime that this library repackages carries the BSD-3-Clause conditions
        // without protobuf's copyright line, which the licence requires a copy to reproduce. The
        // line is the one in protobuf's own files, such as google/protobuf/any.proto.
        Notice(
            groupId = "androidx.datastore",
            artifactId = "datastore-preferences-external-protobuf",
            text = R.string.licences_notice_protobuf,
        ),
        // OkHttp ships the Public Suffix List, in a compact form of its own, as the asset
        // PublicSuffixDatabase.list. The list is under MPL-2.0, which asks a copy to say so and to
        // say where the source of the version it carries is.
        Notice(
            groupId = "com.squareup.okhttp3",
            artifactId = "okhttp-android",
            text = R.string.licences_notice_public_suffix_list,
            licences = listOf(SpdxLicence("MPL-2.0", "Mozilla Public License 2.0")),
        ),
        // OkHttp compiles Unicode's IDNA Mapping Table into its code. Unicode's data files are
        // under Unicode-3.0, which asks its notice to go with every copy.
        Notice(
            groupId = "com.squareup.okhttp3",
            artifactId = "okhttp-android",
            text = R.string.licences_notice_unicode_idna,
            licences = listOf(SpdxLicence("Unicode-3.0", "Unicode License v3")),
        ),
        // The standard library's kotlin.time is based on ThreeTenBP, under BSD-3-Clause, which
        // asks a copy to reproduce its copyright line (Kotlin's license/README.md).
        Notice(
            groupId = "org.jetbrains.kotlin",
            artifactId = "kotlin-stdlib",
            text = R.string.licences_notice_threetenbp,
            licences =
                listOf(SpdxLicence("BSD-3-Clause", "BSD 3-Clause \"New\" or \"Revised\" License")),
        ),
        // The repositories of these libraries keep a NOTICE file for Apache-2.0's section 4(d),
        // though their artefacts carry none; each is shown with the library's core artefact.
        Notice(
            groupId = "org.jetbrains.kotlinx",
            artifactId = "atomicfu",
            text = R.string.licences_notice_atomicfu,
        ),
        Notice(
            groupId = "org.jetbrains.kotlinx",
            artifactId = "kotlinx-coroutines-core",
            text = R.string.licences_notice_kotlinx_coroutines,
        ),
        Notice(
            groupId = "org.jetbrains.kotlinx",
            artifactId = "kotlinx-serialization-core",
            text = R.string.licences_notice_kotlinx_serialization,
        ),
    )

/**
 * The logic of the pages that show a file the build bundles, as a list: About › Open-source
 * licences, the libraries the app ships with ([readLibraries]), and a licence's text, in paragraphs
 * ([readParagraphs]). Nothing is downloaded. Reading it with [read] is the only work, done on [io];
 * a file that cannot be read is the Error state, and Retry reads it again.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ReadingViewModel<T>(
    private val read: () -> List<T>,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    /** Changed by Retry, which reads the file again. */
    private val retries = MutableStateFlow(0)

    val list: StateFlow<ListState<List<T>>> =
        retries
            .flatMapLatest { flow { emit(read()) }.flowOn(io).asListState() }
            .stateForPage(viewModelScope, ListState.Loading)

    /** Reads the file again, after an error. */
    fun retry() {
        retries.update { it + 1 }
    }
}

/**
 * The libraries in the list the build bundles, read from [input], which is closed, each with those
 * of [notices] that name it, and their licences; sorted by name.
 */
@OptIn(ExperimentalSerializationApi::class)
internal fun readLibraries(input: InputStream, notices: List<Notice> = NOTICES): List<Library> =
    input
        .use { JSON.decodeFromStream<List<Library>>(it) }
        .map { library -> library.withNotices(notices) }
        .sortedWith(BY_NAME)

/** This library with the texts of those of [notices] that name it, and their licences. */
private fun Library.withNotices(notices: List<Notice>): Library {
    val own = notices.filter { it.groupId == groupId && it.artifactId == artifactId }
    if (own.isEmpty()) return this
    val licences = (spdxLicenses + own.flatMap { it.licences }).distinctBy { it.identifier }
    return copy(spdxLicenses = licences, notices = own.map { it.text })
}

/** Each licence with an SPDX identifier that these libraries use, once, sorted by name. */
fun List<Library>.spdxLicences(): List<SpdxLicence> {
    val licences = flatMap { it.spdxLicenses }.distinctBy { it.identifier }
    return licences.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER, SpdxLicence::name))
}

/**
 * Each licence without an SPDX identifier that these libraries use and that has a name and an https
 * address, once, sorted by name: shown as a link to its terms, since the app carries no text for
 * it. `LicenceTextsTest` fails on any other.
 */
fun List<Library>.linkedLicences(): List<UnknownLicence> {
    val licences = flatMap { it.unknownLicenses }.filter { it.isLinked }.distinctBy { it.url }
    return licences.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name.orEmpty() })
}

/** Whether this licence can be shown by its name with a link to its terms. */
internal val UnknownLicence.isLinked: Boolean
    get() = !name.isNullOrBlank() && url?.startsWith("https://") == true

/** A licence's text, read from [input], which is closed, in paragraphs ([paragraphsOf]). */
internal fun readParagraphs(input: InputStream): List<String> = input.use {
    paragraphsOf(it.reader().readText())
}

/**
 * A licence's [text] in paragraphs, so that it flows to the width of the screen at any text size:
 * split where the file has a blank line or a list item starts a line, and each paragraph's lines
 * joined with single spaces, their indents dropped. Every word is kept as it is. The lines and
 * boxes a plain-text file draws with marks are dropped ([plainLines]): MPL-2.0 underlines its
 * headings and frames two sections, and BSD-3-Clause lists its conditions.
 */
internal fun paragraphsOf(text: String): List<String> =
    plainLines(text)
        .joinToString("\n")
        .split(BLANK_LINE)
        .map { paragraph -> paragraph.lines().joinToString(" ") { it.trim() }.trim() }
        .filter { it.isNotEmpty() }

/**
 * The lines of a licence's [text] without their indents and without what they draw. A frame is a
 * line of asterisks, then lines that each start and end with an asterisk, which they lose, then
 * another line of asterisks; lines of asterisks that close no such frame only draw. A line that
 * only draws, two or more hyphens, equals signs or asterisks, is blank, so that the heading above
 * an underline is a paragraph of its own. A list item, a line that starts with an asterisk and a
 * space, has a blank line before it, so that it starts a paragraph and keeps its asterisk.
 */
private fun plainLines(text: String): List<String> {
    val lines = text.lines().map { it.trim() }
    val framed = framedLines(lines)
    return lines.flatMapIndexed { index, line ->
        val inner = if (index in framed) line.removePrefix("*").removeSuffix("*").trim() else line
        when {
            inner.matches(DRAWN) -> listOf("")
            index !in framed && inner.startsWith(LIST_ITEM) -> listOf("", inner)
            else -> listOf(inner)
        }
    }
}

/**
 * The indices of [lines], trimmed, that are inside a frame, its edges included: from a line of
 * asterisks to the next one, when every line between them starts and ends with an asterisk.
 */
private fun framedLines(lines: List<String>): Set<Int> {
    val framed = mutableSetOf<Int>()
    var top = 0
    while (top < lines.size) {
        val bottom =
            if (!lines[top].matches(FRAME_EDGE)) null
            else (top + 1 until lines.size).firstOrNull { lines[it].matches(FRAME_EDGE) }
        if (bottom != null && (top + 1 until bottom).all { lines[it].isFrameSide() }) {
            framed += top..bottom
            top = bottom + 1
        } else {
            top++
        }
    }
    return framed
}

/** Whether this trimmed line starts and ends with an asterisk, as a frame's lines do. */
private fun String.isFrameSide(): Boolean = length > 1 && startsWith("*") && endsWith("*")

private val BLANK_LINE = Regex("""\n\s*\n""")

private val FRAME_EDGE = Regex("""\*{3,}""")

private val DRAWN = Regex("""-{2,}|={2,}|\*{2,}""")

private const val LIST_ITEM = "* "

/** The check writes more fields than are shown, such as the source repository. */
private val JSON = Json { ignoreUnknownKeys = true }

private val BY_NAME: Comparator<Library> =
    compareBy(String.CASE_INSENSITIVE_ORDER, Library::shownName)
        .thenBy { it.groupId }
        .thenBy { it.artifactId }
