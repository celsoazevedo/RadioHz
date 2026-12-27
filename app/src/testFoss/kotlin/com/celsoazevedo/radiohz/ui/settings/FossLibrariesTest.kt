package com.celsoazevedo.radiohz.ui.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The foss flavour, for GitHub and F-Droid, ships no Google Play services, Firebase or other Google
 * library under Google's own terms, and nothing under a licence without an SPDX identifier. The
 * licence check allows Google's terms by address for every variant, since it cannot tell the
 * flavours apart, so this is what keeps them to the play flavour (docs/release.md, what a release
 * carries). It reads the list of libraries the build bundles in the debug build, which holds the
 * release's libraries and the debug build's tools besides.
 */
@RunWith(AndroidJUnit4::class)
class FossLibrariesTest {
    private val libraries =
        readLibraries(
            ApplicationProvider.getApplicationContext<Context>().assets.open(LICENCES_ASSET),
        )

    @Test
    fun noGoogleLibraryUnderGooglesTerms() {
        assertTrue("the list names no library", libraries.isNotEmpty())
        assertEquals(
            emptyList<String>(),
            libraries
                .filter { library -> GOOGLE_GROUPS.any { library.groupId.startsWith(it) } }
                .map { "${it.groupId}:${it.artifactId}" },
        )
    }

    @Test
    fun everyLicenceHasAnSpdxIdentifier() {
        assertEquals(
            emptyList<String>(),
            libraries
                .filter { it.unknownLicenses.isNotEmpty() }
                .map { "${it.groupId}:${it.artifactId}: ${it.unknownLicenses}" },
        )
    }

    private companion object {
        /** The groups of Google Play services, Firebase and the data transport they log through. */
        val GOOGLE_GROUPS =
            listOf(
                "com.google.android.gms",
                "com.google.firebase",
                "com.google.android.datatransport",
            )
    }
}
