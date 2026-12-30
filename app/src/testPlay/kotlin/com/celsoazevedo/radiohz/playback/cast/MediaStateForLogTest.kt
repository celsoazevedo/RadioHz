package com.celsoazevedo.radiohz.playback.cast

import com.google.android.gms.cast.MediaStatus
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * How the debug log writes a player's state (docs/features/settings-and-menu.md, the debug log).
 */
class MediaStateForLogTest {
    @Test
    fun aStateIsNamedAndOneUnknownIsItsNumber() {
        assertEquals(
            "media state PLAYING, idle reason NONE, position 12 s",
            mediaStateForLog(
                MediaStatus.PLAYER_STATE_PLAYING,
                MediaStatus.IDLE_REASON_NONE,
                12_900,
            ),
        )
        assertEquals(
            "media state IDLE, idle reason ERROR, position 0 s",
            mediaStateForLog(MediaStatus.PLAYER_STATE_IDLE, MediaStatus.IDLE_REASON_ERROR, 0),
        )
        assertEquals("media state 9, idle reason 8, position 0 s", mediaStateForLog(9, 8, 0))
    }
}
