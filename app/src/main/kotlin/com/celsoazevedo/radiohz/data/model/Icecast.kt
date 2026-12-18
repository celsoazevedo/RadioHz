package com.celsoazevedo.radiohz.data.model

import java.time.Instant

/** The Icecast directory's list on the phone (docs/data.md, the Icecast directory). */
data class IcecastStatus(
    /** When the list was last downloaded and stored; null when it has not been yet. */
    val updatedAt: Instant? = null,
    /** Whether the list is being downloaded now. */
    val updating: Boolean = false,
)
