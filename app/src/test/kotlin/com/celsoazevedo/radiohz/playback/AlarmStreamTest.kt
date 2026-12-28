package com.celsoazevedo.radiohz.playback

import android.content.Context
import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.test.utils.CapturingAudioSink
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.playback.recording.FakeRecorder
import com.celsoazevedo.radiohz.playback.recording.Recorder
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * docs/playback.md, alarms: as the sound moves to the alarm stream and back, its stream and its
 * audio session change together. Media3 may make an output after any message its playback thread
 * handles, and Android refuses one of a stream in a session that still holds one of another.
 * Robolectric's outputs are never refused: `PlaybackDeviceTest` has the sound itself, on a phone.
 */
@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class AlarmStreamTest {
    /** The audio output's stream and session, as the player last set them. */
    private val sink =
        object : ForwardingAudioSink(CapturingAudioSink.create()) {
            @Volatile var usage = C.USAGE_UNKNOWN
            @Volatile var session = C.AUDIO_SESSION_ID_UNSET

            override fun setAudioAttributes(audioAttributes: AudioAttributes) {
                usage = audioAttributes.usage
                super.setAudioAttributes(audioAttributes)
            }

            override fun setAudioSessionId(audioSessionId: Int) {
                session = audioSessionId
                super.setAudioSessionId(audioSessionId)
            }
        }

    private val rig = PlayerRig { context, clock, index, _, _ ->
        object : Recorder by FakeRecorder(context, clock, index) {
            override fun audioRenderer(
                eventHandler: Handler,
                eventListener: AudioRendererEventListener,
                reselectTracks: () -> Unit,
            ): Renderer = renderer(context, eventHandler, eventListener)
        }
    }

    private fun renderer(context: Context, handler: Handler, listener: AudioRendererEventListener) =
        MediaCodecAudioRenderer(context, MediaCodecSelector.DEFAULT, handler, listener, sink)

    @After fun tearDown() = rig.close()

    @Test
    fun theStreamAndTheSessionChangeTogether() {
        rig.runUntilMedia3HasHandledItsCommands()
        val seen = CopyOnWriteArrayList<Pair<Int, Int>>()
        seen += sink.usage to sink.session
        rig.exo.playbackLooper.setMessageLogging { line ->
            // Android's looper prints this after each message.
            if (line.startsWith("<<<<<")) seen += sink.usage to sink.session
        }

        for (ringing in listOf(true, false, true)) {
            rig.player.ringOnAlarmStream(ringing)
            rig.runUntilMedia3HasHandledItsCommands()
        }

        val streams = seen.distinct()
        assertEquals(
            "$streams",
            listOf(C.USAGE_MEDIA, C.USAGE_ALARM, C.USAGE_MEDIA, C.USAGE_ALARM),
            streams.map { it.first },
        )
        assertEquals("$streams", 4, streams.map { it.second }.distinct().size)
        assertEquals(streams.last().second, rig.exo.audioSessionId)
    }
}
