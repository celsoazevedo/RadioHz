package com.celsoazevedo.radiohz.data.image

import androidx.annotation.DrawableRes
import com.celsoazevedo.radiohz.R

/*
 * What a station without a logo shows (docs/design-system.md, station logos): the app's radio icon
 * in white, centred, on a colour derived from the station. Screens draw it with one composable in
 * ui.components; the image loader draws the same for the media session's artwork. Both take the
 * icon, its size, its colour and the colour behind it from here.
 */

/** The icon a station without a logo shows: the Stations tab's filled radio. */
@DrawableRes val NO_LOGO_ICON = R.drawable.ic_radio_filled

/**
 * The icon's side as a share of the logo's side. Both drawings use it, so the icon looks the same
 * on screen and in the notification.
 */
const val NO_LOGO_ICON_SHARE = 0.5f

/** The icon's colour, as ARGB: white. Both drawings use it. */
const val NO_LOGO_ICON_COLOUR = 0xFFFFFFFF.toInt()

/**
 * The colour behind the icon of the station with [stationId], as ARGB. The same station always gets
 * the same colour. The icon's white on every colour has a contrast of at least 3:1, and none is
 * red, which the app keeps for recording.
 */
fun noLogoColour(stationId: String): Int =
    NO_LOGO_COLOURS[Math.floorMod(stationId.hashCode(), NO_LOGO_COLOURS.size)]

/** Slate, berry, blue, green, orange, violet, gold, teal: the design's colours behind the icon. */
internal val NO_LOGO_COLOURS =
    listOf(
        0xFF2E3A46.toInt(),
        0xFFC8366E.toInt(),
        0xFF3C6CB4.toInt(),
        0xFF437A37.toInt(),
        0xFFA85A25.toInt(),
        0xFF6A4BA6.toInt(),
        0xFF8A6A1F.toInt(),
        0xFF15767A.toInt(),
    )
