package com.celsoazevedo.radiohz.ui.player

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.waitUntilAtLeastOneExists
import androidx.test.ext.junit.runners.AndroidJUnit4
import coil3.asImage
import com.celsoazevedo.radiohz.data.model.Mode
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.assertNoTextCutOff
import com.celsoazevedo.radiohz.ui.RadioHzApp
import com.celsoazevedo.radiohz.ui.theme.SchemeStyle
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * A song's picture in place of the station's logo (docs/features/player.md, what it shows): in Now
 * playing and in the mini player on a phone, light and dark, and in the pane beside the pages.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-mdpi")
class SongArtworkScreenshotTest {
    @get:Rule val compose = createComposeRule()

    private val graph =
        TestAppGraph().apply {
            logoStore.pictures[PICTURE] = cover().asImage()
            player.state.value = SampleData.playing.copy(songArtwork = PICTURE)
        }

    private fun captureNowPlaying(name: String, style: SchemeStyle) {
        compose.showNowPlaying(graph.withSampleData(), style = style)
        compose.onRoot().captureRoboImage("player/$name.png")
        compose.assertNoTextCutOff()
    }

    @OptIn(ExperimentalTestApi::class)
    private fun captureApp(name: String, settings: Settings = Settings()) {
        graph.withHomeSections()
        graph.settings.settings.value = settings
        compose.setContent { RadioHzApp(graph) }
        // The home page read: its first country, which only it shows.
        compose.waitUntilAtLeastOneExists(hasText("United Kingdom"), 5_000)
        compose.onRoot().captureRoboImage("frame/$name.png")
    }

    @Test fun nowPlaying() = captureNowPlaying("song_artwork", SchemeStyle.Light)

    @Test fun nowPlayingDark() = captureNowPlaying("song_artwork_dark", SchemeStyle.Dark)

    @Test fun miniPlayer() = captureApp("compact_song_artwork")

    @Test fun miniPlayerDark() = captureApp("compact_song_artwork_dark", Settings(mode = Mode.Dark))

    @Test
    @Config(qualifiers = "en-rGB-w1280dp-h800dp")
    fun pane() = captureApp("expanded_song_artwork")

    /** A square cover, such as a station sends: a sun over the sea, light and dark at its edges. */
    private fun cover(): Bitmap {
        val side = 512f
        val bitmap = Bitmap.createBitmap(side.toInt(), side.toInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val sky = LinearGradient(0f, 0f, 0f, 320f, 0xFFFFE0B2.toInt(), 0xFFE65100.toInt(), CLAMP)
        canvas.drawRect(0f, 0f, side, 320f, Paint().apply { shader = sky })
        canvas.drawCircle(side / 2, 300f, 110f, Paint().apply { color = 0xFFFFF8E1.toInt() })
        canvas.drawRect(0f, 320f, side, side, Paint().apply { color = 0xFF102A43.toInt() })
        val glint = Paint().apply { color = Color.WHITE }
        for (line in 0..4) {
            val half = 100f - line * 18
            val top = 340f + line * 32
            canvas.drawRect(side / 2 - half, top, side / 2 + half, top + 8f, glint)
        }
        return bitmap
    }

    private companion object {
        const val PICTURE = "https://pictures.example/cover.jpg"
        val CLAMP = Shader.TileMode.CLAMP
    }
}
