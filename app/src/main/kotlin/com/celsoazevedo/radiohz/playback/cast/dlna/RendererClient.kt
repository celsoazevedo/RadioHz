package com.celsoazevedo.radiohz.playback.cast.dlna

import com.celsoazevedo.radiohz.playback.cast.CastLink
import com.celsoazevedo.radiohz.playback.cast.CastMedia
import com.celsoazevedo.radiohz.playback.cast.CastPlayback
import com.celsoazevedo.radiohz.playback.cast.dlnaLog
import java.io.IOException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** The client's waits; tests shorten them. */
internal class DlnaTiming(
    /** How often the device is asked what it does: while something is changing, */
    val soon: Duration = 0.5.seconds,
    /** once it plays, */
    val playing: Duration = 1.seconds,
    /** when it has played for this long, */
    val steadyAfter: Duration = 30.seconds,
    /** which spares the battery, */
    val steady: Duration = 3.seconds,
    /** and otherwise. The volume and the address it plays are asked for this often. */
    val seldom: Duration = 5.seconds,
    /** How long the device has to answer a question, */
    val question: Duration = 5.seconds,
    /** and an order, which some answer only once they have the stream. */
    val order: Duration = 10.seconds,
    /** The waits before an order is given again to a device not ready for it. */
    val settle: List<Duration> = listOf(0.3.seconds, 0.6.seconds, 1.2.seconds, 2.4.seconds),
    /** How long the device has to stop, or to be quiet after a pause, before it is told again. */
    val quiet: Duration = 1.5.seconds,
    /** How long a device that has not begun to play may say that it is stopped, */
    val beginning: Duration = 5.seconds,
    /** and one that had begun to, or that played. */
    val stopped: Duration = 1.seconds,
    /** How long the device may connect or buffer. */
    val load: Duration = 30.seconds,
    /** A stream that played for less than this never really did. */
    val played: Duration = 3.seconds,
    /** How long after a device was out of reach its stream may still stop because of that. */
    val outage: Duration = 60.seconds,
    val firstWait: Duration = 1.seconds,
    val longestWait: Duration = 10.seconds,
    /** How long a device never reached is tried, one in standby included, */
    val connect: Duration = 30.seconds,
    /** one that stopped answering, */
    val giveUp: Duration = 120.seconds,
    /** and one that is to stop as the app leaves it. */
    val leave: Duration = 30.seconds,
)

/** Why [RendererClient.run] returned. */
internal enum class DlnaEnd {
    /** Asked to leave. */
    Left,

    /** Someone else gave the device something to play. */
    TakenOver,
    CouldNotConnect,
    ConnectionLost,
}

/**
 * Plays on one UPnP media renderer: [reach] finds it, or fails while it does not answer, and
 * returns the way to give it orders.
 *
 * [run] does the work until casting ends; the commands may be called from any thread. They only
 * note what is wanted, and [run] has the device do it, again after a lost connection, until it has:
 * so what was asked last holds. The device is asked what it does ("polled"), since for it to tell
 * the phone, the phone would have to listen for connections.
 *
 * UPnP never says why a device stopped, so [whyStopped] judges by what came before.
 */
internal class RendererClient(
    private val reach: suspend () -> RendererControl,
    private val sonos: Boolean,
    private val timing: DlnaTiming,
) {
    data class State(
        val link: CastLink = CastLink.Connecting,
        val playback: CastPlayback = CastPlayback.Idle,
        val volume: Float? = null,
        /** [listsPcmNotAac] of the device's list, once read. */
        val listsPcmNotAac: Boolean = false,
    )

    private sealed interface Order {
        data object None : Order

        data class Play(val media: CastMedia) : Order

        data object Pause : Order

        data object Stop : Order
    }

    /** What is wanted of the device. The numbers count the orders and the volumes asked for. */
    private data class Wanted(
        val order: Order = Order.None,
        val number: Int = 0,
        val volume: Float = 0f,
        val volumeNumber: Int = 0,
        val leave: Boolean = false,
    )

    /** A stream given to the device, and what it has done with it since. */
    private class Given(url: String) {
        /** When the device was last told to play it. */
        var told: TimeMark = mark()

        /** Since when it has played; null until it has. */
        var playing: TimeMark? = null

        /** Since when it connects or buffers, and says it is stopped; null when it does not. */
        var moving: TimeMark? = null
        var stopped: TimeMark? = null

        /** What it did when last asked, and before it was stopped. */
        var last: Transport? = null
        var beforeStop: Transport? = null

        /** Whether it has begun to do anything with the stream. */
        var begun = false

        /** Whether it was told a second time to play, having paused by itself. */
        var toldAgain = false

        /** Its end has been shown. */
        var over = false

        /** Whether someone there played it on after a pause here: it plays again as if asked to. */
        var playedOn = false

        /** Whether the device had an address when last asked: one started again has none. */
        var held = false

        /** The address, as the device writes it, which some change. */
        val names = mutableSetOf(url)
    }

    private val mutableState = MutableStateFlow(State())
    val state: StateFlow<State> = mutableState.asStateFlow()

    private val wanted = MutableStateFlow(Wanted())

    // What the device was told, which outlives a connection.
    private var given: Given? = null
    private var ordered = 0
    private var volumeOrdered = 0

    /** Since when the device should be quiet, after a pause or a stop; null once it was. */
    private var quietSince: TimeMark? = null

    /** How often giving it the order numbered [failing] has failed. */
    private var failures = 0
    private var failing = 0

    private var volumeFailures = 0

    /** When the device was last out of reach. */
    private var lost: TimeMark? = null

    private var control: RendererControl? = null
    private var formats: List<PlayableFormat>? = null
    private var volumeAsked: TimeMark? = null
    private var addressAsked: TimeMark? = null

    fun load(media: CastMedia) {
        wanted.update { it.copy(order = Order.Play(media), number = it.number + 1) }
        mutableState.update { it.copy(playback = CastPlayback.Loading) }
    }

    fun pause() = wanted.update {
        if (it.order !is Order.Play) it else it.copy(order = Order.Pause, number = it.number + 1)
    }

    fun stopMedia() {
        wanted.update {
            if (it.order == Order.None) it else it.copy(order = Order.Stop, number = it.number + 1)
        }
        mutableState.update { it.copy(playback = CastPlayback.Idle) }
    }

    fun setVolume(level: Float) {
        wanted.update { it.copy(volume = level, volumeNumber = it.volumeNumber + 1) }
        mutableState.update { if (it.volume == null) it else it.copy(volume = level) }
    }

    /** Stops what the app gave the device, unless someone has replaced it, and ends [run]. */
    fun leave() = wanted.update { it.copy(leave = true) }

    /** Plays on the device until that ends, and says why it did. */
    suspend fun run(): DlnaEnd = withContext(Dispatchers.IO) { follow() }

    private suspend fun follow(): DlnaEnd {
        var answered: TimeMark = mark()
        var leaving: TimeMark? = null
        var everReached = false
        var misses = 0
        var wait = timing.firstWait
        while (true) {
            val now = wanted.value
            if (now.leave && given == null) return DlnaEnd.Left
            if (now.leave && leaving == null) leaving = mark()
            val rest =
                try {
                    val device = control ?: connect()
                    everReached = true
                    // What was asked while the device was being reached takes the place of now's.
                    if (wanted.value != now) continue
                    if (now.leave) {
                        stopOurs(device, now)
                        return DlnaEnd.Left
                    }
                    if (!step(device, now)) return DlnaEnd.TakenOver
                    answered = mark()
                    misses = 0
                    wait = timing.firstWait
                    restAfterStep()
                } catch (e: IOException) {
                    dlnaLog("no answer: $e")
                    val limit = if (everReached) timing.giveUp else timing.connect
                    if (leaving != null && leaving.isOver(timing.leave)) return DlnaEnd.Left
                    if (leaving == null && answered.isOver(limit)) {
                        return if (everReached) DlnaEnd.ConnectionLost else DlnaEnd.CouldNotConnect
                    }
                    // One request in many fails with no reason; a second one is a lost device.
                    if (++misses == 1 && control != null) {
                        timing.soon
                    } else {
                        control = null
                        if (everReached) {
                            lost = mark()
                            mutableState.update { it.copy(link = CastLink.Reconnecting) }
                        }
                        wait.also { wait = (wait * 2).coerceAtMost(timing.longestWait) }
                    }
                }
            changedWithin(now, rest)
        }
    }

    private suspend fun connect(): RendererControl {
        val device = reach()
        device.status()
        dlnaLog("connected")
        control = device
        volumeAsked = null
        mutableState.update { it.copy(link = CastLink.Connected) }
        return device
    }

    /** How long to leave the device alone. */
    private fun restAfterStep(): Duration {
        val ours = given
        return when {
            quietSince != null -> timing.soon
            ours == null || ours.over || state.value.playback == CastPlayback.Paused ->
                timing.seldom
            ours.playing == null || ours.moving != null || ours.stopped != null -> timing.soon
            ours.playing.isOver(timing.steadyAfter) -> timing.steady
            else -> timing.playing
        }
    }

    /** Waits for [time], or until something else than [now] is wanted; true if it is. */
    private suspend fun changedWithin(now: Wanted, time: Duration): Boolean =
        withTimeoutOrNull(time) { wanted.first { it != now } } != null

    /**
     * Has the device do what is wanted [now], if it was not told yet, and looks at what it does.
     * False when someone else has given it something to play.
     */
    private suspend fun step(device: RendererControl, now: Wanted): Boolean {
        if (now.number != ordered) {
            try {
                carryOut(device, now)
            } catch (e: IOException) {
                // A device that answers, but breaks off at this order each time, cannot do it.
                if (failing != now.number) failures = 0
                failing = now.number
                if (++failures < MOST_FAILURES) throw e
                dlnaLog("order given up: $e")
                if (now.order is Order.Play) failed(device, now)
            }
            ordered = now.number
        }
        if (now.volumeNumber != volumeOrdered) sendVolume(device, now)
        if (wanted.value != now) return true
        if (!look(device, now)) return false
        if (volumeAsked.isOver(timing.seldom)) askVolume(device, now)
        return true
    }

    private suspend fun carryOut(device: RendererControl, now: Wanted) {
        when (val order = now.order) {
            Order.None -> Unit
            is Order.Play -> begin(device, now, order.media)
            Order.Pause -> {
                val ours = given ?: return show(now, CastPlayback.Paused)
                ours.playedOn = false
                if (someoneElses(device, ours)) return
                quietSince = mark()
                // Many devices cannot pause what has no end: they stop, and it is loaded again.
                val pausable = ours.playing != null && ours.moving == null && !ours.over
                if (!pausable || !accepts("pause") { device.pause() }) quiet(device)
            }
            Order.Stop -> {
                val ours = given ?: return
                ours.playedOn = false
                if (someoneElses(device, ours)) return
                quietSince = mark()
                quiet(device)
            }
        }
    }

    /** Whether to leave the device alone, for [look] to find it taken over. */
    private suspend fun someoneElses(device: RendererControl, ours: Given): Boolean {
        val taken = takenOver(device, ours, ours.last ?: Transport.Unknown)
        if (taken) addressAsked = null
        return taken
    }

    /** Stops the device; one that refuses has nothing to stop, or [look] tells it again. */
    private suspend fun quiet(device: RendererControl) {
        accepts("stop") { device.stop() }
    }

    /**
     * Whether the device does not refuse [act], the [order] as the debug log names it; one that
     * gives no answer in time may do it yet.
     */
    private suspend fun accepts(order: String, act: suspend () -> Unit): Boolean =
        try {
            act()
            true
        } catch (e: RefusedException) {
            dlnaLog("$order refused: ${errorForLog(e.error)}")
            false
        } catch (_: NoAnswerException) {
            dlnaLog("$order sent: no answer in time")
            true
        }

    /** Gives the device [media] in place of what it plays, trying each way to describe it. */
    private suspend fun begin(device: RendererControl, now: Wanted, media: CastMedia) {
        val before = device.status().transport
        quietSince = null
        val formats = formats ?: readFormats(device)
        // Some devices take no new address while they play, and some go on with the old one.
        if (!before.isStopped) {
            quiet(device)
            awaitStop(device, now)
        }
        for (offer in offersOf(media, formats, sonos)) {
            if (wanted.value.supersedes(now)) return
            val ours = Given(offer.url)
            given = ours
            dlnaLog("offered ${offer.url}")
            when (settled(now, "stream", stopFirst = device) { device.setAddress(offer) }) {
                Taken.No -> continue
                Taken.NotReady -> break
                Taken.Superseded -> return
                Taken.Yes -> Unit
            }
            when (settled(now, "play", playsAlready = device) { device.play() }) {
                Taken.No -> continue
                Taken.NotReady -> break
                Taken.Superseded -> return
                Taken.Yes -> {
                    ours.told = mark()
                    return
                }
            }
        }
        failed(device, now)
    }

    private suspend fun readFormats(device: RendererControl): List<PlayableFormat> =
        try {
            device.formats().also { read ->
                formats = read
                mutableState.update { it.copy(listsPcmNotAac = listsPcmNotAac(read)) }
            }
        } catch (e: IOException) {
            dlnaLog("no list of formats: $e")
            emptyList()
        }

    /** Waits a moment for the device to stop; whether it has. */
    private suspend fun awaitStop(device: RendererControl, now: Wanted): Boolean {
        val since = mark()
        while (!since.isOver(timing.quiet)) {
            if (device.status().transport.isStopped) return true
            if (changedWithin(now, timing.soon / 2)) return false
        }
        return false
    }

    private enum class Taken {
        Yes,

        /** Refused, but another way of describing the stream may do. */
        No,

        /** Refused for the state it is in, for as long as it was given to leave it. */
        NotReady,

        /** Something else is wanted by now. */
        Superseded,
    }

    /**
     * Gives an order, [what] in the debug log, again after each of the settling waits while the
     * device says that it is not ready for it: right after a new address many are not. Before
     * giving it again, [stopFirst] is stopped, which some need, and [playsAlready] is asked whether
     * it plays by itself, as some do once they have an address, and then refuse to be told.
     */
    private suspend fun settled(
        now: Wanted,
        what: String,
        stopFirst: RendererControl? = null,
        playsAlready: RendererControl? = null,
        order: suspend () -> Unit,
    ): Taken {
        for (wait in timing.settle + Duration.ZERO) {
            val refusal =
                try {
                    order()
                    return Taken.Yes
                } catch (_: NoAnswerException) {
                    // It may have it, and be busy with the stream: what it does will show.
                    return Taken.Yes
                } catch (e: RefusedException) {
                    e.error
                }
            dlnaLog("$what refused: ${errorForLog(refusal)}")
            if (refusal !in NOT_READY) return Taken.No
            val does = playsAlready?.status()?.transport
            if (does == Transport.Playing || does == Transport.Moving) return Taken.Yes
            if (wait == Duration.ZERO) break
            if (refusal != NOT_FOUND) stopFirst?.let { quiet(it) }
            changedWithin(now, wait)
            if (wanted.value.supersedes(now)) return Taken.Superseded
        }
        return Taken.NotReady
    }

    /** Whether this makes [now] pointless; another volume does not. */
    private fun Wanted.supersedes(now: Wanted) = number != now.number || leave

    /** The device could not play the stream: it is stopped, so that it does not start late. */
    private suspend fun failed(device: RendererControl, now: Wanted) {
        given?.over = true
        show(now, CastPlayback.Failed)
        try {
            quiet(device)
        } catch (e: IOException) {
            dlnaLog("stop failed: $e")
        }
    }

    /** Asks the device what it does with the stream, and shows it. False when taken over. */
    private suspend fun look(device: RendererControl, now: Wanted): Boolean {
        val status = device.status()
        val ours = given ?: return true
        val does = status.transport
        if (does != ours.last || addressAsked.isOver(timing.seldom)) {
            dlnaLog("device is $does${if (status.error) ", with an error" else ""}")
            if (takenOver(device, ours, does)) return false
        }
        if (does.isStopped && ours.last?.isStopped != true) ours.beforeStop = ours.last
        ours.last = does
        if (does != Transport.Moving) ours.moving = null
        if (!does.isStopped) ours.stopped = null
        if (now.order == Order.Pause && quietSince == null && does == Transport.Playing) {
            ours.playedOn = true
        }
        if (now.order is Order.Play || ours.playedOn) onPlay(device, now, ours, status)
        else onQuiet(device, now, does)
        return true
    }

    private suspend fun onPlay(
        device: RendererControl,
        now: Wanted,
        ours: Given,
        status: TransportStatus,
    ) {
        when (status.transport) {
            Transport.Playing -> {
                ours.begun = true
                ours.over = false
                if (ours.playing == null) ours.playing = mark()
                show(now, CastPlayback.Playing)
            }
            Transport.Moving -> {
                if (ours.over) return
                ours.begun = true
                val since = ours.moving ?: mark().also { ours.moving = it }
                if (!since.isOver(timing.load)) return show(now, CastPlayback.Loading)
                dlnaLog("loading for too long")
                if (ours.playing == null) return failed(device, now)
                quiet(device)
                ours.over = true
                show(now, CastPlayback.Ended)
            }
            Transport.Paused -> {
                if (ours.over) return
                if (ours.playing == null) {
                    // Some wait for a second Play after a new address.
                    if (!ours.told.isOver(timing.quiet)) return
                    if (!ours.toldAgain) {
                        ours.toldAgain = true
                        ours.told = mark()
                        accepts("play") { device.play() }
                        return
                    }
                }
                show(now, CastPlayback.Paused)
            }
            Transport.Stopped,
            Transport.Empty -> {
                if (ours.over) return
                val since = ours.stopped ?: mark().also { ours.stopped = it }
                val early = !ours.begun && !status.error
                if (!since.isOver(if (early) timing.beginning else timing.stopped)) return
                ours.over = true
                show(now, whyStopped(ours, status))
            }
            Transport.Unknown -> Unit
        }
    }

    /**
     * Why the device stopped playing [ours]:
     * - it never played it, or only for a moment: it cannot;
     * - it was buffering, or says that something went wrong, or was out of reach until a moment ago
     *   and still has the address: the stream dropped;
     * - otherwise someone there is done with it. A stream that ended by itself may look the same,
     *   and is then not tried again: the station must never come back by itself on a device that
     *   someone stopped, or switched to something else.
     */
    private fun whyStopped(ours: Given, status: TransportStatus): CastPlayback {
        val since = ours.playing
        return when {
            since == null || !since.isOver(timing.played) -> CastPlayback.Failed
            ours.beforeStop == Transport.Paused || status.transport == Transport.Empty ->
                CastPlayback.Idle
            status.error || ours.beforeStop == Transport.Moving -> CastPlayback.Ended
            ours.held && !lost.isOver(timing.outage) -> CastPlayback.Ended
            else -> CastPlayback.Idle
        }
    }

    /** After a pause or a stop: the device is quiet, or told again; then it may be played there. */
    private suspend fun onQuiet(device: RendererControl, now: Wanted, does: Transport) {
        val quiet = does != Transport.Playing && does != Transport.Moving
        val since = quietSince
        when {
            quiet -> {
                quietSince = null
                if (now.order == Order.Stop) given = null else show(now, CastPlayback.Paused)
            }
            since == null -> Unit
            since.isOver(timing.quiet) -> {
                quiet(device)
                quietSince = mark()
            }
        }
    }

    /**
     * Whether the device has another address by now than the one it was given. Some write it their
     * own way, or follow it to another, so what they say in the first moments of playing is taken
     * as the same; and what they say before is of the stream before.
     */
    private suspend fun takenOver(
        device: RendererControl,
        ours: Given,
        does: Transport,
    ): Boolean {
        addressAsked = mark()
        val address =
            try {
                device.address().replace("&amp;", "&")
            } catch (e: IOException) {
                dlnaLog("address not read: $e")
                ours.held = false
                return false
            }
        ours.held = address.isNotEmpty()
        val since = ours.playing
        return when {
            address.isEmpty() || address in ours.names -> false
            since == null && does != Transport.Playing -> false
            !ours.over && (since == null || !since.isOver(timing.seldom)) -> {
                ours.names += address
                false
            }
            else -> {
                dlnaLog("taken over")
                true
            }
        }
    }

    /** Stops what the app gave the device, unless it plays someone else's by now. */
    private suspend fun stopOurs(device: RendererControl, now: Wanted) {
        val ours = given ?: return
        if (takenOver(device, ours, device.status().transport)) return
        repeat(MOST_FAILURES) {
            quiet(device)
            if (awaitStop(device, now)) return
        }
    }

    private suspend fun sendVolume(device: RendererControl, now: Wanted) {
        try {
            accepts("volume") { device.setVolume(now.volume, before = volumeHeard) }
        } catch (e: IOException) {
            // As for an order: a device that breaks off at it each time cannot do it.
            if (++volumeFailures < MOST_FAILURES) throw e
        }
        volumeFailures = 0
        volumeOrdered = now.volumeNumber
        volumeHeard = now.volume
        // Asked for only later: some give the old one for a moment.
        volumeAsked = mark()
    }

    /** The volume the device had when last asked or told. */
    private var volumeHeard: Float? = null

    private suspend fun askVolume(device: RendererControl, now: Wanted) {
        volumeAsked = mark()
        val volume =
            try {
                device.volume()
            } catch (_: RefusedException) {
                null
            }
        volumeHeard = volume
        mutableState.update {
            if (wanted.value.volumeNumber != now.volumeNumber) it else it.copy(volume = volume)
        }
    }

    /** Shows [playback], unless something else has been asked for since [now]. */
    private fun show(now: Wanted, playback: CastPlayback) = mutableState.update {
        if (wanted.value.number != now.number) it else it.copy(playback = playback)
    }

    private companion object {
        /** "Transition not available", "transport is locked", and "resource not found". */
        val NOT_READY = setOf(701, 705, 716)
        const val NOT_FOUND = 716
        const val MOST_FAILURES = 3

        fun mark(): TimeMark = TimeSource.Monotonic.markNow()

        /** Whether [time] has passed since this; it has when this never was. */
        fun TimeMark?.isOver(time: Duration) = this == null || elapsedNow() >= time
    }
}
