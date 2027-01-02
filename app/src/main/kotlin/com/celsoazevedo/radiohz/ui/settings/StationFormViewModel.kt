package com.celsoazevedo.radiohz.ui.settings

import android.graphics.ImageDecoder
import androidx.compose.foundation.text.input.TextFieldState
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.OwnStationRepository
import com.celsoazevedo.radiohz.data.isStorageFailure
import com.celsoazevedo.radiohz.data.validation.TextCap
import com.celsoazevedo.radiohz.data.validation.cleanText
import com.celsoazevedo.radiohz.data.validation.webAddressOrNull
import com.celsoazevedo.radiohz.playback.StreamCheck
import com.celsoazevedo.radiohz.ui.components.launchWrite
import com.celsoazevedo.radiohz.ui.components.readOrNull
import com.celsoazevedo.radiohz.ui.components.stateForPage
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** What the form of a station the user adds or edits shows. */
data class StationFormState(
    /** Whether the fields hold their first values: the station's, read, when editing. */
    val loaded: Boolean = false,
    /** Whether the station to edit could not be read, as when the device's storage fails. */
    val unread: Boolean = false,
    val name: String = "",
    val streamAddress: String = "",
    /** The web address of the logo; empty while an image from the device is the logo, or none. */
    val logoAddress: String = "",
    /** The `favicon` naming the image from the device chosen as the logo, or null. */
    val image: String? = null,
    val website: String = "",
    /**
     * The fields the last Save found wrong; none while a field or the logo is not as it was then.
     */
    val wrong: Set<FormField> = emptySet(),
    val step: FormStep = FormStep.Editing,
    /** A one-off message for the snackbar; null once it has shown. */
    val message: Int? = null,
)

/** A field of the form that Save checks. */
enum class FormField {
    Name,
    StreamAddress,
    Website,
}

/** Where saving the form has got to. */
sealed interface FormStep {
    /** The form is being filled in. */
    data object Editing : FormStep

    /** The stream address is being tried. */
    data object Checking : FormStep

    /** Asking about the station named [name], which already plays from the stream address. */
    data class SameAddress(val name: String) : FormStep

    /** Asking, after the stream address could not be played. */
    data object Unplayable : FormStep

    /** The station named [name] is saved: [added], or changed. The page then closes. */
    data class Saved(val name: String, val added: Boolean) : FormStep
}

/**
 * The logic of the form of a station the user adds, or, with [stationId], of the one they added
 * with that ID (docs/features/settings-and-menu.md, add a station). Save checks the fields, points
 * out a station the user added or a favourite that already plays from the stream address, tries the
 * address with [streamCheck], and asks before saving one that could not be played; a station added
 * goes into the favourites ([OwnStationRepository.add]). The fields are kept in [savedState], so
 * that they come back after Android ended the app in the background.
 */
class StationFormViewModel(
    private val stationId: String?,
    private val ownStations: OwnStationRepository,
    private val streamCheck: StreamCheck,
    savedState: SavedStateHandle = SavedStateHandle(),
) : ViewModel() {
    private val fields = StationFields(savedState)
    private val local = MutableStateFlow(Local())

    val state: StateFlow<StationFormState> =
        combine(fields.values, local, ::formState).stateForPage(viewModelScope, StationFormState())

    /** The form as it is now, read at once, for Save: [state] follows a moment later. */
    private val current: StationFormState
        get() = formState(fields.current, local.value)

    /** The text of each field, which the page's fields hold and change themselves. */
    val name: TextFieldState
        get() = fields.name

    val streamAddress: TextFieldState
        get() = fields.streamAddress

    val website: TextFieldState
        get() = fields.website

    init {
        if (fields.current == null) load()
    }

    /** Retry, after the station could not be read: reads it again. */
    fun retry() {
        local.value = local.value.copy(unread = false)
        load()
    }

    /**
     * Makes the web address [address], checked by From the web's window, the logo, in place of an
     * image from the device.
     */
    fun useLogoAddress(address: String) = fields.setLogo(address)

    /**
     * Makes the image from the device at [source] the logo, in place of a web address; one that
     * cannot be used says so.
     */
    fun useImage(source: ImageDecoder.Source) {
        viewModelScope.launch {
            if (!fields.useImage(ownStations, source)) {
                local.value = local.value.copy(message = R.string.station_form_image_failed)
            }
        }
    }

    /** Removes the logo, whichever it is: an image from the device or a web address. */
    fun removeLogo() = fields.setLogo("")

    /** The phone has no app to choose an image with. */
    fun noPicker() {
        local.value = local.value.copy(message = R.string.settings_no_file_picker)
    }

    /**
     * Save: checks the fields, then the stream address, as the class says. Does nothing until the
     * fields are loaded, or while a Save is under way. Leaving the page gives up the try of the
     * address, and nothing is saved, once the page has moved away: a try that ends in the moment
     * that takes, about 0.3 seconds, still saves the station.
     */
    fun save() {
        val values = fields.current ?: return
        if (local.value.step != FormStep.Editing) return
        local.value = local.value.copy(checked = values)
        if (wrongIn(values).isNotEmpty()) return
        step(FormStep.Checking)
        viewModelScope.launch {
            val same = readOrNull {
                ownStations.sameAddress(values.streamAddress, except = stationId)
            }
            when {
                same == null -> failed(R.string.change_failed)
                same.isEmpty() -> checkThenStore()
                else -> step(FormStep.SameAddress(same.first().name))
            }
        }
    }

    /** Save anyway, after the question about the address: goes on with the save. */
    fun saveAnyway() {
        when (current.step) {
            is FormStep.SameAddress -> {
                step(FormStep.Checking)
                viewModelScope.launch { checkThenStore() }
            }
            FormStep.Unplayable -> {
                step(FormStep.Checking)
                store()
            }
            else -> {}
        }
    }

    /** Edit, after a question: back to the form, as it was. */
    fun edit() = step(FormStep.Editing)

    /** The message has shown. */
    fun messageShown() {
        local.value = local.value.copy(message = null)
    }

    private suspend fun checkThenStore() {
        if (streamCheck.plays(current.streamAddress)) store() else step(FormStep.Unplayable)
    }

    /** Stores the station, to the end even if the page is left meanwhile ([launchWrite]). */
    private fun store() =
        launchWrite(::failed) {
            val form = current
            val logo = form.image ?: form.logoAddress
            if (stationId == null) {
                ownStations.add(form.name, form.streamAddress, logo, form.website)
            } else {
                ownStations.update(stationId, form.name, form.streamAddress, logo, form.website)
            }
            step(
                FormStep.Saved(
                    cleanText(form.name, TextCap.StationName),
                    added = stationId == null,
                ),
            )
        }

    /**
     * The fields' first values: the station's when editing, empty otherwise. A station that cannot
     * be read shows the error state, with Retry (docs/data.md, damage to each store).
     */
    private fun load() = viewModelScope.launch {
        val station =
            try {
                stationId?.let { id -> ownStations.stations.first().firstOrNull { it.id == id } }
            } catch (e: Exception) {
                if (e is CancellationException || !isStorageFailure(e)) throw e
                local.value = local.value.copy(unread = true)
                return@launch
            }
        fields.fill(
            StationFields.Values(
                name = station?.name.orEmpty(),
                streamAddress = station?.url.orEmpty(),
                logo = station?.favicon.orEmpty(),
                website = station?.homepage.orEmpty(),
            ),
        )
    }

    private fun wrongIn(values: StationFields.Values): Set<FormField> = buildSet {
        if (cleanText(values.name, TextCap.StationName).isEmpty()) add(FormField.Name)
        if (webAddressOrNull(values.streamAddress) == null) add(FormField.StreamAddress)
        if (!usableAddress(values.website)) add(FormField.Website)
    }

    private fun step(step: FormStep) {
        local.value = local.value.copy(step = step)
    }

    /** A save that failed: [message] says so, over the form as it was. */
    private fun failed(message: Int) {
        local.value = local.value.copy(step = FormStep.Editing, message = message)
    }

    private fun formState(fields: StationFields.Values?, local: Local): StationFormState {
        val values = fields ?: StationFields.Values()
        return StationFormState(
            loaded = fields != null,
            unread = local.unread,
            name = values.name,
            streamAddress = values.streamAddress,
            logoAddress = values.logoAddress,
            image = values.image,
            website = values.website,
            wrong = if (fields != null && fields == local.checked) wrongIn(fields) else emptySet(),
            step = local.step,
            message = local.message,
        )
    }

    private data class Local(
        val unread: Boolean = false,
        /** What the fields held when Save last checked them: its errors show until one changes. */
        val checked: StationFields.Values? = null,
        val step: FormStep = FormStep.Editing,
        val message: Int? = null,
    )
}

/** An optional address: empty, or one the address check accepts. */
internal fun usableAddress(text: String) = text.isBlank() || webAddressOrNull(text) != null
