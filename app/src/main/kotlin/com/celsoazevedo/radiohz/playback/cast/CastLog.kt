package com.celsoazevedo.radiohz.playback.cast

import com.celsoazevedo.radiohz.data.DebugLog

/** Adds [line] to the debug log, as of Chromecasts or of what all casting shares. */
internal fun castLog(line: String) = DebugLog.add("cast: $line")

/** Adds [line] to the debug log, as of DLNA devices. */
internal fun dlnaLog(line: String) = DebugLog.add("DLNA: $line")

/** The device as the debug log writes it: "Living Room (Chromecast)", or the name alone. */
internal fun CastDevice.forLog(): String = if (model == null) name else "$name ($model)"
