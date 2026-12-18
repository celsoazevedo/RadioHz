package com.celsoazevedo.radiohz.rules

import org.junit.Test

/**
 * Every string the user sees is a resource. Android Lint checks XML layouts only, so this scans the
 * Kotlin code, previews included.
 *
 * The heuristic: a string literal containing a letter, passed as
 * - the text of Text(...), BasicText(...) or AnnotatedString(...), also after their package, or the
 *   content description of Icon, Image or AsyncImage;
 * - any argument of showSnackbar(...) or CustomAccessibilityAction(...), the text of
 *   Toast.makeText(...), and the name of NotificationChannel(...);
 * - a notification action's title: of addAction(icon, title, intent), of an Action(...) or
 *   Action.Builder(...) by any qualifier, and of Media3's createCustomAction(...) and
 *   createMediaAction(...), whose third argument it is;
 * - the argument of a notification, media button or media metadata text setter (setContentTitle,
 *   setContentText, setSubText, setTicker, setContentInfo, setDisplayName, setTitle, setSubtitle,
 *   setArtist, setAlbumTitle, setAlbumArtist, setStation, setDescription, setDisplayTitle);
 * - a parameter or property named text, label, title, placeholder, supportingText,
 *   contentDescription, stateDescription, onClickLabel or paneTitle.
 *
 * A value of the same file that holds such a literal (val, var or const val name = "...") counts as
 * the literal where its name is passed in one of those places, also by a qualified name whose last
 * part is its name (Labels.LOADING), and so does a value that holds such a value (val loading =
 * Labels.LOADING). Each file is scanned as a whole, so a literal on the line after the call counts.
 * Literals without letters (separators, digits) and comments are allowed.
 */
class HardcodedTextRuleTest {
    @Test
    fun mainCodeHasNoHardcodedUserText() {
        assertNoViolations(
            rule = "Text the user sees must come from a string resource.",
            fix = "Add the text to res/values and read it with stringResource(R.string.name).",
            violations =
                SourceTree.mainSources
                    .filter { it.endsWith(".kt") }
                    .flatMap { hardcodedText(it, SourceTree.code(it)) },
        )
    }

    companion object {
        /** Where [code], the comment-free text of [path], passes a literal the user would see. */
        fun hardcodedText(path: String, code: String): List<Violation> {
            val held = heldValues(code)

            fun isUserText(argument: String): Boolean {
                val value = argument.replaceFirst(NAMED_ARGUMENT, "")
                return literalText(value)?.any(Char::isLetter) == true || nameIn(value) in held
            }

            val named =
                NAMED.findAll(code)
                    .filter { isUserText(it.groupValues[1]) }
                    .map { it.groups[1]!!.range.first }
                    .toList()
            val passed = CALLS.flatMap { call ->
                call.pattern.findAll(code).flatMap { match ->
                    callArguments(code, match.range.last)
                        .withIndex()
                        .filter { (index, argument) ->
                            val positional = !NAMED_ARGUMENT.containsMatchIn(argument.text)
                            call.positions == null || (positional && index in call.positions)
                        }
                        .map { it.value }
                        .filter { isUserText(it.text) }
                        .map { it.start }
                }
            }
            return (named + passed).sorted().map { violationAt(path, code, it) }.distinct()
        }

        /**
         * The names of the values in [code] that hold a literal with a letter, directly or through
         * another such value, named alone or qualified.
         */
        private fun heldValues(code: String): Set<String> {
            val held =
                HELD.findAll(code)
                    .filter { literalText(it.groupValues[2])?.any(Char::isLetter) == true }
                    .map { it.groupValues[1] }
                    .toMutableSet()
            val references =
                HELD_REFERENCE.findAll(code).map { it.groupValues[1] to it.groupValues[2] }.toList()
            do {
                val more = references.filter { (name, value) ->
                    name !in held && nameIn(value) in held
                }
                more.forEach { held += it.first }
            } while (more.isNotEmpty())
            return held
        }

        /** The value [text] names, alone or as the last part of a qualified name, or null. */
        private fun nameIn(text: String): String? = NAME.matchEntire(text)?.groupValues?.get(1)

        /**
         * The contents of the string literal that [argument] starts with, after any "name =", or
         * null if it starts with something else.
         */
        private fun literalText(argument: String): String? {
            val value = argument.replaceFirst(NAMED_ARGUMENT, "")
            val match = LITERAL.matchAt(value, 0) ?: return null
            return match.groups[1]?.value ?: match.groups[2]?.value
        }

        /** A call whose arguments at [positions] (or, if null, all of them) are user text. */
        private class Call(val pattern: Regex, val positions: Set<Int>?)

        private val CALLS =
            listOf(
                Call(
                    Regex("""(?<![\w.])([a-z]\w*\.)*(Text|BasicText|AnnotatedString)\s*\("""),
                    setOf(0),
                ),
                Call(Regex("""(?<![\w.])(Icon|Image|AsyncImage)\s*\("""), setOf(1)),
                Call(Regex("""\bshowSnackbar\s*\("""), null),
                Call(Regex("""\bCustomAccessibilityAction\s*\("""), null),
                Call(Regex("""\bToast\s*\.\s*makeText\s*\("""), setOf(1)),
                Call(Regex("""(?<![\w.])NotificationChannel\s*\("""), setOf(1)),
                // A notification action's title: Android's (icon, title, intent), and Media3's
                // action factory (session, icon, title, ...).
                Call(
                    Regex("""\baddAction\s*\(|(?<![\w.])(\w+\.)*Action(\.Builder)?\s*\("""),
                    setOf(1),
                ),
                Call(Regex("""\bcreate(Custom|Media)Action\s*\("""), setOf(2)),
                Call(
                    Regex(
                        """\.\s*(setContentTitle|setContentText|setSubText|setTicker|""" +
                            """setContentInfo|setDisplayName|setTitle|setSubtitle|setArtist|""" +
                            """setAlbumTitle|setAlbumArtist|setStation|setDescription|setDisplayTitle)\s*\(""",
                    ),
                    setOf(0),
                ),
            )

        private val LITERAL_PATTERN = """(?:""${'"'}([\s\S]*?)""${'"'}|"((?:[^"\\\n]|\\.)*)")"""
        private val LITERAL = Regex(LITERAL_PATTERN)
        private val NAMED_ARGUMENT = Regex("""^\w+\s*=(?!=)\s*""")
        private val NAMED =
            Regex(
                """\b(?:text|label|title|placeholder|supportingText|contentDescription|""" +
                    """stateDescription|onClickLabel|paneTitle)\s*=(?!=)\s*($LITERAL_PATTERN|$NAME_PATTERN)""",
            )

        /** A name, alone or qualified (Labels.LOADING), that is not followed by a call or more. */
        private const val NAME_PATTERN = """(?:\w+\s*\.\s*)*(\w+)\b(?!\s*[.(])"""
        private val NAME = Regex(NAME_PATTERN)

        /** A value that holds a literal: its name, and the literal. */
        private val HELD =
            Regex("""\b(?:val|var)\s+(\w+)\s*(?::\s*String\s*)?=\s*($LITERAL_PATTERN)""")

        /** A value that holds what a name gives: its name, and that name. */
        private val HELD_REFERENCE =
            Regex("""\b(?:val|var)\s+(\w+)\s*(?::\s*String\s*)?=\s*($NAME_PATTERN)""")
    }
}
