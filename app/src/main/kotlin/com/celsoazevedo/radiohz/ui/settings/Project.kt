package com.celsoazevedo.radiohz.ui.settings

import android.net.Uri

/** The project's repository: About's Source code. */
internal const val SOURCE_CODE_ADDRESS = "https://github.com/celsoazevedo/RadioHz"

/**
 * The app's privacy policy, the repository's PRIVACY.md on its website: About's Privacy policy, and
 * the address given to Google Play (docs/release.md, Google Play).
 */
internal const val PRIVACY_POLICY_ADDRESS = "$SOURCE_CODE_ADDRESS/blob/main/PRIVACY.md"

/**
 * radio-browser's website: About's Radio Browser, which opens it in the browser. The app sends
 * radio-browser nothing itself.
 */
internal const val RADIO_BROWSER_ADDRESS = "https://www.radio-browser.info"

/**
 * radio-browser's page for adding a station: after a station the user adds is saved, and in
 * Settings › Sources. The app opens it in the browser and sends radio-browser nothing itself.
 */
internal const val RADIO_BROWSER_ADD_ADDRESS = "$RADIO_BROWSER_ADDRESS/add"

/**
 * radio-browser's address as About's Radio Browser shows it, with a zero-width space after its
 * hyphen, the place it may wrap: Android's line breaker does not break after a hyphen inside a
 * word, leaving that to hyphenation, which the app's text does not use, so on a small phone at
 * 200%, beside the item's icon, "radio-browser.info", too long for the line, would break inside
 * "info".
 */
internal const val RADIO_BROWSER_SHOWN_ADDRESS = "radio-\u200Bbrowser.info"

/**
 * The Icecast directory's website: About's Icecast directory, which opens it in the browser. The
 * app's download of its list is another address (`ICECAST_LIST_ADDRESS` in `data.api`).
 */
internal const val ICECAST_DIRECTORY_ADDRESS = "https://dir.xiph.org"

/**
 * radio-browser's page of the station with the ID [stationId], its `stationuuid`: Now playing's
 * View on radio-browser. The site shows a station's details at `history/<stationuuid>`, the route
 * its station lists link to (www.radio-browser.info's router). The app opens it in the browser and
 * fetches nothing itself.
 */
internal fun radioBrowserStationAddress(stationId: String): String =
    Uri.parse("$RADIO_BROWSER_ADDRESS/history").buildUpon().appendPath(stationId).build().toString()

/** The project's issue tracker: About's Report a problem. */
internal const val ISSUES_ADDRESS = "$SOURCE_CODE_ADDRESS/issues"

/**
 * The SPDX identifier of the app's licence: About's Licence. The build copies the repository's
 * LICENSE file into the app as its text (app/build.gradle.kts, appLicenceText).
 */
internal const val APP_LICENCE = "MIT"

/** Where the build's licence check bundles the list of libraries and their licences. */
internal const val LICENCES_ASSET = "app/cash/licensee/artifacts.json"

/** Where the text of the licence with the SPDX identifier [licence] is bundled. */
internal fun licenceTextAsset(licence: String) = "licences/$licence.txt"
