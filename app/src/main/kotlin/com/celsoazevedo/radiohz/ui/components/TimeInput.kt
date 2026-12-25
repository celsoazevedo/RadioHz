package com.celsoazevedo.radiohz.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimeInputDefaults
import androidx.compose.material3.TimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import java.time.Clock
import java.time.Instant
import kotlinx.coroutines.delay

/**
 * Material's time input for [state], centred, in its standard colours. With 12-hour times, in the
 * form Material gives a column beside the fields, in which AM and PM are each a 48 dp target as
 * wide as its text, here with nothing under them, where Material would put a switch between ways of
 * input. In the standard form AM and PM are 52 by 34 dp: too short for their text at 200% text, too
 * narrow for "a.m." and "p.m.", and PM too small a target (Material 3 1.5.0, `TimeInputImpl`).
 */
@Composable
internal fun CentredTimeInput(state: TimePickerState) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        if (state.is24hour) {
            TimeInput(state)
        } else {
            TimeInput(
                state,
                TimeInputDefaults.shapes(),
                toggle = {},
                colors = TimeInputDefaults.colors(),
            )
        }
    }
}

/**
 * The time from [clock], read again as each minute begins, so that what is worked out from it, as
 * when the sleep timer would stop or an alarm rings next, stays current while it is shown. Read
 * again too as the page comes back on screen: the wait does not count the time the device sleeps.
 */
@Composable
internal fun rememberNow(clock: Clock): Instant {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val now by
        produceState(clock.instant(), clock, lifecycle) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    value = clock.instant()
                    delay(MINUTE_MS - clock.millis() % MINUTE_MS)
                }
            }
        }
    return now
}

private const val MINUTE_MS = 60_000L
