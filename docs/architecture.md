# Architecture

## Stack

| Area | Choice |
|---|---|
| Language and UI | Kotlin, Jetpack Compose, Material 3 with the adaptive library. One activity, and one more for an alarm that rings over the lock screen |
| Android versions | Minimum 10 (API 29). Target and compile against 37 |
| Build | Gradle on JDK 25, pinned in the project. One version catalogue |
| Navigation | Navigation 3 |
| HTTP | OkHttp only, through one client factory. kotlinx.serialization for JSON. No Retrofit |
| Storage | Room for data, Paging 3 for long lists, DataStore for settings |
| Playback | Media3: ExoPlayer, media session, HLS, with OkHttp as its only network source |
| Images | Coil 3 without its network part, reading only from the app's logo store |
| Wiring | Manual. No dependency-injection framework |
| Background work | None. Only the playback service, and the user's alarms at their times, run outside the app |
| Not used | Google Play services and Firebase, except in the Google Play version, whose Cast library from Google brings them ([release.md](release.md#flavours)); analytics, crash reporting, ads, WebView |

### Libraries and their licences

Every library is open source under a permissive licence (or MPL-2.0), so that the app stays under MIT, and a new one needs the owner's approval ([CONTRIBUTING.md](../CONTRIBUTING.md), rule 17). The one exception is the Google Play version's Cast library from Google and the Google Play services libraries it brings, under Google's own terms ([release.md](release.md#what-a-release-carries)). The libraries and their versions are in the version catalogue, `gradle/libs.versions.toml`. A library that others bring in may be raised past the version they ask for by a constraint in `app/build.gradle.kts`, its reason beside its version in the catalogue: `androidx.navigationevent`, whose 1.1.1 ended the app on a back gesture over a menu. Their licences are recorded by the licence check, which fails the build on a licence not allowed in `app/build.gradle.kts`; `./gradlew licenseeAndroidFossRelease` writes every library in the `foss` release with its licence to `app/build/reports/licensee/androidFossRelease/artifacts.json`, and `licenseeAndroidPlayRelease` the `play` release's to `androidPlayRelease`. There is no hand-kept list to fall out of step. About shows the full text of each library's licence from `app/src/main/assets/licences/<SPDX identifier>.txt` (the app's own licence is the repository's `LICENSE`, which the build adds), so a library under a licence new to the app needs that licence's text there too; `LicenceTextsTest` fails without it.

## Permissions

The app requests these, and no others. The manifest test fails when the merged manifest requests anything else.

| Permission | Why |
|---|---|
| `INTERNET` | radio-browser, station streams and their playlists, logos, song artwork while the user has it switched on, and the Icecast directory's list while the user has it switched on |
| `ACCESS_LOCAL_NETWORK` | Casting: finding devices on the local network and connecting to them. Android 17 asks the user for it, as "Nearby devices", when the Cast sheet first looks for devices: never while Cast is off in Settings |
| `ACCESS_NETWORK_STATE` | Knowing when the phone has no network: the player waits instead of failing, and a data refresh does not count being offline as a server failure; and whether its network is metered, for Only on Wi-Fi, the Icecast directory's and song artwork's |
| `WAKE_LOCK` | The player's network wake lock, so playback and recording continue with the screen off; and its own partial wake lock while it waits to reconnect, at most until it gives up ([playback.md](playback.md#live-behaviour)); another while casting ([playback.md](playback.md#awake-while-casting)); and another while an alarm rings ([playback.md](playback.md#as-it-rings)) |
| `FOREGROUND_SERVICE` | The playback service runs in the foreground while playing, and the alarms' service while one rings |
| `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | The type of those foreground services, which Android 14 and later require |
| `SCHEDULE_EXACT_ALARM` | Ringing the user's alarms on time. From Android 12 the user gives it, in Android's Alarms & reminders ([playback.md](playback.md#setting-them-with-android)) |
| `RECEIVE_BOOT_COMPLETED` | Setting the alarms again after the phone starts, since Android forgets them |
| `POST_NOTIFICATIONS` | The notification of the alarm ringing, with Snooze and Stop, and Missed alarm. Asked for after the first alarm is added; nothing else needs it |
| `USE_FULL_SCREEN_INTENT` | Showing the alarm ringing over the lock screen. From Android 14 the user may have to allow it |
| `VIBRATE` | An alarm set to vibrate |
| `<app ID>.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` | Added by AndroidX; defined and held by the app itself, so that receivers it registers while running cannot be called by other apps |

No storage, location or microphone permission: recordings go through the media store, which needs none for the app's own files, or into a folder the user chose with the system's folder picker, which grants that folder alone; the country comes from the SIM, the network or the phone's region; and nothing is captured from a microphone. Android exempts media session notifications from the notification permission, so playback needs none, and the app shows its messages in the app; only the alarms post notifications of their own.

## One module, three packages

There is one Gradle module, `:app`. Its code is split into three packages:

| Package | Holds | May import |
|---|---|---|
| `data` | Models, the HTTP client factory, the radio-browser client and the Icecast directory's list, the database, repositories, settings, validators, backup and cache clearing, the play reports, the debug log (`DebugLog`), the logo store (`data.image`) | Neither of the others |
| `playback` | The playback service, the player interface the UI uses, stream resolving, reconnecting, song information, the address of the song's picture, sleep timer, alarms and their service, notifications, when a play counts as one to report, Exit, the recorder (`playback.recording`), and casting (`playback.cast`) | `data` |
| `ui` | The frame and navigation, the theme (`ui.theme`), shared components (`ui.components`), formatters (`ui.format`), and one package per feature with its view models | `data` and `playback` |

A test fails if `data` imports `playback` or `ui`, or if `playback` imports `ui`.

## Layers and data flow

```
screen -> view model -> repository (data) -> database <- network refresh (data)
                     -> player interface (playback) -> playback service
```

- **Local first.** Screens read lists from the database only. The network only updates the database. What was fetched is kept and shown until a refresh succeeds. The rules and numbers are in [data.md](data.md).
- **One HTTP client factory** in `data` builds every OkHttp client: for the radio-browser API and the Icecast directory's list, for logos and song artwork, and for streams (Media3 plays through it). It applies the address rules, size caps and User-Agent. The one exception is casting, whose own connections reach only devices on the local network. The app's code has no other route to the network, and a static test enforces this ([quality.md](quality.md#network)).
- **Untrusted data is checked once.** One implementation of the text and address checks serves every source: the API, the Icecast directory's list, playlists, stream metadata, logos, song artwork and imported backups.
- **The player service.** One Media3 player runs in a media session service. The UI talks to it through the player interface in `playback`. The player's commands are called on the main thread. See [playback.md](playback.md#the-player-interface).
- **The alarms.** `AlarmReceiver`, not exported, takes Android's alarms and their notification's Snooze and Stop; `AlarmResetReceiver`, on only while an alarm is on, takes Android's broadcasts after which the alarms are set again. Each hands them to `Alarms` in `playback`, which rings them and tells their table what became of them. See [playback.md](playback.md#alarms).
- **Narrow reads.** Screens and view models read the narrowest flow they need, such as `state.map { it.item }.distinctUntilChanged()` for what is loaded, and read the player's ticking progress only where a ticking value is shown. A screen-level composable never reads the whole player state.
- **Manual wiring.** One app graph object, created by the `Application`, builds and exposes the repositories and the player. Screens and view models get what they need from it; entry functions receive it. There is no DI framework.
- **Navigation.** Each feature has its navigation keys and its own entry file. The Now playing pane on large screens (1,200 dp and wider) is part of the app frame, not a navigation destination.
- **Start-up work.** The user's alarms are set with Android again. Disk-only recovery may run when the process starts, in the background: ending sessions left in progress by a killed app, recovering recordings, dropping the rows of recordings whose file is gone, removing logo records whose file is missing, removing the temporary files of exports that a process ended part-way, removing the logos from the phone that no station the user added and no edit of the user's uses, deleting history and recordings older than Keep history and Keep recordings keep ([data.md](data.md#retention)), and pruning old lists. A failure of storage ends only the piece of work it stopped, never the app ([data.md](data.md#damage-to-each-store)). Work that uses the network waits for the app's screen, never runs merely because the process started, since another app can start the process by connecting to the playback service: the favourites re-check runs when the screen is first opened in the process, for which `MainActivity` calls `RadioHzGraph.onAppOpened()`, and the play reports are sent, if they are due, each time it comes to the front, for which it calls `onAppShown()` ([data.md](data.md#play-reports)). It keeps the Icecast directory's list up to date only while its window is started (`IcecastRepository.keepUpdated`, [data.md](data.md#the-icecast-directory)). List refreshes need no start-up work: a list refreshes when a screen opens it.

## Contracts

These are frozen. Changing one needs the owner's approval ([CONTRIBUTING.md](../CONTRIBUTING.md), rule 18). Paths are under `app/src/main/kotlin/com/celsoazevedo/radiohz/` unless they say otherwise.

| Contract | Where | Guarded by |
|---|---|---|
| Model types: station, the fields of a station's record that only radio-browser has, the user's edit of a station, favourite, alarm, session, track, song, recording, how a station's recordings are converted, country, language, list key, list state, settings, the Icecast directory's list's status | `data/model/` | `ModelImmutabilityRuleTest` |
| Repository interfaces: stations, the stations the user adds, the user's edits of stations, reference lists, favourites, alarms, history, recordings index (read, and the recorder's writes), settings, backup, cache, the Icecast directory's list | `data/*Repository.kt` | |
| Logo store interfaces: what screens get, and what Clear cache uses | `data/image/LogoRepository.kt` | |
| No logo: the icon, its size and colour, and the colour behind it, for a station without a logo | `data/image/NoLogo.kt` | `NoLogoTest` |
| The two HTTP clients other layers get: logos and streams | `data/HttpClientFactory.kt` | |
| The player's interface to the UI: its state, its progress and its messages | `playback/RadioPlayer.kt`, `playback/PlayerState.kt` | `PlayerStateTest` |
| The check of a stream address before a station the user adds is saved | `playback/StreamCheck.kt` (the interface) | |
| The alarms' ringing, for the screens | `playback/AlarmControls.kt` | |
| The database schema: entities, version 5, DAO getters, and the migrations | `data/db/`, `data/image/LogoEntity.kt`; exported to `app/schemas/` | `SchemaTest`, `MigrationTest` |
| Navigation keys | `ui/navigation/Destination.kt` | `DestinationTest` |
| How screens navigate | `ui/navigation/Navigator.kt` (the interface) | |
| One entry file per feature, and the two composables the frame and History call: `NowPlayingPane`, `RecordingsTab` | `ui/<feature>/<Feature>Entries.kt` | `DestinationTest` |
| The app graph and what it exposes | `AppGraph.kt`, and the parts below | |
| The manifest: permissions, the playback service, the alarms' receivers and service, backup and transfer rules, network security, locale configuration, removed library initializers, predictive back, the app icon | `app/src/main/AndroidManifest.xml`, what the Google Play version adds to it (`app/src/play/AndroidManifest.xml`), `app/src/main/res/xml/`, `app/src/main/res/resources.properties`, `app/src/main/res/mipmap-anydpi/` and its layers `app/src/main/res/drawable/ic_launcher_*.xml` | `ManifestTest`, `AppIconTest` |

What may change without approval: the bodies behind these signatures, the DAOs' queries, private members, and each feature's entry file beyond the signatures of its functions.

### Schema changes

The user's data survives every change of the schema. The schema started again at version 1 for the first release, leaving behind the test builds' versions, up to 7, with no migration from them; Room has no destructive fallback. An approved schema change takes a new database version, exports its schema to `app/schemas/` beside those of the earlier versions, which stay, adds the version and hash `SchemaTest` pins, and adds a migration that keeps every row to `RadioHzDatabase.MIGRATIONS`, with a test in `MigrationTest` that creates the earlier version from its exported schema, fills it, and opens it through the app's own open. `MigrationTest` fails when a version has no schema file or a step from one version to the next has no migration, and opens a database of each earlier version, created from its schema, at the newest. Room's own migration from the exported schemas (`AutoMigration`) is not used: for a dropped index it rebuilds the whole table.

A database of a version Room has no migration for, newer than the app's or older, is kept aside, never emptied, and its data read back ([data.md](data.md#schema), `DatabaseVersionTest`). The rescue reads the tables and columns it knows; a migration that changes one of those changes the rescue with it, so that it still reads copies of every earlier version ([data.md](data.md#a-damaged-database)).

### The app graph

`RadioHzApplication` creates `RadioHzGraph`, which implements `AppGraph` from two parts, each filled in by its own code:

| Part | File | Builds |
|---|---|---|
| Data | `data/DataGraph.kt` | The database, the HTTP client factory, every repository (the stations the user adds among them, with their logos from the phone, the user's edits of stations, and the Icecast directory's list), and whether the database was reset (`databaseReset`, [data.md](data.md#a-damaged-database)); it creates the logo part. It holds the station in use by the player (`stationInUse`, [data.md](data.md#the-station-copy)), starts the network start-up work from `onAppOpened()`, and sends the play reports due from `onAppShown()` |
| Logos | `data/image/LogoGraph.kt` | The logo store |
| Playback | `playback/PlaybackGraph.kt` | The player; the playback service reaches it through the Application. The check of a stream address (`streamCheck`), apart from the player. The user's alarms (`alarmControls`). `RadioHzGraph` gives it the station's details line from `ui.format` (`stationDetails`), which the media session shows before a song is known ([playback.md](playback.md#notification-and-lock-screen)) |

- `AppGraph` gives screens only what they need: the recordings index to read (the recorder writes through `DataGraph`), the logo store's image loader (Clear cache alone clears logos), and one cache entry point.
- Members are read when first used, so the app starts while a part is not built yet.
- It is built as the process starts. In a process started before the phone's first unlock since a restart, which only an alarm does, the app's data cannot be read, so the graph is built when first used after the unlock; until then only the alarms work, which `RadioHzApplication` holds for it ([playback.md](playback.md#before-the-first-unlock)).
- Creating a part does no work on the calling thread. It may start disk-only start-up work in the background; network work waits for `onAppOpened()` and `onAppShown()`.
- UI tests pass a `TestAppGraph` (in `src/test`), which holds a fake for every member, wired together ([testing.md](testing.md)).

### Navigation

| Key | Argument | Entry file |
|---|---|---|
| `Stations` | | `ui/stations/StationsEntries.kt` |
| `Genres`, `Countries`, `YourStations` | | `ui/stations/StationsEntries.kt` |
| `StationList` | `list`: the list key of a section, a genre or a country; a search key is refused | `ui/stations/StationsEntries.kt` |
| `Favourites` | | `ui/favourites/FavouritesEntries.kt` |
| `History` | `tab`: Listening, Tracks or Recordings; `stationId`: the station Tracks is filtered to, from the player | `ui/history/HistoryEntries.kt` |
| `Session` | `sessionId`: the session shown in the detail (compact and medium) | `ui/history/HistoryEntries.kt` |
| `RecordingDetails` | `recordingId`: the saved recording whose details the page shows | `ui/recordings/RecordingsEntries.kt` |
| `NowPlaying` | | `ui/player/PlayerEntries.kt` |
| `StationDetails` | `stationId`: the station whose details the page shows | `ui/player/PlayerEntries.kt` |
| `Alarms` | | `ui/alarms/AlarmsEntries.kt` |
| `SetAlarm` | `stationId`: the station of the new alarm whose time the page of alarms asks for, from a station's menu | `ui/alarms/AlarmsEntries.kt` |
| `Settings`, `Appearance`, `Language`, `Country`, `Sources`, `Playback`, `RecordingOptions`, `AlarmDefaults`, `CastOptions`, `ExportBackup`, `ImportBackup`, `AddStation`, `Help`, `About`, `Licences` | | `ui/settings/SettingsEntries.kt` |
| `StationForm` | `stationId`: the station the user added that the form edits; none for a station to add | `ui/settings/SettingsEntries.kt` |
| `EditStation` | `stationId`: the station from radio-browser or the Icecast directory that the user edits | `ui/settings/SettingsEntries.kt` |
| `LicenceText` | `licence`: the SPDX identifier of the licence whose text the page shows | `ui/settings/SettingsEntries.kt` |

- Not destinations: the Now playing pane on large screens (the frame shows `NowPlayingPane` from the player's entry file), History › Recordings (the History screen shows `RecordingsTab` from `ui/recordings/RecordingsEntries.kt` under its tabs), search results and filters (part of the Stations page), menus and dialogs, the message after a station is saved (the frame shows `StationSavedMessage` from `ui/settings`), and the ringing alarm: in the app a card over the page, which the frame shows (`RingingBar` from `ui/alarms`), and over the lock screen an activity of its own, `RingingActivity`, which only the app itself can open ([features/alarms.md](features/alarms.md#over-the-lock-screen)).
- The frame (`ui/RadioHzApp.kt`) owns the one back stack and the list of entry functions, built once; a feature edits only its own entry file.
- History and Recordings share one screen. History owns the screen: its header, the tabs, which tab is chosen, and the layout at each window size; for the Recordings tab it calls `RecordingsTab(graph, navigator)` where the tab's content goes. Recordings owns that content and its view model. `RecordingsTab` is composed inside the History entry, so a view model it creates with `viewModel { }` lives in the History entry's view model store and is cleared with it. Neither feature edits the other's entry file.

## Where new code goes

| Code | Place |
|---|---|
| Talking to radio-browser, caching, the database, settings, validation | `data` |
| Backup export and import, Clear cache, and the backup coverage test | `data`. The settings screens only call `BackupRepository` and `CacheRepository` |
| Downloading, checking and storing logos; downloading and checking song artwork, which is kept in memory only, and reading the documents that name a song's picture | `data.image` |
| What a station without a logo shows: the icon, its size and colour, and the colour behind it | `data.image`, `NoLogo.kt`: constants and one pure function, used by both drawings below |
| Drawing that icon on screen, at any size | One composable in `ui.components` |
| Drawing that icon as a bitmap for the notification and lock screen | The logo store's image loader, in `data.image` |
| Anything the playback service or an alarm does | `playback` |
| Capturing and writing recordings, where a file goes and its life there | `playback.recording` |
| Casting | `playback.cast`, with DLNA in `playback.cast.dlna`; what only one version has, in the same package under `app/src/foss` or `app/src/play` |
| Colours, type, shapes, icons, motion | `ui.theme` (motion in `Motion`, [design-system.md](design-system.md#motion)) |
| A piece of UI used by more than one screen | `ui.components` |
| Showing the player's messages, how a backup transfer ended, and that the database was reset | The app frame, as snackbars |
| Formatting for display: times of day following the 12 or 24-hour setting, day headings, durations, sizes, the place and tags line, format and bitrate labels, country and language names, the text a song is copied as | `ui.format`, one function for each |
| A screen and its view model | its feature package under `ui` |
| Text the user sees | the feature's strings file, `values/strings_<feature>.xml`: `stations`, `favourites`, `alarms`, `history`, `recordings`, `player`, `settings`; `values/strings_playback.xml` for the notification and other playback text; `values/strings_cast.xml` for casting, wherever it shows; `values/strings.xml` for shared text only |
| Tests | `src/test` (JVM) or the instrumented test source set (emulator) |
| Test fakes | In `src/test`, in the package of what they stand in for, shared by all tests: fakes of the data repositories in `data`, a fake logo repository in `data.image`, a fake player in `playback` |
| The script that makes the tone fixtures for playback and recording tests | `scripts/`, shared by both |

### Shared code

Each feature uses only shared components for anything another feature also shows. A component needed twice moves to `ui.components` ([CONTRIBUTING.md](../CONTRIBUTING.md), rule 6).

- A feature keeps what only it uses in its own package (`ui/<feature>/`) and its own strings file (`values/strings_<feature>.xml`), even when it is general enough to share. It moves to shared code when a second feature needs it.
- Shared code is `ui.components`, `ui.format`, `values/strings.xml`, the frame, and [design-system.md](design-system.md), which lists every shared piece. Each changes in a change of its own, never inside a feature's change: a feature that needs something shared asks for it first, and builds on it once it has landed. Two features working at once then never edit the same shared file.
- The exception: a feature may add an icon it needs, from the same set and in the same form ([design-system.md](design-system.md#icons)), as a new file in `res/drawable` in its own change. The icon list in design-system.md is brought up to date with the next shared change.

## Screens and view models

How a screen's logic is written, so that every feature does it the same way. The worked example is the frame's `PlayerMessagesViewModel` in `ui/RadioHzApp.kt`, with its test `PlayerMessagesViewModelTest`; how to test a view model is in [testing.md](testing.md#view-models).

- **One view model per screen,** a `ViewModel` in the feature's package. It takes only the members of the app graph it uses, as constructor parameters, never the graph itself: `class FavouritesViewModel(favourites: FavouriteRepository, settings: SettingsRepository, player: RadioPlayer) : ViewModel()`.
- **Created in the entry,** with `viewModel { }` from `androidx.lifecycle.viewmodel.compose` (lifecycle 2.11.1, `ViewModel.kt`), passing what it needs from the graph the entry function receives:

  ```kotlin
  entry<Destination.Favourites> {
      val model = viewModel { FavouritesViewModel(graph.favourites, graph.settings, graph.player) }
      FavouritesScreen(model, navigator)
  }
  ```

  The frame's `rememberViewModelStoreNavEntryDecorator` gives each entry its own view model store, keyed by the entry and cleared once the page has left the back stack and moved away (lifecycle-viewmodel-navigation3 2.11.1, `ViewModelStoreNavEntryDecorator.kt`). So a view model outlives rotation and lives as long as its page. The screen composable takes the view model, or its state and callbacks; screen tests pass one built from `TestAppGraph`.
- **State is one immutable value:** a `data class` of everything the screen shows, exposed as a `StateFlow`, built from the repositories' and the player's flows and shared with `stateForPage(viewModelScope, initial)` (`ui/components/PageState.kt`). It is read while the app is shown, whatever page is open (the frame marks it shown with `AppShown()` while its window is started), and while a screen collects it; once neither has been so for 5 seconds the reads stop, and the state keeps its last value. A page under the one shown is not composed (Navigation 3), so nothing collects its state, yet it stays current: a page that comes back shows on its first frame what changed while it was away, rather than what it showed when it was left followed by the change. (Read only while collected, the state would keep its last value once its page had been away 5 seconds, and `collectAsStateWithLifecycle` starts from that value.) The exception is a value that no flow gives, such as the counts on Export backup and the storage of recordings on Settings, Recording options and Recordings: it is read as the page comes to the front, so it can change just after the page shows. With the app in the background nothing is read, and the 5 seconds outlast a rotation, so turning the phone does not start the reads again. The initial value is what the screen shows before the first read, usually its Loading state. The screen collects it with `collectAsStateWithLifecycle()` (lifecycle-runtime-compose 2.11.1, `FlowExt.kt`).
- **Narrow reads from the player:** the state takes only what the screen shows, such as `player.playingStationId()` for the playing marker or `player.state.map { it.item }.distinctUntilChanged()`. The ticking `progress` is never part of a screen's state: the one composable that shows a ticking value collects it ([Layers and data flow](#layers-and-data-flow)).
- **Paged lists stay outside the state value,** as their own flow cached in the view model: `val sessions = history.sessions().cachedIn(viewModelScope)` (paging 3.5.3, `CachedPagingData.kt`). The screen collects them with `collectAsLazyPagingItemsWhileStarted()`, which reads them only while the screen is started, and shows them with `ListStateContent(items.listState, ...)`, which turns their load states into a `ListState` by the one rule (`pagedListState`, [design-system.md](design-system.md#states-messages-and-dialogs)). Each list of paged items, `PagedStations` and History's `PagedRows`, calls `AskForRowsOnScreen(items, state)` beside its lazy list or grid: Paging passes the rows the screen asks for to the read shown, so rows asked for while a new read runs, as after a jump far down, go to the read it replaces, and a new read that finds the same rows changes nothing on screen, so nothing would ask it again (PagingDataPresenter.kt and LazyPagingItems.kt, Paging 3.5.3). Each time a read shows (its source's refresh becomes NotLoading), it asks that read for the rows on screen it has not loaded, and only those, so a read that brings them asks for nothing more. `PagedRowsAskedRuleTest` holds every list of paged items to it. Short lists with a `ListState` (a Stations home section, the languages) go into the state value as they are: the data layer gives a read that fails as their Error state ([data.md](data.md#damage-to-each-store)). A short list read from the phone without one (the favourites, the recordings) becomes one with `asListState()`, and Retry collects it again: `retries.flatMapLatest { favourites.favourites(sort).asListState() }`, where `retries` is a `MutableStateFlow` that Retry changes.
- **The text of a field is the field's own state,** a `TextFieldState`, which typing changes at once, never a value of the state that the field shows: that comes back a moment later, and would put the text back over what was typed meanwhile. The screen holds it (`rememberTextFieldState()`), as every search does, or the view model does, where it fills the field too, as a station's form does (`ui/settings/StationFields.kt`), kept in its `SavedStateHandle` with `saveable` (lifecycle 2.11.1, `SavedStateHandleSaver.kt`). What follows from the text is read from it with `snapshotFlow`, and an action such as Save reads the text itself.
- **Suspend calls** to a repository, and the player's `deleteRecording`, `removeMissingRecordings`, `forgetStationConversions`, `recordingStorage`, `chooseRecordingFolder` and `convertedFormats`, run from `viewModelScope`, which outlasts a rotation and ends once the page has left the back stack and moved away, about 0.3 seconds after Back. A write goes through `launchWrite` (`ui/components/Writes.kt`), which starts it there at once and runs it to its end even if the page is left meanwhile (`NonCancellable`), so that a change the user made is made whatever they do next, short of the process ending; writes to one store end in the order they were made, since the store takes them in turn. It passes on a cancellation of the write's own, and on a failure hands the view model the message to put in its state:

  ```kotlin
  fun remove(stationId: String) =
      launchWrite(onFailure = { message.value = it }) { favourites.remove(stationId) }
  ```

  A call whose failure needs no message, such as a Retry whose list shows its own state, passes `onFailure = {}`. Once the page is left, what follows a write in its state shows nowhere, a failure's message included; what must be told then goes to a view model of the frame, as an alarm that was set goes to `AlarmsFrameViewModel`. So a write never opens or closes a page itself. What must stop with its page is launched in `viewModelScope` itself: reading what the page shows, and trying a stream address before a station is saved, which is given up once the page has moved away. So is copying an Icecast entry before its page opens; Stations stays under the other tabs, so its scope lasts, and the page opens only while Stations is still on top (`LocalPagePlace`). A Retry and History's Select all read, but go through `launchWrite` too, which hands them their failure or passes it over: running to the end once the page is left does no harm. A page's hearts read the favourites' IDs with `heartIds()`; adding and removing go through the frame's favourite actions, `LocalFavouriteActions`, whose `FavouriteActionsViewModel` writes through `launchWrite` ([design-system.md](design-system.md#states-messages-and-dialogs)).

  The screen shows the state's message in the app's snackbar with `SnackbarMessage(state.message?.let { stringResource(it) }, model::messageShown)`, or, where a message gives a count, as "3 songs deleted" in History, with a `ScreenMessage` in the state, passed as it is: `SnackbarMessage(state.message, model::messageShown)`. It calls `messageShown()` to clear it once the snackbar has gone, as the frame does with the player's messages. A message with an action, such as the favourite actions' Undo, calls `LocalSnackbarHostState.current.showSnackbar` itself. A failed write says `change_failed`, "Could not make the change. Please try again.", unless the feature's document gives its own message (Import does). A read that fails is the list's Error state, not a message.
- **Player commands run on the main thread,** where the player lives ([playback.md](playback.md#the-player-and-its-service)). Call them from a click, or from a view model function a click calls: `viewModelScope` runs on the main thread (`Dispatchers.Main.immediate`, lifecycle 2.11.1, `CloseableCoroutineScope.kt`). Never call one from a background dispatcher.
- **Playing a station or a saved recording, Exit, Record and Stop** go through `LocalPlayerActions` from the composable, never straight to the player: it asks first when a recording would end, and always before a recording starts or stops ([design-system.md](design-system.md#player)). The player's other commands (`play`, `pause`, `playOrPause()`, `setSleepTimer`, `extendSleepTimer`, `seekTo`) never end a recording in a way that asks, and are called directly.
