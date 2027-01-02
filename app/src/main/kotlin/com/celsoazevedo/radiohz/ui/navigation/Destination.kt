package com.celsoazevedo.radiohz.ui.navigation

import androidx.navigation3.runtime.NavKey
import com.celsoazevedo.radiohz.data.model.ListKey
import kotlinx.serialization.Serializable

/**
 * The navigation keys: one per destination in docs/features. Each feature registers its own in its
 * entry file. The Now playing pane on expanded screens, the search results and the search filters
 * are not destinations. Keys are saved with the back stack, so each is serializable and holds only
 * IDs and small values.
 */
@Serializable
sealed interface Destination : NavKey {
    /** Stations tab: the home page with search, genres, countries and sections. */
    @Serializable data object Stations : Destination

    /** Stations › Genres: every genre of the app's list, each opening its full list. */
    @Serializable data object Genres : Destination

    /**
     * Stations › Countries: every country the phone knows, with a search, each opening its full
     * list.
     */
    @Serializable data object Countries : Destination

    /**
     * A full, paged list: a section's, a genre's or a country's. Search results are part of the
     * Stations page, so a search key is refused, also when a saved back stack is restored.
     */
    @Serializable
    data class StationList(val list: ListKey) : Destination {
        init {
            require(list !is ListKey.Search) { "Search results are not a destination" }
        }
    }

    /**
     * Stations › Your stations: every station the user added, by name, from the home page's last
     * section.
     */
    @Serializable data object YourStations : Destination

    /** Favourites tab. */
    @Serializable data object Favourites : Destination

    /**
     * History tab, showing [tab]. [stationId] filters Tracks to one station; it is set when Tracks
     * is opened from the player, and is used only with [HistoryTab.Tracks].
     */
    @Serializable
    data class History(
        val tab: HistoryTab = HistoryTab.Listening,
        val stationId: String? = null,
    ) : Destination

    /**
     * A listening session's songs on their own page (compact and medium). On expanded screens
     * History shows them in its detail pane instead.
     */
    @Serializable data class Session(val sessionId: Long) : Destination

    /** History › Recordings › a saved recording's details, from its menu. */
    @Serializable data class RecordingDetails(val recordingId: Long) : Destination

    /** Now playing, full screen (compact) or beside the rail (medium). */
    @Serializable data object NowPlaying : Destination

    /**
     * Now playing › Station details: what the app knows of the station with [stationId], from the
     * player's menu, as a page or in the pane.
     */
    @Serializable data class StationDetails(val stationId: String) : Destination

    /** Alarms, from the app menu, the launcher's shortcut and the device's own next alarm. */
    @Serializable data object Alarms : Destination

    /**
     * Set alarm, from a station's menu and the sleep timer's sheet: the page of alarms, over the
     * page shown, asking for the time of a new alarm that plays the station with [stationId]. Apart
     * from [Alarms], which can be a tab's first page further down, so that Back returns to the page
     * the user was on.
     */
    @Serializable data class SetAlarm(val stationId: String) : Destination

    @Serializable data object Settings : Destination

    /** Settings › Appearance. */
    @Serializable data object Appearance : Destination

    /** Settings › Language: Automatic, then the app's languages. */
    @Serializable data object Language : Destination

    /** Settings › Country: Automatic, then the countries. */
    @Serializable data object Country : Destination

    /** Settings › Sources: radio-browser, always used, and the stations the user added. */
    @Serializable data object Sources : Destination

    /** Settings › Playback: Buffer before playing, Keep trying for and Song artwork. */
    @Serializable data object Playback : Destination

    /**
     * Settings › Recording options: Keep recordings, Save recordings to, and the recording format,
     * the converted format and its bitrate.
     */
    @Serializable data object RecordingOptions : Destination

    /** Settings › Alarm defaults: what a new alarm starts with. */
    @Serializable data object AlarmDefaults : Destination

    /** Settings › Cast options: Play through this device, and what it sends while it is on. */
    @Serializable data object CastOptions : Destination

    /** Settings › Export backup: what a backup can hold, each ticked or not, and Export backup. */
    @Serializable data object ExportBackup : Destination

    /**
     * Settings › Import backup: Choose a file, then what the file holds, each ticked or not, and
     * Import.
     */
    @Serializable data object ImportBackup : Destination

    /**
     * Add a station, from the app menu and Settings › Sources: its two ways to add one, Search the
     * directory and Enter its address.
     */
    @Serializable data object AddStation : Destination

    /**
     * The form of a station the user adds, from Add a station's Enter its address, or, with
     * [stationId], of the one they added with that ID, to edit it, from Settings › Sources.
     */
    @Serializable data class StationForm(val stationId: String? = null) : Destination

    /**
     * Edit station: the user's own name, logo and website for the station from radio-browser or the
     * Icecast directory with [stationId], kept on this device, from Now playing's menu, Station
     * details and a favourite's menu. A station the user added opens its [StationForm] instead.
     */
    @Serializable data class EditStation(val stationId: String) : Destination

    /** Help. */
    @Serializable data object Help : Destination

    @Serializable data object About : Destination

    /** About › Open-source licences. */
    @Serializable data object Licences : Destination

    /**
     * About › A licence's text: the licence with the SPDX identifier [licence], which names its
     * text among the app's assets.
     */
    @Serializable data class LicenceText(val licence: String) : Destination
}

/**
 * Whether this page is opened from [page] in the app's structure (docs/features), directly or by
 * way of the pages between: Settings › Appearance, Language, Country, Sources, Playback, Recording
 * options, Alarm defaults, Cast options, Export backup and Import backup; Settings › Sources › a
 * station's form to edit it; Add a station › the form of a station to add; About › Open-source
 * licences › a licence's text, which About's Licence row also opens; History › a session's songs,
 * and a recording's details, whichever tab and station History shows; Now playing › a station's
 * details; Stations › Genres, Countries and Your stations; Stations › a full list, also by way of
 * Genres for a genre's and Countries for a country's. A page any page can open, as Now playing,
 * Settings, Set alarm, Add a station and Edit station, and the tabs' first pages, Tracks that Now
 * playing opens among them, are opened from none. A page brought up from further down the back
 * stack comes without the pages opened from it ([BackStackNavigator]).
 */
fun Destination.isOpenedFrom(page: Destination): Boolean =
    when (this) {
        Destination.Appearance,
        Destination.Language,
        Destination.Country,
        Destination.Sources,
        Destination.Playback,
        Destination.RecordingOptions,
        Destination.AlarmDefaults,
        Destination.CastOptions,
        Destination.ExportBackup,
        Destination.ImportBackup -> page == Destination.Settings
        is Destination.StationForm ->
            if (stationId == null) page == Destination.AddStation
            else page == Destination.Sources || page == Destination.Settings
        Destination.Licences -> page == Destination.About
        is Destination.LicenceText -> page == Destination.Licences || page == Destination.About
        is Destination.Session,
        is Destination.RecordingDetails -> page is Destination.History
        is Destination.StationDetails -> page == Destination.NowPlaying
        Destination.Genres,
        Destination.Countries,
        Destination.YourStations -> page == Destination.Stations
        is Destination.StationList ->
            page == Destination.Stations ||
                (page == Destination.Genres && list is ListKey.Genre) ||
                (page == Destination.Countries && list is ListKey.PopularInCountry)
        Destination.Stations,
        Destination.Favourites,
        is Destination.History,
        Destination.NowPlaying,
        Destination.Alarms,
        is Destination.SetAlarm,
        Destination.Settings,
        Destination.AddStation,
        is Destination.EditStation,
        Destination.Help,
        Destination.About -> false
    }

/** The tabs inside History, in order. */
@Serializable
enum class HistoryTab {
    Listening,
    Tracks,
    Recordings,
}
