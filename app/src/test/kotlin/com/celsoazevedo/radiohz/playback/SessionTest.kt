package com.celsoazevedo.radiohz.playback

import android.app.Notification
import android.app.PendingIntent
import android.content.Intent
import android.database.sqlite.SQLiteDatabaseCorruptException
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import androidx.core.app.NotificationCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaLibraryInfo
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaController
import androidx.media3.session.MediaNotification
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.StationRepository
import com.celsoazevedo.radiohz.data.StorageFailures
import com.celsoazevedo.radiohz.data.db.RadioHzDatabase
import com.celsoazevedo.radiohz.data.image.FakeLogoStore
import com.celsoazevedo.radiohz.data.image.FileLogoStore
import com.celsoazevedo.radiohz.data.image.TestImages
import com.celsoazevedo.radiohz.data.model.Alarm
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.data.model.StationEdit
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.backgroundWorkScope
import com.celsoazevedo.radiohz.testing.stopAndJoin
import com.celsoazevedo.radiohz.testing.testHttpClientFactory
import com.celsoazevedo.radiohz.ui.format.stationDetails
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.ListenableFuture
import java.io.File
import java.util.concurrent.ExecutionException
import kotlin.io.path.createTempFile
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.plus
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config

/**
 * docs/playback.md, notification and lock screen, and the media session and other apps: what the
 * session shows, the artwork it gets, the notification's buttons, and what each controller may do.
 * The foreground service and the notification itself are checked on emulators.
 */
@RunWith(AndroidJUnit4::class)
class SessionTest {
    @get:Rule
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private val rig = PlayerRig()
    private val player = rig.player
    private val sessionPlayer =
        SessionPlayer(rig.context, player, rig.artwork, rig.scope, { it }) { station, stream ->
            stationDetails(rig.context.resources, station, stream)
        }
    private val alarm = FakeAlarmControls()
    private val callback = SessionCallback(player, alarm, rig.stations, rig.scope)
    private val logos = rig.logos
    private val artwork = rig.artwork
    private val session =
        MediaSession.Builder(rig.context, sessionPlayer)
            .setBitmapLoader(artwork)
            .setCallback(callback)
            .build()
    private val live = repeated(fixture("lc.aac"), 20)

    @After
    fun tearDown() {
        session.release()
        rig.close()
    }

    @Test
    fun nothingLoadedShowsNothing() {
        assertTrue(sessionPlayer.currentTimeline.isEmpty)
        assertEquals(Player.STATE_IDLE, sessionPlayer.playbackState)
        assertFalse(sessionPlayer.isCommandAvailable(Player.COMMAND_PLAY_PAUSE))
        assertTrue(sessionPlayer.isCommandAvailable(Player.COMMAND_SET_MEDIA_ITEM))
    }

    /** The notification shows the station, the song, and Play or Pause; never the stream's data. */
    @Test
    fun theSessionShowsTheStationAndTheCheckedSong() {
        val station = rig.station("/live.aac")
        val titles = listOf("Miles Davis - So What\u0007\u202E")
        rig.server.answer(
            "/live.aac",
            audio(withIcy(live, titles), "audio/aac", "icy-metaint" to "$ICY_INTERVAL"),
        )
        player.playStation(station.id)
        rig.runUntil {
            player.state.value.song is SongState.Known &&
                player.state.value.status == PlayerStatus.Playing
        }

        val metadata = sessionPlayer.mediaMetadata
        assertEquals(station.name, metadata.title)
        assertEquals("Miles Davis - So What", metadata.artist)
        assertEquals(artworkUri(station), metadata.artworkUri)
        assertNull("Artwork never comes from the stream", metadata.artworkData)
        assertEquals(station.id, sessionPlayer.currentMediaItem?.mediaId)
        assertEquals(Player.STATE_READY, sessionPlayer.playbackState)
        assertTrue(sessionPlayer.playWhenReady)
        assertTrue(sessionPlayer.isCurrentMediaItemLive)
        assertFalse(sessionPlayer.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM))
    }

    @Test
    fun theSessionShowsEachStatus() {
        val station = rig.station("/live.aac")
        rig.server.answer("/live.aac", audio(live))
        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)

        player.pause()
        assertEquals(Player.STATE_READY, sessionPlayer.playbackState)
        assertFalse(sessionPlayer.playWhenReady)

        rig.online.value = false
        player.play()
        rig.runUntilStatus(PlayerStatus.WaitingForNetwork)
        assertEquals(Player.STATE_BUFFERING, sessionPlayer.playbackState)
        assertTrue(sessionPlayer.playWhenReady)
    }

    /** The error state shows as Media3's idle, from which Play, the player's Retry, prepares. */
    @Test
    fun theSessionShowsTheErrorAsIdle() {
        val station = rig.station("/live.aac").copy(urlResolved = "")
        rig.stations.put(station)

        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Error)

        assertEquals(Player.STATE_IDLE, sessionPlayer.playbackState)
        assertFalse(sessionPlayer.playWhenReady)
        assertTrue(sessionPlayer.isCommandAvailable(Player.COMMAND_PLAY_PAUSE))
    }

    @Test
    fun theSessionsPlayAndPauseArePlayersOwn() {
        val station = rig.station("/live.aac")
        rig.server.answer("/live.aac", audio(live))
        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)

        sessionPlayer.pause()
        assertEquals(PlayerStatus.Paused, player.state.value.status)
        assertEquals("Pause stops loading", Player.STATE_IDLE, rig.exo.playbackState)

        sessionPlayer.play()
        rig.runUntilStatus(PlayerStatus.Playing)
        assertEquals(2, rig.server.requestsTo("/live.aac"))
    }

    /** Ending a recording: the session's Stop, as when the paused notification is swiped away. */
    @Test
    fun theSessionsStopUnloadsEverything() {
        val station = rig.station("/live.aac")
        rig.server.answer("/live.aac", audio(live))
        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)

        sessionPlayer.stop()

        assertEquals(PlayerState(), player.state.value)
        assertEquals(0, rig.screensClosed)
    }

    @Test
    fun aSessionItemPlaysOnlyByStationId() {
        val station = rig.station("/live.aac")
        rig.server.answer("/live.aac", audio(live))

        sessionPlayer.setMediaItem(MediaItem.fromUri(rig.server.url("/live.aac")))
        rig.runUntil { true }
        assertNull(player.state.value.item)

        sessionPlayer.setMediaItem(MediaItem.Builder().setMediaId(station.id).build())
        rig.runUntilStatus(PlayerStatus.Playing)
    }

    /**
     * Another station chosen from outside the app, with Play sent at once after it, as a
     * controller's play from an ID sends them, plays the station chosen, though its row is still
     * being read when Play comes: Play does not start the paused station it replaces.
     */
    @Test
    fun anotherStationChosenWithPlayAfterItPlaysTheStationChosen() {
        val station = rig.station("/live.aac")
        val other = rig.station("/other.aac", id = OTHER_ID, name = "Other")
        rig.server.answer("/live.aac", audio(live))
        rig.server.answer("/other.aac", audio(live))
        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)
        player.pause()

        val reads = CompletableDeferred<Unit>()
        rig.readsHeld = reads
        sessionPlayer.setMediaItem(byId(other.id))
        sessionPlayer.prepare()
        sessionPlayer.play()
        rig.runUntilMedia3HasHandledItsCommands()
        rig.readsHeld = null
        reads.complete(Unit)
        rig.runUntilStatus(PlayerStatus.Playing)

        assertEquals(
            "Play restarted the station being replaced",
            PlayerItem.LiveStation(other),
            player.state.value.item,
        )
        assertEquals(1, rig.server.requestsTo("/live.aac"))
        assertEquals(1, rig.server.requestsTo("/other.aac"))
    }

    @Test
    fun aSavedRecordingCanBeSeekedFromTheSession() {
        rig.recordings.put(SampleData.recordingAac)
        player.playRecording(SampleData.recordingAac.id)
        rig.runUntil { player.state.value.item != null }

        assertEquals(
            context().getString(R.string.playback_saved_recording),
            sessionPlayer.mediaMetadata.artist,
        )
        assertTrue(sessionPlayer.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM))
        assertEquals(SampleData.recordingAac.duration.inWholeMilliseconds, sessionPlayer.duration)
        sessionPlayer.seekTo(10_000)
        assertEquals(10.seconds, player.progress.value.position)
    }

    /**
     * Notification and lock screen: a saved recording that cannot be played says so, in the
     * player's own words, and "Saved recording" again once it plays; playing and paused, it says
     * "Saved recording". Each change is one change of the metadata.
     */
    @Test
    fun aSavedRecordingThatCannotBePlayedSaysSo() {
        Robolectric.setupContentProvider(TestMediaStore::class.java, "media")
        val recording = SampleData.recordingAac
        val file = createTempFile("recording", ".aac").toFile()
        try {
            rig.recordings.put(recording)
            val lines = secondLines()
            val saved = context().getString(R.string.playback_saved_recording)
            val couldNotPlay = context().getString(R.string.recording_could_not_play)

            player.playRecording(recording.id)
            rig.runUntilStatus(PlayerStatus.Error)
            assertEquals(
                "Not the player's message for a recording that cannot be played",
                couldNotPlay,
                sessionPlayer.mediaMetadata.artist,
            )

            file.writeBytes(repeated(fixture("lc.aac"), 4))
            TestMediaStore.files[recording.uri] = file
            player.play()
            rig.runUntilStatus(PlayerStatus.Playing)
            assertEquals(saved, sessionPlayer.mediaMetadata.artist)
            player.pause()
            rig.runUntilStatus(PlayerStatus.Paused)
            assertEquals(saved, sessionPlayer.mediaMetadata.artist)

            assertEquals(
                "Not one change of the metadata for each change of the line",
                listOf(saved, couldNotPlay, saved),
                lines,
            )
        } finally {
            TestMediaStore.files.clear()
            file.delete()
        }
    }

    /**
     * A seek made in the app while a saved recording is paused reaches the session as a seek, so
     * that controllers, which work out the position from the last one sent, show the new one.
     */
    @Test
    fun aSeekInTheAppWhilePausedReachesTheSession() {
        rig.recordings.put(SampleData.recordingAac)
        player.playRecording(SampleData.recordingAac.id)
        rig.runUntil { player.state.value.item != null }
        player.pause()
        rig.runUntilMedia3HasHandledItsCommands()
        rig.passTime(0)
        val seeks = mutableListOf<Long>()
        sessionPlayer.addListener(
            object : Player.Listener {
                override fun onPositionDiscontinuity(
                    oldPosition: Player.PositionInfo,
                    newPosition: Player.PositionInfo,
                    reason: Int,
                ) {
                    if (reason == Player.DISCONTINUITY_REASON_SEEK) seeks += newPosition.positionMs
                }
            },
        )

        player.seekTo(10.seconds)
        rig.passTime(0)

        assertEquals("The session was not told of the seek", listOf(10_000L), seeks)
        assertEquals(10_000L, sessionPlayer.currentPosition)
    }

    /**
     * Notification and lock screen: while no song is known, the session's second line, which the
     * notification's text and the system's media controls take, says what the player shows: the
     * status while it connects, the station's details, as under its name in the player, while it
     * plays before song information, and "No song info" once the station is known to send none. The
     * details carry the format the player read from the stream, AAC, not the MP3 radio-browser
     * lists, with radio-browser's bitrate, since the stream declares none. Each change is one
     * change of the metadata, never through an empty line, nor through the listing's details.
     */
    @Test
    fun whileNoSongIsKnownTheSecondLineSaysWhatThePlayerShows() {
        val station = rig.station("/live.aac")
        rig.server.answer("/live.aac", audio(live))
        val lines = secondLines()

        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)
        assertEquals(SongState.NotKnownYet, player.state.value.song)
        assertEquals(
            "Not the station's details, as the player shows them",
            DETAILS,
            sessionPlayer.mediaMetadata.artist,
        )
        assertEquals(
            stationDetails(rig.context.resources, station, StreamFormat(StreamCodec.Aac, 0)),
            DETAILS,
        )

        rig.passTime(NO_SONG_INFO_AFTER_MS)
        assertEquals(SongState.None, player.state.value.song)
        assertEquals(context().getString(R.string.no_song_info), sessionPlayer.mediaMetadata.artist)

        assertEquals(
            "Not one change of the metadata for each change of the line",
            listOf(
                context().getString(R.string.player_connecting),
                DETAILS,
                context().getString(R.string.no_song_info),
            ),
            lines,
        )
    }

    /** Notification and lock screen: paused before song information, the station's details. */
    @Test
    fun pausedBeforeSongInformationTheSecondLineIsTheStationsDetails() {
        val station = rig.station("/live.aac")
        rig.server.answer("/live.aac", audio(live))
        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)

        player.pause()
        rig.runUntilStatus(PlayerStatus.Paused)

        assertEquals(SongState.NotKnownYet, player.state.value.song)
        assertEquals(DETAILS, sessionPlayer.mediaMetadata.artist)
    }

    /**
     * Notification and lock screen: a station whose place, format and bitrate are all unknown shows
     * the format the player read from the stream before song information.
     */
    @Test
    fun withNoListedDetailsTheSecondLineIsTheStreamsFormat() {
        val station =
            rig.station("/live.aac").copy(state = "", countryCode = "", codec = "", bitrate = 0)
        rig.stations.put(station)
        rig.server.answer("/live.aac", audio(live))

        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)

        assertEquals(SongState.NotKnownYet, player.state.value.song)
        assertEquals("AAC", sessionPlayer.mediaMetadata.artist)
    }

    /**
     * Notification and lock screen: a station whose place, format and bitrate are all unknown, and
     * whose stream is in a format the app has no label for, without a bitrate (MPEG Layer II, sent
     * with ICY headers), shows "Live radio" before song information, never an empty line, nor "No
     * song info", which would not be true yet.
     */
    @Test
    fun withNoDetailsTheSecondLineSaysLiveRadio() {
        val station =
            rig.station("/live.mp2").copy(state = "", countryCode = "", codec = "", bitrate = 0)
        rig.stations.put(station)
        rig.server.answer(
            "/live.mp2",
            audio(
                withIcy(repeated(fixture("mp2-44k.mp2"), 4), emptyList()),
                "audio/mpeg",
                "icy-metaint" to "$ICY_INTERVAL",
            ),
        )

        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)

        assertEquals(SongState.NotKnownYet, player.state.value.song)
        assertEquals(StreamFormat(null, 0), player.state.value.streamFormat)
        assertEquals(
            context().getString(R.string.playback_live_radio),
            sessionPlayer.mediaMetadata.artist,
        )
    }

    /**
     * Notification and lock screen: a connection that drops shows "Reconnecting", the player's own
     * status, in one change from the station's details.
     */
    @Test
    fun whileReconnectingTheSecondLineSaysSo() {
        val station = rig.station("/live.aac")
        rig.server.answer("/live.aac") { n ->
            if (n == 1) audio(repeated(fixture("lc.aac"), 2))
            else MockResponse.Builder().code(503).build()
        }
        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)
        val lines = secondLines()

        rig.runUntilStatus(PlayerStatus.Reconnecting)

        assertEquals(
            context().getString(R.string.player_reconnecting),
            sessionPlayer.mediaMetadata.artist,
        )
        assertEquals(listOf(context().getString(R.string.player_reconnecting)), lines)
    }

    /**
     * Notification and lock screen: waiting for the network shows "Waiting for network", even with
     * the song of the connection before still in the player's state.
     */
    @Test
    fun whileWaitingForTheNetworkTheSecondLineSaysSo() {
        val station = rig.station("/live.aac")
        rig.server.answer(
            "/live.aac",
            audio(
                withIcy(live, listOf("Miles Davis - So What")),
                "audio/aac",
                "icy-metaint" to "$ICY_INTERVAL",
            ),
        )
        player.playStation(station.id)
        rig.runUntil {
            player.state.value.song is SongState.Known &&
                player.state.value.status == PlayerStatus.Playing
        }
        player.pause()
        rig.online.value = false

        player.play()
        rig.runUntilStatus(PlayerStatus.WaitingForNetwork)

        assertEquals(
            context().getString(R.string.player_waiting_for_network),
            sessionPlayer.mediaMetadata.artist,
        )
    }

    /** Notification and lock screen: after the error, the player's message. */
    @Test
    fun afterTheErrorTheSecondLineIsThePlayersMessage() {
        val station = rig.station("/live.aac").copy(urlResolved = "")
        rig.stations.put(station)

        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Error)

        assertEquals(context().getString(R.string.player_error), sessionPlayer.mediaMetadata.artist)
    }

    /**
     * Notification and lock screen: the notification's text is the session's second line on every
     * Android version, so Android 10, which draws the notification itself, never shows an empty
     * second line, and the system's media controls never take an empty text in its place.
     */
    @Test
    @Config(sdk = [29, 36])
    fun theNotificationsTextIsTheSecondLine() {
        val station = rig.station("/live.aac")
        rig.server.answer("/live.aac", audio(live))
        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)
        val provider = NotificationProvider(rig.context, player, alarm)

        val notification =
            provider.createNotification(session, ImmutableList.of(), RecordedActions()) {}

        assertEquals(
            DETAILS,
            notification.notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
        )
    }

    /** Each second line the session shows from now on, in order. */
    private fun secondLines(): List<String?> {
        val lines = mutableListOf<String?>()
        sessionPlayer.addListener(
            object : Player.Listener {
                override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                    lines += mediaMetadata.artist?.toString()
                }
            },
        )
        return lines
    }

    /** The media session and other apps: other apps get read-only access. */
    @Test
    fun anotherAppGetsReadOnlyAccess() {
        val result = connect(controller("com.example.other", trusted = false))

        assertTrue(result.isAccepted)
        assertFalse(result.availablePlayerCommands.contains(Player.COMMAND_PLAY_PAUSE))
        assertFalse(result.availablePlayerCommands.contains(Player.COMMAND_SET_MEDIA_ITEM))
        assertTrue(result.availablePlayerCommands.contains(Player.COMMAND_GET_METADATA))
        assertFalse(result.availableSessionCommands.contains(CLOSE))
    }

    /** The system and the app itself control playback; only the notification gets its buttons. */
    @Test
    fun theSystemControlsPlaybackAndTheNotificationGetsItsButtons() {
        val system = connect(controller("com.android.systemui", trusted = true))
        val hints =
            Bundle().apply {
                putBoolean(MediaController.KEY_MEDIA_NOTIFICATION_CONTROLLER_FLAG, true)
            }
        val notification = connect(controller(rig.context.packageName, trusted = true, hints))

        assertTrue(system.availablePlayerCommands.contains(Player.COMMAND_PLAY_PAUSE))
        assertFalse(system.availableSessionCommands.contains(STOP_RECORDING))
        assertTrue(notification.availableSessionCommands.contains(STOP_RECORDING))
        assertTrue(notification.availableSessionCommands.contains(CLOSE))
    }

    /** Requests to play are accepted only for station IDs in the database. */
    @Test
    fun onlyAStoredStationIdMayBePlayed() {
        val station = rig.station("/live.aac")
        val app = controller("com.android.systemui", trusted = true)

        val accepted = await(callback.onSetMediaItems(session, app, listOf(byId(station.id)), 0, 0))

        assertEquals(listOf(station.id), accepted.mediaItems.map { it.mediaId })
        assertNull("The address is the app's own", accepted.mediaItems.single().localConfiguration)
        val refused =
            listOf(
                listOf(byId("0a1b2c3d-0000-4000-8000-00000000dead")),
                listOf(byId("not-a-station-id")),
                listOf(byId(station.id.uppercase())),
                listOf(MediaItem.fromUri("http://evil.example/stream")),
                listOf(
                    MediaItem.Builder().setMediaId("").setUri(rig.server.url("/live.aac")).build(),
                ),
                listOf(byId(station.id), byId(station.id)),
            )
        refused.forEach { items ->
            assertThrows(ExecutionException::class.java) {
                await(callback.onSetMediaItems(session, app, items, 0, 0))
            }
        }
        assertThrows(ExecutionException::class.java) {
            await(callback.onAddMediaItems(session, app, listOf(byId(station.id))))
        }
    }

    /**
     * docs/data.md, damage to each store: a stored station whose row cannot be read, as in a
     * damaged database, is refused, in the playback graph's scope, rather than leave the request
     * unanswered.
     */
    @Test
    fun aStationWhoseRowCannotBeReadIsRefused() {
        val station = rig.station("/live.aac")
        val unreadable =
            object : StationRepository by rig.stations {
                override fun station(id: String): Flow<Station?> = flow {
                    throw SQLiteDatabaseCorruptException()
                }
            }
        val callback = SessionCallback(player, alarm, unreadable, rig.scope + StorageFailures)
        val app = controller("com.android.systemui", trusted = true)

        assertThrows(ExecutionException::class.java) {
            await(callback.onSetMediaItems(session, app, listOf(byId(station.id)), 0, 0))
        }
    }

    /**
     * The media session and other apps, through a real controller that may control playback: it can
     * do only what the session offers. Speed, volume, repeat, shuffle, seeking or skipping in a
     * live station, adding items and items by address do nothing. An item with a stored station's
     * ID plays that station's own stream, whatever address the request names. What it is shown of
     * the item carries no address and no image of the stream's.
     */
    @Test
    fun aControllerCanDoOnlyWhatTheSessionOffers() {
        val station = rig.station("/live.aac")
        val other = rig.station("/other.aac", id = OTHER_ID, name = "Other")
        rig.server.answer("/live.aac", audio(live))
        rig.server.answer("/other.aac", audio(live))
        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)
        val future = MediaController.Builder(rig.context, session.token).buildAsync()
        val controller = await(future)
        val shown = checkNotNull(controller.currentMediaItem)
        assertEquals(station.id, shown.mediaId)
        assertNull(shown.localConfiguration)
        assertNull(shown.requestMetadata.mediaUri)
        assertNull(controller.mediaMetadata.artworkData)
        assertEquals(artworkUri(station), controller.mediaMetadata.artworkUri)
        assertTrue(controller.sessionExtras.isEmpty)

        controller.setPlaybackSpeed(2f)
        controller.volume = 0f
        controller.repeatMode = Player.REPEAT_MODE_ALL
        controller.shuffleModeEnabled = true
        controller.seekTo(60_000)
        controller.seekToNext()
        controller.seekToPrevious()
        controller.addMediaItem(byId(other.id))
        listOf(
                "file:///sdcard/Music/song.mp3",
                "content://media/external/audio/media/1",
                rig.server.url("/other.aac"),
            )
            .forEach { controller.setMediaItem(MediaItem.fromUri(it)) }
        controller.setMediaItem(byId("0a1b2c3d-0000-4000-8000-00000000dead"))
        rig.passTime(1_000)

        assertEquals(1f, rig.exo.playbackParameters.speed)
        assertEquals(1f, rig.exo.volume)
        assertEquals(Player.REPEAT_MODE_OFF, rig.exo.repeatMode)
        assertFalse(rig.exo.shuffleModeEnabled)
        assertEquals(1, rig.exo.mediaItemCount)
        assertEquals(station.id, (player.state.value.item as PlayerItem.LiveStation).station.id)
        assertEquals(0, rig.server.requestsTo("/other.aac"))

        val request =
            MediaItem.RequestMetadata.Builder()
                .setMediaUri(android.net.Uri.parse("http://evil.example/stream"))
                .build()
        controller.setMediaItem(
            byId(other.id)
                .buildUpon()
                .setUri("file:///sdcard/Music/song.mp3")
                .setRequestMetadata(request)
                .build(),
        )
        rig.runUntil {
            (player.state.value.item as? PlayerItem.LiveStation)?.station?.id == other.id &&
                player.state.value.status == PlayerStatus.Playing
        }
        assertEquals(1, rig.server.requestsTo("/other.aac"))

        controller.pause()
        rig.runUntilStatus(PlayerStatus.Paused)
        controller.release()
    }

    /**
     * Notification: Close does what Exit does; Stop recording stops the recording. Media3 sends
     * them only from the controllers that have them: the notification, and on Android 13 and later
     * the system's media controls in its name.
     */
    @Test
    fun fromAndroid13TheSessionDoesWhatTheNotificationsButtonsSay() {
        val notification = controller(rig.context.packageName, trusted = true)

        await(callback.onCustomCommand(session, notification, STOP_RECORDING, Bundle.EMPTY))
        assertEquals(listOf("stop"), rig.recorder.calls)

        await(callback.onCustomCommand(session, notification, CLOSE, Bundle.EMPTY))
        assertEquals(1, rig.screensClosed)

        val other = SessionCommand("com.example.OTHER", Bundle.EMPTY)
        assertEquals(
            SessionError.ERROR_NOT_SUPPORTED,
            await(callback.onCustomCommand(session, notification, other, Bundle.EMPTY)).resultCode,
        )
    }

    /**
     * Below Android 13 the system shows the notification's own buttons, which the notification
     * carries out itself, and never sends them to the session. Media3 gives them to any controller
     * named `com.android.systemui`, a name Android does not check there, so the session refuses
     * them.
     */
    @Test
    @Config(sdk = [29])
    fun belowAndroid13TheSessionRefusesTheNotificationsButtons() {
        val named = controller(rig.context.packageName, trusted = true)

        for (command in listOf(STOP_RECORDING, CLOSE)) {
            assertEquals(
                SessionError.ERROR_PERMISSION_DENIED,
                await(callback.onCustomCommand(session, named, command, Bundle.EMPTY)).resultCode,
            )
        }
        assertEquals(emptyList<String>(), rig.recorder.calls)
        assertEquals(0, rig.screensClosed)
    }

    /**
     * The media session and other apps: the notification's own Stop recording and Close carry the
     * token, and the notification carries them out itself, so they never need the session. The same
     * actions without it, as another app sends them by starting the service with a notification
     * action, are refused; Media3 sends neither to the session.
     */
    @Test
    fun theNotificationCarriesOutItsOwnButtonsAndRefusesThemWithoutTheToken() {
        val provider = NotificationProvider(rig.context, player, alarm)
        val actions = RecordedActions()
        val buttons = ImmutableList.copyOf(notificationButtons(rig.context, recording = true))
        provider.createNotification(session, buttons, actions) {}
        val forged = Bundle().apply { putString("com.celsoazevedo.radiohz.TOKEN", "guess") }

        assertEquals(
            listOf(STOP_RECORDING.customAction, CLOSE.customAction),
            actions.custom.map { it.first },
        )
        actions.custom.forEach { (action, _) ->
            assertTrue(provider.handleCustomCommand(session, action, Bundle.EMPTY))
            assertTrue(provider.handleCustomCommand(session, action, forged))
        }
        assertEquals(emptyList<String>(), rig.recorder.calls)
        assertEquals(0, rig.screensClosed)

        val (stopRecording, close) = actions.custom
        assertTrue(provider.handleCustomCommand(session, stopRecording.first, stopRecording.second))
        assertEquals(listOf("stop"), rig.recorder.calls)
        assertTrue(provider.handleCustomCommand(session, close.first, close.second))
        assertEquals(1, rig.screensClosed)
        assertFalse(provider.handleCustomCommand(session, "com.example.OTHER", Bundle.EMPTY))
    }

    /**
     * Every controller of the session is given its buttons, and the platform's media session shows
     * them to any app that holds its token: they carry no token.
     */
    @Test
    fun theButtonsEveryControllerIsGivenCarryNoToken() {
        val buttons = listOf(true, false).flatMap { notificationButtons(rig.context, it) }

        buttons.forEach {
            assertTrue(checkNotNull(it.sessionCommand).customExtras.isEmpty)
            assertTrue(it.extras.isEmpty)
        }
    }

    /** Notification: Stop recording while recording, and Close, in the playback strings. */
    @Test
    fun theNotificationHasStopRecordingOnlyWhileRecording() {
        val recording = notificationButtons(rig.context, recording = true)
        val notRecording = notificationButtons(rig.context, recording = false)

        assertEquals(listOf(STOP_RECORDING, CLOSE), recording.map { it.sessionCommand })
        assertEquals(listOf(CLOSE), notRecording.map { it.sessionCommand })
        assertEquals(
            context().getString(R.string.stop_recording),
            recording[0].displayName,
        )
        assertEquals(context().getString(R.string.playback_close), recording[1].displayName)
    }

    /** While an alarm rings: Stop, and Snooze until the alarm's limit is reached. */
    @Test
    fun theNotificationHasSnoozeAndStopWhileAnAlarmRings() {
        val rings = Alarm(stationId = "a", hour = 7, minute = 0, snoozeLimit = 1)
        fun buttons(alarm: Alarm) =
            notificationButtons(rig.context, recording = true, RingingAlarm(alarm, station = null))
                .map { it.sessionCommand to it.displayName.toString() }

        val stop = STOP_ALARM to context().getString(R.string.stop)
        val snooze = SNOOZE to context().getString(R.string.alarms_snooze)
        assertEquals(listOf(snooze, stop), buttons(rings))
        assertEquals(listOf(stop), buttons(rings.copy(snoozes = 1)))
    }

    /**
     * Stop recording shows its own icon, the stop square in a ring, not Media3's stop square, which
     * reads as stopping playback. It sets no predefined icon, which a controller could draw in its
     * place: the icon is its resource, which the notification draws and the platform's media
     * session passes on to the system's media controls.
     */
    @Test
    fun stopRecordingShowsItsOwnIconInTheNotificationAndTheSession() {
        val stopRecording = notificationButtons(rig.context, recording = true)[0]
        val provider = NotificationProvider(rig.context, player, alarm)
        val actions = RecordedActions()

        provider.createNotification(session, ImmutableList.of(stopRecording), actions) {}

        assertEquals(CommandButton.ICON_UNDEFINED, stopRecording.icon)
        assertEquals(R.drawable.ic_stop_recording, stopRecording.iconResId)
        assertEquals(listOf(R.drawable.ic_stop_recording), actions.icons)
    }

    /**
     * An edit of the station loaded (docs/data.md, station edits) shows at once, while it plays:
     * the player's station, the session's title, and the artwork address, which changes with the
     * logo so that the notification loads the new one. A change of its row shows too, but the
     * stream it plays from stays as read.
     */
    @Test
    fun anEditOfTheStationPlayingShowsAtOnce() {
        val station = rig.station("/live.aac")
        rig.server.answer("/live.aac", audio(live))
        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)
        val artworkBefore = sessionPlayer.mediaMetadata.artworkUri

        rig.stations.put(
            station.copy(codec = "AAC", urlResolved = "https://elsewhere.example/live"),
        )
        rig.stationEdits.put(
            StationEdit(
                station.id,
                name = "Riverside",
                favicon = "https://logos.example/riverside.png",
                homepage = "https://riverside.example/",
            ),
        )
        rig.runUntil { sessionPlayer.mediaMetadata.title == "Riverside" }

        val shown = (player.state.value.item as PlayerItem.LiveStation).station
        assertEquals("Riverside", shown.name)
        assertEquals("https://logos.example/riverside.png", shown.favicon)
        assertEquals("https://riverside.example/", shown.homepage)
        assertEquals("AAC", shown.codec)
        assertEquals("The stream is as read", station.urlResolved, shown.urlResolved)
        assertTrue(artworkBefore != sessionPlayer.mediaMetadata.artworkUri)
        assertEquals(PlayerStatus.Playing, player.state.value.status)
    }

    /** Notification: the image is the station's logo from the logo store's image loader. */
    @Test
    fun theArtworkIsTheStationsStoredLogo() {
        val station = rig.station("/live.aac")

        val bitmap = await(artwork.loadBitmap(artworkUri(station)))

        assertEquals(FakeLogoStore.LOGO_COLOUR, bitmap.getPixel(0, 0))
        assertEquals(listOf(station), logos.requested)
    }

    /** A device gets the same image, as a JPEG, with a station cast through the phone. */
    @Test
    fun theArtworkOfADeviceIsTheSameLogoAsAJpeg() {
        val station = rig.station("/live.aac")

        val jpeg = checkNotNull(runBlocking { artwork.jpeg(station) })

        assertEquals(listOf(0xFF, 0xD8), jpeg.take(2).map { it.toInt() and 0xFF })
        assertEquals(listOf(station), logos.requested)
    }

    /** From the logo store itself: a device's image is as large as the logo kept, and no larger. */
    @Test
    fun theArtworkOfADeviceIsAtMost1280PixelsASide() {
        rig.server.answer("/logo.jpg", audio(TestImages.jpeg(2000, 2000), "image/jpeg"))
        val folder = File(rig.context.cacheDir, "device-logos")
        val database =
            Room.inMemoryDatabaseBuilder(rig.context, RadioHzDatabase::class.java).build()
        val background = backgroundWorkScope()
        try {
            val store =
                FileLogoStore(
                    rig.context,
                    database.logoDao(),
                    testHttpClientFactory().logoClient(),
                    folder = { folder },
                    isOnline = { true },
                    scope = background,
                )
            val real = StationArtwork(rig.context, rig.stations, store.imageLoader, rig.scope)
            val station = rig.station("/live.aac")
            fun sizeOf(station: Station): Pair<Int, Int> {
                val jpeg = checkNotNull(runBlocking { real.jpeg(station) })
                return BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size).let {
                    it.width to it.height
                }
            }

            val logo = station.copy(favicon = rig.server.url("/logo.jpg"))
            assertEquals(1280 to 1280, sizeOf(logo))
            assertEquals("The radio icon", 1280 to 1280, sizeOf(station.copy(favicon = "")))
        } finally {
            background.stopAndJoin()
            database.close()
            folder.deleteRecursively()
        }
    }

    /** Artwork sent inside a stream never shows, and Media3 fetches nothing. */
    @Test
    fun artworkComesOnlyFromTheLogoStore() {
        val station = rig.station("/live.aac")
        val png = ByteArray(16)
        val fromStream =
            MediaMetadata.Builder()
                .setArtworkData(png, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
                .build()
        val both = fromStream.buildUpon().setArtworkUri(artworkUri(station)).build()

        assertNull(artwork.loadBitmapFromMetadata(fromStream))
        assertEquals(
            FakeLogoStore.LOGO_COLOUR,
            await(artwork.loadBitmapFromMetadata(both)!!).getPixel(0, 0),
        )
        assertFalse(artwork.supportsMimeType("image/png"))
        assertThrows(ExecutionException::class.java) { await(artwork.decodeBitmap(png)) }
        listOf(
                android.net.Uri.parse("https://logos.example/a.png"),
                android.net.Uri.parse("radiohz://artwork/not-a-station"),
                artworkUri(station.copy(id = "0a1b2c3d-0000-4000-8000-00000000dead")),
            )
            .forEach { uri ->
                assertThrows(ExecutionException::class.java) {
                    await<Bitmap>(artwork.loadBitmap(uri))
                }
            }
        assertEquals(listOf(station), logos.requested)
    }

    private fun context() = rig.context

    /** Media3's notification actions, recording the action and extras of each custom one. */
    private inner class RecordedActions : MediaNotification.ActionFactory {
        val custom = mutableListOf<Pair<String, Bundle>>()
        val icons = mutableListOf<Int>()
        private val intent =
            PendingIntent.getService(context(), 0, Intent(), PendingIntent.FLAG_IMMUTABLE)

        override fun createMediaAction(
            mediaSession: MediaSession,
            icon: IconCompat,
            title: CharSequence,
            command: Int,
        ) = NotificationCompat.Action(icon, title, intent)

        override fun createCustomAction(
            mediaSession: MediaSession,
            icon: IconCompat,
            title: CharSequence,
            customAction: String,
            extras: Bundle,
        ): NotificationCompat.Action {
            custom += customAction to extras
            icons += icon.resId
            return NotificationCompat.Action(icon, title, intent)
        }

        override fun createCustomActionFromCustomCommandButton(
            mediaSession: MediaSession,
            customCommandButton: CommandButton,
        ): NotificationCompat.Action {
            val command = checkNotNull(customCommandButton.sessionCommand)
            custom += command.customAction to command.customExtras
            return NotificationCompat.Action(0, customCommandButton.displayName, intent)
        }

        override fun createMediaActionPendingIntent(mediaSession: MediaSession, command: Int) =
            intent
    }

    private fun byId(id: String) = MediaItem.Builder().setMediaId(id).build()

    private fun controller(packageName: String, trusted: Boolean, hints: Bundle = Bundle.EMPTY) =
        MediaSession.ControllerInfo.createTestOnlyControllerInfo(
            packageName,
            0,
            0,
            MediaLibraryInfo.VERSION_INT,
            0,
            trusted,
            hints,
            true,
        )

    private fun connect(controller: MediaSession.ControllerInfo) =
        await(callback.onConnectAsync(session, controller))

    private fun <T> await(future: ListenableFuture<T>): T {
        runMainLooperUntil { future.isDone }
        return future.get()
    }

    private companion object {
        const val OTHER_ID = "0a1b2c3d-0000-4000-8000-0000000000aa"

        /** The details of the rig's station, as the player shows them under its name. */
        /**
         * Harbour Jazz's place, the format the player read from its AAC stream, and its bitrate.
         */
        const val DETAILS = "Bristol · AAC 128 kbps"
    }
}
