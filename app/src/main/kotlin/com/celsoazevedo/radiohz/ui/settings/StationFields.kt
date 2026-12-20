package com.celsoazevedo.radiohz.ui.settings

import android.graphics.ImageDecoder
import androidx.lifecycle.SavedStateHandle
import com.celsoazevedo.radiohz.data.OwnStationRepository
import com.celsoazevedo.radiohz.data.image.isOwnLogo
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.StateFlow

/**
 * The fields of a station's form and of the Edit station page, kept in [savedState], so that they
 * come back after Android ended the app in the background: the name, the stream address (unused on
 * the Edit station page), the logo's web address and the website, as typed, and the `favicon` of
 * the image from the device chosen as the logo. A logo is one or the other: setting either clears
 * the other.
 */
internal class StationFields(private val savedState: SavedStateHandle) {
    /** The texts, in the order of [NAME], [STREAM], [LOGO] and [WEBSITE]; empty until [fill]. */
    val texts: StateFlow<List<String>> = savedState.getStateFlow(FIELDS, emptyList())

    /** The `favicon` naming the image from the device chosen as the logo, or null. */
    val image: StateFlow<String?> = savedState.getStateFlow(IMAGE, null)

    /** Whether the fields hold their first values. */
    val loaded: Boolean
        get() = texts.value.size == COUNT

    /** Gives the fields their first values: a [favicon] of either kind fills the logo. */
    fun fill(name: String, streamAddress: String, favicon: String, website: String) {
        savedState[IMAGE] = favicon.takeIf(::isOwnLogo)
        savedState[FIELDS] =
            listOf(name, streamAddress, favicon.takeUnless(::isOwnLogo).orEmpty(), website)
    }

    /**
     * Sets the field at [index] to [text]; false, changing nothing, until the fields are loaded.
     */
    fun set(index: Int, text: String): Boolean {
        val current = texts.value
        if (current.size != COUNT) return false
        savedState[FIELDS] = current.toMutableList().apply { set(index, text) }
        return true
    }

    /** Makes [favicon], a web address or an image from the device, the logo. */
    fun setLogo(favicon: String): Boolean {
        if (!loaded) return false
        savedState[IMAGE] = favicon.takeIf(::isOwnLogo)
        return set(LOGO, favicon.takeUnless(::isOwnLogo).orEmpty())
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
        return setLogo(favicon)
    }

    companion object {
        /** The key of the texts in the saved state. */
        private const val FIELDS = "station_form_fields"
        private const val IMAGE = "station_form_image"
        const val NAME = 0
        const val STREAM = 1
        const val LOGO = 2
        const val WEBSITE = 3
        private const val COUNT = 4
    }
}
