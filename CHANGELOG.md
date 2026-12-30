# Changelog

The changes in each version of RadioHz, newest first. Each version has a heading with its version name, its version code and its release date, which reads "Unreleased" until the version is published. Under it, the changes are grouped as Added, Changed, Fixed and Removed, leaving out a group with nothing in it.

## 0.6.0 (version code 8) - Unreleased

### Added

- "Song artwork" in "Settings › Playback": some stations send artwork for the song that is playing. When you switch this on, "Now playing", the player at the bottom and the notification show it in place of the station's logo. It uses a little more data. The pictures come from the station's server or one it names, and are not stored. It is off by default. "Only on Wi-Fi", under it, is on by default: on mobile data, the station's logo shows.
- "Send play reports" in "Settings › Sources": switch it off, and Radio Browser is never told which stations you listen to.
- On a keyboard, a clear ring shows what is selected, on every page and in every theme.
- When the device you cast to cannot play a station, or loads it for 30 seconds without playing, the station goes through this device by itself. A message says so, and whether it may use mobile data.
- "Retry" then has the device you cast to try the station by itself again.
- "About" says which version of the app it is: "foss", with only free software in it, or "play", with Google's Cast library.

### Changed

- While casting goes through this device, the Cast icon has a small phone at its corner, on "Now playing", in the mini player and in the "Cast" sheet. "Play through this device" in "Cast options" has the same icon.
- Radio Browser is no longer told of each station as you play it. The stations you listened to for at least 30 seconds are sent together, at most once a day and at least a day later, without the times.
- A recording goes on when the station changes its audio format, whatever the format, and also after a reconnect: the first file is saved, and the recording goes on, converted, in a second one. Before, only AAC stations did so, and other recordings stopped.
- A station that changes its audio format has its recordings converted from the start for 90 days after the last change. Then the app tries a copy again. Before, they were converted for ever.
- "Delete history" also deletes what the app remembers of stations that change their audio format, when "Listening history" or "Recordings" is ticked.
- Recordings, backups and the debug log are named alike, with the time to the second, such as "20261206-211405_KEXP_90.3_FM.aac", "RadioHz_Backup_20261206-211405.json" and "RadioHz_Log_20261206-211405.txt". Recordings made before keep their names.
- On tablets, open foldables and phones held sideways, the navigation rail, the pages and the player line up, with the same space between them, and lists run on to the bottom edge of the screen.
- "Genres" and "Countries" are in two columns on tablets, open foldables and phones held sideways.
- On a small tablet held upright, stations are in one column, so that their names have room.
- The player on tablets shows a larger station logo.
- A session's songs in "History" are shown as cards, as in "Tracks".
- On a foldable half open on a table, the card of a ringing alarm stays above the fold.
- Logos are kept at up to 1,280 pixels a side, up from 1,024, so they look sharper on large screens. A logo already stored stays as it is until it is downloaded again.
- The debug log's lines about what a Chromecast plays give how far into the stream it is.

### Fixed

- The song shows, and is saved in "Tracks", as the artist and the title on many stations whose streams send it in a form of their own. Before, iHeart's stations showed only the artist, or a line of codes; Bauer Media's, such as Planet Rock and KISS, showed the two the wrong way round; Virgin Radio Italy, R101, Radio Monte Carlo and RDS showed codes around the song; and RTL 102.5 showed "No song info".
- Advert markers, codes and placeholders sent in the song's place, such as "AD 5", "-" or "Unknown", no longer show as the song and are not saved in "Tracks".
- A song's title is no longer lost when the station's web address follows it, and codes for characters, a file's ending or "Now playing:" no longer show in it.
- A station whose MP3, Ogg Vorbis or Ogg FLAC stream changes its audio format goes on playing correctly. Before, the sound after the change could be wrong, or missing from a recording.
- Recordings converted from 24-bit FLAC stations work on newer Android versions. Before, the recording stopped at once with nothing saved. Casting these stations with conversion works too.
- On Android 10, a station that sends Ogg FLAC songs one after another goes on playing, and its converted recordings are whole. Before, the sound could stop after the first song.
- On a device held sideways, choosing a session with no songs in "History", or deleting its songs while they show, no longer closes the app.
- Playing a station from a search closes the keyboard, which covered the mini player.
- Text that comes very fast, as from a keyboard that enters whole words, no longer comes out scrambled when adding or editing a station.
- On Android 12 and later, the app no longer opens with a light flash when it is set to "Dark" on a device in light mode, or a dark one the other way round.
- On Android 10 and 11, the icons of the status and navigation bars stay readable when the device's dark theme changes while the app is open.
- The page of a ringing alarm no longer flashes white as it wakes the screen in light mode.
- At night, the stars behind a ringing alarm keep clear of its title and day.
- On an open foldable held sideways, a sliver of sun no longer shows behind the card of a ringing alarm.
- With a keyboard, the selected row is no longer hidden behind the navigation bar on tablets, and "Help" scrolls.
- The titles of songs in "History › Tracks", and in a listening session, line up whatever the width of their times.
- The titles of rows with a switch or a checkbox, and of the choices of an alarm, have the same size and weight as those of other rows.
- The privacy policy says that history and recordings are deleted by age whether "History" and "Recording" are on or off.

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
