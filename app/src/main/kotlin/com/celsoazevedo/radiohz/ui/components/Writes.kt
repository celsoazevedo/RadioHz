package com.celsoazevedo.radiohz.ui.components

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.FavouriteRepository
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Runs [write], a suspend call to a repository or to the player's file commands, from the view
 * model's scope, on the main thread at once, and to its end even if the page is left meanwhile,
 * which ends the scope: a change the user made is never dropped (docs/architecture.md, screens and
 * view models). What must stop with the page, such as a wait whose end opens another, is launched
 * in the scope itself. A failure calls [onFailure] with the message a failed write shows,
 * `R.string.change_failed`, "Could not make the change. Please try again.", for the view model to
 * put in its state, which nothing shows once the page is left; cancellation is passed on.
 */
fun ViewModel.launchWrite(onFailure: (message: Int) -> Unit, write: suspend () -> Unit) {
    viewModelScope.launch {
        try {
            withContext(NonCancellable) { write() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            onFailure(R.string.change_failed)
        }
    }
}

/**
 * What [read], a suspend read from a repository or the player, returns, or null when it fails, for
 * a view model to show without it; cancellation is passed on.
 */
suspend fun <T> readOrNull(read: suspend () -> T): T? =
    try {
        read()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

/**
 * The favourite stations' IDs, for the hearts: null until they are read, and null when reading them
 * fails, so that a heart is shown only with a state that is known, and hidden otherwise. The first
 * value comes at once, so a page shows without waiting for them.
 */
fun FavouriteRepository.heartIds(): Flow<Set<String>?> =
    ids.map<Set<String>, Set<String>?> { it }.onStart { emit(null) }.catch { emit(null) }
