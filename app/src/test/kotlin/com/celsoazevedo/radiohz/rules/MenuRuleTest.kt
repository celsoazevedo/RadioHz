package com.celsoazevedo.radiohz.rules

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * docs/features/frame-and-navigation.md, how it is built: every menu is a `Menu`
 * (ui/components/Menus.kt), which closes as a touch outside it is lifted, not as it lands, so that
 * Android's back gesture over a menu closes the menu and nothing else.
 *
 * The heuristic, over the main sources other than Menus.kt, ignoring comments and the text of
 * string literals: the names of the Material composables that open a menu in a window of its own,
 * `DropdownMenu`, `DropdownMenuPopup` and `ExposedDropdownMenu`, appear nowhere, as whole words. So
 * a call is found with or without its package, and so is a function reference or an import, under
 * its own name or another. Each of the three closes as a touch outside it lands, which is what
 * `Menu` exists to change, so each counts, though only `DropdownMenu` is used today.
 *
 * Accepted: the items and parts that go inside a menu and open no window (`DropdownMenuItem` and
 * its kin, `DropdownMenuGroup`, `MenuDefaults`), and `ExposedDropdownMenuBox`, a box that anchors a
 * menu and opens none itself: what it holds is a menu only by one of the three, or by `Menu`.
 */
class MenuRuleTest {
    @Test
    fun menusAreMadeOnlyInMenus() {
        assertNoViolations(
            rule =
                "Main code must make its menus with Menu (ui/components/Menus.kt), not with " +
                    "Material's DropdownMenu, DropdownMenuPopup or ExposedDropdownMenu.",
            fix =
                "Call Menu(expanded, onDismissRequest, sections) with MenuEntry items in it " +
                    "(docs/features/frame-and-navigation.md, how it is built).",
            violations =
                SourceTree.mainSources
                    .filter { it != MENUS }
                    .flatMap { menusMade(it, code(SourceTree.read(it))) },
        )
    }

    /** Proves that the check finds what it should and accepts what it should. */
    @Test
    fun theCheckFindsMenusMadeAndAcceptsTheirParts() {
        val found =
            listOf(
                "DropdownMenu(expanded = open, onDismissRequest = { open = false }) { }",
                "DropdownMenu(open, close) { MenuItem(text, icon, onClick) }",
                "androidx.compose.material3.DropdownMenu(open, close) { }",
                "DropdownMenu (\n    expanded = open,\n    onDismissRequest = close,\n) { }",
                "import androidx.compose.material3.DropdownMenu",
                "import androidx.compose.material3.DropdownMenu as Dropdown",
                "val menu = ::DropdownMenu",
                "DropdownMenuPopup(open, close) { }",
                "ExposedDropdownMenu(open, close) { }",
                "ExposedDropdownMenuBox(open, { open = it }) {\n" +
                    "    ExposedDropdownMenu(open, close) { }\n}",
                // A template's code is code.
                "val s = \"${'$'}{DropdownMenu(open, close) { }}\"",
            )
        found.forEach {
            assertEquals("Not found in: $it", 1, menusMade("Example.kt", code(it)).size)
        }

        val accepted =
            listOf(
                "Menu(open, close, listOf(listOf(MenuEntry(text, icon, onClick = close))))",
                "DropdownMenuItem(text = { Text(sort) }, onClick = { choose(index) })",
                "import androidx.compose.material3.DropdownMenuItem",
                "DropdownMenuGroup(shapes) { DropdownMenuItem(text, onClick) }",
                "val padding = MenuDefaults.DropdownMenuItemContentPadding",
                "ExposedDropdownMenuBox(open, { open = it }) { Menu(open, close) { } }",
                "// DropdownMenu(open, close) { }",
                "/** Material's [DropdownMenu], closed as a touch is lifted. */",
                "val tag = \"DropdownMenu\"",
                "var dropdownMenu = false",
            )
        accepted.forEach {
            assertEquals("Wrongly found in: $it", 0, menusMade("Example.kt", code(it)).size)
        }
    }

    companion object {
        private const val MENUS =
            "app/src/main/kotlin/com/celsoazevedo/radiohz/ui/components/Menus.kt"

        private val MENU = Regex("""\b(DropdownMenu|DropdownMenuPopup|ExposedDropdownMenu)\b""")

        /** [source] with its comments and the text of its string literals blanked. */
        private fun code(source: String) = codeOf(source, blankStrings = true)

        /** Where [code], the text of [path] with comments and literals blanked, makes a menu. */
        fun menusMade(path: String, code: String): List<Violation> =
            MENU.findAll(code).map { violationAt(path, code, it.range.first) }.distinct().toList()
    }
}
