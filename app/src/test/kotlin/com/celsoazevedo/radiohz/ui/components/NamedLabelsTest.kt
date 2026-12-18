package com.celsoazevedo.radiohz.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.testing.SampleData
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The labels that name a station or what a Retry retries set the name apart for text direction
 * (docs/text.md, Translation): in a right-to-left language every name, and in a left-to-right one a
 * name in a right-to-left script. A Latin name in English is left as it is.
 */
@RunWith(AndroidJUnit4::class)
class NamedLabelsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val resources
        get() = compose.activity.resources

    private fun isolated(name: String) = "\u2068$name\u2069"

    private fun assertLabel(label: String) {
        compose.onNode(hasContentDescription(label), useUnmergedTree = true).assertExists()
    }

    @Test
    @Config(qualifiers = "ar-rXB")
    fun inARightToLeftLanguageTheHeartAndRetryNameTheirStationApart() {
        compose.showComponents {
            FavouriteButton(isFavourite = false, onClick = {}, stationName = "Radio 1!")
            FavouriteButton(isFavourite = true, onClick = {}, stationName = "KEXP (Seattle)")
            ErrorState("Could not play", onRetry = {}, retryLabel = retryNamed("Radio 1!"))
        }

        assertLabel(resources.getString(R.string.add_station_to_favourites, isolated("Radio 1!")))
        assertLabel(
            resources.getString(
                R.string.remove_station_from_favourites,
                isolated("KEXP (Seattle)"),
            ),
        )
        assertLabel(resources.getString(R.string.retry_named, isolated("Radio 1!")))
    }

    @Test
    @Config(qualifiers = "en-rGB")
    fun inEnglishOnlyARightToLeftNameIsSetApart() {
        val arabic = SampleData.rightToLeft.name
        compose.showComponents {
            FavouriteButton(isFavourite = false, onClick = {}, stationName = arabic)
            FavouriteButton(isFavourite = true, onClick = {}, stationName = "Radio 1!")
            CouldNotUpdate(onRetry = {}, retryLabel = retryNamed(arabic))
        }

        assertLabel("Add ${isolated(arabic)} to favourites")
        assertLabel("Remove Radio 1! from favourites")
        assertLabel("Retry ${isolated(arabic)}")
    }
}
