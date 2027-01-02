# Release

## Versions

| | Rule |
|---|---|
| Version name | [Semantic Versioning 2.0.0](https://semver.org/): `MAJOR.MINOR.PATCH` |
| First release | Version name `0.1.0`, version code 1 |
| Each release | The version code goes up. A code may be skipped |
| PATCH | A release that only fixes faults: `0.1.1` |
| MINOR | A release that adds features or changes behaviour, PATCH back to 0: `0.2.0` |
| MAJOR | `1.0.0` when the owner declares the app stable. From then on, MAJOR goes up when a release drops something users rely on, such as reading the backups of an earlier version or a feature, and MINOR and PATCH go back to 0. While MAJOR is 0, anything may change in a MINOR release |

## Flavours

The app is built in two product flavours, which differ only in how they cast to a Chromecast. Everything else, DLNA and casting through the phone included, is shared code in `app/src/main`.

| Flavour | Casts to a Chromecast with | Published on |
|---|---|---|
| `foss` | The app's own client of the Cast protocol (`app/src/foss`), with no Google code | GitHub, as `RadioHz-<version>.apk`, and F-Droid |
| `play` | Google's Cast library, `play-services-cast-framework`, with AndroidX's media router (`app/src/play`); it needs Google Play services on the phone | Google Play, and GitHub, as `RadioHz-<version>-play.apk` |

Both releases are one app: the same app ID, version name and code, launcher name and signing certificate ([Signing certificate](#signing-certificate)), so either installs over the other as an update and keeps the settings, the database and the recordings. The flavours' own tests are in `app/src/testFoss` and `app/src/testPlay`.

## Build types

- `debug`: for development. Both flavours' debug builds share the app ID.
- `release`: shrunk and optimized with R8, which renames classes. Exception classes, the app's and the libraries', keep their names (`app/proguard-rules.pro`), as the debug log gives them to say what failed ([settings-and-menu.md](features/settings-and-menu.md#the-debug-log)).
- `preview`: a test build of the release, which installs beside it. It is built as the release is (`initWith(release)`: R8, resource shrinking, the same rules, not debuggable), so it behaves as the release does, and every guard that tells a debug build apart treats it as a release. It differs in four things: its app ID is `com.celsoazevedo.radiohz.preview` (`foss`) or `com.celsoazevedo.radiohz.play.preview` (`play`, set in `androidComponents` in `app/build.gradle.kts`), so the two versions' previews install side by side; its version name ends in `-preview`; its name under the launcher icon and in About is "RadioHz Preview" (`app/src/preview/res`) or "RadioHz Play Preview" (`app/src/playPreview/res`); and it is signed with the building machine's debug key, so each preview built on one machine updates the last. Every name built from the app ID follows it (`${applicationId}` in the manifest), and the settings, the database and the recordings are the preview's own. Its APK keeps the files the release leaves out ([Building](#building)); nothing in it reads them. `./gradlew check` compiles, lints and tests only the debug builds, so the preview adds no second run of them, and F-Droid builds the `foss` release alone. How to build and install one: [testing.md](testing.md#other-commands).

## Building

- The build needs JDK 25, which `gradle/gradle-daemon-jvm.properties` asks Gradle for. F-Droid's scanner deletes that file before it builds, with `gradlew`, `gradlew.bat` and the wrapper jar (fdroidserver's `scanner.py`), so the F-Droid recipe installs and selects JDK 25 itself ([F-Droid](#f-droid)).
- The release APK leaves out AGP's version-control information (`META-INF/version-control-info.textproto`), so that its bytes are the same however the source was checked out, in a plain clone or a Git worktree, and a build can be reproduced.
- It also leaves out files that nothing in the shrunk app reads, which the debug build keeps for tools: kotlinx-coroutines' `DebugProbesKt.bin`, read only by its debug agent through JVM instrumentation; Kotlin's `kotlin/*.kotlin_builtins`, read only by kotlin-reflect, which the app does not ship; and DataStore's `libdatastore_shared_counter.so`, loaded only for a multi-process store. The app's store is single-process.
- `BuildRuleTest` fails if the release build keeps any of these, or the dependency information block ([Channels](#channels)), or if main code uses a multi-process store. It also fails if the preview is not built from the release with the `.preview` suffix and the debug key, or if the release sets an app ID suffix, a version name suffix or a signing configuration: what is published is the release build type alone. It fails if the release lets R8 rename exception classes. It fails too if a flavour sets an app ID, a suffix, a version or a signing configuration, so that both releases stay one app, if the `play` preview does not get its own app ID, or if either preview's launcher name is not its own ([Build types](#build-types)).

## Android versions

| | API level |
|---|---|
| Minimum | 29 (Android 10) |
| Target | 37 (Android 17) |
| Compile | 37, which the current libraries require |

What targeting Android 17 changes for the app is in [playback.md](playback.md#the-player-and-its-service) (sound in the background) and [testing.md](testing.md) (the emulator suite on Android 17; the JVM tests on API 36).

## App ID

`com.celsoazevedo.radiohz`, set in one place. It can never change: Android and the stores would take the app for another one.

## Signing certificate

Every APK published, of both flavours and on every channel, carries the same signing certificate. Its SHA-256 fingerprint:

```
9E:38:A2:5D:FB:91:29:46:ED:C6:FB:29:64:80:B6:84:DA:12:D1:D4:D9:26:CE:91:7C:05:34:FB:5E:B0:30:E1
```

To check an APK, run `apksigner verify --print-certs <APK>`: its line "Signer #1 certificate SHA-256 digest" must equal the fingerprint.

Why: Android only installs an update with the same certificate. With different ones per channel, users could not move between the APK, Google Play and F-Droid without uninstalling, and a reinstalled app no longer lists its earlier recordings ([playback.md](playback.md#uninstalling-and-clearing-data)).

## Library updates

The libraries and plugins the build names, Gradle, and the actions of the CI workflow are kept at their newest stable version, unless a comment beside one says why not. `python3 scripts/check-library-updates.py` lists those behind, and the known security faults of every library and plugin the build downloads, those in the app apart. The Android platform, its build tools and the JDK are looked at by hand.

- **At the start of each version,** everything behind is updated in one batch.
- **Before each release,** the check is run again, and only something serious is updated: a security fault that can reach the app, or a crash or playback fault users could meet. A library changed just before a release is the part of it tested least.
- **Between releases,** a serious fault in a library the app ships gets a PATCH release of its own.

A fault listed may not reach the app: look in the code and in R8's list of what it removed (`app/build/outputs/mapping/fossRelease/usage.txt`), and give the reason in the commit message. A library that another one brings in is raised with a constraint in `app/build.gradle.kts`, as `navigationevent` is.

For each update, read the release notes of every version between the two, and check what our comments and documents say of the old one. Then, once for the batch, add the checksums ([testing.md](testing.md#dependency-checksums)) and run `./gradlew check -PallPlayTests` and the emulator tests, all of them on every emulator ([testing.md](testing.md#when-to-run-them)): the time to find what an update broke is now, not at the release. After a change of Media3, also play and record real stations on a phone, and see whether [a decoder that fails](playback.md#a-decoder-that-fails) still ends the app. After a change of Gradle, see that F-Droid's list has the version ([F-Droid](#f-droid)).

## Publishing a release

The steps for every release.

1. Run `python3 scripts/check-library-updates.py` ([Library updates](#library-updates)). Check the documents against every change since the last release (`git diff v<last version>..HEAD`), and read the pages for users from start to end ([text.md](text.md#pages-for-users)).
2. Set the version name and code in `app/build.gradle.kts` ([Versions](#versions)). Write the version's entry in `CHANGELOG.md`, with its date, and `changelogs/<version code>.txt` in `en-GB`, `en-US` and `en-CA` ([Changelog and store listing](#changelog-and-store-listing)). Update the tests that name the version, and About's screenshots, which show it. Commit.
3. Push that commit to a branch of its own, `release/<version name>`, and start the CI workflow on it: `gh workflow run ci.yml --ref release/<version name>`. It takes the longest to start again, so it runs beside steps 4 and 5.
4. `./gradlew check` passes on that commit, and after it the emulator tests ([testing.md](testing.md#when-to-run-them)): one after the other, as tests that depend on time fail by chance on a busy computer.
5. While the check and the emulator tests run, walk the main flows on both previews built from that commit (`./gradlew assembleFossPreview assemblePlayPreview`, which install side by side), on Android 10, 14, 16 and 17, on the four at the same time, about half an hour on each, Android 10 and 17 first if they cannot all run at once: the preview is built as the release is, R8 and its rules included ([Build types](#build-types)), so it shows what the release does. No automated test runs the shrunk build ([testing.md](testing.md)), so a fault that R8 brings at run time, such as a missing keep rule, shows only here. The flows: play a station; pause and play from the notification and from the lock screen; record, stop, and play the recording; History's three tabs; add and remove a favourite; Settings › Appearance; export a backup of every type and import it back; About and every licence text; open the Cast sheet; and what the version adds or changes, as its changelog entry names it. On Android 10, walk them with gesture navigation as well as with its default three buttons: a fault of back swipes once showed only on Android 14, and on Android 10 with gestures. After each, `adb -s <serial> logcat -b crash -d` must show nothing from the app.
6. A fault found in step 3, 4 or 5 is fixed in a new commit, pushed to the branch: the CI workflow runs again on it, and so does what the fix can affect. When every job of the workflow has passed on the last commit, push that same commit to `main` and delete the branch. The push starts the workflow once more, on a commit it has already passed: the branch's result is the one that counts, and nothing waits for the second. Then tag it `v<version name>` and push the tag. A tag is never moved or reused, so a fault found after this needs a new version.
7. Build both flavours' APKs from a clean checkout of the tag, with no local changes and no earlier build output, on JDK 25: `./gradlew assembleFossRelease assemblePlayRelease`; for Google Play, `./gradlew bundlePlayRelease` too. F-Droid's Reproducible Builds page asks for "release APKs built after tagging, from a clean tree at the actual tagged commit" ([Reproducible Builds](https://f-droid.org/en/docs/Reproducible_Builds/)). They come out unsigned. Sign the APKs with the release certificate, name them as step 9 does, and check each ([Signing certificate](#signing-certificate)).
8. Install the APKs to be published, not other builds, with `adb -s <serial> install -r RadioHz-<version name>.apk`, over the last release's holding data, on one of the four: it must install as an update, open with the new version in About and every item of the data there, and leave nothing in the crash log. Then install `RadioHz-<version name>-play.apk` over it the same way: it must install as an update too, with the same data, since both versions are one app.
9. Publish both as assets of the tag's GitHub release, named `RadioHz-<version name>.apk` and `RadioHz-<version name>-play.apk`, with the version's changelog entry as the release notes. The recipe's `Binaries:` points at the first ([F-Droid](#f-droid)).

## Compilation

- The release APK carries the baseline profiles its libraries ship (Compose and other AndroidX libraries), which the build merges into `assets/dexopt/baseline.prof`. The app has no profile of its own: one for its screens measured within the noise, about 1% of the main thread's time on a first run.
- Google Play compiles the app with the profile when it installs it. A sideloaded APK runs interpreted at first, which on a first run spends about 40% of the main thread's time interpreting, against about 16% once compiled: AndroidX's profile installer, which the libraries bring, hands the profile to Android when the app first starts, and Android compiles the app with it at its next idle maintenance, usually while the phone charges.
- To compile a test install at once: start the app, hand the profile over with `adb shell am broadcast -a androidx.profileinstaller.action.INSTALL_PROFILE <app ID>/androidx.profileinstaller.ProfileInstallReceiver`, stop the app, then `adb shell cmd package compile -f -m speed-profile <app ID>`. Installing the build's dex metadata with the APK, `adb install-multiple <APK> <dm>` (from `app/build/outputs/apk/foss/release/baselineProfiles`, the two named alike), compiles it as Google Play does.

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
2. **Google Play**, from the `play` flavour.
3. **F-Droid** later, from the `foss` flavour ([F-Droid](#f-droid)).

All three carry the same app, built from this repository, from one tag, without ads; the flavours differ only in how they cast to a Chromecast ([Flavours](#flavours)).

For F-Droid, the dependency information block that Google encrypts into APKs and bundles is left out of both.

## Changelog and store listing

- [CHANGELOG.md](../CHANGELOG.md) lists each version's changes, in the form its first paragraph gives, with the date as YYYY-MM-DD.
- The store listing is in `fastlane/metadata/android/en-GB/`, which F-Droid reads, with a translation of its descriptions in a folder per language beside it, Serbian in Latin letters ([text.md](text.md#translation)): `title.txt`, `short_description.txt`, `full_description.txt`, and `changelogs/<version code>.txt`, which carries the version's changelog entry in plain text, shortened to fit.
- Its `images/` folder holds the graphics F-Droid shows: `icon.png`, 512 x 512, the app's icon as a launcher shows it ([design-system.md](design-system.md#the-app-icon)), `featureGraphic.png`, 1024 x 500, and `phoneScreenshots/`, `1.png` to `6.png`, 1080 x 1920 (9:16), taken from the app with invented stations, light until Now playing, which is split diagonally between light and dark, and dark after it, with Settings › Appearance, the last, split along the same line between dark in Blue and pure black in Lime; and `tenInchScreenshots/1.png`, 2560 x 1440, Stations on a tablet held sideways with the Now playing pane ([F-Droid's page](https://f-droid.org/en/docs/All_About_Descriptions_Graphics_and_Screenshots/)). Without `icon.png` F-Droid shows a generic icon: it skips a launcher icon that is XML, as the app's adaptive icon is (fdroidserver's `update.py`).
- Plain text only: no Markdown or HTML, simple line breaks and "- " lists. Each file ends with one newline.
- F-Droid shows a language with no folder of its own `en-US`, then `en`, then any other (`LocaleChooser.getBestLocale` in fdroidclient), so `en-US`, and `en-CA` beside it, hold the en-GB texts too, each in its own spelling. Their titles and images are en-GB's.

| File | Most characters (`wc -m`, without the final newline) |
|---|---|
| `title.txt` | 30 (Google Play); F-Droid allows 50 |
| `short_description.txt` | 80, on one line |
| `full_description.txt` | 4,000 |
| `changelogs/<version code>.txt` | 500 |

## F-Droid

F-Droid builds the `foss` flavour from source, from a Git tag for each release, by a recipe in its `fdroiddata` repository. What it needs:

- A reproducible `foss` release APK, with the project's signing certificate ([Building](#building), [Signing certificate](#signing-certificate)), built on JDK 25. F-Droid publishes the project's signed APK only when the APK it builds from the tag matches it apart from the signature ([Reproducible Builds](https://f-droid.org/en/docs/Reproducible_Builds/)). That page lists `baseline.prof` among the files that are sometimes not reproducible, and the APK carries one ([Compilation](#compilation)): compare at the first F-Droid build.
- No proprietary dependencies: every library the `foss` flavour ships is under Apache-2.0 or BSD-3-Clause, which the licence check enforces ([architecture.md](architecture.md#libraries-and-their-licences)); the parts under licences of their own are free too, OkHttp's Public Suffix List under MPL-2.0, its Unicode data under Unicode-3.0, and the standard library's ThreeTenBP code under BSD-3-Clause ([What a release carries](#what-a-release-carries)); and there is no Google Play services or Firebase, which `FossLibrariesTest` checks. Google's Cast library is added only to the `play` flavour (`"playImplementation"` in `app/build.gradle.kts`). F-Droid's scanner looks only at the dependencies of the flavours the recipe builds: it matches a Gradle line only when it starts with one of its compile commands, each with the build's flavours and build types before it, such as `implementation`, `fossImplementation` and `fossReleaseImplementation` (`get_gradle_compile_commands` in fdroidserver's `scanner.py`), so `"playImplementation"` is not read.
- No dependency information block ([Channels](#channels)).
- The store listing in `fastlane/metadata/android/en-GB/`, with its icon in `images/` ([Changelog and store listing](#changelog-and-store-listing)).

What the recipe holds, by the [Build Metadata Reference](https://f-droid.org/en/docs/Build_Metadata_Reference/):

| Field | Value |
|---|---|
| `gradle:` | `[foss]`, the flavour F-Droid builds. The reference: "for projects with flavours, you must specify at least one valid flavour since 'yes' will build all of them separately", and "The Gradle task will be `assembel<flavors>Release`" (sic), here `assembleFossRelease` |
| Tags | Each release is tagged `v<version name>`: `v0.1.0`, `v0.1.1`, `v0.2.0` and so on. The `v` keeps release tags apart from any other tag. `UpdateCheckMode: Tags ^v[0-9.]+$` and `AutoUpdateMode: Version`: F-Droid reads `versionCode` and `versionName` from `app/build.gradle.kts` at each tag, and each build's `commit:` is the tag's full commit hash, as the reference asks ("The full commit hash should be used") |
| `Binaries:` | `https://github.com/celsoazevedo/RadioHz/releases/download/v%v/RadioHz-%v.apk`, where F-Droid puts the version name for `%v`: the `foss` asset of the release ([Publishing a release](#publishing-a-release)), never the `-play` one |
| `AllowedAPKSigningKeys:` | The certificate's SHA-256 fingerprint in lower-case hex, as `apksigner verify --print-certs` prints it: `9e38a25dfb912946edc6fb296480b684da12d1d4d926ce917c0534fb5eb030e1`. With it and `Binaries:`, "F-Droid will never attempt to publish APKs signed by F-Droid" |
| JDK 25 | A `sudo:` block, since the scanner deletes `gradle/gradle-daemon-jvm.properties` and the build server installs Debian's default JDK, 21 on trixie: `apt-get update`, `apt-get install -y openjdk-25-jdk-headless`, `update-java-alternatives --set java-1.25.0-openjdk-amd64`. F-Droid's page lists "25 from Debian Trixie" among the JDKs its build server supports; the package is in trixie's security suite, which the build server's sources include. Not checked: whether the build server sets `JAVA_HOME`, which would win over the selection; the first build's log shows the JVM Gradle ran on |
| Gradle | No field: F-Droid's own Gradle wrapper reads the version from `gradle/wrapper/gradle-wrapper.properties`, and Gradle 9.9.4 is in its list of checksums |
| `AntiFeatures:` | Expect `TetheredNet`, which F-Droid applies to "apps that depend entirely on a service which is impossible (or not easy) to replace" ([Anti-Features](https://f-droid.org/en/docs/Anti-Features/)): the app reaches only radio-browser's servers, with no setting for another ([data.md](data.md#servers)). F-Droid tags RadioDroid so ("Depends on radio-browser.info server instance", `metadata/net.programmierecke.radiodroid2.yml` in fdroiddata). Apps that "contain undisclosed anti-features will receive a rejection" ([Inclusion Policy](https://f-droid.org/en/docs/Inclusion_Policy/)): the description's first line names radio-browser.info as the source of the stations, and the submission says so |

## Before the first release

- [x] Confirm the app ID: `com.celsoazevedo.radiohz`.
- [x] Make the GitHub repository public, before the APK is published. The privacy policy's address, About's Source code row, and the issue tracker that the policy and About's Report a problem name all point at it, as do the tag's release that carries the APK and the source F-Droid builds from; while it is private, no one else can open them.
- [x] Build, test and publish the APK by [Publishing a release](#publishing-a-release).
- [x] App icon: the On air logo in the Blue theme's colours, as an adaptive icon with a monochrome layer ([design-system.md](design-system.md#the-app-icon)).
- [x] README and a changelog.
- [x] Store listing text in `fastlane/metadata/android/en-GB/`, which F-Droid reads.
- [x] Store icon: `fastlane/metadata/android/en-GB/images/icon.png`, 512 x 512, from the app's icon.
- [x] Feature graphic and phone screenshots, in `fastlane/metadata/android/en-GB/images/`.
- [ ] F-Droid: the recipe as [F-Droid](#f-droid) gives it, once the first tag and its APK are published.
- [x] Start the database schema again at version 1, remove Room's destructive fallback, and from then on add a migration with its test for every schema change ([architecture.md](architecture.md#schema-changes)).
- [x] Move the target API to 37.
- [x] Settle the protobuf copyright line ([What a release carries](#what-a-release-carries)).
