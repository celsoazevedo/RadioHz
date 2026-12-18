package com.celsoazevedo.radiohz.data

import android.graphics.ImageDecoder
import com.celsoazevedo.radiohz.data.model.Station
import kotlinx.coroutines.flow.Flow

/**
 * The stations the user adds (docs/data.md, sources): kept as saved, never updated from
 * radio-browser, never deleted for being unused, always backed up. Each gets a random UUID as its
 * ID. Its stream address is kept as entered, a stream or a playlist, and resolved at each play.
 */
interface OwnStationRepository {
    /** The stations the user added, sorted by name in the app's language. */
    val stations: Flow<List<Station>>

    /**
     * The stations the user added and the favourites that play from [streamAddress], as their
     * stream address or resolved address, other than the station [except]; by name.
     */
    suspend fun sameAddress(streamAddress: String, except: String? = null): List<Station>

    /**
     * Stores a new station the user added and adds it at the end of the favourites, in one
     * transaction, and returns its ID. [name] is cleaned and capped as any station's name;
     * [streamAddress], [website] and [logo] are kept in their canonical form, or empty when they
     * are not usable addresses. [logo] is a web address, or what [keepLogo] returned.
     */
    suspend fun add(name: String, streamAddress: String, logo: String, website: String): String

    /** Changes the station the user added with [id], as [add] stores one. */
    suspend fun update(
        id: String,
        name: String,
        streamAddress: String,
        logo: String,
        website: String,
    )

    /**
     * Deletes the station the user added with [id], with its favourite, its listening history and
     * tracks, and its recordings in the index, whose files stay in the shared storage; in one
     * transaction. Returns false, changing nothing, while it is the station in use by the player.
     */
    suspend fun delete(id: String): Boolean

    /**
     * Makes the image from the phone at [image] a logo (made small, as WebP: docs/data.md, logos of
     * stations the user added), keeps it in the app's files, and returns the station's `favicon`
     * that names it. Throws [java.io.IOException] when the image cannot be used.
     */
    suspend fun keepLogo(image: ImageDecoder.Source): String
}
