package com.celsoazevedo.radiohz.rules

import org.junit.Test

/**
 * docs/design-system.md, controls: every button changes shape while it is pressed, as Material 3
 * Expressive's do, and keeps its resting look.
 *
 * The heuristic, over the main sources, ignoring comments and the text of string literals: each
 * call of a Material button that changes shape only when given its shapes names a `shapes`
 * argument. Those buttons: `Button`, `ElevatedButton`, `FilledTonalButton`, `OutlinedButton` and
 * `TextButton`, the icon buttons (`IconButton`, `FilledIconButton`, `FilledTonalIconButton`,
 * `OutlinedIconButton`) and the icon toggle buttons (`IconToggleButton` and its filled, tonal and
 * outlined kin), called with or without their package. The first five also name a `contentPadding`
 * argument: given their shapes, they take Material 3 Expressive's padding by default, not the
 * padding they had before, so a call that names none would change the button's size at rest. An
 * import of one of them under another name is refused, since the check would not see its calls.
 *
 * Material's toggle buttons (`ToggleButton` and its kin, as in `ChoiceButtonGroup`), which change
 * shape by default, are not checked, nor are the app's own buttons, which call one of these.
 */
class ButtonShapesRuleTest {
    @Test
    fun everyButtonNamesItsShapes() {
        assertNoViolations(
            rule =
                "A Material button must be given its shapes, so that it changes shape while " +
                    "pressed; a text button also its content padding, so that its size at rest " +
                    "stays Material's baseline.",
            fix =
                "Add shapes = ButtonDefaults.shapes() and contentPadding = " +
                    "ButtonDefaults.ContentPadding (TextButtonContentPadding for a TextButton), " +
                    "or shapes = IconButtonDefaults.shapes() for an icon button " +
                    "(docs/design-system.md, controls).",
            violations =
                SourceTree.mainSources.flatMap {
                    buttonsWithoutShapes(it, codeOf(SourceTree.read(it), blankStrings = true))
                },
        )
    }

    companion object {
        /** The buttons with text, which also need their padding at rest named. */
        private val TEXT_BUTTONS =
            listOf("Button", "ElevatedButton", "FilledTonalButton", "OutlinedButton", "TextButton")

        private val ICON_BUTTONS =
            listOf("", "Filled", "FilledTonal", "Outlined").flatMap {
                listOf("${it}IconButton", "${it}IconToggleButton")
            }

        private val NAMES = (TEXT_BUTTONS + ICON_BUTTONS).joinToString("|")

        private val CALL =
            Regex("""(?<![\w.]|fun )(?:androidx\.compose\.material3\.)?($NAMES)\s*\(""")

        private val ALIAS = Regex("""\bimport\s+androidx\.compose\.material3\.($NAMES)\s+as\b""")

        /**
         * Where [code], the text of [path] with comments and literals blanked, calls one of the
         * buttons without naming its shapes, or a text button without naming its padding, or
         * imports one under another name.
         */
        fun buttonsWithoutShapes(path: String, code: String): List<Violation> {
            val calls =
                CALL.findAll(code).mapNotNull { call ->
                    val named = callArguments(code, call.range.last).map { it.text }
                    fun names(parameter: String) = named.any {
                        Regex("""^$parameter\s*=""").containsMatchIn(it)
                    }
                    val complete =
                        names("shapes") &&
                            (call.groupValues[1] !in TEXT_BUTTONS || names("contentPadding"))
                    if (complete) null else violationAt(path, code, call.range.first)
                }
            val aliases = ALIAS.findAll(code).map { violationAt(path, code, it.range.first) }
            return (calls + aliases).toList()
        }
    }
}
