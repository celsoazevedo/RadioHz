# Favourites

The second tab. The user's saved stations, in a list or a grid. How favourites are kept and re-checked is in [data.md](../data.md#favourites-re-check).

## What it shows

1. Page title "Favourites" with the three-dot menu.
2. One line with the sort button (showing the current sort, for example "Your order"), the station count (for example "12 stations"), and the switch between list and grid. It shows only while there are favourites.
3. The favourites, in the chosen sort, as a list or a grid. The sort and the view are remembered ([settings.md](../settings.md)).
4. In reorder mode, a Done button in the title row, before the three-dot button.
5. While selecting, the selection bar in place of the title row ([Selecting](#selecting)).

There is no search on this page.

**List row:** logo, name, the place and tags line (as in the [station row](stations.md#station-row)), and a filled heart: the rows are the favourites read, so, as everywhere, a heart shows only once the favourites have been read ([design-system.md](../design-system.md#controls)). The rows are one group of rounded items ([design-system.md](../design-system.md#groups)), each row's corners from its place in it. From medium width the rows are in two columns, as station rows are everywhere ([design-system.md](../design-system.md#rows-and-tiles)), each column a group of its own. In two columns every row is as tall as a row can be (a name and a second line of two lines each), its lines centred, so that no gap opens under a row shorter than its neighbour and a row keeps its height wherever it moves and whether it plays or not.

**Grid tile:** the logo as a large rounded square, with the name underneath.

**The playing station** is marked. In the list its second line reads "Playing now", with a playing icon, and its row is highlighted in its group in the playing colour (`primaryContainer`), its text, icon, heart and, in reorder mode, drag handle, or, while selecting, empty tick, in the highlight's own colour. In the grid its tile has a playing badge. It is the station the player has loaded while the user expects sound from it: connecting, playing, waiting for the network or reconnecting, but not paused or in error, and never a saved recording of it ([design-system.md](../design-system.md#the-playing-station)). The playing icon, in the row and on the badge, moves while the station's sound plays, its bars rising and falling; while the station connects, waits for the network or reconnects, the loading ring takes its place, the two cross-fading, so that the user sees the player at work, and a still icon says the sound has stopped.

## Actions

| Action | Result |
|---|---|
| Tap a row or tile | Plays the station. If something is recording, asks first ([playback.md](../playback.md#ending-a-recording)). While selecting, selects it or leaves it out ([Selecting](#selecting)). In reorder mode, nothing ([Reorder mode](#reorder-mode)) |
| Tap the heart (list) | Asks first ([Adding and removing](#adding-and-removing)); after Remove, removes the station from favourites and shows "<Station> removed from favourites" with Undo, for the snackbar's long duration. Cancel leaves it as it was |
| Undo | Puts the station back where it was. Another change of favourites, here or on another page, replaces the snackbar, and the first can no longer be undone |
| Press and hold a row or tile, or right-click | Opens a menu where it was pressed: beside the finger, or the pointer, on whichever side keeps it in the window ([design-system.md](../design-system.md#pages)). Select, Play, Edit station, Set alarm, Reorder, then Remove from favourites in a section of its own, in the error colour. The same menu in the list and the grid. While selecting, selects it or leaves it out instead. In reorder mode neither opens the menu, and a swipe on it moves it ([Reorder mode](#reorder-mode)) |
| The keyboard's menu key, or Shift+F10, on a row or tile; holding Enter | Opens the same menu, at the start of the row or tile, under it. Not in reorder mode |
| Menu › Select | Starts selecting, with this station selected ([Selecting](#selecting)) |
| Menu › Play | Plays the station, as a tap does |
| Menu › Edit station | Opens the page that edits the station, as Now playing's Menu › Edit station does: the form of a station the user added, or the Edit station page of one from radio-browser or the Icecast directory ([player.md](player.md#actions)). Its icon is `ic_edit` |
| Menu › Set alarm | Asks for the time of an alarm with the station, on the page of alarms ([alarms.md](alarms.md#add-alarm-and-set-alarm)). Not there while Alarms is off in Settings. Its icon is `ic_alarm` |
| Menu › Remove from favourites | Asks first, as the heart does, then removes it, with Undo |
| Menu › Reorder | Puts the page in reorder mode ([Reorder mode](#reorder-mode)) |
| Done or Back (reorder mode) | Finishes reorder mode; the order made so far is kept. Only a second Back leaves the page |
| Sort button | Chooses Your order, Name, Recently played or Recently added |
| List or grid switch | Switches the view |
| Find stations, in the empty state | Opens the Stations tab's first page, exactly as choosing the Stations tab does: its back stack, its fade-through and the bar's selection, so Back then leaves the app, as after the tab ([frame-and-navigation.md](frame-and-navigation.md#moving-between-pages)) |
| Tap the Favourites tab while this page shows | Scrolls the list or the grid to its top ([frame-and-navigation.md](frame-and-navigation.md#actions)). A selection and reorder mode stay as they are |
| Three-dot button | Opens the app menu |

### Adding and removing

Every page adds and removes a favourite the same way, through one shared piece: the hearts on the Stations page (its home sections, full lists and search results), on this page's rows, and in the player (Now playing and the pane), and this page's menu. History has no heart.

- **Adding** shows "<Station> added to favourites" with Undo, which removes it again. Adding cannot happen on this page.
- **Removing** asks first, in Material's dialog: "Remove from favourites?", "<Station> will be removed from your favourites.", with Cancel and Remove. Cancel, Back or a tap outside leaves it as it was. Remove removes it and shows "<Station> removed from favourites" with Undo, which puts it back where it was: its place in Your order, with its times.
- Each message stays for the snackbar's long duration ([Accessibility](#accessibility)). A new change, on any page, replaces it, and the earlier change can then no longer be undone. A message stays while the user moves to another page.
- A write that fails, the change or its Undo, says "Could not make the change. Please try again." and changes nothing.
- A station the user adds goes into the favourites as it is saved, at the end of Your order ([settings-and-menu.md](settings-and-menu.md#add-a-station)); it is then removed and added again like any other. Deleting one of the user's stations, in Settings › Sources, removes its favourite too, without Undo ([settings-and-menu.md](settings-and-menu.md#settings--sources)).
- The question stays open through a rotation and other configuration changes, and is asked again when the app comes back after Android ended it in the background. It goes without acting once the station is no longer a favourite, as when it was removed on another page meanwhile, and does not come back if the station is added again.

### Selecting

Several favourites can be selected, to remove them together. Not the pattern where press and hold selects: here it opens the menu, whose first item, Select, starts selecting.

- **Menu › Select** starts selecting, with that station selected. The two never happen together: the menu does not open in reorder mode, nor while selecting, so neither Select nor Reorder can be chosen during the other.
- While selecting, the page's title row is replaced by the selection bar: Close selection, "3 selected", Select all, and Remove from favourites, a bin (`ic_delete`) ([design-system.md](../design-system.md#pages)). Each row shows a tick in the heart's place, and each tile a tick over the top corner of its logo: filled while the station is selected, an empty circle while not. A selected row is highlighted too, the highlight filling its item, and every selected row and tile reads as selected, so selection is not shown by colour alone.
- A tap on a row or tile, or press and hold, selects it or leaves it out, instead of playing it; leaving out the last ends the selection. The menu does not open while selecting.
- **Select all** selects every favourite.
- **Close selection** or **Back** ends it: the first Back keeps the page open, as in reorder mode, and only a second Back leaves it.
- **Remove from favourites** asks first, as a single removal does ([Adding and removing](#adding-and-removing)): "Remove 3 stations from favourites?", "3 stations will be removed from your favourites.", with Cancel and Remove. Remove removes them and shows "3 stations removed from favourites" with Undo, which puts every one back in its place, with its times. With one station selected, the question and the message are a single removal's, naming it. Cancel leaves everything as it was, still selecting. A write that fails part way offers Undo for those removed, and says "Could not make the change. Please try again."
- The selection is kept through a rotation and while another page shows over Favourites, as reorder mode is; not when Android ends the app in the background. A station that stops being a favourite, as when removed, leaves the selection, so the selection ends once they are removed. The question is kept as the single removal's is.
- The sort and the view can change while selecting; the selection stays.

### Reorder mode

- Each row shows a drag handle in place of its heart, at its end, and each tile one over the top corner of its logo. The row keeps its width, so its lines stay as they are at every text size. The whole row or tile drags as its handle does: it moves the station as soon as the finger moves, with no hold and no vibration, so a swipe on a favourite moves it rather than scrolling the list. The handle shows that it can be dragged, and takes keyboard focus. The others make way as it passes, and the list scrolls while it is held past the top or bottom. The new place is saved once, when the station is dropped. In reorder mode the list scrolls by carrying a favourite past its top or bottom, by a swipe that starts outside every favourite (beside a row, between tiles, below the last), or after Done.
- In reorder mode a favourite is for moving: a tap on it does nothing, and its menu does not open, by press and hold, right-click, the keyboard or TalkBack. Done ends reorder mode, and then a tap plays again.
- Each favourite offers Move up and Move down to screen readers, which move it one place, and reads its place, for example "Place 3 of 12", so that after a move the reader says where it is now. The first offers only Move down and the last only Move up. The handles are hidden from screen readers.
- With a keyboard, the arrow keys move the favourite whose handle has focus: left and right by one place (mirrored right to left), up and down by one row: one place in a list of one column, two in a list of two columns, and in the grid as many places as there are tiles across. Up from the top row and down from the last row leave it where it is; down onto a shorter last row moves it to the end. Each move is saved at once, and the handle keeps focus.
- A favourite moved by an action or a key stays on screen: the list scrolls to it.
- Done, in the title row, finishes reorder mode and returns to the normal page. Back does the same, so the first Back keeps the page open and only a second Back leaves it. Once another page is opened over Favourites, as Settings from the app menu, Back is that page's, even in the same instant as the tap that opens it: it returns to Favourites, still in reorder mode. Every move is already saved, so either keeps the order made so far.
- Reorder mode stays on through a rotation, and when the page comes back after Android ended the app in the background.
- The sort and the view can change meanwhile.
- Reordering while another sort is chosen switches the sort to "Your order"; the new order is saved as "Your order". A drag does this when the station is picked up, so the order shown becomes "Your order" before it moves; Move up, Move down and the keys do it with the move.

## States

| State | Shows |
|---|---|
| Loading | A loading indicator while favourites are read from the phone |
| Empty | A message that there are no favourites yet, with Find stations |
| Showing saved data | The favourites. They are always on the phone, so this is the normal state |
| Error | If the favourites cannot be read: a message and Retry |

- **Loading:** shown for the first read and for a read after Retry. After a change of sort, the favourites shown stay until they have been read in the new order, so the page does not flash the loading indicator.
- **Empty:** "No favourites yet", and under it how to add one: "Tap the heart on a station to add it here.", then a "Find stations" button: Material's tonal button, the page's main button, with the search icon before its label, all centred.
- **Error:** "Could not read your favourites", with Retry, which reads them again.
- A write that fails (removing, Undo, moving, a sort or view change) says "Could not make the change. Please try again." in a snackbar, and changes nothing.

A favourite that has left the radio-browser directory stays in the list and still plays. It is not marked.

## Motion

Every change on the page moves as [the design system's motion rules](../design-system.md#motion) say, and no text is drawn over another. The favourites come, go and move as one list, in the list and the grid alike, and across the two columns of a wider window, in the order of Stations' home page: what goes is gone at once, the favourites it displaces move steadily to their new places, and what comes fades in where it is only once they have moved. In more than one column (two columns of rows, the grid of tiles), a favourite whose move takes it to another row would cross those moving along their row: it is not seen while it moves, and fades in at its new place once the move is over, while those staying in their row slide steadily. It keeps its place in the list and TalkBack's focus meanwhile. In the list, a row whose place in its group changes as others come, go or move, as the row that becomes the first or the last, takes the corners of its new place steadily, at the default spatial spring, and keeps its height.

| Change | Transition | Spec | What stays still |
|---|---|---|---|
| The page's states: loading to the favourites, the favourites to an error, Retry, the first favourite added and the last removed | In place, by fade-through, the sort line coming and going with the favourites; the loading indicator goes at once | `FadeThroughContent` (`ListStateContent`) | The title |
| A favourite added, on another page (as with the player's heart beside the page) or by Undo | The favourites after it move to make room, then it fades in where it is, at the end, at the top of Recently added, or back in its place | `animateItem` with `Motion.spatial()` for the moves, `Motion.fadeInAfterMove()` in; those going to another row, hidden while they move, fade in with `Motion.fadeInAfterMove()` | The title, the sort line, the favourites before it |
| A favourite removed, by its heart, its menu or another page | It is gone at once; the favourites after it move up into its room | As above, nothing out | As above |
| The count, and the sort button's name | They change at once, in place, as a clock's digits do | None | The rest of the sort line |
| Reorder mode starting and finishing | Done fades in as its room opens beside the title, the title giving it room smoothly, and out as the room closes. In each row the heart and the handle cross-fade in the same place; on each tile the handle fades in and out over the logo | `Motion.expandAcross`, `Motion.collapseAcross` for Done; `CrossfadeContent` for the handles | The favourites, the title's text, the sort line |
| Move up, Move down, an arrow key | The favourite moved is not seen while it moves, and fades in at its new place once the move is over; those it passes move steadily into the room it left, one place each, together in one column, and those going to another row hidden as it is. The list stays where it is | `Motion.spatial()` for the moves, `Motion.fadeInAfterMove()` in | The other favourites |
| A drag | The dragged favourite follows the finger, drawn above the others on a surface of its own in the page's colour, so that nothing shows through it and nothing changes at rest; each it passes makes way, moving steadily to its new place, or, going to another row, hidden while it moves. A dragged row keeps its rounded item, with the corners of the place it would be dropped in, which change steadily as it passes the others, so that it shows where it will land and the drop changes nothing in its look; those it passes take the corners of their new places in the same way | None for the dragged favourite, whose motion is the gesture's; `Motion.spatial()` for the others, `Motion.fadeInAfterMove()` for those going to another row | The favourites it has not passed |
| The drop | The dropped favourite settles steadily into its place from where the finger left it, still on its surface, above the others | `Motion.spatial()` | The other favourites |
| Another sort | The favourites in the new order replace those in the old in place, by fade-through, as the list and the grid replace each other; the new order opens as far down as the old one showed its first favourite, so a list at its top shows the top of the new order. A move under another sort, which makes the order shown "Your order", is a move, not another sort | `FadeThroughContent` | The title and the sort line |
| The list to the grid, and back | In place, by fade-through; the one coming opens at the favourite the one going showed first. The switch's icon cross-fades | `FadeThroughContent`; `CrossfadeContent` for the icon | The title and the sort line |
| The playing station's sound playing | The playing icon's bars rise and fall in place, in the row and on the badge, within the icon's own square, so nothing else moves; still with animations removed. It moves by itself, so the motion check names it as what moves by itself | `Motion.equaliser()` (`PlayingIcon`) | Everything else |
| The playing station loading (connecting, waiting for the network, reconnecting) | The loading ring turns in the playing icon's square, in its colour, in the row and on the badge, and the bars cross-fade with it as the sound starts or stops; still with animations removed. It moves by itself, under the playing icon's test tag | `CrossfadeContent` (`PlayingIcon`, `LoadingRing`) | Everything else |
| The playing marker coming, going or moving to another favourite | In a row, "Playing now" and the second line fade through in place, in the whole width of the row's lines, so that only a change of height follows and neither is cut, as the [station row](../design-system.md#rows-and-tiles) does, and the row's highlight comes or goes at once; on a tile, the badge cross-fades in and out over the logo | `FadeThroughContent` (`StationRow`), `CrossfadeContent` (`StationTile`) | Everything else |
| Selecting starting and ending | The selection bar and the title row replace each other in place, by fade-through, in the room of both. In each row the heart and the tick cross-fade in the same place; on each tile the tick fades in and out over the logo | `FadeThroughContent` (`PageHeader`); `CrossfadeContent` for the ticks | The favourites, the sort line |
| A favourite ticked or unticked | Its tick cross-fades between filled and empty; a row's highlight comes and goes at once, filling its item; the count changes at once, in place | `CrossfadeContent` | Everything else |
| The menu, the question before a removal or before removing several, the snackbar | Material's own defaults; the menu opens where it was pressed, with Material's own motion | Material's | - |
| The Favourites tab tapped while the page shows | The list or the grid scrolls to its top as every list taken back to its top does ([design-system.md](../design-system.md#the-changes)) | `Motion.scrollToTop` | The title and the sort line |
| Scrolling, and a drag held past an edge scrolling the list | [Not animated](../design-system.md#what-is-not-animated-and-why) | None | - |

`FavouritesMotionTest` takes the real page through each change with the motion check, at xhdpi; `FavouritesMotionAt420DpiTest` and `FavouritesMotionAtLargeTextTest` again at 420 dpi and with text at 200%; and `FavouritesMotionWithoutAnimationsTest` again with animations removed, when each is there at once ([testing.md](../testing.md#the-motion-check)); a favourite removed by its own heart, once Remove answers the question, and put back by Undo only with the motion check, since the snackbar, Material's own, comes a few frames after the removal whatever the animations.

## Window sizes

| Window | List | Grid |
|---|---|---|
| Compact | One column | 3 across |
| Medium | Two columns, or one (below) | 4 across |
| Expanded | Two columns | 5 across |
| Large | Two columns, with the Now playing pane beside them | 5 across, with the Now playing pane beside it |

The list's two columns become one where two would be too narrow for the rows at the user's text size, as station lists do everywhere: on windows under 648 dp wide, and at 200% under 840 dp ([design-system.md](../design-system.md#adaptive-layout)).

The grid's number across is the most the window's width class allows, as above, changed by the text size and the grid's height. One rule gives it, and reorder mode's rows and places follow the number shown:

- **Large text:** fewer across where names would break inside words. A tile is never narrower than 4.2 times the size of its name's text, which keeps an ordinary word such as "Nowhere" whole: about 55 dp at the default text size and 105 dp at 200%. So at 200% a 320 or 360 dp phone shows two across. Never fewer than one.
- **Short windows:** more, smaller tiles across where a whole row and the start of the next would not show in the grid's height, as on a phone held sideways: as many as it takes for a row and 8 dp of the next, but a tile never narrower than its least width. Under the system bars, with something playing, 891 x 411 and 915 x 412 dp show six across and 640 x 360 dp seven.
- **Both:** names come first. On a phone held sideways at large text, the grid shows as many across as names allow, and scrolls through tiles taller than its room. So does a small phone upright at 200%, where the title, the sort line and the mini player leave the grid less than a tile's height.
- At the default text size on a window that is not short, the grid shows the table's number.

## Accessibility

- Each row or tile reads the station name and, for the playing station, "Playing now". Playing is shown by text or a badge, not by colour alone.
- The heart is labelled with the station, for example "Remove Harbour Jazz from favourites".
- In reorder mode, each favourite offers Move up and Move down as accessibility actions, so TalkBack users can reorder without dragging, and reads its place as its state ("Place 3 of 12"; the playing tile, "Playing now, place 1 of 12"). The moved favourite keeps TalkBack's focus, which reads its new place.
- The question before a removal is a dialog, which TalkBack announces as it opens, reading its title, a heading, and its text; Cancel and Remove are buttons. Cancel leaves the focus where it was.
- The Undo snackbar is announced when it shows, and Undo is a button that TalkBack and the keyboard reach. It stays 6 seconds, or longer when Android's Time to take action setting asks for longer. It floats over the page, as Material's snackbars do, and may cover the last rows meanwhile, as with large text on a small phone: screen readers can dismiss it without undoing, by the action Material gives it, and the rows are there again once it goes. The user's own tap brings it, and WCAG 2.2 lets what the user opened cover what has focus (2.4.11), so this is kept. `FavouritesWindowsTest` checks every row once it has gone.
- The press-and-hold menu is reachable by TalkBack's actions, labelled "Open menu", and by right-click, in the list and the grid, except in reorder mode, where a favourite offers Move up and Move down instead. It opens at the start of the row or tile when TalkBack or the keyboard opens it. TalkBack reads its items in order: Select, Play, Edit station, Set alarm, Reorder and Remove from favourites.
- While selecting, each row and tile reads whether it is selected ("selected", "not selected") and says what a tap does: "Select", or "Deselect" on one selected. The selection bar's Close selection, Select all and Remove from favourites are labelled buttons that the keyboard reaches; "3 selected" is a polite live region, read as the count changes. The tick is a picture: the item's state says it.
- Reorder mode works with a keyboard: the drag handles take focus and the arrow keys move their favourite. Outside it, holding Enter on a row or tile, the menu key or Shift+F10 opens its menu, as press and hold does.
- The playing icon's movement is decorative, and so is the loading ring in its place: "Playing now" says the station is playing. With Android's Remove animations setting both are still.
- A favourite removed while it had keyboard focus, by its heart or its menu, hands the focus to the favourite after it, or before it if it was the last, so the focus stays in the list. It does so once Remove is chosen, as the question closes; a question restored after a rotation removes without moving the focus.
- The sort button reads the current sort; the view switch reads which view it switches to.
- The count uses a plural resource ("1 station", "12 stations").
- Find stations is a button read as "Find stations"; its icon is a picture only. It comes after the empty state's two lines.

## How it is built

- `ui/favourites/FavouritesViewModel.kt` holds the page's state: the favourites read in the remembered sort with the sort they are in, the view, the playing station (`playingStationId()`), reorder mode (kept in its `SavedStateHandle`), and a failed write's message. The stations selected are kept in the view model, in memory, only those still favourites, and never with reorder mode. Removing a favourite, or the stations selected (`removeAll`), with the question and Undo, goes through the frame's `LocalFavouriteActions` ([design-system.md](../design-system.md#states-messages-and-dialogs)), as on every page. The favourites are one list from `FavouriteRepository.favourites(sort)`, turned into a list state with `asListState()`; Retry reads them again.
- `FavouritesScreen.kt` shows the list and the grid each in a lazy grid of its own, of one or two columns of `StationRow`s or as many columns of `StationTile`s as `TilesAcross.kt` gives from the window's width class (`LocalWindowLayout`), the grid's size and the text size, keyed by station, so only what is on screen is composed. The two fade through one another when the view changes, and so do two orders when another sort is chosen (the view model's `order`, which a move under another sort keeps); the one coming opens as far down as the one going showed its first favourite. Each favourite comes, goes and moves with `animateItem` and `Motion`'s specs, and one going to another row, or moved by an action or a key, is drawn hidden while its node moves, by the graphics layer that already places it, so that it keeps its key and TalkBack's focus. What each favourite is given stays equal while its own place and state do not change, so a move, a drag step or a new playing station recomposes only the favourites it changes, not every one on screen. Playing goes through `LocalPlayerActions`; Edit station opens its page with the page's `Navigator`, through the one `editStationPage` that Now playing's menu uses ([player.md](player.md#how-it-is-built)).
- Find stations (`FindStationsButton` in `FavouritesScreen.kt`) shows only in the empty state, given to `ListStateContent` as its `emptyAction`: with favourites, the Stations tab is a tap away in the bar. It chooses the tab through `LocalSelectTab`, the frame's own choice of a tab, the one the bar uses ([design-system.md](../design-system.md#what-the-frame-provides)).
- `Reorder.kt` holds the drag: one for the whole favourite, set on the box that holds the row or tile and its handle, which starts as soon as the finger moves past the touch slop (`detectDragGestures`). The handle has no drag of its own: a press on it reaches the favourite's drag, as one on the rest does. Seeing the finger's moves before the list does, the drag takes them, so the list scrolls only from outside the favourites. The page keeps its own copy of the favourites as shown, which a drag reorders as the station passes over others, looking only at the items on screen; the drop is saved with one `FavouriteRepository.move`, and the favourite dropped settles into its place from where the finger left it. With 5,000 favourites a drag moves nothing more.
