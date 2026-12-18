package com.celsoazevedo.radiohz.ui.recordings

import androidx.compose.material3.ColorScheme
import com.celsoazevedo.radiohz.testing.ColourUse
import com.celsoazevedo.radiohz.testing.assertColoursArePairings
import org.junit.Test

/**
 * The colours Recordings draws are pairings of the table that every scheme is checked against
 * (docs/design-system.md, which colour roles to use), so they keep their contrast at every theme,
 * mode and contrast level.
 */
class RecordingsColoursTest {
    @Test
    fun theRecordingInProgressIsDrawnInPairings() {
        val card = { scheme: ColorScheme ->
            LiveRecordingColours(scheme).card
        }
        assertColoursArePairings(
            ColourUse("its text", text = true, { LiveRecordingColours(it).content }, card),
            ColourUse("its record dot", text = false, { LiveRecordingColours(it).dot }, card),
            ColourUse("Stop's fill", text = false, { LiveRecordingColours(it).stop }, card),
            ColourUse(
                "Stop's label, on its fill",
                text = true,
                { LiveRecordingColours(it).stopLabel },
                { LiveRecordingColours(it).stop },
            ),
        )
    }
}
