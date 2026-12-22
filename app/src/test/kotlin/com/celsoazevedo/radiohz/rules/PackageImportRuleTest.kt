package com.celsoazevedo.radiohz.rules

import com.celsoazevedo.radiohz.rules.SourceTree.BASE_PACKAGE
import org.junit.Test

/**
 * The layers depend one way only: ui on playback and data, playback on data, data on neither. The
 * root package holds the app graph, which holds every layer, so reaching anything in it from data
 * or playback is the same as importing a layer above: a function there could hand ui to data.
 */
class PackageImportRuleTest {
    @Test
    fun dataDoesNotUsePlaybackOrUi() {
        assertLayerDoesNotUse(layer = "data", forbidden = listOf("playback", "ui"))
    }

    @Test
    fun playbackDoesNotUseUi() {
        assertLayerDoesNotUse(layer = "playback", forbidden = listOf("ui"))
    }

    /**
     * The two services alone, which Android builds, reach the Application: for the player and for
     * the alarms (docs/architecture.md). The app's resources, R, are not code and may be used.
     */
    @Test
    fun dataAndPlaybackDoNotReachTheRootPackage() {
        val violations =
            (filesIn("data") + filesIn("playback"))
                .filter { it !in SERVICES }
                .flatMap { rootPackageUses(it, SourceTree.code(it)) }
        assertNoViolations(
            rule =
                "The data and playback packages must not use ${APP_GRAPH_TYPES.joinToString()} " +
                    "or anything else in $BASE_PACKAGE other than R; only " +
                    "playback/PlaybackService.kt and playback/AlarmService.kt may reach the " +
                    "Application.",
            fix =
                "Take what is needed as a constructor parameter from the graph that builds you, " +
                    "or move shared code down into data.",
            violations = violations,
        )
    }

    private fun assertLayerDoesNotUse(layer: String, forbidden: List<String>) {
        // Matches imports and fully qualified names of the forbidden packages and their
        // subpackages.
        val reference =
            Regex("""\b${Regex.escape(BASE_PACKAGE)}\.(${forbidden.joinToString("|")})\b""")
        val violations =
            filesIn(layer).flatMap { path ->
                linesMatching(path) { reference.containsMatchIn(it) }
            }

        assertNoViolations(
            rule =
                "The $layer package must not use ${forbidden.joinToString(" or ") { "$BASE_PACKAGE.$it" }}.",
            fix =
                "Move the shared code down a layer (ui -> playback -> data), or pass what is needed " +
                    "in from the layer above.",
            violations = violations,
        )
    }

    /** Main sources in [layer]'s package and its subpackages. */
    private fun filesIn(layer: String): List<String> {
        val layerPackage = "$BASE_PACKAGE.$layer"
        return SourceTree.mainSources.filter { path ->
            val pkg = SourceTree.packageOf(path)
            pkg == layerPackage || pkg?.startsWith("$layerPackage.") == true
        }
    }

    companion object {
        val SERVICES =
            listOf("PlaybackService", "AlarmService").map {
                "app/src/main/kotlin/com/celsoazevedo/radiohz/playback/$it.kt"
            }

        val APP_GRAPH_TYPES = listOf("RadioHzApplication", "RadioHzGraph", "AppGraph")

        /**
         * Where [code], the comment-free text of [path], names one of [APP_GRAPH_TYPES], or names
         * anything in the root package other than its subpackages and R, by import or in full, or
         * casts the Application to anything, which reaches the graph through an interface it
         * implements. Text in string literals, such as an action name, is not a reference.
         */
        fun rootPackageUses(path: String, code: String): List<Violation> =
            (APP_GRAPH_NAMES.findAll(code) +
                    ROOT_REFERENCE.findAll(codeOf(code, blankStrings = true)) +
                    APPLICATION_CAST.findAll(code))
                .map { it.range.first }
                .sorted()
                .map { violationAt(path, code, it) }
                .distinctBy { it.line }
                .toList()

        private val APP_GRAPH_NAMES = Regex("""\b(${APP_GRAPH_TYPES.joinToString("|")})\b""")

        private val APPLICATION_CAST =
            Regex(
                """\b(?:application|applicationContext|getApplication\s*\(\s*\)|""" +
                    """getApplicationContext\s*\(\s*\))\s+as\??\s""",
            )

        private val ROOT_REFERENCE =
            Regex("""\b${Regex.escape(BASE_PACKAGE)}\s*\.\s*(?!(data|playback|ui|R)\b)[\w*`]""")
    }
}
