# Text

How to write everything in the repository: code comments, documents, commit messages and the text in the app.

## Style

- Short and direct. Say it once; prefer a list or a table to a paragraph when it is clearer.
- No filler, no marketing, no history of how something came to be.
- **Comments** say what the code does, and why it must be so. Never what changed: that belongs in the commit message.
- **Documents** describe how the app works now. When the code changes, the document changes in the same change.
- **Text in the app** is short and formal: plain, polite, no jokes, no exclamation marks.
- Sentence case for titles, buttons and menu items: "Add a station", "Remove from favourites", "Clear cache".
- **Names in a sentence.** Where a text tells the user what to tap, choose or turn on, or where to look, the name goes in straight double quotes, exactly as its label reads, its first capital included: 'To delete it, use "Delete history".', 'Tap the player at the bottom to open "Now playing".', 'turn on "Allow setting alarms and reminders"', a path too: '"Settings › Playback" sets how long it keeps trying'. Where it means the thing rather than its label, it is written in plain words, in lower case, without quotes: "add it to your favourites", "press the record button", "when playing through this device". Names of products and services keep their capitals, without quotes: Radio Browser, Android, Chromecast, DLNA, the Icecast directory. The same holds in the documents users read: the README, `PRIVACY.md`, the store listing and the changelog. The other documents, the specification, name labels as they read, without quotes.
- Capitals only by choice, where a label is a sign rather than text: the chip on Now playing's logo, "LIVE" for a live station and "REC" for a saved recording, as on a studio's sign and a recorder. Screen readers read them as "Live" and "Recording", strings of their own. Their translations keep them as short, in capitals where the language has them.

## Pages for users

`PRIVACY.md`, `README.md`, the Help page, the store listing and the changelog are read by people who only use the app. They must understand them on the first read.

- Say what happens and what the user can do about it, not how it works. Times, retries and rare cases belong in `docs/`.
- One idea in a sentence, of about 20 words at most.
- Every sentence is true. When one is not, make it claim less before adding exceptions to it: "The app does not upload your recordings", not "Recordings never leave the device, unless you share one or cast one".
- Leave out what would not change what a reader thinks or does. In `PRIVACY.md`, never leave out who receives something, what they can learn, or how to stop it.
- When something changes, rewrite the sentence or the list it belongs to, rather than adding to its end. Then read the page from start to end as a new user would.

## Spelling: UK English, Oxford spelling

UK spelling, with -ize where Oxford uses it.

| Write | Not |
|---|---|
| colour, favourite, behaviour, centre, grey, catalogue | color, favorite, behavior, center, gray, catalog |
| licence (noun), license (verb) | license (noun) |
| organize, customize, minimize, recognize, initialize, serialize, synchronize, localize | organise, customise, minimise, recognise, initialise, serialise, synchronise, localise |
| analyse, paralyse | analyze, paralyze |
| cancelled, labelled, travelling, modelling | canceled, labeled, traveling, modeling |
| defence, offence | defense, offense |
| programme (a broadcast), program (software) | program (a broadcast) |

Some words always end in -ise, even in Oxford spelling: advertise, advise, comprise, compromise, devise, exercise, improvise, revise, supervise, surprise, televise, and nouns such as enterprise and expertise.

Our own identifiers in code (classes, functions, variables, resource names) use UK spelling too: `favourite`, `colour`, not `favorite`, `color`. A name or term that comes from Android, Kotlin or a library keeps its own spelling: `Color`, `ColorScheme`, `License` in SPDX identifiers, "MIT License".

## Hyphens and dashes

- Plain hyphens (-) only, everywhere in the repository: code, comments, documents and text in the app.
- No em dashes, no en dashes, and none of the other dash characters (U+2010 to U+2015) or the minus sign (U+2212), nor what stands in for them: the hyphen bullet (U+2043), the two- and three-em dashes (U+2E3A, U+2E3B), and the small and fullwidth dashes (U+FE58, U+FE63, U+FF0D).
- Ranges use a plain hyphen with spaces: "21:00 - now", "18:20 - 19:05". In prose, ranges may use "to": "Android 10 to 12".
- The typography check enforces this and the straight-quotes rule. It skips saved API responses, saved song information and licence texts.

## Quotation marks and apostrophes

Straight apostrophes (') and quotation marks (") only, everywhere in the repository, text in the app included. No curly ones, no low or reversed ones (U+201A, U+201B, U+201E, U+201F), and no acute accent (U+00B4) or modifier letter apostrophe (U+02BC) for an apostrophe.

## Other marks

- The middle dot (·, U+00B7) separates parts of a line in the app ([Text in the app](#text-in-the-app)). In the Arabic script, Arabic, Persian and Urdu, where it reads as the zero, "٠", the bullet (•, U+2022) does instead, in code (`separator`) and in the translations; in Urdu too, though Android formats its numbers in Western digits outside India, as `separator` goes by the script.
- The single right-pointing angle quotation mark (›, U+203A), with a space on each side, joins the steps of a path to a page in documents and in the app: "Settings › Clear cache", "History › Tracks"; in the app's sentences, inside quotes ([Style](#style)). It is not a quotation mark here. In a right-to-left translation it is the left-pointing mark (‹, U+2039), which points the reading way there, set between the left-to-right isolate and its pop (`&#x2066;‹&#x2069;`), so that it shows as written: the mark is one Unicode mirrors in right-to-left text, but not every font has the mirrored form, and without the isolate it was shown pointing back.
- Latin text in a right-to-left translation that ends in marks, such as "http://", is set between the left-to-right isolate and its pop (`&#x2066;http://&#x2069;`); otherwise its marks take the sentence's direction and show before its letters, "//:http". A Latin word alone, "Icecast", needs none, unless it starts a paragraph: there it is set between them too (`&#x2066;Samsung&#x2069;`), since a paragraph takes the direction of its first letter outside them.
- A number typed into a translation is in the digits the app formats numbers in for that language: Arabic-Indic in Arabic ("٦ أشهر"), extended Arabic-Indic in Persian ("۶ ماه"), Bengali in Bengali ("৬ মাস"), Western in the others, Urdu among them ("6 ماہ"). A few regions have other digits than their language, and those typed in stay the language's: Arabic-Indic in Arabic of Morocco, Algeria and Tunisia, whose numbers Android formats in Western digits, and Western in Urdu of India, whose numbers it formats in extended Arabic-Indic ones. `RightToLeftTranslationRuleTest` holds these three rules and the bullet in the right-to-left translations, and `RightToLeftTranslationsTest` the Bengali digits.

## Text in the app

- Separators between parts of a line use a middle dot with spaces: "Washington · AAC 128 kbps", "5 files · 2 hrs, 45 mins"; in the Arabic script a bullet ([Other marks](#other-marks)).
- Units: "128 kbps". Sizes in decimal units, in the locale's narrow units as ICU gives them (`formatSize`), one decimal only below 10 of a unit, and no space before the unit in any language, though the language would put one, so that a size is short and never breaks across lines: "80kB", "1.2MB", "41GB"; "80kB" in German, "٥٩ك.ب" in Arabic. A space that groups digits stays ("1 250Go" in French). One form everywhere a size is shown.
- Lengths of time are written in the locale's own units, as ICU gives them (`formatDuration`), never in abbreviations of our own: short by default ("2 hrs, 45 mins", "10 secs"), wide where read in full ("2 hours, 45 minutes"), and, on the sleep timer's tiles, the widest of wide, short and narrow ("2h 45m") that fits them all. A number is joined to its unit by a no-break space, so that a line never parts them. Japanese, which writes a length without spaces, "1時間30分", has the spaces ICU puts left out, and each number joined to its unit by a word joiner (U+2060).
- Durations of recordings: "12:48", "1:00:00", with the separator and digits of the device's locale.
- Times of day follow the device's 12-hour or 24-hour setting. Examples here use 24-hour times.
- Days: "Today", "Yesterday", then the date.
- A section or shortcut names what it lists: "Popular in Portugal", "Popular worldwide", "Popular in Portuguese", "Most voted", "New stations", "Jazz", "Portugal". A language's name inside such a title is written as its language writes it within a sentence, as Android gives it: "Portuguese" in English, "portugais" in French.
- **Full stops.** A state's one-line message has no full stop: an empty, error or loading state, or a snackbar of one clause ("Could not load stations", "No recordings yet", "Backup saved"). A full sentence of explanation or advice has one ("Tap the heart on a station to add it here."), and so does every sentence of a text of two sentences or more ("Could not save the backup. Please try again.").
- **The device.** The app runs on phones, tablets and other devices, so its text calls the one it runs on "this device" or "the device", never "phone" or "tablet": "deleted from this device", "On this device", "This device has no app for opening web pages".
- **No contractions.** Write "could not", "cannot", "is not", "does not", "it is", never "couldn't", "can't", "isn't", "doesn't", "it's". A possessive is not a contraction: "the station's website". The typography check fails on a contraction in any file of the app's English values folders; other languages follow their own rules for the apostrophe.
- **Confirmations say what will happen.** The text of a question asked before an action states its effect in the future: "The recording of Harbour Jazz from Today, 18:32 will be deleted from this device.", "Tracks, favourites, recordings and settings will be kept."
- **Names are not translated.** A string that contains the app's name, "RadioHz", or another name such as Radio Browser, has a note for translators saying that the name is not translated. The app calls the station directory "Radio Browser"; it writes "radio-browser.info" only where it shows the address, as About's Radio Browser does.
- **Checked.** In the app's strings, the store listing, `PRIVACY.md` and `README.md` the typography check fails on "phone", and on "radio-browser" other than in its address. It does not look for "tablet".

## Translation

The app is written in UK English and translated into 36 other languages, one of them, Serbian, in two alphabets, and five regional variants, US English among them: 42 translations. The translations were written by machine, each checked by a second pass, and are to be corrected by native speakers. The store listing (`fastlane/metadata/android/`) is translated the same way into the same languages, in folders named by Google Play's locale codes (`de-DE`, `pt-PT`, `iw-IL` and so on), which F-Droid reads too; `en-US` is the one F-Droid falls back to. Serbian has one folder there, `sr`, whose texts are in Latin letters by choice: the stores have one Serbian for both alphabets, and every reader of Serbian reads Latin letters. They are not to be changed to Cyrillic. The changelogs there stay in English, with US and Canadian copies of each.

| Language | Folder |
|---|---|
| English (UK), the source | `values` |
| English (US) | `values-en-rUS` |
| English (UK) of other regions and of Canada: what US English changes | `values-en-rGB`, `values-en-rCA` |
| Spanish (Spain); Latin America | `values-es`; `values-b+es+419` |
| Portuguese (Portugal); Brazil | `values-pt`; `values-pt-rBR` |
| French (France); Canada | `values-fr`; `values-fr-rCA` |
| German, Italian, Dutch, Polish | `values-de`, `values-it`, `values-nl`, `values-pl` |
| Catalan, Romanian, Greek, Hungarian | `values-ca`, `values-ro`, `values-el`, `values-hu` |
| Czech, Slovak, Croatian | `values-cs`, `values-sk`, `values-hr` |
| Swedish, Danish, Norwegian (Bokmål), Finnish | `values-sv`, `values-da`, `values-nb`, `values-fi` |
| Russian, Ukrainian, Turkish | `values-ru`, `values-uk`, `values-tr` |
| Bulgarian | `values-bg` |
| Serbian, in Cyrillic; in Latin letters | `values-sr`; `values-b+sr+Latn` |
| Arabic, Persian, Hebrew, Urdu | `values-ar`, `values-fa`, `values-iw`, `values-ur` |
| Chinese, Simplified; Traditional | `values-zh-rCN`; `values-zh-rTW` |
| Japanese, Korean | `values-ja`, `values-ko` |
| Hindi, Bengali | `values-hi`, `values-bn` |
| Indonesian, Vietnamese, Thai, Filipino | `values-in`, `values-vi`, `values-th`, `values-fil` |

- **Folders and codes.** Each translation is a folder `res/values-<code>/` with one file for each English file, of the same name, and none of the strings marked `translatable="false"`. Hebrew is `iw` and Indonesian `in`: Android looks resources up by these old codes (ResourcesImpl gives "he" to its resources as "iw" and "id" as "in"), and a `values-he` or `values-id` folder is never used.
- **How Android picks a folder.** For each string, Android takes the folder that serves the phone's language best, then the language's base folder, then `values`. A region is served by its language's base unless the language has a folder for it or for a region it belongs to: Brazil gets `values-pt-rBR`, Portugal and Angola `values-pt`; Mexico, Argentina and the United States get `values-b+es+419`, Spain `values-es`; Canada gets `values-fr-rCA`, Belgium `values-fr`. Chinese goes by script: Simplified (China, Singapore) gets `values-zh-rCN`, Traditional (Taiwan, Hong Kong) `values-zh-rTW`, and neither falls back to the other. Serbian goes by script too, and neither script falls back to the other: a phone in Serbian in Cyrillic, as Serbia's is unless set otherwise, gets `values-sr`, and one in Latin letters, as Montenegro's is, `values-b+sr+Latn`. Norwegian Nynorsk, which `values-nb` does not serve, gets English.
- **Variants.** A variant folder holds the strings in which the variant differs from its base, and takes the rest from there: US English and Canadian French hold a few (spelling such as favorites, license, canceled; the words that differ). Brazilian Portuguese and Latin American Spanish differ in nearly every string, so their folders hold them all. Traditional Chinese and Serbian in Latin letters have no base to fall back to and hold every string.
- **Serbian in two alphabets.** `values-b+sr+Latn` is `values-sr` letter for letter, as Android's own Serbian is, but for a foreign name that Latin letters spell as in its own language: "Dance", the genre, for "Денс". A change of a Serbian string is made in `values-sr` first, then in the other in the same change.
- **UK English beside US English.** For English of every region but the United States and those Android counts as near it, Android prefers any English folder to `values`, which names no language. So with `values-en-rUS` alone, a phone in English of the United Kingdom or Australia would show US English. Android 16 counts Canada as near the United States, so there Canadian English takes `values-en-rUS` even beside a `values-en-rGB` (Android 10 gives it `values-en-rGB`). `values-en-rGB`, which serves every region of International English (the United Kingdom, Australia, India, Ireland and the rest), and `values-en-rCA` hold the UK English of each string `values-en-rUS` holds, as `values` has it.
- **The per-app language setting** (Android 13 and later) lists each language once, and under it every region of the language, a few suggested first (Brazil and Portugal under Portuguese, Canada and France under French). Simplified and Traditional Chinese are two languages there, and so is Serbian in each alphabet. Latin American Spanish is not a choice by that name: a phone set to a Latin American country, or the United States, gets it.
- **Adding a translation.** Make the folder, translate every string of every English file with its notes, give each plural every quantity the language needs, and run `./gradlew check`: `TranslationRuleTest` holds the folder to the English ([testing.md](testing.md)), and the language is listed for the per-app setting from the folder (see the layout's direction below). A variant adds only the strings that differ, and a new US English string adds its UK copies.
- **Strings not yet translated.** Until the translation pass before a release, the translations lack the strings the English gained or changed after they were written. These names are listed in `app/src/test/resources/translation/untranslated.txt`, and Android shows such a string in English: the base folder's language falls back to `values`, a variant to its base. When the English text of a translated string changes, its translations are deleted and its name is added to the list, so that no translation of old text stays. Otherwise the list only shrinks: a new string goes on it only on purpose, to leave it for the translation pass, and `TranslationRuleTest` fails on a new string neither translated nor listed, and on a name every translation holds. The translation pass translates every string listed and empties the list; it is empty for a release. Android Lint fails on a missing translation, so the change that puts the first name on the list adds `warning += "MissingTranslation"` to the `lint` block of `app/build.gradle.kts`, and the one that empties it takes the line out: `TranslationRuleTest` fails while the list is empty and the line is there. Each English strings file says it is English (`tools:locale="en"`), so that lint lets the English variant folders fall back to `values`.

- Every string the user sees is a resource. No text is written in code. A scan fails on hard-coded text in Compose code.
- Each feature has its own strings file, `values/strings_<feature>.xml`. Shared strings go in the shared file.
- The source language is UK English.
- **No joined-up fragments.** A sentence is one string with placeholders, never pieces joined in code, since word order differs between languages. A link inside a sentence is the one exception that takes a second string: the link's words are a string of their own, put into the sentence through a placeholder, with a note on each that names the other ("add them to Radio Browser" in Add a station's note).
- **Plurals** use plural resources: "1 station", "12 stations". Never "station(s)".
- **Placeholders** are numbered (`%1$s`, `%2$d`) so translators can reorder them.
- **Formats.** Numbers, dates, times and sizes are formatted for the device's locale, never built by hand.
- **Notes for translators** go on any string whose meaning is not obvious, and on every placeholder: what it stands for, with an example.
- **The layout's direction is the language the app is shown in**, not the device's. While the app has no translation for the device's language it shows English, laid out left to right as English is, even with the device in a right-to-left language such as Dhivehi. A translation into a right-to-left language, Arabic, Persian, Hebrew or Urdu, lays the app out right to left: layouts mirror, and text is not forced left to right. A translation serves the device's language when the two have the same language and script, as Android picks a translation, so an Arabic one serves Arabic of every region. With a list of languages, the device's or the per-app setting's, Android looks the app's text up in the first of them that the app's resources serve, its libraries' included, and the direction is that language's if the app has a translation into it, and English's if not: with Central Kurdish then Afrikaans, which only AndroidX's resources serve, the app shows English, left to right. `MainActivity` decides it once, for every window the app opens (its pages, dialogs, menus and sheets), from the languages the build lists for Android's per-app language setting, which come from the `res/values-*` folders (`generateLocaleConfig` in `app/build.gradle.kts`): adding a translation is all it takes. The debug build's pseudo-locale ar-XB is such a translation, and lays the app out right to left for checking layouts. The system's own parts (the notification, the media controls, the per-app language setting) follow the device.
- **Names in sentences are isolated.** A station's, song's or file's name that goes into a string through a placeholder goes through `isolated` in `ui.format`, which sets it between the Unicode isolates FSI and PDI (U+2068, U+2069). Without them, "Radio 1!" in a right-to-left sentence shows its "!" before "Radio", and an Arabic name that starts an English sentence turns the sentence right to left. The isolates are used rather than `BidiFormatter`, whose marks depend on guessing the sentence's direction from the locale, a guess that is wrong while a right-to-left language shows the English text. Text the app writes itself, such as a time, a count or a country's name in the device's language, is already in the sentence's language and needs no isolating.
- **Parts joined into a line are isolated.** A line joined from parts with the separator, such as "Bristol · jazz · swing" or "Blue Pier Quartet · Harbour Jazz", takes the direction of its first strong letter. So each part from a station or a song (a place, a tag, a format, an artist, a title, a station's name) goes through the same `isolated`, whether it is joined in code or through a string's placeholders. Without it, an Arabic place or artist first turns an English line right to left and puts the other parts before it, two Arabic parts in an English line swap places, and an English line on an Arabic page reads from the left. With every part isolated, no part sets the line's direction, which is then the page's. `isolated` leaves a part with no right-to-left character as it is in a left-to-right language: its letters run the page's way, and the parts that could upset the line are isolated. With the device in a right-to-left language it isolates every part, whichever language the page is shown in. Check a line in a real right-to-left locale laid out right to left, as a translation will show it, such as ar-EG with the direction set in a test: the pseudo-locale ar-XB marks every part of every resource right to left and hides a fault in the parts.
- **Translations are formal**, and use the established radio and music terms of the language. Where a language has a formal "you", use it.
- A Language item appears in Settings once a second language exists. Its page names each language in itself, by Android's own names for it, with a capital first letter by that language's rules ([settings.md](settings.md#language)), and marks each name as text in its language, so that screen readers read it in that language's voice. Where the language's speakers do not use Android's name, a short list of exceptions in `ui/AppLanguage.kt` (`OWN_NAMES`) gives theirs: "Bahasa Indonesia" for Android's "Indonesia", the country's name; "简体中文" and "繁體中文" for Android's "中文 (中国)" and "中文 (台灣)", since the translations are by script and the Traditional one serves Hong Kong too. A language's own name is the same whatever language the app is shown in, so these names are not resources to translate.

## Glossary

The words the app uses, and what they mean. Use these and no others for the same thing.

| Term | Meaning | Notes |
|---|---|---|
| Station | An internet radio station, from the radio-browser.info directory or added by the user | Not "channel" |
| Your station | A station the user added, not from a directory | The label on its row in the search results only; "Icecast" labels a copy from the Icecast directory, and an entry of it, there. "Your stations" heads them in Settings › Sources |
| Directory | A list of stations kept by others: Radio Browser, and the Icecast directory | "Search the directory" in Add a station, with "Find it in online radio directories." under it, true with the Icecast directory on or off; Radio Browser is "the main directory" in Settings › Sources; the other is always "the Icecast directory" |
| Radio Browser | The main directory, radio-browser.info, which the app's stations come from | The name in the app's text: "View on Radio Browser", "Add to Radio Browser". Not "radio-browser", which stays in code and in documents about its API; its address keeps its own spelling |
| Sources | Where stations come from: radio-browser, the Icecast directory and the user's own | The Settings page, and the heading over the two directories in About |
| Stream | The audio a station sends | Users rarely see this word |
| Stream address | The URL the stream is played from | Internal and in documents; in the app, the field of the form of a station the user adds, explained as "the link that plays the station", never "web address", which a user may take for the station's website |
| Device | The phone, tablet or other device the app runs on | "this device", "the device"; never "phone" or "tablet" in the app's text |
| Logo | A station's image | The player shows it as artwork. A station the user adds takes one "From this device", an image chosen, or "From the web", by its "Logo address" |
| Favourite | A station the user has saved. "Favourites" is the tab | "Add to favourites", "Remove from favourites" |
| Heart | The button that adds or removes a favourite | Filled when the station is a favourite |
| Popular | Stations most played by radio-browser's users | Not "top" or "most voted" |
| Most voted | Stations with the most votes from radio-browser's users | The Stations section and its full list. Never "popular" or "top": votes are not plays |
| Genre | A style of music or programme, from the app's own list | Shown as the home page's row of genres, the Genres page and the genre filter |
| New stations | The stations Radio Browser added or changed last, newest first, from every country | The Stations section and its full list. Not "latest" or "recent" |
| Tags | radio-browser's free-text labels on a station | Shown after the place in a station row |
| Clear filter | The action of a chip that names a filter that is set: it removes that filter | Stations' search results and History › Tracks. Not "Remove filter" |
| Place | The station's state, or its country | |
| Format | The audio codec, for example "AAC" or "MP3" | |
| Bitrate | The stream's bit rate, for example "128 kbps" | |
| Now playing | The full player | Also the title of the pane on large screens |
| Mini player | The small player above the bottom bar | |
| Song | One piece of music as named by the station | The word used in sentences: "7 songs", "No song info", "Songs played on KEXP" |
| Song information | The title and artist the station sends with the stream | "No song info" when a station sends none |
| Song artwork | The picture a station sends for the song on air | The switch in Settings › Playback. In a sentence, "artwork for the song" or "the song's picture". Not "album art" or "cover" in English: some stations send another picture. A translation may use its language's everyday word for a cover where that reads more plainly |
| Tracks | The History tab that lists every song heard | The tab's name, and in Delete history the name of that tab's songs ("Tracks", "listening history and tracks"); elsewhere say "song" ("Delete 3 songs?") |
| Listening | The History tab that lists listening sessions | |
| Session | One continuous stretch of listening to one station | Internal and in documents; the app shows the times, not the word |
| History | The tab with Listening, Tracks and Recordings; also the switch in Settings that turns the saving of listening history and tracks on or off | |
| Recordings | The tab that lists recordings, inside History, or the third tab itself while History is off | |
| Start page | The page the app opens on, chosen in Settings | |
| Keep history, Keep recordings | How long listening history and tracks, or recordings, are kept before they are deleted: Forever, 1 year, 6 months, 3 months, 1 month | Not "retention" in the app |
| Recording | A saved audio file of a stream, and the act of making it; also the switch in Settings that offers Record | "Recording · 12:48" while it runs |
| Converting | Saving a recording in another format than the station's, by decoding its audio and encoding it again | Only in Settings and Help: "Always convert", "Converting uses more battery". The opposite, the station's own audio saved as it is, has no word in the app |
| Converted format | The format a converted recording is saved in: Opus, AAC or FLAC | An item of Settings › Recording options |
| Saved | Recordings that are finished | Heading in Recordings |
| SD card, USB drive | Storage put in or connected to the device, which recordings can be saved to | "Insert the SD card", "Connect the USB drive". Not "memory card", "flash drive" or "external storage" |
| Storage | Where files are kept: the device's own, an SD card or a USB drive | "Storage not available" for a chosen folder's storage that is not there. Not what the app keeps itself, which is "App data" |
| App data | What the app keeps on the device, apart from recordings: its cache, and what a backup holds | The Settings heading over Clear cache, Export backup and Import backup. Not "Storage" |
| Recording options | The page of the choices about how recordings are kept and saved: Keep recordings, Save recordings to, Recording limit, Recording format, Converted format, Bitrate | Opened from Settings' Recording group |
| Recording limit | The longest one recording runs before it stops by itself, keeping its file: 6, 12, 24 or 48 hours, or No limit | Counts recorded audio, not pauses. "Recording stopped after 6 hours." when it is reached |
| Sleep timer | Stops playback and recording after a set time, or at a time of day | Its sheet sets it "After" a length or "At a time", and "Turn off" turns it off |
| Alarm | Plays a station at a time the user sets, once or on chosen days | "Set alarm" on a station, "Add alarm" and "Edit alarm" for its time. Not "wake-up", "timer" or "schedule" |
| Snooze | To stop a ringing alarm for some minutes, after which it rings again; also how long that is | "Snoozed until 07:10" |
| Snooze limit | How many times one ring can be snoozed: once, 3 or 5 times, or No limit | Not "maximum snoozes" |
| Alarm defaults | The page of what a new alarm starts with: Snooze, Snooze limit, Volume rises over, Play for, Vibrate | Opened from Settings' Alarms group |
| Cast options | The page of how a station is sent to the device cast to: Play through this device, Audio format, Bitrate | Opened from Settings' Cast group |
| Alarm sound | The device's own alarm sound, which rings when the station cannot | "this device's alarm sound" |
| Theme | One of the nine colour sets | The Appearance heading is "Colour" |
| Wallpaper colours | The device's own colours, from its wallpaper, used instead of a theme (Android 12 and later) | A switch over the themes: "Use your device's colours instead" |
| Mode | System, Light or Dark | |
| Pure black | Black backgrounds in dark mode | |
| Backup | The JSON file made by Export backup | |
| Cache | Saved station lists, search results and logos | "Clear cache" |
| Exit | Stops everything and closes the app | Not "Quit" |
| Select | To mark items of a list, to act on them together: "Select", "Select all", "3 selected", "Close selection"; a tap on a selected item reads "Deselect" | Not "Choose" or "Check" |
| Delete history | Deleting listening history, tracks and recordings, chosen in one window, from History or Settings | Not "Clear history". "Delete forever?" asks first. What the app deletes is "deleted"; Clear cache and Clear filter keep their names |
