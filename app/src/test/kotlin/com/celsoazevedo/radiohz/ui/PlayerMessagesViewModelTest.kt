package com.celsoazevedo.radiohz.ui

import com.celsoazevedo.radiohz.playback.PlayerMessage
import com.celsoazevedo.radiohz.playback.RadioPlayer
import com.celsoazevedo.radiohz.testing.TestAppGraph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * The frame's logic for the player's messages, against the app graph's fakes (docs/testing.md, view
 * models). The main dispatcher is a test dispatcher, so `runTest` runs the view model's coroutines
 * and the fake player's later removal of a message shown.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PlayerMessagesViewModelTest {
    private val graph = TestAppGraph()

    @Before
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /** Collects [PlayerMessagesViewModel.message] as the frame does, until the test ends. */
    private fun TestScope.shown(player: RadioPlayer = graph.player): PlayerMessagesViewModel {
        val messages = PlayerMessagesViewModel(player)
        backgroundScope.launch { messages.message.collect {} }
        return messages
    }

    @Test
    fun offersEachMessageInTurnUntilItIsShown() = runTest {
        val messages = shown()
        runCurrent()
        assertEquals(null, messages.message.value)

        graph.player.send(PlayerMessage.LowSpace)
        graph.player.send(PlayerMessage.RecordingLost)
        runCurrent()
        assertEquals(PlayerMessage.LowSpace, messages.message.value)

        messages.messageShown(PlayerMessage.LowSpace)
        runCurrent()
        assertEquals(PlayerMessage.RecordingLost, messages.message.value)
        assertEquals(setOf(PlayerMessage.RecordingLost), graph.player.messages.value)

        messages.messageShown(PlayerMessage.RecordingLost)
        runCurrent()
        assertEquals(null, messages.message.value)
        assertEquals(emptySet<PlayerMessage>(), graph.player.messages.value)
    }

    @Test
    fun aMessageShownIsHeldBackWhileThePlayerStillListsIt() = runTest {
        // A player whose store has not removed the message yet.
        val slowStore =
            object : RadioPlayer by graph.player {
                override fun messageShown(message: PlayerMessage) = Unit
            }
        val messages = shown(slowStore)
        graph.player.send(PlayerMessage.LowSpace)
        runCurrent()

        messages.messageShown(PlayerMessage.LowSpace)
        graph.player.send(PlayerMessage.RecordingLost)
        runCurrent()

        assertEquals(PlayerMessage.RecordingLost, messages.message.value)
        // Not offered again either to a frame that starts collecting again, as after rotation.
        advanceTimeBy(10_000)
        val again = mutableListOf<PlayerMessage?>()
        backgroundScope.launch { messages.message.collect { again += it } }
        runCurrent()
        assertEquals(listOf(PlayerMessage.RecordingLost), again)
    }

    @Test
    fun theSameMessageSentAgainLaterIsShownAgain() = runTest {
        val messages = shown()
        graph.player.send(PlayerMessage.LowSpace)
        runCurrent()
        messages.messageShown(PlayerMessage.LowSpace)
        runCurrent()
        assertEquals(null, messages.message.value)

        graph.player.send(PlayerMessage.LowSpace)
        runCurrent()

        assertEquals(PlayerMessage.LowSpace, messages.message.value)
    }

    @Test
    fun aMessageIsForgottenOnceThePlayerHasRemovedIt() = runTest {
        val slowStore =
            object : RadioPlayer by graph.player {
                override fun messageShown(message: PlayerMessage) = Unit
            }
        val messages = shown(slowStore)
        graph.player.send(PlayerMessage.LowSpace)
        runCurrent()
        messages.messageShown(PlayerMessage.LowSpace)
        runCurrent()

        graph.player.messages.update { it - PlayerMessage.LowSpace }
        runCurrent()
        graph.player.send(PlayerMessage.LowSpace)
        runCurrent()

        assertEquals(PlayerMessage.LowSpace, messages.message.value)
    }
}
