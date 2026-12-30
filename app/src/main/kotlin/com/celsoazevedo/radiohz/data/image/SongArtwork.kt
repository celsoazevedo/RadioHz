package com.celsoazevedo.radiohz.data.image

import com.celsoazevedo.radiohz.data.model.Station

/**
 * What the logo store's image loader is asked for to show the picture a station sends for the song
 * on air (docs/data.md, song artwork): the picture at [address], or the one the document there
 * names ([isSongArtworkDocument]), fetched, checked and shrunk as a logo is, and kept in memory
 * only, or, when that picture cannot be had, the logo of [station], exactly as a request for the
 * station itself gives it.
 */
data class SongArtwork(val station: Station, val address: String)
