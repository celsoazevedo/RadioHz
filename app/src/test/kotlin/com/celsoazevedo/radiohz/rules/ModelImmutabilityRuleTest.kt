package com.celsoazevedo.radiohz.rules

import org.junit.Test

/**
 * The model types and the player's state are immutable: screens and Compose rely on it (Compose is
 * told they are stable in app/compose-stability.conf), and long lists share their items freely.
 */
class ModelImmutabilityRuleTest {
    @Test
    fun modelTypesHoldOnlyReadOnlyValues() {
        val violations =
            SourceTree.mainSources
                .filter { path -> PATHS.any { path.startsWith(it) } }
                .flatMap { path -> mutableHoldings(path, SourceTree.read(path)) }
        assertNoViolations(
            rule =
                "Model types and the player's state hold only val properties of immutable types.",
            fix = "Use val, List, Set or Map, and copy() to change a value.",
            violations = violations,
        )
    }

    companion object {
        private val PATHS =
            listOf(
                "app/src/main/kotlin/com/celsoazevedo/radiohz/data/model/",
                "app/src/main/kotlin/com/celsoazevedo/radiohz/playback/PlayerState.kt",
            )

        /**
         * A var; a mutable collection, by its type or the function that makes one, in any case
         * (MutableList, mutableMapOf, hashMapOf, ArrayDeque); an array of any kind (IntArray,
         * arrayOf); and the JDK's other mutable holders (the atomics, StringBuilder, Date).
         */
        private val FORBIDDEN =
            listOf(
                Regex("""\bvar\b"""),
                Regex("""\b(?i:mutable)\w*"""),
                Regex("""\w*(?i:array)\w*"""),
                Regex(
                    """\b(\w*(HashMap|HashSet|LinkedList|Deque|TreeMap|TreeSet)|""" +
                        """(hash|linked|sorted)(Map|Set)Of|Atomic\w+|StringBuilder|Date|Calendar)\b""",
                ),
            )

        /**
         * Each line of [text], the source at [path], outside comments, that holds a mutable value.
         */
        fun mutableHoldings(path: String, text: String): List<Violation> =
            text.lines().mapIndexedNotNull { index, line ->
                val code = line.trim()
                val found =
                    !code.startsWith("*") &&
                        !code.startsWith("//") &&
                        FORBIDDEN.any { it.containsMatchIn(code) }
                if (found) Violation(path, index + 1, line) else null
            }
    }
}
