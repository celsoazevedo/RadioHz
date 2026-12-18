package com.celsoazevedo.radiohz.playback

import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Collects the player's progress, as a screen showing a ticking value does, until the returned job
 * is cancelled or the rig is closed: the player's ticks run only while something collects it.
 */
internal fun PlayerRig<*>.watchProgress(): Job = scope.launch { player.progress.collect {} }
