package com.celsoazevedo.radiohz.data.image

import coil3.ImageLoader
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/** The logo store as screens and the playback service use it (docs/data.md, logos). */
interface LogoRepository {
    /**
     * The only image loader in the app, for screens and for the media session's artwork. A request
     * takes a [com.celsoazevedo.radiohz.data.model.Station] as its data and gives the station's
     * stored logo, fetched through the logo store the first time; or a [SongArtwork], and gives the
     * picture the station sends for the song, fetched and checked the same way but kept in memory
     * only, or what the request for its station gives when there is none. It never reads the
     * network itself.
     *
     * For a station with no usable logo, screens get an error result and draw the radio icon
     * themselves, with the one composable in ui.components, at any size. Only for the media
     * session's artwork does the loader draw the same thing as a bitmap: [NO_LOGO_ICON] on
     * [noLogoColour].
     */
    val imageLoader: ImageLoader

    /**
     * How many times Clear cache has cleared the logos in this process. Screens ask again for each
     * logo they show each time it changes, so that none shows as it was before (docs/data.md,
     * showing).
     */
    val clears: StateFlow<Int>
}

/** The logo store with what only the data layer's Clear cache uses. */
interface LogoStore : LogoRepository {
    /** The bytes of the stored logos. */
    val usedBytes: Flow<Long>

    /**
     * Deletes every stored logo except favourites' logos, which stay to be fetched again the next
     * time each shows, forgets the logos the image loader keeps in memory, and then counts one more
     * in [clears].
     */
    suspend fun clear()
}
