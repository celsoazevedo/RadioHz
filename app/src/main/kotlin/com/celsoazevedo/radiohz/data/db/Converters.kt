package com.celsoazevedo.radiohz.data.db

import androidx.room.TypeConverter
import java.time.Instant

/** Stores times as milliseconds since the epoch (UTC). */
class Converters {
    @TypeConverter fun toMillis(instant: Instant?): Long? = instant?.toEpochMilli()

    @TypeConverter fun toInstant(millis: Long?): Instant? = millis?.let(Instant::ofEpochMilli)
}
