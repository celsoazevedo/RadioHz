package com.celsoazevedo.radiohz.ui.settings

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.PhoneClock
import com.celsoazevedo.radiohz.data.RecordingRepository
import com.celsoazevedo.radiohz.data.SettingsRepository
import com.celsoazevedo.radiohz.data.model.ConvertedFormat
import com.celsoazevedo.radiohz.data.model.KeepFor
import com.celsoazevedo.radiohz.data.model.RecordingConversion
import com.celsoazevedo.radiohz.data.model.RecordingLimit
import com.celsoazevedo.radiohz.data.model.RecordingPlace
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.data.notKept
import com.celsoazevedo.radiohz.playback.RadioPlayer
import com.celsoazevedo.radiohz.playback.RecordingStorage
import com.celsoazevedo.radiohz.ui.components.launchWrite
import com.celsoazevedo.radiohz.ui.components.readOrNull
import com.celsoazevedo.radiohz.ui.components.stateForPage
import java.time.Clock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * What the player offers for recordings, which Settings' Recording options item sums up and the
 * Recording options page offers.
 */
data class RecordingOffers(
    /** The formats this phone can convert recordings to: those it has an encoder for. */
    val convertedFormats: List<ConvertedFormat>,
    /**
     * Where recordings are saved: the SD card and USB drive offered, the chosen folder's name, and
     * whether the place chosen is there.
     */
    val storage: RecordingStorage,
)

/**
 * Reads in [scope] what [player] offers for recordings: the converted formats once, and the storage
 * each time [storageReads] changes, which the page counts up from 0 as it comes to the front, as it
 * opens too, since an SD card may have been put in or taken out meanwhile, and from then on each
 * time the place chosen in [settings] changes. At 0 the page has not shown and the storage is not
 * read, as it would be read again at once. Null until both are read, and the last read until the
 * next is done. A phone whose codecs cannot be read offers no conversion, and storage that cannot
 * be read offers the phone and a folder, with the place chosen there.
 */
internal fun readRecordingOffers(
    scope: CoroutineScope,
    settings: SettingsRepository,
    player: RadioPlayer,
    storageReads: StateFlow<Int>,
): StateFlow<RecordingOffers?> {
    val formats = MutableStateFlow<List<ConvertedFormat>?>(null)
    val storage = MutableStateFlow<RecordingStorage?>(null)
    scope.launch { formats.value = readOrNull { player.convertedFormats() } ?: emptyList() }
    scope.launch {
        val chosen =
            settings.settings.map { it.recordingPlace to it.recordingFolder }.distinctUntilChanged()
        combine(chosen, storageReads.filter { it > 0 }) { (place, _), _ -> place }
            .collect { place ->
                storage.value = readOrNull { player.recordingStorage() } ?: RecordingStorage(place)
            }
    }
    return combine(formats, storage) { formats, storage ->
            if (formats != null && storage != null) RecordingOffers(formats, storage) else null
        }
        .stateIn(scope, SharingStarted.Eagerly, null)
}

/** What Settings › Recording options shows (docs/features/settings-and-menu.md). */
data class RecordingOptionsState(
    /** The settings; null until read. */
    val settings: Settings? = null,
    /** What the player offers; null until read. */
    val offers: RecordingOffers? = null,
    /** A one-off message for the snackbar; null once it has shown. */
    @StringRes val message: Int? = null,
)

/**
 * The logic of Settings › Recording options: Keep recordings, where recordings are saved, Recording
 * limit, Continue after a pause, the recording format, the converted format and its bitrate, each
 * written at once and applied from the next recording, except Recording limit and Continue after a
 * pause, which the recorder and the player apply to the recording in progress too. The question
 * before Keep recordings deletes is the screen's; this does what was confirmed: Keep recordings
 * chosen deletes at once the saved [recordings] it no longer keeps, through the [player], which
 * stops one that plays, by the time on [clock]. The formats and places offered are those the
 * [player] has ([readRecordingOffers]). A folder chosen with the system's folder picker is taken
 * through the [player], which refuses one not on the phone's own storage, an SD card or a USB
 * drive.
 */
class RecordingOptionsViewModel(
    private val settings: SettingsRepository,
    private val recordings: RecordingRepository,
    private val player: RadioPlayer,
    private val clock: Clock = PhoneClock,
) : ViewModel() {
    private val message = MutableStateFlow<Int?>(null)

    /** How many times the page has come to the front, each of which reads the storage. */
    private val storageReads = MutableStateFlow(0)

    val state: StateFlow<RecordingOptionsState> =
        combine(
                settings.settings,
                readRecordingOffers(viewModelScope, settings, player, storageReads),
                message,
                ::RecordingOptionsState,
            )
            .stateForPage(viewModelScope, RecordingOptionsState())

    /** Reads again which storage is there, as the page comes to the front. */
    fun readStorage() = storageReads.update { it + 1 }

    /**
     * Keep recordings, once confirmed for a period: writes it, then deletes the saved recordings
     * older than it keeps, now as at each start (docs/data.md, retention).
     */
    fun setKeepRecordings(keep: KeepFor) =
        launchWrite(::showText) {
            settings.update { it.copy(keepRecordings = keep) }
            recordings.recordings.first().notKept(keep, clock).forEach {
                player.deleteRecording(it.id)
            }
        }

    /** Saves recordings to [place]: the phone, or an SD card or a USB drive while one is there. */
    fun setRecordingPlace(place: RecordingPlace) = change { it.copy(recordingPlace = place) }

    /**
     * The folder the system's folder picker gave, by its document tree address [tree]; null when it
     * was closed without one, which does nothing. A folder the player takes is chosen; any other is
     * refused, with a message.
     */
    fun chooseFolder(tree: String?) {
        if (tree == null) return
        launchWrite(::showText) {
            if (player.chooseRecordingFolder(tree)) {
                settings.update {
                    it.copy(recordingPlace = RecordingPlace.Folder, recordingFolder = tree)
                }
            } else {
                showText(R.string.settings_folder_refused)
            }
        }
    }

    fun setRecordingLimit(limit: RecordingLimit) = change {
        it.copy(recordingLimit = limit)
    }

    /**
     * Continue after a pause: off, the user's pause ends a recording, and switching it off while
     * one is paused ends that one (the player sees to both).
     */
    fun setContinueAfterPause(on: Boolean) = change { it.copy(continueAfterPause = on) }

    fun setRecordingConversion(conversion: RecordingConversion) = change {
        it.copy(recordingConversion = conversion)
    }

    fun setConvertedFormat(format: ConvertedFormat) = change { it.copy(convertedFormat = format) }

    /** Sets the bitrate of [format], Opus or AAC, to [kbps]. */
    fun setBitrate(format: ConvertedFormat, kbps: Int) = change {
        when (format) {
            ConvertedFormat.Opus -> it.copy(opusBitrate = kbps)
            ConvertedFormat.Aac -> it.copy(aacBitrate = kbps)
            ConvertedFormat.Flac -> it
        }
    }

    /** The phone has no folder picker to choose a folder with. */
    fun noFolderPicker() = showText(R.string.settings_no_file_picker)

    /** The message has shown. */
    fun messageShown() {
        message.value = null
    }

    /** Writes a change to the settings; a failure says so. */
    private fun change(transform: (Settings) -> Settings) =
        launchWrite(::showText) { settings.update(transform) }

    private fun showText(text: Int) {
        message.value = text
    }
}
