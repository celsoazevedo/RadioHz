# Changelog

The changes in each version of RadioHz, newest first. Each version has a heading with its version name, its version code and its release date, which reads "Unreleased" until the version is published. Under it, the changes are grouped as Added, Changed, Fixed and Removed, leaving out a group with nothing in it.

## 0.8.1 (version code 11) - 2027-01-02

### Changed

- The privacy policy is shorter and easier to read.
- The libraries the app is built with are up to date.

### Fixed

- In "History", the station you are listening to stays highlighted when you pause it or it reconnects.
- The notification and a ringing alarm's page change language as soon as you change the app's language.
- In "Alarms", a card no longer jumps with very large text, and logos load sooner in the list of stations.
- In "Alarms", an alarm's logo no longer stays faded after you turn the alarm off and on with its card open.
- "Recordings" and "Settings" show when an SD card or USB drive has been connected or removed.
- A recording cut off because its SD card or USB drive was removed can no longer be deleted by mistake, so it can be recovered.
- "Export backup" shows the current number of items when you come back to it.
- A change made just before leaving a page is no longer lost.
- Opening and closing pages quickly no longer closes the wrong page.
- Some icons and text are easier to read with Android's higher contrast settings.
- "Help", and the question before deleting a station, say correctly where recordings are saved.

## 0.8.0 (version code 10) - 2026-12-31

### Added

- Serbian in Latin letters.
- The app in Filipino shows stations popular in Tagalog.

### Changed

- An alarm that rings while the app is open shows as a card that stands out on every page, "Now playing" too, with larger buttons.

### Fixed

- In right-to-left languages, long station names line up with the rest of the list.
- The help on alarms calls the settings of Samsung, Xiaomi and Huawei phones by their current names, in most languages.
- A saved debug log no longer has the device's own network address in the messages of failed connections.

## 0.7.0 (version code 9) - 2026-12-30

### Added

- 19 more languages: Bengali, Bulgarian, Catalan, Croatian, Czech, Danish, Filipino, Finnish, Greek, Hungarian, Korean, Norwegian, Romanian, Serbian, Slovak, Swedish, Thai, Urdu and Vietnamese.

### Changed

- A logo that is not square is shown whole, with a margin in its own colour, where its sides would be cut off.
- Logos are downloaded again after 7 days, so that a station's new logo shows. "Clear cache" has the logos of favourites downloaded again too.
- When a station cannot be played, the app gets its latest details from Radio Browser and tries once more by itself if its address has changed.
- The app asks Radio Browser less often: favourites are checked at most once in 7 days, and the lists of languages and countries are kept for 7 days.

## 0.6.0 (version code 8) - 2026-12-30

### Added

- "Song artwork" in "Settings › Playback": the player shows the artwork some stations send for the song that is playing, in place of the station's logo. It is off by default.
- "Send play reports" in "Settings › Sources": switch it off, and Radio Browser is never told which stations you listen to.
- When the device you cast to cannot play a station, the station goes through this device by itself.
- "About" says which version of the app it is, "foss" or "play".
- On a keyboard, a clear ring shows what is selected.

### Changed

- Radio Browser is no longer told of each station as you play it. The stations you listened to are sent together, at most once a day.
- A recording goes on when the station changes its audio format, whatever the format. Before, only AAC stations did so.
- Recordings, backups and the debug log are named alike, with the time to the second.
- On tablets, open foldables and phones held sideways, the pages and the player line up, "Genres" and "Countries" are in two columns, and the player shows a larger logo.
- While casting goes through this device, the Cast icon has a small phone at its corner.
- Logos are kept larger, so they look sharper on large screens.

### Fixed

- The song shows as the artist and the title on many more stations, iHeart's and Bauer Media's among them. Advert markers and codes no longer show in its place.
- A station that changes its audio format goes on playing correctly.
- Recordings converted from 24-bit FLAC stations work on newer Android versions, and so does casting them with conversion.
- On Android 10, a station that sends Ogg FLAC songs one after another goes on playing.
- On a device held sideways, choosing a session with no songs in "History" no longer closes the app.
- Playing a station from a search closes the keyboard, which covered the mini player.
- The app no longer opens with a light flash when it is set to "Dark", or a dark one when set to "Light".
- Smaller fixes to the page of a ringing alarm, to keyboard use on tablets and to how rows line up.

## 0.5.1 (version code 7) - 2026-12-29

### Fixed

- Importing a backup keeps the number of songs of every listening session. Before, a session could lose a song that had started before it, as after pausing and playing within the first seconds.
- On Android 10, the alarm's notification no longer covers the page of a ringing alarm.
- The notification of an alarm started with "Try it" says "Test alarm", not the alarm's set time.
- Stopping an alarm on its full-screen page leaves its station paused in the player, as every other way to stop does.
- A Chromecast shows the name and logo of a station whose stream is HLS, as it does for other stations. Before, the screen stayed black while the station played.
- The Cast sheet's notes about Google Play services and the "Nearby devices" permission line up with the rest of the sheet.
- The debug log's lines about casting name a device by its name and model, and give "(IPv4 address)" or "(IPv6 address)" in place of a numeric address.

## 0.5.0 (version code 5) - 2026-12-28

### Added

- Cast to a Chromecast or a DLNA device, such as a TV or a speaker: tap the Cast button on "Now playing". On Android 17, the app asks for the "Nearby devices" permission the first time it looks for devices. Control it from the app, the notification or the device's remote. An alarm always rings on this device, and ends casting as it starts. To hide the button, switch "Cast" off in "Settings".
- "Play through this device": this device receives the station and sends it on, converted if needed, for stations the device you cast to cannot play. Choose the audio format and bitrate in "Settings › Cast options". It is always used while recording, so you can record while casting.
- Saved recordings play on the device you cast to, through this device. Seek and pause from the app.
- Two versions: the FOSS version, on GitHub, casts to Chromecasts with the app's own code; the Google Play version, on Google Play and GitHub, with Google's Cast library.
- "Debug log" in "About": when you switch it on, the app keeps a record of what it does, on this device only, to help find a problem. "Export debug log", under it, saves the record as a text file.

### Changed

- Texts that name a setting or a button put it in quotes, such as "Delete history".
- On a device with no alarm sounds of its own, the sound that rings in their place is three beeps every second. Before, it was mostly silence.

### Removed

- "Visit website" in the menu of "Now playing". The station's website is in "Station details".

### Fixed

- "Keep listening" on a ringing alarm shows only once the station plays. Before, it could end the alarm with a station that never started.
- An alarm whose station had failed earlier no longer starts with a moment of the device's alarm sound.
- The station no longer stops for a moment when you tap "Keep listening", or when an alarm takes over a station that plays.
- After moving to a new device while an alarm was snoozed, its next ring offers "Snooze" again.
- Windows opened from a sheet, such as "Custom length" in the sleep timer, keep their margins on devices whose maker restyles them.
- The names of Android's alarm switches in ten languages.

## 0.4.0 (version code 4) - 2026-12-25

### Added

- Alarms: wake up to a station, once or on the days you choose. Open Alarms from the menu, or press and hold a station and choose Set alarm. Each alarm has its own snooze, volume rise, length and vibration. Press and hold an alarm to select several, to delete them or turn them on or off together. Backups include your alarms.
- A ringing alarm shows on the lock screen, with Snooze, Stop and Keep listening. If the station does not play, the device's alarm sound rings instead.
- Settings has a section for alarms: turn them off, show or hide their tab, and choose what new alarms start with. The tab appears with your first alarm.
- Help says what to do if an alarm does not ring.

### Fixed

- A few texts in Arabic, Dutch and Ukrainian.

## 0.3.0 (version code 3) - 2026-12-21

### Added

- Edit any station's name, logo and website on this device, without changing Radio Browser or the Icecast directory: from Now playing, Station details, or by pressing and holding a station. Backups carry your edits.
- Press and hold a station in Stations to play it, edit it or add it to your favourites.
- "Your stations" at the bottom of Stations lists the stations you added.

### Changed

- Recording an AAC station that changes format in the middle of a stream now converts the recording from the change, and every later recording of that station from the start. A message says so, with a way to Recording options, and Recording details says what a recording was converted from.
- Station details shows View on Radio Browser first.
- Sizes are written one way everywhere, without a space: "636kB".
- Data no longer needed goes sooner: searches are kept for a day, Delete history also deletes searches and favourites' last-played times, Keep history and Keep recordings apply even while History or Recording is off, and the copy of a damaged database is deleted once it is repaired.

### Fixed

- AAC stations that change their sample rate or channels in the middle of a stream play at the right speed.
- Language can go back to Automatic.

## 0.2.0 (version code 2) - 2026-12-19

### Changed

- Search finds names with other words between the words you type: "BBC Scotland" finds "BBC Radio Scotland".
- The filters' Country and Language pages have a search bar, and offer your own country or language first. The sort moved out of the filters to a button over the search results.
- About lists Source code, Report a problem, Privacy policy and Licence first, and the open-source licences under "More".

## 0.1.0 (version code 1) - 2026-12-18

The first release.

### Added

- Stations from radio-browser.info: popular in your country, in your language and worldwide, by genre and by country, and search with filters. The Icecast directory too, if you switch it on.
- Playback in the background, with controls in the notification and on the lock screen, the song when the station sends it, and a sleep timer.
- Favourites, as a list or a grid of logos.
- History of the stations you listened to and the songs you heard.
- Recording, in the station's own format or converted to Opus, AAC or FLAC.
- Your own stations, added by their stream address.
- Backup export and import.
- Colour themes, English and 21 translations, and layouts for phones, tablets and foldables. Android 10 or later.
