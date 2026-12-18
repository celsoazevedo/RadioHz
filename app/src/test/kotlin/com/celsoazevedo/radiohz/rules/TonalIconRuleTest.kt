package com.celsoazevedo.radiohz.rules

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * docs/design-system.md, icons: a tonal circle holds the open form of its icon, never a circled
 * one, as the circle is already there; circled glyphs are for menus. A ring, the outlined record
 * dot, counts as circled.
 *
 * The heuristic, over the main sources, ignoring comments: the functions that put an icon in a
 * tonal circle are `TonalIcon` and every function that passes it one of its own parameters
 * (`TonalIcon(icon)`: `SwitchRow`, Recording options' `OptionRow` and the like). No call of one of
 * them names a circled drawable in its arguments: one whose name holds `_circle`, or `ic_help`,
 * `ic_info`, `ic_radio_button_unchecked` or the outlined `ic_fiber_manual_record`.
 */
class TonalIconRuleTest {
    @Test
    fun tonalCirclesHoldNoCircledIcon() {
        val codes = SourceTree.mainSources.associateWith { SourceTree.code(it) }
        val tonal = tonalFunctions(codes.values)
        assertNoViolations(
            rule =
                "A tonal circle must hold the open form of an icon, not a circled one or a ring.",
            fix =
                "Use the open form (ic_info_i, ic_add, ic_fiber_manual_record_filled) " +
                    "(docs/design-system.md, icons).",
            violations = codes.flatMap { (path, code) -> circledInTonal(path, code, tonal) },
        )
    }

    /** Proves that the check finds what it should and accepts what it should. */
    @Test
    fun theCheckFindsCircledIconsInTonalCirclesAndAcceptsOpenOnes() {
        val wrapper =
            "@Composable\nfun OptionRow(@StringRes name: Int, @DrawableRes icon: Int) {\n" +
                "    ListRow(stringResource(name), leading = { TonalIcon(icon) })\n}"
        val tonal = tonalFunctions(listOf(wrapper))
        assertEquals(setOf("TonalIcon", "OptionRow"), tonal)

        val found =
            listOf(
                "leading = { TonalIcon(R.drawable.ic_info) }",
                "TonalIcon(\n    R.drawable.ic_add_circle,\n    Modifier.padding(4.dp),\n)",
                "SwitchRow(label, on, ::set, icon = R.drawable.ic_fiber_manual_record)",
                "OptionRow(R.string.settings_bitrate, R.drawable.ic_check_circle_filled)",
                "TonalIcon(if (on) R.drawable.ic_help else R.drawable.ic_home)",
            )
        found.forEach {
            assertEquals(
                "Not found in: $it",
                1,
                circledInTonal("Example.kt", it, tonal + "SwitchRow").size,
            )
        }

        val accepted =
            listOf(
                "leading = { TonalIcon(R.drawable.ic_info_i) }",
                "SwitchRow(label, on, ::set, icon = R.drawable.ic_fiber_manual_record_filled)",
                "MenuEntry(stringResource(R.string.menu_about), R.drawable.ic_info)",
                "Icon(painterResource(R.drawable.ic_radio_button_unchecked), null)",
                "fun TonalIcon(@DrawableRes icon: Int = R.drawable.ic_info) {}",
                wrapper,
            )
        accepted.forEach {
            assertEquals(
                "Wrongly found in: $it",
                0,
                circledInTonal("Example.kt", it, tonal + "SwitchRow").size,
            )
        }
    }

    companion object {
        private val DRAWABLE = Regex("""\bR\.drawable\.(\w+)""")

        /** The circled glyphs, and the ring, whose names do not say so. */
        private val CIRCLED =
            setOf("ic_help", "ic_info", "ic_radio_button_unchecked", "ic_fiber_manual_record")

        /** Whether [name], a drawable, is a circled glyph or a ring. */
        private fun circled(name: String) = "_circle" in name || name in CIRCLED

        /**
         * `TonalIcon` and every function in [codes] that passes `TonalIcon` a parameter of its own
         * rather than a drawable: the nearest `fun` before the call is the one that does.
         */
        fun tonalFunctions(codes: Collection<String>): Set<String> =
            codes
                .flatMap { code ->
                    Regex("""\bTonalIcon\s*\(\s*[a-z]\w*\s*[,)]""").findAll(code).mapNotNull {
                        Regex("""\bfun\s+(\w+)\s*\(""")
                            .findAll(code.substring(0, it.range.first))
                            .lastOrNull()
                            ?.groupValues
                            ?.get(1)
                    }
                }
                .toSet() + "TonalIcon"

        /** Each call in [code], of a function of [tonal], that names a circled drawable. */
        fun circledInTonal(path: String, code: String, tonal: Set<String>): List<Violation> =
            Regex("""(?<!fun )(?<!\w)(${tonal.joinToString("|")})\s*\(""")
                .findAll(code)
                .flatMap { call ->
                    callArguments(code, call.range.last).flatMap { argument ->
                        DRAWABLE.findAll(argument.text)
                            .filter { circled(it.groupValues[1]) }
                            .map { violationAt(path, code, argument.start + it.range.first) }
                    }
                }
                .toList()
    }
}
