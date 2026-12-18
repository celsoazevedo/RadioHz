package com.celsoazevedo.radiohz.ui.settings

import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.SettingsRepository
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.CountryChoice
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.Mode
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.data.model.Theme
import com.celsoazevedo.radiohz.testing.TestAppGraph
import java.io.FileNotFoundException
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/**
 * The logic of Settings › Appearance, Settings › Country, About › Open-source licences and About ›
 * A licence's text, against the app graph's fakes (docs/testing.md, view models).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SmallViewModelsTest {
    private val graph = TestAppGraph()

    private val main = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(main)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /** Settings whose every write fails. */
    private val failingSettings =
        object : SettingsRepository by graph.settings {
            override suspend fun update(transform: (Settings) -> Settings) = throw IOException()
        }

    @Test
    fun appearanceShowsTheChosenThemeModePureBlackAndWallpaperColours() = runTest {
        graph.settings.settings.value =
            Settings(
                theme = Theme.Teal,
                mode = Mode.Dark,
                pureBlack = true,
                wallpaperColours = true,
            )
        val model = AppearanceViewModel(graph.settings)
        backgroundScope.launch { model.state.collect {} }
        runCurrent()

        assertEquals(Appearance(Theme.Teal, Mode.Dark, true, true), model.state.value.appearance)
    }

    @Test
    fun appearanceIsNothingUntilTheSettingsAreRead() {
        assertNull(AppearanceViewModel(graph.settings).state.value.appearance)
    }

    @Test
    fun eachAppearanceChoiceIsWrittenAtOnce() = runTest {
        val model = AppearanceViewModel(graph.settings)
        backgroundScope.launch { model.state.collect {} }

        model.setTheme(Theme.Purple)
        runCurrent()
        model.setMode(Mode.Light)
        runCurrent()
        model.setPureBlack(true)
        runCurrent()
        model.setWallpaperColours(true)
        runCurrent()

        assertEquals(
            Settings(
                theme = Theme.Purple,
                mode = Mode.Light,
                pureBlack = true,
                wallpaperColours = true,
            ),
            graph.settings.settings.value,
        )
        assertEquals(
            Appearance(Theme.Purple, Mode.Light, true, true),
            model.state.value.appearance,
        )

        // Off again, the theme chosen is kept.
        model.setWallpaperColours(false)
        runCurrent()
        assertEquals(Theme.Purple, graph.settings.settings.value.theme)
        assertEquals(false, graph.settings.settings.value.wallpaperColours)
    }

    @Test
    fun aFailedAppearanceWriteSaysTheChangeCouldNotBeMade() = runTest {
        val model = AppearanceViewModel(failingSettings)
        backgroundScope.launch { model.state.collect {} }

        model.setTheme(Theme.Purple)
        runCurrent()
        assertEquals(R.string.change_failed, model.state.value.message)

        model.messageShown()
        runCurrent()
        assertNull(model.state.value.message)
    }

    @Test
    fun countryShowsAutomaticWithTheCountryItGives() = runTest {
        graph.settings.automaticCountry.value = Country("PT")
        val model = CountryViewModel(graph.settings, graph.references)
        backgroundScope.launch { model.state.collect {} }
        runCurrent()

        assertEquals(CountryChoice.Automatic, model.state.value.choice)
        assertEquals(Country("PT"), model.state.value.automatic)
        assertEquals(Locale.getISOCountries().size, model.state.value.countries.size)
    }

    @Test
    fun countryShowsAChosenCountryAndTheOneAutomaticGives() = runTest {
        val chosen = CountryChoice.Chosen(Country("IE"))
        graph.settings.settings.value = Settings(country = chosen)
        graph.settings.automaticCountry.value = Country("PT")
        val model = CountryViewModel(graph.settings, graph.references)
        backgroundScope.launch { model.state.collect {} }
        runCurrent()

        assertEquals(chosen, model.state.value.choice)
        assertEquals(Country("PT"), model.state.value.automatic)
    }

    @Test
    fun choosingACountryOrAutomaticIsWrittenAtOnce() = runTest {
        val model = CountryViewModel(graph.settings, graph.references)
        backgroundScope.launch { model.state.collect {} }

        model.choose(CountryChoice.Chosen(Country("JP")))
        runCurrent()
        assertEquals(CountryChoice.Chosen(Country("JP")), graph.settings.settings.value.country)

        model.choose(CountryChoice.Automatic)
        runCurrent()
        assertEquals(CountryChoice.Automatic, graph.settings.settings.value.country)
    }

    @Test
    fun aFailedCountryWriteSaysTheChangeCouldNotBeMade() = runTest {
        val model = CountryViewModel(failingSettings, graph.references)
        backgroundScope.launch { model.state.collect {} }

        model.choose(CountryChoice.Automatic)
        runCurrent()
        assertEquals(R.string.change_failed, model.state.value.message)

        model.messageShown()
        runCurrent()
        assertNull(model.state.value.message)
    }

    @Test
    fun licencesAreReadAndSortedByName() = runTest {
        val model = ReadingViewModel({ readLibraries(SAMPLE_LIBRARIES.byteInputStream()) }, main)
        backgroundScope.launch { model.list.collect {} }
        runCurrent()

        val libraries = (model.list.value as ListState.Showing).items
        assertEquals(
            listOf("Activity", "kotlinx-coroutines-core", "Preferences External Protobuf"),
            libraries.map { it.shownName },
        )
        assertEquals(listOf("Apache License 2.0"), libraries[0].licenceNames)
        assertEquals(listOf(BSD_LICENCE_NAME), libraries[2].licenceNames)
    }

    /** A licence the check cannot match to an SPDX identifier is named by its name, or address. */
    @Test
    fun aLicenceWithoutAnSpdxIdentifierIsNamedByItsNameOrAddress() {
        val library =
            readLibraries(
                    """
                    [{"groupId": "g", "artifactId": "a", "version": "1",
                      "unknownLicenses": [{"name": "Custom licence"}, {"url": "https://example.com/l"}]}]
                    """
                        .byteInputStream(),
                )
                .single()

        assertEquals(listOf("Custom licence", "https://example.com/l"), library.licenceNames)
    }

    /**
     * The check names every licence it knows, so a licence without a name is not in the list the
     * build writes, and the list is not read.
     */
    @Test
    fun aListWithALicenceWithoutANameIsAnError() = runTest {
        val list =
            """[{"groupId": "g", "artifactId": "a", "version": "1", "spdxLicenses": [{"identifier": "MIT"}]}]"""
        val model = ReadingViewModel({ readLibraries(list.byteInputStream()) }, main)
        backgroundScope.launch { model.list.collect {} }
        runCurrent()

        assertEquals(ListState.Error, model.list.value)
    }

    @Test
    fun licencesAreLoadingUntilRead() {
        val model = ReadingViewModel({ readLibraries(SAMPLE_LIBRARIES.byteInputStream()) }, main)

        assertEquals(ListState.Loading, model.list.value)
    }

    @Test
    fun aListThatCannotBeReadIsAnErrorAndRetryReadsAgain() = runTest {
        var text: String? = null
        val model =
            ReadingViewModel(
                { readLibraries(text?.byteInputStream() ?: throw FileNotFoundException()) },
                main,
            )
        backgroundScope.launch { model.list.collect {} }
        runCurrent()
        assertEquals(ListState.Error, model.list.value)

        text = SAMPLE_LIBRARIES
        model.retry()
        runCurrent()
        assertEquals(3, (model.list.value as ListState.Showing).items.size)
    }

    @Test
    fun eachLicenceOfTheLibrariesIsListedOnceByName() {
        val licences = readLibraries(SAMPLE_LIBRARIES.byteInputStream()).spdxLicences()

        assertEquals(listOf("Apache-2.0", "BSD-3-Clause"), licences.map { it.identifier })
        assertEquals(listOf("Apache License 2.0", BSD_LICENCE_NAME), licences.map { it.name })
    }

    /**
     * A notice goes with the library it names, whatever its version, and its licences join the
     * library's, once each, and so the licence texts; other libraries are as the list gives them.
     */
    @Test
    fun aNoticeGoesWithItsLibraryAndAddsItsLicences() {
        val mpl = SpdxLicence("MPL-2.0", "Mozilla Public License 2.0")
        val bsd = SpdxLicence("BSD-3-Clause", BSD_LICENCE_NAME)
        val notices =
            listOf(
                Notice("androidx.datastore", "datastore-preferences-external-protobuf", 1),
                Notice(
                    "androidx.datastore",
                    "datastore-preferences-external-protobuf",
                    2,
                    listOf(mpl, bsd),
                ),
                Notice("org.example", "absent", 3),
            )

        val libraries = readLibraries(SAMPLE_LIBRARIES.byteInputStream(), notices)

        assertEquals(
            listOf(emptyList(), emptyList(), listOf(1, 2)),
            libraries.map { it.notices },
        )
        assertEquals(
            listOf(BSD_LICENCE_NAME, "Mozilla Public License 2.0"),
            libraries[2].licenceNames,
        )
        assertEquals(
            listOf("Apache-2.0", "BSD-3-Clause", "MPL-2.0"),
            libraries.spdxLicences().map { it.identifier },
        )
    }

    @Test
    fun aLicenceTextIsReadInParagraphsThatFlow() = runTest {
        val model = ReadingViewModel({ readParagraphs(SAMPLE_LICENCE.byteInputStream()) }, main)
        backgroundScope.launch { model.list.collect {} }
        runCurrent()

        assertEquals(ListState.Showing(SAMPLE_LICENCE_PARAGRAPHS), model.list.value)
    }

    @Test
    fun aLicenceTextIsLoadingUntilRead() {
        val model = ReadingViewModel({ readParagraphs(SAMPLE_LICENCE.byteInputStream()) }, main)

        assertEquals(ListState.Loading, model.list.value)
    }

    @Test
    fun aLicenceTextThatCannotBeReadIsAnErrorAndRetryReadsAgain() = runTest {
        var text: String? = null
        val model =
            ReadingViewModel(
                { readParagraphs(text?.byteInputStream() ?: throw FileNotFoundException()) },
                main,
            )
        backgroundScope.launch { model.list.collect {} }
        runCurrent()
        assertEquals(ListState.Error, model.list.value)

        text = SAMPLE_LICENCE
        model.retry()
        runCurrent()
        assertEquals(ListState.Showing(SAMPLE_LICENCE_PARAGRAPHS), model.list.value)
    }

    /** Paragraphs end at a blank line, however many and whatever line ends the file uses. */
    @Test
    fun paragraphsEndAtBlankLines() {
        assertEquals(
            listOf("One line and another.", "Two."),
            paragraphsOf("\r\n  One line\r\n    and another.\r\n \r\n\r\nTwo.\n"),
        )
        assertEquals(emptyList<String>(), paragraphsOf(" \n\n "))
    }

    /**
     * Lines of asterisks are a frame only when a second one closes it and every line between them
     * starts and ends with an asterisk; then the frame is dropped and its lines read plainly.
     */
    @Test
    fun aFrameIsDroppedOnlyWhenItClosesAndEveryLineHasBothEdges() {
        assertEquals(
            listOf("Heading", "Text inside."),
            paragraphsOf(
                "*****\n*  Heading  *\n*  -------  *\n*           *\n* Text inside. *\n*****",
            ),
        )
        assertEquals(
            "a lone line of asterisks opens no frame",
            listOf("Before.", "* bullet item", "After *"),
            paragraphsOf("Before.\n\n***\n\n* bullet item\n\nAfter *"),
        )
        assertEquals(
            "a line missing its right edge makes no frame",
            listOf("* inside *", "* missing edge"),
            paragraphsOf("***\n* inside *\n* missing edge\n***"),
        )
    }

    /** A line of one mark draws nothing, so it stays; a line of two or more is dropped. */
    @Test
    fun aSingleMarkIsNotADrawnLine() {
        assertEquals(
            listOf("Heading", "- = *", "Text - and more"),
            paragraphsOf("Heading\n--\n\n- = *\n\nText\n-\nand more"),
        )
    }

    /** A line that starts with an asterisk and a space is a list item, and starts a paragraph. */
    @Test
    fun aListItemStartsAParagraphOfItsOwn() {
        assertEquals(
            listOf("The conditions:", "* One, which wraps.", "* Two."),
            paragraphsOf("The conditions:\n    * One,\nwhich wraps.\n    * Two."),
        )
    }

    @Test
    fun aMalformedListIsAnError() = runTest {
        val model = ReadingViewModel({ readLibraries("[{\"groupId\": 1}".byteInputStream()) }, main)
        backgroundScope.launch { model.list.collect {} }
        runCurrent()

        assertEquals(ListState.Error, model.list.value)
    }
}
