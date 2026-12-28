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
            "media state PLAYING, idle reason NONE",
            mediaStateForLog(MediaStatus.PLAYER_STATE_PLAYING, MediaStatus.IDLE_REASON_NONE),
        )
        assertEquals(
            "media state IDLE, idle reason ERROR",
            mediaStateForLog(MediaStatus.PLAYER_STATE_IDLE, MediaStatus.IDLE_REASON_ERROR),
        )
        assertEquals("media state 9, idle reason 8", mediaStateForLog(9, 8))
    }
}
