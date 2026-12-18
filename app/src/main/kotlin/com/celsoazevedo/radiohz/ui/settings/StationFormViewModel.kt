package com.celsoazevedo.radiohz.ui.settings

import android.graphics.ImageDecoder
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.OwnStationRepository
import com.celsoazevedo.radiohz.data.image.isOwnLogo
import com.celsoazevedo.radiohz.data.isStorageFailure
import com.celsoazevedo.radiohz.data.validation.TextCap
import com.celsoazevedo.radiohz.data.validation.cleanText
import com.celsoazevedo.radiohz.data.validation.webAddressOrNull
import com.celsoazevedo.radiohz.playback.StreamCheck
import com.celsoazevedo.radiohz.ui.components.launchWrite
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
    /** The fields found wrong on the last Save. */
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
    private val savedState: SavedStateHandle = SavedStateHandle(),
) : ViewModel() {
    private val fields = savedState.getStateFlow(FIELDS, emptyList<String>())
    private val image = savedState.getStateFlow<String?>(IMAGE, null)
    private val local = MutableStateFlow(Local())

    val state: StateFlow<StationFormState> =
        combine(fields, image, local, ::formState).stateForPage(viewModelScope, StationFormState())

    /** The form as it is now, read at once, for Save: [state] follows a moment later. */
    private val current: StationFormState
        get() = formState(fields.value, image.value, local.value)

    init {
        if (fields.value.size != FIELD_COUNT) load()
    }

    /** Retry, after the station could not be read: reads it again. */
    fun retry() {
        local.value = local.value.copy(unread = false)
        load()
    }

    fun setName(text: String) = setField(NAME, text)

    fun setStreamAddress(text: String) = setField(STREAM, text)

    /**
     * Makes the web address [address], checked by From the web's window, the logo, in place of an
     * image from the device.
     */
    fun useLogoAddress(address: String) {
        savedState[IMAGE] = null
        setField(LOGO, address)
    }

    fun setWebsite(text: String) = setField(WEBSITE, text)

    /**
     * Makes the image from the device at [source] the logo, in place of a web address; one that
     * cannot be used says so.
     */
    fun useImage(source: ImageDecoder.Source) {
        viewModelScope.launch {
            try {
                savedState[IMAGE] = ownStations.keepLogo(source)
                setField(LOGO, "")
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // IOException, or an image Android refuses to decode.
                local.value = local.value.copy(message = R.string.station_form_image_failed)
            }
        }
    }

    /** Removes the logo, whichever it is: an image from the device or a web address. */
    fun removeLogo() {
        savedState[IMAGE] = null
        setField(LOGO, "")
    }

    /** The phone has no app to choose an image with. */
    fun noPicker() {
        local.value = local.value.copy(message = R.string.settings_no_file_picker)
    }

    /**
     * Save: checks the fields, then the stream address, as the class says. Does nothing until the
     * fields are loaded, or while a Save is under way.
     */
    fun save() {
        val form = current
        if (!form.loaded || form.step != FormStep.Editing) return
        val wrong = buildSet {
            if (cleanText(form.name, TextCap.StationName).isEmpty()) add(FormField.Name)
            if (webAddressOrNull(form.streamAddress) == null) add(FormField.StreamAddress)
            if (!usable(form.website)) add(FormField.Website)
        }
        local.value = local.value.copy(wrong = wrong)
        if (wrong.isNotEmpty()) return
        step(FormStep.Checking)
        write {
            val same = ownStations.sameAddress(form.streamAddress, except = stationId)
            if (same.isEmpty()) checkThenStore() else step(FormStep.SameAddress(same.first().name))
        }
    }

    /** Save anyway, after the question about the address: goes on with the save. */
    fun saveAnyway() {
        when (current.step) {
            is FormStep.SameAddress -> {
                step(FormStep.Checking)
                write { checkThenStore() }
            }
            FormStep.Unplayable -> {
                step(FormStep.Checking)
                write { store() }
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

    private suspend fun store() {
        val form = current
        val logo = form.image ?: form.logoAddress
        if (stationId == null) {
            ownStations.add(form.name, form.streamAddress, logo, form.website)
        } else {
            ownStations.update(stationId, form.name, form.streamAddress, logo, form.website)
        }
        step(FormStep.Saved(cleanText(form.name, TextCap.StationName), added = stationId == null))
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
        val favicon = station?.favicon.orEmpty()
        savedState[IMAGE] = favicon.takeIf(::isOwnLogo)
        savedState[FIELDS] =
            listOf(
                station?.name.orEmpty(),
                station?.url.orEmpty(),
                favicon.takeUnless(::isOwnLogo).orEmpty(),
                station?.homepage.orEmpty(),
            )
    }

    private fun setField(index: Int, text: String) {
        val current = fields.value
        if (current.size != FIELD_COUNT) return
        savedState[FIELDS] = current.toMutableList().apply { set(index, text) }
        if (local.value.wrong.isNotEmpty()) local.value = local.value.copy(wrong = emptySet())
    }

    private fun step(step: FormStep) {
        local.value = local.value.copy(step = step)
    }

    /** Runs a write; a failure says so and goes back to the form. */
    private fun write(block: suspend () -> Unit) =
        launchWrite({ message ->
            local.value = local.value.copy(step = FormStep.Editing, message = message)
        }) {
            block()
        }

    private fun formState(fields: List<String>, image: String?, local: Local) =
        StationFormState(
            loaded = fields.size == FIELD_COUNT,
            unread = local.unread,
            name = fields.getOrElse(NAME) { "" },
            streamAddress = fields.getOrElse(STREAM) { "" },
            logoAddress = fields.getOrElse(LOGO) { "" },
            image = image,
            website = fields.getOrElse(WEBSITE) { "" },
            wrong = local.wrong,
            step = local.step,
            message = local.message,
        )

    private data class Local(
        val unread: Boolean = false,
        val wrong: Set<FormField> = emptySet(),
        val step: FormStep = FormStep.Editing,
        val message: Int? = null,
    )

    private companion object {
        /** The key of the fields in the saved state: name, stream address, logo, website. */
        const val FIELDS = "station_form_fields"
        const val IMAGE = "station_form_image"
        const val NAME = 0
        const val STREAM = 1
        const val LOGO = 2
        const val WEBSITE = 3
        const val FIELD_COUNT = 4

        /** An optional address: empty, or one the address check accepts. */
        fun usable(text: String) = text.isBlank() || webAddressOrNull(text) != null
    }
}
