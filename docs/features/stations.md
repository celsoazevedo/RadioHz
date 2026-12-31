# Stations

The first tab. Finds and plays stations. Data rules (freshness, paging, search timing) are in [data.md](../data.md).

## What it shows

Home page, from the top:

1. Page title "Stations" with the three-dot menu.
2. Search bar, "Search stations", with Clear search, while it has text, and a filter button at its end: the app's one search bar, as on Settings › Country ([design-system.md](../design-system.md#controls)).
3. **Genres:** a header with an arrow, then one row of shortcuts, one per genre in the order of [Genres](#genres), which scrolls sideways. Each opens that genre's list in full. The header opens the Genres page.
4. **Countries:** a header with an arrow, then one row of shortcuts, each a country's flag and name, which scrolls sideways ([Countries](#countries)). Each opens that country's "Popular in" list in full. The header opens the Countries page.
5. Sections, each with a header and an arrow: "Popular in <country>", "Popular worldwide", "Popular in <language>" ([Popular in a language](#popular-in-a-language)), "Most voted" ([Most voted](#most-voted)), "New stations" ([New stations](#new-stations)), then, while the user has added stations, "Your stations" ([Your stations](#your-stations)). A home section shows up to 8 stations, in one group of rounded items under its header, which stands in line with the rows' text ([design-system.md](../design-system.md#groups)); its full list opens from the header.

The title and the search bar stay at the top; the genres, the countries and the sections scroll below them, clipped at the search bar's lower edge, never drawn behind it, the title or the status bar. When neither the settings nor the phone give a country ([Country](#country)), the countries start with the one with the most stations, and there is no "Popular in <country>" section.

A row of shortcuts is the shared rectangle row ([design-system.md](../design-system.md#controls)): tonal rectangles 44 dp tall with 12 dp corners, 8 dp apart, starting and ending in line with the groups' items. Its rectangles all look the same: none is highlighted, the device's country neither. When they do not all fit, the last one in view is always cut by the window's edge, so that the row is seen to go on: at least 24 dp of it shows and at least 24 dp of it lies beyond the edge, at any window width and text size. Where that would not be so, each rectangle is drawn the same few pixels wider, as many as it takes, the fewest. When they all fit, as on a wide window, they all show whole, and nothing follows. Right to left, the row runs from the right and the rectangle cut is at the left edge. There is no fading edge.

A full list, opened from a shortcut, a section header, or the Genres or Countries page, is a page of its own: its title ("Popular in Portugal", "Popular worldwide", "Popular in Portuguese", "Most voted", "New stations", "Jazz", "Your stations") with Back, then its stations, in one group, as the search results are.

### Search results

While a search is due, its results take the place of the genres, the countries and the sections, under the search bar. A search is due once there are 3 or more characters of searched text, or a country, language or genre is set ([data.md](../data.md#search)); with a filter set, shorter text still narrows the search. Text with fewer than 3 characters and no filter is not a search, so the home page shows again, as it does when the text is cleared. Text is searched once it has been left for half a second; an emptied bar, by Clear search or by hand, is searched at once, since nothing more is being typed: the home page shows at once, or with a filter set the search for the filters alone.

A search by name finds the stations whose names hold every word searched, in the order typed, with anything between, ignoring case and accents: "BBC Scotland" finds "BBC Radio Scotland", but not "Scotland BBC" ([data.md](../data.md#search)).

Over the results, each filter that is set shows as a chip naming it ("Portugal", "Portuguese", "Jazz"); tapping the chip clears that filter. Under the chips, or alone with no filter set, is the sort button, the same as Favourites' ([favourites.md](favourites.md#what-it-shows)), showing the order of the results: Popular (the most played first, the default) or Name (A to Z). It opens a menu of the two, the current one ticked; a choice applies at once, as another search, and the menu closes. The chips and the sort button stay as they are while the results load, arrive or fail under them. They scroll away with the results, going first as the results scroll down and coming back once the results are back at their first row, so at large text sizes they leave the results room.

The sort shows only with results, so it is never set apart from a search. It stays for the next search, also once the bar is emptied by hand and the home page shows, until Back or the Stations tab clears the search ([Back with a search showing](#back-with-a-search-showing)), which takes it back to Popular.

Each search opens at its first row, even when it shows at once from a saved copy.

A search by name with no filter also finds the saved stations on the phone, those the user added and copies from the Icecast directory, whose names hold the words searched, in the same way. They come first, sorted by name, then radio-browser's results; a station is shown once, even when radio-browser has it too or it plays from the same stream address. While the Icecast directory is on ([settings-and-menu.md](settings-and-menu.md#settings--sources)), the streams of its list whose names have words that start with the words searched follow, once radio-browser's results have all arrived, each labelled "Icecast" as a copy is; one that plays from the stream address of a station shown is left out. Playing one, or adding it to the favourites, saves it as an Icecast copy ([data.md](../data.md#the-icecast-directory)). A search with a filter shows radio-browser's results alone, since neither a saved station nor the Icecast directory has a country, language or genre. The saved stations show also while radio-browser cannot be reached, with "Could not update", and so do the Icecast directory's streams, after them, while radio-browser's first results for the search cannot be fetched; when radio-browser answers, as after Retry, its results take the places of those streams, which follow its last page again ([data.md](../data.md#search)).

### Filters

The filter button opens the filters in a sheet over the page:

- Country, Language and Genre, each with what it is set to, "Any" when it is not. Each opens a page of the sheet with Any, then its choices, the current one checked; choosing one sets it at once and returns to the filters, as the page's back button does.
- A close button. Back and a tap outside the sheet close it too.

The sort is not in the filters: it is over the results ([Search results](#search-results)).

The Country and Language pages have the app's one search bar under their title, "Search countries" and "Search languages", as Settings › Country has ([design-system.md](../design-system.md#controls)); it stays while the choices scroll under it. With the bar empty they show Any, then under the heading "Suggested" one choice offered first, then under a heading the whole list:

| Page | Suggested, with the line under it | The list, under its heading |
|---|---|---|
| Country | The Stations page's country ([Country](#country)), "Your country"; none when there is no country | "All countries": every country, by name |
| Language | The language the app is shown in, as [Popular in a language](#popular-in-a-language) finds it, "Your language"; none when radio-browser's languages do not have it | "Most stations first": radio-browser's languages, most stations first |

With no suggestion, the list follows Any with no headings. The suggestion is a choice like those of the list, which holds it too: either chooses it, and both are checked while it is the filter. Text in the bar keeps only the choices whose names hold it, ignoring case and accents ("reu" finds "Réunion"), at once as it is typed, from the list's top; Any, the suggestion and the headings step aside while there is text. With none: "No country has that name" or "No language has that name". The languages' list states show under the bar, which stays. These two pages take the sheet's whole height, however few their choices, so that the keyboard rising takes room from the choices and moves nothing else. Genre, ten choices that fit on a screen, has no bar and keeps the height of its choices.

On a page of choices, Back returns to the filters, as the page's back button does; on the filters, it closes the sheet. Escape does as Back, once, when it is let go: a held Escape goes up one level. The filters scroll when the window is too short for them, as on a phone held sideways at large text sizes. The sheet, centred and at most 640 dp wide as Material makes it, is narrower than the window by the navigation bar or the camera's cut-out at its sides, the wider of the two on both, so that on a phone held sideways at a larger display size it lies under neither.

The countries come from the phone, named in the phone's language and sorted by that name. The languages come from radio-browser, most stations first, named from their code in the phone's language; they are read with the home page, for [Popular in a language](#popular-in-a-language), and while their page of the filters is open, so opening the filters alone requests nothing more.

The text in the search bar, the text searched for, the filters with the sort and the open page of the filters are kept in the page's saved state, and the text typed on the Country or Language page in the sheet's own, so that it comes back after a rotation with the choices it keeps. When Android ends the app in the background, the page comes back as it was and searches the same text with the same filters. Back that clears a search ([Back with a search showing](#back-with-a-search-showing)) clears them there too. The home page, a full list and the results come back at the place they were scrolled to, after a rotation too, whatever the number of columns then.

### Station row

| Part | Content |
|---|---|
| Logo | The stored logo, or the radio icon on a colour ([design-system.md](../design-system.md#station-logos)) |
| Name | The station name |
| Place and tags | The place, then two tags, joined by " · ". The place is the station's state if it has one, otherwise its country, named in the phone's language. Exact rules in [data.md](../data.md#untidy-data). In the search results only, a saved station's line starts with a small label of where it came from, "Your station" or "Icecast", in the outline of the format labels, and so does an entry of the Icecast directory's, "Icecast"; in every other list a saved station has no label, as radio-browser's stations have none ([data.md](../data.md#sources)) |
| Labels | Format (for example "AAC") and bitrate (for example "128 kbps") as two small labels. Each is hidden when unknown ([data.md](../data.md#untidy-data)) |
| Heart | Filled when the station is a favourite, outlined when not. It shows once the favourites have been read; if reading them fails, it stays hidden, and the rest of the row is as usual. Its room is kept while it is hidden, so that nothing in the row moves when it shows |

**The playing station** is marked in every station row on the page, in the home sections, the full lists and the search results, as Favourites' list marks it ([favourites.md](favourites.md#what-it-shows)), by the same row: its second line reads "Playing now", with the playing icon, and its row is highlighted in its group in the playing colour (`primaryContainer`), its text, icons and heart in the highlight's own colour. The format and bitrate labels stay, their text and outline in that colour too. A station shown in more than one section is marked in each. Which station is playing follows the same rule as in Favourites: the station the player has loaded while the user expects sound from it, connecting, playing, waiting for the network or reconnecting, but not paused or in error, and never a saved recording of it ([design-system.md](../design-system.md#the-playing-station)). The playing icon moves while the sound plays, the loading ring takes its place while the station connects, waits for the network or reconnects, and a still icon says the sound has stopped.

**The row's menu.** Every station row on the page, in the home sections, the full lists and the search results, the Icecast directory's entries included, has a press-and-hold menu, as a favourite has: Play, Edit station, Set alarm, and Add to favourites or Remove from favourites ([Actions](#actions)). A tap still plays. History's rows have no such menu: there, press and hold selects ([history.md](history.md#selecting)).

### Genres

A short built-in list of genres, each one exact, lower-case radio-browser tag ([data.md](../data.md#reference-lists)). radio-browser's raw top tags are not used, since they are mostly places. The genres were chosen from radio-browser's counts of tags on working stations (`/json/tags?hidebroken=true&order=stationcount&reverse=true`): the largest tags that name a style of music or programme, leaving out places, languages, decades and vague tags such as `music`, `hits` and `radio`. Each has hundreds of stations.

| Genre | Tag | Stations with the tag |
|---|---|---|
| Pop | `pop` | 5,308 |
| Rock | `rock` | 2,832 |
| News | `news` | 2,794 |
| Talk | `talk` | 1,702 |
| Dance | `dance` | 1,480 |
| Oldies | `oldies` | 1,276 |
| Classical | `classical` | 1,185 |
| Jazz | `jazz` | 1,140 |
| Electronic | `electronic` | 957 |
| Country music | `country` | 809 |

- The home page's genres, the Genres page and the genre filter show them in this order, by number of stations.
- No genre has a home section: each opens from its shortcut or the Genres page, so the home page asks for five station lists at most, the countries and the languages.
- The genre's name is translated; its tag is sent as it is. "Country music" is named so that it is not taken for the country filter.
- **The Genres page**, from the Genres header: its title "Genres" with Back, then every genre, in this order, in one group, in two columns on a wide window ([Window sizes](#window-sizes)); each row opens its genre's list in full.

### Countries

The home page's row of countries holds, in this order:

1. The country of the Stations page ([Country](#country)), Automatic or chosen; none when there is none.
2. The 12 other countries with the most stations, most first, from radio-browser's list of countries with their station counts ([data.md](../data.md#reference-lists)), leaving out a code the device cannot name. The 12th has over a thousand stations, so no country with few stations comes in, and no threshold is needed.

Each is its flag, the two regional indicator symbols of its code, which the device's emoji font draws as the flag, and its name in the device's language. All look the same: the device's country is first, and not marked otherwise. The list of countries is stored and fresh for 7 days, as the languages are, and read, kept fresh and fetched as a home section is ([data.md](../data.md#refreshing)); while it is loading, failing or found empty, the row shows the list's states ([States](#states)). Found empty, the row holds the device's country alone.

**The Countries page**, from the Countries header: its title "Countries" with Back, the app's search bar, "Search countries", then every country the device knows, each with its flag, named in the device's language and sorted by that name, as Settings › Country lists them ([settings-and-menu.md](settings-and-menu.md#settings--country)), in one group, in two columns on a wide window ([Window sizes](#window-sizes)), where Settings' choices stay in one. Text in the bar keeps only the countries whose names hold it, ignoring case and accents, at once as it is typed; with none, "No country has that name". Each row opens its country's "Popular in" list in full. The list comes from the device, so it has no loading or network states, and opening the page requests nothing.

### Popular in a language

The stations most clicked in the language the app is shown in, from every country: Portuguese for an app shown in Portuguese, whether the stations are from Portugal, Brazil or elsewhere. The language is found in radio-browser's list of languages, the one the language filter shows ([data.md](../data.md#reference-lists)), by its ISO 639 code, with Norwegian and Filipino matched to the entries radio-browser has for them, Norwegian as a whole and Tagalog; the request names it as radio-browser does, "portuguese". The title names it in the app's language, as that language writes it within a sentence: "Popular in Portuguese" in English, and the translation's own word order and capitals ("portugais" in French). English is one of radio-browser's languages, so an app shown in English has "Popular in English".

The section is not shown while radio-browser has no language with that code, nor while the languages are loading, found empty or cannot be loaded with none saved; it comes once they arrive, as the country section does ([Motion](#motion)). The home page reads the languages, and keeps them fresh, as it reads and keeps the countries. With the app shown in another language, as after Settings › Language, the section follows it. Otherwise it is a station list like "Popular worldwide": up to 8, its full list paged, cached, kept fresh and refreshed by the same rules ([data.md](../data.md#requests)).

### Most voted

The stations with the most votes from radio-browser's users, from every country. Votes are easy to inflate, so this list is "Most voted" and never "Popular", which is by clicks ([data.md](../data.md#behaviour)). It is a station list like "Popular worldwide": up to 8 in the section, its full list paged, cached, kept fresh and refreshed by the same rules.

### New stations

The stations radio-browser has added or changed last, newest first, from every country: radio-browser keeps no time a station was added, only the time it was last changed, which for a station just added is when it was added. So a station whose details were changed lately comes among them too. The section shows up to 8, and its header opens the full list, paged as the others are. It is a station list like "Popular worldwide": cached, kept fresh and refreshed by the same rules ([data.md](../data.md#requests)).

### Your stations

The stations the user added ([settings-and-menu.md](settings-and-menu.md#add-a-station)), and only those: never a station from Radio Browser or a copy from the Icecast directory, whether or not the user edited it ([data.md](../data.md#sources)). The section is the home page's last, after "New stations", made as the others are: the header "Your stations", the words of Settings › Sources' group, with its arrow, then up to 8 of the stations, by name in the app's language, as Sources lists them, in one group of the same station rows: a tap plays, the heart adds or removes the favourite, and press and hold opens the row's menu, whose Edit station opens the station's own form ([Actions](#actions)). As in every list but the search results, a row has no label of where the station came from ([Station row](#station-row)).

The section shows only while the user has added at least one station: with none, there is no section, no header and no empty state. The stations are read from the phone alone, with the home page, never from the network, so the section shows offline as it does online, and has no list states: no loading indicator, no "Could not update" and no Retry. A read that fails leaves the section out, as having none does, and the rest of the home page shows; Settings › Sources says the stations could not be read ([settings-and-menu.md](settings-and-menu.md#settings--sources)). A station added, edited or deleted, from the form or Settings › Sources, shows in the section at once.

**The Your stations page**, from the section's header: its title "Your stations" with Back, then every station the user added, in the same order, in one group, as a full list shows its stations, in two columns on a wide window ([Window sizes](#window-sizes)). It is read from the phone in one list, as Settings › Sources reads it, never paged from the network, and follows a station added, edited or deleted at once. Its states are those of a read from the phone: none left, as after the last is deleted from Settings › Sources, "No stations found"; a read that fails, "Could not read your stations" with Retry, which reads them again.

The search finds the stations the user added too ([Search results](#search-results)).

### Country

By default (Automatic), taken from the SIM or network, then the phone's region. A country can be chosen in Settings ([settings.md](../settings.md)), not here. The first section and the first of the countries follow it. No location permission is used.

## Actions

| Action | Result |
|---|---|
| Tap a station row | Starts playback; the mini player appears (on windows with the Now playing pane, the pane shows the station). It does not open Now playing. The search bar gives up its focus, so the keyboard goes down and the mini player shows; the text and the results stay as they are. With a keyboard the focus stays on the row. If something is recording, asks first ([playback.md](../playback.md#ending-a-recording)) |
| Tap the heart | Adds the station to favourites, with "<Station> added to favourites" and Undo; on a favourite, asks first, then removes it, with "<Station> removed from favourites" and Undo, which puts it back in its place. As on every page ([favourites.md](favourites.md#adding-and-removing)). If the change cannot be saved, a snackbar says so |
| Press and hold a station row, or right-click | Opens its menu where it was pressed, as a favourite's opens ([favourites.md](favourites.md#actions)): Play, Edit station, Set alarm, then Add to favourites, or Remove from favourites in a section of its own in the error colour, by whether the station is a favourite. Neither of the two while the favourites are not read, as the heart is hidden then. On every row that shows a station: the home sections', the full lists' and the search results', the Icecast directory's entries included. Opening it plays nothing |
| The keyboard's menu key, or Shift+F10, on a station row; holding Enter | Opens the same menu, at the start of the row, under it |
| Menu › Play | Plays the station, as a tap does |
| Menu › Edit station | Opens the page that edits the station, as Now playing's Menu › Edit station does: the form of a station the user added, or the Edit station page of one from radio-browser or the Icecast directory ([player.md](player.md#actions)). An entry of the Icecast directory is first copied into the stations, as when it is played or added to the favourites ([data.md](../data.md#copies)). Its icon is `ic_edit` |
| Menu › Set alarm | Asks for the time of an alarm with the station, on the page of alarms ([alarms.md](alarms.md#add-alarm-and-set-alarm)). Not there while Alarms is off in Settings. An entry of the Icecast directory is first copied into the stations, as for Edit station. Its icon is `ic_alarm` |
| Menu › Add to favourites, Menu › Remove from favourites | Does what the heart does, through the same favourite actions: adds the station, with Undo; on a favourite, asks first, then removes it, with Undo. Their icons are `ic_favorite`, the heart's, and `ic_heart_broken`, as Favourites' menu has it |
| Type in the search bar | Searches by name after half a second without typing, from 3 characters. Emptied by hand, the bar is searched at once, as Clear search does |
| Clear search | Shows at the end of the search bar while it has text. Empties the bar, which keeps its focus, so the keyboard stays up for the next search; with a keyboard, the focus goes back to the bar. The page shows at once what it shows with the bar empty: the home page, or with a filter set, the search for the filters alone |
| Search key on the keyboard | Searches for the text at once. The search bar gives up its focus, so the keyboard goes down and stays down until the bar is tapped again |
| Set a filter | Searches with the filters, with or without text: a country, language or genre alone is enough, for example jazz in Portugal |
| Tap a filter's chip over the results | Clears that filter |
| Sort button over the results | Opens the menu of sorts, Popular and Name; a choice orders the results by it at once |
| Type in the search bar of the Country or Language page of the filters | Keeps only the choices whose names hold the text, at once ([Filters](#filters)) |
| Filter button | Opens the filters ([Filters](#filters)). The search bar gives up its focus first, so the keyboard goes down and stays down when the filters close. Opened with a keyboard, the filters give the focus back to the filter button when they close |
| Tap a genre or a country | Opens its list in full: the genre's, or the country's "Popular in" |
| Tap the Genres or Countries header | Opens the Genres page or the Countries page |
| Tap a row on the Genres or Countries page | Opens its list in full |
| Tap a section header | Opens the section's full, paged list |
| Back on a full list, the Genres page, the Countries page or the Your stations page | Returns to the page under it: the Stations page, or the Genres or Countries page it was opened from |
| Back with a search showing | Clears the search and shows the page as it opens ([Back with a search showing](#back-with-a-search-showing)); the next Back leaves the app |
| Tap the Stations tab while this page shows | Takes the page back to its top ([frame-and-navigation.md](frame-and-navigation.md#actions)). The search bar lets go of its focus, so the keyboard goes down; with a keyboard the focus stays on the tab. A search showing, text in the bar or a filter set, is cleared as Back clears it, the sort with it: results give way to the home page from its top, as after Back, and a home page under text too short for a search stays and scrolls to its top. With no search, the home page scrolls to its top. The rows of shortcuts keep their place |
| Three-dot button | Opens the app menu ([frame-and-navigation.md](frame-and-navigation.md)) |
| Menu › Add a station › Search the directory | From any page, opens Stations, as its tab does, with the search bar focused and the keyboard up; the text already in the bar stays ([settings-and-menu.md](settings-and-menu.md#add-a-station)) |
| Retry | Fetches the list again (at most once every 30 seconds per list). A section's Retry fetches its list again; a full list's and the search results' Retry is the paged list's own, which fetches again what failed |

A full list and search results use the same station rows, loaded a page at a time as the user scrolls, each list one group. Each row's corners come from its place in the group, from its index and the list's size alone (`GroupPlace.inColumns`), so that no row reads another. A page added does not move the rows on screen, and a row not loaded yet holds its place as an empty item of the group, of a row's height (a row with a one-line name, its place and tags and its labels, at the current text size), which screen readers pass over. Every row is at least that tall, its lines centred in that room when it has no place and tags or no labels, so that a row loading in its place moves nothing.

The page requests nothing the data rules would not ([data.md](../data.md#refreshing)): the stations the user added are read from the phone alone, and requested from no one ([Your stations](#your-stations)); a home section, and the list of countries, is read while the page shows no search, with the app shown, under another page too, and its list is fetched only when the saved copy is missing or old, as it is first read, each time Stations shows again, and when the phone comes back online while Stations shows; a full list is read only once it is opened; a search only once it is due.

### Back with a search showing

A search shows while the search bar has text, even fewer than 3 characters, or a country, language or genre is set: what the page shows then is not what it opens with. Back, from the back button, the back gesture or Escape, then:

- clears the text in the bar, the text searched for, the filters and the sort, and lets go of the bar's focus. With a keyboard the focus stays where it is, as a search field's Escape leaves it: let go, Android would give it back to the bar, and the phone's keyboard would rise again. For the same reason, a focus on what the cleared search takes away (a result, a filter's chip, the sort button, the home page under text too short for a search, Clear search) goes to the filter button, the last of the bar's controls;
- shows the page as it opens: the genres, the countries and the sections, from the top, with each row of shortcuts at its start. The results go at once, as when the text is cleared; a home page that showed under text too short for a search is replaced by the page from its top ([Motion](#motion)).

The next Back leaves the app, as it does with no search ([frame-and-navigation.md](frame-and-navigation.md#actions)). The sort shows only over results, so it holds no Back of its own: with the bar emptied by hand and no filter set, Back leaves the app, as with no search.

- With the keyboard up, the first Back closes it and nothing else, as Android's own does everywhere; the next Back clears the search, also while the keyboard is still going down, which takes a few hundred milliseconds. Escape does the same.
- The back gesture clears the search when it is let go. While it is held the page stays as it is: nothing is left, so nothing is previewed, and Android shows only its back arrow. Taken back, the gesture leaves the search as it was.
- With the filters open, Back is theirs ([Filters](#filters)); with a menu open, the menu's: the gesture over it closes the menu alone, and the search stays.
- Back from a page over Stations, as a full list, or from another tab returns to Stations with its search as it was; the next Back clears it. So does a Back pressed while that page is still coming in, Stations under it, even in the same instant as the tap that opens it: once another page is opened, Back is that page's.

## States

Each section, full list and search result, and the row of countries, has these states:

| State | Shows |
|---|---|
| Loading | A loading indicator, when nothing is saved yet. A home section keeps under its header the room its stations take when as many arrive as a section shows, the indicator at the top of it ([Motion](#motion)) |
| Empty | "No stations found", for example a search with no results. Under an empty search: "Cannot find it? Add it from the menu.", text pointing to the app menu's Add a station ([settings-and-menu.md](settings-and-menu.md#add-a-station)), not a button |
| Showing saved data | The saved list. If a refresh failed, a quiet "Could not update" state with Retry; the list stays. In a full list and the search results, if the next page could not be fetched, the list ends with "Could not load more" and Retry, which fetches it again (at most once every 30 seconds per list); not while "Could not update" shows, as no next page is fetched then ([data.md](../data.md#paging)) |
| Error | When nothing is saved and the fetch failed: "Could not load stations" and Retry |

Being offline shows saved lists as they are.

The row of countries shows its loading indicator, in a room at least as tall as a row, "No countries found" when empty with no country of its own (otherwise the device's country alone, [Countries](#countries)), "Could not load countries" with Retry on error, and "Could not update" with Retry over the row after a failed refresh. Its Retry is labelled "Retry Countries". The genres are the app's own, so their row has no states.

The language list in the filters has the same four states, with Retry: "No languages found" when empty, "Could not load languages" on error. The country list comes from the phone and is always there.

## Motion

Each change on the page keeps the [motion rules](../design-system.md#motion). `StationsMotionTest` walks each one at xhdpi, at 420 dpi and with text at 200%, and again with animations removed.

| Change | Transition | Spec | What stays still |
|---|---|---|---|
| The home page read (its loading indicator to the genres, the countries and the sections) | In place, by fade-through; the indicator goes at once | `FadeThroughContent` | The title and the search bar |
| The countries arriving, with nothing saved | The row's loading indicator goes at once and the countries fade in in its room, which closes steadily to the height of a row, the sections below moving up after it. Found empty or failing, the message replaces the indicator in place, its room following | The list states' `FadeThroughContent`; `spatial()` for what moves | Everything above the countries |
| The countries led by another country, as when the device's country is found, goes or is chosen | The row is replaced in place, by fade-through, at its start | `FadeThroughContent` | Everything else |
| "Could not update" over the countries, and its going | It opens its room over the row, which moves down with its edge; it closes it as it goes | `expand`, `collapse` (the list states') | Everything above it |
| A search becoming due, and the home page coming back once it is cleared | The results replace the home page in place, by fade-through. Going back, the results go at once, since the paged list no longer holds them once no search is due, and the home page fades in. An emptied bar shows the home page at once, with no wait | `FadeThroughContent` | The title and the search bar |
| Clear search coming with the first character typed, and going as the bar empties | It cross-fades in the room it keeps at the end of the bar, before the filter button, while the bar is empty, so that neither the bar's text nor the filter button moves | `CrossfadeContent` (`SearchBar`'s Clear search) | Everything else |
| Back clearing a search | With results showing, they go at once and the home page fades in from its top, as when the text is cleared. With text too short for a search over the home page, the home page fades through to the page from its top. Clear search fades out as the bar empties | `FadeThroughContent`; `CrossfadeContent` for Clear search | The title and the search bar |
| The Stations tab tapped while the page shows | With results showing, as Back clearing a search. Otherwise the home page scrolls to its top, as every list taken back to its top does ([design-system.md](../design-system.md#the-changes)); with text too short for a search, Clear search fades out as the bar empties | `Motion.scrollToTop`; `FadeThroughContent` and `CrossfadeContent` as for Back | The title and the search bar |
| A home section loading, with nothing saved | It keeps the room its stations take when as many arrive as a section shows: 8 station rows, laid out as the section lays them out (in two columns on a wide window), each line as tall as a station row with a one-line name in its group's item, with the gaps between the items, laid out and never drawn ([StationRowPlaceholder](../design-system.md#rows-and-tiles)). Its loading indicator is at the top of that room. Screen readers pass over the room, as over a row not loaded yet, and read the indicator as "Loading" | The list states' room for the loading state (`ListStateContent`'s `loadingRoom`) | - |
| A home section arriving with as many stations as it shows, in any order | Its stations fade in in the room it kept, the indicator going at once: nothing on the page moves | `fadeInAfterMove()` (`animateItem`) | Everything |
| A home section arriving with fewer stations, found empty, or failing | Its stations, "No stations found", or "Could not load stations" with Retry show in place, and its room closes steadily, the sections below moving up after it. It closes upward, under what shows, so what moves never crosses it | The list states' `FadeThroughContent`; `spatial()` for what moves, `fadeInAfterMove()` for the stations (`animateItem`) | Everything above the section's lower edge |
| A home section's stations taller than its room, as with a name of two lines | What is below moves down first, steadily, to make room; the stations fade in only once it has moved, so that nothing crosses them while they show | `spatial()`, then `fadeInAfterMove()` (`animateItem`) | Everything above the section's lower edge |
| Retry on a failed home section | It goes back to loading and its room opens again to the whole room it keeps while loading, the sections below moving down once, steadily, as the error fades out above them; the stations then arrive in it as above, moving nothing. If the list fails again, the room closes again | The list states' `FadeThroughContent`; `spatial()` | Everything above the section's lower edge |
| The country section coming or going, as a country is found or none is; likewise the language section, as the languages arrive or the app's language changes, and Your stations, as the user's first station is added or their last deleted | Coming: the sections below move down to make its room, then it fades in. Going: it is gone at once, then the sections below move up into its place. The countries are replaced in place, as above | `spatial()`, `fadeInAfterMove()` (`animateItem`) | The title, the search bar and the genres |
| A row of shortcuts scrolled sideways | It follows the finger, as Compose's scrolling does; nothing else moves | None | Everything else |
| "Could not update" over a home section, and its going | It takes its room at once over the section's stations, which move down to make it, and fades in once they have moved; it goes at once with its room, and they move up into it | `comeAfterMove`, `goAtOnce` (`ListStateContent`'s `itemsBelow`); `spatial()` for the stations | Everything above it |
| The results or a full list: loading, stations, empty, error | In place, by fade-through, the loading indicator going at once; "Could not update" opens its room over the stations | The list states (`ListStateContent`) | The title, the search bar, the filters' chips and the sort button |
| "Could not load more" at the end of the results or a full list, and its going | It opens its room under the last stations, across every column; it goes at once with its item as Retry starts, and comes again, opening, if the page fails again | `expand` (`CouldNotLoadMore`) | The stations above it |
| Another search's results, from more text or another sort | The stations change in place, as new rows do; the list opens at its first row | None | The title, the search bar, the chips and the sort button |
| A filter set or cleared while the results show | The chips fade through as a whole, their room following smoothly | `FadeThroughContent` with `spatial()` | The title and the search bar |
| A sort chosen from the sort button's menu | The menu goes as Material's does; the button's name changes at once, in place, as Favourites' does; the results change as another search's | Material's; none for the name | The title, the search bar and the chips |
| A station the user added, renamed or deleted, in Your stations on the home page or on its page | One added comes in its place by name: the rows after it move steadily to make room, then it fades in, as a home section's stations arrive. One renamed moves steadily to its new place, the rows between moving with it. One deleted goes at once, and the rows after it move up into its place | `spatial()`, `fadeInAfterMove()` (`animateItem`) | Everything above the first row that moves |
| The favourites read after the rows show | Each heart comes into the room kept for it, by a cross-fade | `CrossfadeContent` | Everything else |
| The heart tapped, or Remove chosen in the question it asks | It cross-fades in place, at once | `CrossfadeContent` | Everything else |
| The playing marker coming, going or moving to another station | "Playing now" and the second line fade through in place, the row's highlight coming or going at once, as in Favourites | `FadeThroughContent` (`StationRow`) | Everything else; in one column, what is below a row whose second line had two lines moves with its height |
| The playing station's sound playing, or the station loading | The playing icon's bars rise and fall in place; while it loads, the loading ring turns in their place, the two cross-fading; still with animations removed | `Motion.equaliser()`, `CrossfadeContent` (`PlayingIcon`) | Everything else |
| A row's menu, the question before a removal, the snackbar | Material's own defaults; the menu opens where the row was pressed, with Material's own motion | Material's | - |
| A row not loaded yet loading in its place | Nothing moves: the row is as tall as the space it held | None | Everything |
| A page of rows arriving, while scrolling or not | [Not animated](../design-system.md#what-is-not-animated-and-why) | None | The rows on screen |
| A page of the filters replacing another | At once, the sheet taking its new height in one step | None | - |
| A choice chosen in the filters | Material's radio button's own motion | `Motion.scheme` | The rest of the sheet |
| Text typed on the Country or Language page of the filters | One search's choices replace another's at once, from their top; the choices and "No country has that name" or "No language has that name" replace one another in place, by fade-through, as on Settings › Country | `FadeThroughContent` (`NameMatches`) | The sheet's header and the search bar |
| The keyboard rising or going down over the Country or Language page | The sheet keeps its whole height; the choices' room shortens or lengthens at its bottom edge, as the keyboard's inset moves | None | The sheet, its header and the search bar |

On the home page, as the sections arrive, fail and change, nothing that comes is crossed by what moves: what goes is gone at once, what stays moves steadily to its place, and only then does what comes fade in ([motion rules](../design-system.md#motion)).

The playing marker moves as in Favourites ([favourites.md](favourites.md#motion)): "Playing now" and the second line fade through in place, in the whole width of the row's lines, and the highlight comes or goes at once. In one column a second line of two lines gives its room up as "Playing now" replaces it, steadily, as in Favourites; in two columns a row beside another keeps that room, so that it stays as tall as the row beside it and nothing in the line moves (`StationsMotionTest`).

## Window sizes

- Compact: one column.
- Every width: the rows of genres and countries are one line of shortcuts; a wider window shows more of them, and the last in view is cut by the edge as [What it shows](#what-it-shows) says.
- On a wide window, from 648 dp at the default text size: station rows in two columns, filled row by row, in the sections, the full lists and the search results, and the rows of the Genres and Countries pages the same way, a search's too, each column a group of its own: a row's corners come from its place in its column, and the two rows of a line are as tall as each other, the taller one's lines setting the height of both and the shorter one's centred in it, so that no gap opens under a row shorter than its neighbour. A row not loaded yet beside a loaded one is as tall as that row. A playing row beside another keeps the room of its place and tags, which its neighbour keeps too, so that the two stay as tall as each other while "Playing now" shows. (Favourites, whose rows move, makes every row in two columns as tall as a row can be instead: [favourites.md](favourites.md#what-it-shows).)
- One column where two would be too narrow for the rows at the user's text size, as on a tablet 600 dp wide, and at 200% under 840 dp, so that names keep their words whole ([design-system.md](../design-system.md#adaptive-layout)).

## Accessibility

- A station row reads as one item: name, the label of a saved station's source, place and tags, format and bitrate. Its tap is named "Play", so TalkBack says "Double-tap to play".
- Its menu is reachable by TalkBack's actions, labelled "Open menu", as a favourite's is, and by right-click and the keyboard. It opens at the start of the row when TalkBack or the keyboard opens it. TalkBack reads its items in order: Play, Edit station, Set alarm, and Add to favourites or Remove from favourites.
- The playing station's row reads "Playing now" in place of its place and tags ("Harbour Jazz, Playing now, MP3, 128 kbps"), as in Favourites: playing is shown by text, not by colour alone. The playing icon's movement and the loading ring in its place are decorative; with Android's Remove animations setting both are still.
- The heart is a separate button labelled with the station, for example "Add Harbour Jazz to favourites" or "Remove Harbour Jazz from favourites" ([design-system.md](../design-system.md#labels)). Its state is shown by a filled or outlined shape, not by colour alone.
- A home section's Retry shows "Retry" and is labelled with its section, for example "Retry Popular in Portugal" or "Retry Most voted", since several sections can fail at once.
- The search bar reads "Search stations". While it has text, Clear search follows it, a button labelled "Clear search", as on Country's search ([settings-and-menu.md](settings-and-menu.md#settings--country)), then the filter button, labelled "Filters". Right to left the bar is mirrored, Clear search still between the text and the filter button. At large text sizes the two buttons keep their size and the bar's text scrolls within what is left.
- With a keyboard, Tab goes from the bar to Clear search, then to the filter button. Enter on Clear search empties the bar and puts the focus back in it. Escape does as Back ([Back with a search showing](#back-with-a-search-showing)): in the bar, it clears the search and the focus stays there; on a result, it goes to the filter button.
- Each shortcut reads as a button named by its genre or country alone, "Jazz", "Portugal", with no checked or selected state; a flag is a picture only. Each row of shortcuts is a group that screen readers and the keyboard go through in order, after its header and before what follows; Tab scrolls the row to a shortcut out of view. The Genres and Countries headers are headings, and their tap says what it does, "Show all genres" and "Show all countries", which TalkBack reads after the heading ("double-tap to show all genres").
- The rows of the Genres and Countries pages each read as one item, the genre or the country, whose flag is a picture only; their titles are headings. In two columns screen readers and Tab go across, then down, as in every station list.
- A filter's chip over the results reads the filter and offers "Clear filter" as its action.
- The sheet of filters is named by its page's title, "Filters" or the filter's ("Country"), which screen readers get as the name of the pane.
- In the filters, Country, Language and Genre each say what a tap does, "Change", which TalkBack reads after the filter and what it is set to ("double-tap to change"). Each choice reads as a radio button in one group, with the current one selected; the suggestion reads with its line, "United Kingdom, Your country". The titles of the sheet's pages, and "Suggested" and the list's heading, are headings. The Country and Language pages' search bars read "Search countries" and "Search languages", before the choices. With a keyboard, each page of the sheet takes the focus at its first button (Close or Back) as it opens.
- The sort button over the results reads what it does and the current sort, "Sort: Popular", and whether its menu is open; the menu's sorts read as one group of radio buttons, the current one selected, as Favourites' do.
- Section headers, "Your stations" among them, the Genres and Countries headers, and the title of a full list and of the Your stations page, are headings for TalkBack. Your stations is read last on the home page, after "New stations" and its stations: its header, then each station, with its heart after it.
- At 200% text the shortcuts grow with their text, which stays on one line, and each row stays one shortcut high.
- Rows show a hover state with a mouse.
