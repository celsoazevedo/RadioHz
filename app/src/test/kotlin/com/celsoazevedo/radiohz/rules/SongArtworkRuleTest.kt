package com.celsoazevedo.radiohz.rules

import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

/**
 * docs/data.md, song artwork: a song's picture is asked for only while Song artwork is on. The
 * player keeps the address back while it is off (PlayerState.songArtwork), but the logo store
 * fetches whatever it is asked for, so only the files that ask with that address may ask at all.
 *
 * The heuristic, ignoring comments: in main code outside [ASKING], no call of SongArtwork's
 * constructor, no reference to it, and no alias that hides one.
 */
class SongArtworkRuleTest {
    @Test
    fun onlyThePlayersArtworkAsksForASongsPicture() {
        assertNoViolations(
            rule =
                "Only the player's logo and the media session's artwork may ask for a song's " +
                    "picture (SongArtwork(station, address)).",
            fix =
                "Show it through PlayerLogo, or, if another place must ask, take the address from " +
                    "PlayerState.songArtwork, which is null while Song artwork is off, and name " +
                    "the file here (docs/data.md, song artwork).",
            violations =
                SourceTree.mainSources
                    .filter { it !in ASKING }
                    .flatMap { requestsMade(it, SourceTree.code(it)) },
        )
    }

    /** The list names no file that is gone, or that no longer asks. */
    @Test
    fun everyFileNamedAsks() {
        val idle = ASKING.filter {
            it !in SourceTree.files || requestsMade(it, SourceTree.code(it)).isEmpty()
        }
        if (idle.isNotEmpty()) fail("Allowed to ask for a song's picture, but does not: $idle")
    }

    /** Proves that the check finds what it should and accepts what it should. */
    @Test
    fun theCheckFindsRequestsAndAcceptsTheRest() {
        val found =
            listOf(
                "model = SongArtwork(station, address)",
                "val request = image.SongArtwork (\n    station,\n    address,\n)",
                "addresses.map { SongArtwork(station, it) }",
                "val ask = ::SongArtwork",
                "import com.celsoazevedo.radiohz.data.image.SongArtwork as Picture",
                "typealias Picture = SongArtwork",
            )
        found.forEach { assertEquals(it, 1, requestsMade("Main.kt", it).size) }

        val accepted =
            listOf(
                "import com.celsoazevedo.radiohz.data.image.SongArtwork",
                "data class SongArtwork(val station: Station, val address: String)",
                "fun setSongArtwork(on: Boolean) = write { it.copy(songArtwork = on) }",
                "val artwork = chain.request.data as? SongArtwork ?: return",
                "add(Keyer<SongArtwork> { artwork, _ -> artwork.address })",
                "songArtwork(address)",
            )
        accepted.forEach { assertEquals(it, emptyList<Violation>(), requestsMade("Main.kt", it)) }
    }

    companion object {
        private const val MAIN = "app/src/main/kotlin/com/celsoazevedo/radiohz"

        /** The player's logo, and the media session's artwork. */
        private val ASKING =
            setOf(
                "$MAIN/ui/components/StationLogo.kt",
                "$MAIN/playback/SessionPlayer.kt",
                "$MAIN/playback/StationArtwork.kt",
            )

        private val REQUEST =
            Regex(
                """(?<!\bclass )\bSongArtwork\s*\(|::\s*SongArtwork\b|""" +
                    """\bimport\s+[\w.]*\bSongArtwork\s+as\b|""" +
                    """\btypealias\s+\w+\s*=\s*[\w.]*\bSongArtwork\b""",
            )

        /** Where [code], the comment-free text of [path], asks for a song's picture. */
        fun requestsMade(path: String, code: String): List<Violation> =
            REQUEST.findAll(code).map { violationAt(path, code, it.range.first) }.toList()
    }
}
