package com.celsoazevedo.radiohz.data.image

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.Instant

/**
 * A logo in the logo store, by its address. [bytes] is the stored file's size, 0 while none is
 * stored; [usedAt] orders eviction, least recently used first; [failedAt] is when the last download
 * failed, so it is not tried again too soon (docs/data.md, logos); a stored logo has one while the
 * last try to fetch it again failed. Favourites' logos are found by joining favourites to their
 * stations' logo addresses. A record whose file is missing is removed when the app starts.
 */
@Entity(tableName = "logos", indices = [Index("used_at")])
data class LogoEntity(
    @PrimaryKey val url: String,
    val bytes: Long,
    @ColumnInfo(name = "used_at") val usedAt: Instant,
    @ColumnInfo(name = "failed_at") val failedAt: Instant?,
)
