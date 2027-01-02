# Privacy policy

RadioHz is an internet radio app for Android. It has no accounts, no ads, no analytics and no crash reports. The developer runs no servers and receives nothing from the app.

This policy covers both versions of the app, FOSS and Google Play.

## Who the app contacts

Each service below sees your IP address, and the app's name and version.

- **Radio Browser** (radio-browser.info) is the directory of stations. It receives your searches, and your country and language to list stations for you. It also receives which of its stations you open and play. From time to time the app asks it for the latest details of your favourites, without saying that they are your favourites. To stop reporting what you play, switch off "Send play reports" in "Settings › Sources".
- **Stations** receive the request for their stream when you play or add them.
- **The websites that host logos** receive the request for each logo.
- **The servers of song pictures** may learn which song and station you are listening to. This is off unless you switch on "Song artwork" in "Settings › Playback".
- **The Icecast directory** (dir.xiph.org) is another list of stations. The app downloads the list, and sends nothing about you or your searches. This is off unless you switch it on in "Settings › Sources".

Connections to the two directories are encrypted. Streams, logos and song pictures may not be, as that depends on the station.

## Casting

While the list of devices to cast to is open, the app looks for them on your local network. The device you choose receives the station's name, logo and address, or the sound itself from this device. This may not be encrypted.

The Google Play version uses Google's Cast library to cast to a Chromecast. Google says that it sends Google anonymous data about casting, which cannot be turned off. See [what the library sends](https://developers.google.com/cast/docs/android_sender/data_disclosure) and [Google's privacy policy](https://policies.google.com/privacy). The FOSS version does not include this library.

## What is kept on your device

- Your settings, favourites, alarms, and the stations you added or edited.
- The stations you listened to and the songs you heard, unless you switch off "History".
- Saved lists of stations, searches and logos.
- Your recordings and backups, where you choose to save them. Other apps may be able to open them. The app does not upload them.
- A debug log, only if you switch it on in "About". It can name the stations you play, your settings and your devices, so think about who you send it to.

Android's cloud backup does not include the app's data. Android's transfer to a new device copies your settings, favourites and history, but not your recordings.

## How to delete it

- **History:** use "Delete history" in "Settings". The app keeps 3 months of history, unless you choose another period in "Keep history".
- **Saved lists, searches and most logos:** use "Clear cache" in "Settings".
- **Recordings:** delete them in "History › Recordings", or all at once in "Settings".
- **Everything else:** remove it in the app, or uninstall the app. Recordings and backups stay until you delete them.

The services above may keep what they receive, under their own rules.

## Permissions

| Permission | Why |
|---|---|
| Internet and network state | To play stations, and to wait when the connection drops |
| Local network | To find devices to cast to, and connect to them |
| Running in the background and keeping the device awake | To play, record and ring alarms with the screen off |
| Alarms, start-up, notifications, full screen and vibration | To ring your alarms on time, over the lock screen and after a restart |

The app asks for no location, storage, microphone or contacts permission.

## Questions

Developer: Celso Azevedo. Ask in the project's issue tracker: https://github.com/celsoazevedo/RadioHz/issues. How the app stores and requests data, in technical detail, is in [docs/data.md](docs/data.md).
