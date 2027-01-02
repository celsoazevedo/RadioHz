# Settings and the menu pages

The pages the app menu opens: Add a station (its page and the form), Edit station, Settings (with Appearance, Language, Country, Sources, Playback, Recording options, Alarm defaults, Cast options, Export backup and Import backup), Help, and About (with Open-source licences). The menu itself and Exit are in [frame-and-navigation.md](frame-and-navigation.md), and Alarms, which it opens too, in [alarms.md](alarms.md). Every setting, its default and its effect is in [settings.md](../settings.md).

The code is in `ui/settings`: one screen and one view model for each of Settings, Appearance, Country, Sources, Playback, Recording options, Alarm defaults, Cast options, Export backup, Import backup, a station's form, Edit station, Open-source licences, a licence's text and About, and the screens of Language, Add a station and Help, which have none: Language reads the app's languages and the choice from Android and the app's resources (`ui/AppLanguage.kt`), and Add a station and Help show only text from the app. Open-source licences and a licence's text share one class of view model, `ReadingViewModel`. About's view model holds only the debug log's switch and Export debug log. The windows of Start page and Keep history, Playback's two windows, the six windows of Recording options, the four of Alarm defaults, the two of Cast options, and Sources' Update the list, are the shared `ChoiceDialog` ([design-system.md](../design-system.md#states-messages-and-dialogs)), in the frame every window shares; the form's window for a logo's web address is the shared `AddressDialog`, in the same frame. The form and Edit station share their frame, the Name and Website fields, the logo's group with its window, and the fields kept in the saved state (`StationFormParts.kt`, `StationFields.kt`), so each part has one implementation. Settings' Delete history is the shared `DeleteHistoryDialogs` with its `DeleteHistoryViewModel` ([design-system.md](../design-system.md#states-messages-and-dialogs)), which History's title bar opens too. `TransferMessages`, which the frame calls, tells how a backup transfer ended; `StationSavedMessage`, which the frame calls too, shows the message after a station is saved.

## Settings

### What it shows

A page with a back button and the title "Settings", in groups, each a group of rounded items under its heading ([design-system.md](../design-system.md#groups)), each item led by its icon in a tonal circle (in brackets):

| Group | Items |
|---|---|
| General | Appearance (`ic_palette`), showing the theme and mode ("Blue · System"), or "Wallpaper colours" in place of the theme while it is on; Language (`ic_language`), only while the app has more than one language, showing the language chosen, named in itself ("Deutsch"), or "Automatic · English (United Kingdom)" with the language Automatic shows now, named the same way; Country (`ic_flag`), showing the choice ("Portugal", or "Automatic · United Kingdom" with the country Automatic gives; "Automatic" alone when it gives none); Start page (`ic_home`), showing the page the app opens on ("Stations"), by the name its tab has now, or "Automatic · Favourites" or "Automatic · Stations" with the page Automatic gives now; Sources (`ic_radio`), "Where stations come from"; Playback (`ic_network_check`), "Buffering, reconnecting and song artwork" |
| History | History (`ic_history`), a switch, with "Your saved history is kept for the time chosen in "Keep history". To delete it, use "Delete history"." under it; Keep history (`ic_auto_delete`), showing the period ("3 months"), whether History is on or off, since the period applies while it is off too; Delete history (`ic_delete`) |
| Recording | Recording (`ic_fiber_manual_record_filled`, the record dot), a switch, with "Your recordings are kept for the time chosen in "Keep recordings". To delete them, use "Delete recordings"." under it; Recording options (`ic_instant_mix`), whether Recording is on or off, since Keep recordings applies while it is off too, showing its choices in short: how long recordings are kept, where they are saved and, when the phone can convert, the recording format ("Forever · On this device · Automatic"); Delete recordings (`ic_delete`), which reads "No saved recordings" under it, and cannot be tapped, while there is no saved recording |
| Alarms | Alarms (`ic_alarm`), a switch, with "When off, your alarms are kept but do not ring." under it; and, only while it is on, as neither means anything without alarms: Alarms tab (`ic_bottom_navigation`), a switch, with "When off, open "Alarms" from the menu." under it; Alarm defaults (`ic_instant_mix`), "What new alarms start with" |
| Cast | Cast (`ic_cast`), a switch, on by default, with "When off, the "Cast" button is hidden." under it; and, only while it is on: Cast options (`ic_instant_mix`), "Play through this device" ([cast](#cast)) |
| App data | Clear cache (`ic_delete_sweep`), showing the space used ("12MB used"); Export backup (`ic_upload`); Import backup (`ic_download`) |

An item that comes or goes with a switch opens or closes its room, and the items beside it take their new corners steadily. Recording options names the place chosen alone ("On this device", "SD card", "USB drive", or the chosen folder's name), or, while it is not there, which ("SD card not available", "USB drive not available", or "Storage not available" for a folder); the places, the folder's name, whether the place chosen is there and the formats the phone can convert to are the player's, read as the page opens, the place again when the place chosen changes and as the page comes to the front, as Recording options does ([Settings › Recording options](#settings--recording-options)). The page shows once the settings, the space used and these are read: nothing shows before them. Delete recordings knows whether there is a saved recording from the recordings' list, the recording in progress not counted.

While an export runs, Export backup reads how far it has gone, "Exporting · 45%"; while a file chosen to import is read, or imported, Import backup reads "Reading the file · 45%" ("Reading the file" alone while the share is not known, over an indeterminate indicator) or "Importing · 45%"; each over a linear progress indicator that shows the same ([data.md](../data.md#progress)). The share goes up in place. This holds from the moment it starts until it ends, and on the page opened again while it runs, since the page shows what the data layer is running ([data.md](../data.md#backup)). Both items still open their pages, which show the transfer too. While it runs, the frame also shows a slim line on every page, and TalkBack hears "Exporting backup", "Reading the backup file" or "Importing backup" once, as it starts ([frame-and-navigation.md](frame-and-navigation.md#states)); the item is not a live region, so the share is not read out as it goes up.

### Actions

| Item | Result |
|---|---|
| Appearance | Opens Settings › Appearance |
| Language | Opens Settings › Language ([below](#settings--language)) |
| Country | Opens Settings › Country |
| Start page | Opens the Start page window: Automatic first, with ""Favourites" if you have any, otherwise "Stations"" under it, then Stations, Favourites and the third tab, as the tabs show them (History, Recordings, or none while both are off), and Alarms while it is a tab, the choice in use chosen. A choice applies at once and closes the window; the app opens on it from then on ([settings.md](../settings.md)) |
| Sources | Opens Settings › Sources |
| Playback | Opens Settings › Playback |
| History switch | Turns the saving of listening history and tracks on or off ([data.md](../data.md#history)). The tabs follow at once ([frame-and-navigation.md](frame-and-navigation.md#what-it-shows)): off, Listening and Tracks go from History, which becomes Recordings, or goes with Recording off too; a session's songs open on their own page leave the back stack. What is saved is kept |
| Keep history | Opens the Keep history window: Forever, 1 year, 6 months, 3 months, 1 month, the period in use chosen. A choice applies at once and closes the window; the deleting is done at the next start ([data.md](../data.md#retention)) |
| Delete history | Opens the Delete history window, the same as History's title bar opens ([history.md](history.md#delete-history)): Listening history, Tracks and Recordings, all ticked, then "Delete forever?", then the deletion, which keeps what is playing now and the recording in progress, and says "History deleted". The window keeps its three choices whatever is switched off, since what is saved is kept |
| Recording switch | Turns recording on or off. Off: Record goes from Now playing ([player.md](player.md#what-it-shows)), the Recordings tab goes ([frame-and-navigation.md](frame-and-navigation.md#what-it-shows)), and a recording in progress stops and keeps its file, as Stop does ([playback.md](../playback.md#ending-a-recording)); recordings stay in their folder. Recording options stays, its choices kept, since Keep recordings applies while Recording is off too |
| Recording options | Opens Settings › Recording options |
| Alarms switch | Turns alarms on or off. Off: none rings, and one that is ringing or snoozed ends as Stop ends it, keeping the file of a recording of its station; its pages, its tab, Alarms in the menus, Set alarm in the menus and in the sleep timer's sheet, and the shortcut on the launcher's icon go ([alarms.md](alarms.md)). The other alarms stay as they are, on or off, and ring again from their next time once it is on, when the snackbar says so if Android does not allow them to; none is said to be missed for a time that passed meanwhile. Alarms tab and Alarm defaults go with it, and come back as they were |
| Alarms tab switch | Makes Alarms a tab, or leaves it to the menu ([frame-and-navigation.md](frame-and-navigation.md#what-it-shows)) |
| Alarm defaults | Opens Settings › Alarm defaults ([below](#settings--alarm-defaults)) |
| Cast switch | Turns casting on or off. Off: the Cast button goes from Now playing ([player.md](player.md#casting)), the app never looks for devices, so Android 17 is not asked for the "Nearby devices" permission and the Google Play version does not load Google's Cast library (loaded before, it stays until the app's process ends), and casting ends as Stop casting ends it: what plays on the device is left paused on this one, with no message ([playback.md](../playback.md#ending-a-recording)). Cast options goes with it, and comes back, its choices kept |
| Cast options | Opens Settings › Cast options ([below](#settings--cast-options)) |
| Delete recordings | Asks first ("Delete all recordings?"), then deletes every saved recording, its file and its row, each through the player, as a single delete is ([recordings.md](recordings.md#actions)), which stops one that is playing first; the recording in progress is kept. A recording on storage that is not there loses its row only, and its file stays. Then it says how many: "3 recordings deleted" ("1 recording deleted" for one). Not offered while there is no saved recording; the recordings stay whatever Recording is |
| Clear cache | Deletes cached station lists, search results, the languages, the countries with stations and logos, except favourites' logos, which stay and are downloaded again as each next shows, the radio-browser server names found, and the Icecast directory's list, without asking ([data.md](../data.md#clear-cache)); what shows, or is opened next, is fetched again, with its logos, and nothing from before shows. It then gives the space used before and after: "Cache cleared: 12MB before, 1.2MB now. Logos of favourites are kept." When it deleted an Icecast directory's list, the message adds "The Icecast directory's list will be downloaded again." The item shows the new space used |
| Export backup | Opens Settings › Export backup ([below](#settings--export-backup)) |
| Import backup | Opens Settings › Import backup ([below](#settings--import-backup)) |

### Cast

The section is called Cast, whatever the device: a switch for all of it, as History, Recording and Alarms have theirs, and the row that opens [Settings › Cast options](#settings--cast-options), named by the switch that page leads with. The two ways of casting are named, "Google Cast" and "DLNA", only where they differ: the Cast sheet's Options and connection says whether the connection to the device is encrypted, which a DLNA one never is. Under its switch, that page tells, while casting, of the connection, the device and the sound it is sent, a saved recording's too, and, unless the station plays through this device, that song titles are not shown while casting; not casting, with Play through this device on, it tells nothing more. A saved recording is cast as a station is, through this device ([playback.md](../playback.md#casting-a-saved-recording)), so the page says nothing of it.

The questions:

| Question | Text | Buttons |
|---|---|---|
| Delete all recordings? | Your recordings will be deleted from where they are saved. This cannot be undone. | Cancel, Delete |

The windows of Start page and Keep history each have the setting's name as their title, then their choices as a group of rounded items, each a radio button row, the choice in use highlighted, and Cancel; Cancel, Back or a tap outside closes them and changes nothing. A window open and the questions are kept through a rotation.

### Backup transfers

- No storage permission: the file picker grants the app the one file chosen. The data layer opens, writes and reads it ([data.md](../data.md#backup)); the page tells it which file.
- A picker closed without a file does nothing.
- An export or import that has started finishes even if the page is left meanwhile, so an export is never left half written and an import that was confirmed is never dropped. The page opened again before it ends shows it as in progress until then.
- The user is told how each transfer ended, once, wherever they are: the frame shows its message in the app's snackbar, on whichever page is open when it ends, Settings or another, for the snackbar's long duration, one message at a time. If the app is not on screen then, the message shows when it is next on screen. The message is marked shown when its snackbar has gone, and is not shown again; one cut short because the app left the screen shows again next time. The data layer keeps the message owed in memory only ([data.md](../data.md#backup)), so none outlives the process.
- If the process ends during a transfer, nothing is owed: when the app is opened again, it shows no message and Settings shows no transfer in progress. An import changed nothing, or, if the process ended just after its database change, left the file's favourites, history and tracks with the old settings ([data.md](../data.md#import)); an export may have left the chosen file part-written, which import refuses as damaged ([data.md](../data.md#export)).
- Reading a file chosen to import is given up when its page is left before the file is read, which owes nothing; a file read waits on its page for the user, and leaving the page, or choosing another file, forgets it ([data.md](../data.md#import)).
- If another transfer reaches the data layer first, as one started on a page opened again just before the first reached it, the data layer refuses the later one, and the user is told it could not save the backup (the file the picker made is deleted) or could not make the change.
- Each outcome has its own message:

| Outcome | Message |
|---|---|
| Exported | Backup saved |
| The file could not be opened or written | Could not save the backup. Please try again. The file it opened, or the empty one the picker made, is deleted, so no partial backup is left; a file chosen to replace that it did not open is kept ([data.md](../data.md#export)) |
| Imported | Backup imported |
| Not a backup, or damaged | This file is not a RadioHz backup, or it is damaged. Nothing was changed. |
| A record over its size cap, or more settings records than their cap ([data.md](../data.md#caps-and-time-outs)) | This file is too large to import. Nothing was changed. |
| Too little free space for the file's copy or its data ([data.md](../data.md#import)) | There is not enough free space on this device to import this backup. Nothing was changed. |
| From a newer version of the app | This backup comes from a newer version of RadioHz. Update the app to import it. Nothing was changed. |
| The file could not be opened, or could not be read to its end | Could not open the file. Nothing was changed. |
| The import failed for another reason | Could not make the change. Please try again. |
| The phone has no file picker | This device has no app for choosing files |

A failed delete or Clear cache says "Could not make the change. Please try again."

## Settings › Playback

How stations play ([playback.md](../playback.md#live-behaviour)). A page with a back button and the title "Playback", one group of items, each led by its icon in a tonal circle, the first two showing their choice:

| Item | Shows | Result |
|---|---|---|
| Buffer before playing (`ic_speed`) | "Shorter", "Standard" or "Longer" | Opens the Buffer before playing window: "How much of a station is loaded before it plays. More takes longer to start, but cuts out less when the connection is weak or changes." over the choices; Shorter, with "Starts quickest, but may cut out on a weak connection." under it; Standard, with "Starts quickly and rarely cuts out."; Longer, with "Takes a few seconds longer to start, but cuts out least."; the choice in use chosen |
| Keep trying for (`ic_update`) | "2 minutes", "10 minutes" or "Until you stop it" | Opens the Keep trying for window: "If a station stops, how long to keep reconnecting before giving up." over the choices; 2 minutes; 10 minutes; Until you stop it, with "After 2 minutes, it tries only while the device is awake, to save battery." under it; the choice in use chosen |
| Song artwork (`ic_image`) | A switch, off by default, and under its name "Some stations send artwork for the song that is playing. This option shows it, if available, in place of the station's logo. It uses a little more data." | Turns Song artwork on or off ([settings.md](../settings.md)) |
| Only on Wi-Fi (`ic_wifi`), while Song artwork is on | A switch, on by default, and under its name "On mobile data and other metered networks, pictures are not downloaded and the station's logo shows." | Turns it on or off; the choice is kept while Song artwork is off ([settings.md](../settings.md)) |

A choice applies at once and closes its window; Cancel, Back and a tap outside close it with nothing changed. The window open stays open through a rotation. The switches apply at once too. A write that fails says "Could not make the change. Please try again." in the snackbar. Nothing shows before the settings are read.

## Settings › Recording options

### What it shows

A page with a back button and the title "Recording options", opened from Settings' Recording options. Each choice but Continue after a pause is the same kind of item: a row with its icon in a tonal circle, its name, and its value under it, which opens the shared choice window ([design-system.md](../design-system.md#states-messages-and-dialogs)). Three groups, with no headings:

| Group | Items |
|---|---|
| Where and how long | Keep recordings (`ic_auto_delete`), showing the period ("Forever"); Save recordings to (`ic_folder`), showing the place and its folder: "On this device · Music/RadioHz", "SD card · Music/RadioHz", "USB drive · Music/RadioHz", or the chosen folder's name, or "Not available" while the place chosen is not there, as an SD card taken out or a chosen folder deleted; recordings then go to the phone ([playback.md](../playback.md#where-files-go)) |
| When a recording ends | Recording limit (`ic_timer`), showing the limit ("No limit", "6 hours"); Continue after a pause (`ic_resume`), a switch, with "Keeps recording to the same file after a pause or a long loss of network. When off, the recording ends instead." under it. Both decide when a recording stops, so they sit together |
| The format | Recording format (`ic_sync_alt`), showing Automatic or Always convert; Converted format (`ic_audio_file`), showing the format ("Opus"); Bitrate (`ic_speed`), showing the converted format's bitrate ("96 kbps"), not shown for FLAC. Over the group, in line with the text inside it, in the page's supporting style (`bodyMedium`, `onSurfaceVariant`), the note "Recordings keep the station's own audio format when possible. Otherwise, they are converted to the format you choose below. To force a conversion of every recording, choose "Always convert"." The group and its note show only when the device can convert to at least one format |

The places offered, the chosen folder's name and whether the place chosen is there are the player's (`RadioPlayer.recordingStorage`), read as the page opens, and again when the place chosen changes and as the page comes to the front, from another page or another app; the last reading shows until the new one is done. An SD card put in or taken out while the page is in front appears the next time it comes to the front. The formats offered are the player's (`RadioPlayer.convertedFormats`), read once as the page opens. The page shows once the settings and these are read: nothing shows before them. A stored converted format the phone cannot encode shows as the one used in its place ([settings.md](../settings.md#rules)). Bitrate opens its room under Converted format as Opus or AAC is chosen, and closes it as FLAC is, the items beside it taking their new corners steadily.

The page opens whether Recording is on or off. While it is off, Keep recordings still applies to the recordings saved ([data.md](../data.md#retention)), and the other choices apply when Recording is next on; Recording going off while the page shows, as by a backup imported, changes nothing on it.

The window open and the question are kept through a rotation, and so is the place on the page.

### Actions

Each row but Continue after a pause opens its window, titled with the row's name: its choices as a group of rounded items, each a radio button row, the choice in use highlighted, and Cancel. A choice applies at once and closes the window; it applies from the next recording, except Recording limit, which applies to the recording in progress too ([settings.md](../settings.md)). Cancel, Back or a tap outside closes it and changes nothing. Continue after a pause is a switch, which the whole row toggles.

| Item | Its window |
|---|---|
| Keep recordings | Forever, 1 year, 6 months, 3 months, 1 month. Forever applies at once. Any other period asks first ("Delete older recordings?"); Delete applies it and deletes at once the saved recordings older than it, and from then on at each start ([data.md](../data.md#retention)); Cancel changes nothing |
| Save recordings to | On this device, SD card and USB drive, each with "Music/RadioHz" under it, the SD card and the USB drive only while one is there or chosen, then Choose a folder…, with the chosen folder's name under it while it is chosen. The place chosen says "Not available" in place of its line while it is not there. On this device, SD card or USB drive is chosen at once. Choose a folder… closes the window and opens the system's folder picker, at the folder chosen before, if any; also while it is chosen, to choose another. A folder on the phone, an SD card or a USB drive is chosen and applies from the next recording; one from anywhere else, as a cloud service, is refused with "Choose a folder on this device, an SD card or a USB drive.", and the place stays as it was. Closing the picker changes nothing. A phone with no folder picker says so, as for a backup |
| Recording limit | 6 hours, 12 hours, 24 hours, 48 hours, No limit. A recording that reaches the limit stops and keeps its file, with "Recording stopped after 6 hours." (the limit named); one already past a limit chosen while it runs stops at once ([playback.md](../playback.md#recording-limit)) |
| Continue after a pause (a switch, no window) | Off, the default: the user's Pause, from anywhere, ends a recording as Stop does, keeping the file, without asking, and so do 5 minutes waiting for the network. On: a pause holds the recording, and Play continues the same file; a wait for the network holds it however long. It applies at once, to the recording in progress too: switched off while a pause holds a recording, that recording ends; switched off during a wait for the network, the 5 minutes count from the start of the wait ([playback.md](../playback.md#ending-a-recording)) |
| Recording format | Automatic, with "Converts only when needed" under it, and Always convert, with "Converts every recording" under it |
| Converted format | Opus, AAC, FLAC, those the phone has an encoder for, with the note "Converting uses more battery and may slightly reduce quality." over them, and under each its description: Opus "Open, small, good quality", AAC "Plays almost everywhere", FLAC "Lossless, large files" |
| Bitrate | The converted format's bitrates: 64, 96, 128, 160, 192 kbps |

The question:

| Question | Text | Buttons |
|---|---|---|
| Delete older recordings? | Recordings older than 3 months will be deleted from this device, now and from then on. (The period chosen is named: 1 year, 6 months, 3 months or 1 month.) | Cancel, Delete |

A failed write says "Could not make the change. Please try again."

## Settings › Alarm defaults

What a new alarm starts with, however it is added; the alarms there are do not change. A page with a back button and the title "Alarm defaults", one group with the choices of [an alarm's card](alarms.md#an-alarms-card), by the same names, icons and values, each led by its icon in a tonal circle:

| Item | Shows | Result |
|---|---|---|
| Snooze (`ic_snooze`) | "5 minutes" | Opens its window: 5, 10, 15, 20 or 30 minutes |
| Snooze limit (`ic_event_repeat`) | "No limit" | Opens its window: Once, 3 times, 5 times or No limit |
| Volume rises over (`ic_volume_up`) | "30 seconds" | Opens its window: Off, 30 seconds, 1 minute or 5 minutes |
| Play for (`ic_timer`) | "30 minutes" | Opens its window: 15 minutes, 30 minutes, 1 hour, 2 hours or Until stopped |
| Vibrate (`ic_vibration`) | A switch, off at first | Applies at once |

A choice applies at once and closes its window; Cancel, Back and a tap outside close it with nothing changed. The window open stays open through a rotation. A write that fails says "Could not make the change. Please try again." in the snackbar. Nothing shows before the settings are read.

## Settings › Cast options

How a station is sent to the device cast to. A page with a back button and the title "Cast options", opened from Settings' Cast options while Cast is on, one group, each item led by its icon in a tonal circle:

| Item | Shows | Result |
|---|---|---|
| Play through this device (`ic_cast_through_device`) | A switch, off by default, with "For stations the device you cast to cannot play. Always used while recording. Uses more battery." under it | Turns casting through this device on or off, at once, while casting too; switched off while recording, the station goes on through this device until another station plays or casting ends, with nothing asked ([playback.md](../playback.md)). Off, a station the device cast to cannot play goes through this device all the same ([playback.md](../playback.md#a-device-that-cannot-play-a-station)). Audio format and Bitrate go with it, and come back as they were |
| Audio format (`ic_sync_alt`), only while Play through this device is on | The format chosen ("Automatic") | Opens the Audio format window: Automatic ("The station's own audio, converted only when needed"), AAC ("Plays almost everywhere"), Opus ("Good quality at low bitrates, but fewer devices play it") and FLAC ("No quality lost in converting, but sends more data over your network"), under "If the device you cast to cannot play the format you choose, it gets AAC.", the choice in use chosen. A choice applies at once, while casting too, and closes the window ([settings.md](../settings.md)) |
| Bitrate (`ic_speed`), only while Audio format shows AAC or Opus | The bitrate of the format chosen ("256 kbps") | Opens the Bitrate window of the format chosen: AAC 128 to 320 kbps, Opus 96 to 256 kbps, the choice in use chosen; each format keeps its own. A choice applies at once, while casting too, and closes the window |

These settings are the same as those in the options of the Cast sheet, which the Cast button on Now playing opens, without the icons: both show and change them through `CastThroughPhone` (`ui/components/CastThroughPhone.kt`).

A write that fails says "Could not make the change. Please try again." in the snackbar. The window open stays open through a rotation. Nothing shows before the settings are read. Cast going off while the page shows, as by a backup imported, changes nothing on it.

## Settings › Appearance

### What it shows

1. A back button and the title "Appearance".
2. **Mode**, a group of two items: the mode, System, Light, Dark, side by side as Material's connected button group: equal buttons 2 dp apart, the outer corners of System and Dark fully round, the inner corners small. The selected one is filled in the accent colour and fully round, Material's checked shape for the group, so that the choice is not shown by colour alone; the others tonal. Each keeps its shape when pressed (`ChoiceButtonGroup`, [design-system.md](../design-system.md#controls)). Then **Pure black**, a switch, "Black backgrounds when dark".
3. **Colour**, a group of two items: **Wallpaper colours**, a switch, "Use your device's colours instead"; then a swatch for each of the nine themes. Each swatch is a circle showing the theme's colours (its primary colour over its secondary and tertiary containers, from its light scheme in every mode), with its name under it. The selected one has a ring and a tick; the others have a thin edge in the outline colour, so that a pale circle shows where it ends on its group. Three swatches share a row (Orange, Yellow, Lime; Green, Teal, Blue; Purple, Pink, Graphite), or fewer when the window is narrow or their names need the room, as at large text sizes. Right to left, the swatches run from the right; the circle itself is not mirrored, since its parts show colours, not a direction. While Wallpaper colours is on, the swatches are dimmed (to Material's disabled opacity, 38%) and cannot be chosen, and still show which theme is kept for when it goes off. On phones older than Android 12 the switch is not shown, and the group holds the swatches alone.

The themes and modes are described in [design-system.md](../design-system.md#colour).

The place on the page is kept through a rotation and when Android ends the app in the background.

### Actions

| Action | Result |
|---|---|
| Wallpaper colours switch | On: the app takes the phone's wallpaper colours at once, and the swatches dim. Off: the theme chosen applies again |
| Tap a swatch | Applies that theme at once; not while Wallpaper colours is on |
| Tap a mode | Applies it at once, in place, also to the window Android shows as the app starts, on Android 12 and later ([design-system.md](../design-system.md#mode-pure-black-and-contrast)) |
| Pure black switch | Turns black backgrounds on or off for dark mode |

A failed write says "Could not make the change. Please try again."

## Settings › Language

Shown while the app has more than one language ([settings.md](../settings.md#language)).

### What it shows

1. A back button and the title "Language".
2. Automatic, with "The device's language, or English if the app does not have it" under it, in a group of its own.
3. Each language the app has, in one group: the one that serves the device's language first, then the others sorted by name in the language the app is shown in.

Each is a radio button; the choice in use is selected, and highlighted in its group. The list has no search bar, unlike Country's: it holds over 40 languages, each named in itself, so a search typed in the app's script would not find most of them, and the device's own language comes first.

Each language is named in itself, with a capital first letter by its own rules ("Français", "Deutsch", "日本語"), and with its region or script only where the app has the language in more than one ("English (United Kingdom)", "Português (Brasil)", "Srpski (latinica)" beside "Српски"). The names are Android's, except where the language's speakers call it otherwise ([text.md](../text.md#translation)). Each name is marked as text in its language, so that TalkBack reads it in that language's voice, "日本語" in Japanese on a page in English, and the phone draws it in that language's letters.

The place in the list is kept through a rotation and when Android ends the app in the background.

### Actions

| Action | Result |
|---|---|
| Tap Automatic or a language | Applies it at once: the app is drawn again in the new language, laid out in its direction, on this page, which stays open, as Country does. Tapping the choice in use changes nothing |
| Back | Returns to Settings, which shows the new choice |

## Settings › Country

### What it shows

1. A back button and the title "Country".
2. A line saying what the country is for, in the supporting style (`bodyMedium`, `onSurfaceVariant`): "Sets the country the "Stations" tab puts first, and its "Popular in" section. "Automatic" takes it from the SIM, the network or the device's region." These are the country's only effects ([stations.md](stations.md#country)), but for its being suggested first on the Country page of Stations' filters ([stations.md](stations.md#filters)): the search and its country filter do not follow it. While the search bar has text or the keyboard is up, the line goes up under the header, giving its room to the search and its results, which at 200% text or on a short window would otherwise have little room above the keyboard; it comes back once the bar is empty and the keyboard down.
3. The search bar, "Search countries": the app's one search bar, as on Stations ([design-system.md](../design-system.md#controls)), with no action at its end.
4. Automatic (the default: from the SIM or network, then the phone's region), showing the country it gives, also while another country is chosen, in a group of its own. When Automatic finds none, it reads "From the SIM, the network or the device's region".
5. Every country the phone knows, named in the phone's language and sorted by name, in one group. The list comes from the phone, not from radio-browser.

Each is a radio button; the choice is selected, and highlighted in its group.

The typed search and the place in the list are kept through a rotation and when Android ends the app in the background.

### Actions

| Action | Result |
|---|---|
| Type in the search bar | Narrows the list, shown from its top, to the countries whose names contain the text, ignoring case and accents ("cote" finds "Côte d'Ivoire"). Automatic is hidden while searching. With no match: "No country has that name" |
| Clear search | Shows at the end of the bar while it has text. Empties the bar and shows the whole list. The focus stays in the bar, so the keyboard stays up; with a keyboard, the focus goes back to the bar. It is the search bar's own, as on Stations ([design-system.md](../design-system.md#controls)) |
| Done on the keyboard | Closes the keyboard; the text and the list stay |
| Tap Automatic or a country | Makes it the country used on the Stations page, at once. The page stays open |

A failed write says "Could not make the change. Please try again."

## Add a station

Stations the user adds are their own, kept on the phone as saved, never updated by radio-browser and never sent to it ([data.md](../data.md#sources)). Settings › Sources lists them to edit and delete; the Stations page lists them to play, in its last section and its Your stations page ([stations.md](stations.md#your-stations)).

### The page

The app menu's Add a station, on every main page and in Now playing's menu, and Settings › Sources › Add a station, open a page of its own over the page shown, as a page opened from it: a back button and the title "Add a station", then its two choices, a group of two rows in the grouped style, each with its icon in a tonal circle (`ic_search`, `ic_link`) and a line under it, shown whole, then under the group, in line with its text, the note "Stations you add are saved only on this device. To help others find them, add them to Radio Browser." Its last words, "add them to Radio Browser", are a link, in the accent colour and underlined, that opens Radio Browser's page for adding a station (https://www.radio-browser.info/add) in the browser, or on a device with no browser says so in the snackbar ("This device has no app for opening web pages"); the app sends Radio Browser nothing. The link's words are a string of their own, put into the note's sentence through its placeholder ([text.md](../text.md#translation)). Sources opens the same page rather than the form, so that Search the directory, the quicker way for most stations, is offered there too, and Back from the form returns to it as from the app menu's.

| Choice | Line under it | Result |
|---|---|---|
| Search the directory | Find it in online radio directories. | Opens Stations, as its tab does, with the search bar focused and the keyboard up ([stations.md](stations.md#actions)); the page leaves the back stack with the rest of the tab's pages |
| Enter its address | Add it with its stream address, the link that plays the station. | Opens the form over the page, as a page opened from it, sliding in along the shared axis ([design-system.md](../design-system.md#motion)). Back from the form returns to the page |

Back closes the page, returning to the page it was opened from. It and the form over it are kept through a rotation and when Android ends the app in the background, as every page is. It works in every window size, beside the rail and beside the Now playing pane, as Settings' pages do ([Window sizes](#window-sizes)).

### The form

A page with a back button and the title "Add a station", opened from Add a station's Enter its address, or "Edit station" for one the user added, opened from Settings › Sources. From the top:

1. **Station**, a group heading, then the station's fields as a group in the grouped style, each an item of it: Material's filled field, with its label and its icon at its start, one line, drawn on the item's colour, its line under the text shown only while it has the focus (`primary`) or an error (`error`), so that the group reads as one calm block and the field being typed in still shows.

   | Field | Icon | Required | Content |
   |---|---|---|---|
   | Name | `ic_radio` | Yes | The station's name, cleaned and capped as any station's ([data.md](../data.md#untidy-data)) |
   | Stream address | `ic_link` | Yes | `http` or `https`. A stream or a playlist. Saved as entered (in its canonical form) and resolved at each play: a playlist is followed by the player as it follows any ([playback.md](../playback.md#stream-addresses)) |
   | Website (optional) | `ic_public` | No | `http` or `https`; Station details shows it, with a copy button |

   Under the group, in line with its text, the stream address's line: "The link that plays the station, starting with http:// or https://", the words of Add a station's "Enter its address" too.
2. **Logo (optional)**, a group heading, then a group in the grouped style. Its first item is the logo's card: the logo as it will look, 72 dp, in a logo's rounded shape ([design-system.md](../design-system.md#station-logos)), the radio icon on its colour while there is none; beside it "Logo", and under that what the logo is: "Shown in lists and on "Now playing"." while there is none, "Image from this device", or the web address, in at most two lines. While there is a logo, the card ends in Remove logo, an icon button (`ic_close`) labelled "Remove logo", which leaves the station without one. Then two rows of the same group, as Settings' rows that open something: each with its icon in a tonal circle and its label, which wraps as it needs, the row growing with it:
   - **From this device** (`ic_folder`) opens the photo picker. The image is copied into the app, made at most 1280 px on its longer side and kept as WebP ([data.md](../data.md#logos-of-stations-the-user-added)).
   - **From the web** (`ic_link`) opens the window "Logo from the web" (the shared `AddressDialog`): the field "Logo address", holding the logo's web address while it has one, with the focus and the keyboard for web addresses, then Cancel and Use. Use, and the keyboard's Done, check the address: one that is not an `http` or `https` web address, an empty field included, shows "Enter an address that starts with http:// or https://." under the field, in the error colour, until the text changes; one that is becomes the logo, in its canonical form, and the window closes. Cancel, Back or a tap outside closes it and changes nothing. The address is fetched and stored as radio-browser's logos are, first for the card.

   A station has one logo at a time: the last one set replaces the other, and the card shows it.
3. **Save**, the whole width less a group's margins: Material's filled button, "Save station" for a station added, "Save" for one edited. Filled rather than tonal, the page's main button elsewhere ([design-system.md](../design-system.md#controls)): it is the one action that completes the form, which Material gives the filled button.

Back, in the header, leaves the form as Cancel would. The keyboard goes from Name to Stream address to Website with Next, and Website's key is Done, which closes it.

No country, language, tags, format or bitrate: the player reads the format and bitrate from the stream. The fields, the logo chosen, and From the web's window with what is typed in it, are kept through a rotation and when Android ends the app in the background.

The form of a station being edited shows once the station is read. One that cannot be read, as in a damaged database, shows "Could not read this station" with Retry in place of the form ([data.md](../data.md#damage-to-each-store)).

The photo picker needs no permission. Where the phone has no photo picker, Android's file picker opens for images instead; with neither, the snackbar says "This device has no app for choosing files". An image that cannot be read or made a logo says "Could not use this image", and the logo stays as it was.

### Save

1. The fields are checked. An empty name shows "Enter a name." under it; a stream address or website that is not an `http` or `https` web address shows "Enter an address that starts with http:// or https://." under it, in the error colour, inside its item. Nothing is saved; changing any field, or setting or removing the logo, clears the errors; a form put back exactly as it was when Save refused it shows them again. The logo's web address needs no check here: From the web's window checked it.
2. A station the user added, or a favourite, that already plays from the stream address (as its stream address or its resolved one) is pointed out: "This address is already saved", "Harbour Jazz plays from this address.", with Edit and Save anyway. Editing a station leaves itself out.
3. The address is tried for up to 8 seconds, as the player would play it ([playback.md](../playback.md#trying-an-address)): Save is replaced by a loading indicator and "Trying the address", centred in its room, which TalkBack reads as it appears. If it does not play: "Could not play this address", "It may be off the air, or the address may be wrong.", with Edit and Save anyway. Edit, Back or a tap outside goes back to the form as it was. Leaving the page while the address is tried gives the try up and saves nothing, unless the try ends while the page still moves away, about 0.3 seconds: the station is then saved.
4. The station is saved, also when the page is left meanwhile, which then closes no other page and says nothing. A station added gets a random UUID as its ID and goes into the favourites, at the end of Your order, in one change ([favourites.md](favourites.md#adding-and-removing)). The page closes, and with a station added Add a station under it too, so the flow ends on the page Add a station was opened from, and the frame says, on whichever page is open, for the snackbar's long duration: after one added, "Harbour Jazz added to favourites. Help others find this station: add it to Radio Browser." with "Open Radio Browser", which opens Radio Browser's page for adding a station (https://www.radio-browser.info/add) in the browser; after one changed, "Changes saved". The app sends Radio Browser nothing.

A save that fails says "Could not make the change. Please try again." and the form stays as it was.

## Edit station

A station from Radio Browser or the Icecast directory can be given its own name, logo and website on this device. The edit is kept apart from the station as its source has it, and never sent: Radio Browser and the directory are not changed or told ([data.md](../data.md)). Now playing's menu, a station's press-and-hold menu, in Favourites and on the Stations page, and Station details' edit button open this page for such a station; for a station the user added, they open its form, Stream address included ([The form](#the-form)). It opens over the page shown, as a page opened from it, and Back returns there.

### The page

The station form without Stream address ([The form](#the-form)), its parts the form's own: a back button and the title "Edit station", then, from the top:

1. A line saying where the station comes from, in the page's supporting style, in line with the text inside the groups (`GroupNote`): "From Radio Browser. Your changes stay on this device; Radio Browser's entry is not changed.", or for a station from the Icecast directory "From the Icecast directory. Your changes stay on this device; the directory's entry is not changed."
2. **Station**, a group heading, then the group of Name (`ic_radio`) and Website (optional) (`ic_public`), the form's fields. They start as the station shows, with the user's edit. While a field differs from the source's, as it is typed, not only once saved:
   - under its text, a smaller line, the field's supporting text, gives the source's value: "Radio Browser: Riverside FM 96.4", or "Radio Browser: none" when the source has none; for the Icecast directory "Icecast directory: nightowl_128_mp3" and "Icecast directory: none". The value is isolated as a name is ([design-system.md](../design-system.md#formatters));
   - at its end, a reset button (`ic_restart_alt`, in `onSurfaceVariant`, as the field's own icons), labelled "Use Radio Browser's name" or "Use Radio Browser's website" ("Use the directory's name", "Use the directory's website"), puts the source's value in the field, and the line and the button go.

   A name differs when, once cleaned, it is neither empty nor the source's: an empty name is saved as the source's, so it does not. A website differs when neither as typed nor in its canonical form is it the source's: so an empty website differs from a source's website, and is saved as none.
3. **Logo (optional)**, a group heading, then the form's logo group: the card, with the logo as it will look, on the station's own colour while there is none, "Logo", and under it "Image from this device", the web address, or, while the logo is the source's and the source has none, "Radio Browser has none for this station." ("The Icecast directory has none for this station."). While the logo differs from the source's, its line is in the accent colour (`primary`) and the card ends in a reset button, "Use Radio Browser's logo" ("Use the directory's logo"), which puts the source's logo back, or none. There is no Remove logo: the reset is the way back. Then From this device and From the web, as in the form: an image from the device is kept as a station the user adds keeps its logo, with the same size and format ([data.md](../data.md#logos-of-stations-the-user-added)), and From the web's window checks the address.
4. **Save**, the form's filled button, "Save".
5. While the station, as stored, has an edit: under Save, **Use Radio Browser's details** ("Use the directory's details"), a text button the whole width less a group's margins (`PageButton` in a text button's colours).

The fields, the logo chosen, and From the web's window with what is typed in it, are kept through a rotation and when Android ends the app in the background, as the form's are. The page shows once the station is read. A station that cannot be read, one the device does not have, and one the user added show "Could not read this station" with Retry in place of the page ([data.md](../data.md#damage-to-each-store)).

### Save and going back

- **Save** checks the website: one that is not an `http` or `https` web address shows "Enter an address that starts with http:// or https://." under it, in the error colour, in place of the source's line, until the text changes; nothing is saved. An empty website, and an empty name, need no message. Otherwise the fields are stored as the station's edit: the name cleaned and capped as any station's, the addresses in their canonical form, and each field that is the source's, or an empty name, kept as the source has it, so that it follows the source's updates. The page closes and the frame says "Changes saved", as after a station the user added is changed.
- **Use Radio Browser's details** removes every edit of the station at once, saved straight away, puts the source's values in the fields, and leaves the page open; the button goes. The snackbar says "Your changes were removed" with Undo, for the snackbar's long duration: Undo puts the edit back, and the fields as they were. Leaving the page ends the message. A second tap before the button goes removes nothing more and keeps that Undo.

A save, a removal or an Undo that fails says "Could not make the change. Please try again." and the page stays as it was.

## Settings › Sources

A page with a back button and the title "Sources", in three groups:

1. **Radio Browser** (`ic_public`), "The main directory. Always used.", with a switch that is on and cannot be changed. Under it, in its group, **Send play reports** (`ic_upload`), a switch, on by default ([settings.md](../settings.md)), and under it: "Tells Radio Browser which of its stations you played, so that they count towards its lists of popular stations. Sent together at most once a day, without the times you listened." Switching it off empties the list of stations to send ([data.md](../data.md#play-reports)).
2. **Icecast directory** (`ic_radio`), with a switch, off by default ([settings.md](../settings.md)), and under it: "Adds streams from the Icecast directory to your search results. Its list, around 10MB, is downloaded from time to time while you use the app. Streams you play or add to your favourites are kept on this device." While it is on, under it:
   - In its group, each opening and closing its room with the switch, each with its icon in a tonal circle, **Update the list** (`ic_event_repeat`), showing the interval chosen ("Every 2 weeks", the default). A tap opens a window titled "Update the list" with Every week, Every 2 weeks and Every month as a group of radio button rows, the one chosen checked and highlighted, and Cancel: choosing one applies it and closes the window.
   - **Only on Wi-Fi** (`ic_wifi`), a switch, off by default.
   - **Last updated** (`ic_update`), showing when the list was last downloaded ("Today, 18:32"), or "Not yet" when none is stored, as after Clear cache until the list is downloaded again, with **Update** at its end, Material's tonal button: a clear action of its own, at the end of a row that a tap does not act on, where a text button would read as part of the row's words. Update downloads the list at once, on any network, at most once every 30 seconds ([data.md](../data.md#the-icecast-directory)). While an update runs, whichever started it, and from the moment Update is tapped, the row's line reads "Updating", the button shows Material's circular progress indicator in place of its word, in the word's room, keeping its colours, and cannot be pressed again. Once the update ends, the line shows the time again, and, for an update the user asked for, the snackbar says "List updated", or "Could not update the list. Please try again." when it failed or came within 30 seconds of the last. After an update that fails, the button shows its word again, so the user can try again. Once a list is stored while Sources is open, by Update or by the app's own update, Update goes and the line shows just the new time, so that the directory is not asked again and again. Update comes back when Sources is opened again: from Settings, after it has been left. Sources stays open, and Update gone, while it is on the back stack: through a rotation, a page opened over it and back, and Android ending the app in the background, as the page's saved state keeps the list's time when it opened.

   Switching it on downloads the list as soon as the network allows; switching it off deletes the list ([data.md](../data.md#the-icecast-directory)).
3. **Your stations**, a group heading, then its group:
   - Add a station (`ic_add`), which opens Add a station's page ([The page](#the-page)).
   - The stations the user added, sorted by name in the app's language: each row its logo, its name and its stream address. A tap opens its form, to edit every field. Its three-dot button, "More options for Harbour Jazz", opens a menu: Add to Radio Browser, which opens Radio Browser's page for adding a station in the browser (the app sends nothing), and Delete, in a section of its own, in the error colour.

Delete asks first: "Delete this station?", "Harbour Jazz will be deleted from this device, with its favourite, its listening history and its tracks. Its recordings will stay where they are saved. This cannot be undone.", Cancel and Delete. When the station has alarms, on or off, a second paragraph names them by their times: "Its alarms at 07:00 and 09:30 will be deleted too." Delete removes the station, its favourite, its alarms, its listening sessions and tracks, and its recordings from History › Recordings, whose files stay where they were saved ([data.md](../data.md#sources)), and says "Harbour Jazz deleted". A station the player has loaded (the one the mini player shows) is not deleted, since what plays is kept: the snackbar says "This station is in the player. Play another station, then delete it." The question stays through a rotation, and goes once its station has gone.

The list is read from the phone: while it is read, and when there are no stations, Your stations shows only Add a station; a read that fails shows "Could not read your stations" with Retry. The page is a lazy list, which lays out only the rows on screen, since backups can bring many stations the user added, with no cap ([data.md](../data.md#import)).

## Settings › Export backup

A page with a back button and the title "Export backup": under the heading "What to back up", a group of the types a backup can hold, each a checkbox row with its icon in a tonal circle, its name and, under it, how many there are on the device, or for Station edits what they are, all ticked as the page opens. The counts are read as the page comes to the front, so they can change just after it shows ([architecture.md](../architecture.md#screens-and-view-models)), and again while it shows as the favourites change, as from the Now playing pane beside it, and as an import ends; what playing adds to Listening history and Tracks while the page stays in front is counted when it next comes to the front, as after the file picker:

| Type | Icon | Count |
|---|---|---|
| Favourites | `ic_favorite` | "12 stations" |
| Stations you added | `ic_radio` | "3 stations" |
| Station edits | `ic_edit` | None: "Names, logos and websites you changed" in its place, the user's own names, logos and websites of stations from Radio Browser and the Icecast directory ([data.md](../data.md#station-edits)) |
| Alarms | `ic_alarm` | "2 alarms", those off counted too |
| Listening history | `ic_history` | "340 items", as History › Listening counts them |
| Tracks | `ic_queue_music` | "1,200 songs" |
| Settings | `ic_settings` | None |

Then **Export backup**, the page's main button at its foot, Material's filled button the whole width less a group's margins, as the station form's Save; unavailable while nothing is ticked. It opens the system file picker to save the backup, suggesting `RadioHz_Backup_YYYYMMDD-HHMMSS.json` ([data.md](../data.md#names-of-saved-files)); the backup, holding only the types ticked ([data.md](../data.md#export)), is written to the file chosen, and the app says "Backup saved". A picker closed without a file does nothing, and a device with no file picker says so ("This device has no app for choosing files"). While a transfer runs, what it does and how far it has gone, "Exporting · 45%", over a determinate linear progress indicator, take the button's place, as the station form's "Trying the address" takes Save's, and the rows cannot be changed; with animations removed, the indicator shows the share without moving. The page opened again while an export runs shows it so. The rows ticked are kept through a rotation.

TalkBack reads each row as one checkbox: its name, its count (Station edits' line) and whether it is ticked.

## Settings › Import backup

A page with a back button and the title "Import backup", from the top:

1. "Choose a backup file made with RadioHz, on this device or another.", in the page's note style.
2. **Choose a file**, Material's tonal button with the folder icon (`ic_folder`), the whole width less a group's margins. It opens the system file picker, showing every file, since some providers do not report a JSON file as JSON. A picker closed without a file does nothing, and a device with no file picker says so. While the file is copied and read through, "Reading the file · 45%" ("Reading the file" alone while the share is not known), over the progress indicator, takes its place ([data.md](../data.md#import)). A file refused, as not a backup, too large, from a newer version, unreadable or too big for the free space, shows nothing more: the snackbar says why, and nothing changes. Once a file is chosen, the button reads **Choose another file**; the file chosen next replaces the first, which is forgotten.
3. Once the file is read, what follows opens its room under the button: under the file's name as a group heading ("Backup file" when its provider gives none), each type the file holds as a checkbox row with its icon and its count, or Station edits' line, as on Export backup, all ticked; a type the file does not hold is not shown, as Station edits or Alarms in a backup made before they came. Then **Import**, the page's main button at its foot, unavailable while nothing is ticked.

Import asks first, "Import this backup?", in words that say what the types ticked do, with Cancel and Import:

| Ticked | Text |
|---|---|
| Not Stations you added | What you ticked will be replaced by what is in the backup. This cannot be undone. Recordings will not be changed, and playback will continue. |
| Stations you added alone | Stations you added that are in the backup will be added to yours. Recordings will not be changed, and playback will continue. |
| Stations you added and others | Stations you added that are in the backup will be added to yours, and everything else you ticked will be replaced by what is in the backup. This cannot be undone. Recordings will not be changed, and playback will continue. |

Import then imports the types ticked ([data.md](../data.md#import)): favourites, station edits, alarms, listening history, tracks and settings take the place of the device's, the stations the user added are added to theirs, and the others stay as they were, except that a station the user added that a favourite, alarm, session or track imported refers to comes with it, so that nothing ticked is dropped. Recordings are never touched, Keep recordings is never made shorter, and playback goes on. While it runs, "Importing · 45%", over the progress indicator, takes Import's place, and the rows and Choose another file cannot be changed; once it ends, the page shows as before a file was chosen, and the snackbar says how it went ([Backup transfers](#backup-transfers)). The import runs to its end if the page is left. The file read and the question are kept through a rotation; after Android ends the process the file read has gone, and is chosen again.

TalkBack reads the line, then Choose a file, then the file's name, a heading, then each row as one checkbox, its name, its count and whether it is ticked, then Import.

## Help

A short built-in help page, in topics, each a heading in bold and a short text in a card of its own, in plain words for users who are not technical: finding stations; favourites; Now playing, opened from the player at the bottom or open beside the list on larger screens, the song's link and the notification; the sleep timer; alarms, what an alarm does and how to set one; what to do if an alarm does not ring, with where the makers that stop apps in the background keep the setting for it; adding a station; more stations from the Icecast directory; what happens when the sound stops, and Settings › Playback; history; recording, where recordings are saved (`Music/RadioHz`, or another folder) and the recording limit; stations that cannot be recorded; backups; what Exit does. It holds the instructions only; Report a problem is on About.

## About

At the top, centred, the app's icon, 88 dp, over the app's name, "RadioHz", and, for example, "Version 0.8.0 (foss)", its version name and which of the two versions it is, `foss` or `play` ([release.md](../release.md#flavours)), as the debug log's header names it. The icon is the app icon as a launcher shows it, drawn from the adaptive icon's two layers, not from a picture: the middle 72 dp of their 108 dp canvas, in a rounded square whose corners are 30% of its side ([design-system.md](../design-system.md#the-app-icon)). TalkBack reads the header once, as the name and the version; the icon is a picture only.

Then four groups: Source code, Report a problem, Privacy policy and Licence; under the heading "Debug", Debug log and, while it is on, Export debug log; under the heading "Sources", the directories the stations come from, Radio Browser and the Icecast directory; under the heading "More", Open-source licences. Each item has its icon in a tonal circle (in brackets), as every item of a group of icon-led items has its icon ([design-system.md](../design-system.md#icons)). The Icecast directory shows whether or not it is switched on in Settings › Sources. The links that open in the browser end in the open-in-browser icon (`ic_open_in_new`). On a small phone at 200%, beside its icon, "radio-browser.info" is too long for the line, so Radio Browser's address wraps after its hyphen, never inside a word: a zero-width space after the hyphen is the place, as Android's line breaker does not break after a hyphen inside a word.

| Item | Content |
|---|---|
| Source code (`ic_code`) | github.com/celsoazevedo/RadioHz, opened in the browser |
| Report a problem (`ic_bug_report`) | "Via GitHub issues". Opens the project's issue tracker in the browser (github.com/celsoazevedo/RadioHz/issues) |
| Privacy policy (`ic_shield`) | "What leaves the device and what is stored on it". Opens the repository's `PRIVACY.md` in the browser (github.com/celsoazevedo/RadioHz/blob/main/PRIVACY.md) |
| Licence (`ic_description`) | MIT. Opens the licence's text in the app ([A licence's text](#about--a-licences-text)) |
| Debug log (`ic_notes`, under "Debug") | A switch, off by default, with "Records what the app does, on this device only. Turning it off deletes it." under it ([The debug log](#the-debug-log)) |
| Export debug log (`ic_file_export`, under "Debug"), only while Debug log is on | Opens the system file picker to save the log as a plain-text file, suggesting `RadioHz_Log_YYYYMMDD-HHMMSS.txt`, the local time to the second, so that a log exported twice in a day gets a name of its own ([data.md](../data.md#names-of-saved-files)); the snackbar then says "Debug log saved", or "Could not save the debug log. Please try again.", and a file the picker made for it is deleted. On a device with no file picker it says "This device has no app for choosing files" |
| Radio Browser (`ic_public`, its icon in Sources) | radio-browser.info. Opens its website in the browser (https://www.radio-browser.info) |
| Icecast directory (`ic_radio`, its icon in Sources) | dir.xiph.org. Opens its website in the browser (https://dir.xiph.org) |
| Open-source licences (`ic_info_i`, under "More") | "Licences for what we use". Opens About › Open-source licences |

The header's lines and every item's lines show whole, at any text size, since they are what the page is for ([design-system.md](../design-system.md#text-length)).

### The debug log

For the owner, or a user the owner asks, to find a problem (`data/DebugLog.kt`). Off, nothing is kept or written. On, the app keeps a record in its no-backup folder (`no_backup/debug_log.txt`, neither backed up nor transferred), each line with the date and time to the millisecond, and it outlives the process, so that a problem after a restart is in it too: while the file is there the log goes on as the app starts, before the settings are read, so that an alarm that starts the app is in it from its first step. Before the phone's first unlock since a restart nothing is kept, as the app's own storage cannot be written then. Past 1,000,000 bytes its oldest half goes, from the start of a line. Turning it off deletes the file. The switch is kept with the settings, but not in the backup ([settings.md](../settings.md#the-debug-log)).

Every line is written one way, `area: subject verb, detail: reason or result`:

- The area comes first: `player`, `message`, `sleep timer`, `alarms`, `recording`, `cast` (Chromecasts, with either version, and what all casting shares), `relay`, `DLNA`, `radio-browser`, `icecast`, `backup`, `settings` or `debug log`. After it, lower case except for names and code states, and no full stop. Commas separate facts, and the last colon comes before the reason or the result. The past tense is for what is over, the present for what goes on. When the app is the subject, the verb starts: "found", "waiting for Wi-Fi".
- A station is `Name (ID)`; an alarm `alarm 3`; a device `Name (model)`, or its name alone, or `a device with no name`; a station's own format its MIME type; what the app writes or sends the name in the code, for the relay `Aac (converted)`, `Mp3 (kept)`, or `Wav` or `L16` for uncompressed audio.
- An alarm's time is ISO 8601 with its offset, a duration `19m 30s`, a count its number and noun (`1 connection`, `2 connections`), a state its name in the code, and a bare number says what it is: `code 3`, `error 718`, `status 2005`. What is not known says so, never "null".
- Casting's lines, those of `cast`, `relay` and `DLNA`, name a device by its name and model, and have `(IPv4 address)` or `(IPv6 address)` in place of the numeric addresses in them, public ones included, as in an error's message or the address of a stream. `castLog`, `relayLog` and `dlnaLog` (`playback/cast/CastLog.kt`), the only way to write those lines, do so by the look of the text alone, never by a look-up. Not filtered are an address straight after a colon or a word character (`addr:192.168.1.5`), host names, ports, the paths of web addresses, which may hold an ID, and MAC addresses. A device found, gone or chosen reads the same in both versions.
- A failure in playback or casting gives the exception's class and message; anywhere else its class or the status alone, as the message may quote a search or a folder's name. Release builds keep the names of exception classes ([release.md](../release.md#build-types)).
- The file saved does not have the device's own address, which Android gives after the server's in the message of a connection that fails: "failed to connect to radio.example/203.0.113.5 (port 80) from /(this device's address) (port 41234) after 10000ms". Export debug log takes it out of every line as it saves, Android's own log and lines kept by an older version included, by the look of the text alone, never by a look-up. Outside casting's lines the server's address stays, to find the fault by. Text that a server wrote and a message quotes, such as a line of its playlist, is not filtered, even if it holds the address the server sees.

`DebugLogRuleTest` holds every line in the code to its area, and casting's to `castLog`, `relayLog` and `dlnaLog` ([testing.md](../testing.md#the-static-rules)), and the tests that collect lines fail on one without (`testing/DebugLogLines.kt`).

It records, in English, for the developer:

- the log itself, going on by its switch or as the app starts, with the process's ID: "debug log: on, process 4242";
- each change of the player's status, with what is loaded, the name and ID of the station or of a saved recording's station, and the record button's state, which shows a recording start and stop: "player: Playing, station Harbour Jazz (<ID>), recording InProgress";
- each message the player sends, by its storage key ([settings.md](../settings.md#kept-for-the-player)): "message: recording_not_started";
- each failed connection, with Media3's error code and the exception's class and message, a stream that ends ("player: the stream ended"), and a stream address that gives no stream, with its address; and a station given up that is tried once more ([playback.md](../playback.md#fresh-data)): "player: trying again with the station's fresh data";
- what casting does: the devices found, by name and model ("DLNA: found Living Room (TV 55)"), the sessions, what is sent, a station the device cannot play by itself going through this device, and why ("cast: station goes through the phone instead: the device did not play it in 30s"), the relay ("relay: playing to 1 connection"), and their failures, some lines with the address of the stream given to the device. Of what a device says while casting, it keeps only what the app reads of it, such as whether it plays, why it stopped and its volume, never the names, titles or texts of what else the device shows: "cast: received MEDIA_STATUS to request 5, stream 1 PLAYING at 12 s" from the app's own client, and "cast: media state PLAYING, idle reason NONE, position 12 s" from the Google Play version, each with how far into the stream the device says it is;
- alarms: the alarm Android was asked to ring next and when, or that it could not be set without the exact alarm permission, and that they were set again after a restart, a change of the clock or the permission's grant; nothing due when one was to ring; each alarm ringing, with what stands in the way of it then (the alarm volume, Do Not Disturb, notifications, the page over the lock screen), the station it plays, as it sounds, or why the phone's alarm sound rings instead; silenced by another app's sound, and heard again; Android refusing its foreground service; Try it, set or skipped; the Cast device left, as it rings on this phone; snoozed, stopped, kept listening, answered in the player, ended by Play for, missed or not rung: "alarms: next alarm 3 at 2026-12-28T07:00Z, set exactly", "alarms: alarm 3 rings, in the way: nothing";
- radio-browser: each request that failed, by its kind of list or look-up, its server and why, the switch to the next server, the servers found, and the favourites re-check and the play reports in counts, never which stations: "radio-browser: list search failed at de1.api.radio-browser.info: SocketTimeoutException", "radio-browser: play reports listed, 2 waiting, 1 ready" (the reports on the list; a station can have one of each), "radio-browser: play reports sent, 2 of 2", "radio-browser: play reports made ready, 1 station";
- the Icecast directory: each update of its list, how it ended and the entries downloaded, and a wait for a network or Wi-Fi: "icecast: list downloaded, 13100 entries";
- recording: each recording started, with the station's format kept or converted and to what, and the kind of place it is saved to; stopped, and why, by the message's storage key; failures of the disk; recordings recovered after the app ended, or waiting for their storage; and a change of the station's format, which starts a new file: "recording: stopped: low_space";
- backups: each export, file read and import started, refused while another runs, cancelled, and how it ended or failed, with the kinds, an import's counts of them, and how many records an export wrote: "backup: Import takes Favourites 3, Alarms 1", "backup: Import ended: Imported";
- the sleep timer: set, extended, ended, with what it stopped, and cleared;
- settings: each change, by its storage key and new value ([settings.md](../settings.md)): "settings: theme = pink".

Never what the user searches for, nor anything typed but a station's name and address and the times and lengths set for alarms and the sleep timer, nor the favourites, history or songs themselves, nor what a backup holds, nor the name of a folder chosen for recordings, which it gives only as changed. Export debug log writes a header (the app's version name, flavour and build type, Android's version and API level, the device's maker and model, and when it was saved), then the lines kept, then, under the heading "--- Android's log of the app, its last 2,000 lines ---", the app's own lines of Android's log (`logcat -d -t 2000`, which shows an app only its own lines), or a line saying it could not be read. Of those it takes out only the device's own address, as above.

### About › Open-source licences

A back button and the title "Open-source licences", a line saying what the list is, then two groups, each a group of rounded items under its heading:

| Group | Items |
|---|---|
| Licence texts | Each licence the libraries use, their notices' included, once, sorted by name: its name and its SPDX identifier ("Apache License 2.0", "Apache-2.0"; 'BSD 3-Clause "New" or "Revised" License', "BSD-3-Clause"; "Mozilla Public License 2.0", "MPL-2.0"; "Unicode License v3", "Unicode-3.0"). Opens the licence's text. Then, in the Google Play version, Google's terms for its Google libraries, which the app has no text of: their name and address ("Android Software Development Kit License", "developer.android.com/studio/terms.html"), ending in the open-in-browser icon; opens the terms in the browser |
| Libraries | Every library the app ships with, sorted by name: its name (its artifact's name when it has none), then its group, artifact and version and its licences ("androidx.activity:activity:1.13.0 · Apache License 2.0"), then each of its notices, a paragraph of its own |

A library's lines under its name show whole, at any text size, as About's addresses do ([design-system.md](../design-system.md#text-length)). Its group, artifact and version hold no space, so on a small phone, or with large text, they can be longer than the line; they then break where the line ends, inside a word.

The list is the one the build's licence check writes and bundles in the app, as the asset `app/cash/licensee/artifacts.json` ([architecture.md](../architecture.md#libraries-and-their-licences)): a JSON array with, for each library, `groupId`, `artifactId`, `version`, an optional `name`, `spdxLicenses` (each an `identifier`, a `name` and a `url`), optional `unknownLicenses` (each an optional `name` and `url`), and `scm`, which is not shown. The check writes a name for every licence it knows by an SPDX identifier, so every licence row reads its name and its identifier; a list with a licence that lacks either is not the one the build writes, and shows the error. A licence without an SPDX identifier is named by its name, or its address when it has none. The only ones that ship are Google's terms in the Google Play version ([release.md](../release.md#what-a-release-carries)), which `LicenceTextsTest` lets pass because the build allows them by their address and they have a name and an https address, so they are listed among the licence texts as links to their terms (`linkedLicences`); it fails on any other. Nothing is downloaded.

A notice is what the licence of a part of a library requires every copy of the app to show and the list does not give, because the library's own metadata leaves it out ([release.md](../release.md#what-a-release-carries)). The notices are in `NOTICES` in `ui/settings/LicencesViewModel.kt`, each naming its library by group and artifact, its text, and any licence of the part that is not the library's own, which then joins the library's licences and the licence texts. The texts are string resources (`licences_notice_*`), marked not to be translated: they are legal text in English, as the licence texts are. A notice from a `NOTICE` file gives its attribution lines in the file's own words, its spelling included.

| Library | Notice | Licence it adds |
|---|---|---|
| `androidx.datastore:datastore-preferences-external-protobuf` | "Includes Protocol Buffers. Copyright 2008 Google Inc. All rights reserved." | None: BSD-3-Clause is the library's own |
| `com.squareup.okhttp3:okhttp-android` | "Includes the Public Suffix List, version 2024-11-26_09-06-27_UTC, from https://github.com/publicsuffix/list/blob/bf32ba1ae6228a185ebf297d636f1c6541149c45/public_suffix_list.dat, which is subject to the terms of the Mozilla Public License, v. 2.0." | MPL-2.0 |
| `com.squareup.okhttp3:okhttp-android` | "Includes data derived from Unicode's IDNA Mapping Table (UTS #46), version 15.1.0. © 2023 Unicode®, Inc." | Unicode-3.0 |
| `org.jetbrains.kotlin:kotlin-stdlib` | "Includes code based on the ThreeTenBP project. Copyright (c) 2007-present, Stephen Colebourne & Michael Nascimento Santos. All rights reserved." | BSD-3-Clause |
| `org.jetbrains.kotlinx:atomicfu` | "kotlinx.atoimcfu library. Copyright 2017 JetBrains s.r.o and respective authors and developers" | None |
| `org.jetbrains.kotlinx:kotlinx-coroutines-core` | "kotlinx.coroutines library. Copyright 2016-2025 JetBrains s.r.o and contributors" | None |
| `org.jetbrains.kotlinx:kotlinx-serialization-core` | "kotlinx.serialization library. Copyright 2017-2019 JetBrains s.r.o and respective authors and developers" | None |

`LicenceTextsTest` holds each notice to the text of this table, word for word, and fails when a notice names a library the app does not ship, or when a library with a notice changes version, until its notice is checked again ([release.md](../release.md#what-a-release-carries)).

### About › A licence's text

A back button, the licence's SPDX identifier as the title ("Apache-2.0"), then the licence's full text. The text flows to the width of the screen: its paragraphs, which are separated by blank lines in the file, keep their words, and the line breaks and indents inside a paragraph are not kept, so that it reads at any text size. The lines and boxes a plain-text file draws with marks are not kept either: a line of two or more hyphens, equals signs or asterisks and nothing else, which underlines a heading or draws a rule, is dropped, and the heading above it is a paragraph of its own ("1. Definitions" in MPL-2.0); a frame of asterisks, a line of asterisks, then lines that each start and end with one, then another line of asterisks, is dropped, so a framed section reads as the paragraphs inside it ("6. Disclaimer of Warranty"). Lines of asterisks that close no such frame are only rules, and a line of a single mark is kept as text. A list item, a line that starts with an asterisk and a space, starts a paragraph of its own and keeps its asterisk, so that BSD-3-Clause's three conditions read as three paragraphs. Licence texts are English and are not translated, so in a right-to-left language the text, and its title, stay left to right: each paragraph starts at the left, its numbers ("1. Definitions.") before its words, even a paragraph with no letter to take its direction from.

The app carries the full text of its own licence and of every licence its libraries use, so that each goes with every copy of the app, as those licences require ([release.md](../release.md#what-a-release-carries)). Each is an asset, `licences/<SPDX identifier>.txt`:

- The app's own, `MIT.txt`, is the repository's `LICENSE` file, which the build copies; there is no second copy in the repository.
- The libraries' licences are in `app/src/main/assets/licences/`, each taken word for word from the libraries' own artefacts: `Apache-2.0.txt` from the `LICENSE.txt` that AndroidX libraries carry (for example `androidx.core:core:1.20.0` and `androidx.annotation:annotation-jvm`), and `BSD-3-Clause.txt` from the one in `androidx.datastore:datastore-preferences-external-protobuf:1.3.0`. A text no artefact carries comes from the SPDX licence list's plain text: `MPL-2.0.txt` and `Unicode-3.0.txt`.

`LicenceTextsTest` fails when a library in the list, with its notices' licences, has a licence with no text in the app, or a licence without an SPDX identifier other than one shown as a link, as above, so a new library or a new version cannot ship without its licence's text. It holds each library licence's text to the SHA-256 of the text it was taken from, and the Apache-2.0 and BSD-3-Clause texts to the copies in the artefacts on the test classpath, so a text changed or cut short fails; and it checks that every text reads on its page word for word as its file. Nothing is downloaded.

## States

- Settings, Appearance, Language, Country, Sources, Playback, Recording options, Alarm defaults, Cast options, Help and About show data from the phone; they have no network states. Sources' Update says how it ended in the snackbar, and "Updating" and the progress indicator show while the list downloads.
- About's Source code, Privacy policy, Report a problem, Radio Browser and Icecast directory open the browser; on a phone with no browser the snackbar says "This device has no app for opening web pages", and the page stays as it was.
- Clear cache shows the space used: the size of the stored logos ([data.md](../data.md#clear-cache)).
- Import: on success, the new data shows everywhere. On a bad file, one from a newer version of the app, or one the free space would not take, a message says so and nothing changes. The message shows on whichever page is open when the transfer ends ([Backup transfers](#backup-transfers)).
- Export backup shows nothing until the counts are read, so that no row moves as they arrive; counts that cannot be read leave the rows without them.
- Open-source licences: loading while the list is read; the list; or "Could not read the list of libraries" with Retry. A list with no libraries says "No libraries are listed".
- A licence's text: loading while the text is read; the text; or "Could not read the licence" with Retry, which an empty text also shows, without Retry.

## Motion

Every change on these pages follows the app's motion rules ([design-system.md](../design-system.md#motion)). `SettingsMotionTest` takes the real pages through each one with the motion check, at xhdpi, at 420dpi and with text at 200%, and again with Remove animations on, where each is instant, the page's colours too ([testing.md](../testing.md#the-motion-check)).

| Change | Transition | Spec | What stays still |
|---|---|---|---|
| Settings, Appearance, Country, Sources, Playback, Recording options, Alarm defaults or Cast options showing once the settings, Settings' space used, and what the player offers for recordings, are read | At once, in place: nothing shows before them, so nothing is replaced, and a read from the phone is quick | None | The header |
| A value changing in its row while the page shows: Appearance's theme and mode, Country's choice and the country Automatic gives, Clear cache's space used after Clear cache, the value of Start page or Keep history after a choice, the summary of Recording options as its choices or the place change, the value of each of Recording options' rows after a choice, that summary and the value of Save recordings to when the storage read as the page comes to the front is found changed, Automatic's country on the Country page | The line fades through in place. A line of another height, as at large text, changes the row's room smoothly, and the rows below move with it | `FadeThroughContent` with `spatial()` (`ListRow`'s `supportingChanges`, `ChoiceRow`'s `detailChanges`) | The rows above; the rows below too while the row keeps its height |
| Settings coming back from Appearance or Country with a value changed there | Nothing changes as it comes: it shows the new value from its first frame, as its state is kept current while another page shows ([architecture.md](../architecture.md#screens-and-view-models)). Only which storage is there is read as the page comes, as the row above says | None | Every row: the page moves only as a page does |
| An export or import starting, going on and ending | How far it has gone, with its progress indicator close under it, opens its room under the item and fades in, the item's name moving up steadily as the row's lines take their place; the share goes up in place, at once; at the end it fades out and closes its room again. The indicator sits close under the text, so that at the standard text size the row keeps its least height. Becoming unavailable and available again changes nothing on screen | `expandUnder`, `collapseUnder`, with the lines moving at `spatial()` (`ListRow`'s `supportingChanges`) | The rows above; the rows below at the standard text size, where the row keeps its height, and otherwise they move with its room |
| On the backup pages, a transfer starting and ending | What it does and how far it has gone, over the progress indicator, take the button's place at once, as the station form's "Trying the address" takes Save's; the share goes up in place; the button comes back at once when it ends | None | The rows above |
| On Import backup, a file read | What the file holds, under its name, with Import, opens its room under Choose a file and fades in, as the Icecast directory's rows do; it fades out and closes its room once the file is imported or another is chosen | `expand`, `collapse` | The line and the button above |
| History or Recording switched on or off | The switch's thumb moves as Material's; nothing else moves, since Keep history and Recording options show whatever their switch | `Motion.scheme` for the switch | Everything else |
| Alarms or Cast switched on or off | The switch's thumb moves as Material's. Alarms tab and Alarm defaults, or Cast options, open their room under the switch and fade in, or fade out and close their room, the rows below moving with their edge | `Motion.scheme` for the switch; `Motion.expand`, `Motion.collapse` for the row | The rows above |
| Delete recordings' line coming, as the last saved recording is deleted, and going, as one is saved | "No saved recordings" opens its room under the item and fades in, the item's name moving up steadily as the row's lines take their place, or fades out and closes its room; the rows below move with the row's edge | `expandUnder`, `collapseUnder`, with the lines moving at `spatial()` (`ListRow`'s `supportingChanges`) | The rows above |
| Recording options' Continue after a pause, Sources' Send play reports, or Playback's Only on Wi-Fi, switched on or off | The switch's thumb moves as Material's; nothing else moves | `Motion.scheme` for the switch | Everything else |
| Playback's Song artwork switched on or off | The switch's thumb moves as Material's. Only on Wi-Fi opens its room under it and fades in, or fades out and closes its room | `Motion.scheme` for the switch; `Motion.expand`, `Motion.collapse` for the row | The rows above |
| Recording options' Bitrate going as FLAC is chosen, and coming as Opus or AAC is | It fades out as its room closes, or opens its room and fades in, under Converted format, whose value fades through | `Motion.expand`, `Motion.collapse`; `FadeThroughContent` for the value | The rows above |
| Cast options' Play through this device switched on or off | The switch's thumb moves as Material's. Audio format and, for AAC and Opus, Bitrate open their room under it and fade in, or fade out and close their room | `Motion.scheme` for the switch; `Motion.expand`, `Motion.collapse` for the rows | The rows above |
| Typing in Country's search, and Clear search | The list of each search replaces the last at once, in place, from its top: its rows are its own, so none moves from where it was, and typing is never delayed. Automatic goes while searching and comes back with the whole list. Clear search cross-fades in its room at the end of the bar, kept while nothing is typed, so the bar's text does not move | None for the list; `CrossfadeContent` for Clear search | The header; the bar, once the line has gone |
| Country's line going, as the keyboard rises or the first letter is typed, and coming back, once the bar is empty and the keyboard down | It closes its room upwards, going under the header as it fades out, the search bar and the list moving up steadily with its edge; coming back, it opens its room as it fades in, and they move down | `Motion.expand`, `Motion.collapse` | The header |
| "No country has that name" and the list replacing one another | In place, by fade-through | `FadeThroughContent` | The header and the bar |
| A theme, the mode, Pure black or Wallpaper colours chosen | The whole window takes its new colours at once, on the next frame, as when the window changes: following it with motion would only delay it. The control tapped changes as its own: the swatches' ring and tick, or edge, cross-fade; the mode's buttons keep their place, the one chosen and the one left changing colour and shape within their bounds; a switch's thumb moves as Material's. With Wallpaper colours, the swatches dim, or come back, at once, with the window's colours | None for the colours and the dimming; `CrossfadeContent` for a swatch's marks; `fastEffects()` for the mode buttons' colours (`ChoiceButtonGroup`); `Motion.scheme` for the switches | Everything else, to the pixel |
| A country chosen | Its radio button moves as Material's does | `Motion.scheme` | Every row |
| The licences' and a licence's text's states: loading, the list or the text, an error, Retry | In place, by fade-through; the loading indicator goes at once | `FadeThroughContent` (`ListStateContent`) | The header |
| The Delete history window and its question, the windows of Start page and Keep history, Playback's two windows, the Delete all recordings question, Recording options' six windows, Alarm defaults' four, Cast options' two, the Delete older recordings question, Import backup's question, Delete this station? and the form's two questions and its window for the logo's web address, Edit station's window for the logo's web address, Sources' Update the list window, and the messages in the snackbar | Material's own | Material's | The page behind them |
| Add a station opening over the page shown, the form opening over Add a station, Edit station opening over the page shown, and Back from each | As one page opening another: Material's shared X axis, forward and back ([design-system.md](../design-system.md#motion)). Saving a station added closes the form and Add a station together, as one step back | The frame's page motion | The bar or the rail, and the Now playing pane |
| Sources' stations: one added, changed or deleted | At once, in place: the page lists what the phone holds | None | The rows above |
| Sources' Icecast directory switched on or off | Its three rows open their room under the switch and fade in, the rows below moving down steadily; switched off, they fade out as their room closes, and the rows below move up | `expandUnder`, `collapseUnder` | The rows above and the switch's own row |
| Sources' interval chosen, and an update starting and ending | The line fades through in place: the interval, or Last updated's time and "Updating". Update's word and the progress indicator cross-fade in the button, which keeps its size. After an update that stored a list, the button, still showing the progress indicator, fades out in its place, its room kept, laid out and not drawn, so that the line's room does not change | `FadeThroughContent` (`ListRow`'s `supportingChanges`), `CrossfadeContent` | Every row |
| The form: an error under a field coming and going, the logo's card showing another logo and its line, Remove logo coming at the end of the card and going, and Save replaced by "Trying the address" | At once, in place | None | The fields above; with an error, the items below move with its room |
| Edit station: a field's source line and its reset button coming and going as the field is typed in or reset, the logo's card showing another logo, its line changing colour and its reset button coming and going, an error under the website, Use Radio Browser's details going as the edit is removed and coming back with Undo, and the fields taking the source's values | At once, in place | None | The fields above; the items below move with the room of a line under a field |

Help and About show only what the app holds, so nothing on them changes while they show, but for About's Export debug log, which comes and goes with the Debug log switch, its room opening and closing as any item that comes with a switch; About's links leave the app, or say in the snackbar that the phone has no browser.

## Window sizes

- Compact, medium and expanded: each page fills the content area.
- Large: Settings and its pages, Recording options among them, open in the content area, with the Now playing pane beside them. The tab the menu was opened from stays selected.

## Accessibility

- Each theme swatch reads its name and whether it is selected, as a radio button, in one group; selection is shown by a ring and a tick, not by colour alone. While Wallpaper colours is on, each reads as unavailable too, and Tab and the arrow keys pass over them. The name is the swatch's own label, its text giving services nothing, so that a swatch whose name the page's scrolling edge hides still says it, as a favourite's tile does.
- The mode buttons read as a group with the selected one marked.
- The Pure black and Wallpaper colours switches read their label, their line and their state, and so do the History, Recording, Alarms, Alarms tab and Cast switches, Playback's Song artwork and Only on Wi-Fi, Recording options' Continue after a pause and Cast options' Play through this device, each with the note under it; each whole row toggles its switch.
- Sources' Radio Browser switch reads its label, its line, on, and unavailable; its Send play reports, Icecast directory and Only on Wi-Fi switches read their labels, the first two their lines, and their state.
- Last updated reads as one item, its time or "Updating"; Update is its own button, "Update", read as unavailable while an update runs, as the progress indicator, which it does not read, shows. Once Update has gone, the row reads its time alone, and the snackbar's "List updated" says how the user's update ended. Screen readers hear "Updating the Icecast directory's list" once, as an update starts, without the focus moving, as a backup transfer is announced; the line's own changes are not announced.
- Update the list's choices read as one group of radio buttons, with the choice selected; the window's title is a heading.
- The windows of Start page and Keep history, Recording options' six, Alarm defaults' four and Cast options' two read their title as a heading and their choices as one group of radio buttons, the one in use selected; each whole row chooses.
- On Country, the title, a heading, is read first, then the line saying what the country is for, then the search bar, which reads "Search countries" with text in it too, then Clear search, "Clear search", while the bar has text, then the list.
- Automatic and each country read as radio buttons, with the choice selected.
- Delete recordings reads as unavailable, with "No saved recordings", while there is no saved recording.
- On Recording options, the title, a heading, is read first, then each row in turn, its name, its value, then what a tap does; Continue after a pause, after Recording limit, reads its label, its note and its state, as a switch; the note on converting is read between it and Recording format. With a keyboard, Tab goes from the back button to each row in turn, and Enter opens its window, on Cast options too.
- Links read where they go, for example "Report a problem, opens in browser".
- About's header reads as one item, the app's name and version ("RadioHz, Version 0.8.0 (foss)"); its icon reads nothing.
- Each row that a tap acts on says what the tap does, which TalkBack reads after the row: "Open" on Appearance, Language, Country, Start page, Sources, Playback and its two rows that open a window, Alarm defaults, Cast options and its Audio format and Bitrate, Keep history, Delete history, Recording options, Delete recordings, each of Recording options' rows, the links, Open-source licences, Sources' Add a station, Add a station's two rows, and the station form's and Edit station's From this device and From the web ("double-tap to open"); "Read" on About's Licence and on each licence in Open-source licences that opens its text, "Open" on one that opens its terms in the browser; "Save" on About's Export debug log; "Clear" on Clear cache; "Open" on Export backup and Import backup; "Edit" on each of the user's stations; "Change" on Update the list. The radio buttons and the switch say what TalkBack says for their kind.
- The group headings, the help topics and each page's title, Add a station's among them, are headings.
- Add a station's two choices each read as one item, their text then what a tap does ("Search the directory, Find it in online radio directories, double-tap to open"); the note under them is read after them, with its link, which accessibility services get as a link in the note's text (a clickable span over its words), as Compose gives every link in a text; TalkBack offers it from the note. With a keyboard, Tab goes from the back button to each choice in turn, then to the link, whose focus shows in the focus ring's colours (`onSecondary` on `secondary`), as a fill; a mouse over it shows the highlight's (`onSecondaryContainer` on `secondaryContainer`). Enter chooses it or opens the link.
- The link is a touch target of 48 dp or more: Compose widens a link's touch area to its minimum touch target, 48 dp, around the link's line, as it does for any small clickable (`TextLinkScope`, Compose Foundation 1.13), and nothing else that can be tapped is near the note.
- Each field of the form reads its label, its text, and its error. The stream address's line is read after the group, before the Logo heading. The logo's card reads as one item, "Logo" and what the logo is ("Logo, Shown in lists and on "Now playing"."), then Remove logo, while it shows, as a button, then From this device and From the web, each read as one item, its label then what a tap does ("From this device, double-tap to open"), then Save; Tab follows the same order. From the web's window reads its title as a heading, then its field, with its error.
- On Edit station, the line saying where the station comes from is read after the title, before the Station heading. Each field reads its label, its text, and the line under it, the source's value or the error ("Name, Radio Browser: Riverside FM 96.4"); its reset button, while it shows, is read after it, as a button with its label ("Use Radio Browser's name"). The logo's card reads as one item, then its reset button, then From this device and From the web, Save and Use Radio Browser's details; Tab follows the same order. Each reset button is a 48 dp target.
- A licence's text is read a paragraph at a time: each paragraph is its own item in the list, which loads only what is on screen.
- With a keyboard, Tab and the arrow keys move through a licence's text a paragraph at a time and through Help a topic at a time, the paragraph or the topic with the focus shown as a row shows it, and Page Up and Page Down scroll them a screen at a time. Help's topics take the keyboard's focus without telling screen readers, which go on reading each heading and its text apart.
