package com.celsoazevedo.radiohz.testing

import androidx.compose.runtime.snapshots.ObserverHandle
import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.rules.ExternalResource

/**
 * Tells `snapshotFlow` of each write to Compose's state, on the main dispatcher a moment after it,
 * as Compose does while a page shows (`GlobalSnapshotManager`, Compose UI 1.13): for the test of a
 * view model that holds a `TextFieldState`, with no page shown.
 */
class SnapshotWrites : ExternalResource() {
    private lateinit var observer: ObserverHandle

    override fun before() {
        observer = Snapshot.registerGlobalWriteObserver {
            CoroutineScope(Dispatchers.Main).launch { Snapshot.sendApplyNotifications() }
        }
    }

    override fun after() = observer.dispose()
}
