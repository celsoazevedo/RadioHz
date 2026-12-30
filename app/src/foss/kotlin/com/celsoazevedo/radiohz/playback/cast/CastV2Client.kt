package com.celsoazevedo.radiohz.playback.cast

import java.io.IOException
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.channels.SendChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** Google's Default Media Receiver, the player every Cast device has. */
internal const val DEFAULT_RECEIVER = "CC1AD845"

internal const val NS_CONNECTION = "urn:x-cast:com.google.cast.tp.connection"
internal const val NS_HEARTBEAT = "urn:x-cast:com.google.cast.tp.heartbeat"
internal const val NS_RECEIVER = "urn:x-cast:com.google.cast.receiver"
internal const val NS_MEDIA = "urn:x-cast:com.google.cast.media"

/** The kinds of details a media's metadata can be, as the Cast protocol numbers them. */
private const val GENERIC = 0
private const val MUSIC_TRACK = 3

/** This app and the device itself, as each names itself in messages. */
internal const val SENDER = "sender-0"
internal const val RECEIVER = "receiver-0"

/**
 * A connection opened to a device, which [authentication] has prove itself over it. [plain] is the
 * socket that [socket] encrypts, if it does.
 */
internal class CastConnection(
    val socket: Socket,
    val authentication: CastAuthentication,
    private val plain: Socket = socket,
) {
    /**
     * Ends the connection, and any read or write that blocks on it. The plain socket goes first:
     * closing the encrypted one may wait for such a write.
     */
    fun close() {
        closeQuietly(plain)
        closeQuietly(socket)
    }
}

/** The client's waits; tests shorten them. */
internal class CastTiming(
    val heartbeat: Duration = 5.seconds,
    /** How long a device has to prove itself before it is used without a proof. */
    val authentication: Duration = 3.seconds,
    /** How long the device has to start its player, a television in standby included. */
    val launch: Duration = 30.seconds,
    /** How long the device has to answer a stream given to it. */
    val load: Duration = 30.seconds,
    val firstWait: Duration = 1.seconds,
    val longestWait: Duration = 10.seconds,
    /** How long a lost connection is tried again. */
    val giveUp: Duration = 120.seconds,
    /** How long the device has to answer a question that takes it no work. */
    val answer: Duration = 5.seconds,
    /** How long the device is tried after Leave, so that its player does not play on. */
    val leave: Duration = 30.seconds,
    /** How long what was said last may take to go out before the connection is closed. */
    val lastWords: Duration = 1.seconds,
)

/** Why [CastV2Client.run] returned. */
internal enum class CastEnd {
    /** Asked to leave. */
    Left,

    /** The device's player was closed there, or another app took the device over. */
    ClosedByDevice,

    /** Out of reach, or not a Cast device at all. */
    CouldNotConnect,
    ConnectionLost,
}

/**
 * The app's own client of the Cast protocol, version 2, for one device: it starts Google's Default
 * Media Receiver on it, gives it streams, and follows what it does. [connect] opens a TLS
 * connection to the device; its socket must time out a read after some heartbeats, which is how a
 * dead connection is noticed.
 *
 * Over each connection the device is first asked to prove that it is one ([CastAuthentication]). A
 * wrong proof ends casting; without any, the device is used, and [State.verified] is false, unless
 * it had proved itself before: then another machine may be in its place, and the connection is
 * tried again.
 *
 * Until it has proved itself, and even after, the other end may be anyone's machine: it is read no
 * faster than its messages are dealt with, and one that does not read what it is told holds nothing
 * up.
 *
 * [run] does the work until casting ends; the commands may be called from any thread and wait for
 * the connection. A lost connection is made again, and joins what the device still plays. Each
 * command counts as done only once the device has answered it: one written to a connection that
 * turns out dead is given again over the next, unless a later one took its place.
 *
 * Google documents the messages of the media namespace
 * (https://developers.google.com/cast/docs/media/messages); the rest follows what PyChromecast
 * (MIT) does, read for the protocol, not copied.
 */
@OptIn(ExperimentalCoroutinesApi::class) // select's onTimeout with a Duration.
internal class CastV2Client(
    private val connect: suspend () -> CastConnection,
    private val timing: CastTiming,
) {
    data class State(
        val link: CastLink = CastLink.Connecting,
        val playback: CastPlayback = CastPlayback.Idle,
        val volume: Float? = null,
        /** Whether the device proved to be a genuine Cast device; null until known. */
        val verified: Boolean? = null,
    )

    private sealed interface Command {
        data class Load(val media: CastMedia, val number: Int) : Command

        data object Pause : Command

        data class Stop(val number: Int) : Command

        data class Volume(val level: Float) : Command

        data object Leave : Command
    }

    /** A stream given to the device and not answered yet; [before] is the one before it. */
    private class Loading(
        val command: Command.Load,
        val request: Int,
        val before: Int?,
        /** The addresses of the streams given before it which it took the place of unanswered. */
        val unanswered: Set<String>,
    ) {
        val url = command.media.url

        /** Not wanted any more: the stream is stopped as soon as the device names it. */
        var unwanted = false
    }

    /** Pause, or else Stop, until the device has answered it. */
    private class Owed(val stop: Boolean) {
        /** The request that asks it on the present connection. */
        var request: Int? = null
    }

    private val mutableState = MutableStateFlow(State())
    val state: StateFlow<State> = mutableState.asStateFlow()

    private val commands = Channel<Command>(Channel.UNLIMITED)

    /** Counts what [load] and [stopMedia] asked, so that what the device says of before is old. */
    private val asked = AtomicInteger()

    /** The last of them that [run] has taken in. */
    private var taken = 0

    // What outlives a connection: the player started on the device, the stream it has, and what it
    // has yet to be told or to answer.
    private var sessionId: String? = null
    private var mediaSessionId: Int? = null
    private var toLoad: Command.Load? = null
    private var loading: Loading? = null
    private var owed: Owed? = null
    private var toSetVolume: Float? = null

    /** Once asked to leave: until when the device is tried, to close its player. */
    private var leaveBy: TimeSource.Monotonic.ValueTimeMark? = null
    private var requests = 0

    fun load(media: CastMedia) {
        val number = asked.incrementAndGet()
        mutableState.update { it.copy(playback = CastPlayback.Loading) }
        commands.trySend(Command.Load(media, number))
    }

    fun pause() {
        commands.trySend(Command.Pause)
    }

    fun stopMedia() {
        val number = asked.incrementAndGet()
        mutableState.update { it.copy(playback = CastPlayback.Idle) }
        commands.trySend(Command.Stop(number))
    }

    fun setVolume(level: Float) {
        mutableState.update { if (it.volume == null) it else it.copy(volume = level) }
        commands.trySend(Command.Volume(level))
    }

    /**
     * Closes the player on the device and ends [run]. A device out of reach is tried for a while,
     * and one still starting its player is waited for, so that neither plays on.
     */
    fun leave() {
        commands.trySend(Command.Leave)
    }

    /** Casts until it ends, and says why it did. */
    suspend fun run(): CastEnd = withContext(Dispatchers.IO) { cast() }

    private suspend fun cast(): CastEnd {
        var wait = timing.firstWait
        var lostAt = TimeSource.Monotonic.markNow()
        var everConnected = false
        while (true) {
            try {
                val connection = connect()
                castLog("connected")
                try {
                    return Link(connection).follow {
                        everConnected = true
                        wait = timing.firstWait
                    }
                } finally {
                    if (state.value.link == CastLink.Connected) {
                        lostAt = TimeSource.Monotonic.markNow()
                    }
                    connection.close()
                }
            } catch (e: IOException) {
                castLog("connection failed: $e")
            } catch (e: NotCastDevice) {
                castLog(
                    "not a genuine Cast device: ${e.message}${e.cause?.let { " ($it)" }.orEmpty()}",
                )
                return if (leaveBy == null) CastEnd.CouldNotConnect else CastEnd.Left
            }
            if (everConnected) mutableState.update { it.copy(link = CastLink.Reconnecting) }
            val limit = if (everConnected) timing.giveUp else timing.launch
            if (leaveBy == null && lostAt.elapsedNow() >= limit) {
                return if (everConnected) CastEnd.ConnectionLost else CastEnd.CouldNotConnect
            }
            if (takeCommandsFor(wait)) wait = timing.firstWait
            else wait = (wait * 2).coerceAtMost(timing.longestWait)
            if (leaveBy?.let { sessionId == null || it.hasPassedNow() } == true) return CastEnd.Left
        }
    }

    /** Waits for [wait], taking commands meanwhile; true at once when asked to leave. */
    private suspend fun takeCommandsFor(wait: Duration): Boolean {
        val until = TimeSource.Monotonic.markNow() + wait
        while (true) {
            val left = -until.elapsedNow()
            if (left <= Duration.ZERO) return false
            val command =
                select<Command?> {
                    commands.onReceive { it }
                    onTimeout(left) { null }
                } ?: return false
            take(command)
            if (command == Command.Leave) return true
        }
    }

    /** Takes [command] in, for [Link.tell] to pass on when the device can hear it. */
    private fun take(command: Command) {
        when (command) {
            Command.Leave -> leaveBy = leaveBy ?: (TimeSource.Monotonic.markNow() + timing.leave)
            is Command.Load -> {
                taken = command.number
                toLoad = command
                owed = null
            }
            is Command.Stop -> {
                taken = command.number
                stopWhatWasLoaded()
            }
            Command.Pause ->
                if (toLoad != null || loading?.unwanted == false) {
                    stopWhatWasLoaded()
                    show(CastPlayback.Idle)
                } else if (mediaSessionId != null && owed == null) {
                    owed = Owed(stop = false)
                }
            is Command.Volume -> toSetVolume = command.level
        }
    }

    private fun stopWhatWasLoaded() {
        toLoad = null
        loading?.unwanted = true
        if (owed?.stop != true) owed = Owed(stop = true)
    }

    /** Shows [playback], unless another stream or a stop has been asked for since. */
    private fun show(playback: CastPlayback) {
        mutableState.update {
            if (asked.get() != taken) it else it.copy(playback = playback)
        }
    }

    /** One connection to the device. */
    private inner class Link(private val connection: CastConnection) {
        private val socket = connection.socket
        private val authentication = connection.authentication

        /** What to say to the device, which [write] does: a write waits for a slow reader. */
        private val outgoing = Channel<CastMessage>(MOST_UNSAID)

        /** Whether the device has proved itself, or had its time to: nothing is asked before. */
        private var begun = false

        /** Where the player on the device is reached, once joined. */
        private var transport: String? = null
        private var launchRequest: Int? = null
        private var stopRequest: Int? = null
        private var firstStatus = true

        /** The volume last asked for on this connection, and the request that did. */
        private var volumeSent: Float? = null
        private var volumeRequest: Int? = null

        /** The request that asks a player joined again what it plays. */
        private var refresh: Int? = null

        /** When what the device was last asked, and must answer first, is late ([onLate]). */
        private var deadline: TimeSource.Monotonic.ValueTimeMark? = null

        suspend fun follow(onJoined: () -> Unit): CastEnd = coroutineScope {
            // Without room of its own: what is not dealt with yet waits at the device.
            val incoming = Channel<Result<CastMessage>>(Channel.RENDEZVOUS)
            val reader = launch { read(incoming) }
            val writer = launch { write(failed = incoming) }
            try {
                // An answer to one given over the last connection does not come any more.
                owed?.request = null
                send(
                    CastMessage(
                        SENDER,
                        RECEIVER,
                        NS_AUTHENTICATION,
                        text = "",
                        binary = authentication.challenge(),
                    ),
                )
                expectWithin(timing.authentication)
                val end = converse(incoming, onJoined)
                incoming.cancel()
                outgoing.close()
                withTimeoutOrNull(timing.lastWords) { writer.join() }
                end
            } finally {
                reader.cancel()
                writer.cancel()
                // Ends the read and the write that block, which a cancellation alone does not.
                connection.close()
            }
        }

        private fun begin() {
            begun = true
            send(RECEIVER, NS_CONNECTION) { put("type", "CONNECT") }
            request(RECEIVER, NS_RECEIVER) { put("type", "GET_STATUS") }
            expectWithin(if (leaveBy == null) timing.launch else timing.answer)
        }

        /** The device's proof, which is still of use when it comes late. */
        private fun onProof(answer: ByteArray?) {
            val proof = authentication.check(answer)
            castLog("the device's proof: $proof")
            if (proof == CastProof.None) mustNotHaveProvedItself()
            mutableState.update { it.copy(verified = proof == CastProof.Genuine) }
            if (!begun) begin()
        }

        /**
         * A device without a proof is not the one that gave a proof over an earlier connection. One
         * the app leaves is told to stop all the same, which tells it nothing.
         */
        private fun mustNotHaveProvedItself() {
            if (state.value.verified == true && leaveBy == null) {
                throw IOException("Not proved to be the same device")
            }
        }

        private suspend fun read(incoming: SendChannel<Result<CastMessage>>) =
            try {
                val input = socket.getInputStream().buffered()
                while (true) incoming.send(Result.success(input.readCastMessage()))
            } catch (e: IOException) {
                incoming.send(Result.failure(e))
            }

        private suspend fun write(failed: SendChannel<Result<CastMessage>>) =
            try {
                val output = socket.getOutputStream()
                for (message in outgoing) output.writeCastMessage(message)
            } catch (e: IOException) {
                failed.send(Result.failure(e))
            }

        private suspend fun converse(
            incoming: ReceiveChannel<Result<CastMessage>>,
            onJoined: () -> Unit,
        ): CastEnd {
            var nextPing = TimeSource.Monotonic.markNow() + timing.heartbeat
            while (true) {
                val untilDeadline = deadline?.let { -it.elapsedNow() } ?: Duration.INFINITE
                val untilPing = -nextPing.elapsedNow()
                if (untilPing <= Duration.ZERO) {
                    send(RECEIVER, NS_HEARTBEAT) { put("type", "PING") }
                    nextPing = TimeSource.Monotonic.markNow() + timing.heartbeat
                    continue
                }
                if (untilDeadline <= Duration.ZERO) {
                    onLate()
                    continue
                }
                val joinedBefore = transport != null
                val end =
                    select<CastEnd?> {
                        // Commands first: a device that never stops talking must not hide them.
                        commands.onReceive { onCommand(it) }
                        incoming.onReceive { onMessage(it.getOrThrow()) }
                        onTimeout(minOf(untilPing, untilDeadline)) { null }
                    }
                if (!joinedBefore && transport != null) onJoined()
                if (end != null) return end
            }
        }

        private fun expectWithin(time: Duration) {
            deadline = TimeSource.Monotonic.markNow() + time
        }

        private fun onLate() {
            val late = loading
            when {
                !begun -> {
                    castLog("the device does not prove itself")
                    mustNotHaveProvedItself()
                    mutableState.update { it.copy(verified = false) }
                    begin()
                }
                transport == null -> throw IOException("The device's player did not start")
                late == null || refresh != null || stopRequest != null ->
                    throw IOException("The device does not answer")
                else -> {
                    // Asking what it plays finds a stream that has started all the same, or the
                    // one before, neither of which is wanted now.
                    castLog("load failed: no answer in time")
                    if (!late.unwanted) show(CastPlayback.Failed)
                    stopWhatWasLoaded()
                    askWhatPlays()
                }
            }
        }

        private fun onCommand(command: Command): CastEnd? {
            take(command)
            if (leaveBy == null) {
                tell()
                return null
            }
            if (command != Command.Leave) return null
            val launching = launchRequest != null && sessionId == null
            return when {
                // The answer to LAUNCH names the player to close.
                launching -> null
                sessionId == null -> left()
                // The device's status, once asked for, has the player closed.
                !begun -> null
                else -> closePlayer()
            }
        }

        private fun closePlayer(): CastEnd? {
            stopRequest =
                request(RECEIVER, NS_RECEIVER) {
                    put("type", "STOP")
                    put("sessionId", sessionId)
                }
            expectWithin(timing.answer)
            return null
        }

        private fun left(): CastEnd {
            send(RECEIVER, NS_CONNECTION) { put("type", "CLOSE") }
            return CastEnd.Left
        }

        /** Tells the player what was asked for and it has not been told over this connection. */
        private fun tell() {
            if (transport == null) return
            toSetVolume?.takeIf { it != volumeSent }?.let(::sendVolume)
            toLoad?.let {
                return load(it)
            }
            // What there is to pause or stop is not known until these are answered.
            if (loading != null || refresh != null) return
            val command = owed?.takeIf { it.request == null } ?: return
            val id = mediaSessionId
            if (id == null) {
                owed = null
                return
            }
            command.request =
                mediaRequest(if (command.stop) "STOP" else "PAUSE") { put("mediaSessionId", id) }
        }

        private fun sendVolume(level: Float) {
            volumeSent = level
            volumeRequest =
                request(RECEIVER, NS_RECEIVER) {
                    put("type", "SET_VOLUME")
                    putJsonObject("volume") { put("level", level) }
                }
        }

        private fun onMessage(message: CastMessage): CastEnd? {
            if (message.namespace == NS_AUTHENTICATION) {
                onProof(message.binary)
                return null
            }
            if (!begun && message.namespace != NS_HEARTBEAT) return null
            val payload =
                try {
                    Json.parseToJsonElement(message.text) as? JsonObject ?: return null
                } catch (_: IllegalArgumentException) {
                    return null
                }
            val type = payload.text("type")
            if (message.namespace != NS_HEARTBEAT) castLog("received ${said(type, payload)}")
            when (message.namespace) {
                NS_HEARTBEAT ->
                    if (type == "PING") {
                        send(message.source, NS_HEARTBEAT) { put("type", "PONG") }
                    }
                NS_CONNECTION ->
                    if (type == "CLOSE") {
                        if (message.source == transport) {
                            onPlayerClosed()
                        } else if (message.source == RECEIVER) {
                            throw IOException("The device closed the connection")
                        }
                    }
                NS_RECEIVER ->
                    when (type) {
                        "RECEIVER_STATUS" -> return onReceiverStatus(payload)
                        "LAUNCH_ERROR" -> throw IOException("The device's player did not start")
                    }
                NS_MEDIA -> if (message.source == transport) onMedia(type, payload)
            }
            return null
        }

        /**
         * A message for the debug log: only what the client reads of it, and that in words of the
         * protocol. The device tells everyone what it shows, whatever app shows it, which is
         * nothing for the log to keep.
         */
        private fun said(type: String?, payload: JsonObject): String {
            val status = payload["status"]
            val fields =
                when (type) {
                    "RECEIVER_STATUS" -> {
                        val apps = (status as? JsonObject)?.get("applications") as? JsonArray
                        val volume = (status as? JsonObject)?.get("volume") as? JsonObject
                        val level = (volume?.get("level") as? JsonPrimitive)?.floatOrNull
                        listOf("volume ${level ?: "not known"}") +
                            apps.orEmpty().filterIsInstance<JsonObject>().map {
                                when {
                                    it.text("appId") != DEFAULT_RECEIVER -> "another app"
                                    it.text("sessionId") != sessionId -> "a player"
                                    else -> "our player"
                                }
                            }
                    }
                    "MEDIA_STATUS" ->
                        (status as? JsonArray).orEmpty().filterIsInstance<JsonObject>().map {
                            val idle = it.text("idleReason")?.let { why -> " ${word(why)}" }
                            // How far into the stream: one that moves on has played.
                            val at = it.seconds("currentTime")?.let { time -> " at $time s" }
                            "stream ${it.number("mediaSessionId") ?: "not known"} " +
                                word(it.text("playerState")) +
                                idle.orEmpty() +
                                at.orEmpty()
                        }
                    else -> emptyList()
                }
            val answers = payload.number("requestId")?.let { " to request $it" }.orEmpty()
            return (listOf(word(type) + answers) + fields).joinToString().take(LOGGED)
        }

        /** [said] by the device, if it is one of the protocol's words that the client knows. */
        private fun word(said: String?) = if (said in WORDS) said else "something else"

        /**
         * The player may have closed, or only this connection to it: the device's status says
         * which.
         */
        private fun onPlayerClosed() {
            transport = null
            firstStatus = true
            refresh = null
            owed?.request = null
            request(RECEIVER, NS_RECEIVER) { put("type", "GET_STATUS") }
            expectWithin(timing.answer)
        }

        private fun onReceiverStatus(payload: JsonObject): CastEnd? {
            val status = payload["status"] as? JsonObject ?: return null
            (status["volume"] as? JsonObject)?.let { onVolume(payload.number("requestId"), it) }
            val player =
                (status["applications"] as? JsonArray)?.filterIsInstance<JsonObject>()?.find {
                    it.text("appId") == DEFAULT_RECEIVER
                }
            val running = player?.text("sessionId")
            val first = firstStatus
            firstStatus = false
            // The answer to LAUNCH; a status before it may be of a player already closing.
            val launched =
                launchRequest != null &&
                    running != null &&
                    payload.number("requestId").let { it == launchRequest || it == 0 }
            if (leaveBy != null) {
                if (sessionId == null && launched) sessionId = running
                return when {
                    sessionId == null -> null
                    running != sessionId -> left()
                    stopRequest == null -> closePlayer()
                    else -> null
                }
            }
            when {
                transport != null -> if (running != sessionId) return CastEnd.ClosedByDevice
                // A connection made again joins the player it had, and never starts another: the
                // device may be someone else's by now.
                sessionId != null ->
                    if (player != null && running == sessionId) join(player, again = true)
                    else return CastEnd.ClosedByDevice
                first -> {
                    launchRequest =
                        request(RECEIVER, NS_RECEIVER) {
                            put("type", "LAUNCH")
                            put("appId", DEFAULT_RECEIVER)
                        }
                    expectWithin(timing.launch)
                }
                player != null && launched -> join(player, again = false)
            }
            return null
        }

        private fun join(player: JsonObject, again: Boolean) {
            val address = player.text("transportId") ?: return
            transport = address
            sessionId = player.text("sessionId")
            deadline = null
            castLog("joined the player")
            send(address, NS_CONNECTION) { put("type", "CONNECT") }
            mutableState.update { it.copy(link = CastLink.Connected) }
            if (again && toLoad == null && (loading != null || mediaSessionId != null)) {
                askWhatPlays()
            }
            tell()
        }

        private fun askWhatPlays() {
            refresh = mediaRequest("GET_STATUS")
            expectWithin(timing.answer)
        }

        private fun onVolume(request: Int?, volume: JsonObject) {
            if (volume.text("controlType") == "fixed") {
                toSetVolume = null
                mutableState.update { it.copy(volume = null) }
                return
            }
            val level =
                (volume["level"] as? JsonPrimitive)
                    ?.floatOrNull
                    ?.takeIf { it.isFinite() }
                    ?.coerceIn(0f, 1f) ?: return
            if (toSetVolume != null) {
                // Until the last volume asked for is answered, the device tells of ones before it.
                if (request != volumeRequest || toSetVolume != volumeSent) return
                toSetVolume = null
            }
            mutableState.update { it.copy(volume = level) }
        }

        private fun load(command: Command.Load) {
            val replaced = loading
            toLoad = null
            refresh = null
            val media = command.media
            val request =
                mediaRequest("LOAD") {
                    put("sessionId", sessionId)
                    put("autoplay", true)
                    putJsonObject("media") {
                        put("contentId", media.url)
                        put("contentType", media.contentType)
                        put("streamType", "LIVE")
                        media.hlsSegments?.let { put("hlsSegmentFormat", it.castName()) }
                        // HLS told apart as audio, with a music track's details, whose line
                        // under the title is its artist ([CastMedia.audioToldApart]).
                        val audio = media.audioToldApart
                        if (audio) put("mediaCategory", "AUDIO")
                        putJsonObject("metadata") {
                            put("metadataType", if (audio) MUSIC_TRACK else GENERIC)
                            put("title", media.title)
                            media.subtitle?.let {
                                put("subtitle", it)
                                if (audio) put("artist", it)
                            }
                            media.imageUrl?.let { image ->
                                putJsonArray("images") { addJsonObject { put("url", image) } }
                            }
                        }
                    }
                }
            loading =
                Loading(
                    command,
                    request,
                    before = replaced?.before ?: mediaSessionId,
                    unanswered = replaced?.let { it.unanswered + it.url }.orEmpty(),
                )
            mediaSessionId = null
            expectWithin(timing.load)
        }

        private fun onMedia(type: String?, payload: JsonObject) {
            val request = payload.number("requestId")
            when (type) {
                "MEDIA_STATUS" -> onMediaStatus(request, payload)
                "LOAD_FAILED",
                "LOAD_CANCELLED",
                "INVALID_REQUEST",
                "INVALID_PLAYER_STATE",
                "ERROR" ->
                    if (request != null) {
                        if (request == loading?.request) onLoadRefused(type)
                        else if (request == owed?.request) onOwedRefused()
                    }
            }
        }

        private fun onLoadRefused(why: String) {
            val refused = loading ?: return
            castLog("load failed: $why")
            loading = null
            deadline = null
            if (refused.unwanted) return tell()
            show(CastPlayback.Failed)
        }

        /**
         * The device has nothing to stop, or will not pause: then it is stopped, or it would play
         * on unnoticed.
         */
        private fun onOwedRefused() {
            val pausing = owed?.stop == false
            onOwedDone()
            if (!pausing) return
            stopWhatWasLoaded()
            show(CastPlayback.Idle)
            tell()
        }

        /** The device has paused or stopped, or has nothing to pause or stop. */
        private fun onOwedDone() {
            if (owed?.stop == true) mediaSessionId = null
            owed = null
        }

        private fun onMediaStatus(request: Int?, payload: JsonObject) {
            val entries =
                (payload["status"] as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty()
            if (refresh != null) {
                if (request == refresh) onWhatPlays(entries)
                return
            }
            val given = loading
            if (given != null) {
                // The answer to LOAD, or the status sent to everyone as the new stream starts,
                // whichever comes first; a status of the stream before is old. One of a stream
                // before at the same address looks the same, so then only the answer will do.
                val entry =
                    if (request == given.request) entries.firstOrNull()
                    else if (given.url in given.unanswered) null
                    else entries.find { it.isOf(given) }
                return onLoaded(given, entry ?: return)
            }
            val entry = entries.find { it.number("mediaSessionId") == mediaSessionId }
            val command = owed
            if (command != null && request != null && request == command.request) {
                onOwedDone()
                if (command.stop) return
            }
            // What a stream does while it is being stopped is not of interest.
            if (entry != null && owed?.stop != true) playbackOf(entry)?.let(::show)
        }

        private fun onLoaded(given: Loading, entry: JsonObject) {
            mediaSessionId = entry.number("mediaSessionId")
            loading = null
            deadline = null
            if (given.unwanted) tell() else playbackOf(entry)?.let(::show)
        }

        /** What a player joined again plays, in [entries]; none when it plays nothing. */
        private fun onWhatPlays(entries: List<JsonObject>) {
            refresh = null
            deadline = null
            val given = loading
            if (given != null) {
                entries
                    .find { it.isOf(given) }
                    ?.let {
                        return onLoaded(given, it)
                    }
                // The device never had it, and plays the stream before, if anything.
                loading = null
                mediaSessionId = given.before
                if (!given.unwanted) return load(given.command)
            }
            val entry = entries.find { it.number("mediaSessionId") == mediaSessionId }
            if (entry == null) {
                // What it played ended while it was out of reach.
                val stopped = owed?.stop == true
                mediaSessionId = null
                owed = null
                if (!stopped && state.value.playback != CastPlayback.Idle) show(CastPlayback.Ended)
                return
            }
            if (owed == null) playbackOf(entry)?.let(::show) else tell()
        }

        /** Whether this is the status of the stream [loading] as it starts or plays. */
        private fun JsonObject.isOf(loading: Loading): Boolean {
            val url = (this["media"] as? JsonObject)?.text("contentId")
            return url == loading.url &&
                number("mediaSessionId") != loading.before &&
                text("idleReason") == null
        }

        private fun mediaRequest(type: String, more: JsonObjectBuilder.() -> Unit = {}): Int {
            val to = transport ?: throw IOException("The device's player is gone")
            return request(to, NS_MEDIA) {
                put("type", type)
                more()
            }
        }

        private fun request(
            to: String,
            namespace: String,
            build: JsonObjectBuilder.() -> Unit,
        ): Int {
            val id = ++requests
            send(to, namespace) {
                build()
                put("requestId", id)
            }
            return id
        }

        private fun send(to: String, namespace: String, build: JsonObjectBuilder.() -> Unit) {
            val message = buildJsonObject(build)
            // The session's ID is the device's own text.
            if (namespace != NS_HEARTBEAT) {
                castLog("sent ${JsonObject(message - "sessionId").toString().take(LOGGED)}")
            }
            send(CastMessage(SENDER, to, namespace, message.toString()))
        }

        private fun send(message: CastMessage) {
            if (outgoing.trySend(message).isFailure) throw IOException("The device does not read")
        }
    }

    private companion object {
        const val LOGGED = 700

        /** The words of the device's messages that the debug log keeps. */
        val WORDS =
            setOf(
                "CLOSE",
                "RECEIVER_STATUS",
                "LAUNCH_ERROR",
                "MEDIA_STATUS",
                "LOAD_FAILED",
                "LOAD_CANCELLED",
                "INVALID_REQUEST",
                "INVALID_PLAYER_STATE",
                "ERROR",
                "PLAYING",
                "PAUSED",
                "BUFFERING",
                "LOADING",
                "IDLE",
                "CANCELLED",
                "INTERRUPTED",
                "FINISHED",
            )
    }
}

/** Messages that may wait to go out. A device that reads leaves none waiting for long. */
internal const val MOST_UNSAID = 64

/**
 * The name of these HLS segments in LOAD
 * (https://developers.google.com/cast/docs/reference/web_receiver/cast.framework.messages#.HlsSegmentFormat).
 */
private fun HlsSegments.castName() =
    when (this) {
        HlsSegments.Aac -> "aac"
        HlsSegments.Mp3 -> "mp3"
        HlsSegments.MpegTs -> "ts"
        HlsSegments.Fmp4 -> "fmp4"
    }

/** What the player on the device does, or null when it says nothing the app shows. */
internal fun playbackOf(status: JsonObject): CastPlayback? =
    when (status.text("playerState")) {
        "PLAYING" -> CastPlayback.Playing
        "PAUSED" -> CastPlayback.Paused
        "BUFFERING",
        "LOADING" -> CastPlayback.Loading
        "IDLE" ->
            when (status.text("idleReason")) {
                // Stopped, or replaced by what someone else gave the device: the client's own next
                // stream has a number of its own by then, and this one's is no longer read.
                "CANCELLED",
                "INTERRUPTED" -> CastPlayback.Idle
                "FINISHED" -> CastPlayback.Ended
                "ERROR" -> CastPlayback.Failed
                // Idle before it has started.
                else -> null
            }
        else -> null
    }

private fun JsonObject.text(name: String): String? = (this[name] as? JsonPrimitive)?.contentOrNull

private fun JsonObject.number(name: String): Int? = (this[name] as? JsonPrimitive)?.intOrNull

/** A time in seconds, whole, where [name] is a number. */
private fun JsonObject.seconds(name: String): Long? =
    (this[name] as? JsonPrimitive)?.doubleOrNull?.toLong()

private fun closeQuietly(socket: Socket) {
    try {
        socket.close()
    } catch (_: IOException) {
        // It is closed either way.
    }
}
