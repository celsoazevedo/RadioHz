package com.celsoazevedo.radiohz.playback.cast

import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.MediaSource
import com.celsoazevedo.radiohz.playback.recording.Capture
import com.celsoazevedo.radiohz.playback.recording.CapturingMediaSource
import com.celsoazevedo.radiohz.playback.recording.PcmForm
import java.net.InetAddress
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.yield

/**
 * A relay that hands out a new address at each start, and counts the [frames] the player reads from
 * the sources it wraps.
 */
@OptIn(UnstableApi::class)
internal class FakeRelay : CastRelay {
    var running = false
    var canStart = true

    /** Whether the stream was finished, until the next start or stop. */
    var finished = false
        private set

    /** How many times it started. */
    var starts = 0
        private set

    /** The frames read from every source it wraps, while it runs or not. */
    val frames = AtomicInteger()

    private val counting =
        object : Capture {
            override fun periodCreated(period: Any) = Unit

            override fun periodReleased(period: Any) = Unit

            override fun format(period: Any, format: Format) = Unit

            override fun frame(period: Any, timeUs: Long, buffer: ByteBuffer, from: Int, to: Int) {
                frames.incrementAndGet()
                nextFrame()
            }

            override fun reset(period: Any, positionUs: Long) = Unit

            override fun restart(period: Any) = Unit
        }

    override fun capture(source: MediaSource): MediaSource = CapturingMediaSource(source, counting)

    /** What it sends, unless the device refused it. */
    var sends: RelayOutput = RelayOutput.Safe
    var sound: CastSound? = null
    var endsAtOnce = false

    /** Why its next start alone ends by itself before the player has its address; null: it runs. */
    var endsInStart: RelayEnd.Why? = null

    /**
     * Whether what it sends is known only at the next frame read, as the real relay's is, which
     * [nextFrame] stands for: the test rig's player reads a short stream all at once.
     */
    var knownAtNextFrame = false
    @Volatile private var pending: RelayOutput? = null

    /** The player reads its next frame. */
    fun nextFrame() {
        pending?.let {
            pending = null
            output.value = it
        }
    }

    override val output = MutableStateFlow<RelayOutput?>(null)
    override val ended = MutableStateFlow<RelayEnd?>(null)
    override val reached = MutableStateFlow(false)
    override val fetched = MutableStateFlow(false)

    /** Whether the device asks for each stream at once; otherwise the test has it [ask]. */
    var asksAtOnce = true

    /** The device asks to be sent the stream; one that only looks at it sets [reached] alone. */
    fun ask() {
        reached.value = true
        fetched.value = true
    }

    override suspend fun start(
        device: InetAddress,
        sound: CastSound,
        refused: Set<RelayOutput>,
        pcm: PcmForm,
        anew: Boolean,
    ): String? {
        if (!canStart) return null
        running = true
        finished = false
        ended.value = null
        this.sound = sound
        val chosen =
            if (endsAtOnce) null
            else
                listOf(sends, RelayOutput.Safe).firstOrNull { it !in refused }
                    ?: RelayOutput.Pcm(pcm, 44_100)
        if (knownAtNextFrame && chosen != null) {
            output.value = null
            pending = chosen
        } else {
            output.value = chosen
        }
        reached.value = false
        fetched.value = false
        if (asksAtOnce) ask()
        endsInStart?.let {
            endsInStart = null
            end(it)
            // The real relay starts off the main thread: the player sees the end first.
            yield()
        }
        return "http://relay.example/${++starts}"
    }

    override fun picture(jpeg: ByteArray) = "http://relay.example/picture/${jpeg.decodeToString()}"

    override fun finish() {
        if (running) finished = true
    }

    /** Ends the stream by itself, as the real relay does for the reason [why]. */
    fun end(why: RelayEnd.Why) {
        val sent = output.value
        output.value = null
        // Last: the player may start it again at once, within this.
        ended.value = RelayEnd(why, sent)
    }

    override fun stop() {
        running = false
        finished = false
        output.value = null
        ended.value = null
        reached.value = false
        fetched.value = false
    }
}
