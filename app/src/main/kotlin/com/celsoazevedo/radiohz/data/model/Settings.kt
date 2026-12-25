package com.celsoazevedo.radiohz.data.model

import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours

/**
 * Every stored setting and remembered choice, with its default (docs/settings.md). A value the
 * phone cannot apply is read back as its default, for example [wallpaperColours] below Android 12.
 */
data class Settings(
    /** The colour theme, kept while [wallpaperColours] is on, for when it goes off. */
    val theme: Theme = Theme.Blue,
    /** Whether the phone's wallpaper colours are used instead of [theme]; Android 12 and later. */
    val wallpaperColours: Boolean = false,
    val mode: Mode = Mode.System,
    val pureBlack: Boolean = false,
    val country: CountryChoice = CountryChoice.Automatic,
    val favouritesSort: FavouritesSort = FavouritesSort.YourOrder,
    val favouritesView: FavouritesView = FavouritesView.List,
    val history: Boolean = true,
    val recording: Boolean = true,
    /**
     * Whether a recording goes on through the user's pause, Play continuing the same file; off, the
     * user's pause ends it (docs/playback.md, ending a recording).
     */
    val continueAfterPause: Boolean = false,
    /** Whether the app has alarms; off, none rings and the user's are kept (docs/settings.md). */
    val alarms: Boolean = true,
    /**
     * Whether Alarms is a tab: as the user chose, or true once there was an alarm; null until
     * either, when it is not (docs/features/frame-and-navigation.md, what it shows).
     */
    val alarmsTab: Boolean? = null,
    /** What a new alarm starts with. */
    val newAlarms: AlarmChoices = AlarmChoices(),
    val startPage: StartPage = StartPage.Automatic,
    val keepHistory: KeepFor = KeepFor.ThreeMonths,
    val keepRecordings: KeepFor = KeepFor.Forever,
    /**
     * Where recordings are saved; the phone when the place chosen is not there (docs/settings.md).
     */
    val recordingPlace: RecordingPlace = RecordingPlace.Phone,
    /**
     * The folder chosen with the system's folder picker, as its document tree address, used while
     * [recordingPlace] is [RecordingPlace.Folder]; null until one is chosen.
     */
    val recordingFolder: String? = null,
    val recordingConversion: RecordingConversion = RecordingConversion.Automatic,
    /** Used only where the phone has its encoder: [ConvertedFormat.orFallback]. */
    val convertedFormat: ConvertedFormat = ConvertedFormat.Opus,
    /** In kbit/s, one of [ConvertedFormat.Opus]' bitrates. */
    val opusBitrate: Int = ConvertedFormat.Opus.defaultBitrate,
    /** In kbit/s, one of [ConvertedFormat.Aac]'s bitrates. */
    val aacBitrate: Int = ConvertedFormat.Aac.defaultBitrate,
    /**
     * How long one recording runs before it stops by itself (docs/playback.md, ending a recording);
     * it applies to the recording in progress too.
     */
    val recordingLimit: RecordingLimit = RecordingLimit.NoLimit,
    /** Whether search results include the Icecast directory's streams (docs/data.md). */
    val icecastDirectory: Boolean = false,
    /** How often the Icecast directory's list is downloaded while it is on. */
    val icecastUpdate: IcecastUpdate = IcecastUpdate.EveryTwoWeeks,
    /** Whether the Icecast directory's list is downloaded only on Wi-Fi. */
    val icecastWifiOnly: Boolean = false,
    /** How much of a station is loaded before it plays (docs/playback.md, live behaviour). */
    val bufferBeforePlaying: BufferBeforePlaying = BufferBeforePlaying.Standard,
    /** How long the player tries to reconnect without sound before it stops with an error. */
    val keepTrying: KeepTrying = KeepTrying.TwoMinutes,
    /**
     * Whether a station cast to another device plays through the phone, which converts it and sends
     * it on, instead of being fetched by the device itself.
     */
    val castThroughPhone: Boolean = false,
    /**
     * The length the sleep timer was last set to after a time, in minutes, one of
     * [SLEEP_TIMER_MINUTES]: the choice its sheet starts with.
     */
    val sleepTimerMinutes: Int = 15,
) {
    /** The bitrate chosen for [format], in kbit/s; 0 for FLAC, which has none. */
    fun bitrateOf(format: ConvertedFormat): Int =
        when (format) {
            ConvertedFormat.Opus -> opusBitrate
            ConvertedFormat.Aac -> aacBitrate
            ConvertedFormat.Flac -> 0
        }
}

/**
 * The lengths, in whole minutes, the sleep timer can be set to after a time (docs/playback.md,
 * sleep timer).
 */
val SLEEP_TIMER_MINUTES: IntRange = 1..720

/**
 * Where recordings are saved (docs/playback.md, where files go), in the order Settings shows them;
 * also where each recording was saved ([Recording.place]).
 */
enum class RecordingPlace {
    /** `Music/RadioHz` on the phone's own shared storage, through the media store. */
    Phone,

    /** `Music/RadioHz` on an SD card, through the media store. */
    SdCard,

    /** `Music/RadioHz` on a USB drive, through the media store. */
    UsbDrive,

    /** A folder chosen with the system's folder picker, on any of them. */
    Folder,
}

/** Whether a recording keeps the station's own audio where it can (docs/settings.md). */
enum class RecordingConversion {
    /** Copies the station's audio where the file can hold it, and converts the rest. */
    Automatic,

    /** Converts every recording to the converted format. */
    AlwaysConvert,
}

/**
 * The format a converted recording is saved in, with the bitrates offered for it in kbit/s and the
 * default among them; FLAC is lossless and has none.
 */
enum class ConvertedFormat(val bitrates: List<Int>, val defaultBitrate: Int) {
    Opus(listOf(64, 96, 128, 160, 192), 96),
    Aac(listOf(64, 96, 128, 160, 192), 128),
    Flac(emptyList(), 0);

    /**
     * The format used on a phone that has encoders for [available]: this one if it is there,
     * otherwise the first of Opus, AAC and FLAC that is, or null if none is.
     */
    fun orFallback(available: Collection<ConvertedFormat>): ConvertedFormat? =
        if (this in available) this else entries.firstOrNull { it in available }
}

/** The colour themes, in the order Settings › Appearance shows them. */
enum class Theme {
    Orange,
    Yellow,
    Lime,
    Green,
    Teal,
    Blue,
    Purple,
    Pink,
    Graphite,
}

/** Light or dark colours. */
enum class Mode {
    /** Follows the phone's dark theme setting. */
    System,
    Light,
    Dark,
}

/** The country of the first section and the checked chip on the Stations page. */
sealed interface CountryChoice {
    /** From the SIM or network, then the phone's region. */
    data object Automatic : CountryChoice

    data class Chosen(val country: Country) : CountryChoice
}

/** The orders the Favourites page offers. */
enum class FavouritesSort {
    YourOrder,
    Name,
    RecentlyPlayed,
    RecentlyAdded,
}

/** How the Favourites page shows favourites. */
enum class FavouritesView {
    List,
    Grid,
}

/** How often the Icecast directory's list is downloaded, in the order Settings › Sources shows. */
enum class IcecastUpdate {
    EveryWeek,
    EveryTwoWeeks,
    EveryMonth,
}

/**
 * The page the app opens on. [Automatic] opens on Favourites while there is at least one favourite,
 * and on Stations while there is none. [History] is the third tab, whatever it is called: History,
 * or Recordings while only Recording is on. A page whose tab is hidden gives Stations.
 */
enum class StartPage {
    Automatic,
    Stations,
    Favourites,
    History,
    Alarms,
}

/**
 * How much of a station is loaded before its sound starts, and starts again after it stopped, in
 * the order Settings › Playback shows them: [millis] of audio.
 */
enum class BufferBeforePlaying(val millis: Long) {
    Shorter(1_000),
    Standard(2_500),
    Longer(8_000),
}

/**
 * How long the player tries to reconnect without sound before it stops with an error, in the order
 * Settings › Playback shows them: [millis], or null until the user stops it.
 */
enum class KeepTrying(val millis: Long?) {
    TwoMinutes(120_000),
    TenMinutes(600_000),
    UntilStopped(null),
}

/**
 * How long one recording runs before it stops by itself, in the order Recording options shows them:
 * [length] of recorded audio, pauses not counted, or null for no limit.
 */
enum class RecordingLimit(val length: Duration?) {
    SixHours(6.hours),
    TwelveHours(12.hours),
    TwentyFourHours(24.hours),
    FortyEightHours(48.hours),
    NoLimit(null),
}

/** How long Keep history and Keep recordings keep what is saved: [months], or null for ever. */
enum class KeepFor(val months: Long?) {
    Forever(null),
    OneYear(12),
    SixMonths(6),
    ThreeMonths(3),
    OneMonth(1),
}
