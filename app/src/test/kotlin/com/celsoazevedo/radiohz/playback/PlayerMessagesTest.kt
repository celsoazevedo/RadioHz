package com.celsoazevedo.radiohz.playback

import com.celsoazevedo.radiohz.data.FakeSettingsRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * docs/playback.md, messages, and docs/settings.md, kept for the player: messages are kept in the
 * settings store, under their storage keys, until a screen has shown them.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PlayerMessagesTest {
    private val settings = FakeSettingsRepository()

    @Test
    fun aMessageIsKeptInTheSettingsStoreUnderItsKey() = runTest {
        val messages = PlayerMessages(settings, backgroundScope)

        PlayerMessage.entries.forEach(messages::send)
        runCurrent()

        assertEquals(
            setOf(
                "low_space",
                "recording_not_started",
                "recording_lost",
                "recording_interrupted",
                "stopped_after_6_hours",
                "stopped_after_12_hours",
                "stopped_after_24_hours",
                "stopped_after_48_hours",
                "sd_card_not_available",
                "usb_drive_not_available",
                "folder_not_available",
                "format_changes_converted",
                "converted_to_opus",
                "converted_to_aac",
                "converted_to_flac",
                "settings_reset",
                "casting_failed",
                "casting_lost",
                "casting_plays_here",
                "casting_through_phone",
                "casting_through_phone_metered",
            ),
            settings.pendingMessages.value,
        )
        assertEquals(PlayerMessage.entries.toSet(), messages.pending.value)
    }

    @Test
    fun aMessageGoesOnceShown() = runTest {
        val messages = PlayerMessages(settings, backgroundScope)
        messages.send(PlayerMessage.LowSpace)
        messages.send(PlayerMessage.RecordingLost)
        runCurrent()

        messages.shown(PlayerMessage.LowSpace)
        runCurrent()

        assertEquals(setOf("recording_lost"), settings.pendingMessages.value)
        assertEquals(setOf(PlayerMessage.RecordingLost), messages.pending.value)
    }

    /** A message stored before the process ended shows after it starts again. */
    @Test
    fun storedMessagesShowInANewProcess() = runTest {
        settings.pendingMessages.value = setOf("recording_interrupted", "a_message_from_elsewhere")

        val messages = PlayerMessages(settings, backgroundScope)
        runCurrent()

        assertEquals(setOf(PlayerMessage.RecordingInterrupted), messages.pending.value)
    }
}
