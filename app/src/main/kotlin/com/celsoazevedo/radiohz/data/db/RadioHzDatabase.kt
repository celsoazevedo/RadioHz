package com.celsoazevedo.radiohz.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.celsoazevedo.radiohz.data.PhoneClock
import com.celsoazevedo.radiohz.data.StorageFailures
import com.celsoazevedo.radiohz.data.image.LogoDao
import com.celsoazevedo.radiohz.data.image.LogoEntity
import kotlinx.coroutines.Dispatchers

/**
 * The app's database: every table the app uses (docs/data.md, schema). The exported schema is in
 * app/schemas and is checked by SchemaTest. A schema change needs the owner's approval, a new
 * version and a migration that keeps every row, with its test (docs/architecture.md, schema
 * changes). A database Room has no migration for is kept aside, not emptied
 * ([KeepingOpenHelperFactory]).
 */
@Database(
    version = 5,
    entities =
        [
            StationEntity::class,
            ListEntity::class,
            ListEntryEntity::class,
            LanguageEntity::class,
            CountryEntity::class,
            ServerEntity::class,
            RefreshTimeEntity::class,
            RefreshFailureEntity::class,
            PlayReportEntity::class,
            FavouriteEntity::class,
            StationEditEntity::class,
            SessionEntity::class,
            TrackEntity::class,
            RecordingEntity::class,
            StationConversionEntity::class,
            AlarmEntity::class,
            LogoEntity::class,
            IcecastEntryEntity::class,
            IcecastSearchEntity::class,
        ],
)
@TypeConverters(Converters::class)
abstract class RadioHzDatabase : RoomDatabase() {
    abstract fun stationDao(): StationDao

    abstract fun referenceDao(): ReferenceDao

    abstract fun playReportDao(): PlayReportDao

    abstract fun favouriteDao(): FavouriteDao

    abstract fun historyDao(): HistoryDao

    abstract fun recordingDao(): RecordingDao

    abstract fun alarmDao(): AlarmDao

    abstract fun backupDao(): BackupDao

    abstract fun logoDao(): LogoDao

    abstract fun icecastDao(): IcecastDao

    companion object {
        /** The database file, in the database folder that device transfer copies. */
        const val FILE_NAME = "radiohz.db"

        /**
         * One migration for each step from a version to the next, each keeping every row, each with
         * its test in MigrationTest (docs/architecture.md, schema changes).
         */
        internal val MIGRATIONS: List<Migration> =
            listOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)

        /**
         * Builds the database in the file [name] as the app opens it: kept aside when SQLite finds
         * it damaged, or when it is of a version Room has no migration for
         * ([KeepingOpenHelperFactory]), which calls [onReset] when it had to replace it by an empty
         * one and not all of the user's data came back. Room's own work, its queries, flows and the
         * watch of its tables that paged lists use, runs in the background with [StorageFailures],
         * so that a database SQLite cannot open ends only the work that met it (docs/data.md,
         * damage to each store).
         */
        fun build(
            context: Context,
            onReset: (Rescued) -> Unit,
            name: String = FILE_NAME,
        ): RadioHzDatabase =
            Room.databaseBuilder(context, RadioHzDatabase::class.java, name)
                .addMigrations(*MIGRATIONS.toTypedArray())
                .openHelperFactory(KeepingOpenHelperFactory(onReset))
                .setQueryCoroutineContext(Dispatchers.IO + StorageFailures)
                .build()
    }
}

/**
 * Version 2 adds the user's edits of stations (docs/data.md, station edits), `station_edits`; the
 * format a converted recording was converted from, `recordings.converted_from`, null in every
 * recording of version 1; and what the recorder learns of each station's recordings,
 * `station_conversions`. Both tables start empty, and every row of version 1 stays as it was. The
 * statements that create the tables are Room's own, from the exported schema 2.json.
 */
internal val MIGRATION_1_2 =
    object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `station_edits` (`station_id` TEXT NOT NULL, " +
                    "`name` TEXT, `favicon` TEXT, `homepage` TEXT, PRIMARY KEY(`station_id`), " +
                    "FOREIGN KEY(`station_id`) REFERENCES `stations`(`id`) " +
                    "ON UPDATE NO ACTION ON DELETE RESTRICT )",
            )
            db.execSQL("ALTER TABLE `recordings` ADD COLUMN `converted_from` TEXT")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `station_conversions` (`station_id` TEXT NOT NULL, " +
                    "`changes_format` INTEGER NOT NULL, `change_messages` INTEGER NOT NULL, " +
                    "`conversion_messages` INTEGER NOT NULL, PRIMARY KEY(`station_id`))",
            )
        }
    }

/**
 * Version 3 adds the user's alarms (docs/data.md, schema), `alarms`, which starts empty; every row
 * of version 2 stays as it was. The statements are Room's own, from the exported schema 3.json.
 */
internal val MIGRATION_2_3 =
    object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `alarms` " +
                    "(`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`station_id` TEXT NOT NULL, `hour` INTEGER NOT NULL, " +
                    "`minute` INTEGER NOT NULL, `days` INTEGER NOT NULL, " +
                    "`is_on` INTEGER NOT NULL, `rise_seconds` INTEGER NOT NULL, " +
                    "`snooze_minutes` INTEGER NOT NULL, `snooze_limit` INTEGER, " +
                    "`play_minutes` INTEGER, `vibrate` INTEGER NOT NULL, " +
                    "`snoozed_until` INTEGER, `snoozes` INTEGER NOT NULL, " +
                    "`saved_at` INTEGER NOT NULL, " +
                    "FOREIGN KEY(`station_id`) REFERENCES `stations`(`id`) " +
                    "ON UPDATE NO ACTION ON DELETE RESTRICT )",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_alarms_station_id` " +
                    "ON `alarms` (`station_id`)",
            )
        }
    }

/**
 * Version 4 keeps when a station was last heard to change its format, `changed_at`, in place of
 * whether it was, `changes_format` (docs/data.md, schema): a station remembered in version 3 takes
 * the time of the migration, so that the time it is remembered for starts there, and one that was
 * not takes none. Its counts of messages, and every other table, stay as they were. The table is
 * made again, as the SQLite of older Android versions cannot drop a column. The statement that
 * creates it is Room's own, from the exported schema 4.json.
 */
internal val MIGRATION_3_4 =
    object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `station_conversions` RENAME TO `station_conversions_3`")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `station_conversions` (`station_id` TEXT NOT NULL, " +
                    "`changed_at` INTEGER, `change_messages` INTEGER NOT NULL, " +
                    "`conversion_messages` INTEGER NOT NULL, PRIMARY KEY(`station_id`))",
            )
            db.execSQL(
                "INSERT INTO `station_conversions` " +
                    "(`station_id`, `changed_at`, `change_messages`, `conversion_messages`) " +
                    "SELECT `station_id`, " +
                    "CASE `changes_format` WHEN 1 THEN ${PhoneClock.millis()} END, " +
                    "`change_messages`, `conversion_messages` FROM `station_conversions_3`",
            )
            db.execSQL("DROP TABLE `station_conversions_3`")
        }
    }

/**
 * Version 5 adds the plays to report (docs/data.md, play reports), `play_reports`, which starts
 * empty; every row of version 4 stays as it was. The statement is Room's own, from the exported
 * schema 5.json.
 */
internal val MIGRATION_4_5 =
    object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `play_reports` " +
                    "(`station_id` TEXT NOT NULL, `ready` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`station_id`, `ready`))",
            )
        }
    }
