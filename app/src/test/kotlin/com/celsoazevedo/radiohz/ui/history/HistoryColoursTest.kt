package com.celsoazevedo.radiohz.ui.history

import com.celsoazevedo.radiohz.testing.ColourUse
import com.celsoazevedo.radiohz.testing.assertColoursArePairings
import org.junit.Test

/**
 * The colours History draws are pairings of the table that every scheme is checked against
 * (docs/design-system.md, which colour roles to use), so they keep their contrast at every theme,
 * mode and contrast level.
 */
class HistoryColoursTest {
    @Test
    fun aSessionsIconsArePairingsOnTheGroupAndOnTheHighlights() {
        // The session in progress is highlighted in the playing colour, unless it is the selected
        // row; the others are on the group's colour.
        fun icon(what: String, inProgress: Boolean, selected: Boolean) =
            ColourUse(
                what,
                text = false,
                foreground = { sessionIconColour(it, inProgress, selected) },
                background = {
                    when {
                        selected -> it.secondaryContainer
                        inProgress -> it.primaryContainer
                        else -> it.surfaceContainer
                    }
                },
            )
        assertColoursArePairings(
            icon("the playing icon", inProgress = true, selected = false),
            icon("the play button", inProgress = false, selected = false),
            icon("the playing icon of the selected row", inProgress = true, selected = true),
            icon("the play button of the selected row", inProgress = false, selected = true),
        )
    }
}
