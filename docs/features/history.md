# History

The third tab. What the user listened to and the songs heard. The rules for sessions and tracks are in [data.md](../data.md#history). The Recordings tab is in [recordings.md](recordings.md).

The History and Recording switches in Settings decide which of the page's tabs are there ([frame-and-navigation.md](frame-and-navigation.md#what-it-shows)): Listening and Tracks while History is on, Recordings while Recording is on. With Recordings alone the page is titled "Recordings", has no tab row and shows the recordings; with both off the third tab is gone. Everything below holds for the tabs that are there.

## The History frame

1. Page title "History" with a bin button, Delete history ([Delete history](#delete-history)), and the three-dot menu. While a tab is selecting, the selection bar stands in its place ([Selecting](#selecting)).
2. The tabs: Listening, Tracks, Recordings, those the switches leave. The selected tab is underlined and in the accent colour. With one tab there is no tab row.

There is no search on History.

### Changing tab

- The three tabs' contents lie side by side, in the tabs' order. A sideways swipe on the content moves to the next or previous tab, following the finger: let go past the halfway point, or flung, it settles on that tab; otherwise it comes back. Tapping a tab moves there too. While a tab is selecting, a swipe does not change tab; a tap on another tab does, and ends the selection ([Selecting](#selecting)). While the content moves, the underline moves with it between the two tabs, and the selected tab is the one whose content shows most.
- Right to left, the order of the tabs and the direction of the swipe mirror: the next tab is to the left, brought in by a swipe from left to right.
- What moves sideways inside a tab keeps its drags: a drag along the slider of a recording open in Recordings never changes tab, also while the slider is disabled. Nothing else in History moves sideways: Tracks' station chip is one chip, not a row that scrolls, and History's text cannot be selected.
- The system's back gesture from the edge of the screen stays the system's: it leaves the page, as Back does.
- With Android's Remove animations setting on, a tap on a tab changes tab at once; a swipe still works.
- The History tab tapped while this page shows, from the bar or the rail, scrolls the tab shown to its top, and the page stays on that tab: Listening's sessions, Tracks' songs (the station's while the filter is set), or the recordings, which Recordings scrolls itself. A selection stays as it is ([frame-and-navigation.md](frame-and-navigation.md#actions)).
- A tab's content is there only while it is on screen, also while it is swiped into view: a tab not on screen starts none of its work, and neither a screen reader nor the keyboard reaches it.
- The paged lists, Listening's sessions, the songs beside them on expanded windows and Tracks' songs, are read only while their tab is on screen. What the page shows besides is its state ([architecture.md](../architecture.md#screens-and-view-models)), kept current while the History page is on the back stack and the app is shown (and for 5 seconds after the app leaves the screen), whatever tab or page shows, so that a tab coming back shows from its first frame what changed while it was away, never what it showed when it was left nor loading: the station Tracks is filtered to and the session chosen beside Listening, each read again on every write to a table it is read from; and, once the Recordings tab has shown, its list, read again on every write to the recordings or the stations table, with the storage recordings go to, read again only when the list has changed, as every 30 seconds while a recording is made, and as the tab comes to the front, so that what that read finds changed shows just after the tab does ([recordings.md](recordings.md#what-it-shows)). Off screen, nothing is read on a clock.

### What each tab keeps

Each tab keeps what it has while another is shown, after rotation and after Android ends the app in the background: its scroll position, Tracks' station filter, the chosen session on expanded windows, the recording open in Recordings and a dialog it has open.

Each list, Listening, Tracks and a session's songs, keeps the rows the user sees in place when history changes under it. While a list shows its top, a session or song written there comes into view: it opens its room under the day heading, which stays where it is, and the rows below move down steadily to make way ([Motion](#motion)). Scrolled down, however far, the row at the top of the screen stays where it is, as when the session in progress gets a song. A row not loaded yet holds its place as an empty space of a row's height at the current text size, an empty item of its group, which screen readers pass over. Nothing on screen moves that did not change: when rows above those shown load, with the day headings that come with them, or a session or song is written while the row at the top of the screen has not loaded yet, the rows shown stay where they are, also while the user holds the list. While the list flings, it is not held: rows that load can move what is shown by a heading or a row, since holding it would stop the fling.

### Who builds what

History and Recordings share this screen ([architecture.md](../architecture.md#navigation)):

- **History** builds the screen: the page title, the tabs, which tab is chosen, Listening and Tracks, and the layout at every window size, the expanded one included. Under the Recordings tab it calls `RecordingsTab(graph, navigator)` from the Recordings feature, inside its own content area and its insets.
- **Recordings** builds what `RecordingsTab` shows, with its own view model, which lives in the History entry's view model store because the tab is composed inside that entry ([recordings.md](recordings.md)).
- The History entry opens on the tab its key names (`Destination.History(tab, stationId)`), with no slide from the first tab, as when the player's song opens Tracks filtered to its station; on the first tab there when that one is switched off. A tab switched on or off while the page is on the back stack leaves the tab shown in place, if it stays, and otherwise shows the nearest that stays in the tabs' order, Tracks for Recordings and Recordings for Listening or Tracks; each tab keeps its saved state by its name, and the pager's pages are keyed by tab. Choosing another tab is the screen's own saved state, not a new page: Back does not step through tabs, and the entry and its view models stay.
- Asked for again while its page is on the back stack, open or further down, as when the player's song is tapped again after the filter was cleared or another tab chosen, the page shows the tab and the station filter its key names again, at once, as when it opens; the rest it keeps. The navigator tells it (`Navigator.reopened`), since Navigation 3 keeps a page's state for as long as its key is on the back stack ([frame-and-navigation.md](frame-and-navigation.md#actions)).
- Neither feature edits the other's entry file.

## Listening

### What it shows

Listening sessions, newest first, under day headings ("Today", "Yesterday", then dates), each day's sessions one group of rounded items under its heading, which stands in line with the rows' text ([design-system.md](../design-system.md#groups)). Each row:

| Part | Content |
|---|---|
| Logo | The station's logo or the radio icon |
| Station | The station name |
| Second line | "start - end · n songs", for example "18:20 - 19:05 · 7 songs". "No song info" in place of the count when the station sent no song information; only "start - end" when it did but its songs were deleted. The session in progress reads "start - now" |
| Trailing | A play button. The session in progress shows a playing icon instead, which moves while the station's sound plays, is the loading ring while it connects, waits for the network or reconnects, and is still while it is paused ([design-system.md](../design-system.md#the-playing-station)), and is highlighted in its group in the playing colour (`primaryContainer`), its text and icon in the highlight's own colour |

**The session in progress** is the one with sound. It stays in progress while the sound stops, on Pause, a rebuffer, a reconnect or a failure, for as long as playing the station loaded would go on with it: until 5 minutes after the sound stopped, by the rule for continuing a session ([data.md](../data.md#history)). One session of the station at most is in progress: the one with sound, or else the station's last by the time it started, the one playing would go on with, also when more of them ended a moment ago, as after an import or after the clock was set back; only a session's own page, which has no list to tell by, can then say "now" for another of them. Its row and its detail go on reading "start - now", so that nothing changes on a short gap, and the word tells a screen reader what the icon shows. It has ended, with its times and a Play button, as soon as another station, a saved recording or nothing is loaded, and once the 5 minutes have passed, by itself while the page is open, within a minute of it, as the time is read again when each minute begins. This is for display only: what is stored ends each time the sound stops, and goes on when it comes back.

A day heading goes over the first session of each day; it is worked out from that session and the one before it, so headings never need more of the list than is loaded. A row's corners come from its place in its day's group: it starts the group when it has the heading, and ends it when it is the last row, or the row after it, when loaded, is from another day. A row whose next row is not loaded yet counts as not the last; when that row loads, only its corners change, since a group's item is as tall at every place, so nothing moves and nothing more is read than the row after, which `peek` reads without loading.

### Actions

| Action | Result |
|---|---|
| Play button | Plays the station. If something is recording, asks first |
| Tap a session (compact and medium) | Opens the session's songs on their own page |
| Tap a session (expanded) | Shows the session's songs in the detail pane beside the list |
| Copy button on a song | Copies the song ([Copying](#copying)) |
| Press and hold a session, or right-click | Selects it, and the tab is selecting ([Selecting](#selecting)). Not the session with sound |

**Session detail** (its own page, or the pane on expanded screens): the station's logo and name, the day and span (for example "Today, 18:20 - 19:05", or "Today, 18:20 - now" for the session in progress, as in its row), a "Listen" button under them that plays the station (asking first if something is recording), then the session's songs, newest first, one group of rounded items as a day's songs in Tracks ([design-system.md](../design-system.md#groups)): time, title, artist and a copy button. A song's place in the group, and so its corners, comes from its index and the number of songs alone. A song that could not be split into title and artist shows the station's text as its title, with no second line.

- As its own page it has a header titled "History" with Back. When the session no longer exists (it was deleted, by Delete history or selected in Listening, or it ended under 30 seconds and was dropped), the page closes.
- With no songs it says "No song info" when the station sent none, and "No songs" when they were cleared.
- If the session cannot be read: a message and Retry.

### States

| State | Shows |
|---|---|
| Loading | A loading indicator |
| Empty | A message that nothing has been listened to yet |
| Showing saved data | The sessions, loaded a page at a time. If the next page cannot be read, the list ends with "Could not load more" and Retry, which reads it again |
| Error | If history cannot be read: a message and Retry |

## Tracks

### What it shows

Every song heard, newest first, under day headings, each day's songs one group, as Listening's sessions. A song comes here once its title has stayed 60 seconds of the stream's sound, at the time its sound played; a slogan or advert that changes sooner never does ([data.md](../data.md#history)). Each row: the time, the song title, "artist · station", and a copy button. The titles start at one edge, whatever the width of the times: each time has the room of the widest one the phone's 12 or 24-hour setting and language can give, worked out once for the list (`rememberTimeWidth`), here and among a session's songs. A song that could not be split into title and artist shows the station's text as its title and the station alone under it. The artist and the station keep their order whatever their script: the line takes the page's direction, not that of a name in it, so an Arabic artist on an English page still comes first, on the left.

When opened from the player, the list is filtered to that station: a chip under the tabs names the station, with a button to clear the filter. The chip shows once the station is read; if the station cannot be read, the list stays filtered without it. The filter, and its clearing, stay with the page, also after Android ends the app in the background.

### Actions

| Action | Result |
|---|---|
| Copy button | Copies the song ([Copying](#copying)) |
| Clear button on the station chip | Removes the filter and shows every song, from the top; a selection of songs ends |
| Press and hold a song, or right-click | Selects it, and the tab is selecting ([Selecting](#selecting)) |

### States

| State | Shows |
|---|---|
| Loading | A loading indicator |
| Empty | A message that no songs have been heard yet; when filtered, that none were heard on this station |
| Showing saved data | The songs, loaded a page at a time. If the next page cannot be read, the list ends with "Could not load more" and Retry, which reads it again |
| Error | If tracks cannot be read: a message and Retry |

## Copying

- The copy button puts "Title - Artist" on the clipboard, with a plain hyphen. When the song information could not be split into title and artist, it copies the song's text.
- Android 13 and later show their own confirmation. On Android 10 to 12 the app shows a short one.
- The copied song's button shows a tick for 2 seconds.

## Selecting

Each tab can select several of its items to delete them together: sessions in Listening, songs in Tracks, saved recordings in Recordings ([recordings.md](recordings.md#selecting)).

- Press and hold an item, or right-click it: it is selected at once, and the tab is selecting. With a keyboard, holding Enter on a session or a recording does the same, as press and hold; on a song, which a tap does nothing on, the keyboard's menu key or Shift+F10 does.
- While selecting, the page's title row is replaced by the selection bar: Close selection, "3 selected", Select all and Delete ([design-system.md](../design-system.md#pages)). Each item shows a tick in place of its button at the end (play, copy, a recording's three-dot button): filled while it is selected, an empty circle while not; a selected item is highlighted too. A tap on an item, or press and hold, selects it or leaves it out; leaving out the last ends the selection. A session's songs do not open, nor a recording's player, while selecting.
- Select all selects every item of the tab: every session but the one with sound; every song, or every song of the station while Tracks is filtered; every saved recording.
- The session with sound and the recording in progress cannot be selected: they show no tick, and a tap on them does nothing while selecting.
- The session in progress can be selected and deleted while its sound has stopped, as when paused. While selecting, its row has a tick as the others have: while not selected it keeps the playing highlight, its empty tick in the highlight's own colour, and once selected it takes the selected row's; it reads "now" in both. Once it is deleted, playing the station starts a new session. When its sound comes back while it is selected, as on Play in the notification or a reconnect, it leaves the selection, which ends if it was the only one. Delete pressed at that very moment keeps it, does not count it, and says nothing if it was the only one.
- Close selection, Back, choosing another tab, or clearing Tracks' filter ends the selection. Selecting is per tab, so while a tab selects, a sideways swipe does not change tab.
- Delete asks first, with Cancel and Delete: "Delete 3 items from listening history?", "Delete 3 songs?" or "Delete 3 recordings?", each with "They will be deleted from this device. This cannot be undone." (for one, "Delete 1 song?" with "It will be deleted from this device. This cannot be undone."). Delete deletes them, the selection ends, and the snackbar says how many: "3 items deleted from listening history", "3 songs deleted" or "3 recordings deleted" ("1 song deleted" for one). There is no Undo: a deleted file cannot come back, and the three tabs behave the same. A session deleted keeps its songs in Tracks, as Delete history does, and the Recently played sort of Favourites keeps nothing of it: a favourite whose station had a session deleted counts as last played at the start of its latest session left, or as never played ([data.md](../data.md#history)). Recordings are deleted through the player, as a single delete is ([recordings.md](recordings.md#actions)). A delete that fails says "Could not make the change. Please try again." instead.
- Each message after a delete, in History's three tabs and after Delete history, is the snackbar's ordinary message: announced as it shows, with no action, for the snackbar's short duration (`SnackbarMessage`). Cancel says nothing.
- The selection and the question are kept through a rotation and while another page shows over History. They are not kept when Android ends the app in the background.

## Delete history

The bin button in History's title row, labelled "Delete history", and Settings › Delete history ([settings-and-menu.md](settings-and-menu.md#settings)) open the same window:

1. "Delete history", with three choices, a group of rounded items, each a checkbox row, the whole item toggling it, all ticked as it opens (the shared `CheckboxDialog`, [design-system.md](../design-system.md#states-messages-and-dialogs)): Listening history, Tracks, Recordings. Cancel, and Delete, which is disabled while none is ticked.
2. Delete asks "Delete forever?", naming only what is ticked: "Your listening history, tracks and recordings will be deleted from this device. This cannot be undone.", or "Your tracks and recordings ...", "Your recordings ..." and so on. Cancel and Delete.
3. Delete deletes what is ticked and says "History deleted". What is playing now (its session, which goes on) and the recording in progress are kept ([data.md](../data.md#history)). With Listening history go each favourite's last-played time, so the Recently played sort of Favourites keeps nothing of it but the station playing now, and the stored results of the searches made in Stations, whose keys hold the text searched; a search Stations shows meanwhile is loaded again, as after Clear cache ([data.md](../data.md#refreshing)). So does the list of stations to report to radio-browser as played, which then never are ([data.md](../data.md#play-reports)); deleting selected sessions leaves it as it is. With Listening history or Recordings goes what the app remembers of stations that change their audio format, which says which were recorded ([playback.md](../playback.md#conversion)); with Tracks alone it stays. A delete that fails says "Could not make the change. Please try again."

Cancel, Back or a tap outside closes the window or the question and changes nothing. The window, what is ticked and the question are kept through a rotation and when Android ends the app in the background. The window keeps its three choices whatever the switches hide, since what is saved is kept while a switch is off. History is otherwise kept until it is deleted, or until Keep history deletes what is older than it keeps, which it does whether History is on or off ([data.md](../data.md#retention)).

## Window sizes

| Window | Listening |
|---|---|
| Compact, medium | The list; a session opens on its own page |
| Expanded, large | Sessions on the left and the chosen session's songs on the right; on large windows, with the Now playing pane beside them |

- On expanded and large screens the sessions list takes up to 360 dp, and at most half the content area; the songs take the rest, after a divider. The chosen session is highlighted, the highlight filling its item (`secondaryContainer`), with a 2 dp outline in the accent colour (`primary`) in the item's shape over it, so that it stands apart from the session in progress, whose highlight (`primaryContainer`) is near it in some themes, as Blue; while sessions are selected, the ticks' highlights show in place of both. Phones show no chosen session. Until the user chooses one, and when the chosen one no longer exists, the newest session is chosen, also while the list is scrolled far from its top. The chosen session stays with the page.
- A session's page that is open when the window grows to expanded stays open.
- On a session's own page beside the rail, its header starts where the page's title row ends, level with the pane's artwork ([design-system.md](../design-system.md#shared-lines)). On short windows (a phone held sideways) the session's header, with Listen, scrolls with its songs, on its own page and beside the list, so that the songs can be reached however little height is left. Elsewhere the header stays above the songs.
- A sideways swipe changes tab wherever it starts: on the sessions, or on the songs beside them, which scroll only up and down.

Tracks is the same single list, inside the content area, at every size.

## Motion

Every change on History's pages follows the app's motion rules ([design-system.md](../design-system.md#motion)); `HistoryMotionTest` walks each one with the motion check, at xhdpi, at 420 dpi and with text at 200%, and again with Remove animations on, where each is instant, but for the change of tab, the foundation pager's own, which `HistorySwipeTest` and `HistoryTabsWithoutAnimationsTest` cover.

| Change | Transition | Spec | What stays still |
|---|---|---|---|
| Another tab | The tabs' pages slide sideways, as the design system's change of tab inside a page | The foundation pager's own defaults | The page's header and the tabs |
| A list's state: loading, empty, an error, the rows; Retry; one message replacing another. In Listening, Tracks and a session's songs | In place, by fade-through; the loading indicator goes at once. New rows are not a new state. A session's first song replaces "No song info", which leaves as it showed, though the session has now sent some; "No song info" becoming "No songs", as when the first song the station sends is the one last heard on it, counted already, fades through | `FadeThroughContent` (`ListStateContent`) | The header, the tabs, the station chip |
| The session in progress gaining a song, or its count or span changing | Its row's text changes in place, at once: the row keeps its height | None | Everything else |
| The session in progress ending: another station played, or 5 minutes without sound | Its span changes in place and its highlight goes at once, as a ticked row's does; its playing icon and the play button cross-fade, the icon in the button's own room | `CrossfadeContent` | Everything else |
| A session or song written at the top of a list that shows its top, beside the list too | It opens its room, and the rows under it move down with the room's edge; the row it comes before takes its new corners at once, as it is drawn anew without its heading, or, among a session's songs, which have no headings, steadily as the room opens. The day heading at the top stays where it is when the row it was over loses it; otherwise it opens with its row. On a short window the session's header, in the list, stays | `Motion.expand` | What is above it: the heading, the header, the tabs |
| A session or song written, or rows loading, while the list is scrolled down | Nothing moves: the row at the top of the screen stays, also while held ([What each tab keeps](#what-each-tab-keeps)) | None | Every row shown |
| The station chip, once its station is read | It opens its room under the tabs; the songs move down with its edge | `Motion.expand` | The tabs |
| The filter cleared | The chip closes its room; every song replaces the station's in place, from the top | `Motion.collapse`, `FadeThroughContent` | The tabs |
| A session's detail changing state: loading, an error, the session; on its page and beside the list | In place, by fade-through; the loading indicator goes at once | `FadeThroughContent` | The page's header |
| Beside the list, another session chosen, or the newest chosen as the sessions arrive | The highlight and its outline move to it at once, with the first rows when the sessions arrive; its detail replaces the last one's in place, what leaves showing its header alone | `FadeThroughContent` | The sessions and their rows |
| Selecting starting and ending | The selection bar and the title row replace each other in place, by fade-through, in the room of both, so the tabs do not move. In each row the button at its end and the tick cross-fade in the same place | `FadeThroughContent` (`PageHeader`); `CrossfadeContent` (`ListRow`) | The tabs, the rows' text |
| An item ticked or unticked | Its tick cross-fades between filled and empty; its highlight comes and goes at once, drawn inside the row's edges; the count changes at once, in place | `CrossfadeContent` (`SelectionTick`) | Every row's content |
| Items deleted | They go at once, and the rows below take their places, as when any paged list's rows change | None | The header and the tabs |
| The History tab tapped while the page shows | The tab shown scrolls to its top as every list taken back to its top does ([design-system.md](../design-system.md#the-changes)) | `Motion.scrollToTop` | The header and the tabs |
| The Delete history window, its question, the questions before deleting what is selected, and the snackbar | Material's own | Material's | - |

## Accessibility

- Day headings are headings for TalkBack. So is a session's detail, on its own page and beside the list: its station and its day and span read as one item, a heading over the songs.
- The bin button reads "Delete history". The window's title is a heading; each choice is a checkbox, read with its state, the whole row toggling it.
- Press and hold on a session, a song or a recording is a screen reader's long click action, "Select". While selecting, each item that can be selected reads whether it is selected ("selected", "not selected"), and says what a tap does: "Select", or "Deselect" on one selected. The selection bar's Close selection, Select all and Delete are labelled buttons the keyboard reaches; "3 selected" is a polite live region, so a screen reader says the new count as items are ticked. The tick is a picture: the item's state says it.
- A session row reads the station, the span and the song count as one item, and says a tap shows its songs ("Show songs"); the play button is labelled with the station, for example "Play FIP".
- Each copy button is labelled with what it copies, "Copy Low Tide". The station's name in the play button's label and the song's title in the copy button's are isolated ([text.md](../text.md#translation)).
- The station filter chip reads the station and offers "Clear filter" as its action.
- The tabs are the labelled way to change tab: each reads as a tab with its selected state, which follows a swipe, and the arrow keys move between them. The content offers screen readers the standard page actions (scroll left and right a page), which change tab as a swipe does.
- Listening's Retry reads "Retry Listening", and so does the Retry after "Could not load more" at its end. On expanded windows the Retry of the songs beside the list, which can show at the same time, reads "Retry the songs beside the list", at the end of the songs too. All show "Retry".
- The session in progress is shown by the word "now" and the playing icon, not by colour alone. The icon is decorative, and so is the loading ring in its place: the word says it to TalkBack. With Android's Remove animations setting both are still.
- Counts use plural resources ("1 song", "7 songs").

## How it is built

- `ui/history/HistoryEntries.kt` registers `History` and `Session`. The History page's view model, `HistoryViewModel`, holds the paged sessions and songs, the filter and the chosen session, keeping the last two in the entry's saved state, and the sessions and songs selected, in memory, deleted with `HistoryRepository.deleteSessions` and `deleteTracks`; Select all reads their IDs with `endedSessionIds` and `trackIds`. The entry also creates the shared `DeleteHistoryViewModel` for Delete history, which `DeleteHistoryDialogs` shows ([design-system.md](../design-system.md#states-messages-and-dialogs)).
- The header is `PageHeader` with its `selection`. Listening's and Tracks' selections are the view model's; the Recordings tab, another feature's, gives its own through the page's `SelectionHost` (`LocalSelectionHost`, `ShowSelection`), and History's header shows it while that tab is chosen. Every song and the songs of the station Tracks is filtered to are two lists, each with its own place, so that the list of every song shown when the filter is cleared has only ever been at its top. A session's page has `SessionViewModel`.
- The tabs' contents are the pages of a `HorizontalPager` with the foundation's defaults, so that it settles, flings and moves for a tapped tab as the foundation's pagers do; its state, saved with the page, is which tab is chosen. Its page count, its keys and its pages read the tabs from one state, which the page changes together with the tab shown when a switch changes the tabs, so that they agree in every frame; tabs captured in the pager's own content, composed after the page, could otherwise be the old ones while the count is the new. The pager composes the pages on screen and, while it moves, the page beyond them ahead of time (one page ahead in the direction of the scroll, foundation 1.13.1); a page's content is composed only while the page is on screen or the current one, so the page composed ahead of time is empty. Each page's saved state is kept for it, while it is not composed, by a saveable state holder saved with the page. The underline follows the pager's position (`PageTabs`' `position`).
- Listening, Tracks and a session's songs are one list, `PagedRows` in `PagedRows.kt`, after the session's header on short windows. When its rows change, while it is still or a finger is on it, it puts the first loaded row on screen whose day heading is known back where it was (`LazyListState.requestScrollToItem`): Paging gives a row not loaded yet its index as its key, so the list could not keep that row by itself. While it shows its top, it stays there instead, and the rows written there open their room as they are first drawn.
- Under the Recordings tab the page shows `RecordingsTab(graph, navigator)`.
