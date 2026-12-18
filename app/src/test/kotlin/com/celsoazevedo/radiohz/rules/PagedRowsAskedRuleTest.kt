package com.celsoazevedo.radiohz.rules

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * docs/architecture.md, paged lists: every list of paged items asks each new read of them for the
 * rows on screen it has not loaded (`AskForRowsOnScreen`), or rows asked for while a read runs stay
 * unloaded until the user scrolls.
 *
 * The heuristic, over the main sources, ignoring comments and the text of string literals: a lazy
 * list's or grid's `items` call whose `count` is an `itemCount`, which only paged items have among
 * the app's lists, is in a file that calls `AskForRowsOnScreen`.
 */
class PagedRowsAskedRuleTest {
    @Test
    fun everyListOfPagedItemsAsksForTheRowsOnScreen() {
        assertNoViolations(
            rule =
                "A list of paged items must ask each new read for the rows on screen it has not " +
                    "loaded (docs/architecture.md, paged lists).",
            fix = "Call AskForRowsOnScreen(items, state) beside the lazy list or grid.",
            violations =
                SourceTree.mainSources.flatMap {
                    unasked(it, codeOf(SourceTree.read(it), blankStrings = true))
                },
        )
    }

    /** Proves that the check finds what it should and accepts what it should. */
    @Test
    fun theCheckFindsPagedListsThatDoNotAsk() {
        val paged =
            "LazyColumn {\n    items(count = rows.itemCount, key = rows.itemKey { it }) {}\n}\n"
        assertEquals(1, unasked(EXAMPLE, paged).size)
        assertEquals(1, unasked(EXAMPLE, "items(\n    rows.itemCount,\n) { }\n").size)
        assertEquals(1, unasked(EXAMPLE, "items(key = { it }, count = rows.itemCount) {}\n").size)
        // Named only in a comment, which the rule reads blanked.
        assertEquals(1, unasked(EXAMPLE, codeOf("// AskForRowsOnScreen(rows, state)\n$paged")).size)

        assertEquals(0, unasked(EXAMPLE, "AskForRowsOnScreen(rows, state)\n$paged").size)
        // Lists that are not paged.
        assertEquals(0, unasked(EXAMPLE, "items(count = rows.size) {}\nitems(rows) {}\n").size)
        assertEquals(0, unasked(EXAMPLE, "items(rows, key = { it.itemCount }) {}\n").size)
    }

    private companion object {
        const val EXAMPLE = "Example.kt"

        private val ITEMS = Regex("""(?<![\w.])items\s*\(""")

        /** The count of paged items, as an argument by position. */
        private val PAGED_COUNT = Regex("""^[\w.]+\.itemCount$""")

        /** The count of paged items, as a named argument. */
        private val NAMED_COUNT = Regex("""^count\s*=\s*[\w.]+\.itemCount$""")

        /**
         * Where [code], the text of [path] with comments and literals blanked, lays out paged items
         * without calling `AskForRowsOnScreen`.
         */
        fun unasked(path: String, code: String): List<Violation> {
            if (Regex("""\bAskForRowsOnScreen\s*\(""").containsMatchIn(code)) return emptyList()
            return ITEMS.findAll(code)
                .filter { call ->
                    callArguments(code, call.range.last).withIndex().any { (index, argument) ->
                        NAMED_COUNT.matches(argument.text) ||
                            (index == 0 && PAGED_COUNT.matches(argument.text))
                    }
                }
                .map { violationAt(path, code, it.range.first) }
                .toList()
        }
    }
}
