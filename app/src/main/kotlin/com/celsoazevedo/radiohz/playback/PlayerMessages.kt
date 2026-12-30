package com.celsoazevedo.radiohz.playback

import com.celsoazevedo.radiohz.data.DebugLog
import com.celsoazevedo.radiohz.data.SETTINGS_RESET_MESSAGE
import com.celsoazevedo.radiohz.data.SettingsRepository
import com.celsoazevedo.radiohz.data.readAgainAfterStorageFailures
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * The player's messages not yet shown, kept in the settings store under their storage keys
 * (docs/settings.md, kept for the player), so that they outlive the process. The player and the
 * recorder send them; a screen marks each shown.
 */
internal class PlayerMessages(
    private val settings: SettingsRepository,
    private val scope: CoroutineScope,
) {
    val pending: StateFlow<Set<PlayerMessage>> =
        settings.pendingMessages
            .readAgainAfterStorageFailures()
            .map { keys -> PlayerMessage.entries.filter { it.key in keys }.toSet() }
            .stateIn(scope, SharingStarted.Eagerly, emptySet())

    fun send(message: PlayerMessage) {
        DebugLog.add("message: ${message.key}")
        scope.launch { settings.updatePendingMessages { it + message.key } }
    }

    fun shown(message: PlayerMessage) {
        scope.launch { settings.updatePendingMessages { it - message.key } }
    }
}

/** The storage key of each message (docs/settings.md); never the enum name. */
internal val PlayerMessage.key: String
    get() =
        when (this) {
            PlayerMessage.LowSpace -> "low_space"
            PlayerMessage.RecordingNotStarted -> "recording_not_started"
            PlayerMessage.RecordingLost -> "recording_lost"
            PlayerMessage.RecordingInterrupted -> "recording_interrupted"
            PlayerMessage.StoppedAfter6Hours -> "stopped_after_6_hours"
            PlayerMessage.StoppedAfter12Hours -> "stopped_after_12_hours"
            PlayerMessage.StoppedAfter24Hours -> "stopped_after_24_hours"
            PlayerMessage.StoppedAfter48Hours -> "stopped_after_48_hours"
            PlayerMessage.SdCardNotAvailable -> "sd_card_not_available"
            PlayerMessage.UsbDriveNotAvailable -> "usb_drive_not_available"
            PlayerMessage.FolderNotAvailable -> "folder_not_available"
            PlayerMessage.FormatChangesConverted -> "format_changes_converted"
            PlayerMessage.ConvertedToOpus -> "converted_to_opus"
            PlayerMessage.ConvertedToAac -> "converted_to_aac"
            PlayerMessage.ConvertedToFlac -> "converted_to_flac"
            PlayerMessage.SettingsReset -> SETTINGS_RESET_MESSAGE
            PlayerMessage.CastingFailed -> "casting_failed"
            PlayerMessage.CastingLost -> "casting_lost"
            PlayerMessage.CastingPlaysHere -> "casting_plays_here"
            PlayerMessage.CastingThroughPhone -> "casting_through_phone"
            PlayerMessage.CastingThroughPhoneMetered -> "casting_through_phone_metered"
        }
