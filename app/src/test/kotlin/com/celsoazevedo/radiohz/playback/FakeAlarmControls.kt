package com.celsoazevedo.radiohz.playback

import com.celsoazevedo.radiohz.data.model.Alarm
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * The alarms' ringing, in memory: a test sets what rings and what stands in the way, and reads the
 * [calls] made and the alarms tried.
 */
class FakeAlarmControls : AlarmControls {
    override val ringing = MutableStateFlow<RingingAlarm?>(null)

    var obstacles = emptySet<AlarmObstacle>()

    /** The commands, by name, in order. */
    val calls = mutableListOf<String>()

    val tried = mutableListOf<Alarm>()

    override fun snooze() = end("snooze")

    override fun stop() = end("stop")

    override fun keepListening() = end("keepListening")

    override fun tryIt(alarm: Alarm) {
        tried += alarm
    }

    override suspend fun obstacles() = obstacles

    private fun end(call: String) {
        calls += call
        ringing.value = null
    }
}
