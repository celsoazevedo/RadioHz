package com.celsoazevedo.radiohz.data

import com.celsoazevedo.radiohz.data.model.IcecastStatus
import com.celsoazevedo.radiohz.testing.SampleData
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update

/**
 * The Icecast directory's list, in memory, as the settings in [settings] ask: no list has been
 * downloaded until the test sets [status] or calls [updateNow]. [updateNow] succeeds while the
 * switch is on and [updates] is true, stamping the list at [SampleData.NOW], once [held], when set,
 * is complete; [keepUpdated] only counts the times it runs, and runs until cancelled.
 */
class FakeIcecastRepository(private val settings: FakeSettingsRepository) : IcecastRepository {
    override val status = MutableStateFlow(IcecastStatus())

    /** Whether [updateNow] stores a list. */
    @Volatile var updates = true

    /** While set, [updateNow] waits for it to complete, as an update that takes its time. */
    @Volatile var held: CompletableDeferred<Unit>? = null

    /** How many times [updateNow] was called. */
    @Volatile
    var updatesNow = 0
        private set

    /** How many times [keepUpdated] has started. */
    @Volatile
    var keeps = 0
        private set

    override suspend fun keepUpdated() {
        keeps++
        awaitCancellation()
    }

    override suspend fun updateNow(): Boolean {
        updatesNow++
        held?.await()
        if (!settings.settings.first().icecastDirectory || !updates) return false
        status.update { it.copy(updatedAt = SampleData.NOW) }
        return true
    }
}
