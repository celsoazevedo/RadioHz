package com.celsoazevedo.radiohz.data.db

import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.FtsOptions
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One entry of the Icecast directory's list, as the last update stored it (docs/data.md, the
 * Icecast directory): only entries with a usable stream address and a name. [position] is its place
 * in the list, sorted by name, and its row ID, which the text index ([IcecastSearchEntity]) refers
 * to. [id] is the station ID a copy of it gets, made from its stream address [url], so that the
 * same stream always has the same ID; its index finds an entry to copy, and the copies to refresh.
 * The index on [url] finds the entries a search hides because a station shown plays from the same
 * address. The fields are those a station has, checked as a station's are: [tags] is the
 * directory's genre, [codec] the format named by its type.
 */
@Entity(tableName = "icecast_entries", indices = [Index("id", unique = true), Index("url")])
data class IcecastEntryEntity(
    @PrimaryKey val position: Int,
    val id: String,
    val name: String,
    val url: String,
    val tags: String,
    val codec: String,
    val bitrate: Int,
)

/**
 * The text index of the Icecast entries' names (SQLite's FTS4), kept by Room's triggers in step
 * with [IcecastEntryEntity], whose `position` is its row ID. Its tokenizer, `unicode61`, splits a
 * name into words and compares them ignoring case and accents; a search finds the entries with a
 * word that starts with each word of the text.
 */
@Fts4(contentEntity = IcecastEntryEntity::class, tokenizer = FtsOptions.TOKENIZER_UNICODE61)
@Entity(tableName = "icecast_search")
data class IcecastSearchEntity(val name: String)
