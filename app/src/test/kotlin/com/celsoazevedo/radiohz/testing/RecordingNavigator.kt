package com.celsoazevedo.radiohz.testing

import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.Navigator

/**
 * A navigator that records where a screen asked to go, in order: each destination, and [BACK] for
 * each step back. Every screen test that checks navigation uses it.
 */
class RecordingNavigator : Navigator {
    val calls = mutableListOf<Any>()

    override fun navigate(destination: Destination) {
        calls += destination
    }

    override fun back() {
        calls += BACK
    }

    companion object {
        const val BACK = "back"
    }
}
