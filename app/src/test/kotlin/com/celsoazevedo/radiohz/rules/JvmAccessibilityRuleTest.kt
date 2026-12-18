package com.celsoazevedo.radiohz.rules

import org.junit.Test

/**
 * Compose's built-in accessibility checks only log a warning under Robolectric and check nothing,
 * so a JVM test that relies on them passes without testing anything: enabling them sets no
 * validator, and asking for them then does nothing. JVM tests use assertAccessible() from the
 * testing package instead; the built-in checks run in src/androidTest only.
 */
class JvmAccessibilityRuleTest {
    @Test
    fun jvmTestsDoNotCallComposeAccessibilityChecks() {
        val violations =
            SourceTree.files
                .filter { it.startsWith("app/src/test/") && it.endsWith(".kt") }
                .flatMap { path -> accessibilityChecks(path, SourceTree.read(path)) }
        assertNoViolations(
            rule =
                "${FUNCTIONS.joinToString(" and ") { "$it()" }} do nothing under Robolectric and " +
                    "must not be called in src/test.",
            fix = "Use assertAccessible() from com.celsoazevedo.radiohz.testing in JVM tests.",
            violations = violations,
        )
    }

    companion object {
        // Split so that this file does not match its own rule.
        val FUNCTIONS =
            listOf("enableAccessibility" + "Checks", "tryPerformAccessibility" + "Checks")

        private val CALL = Regex("""\b(${FUNCTIONS.joinToString("|")})\s*\(""")

        /** Each line of [text], the source at [path], that calls Compose's accessibility checks. */
        fun accessibilityChecks(path: String, text: String): List<Violation> =
            text.lines().mapIndexedNotNull { index, line ->
                if (CALL.containsMatchIn(line)) Violation(path, index + 1, line) else null
            }
    }
}
