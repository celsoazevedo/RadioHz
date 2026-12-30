package com.celsoazevedo.radiohz.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import com.celsoazevedo.radiohz.data.model.Theme
import com.celsoazevedo.radiohz.testing.ColourUse
import com.celsoazevedo.radiohz.testing.assertColoursArePairings
import com.celsoazevedo.radiohz.ui.components.MenuEntry
import com.celsoazevedo.radiohz.ui.components.menuAccentColour
import com.celsoazevedo.radiohz.ui.components.menuDangerColour
import com.celsoazevedo.radiohz.ui.components.menuEdgeColour
import com.celsoazevedo.radiohz.ui.components.menuFill
import com.celsoazevedo.radiohz.ui.components.menuItemColour
import com.celsoazevedo.radiohz.ui.recordings.recordingPanel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every colour pairing the screens use ([ColourPairings]) meets WCAG 2.2 AA in every scheme: 4.5:1
 * for text, 3:1 for shapes (docs/quality.md). The pairings are the design's contrast audit, written
 * as colour roles, with the pairings the shared components and Material's default colours add. The
 * schemes are the nine themes in light, dark and pure black at the three contrast levels, and the
 * pure black rule (used for the phone's wallpaper colours) applied to each dark scheme.
 */
class ThemeContrastTest {
    @Test
    fun thePairingsAskForWcagAaContrast() {
        assertEquals(4.5, TEXT_CONTRAST, 0.0)
        assertEquals(3.0, SHAPE_CONTRAST, 0.0)
        ColourPairings.forEach { pairing ->
            assertTrue(pairing.element, pairing.minimum in setOf(TEXT_CONTRAST, SHAPE_CONTRAST))
            assertTrue(pairing.element, pairing.backgrounds.isNotEmpty())
        }
        // A WCAG example: grey #767676 on white is 4.54:1.
        assertEquals(4.54, contrast(Color(0xFF767676), Color.White), 0.005)
    }

    /** Every scheme the app can show from its own themes, by name. */
    private val schemes: List<Pair<String, ColorScheme>> =
        Theme.entries.flatMap { theme ->
            ContrastLevel.entries.flatMap { level ->
                SchemeStyle.entries.map { style ->
                    "$theme $level $style" to themeColorScheme(theme, level, style)
                } +
                    ("$theme $level dark made pure black" to
                        themeColorScheme(theme, level, SchemeStyle.Dark).pureBlack())
            }
        }

    @Test
    fun everyPairingMeetsWcagAaInEveryScheme() {
        val failures = schemes.flatMap { (name, scheme) ->
            ColourPairings.flatMap { pairing ->
                pairing.shortfalls(scheme).map { ratio ->
                    "$name: ${pairing.element}: %.2f:1, needs %.1f:1".format(ratio, pairing.minimum)
                }
            }
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
        assertEquals(9 * 3 * 4, schemes.size)
        assertTrue(schemes.all { (_, scheme) -> scheme.isReadable() })
    }

    /**
     * What a menu draws on its fill, `secondaryContainer` ([menuFill]), is a text pairing in every
     * scheme: its items' text and icons ([menuItemColour]), a destructive item's, the app menu's
     * Exit's, and the choice made, in `onSecondary` on its `secondary` fill (docs/design-system.md,
     * which colour roles to use). The snackbar's are checked by SnackbarColoursTest.
     */
    @Test
    fun whatAMenuDrawsOnItsFillArePairings() {
        fun item(destructive: Boolean = false, accent: Boolean = false) = { scheme: ColorScheme ->
            menuItemColour(MenuEntry("", destructive = destructive, accent = accent) {}, scheme)
        }
        assertColoursArePairings(
            ColourUse("a menu item's text and icon", text = true, item(), ::menuFill),
            ColourUse("a destructive menu item", text = true, item(destructive = true), ::menuFill),
            ColourUse("Exit in the app menu", text = true, item(accent = true), ::menuFill),
            ColourUse(
                "the choice made in a menu",
                text = true,
                { it.onSecondary },
                { it.secondary },
            ),
        )
    }

    /**
     * On the menus' fill, the accent ([menuAccentColour]: Exit, the snackbar's action) and the
     * error colour ([menuDangerColour]: a destructive item) take at each contrast level the same
     * role in every theme, in light, dark and pure black: the strongest of the family that keeps
     * 4.5:1 on the fill, `primary` and `error` at standard contrast, `onPrimaryFixed` and `onError`
     * at medium, `inversePrimary` and `onError` at high. Their lowest figures: the accent 4.97:1
     * (Yellow's standard light), 5.15:1 (Teal's medium light), 5.15:1 (Orange's high dark); the
     * error colour 4.99:1 (Pink's standard light), 4.78:1 (Pink's medium dark), 8.94:1 (Graphite's
     * high light) (docs/design-system.md, which colour roles to use).
     */
    @Test
    fun theMenusAccentAndErrorColourAreTheStrongestRoleOfEachLevel() {
        val accent =
            mapOf<ContrastLevel, (ColorScheme) -> Color>(
                ContrastLevel.Standard to { it.primary },
                ContrastLevel.Medium to { it.onPrimaryFixed },
                ContrastLevel.High to { it.inversePrimary },
            )
        val danger =
            mapOf<ContrastLevel, (ColorScheme) -> Color>(
                ContrastLevel.Standard to { it.error },
                ContrastLevel.Medium to { it.onError },
                ContrastLevel.High to { it.onError },
            )
        val levelled =
            Theme.entries.flatMap { theme ->
                ContrastLevel.entries.flatMap { level ->
                    (SchemeStyle.entries.map { themeColorScheme(theme, level, it) } +
                            themeColorScheme(theme, level, SchemeStyle.Dark).pureBlack())
                        .map { level to it }
                }
            }
        val faults = levelled.flatMap { (level, scheme) ->
            listOfNotNull(
                "$level: the accent"
                    .takeIf { menuAccentColour(scheme) != accent.getValue(level)(scheme) },
                "$level: the error colour"
                    .takeIf { menuDangerColour(scheme) != danger.getValue(level)(scheme) },
            )
        }
        assertEquals(emptyList<String>(), faults.distinct())
        fun lowest(level: ContrastLevel, colour: (ColorScheme) -> Color) =
            levelled
                .filter { it.first == level }
                .minOf { (_, scheme) ->
                    contrast(colour(scheme), menuFill(scheme))
                }
        assertEquals(4.97, lowest(ContrastLevel.Standard, ::menuAccentColour), 0.005)
        assertEquals(5.15, lowest(ContrastLevel.Medium, ::menuAccentColour), 0.005)
        assertEquals(5.15, lowest(ContrastLevel.High, ::menuAccentColour), 0.005)
        assertEquals(4.99, lowest(ContrastLevel.Standard, ::menuDangerColour), 0.005)
        assertEquals(4.78, lowest(ContrastLevel.Medium, ::menuDangerColour), 0.005)
        assertEquals(8.94, lowest(ContrastLevel.High, ::menuDangerColour), 0.005)
    }

    /**
     * The two lines of the keyboard's focus ring, `secondary` and inside it `onSecondary`, stand
     * out from each other, and one of them from every fill the ring is drawn on; its outer line on
     * the page and the cards is a pairing (docs/design-system.md, the keyboard's focus).
     */
    @Test
    fun aLineOfTheFocusRingStandsOutFromWhateverItIsOn() {
        val fills =
            mapOf<String, (ColorScheme) -> Color>(
                "primary" to { it.primary },
                "onPrimary" to { it.onPrimary },
                "primaryContainer" to { it.primaryContainer },
                "secondary" to { it.secondary },
                "secondaryContainer" to { it.secondaryContainer },
                "error" to { it.error },
                "errorContainer" to { it.errorContainer },
            )
        val faint = schemes.flatMap { (name, scheme) ->
            val lines = listOf(scheme.secondary, scheme.onSecondary)
            listOfNotNull("$name: the lines".takeIf { contrast(lines[0], lines[1]) < 3 }) +
                fills
                    .filter { (_, fill) -> lines.maxOf { contrast(it, fill(scheme)) } < 3 }
                    .map { (fill, _) -> "$name: on $fill" }
        }
        assertEquals(emptyList<String>(), faint)
    }

    /**
     * The figures behind the menus' look, for information, as no rule asks for them. The fill's
     * tonal step from the page and the grouped cards: 1.11:1 at least (Blue's standard light, on
     * the cards). The edge, `outline` at 30% over the fill ([menuEdgeColour]), a decorative line,
     * at standard contrast: 1.38:1 at least on the fill (Green's light) and 1.53:1 on the page and
     * the cards (Purple's light, on the cards), and 1.42:1 at most on the fill (Blue's dark), where
     * `outline` itself is 2.93:1 at least. The choice made, filled in `secondary`, on the fill:
     * 4.97:1 at least at standard contrast (Yellow's light), 1.53:1 at high contrast, where its
     * tick marks it (docs/design-system.md, which colour roles to use).
     */
    @Test
    fun theMenusFillAndEdgeAgainstWhatIsUnderThem() {
        val standard = schemes.filter { (name, _) -> " Standard " in name }.map { it.second }
        val under = { scheme: ColorScheme -> listOf(scheme.surface, scheme.surfaceContainer) }
        val edge = { scheme: ColorScheme -> menuEdgeColour(scheme).compositeOver(menuFill(scheme)) }
        val fill = schemes.minOf { (_, scheme) ->
            under(scheme).minOf { contrast(menuFill(scheme), it) }
        }
        val edgeOnFill = standard.map { contrast(edge(it), menuFill(it)) }
        val edgeOnPage = standard.minOf { scheme ->
            under(scheme).minOf { contrast(edge(scheme), it) }
        }
        val outline = standard.minOf { contrast(it.outline, menuFill(it)) }
        val chosen = standard.minOf { contrast(it.secondary, menuFill(it)) }
        val chosenAtAnyLevel = schemes.minOf { (_, scheme) ->
            contrast(scheme.secondary, menuFill(scheme))
        }
        assertEquals(1.11, fill, 0.005)
        assertEquals(1.38, edgeOnFill.min(), 0.005)
        assertEquals(1.42, edgeOnFill.max(), 0.005)
        assertEquals(1.53, edgeOnPage, 0.005)
        assertEquals(2.93, outline, 0.005)
        assertEquals(4.97, chosen, 0.005)
        assertEquals(1.53, chosenAtAnyLevel, 0.005)
    }

    /**
     * What Recordings' inline player draws on its panel, `surfaceContainerHigh` ([recordingPanel]),
     * is a pairing in every scheme: the times and the line that says it could not play, the
     * slider's handle and active part, Play or Pause's fill and its icon, and the icons of the
     * tonal 10-second buttons on their fill (docs/design-system.md, which colour roles to use).
     */
    @Test
    fun whatTheRecordingsPanelHoldsArePairings() {
        assertColoursArePairings(
            ColourUse(
                "the times and the could not play line",
                text = true,
                { it.onSurfaceVariant },
                ::recordingPanel,
            ),
            ColourUse(
                "the slider's handle and active part",
                text = false,
                { it.primary },
                ::recordingPanel,
            ),
            ColourUse("Play or Pause's fill", text = false, { it.primary }, ::recordingPanel),
            ColourUse("Play or Pause's icon", text = true, { it.onPrimary }, { it.primary }),
            ColourUse(
                "a 10-second button's icon",
                text = true,
                { it.onSecondaryContainer },
                { it.secondaryContainer },
            ),
        )
    }

    /**
     * The figures for what on the inline player's panel no rule asks a contrast of, for
     * information, as the menus' are: the panel's tonal step from the group's item
     * (`surfaceContainer`), and on the panel `secondaryContainer`, the 10-second buttons' fill,
     * whose icon says what each is, and the slider's inactive part, as the handle shows the place:
     * 1.05:1 at least for the step (Purple's standard light) and 1.05:1 for `secondaryContainer`
     * (Blue's standard light) (docs/design-system.md, which colour roles to use).
     */
    @Test
    fun theRecordingsPanelAgainstWhatIsAroundIt() {
        val step = schemes.minOf { (_, scheme) ->
            contrast(recordingPanel(scheme), scheme.surfaceContainer)
        }
        val tonal = schemes.minOf { (_, scheme) ->
            contrast(scheme.secondaryContainer, recordingPanel(scheme))
        }
        assertEquals(1.05, step, 0.005)
        assertEquals(1.05, tonal, 0.005)
    }

    /**
     * The ring around Now playing's chip, `surfaceContainerHighest`, is a step from the page,
     * `surface`: darker in light mode, lighter in dark mode and pure black, in every scheme. A
     * decorative edge, so not a pairing; its lowest contrast, for information: with the page in
     * light mode 1.22:1 at standard contrast (Yellow's), 1.44:1 at medium (Teal's), 1.61:1 at high
     * (Yellow's); in dark mode 1.49:1, 1.71:1 and 1.97:1 (Teal's); in pure black 1.45:1 (Pink's) at
     * every level; with the chip, `primary`, 4.97:1 (Teal's standard light) (docs/design-system.md,
     * station logos).
     */
    @Test
    fun theChipsRingIsAStepFromThePage() {
        val styled =
            Theme.entries.flatMap { theme ->
                ContrastLevel.entries.flatMap { level ->
                    SchemeStyle.entries.map {
                        (level to it) to themeColorScheme(theme, level, it)
                    } +
                        ((level to SchemeStyle.Black) to
                            themeColorScheme(theme, level, SchemeStyle.Dark).pureBlack())
                }
            }
        val wrong = styled.filter { (key, scheme) ->
            val ring = scheme.surfaceContainerHighest.luminance()
            val page = scheme.surface.luminance()
            if (key.second == SchemeStyle.Light) ring >= page else ring <= page
        }
        assertEquals(emptyList<Any>(), wrong.map { it.first })
        fun lowest(level: ContrastLevel, style: SchemeStyle) =
            styled
                .filter { it.first == level to style }
                .minOf { (_, scheme) -> contrast(scheme.surfaceContainerHighest, scheme.surface) }
        assertEquals(1.22, lowest(ContrastLevel.Standard, SchemeStyle.Light), 0.005)
        assertEquals(1.44, lowest(ContrastLevel.Medium, SchemeStyle.Light), 0.005)
        assertEquals(1.61, lowest(ContrastLevel.High, SchemeStyle.Light), 0.005)
        assertEquals(1.49, lowest(ContrastLevel.Standard, SchemeStyle.Dark), 0.005)
        assertEquals(1.71, lowest(ContrastLevel.Medium, SchemeStyle.Dark), 0.005)
        assertEquals(1.97, lowest(ContrastLevel.High, SchemeStyle.Dark), 0.005)
        ContrastLevel.entries.forEach {
            assertEquals(1.45, lowest(it, SchemeStyle.Black), 0.005)
        }
        val chip = styled.minOf { (_, scheme) ->
            contrast(scheme.surfaceContainerHighest, scheme.primary)
        }
        assertEquals(4.97, chip, 0.005)
    }

    @Test
    fun theStandardBlackSchemesAreThePureBlackRuleAppliedToDark() {
        Theme.entries.forEach { theme ->
            val black = themeColorScheme(theme, ContrastLevel.Standard, SchemeStyle.Black)
            val rule = themeColorScheme(theme, ContrastLevel.Standard, SchemeStyle.Dark).pureBlack()
            assertEquals("$theme", roles(black), roles(rule))
        }
    }

    @Test
    fun theOtherBlackSchemesAreDarkWithTheStandardBlackSurfaces() {
        Theme.entries.forEach { theme ->
            val standard = themeColorScheme(theme, ContrastLevel.Standard, SchemeStyle.Black)
            listOf(ContrastLevel.Medium, ContrastLevel.High).forEach { level ->
                val black = themeColorScheme(theme, level, SchemeStyle.Black)
                val dark = themeColorScheme(theme, level, SchemeStyle.Dark)
                val expected =
                    dark.copy(
                        background = standard.background,
                        surface = standard.surface,
                        surfaceDim = standard.surfaceDim,
                        surfaceBright = standard.surfaceBright,
                        surfaceContainerLowest = standard.surfaceContainerLowest,
                        surfaceContainerLow = standard.surfaceContainerLow,
                        surfaceContainer = standard.surfaceContainer,
                        surfaceContainerHigh = standard.surfaceContainerHigh,
                        surfaceContainerHighest = standard.surfaceContainerHighest,
                    )
                assertEquals("$theme $level", roles(expected), roles(black))
            }
        }
    }

    @Test
    fun everySchemeFillsAll48RolesAndKeepsTheRecordingRed() {
        schemes.forEach { (name, scheme) ->
            val roles = roles(scheme)
            assertEquals(name, 48, roles.size)
            assertTrue(name, roles.none { it == Color.Unspecified })
        }
        // The recording red is the same in every theme, for a given style and contrast level.
        ContrastLevel.entries.forEach { level ->
            SchemeStyle.entries.forEach { style ->
                val reds = Theme.entries.map { themeColorScheme(it, level, style).error }.toSet()
                assertEquals("$level $style", 1, reds.size)
            }
        }
    }

    /** The values of every colour role of [scheme], read from ColorScheme's getters. */
    private fun roles(scheme: ColorScheme): List<Color> =
        ColorScheme::class
            .java
            .methods
            .filter { it.parameterCount == 0 && it.returnType == Long::class.javaPrimitiveType }
            .filter { it.name.startsWith("get") }
            .sortedBy { it.name }
            .map { Color((it.invoke(scheme) as Long).toULong()) }
}
