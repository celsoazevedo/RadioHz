package com.celsoazevedo.radiohz.ui.settings

import android.graphics.ImageDecoder
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.OwnStationRepository
import com.celsoazevedo.radiohz.data.StationEditRepository
import com.celsoazevedo.radiohz.data.isStorageFailure
import com.celsoazevedo.radiohz.data.model.EditedStation
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.data.model.StationEdit
import com.celsoazevedo.radiohz.data.model.StationSource
import com.celsoazevedo.radiohz.data.validation.TextCap
import com.celsoazevedo.radiohz.data.validation.cleanText
import com.celsoazevedo.radiohz.data.validation.webAddressOrNull
import com.celsoazevedo.radiohz.ui.components.launchWrite
import com.celsoazevedo.radiohz.ui.components.stateForPage
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the Edit station page shows. */
data class StationEditState(
    /** Whether the station is read and the fields hold their first values. */
    val loaded: Boolean = false,
    /**
     * Whether the station could not be read: the device's storage failed, the phone does not have
     * it, or the user added it, which its own form edits.
     */
    val unread: Boolean = false,
    /** The station as its source has it, without the user's edit; null until it is read. */
    val original: Station? = null,
    /** Whether the stored station has an edit, which Use Radio Browser's details removes. */
    val edited: Boolean = false,
    val name: String = "",
    /** The web address of the logo; empty while an image from the device is the logo, or none. */
    val logoAddress: String = "",
    /** The `favicon` naming the image from the device chosen as the logo, or null. */
    val image: String? = null,
    val website: String = "",
    /** Whether the last Save found the website, not changed since, not a usable address. */
    val websiteWrong: Boolean = false,
    /** Editing, then [FormStep.Saved], when the page closes. */
    val step: FormStep = FormStep.Editing,
    /** A one-off message for the snackbar; null once it has shown. */
    val message: Int? = null,
    /** The edit Use Radio Browser's details has just removed, for its message with Undo. */
    val removed: StationEdit? = null,
) {
    /**
     * Whether the name differs from the source's: an empty name, or one that is the source's once
     * cleaned, does not, since Save keeps the source's for it.
     */
    val nameDiffers: Boolean
        get() {
            val source = original?.name ?: return false
            val cleaned = cleanText(name, TextCap.StationName)
            return name != source && cleaned.isNotEmpty() && cleaned != source
        }

    /** Whether the logo differs from the source's: an image from the device, or another address. */
    val logoDiffers: Boolean
        get() {
            val source = original?.favicon ?: return false
            return image != null || differs(logoAddress, source)
        }

    /** Whether the website differs from the source's, as typed or in its canonical form. */
    val websiteDiffers: Boolean
        get() {
            val source = original?.homepage ?: return false
            return differs(website, source)
        }

    private companion object {
        /** Whether the address [text] is not [source], as typed or once made canonical. */
        fun differs(text: String, source: String): Boolean {
            if (text == source) return false
            val canonical = if (text.isBlank()) "" else webAddressOrNull(text)?.toString() ?: text
            return canonical != source
        }
    }
}

/**
 * The logic of the Edit station page (docs/features/settings-and-menu.md, edit station): the user's
 * own name, logo and website for the station from radio-browser or the Icecast directory with
 * [stationId], kept on this device by [stationEdits]. The fields start as the station shows, the
 * edit applied; each can be put back as the source has it. Save stores what differs; Use Radio
 * Browser's details removes every edit at once, with Undo. An image from the device is kept as a
 * station the user adds keeps its logo ([OwnStationRepository.keepLogo]). The fields are kept in
 * [savedState], so that they come back after Android ended the app in the background.
 */
class StationEditViewModel(
    private val stationId: String,
    private val stationEdits: StationEditRepository,
    private val ownStations: OwnStationRepository,
    savedState: SavedStateHandle = SavedStateHandle(),
) : ViewModel() {
    private val fields = StationFields(savedState)
    private val station = MutableStateFlow<EditedStation?>(null)
    private val local = MutableStateFlow(Local())
    private var reading: Job? = null

    val state: StateFlow<StationEditState> =
        combine(fields.values, station, local, ::editState)
            .stateForPage(viewModelScope, StationEditState())

    /** The text of each field, which the page's fields hold and change themselves. */
    val name: TextFieldState
        get() = fields.name

    val website: TextFieldState
        get() = fields.website

    init {
        read()
    }

    /** Retry, after the station could not be read: reads it again. */
    fun retry() {
        local.update { it.copy(unread = false) }
        read()
    }

    /**
     * Makes the web address [address], checked by From the web's window, the logo, in place of an
     * image from the device.
     */
    fun useLogoAddress(address: String) {
        fields.setLogo(address)
    }

    /**
     * Makes the image from the device at [source] the logo, in place of a web address; one that
     * cannot be used says so.
     */
    fun useImage(source: ImageDecoder.Source) {
        viewModelScope.launch {
            if (!fields.useImage(ownStations, source)) {
                local.update { it.copy(message = R.string.station_form_image_failed) }
            }
        }
    }

    /** The phone has no app to choose an image with. */
    fun noPicker() {
        local.update { it.copy(message = R.string.settings_no_file_picker) }
    }

    /** The name's reset button: the source's name, in the field. */
    fun useSourceName() {
        station.value?.let { name.setTextAndPlaceCursorAtEnd(it.original.name) }
    }

    /** The logo's reset button: the source's logo, or none, as the logo. */
    fun useSourceLogo() {
        station.value?.let { fields.setLogo(it.original.favicon) }
    }

    /** The website's reset button: the source's website, in the field. */
    fun useSourceWebsite() {
        station.value?.let { website.setTextAndPlaceCursorAtEnd(it.original.homepage) }
    }

    /**
     * Save: an address that is not usable as the website says so; otherwise the fields are stored
     * as the station's edit, and the page closes. Does nothing until the station is read, or while
     * a Save or Use Radio Browser's details is under way.
     */
    fun save() {
        val form = editState(fields.current, station.value, local.value)
        val original = form.original
        if (!form.loaded || original == null || form.step != FormStep.Editing) return
        if (local.value.writing) return
        if (!usableAddress(form.website)) {
            local.update { it.copy(refused = form.website) }
            return
        }
        local.update { it.copy(writing = true) }
        write {
            stationEdits.save(stationId, form.name, form.image ?: form.logoAddress, form.website)
            val name = cleanText(form.name, TextCap.StationName).ifEmpty { original.name }
            local.update { it.copy(writing = false, step = FormStep.Saved(name, added = false)) }
        }
    }

    /**
     * Use Radio Browser's details: removes every edit of the station at once, and puts the source's
     * values in the fields; the page stays open, and its message offers Undo. Does nothing while a
     * Save or another use is under way. A use that finds no edit, as a second tap does once the
     * first has removed it but before the page hides the button, keeps the first's Undo.
     */
    fun useSourceDetails() {
        val original = station.value?.original ?: return
        val before = fields.current ?: return
        if (local.value.writing) return
        local.update { it.copy(writing = true) }
        write {
            val removed = stationEdits.reset(stationId)
            fields.fill(original.values())
            local.update {
                it.copy(
                    writing = false,
                    refused = null,
                    removed = removed?.let { edit -> Removed(edit, before) } ?: it.removed,
                )
            }
        }
    }

    /** Undo, after Use Radio Browser's details: puts [edit] back, and the fields as they were. */
    fun undo(edit: StationEdit) {
        val removed = local.value.removed?.takeIf { it.edit == edit } ?: return
        write {
            stationEdits.restore(edit)
            fields.fill(removed.before)
        }
    }

    /** The message for [edit] removed has gone. */
    fun removedShown(edit: StationEdit) {
        local.update { if (it.removed?.edit == edit) it.copy(removed = null) else it }
    }

    /** The message has shown. */
    fun messageShown() {
        local.update { it.copy(message = null) }
    }

    /**
     * Reads the station, as its source has it and with its edit, at once and each time either
     * changes; the fields take the station's values the first time, unless they came back from the
     * saved state. A station that cannot be read, that the phone does not have, or that the user
     * added, shows the error state, with Retry (docs/data.md, damage to each store).
     */
    private fun read() {
        reading?.cancel()
        reading = viewModelScope.launch {
            try {
                stationEdits.station(stationId).collect { found ->
                    if (found == null || found.original.source == StationSource.Own) {
                        station.value = null
                        local.update { it.copy(unread = true) }
                    } else {
                        if (fields.current == null) fields.fill(found.shown.values())
                        station.value = found
                        local.update { it.copy(unread = false) }
                    }
                }
            } catch (e: Exception) {
                if (e is CancellationException || !isStorageFailure(e)) throw e
                local.update { it.copy(unread = true) }
            }
        }
    }

    /** Runs a write; a failure says so, and the page stays as it was. */
    private fun write(block: suspend () -> Unit) =
        launchWrite({ message -> local.update { it.copy(writing = false, message = message) } }) {
            block()
        }

    /** What the page's fields hold for this station, as it is. */
    private fun Station.values() =
        StationFields.Values(name = name, logo = favicon, website = homepage)

    private fun editState(
        fields: StationFields.Values?,
        station: EditedStation?,
        local: Local,
    ): StationEditState {
        val values = fields ?: StationFields.Values()
        return StationEditState(
            loaded = fields != null && station != null,
            unread = local.unread,
            original = station?.original,
            edited = station?.edit != null,
            name = values.name,
            logoAddress = values.logoAddress,
            image = values.image,
            website = values.website,
            websiteWrong = values.website == local.refused,
            step = local.step,
            message = local.message,
            removed = local.removed?.edit,
        )
    }

    /** The [edit] Use Radio Browser's details removed, and the fields as they were [before]. */
    private data class Removed(val edit: StationEdit, val before: StationFields.Values)

    private data class Local(
        val unread: Boolean = false,
        /** The website Save last refused: its error shows until the field changes. */
        val refused: String? = null,
        /** Whether a Save or Use Radio Browser's details is under way. */
        val writing: Boolean = false,
        val step: FormStep = FormStep.Editing,
        val message: Int? = null,
        val removed: Removed? = null,
    )
}
