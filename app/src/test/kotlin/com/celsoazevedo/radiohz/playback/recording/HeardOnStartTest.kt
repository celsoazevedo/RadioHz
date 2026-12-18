package com.celsoazevedo.radiohz.playback.recording

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RendererConfiguration
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.drm.DrmSessionEventListener
import androidx.media3.exoplayer.drm.DrmSessionManager
import androidx.media3.exoplayer.source.MediaSource.MediaPeriodId
import androidx.media3.exoplayer.upstream.DefaultAllocator
import androidx.media3.test.utils.CapturingAudioSink
import androidx.media3.test.utils.FakeSampleStream
import androidx.media3.test.utils.robolectric.IdlingMediaCodecAdapterFactory
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * docs/playback.md, capture: Record and Stop move the playing position the renderer last gave on by
 * the time since, at the speed it gave with it. Media3 starts its renderers at the end of a run of
 * its playback loop, after they have rendered, and the next run may come a second later while
 * offloaded; so the renderer gives the position, with the speed it plays at, as it starts, or a
 * press in that time would take the position it gave while stopped, at no speed, and fall behind
 * the sound by the time since.
 */
@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class HeardOnStartTest {
    @get:Rule
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private val context: Context = ApplicationProvider.getApplicationContext()

    /** The speeds the renderer gave with each position, in order. */
    private val speeds = mutableListOf<Float>()

    private val renderer =
        CapturingAudioRenderer(
            context,
            IdlingMediaCodecAdapterFactory(context, Clock.DEFAULT),
            Handler(Looper.getMainLooper()),
            object : AudioRendererEventListener {},
            CapturingAudioSink.create(),
            onHeard = { _, _, speed -> speeds += speed },
            onOffloadSupportChanged = {},
        )

    @After
    fun tearDown() {
        if (renderer.state == Renderer.STATE_STARTED) renderer.stop()
        if (renderer.state == Renderer.STATE_ENABLED) renderer.disable()
        renderer.release()
    }

    @Test
    fun startingGivesThePositionWithTheSpeedAndStoppingWithNone() {
        renderer.init(/* index= */ 0, PlayerId.UNSET, Clock.DEFAULT)
        renderer.enable(
            RendererConfiguration.DEFAULT,
            arrayOf(MP3),
            FakeSampleStream(
                DefaultAllocator(/* trimOnReset= */ true, /* individualAllocationSize= */ 1024),
                /* mediaSourceEventDispatcher= */ null,
                DrmSessionManager.DRM_UNSUPPORTED,
                DrmSessionEventListener.EventDispatcher(),
                MP3,
                emptyList(),
            ),
            /* positionUs= */ 0,
            /* joining= */ false,
            /* mayRenderStartOfStream= */ true,
            /* startPositionUs= */ 0,
            /* offsetUs= */ 0,
            MediaPeriodId(Any()),
        )

        renderer.start()
        assertEquals("Started", listOf(1f), speeds)

        renderer.stop()
        assertEquals("Stopped", listOf(1f, 0f), speeds)
    }

    private companion object {
        val MP3: Format =
            Format.Builder()
                .setSampleMimeType(MimeTypes.AUDIO_MPEG)
                .setSampleRate(44_100)
                .setChannelCount(2)
                .build()
    }
}
