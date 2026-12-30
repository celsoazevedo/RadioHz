package com.celsoazevedo.radiohz.ui.settings

import android.graphics.ImageDecoder
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewmodel.compose.SavedStateHandleSaveableApi
import androidx.lifecycle.viewmodel.compose.saveable
import com.celsoazevedo.radiohz.data.OwnStationRepository
import com.celsoazevedo.radiohz.data.image.isOwnLogo
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine

/**
 * The fields of a station's form and of the Edit station page, kept in [savedState], so that they
 * come back after Android ended the app in the background. Each text is its field's own state,
 * which typing changes at once: text that went through a flow and back would come back late, over
 * what was typed meanwhile.
 */
internal class StationFields(private val savedState: SavedStateHandle) {
    val name = text("station_form_name")

    /** Unused on the Edit station page. */
    val streamAddress = text("station_form_stream")

    val website = text("station_form_website")

    /** The logo, as [Values.logo]; null until [fill]. */
    private val logo: StateFlow<String?> = savedState.getStateFlow(LOGO, null)

    /** What the fields hold now; null until they hold their first values. */
    val current: Values?
        get() =
            logo.value?.let {
                Values(
                    name.text.toString(),
                    streamAddress.text.toString(),
                    it,
                    website.text.toString(),
                )
            }

    /** [current], as it changes. */
    val values: Flow<Values?> =
        combine(
            snapshotFlow { listOf(name, streamAddress, website).map { it.text.toString() } },
            logo,
        ) { _, _ ->
            current
        }

    /** Gives the fields their first values, or others in place of all they hold. */
    fun fill(values: Values) {
        name.fill(values.name)
        streamAddress.fill(values.streamAddress)
        website.fill(values.website)
        savedState[LOGO] = values.logo
    }

    /**
     * Makes [favicon], a web address or an image from the device, the logo, or removes it when
     * empty; changes nothing until the fields are loaded.
     */
    fun setLogo(favicon: String) {
        if (current != null) savedState[LOGO] = favicon
    }

    /**
     * Copies the image at [source] into the app as a logo ([OwnStationRepository.keepLogo]) and
     * makes it the logo; false, changing nothing, when the image cannot be used.
     */
    suspend fun useImage(ownStations: OwnStationRepository, source: ImageDecoder.Source): Boolean {
        val favicon =
            try {
                ownStations.keepLogo(source)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // IOException, or an image Android refuses to decode.
                return false
            }
        setLogo(favicon)
        return true
    }

    @OptIn(SavedStateHandleSaveableApi::class)
    private fun text(key: String): TextFieldState =
        savedState.saveable(key, saver = TextFieldState.Saver) { TextFieldState() }

    /** Puts [text] in the field, with nothing before it for a keyboard's Undo to bring back. */
    private fun TextFieldState.fill(text: String) {
        setTextAndPlaceCursorAtEnd(text)
        undoState.clearHistory()
    }

    /**
     * What the fields hold: the texts as typed, and the [logo], the `favicon` of the station: a web
     * address, or the name of an image from the device, or empty for none.
     */
    data class Values(
        val name: String = "",
        val streamAddress: String = "",
        val logo: String = "",
        val website: String = "",
    ) {
        /**
         * The web address of the logo; empty while an image from the device is the logo, or none.
         */
        val logoAddress: String
            get() = logo.takeUnless(::isOwnLogo).orEmpty()

        /** The `favicon` naming the image from the device chosen as the logo, or null. */
        val image: String?
            get() = logo.takeIf(::isOwnLogo)
    }

    private companion object {
        /** The key of the logo in the saved state. */
        const val LOGO = "station_form_logo"
    }
}
