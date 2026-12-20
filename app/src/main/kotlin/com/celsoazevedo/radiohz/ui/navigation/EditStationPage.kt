package com.celsoazevedo.radiohz.ui.navigation

import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.data.model.StationSource

/**
 * The page Edit station opens for [station], from Now playing's menu, a favourite's menu and
 * Station details alike (docs/features/player.md, actions): the form of a station the user added,
 * Stream address included, or the Edit station page of one from radio-browser or the Icecast
 * directory.
 */
fun editStationPage(station: Station): Destination =
    if (station.source == StationSource.Own) {
        Destination.StationForm(station.id)
    } else {
        Destination.EditStation(station.id)
    }
