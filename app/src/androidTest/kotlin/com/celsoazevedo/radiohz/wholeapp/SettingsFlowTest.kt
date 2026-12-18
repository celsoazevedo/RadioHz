package com.celsoazevedo.radiohz.wholeapp

import android.app.UiModeManager
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.MAX_BACKUP_RECORD_BYTES
import com.celsoazevedo.radiohz.data.db.StationEntity
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.CountryChoice
import com.celsoazevedo.radiohz.data.model.Mode
import com.celsoazevedo.radiohz.data.model.RecordingConversion
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.data.model.StartPage
import com.celsoazevedo.radiohz.data.model.Theme
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.playback.station
import com.celsoazevedo.radiohz.testing.DownloadsFile
import com.celsoazevedo.radiohz.testing.WholeApp
import com.celsoazevedo.radiohz.testing.answerFilePicker
import com.celsoazevedo.radiohz.testing.showsPage
import com.celsoazevedo.radiohz.testing.string
import com.celsoazevedo.radiohz.testing.tapTab
import com.celsoazevedo.radiohz.testing.waitForNoNode
import com.celsoazevedo.radiohz.testing.waitForNode
import com.celsoazevedo.radiohz.testing.waitForText
import com.celsoazevedo.radiohz.ui.format.countryName
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.theme.ContrastLevel
import com.celsoazevedo.radiohz.ui.theme.SchemeStyle
import com.celsoazevedo.radiohz.ui.theme.colorSchemeOf
import java.time.Duration
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Settings through its real pages (docs/features/settings-and-menu.md; docs/settings.md;
 * docs/data.md, backup, import and clear cache): the theme and pure black applied at once
 * everywhere, the country of the Stations page, Clear cache while a station plays, and a backup
 * exported to a file, imported back, and refused when damaged or too large.
 */
@RunWith(AndroidJUnit4::class)
class SettingsFlowTest {
    @get:Rule(order = 0) val app = WholeApp()

    @get:Rule(order = 1) val compose = app.composeRule()

    private val locale
        get() = app.application.resources.configuration.locales[0]

    /**
     * A theme, the mode, the wallpaper colours and pure black chosen in Settings › Appearance apply
     * at once (settings.md, rules): they are stored, and the page background, the colour most of
     * the screen shows, is the theme's surface in that mode, black with pure black on, on
     * Appearance itself, Settings and every tab.
     */
    @Test
    fun themeModeAndPureBlackApplyAtOnceOnEveryPage() {
        app.openApp()
        compose.showsPage(Destination.Stations)
        val systemStyle = if (systemIsDark()) SchemeStyle.Dark else SchemeStyle.Light
        waitForBackground(surface(Theme.Blue, systemStyle), "Stations, by default")
        openSettings()
        compose.onNode(item(R.string.settings_appearance)).performScrollTo().performClick()
        compose.showsPage(Destination.Appearance)

        // A swatch is named by its own label.
        compose
            .onNode(hasContentDescription(app.string(R.string.theme_green)) and hasClickAction())
            .performScrollTo()
            .performClick()
        app.waitFor("Green stored") { settings().theme == Theme.Green }
        waitForBackground(surface(Theme.Green, systemStyle), "Appearance, Green")

        compose.onNode(item(R.string.mode_dark)).performScrollTo().performClick()
        app.waitFor("Dark stored") { settings().mode == Mode.Dark }
        waitForBackground(surface(Theme.Green, SchemeStyle.Dark), "Appearance, Green and dark")

        // From Android 12, Wallpaper colours: the phone's colours, then Green again when off.
        val wallpaperColours = item(R.string.appearance_wallpaper_colours)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            compose.onNode(wallpaperColours).performScrollTo().performClick()
            app.waitFor("Wallpaper colours stored") { settings().wallpaperColours }
            waitForBackground(
                surface(Theme.Green, SchemeStyle.Dark, wallpaperColours = true),
                "Appearance, the wallpaper colours",
            )
            compose.onNode(wallpaperColours).performScrollTo().performClick()
            app.waitFor("Wallpaper colours off stored") { !settings().wallpaperColours }
            waitForBackground(surface(Theme.Green, SchemeStyle.Dark), "Appearance, Green again")
        } else {
            compose.onNode(wallpaperColours).assertDoesNotExist()
        }

        compose.onNode(item(R.string.appearance_pure_black)).performScrollTo().performClick()
        app.waitFor("Pure black stored") { settings().pureBlack }
        waitForBackground(BLACK, "Appearance, pure black")

        app.systemBack()
        compose.showsPage(Destination.Settings)
        waitForBackground(BLACK, "Settings")
        app.systemBack()
        compose.showsPage(Destination.Stations)
        waitForBackground(BLACK, "Stations")
        compose.tapTab(app, R.string.tab_favourites)
        compose.showsPage(Destination.Favourites)
        waitForBackground(BLACK, "Favourites")
        compose.tapTab(app, R.string.tab_history)
        compose.showsPage(Destination.History())
        waitForBackground(BLACK, "History")
    }

    /**
     * The History and Recording switches in Settings (settings-and-menu.md, settings) change the
     * tabs at once (frame-and-navigation.md, what it shows): History off makes the third tab
     * Recordings, and nothing of what then plays is saved (data.md, history); Recording off too
     * leaves Stations and Favourites.
     */
    @Test
    fun theSwitchesChangeTheTabsAndHistoryOffSavesNothing() {
        val station = app.givenStation(1, "Tone FM")
        app.openApp()
        compose.showsPage(Destination.Stations)

        openSettings()
        compose.onNode(switch(R.string.settings_history)).performScrollTo().performClick()
        app.waitFor("History off stored") { !settings().history }
        app.systemBack()
        compose.waitForNode(tab(R.string.tab_recordings))
        compose.waitForNoNode(tab(R.string.tab_history))
        app.play(station)
        app.waitFor("playing") { app.status() == PlayerStatus.Playing }
        app.holdsFor("no session saved", 3) { app.rows("SELECT id FROM sessions").isEmpty() }

        openSettings()
        compose.onNode(switch(R.string.settings_recording)).performScrollTo().performClick()
        app.waitFor("Recording off stored") { !settings().recording }
        app.systemBack()
        compose.waitForNoNode(tab(R.string.tab_recordings))
        compose.waitForNode(tab(R.string.tab_favourites))
        assertEquals(
            listOf(app.string(R.string.tab_stations), app.string(R.string.tab_favourites)),
            compose
                .onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected))
                .fetchSemanticsNodes()
                .mapNotNull { node ->
                    node.config.getOrNull(SemanticsProperties.Text)?.joinToString()
                },
        )
    }

    /** The app opens on the start page chosen in Settings (settings.md, start page). */
    @Test
    fun theAppOpensOnTheStartPage() {
        runBlocking { app.graph.settings.update { it.copy(startPage = StartPage.Favourites) } }

        app.openApp()

        compose.showsPage(Destination.Favourites)
        compose.onNode(tab(R.string.tab_favourites)).assertIsSelected()
    }

    /**
     * The Automatic start page, the default, opens on Favourites once there is one, and on Stations
     * again once the last is removed (settings.md, start page). Each opening is a new screen, as
     * after the app was closed with Back.
     */
    @Test
    fun automaticOpensOnFavouritesOnceThereIsOne() {
        assertEquals(StartPage.Automatic, settings().startPage)
        val station = app.givenStation(1, "Harbour Jazz")
        app.openApp().use {
            compose.showsPage(Destination.Stations)
            compose.onNode(tab(R.string.tab_stations)).assertIsSelected()
        }

        runBlocking { app.graph.favourites.add(station.id) }
        app.openApp().use {
            compose.showsPage(Destination.Favourites)
            compose.onNode(tab(R.string.tab_favourites)).assertIsSelected()
        }

        runBlocking { app.graph.favourites.remove(station.id) }
        app.openApp().use {
            compose.showsPage(Destination.Stations)
            compose.onNode(tab(R.string.tab_stations)).assertIsSelected()
        }
    }

    /**
     * The Start page window (settings-and-menu.md, settings; design-system.md, states, messages and
     * dialogs) has its title as a heading and its choices as one group of radio buttons, the choice
     * in use selected, Automatic by default; choosing one stores it and closes the window.
     */
    @Test
    fun theStartPageWindowChoosesFromOneGroupOfRadioButtons() {
        app.openApp()
        compose.showsPage(Destination.Stations)
        openSettings()

        compose.onNode(item(R.string.settings_start_page)).performScrollTo().performClick()
        compose.waitForNode(choice(R.string.tab_stations))
        compose
            .onNode(
                hasText(app.string(R.string.settings_start_page)) and
                    isHeading() and
                    hasAnyAncestor(isDialog()),
            )
            .assertExists()
        compose
            .onNode(choice(R.string.start_page_automatic))
            .assertIsSelected()
            .assert(
                hasAnyAncestor(SemanticsMatcher.keyIsDefined(SemanticsProperties.SelectableGroup)),
            )
        compose.onNode(choice(R.string.tab_stations)).assertIsNotSelected()
        compose.onNode(choice(R.string.tab_favourites)).assertIsNotSelected().performClick()
        app.waitFor("Favourites stored") { settings().startPage == StartPage.Favourites }
        compose.waitForNoNode(choice(R.string.tab_stations))
    }

    /**
     * Settings › Recording options (settings-and-menu.md, recording options) opens from Settings'
     * Recording group: each choice a row whose window is one group of radio buttons, a choice
     * stored at once and shown on its row and in Settings' summary, after Back.
     */
    @Test
    fun recordingOptionsChoosesInItsWindowsAndSettingsSumsThemUp() {
        app.openApp()
        compose.showsPage(Destination.Stations)
        openSettings()

        compose.onNode(item(R.string.settings_recording_options)).performScrollTo().performClick()
        compose.showsPage(Destination.RecordingOptions)
        compose.onNode(item(R.string.settings_recording_format)).performClick()
        compose.waitForNode(choice(R.string.settings_recording_always_convert))
        compose
            .onNode(choice(R.string.settings_recording_automatic))
            .assertIsSelected()
            .assert(
                hasAnyAncestor(SemanticsMatcher.keyIsDefined(SemanticsProperties.SelectableGroup)),
            )
        compose.onNode(choice(R.string.settings_recording_always_convert)).performClick()
        app.waitFor("Always convert stored") {
            settings().recordingConversion == RecordingConversion.AlwaysConvert
        }
        compose.waitForNoNode(choice(R.string.settings_recording_automatic))
        compose
            .onNode(
                item(R.string.settings_recording_format) and
                    hasText(app.string(R.string.settings_recording_always_convert)),
            )
            .assertExists()

        app.systemBack()
        compose.showsPage(Destination.Settings)
        compose
            .onNode(item(R.string.settings_recording_options))
            .performScrollTo()
            .assert(
                hasText(app.string(R.string.settings_recording_always_convert), substring = true),
            )
    }

    /**
     * A country searched for and chosen in Settings › Country (settings-and-menu.md, country) is
     * stored, shows on Settings, and becomes the Stations page's first section and its first
     * country, with that country's stations from the directory (stations.md, country).
     */
    @Test
    fun aCountryChosenInSettingsChangesTheStationsSections() {
        val directory = app.directory
        val automatic = runBlocking { app.graph.settings.stationsCountry.first() }
        val chosen = if (automatic?.code == "PT") Country("NZ") else Country("PT")
        val name = countryName(chosen, locale)
        val popular = app.string(R.string.stations_popular_in, name)
        app.openApp()
        compose.showsPage(Destination.Stations)
        openSettings()
        compose.onNode(item(R.string.settings_country)).performScrollTo().performClick()
        compose.showsPage(Destination.Country)

        compose.onNode(hasSetTextAction()).performTextInput(name)
        val choice = hasText(name) and isRadioButton()
        compose.waitForNode(choice)
        compose.onNode(choice).performClick()

        app.waitFor("$name stored") { settings().country == CountryChoice.Chosen(chosen) }
        compose.onNode(choice).assertIsSelected()
        compose.onNode(hasContentDescription(app.string(R.string.back))).performClick()
        compose.showsPage(Destination.Settings)
        compose.onNode(item(R.string.settings_country) and hasText(name)).assertExists()
        compose.onNode(hasContentDescription(app.string(R.string.back))).performClick()
        compose.showsPage(Destination.Stations)
        compose.waitForNode(isHeading() and hasText(popular))
        // The chosen country leads the countries.
        compose.waitForNode(hasText(name) and hasClickAction() and !isHeading())
        val first = directory.station(directory.popularIn(chosen.code), 1).name
        compose.waitForNode(hasText(first) and hasClickAction())
        assertTrue(
            "The chosen country's list asked for",
            app.radioBrowser.requests.any { it.url.queryParameter("countrycode") == chosen.code },
        )
    }

    /**
     * Settings › Country's line (settings-and-menu.md, country) says what the country is for, and
     * goes while the phone's keyboard is up or the search bar has text: a tap on the bar raises the
     * keyboard and takes the line away; text typed keeps it away once the keyboard has gone down;
     * Clear search, with the keyboard down, brings it back.
     */
    @Test
    fun countrysLineGoesWhileTheKeyboardIsUpOrTextIsTyped() {
        val screen = app.openApp()
        compose.showsPage(Destination.Stations)
        openSettings()
        compose.onNode(item(R.string.settings_country)).performScrollTo().performClick()
        compose.showsPage(Destination.Country)
        val line = hasText(app.string(R.string.country_explained))
        compose.waitForNode(line)
        val keyboardUp = {
            var up = false
            screen.onActivity { activity ->
                up =
                    ViewCompat.getRootWindowInsets(activity.window.decorView)
                        ?.isVisible(WindowInsetsCompat.Type.ime()) == true
            }
            up
        }

        compose.onNode(hasSetTextAction()).performClick()
        app.waitFor("The keyboard up") { keyboardUp() }
        compose.waitForNoNode(line)
        compose.onNode(hasSetTextAction()).performTextInput("ir")
        app.systemBack()
        app.waitFor("The keyboard down") { !keyboardUp() }
        compose.waitForIdle()
        compose.onNode(line).assertDoesNotExist()

        compose.onNode(hasContentDescription(app.string(R.string.clear_search))).performClick()
        compose.waitForNode(line)
        compose.showsPage(Destination.Country)
    }

    /**
     * Clear cache while a station plays (data.md, clear cache; the station copy): the cache is
     * cleared and says so, and the station, chosen from a Stations section, which only a cached
     * list held before it played, keeps playing and keeps its row.
     */
    @Test
    fun clearingTheCacheWhilePlayingKeepsTheStationPlaying() {
        val directory = app.directory
        val country = runBlocking { app.graph.settings.stationsCountry.first() }
        val first =
            directory.station(
                country?.let { directory.popularIn(it.code) } ?: directory.popularWorldwide(),
                1,
            )
        app.openApp()
        compose.showsPage(Destination.Stations)
        val row = hasText(first.name) and hasClickAction()
        compose.waitForNode(row)
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(row)
        compose.onNode(row).performClick()
        app.waitFor("playing") {
            app.status() == PlayerStatus.Playing &&
                app.player.state.value.item?.station?.id == first.id
        }
        openSettings()

        compose.onNode(item(R.string.settings_clear_cache)).performScrollTo().performClick()

        compose.waitForNode(hasTextLike(R.string.settings_cache_cleared))
        app.holdsFor("still playing", seconds = 3) {
            app.status() == PlayerStatus.Playing &&
                app.player.state.value.item?.station?.id == first.id
        }
        assertEquals(1, app.rows("SELECT id FROM stations WHERE id = '${first.id}'").size)
    }

    /**
     * Export backup to a file the system file picker gives (settings-and-menu.md, backup transfers;
     * data.md, export), one that holds a longer file, as when the user replaces an older backup,
     * which the backup replaces whole; then favourites, history, tracks and settings wiped, then
     * Import backup of that file, confirmed: everything comes back (data.md, import), while a
     * station plays on throughout.
     */
    @Test
    fun aBackupExportedAndImportedBackRestoresEverythingWhilePlaying() {
        val favourite = app.givenStation(1, "Harbour Jazz")
        val playing = app.givenStation(2, "Tone FM")
        givenHistoryAndFavouriteOf(favourite)
        val file = DownloadsFile(app, "An older backup. ".repeat(10_000).toByteArray())
        try {
            app.openApp()
            // The Automatic start page opens on Favourites, as there is one.
            compose.showsPage(Destination.Favourites)
            app.play(playing)
            app.waitFor("playing") { app.status() == PlayerStatus.Playing }
            val before = saved(playing)
            openSettings()

            val export =
                app.answerFilePicker(Intent.ACTION_CREATE_DOCUMENT, "application/json") { file }
            // The item opens its page, whose button of the same name exports.
            compose.onNode(item(R.string.settings_export)).performScrollTo().performClick()
            compose.showsPage(Destination.ExportBackup)
            compose.waitForNode(item(R.string.backup_type_settings))
            compose.onNode(item(R.string.settings_export)).performScrollTo().performClick()
            seeMessage(R.string.settings_exported)
            compose.onNode(hasContentDescription(app.string(R.string.back))).performClick()
            compose.showsPage(Destination.Settings)
            export.stop()
            val suggested = export.intents.single().getStringExtra(Intent.EXTRA_TITLE).orEmpty()
            assertTrue(suggested, BACKUP_NAME.matches(suggested))
            val written = file.bytes().decodeToString()
            assertTrue(written, written.startsWith("[") && written.trimEnd().endsWith("]"))
            assertTrue(written, written.contains("\"radiohz_backup\""))
            assertTrue(written, written.contains("Harbour Jazz") && written.contains(TRACK))

            wipe(favourite, playing)
            stillPlaying(playing)

            val import = app.answerFilePicker(Intent.ACTION_OPEN_DOCUMENT, "*/*") { file }
            compose.onNode(item(R.string.settings_import)).performScrollTo().performClick()
            importChosen()
            compose.waitForText(app.string(R.string.settings_imported))
            import.stop()

            assertEquals(before, saved(playing))
            stillPlaying(playing)
        } finally {
            file.delete()
        }
    }

    /**
     * Import backup of a damaged file and of one with a record over its 1 MB cap (data.md, caps and
     * time-outs; import): each gives its own message and changes nothing, and the station plays on.
     */
    @Test
    fun aDamagedOrTooLargeFileIsRefusedAndChangesNothing() {
        val favourite = app.givenStation(1, "Harbour Jazz")
        val playing = app.givenStation(2, "Tone FM")
        givenHistoryAndFavouriteOf(favourite)
        val damaged =
            DownloadsFile(app, "$HEADER,{\"type\":\"favourite\",\"station_id\":\"".toByteArray())
        val name = "a".repeat(MAX_BACKUP_RECORD_BYTES)
        val tooLarge =
            DownloadsFile(
                app,
                ("$HEADER,{\"type\":\"station\",\"station\":{\"stationuuid\":\"${favourite.id}\"," +
                        "\"name\":\"$name\"}}]")
                    .toByteArray(),
            )
        try {
            app.openApp()
            // The Automatic start page opens on Favourites, as there is one.
            compose.showsPage(Destination.Favourites)
            app.play(playing)
            app.waitFor("playing") { app.status() == PlayerStatus.Playing }
            val before = saved(playing)
            openSettings()
            var chosen = damaged
            val picker = app.answerFilePicker(Intent.ACTION_OPEN_DOCUMENT, "*/*") { chosen }
            compose.onNode(item(R.string.settings_import)).performScrollTo().performClick()

            // Each is refused as it is read, before anything else shows.
            compose.onNode(item(R.string.backup_import_choose)).performClick()
            seeMessage(R.string.settings_import_not_a_backup)
            assertEquals(before, saved(playing))

            chosen = tooLarge
            compose.onNode(item(R.string.backup_import_choose)).performClick()
            compose.waitForText(app.string(R.string.settings_import_too_large))
            assertEquals(before, saved(playing))
            picker.stop()
            stillPlaying(playing)
        } finally {
            damaged.delete()
            tooLarge.delete()
        }
    }

    /**
     * A favourite of [station], a listening session of it an hour ago with one song, and settings
     * other than the defaults: Green, and Portugal as the country.
     */
    private fun givenHistoryAndFavouriteOf(station: StationEntity) {
        val now = System.currentTimeMillis()
        val hour = Duration.ofHours(1).toMillis()
        val database = app.database.openHelper.writableDatabase
        database.execSQL(
            "INSERT INTO sessions (id, station_id, started_at, ended_at, last_heard_at, " +
                "sent_song_info) VALUES (1, ?, ?, ?, ?, 1)",
            arrayOf<Any>(station.id, now - 2 * hour, now - hour, now - hour),
        )
        database.execSQL(
            "INSERT INTO tracks (station_id, session_id, played_at, text, artist, title) " +
                "VALUES (?, 1, ?, ?, 'Artist', 'Song')",
            arrayOf<Any>(station.id, now - 2 * hour + 60_000, TRACK),
        )
        runBlocking {
            app.graph.favourites.add(station.id)
            app.graph.settings.update {
                it.copy(theme = Theme.Green, country = CountryChoice.Chosen(Country("PT")))
            }
        }
    }

    /**
     * Wipes what a backup holds: listening history and tracks through Settings' Delete history,
     * asked first and confirmed, then the favourite of [favourite] and the settings, back to their
     * defaults. The session of [playing] goes on.
     */
    private fun wipe(favourite: StationEntity, playing: StationEntity) {
        compose.onNode(item(R.string.delete_history)).performScrollTo().performClick()
        compose.onNode(button(R.string.delete)).performClick()
        compose.onNode(button(R.string.delete)).performClick()
        seeMessage(R.string.history_deleted)
        runBlocking {
            app.graph.favourites.remove(favourite.id)
            app.graph.settings.update { Settings() }
        }
        assertEquals(
            listOf(emptyList(), emptyList(), emptyList(), listOf(listOf(Settings().toString()))),
            saved(playing),
        )
    }

    /**
     * Waits for the message [text] in the snackbar, then for the snackbar to go: it covers the
     * bottom of the page, where the next row to tap may be.
     */
    private fun seeMessage(@StringRes text: Int) {
        compose.waitForText(app.string(text))
        // The message stays for Material's long snackbar, 10 seconds by the screens' clock, which a
        // wait moves on by a frame each turn: about half real time on the emulators (9.4 seconds
        // of it took 18 on Android 17), and slower on a busier machine, so no wait in real time is
        // sure to see it go. The clock is moved on by those 10 seconds, as by a user waiting.
        compose.mainClock.advanceTimeBy(LONG_MESSAGE_MILLIS)
        compose.waitForNoNode(hasText(app.string(text)))
    }

    /**
     * On the Import backup page, taps Choose a file, which opens the caught file picker; once the
     * file is read, taps Import with all it holds ticked, and confirms the question.
     */
    private fun importChosen() {
        compose.showsPage(Destination.ImportBackup)
        compose.onNode(item(R.string.backup_import_choose)).performClick()
        compose.waitForNode(item(R.string.settings_import_confirm))
        compose.onNode(item(R.string.settings_import_confirm)).performScrollTo().performClick()
        compose.waitForText(app.string(R.string.settings_import_title))
        compose
            .onNode(button(R.string.settings_import_confirm) and hasAnyAncestor(isDialog()))
            .performClick()
    }

    /**
     * What a backup holds: the favourites, the listening sessions but those of [playing], whose
     * session the player holds and an import ends, the tracks, and the settings.
     */
    private fun saved(playing: StationEntity): List<List<List<String?>>> =
        listOf(
            app.rows("SELECT station_id, position FROM favourites ORDER BY position"),
            app.rows(
                "SELECT station_id, started_at, ended_at FROM sessions " +
                    "WHERE station_id != '${playing.id}' ORDER BY started_at",
            ),
            app.rows("SELECT station_id, text, played_at FROM tracks ORDER BY played_at"),
            listOf(listOf(settings().toString())),
        )

    /** [station] is still the one loaded, playing. */
    private fun stillPlaying(station: StationEntity) {
        assertEquals(station.id, app.player.state.value.item?.station?.id)
        assertEquals(PlayerStatus.Playing, app.status())
    }

    private fun settings(): Settings = runBlocking { app.graph.settings.settings.first() }

    /** The tab labelled [label], in the bar or the rail. */
    private fun tab(@StringRes label: Int) =
        hasText(app.string(label)) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)

    /** The switch named [label] on Settings. */
    private fun switch(@StringRes label: Int) = isToggleable() and hasText(app.string(label))

    /** Opens Settings from the app menu of a main page. */
    private fun openSettings() {
        compose.onNode(hasContentDescription(app.string(R.string.more_options))).performClick()
        compose.waitForNode(item(R.string.menu_settings))
        compose.onNode(item(R.string.menu_settings)).performScrollTo().performClick()
        compose.showsPage(Destination.Settings)
        // The page shows its rows, all at once, once it has read what they show, off the main
        // thread, where the test rule does not wait.
        compose.waitForNode(item(R.string.settings_appearance))
    }

    /**
     * Waits for the page background, the colour most of the screen shows, to be [colour], within
     * rounding; [where] says where, for the failure.
     */
    private fun waitForBackground(colour: Int, where: String) {
        val end = System.nanoTime() + 10_000_000_000L
        var shown = background()
        while (!near(shown, colour)) {
            check(System.nanoTime() < end) {
                "$where: the background is %08X, not %08X".format(shown, colour)
            }
            shown = background()
        }
    }

    /**
     * The colour of most of the screen's edge at its start, from every eighth pixel down it: the
     * page's, which shows there beside the groups of items, inset from the page's sides, and the
     * lists' rows, rather than across the screen, where the groups' own colour can be the most.
     */
    private fun background(): Int {
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        val counts = HashMap<Int, Int>()
        for (y in 0 until bitmap.height step 8) counts.merge(bitmap.getPixel(2, y), 1, Int::plus)
        return counts.maxBy { it.value }.key
    }

    private fun near(a: Int, b: Int): Boolean =
        listOf(16, 8, 0).all { shift ->
            kotlin.math.abs((a shr shift and 0xFF) - (b shr shift and 0xFF)) <= 2
        }

    /**
     * The page background of [theme], or of the phone's colours with [wallpaperColours], in
     * [style], at the contrast level the phone asks for.
     */
    private fun surface(theme: Theme, style: SchemeStyle, wallpaperColours: Boolean = false): Int {
        val contrast =
            if (Build.VERSION.SDK_INT >= 34) {
                ContrastLevel.of(
                    app.application.getSystemService(UiModeManager::class.java).contrast,
                )
            } else {
                ContrastLevel.Standard
            }
        return colorSchemeOf(app.application, theme, wallpaperColours, contrast, style)
            .surface
            .toArgb()
    }

    private fun systemIsDark(): Boolean =
        app.application.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES

    /** A row, menu item, swatch or switch showing [text], read as one clickable item. */
    private fun item(@StringRes text: Int) = hasText(app.string(text)) and hasClickAction()

    /** A dialog's button labelled [text]. */
    private fun button(@StringRes text: Int) = hasText(app.string(text)) and hasClickAction()

    /** A choice in a window, labelled [label], read as a radio button. */
    private fun choice(@StringRes label: Int) =
        hasText(app.string(label)) and isRadioButton() and hasAnyAncestor(isDialog())

    private fun isRadioButton() =
        SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)

    /** Text that [template]'s text gives with any values in its placeholders. */
    private fun hasTextLike(@StringRes template: Int): SemanticsMatcher {
        val parts = app.application.getString(template).split(Regex("%\\d\\\$s"))
        val pattern = Regex(parts.joinToString(".+") { Regex.escape(it) })
        return SemanticsMatcher("text like $pattern") { node ->
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().any {
                pattern.matches(it.text)
            }
        }
    }

    private companion object {
        const val BLACK = 0xFF000000.toInt()

        const val TRACK = "Artist - Song"

        /** A backup file's first record (data.md, the file). */
        const val HEADER = "[{\"type\":\"radiohz_backup\",\"version\":1}"

        /** The suggested name of a backup (data.md, export). */
        val BACKUP_NAME = Regex("RadioHz_Backup_\\d{8}-\\d{4}\\.json")

        /** How long Material shows a long snackbar (`SnackbarDuration.Long`, Material3 1.5). */
        const val LONG_MESSAGE_MILLIS = 10_000L
    }
}
