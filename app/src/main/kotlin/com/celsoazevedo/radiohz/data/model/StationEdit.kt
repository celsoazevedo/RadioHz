package com.celsoazevedo.radiohz.data.model

/**
 * The user's own name, logo and website for a station from radio-browser or the Icecast directory,
 * kept on this device only and never sent (docs/data.md, station edits). A null field is as the
 * station's source has it; a refresh, the favourites re-check and an update of the Icecast
 * directory's list change the source's fields underneath and never this.
 */
data class StationEdit(
    val stationId: String,
    /** The name, cleaned and capped as any station's, never empty; or null. */
    val name: String? = null,
    /**
     * The logo: a web address in its canonical form, or the `favicon` that names an image from the
     * device (`own-logo:`); never empty; or null.
     */
    val favicon: String? = null,
    /** The website in its canonical form, empty for none; or null. */
    val homepage: String? = null,
)

/**
 * A station as its source has it, [original], and the user's [edit] of it, if any: for the edit
 * page and Station details, which show both. Every other screen gets [shown] alone.
 */
data class EditedStation(val original: Station, val edit: StationEdit?) {
    /** The station as every screen shows it: each field edited in place of the source's. */
    val shown: Station
        get() =
            original.copy(
                name = edit?.name ?: original.name,
                favicon = edit?.favicon ?: original.favicon,
                homepage = edit?.homepage ?: original.homepage,
            )
}
