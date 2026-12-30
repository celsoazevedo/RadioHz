# Privacy policy

RadioHz is an internet radio app for Android. This policy covers both versions of the app built from this repository: the FOSS version, on GitHub, and the Google Play version, on Google Play and GitHub, which includes Google's Cast library ([below](#the-google-play-version)). The app itself has no accounts, no analytics, no crash reporting and no ads. The developer runs no server and receives nothing from the app.

## What leaves the device

The app contacts only the services below. Each request carries your IP address, as any internet request does, and the User-Agent `RadioHz/<version>`. On your local network, it also connects to the devices you cast to ([Casting](#casting)).

| Who | What they receive | When |
|---|---|---|
| Radio Browser (radio-browser.info) | The lists and searches you ask for (a country, language or genre, and the text you search for); the IDs of your favourites from Radio Browser, to check them; a station's ID when you open its details or it fails to play; and, unless you switch off "Send play reports" in "Settings › Sources", the IDs of its stations that you, or an alarm, played for at least 30 seconds, without the times you listened. Radio Browser counts them for its lists of popular stations. Nothing about stations you add yourself or play from the Icecast directory | When "Stations" is shown, for its lists, where the saved ones are out of date, and when you open other lists or search; the favourites check at most once a day, when you open the app; the stations played together, at most once a day, when you open the app, and at least a day after you played them |
| The station, and any playlist host | The request for its stream | While a station plays, and for a few seconds when you add or edit a station, to try its address |
| The logo's host | The request for the logo | When a logo is shown that is not yet stored on the device |
| The Icecast directory (dir.xiph.org) | A request for its list of streams, with nothing about you, your searches or your stations | Only if you switch it on in "Settings › Sources" |

Radio Browser and the Icecast directory are always reached over HTTPS. Streams, playlists and logos are fetched from the address the station gives, which may be plain HTTP. Your country (from the SIM, the network or the device's region, unless you choose one in "Settings") and the app's language leave the device only in requests for lists of stations, such as the popular ones that "Stations" shows. Radio Browser's server names are looked up through your device's own DNS resolver.

Links (a station's website, Radio Browser, the source code) open in your browser, and a recording you share goes only where you send it.

## Casting

When you cast to a Chromecast or DLNA device on your local network, it gets the station's address, name, logo and details, and fetches the station itself. With "Play through this device" on, while recording, or for a saved recording, this device sends it the sound and logo instead, over your local network only. DLNA connections, and what this device sends, are not encrypted.

## The Google Play version

This version casts to a Chromecast with Google's Cast library, part of Google Play services, which the app loads only when you look for a device. Google says the library sends Google anonymous data about how casting works, which cannot be turned off ([Google's page](https://developers.google.com/cast/docs/android_sender/data_disclosure)). Google Play services is covered by [Google's privacy policy](https://policies.google.com/privacy).

## Permissions

| Permission | Why |
|---|---|
| Internet access | To reach the services above |
| Local network access | To find devices to cast to and connect to them |
| Network state | To wait for the network instead of failing, and to tell Wi-Fi apart for the Icecast directory |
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

In the app's private storage: your settings, favourites, the stations you added and their logos, the names, logos and websites you gave stations, your alarms, listening history and the songs heard (unless "History" is switched off), the stations you played that Radio Browser is still to be told of (unless "Send play reports" is switched off), saved station lists and logos, the Icecast directory's list while it is switched on, the list of recordings, which of the stations you recorded change their audio format or need converting, and, if the database is ever damaged, one copy of it, kept aside only until the app has read your data back from it.

If you switch on "Debug log" in "About", the app also keeps a record of what it does, such as the stations it plays, its alarms, and the names and models of the devices it finds and casts to. It stays on the device unless you save it with "Export debug log" and send it to someone, and switching it off deletes it.

The times and choices of your alarms, without their stations, are also kept where the app can read them before you first unlock the device after a restart, so that an alarm rings then too.

In shared storage: recordings, in `Music/RadioHz` on the device, on an SD card or a USB drive, or in a folder you choose. Other apps, such as file managers and music players, can see them, and they stay when the app is uninstalled. The app refuses a folder from a cloud service, so recordings never leave the device and the storage attached to it. Backups are saved only where you choose, with "Export backup". They hold what you tick of your settings, favourites, the stations you added, the names, logos and websites you gave stations, your alarms, listening history and songs heard, but no recordings.

Android's cloud backup is off. Moving to a new device with Android's device-to-device transfer copies your settings, the app's database and the logos you chose, but not recordings or other logos.

## How long it is kept, and how to delete it

- Listening history and songs heard: 3 months, or as long as you choose with "Keep history" in "Settings", or until you delete them in "History" or "Settings". Switching "History" off stops saving them; what was saved is still deleted by age, or when you delete it.
- The stations Radio Browser is still to be told of: until they are sent, or until you delete your listening history with "Delete history" or switch off "Send play reports". Only their IDs are kept, whether each is ready to be sent, and one time, when they were last made ready.
- Favourites, the stations you added, the names, logos and websites you gave stations, alarms, and settings: until you remove or change them.
- Saved station lists: deleted when not opened for 30 days, search results when not opened for a day; "Settings › Clear cache" deletes them at once, with the saved logos other than those of your favourites and the images you chose from the device.
- Recordings: until you delete them, or until they are older than the period you choose with "Keep recordings", whether "Recording" is on or off. Backups: until you delete them.
- Which of the stations you recorded change their audio format or need converting: until you use "Delete history" with "Listening history" or "Recordings" ticked.
- Uninstalling the app or clearing its data deletes everything in its private storage. Recordings and backups stay.

The developer keeps nothing, since nothing reaches the developer. Radio Browser, the Icecast directory, and the stations and logo hosts may keep what they receive, such as in their logs, under their own rules.

## Questions

Developer: Celso Azevedo. Ask about this policy in the project's issue tracker: https://github.com/celsoazevedo/RadioHz/issues.
