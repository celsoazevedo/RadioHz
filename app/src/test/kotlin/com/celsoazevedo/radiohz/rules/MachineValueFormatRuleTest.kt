package com.celsoazevedo.radiohz.rules

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * An ID built from a number, such as a station's UUID, is formatted with Locale.ROOT: in the
 * default locale, a phone or a test in Arabic writes its digits as "٠٠١", and the ID no longer
 * matches the one written in Western digits (docs/testing.md, the static rules). Main code, JVM
 * tests and device tests alike.
 */
class MachineValueFormatRuleTest {
    @Test
    fun idsAreFormattedWithTheRootLocale() {
        val sources =
            SourceTree.files.filter {
                it.startsWith("app/src/") && it.endsWith(".kt") && !it.startsWith(RULES)
            }
        assertNoViolations(
            rule =
                "A string that builds an ID from a number, a literal with a UUID's dashes and a " +
                    "%d conversion, is formatted with Locale.ROOT, so its digits are Western in " +
                    "every locale.",
            fix = "Write \"00000000-0000-4000-8000-%012d\".format(Locale.ROOT, n).",
            violations = sources.flatMap { idsInTheDefaultLocale(it, SourceTree.read(it)) },
        )
    }

    @Test
    fun theCheckFindsItsFaults() {
        val text =
            """
            val a = "00000000-0000-4000-8000-%012d".format(n)
            val b = "00000000-0000-4000-8000-%012d".format(Locale.ROOT, n)
            val c = "Station %04d".format(n)
            val d = "0a1b2c3d-0000-4000-8000-1000000000%02d"
                .format(n)
            """
                .trimIndent()
        assertEquals(listOf(1, 4), idsInTheDefaultLocale("A.kt", text).map { it.line })
    }

    companion object {
        /** The rules' own sources, whose fixtures hold the faults on purpose. */
        private const val RULES = "app/src/test/kotlin/com/celsoazevedo/radiohz/rules/"

        /** A literal with a UUID's dashes and a %d conversion, then format( without a locale. */
        private val ID_FORMAT =
            Regex(""""[^"\n]*[0-9a-f]{4}-[^"\n]*%\d*d[^"\n]*"\s*\.format\((?!\s*Locale\.ROOT)""")

        fun idsInTheDefaultLocale(path: String, text: String): List<Violation> =
            ID_FORMAT.findAll(text).map { violationAt(path, text, it.range.first) }.toList()
    }
}
