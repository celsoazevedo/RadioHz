# Privacy policy

RadioHz is an internet radio app for Android. This policy covers both versions of the app built from this repository: the FOSS version, on GitHub, and the Google Play version, on Google Play and GitHub, which includes Google's Cast library ([below](#the-google-play-version)). The app itself has no accounts, no analytics, no crash reporting and no ads. The developer runs no server and receives nothing from the app.

## What leaves the device

The app contacts only the services below. Each request carries your IP address, as any internet request does, and the User-Agent `RadioHz/<version>`. On your local network, it also connects to the devices you cast to ([Casting](#casting)).

| Who | What they receive | When |
|---|---|---|
| Radio Browser (radio-browser.info) | The lists and searches you ask for (a country, language or genre, and the text you search for); the IDs of your favourites from Radio Browser, to check them; a station's ID when you open its details or it fails to play; and play reports, the IDs of its stations the app played for at least 30 seconds, which Radio Browser counts for its lists of popular stations, unless you switch off "Send play reports" in "Settings › Sources". Nothing about stations you add yourself or play from the Icecast directory | When "Stations" is shown, for its lists, where the saved ones are out of date, and when you open other lists or search; the favourites check at most once in 7 days, when you open the app; play reports together, at most once a day, at least a day after the stations played |
| The station, and any playlist host | The request for its stream | While a station plays, and for a few seconds when you add or edit a station, to try its address |
| The logo's host | The request for the logo and, for one stored before, the time it was stored, so that the host can answer that it has not changed | When a logo is shown that is not yet stored on the device, or that was stored 7 days ago or more |
| The server of a song's picture: the station's, or that of a company it uses | The request for the picture, from which it may tell which song and station you are listening to. For Bauer Media's stations, Bauer's server (listenapi.planetradio.co.uk) first gets, for each song, the request for a short document that names the picture, and may tell the same | Only if you switch "Song artwork" on in "Settings › Playback" and, while "Only on Wi-Fi" under it is on, only on a network that is not metered: while a station plays, for each song it sends a picture for, unless the app still has the picture in memory |
| The Icecast directory (dir.xiph.org) | A request for its list of streams, with nothing about you, your searches or your stations | Only if you switch it on in "Settings › Sources" |

Radio Browser and the Icecast directory are always reached over HTTPS. Streams, playlists and logos are fetched from the address the station gives, and songs' pictures from the one its stream gives or Bauer's document names; any of these may be plain HTTP. Your country (from the SIM, the network or the device's region, unless you choose one in "Settings") and the app's language leave the device only in requests for lists of stations, such as the popular ones that "Stations" shows. Radio Browser's server names are looked up through your device's own DNS resolver.

Links (a station's website, Radio Browser, the source code) open in your browser, and a recording you share goes only where you send it.

## Casting

When you cast to a Chromecast or DLNA device on your local network, it gets the station's address, name, logo and details, and fetches the station itself. With "Play through this device" on, while recording, for a saved recording, or for a station the other device cannot play by itself, this device sends it the sound and logo instead, over your local network only. DLNA connections, and what this device sends, are not encrypted.

## The Google Play version

This version casts to a Chromecast with Google's Cast library, part of Google Play services, which the app loads only when you look for a device. Google says the library sends Google anonymous data about how casting works, which cannot be turned off ([Google's page](https://developers.google.com/cast/docs/android_sender/data_disclosure)). Google Play services is covered by [Google's privacy policy](https://policies.google.com/privacy).

## Permissions

| Permission | Why |
|---|---|
| Internet access | To reach the services above |
| Local network access | To find devices to cast to and connect to them |
| Network state | To wait for the network instead of failing, and to tell Wi-Fi apart for the Icecast directory and songs' pictures |
| Keep the device awake | So playback, recording and alarms continue with the screen off |
| Foreground service (media playback) | So the station keeps playing while you use other apps, and an alarm while it rings |
| Exact alarms (Android's "Alarms & reminders") | To ring your alarms on time |
| Run at start-up | To set your alarms again after the device restarts |
| Notifications | To show an alarm as it rings, with "Snooze" and "Stop", and to tell you of a missed one. Asked for only once you save an alarm |
| Full-screen notifications | To show an alarm over the lock screen as it rings |
| Vibration | For an alarm you set to vibrate |
| A permission the app defines for itself | Added by Android's libraries, so that other apps cannot call the app's own receivers |

The app asks for no location, storage, microphone or contacts permission.

## What is stored on the device

In the app's private storage: your settings, favourites, the stations you added and their logos, the names, logos and websites you gave stations, your alarms, listening history and the songs heard (unless "History" is switched off), the play reports not yet sent, saved station lists and logos, the Icecast directory's list while it is switched on, the list of recordings, which of the stations you recorded change their audio format or need converting, and, if the database is ever damaged, one copy of it, kept aside only until the app has read your data back from it. Songs' pictures are not stored: the app keeps them only in memory, while it runs.

If you switch on "Debug log" in "About", the app also keeps a record of what it does, such as the stations it plays, its alarms, and the names and models of the devices it finds and casts to. It stays on the device unless you save it with "Export debug log" and send it to someone, and switching it off deletes it.

The times and choices of your alarms, without their stations, are also kept where the app can read them before you first unlock the device after a restart, so that an alarm rings then too.

In shared storage: recordings, in `Music/RadioHz` on the device, on an SD card or a USB drive, or in a folder you choose. Other apps, such as file managers and music players, can see them, and they stay when the app is uninstalled. The app refuses a folder from a cloud service, so recordings never leave the device and the storage attached to it. Backups are saved only where you choose, with "Export backup". They hold what you tick of your settings, favourites, the stations you added, the names, logos and websites you gave stations, your alarms, listening history and songs heard, but no recordings.

Android's cloud backup is off. Moving to a new device with Android's device-to-device transfer copies your settings, the app's database and the logos you chose, but not recordings or other logos.

## How long it is kept, and how to delete it

- Listening history and songs heard: 3 months, or as long as you choose with "Keep history" in "Settings", or until you delete them in "History" or "Settings". Switching "History" off stops saving them; what was saved is still deleted by age, or when you delete it.
- Play reports not yet sent: until they are sent, or until you delete your listening history or switch off "Send play reports". They hold the stations' IDs, not when they played.
- Favourites, the stations you added, the names, logos and websites you gave stations, alarms, and settings: until you remove or change them.
- Saved station lists: deleted when not opened for 30 days, search results when not opened for a day; "Settings › Clear cache" deletes them at once, with the saved logos other than those of your favourites and the images you chose from the device.
- Recordings: until you delete them, or until they are older than the period you choose with "Keep recordings", whether "Recording" is on or off. Backups: until you delete them.
- Which of the stations you recorded change their audio format or need converting: until you use "Delete history" with "Listening history" or "Recordings" ticked.
- Uninstalling the app or clearing its data deletes everything in its private storage. Recordings and backups stay.

The developer keeps nothing, since nothing reaches the developer. Radio Browser, the Icecast directory, the stations, and the servers of logos and songs' pictures may keep what they receive, such as in their logs, under their own rules.

## Questions

Developer: Celso Azevedo. Ask about this policy in the project's issue tracker: https://github.com/celsoazevedo/RadioHz/issues.
