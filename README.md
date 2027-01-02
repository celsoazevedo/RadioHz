<div align="center">
  <img src="https://www.celsoazevedo.com/files/badges/radiohz-icon.svg" width="128" height="128" alt="RadioHz icon">
  <h1>RadioHz</h1>
  <p>An Android app for listening to internet radio stations, using the <a href="https://www.radio-browser.info/">radio-browser.info</a> directory. Built using AI.</p>
  <p><a href="https://github.com/celsoazevedo/RadioHz/releases/latest"><img src="https://www.celsoazevedo.com/files/badges/button-github.svg" height="50" alt="Get RadioHz on GitHub"></a> <a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/celsoazevedo/RadioHz"><img src="https://www.celsoazevedo.com/files/badges/button-obtainium.svg" height="50" alt="Get RadioHz on Obtainium"></a> <a href="https://www.celsoazevedo.com/apps/radiohz/play-test/"><img src="https://www.celsoazevedo.com/files/badges/button-google-play.svg" height="50" alt="Get RadioHz on Google Play"></a></p>
</div>

## Another radio app?

There are many radio apps, but they did not work the way I wanted them to, so I built this one for me and my father. It works in a way I'm familiar with and has the features I need. That's why it exists.

Main points:

- **Stations** from [radio-browser.info](https://www.radio-browser.info/), and from the Icecast directory if you switch it on.
- **Favourites**, shown as a list or as a grid of logos.
- **History** of the stations you listened to, and of the songs you heard when the station sends them.
- **Recording.** Save your streams: in the station's own format with no loss of quality (MP3, AAC, Opus, Vorbis or FLAC), or converted to the format you prefer (Opus, AAC or FLAC). Recordings are saved to `Music/RadioHz` on the device or to a folder on an SD card or a USB drive.
- **Sleep timer**, in case you fall asleep.
- **Alarms**, to wake up to a station.
- **Cast** to a Chromecast or a DLNA device, such as a TV or a speaker.
- **Add your own stations** locally, in case they're not on the directory.
- **Local first**: stations and lists are kept on the device, so they still play if a station leaves the directory, or if Radio Browser or the Icecast directory is offline.
- **Export and import** of your data.

History, recording, alarms and casting can be disabled in the app settings if you don't want them.

[PRIVACY.md](PRIVACY.md) lists what leaves the device and what is stored on it.

## Two versions

RadioHz comes in two versions, which differ only in how they cast to a Chromecast:

- The FOSS version, on GitHub (`RadioHz-<version>.apk`): the app's own code, with no code from Google.
- The Google Play version, on Google Play and GitHub (`RadioHz-<version>-play.apk`): Google's Cast library, which needs Google Play services.

Both have the same app ID and signing key, so you can switch between them and keep your data.

## Screenshots

<p align="center">
  <img src="fastlane/metadata/android/en-GB/images/phoneScreenshots/1.png" width="250" alt="Stations"> <img src="fastlane/metadata/android/en-GB/images/phoneScreenshots/2.png" width="250" alt="Favourites as a grid of logos"> <img src="fastlane/metadata/android/en-GB/images/phoneScreenshots/3.png" width="250" alt="Now playing, light and dark"> <img src="fastlane/metadata/android/en-GB/images/phoneScreenshots/4.png" width="250" alt="History"> <img src="fastlane/metadata/android/en-GB/images/phoneScreenshots/5.png" width="250" alt="Alarms"> <img src="fastlane/metadata/android/en-GB/images/phoneScreenshots/6.png" width="250" alt="Appearance, dark in blue and pure black in lime">
</p>

## Contributing

Read [CONTRIBUTING.md](CONTRIBUTING.md) first; AI agents start at [AGENTS.md](AGENTS.md). [docs/](docs/README.md) says how the app works and how it is built, and is kept in step with the code. [CHANGELOG.md](CHANGELOG.md) lists each version's changes, and [SECURITY.md](SECURITY.md) says how to report a vulnerability.

## Building

You need Git, JDK 25 (`JAVA_HOME`) and the Android SDK with the API 37.2 platform and build tools 36.0.0 (`ANDROID_HOME`, or `sdk.dir` in `local.properties`). Build from a clone: some checks ask Git for the list of files. Anywhere but on macOS on Apple silicon, add `-Proborazzi.test.verify=false` to `check`: the screenshots it compares are drawn slightly differently there.

```sh
./gradlew check                # every check; a change is finished when it passes
./gradlew assembleFossRelease  # the FOSS version's APK, shrunk with R8 and unsigned
./gradlew assemblePlayRelease  # the same for the Google Play version
```

## Licence

RadioHz is released under the MIT License; the full text is in [LICENSE](LICENSE).

SPDX-License-Identifier: MIT
