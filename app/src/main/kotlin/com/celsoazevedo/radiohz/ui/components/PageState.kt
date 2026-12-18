package com.celsoazevedo.radiohz.ui.components

import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.LifecycleStartEffect
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingCommand
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update

/**
 * Shares this flow as what a page shows, the one way a view model shares its page's state
 * (docs/architecture.md, screens and view models). It is read while the app is shown ([AppShown]),
 * whatever page is open, and while something collects it, as a screen does; once neither has been
 * so for 5 seconds the reads stop, and the last value stays until they start again.
 *
 * A page on the back stack is not composed while another shows (Navigation 3), so nothing collects
 * its state; read only while collected, the state would keep what the page showed when it was left,
 * and the page coming back would show that on its first frame (`collectAsStateWithLifecycle` starts
 * from the state's value) and then change to what changed meanwhile. Read while the app is shown,
 * it is current when the page comes back. With the app in the background nothing is read, and the 5
 * seconds outlast a rotation, which stops the window for a moment.
 */
fun <T> Flow<T>.stateForPage(scope: CoroutineScope, initial: T): StateFlow<T> =
    stateIn(scope, WhileShown, initial)

/**
 * Marks the app shown while the frame is started, that is while its window is on screen: the frame
 * calls this once, around its pages.
 */
@Composable
fun AppShown() {
    LifecycleStartEffect(Unit) {
        framesStarted.update { it + 1 }
        onStopOrDispose { framesStarted.update { it - 1 } }
    }
}

/** How many frames are started: one while the app is shown, none in the background. */
private val framesStarted = MutableStateFlow(0)

/** How long the reads go on once the app is not shown and nothing collects the state. */
private const val STOP_AFTER_MILLIS = 5_000L

/** Starts the reads while the app is shown or the state is collected; see [stateForPage]. */
private object WhileShown : SharingStarted {
    @OptIn(ExperimentalCoroutinesApi::class)
    override fun command(subscriptionCount: StateFlow<Int>): Flow<SharingCommand> =
        combine(subscriptionCount, framesStarted) { collectors, frames ->
                collectors > 0 || frames > 0
            }
            .distinctUntilChanged()
            .transformLatest { wanted ->
                if (!wanted) delay(STOP_AFTER_MILLIS)
                emit(if (wanted) SharingCommand.START else SharingCommand.STOP)
            }
            // Nothing to stop before the first start.
            .dropWhile { it != SharingCommand.START }
}
