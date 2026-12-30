# Settings

Every setting the app stores, its default and its effect. Settings are kept with DataStore, in the preferences file `settings` (`files/datastore/settings.preferences_pb`), and are part of the backup ([data.md](data.md#backup)), except what is [kept for the player](#kept-for-the-player) and [the debug log's switch](#the-debug-log).

| Setting | Where | Values | Default | Effect |
|---|---|---|---|---|
| Theme | Settings › Appearance › Colour | Orange, Yellow, Lime, Green, Teal, Blue, Purple, Pink, Graphite | Blue | The app's colour scheme ([design-system.md](design-system.md#themes)). Kept while Wallpaper colours is on, and applies again when it goes off |
| Wallpaper colours | Settings › Appearance › Colour | On, off | Off | On: the app uses the phone's wallpaper colours instead of the theme ([design-system.md](design-system.md#themes)). Offered only on Android 12 and later; below, it is not shown and the theme applies |
| Mode | Settings › Appearance › Mode | System, Light, Dark | System | Light or dark colours. System follows the phone's dark theme setting |
| Pure black | Settings › Appearance | On, off | Off | In dark mode, page backgrounds become black and cards and bars near-black |
| Language | Settings › Language, while the app has more than one language | Automatic, or any language the app has | Automatic: the device's language if the app has it, otherwise English | The language the app is shown in, and its layout direction ([text.md](text.md#translation)). Kept apart from the other settings and not in the backup ([Language](#language)) |
| Country | Settings › Country | Automatic, or any country the phone knows (the list comes from the phone, not from radio-browser) | Automatic: from the SIM or network, then the phone's region | The country of the first section on the Stations page, and the first of its countries |
| Start page | Settings | Automatic, Stations, Favourites, and the third tab by its name: History, or Recordings while only Recording is on; Alarms, while it is a tab | Automatic | The page the app opens on, when it does not bring back the pages it had ([frame-and-navigation.md](features/frame-and-navigation.md#what-it-shows)). Automatic opens on Favourites while there is at least one favourite, and on Stations while there is none; a page chosen opens whatever the favourites. A page whose tab is hidden, as History with both History and Recording off, gives Stations; the choice is kept, and comes back with its tab |
| History | Settings | On, off | On | Off: no listening sessions or tracks are saved, Listening and Tracks are hidden, and Now playing's song opens nothing. What is saved is kept and shows again when it is switched back on ([data.md](data.md#history)) |
| Alarms | Settings | On, off | On | Off: no alarm rings, the one ringing ends as Stop ends it, and Alarms, Set alarm, the Alarms tab and the launcher's shortcut are hidden. The user's alarms are kept, and ring again from their next time once it is on ([playback.md](playback.md#setting-them-with-android)) |
| Alarms tab | Settings, while Alarms is on | On, off | Off, until there is an alarm: the first turns it on, unless the user has used the switch | On: Alarms is a tab, after History ([frame-and-navigation.md](features/frame-and-navigation.md#what-it-shows)). Off: it is opened from the menu |
| Alarm defaults | Settings › Alarm defaults, while Alarms is on | Snooze, Snooze limit, Volume rises over, Play for and Vibrate, each as on [an alarm's card](features/alarms.md#an-alarms-card) | 5 minutes; No limit; 30 seconds; 30 minutes; off | What an alarm starts with when it is added. The alarms there are do not change |
| Keep history | Settings, under History while it is on | Forever, 1 year, 6 months, 3 months, 1 month | 3 months | Older listening sessions and their tracks are deleted at each start ([data.md](data.md#retention)) |
| Recording | Settings | On, off | On | Off: Record is hidden, the Recordings tab is hidden, and a recording in progress stops and keeps its file. Settings' Recording options stays, since Keep recordings applies while it is off too. Recordings stay in their folder ([playback.md](playback.md#recording)) |
| Keep recordings | Settings › Recording options | Forever, 1 year, 6 months, 3 months, 1 month | Forever | Older recordings are deleted with their files at each start, and at once when a period is chosen, after asking ([data.md](data.md#retention)). An import never makes it shorter ([data.md](data.md#import)) |
| Save recordings to | Settings › Recording options | On this device, SD card, USB drive (each while one is there, or chosen), or a folder chosen with Choose a folder… | On this device | Where recordings are saved: `Music/RadioHz` on the phone, the SD card or the USB drive, through the media store, or the folder chosen with the system's folder picker, on any of them. While the place chosen is not there, a recording goes to the phone, with a message ([playback.md](playback.md#where-files-go)) |
| Recording format | Settings › Recording options, when the phone can convert | Automatic, Always convert | Automatic | Automatic copies the station's own audio where the file can hold it (MP3, AAC, Opus, Vorbis, FLAC) and converts any other format the phone can decode; Always convert converts every recording, except a stream the phone cannot decode, which is copied ([playback.md](playback.md#conversion)) |
| Converted format | Settings › Recording options, when the phone can convert | Opus, AAC, FLAC: those the phone has an encoder for | Opus | The format a converted recording is saved in. One the phone has no encoder for, as after a transfer from another phone, gives the first of Opus, AAC and FLAC it has |
| Bitrate | Settings › Recording options, when the phone can convert | Opus: 64, 96, 128, 160 or 192 kbps. AAC: 64, 96, 128, 160 or 192 kbps. Not shown for FLAC, which is lossless | Opus 96, AAC 128 | The encoder's bitrate for that converted format; each format keeps its own |
| Recording limit | Settings › Recording options | 6 hours, 12 hours, 24 hours, 48 hours, No limit | No limit | A recording stops by itself, keeping its file, with a message, once its recorded audio reaches this length; pauses do not count ([playback.md](playback.md#recording-limit)). Applies to the recording in progress too |
| Continue after a pause | Settings › Recording options | On, off | Off | Off: the user's Pause, from anywhere, and another app taking audio focus for good end a recording as Stop does, keeping the file, without asking; switched off while the user's pause holds a recording, it ends that one. On: a pause holds the recording, and Play continues the same file if the stream's format is unchanged. Off, 5 minutes waiting for the network end a recording too; on, the recording waits however long. A call and a dropped connection with a network present never end it, short of the error state ([playback.md](playback.md#ending-a-recording)) |
| Send play reports | Settings › Sources | On, off | On | On: radio-browser is told which of its stations the user played, all together, at most once a day and at least a day after. Off: nothing is told, and the list of stations to tell of is emptied ([data.md](data.md#play-reports)). An import may switch it off, never on ([data.md](data.md#import)) |
| Icecast directory | Settings › Sources | On, off | Off | On, the Icecast directory's list is downloaded and its streams join search results; off, the list is deleted ([data.md](data.md#the-icecast-directory)) |
| Update the list | Settings › Sources, while the Icecast directory is on | Every week, Every 2 weeks, Every month | Every 2 weeks | How long the Icecast directory's list is kept before it is downloaded again |
| Only on Wi-Fi | Settings › Sources, while the Icecast directory is on | On, off | Off | On, the Icecast directory's list is downloaded only on a network that is not metered, as Wi-Fi usually is; off, on any network. Update downloads it on any network |
| Buffer before playing | Settings › Playback | Shorter (1 second), Standard (2.5 seconds), Longer (8 seconds) | Standard | How much of a station is loaded before its sound starts, and starts again after it stopped. More starts later and rides out longer drops and network changes without a gap ([playback.md](playback.md#live-behaviour)). Applies from the next start |
| Keep trying for | Settings › Playback | 2 minutes, 10 minutes, Until you stop it | 2 minutes | How long the player tries to reconnect without sound before it gives the station up, with an error unless the station's fresh data has something new to try, for as long again ([playback.md](playback.md#fresh-data)). Until you stop it goes on trying without the error, but for a device cast to that can neither play the station by itself nor reach this device, and after 2 minutes moves to what is new in the station's fresh data, if anything is, or stops keeping the phone awake for its tries ([playback.md](playback.md#live-behaviour)). Applies at once, counting from when the trying began |
| Song artwork | Settings › Playback | On, off | Off | On: the player shows the picture a station sends for the song on air in place of the station's logo ([playback.md](playback.md#song-artwork)), downloaded as a logo is, from the address in the station's stream or, for Bauer Media's stations, from the one named by the document at that address ([data.md](data.md#song-artwork)). The pictures are kept only in memory, never stored. Off: nothing is fetched for one, and the logo shows. Applies at once. An import sets it on or off as the backup has it, and Only on Wi-Fi below too ([data.md](data.md#import)) |
| Only on Wi-Fi | Settings › Playback, while Song artwork is on | On, off | On | On: songs' pictures are downloaded only on a network that is not metered, as Wi-Fi usually is; on a metered network, the station's logo shows. Off: on any network. Applies at once |
| Cast | Settings | On, off | On | Off: the Cast button is hidden, the app never looks for devices, and Google's Cast library, in the Google Play version, is not loaded; loaded before, it stays until the app's process ends. Casting ends as Stop casting ends it, what plays left paused on this device, and a device chosen from elsewhere, as in Android's output menu, is left at once ([playback.md](playback.md#ending-a-recording)). The settings below are kept |
| Play through this device | Settings › Cast options, while Cast is on; also in the Cast sheet, opened from Now playing | On, off | Off | Off: the device cast to plays the station by itself, from the internet; one that cannot is given that station through this device all the same ([playback.md](playback.md#a-device-that-cannot-play-a-station)). On: this device receives the station and sends it on to the device cast to, converted if needed (Audio format), for stations that device cannot play. A recording made while casting always goes through this device, whatever this says ([playback.md](playback.md)), and so does a saved recording played while casting ([playback.md](playback.md#casting-a-saved-recording)). It uses more battery and Wi-Fi. Applies at once, while casting too, except that a recording keeps the station going through this device until another station plays or casting ends |
| Audio format | Settings › Cast options and the Cast sheet, while Play through this device is on | Automatic, AAC, Opus, FLAC | Automatic | What the device cast to is sent. Automatic: the station's own audio where a stream can hold it (MP3, AAC, Opus, Vorbis and FLAC), otherwise AAC. The others: the station converted to that format. A device that does not play what it is sent gets AAC instead, and one that does not play AAC either gets the station uncompressed, about 1.4 Mbit/s, which a home network carries ([playback.md](playback.md#conversion)); a DLNA device whose list of what it plays has uncompressed audio and no AAC gets that in place of AAC. A device goes on getting what it played until the app is closed or this or a bitrate is changed; a format that this device fails to convert to, even once, counts as one that the device cast to does not play. Applies at once, while casting too |
| Bitrate | Under Audio format, while it is AAC or Opus | AAC: 128, 160, 192, 256 or 320 kbps. Opus: 96, 128, 160, 192 or 256 kbps | AAC 256, Opus 160 | The bitrate the station is converted at, or the most AAC allows for its sample rate and channels if that is less; each format keeps its own. Higher than for a recording: a home network carries them with ease, nothing is stored, and the station, compressed once already, should lose nothing that can be heard the second time. Every AAC sent has AAC's bitrate: chosen, sent by Automatic, or in place of a format the device does not play or of FLAC. Applies at once, while casting too |
| Debug log | About | On, off | Off | On: the app keeps a record of what it does on this device, in a file of its own, for Export debug log; off, nothing is kept, and turning it off deletes the file ([settings-and-menu.md](features/settings-and-menu.md#the-debug-log)). Not in the backup ([The debug log](#the-debug-log)) |

## Remembered choices

These are not on the Settings page, but are stored and backed up the same way:

| Choice | Where | Values | Default | Effect |
|---|---|---|---|---|
| Favourites sort | Favourites, sort button | Your order, Name, Recently played, Recently added | Your order | The order of the favourites. Reordering switches it to Your order |
| Favourites view | Favourites, list or grid switch | List, grid | List | How favourites are shown |
| Sleep timer length | Now playing, the sleep timer's sheet, After | Any whole number of minutes from 1 to 720 | 15 minutes | The length the sleep timer was last started with after a time, its preset or Custom; the sheet starts with it chosen ([features/player.md](features/player.md#the-sleep-timer)). A timer started at a time leaves it as it was |

## Storage keys

A setting that is not stored has its default, and so has a stored value the app does not know. Stored values are these strings, never enum names, so renaming code does not change them. A backup holds the settings under the same keys, with the same values ([data.md](data.md#the-file)).

| Key | Type | Values |
|---|---|---|
| `theme` | String | `orange`, `yellow`, `lime`, `green`, `teal`, `blue`, `purple`, `pink`, `graphite` |
| `wallpaper_colours` | Boolean | |
| `mode` | String | `system`, `light`, `dark` |
| `pure_black` | Boolean | |
| `country` | String | An ISO 3166-1 alpha-2 code; absent means Automatic |
| `favourites_sort` | String | `your_order`, `name`, `recently_played`, `recently_added` |
| `favourites_view` | String | `list`, `grid` |
| `start_page` | String | `automatic`, `stations`, `favourites`, `history` (the third tab, whatever its name), `alarms` |
| `alarms` | Boolean | |
| `alarms_tab` | Boolean | Absent until the user has used the switch or there has been an alarm |
| `alarm_snooze_minutes` | Int | The minutes: `5`, `10`, `15`, `20`, `30` |
| `alarm_snooze_limit` | Int | The times: `1`, `3`, `5`, or `0` for no limit |
| `alarm_rise_seconds` | Int | The seconds: `0`, `30`, `60`, `300` |
| `alarm_play_minutes` | Int | The minutes: `15`, `30`, `60`, `120`, or `0` until stopped |
| `alarm_vibrate` | Boolean | |
| `history` | Boolean | |
| `keep_history` | String | `forever`, `one_year`, `six_months`, `three_months`, `one_month` |
| `recording` | Boolean | |
| `continue_after_pause` | Boolean | |
| `keep_recordings` | String | `forever`, `one_year`, `six_months`, `three_months`, `one_month` |
| `recording_place` | String | `phone`, `sd_card`, `usb`, `folder` |
| `recording_folder` | String | The folder chosen with the system's folder picker, as its document tree address (`content://com.android.externalstorage.documents/tree/...`); absent until one is chosen. A value that does not start so, or is longer than 2,000 characters, the cap on an address ([data.md](data.md#caps-and-time-outs)), as from a hostile backup, is no folder |
| `recording_format` | String | `automatic`, `always_convert` |
| `converted_format` | String | `opus`, `aac`, `flac` |
| `opus_bitrate` | Int | The kbit/s: `64`, `96`, `128`, `160`, `192` |
| `aac_bitrate` | Int | The kbit/s: `64`, `96`, `128`, `160`, `192` |
| `recording_limit` | String | `6_hours`, `12_hours`, `24_hours`, `48_hours`, `no_limit` |
| `play_reports` | Boolean | |
| `icecast_directory` | Boolean | |
| `icecast_update` | String | `every_week`, `every_2_weeks`, `every_month` |
| `icecast_wifi_only` | Boolean | |
| `buffer_before_playing` | String | `shorter`, `standard`, `longer` |
| `keep_trying` | String | `2_minutes`, `10_minutes`, `until_stopped` |
| `song_artwork` | Boolean | |
| `song_artwork_wifi_only` | Boolean | |
| `cast` | Boolean | |
| `cast_through_phone` | Boolean | |
| `cast_format` | String | `automatic`, `aac`, `opus`, `flac` |
| `cast_aac_bitrate` | Int | The kbit/s: `128`, `160`, `192`, `256`, `320` |
| `cast_opus_bitrate` | Int | The kbit/s: `96`, `128`, `160`, `192`, `256` |
| `sleep_timer_minutes` | Int | The minutes, from `1` to `720` |

## The debug log

The Debug log switch is kept in the settings store, but is not in the backup: it is this device's own choice, as is the log it keeps, in the no-backup folder ([settings-and-menu.md](features/settings-and-menu.md#the-debug-log)). Device-to-device transfer copies the settings file, and the switch with it, but not the log, which starts empty on the new device.

| Key | Type | Values |
|---|---|---|
| `debug_log` | Boolean | `true` while on; absent while off |

## Language

The language is not kept with the other settings, and is not in the backup: it belongs to the device, as Android keeps it.

- **Android 13 and later:** the choice is Android's per-app language (`LocaleManager.setApplicationLocales`), which Android keeps and shows in its own per-app language setting; a change made there shows in Settings, and one made in Settings shows there. Android lists the app's languages there from the build's locale configuration. Android's setting can give a region the app does not list, as English (Australia); Settings reads it as the language the app shows for it.
- **Android 10 to 12:** the app keeps the choice itself, as its language tag in `no_backup/language`, written whole to a file of its own and then renamed into place, and applies it to the activity and to the application's resources, which the notification's text comes from (`ui/AppLanguage.kt`). The file is neither backed up nor transferred. Automatic deletes it; a language the app no longer has is Automatic. After the phone is updated to Android 13 or later the file is never read, and the app's start deletes it.
- **Where the list comes from:** the locale configuration the build makes from the `res/values-*` folders (`generateLocaleConfig`), the same list the layout direction is decided from ([text.md](text.md#translation)). A translation added appears in the list with no other change. While the app has only English, the Language item is not shown; the debug build's pseudo-locales en-XA and ar-XB count as languages, so it shows there.

## Kept for the player

The settings store also keeps the player's messages that no screen has shown yet ([playback.md](playback.md#messages)), so they survive the process. They are not settings: they are not shown on any page and are not in the backup.

| Key | Type | Values |
|---|---|---|
| `pending_messages` | String set | `low_space`, `recording_not_started`, `recording_lost`, `recording_interrupted`, `stopped_after_6_hours`, `stopped_after_12_hours`, `stopped_after_24_hours`, `stopped_after_48_hours`, `sd_card_not_available`, `usb_drive_not_available`, `folder_not_available`, `format_changes_converted`, `converted_to_opus`, `converted_to_aac`, `converted_to_flac`, `casting_failed`, `casting_lost`, `casting_plays_here`, `casting_through_phone`, `casting_through_phone_metered`, and `settings_reset`, which the store itself writes into the defaults that replace a damaged file ([data.md](data.md#damage-to-each-store)); absent when none is pending |

## Rules

- A setting the phone cannot apply falls back to its default. For example, Wallpaper colours restored from a backup onto Android 11 is off there, and the theme kept applies. A place to save recordings to that is not there, as a folder restored from a backup or brought by a transfer, whose permission Android does not carry, is kept as stored, and recordings go to the phone, with a message, until it is there or another is chosen. A converted format the phone has no encoder for is kept as stored and gives the first of Opus, AAC and FLAC it has, where it is used: by the recorder, and as the choice Settings shows.
- Settings apply at once; there is no Save button. The choices of Recording options apply from the next recording: one in progress goes on as it started, except Recording limit and Continue after a pause, which apply to the recording in progress at once. Buffer before playing applies from the player's next start, and Keep trying for at once.

## Not settings

These follow the phone and have no setting in the app:

- **Contrast:** Standard, Medium or High, from Android 14's contrast setting.
- **Text size:** the phone's font size, up to 200%.
- **Animations:** Android's Remove animations setting stops the playing line, the playing icon and the loading ring.
- **Sources:** radio-browser is always used, and the stations the user added are data, stored and backed up as stations ([data.md](data.md#sources)). Settings › Sources stores only Send play reports and the Icecast directory's settings, above.
