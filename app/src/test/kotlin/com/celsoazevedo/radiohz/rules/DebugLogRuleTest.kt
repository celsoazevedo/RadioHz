package com.celsoazevedo.radiohz.rules

import com.celsoazevedo.radiohz.testing.DebugLogLines
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * docs/features/settings-and-menu.md, the debug log: every line starts with its area, one of
 * [DebugLogLines.AREAS], a colon and a space. The tests that collect lines see only those they have
 * the app write; this rule sees every call.
 *
 * The heuristic, over the main sources of both flavours, ignoring comments: what `DebugLog.add` is
 * given must be seen, where it is called, to start with an area. That is a string literal that
 * does, with whatever templates and `+` after it, or an `if` or a `when` each of whose branches is
 * one. Anything else is refused, whatever it holds: a variable, a call, a literal with a call on
 * it, an `if` without an `else`. So is any way to `add` that hides the call: a reference to it, an
 * import of it or of the log under another name, or the log given to something else.
 *
 * `castLog`, `relayLog` and `dlnaLog` (playback/cast/CastLog.kt) take a line without its area:
 * their own calls of `DebugLog.add` put it first, and are held to the rule as any other. They also
 * take the numeric addresses out of it, so no other file writes a line of theirs.
 */
class DebugLogRuleTest {
    @Test
    fun everyLineStartsWithItsArea() {
        assertNoViolations(
            rule =
                "Each line given to DebugLog.add must be seen to start with its area: " +
                    DebugLogLines.AREAS.joinToString { "\"$it: \"" } +
                    ".",
            fix =
                "Write the area at the start of the string in the call, in each branch of an if " +
                    "or a when, and call DebugLog.add itself; for casting call castLog, " +
                    "relayLog or dlnaLog, which put it on " +
                    "(docs/features/settings-and-menu.md, the debug log).",
            violations =
                SourceTree.mainSources.flatMap { linesWithoutArea(it, SourceTree.read(it)) },
        )
    }

    /** Proves that the check finds what it should and accepts what it should. */
    @Test
    fun theCheckFindsLinesWithoutAnAreaAndAcceptsThoseWithOne() {
        val found =
            listOf(
                "DebugLog.add(\"connected\")",
                "DebugLog.add(\"phone: connected\")",
                "DebugLog.add(\"relay sending\")",
                "DebugLog.add(\"relay:sending\")",
                "DebugLog.add(\"\$area: sending\")",
                "DebugLog.add(line)",
                "DebugLog.add(\"\" + line)",
                "DebugLog.add(line + \"relay: sending\")",
                "DebugLog.add(lineOf(\"relay: sending\"))",
                "DebugLog.add(\"relay: sending\".substringAfter(' '))",
                "DebugLog.add(\"relay: sending\"\n    .removePrefix(\"relay: \"))",
                "DebugLog.add(line ?: \"relay: sending\")",
                "DebugLog.add(if (on) \"relay: on\" else \"off\")",
                "DebugLog.add(if (on) \"on\" else \"relay: off\")",
                "DebugLog.add(if (on) \"relay: on\" else line)",
                "DebugLog.add((if (on) \"relay: on\" else \"relay: off\").drop(7))",
                "DebugLog.add(when { on -> \"relay: on\"\n    else -> \"off\" })",
                "DebugLog.add(when (a) { 1 -> \"on\"\n    else -> \"relay: off\" })",
                "DebugLog.add(when { on -> \"relay: on\"\n    else -> \"relay: off\" }.drop(7))",
                "DebugLog.add(when { on -> { log(); \"relay: on\" }\n    else -> \"relay: off\" })",
                "lines.collect(DebugLog::add)",
                "with(DebugLog) { add(\"relay: on\") }",
                "val log = DebugLog",
                "import com.celsoazevedo.radiohz.data.DebugLog as Log",
                "import com.celsoazevedo.radiohz.data.DebugLog.add",
                // A template's code is code.
                "val s = \"\${DebugLog.add(line)}\"",
            )
        found.forEach { assertEquals("Not found in: $it", 1, linesWithoutArea("a.kt", it).size) }

        val accepted =
            DebugLogLines.AREAS.map { "DebugLog.add(\"$it: something\")" } +
                listOf(
                    "DebugLog.add(\"relay: \$sent\")",
                    "DebugLog.add(\"relay: ended: \${end?.why ?: \"not known\"}\")",
                    "DebugLog.add(\"relay: on\" + how?.let { \": \$it\" }.orEmpty())",
                    "DebugLog.add(\n    \"relay: on, \" +\n        if (a) \"kept\" else \"gone\",\n)",
                    "DebugLog.add(\"\"\"relay: \"on\" \"\"\")",
                    "DebugLog.add(if (a(b)) \"relay: on\" else \"relay: off\")",
                    "DebugLog.add(if (a) { \"relay: on\" } else { \"relay: off\" })",
                    "DebugLog.add(if (a) \"relay: a\" else if (b) \"relay: b\" else \"cast: c\")",
                    "DebugLog.add(\n    when {\n        a != null && b ->\n" +
                        "            \"alarms: a \${b(\"c\")}\"\n        c -> \"alarms: b: \" +\n" +
                        "            \"why\"\n        else -> \"alarms: c\"\n    },\n)",
                    "a.also { DebugLog.add(\"relay: \$it\") }",
                    "data.DebugLog.add(\"relay: on\")",
                    "if (DebugLog.on.value) DebugLog.keep(false, file)",
                    "import com.celsoazevedo.radiohz.data.DebugLog\n",
                    "// DebugLog.add(line)",
                    "val s = \"DebugLog.add(line)\"",
                    "castLog(line)",
                    "others.add(line)",
                )
        accepted.forEach {
            assertEquals("Wrongly found: $it", emptyList<Violation>(), linesWithoutArea("a.kt", it))
        }
    }

    /** Text that starts with one of casting's areas is a line for the log, whoever is given it. */
    @Test
    fun onlyCastingsOwnFunctionsWriteItsLines() {
        assertNoViolations(
            rule = "Lines of casting reach the debug log without numeric addresses.",
            fix =
                "Call castLog, relayLog or dlnaLog, which take them out, with the line without " +
                    "its area (docs/features/settings-and-menu.md, the debug log).",
            violations =
                SourceTree.mainSources
                    .filterNot { it == CAST_LOG }
                    .flatMap { castingsLines(it, SourceTree.read(it)) },
        )
        assertEquals(3, castingsLines(CAST_LOG, SourceTree.read(CAST_LOG)).size)
        listOf("cast", "relay", "DLNA").forEach {
            assertEquals(1, castingsLines("a.kt", "DebugLog.add(\"$it: \$e\")").size)
        }
        assertEquals(emptyList<Violation>(), castingsLines("a.kt", "castLog(\"\$e\") // \"cast: "))
    }

    /**
     * What takes the addresses out is given text from the network, which may only look like an
     * address: to ask Android what it is would look it up as a name, which ends the app on the main
     * thread. The JDK refuses such text without a look-up, so no JVM test shows it. So the file
     * uses nothing but the log and Kotlin itself.
     */
    @Test
    fun whatTakesTheAddressesOutCannotLookANameUp() {
        assertNoViolations(
            rule = "The file of castLog, relayLog and dlnaLog must use nothing but the debug log.",
            fix = "Take every address out by the pattern alone, and ask nothing of it.",
            violations = othersUsed(CAST_LOG, SourceTree.read(CAST_LOG)),
        )
        listOf(
                "import com.celsoazevedo.radiohz.data.numericHost",
                "import java.net.*",
                "val a = java.net.InetAddress.getByName(text)",
                "val a = \"\${okhttp3.HttpUrl.parse(text)}\"",
            )
            .forEach { assertEquals("Not found in: $it", 1, othersUsed("a.kt", it).size) }
        assertEquals(
            emptyList<Violation>(),
            othersUsed(
                "a.kt",
                "package com.celsoazevedo.radiohz\nimport com.celsoazevedo.radiohz.data.DebugLog\n" +
                    "// java.net\nval a = \"java.net\"",
            ),
        )
    }

    /** The log's own file calls `add` by its bare name. */
    @Test
    fun theLogsOwnCallsAreHeldToIt() {
        val log = { line: String ->
            "object DebugLog {\n    fun add(line: String) { lines.add(line) }\n    init { add($line) }\n}"
        }
        assertEquals(emptyList<Violation>(), linesWithoutArea(LOG, log("\"debug log: on\"")))
        assertEquals(listOf(3), linesWithoutArea(LOG, log("\"on\"")).map { it.line })
    }

    /** A line is named where it lacks its area: the branch, not the call. */
    @Test
    fun theBranchWithoutAnAreaIsNamed() {
        val source =
            "DebugLog.add(\n    when {\n        a -> \"relay: a\"\n        else -> \"b\"\n    },\n)"
        assertEquals(listOf(4), linesWithoutArea("a.kt", source).map { it.line })
    }

    companion object {
        private const val LOG = "app/src/main/kotlin/com/celsoazevedo/radiohz/data/DebugLog.kt"

        private const val CAST_LOG =
            "app/src/main/kotlin/com/celsoazevedo/radiohz/playback/cast/CastLog.kt"

        private val CASTINGS_LINE = Regex(""""(cast|relay|DLNA): """)

        /** Where [source], the text of [path], writes a line of casting's. */
        private fun castingsLines(path: String, source: String): List<Violation> =
            CASTINGS_LINE.findAll(codeOf(source))
                .map { violationAt(path, source, it.range.first) }
                .toList()

        /** The start of a package's name, as in an import or a name in full. */
        private val PACKAGE =
            Regex("""(?<![\w.])(com|java|javax|android|androidx|okhttp3|okio)\.""")

        /** Where [source], the text of [path], names something of a package but the debug log. */
        private fun othersUsed(path: String, source: String): List<Violation> =
            PACKAGE.findAll(codeOf(source, blankStrings = true))
                .map { violationAt(path, source, it.range.first) }
                .filterNot { it.text.startsWith("package ") || IMPORT.matches(it.text) }
                .toList()

        private val NAMED = Regex("""\bDebugLog\b""")

        /** What may follow the log's name besides a call of `add`: the end of an import, too. */
        private val OTHER_USE = Regex("""\s*\.\s*(on|keep|resume|writeReport)\b""")
        private val IMPORT = Regex("""^\s*import [\w.]+\.DebugLog\s*$""")
        private val ADD = Regex("""\s*\.\s*add\s*\(""")

        /** `add(...)` by its bare name, but not its declaration. */
        private val OWN_ADD = Regex("""(?<![.\w])(?<!\bfun )add\s*\(""")

        /** The quotes that open a string literal, and the area it starts with. */
        private val STARTS_WITH_AREA =
            Regex(
                "(\"\"\"|\")(${DebugLogLines.AREAS.joinToString("|", transform = Regex::escape)}): ",
            )

        private val IF = Regex("""if\s*\(""")
        private val ELSE = Regex("""else\b(?!\s*->)""")
        private val WHEN = Regex("""when\s*[({]""")

        /** Where [source], the text of [path], gives the log a line not seen to have its area. */
        fun linesWithoutArea(path: String, source: String): List<Violation> {
            val code = codeOf(source)
            // The names are looked for with the literals' text blanked, at the same offsets.
            val names = codeOf(source, blankStrings = true)
            val uses =
                NAMED.findAll(names).mapNotNull { name ->
                    val after = name.range.last + 1
                    val add = ADD.matchAt(names, after)
                    when {
                        add != null -> unseen(code, add.range.last)
                        OTHER_USE.matchesAt(names, after) -> null
                        IMPORT.matches(lineAt(names, after)) -> null
                        names.startsWith("object ", name.range.first - "object ".length) -> null
                        else -> name.range.first
                    }
                }
            val own =
                if (path != LOG) emptySequence()
                else OWN_ADD.findAll(names).mapNotNull { unseen(code, it.range.last) }
            return (uses + own).map { violationAt(path, source, it) }.toList()
        }

        private fun lineAt(text: String, offset: Int): String =
            text.substring(
                text.lastIndexOf('\n', offset - 1) + 1,
                text.indexOf('\n', offset).let { if (it < 0) text.length else it },
            )

        /**
         * Where the value just after [before] in [code], or a branch of it, is not seen to start
         * with an area; null when all of it is. [before] is an opening bracket, or what else comes
         * right before a value.
         */
        private fun unseen(code: String, before: Int): Int? {
            val start = afterSpace(code, before + 1)
            val whole = { end: Int -> if (isChanged(code, end)) start else null }
            return when {
                STARTS_WITH_AREA.matchesAt(code, start) -> whole(skipStringLiteral(code, start))
                code.startsWith("(", start) || code.startsWith("{", start) ->
                    unseen(code, start) ?: whole(skipBrackets(code, start))
                IF.matchesAt(code, start) -> {
                    val condition = skipBrackets(code, code.indexOf('(', start))
                    val then = afterSpace(code, condition)
                    // The else of an if inside it would be taken for its own.
                    val other = if (IF.matchesAt(code, then)) null else elseAfter(code, then)
                    if (other == null) start
                    else unseen(code, condition - 1) ?: unseen(code, other - 1)
                }
                WHEN.matchesAt(code, start) -> {
                    val subject = code.indexOfAny(charArrayOf('(', '{'), start)
                    val body =
                        if (code[subject] == '{') subject
                        else afterSpace(code, skipBrackets(code, subject))
                    branches(code, body).firstNotNullOfOrNull { unseen(code, it) }
                        ?: whole(skipBrackets(code, body))
                }
                else -> start
            }
        }

        /** Whether what ends at [end] in [code] is not left as it is, or added to, but changed. */
        private fun isChanged(code: String, end: Int): Boolean {
            val next = afterSpace(code, end)
            val sameLine = '\n' !in code.substring(end, next)
            return when (code.getOrNull(next)) {
                null,
                '+',
                ')',
                '}',
                ',',
                ';' -> false
                '.',
                '?' -> true
                // What a new line starts, such as the next branch, is no part of it.
                else -> sameLine && !ELSE.matchesAt(code, next)
            }
        }

        /** The end of the `else` of the `if` whose first branch starts at [then] in [code]. */
        private fun elseAfter(code: String, then: Int): Int? =
            outsideBrackets(code, then)
                .firstOrNull { ELSE.matchesAt(code, it) && !code[it - 1].isLetterOrDigit() }
                ?.let { it + "else".length }

        /** The end of each arrow of the `when` whose body opens at [body] in [code]. */
        private fun branches(code: String, body: Int): Sequence<Int> =
            outsideBrackets(code, body + 1).filter { code.startsWith("->", it) }.map { it + 1 }

        /** Each offset of [code] from [from], brackets and literals left out, to a closing one. */
        private fun outsideBrackets(code: String, from: Int): Sequence<Int> = sequence {
            var i = from
            while (i < code.length && code[i] !in ")]}") {
                yield(i)
                i =
                    when (code[i]) {
                        '(',
                        '[',
                        '{' -> skipBrackets(code, i)
                        '"' -> skipStringLiteral(code, i)
                        else -> i + 1
                    }
            }
        }

        private fun afterSpace(code: String, from: Int): Int {
            var i = from
            while (i < code.length && code[i].isWhitespace()) i++
            return i
        }
    }
}
