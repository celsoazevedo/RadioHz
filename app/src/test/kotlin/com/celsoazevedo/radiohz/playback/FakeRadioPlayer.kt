package com.celsoazevedo.radiohz.playback

import com.celsoazevedo.radiohz.data.FakeRecordingIndex
import com.celsoazevedo.radiohz.data.model.ConvertedFormat
import com.celsoazevedo.radiohz.playback.cast.FakeCastOutput
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The player, scripted by the test. It records every command in [commands] and changes no state on
 * its own: the test sets [state] and [progress] to what the real player would show, and queues
 * messages with [send]. The commands that change other data do so as the real player does:
 * [messageShown] removes the message on a later dispatch of the main dispatcher, as the real player
 * removes it once its store has, so the caller still sees it in [messages] when the call returns;
 * [deleteRecording], [removeMissingRecordings] and [forgetStationConversions] remove rows from
 * [recordings].
 */
class FakeRadioPlayer(private val recordings: FakeRecordingIndex = FakeRecordingIndex()) :
    RadioPlayer {
    private val received = CopyOnWriteArrayList<Command>()

    /** Where [messageShown] removes the message: dispatched, never run at once. */
    private val later = CoroutineScope(Dispatchers.Main)

    /** No device is chosen until a test chooses one. */
    override val cast = FakeCastOutput()

    override val state = MutableStateFlow(PlayerState())

    override val progress = MutableStateFlow(PlayerProgress())

    override val messages = MutableStateFlow<Set<PlayerMessage>>(emptySet())

    /** IDs of recordings whose file no longer resolves, which [removeMissingRecordings] drops. */
    val missingRecordings: MutableSet<Long> = mutableSetOf()

    /** What [recordingStorage] answers: the phone, with 41 GB free, unless set. */
    var storage = RecordingStorage(freeBytes = 41_000_000_000)

    /** How many times [recordingStorage] was asked. */
    var storageReads = 0
        private set

    /** The free space [recordingStorage] gives. */
    var freeSpace: Long
        get() = checkNotNull(storage.freeBytes)
        set(value) {
            storage = storage.copy(freeBytes = value)
        }

    /** Whether [chooseRecordingFolder] takes the folder; it does unless set. */
    var takesFolders = true

    /** What [convertedFormats] answers; all three unless set. */
    var converted: List<ConvertedFormat> = ConvertedFormat.entries

    /** Every command, in order. */
    val commands: List<Command>
        get() = received.toList()

    /** Queues [message] until a screen calls [messageShown]. */
    fun send(message: PlayerMessage) {
        messages.update { it + message }
    }

    override fun messageShown(message: PlayerMessage) {
        later.launch { messages.update { it - message } }
    }

    override fun playStation(stationId: String) {
        received += Command.PlayStation(stationId)
    }

    override fun playRecording(recordingId: Long) {
        received += Command.PlayRecording(recordingId)
    }

    override fun play() {
        received += Command.Play
    }

    override fun pause() {
        received += Command.Pause
    }

    override fun seekTo(position: Duration) {
        received += Command.SeekTo(position)
    }

    override fun startRecording() {
        received += Command.StartRecording
    }

    override fun stopRecording() {
        received += Command.StopRecording
    }

    override fun setSleepTimer(duration: Duration?, countsThroughPauses: Boolean) {
        received += Command.SetSleepTimer(duration, countsThroughPauses)
    }

    override fun extendSleepTimer(time: Duration) {
        received += Command.ExtendSleepTimer(time)
    }

    override fun exit() {
        received += Command.Exit
    }

    override suspend fun deleteRecording(recordingId: Long) {
        received += Command.DeleteRecording(recordingId)
        recordings.remove(recordingId)
    }

    override suspend fun removeMissingRecordings() {
        received += Command.RemoveMissingRecordings
        missingRecordings.forEach { recordings.remove(it) }
    }

    override suspend fun forgetStationConversions() {
        received += Command.ForgetStationConversions
        recordings.clearConversions()
    }

    override suspend fun recordingStorage(): RecordingStorage {
        storageReads++
        return storage
    }

    override suspend fun chooseRecordingFolder(tree: String): Boolean {
        received += Command.ChooseRecordingFolder(tree)
        return takesFolders
    }

    override suspend fun convertedFormats(): List<ConvertedFormat> = converted

    /** A command a screen gave the player, one per method of [RadioPlayer]. */
    sealed interface Command {
        data class PlayStation(val stationId: String) : Command

        data class PlayRecording(val recordingId: Long) : Command

        data object Play : Command

        data object Pause : Command

        data class SeekTo(val position: Duration) : Command

        data object StartRecording : Command

        data object StopRecording : Command

        data class SetSleepTimer(
            val duration: Duration?,
            val countsThroughPauses: Boolean = false,
        ) : Command

        data class ExtendSleepTimer(val time: Duration) : Command

        data object Exit : Command

        data class DeleteRecording(val recordingId: Long) : Command

        data object RemoveMissingRecordings : Command

        data object ForgetStationConversions : Command

        data class ChooseRecordingFolder(val tree: String) : Command
    }
}
