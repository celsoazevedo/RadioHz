package com.celsoazevedo.radiohz.playback

import android.content.Context
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.data.validation.stationIdOrNull
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * The player as the media session shows it to the notification, the lock screen and other apps'
 * controllers (docs/playback.md, notification and lock screen). Its state is made from [player]'s,
 * never from the stream: the station's name, a second line that says what the player shows, and an
 * artwork address that only the app's own bitmap loader reads ([StationArtwork]). Its commands go
 * to [player]: Play and Pause as in the app, Stop as [ExoRadioPlayer.stop], seeking only in a saved
 * recording, and setting an item only by a station ID, which the session callback has already
 * checked against the database. [stationDetails] gives a station's details as the player shows them
 * under its name, with the stream's format once the player has read it, from the code that shows
 * them there, which the app graph passes in, since it is the screens'.
 */
@OptIn(UnstableApi::class)
internal class SessionPlayer(
    private val context: Context,
    private val player: ExoRadioPlayer,
    scope: CoroutineScope,
    private val stationDetails: (Station, StreamFormat?) -> String,
) : SimpleBasePlayer(Looper.getMainLooper()) {
    /** Where the player last seeked to, until the session's next state has shown it. */
    private var seekedToMs: Long? = null

    init {
        scope.launch { player.state.collect { invalidateState() } }
        scope.launch { player.wantsToPlay.collect { invalidateState() } }
        scope.launch {
            player.seeks.collect {
                seekedToMs = it
                invalidateState()
            }
        }
    }

    override fun getState(): State {
        val state = player.state.value
        // A seek changes nothing else in the state, and the position is read when asked, so the
        // session hears of it only as a discontinuity: controllers work out the position from the
        // last one the session sent. A controller's seek is told twice, by Media3 and then by this,
        // both at the position it moved to: controllers take the same position again, and nothing
        // shows it.
        val seekedTo = seekedToMs.also { seekedToMs = null }
        val item = state.item ?: return State.Builder().setAvailableCommands(commands(null)).build()
        val trying = player.wantsToPlay.value
        // A call holds the sound while the player still wants to play. It is shown as ExoPlayer
        // shows it, so that Media3 does not take it for the user's pause and start the time after
        // which the service leaves the foreground.
        val heldByCall = trying && state.status == PlayerStatus.Paused
        return State.Builder()
            .setAvailableCommands(commands(item))
            .setPlaylist(listOf(itemData(state, item)))
            .setCurrentMediaItemIndex(0)
            .setPlayWhenReady(trying, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setPlaybackSuppressionReason(
                if (heldByCall) Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS
                else Player.PLAYBACK_SUPPRESSION_REASON_NONE,
            )
            .setPlaybackState(
                when (state.status) {
                    PlayerStatus.Error -> Player.STATE_IDLE
                    PlayerStatus.Playing,
                    PlayerStatus.Paused -> Player.STATE_READY
                    else -> Player.STATE_BUFFERING
                },
            )
            .setContentPositionMs { player.positionMs }
            .apply {
                seekedTo?.let { setPositionDiscontinuity(Player.DISCONTINUITY_REASON_SEEK, it) }
            }
            .build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        if (playWhenReady) player.play() else player.pause()
        return Futures.immediateVoidFuture()
    }

    /** Play does the preparing: a station connects then, and Retry after an error is Play. */
    override fun handlePrepare(): ListenableFuture<*> = Futures.immediateVoidFuture()

    override fun handleStop(): ListenableFuture<*> {
        player.stop()
        return Futures.immediateVoidFuture()
    }

    override fun handleSetMediaItems(
        mediaItems: List<MediaItem>,
        startIndex: Int,
        startPositionMs: Long,
    ): ListenableFuture<*> {
        mediaItems.singleOrNull()?.mediaId?.let(::stationIdOrNull)?.let(player::playStation)
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(
        mediaItemIndex: Int,
        positionMs: Long,
        seekCommand: Int,
    ): ListenableFuture<*> {
        if (positionMs != C.TIME_UNSET) player.seekTo(positionMs.milliseconds)
        return Futures.immediateVoidFuture()
    }

    private fun commands(item: PlayerItem?): Player.Commands =
        Player.Commands.Builder()
            .addAll(
                Player.COMMAND_SET_MEDIA_ITEM,
                Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
                Player.COMMAND_GET_METADATA,
                Player.COMMAND_GET_TIMELINE,
            )
            .addIf(Player.COMMAND_PLAY_PAUSE, item != null)
            .addIf(Player.COMMAND_PREPARE, item != null)
            .addIf(Player.COMMAND_STOP, item != null)
            .addIf(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM, item is PlayerItem.SavedRecording)
            .build()

    private fun itemData(state: PlayerState, item: PlayerItem): MediaItemData {
        val station = item.station
        val metadata =
            MediaMetadata.Builder()
                .setTitle(station.name)
                .setStation(station.name)
                .setArtist(secondLine(state, item))
                .setArtworkUri(artworkUri(station.id))
                .setIsPlayable(true)
                .setIsBrowsable(false)
                .setMediaType(
                    if (item is PlayerItem.LiveStation) MediaMetadata.MEDIA_TYPE_RADIO_STATION
                    else MediaMetadata.MEDIA_TYPE_MUSIC,
                )
                .build()
        val mediaItem =
            MediaItem.Builder()
                .setMediaId(if (item is PlayerItem.LiveStation) station.id else "")
                .setMediaMetadata(metadata)
                .build()
        val builder =
            MediaItemData.Builder(uidOf(item)).setMediaItem(mediaItem).setMediaMetadata(metadata)
        return when (item) {
            is PlayerItem.LiveStation ->
                builder.setIsDynamic(true).setLiveConfiguration(MediaItem.LiveConfiguration.UNSET)
            is PlayerItem.SavedRecording ->
                builder
                    .setIsSeekable(true)
                    .setDurationUs(item.recording.duration.inWholeMicroseconds)
        }.build()
    }

    /**
     * The second line, the artist, which the notification's text and the system's media controls
     * take: never empty, which the system's media controls read out with nothing between "by" and
     * "is playing", and never absent, which they read as "by null". For a live station, the
     * player's status while it connects, reconnects, waits for the network or has failed, as the
     * player shows it under the song, even where a song of the last connection is still known;
     * otherwise the song, "No song info" for a station that sends none, or, before song
     * information, the station's details, "Live radio" when none is known. A saved recording says
     * so, or, once it cannot be played, the player's message for that.
     */
    private fun secondLine(state: PlayerState, item: PlayerItem): String {
        val live =
            item as? PlayerItem.LiveStation
                ?: return context.getString(
                    if (state.status == PlayerStatus.Error) R.string.recording_could_not_play
                    else R.string.playback_saved_recording,
                )
        val status =
            when (state.status) {
                PlayerStatus.Connecting -> R.string.player_connecting
                PlayerStatus.Reconnecting -> R.string.player_reconnecting
                PlayerStatus.WaitingForNetwork -> R.string.player_waiting_for_network
                PlayerStatus.Error -> R.string.player_error
                PlayerStatus.Playing,
                PlayerStatus.Paused -> null
            }
        return when {
            status != null -> context.getString(status)
            state.song is SongState.Known -> state.song.song.text
            state.song == SongState.None -> context.getString(R.string.no_song_info)
            else ->
                stationDetails(live.station, state.streamFormat).ifBlank {
                    context.getString(R.string.playback_live_radio)
                }
        }
    }

    private fun uidOf(item: PlayerItem): String =
        when (item) {
            is PlayerItem.LiveStation -> "station:${item.station.id}"
            is PlayerItem.SavedRecording -> "recording:${item.recording.id}"
        }
}
