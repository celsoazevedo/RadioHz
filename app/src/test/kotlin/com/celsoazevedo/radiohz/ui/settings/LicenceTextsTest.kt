package com.celsoazevedo.radiohz.ui.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.rules.SourceTree
import java.io.File
import java.io.FileNotFoundException
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The app carries the full text of its own licence and of every licence its libraries use, as the
 * build bundles them (docs/features/settings-and-menu.md, a licence's text; docs/release.md, what a
 * release carries).
 */
@RunWith(AndroidJUnit4::class)
class LicenceTextsTest {
    private val assets = ApplicationProvider.getApplicationContext<Context>().assets

    /**
     * Every licence of every library in the list the build bundles has its text in the app, so a
     * new library, or a new version under another licence, cannot ship without it. A licence the
     * check knows by no SPDX identifier has no text to show, so it fails too, unless the build
     * allows it by its address, as it does Google's terms for the play flavour's Google libraries,
     * and it has a name and an https address, so that About shows it with a link to its terms
     * ([linkedLicences]); never silently left out (docs/release.md, what a release carries).
     */
    @Test
    fun everyLicenceOfTheLibrariesHasItsTextInTheApp() {
        val libraries = readLibraries(assets.open(LICENCES_ASSET))
        val allowedAddresses =
            ALLOW_URL.findAll(SourceTree.code(BUILD_FILE)).map { it.groupValues[1] }
        val missing = libraries.flatMap { library ->
            val name = "${library.groupId}:${library.artifactId}:${library.version}"
            library.spdxLicenses
                .filterNot { hasAsset(licenceTextAsset(it.identifier)) }
                .map { "$name: no ${licenceTextAsset(it.identifier)}" } +
                library.unknownLicenses
                    .filterNot { it.isLinked && it.url in allowedAddresses }
                    .map {
                        "$name: no SPDX identifier for $it, nor a link to terms $BUILD_FILE allows"
                    }
        }

        assertEquals(emptyList<String>(), missing)
        assertEquals(
            "licences shown with no link",
            libraries.flatMap { it.unknownLicenses }.map { it.url }.toSet(),
            libraries.linkedLicences().map { it.url }.toSet(),
        )
    }

    /**
     * Every text the app carries, but its own, is a licence of a library the Licences screen shows,
     * its notices' licences included, so that the screen opens it: no text ships with nothing
     * opening it. Unicode-3.0, which asks its notice to go with every copy, comes in only through
     * OkHttp's notice (docs/release.md, what a release carries).
     */
    @Test
    fun everyTextButTheAppsIsALicenceOfALibraryShown() {
        val shown = readLibraries(assets.open(LICENCES_ASSET)).spdxLicences().map { it.identifier }
        val texts = assets.list("licences")!!.map { it.removeSuffix(".txt") }

        assertEquals(
            "texts no library shown has",
            emptyList<String>(),
            texts - APP_LICENCE - shown.toSet(),
        )
    }

    /**
     * Every notice names a library the app ships, so that it shows, and one that a library no
     * longer needs, as when the library is removed or renamed, fails here to be checked again
     * (docs/release.md, what a release carries).
     */
    @Test
    fun everyNoticeNamesALibraryTheAppShips() {
        val shipped =
            readLibraries(assets.open(LICENCES_ASSET)).map { "${it.groupId}:${it.artifactId}" }

        assertEquals(
            emptyList<String>(),
            NOTICES.map { "${it.groupId}:${it.artifactId}" }.filterNot { it in shipped },
        )
        assertEquals(
            NOTICES.size,
            readLibraries(assets.open(LICENCES_ASSET)).sumOf { it.notices.size },
        )
    }

    /** The app's own licence text is the repository's LICENSE file, which the build copies. */
    @Test
    fun theAppsLicenceIsTheRepositorysLicenseFile() {
        val text = assets.open(licenceTextAsset(APP_LICENCE)).use { it.reader().readText() }

        assertEquals(File(SourceTree.root, "LICENSE").readText(), text)
    }

    /**
     * MPL-2.0 underlines its headings with a line of hyphens or equals signs, and frames two of its
     * sections in a box of asterisks. Its page shows each heading as a paragraph of its own, and a
     * framed section as plain paragraphs, without the underlines or the frame.
     */
    @Test
    fun underlinedHeadingsAndFramedSectionsShowAsPlainParagraphs() {
        val paragraphs = paragraphsOfAsset("MPL-2.0")

        assertEquals("Mozilla Public License Version 2.0", paragraphs[0])
        assertEquals("1. Definitions", paragraphs[1])
        assertEquals("1.1. \"Contributor\"", paragraphs[2].substringBefore(" means"))
        val disclaimer = paragraphs.indexOf("6. Disclaimer of Warranty")
        assertTrue("no paragraph is the heading of section 6", disclaimer != -1)
        assertTrue(
            "section 6 starts \"${paragraphs[disclaimer + 1].take(40)}\"",
            paragraphs[disclaimer + 1].startsWith("Covered Software is provided under"),
        )
        assertTrue(
            "section 6 ends \"${paragraphs[disclaimer + 1].takeLast(40)}\"",
            paragraphs[disclaimer + 1].endsWith("except under this disclaimer."),
        )
        assertEquals("7. Limitation of Liability", paragraphs[disclaimer + 2])
        assertEquals("8. Litigation", paragraphs[disclaimer + 4])
        assertEquals(emptyList<String>(), paragraphs.filter { RULE.containsMatchIn(it) })
        assertEquals(emptyList<String>(), paragraphs.filter { it.startsWith("*") })
    }

    /**
     * BSD-3-Clause lists its three conditions as lines that start with an asterisk, with no blank
     * line between them, so each condition is a paragraph of its own, its asterisk kept.
     */
    @Test
    fun eachConditionOfBsd3ClauseIsAParagraphOfItsOwn() {
        val paragraphs = paragraphsOfAsset("BSD-3-Clause")

        assertEquals(
            listOf(
                "Redistribution and use in",
                "* Redistributions of source",
                "* Redistributions in binary",
                "* Neither the name",
                "THIS SOFTWARE IS PROVIDED",
            ),
            paragraphs.map { it.split(" ").take(4).joinToString(" ") },
        )
    }

    /**
     * Every text the app carries reads on its page word for word as its file: each word in its
     * place, nothing lost, nothing added, and no mark but those that only draw. MPL-2.0's lone
     * asterisks are the sides of its frames; BSD-3-Clause's are its conditions' bullets, which
     * stay.
     */
    @Test
    fun everyTextReadsWordForWordAsItsFile() {
        val licences = assets.list("licences")!!.map { it.removeSuffix(".txt") }
        assertEquals(PINNED_TEXTS.keys + APP_LICENCE, licences.toSet())

        licences.forEach { licence ->
            val text = assets.open(licenceTextAsset(licence)).use { it.reader().readText() }
            val drawn = text.words().filterNot { it.matches(DRAWN_WORD) }
            val expected = if (licence == "MPL-2.0") drawn.filterNot { it == "*" } else drawn

            assertEquals(licence, expected, paragraphsOf(text).joinToString(" ").words())
        }
    }

    /**
     * Every text but MPL-2.0's and BSD-3-Clause's has no underline, no frame and no list, so its
     * paragraphs are those of its blank lines alone, each one's lines joined.
     */
    @Test
    fun everyOtherTextSplitsAtItsBlankLinesAlone() {
        val others =
            assets.list("licences")!!.map { it.removeSuffix(".txt") } - "MPL-2.0" - "BSD-3-Clause"
        assertTrue(
            "the texts are $others",
            others.containsAll(listOf(APP_LICENCE, "Apache-2.0", "Unicode-3.0")),
        )

        others.forEach { licence ->
            val text = assets.open(licenceTextAsset(licence)).use { it.reader().readText() }
            val atBlankLines =
                text
                    .split(Regex("""\n\s*\n"""))
                    .map { paragraph -> paragraph.lines().joinToString(" ") { it.trim() }.trim() }
                    .filter { it.isNotEmpty() }
            assertEquals(licence, atBlankLines, paragraphsOf(text))
        }
    }

    /**
     * Each text of the libraries' licences is the one it was taken from, byte for byte, so a text
     * changed or cut short fails here (docs/features/settings-and-menu.md, a licence's text). A new
     * text must be pinned here once it is checked against its source.
     */
    @Test
    fun eachLibraryLicenceTextIsTheOneItWasTakenFrom() {
        PINNED_TEXTS.forEach { (licence, sha256) ->
            val bytes = assets.open(licenceTextAsset(licence)).use { it.readBytes() }
            assertEquals(
                "licences/$licence.txt is not the text it was taken from",
                sha256,
                MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") {
                    "%02x".format(it)
                },
            )
        }
    }

    /**
     * The Apache-2.0 and BSD-3-Clause texts are the libraries' own: the copies in the artefacts on
     * the test classpath, AndroidX's annotation library and the repackaged protobuf runtime.
     */
    @Test
    fun theApacheAndBsdTextsAreTheArtefactsOwn() {
        mapOf(
                "Apache-2.0" to "META-INF/androidx/annotation/annotation/LICENSE.txt",
                "BSD-3-Clause" to
                    "META-INF/androidx/datastore/datastore-preferences-external-protobuf/LICENSE.txt",
            )
            .forEach { (licence, artefactCopy) ->
                val resource =
                    checkNotNull(javaClass.classLoader!!.getResource(artefactCopy)) {
                        "no $artefactCopy on the test classpath"
                    }
                assertEquals(
                    "licences/$licence.txt differs from $artefactCopy",
                    resource.readText(),
                    assets.open(licenceTextAsset(licence)).use { it.reader().readText() },
                )
            }
    }

    /**
     * Each notice reads as docs/features/settings-and-menu.md gives it, with the library it names,
     * word for word, and the document's table gives the same text.
     */
    @Test
    fun eachNoticeReadsAsTheDocumentGivesIt() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val shown =
            readLibraries(assets.open(LICENCES_ASSET))
                .filter { it.notices.isNotEmpty() }
                .associate {
                    "${it.groupId}:${it.artifactId}" to it.notices.map(context::getString)
                }

        assertEquals(NOTICE_TEXTS, shown)
        val document = File(SourceTree.root, "docs/features/settings-and-menu.md").readText()
        NOTICE_TEXTS.values.flatten().forEach { notice ->
            assertTrue("the document's table lacks \"$notice\"", "\"$notice\"" in document)
        }
    }

    /**
     * Each library with a notice is at the version its notice was checked against: a new version
     * fails here until what the notice names is checked again (docs/release.md, what a release
     * carries), and the version here updated.
     */
    @Test
    fun eachLibraryWithANoticeIsTheVersionItsNoticeWasCheckedAgainst() {
        val shipped =
            readLibraries(assets.open(LICENCES_ASSET)).associate {
                "${it.groupId}:${it.artifactId}" to it.version
            }

        assertEquals(NOTICES.map { "${it.groupId}:${it.artifactId}" }.toSet(), CHECKED.keys)
        CHECKED.forEach { (library, checked) ->
            val (version, check) = checked
            assertEquals("$library changed: check $check", version, shipped[library])
        }
    }

    /** The paragraphs of the text the app carries for [licence], read as its page reads them. */
    private fun paragraphsOfAsset(licence: String): List<String> =
        assets.open(licenceTextAsset(licence)).use { paragraphsOf(it.reader().readText()) }

    private fun hasAsset(path: String): Boolean =
        try {
            assets.open(path).close()
            true
        } catch (_: FileNotFoundException) {
            false
        }

    private fun String.words(): List<String> = split(Regex("""\s+""")).filter { it.isNotEmpty() }

    private companion object {
        const val BUILD_FILE = "app/build.gradle.kts"

        /** A licence the build's licence check allows by its address: its address. */
        val ALLOW_URL = Regex("""\ballowUrl\s*\(\s*"([^"]+)"""")

        /** A run of the marks a plain-text file draws lines and boxes with. */
        val RULE = Regex("""---|===|\*\*\*""")

        /** A word that only draws: two or more of one mark. */
        val DRAWN_WORD = Regex("""-{2,}|={2,}|\*{2,}""")

        /**
         * The SHA-256 of each text of the libraries' licences, checked against its source:
         * Apache-2.0 and BSD-3-Clause against the artefacts' copies, MPL-2.0 and Unicode-3.0
         * against the SPDX licence list's plain text.
         */
        val PINNED_TEXTS =
            mapOf(
                "Apache-2.0" to "809fa1ed21450f59827d1e9aec720bbc4b687434fa22283c6cb5dd82a47ab9c0",
                "BSD-3-Clause" to
                    "a01b712fbb30f80b86851468b6fa58e80eab68f69f325e88bbc7ddf47cf1b063",
                "MPL-2.0" to "66a3107d5ad6a058aab753eaac2047ccb2ed0e39465dd0fe5844da3e300d5172",
                "Unicode-3.0" to "f7db81051789b729fea528a63ec4c938fdcb93d9d61d97dc8cc2e9df6d47f2a1",
            )

        /** Each notice, as docs/features/settings-and-menu.md gives it, by the library it names. */
        val NOTICE_TEXTS =
            mapOf(
                "androidx.datastore:datastore-preferences-external-protobuf" to
                    listOf(
                        "Includes Protocol Buffers. Copyright 2008 Google Inc. All rights reserved.",
                    ),
                "com.squareup.okhttp3:okhttp-android" to
                    listOf(
                        "Includes the Public Suffix List, version 2024-11-26_09-06-27_UTC, from " +
                            "https://github.com/publicsuffix/list/blob/" +
                            "bf32ba1ae6228a185ebf297d636f1c6541149c45/public_suffix_list.dat, " +
                            "which is subject to the terms of the Mozilla Public License, v. 2.0.",
                        "Includes data derived from Unicode's IDNA Mapping Table (UTS #46), " +
                            "version 15.1.0. © 2023 Unicode®, Inc.",
                    ),
                "org.jetbrains.kotlin:kotlin-stdlib" to
                    listOf(
                        "Includes code based on the ThreeTenBP project. Copyright (c) " +
                            "2007-present, Stephen Colebourne & Michael Nascimento Santos. All " +
                            "rights reserved.",
                    ),
                "org.jetbrains.kotlinx:atomicfu" to
                    listOf(
                        "kotlinx.atoimcfu library. Copyright 2017 JetBrains s.r.o and respective " +
                            "authors and developers",
                    ),
                "org.jetbrains.kotlinx:kotlinx-coroutines-core" to
                    listOf(
                        "kotlinx.coroutines library. Copyright 2016-2025 JetBrains s.r.o and " +
                            "contributors",
                    ),
                "org.jetbrains.kotlinx:kotlinx-serialization-core" to
                    listOf(
                        "kotlinx.serialization library. Copyright 2017-2019 JetBrains s.r.o and " +
                            "respective authors and developers",
                    ),
            )

        /**
         * The version of each library with a notice that its notice was checked against, and what
         * to check again when it changes.
         */
        val CHECKED =
            mapOf(
                "androidx.datastore:datastore-preferences-external-protobuf" to
                    ("1.3.0" to "protobuf's copyright line in licences_notice_protobuf"),
                "com.squareup.okhttp3:okhttp-android" to
                    ("5.5.1" to
                        "the Public Suffix List version in licences_notice_public_suffix_list " +
                            "(public_suffix_list.dat at OkHttp's tag) and the Unicode data version " +
                            "in licences_notice_unicode_idna (IdnaMappingTable.txt at the tag)"),
                "org.jetbrains.kotlin:kotlin-stdlib" to
                    ("2.5.0" to
                        "Kotlin's license/README.md at its tag for the parts of the standard " +
                            "library under other licences, and licences_notice_threetenbp"),
                "org.jetbrains.kotlinx:atomicfu" to
                    ("0.28.0" to "license/NOTICE.txt at its tag and licences_notice_atomicfu"),
                "org.jetbrains.kotlinx:kotlinx-coroutines-core" to
                    ("1.11.0" to
                        "license/NOTICE.txt at its tag and licences_notice_kotlinx_coroutines"),
                "org.jetbrains.kotlinx:kotlinx-serialization-core" to
                    ("1.13.0" to
                        "license/NOTICE.txt at its tag and licences_notice_kotlinx_serialization"),
            )
    }
}
