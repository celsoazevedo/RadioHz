package com.celsoazevedo.radiohz.playback

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.os.Looper
import androidx.core.net.toUri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowMediaPlayer
import org.robolectric.shadows.ShadowMediaPlayer.MediaInfo
import org.robolectric.shadows.ShadowToneGenerator
import org.robolectric.shadows.util.DataSource

/**
 * The phone's alarm sound (docs/playback.md, alarms): which one plays, with Android's media player
 * and its lists of sounds faked. The sounds in the phone's own files, tried last before the tone,
 * have fixed places, which no test can put a file at.
 */
@RunWith(AndroidJUnit4::class)
class PhoneSoundTest {
    @get:Rule val folder = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Context>()

    /** Android's players made, in order. */
    private val players = mutableListOf<MediaPlayer>()
    private val sound by lazy { PhoneSound(context).apply { volume = 1f } }

    @Before
    fun setUp() {
        Robolectric.setupContentProvider(TestMediaStore::class.java, "media")
        Robolectric.setupContentProvider(TestMediaStore::class.java, "settings")
        ShadowMediaPlayer.setCreateListener { player, _ -> players += player }
    }

    @After
    fun tearDown() {
        sound.stop()
        TestMediaStore.files.clear()
        TestMediaStore.listed = emptyList()
    }

    /**
     * Puts a sound at [uri], which starts [delayMs] after it is asked to, or never for -1, and has
     * a length of its own for its file, by which [ShadowMediaPlayer] knows it.
     */
    private fun put(uri: String, delayMs: Int = 0): MediaInfo {
        val file = folder.newFile()
        file.writeBytes(ByteArray(TestMediaStore.files.size + 1))
        TestMediaStore.files[uri] = file
        return MediaInfo(60_000, delayMs).also {
            ShadowMediaPlayer.addMediaInfo(sourceOf(file), it)
        }
    }

    private fun sourceOf(file: File): DataSource =
        DataSource.toDataSource("AssetFileDescriptor0${file.length()}")

    private fun list(vararg ids: Long) {
        TestMediaStore.listed = ids.toList()
    }

    private fun choose(uri: String) =
        RingtoneManager.setActualDefaultRingtoneUri(
            context,
            RingtoneManager.TYPE_ALARM,
            uri.toUri(),
        )

    private fun passes(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    /** The address of the sound that plays, or null. */
    private fun plays(): String? {
        passes(0)
        val playing = players.filter { shadowOf(it).state == ShadowMediaPlayer.State.STARTED }
        assertTrue("One at a time", playing.size <= 1)
        return playing.singleOrNull()?.let { player ->
            TestMediaStore.files.entries
                .single { sourceOf(it.value) == shadowOf(player).dataSource }
                .key
        }
    }

    private fun tones() = ShadowToneGenerator.getPlayedTones().map { it.type() }

    @Test
    fun theSoundChosenPlaysOverAndOverOnTheAlarmStream() {
        listOf(COPY, CHOSEN, FIRST).forEach { put(it) }
        choose(CHOSEN)
        list(1)

        sound

        assertEquals(COPY, plays())
        val player = players.single()
        assertTrue(player.isLooping)
        assertEquals(
            AudioAttributes.USAGE_ALARM,
            shadowOf(player).audioAttributes.usage,
        )
        assertEquals(1f, shadowOf(player).leftVolume)
        assertEquals(1f, shadowOf(player).rightVolume)
        passes(SOUND_STARTS_WITHIN_MS)
        assertEquals("One that plays is kept", 1, players.size)
        assertEquals(emptyList<Int>(), tones())
    }

    /** Without Android's copy of it, the sound itself; and with None chosen the first listed. */
    @Test
    fun withoutTheCopyTheSoundChosenPlaysAndWithoutThatTheFirstListed() {
        put(CHOSEN)
        put(FIRST)
        choose(CHOSEN)
        list(1, 2)
        sound
        assertEquals(CHOSEN, plays())

        RingtoneManager.setActualDefaultRingtoneUri(context, RingtoneManager.TYPE_ALARM, null)
        val next = PhoneSound(context)
        sound.stop()
        assertEquals(FIRST, plays())
        next.stop()
    }

    @Test
    fun aSoundThatDoesNotStartInTimeIsPassedOver() {
        put(COPY, delayMs = -1)
        put(FIRST)
        list(1)
        sound

        passes(SOUND_STARTS_WITHIN_MS - 1)
        assertEquals(null, plays())
        passes(1)

        assertEquals(FIRST, plays())
        assertEquals(ShadowMediaPlayer.State.END, shadowOf(players.first()).state)
        assertEquals("The volume goes with it", 1f, shadowOf(players.last()).leftVolume)
    }

    /** Damaged from its start, or part of the way through. */
    @Test
    fun aSoundThatFailsIsPassedOver() {
        put(COPY).scheduleErrorAtOffset(10_000, MediaPlayer.MEDIA_ERROR_UNKNOWN, 0)
        put(FIRST)
        list(1)
        sound
        assertEquals(COPY, plays())

        passes(10_000)

        assertEquals(FIRST, plays())
        assertEquals(ShadowMediaPlayer.State.END, shadowOf(players.first()).state)
    }

    @Test
    fun withNoSoundThatPlaysThePhoneMakesATone() {
        list(1)
        put(FIRST, delayMs = -1)
        sound
        assertEquals(emptyList<Int>(), tones())

        passes(SOUND_STARTS_WITHIN_MS)

        assertEquals(null, plays())
        assertTrue(tones().isNotEmpty())
    }

    /** Three beeps each second, until it is silenced or stopped. */
    @Test
    fun theToneBeepsEachSecondWhileItSounds() {
        fun beepsIn(ms: Long): Int {
            val before = tones().size
            passes(ms)
            return tones().size - before
        }
        sound

        assertEquals(1, tones().size)
        assertEquals(0, beepsIn(999))
        assertEquals(1, beepsIn(1))
        assertEquals(5, beepsIn(5_000))
        assertEquals(setOf(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD), tones().toSet())

        sound.volume = 0f
        assertEquals(0, beepsIn(5_000))
        sound.volume = 0.3f
        assertEquals(3, beepsIn(3_000))
        // As the volume rises, the beeps keep their pace.
        sound.volume = 0.6f
        assertEquals(1, beepsIn(1_000))

        sound.stop()
        assertEquals(0, beepsIn(5_000))
    }

    /** As it rises, and while a call silences it. */
    @Test
    fun theVolumeReachesTheSoundThatPlays() {
        put(COPY)
        sound
        assertEquals(COPY, plays())
        for (volume in listOf(0.3f, 0f, 1f)) {
            sound.volume = volume
            assertEquals(volume, shadowOf(players.single()).leftVolume)
            assertEquals(volume, shadowOf(players.single()).rightVolume)
        }
    }

    /** Stopped while it plays, and while it is still to start: nothing comes after. */
    @Test
    fun stopEndsAll() {
        for (delayMs in listOf(0, -1)) {
            put(COPY, delayMs)
            put(FIRST)
            list(1)
            val made = players.size
            val sound = PhoneSound(context)
            passes(0)

            sound.stop()
            passes(SOUND_STARTS_WITHIN_MS * 2)

            assertEquals(made + 1, players.size)
            assertEquals(ShadowMediaPlayer.State.END, shadowOf(players.last()).state)
            assertEquals(emptyList<Int>(), tones())
        }
    }

    private companion object {
        /** Android's copy of the sound chosen. */
        const val COPY = "content://settings/system/alarm_alert_cache"
        const val CHOSEN = "content://media/internal/audio/media/9"
        const val FIRST = "content://media/internal/audio/media/1"
    }
}
