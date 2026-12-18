package com.celsoazevedo.radiohz.ui.navigation

import androidx.navigation3.runtime.NavKey
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.receiveAsFlow

/**
 * How a screen moves to another. The app frame implements it and decides which tab a destination
 * belongs to; screens only name where to go. UI tests pass a fake.
 */
interface Navigator {
    /**
     * Opens [destination] on top of the current page. A page is on the back stack at most once: one
     * already open stays as it is, and one further down is brought to the top alone, without the
     * pages opened from it ([isOpenedFrom]), which leave the back stack as if the user had gone
     * back from them.
     */
    fun navigate(destination: Destination)

    /** Returns to the previous page, as Back does. */
    fun back()

    /**
     * Gives a value each time [navigate] asks for [destination] while it is already on the back
     * stack, kept until the page collects it: a page brought up from further down is composed only
     * after it was asked for. History shows its key's tab and filter again on each.
     */
    fun reopened(destination: Destination): Flow<Unit> = emptyFlow()
}

/** The frame's navigator over one back stack. */
class BackStackNavigator(private val backStack: MutableList<NavKey>) : Navigator {
    private val reopenings = mutableMapOf<Destination, Channel<Unit>>()

    // A page is not added again: a quick second tap, or the pane's menu opening the page that is
    // open, would need two Backs, and both copies would share one saved state and view model,
    // which Navigation 3 keys by the entry's key. Brought to the top in one change, the key never
    // leaves the back stack, so the page keeps its state: it is told it was asked for again.
    override fun navigate(destination: Destination) {
        // Only pages on the back stack can be asked for again.
        reopenings.keys.retainAll { it in backStack }
        val at = backStack.indexOf(destination)
        if (at >= 0) {
            reopening(destination).trySend(Unit)
            if (at == backStack.lastIndex) return
            // A page is opened from another only while that one is on top, so only the pages above
            // it can have been: a session's songs opened from History's first page stay under the
            // History the player opened.
            val leaving =
                backStack.drop(at + 1).filter { it is Destination && it.isOpenedFrom(destination) }
            backStack.removeAll(leaving + destination)
        }
        backStack.add(destination)
    }

    override fun back() {
        if (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
    }

    override fun reopened(destination: Destination): Flow<Unit> =
        reopening(destination).receiveAsFlow()

    private fun reopening(destination: Destination) =
        reopenings.getOrPut(destination) { Channel(Channel.CONFLATED) }
}
