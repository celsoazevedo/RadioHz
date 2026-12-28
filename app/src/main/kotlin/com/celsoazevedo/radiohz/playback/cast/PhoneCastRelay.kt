package com.celsoazevedo.radiohz.playback.cast

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.MediaSource
import com.celsoazevedo.radiohz.data.DebugLog
import com.celsoazevedo.radiohz.data.model.CastFormat
import com.celsoazevedo.radiohz.data.model.ConvertedFormat
import com.celsoazevedo.radiohz.playback.recording.Capture
import com.celsoazevedo.radiohz.playback.recording.CapturingMediaSource
import com.celsoazevedo.radiohz.playback.recording.Codecs
import com.celsoazevedo.radiohz.playback.recording.Conversion
import com.celsoazevedo.radiohz.playback.recording.FrameWriter
import com.celsoazevedo.radiohz.playback.recording.PcmForm
import com.celsoazevedo.radiohz.playback.recording.StreamWriter
import com.celsoazevedo.radiohz.playback.recording.recorded
import com.celsoazevedo.radiohz.playback.recording.sameStream
import java.io.IOException
import java.net.InetAddress
import java.nio.ByteBuffer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * The relay (see [CastRelay]). While started, each frame the player reads is copied on its playback
 * thread, which waits for nothing; a thread of the relay's converts them ([RelayConverter]) into
 * the sound it holds ([RelayStream]); and others serve that to the device ([RelayServer], which
 * says why listening on the local network is safe).
 *
 * The sound is taken as the player reads it, not as it plays. Media3 reads frames again after a
 * reset, up to a minute of them as it starts or stops offloading: those are told by their times and
 * left out. Times start again at each new connection to the station, so all that follows one is
 * taken: the device hears a gap while there is nothing to read, and then the station again.
 *
 * It ends by itself when the station cannot be converted, and when one sent as it is changes its
 * format, which a stream of it cannot follow, and says which ([ended]): the device then finds the
 * stream ended, and nothing at the address after.
 *
 * Finished ([finish]), as at the end of a saved recording, it sends what is left and then ends the
 * stream, so that the device plays to the end.
 *
 * [start], [finish] and [stop] are called on the main thread.
 *
 * @param addressFor the phone's address that a device can reach.
 * @param writerFor the conversion of a format to another, or to uncompressed audio.
 * @param readCodecs reads what the phone's codecs offer.
 */
@OptIn(UnstableApi::class)
internal class PhoneCastRelay(
    private val addressFor: (InetAddress) -> PhoneAddress?,
    private val writerFor: (Format, Conversion) -> StreamWriter,
    readCodecs: () -> Codecs,
) : CastRelay {
    /** With what the phone has. */
    constructor(
        context: Context,
    ) : this({ relayAddress(context, it) }, ::relayWriter, Codecs::ofPhone)

    private class Session(
        private val stream: RelayStream,
        val converter: RelayConverter,
        val server: RelayServer,
        /** The connection it takes nothing of, if any. */
        val leavesOut: Any?,
        private val choose: (Format) -> RelayOutput,
    ) {
        var output: RelayOutput? = null
            private set

        /** The format of the station as it is sent, where it is not converted. */
        var copied: Format? = null

        /** What is sent, chosen for the station's [format] the first time and then kept. */
        fun outputFor(format: Format): RelayOutput =
            output
                ?: choose(format).also {
                    output = it
                    stream.output = it
                    if (!it.converted) copied = format
                    DebugLog.add("relay: sending $it")
                }

        fun close() {
            converter.close()
            server.close()
        }
    }

    /** Read once, off the main thread, as it is slow the first time in a process. */
    private val encoders by lazy { readCodecs().encoders }

    /** Guards what follows. */
    private val lock = Any()
    private var session: Session? = null

    /** Counts what [start] and [stop] asked, so that a start still under way ends at the next. */
    private var asked = 0

    /** The connection to the station, and the format of its frames, followed while stopped too. */
    private var period: Any? = null
    private var format: Format? = null

    /** The time of the newest frame taken of this connection, or [C.TIME_UNSET]. */
    private var newestUs = C.TIME_UNSET

    /** Whether frames are read again since a reset, until one comes after [newestUs]. */
    private var readingAgain = false

    /** What [capture] tells of the station; tests tell it themselves. */
    internal val capture =
        object : Capture {
            override fun periodCreated(period: Any) =
                synchronized(lock) {
                    this@PhoneCastRelay.period = period
                    format = null
                    newestUs = C.TIME_UNSET
                }

            override fun periodReleased(period: Any) =
                from(period) { this@PhoneCastRelay.period = null }

            override fun format(period: Any, format: Format) =
                from(period) {
                    this@PhoneCastRelay.format = format
                    taking()?.let(::choose)
                }

            override fun frame(period: Any, timeUs: Long, buffer: ByteBuffer, from: Int, to: Int) =
                from(period) { take(timeUs, buffer, from, to) }

            override fun reset(period: Any, positionUs: Long) = from(period) { readingAgain = true }

            override fun restart(period: Any) = from(period) { newestUs = C.TIME_UNSET }

            /** Does [work] unless [period] is a connection before the one now. */
            private inline fun from(period: Any, work: () -> Unit) =
                synchronized(lock) { if (this@PhoneCastRelay.period === period) work() }
        }

    override fun capture(source: MediaSource): MediaSource = CapturingMediaSource(source, capture)

    override suspend fun start(
        device: InetAddress,
        sound: CastSound,
        refused: Set<RelayOutput>,
        pcm: PcmForm,
        anew: Boolean,
    ): String? {
        val number = synchronized(lock) { end() }
        return try {
            withContext(Dispatchers.IO) { open(device, sound, refused, pcm, anew, number) }
        } catch (e: CancellationException) {
            // Nobody was given the address.
            synchronized(lock) { if (asked == number) end() }
            throw e
        }
    }

    private val mutableOutput = MutableStateFlow<RelayOutput?>(null)
    override val output: StateFlow<RelayOutput?> = mutableOutput.asStateFlow()

    private val mutableEnded = MutableStateFlow<RelayEnd?>(null)
    override val ended: StateFlow<RelayEnd?> = mutableEnded.asStateFlow()

    /** Chooses what [session] sends, once the station's format is known. Under the lock. */
    private fun choose(session: Session) {
        val format = format ?: return
        mutableOutput.value = session.outputFor(format)
    }

    private val mutableReached = MutableStateFlow(false)
    override val reached: StateFlow<Boolean> = mutableReached.asStateFlow()

    private val mutableFetched = MutableStateFlow(false)
    override val fetched: StateFlow<Boolean> = mutableFetched.asStateFlow()

    override fun picture(jpeg: ByteArray): String? =
        synchronized(lock) { session?.server?.picture(jpeg) }

    override fun finish() {
        synchronized(lock) { session?.converter?.finish() }
    }

    override fun stop() {
        synchronized(lock) { end() }
    }

    /**
     * Ends the stream, if there is one, and returns the number of this ask; [why], where it ends by
     * itself. Under the lock.
     */
    private fun end(why: RelayEnd.Why? = null): Int {
        mutableEnded.value = why?.let { RelayEnd(it, session?.output) }
        session?.close()
        session = null
        mutableOutput.value = null
        mutableReached.value = false
        mutableFetched.value = false
        return ++asked
    }

    /** Opens the stream asked for as [number], unless something else was asked since. */
    private fun open(
        device: InetAddress,
        sound: CastSound,
        refused: Set<RelayOutput>,
        pcm: PcmForm,
        anew: Boolean,
        number: Int,
    ): String? {
        val encoders = encoders
        if (ConvertedFormat.Aac !in encoders) {
            DebugLog.add("relay: no AAC encoder")
            return null
        }
        val phone =
            addressFor(device)
                ?: return null.also { DebugLog.add("relay: no address on the device's network") }
        val stream = RelayStream()
        val server =
            try {
                // The device's own network, and the device itself where it is on another.
                RelayServer(
                    phone.address,
                    stream,
                    given = phone.given,
                    onAsked = { sent ->
                        synchronized(lock) {
                            if (asked == number) {
                                mutableReached.value = true
                                if (sent) mutableFetched.value = true
                            }
                        }
                    },
                ) {
                    phone.reaches(it) || it == device
                }
            } catch (e: IOException) {
                DebugLog.add("relay: cannot listen: ${e.javaClass.simpleName}")
                return null
            }
        val converter =
            RelayConverter(stream, { writer(it, stream.output, sound) }) {
                synchronized(lock) {
                    if (asked == number) end(RelayEnd.Why.ConversionFailed)
                }
            }
        fun opened(leavesOut: Any?) =
            Session(stream, converter, server, leavesOut) {
                relayOutput(sound.format, it, encoders, refused, pcm)
            }
        synchronized(lock) {
            if (asked == number) {
                session = opened(leavesOut = period.takeIf { anew })
                newestUs = C.TIME_UNSET
                // What it sends is chosen from the next format or frame read, never from a format
                // read before: that may be of the connection before, still open.
                return server.url
            }
        }
        opened(leavesOut = null).close()
        return null
    }

    /** The session, unless it takes nothing of the connection now. Under the lock. */
    private fun taking(): Session? = session?.takeUnless {
        it.leavesOut != null && it.leavesOut === period
    }

    /** Takes one frame of the station's, unless it was taken before. Under the lock. */
    private fun take(timeUs: Long, buffer: ByteBuffer, from: Int, to: Int) {
        val session = taking() ?: return
        val format = format ?: return
        if (newestUs != C.TIME_UNSET && (timeUs < newestUs || timeUs == newestUs && readingAgain)) {
            return
        }
        newestUs = timeUs
        readingAgain = false
        choose(session)
        session.copied?.let {
            if (it !== format && !sameStream(it, format)) {
                DebugLog.add("relay: the station's format changed")
                end(RelayEnd.Why.FormatChanged)
                return
            }
        }
        val frame = ByteArray(to - from)
        buffer.duplicate().apply { position(from) }.get(frame)
        session.converter.add(frame, format)
    }

    /** The writer that makes [output] of the station's [format]. */
    private fun writer(format: Format, output: RelayOutput, sound: CastSound): StreamWriter =
        when (output) {
            is RelayOutput.Pcm -> writerFor(format, Conversion.Pcm(output.sampleRate, output.form))
            is RelayOutput.Encoded if !output.converted ->
                checkNotNull(FrameWriter.forFormat(format))
            is RelayOutput.Encoded -> {
                val target = ConvertedFormat.entries.first { it.recorded == output.format }
                val encoder = checkNotNull(encoders[target])
                writerFor(format, Conversion.Encoded(target, encoder, sound.bitrateOf(target)))
            }
        }
}

/**
 * What a station of [format] is sent as when [wanted] is: itself, if a stream can hold it and it
 * need not be converted, or the format wanted, if the phone has one of the [encoders] for it;
 * [RelayOutput.Safe] where neither can be, or the device [refused] it; and uncompressed audio, laid
 * out as [pcm], where the device refused that too.
 */
@OptIn(UnstableApi::class)
internal fun relayOutput(
    wanted: CastFormat,
    format: Format,
    encoders: Map<ConvertedFormat, String>,
    refused: Set<RelayOutput>,
    pcm: PcmForm = PcmForm.Wav,
): RelayOutput {
    val target = wanted.converted
    val output =
        if (target == null) {
            FrameWriter.forFormat(format)?.let { RelayOutput.Encoded(it.format, converted = false) }
        } else {
            RelayOutput.Encoded(target.recorded, converted = true).takeIf { target in encoders }
        }
    return listOfNotNull(output, RelayOutput.Safe).firstOrNull { it !in refused }
        ?: RelayOutput.Pcm(pcm, pcmRate(format.sampleRate))
}
