package com.celsoazevedo.radiohz.rules

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Google Play's JVM tests run only the classes app/play-tests.txt names (docs/testing.md, Google
 * Play's JVM tests). This runs among the FOSS version's, which run every shared class, and keeps
 * the list whole: it names every test class of app/src/testPlay, every shared one whose result can
 * differ between the versions, and no class that is not there.
 *
 * The two versions' code differs in what casts to a Chromecast, made in PlaybackGraph, and in the
 * version's name, which About and the debug log's header show. Their merged manifests and lists of
 * libraries differ too. So, ignoring comments and the text of strings, a shared test class can
 * differ when its file
 * - gives Robolectric an application (`@Config(application = ...)`), as each test that starts the
 *   app on its real graph does;
 * - names the real graph or what makes it, `BuildConfig`, About's view model, the asset with the
 *   list of libraries, or `getPackageInfo`, which reads the merged manifest;
 * - reads the release's merged manifest, by the property the build passes its path in.
 *
 * A test class is one outside any other whose name ends in "Test". A file is taken whole, so each
 * test class in it must be on the list.
 */
class PlayTestsRuleTest {
    @Test
    fun theListNamesEveryClassThatCanDiffer() {
        assertNoViolations(
            rule =
                "Google Play's JVM tests run only the classes $LIST names, so it must name every " +
                    "test class of app/src/testPlay, and every shared one whose result can " +
                    "differ between the two versions.",
            fix = "Add to $LIST, by full name, the test classes of each file below.",
            violations =
                SourceTree.jvmTests.flatMap { path ->
                    unlisted(path, SourceTree.read(path), LISTED)
                },
        )
    }

    @Test
    fun theListNamesNoClassThatIsNotThere() {
        val classes =
            SourceTree.jvmTests
                .filter { it.startsWith(SHARED) || it.startsWith(PLAY) }
                .flatMap { testClasses(SourceTree.read(it)) }
                .toSet()
        assertNoViolations(
            rule = "$LIST must name only test classes of app/src/test and app/src/testPlay.",
            fix = "Correct the name, or remove it if its class is gone.",
            violations = linesMatching(LIST) { line -> names(line).any { it !in classes } },
        )
    }

    /** Proves that the check finds what it should and accepts what it should. */
    @Test
    fun theCheckFindsClassesThatCanDiffer() {
        val body = "\nclass ExampleTest {\n    fun test() {\n        %s\n    }\n}\n"
        val lines = { path: String, source: String, listed: Set<String> ->
            unlisted(path, "package a.b\n$source", listed).map { it.line }
        }
        val found =
            listOf(
                "PlaybackGraph(context, data)",
                "RadioHzGraph(this, data)",
                "val app = context as RadioHzApplication",
                "override fun createGraph() = graph",
                "createCastOutput(context, scope)",
                "assertEquals(\"foss\", BuildConfig.FLAVOR)",
                "readLibraries(assets.open(LICENCES_ASSET))",
                "AboutViewModel(settings, documents, { header })",
                "packages.getPackageInfo(name, 0)",
                "System.getProperty(\"radiohz.releaseManifest\")",
            )
        for (code in found) {
            val source = body.format(code)
            assertEquals(code, listOf(5), lines("${SHARED}ExampleTest.kt", source, emptySet()))
            val listed = setOf("a.b.ExampleTest")
            assertEquals(code, emptyList<Int>(), lines("${SHARED}ExampleTest.kt", source, listed))
        }

        // The tests that start the app name only another test's application.
        val configured =
            listOf(
                "@Config(application = AppStartTest.App::class)",
                "@Config(\n    sdk = [29, 31],\n    application = AppStartTest.App::class,\n)",
                "@org.robolectric.annotation.Config(application = AppStartTest.App::class)",
            )
        for (annotation in configured) {
            val source = "$annotation\nclass ExampleTest"
            assertEquals(annotation, 2, lines("${SHARED}E.kt", source, emptySet()).single())
        }

        val accepted =
            listOf(
                "DataGraph(context)",
                "TestAppGraph()",
                "// PlaybackGraph(context, data)",
                "val text = \"BuildConfig\"",
            )
        for (code in accepted) {
            val source = body.format(code)
            assertEquals(code, emptyList<Int>(), lines("${SHARED}E.kt", source, emptySet()))
        }
        val windowed = "@Config(qualifiers = \"w411dp\", sdk = [29])\nclass ExampleTest"
        assertEquals(emptyList<Int>(), lines("${SHARED}E.kt", windowed, emptySet()))

        // Google Play's own are all on the list, and the FOSS version's need not be.
        val own = "\nclass ExampleTest"
        assertEquals(listOf(1), lines("${PLAY}E.kt", own, emptySet()))
        assertEquals(emptyList<Int>(), lines("${PLAY}E.kt", own, setOf("a.b.ExampleTest")))
        assertEquals(emptyList<Int>(), lines("app/src/testFoss/E.kt", own, emptySet()))

        // Each test class of the file counts, and what holds no tests does not.
        val several = "val graph: RadioHzGraph\nclass OneTest\nopen class TwoTest : Walks()"
        assertEquals(listOf(2), lines("${SHARED}E.kt", several, setOf("a.b.OneTest")))
        val both = setOf("a.b.OneTest", "a.b.TwoTest")
        assertEquals(emptyList<Int>(), lines("${SHARED}E.kt", several, both))
        val helper = "val graph: RadioHzGraph\nabstract class Walks\nclass App"
        assertEquals(emptyList<Int>(), lines("${SHARED}E.kt", helper, emptySet()))
    }

    companion object {
        /** The list, which app/build.gradle.kts reads too. */
        const val LIST = "app/play-tests.txt"
        private const val SHARED = "app/src/test/"
        private const val PLAY = "app/src/testPlay/"

        private val LISTED by lazy { SourceTree.read(LIST).lines().flatMap(::names).toSet() }

        /** The class that [line] of the list names, or none: a comment or an empty line. */
        private fun names(line: String): List<String> =
            listOf(line).filter { it.isNotBlank() && !it.startsWith("#") }

        /**
         * Where [source], the JVM test at [path], first shows that Google Play's tests must run it,
         * when a test class in it is not among [listed].
         */
        fun unlisted(path: String, source: String, listed: Set<String>): List<Violation> {
            if (testClasses(source).all { it in listed }) return emptyList()
            val at =
                when {
                    path.startsWith(PLAY) -> 0
                    path.startsWith(SHARED) -> firstSign(source)
                    else -> null
                }
            return listOfNotNull(at?.let { violationAt(path, source, it) })
        }

        /** The full names of the test classes that [source] declares outside any other class. */
        private fun testClasses(source: String): List<String> {
            val code = codeOf(source, blankStrings = true)
            val start = PACKAGE.find(code)?.let { "${it.groupValues[1]}." }.orEmpty()
            return TEST_CLASS.findAll(code).map { start + it.groupValues[1] }.toList()
        }

        /** Where [source], a shared JVM test, first shows that the versions can differ in it. */
        private fun firstSign(source: String): Int? {
            val code = codeOf(source, blankStrings = true)
            val applications =
                CONFIG.findAll(code).filter { config ->
                    callArguments(code, config.range.last).any { APPLICATION.matchesAt(it.text, 0) }
                }
            val manifests = RELEASE_MANIFEST.findAll(codeOf(source))
            return (applications + NAMES.findAll(code) + manifests).minOfOrNull { it.range.first }
        }

        private val PACKAGE = Regex("""^package\s+([\w.]+)""", RegexOption.MULTILINE)
        private val TEST_CLASS = Regex("""^(?:[a-z]+ )*class (\w+Test)\b""", RegexOption.MULTILINE)
        private val CONFIG = Regex("""@(?:[\w.]+\.)?Config\s*\(""")
        private val APPLICATION = Regex("""application\s*=""")
        private val NAMES =
            Regex(
                """\b(PlaybackGraph|RadioHzGraph|RadioHzApplication|createGraph|createCastOutput|""" +
                    """BuildConfig|LICENCES_ASSET|AboutViewModel|getPackageInfo)\b""",
            )
        private val RELEASE_MANIFEST = Regex("""\bgetProperty\s*\(\s*"radiohz\.releaseManifest"""")
    }
}
