package com.celsoazevedo.radiohz.rules

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * docs/design-system.md, states, messages and dialogs: every window is one of the shared pieces in
 * ui/components/Dialogs.kt, and every bottom sheet is a `Sheet` (ui/components/Sheets.kt). The
 * frame of the windows opens each from the activity's own view, so that a window opened from a
 * sheet is themed as one a page opens, and not by the phone's own dialog theme, which the sheet's
 * theme is built on and a phone's maker can restyle. A dialog made anywhere else would be themed by
 * where it is opened from.
 *
 * The heuristic, over the main sources other than those two files, ignoring comments and the text
 * of string literals: the names of the composables that open a dialog, `Dialog`, `AlertDialog`,
 * `BasicAlertDialog`, `DatePickerDialog` and `TimePickerDialog`, and of Material's sheet,
 * `ModalBottomSheet`, appear nowhere, as whole words. So a call is found with or without its
 * package, and so is a function reference or an import, under its own name or another.
 *
 * Accepted: the app's own windows (`ChoiceDialog` and the others), and names that only hold one of
 * these (`DialogProperties`, `isDialog`, `MediaRouteChooserDialog`).
 */
class WindowRuleTest {
    @Test
    fun dialogsAreMadeOnlyInDialogs() {
        assertNoViolations(
            rule =
                "Main code must show its windows with the shared pieces in " +
                    "ui/components/Dialogs.kt, not with Compose's Dialog or Material's " +
                    "AlertDialog, BasicAlertDialog, DatePickerDialog or TimePickerDialog.",
            fix =
                "Call ConfirmDialog, ChoiceDialog, CheckboxDialog or NumberDialog, or add a " +
                    "piece to Dialogs.kt on its frame (docs/design-system.md, states, messages " +
                    "and dialogs).",
            violations =
                SourceTree.mainSources
                    .filter { it != DIALOGS }
                    .flatMap { named(DIALOG, it, code(SourceTree.read(it))) },
        )
    }

    @Test
    fun sheetsAreMadeOnlyInSheets() {
        assertNoViolations(
            rule =
                "Main code must show its bottom sheets with Sheet (ui/components/Sheets.kt), " +
                    "not with Material's ModalBottomSheet.",
            fix =
                "Call Sheet(title, onDismissRequest) (docs/design-system.md, states, messages " +
                    "and dialogs).",
            violations =
                SourceTree.mainSources
                    .filter { it != SHEETS }
                    .flatMap { named(SHEET, it, code(SourceTree.read(it))) },
        )
    }

    /** Proves that the check finds what it should and accepts what it should. */
    @Test
    fun theCheckFindsWindowsMadeAndAcceptsTheAppsOwn() {
        val found =
            listOf(
                "AlertDialog(onDismissRequest = close, confirmButton = { }) ",
                "androidx.compose.material3.AlertDialog(onDismissRequest = close) { }",
                "BasicAlertDialog(onDismissRequest = close) { Content() }",
                "Dialog(onDismissRequest = close) { Content() }",
                "Dialog (\n    onDismissRequest = close,\n) { }",
                "import androidx.compose.ui.window.Dialog",
                "import androidx.compose.material3.AlertDialog as Window",
                "val window = ::AlertDialog",
                "DatePickerDialog(onDismissRequest = close, confirmButton = { }) { }",
                "TimePickerDialog(onDismissRequest = close, confirmButton = { }) { }",
            )
        found.forEach { assertEquals("Not found in: $it", 1, named(DIALOG, "A.kt", code(it)).size) }
        val sheet = "ModalBottomSheet(onDismissRequest = close) { Content() }"
        assertEquals(1, named(SHEET, "A.kt", code(sheet)).size)
        assertEquals(
            1,
            named(SHEET, "A.kt", "import androidx.compose.material3.ModalBottomSheet").size,
        )

        val accepted =
            listOf(
                "ChoiceDialog(title, choices, selected, onSelect, onDismiss)",
                "ConfirmDialog(title, text, confirmLabel, onConfirm, onDismiss)",
                "NumberDialog(title, label, detail, range, initial, confirmLabel, onConfirm, close)",
                "val properties = DialogProperties()",
                "compose.onNode(isDialog())",
                "val chooser = MediaRouteChooserDialog(context)",
                "Sheet(title, onDismissRequest = close) { Content() }",
                "val state = rememberBottomSheetState(initialValue = SheetValue.Hidden)",
                "// AlertDialog(onDismissRequest = close) { }",
                "/** Material's [AlertDialog], in its own colours. */",
                "val tag = \"Dialog\"",
                "var dialog = false",
            )
        accepted.forEach {
            assertEquals("Wrongly found in: $it", 0, named(DIALOG, "A.kt", code(it)).size)
            assertEquals("Wrongly found in: $it", 0, named(SHEET, "A.kt", code(it)).size)
        }
    }

    private companion object {
        const val DIALOGS = "app/src/main/kotlin/com/celsoazevedo/radiohz/ui/components/Dialogs.kt"
        const val SHEETS = "app/src/main/kotlin/com/celsoazevedo/radiohz/ui/components/Sheets.kt"

        val DIALOG =
            Regex("""\b(Dialog|AlertDialog|BasicAlertDialog|DatePickerDialog|TimePickerDialog)\b""")
        val SHEET = Regex("""\bModalBottomSheet\b""")

        /** [source] with its comments and the text of its string literals blanked. */
        fun code(source: String) = codeOf(source, blankStrings = true)

        /** Where [code], the text of [path] with comments and literals blanked, has a [name]. */
        fun named(name: Regex, path: String, code: String): List<Violation> =
            name.findAll(code).map { violationAt(path, code, it.range.first) }.distinct().toList()
    }
}
