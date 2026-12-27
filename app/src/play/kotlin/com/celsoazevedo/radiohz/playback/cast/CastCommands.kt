package com.celsoazevedo.radiohz.playback.cast

import kotlin.math.abs
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * What the player on the device was last asked, until it has answered. Google's library drops a
 * command given while the connection is down, and does not say for a day that one written to a dead
 * connection got no answer; so each counts as done only once answered, and is given again over the
 * next connection otherwise. All on the main thread. [show] is told what the device does with the
 * stream last given to it.
 */
internal class CastCommands(
    private val scope: CoroutineScope,
    /** How long the device has to answer a stream given to it. */
    private val loadLimit: Duration = 30.seconds,
    private val show: (CastPlayback) -> Unit,
) {
    /** The player on the device, over one connection. */
    interface Player {
        /** What it last said of its stream; null when it has none, or has not said yet. */
        val status: Status?

        fun load(media: CastMedia, answered: (Answer) -> Unit)

        fun pause(answered: (Answer) -> Unit)

        fun stop(answered: (Answer) -> Unit)

        /** Asks for its status anew. */
        fun refresh(answered: (Answer) -> Unit)
    }

    /** [playback] is null when the player says nothing the app shows. */
    data class Status(val playback: CastPlayback?, val url: String?)

    enum class Answer {
        Done,
        Refused,

        /** The device may not have heard it. */
        Lost,
    }

    private enum class Owed {
        Pause,
        Stop,
    }

    private var player: Player? = null

    /** Whether [Player.status] is of this connection: until then there is nothing to pause. */
    private var known = false

    /** The stream asked for, until the device has answered it. */
    private var toLoad: CastMedia? = null

    /** Whether a stream was given over this connection and not answered yet, wanted or not. */
    private var loading = false
    private var limit: Job? = null

    /** Counts the streams given, so that an answer to an earlier one is told apart. */
    private var loads = 0

    /** The address of the stream the device took, as it names it. */
    private var given: String? = null
    private var owed: Owed? = null

    /** Counts what was asked, so that an answer to an earlier Pause or Stop is told apart. */
    private var asked = 0

    fun load(media: CastMedia) {
        asked++
        toLoad = media
        given = null
        owed = null
        show(CastPlayback.Loading)
        player?.let { give(media, it) }
    }

    fun pause() {
        if (toLoad != null) return stop()
        if (given == null || owed != null) return
        asked++
        owed = Owed.Pause
        tell()
    }

    fun stop() {
        asked++
        toLoad = null
        owed = Owed.Stop
        show(CastPlayback.Idle)
        tell()
    }

    fun connected(player: Player) {
        this.player = player
        known = false
        loading = false
        val media = toLoad
        when {
            media != null -> give(media, player)
            given != null || owed != null -> askWhatPlays(player)
            else -> known = true
        }
    }

    /** The connection is lost, and what it was given and has not answered with it. */
    fun suspended() {
        player = null
        limit?.cancel()
    }

    fun ended() {
        suspended()
        asked++
        toLoad = null
        given = null
        owed = null
    }

    fun statusChanged() {
        if (player?.status == null) return
        when {
            // Of the stream before, which the new one takes the place of.
            loading -> Unit
            !known -> onKnown()
            given != null && owed != Owed.Stop -> ownStatus()?.playback?.let(show)
        }
    }

    /**
     * The player's status, unless it is of a stream someone else gave to the same player since. A
     * stream stopped before its answer came has no address yet: the player's is then taken for it.
     */
    private fun ownStatus(): Status? =
        player?.status?.takeIf { given == null || it.url == null || it.url == given }

    private fun give(media: CastMedia, player: Player) {
        val number = ++loads
        loading = true
        limit?.cancel()
        limit = scope.launch {
            delay(loadLimit)
            if (toLoad != null) show(CastPlayback.Failed)
            // It may start all the same, or the one before still play: neither is wanted now.
            toLoad = null
            owed = Owed.Stop
            loading = false
            askWhatPlays(player)
        }
        player.load(media) { answer ->
            val latest = player === this.player && loading && number == loads
            if (latest && answer != Answer.Lost) onLoadAnswered(media, answer)
        }
    }

    private fun onLoadAnswered(media: CastMedia, answer: Answer) {
        limit?.cancel()
        loading = false
        known = true
        val wanted = toLoad != null
        toLoad = null
        when {
            !wanted -> tell()
            answer == Answer.Refused -> show(CastPlayback.Failed)
            else -> {
                given = player?.status?.url ?: media.url
                statusChanged()
            }
        }
    }

    private fun askWhatPlays(player: Player) {
        known = false
        player.refresh { answer ->
            if (answer == Answer.Done && player === this.player && !known && !loading) onKnown()
        }
    }

    /** The device has said, over this connection, what it plays. */
    private fun onKnown() {
        known = true
        when {
            owed != null -> tell()
            ownStatus() != null -> statusChanged()
            // What it played ended while it was out of reach.
            given != null -> {
                given = null
                show(CastPlayback.Ended)
            }
        }
    }

    /** Asks the player to pause or stop, once there is something to. */
    private fun tell() {
        val player = player ?: return
        val command = owed ?: return
        if (!known || loading) return
        if (ownStatus() == null) return onDone(command)
        val number = asked
        val answered = { answer: Answer ->
            when {
                number != asked || answer == Answer.Lost -> Unit
                // It would play on unnoticed.
                answer == Answer.Refused && command == Owed.Pause -> stop()
                else -> onDone(command)
            }
        }
        if (command == Owed.Stop) player.stop(answered) else player.pause(answered)
    }

    private fun onDone(command: Owed) {
        owed = null
        if (command == Owed.Stop) given = null
    }
}

/**
 * The device's volume as asked for here, which shows at once: until the device has caught up, the
 * levels it tells of are ones before the last asked for. [read] gives the device's, or null when it
 * cannot be changed.
 */
internal class CastVolume(
    private val scope: CoroutineScope,
    private val read: () -> Float?,
    private val write: (Float) -> Unit,
    /** How long the device has to catch up. */
    private val limit: Duration = 2.seconds,
    private val show: (Float?) -> Unit,
) {
    /** Whether the device can hear of a volume, and [read] tells its own. */
    private var reachable = false
    private var asked: Float? = null
    private var catchingUp: Job? = null

    /** Whether the device has told of a volume since [asked]: it heard that, or a later one. */
    private var heard = false

    fun ask(level: Float) {
        asked = level
        heard = false
        show(level)
        catchingUp?.cancel()
        if (!reachable) return
        write(level)
        catchingUp = scope.launch {
            delay(limit)
            catchingUp = null
            if (heard) asked = null
            show(read())
        }
    }

    fun changed() {
        heard = true
        val now = read()
        val wanted = asked
        if (catchingUp != null && now != null && wanted != null && abs(now - wanted) > SAME) return
        catchingUp?.cancel()
        catchingUp = null
        asked = null
        show(now)
    }

    /** Asks a device back in reach again for the volume it has not told of. */
    fun connected() {
        reachable = true
        val wanted = asked
        if (wanted == null) show(read()) else ask(wanted)
    }

    fun suspended() {
        reachable = false
        catchingUp?.cancel()
        catchingUp = null
    }

    fun ended() {
        suspended()
        asked = null
    }

    private companion object {
        const val SAME = 0.01f
    }
}

/**
 * What to tell the user of a session that ended with [status], one of Google's `CastStatusCodes`,
 * which the library sorts into [reason], one of its `CastReasonCodes`: nothing when someone ended
 * it, here, on the device, or by casting something else to it. An older Google Play services sorts
 * nothing, so the codes that say so by themselves count too.
 */
internal fun castFailureOf(started: Boolean, status: Int, reason: Int): CastFailure? =
    when {
        reason in ENDED_BY_SOMEONE || status in ENDED_BY_SOMEONE_STATUS -> null
        started -> CastFailure.ConnectionLost
        else -> CastFailure.CouldNotConnect
    }

/** CASTING_STOPPED, RECEIVER_APP_NOT_RUNNING, CASTING_ROUTE_CHANGED and CAST_CANCELLED. */
private val ENDED_BY_SOMEONE = setOf(2, 3, 9, 11)

/** SUCCESS, CANCELED and APPLICATION_NOT_RUNNING. */
private val ENDED_BY_SOMEONE_STATUS = setOf(0, 2002, 2005)

/**
 * What the `CastStatusCodes` status of a command to the player says: only these come from the
 * device itself (RemoteMediaClient reads them out of its replies); any other is of a message that
 * did not reach it, or whose reply is not waited for any more.
 */
internal fun castAnswerOf(status: Int): CastCommands.Answer =
    when (status) {
        0 -> CastCommands.Answer.Done
        // INVALID_REQUEST, FAILED, and a load cancelled by another.
        2001,
        2100,
        2101 -> CastCommands.Answer.Refused
        else -> CastCommands.Answer.Lost
    }
