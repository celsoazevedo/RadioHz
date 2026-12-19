package com.celsoazevedo.radiohz.rules

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * docs/quality.md, build: a regular expression in main code is one Android can compile. Android
 * compiles patterns with ICU, the JVM tests with the JDK's own engine, and ICU refuses the JDK's
 * flag for Unicode character classes, so such a pattern passes every JVM test and throws on the
 * device when its class loads, which can be at start-up.
 *
 * The heuristic, ignoring comments: in main code, no inline flag group holds `U`, as `(?U)` or
 * `(?iU:`, and `UNICODE_CHARACTER_CLASS` appears nowhere. Write the classes out instead, as
 * `[\s\p{Z}]` for white space of any kind, which both engines read alike.
 */
class RegexRuleTest {
    @Test
    fun mainCodeUsesNoRegexFlagAndroidRefuses() {
        assertNoViolations(
            rule = "Main code must not use regular expression flags Android's ICU refuses.",
            fix =
                "Write the character class out, as [\\s\\p{Z}] for white space of any kind, in " +
                    "place of (?U) or UNICODE_CHARACTER_CLASS (docs/quality.md, build).",
            violations = SourceTree.mainSources.flatMap { refusedFlags(it, SourceTree.code(it)) },
        )
    }

    /** Proves that the check finds what it should and accepts what it should. */
    @Test
    fun theCheckFindsTheUnicodeFlagAndAcceptsOtherPatterns() {
        val found =
            listOf(
                "Regex(\"(?U)\\\\s+\")",
                "Regex(\"(?iU)word\")",
                "Regex(\"(?Ui:word)\")",
                "Pattern.compile(p, Pattern.UNICODE_CHARACTER_CLASS)",
            )
        found.forEach { assertEquals(it, 1, refusedFlags("Main.kt", it).size) }

        val accepted =
            listOf(
                "Regex(\"[\\\\s\\\\p{Z}]+\")",
                "Regex(\"(?i)word\")",
                "Regex(\"(?:Upper)\")",
                "Regex(\"(?<Unit>\\\\d+)\")",
            )
        accepted.forEach { assertEquals(it, emptyList<Violation>(), refusedFlags("Main.kt", it)) }
    }

    companion object {
        /** An inline flag group, `(?flags)` or `(?flags:`, whose flags hold `U`. */
        private val UNICODE_FLAG = Regex("""\(\?[a-zA-Z]*U[a-zA-Z]*[):]""")
        private val UNICODE_CONSTANT = Regex("""\bUNICODE_CHARACTER_CLASS\b""")

        /** Where [code], the comment-free text of [path], uses a flag ICU refuses. */
        fun refusedFlags(path: String, code: String): List<Violation> =
            (UNICODE_FLAG.findAll(code) + UNICODE_CONSTANT.findAll(code))
                .map { it.range.first }
                .sorted()
                .map { violationAt(path, code, it) }
                .distinct()
                .toList()
    }
}
