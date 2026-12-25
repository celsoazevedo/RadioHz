package com.celsoazevedo.radiohz.playback.cast

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.MediaSource
import com.celsoazevedo.radiohz.data.model.ConvertedFormat
import com.celsoazevedo.radiohz.playback.recording.Capture
import com.celsoazevedo.radiohz.playback.recording.CapturingMediaSource
import com.celsoazevedo.radiohz.playback.recording.Codecs
import com.celsoazevedo.radiohz.playback.recording.FrameWriter
import java.io.IOException
import java.net.InetAddress
import java.nio.ByteBuffer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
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
 * It ends by itself when the station cannot be converted: the device then finds the stream ended,
 * and nothing at the address after.
 *
 * [start] and [stop] are called on the main thread.
 *
 * @param addressFor the phone's address that a device can reach.
 * @param writerFor the conversion of a format to AAC by the encoder named.
 * @param readCodecs reads what the phone's codecs offer.
 */
@OptIn(UnstableApi::class)
internal class PhoneCastRelay(
    private val addressFor: (InetAddress) -> PhoneAddress?,
    private val writerFor: (Format, String) -> FrameWriter,
    readCodecs: () -> Codecs,
) : CastRelay {
    /** With what the phone has. */
    constructor(
        context: Context,
    ) : this({ relayAddress(context, it) }, ::relayWriter, Codecs::ofPhone)

    private class Session(val converter: RelayConverter, val server: RelayServer) {
        fun close() {
            converter.close()
            server.close()
        }
    }

    /** Read once, off the main thread, as it is slow the first time in a process. */
    private val encoder by lazy { readCodecs().encoders[ConvertedFormat.Aac] }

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
                from(period) { this@PhoneCastRelay.format = format }

            override fun frame(period: Any, timeUs: Long, buffer: ByteBuffer, from: Int, to: Int) =
                from(period) { take(timeUs, buffer, from, to) }

            override fun reset(period: Any, positionUs: Long) = from(period) { readingAgain = true }

            override fun restart(period: Any) = from(period) { newestUs = C.TIME_UNSET }

            /** Does [work] unless [period] is a connection before the one now. */
            private inline fun from(period: Any, work: () -> Unit) =
                synchronized(lock) { if (this@PhoneCastRelay.period === period) work() }
        }

    override fun capture(source: MediaSource): MediaSource = CapturingMediaSource(source, capture)

    override suspend fun start(device: InetAddress): String? {
        val number = synchronized(lock) { end() }
        return try {
            withContext(Dispatchers.IO) { open(device, number) }
        } catch (e: CancellationException) {
            // Nobody was given the address.
            synchronized(lock) { if (asked == number) end() }
            throw e
        }
    }

    override fun picture(jpeg: ByteArray): String? =
        synchronized(lock) { session?.server?.picture(jpeg) }

    override fun stop() {
        synchronized(lock) { end() }
    }

    /** Ends the stream, if there is one, and returns the number of this ask. Under the lock. */
    private fun end(): Int {
        session?.close()
        session = null
        return ++asked
    }

    /** Opens the stream asked for as [number], unless something else was asked since. */
    private fun open(device: InetAddress, number: Int): String? {
        val encoder = encoder ?: return null.also { CastLog.add("relay: no AAC encoder") }
        val phone =
            addressFor(device)
                ?: return null.also { CastLog.add("relay: no address on the device's network") }
        val stream = RelayStream()
        val server =
            try {
                // The device's own network, and the device itself where it is on another.
                RelayServer(phone.address, stream) { phone.reaches(it) || it == device }
            } catch (e: IOException) {
                CastLog.add("relay: cannot listen: ${e.javaClass.simpleName}")
                return null
            }
        val converter =
            RelayConverter(stream, { writerFor(it, encoder) }) {
                synchronized(lock) { if (asked == number) end() }
            }
        val opened = Session(converter, server)
        synchronized(lock) {
            if (asked == number) {
                session = opened
                newestUs = C.TIME_UNSET
                return server.url
            }
        }
        opened.close()
        return null
    }

    /** Takes one frame of the station's, unless it was taken before. Under the lock. */
    private fun take(timeUs: Long, buffer: ByteBuffer, from: Int, to: Int) {
        val converter = session?.converter ?: return
        val format = format ?: return
        if (newestUs != C.TIME_UNSET && (timeUs < newestUs || timeUs == newestUs && readingAgain)) {
            return
        }
        newestUs = timeUs
        readingAgain = false
        val frame = ByteArray(to - from)
        buffer.duplicate().apply { position(from) }.get(frame)
        converter.add(frame, format)
    }
}
