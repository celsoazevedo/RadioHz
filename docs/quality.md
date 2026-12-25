# Quality checklists

Three checklists that every change must satisfy for what it touches. The tests that enforce them are in [testing.md](testing.md).

## Accessibility

The target is WCAG 2.2 AA.

- [ ] Every clickable element has a TalkBack label that names its action or target, for example "Add to favourites", "More options", "Back 10 seconds". An action repeated on each row or tile also names its item, for example "Add Harbour Jazz to favourites"; a row or tile that reads as one item says what a tap on it does, for example "Play" ([design-system.md](design-system.md#labels)).
- [ ] TalkBack reads elements in a sensible order, matching the visual order. A row that is one item reads as one item.
- [ ] Nothing is read twice. A label read in place of a control's visible text goes on that text, not on the control around it ([design-system.md](design-system.md#labels)).
- [ ] A button that opens a menu says whether the menu is open ([design-system.md](design-system.md#labels)).
- [ ] Only a message or a status the user waits for announces itself (a live region): the snackbars, the player's connecting, reconnecting, waiting for the network and error, a backup transfer starting, and a list's empty or error message, such as "No stations found" after a search, read once as it appears ([design-system.md](design-system.md#states-messages-and-dialogs)). No live region is nested in another, or its text is read twice. What changes by itself, such as the song or the recording timer in the mini player, is neither a live region nor a state description that changes with it.
- [ ] Every target gives accessibility services at least 48 dp of its own, even where it looks smaller (icon buttons are 40 dp to the eye). Material's controls used directly do; small custom controls need room around them ([design-system.md](design-system.md#controls)).
- [ ] Text is in sp and follows the phone's font size up to 200%. It wraps, and stops at a line limit only with an ellipsis and its full text for TalkBack; it is never clipped or cut in height ([design-system.md](design-system.md#text-length)).
- [ ] Colour is never the only signal. Recording shows the word "Recording" or the timer and a dot; the selected theme a tick; the selected tab a filled icon; a favourite a filled heart; the playing station "Playing now" or a badge.
- [ ] Contrast meets 4.5:1 for text and 3:1 for shapes in every theme, in light, dark and pure black, at every contrast level.
- [ ] Text and meaningful shapes use only the colour pairings in the table ([design-system.md](design-system.md#which-colour-roles-to-use)), Material's default colours included; a new pairing joins the table and `ThemeContrastTest` first.
- [ ] The app follows Android's contrast setting (Android 14 and later) and Remove animations setting. The playing line, the playing icon and the loading ring are still, one page replaces another at once, and a tap on one of History's tabs changes tab at once, when animations are off.
- [ ] Every change on screen follows the motion rules and passes the motion check: nothing moves that did not change, what changes does so in place or steadily, two pages are never readable at once, and with animations removed it is instant ([design-system.md](design-system.md#motion), [testing.md](testing.md#the-motion-check)). Its specs come from `Motion`.
- [ ] Decorative elements are hidden from TalkBack. The playing line has no progress meaning, and the playing icon's movement none: the words beside it say the station is playing. The loading ring is not read either: the status line says what the player is doing, in Now playing's own line and in the announcement it makes.
- [ ] Sliders read times as text, not percentages.
- [ ] Anything done by dragging or press and hold also has a TalkBack action: Move up and Move down for reordering favourites; the press-and-hold menu.
- [ ] An item moved by a TalkBack action or a key keeps the focus and says where it is now: a favourite in reorder mode reads its place, "Place 3 of 12", as its state.
- [ ] Headings (page titles, section and day headings, dialog titles) are marked as headings.
- [ ] Keyboard and mouse work: Space plays and pauses whatever control has the focus, except in a text field, where it types, and in a menu, a dialog or a sheet, which keep Android's ways; Enter and the pad's centre key press the focused control; right-click acts as press and hold, rows show hover, and focus is visible and moves in a sensible order.
- [ ] A list of plain text, such as a licence's text, scrolls by keyboard: its items take focus and show it, since Compose's lists scroll by key only from an item that has focus.
- [ ] A status that appears without moving focus, such as a backup transfer starting ("Exporting backup", from the frame's line on every page) or an update of the Icecast directory's list starting in Sources ("Updating the Icecast directory's list"), is a polite live region, so TalkBack reads it as it appears. What then changes by itself, as the share done going up, is not part of it, so it is read once.
- [ ] A live region is in place before what it says changes, since TalkBack announces a live region when what it holds changes, not when it first appears: Now playing's status line is always there, holding the playing line, "Connecting" or the error in turn.
- [ ] Layouts work right to left and with long text (pseudo-locales). The app is laid out in the direction of the language it is shown in: left to right in English with the phone in Urdu, which the app has no translation into, and right to left in Arabic, Persian, Hebrew and ar-XB ([text.md](text.md#translation)).
- [ ] A name put into a sentence, and each part from a station or a song joined into a line, goes through `isolated`, so that the sentence or line keeps its parts in order and the page's direction whatever their scripts: an Arabic artist does not turn an English line right to left, and an English line on an Arabic page reads from the right ([text.md](text.md#translation)). Checked in a real right-to-left locale such as ar-EG laid out right to left, as a translation will show it, not only ar-XB.
- [ ] Right to left, media controls are not mirrored: a saved recording's slider, its times and its 10-second buttons keep the start and Back 10 s on the left ([recordings.md](features/recordings.md#accessibility)).
- [ ] Right to left, controls that do not move through time mirror as any row of buttons does: Now playing's sleep timer, Play or Pause and Record ([player.md](features/player.md#accessibility)).
- [ ] Every window size class works, with nothing cut off ([design-system.md](design-system.md#adaptive-layout)).
- [ ] Every page that scrolls, scrolled down and to its end, keeps its content below its header, never behind the header or the status bar, and shows its last row whole above the mini player, the bottom bar and the navigation bar ([design-system.md](design-system.md#pages)).
- [ ] On a phone held sideways, nothing the user reads or touches lies under the navigation bar or the display cut-out at either side, turned either way and right to left ([design-system.md](design-system.md#adaptive-layout)).

## Security

Everything from the network is untrusted: the API, the Icecast directory's list, playlists, stream metadata, logos, and imported backups.

### Network

- [ ] The app contacts only the radio-browser servers, station streams and their playlists, station logos, and the Icecast directory's list at dir.xiph.org while the user has it switched on ([data.md](data.md#the-icecast-directory)).
- [ ] Every client comes from the one HTTP client factory. Media3 plays stations through it.
- [ ] No other route to the network exists: no Media3 default data source or artwork loader, no `HttpURLConnection`, no `URL.openConnection` or `openStream`, no Coil network part, and no `MediaPlayer`, but for the phone's own alarm sound, which it is given opened and never as an address, since any app allowed to change the phone's settings can put an address there. A static test forbids them.
- [ ] No library reaches the network on its own. EmojiCompat's start-up initializer, which would look for a downloadable emoji font, is removed from the manifest; the app shows the system's emoji.
- [ ] Addresses are `http` or `https` only, checked again on every redirect, playlist entry and HLS segment.
- [ ] Every address the app connects to is globally routable, whether its host comes from DNS or is written as numbers. The ranges below are refused (see [Addresses](#addresses)).
- [ ] Accepted limit: when the phone uses a system proxy that resolves names itself, the app never sees the address a name stands for, so only addresses written as numbers can be checked.
- [ ] The radio-browser API is HTTPS only. The network security configuration denies cleartext for radio-browser.info, and the API client does not follow a redirect to `http`.
- [ ] Cleartext HTTP is allowed for streams and logos only, because many use it.
- [ ] An `https` stream address never falls back to an `http` one automatically.
- [ ] Website and issue links open in the browser, and only if they are `http` or `https`.

#### Addresses

The one home of the address rule. The app connects only to addresses that are globally routable.

| | Refused |
|---|---|
| IPv4 | `0.0.0.0/8`, `10.0.0.0/8`, `100.64.0.0/10` (carrier-grade NAT), `127.0.0.0/8`, `169.254.0.0/16`, `172.16.0.0/12`, `192.168.0.0/16`, `224.0.0.0/4` (multicast), `240.0.0.0/4` (reserved, with the broadcast address) |
| IPv6 | Everything outside `2000::/3`, the only block handed out for global addresses. That refuses `::`, `::1`, link-local `fe80::/10`, unique-local `fc00::/7` and multicast `ff00::/8`. Local-use NAT64 `64:ff9b:1::/48` is refused whole |
| IPv4 inside IPv6 | IPv4-mapped `::ffff:0:0/96`, NAT64 `64:ff9b::/96` and 6to4 `2002::/16` are judged by the IPv4 address inside, so each form of a refused address is refused too |

- A host written as numbers must be in standard dotted-decimal or IPv6 form. Other spellings (`2130706433`, `127.1`, `0177.0.0.1`) are refused, because systems read them differently.
- When DNS returns allowed and refused addresses together, the refused ones are dropped and the rest are used.
- The check runs on the first address, on every redirect, and on the address a connection actually reached.
- Through a system proxy, names are resolved by the proxy and cannot be checked; hosts written as numbers are. A proxy given by a name that resolves to a refused address is refused.
- The stream and logo clients follow a server's redirect from `https` to `http`; the API client refuses it.
- Since the app connects to no address on the local network, it has no use for Android 17's local network permission (`ACCESS_LOCAL_NETWORK`) and does not ask for it. A proxy the phone is set to use, given by its numbers on the local network, is still reached (seen on the Android 17 emulator).

### Untrusted data

- [ ] Every response and every text has a cap ([data.md](data.md#caps-and-time-outs)), enforced while reading, not after. That includes what Media3 reads whole: HLS playlists and keys, and the ID3 tags at the start of a stream or an HLS segment that is not encrypted, which it allocates by the size their headers declare, before they arrive. The body of an error from a stream's server, which Media3 would also read whole, is not read at all ([playback.md](playback.md#network-sources)). MP4 boxes, which Media3 also allocates by their declared size, are the one exception: they have no cap, and a box too large to allocate is a failed connection ([data.md](data.md#caps-and-time-outs)).
- [ ] No pattern that untrusted text reaches can be made slow: none backtracks without bound. Media3's ICY pattern can, so the app reads ICY blocks itself.
- [ ] Text has control characters removed, is length-limited, read only as far as its cap needs, so that a huge text costs no more than a short one ([data.md](data.md#caps-and-time-outs)), and is shown as plain text.
- [ ] Text has the characters that only hide removed, so that no name or song can be made invisible or carry hidden text: Unicode's default-ignorable characters (the `Default_Ignorable_Code_Point` property of Unicode 16.0, written out in the code, since Java has no such property), such as the direction controls, the zero-width space, the word joiner, the byte order mark, the Hangul fillers and the tag characters; and the interlinear annotation characters (U+FFF9 to U+FFFB), format characters that are not default-ignorable but that plain text has no use for. Kept are those that scripts and emoji need, where they attach: the zero-width joiner and non-joiner and the Mongolian vowel separator after a character, a mark or a selector, never at the start, after a space or after another joiner; a variation selector directly after a character that is not a space, mark, joiner or selector; and tag characters only where they write the flag of a region such as England, Scotland or Wales (a black flag, 1 to 7 tag digits or small letters, and a cancel tag).
- [ ] At most 8 combining marks (non-spacing, enclosing and spacing) follow one character; the rest are dropped, so that no letter draws far outside its row. Joiners and removed characters between marks do not start a new count. Scripts that stack marks need fewer: 2 in Vietnamese and Thai, 3 in Devanagari, 4 in Hebrew with points and cantillation, about 6 in Tibetan's Sanskrit stacks.
- [ ] Text that shows nothing, only spaces, combining marks, joiners, variation selectors and characters whose glyph is blank (the Braille blank, the musical null notehead and the Egyptian full and half blanks), is empty. In text that shows something, those blanks are kept: Braille writes its blank as a space.
- [ ] One implementation of these checks serves every source, imported backups included.
- [ ] A station ID is checked wherever it enters the app, and the row is refused if it is not one ([data.md](data.md#station-ids)). Request addresses are built from path segments, never by joining strings.
- [ ] Logos have their size cap and time-out, have their dimensions checked before decoding, and are re-encoded ([data.md](data.md#logos)).
- [ ] Imported backups are read as a stream with a size cap, and a cap on each record, enforced while reading, so no single value can make the reader hold more than the record cap ([data.md](data.md#caps-and-time-outs)). Every station ID, address and text in them goes through the same checks as network data.
- [ ] Times are not trusted, whether from the phone's clock, which can be set back, or from a backup made on a phone whose clock was ahead. A negative gap between two times is never inside a window, whether a freshness window or one of the history rules ([data.md](data.md#untidy-data)), and import refuses a session that ends or was last heard before it started and any record dated before 1970 or more than a day ahead ([data.md](data.md#history)).
- [ ] Recording file names are in Unicode's composed form (NFC), and have unsafe characters removed as well as everything the text checks remove ([playback.md](playback.md#file-name)).

### Components and storage

- [ ] The media session gives other apps read-only access. Play requests are accepted only for station IDs in the app's database, never for raw addresses.
- [ ] Any app can start the playback service and send Play, Pause and Stop as media keys, as with any media app. The notification's Close and Stop recording carry a token made each time the app's process starts, never shown to other apps, and are refused without it ([playback.md](playback.md#the-media-session-and-other-apps)). Android 10 to 12 do not check the package name a controller gives, so below Android 13 the session refuses them from every controller; the known limit on Android 13 to 15 is in playback.md. A start intent with an extra that cannot be read is ignored, and a start in the foreground with nothing to play never ends the app.
- [ ] No other app can ring, snooze or stop an alarm: `AlarmReceiver`, `AlarmResetReceiver`, `AlarmService` and `RingingActivity` are not exported, and what they are sent names the app's package.
- [ ] Only the components that must be exported are. The release build exports four: `MainActivity` (the launcher), `PlaybackService` (other apps' media controllers), Media3's `BluetoothValidationActivity`, guarded by `BLUETOOTH_PRIVILEGED`, and profileinstaller's `ProfileInstallReceiver`, guarded by `DUMP`; only the system holds those two permissions. Debug builds add two for tooling: Compose's `PreviewActivity` and the test manifest's `ComponentActivity`. Review the list when a library changes.
- [ ] The app's PendingIntents are immutable (`PendingIntentRuleTest`). Media3's media button intent, which it gives only to the platform's media session on Android 10 and 11, is mutable so that the system can add the key, and names the playback service.
- [ ] No WebView.
- [ ] No FileProvider: recordings are shared by their media store address, backups through the file picker.
- [ ] Stream addresses are not logged in release builds (some carry listener IDs). Media3 logs nothing outside debug builds, since its error messages can quote an address or a line of a playlist.

### Build

- [ ] Dependencies are pinned and verified by Gradle.
- [ ] The release build uses R8.
- [ ] Every regular expression compiles on Android, whose engine is ICU: no flag only the JDK knows, as `(?U)` or `UNICODE_CHARACTER_CLASS`. The JVM tests compile patterns with the JDK, so they cannot catch it, and such a pattern stops the app when its class loads (`RegexRuleTest`).
- [ ] No keys, keystores, builds or local configuration are committed.

## Performance

Assume long lists: 100,000 tracks, 10,000 sessions, 5,000 favourites, thousands of stations.

- [ ] Long lists are paged (Paging 3) and load one page at a time. Favourites are one list, not paged, so they can be reordered in memory ([data.md](data.md#what-is-stored)).
- [ ] Each item of a lazy list is one row, or one line of rows where rows stand in columns, with a key and a content type. A list never has a whole group of rows as one item: scrolling composes and measures an item at once, in one frame, as it comes into view. The Stations home page is a grid whose sections are a header item followed by an item for each of their stations, so the place it keeps does not depend on the number of columns.
- [ ] Every query a screen uses is backed by an index. The one exception is the favourites' Name sort, which sorts the favourites as it reads them, since no index may hold an order that follows the language ([data.md](data.md#schema)). Scale tests check the query plan, not the time taken.
- [ ] Paging with Room has two costs a plan does not show. Its paging source counts a list's rows again on the first load after every change to a table the list reads, walking an index from end to end (100,000 entries for Tracks); and it reaches a page by its offset, stepping over every row before it, so a page near the end of Tracks walks nearly the whole index. Every paged history list joins `stations`, so a list refresh, a page added while scrolling or the favourites re-check reloads Listening, Tracks and the session detail, and the player's writes to sessions and tracks (about once a minute while playing) reload them too. A list is read again only while its page is started, that is on screen with the app in the foreground (`collectAsLazyPagingItemsWhileStarted`, [design-system.md](design-system.md#states-messages-and-dialogs)). A change made while it is stopped, as with the app in the background on History while a station plays, reads nothing; when the page starts again the list is read once, around the place the user was at, and the rows shown stay until then, so it shows no Loading. A jump far down a History list (more than three pages beyond the rows read) reads that place with one count and its pages, not every page on the way ([data.md](data.md#what-is-stored)). This is accepted at the scale above; if Tracks proves slow on a phone, it moves to paging by key.
- [ ] Database, network, file and image work runs off the main thread. The Icecast directory's list, 13,100 entries in 9.4 MB, is read as a stream and stored in one transaction off it, holding in memory only the entries kept, about 5 MB, while they are sorted ([data.md](data.md#the-icecast-directory)).
- [ ] Motion costs nothing at rest and delays nothing: nothing animates because a list scrolls, a tap acts at once, and a fade's layer is there only while it fades ([design-system.md](design-system.md#motion)). What moves by itself, the playing line and the playing icon, moves only while sound plays, the loading ring only while the player loads, the sun of the ringing page only while the volume rises, and the arrows beside its Stop while that page shows; each asks for 30 frames a second. The playing icon's movement is read only while drawing, in a layer of its own, so that a frame redraws the icon alone and composes nothing; at most one runs, that of the station with sound, and only while it is on screen. The loading ring's turn, the sun's height and the arrows' turn are read the same way.
- [ ] Images are sized: logos are stored scaled down ([data.md](data.md#logos)) and shown from the store.
- [ ] Screens read from the database; they never wait for the network to show saved data.
- [ ] No background work: only the playback service, and the user's alarms at their times, run outside the app. The Icecast directory's list is downloaded only while the app is on screen.
- [ ] Playback wakes the processor only for what it needs. The only wake locks are Media3's while it plays; the player's own while it waits to reconnect, which has a time-out at the moment the player gives up ([playback.md](playback.md#live-behaviour)); and the alarms' while one rings, which has a time-out of 3 minutes and is taken again each minute ([playback.md](playback.md#as-it-rings)). The player's ticking values tick only while a screen collects them, and the playback loop is paced by the audio, not by song information: by the audio waiting in the output buffer while the app decodes, and by the audio written ahead to the audio hardware while it is offloaded, so that an offloaded station wakes the loop about once a second, less often than decoding ([playback.md](playback.md#player-settings), [audio offload](playback.md#audio-offload)). Where the phone can, its audio hardware decodes the audio, recording or not ([playback.md](playback.md#audio-offload)).
- [ ] While a station plays, the recorder copies each frame the player reads once, into one ring of 4 MB made at the station's first frame, reused while it plays, recording or not, and freed when it stops, so that nothing holds it while a saved recording plays or nothing does; it allocates nothing per frame but the copy of a frame heard while recording, for the writer ([playback.md](playback.md#capture)). At 128 kbit/s that is 16 KB a second on the playback thread. Converting a recording decodes and encodes on the writer's thread and in Android's media process, never on the main or the playback thread, and only while a recording converts; its codecs are made as it starts and released as it stops ([playback.md](playback.md#conversion)).
- [ ] Requests to radio-browser follow the limits in [data.md](data.md#numbers).
- [ ] Scrolling with the scale data and start-up time are checked, on a release build: a debug build runs uncompiled and with Compose's debug checks, and is several times slower. `adb shell dumpsys gfxinfo <app ID> framestats` gives each frame's times, a system trace shows what the main thread does during a fling, and `./gradlew compileReleaseKotlin --rerun -PcomposeReports` writes the Compose compiler's reports, which composables skip and which classes are stable, to `app/build/compose-reports`. A release build runs interpreted until Android compiles it ([release.md](release.md#compilation)), so a first run is checked as well as a compiled one.
- [ ] The release build is shrunk with R8; APK size is watched.
