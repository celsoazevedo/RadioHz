# Release

## Versions

| | Rule |
|---|---|
| Version name | [Semantic Versioning 2.0.0](https://semver.org/): `MAJOR.MINOR.PATCH` |
| First release | Version name `0.1.0`, version code 1 |
| Each release | The version code goes up by one. Code 6 is 0.5.0 again, uploaded to Google Play alone, so 0.5.1 has code 7 |
| PATCH | A release that only fixes faults: `0.1.1` |
| MINOR | A release that adds features or changes behaviour, PATCH back to 0: `0.2.0` |
| MAJOR | `1.0.0` when the owner declares the app stable. From then on, MAJOR goes up when a release drops something users rely on, such as reading the backups of an earlier version or a feature, and MINOR and PATCH go back to 0. While MAJOR is 0, anything may change in a MINOR release |

## Flavours

The app is built in two product flavours, which differ only in how they cast to a Chromecast. Everything else, DLNA and casting through the phone included, is shared code in `app/src/main`.

| Flavour | Casts to a Chromecast with | Published on |
|---|---|---|
| `foss` | The app's own client of the Cast protocol (`app/src/foss`), with no Google code | GitHub, as `RadioHz-<version>.apk`, and F-Droid |
| `play` | Google's Cast library, `play-services-cast-framework`, with AndroidX's media router (`app/src/play`); it needs Google Play services on the phone | Google Play, from an app bundle, and GitHub, as `RadioHz-<version>-play.apk` |

Both releases are one app: the same app ID, version name and code, launcher name and signing key ([Signing](#signing)), so either installs over the other as an update and keeps the settings, the database and the recordings. The flavours' own tests are in `app/src/testFoss` and `app/src/testPlay`.

## Build types

- `debug`: for development. Both flavours' debug builds share the app ID.
- `release`: shrunk and optimized with R8, which renames classes. Exception classes, the app's and the libraries', keep their names (`app/proguard-rules.pro`), as the debug log gives them to say what failed ([settings-and-menu.md](features/settings-and-menu.md#the-debug-log)).
- `preview`: a test build of the release, which installs beside it. It is built as the release is (`initWith(release)`: R8, resource shrinking, the same rules, not debuggable), so it behaves as the release does, and every guard that tells a debug build apart treats it as a release. It differs in four things: its app ID is `com.celsoazevedo.radiohz.preview` (`foss`) or `com.celsoazevedo.radiohz.play.preview` (`play`, set in `androidComponents` in `app/build.gradle.kts`), so the two versions' previews install side by side; its version name ends in `-preview`; its name under the launcher icon and in About is "RadioHz Preview" (`app/src/preview/res`) or "RadioHz Play Preview" (`app/src/playPreview/res`); and it is signed with the building machine's debug key, so each preview built on one machine updates the last. Every name built from the app ID follows it (`${applicationId}` in the manifest), and the settings, the database and the recordings are the preview's own. Its APK keeps the files the release leaves out ([Building](#building)); nothing in it reads them. `./gradlew check` compiles, lints and tests only the debug builds, so the preview adds no second run of them, and F-Droid builds the `foss` release alone. How to build and install one: [testing.md](testing.md#other-commands).

## Building

- The build needs JDK 25, which `gradle/gradle-daemon-jvm.properties` asks Gradle for. F-Droid's scanner deletes that file before it builds, with `gradlew`, `gradlew.bat` and the wrapper jar (fdroidserver's `scanner.py`), so the F-Droid recipe installs and selects JDK 25 itself ([F-Droid](#f-droid)).
- The release APK leaves out AGP's version-control information (`META-INF/version-control-info.textproto`), so that its bytes are the same however the source was checked out, in a plain clone or a Git worktree, and a build can be reproduced.
- It also leaves out files that nothing in the shrunk app reads, which the debug build keeps for tools: kotlinx-coroutines' `DebugProbesKt.bin`, read only by its debug agent through JVM instrumentation; Kotlin's `kotlin/*.kotlin_builtins`, read only by kotlin-reflect, which the app does not ship; and DataStore's `libdatastore_shared_counter.so`, loaded only for a multi-process store. The app's store is single-process.
- `BuildRuleTest` fails if the release build keeps any of these, or the dependency information block ([Channels](#channels)), or if main code uses a multi-process store. It also fails if the preview is not built from the release with the `.preview` suffix and the debug key, or if the release sets an app ID suffix, a version name suffix or a signing configuration: what is published is the release build type alone, unsigned until signed by hand ([The APK](#the-apk)). It fails if the release lets R8 rename exception classes. It fails too if a flavour sets an app ID, a suffix, a version or a signing configuration, so that both releases stay one app, if the `play` preview does not get its own app ID, or if either preview's launcher name is not its own ([Build types](#build-types)).

## Android versions

| | API level |
|---|---|
| Minimum | 29 (Android 10) |
| Target | 37 (Android 17), ahead of Google Play, which has required 36 since 31 August 2026 |
| Compile | 37, which the current libraries require |

What targeting Android 17 changes for the app is in [playback.md](playback.md#the-player-and-its-service) (sound in the background) and [testing.md](testing.md) (the emulator suite on Android 17; the JVM tests on API 36).

## App ID

`com.celsoazevedo.radiohz`, set in one place. It is provisional and must be confirmed before the first release: it cannot change afterwards.

## Signing

- One signing key for every channel, made once with the owner, kept outside the repository, with a backup.
- The key: alias `radiohz`, RSA 4096, valid for 50 years. Its certificate's SHA-256 fingerprint, which every signed APK must show and which is public:

  ```
  9E:38:A2:5D:FB:91:29:46:ED:C6:FB:29:64:80:B6:84:DA:12:D1:D4:D9:26:CE:91:7C:05:34:FB:5E:B0:30:E1
  ```

- Both flavours' APKs are signed with it ([Flavours](#flavours)).
- The same key is uploaded to Google Play App Signing, rather than letting Google create one. Play enrols a new app with keys Google generates; the key is changed under Play app signing, Change key, "Provide a copy of your app signing key", which Play allows only "before a release is rolled out in the open testing or production track" ([Play App Signing](https://support.google.com/googleplay/android-developer/answer/9842756)). Change it before the first release on any track, so that no tester has a copy signed with another key.
- Google Play takes the app bundle signed with a second key, the upload key, kept as the signing key is. Play advises that "your upload key and app signing key should be different", and can reset a lost upload key.
- F-Droid is asked for reproducible builds signed with it.
- Android developer verification registers the app ID with the key's SHA-256 fingerprint ([Channels](#channels)). Google's answer: "If you lose your signing key you won't be able to register your packages" ([FAQ](https://developer.android.com/developer-verification/guides/faq)).

Why: Android only installs an update signed with the same key. With different keys per channel, users could not move between the APK, Google Play and F-Droid without uninstalling, and a reinstalled app no longer lists its earlier recordings ([playback.md](playback.md#uninstalling-and-clearing-data)).

## Publishing a release

The steps for every release, the first included.

### The APK

1. Set the version in `app/build.gradle.kts` ([Versions](#versions)), commit, and tag that commit `v<version name>`, `v0.1.0` first ([F-Droid](#f-droid)). A tag is never moved or reused.
2. Build both flavours' APKs from a clean checkout of the tag, with no local changes and no earlier build output, on JDK 25: `./gradlew assembleFossRelease assemblePlayRelease`. F-Droid's Reproducible Builds page asks for "release APKs built after tagging, from a clean tree at the actual tagged commit". The build writes `app/build/outputs/apk/foss/release/app-foss-release-unsigned.apk` and `app/build/outputs/apk/play/release/app-play-release-unsigned.apk`, already aligned: `zipalign -c -P 16 -v 4` passes on them, so no `zipalign` is run.
3. Sign each with `apksigner` from build-tools 34.0.0 (`sdkmanager "build-tools;34.0.0"`): `<SDK>/build-tools/34.0.0/apksigner sign --ks <keystore> --ks-key-alias <alias> --out RadioHz-<version name>.apk app/build/outputs/apk/foss/release/app-foss-release-unsigned.apk`, and the same with `--out RadioHz-<version name>-play.apk` for `app/build/outputs/apk/play/release/app-play-release-unsigned.apk`. F-Droid's page: "Using `apksigner` from build-tools version 34 produces APKs verifiable by apksigcopier, but newer versions will fail." Use 34 while the page says so ([Reproducible Builds](https://f-droid.org/en/docs/Reproducible_Builds/)).
4. Change nothing in the signed files: no `zipalign` after signing. Android's page: "If you sign your APK using `apksigner` and make further changes to the APK, the APK's signature is invalidated" ([apksigner](https://developer.android.com/tools/apksigner)). Check each with `apksigner verify --print-certs RadioHz-<version name>.apk` (and `RadioHz-<version name>-play.apk`): it must verify, and its line "Signer #1 certificate SHA-256 digest" must equal the key's fingerprint, the value of the recipe's `AllowedAPKSigningKeys`.
5. Walk the main flows on both previews built from the tag (`./gradlew assembleFossPreview assemblePlayPreview`, which install side by side), on Android 10, 14, 16 and 17, the versions the emulator tests run on ([testing.md](testing.md)), on the four at the same time: the preview is built as the release is, R8 and its rules included ([Build types](#build-types)), and differs from the signed file in its key and names, so it shows what the release does, and can be walked before the owner signs. No automated test runs the shrunk build ([testing.md](testing.md)), so a fault that R8 brings at run time, such as a missing keep rule, shows only here. The flows: play a station; pause and play from the notification and from the lock screen; record, stop, and play the recording; History's three tabs; add and remove a favourite; Settings › Appearance; export a backup of every type and import it back; About and every licence text; open the Cast sheet; and what the version adds or changes, as its changelog entry names it. On Android 10, walk them with gesture navigation as well as with its default three buttons: a fault of back swipes once showed only on Android 14, and on Android 10 with gestures. After each, `adb -s <serial> logcat -b crash -d` must show nothing from the app. Then install the signed files, not other builds, with `adb -s <serial> install -r RadioHz-<version name>.apk`, over the last release's signed APK holding data, on one of them: it must install as an update, open with the new version in About and every item of the data there, and leave nothing in the crash log. Then install `RadioHz-<version name>-play.apk` over it the same way: it must install as an update too, with the same data, since both versions are one app. What signing could break, the update's signature check and the install itself, shows there.
6. Publish both as assets of the tag's GitHub release, named `RadioHz-<version name>.apk` and `RadioHz-<version name>-play.apk`, with the version's changelog entry as the release notes. The recipe's `Binaries:` points at the first ([F-Droid](#f-droid)).

### The app bundle

For Google Play, which requires it: "From August 2021, new apps are required to publish with the Android App Bundle on Google Play" ([app bundles](https://developer.android.com/guide/app-bundle)).

1. From the same clean checkout of the tag, the `play` flavour's alone: `./gradlew bundlePlayRelease`, which writes `app/build/outputs/bundle/playRelease/app-play-release.aab`. The build holds no signing configuration, since keys stay outside the repository, so the bundle is signed as a step of its own.
2. Sign it with the upload key: `jarsigner -keystore <upload keystore> <bundle>.aab <upload key alias>`. `apksigner` cannot sign a bundle ([building from the command line](https://developer.android.com/build/building-cmdline)).
3. Test the APKs made from it before it reaches production, in one of two ways:
   - With `bundletool` ([bundletool](https://developer.android.com/tools/bundletool)): `bundletool build-apks --bundle=<bundle>.aab --output=RadioHz.apks --ks=<keystore> --ks-key-alias=<alias>`, signed with the project's key, the one Play App Signing holds; then `bundletool install-apks --apks=RadioHz.apks --device-id=<serial>` on Android 10, 14, 16 and 17, and the walk of step 5 above.
   - Through Play: the internal testing track, or internal app sharing, which Play describes as the way "to test exactly what Google Play will deliver to users" ([Play App Signing](https://support.google.com/googleplay/android-developer/answer/9842756)).
4. Upload it in Play Console, with the changelog entry as the release notes.

## Compilation

- The release APK carries the baseline profiles its libraries ship (Compose and other AndroidX libraries), which the build merges into `assets/dexopt/baseline.prof`. The app has no profile of its own: one for its screens measured within the noise, about 1% of the main thread's time on a first run.
- Google Play compiles the app with the profile when it installs it. A sideloaded APK runs interpreted at first, which on a first run spends about 40% of the main thread's time interpreting, against about 16% once compiled: AndroidX's profile installer, which the libraries bring, hands the profile to Android when the app first starts, and Android compiles the app with it at its next idle maintenance, usually while the phone charges.
- To compile a test install at once: start the app, hand the profile over with `adb shell am broadcast -a androidx.profileinstaller.action.INSTALL_PROFILE <app ID>/androidx.profileinstaller.ProfileInstallReceiver`, stop the app, then `adb shell cmd package compile -f -m speed-profile <app ID>`. Installing the build's dex metadata with the APK, `adb install-multiple <APK> <dm>` (from `app/build/outputs/apk/release/baselineProfiles`, the two named alike), compiles it as Google Play does.

## Never committed

Signing keys, keystores and their passwords, APKs, app bundles, build output and local configuration (such as `local.properties`) are never committed. The `.gitignore` excludes them; check `git status` before every commit.

## What a release carries

Every copy of the app carries, readable offline in About ([settings-and-menu.md](features/settings-and-menu.md#about--a-licences-text)):

- the full text of its own licence, MIT, which the build copies from the repository's `LICENSE` file, and the address of its source code;
- the full text of every licence of the libraries it ships, once each, by SPDX identifier, and the list of those libraries with their versions and licences. Apache-2.0 (section 4(a)) and the BSD licences require their text to go with every copy. `LicenceTextsTest` fails when a library's licence has no text in the app, when a text differs by a byte from the one it was taken from, and when the app carries a text, other than its own licence, that is the licence of no library it shows, notices included, so that no text ships with nothing opening it.

In the `play` flavour alone, Google's Cast library and the Google Play services libraries it brings (`play-services-cast-framework`, `play-services-cast`, `play-services-base`, `play-services-basement`, `play-services-flags` and `play-services-tasks`, all under `com.google.android.gms`) are under Google's own terms, which their metadata names "Android Software Development Kit License", at https://developer.android.com/studio/terms.html. The licence check allows them by that address (`allowUrl` in `app/build.gradle.kts`, with its reason). The app cannot carry a text for terms it has no copy of, so About › Open-source licences shows each of these libraries with the licence's name, and the licence itself among the licence texts by its name and address, opening Google's page in the browser ([settings-and-menu.md](features/settings-and-menu.md#about--open-source-licences)). The other libraries the Cast library brings, Firebase's encoders and Google's data transport, are under Apache-2.0. `LicenceTextsTest` lets a licence without an SPDX identifier pass only when the build allows it by its address and it has a name and an https address, so that it is shown with its link; any other fails, so none is ever left out unseen. The licence check has one configuration for every variant (licensee 1.14.1 has no setting per variant or flavour), so it allows these terms in `foss` too: `FossLibrariesTest`, run in the `foss` flavour's tests, fails when `foss` ships any library of `com.google.android.gms`, `com.google.firebase` or `com.google.android.datatransport`, or any licence without an SPDX identifier.

What the check cannot see, and is checked by hand when a library is added or updated. What it finds goes into the app as a notice, shown with its library in About › Open-source licences, with the text of any licence it adds ([settings-and-menu.md](features/settings-and-menu.md#about--open-source-licences)). `LicenceTextsTest` fails when a notice names a library the app does not ship, and when a library with a notice is at another version than the one its notice was checked against, until it is checked again:

- A `NOTICE` file. Apache-2.0 (section 4(d)) requires the app to show the notices in a library's `NOTICE` file, where "the Work includes" one. None of the libraries in version 0.1 carries one in its artefacts, but the repositories of kotlinx.coroutines, kotlinx.serialization and atomicfu each keep a `license/NOTICE.txt` "corresponding to the section 4 d" at the tag of the version shipped. Whether a repository's file counts is arguable; the app shows each one's attribution lines as a notice, with the library's core artefact (`kotlinx-coroutines-core`, `kotlinx-serialization-core`, `atomicfu`), in the file's own words.
- A copyright line that the licence requires the app to reproduce. The BSD licences require a copy of the app to reproduce the library's copyright notice. The protobuf runtime that `androidx.datastore:datastore-preferences-external-protobuf` repackages carries the BSD-3-Clause conditions without protobuf's copyright line, so the app shows that line as a notice, as protobuf's own files give it: "Copyright 2008 Google Inc. All rights reserved." Likewise Kotlin's standard library (`org.jetbrains.kotlin:kotlin-stdlib`): its `kotlin.time`, whose `Instant` the release keeps, is based on ThreeTenBP, under BSD-3-Clause (Kotlin's `license/README.md`), so the app shows ThreeTenBP's copyright line and adds BSD-3-Clause to the library's licences.
- A part of a library under a licence of its own. OkHttp (`com.squareup.okhttp3:okhttp-android`) carries two, with no notice:
  - Unicode's IDNA Mapping Table (UTS #46, version 15.1.0), compiled into its code (`IdnaMappingTableInstance.kt`, generated from `IdnaMappingTable.txt` in OkHttp's repository). Unicode's data files are under Unicode-3.0 (Unicode's terms of use), which grants its rights "provided that" its copyright and permission notice "appear with all copies of the Data Files or Software". So the app carries the Unicode-3.0 text, from the SPDX licence list, and a notice naming the table, its version and its copyright line.
  - The Public Suffix List, as the asset `PublicSuffixDatabase.list`, in a compact form of its own. The list is under MPL-2.0, which requires a copy to say so and how to obtain the source of what it carries (sections 3.1 and 3.2), and allows it in a larger work under another licence, as the app's MIT (section 3.3). So the app carries the MPL-2.0 text and a notice naming the list's version and the address of that version's source. Both are read from OkHttp's `okhttp/src/jvmTest/resources/okhttp3/internal/publicsuffix/public_suffix_list.dat` at the tag of the OkHttp version shipped (`parent-5.5.1`): its `VERSION` and `COMMIT` lines, the commit in the list's own repository (github.com/publicsuffix/list). The APK's asset holds exactly that file's rules. The list stays in the APK: OkHttp reads it only to check a cookie's domain and in `HttpUrl.topPrivateDomain()`, which the app, whose clients keep no cookies (`HttpClientFactoryTest`), never reaches, but R8 keeps the code that reads it, so in an APK without it, a cookie jar set later would make OkHttp throw on the first cookie that names a wider domain.

## Channels

1. **APK** first: both flavours' APKs on GitHub, `RadioHz-<version>.apk` (`foss`) and `RadioHz-<version>-play.apk` (`play`).
2. **Google Play** later, from the `play` flavour's app bundle: Play builds and signs the APKs it delivers ([The app bundle](#the-app-bundle)).
3. **F-Droid** later, from the `foss` flavour ([F-Droid](#f-droid)).

All three carry the same app, built from this repository, from one tag, without ads; the flavours differ only in how they cast to a Chromecast ([Flavours](#flavours)).

For F-Droid, the dependency information block that Google encrypts into APKs and bundles is left out of both.

### Android developer verification

Google's rules, as its pages give them ([developer verification](https://developer.android.com/developer-verification), [guides](https://developer.android.com/developer-verification/guides), [FAQ](https://developer.android.com/developer-verification/guides/faq)):

| | |
|---|---|
| What it asks | On certified devices with Android 8 or later, an app must be registered, its package name with its signing key's SHA-256 fingerprint, by a developer whose identity Google has verified |
| Where it applies now | From 30 September 2026, only to installs from Google Play and six other stores (Honor, OPPO, Samsung, Transsion, vivo, Xiaomi), in Brazil, Indonesia, Singapore and Thailand. An APK downloaded directly, or installed from F-Droid, is not covered: "if users sideload your app directly, these new verification requirements won't apply to your app yet" |
| Later | "Verification capability will be expanded globally for all apps on certified Android devices in 2027" |
| An unregistered app, once covered | Installs and updates only on a phone whose user has turned on the advanced flow, a one-time setup in developer options with a one-day wait, or through `adb`: "Unregistered apps can only be installed or updated when the advanced flow is enabled or by using ADB". A registered app installs as before |
| How this app registers | In Play Console if the owner has an account there, otherwise in the Android Developer Console. Google's guide for open-source apps: Register package name, then Add key with the key's SHA-256 fingerprint; "If the open-source repository uses your signing key to distribute the app, you don't need to complete any further steps", which holds for F-Droid's reproducible builds ([open-source registration](https://developer.android.com/developer-verification/guides/open-source-app-registration)). Play registers the apps it signs with Play App Signing itself. The account types, identity checks and fees are the owner's to choose, on Google's pages |

## Changelog and store listing

- [CHANGELOG.md](../CHANGELOG.md) lists each version's changes, newest first. Each version's heading is `## <version name> (version code <n>) - <date>`, the date as YYYY-MM-DD, or "Unreleased" until the version is published. Under it, the changes are grouped as Added, Changed, Fixed and Removed (Keep a Changelog's groups, simplified), leaving out a group with nothing in it.
- The store listing is in `fastlane/metadata/android/en-GB/`, which F-Droid reads, with a translation of its descriptions in a folder per language beside it ([text.md](text.md#translation)): `title.txt`, `short_description.txt`, `full_description.txt`, and `changelogs/<version code>.txt`, which carries the version's changelog entry in plain text, shortened to fit.
- Its `images/` folder holds the graphics F-Droid shows: `icon.png`, 512 x 512, the app's icon as a launcher shows it ([design-system.md](design-system.md#the-app-icon)), `featureGraphic.png`, 1024 x 500, and `phoneScreenshots/`, `1.png` to `6.png`, 1080 x 1920 (9:16), taken from the app with invented stations, light until Now playing, which is split diagonally between light and dark, and dark after it; and `tenInchScreenshots/1.png`, 2560 x 1440, Stations on a tablet held sideways with the Now playing pane ([F-Droid's page](https://f-droid.org/en/docs/All_About_Descriptions_Graphics_and_Screenshots/)). Without `icon.png` F-Droid shows a generic icon: it skips a launcher icon that is XML, as the app's adaptive icon is (fdroidserver's `update.py`).
- Plain text only: no Markdown or HTML, simple line breaks and "- " lists. Each file ends with one newline.
- Google Play does not read the folder: the same text is entered in its store listing, and the changelog in the release notes. Play sets the default language to English (United States) ("When you upload an app, the default language is English (United States, en-US)"); set English (United Kingdom) as the default. Play shows other languages the default text or its own automated translation ([answer 9859152](https://support.google.com/googleplay/android-developer/answer/9859152)).
- F-Droid shows the en-GB text to every language while it is the only folder, though its documents name en-US as the fallback. The client takes the one translation there is (`LocaleChooser.getBestLocale` in fdroidclient: a map of one entry returns it), and the website ranks any `en-*` after the user's language, `en-US` and `en` (`available_locales` in jekyll-fdroid). So no en-US copy is needed. Once a second language is added, the client falls back to en-US, then en, then any other: copy the folder to `en-US` then.

| File | Most characters (`wc -m`, without the final newline) |
|---|---|
| `title.txt` | 30 (Google Play); F-Droid allows 50 |
| `short_description.txt` | 80, on one line |
| `full_description.txt` | 4,000 |
| `changelogs/<version code>.txt` | 500 |

## Google Play

What Play Console asks, and the answers that follow from the app's `play` flavour, the one Google Play gets ([Flavours](#flavours)).

| Item | Answer |
|---|---|
| Target API | 37, above the 36 Play requires ([Android versions](#android-versions)) |
| The release | The `play` flavour's app bundle, signed with the upload key ([The app bundle](#the-app-bundle)) |
| Closed test | Play requires one before production for a personal developer account created after 13 November 2023: "a closed test for their app with a minimum of 12 testers who have been opted in continuously for at least 14 days" ([answer 14151465](https://support.google.com/googleplay/android-developer/answer/14151465)). Whether it applies depends on the owner's account |
| Privacy policy | Play asks every app for "a privacy policy link in the designated field within Play Console, and a privacy policy link or text within the app itself" ([answer 10144311](https://support.google.com/googleplay/android-developer/answer/10144311)). In Play Console: the address of [PRIVACY.md](../PRIVACY.md) on GitHub. In the app: About › Privacy policy opens the same address ([settings-and-menu.md](features/settings-and-menu.md#about)). `PRIVACY.md` is titled as a privacy policy, names the app, and holds a way to send questions (the project's issue tracker), what is sent and to whom, how it is protected in transit, and what is kept, for how long, and how to delete it. It covers both versions, with a section on casting and one on what the Google Play version adds, Google's Cast library. What it still lacks is in the next row |
| Privacy policy: the developer | The policy must include "Developer information and a privacy point of contact or a mechanism to submit inquiries", and "The entity (for example, developer, company) named in the app's Google Play store listing must appear in the privacy policy or the app must be named in the privacy policy"; the page's list of what to do adds "Include your app name and company details in the policy" (answer 10144311). `PRIVACY.md` names the app, and its developer once, under Questions, with the issue tracker for questions. The name must be the developer name the store listing shows: if the Play Console account shows another, the policy changes to it before its address goes into Play Console |
| Privacy policy: the address | The policy must be "available on an active, publicly accessible and non-geofenced URL (no PDFs) and is non-editable" (answer 10144311). The address is GitHub's page of `PRIVACY.md` on `main`, which visitors can read but not change: only those with write access to the repository can. Others can open it only once the repository is public ([Before the first release](#before-the-first-release)) |
| Privacy policy and Data safety | The policy must "comprehensively disclose how your app accesses, collects, uses, and shares user data, not limited by the data disclosed in the Data safety section", and the Data safety section "must be consistent with the disclosures made in the app's privacy policy" (answer 10144311). `PRIVACY.md` also gives what [Data safety](#data-safety) leaves out, the IP address and the requests for streams, playlists and logos; both say that Stations fetches the list with the country code when it opens |
| App access | All of the app works without special access: there is no login |
| Ads | None |
| Content rating | The app's own content has no violence, sexual content, gambling or purchases, and users cannot talk to one another or share their location. It plays live streams from stations it neither controls nor filters, which may hold any content |
| Target audience | The owner's choice. An age group under 13 brings in the Families policy, and Play notes that ages 13-15 and 16-17 "may be considered to include children in some locales" ([answer 9867159](https://support.google.com/googleplay/android-developer/answer/9867159)) |
| Foreground service | Type `mediaPlayback`, use case Media Playback ([Foreground service](#foreground-service)) |
| Data safety | [Data safety](#data-safety) |
| Health apps, Financial features | Every app completes both, "Even developers with apps that do not offer any health features" (and the same for financial features) ([health apps](https://support.google.com/googleplay/android-developer/answer/14738291), [financial features](https://support.google.com/googleplay/android-developer/answer/13849271)): the app has neither |
| Government apps | Developers "must complete the Government apps declaration on the App content page" ([answer 9514050](https://support.google.com/googleplay/android-developer/answer/9514050)): the app is not a government app |
| Advertising ID | Does not use it. The `play` release's merged manifest, `app/build/intermediates/merged_manifest/playRelease/processPlayReleaseMainManifest/AndroidManifest.xml`, read with `play-services-cast-framework` 23.0.0, has no `com.google.android.gms.permission.AD_ID`, and Google's Cast library adds no permission: it lists the same permissions as the `foss` release's. What the library adds is a package query for `com.google.android.gms.policy_cast_dynamite`, Google's data transport components and the Cast framework's `ReconnectionService`, `MediaIntentReceiver` and `GoogleApiActivity`, none exported, and AndroidX's `MediaTransferReceiver`, exported, for Android's output menu. Check the file again when the library is updated |
| News apps | Not a news or magazine app |
| Store listing | English (United Kingdom) as the default language ([Changelog and store listing](#changelog-and-store-listing)) |
| Graphics | An app icon, 512 x 512, 32-bit PNG, at most 1024 KB, a full square, since Play rounds the corners itself ([icon specifications](https://developer.android.com/distribute/google-play/resources/icon-design-specifications)); a feature graphic, 1024 x 500, JPEG or 24-bit PNG with no alpha; and 2 to 8 phone screenshots, PNG or JPEG, up to 8 MB each, each side from 320 to 3,840 px, the longer at most 2.3 times the shorter ([answer 9866151](https://support.google.com/googleplay/android-developer/answer/9866151)). The icon is F-Droid's `icon.png`, which meets them: a full square, opaque, a 32-bit PNG of 15 KB; the feature graphic and phone screenshots are F-Droid's too, and also meet Google's guideline for recommendations: at least four screenshots, 9:16 at 1080 x 1920 or more |

Play Console's App content page lists the declarations still due; answer each there as above.

### Foreground service

The playback service is declared as a media playback foreground service ([architecture.md](architecture.md#permissions)). Play asks for:

- **What it does:** it plays the station the user chose, and records it when asked, while the user uses other apps or the screen is off, with controls in the notification.
- **If deferred:** the station does not start playing when the user starts it.
- **If interrupted:** the station stops playing, and any recording ends, its file kept ([playback.md](playback.md#the-player-and-its-service)).
- **A video:** a link to a video of the feature in use. It must show the user starting playback: here, choosing a station, leaving the app, and the station playing on, with the notification's controls.

### Data safety

A draft, for the owner to confirm. Play counts as collected all data the app sends off the phone, whoever receives it ("'Collect' means transmitting data from your app off a user's device"), and as shared the data transferred to a third party, except "based on a specific user-initiated action, where the user reasonably expects the data to be shared" ([answer 10787469](https://support.google.com/googleplay/android-developer/answer/10787469)). The developer runs no server and receives nothing. The app sends radio-browser, a third party, what [PRIVACY.md](../PRIVACY.md) lists:

| Play's data type | What the app sends | Shared | Required or optional |
|---|---|---|---|
| Location › Approximate location | The country code of "Popular in <country>", from the SIM, the network or the phone's region | Yes: "Popular in <country>" is fetched when Stations opens, not at a specific action of the user | Required |
| App activity › In-app search history | The search text | No: it is sent only when the user searches, which the exemption covers | Optional |
| App activity › App interactions | The lists the user opens (a genre, popular worldwide), and those Stations fetches as it opens, among them the popular stations in the language the app is shown in; the ID of each station the user starts (the play report), of the favourites when they are re-checked, and of a station that failed to play | Yes: the favourites re-check runs when the app opens, not at a specific action of the user ([data.md](data.md#favourites-re-check)) | Required |

| Question | Answer |
|---|---|
| Does the app collect or share any of the required user data types? | Yes, the types above |
| Is it shared? | Yes for Approximate location and App interactions, No for In-app search history, as the table gives. Where the exemption is in doubt, the answer is Yes |
| Is it processed ephemerally? | No: radio-browser may keep it in its logs |
| Why is it collected, and why shared? | App functionality, for both: the lists, the search, and radio-browser's popular lists, which are counted from the play reports |
| Is all of it encrypted in transit? | Yes. It goes only to radio-browser, over HTTPS only: the network security configuration denies cleartext for radio-browser.info, and the API client refuses `http` ([quality.md](quality.md#network)). Streams and logos may use cleartext HTTP, but carry none of it |
| Can users ask for their data to be deleted? | No: the developer holds none. On the phone, Settings clears history, tracks and the cache, and uninstalling deletes the rest but recordings and backups. With no accounts, Play's account deletion link does not apply |

The `play` version adds what Google's Cast library collects, as Google's page for it gives it ([Cast SDK Google Play Data Safety Section](https://developers.google.com/cast/docs/android_sender/data_disclosure)): "The SDK collects information about the SDK's interactions (App Activity) with Cast devices", and "Information logged includes generic discovery events, session management events, mobile device information, and client Cast app information". Google says that "The SDK collects all data anonymously", that the data is "encrypted in transit", "only retained for a short period of time" and used "in aggregate form to improve the SDK", that it does "NOT transfer or share data with third parties", and that "Neither the app developer nor the users of the app utilizing this SDK can opt out of data collection or delete their data". The app loads the library only once the user first looks for a device to cast to (`GoogleCastOutput.prepare`). So for the `play` version:

| Play's data type | Collected by | Shared | Required or optional | Why |
|---|---|---|---|---|
| App activity › App interactions | Google's Cast library, for Google | No: Google says it shares nothing with third parties | Required: the user cannot opt out | Analytics, which is what Google gives as its use: to monitor the library's use and performance and find faults |

and the deletion question is answered for it as Google's page does: the data cannot be deleted on request. Google's page names no other data type; "mobile device information" is not tied to an identifier, by its words, so no Device or other IDs type is declared. Compare with the page again when the library is updated: it describes only the latest version.

Not declared: the IP address, which every connection carries and the app neither reads nor uses; and the requests for streams, playlists and logos, which carry only the User-Agent and go to the address the station gives, as a browser's request for a page does.

## F-Droid

F-Droid builds the `foss` flavour from source, from a Git tag for each release, by a recipe in its `fdroiddata` repository. What it needs:

- A reproducible `foss` release APK, signed with the project's key ([Building](#building), [Signing](#signing), [The APK](#the-apk)), built on JDK 25. F-Droid publishes the project's signed APK only when the APK it builds from the tag matches it apart from the signature ([Reproducible Builds](https://f-droid.org/en/docs/Reproducible_Builds/)). That page lists `baseline.prof` among the files that are sometimes not reproducible, and the APK carries one ([Compilation](#compilation)): compare at the first F-Droid build.
- No proprietary dependencies: every library the `foss` flavour ships is under Apache-2.0 or BSD-3-Clause, which the licence check enforces ([architecture.md](architecture.md#libraries-and-their-licences)); the parts under licences of their own are free too, OkHttp's Public Suffix List under MPL-2.0, its Unicode data under Unicode-3.0, and the standard library's ThreeTenBP code under BSD-3-Clause ([What a release carries](#what-a-release-carries)); and there is no Google Play services or Firebase, which `FossLibrariesTest` checks. Google's Cast library is added only to the `play` flavour (`"playImplementation"` in `app/build.gradle.kts`). F-Droid's scanner looks only at the dependencies of the flavours the recipe builds: it matches a Gradle line only when it starts with one of its compile commands, each with the build's flavours and build types before it, such as `implementation`, `fossImplementation` and `fossReleaseImplementation` (`get_gradle_compile_commands` in fdroidserver's `scanner.py`), so `"playImplementation"` is not read.
- No dependency information block ([Channels](#channels)).
- The store listing in `fastlane/metadata/android/en-GB/`, with its icon in `images/` ([Changelog and store listing](#changelog-and-store-listing)).

What the recipe holds, by the [Build Metadata Reference](https://f-droid.org/en/docs/Build_Metadata_Reference/):

| Field | Value |
|---|---|
| `gradle:` | `[foss]`, the flavour F-Droid builds. The reference: "for projects with flavours, you must specify at least one valid flavour since 'yes' will build all of them separately", and "The Gradle task will be `assembel<flavors>Release`" (sic), here `assembleFossRelease` |
| Tags | Each release is tagged `v<version name>`: `v0.1.0`, `v0.1.1`, `v0.2.0` and so on. The `v` keeps release tags apart from any other tag. `UpdateCheckMode: Tags ^v[0-9.]+$` and `AutoUpdateMode: Version`: F-Droid reads `versionCode` and `versionName` from `app/build.gradle.kts` at each tag, and each build's `commit:` is the tag's full commit hash, as the reference asks ("The full commit hash should be used") |
| `Binaries:` | `https://github.com/celsoazevedo/RadioHz/releases/download/v%v/RadioHz-%v.apk`, where F-Droid puts the version name for `%v`: the `foss` asset of [The APK](#the-apk), step 6, never the `-play` one |
| `AllowedAPKSigningKeys:` | The key's SHA-256 fingerprint in lower-case hex, as `apksigner verify --print-certs` prints it: `9e38a25dfb912946edc6fb296480b684da12d1d4d926ce917c0534fb5eb030e1`. With it and `Binaries:`, "F-Droid will never attempt to publish APKs signed by F-Droid" |
| JDK 25 | A `sudo:` block, since the scanner deletes `gradle/gradle-daemon-jvm.properties` and the build server installs Debian's default JDK, 21 on trixie: `apt-get update`, `apt-get install -y openjdk-25-jdk-headless`, `update-java-alternatives --set java-1.25.0-openjdk-amd64`. F-Droid's page lists "25 from Debian Trixie" among the JDKs its build server supports; the package is in trixie's security suite, which the build server's sources include. Not checked: whether the build server sets `JAVA_HOME`, which would win over the selection; the first build's log shows the JVM Gradle ran on |
| Gradle | No field: F-Droid's own Gradle wrapper reads the version from `gradle/wrapper/gradle-wrapper.properties`, and Gradle 9.9.3 is in its list of checksums |
| `AntiFeatures:` | Expect `TetheredNet`, which F-Droid applies to "apps that depend entirely on a service which is impossible (or not easy) to replace" ([Anti-Features](https://f-droid.org/en/docs/Anti-Features/)): the app reaches only radio-browser's servers, with no setting for another ([data.md](data.md#servers)). F-Droid tags RadioDroid so ("Depends on radio-browser.info server instance", `metadata/net.programmierecke.radiodroid2.yml` in fdroiddata). Apps that "contain undisclosed anti-features will receive a rejection" ([Inclusion Policy](https://f-droid.org/en/docs/Inclusion_Policy/)): the description's first line names radio-browser.info as the source of the stations, and the submission says so |

## Before the first release

- [x] Confirm the app ID: `com.celsoazevedo.radiohz`.
- [x] Create the signing key with the owner, store it outside the repository, and back it up.
- [x] Register the app ID and the key's SHA-256 fingerprint for Android developer verification, by Google's open-source path ([Android developer verification](#android-developer-verification)), before the APK is published.
- [x] Make the GitHub repository public, before the APK is published. The privacy policy's address, About's Source code row, and the issue tracker that the policy and About's Report a problem name all point at it, as do the tag's release that carries the APK and the source F-Droid builds from; while it is private, no one else can open them.
- [x] Build, sign, test and publish the APK by [The APK](#the-apk). Its step 5, the preview walked through on Android 10, 14, 16 and 17 and the signed APK installed over the last release, holds for every release, and for the bundle's APKs before Google Play.
- [x] App icon: the On air logo in the Blue theme's colours, as an adaptive icon with a monochrome layer ([design-system.md](design-system.md#the-app-icon)).
- [x] README and a changelog.
- [x] Store listing text in `fastlane/metadata/android/en-GB/`, which F-Droid reads.
- [x] Store icon: `fastlane/metadata/android/en-GB/images/icon.png`, 512 x 512, from the app's icon.
- [x] Feature graphic and phone screenshots, in `fastlane/metadata/android/en-GB/images/`: optional for F-Droid, required for Google Play ([Google Play](#google-play)).
- [ ] F-Droid: the recipe as [F-Droid](#f-droid) gives it, once the first tag and its signed APK are published.
- [ ] Google Play: the owner confirms the answers in [Google Play](#google-play), the data safety ones above all, before they go into Play Console, and whether the account must run a closed test first.
- [x] Start the database schema again at version 1, remove Room's destructive fallback, and from then on add a migration with its test for every schema change ([architecture.md](architecture.md#schema-changes)).
- [x] Move the target API to 37 before Google Play requires it.
- [x] Settle the protobuf copyright line ([What a release carries](#what-a-release-carries)).
