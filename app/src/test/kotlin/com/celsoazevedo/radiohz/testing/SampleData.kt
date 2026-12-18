package com.celsoazevedo.radiohz.testing

import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.Favourite
import com.celsoazevedo.radiohz.data.model.RadioBrowserDetails
import com.celsoazevedo.radiohz.data.model.Recording
import com.celsoazevedo.radiohz.data.model.RecordingFormat
import com.celsoazevedo.radiohz.data.model.RecordingPlace
import com.celsoazevedo.radiohz.data.model.Session
import com.celsoazevedo.radiohz.data.model.Song
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.data.model.Track
import com.celsoazevedo.radiohz.playback.PHONE_VOLUME
import com.celsoazevedo.radiohz.playback.PlayerItem
import com.celsoazevedo.radiohz.playback.PlayerProgress
import com.celsoazevedo.radiohz.playback.PlayerState
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.playback.RecordingState
import com.celsoazevedo.radiohz.playback.SongState
import java.time.Duration as JavaDuration
import java.time.Instant
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * Sample data for tests and screenshots, the one place for it. The names are invented. It covers
 * the awkward cases the documents name: a station without a logo, without a place, with an unknown
 * format and bitrate, with a very long name, with a right-to-left name; a session whose station
 * sent no song information, one whose songs were cleared and one in progress; a song that could not
 * be split; a recording in progress.
 *
 * Times are fixed around [NOW], a Sunday evening in UTC; a screen test that shows days or times
 * gives the screen a clock at [NOW] and the UTC time zone.
 */
object SampleData {
    val NOW: Instant = Instant.parse("2026-12-06T18:30:00Z")

    /** A station with everything: logo, place, tags, format and bitrate. */
    val harbourJazz =
        station(
            id = "0a1b2c3d-0000-4000-8000-000000000001",
            name = "Harbour Jazz",
            favicon = "https://logos.example/harbour-jazz.png",
            tags = "jazz,swing,bebop",
            countryCode = "GB",
            state = "Bristol",
            codec = "MP3",
            bitrate = 128,
        )

    /** No logo: the radio icon shows. */
    val meadowTalk =
        station(
            id = "0a1b2c3d-0000-4000-8000-000000000002",
            name = "Meadow Talk",
            tags = "talk,news",
            countryCode = "IE",
            codec = "AAC",
            bitrate = 64,
        )

    /** No place: neither a state nor a country, so the second line holds only tags. */
    val nowherePop =
        station(
            id = "0a1b2c3d-0000-4000-8000-000000000003",
            name = "Nowhere Pop",
            favicon = "https://logos.example/nowhere-pop.png",
            tags = "pop",
            codec = "AAC+",
            bitrate = 48,
            hls = true,
        )

    /** Unknown format and bitrate: both labels are hidden. */
    val riversideClassical =
        station(
            id = "0a1b2c3d-0000-4000-8000-000000000004",
            name = "Riverside Classical",
            favicon = "https://logos.example/riverside.png",
            tags = "classical",
            countryCode = "PT",
            state = "Porto",
            codec = "UNKNOWN",
            bitrate = 0,
        )

    /** A very long name, which wraps or ends with an ellipsis depending on where it is shown. */
    val longName =
        station(
            id = "0a1b2c3d-0000-4000-8000-000000000005",
            name =
                "The Northern Valleys Community Broadcasting Association Evening Service for " +
                    "Late Listeners and Night Workers",
            tags = "community,variety,local,talk",
            countryCode = "CA",
            state = "Yukon",
            codec = "MP3",
            bitrate = 192,
        )

    /** A right-to-left name ("Radio of the City" in Arabic), with no logo. */
    val rightToLeft =
        station(
            id = "0a1b2c3d-0000-4000-8000-000000000006",
            name = "راديو المدينة",
            tags = "arabic,music",
            countryCode = "EG",
            codec = "AAC",
            bitrate = 96,
        )

    /** Sends no song information: its session reads "No song info" and the player says so. */
    val quietHours =
        station(
            id = "0a1b2c3d-0000-4000-8000-000000000007",
            name = "Quiet Hours Ambient",
            favicon = "https://logos.example/quiet-hours.png",
            tags = "ambient,chillout",
            countryCode = "NL",
            codec = "MP3",
            bitrate = 320,
        )

    val stations =
        listOf(
            harbourJazz,
            meadowTalk,
            nowherePop,
            riversideClassical,
            longName,
            rightToLeft,
            quietHours,
        )

    /**
     * radio-browser's countries with the most stations, most first, as on 11 December 2026: more
     * than the home page's row shows, the United Kingdom among them.
     */
    val countriesByStations =
        listOf("US", "DE", "FR", "BR", "RU", "CN", "GR", "GB", "MX", "IT", "ES", "AU", "CA", "CO")
            .map(::Country)

    /** In "Your order"; Nowhere Pop has never been played. */
    val favourites =
        listOf(
            Favourite(harbourJazz, position = 0, addedAt = daysAgo(30), playedAt = hoursAgo(1)),
            Favourite(rightToLeft, position = 1, addedAt = daysAgo(3), playedAt = daysAgo(2)),
            Favourite(nowherePop, position = 2, addedAt = daysAgo(1), playedAt = null),
            Favourite(longName, position = 3, addedAt = daysAgo(10), playedAt = daysAgo(1)),
        )

    /** The session in progress, on Harbour Jazz, with two songs. */
    val sessionInProgress =
        Session(
            id = 4,
            station = harbourJazz,
            startedAt = minutesAgo(40),
            endedAt = null,
            songCount = 2,
            sentSongInfo = true,
        )

    /** Earlier today, on a station that sent no song information. */
    val sessionNoSongInfo =
        Session(
            id = 3,
            station = quietHours,
            startedAt = hoursAgo(5),
            endedAt = hoursAgo(4),
            songCount = 0,
            sentSongInfo = false,
        )

    /** Yesterday, with songs that Clear tracks deleted: only "start - end" shows. */
    val sessionTracksCleared =
        Session(
            id = 2,
            station = meadowTalk,
            startedAt = daysAgo(1),
            endedAt = daysAgo(1).plus(JavaDuration.ofMinutes(45)),
            songCount = 0,
            sentSongInfo = true,
        )

    /** Two days ago, with three songs, one of them not split into artist and title. */
    val sessionWithSongs =
        Session(
            id = 1,
            station = rightToLeft,
            startedAt = daysAgo(2),
            endedAt = daysAgo(2).plus(JavaDuration.ofMinutes(50)),
            songCount = 3,
            sentSongInfo = true,
        )

    /** Newest first, as History lists them. */
    val sessions =
        listOf(sessionInProgress, sessionNoSongInfo, sessionTracksCleared, sessionWithSongs)

    /** Each session's songs, newest first; their counts match [Session.songCount]. */
    val tracks: Map<Session, List<Track>> =
        mapOf(
            sessionInProgress to
                listOf(
                    track(6, minutesAgo(5), "Blue Pier Quartet - Low Tide", harbourJazz),
                    track(5, minutesAgo(12), "Ana Ferreira - Night Ferry", harbourJazz),
                ),
            sessionWithSongs to
                listOf(
                    track(
                        3,
                        daysAgo(2).plus(JavaDuration.ofMinutes(40)),
                        "Station identification and evening news headlines",
                        rightToLeft,
                    ),
                    track(
                        2,
                        daysAgo(2).plus(JavaDuration.ofMinutes(20)),
                        "Karim Haddad - A Very Long Song Title That Goes On Well Past the Width " +
                            "of Any Phone Screen",
                        rightToLeft,
                    ),
                    track(
                        1,
                        daysAgo(2).plus(JavaDuration.ofMinutes(5)),
                        "Lina Saleh - Sunrise",
                        rightToLeft,
                    ),
                ),
        )

    /** The recording in progress, on Harbour Jazz. */
    val recordingInProgress =
        Recording(
            id = 3,
            station = harbourJazz,
            startedAt = minutesAgo(13),
            duration = 12.minutes + 48.seconds,
            sizeBytes = 12_300_000,
            format = RecordingFormat.Mp3,
            uri = "content://media/external/audio/media/1003",
            fileName = "recording-1003.mp3",
            inProgress = true,
            place = RecordingPlace.Phone,
            volume = PHONE_VOLUME,
        )

    val recordingAac =
        Recording(
            id = 2,
            station = rightToLeft,
            startedAt = hoursAgo(2),
            duration = 32.minutes + 10.seconds,
            sizeBytes = 23_160_000,
            format = RecordingFormat.Aac,
            uri = "content://media/external/audio/media/1002",
            fileName = "recording-1002.aac",
            inProgress = false,
            place = RecordingPlace.Phone,
            volume = PHONE_VOLUME,
        )

    val recordingLongName =
        Recording(
            id = 1,
            station = longName,
            startedAt = daysAgo(3),
            duration = 133.minutes + 2.seconds,
            sizeBytes = 191_000_000,
            format = RecordingFormat.Mp3,
            uri = "content://media/external/audio/media/1001",
            fileName = "recording-1001.mp3",
            inProgress = false,
            place = RecordingPlace.Phone,
            volume = PHONE_VOLUME,
        )

    /** A saved recording on an SD card, which is not in [recordings]. */
    val recordingOnSdCard =
        Recording(
            id = 4,
            station = meadowTalk,
            startedAt = daysAgo(1),
            duration = 45.minutes,
            sizeBytes = 43_200_000,
            format = RecordingFormat.Mp3,
            uri = "content://media/1a2b-3c4d/audio/media/1004",
            fileName = "recording-1004.mp3",
            inProgress = false,
            place = RecordingPlace.SdCard,
            volume = SD_CARD_VOLUME,
        )

    /** The SD card's volume, as the media store names it. */
    const val SD_CARD_VOLUME = "1a2b-3c4d"

    /** Newest first, as Recordings lists them. */
    val recordings = listOf(recordingInProgress, recordingAac, recordingLongName)

    /** The fields of radio-browser's record of [harbourJazz] that the app does not store. */
    val harbourJazzDetails =
        RadioBrowserDetails(
            languages = "english",
            votes = 1250,
            clicks = 318,
            lastCheckPassed = true,
            lastCheck = hoursAgo(3),
            lastPassedCheck = hoursAgo(3),
            lastChange = daysAgo(40),
            latitude = 51.4545,
            longitude = -2.5879,
        )

    /** Harbour Jazz playing, with a known song, able to record. */
    val playing =
        PlayerState(
            item = PlayerItem.LiveStation(harbourJazz),
            status = PlayerStatus.Playing,
            song = SongState.Known(tracks.getValue(sessionInProgress).first().song),
            recording = RecordingState.Available,
        )

    /** [playing], while recording; its progress is [recordingProgress]. */
    val recording = playing.copy(recording = RecordingState.InProgress)

    val recordingProgress =
        PlayerProgress(
            recorded = recordingInProgress.duration,
            recordedBytes = recordingInProgress.sizeBytes,
        )

    /** A station connecting: the song and the record button are not known yet. */
    val connecting =
        PlayerState(item = PlayerItem.LiveStation(meadowTalk), status = PlayerStatus.Connecting)

    /** A station that sends no song information, whose format cannot be recorded. */
    val playingNoSongInfo =
        PlayerState(
            item = PlayerItem.LiveStation(quietHours),
            status = PlayerStatus.Playing,
            song = SongState.None,
            recording = RecordingState.UnsupportedFormat,
        )

    /** A saved recording playing; its position is in [PlayerProgress.position]. */
    val playingRecording =
        PlayerState(item = PlayerItem.SavedRecording(recordingAac), status = PlayerStatus.Playing)

    private fun station(
        id: String,
        name: String,
        favicon: String = "",
        tags: String = "",
        countryCode: String = "",
        state: String = "",
        codec: String = "",
        bitrate: Int = 0,
        hls: Boolean = false,
    ) =
        Station(
            id = id,
            name = name,
            url = "https://streams.example/${id.takeLast(4)}",
            urlResolved = "https://streams.example/${id.takeLast(4)}/live",
            homepage = "https://stations.example/${id.takeLast(4)}",
            favicon = favicon,
            tags = tags,
            countryCode = countryCode,
            state = state,
            codec = codec,
            bitrate = bitrate,
            hls = hls,
        )

    private fun track(id: Long, playedAt: Instant, text: String, station: Station): Track {
        val parts = text.split(" - ", limit = 2)
        val song =
            if (parts.size == 2) Song(text, artist = parts[0], title = parts[1])
            else Song(text, artist = null, title = null)
        return Track(id = id, playedAt = playedAt, song = song, stationName = station.name)
    }

    private fun minutesAgo(minutes: Long) = NOW.minus(JavaDuration.ofMinutes(minutes))

    private fun hoursAgo(hours: Long) = NOW.minus(JavaDuration.ofHours(hours))

    private fun daysAgo(days: Long) = NOW.minus(JavaDuration.ofDays(days))
}
