package com.celsoazevedo.radiohz.playback

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.RecordingRepository
import com.celsoazevedo.radiohz.data.model.Recording
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.runner.RunWith

/**
 * The real player against the contract the screens rely on (docs/testing.md, contract tests), with
 * the recorder seam's fake behind it. The main dispatcher is a test dispatcher, so `runTest` runs
 * the player's coroutines.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class ExoRadioPlayerContractTest : RadioPlayerContract() {
    init {
        Dispatchers.setMain(StandardTestDispatcher())
    }

    private val rig = PlayerRig()

    override val player: RadioPlayer = rig.player

    override val recordings: RecordingRepository = rig.recordings

    override suspend fun givenMessage(message: PlayerMessage) = rig.messages.send(message)

    override suspend fun givenSavedRecording(recording: Recording) = rig.recordings.put(recording)

    override suspend fun givenFileGone(id: Long) {
        rig.recorder.missing += id
    }

    @After
    fun tearDown() {
        rig.close()
        Dispatchers.resetMain()
    }
}
