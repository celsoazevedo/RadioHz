# Alarms

An alarm plays a station at a time the user sets, once or on chosen days of the week. How an alarm is set with Android, and how it rings, is in [playback.md](../playback.md#alarms); how alarms are kept and backed up is in [data.md](../data.md#alarms).

The code is in `ui/alarms`.

Alarms can be switched off in Settings ([settings-and-menu.md](settings-and-menu.md#actions)): none rings then, and nothing on this page is in the app. The user's alarms are kept for when it is on again.

## The rules

What the user is promised, wherever the code for it is:

- An alarm rings at its time in the device's time zone, on each of its days, or, with no day chosen, once: at the next time the clock shows its time. An alarm for once turns off after it has rung.
- An alarm takes over from whatever plays, at the device's alarm volume. A recording of another station stops, and its file is kept. When the alarm's own station is playing already, it goes on, and so does its recording; Stop then ends both, and the file is kept. The sleep timer is cleared.
- An alarm always rings on this device, never on a device cast to. Casting ends as it starts to ring, and stays ended after it: Keep listening plays on here.
- When two alarms are set for the same minute, the one added first rings. An alarm whose time comes while another rings, or is snoozed, takes over from it.
- During a phone call, or any other call Android knows of, an alarm makes no sound; it shows, and vibrates if it is set to. In a call an app keeps to itself, it sounds.
- When the station does not play, this device's own alarm sound rings in its place, within 15 seconds when it cannot be reached and 45 when it is slow, and so it does after a restart until the device is unlocked, since the user's data cannot be read before.
- When the device was off at the time, the alarm rings if the device is back within 15 minutes. Later than that a notification says "Missed alarm", and an alarm for once is turned off.
- An alarm left alone stops after its own length, Play for. Exit ends it, and so does anything else the user plays.
- Deleting a station the user added deletes its alarms; the question before it names them ([settings-and-menu.md](settings-and-menu.md#settings--sources)).
- The app never asks the user to turn off Android's battery optimization. What no app can change, a device switched off, Force stop, and makers that stop apps in the background, is explained in Help.

## Where it opens from

| From | Opens |
|---|---|
| The tab Alarms, while it is one: once there has been an alarm, or as chosen in Settings ([frame-and-navigation.md](frame-and-navigation.md#what-it-shows)) | Alarms |
| The app menu › Alarms, on every main page and in the player's menu | Alarms |
| The shortcut Alarms, on a press and hold of the app's icon on the launcher | Alarms |
| Android's own next alarm, on the lock screen, in the clock and in quick settings; a tap on "Missed alarm" | Alarms |
| Set alarm, in Now playing's menu, in the press-and-hold menu of a station in Stations and in Favourites, and at the foot of the sleep timer's sheet | Alarms, asking for the time of a new alarm with the station |

Set alarm opens the page of alarms over the page shown, with a back button and [the time window](#the-time-window) open. Cancel goes back to the page shown at once; after Save the new alarm's card is open, and Back returns there. Android's own next alarm and "Missed alarm" open Alarms over the page the app shows, or over the start page. The launcher's shortcut does the same. It is there once the app has been opened, while Alarms is on in Settings; one the user put on the home screen stays when Alarms is switched off, and then only opens the app. Every change of an alarm is stored as it is made, so none of these loses more than the time of a new alarm still waiting for its station.

## Alarms

A page with the title "Alarms", and a back button, or, as a tab, the app menu as the other tabs have it. **Add alarm**, a plus, is in the header of both; while selecting, the selection bar stands in the header's place ([Selecting](#selecting)). Its tab tapped while it shows scrolls it to its top. From the top:

1. When the next alarm rings: "Next alarm in 7 hrs, 12 mins", or, a day away or more, "Next alarm: Mon 28 Dec, 07:00". A snooze counts. An alarm for once that is ringing does not, since it is over once it has rung; with no other on, there is no line. With every alarm off, "All alarms are off". It is kept current as each minute begins.
2. While an alarm is on, a card for each thing in the way of alarms ([What is in the way](#what-is-in-the-way)). While alarms are not allowed to ring at all, the first line is left out, since it would not be true.
3. The alarms, a card each, by time of day, then in the order they were added.

| State | What it shows |
|---|---|
| Reading | The loading indicator |
| No alarms | "No alarms yet", "Wake up to a radio station.", and Add alarm, a tonal button with the alarm icon |
| Alarms that cannot be read | "Could not load alarms", with Retry |
| A change that cannot be saved | The card shows the alarm as it is stored, and the snackbar says so |

### An alarm's card

A tap on a card opens it where it is, with every choice inside. One card is open at a time: opening one closes the other. There is no Save: each choice is stored at once.

**Closed**, it is for reading, but for its switch:

- The time, large; beside it an arrow, which says that the card opens; the station's logo, small, and its name; and the switch. The arrow keeps to the time, open or closed, away from the switch: a finger that misses it must not turn the alarm off. The name takes two lines at most, and goes under the time, with its logo, when its longest word does not fit beside the arrow.
- The seven days as letters, from the first day of the week in the language and region the app is shown in, those it rings on in a circle. Beside them, or under them when there is no room, what the letters do not say: "Today" or "Tomorrow" ("Once" while it is off) with no day chosen; "Snoozed until 07:10", or "Ringing now", in the accent colour. With no day chosen it has the same place on and off: room is kept for the longer of its two texts.

An alarm that is off is in the quieter colour, its logo dimmed.

**Open**, from the top:

1. **The time**, which opens [the time window](#the-time-window); the arrow, in the same place, now pointing up; and the switch. A tap on the rest of this line closes the card.
2. **The days**: seven round buttons, each with its day's letter, from the first day of the week, any number of them chosen. Under them, in words, when it rings: "Weekdays", "Mon and Thu", "Every day", "Tomorrow", or the snooze's end or "Ringing now" in their place. The weekend is that of the user's region.
3. **Station**, with its logo and name. Opens [the sheet of stations](#the-sheet-of-stations).
4. In the same group (`Group`, on `surface`), the other choices, a row each, with its icon, its name and, at the row's end, what is chosen, as "Snooze" and "10 mins"; what is chosen goes under the name when the two do not fit on a line. A tap on one of the first four opens its choices under the row, as tiles (`ChoiceTiles`), and closes any other's; they stay open as one is chosen, until another tap on the row:
   - **Snooze**: 5, 10, 15, 20 or 30 minutes.
   - **Snooze limit**: Once, 3 times, 5 times or No limit.
   - **Volume rises over**: Off, 30 seconds, 1 minute or 5 minutes.
   - **Play for**: 15 minutes, 30 minutes, 1 hour, 2 hours or Until stopped.
   - **Vibrate**, a switch.

   A new alarm starts with those of [Settings › Alarm defaults](settings-and-menu.md#settings--alarm-defaults).
5. **Delete** and **Try it**, two tonal buttons side by side, or one above the other when a label does not fit its half on a line: Delete in the error colour (`errorContainer`), Try it in the accent colour (`primaryContainer`).
   - **Delete** deletes at once, and "Alarm deleted" offers Undo, which puts the alarm back as it was.
   - **Try it** rings the alarm one minute later, on or off, so that the user can check it with the screen off. A message says that it is coming, until it rings: "Rings in 1 minute. You can turn off the screen." It needs the permission for alarms, and asks for it when it is missing.

The card open, the choices open in it, a window open and what it asks for stay through a rotation, and come back after Android ends the app in the background. A card that opens, or takes another place with its new time, is scrolled into view.

**Press and hold** a closed card or the top line of the open one, or right-click it, for its menu, which opens where it was pressed, as a favourite's does ([favourites.md](favourites.md#actions)): Select (`ic_check_circle`), Try it (`ic_alarm`), then Delete (`ic_delete`) in a section of its own, in the error colour. Try it and Delete do as the open card's buttons do.

### Selecting

Several alarms can be selected, to delete them or turn them on or off together.

- **Menu › Select** starts selecting, with that alarm selected; an open card closes. The selection bar stands in the header's place, on the tab and on the page with a back button alike: Close selection, "3 selected", Select all, Delete, and a three-dot menu with Turn on and Turn off.
- Each card shows a tick where its switch was, filled while the alarm is selected, an empty circle while not, and no arrow, since no card opens. A selected card is highlighted too. A tap on a card, or press and hold, selects it or leaves it out; leaving out the last ends the selection.
- **Delete** deletes them at once, without a question, as a single alarm is, and "3 alarms deleted" offers Undo, which puts every one back as it was. With one selected the message is a single alarm's. All of them go or, when that fails, none: "Could not make the change. Please try again."
- **Turn on** and **Turn off** are each there only while one of the alarms selected is not so already, and change only those: turning on never ends the snooze of an alarm that is on. After Turn on, [what follows an alarm being set](#after-an-alarm-is-set) follows once, and its message is about the one that rings next.
- Each of these ends selecting. **Close selection** and **Back** end it with nothing changed: only a second Back leaves the page.
- The selection is kept through a rotation and while another page shows over this one, not when Android ends the app in the background. An alarm that is deleted elsewhere leaves it.

### What a change does

| Change | The alarm |
|---|---|
| A new time | Is turned on, its snooze over, and [what follows](#after-an-alarm-is-set) follows. The time it had already, chosen again, changes nothing |
| Its switch, or Turn on and Turn off while [selecting](#selecting) | Is turned on or off at once, its snooze over. Turned on, what follows follows |
| Its days, station or any other choice | Stays on, off or snoozed as it is: a tap on a day never turns off an alarm that is snoozed. Nothing is said |

An alarm given a new time, or turned on, while it rings is a new alarm from then on: ending the ringing leaves it on, and Alarms gives its days and counts its next time again. One turned off while it rings rings on, and still says "Ringing now", but Snooze is no longer offered. With any other change it goes on ringing as it began, with the choices it had then, and Snooze stays offered; the change counts from the next time it rings at its own time. One left with no day, though, is an alarm for once, and turns off once the ringing is over.

Taps on the choices in quick succession each count: a change is made to the alarm as it is stored, not as the card last showed it. The switch turns the alarm to what the card did not show.

## Add alarm and Set alarm

Both ask for the time first, in [the time window](#the-time-window). It starts at the time of the alarm set last, by adding it, giving it a new time or turning it on; the first starts at 07:00. Save adds the alarm, on, on the days of the alarm set last, the first ringing once, and with the choices of [Settings › Alarm defaults](settings-and-menu.md#settings--alarm-defaults). Its station is that of the alarm set last or, for Set alarm, the one whose menu was used. Its card opens, scrolled into view, for the rest to be changed there, and [what follows](#after-an-alarm-is-set) follows.

With no alarm to take a station from, Save opens [the sheet of stations](#the-sheet-of-stations), and the station chosen there adds the alarm. Cancel in the window, or closing the sheet without a choice, adds nothing; after the second, Add alarm starts at the time that was chosen.

### The time window

"Add alarm", or "Edit alarm" for one there is, with Cancel and Save. From the top:

1. When the time chosen would ring, on the alarm's days: "Rings in 7 hrs, 12 mins", or, a day away or more, "Rings Mon 28 Dec, 07:00". It changes with the time. It is empty where it would not be so: while what is typed is not a time, and at the time an alarm that is off or snoozed has already, which Save leaves as it is.
2. Beside it, Material's own switch between its clock and typing, a keyboard or a clock.
3. Material's clock (`TimePicker`), following the device's 12 or 24-hour setting: a tap or a drag chooses the hour, then the minutes. A tap chooses every fifth minute, a drag any.

The window opens with the clock. Typing puts Material's time input in its place, as the sleep timer's At a time has ([player.md](player.md#the-sleep-timer)). It comes without the keyboard, and with the minutes chosen, so that touching the hour chooses it: Material's hour field moves on to the minutes when it is touched while chosen. While what is typed is not a time, such as 25 for the hour, Save is unavailable: the time input shows the error. Back on the clock, the last time that was one is chosen. Where the clock has no room there is the time input alone, and no switch: in a window under 600 dp tall, as a phone held sideways, and, with 12-hour times, in one under 360 dp wide or with text over 130%, where AM and PM would not fit beside the time or hold their text.

### After an alarm is set

After an alarm is added, given a new time or turned on, on whichever page shows:

1. Any permission needed is asked for ([Permissions](#permissions)).
2. The snackbar says when it rings: "Alarm rings in 7 hrs, 12 mins", or "Alarm set for Mon 28 Dec, 07:00" a day away or more. It goes as soon as the alarm is turned off, its days change, or alarms are switched off in Settings. If alarms are still not allowed, "Your alarms cannot ring" takes its place, so that the app never promises an alarm that will not come.

A window or a page still takes taps as it leaves the screen, so a second tap does nothing: Save adds one alarm, and a station tapped twice is chosen once. Nor does it as [selecting](#selecting) ends, for 400 ms, on what takes the place of Delete, Close selection or a tick. Nor does it on a card or a row: what opens or closes in it takes no tap until it is still, so that a double tap opens the card and changes nothing in it. The window for a permission comes 400 ms after what it follows, so that a second tap neither refuses it nor answers it unread.

### The sheet of stations

A sheet over the page of alarms, which stays in sight above it, dimmed, so that it is clear that an alarm is being set: a page of its own looked like Favourites. It is titled by the alarm's time, "Station for 07:00", and closes with its close button, Back, a tap above it or a swipe down.

Under the title is a search bar. Without a search it lists the favourites, in Your order, and the stations the user added, by name. What is typed keeps those whose names hold it, and, from as many characters as Stations' own search needs, adds "Search results", what the directories find under the same rules ([data.md](../data.md#search)). Each station is a radio button, on for the one chosen so far, on plain rows as the choices of Stations' filters are. A tap chooses, closes the sheet and plays nothing. While it slides away, a tap on another station does nothing. The sheet takes its whole height however few the stations, so that the keyboard rising moves nothing.

Without favourites, stations of the user's own or a search: "No favourites yet", "Search for a station." A search about to start or still loading, finding nothing or failing says so under its heading, as Stations does.

## Permissions

Each is asked for only when it is needed, after a window that says why in a few words, with Cancel and Continue. Continue opens Android's own question or page. For notifications, Android shows no question before Android 13, once the user has refused twice, or when only the alarms' own kind is off: the app's notification settings open instead.

| Permission | When | Without it |
|---|---|---|
| Alarms & reminders (Android 12 and later) | An alarm is added, given a new time or turned on, or Try it is tapped | No alarm rings |
| Notifications (Android 13 and later) | After the first alarm is added | Outside the app, Snooze and Stop only in Android's media controls, while the station plays; nothing over the lock screen, no "Missed alarm" |
| Full-screen notifications (Android 14 and later) | After the first alarm is added | The ringing alarm does not open over the lock screen |

The two that an alarm can ring without are asked for once, after the first alarm; the page of alarms says what is missing from then on.

**At each opening of the app**, not at a rotation, when an alarm is on and alarms are not allowed to ring: the snackbar says "Your alarms cannot ring", with **Allow**, which asks for the permission. The same is checked after an import, after Undo puts an alarm back, and as alarms are switched on in Settings. Not over the page of alarms, which has a card for it. Only this one is said so, as it is the only one that stops every alarm.

## What is in the way

A card for each, on the page of alarms in this order, with a button that opens Android's own setting for it. They show only while an alarm is on, as nothing is in the way of alarms that are off. They are read again each time the page comes back on screen, so a card goes once its reason has.

| What | The card says | Button |
|---|---|---|
| Alarms not allowed | "Alarms cannot ring until you allow them.", in the error colours | Allow |
| Do Not Disturb silences alarms, or the alarm volume is muted | ""Do Not Disturb" is silencing alarms." | Open settings |
| The alarm volume is very low | "The alarm volume is very low." | Change volume, which shows Android's volumes over the page |
| Notifications off | "Notifications are off, so alarms cannot show on the lock screen." | Open settings |
| Full-screen notifications not allowed, shown once notifications are on, as it does nothing without them | "To show alarms on the lock screen, allow full-screen notifications." | Open settings |

A device without the page for one opens the app's own page in Android's settings.

## While an alarm rings

The same three choices everywhere, the notification included:

- **Snooze** stops the sound, and the alarm rings again after its snooze. Not offered once it has been snoozed as often as Snooze limit allows, for Try it, nor for an alarm given a new time, turned off or deleted as it rings: its snooze would show nowhere, and could not be turned off.
- **Stop** ends the alarm and the station with it. Wherever it is pressed, and when the alarm ends by its own length or as alarms are switched off, the station stays in the player, paused, in place of what was there before the alarm.
- **Keep listening** ends the alarm and leaves the station playing as usual, at the media volume. Offered while the station plays: not before its first sound, since a station that then failed would leave no sound at all, nor while the device's alarm sound plays. Pressed as the station fails, it does nothing, and the alarm rings on. It then opens Now playing, which shows that the station plays on, however low that volume is. A locked device asks to be unlocked first; if it is not, the station plays on under the lock screen, and Now playing is there at the next unlock. From the notification on the lock screen, Android asks first, and the alarm rings until the device is unlocked; if the station has failed by then, it rings on, and its page opens.

### Over the lock screen

With the screen off or locked, a page of its own turns the screen on and keeps it on. From the top it shows:

1. "Alarm" ("Test alarm" for Try it) with the day, and the time now, very large, with "am" or "pm" small beside it.
2. The station's card: its logo, its name, the song when the station sends it, and, once it sounds, Keep listening. When the station does not play it says "Could not play Harbour Jazz" and "The alarm sound is playing instead", with no song and no Keep listening. Until the station, or that the device's sound plays, is known, the card is empty.
3. **Snooze**, a tall button across the page: one tap.
4. **Stop**, as tall, a button in the middle of a track, which slides to the left or to the right; arrows on both sides glide the way it goes. Let go after 80% of the way to an end it stops the alarm; before that it goes back, and so it does when Android takes the touch away. Past that point the button and its track exchange their colours, with a short vibration, and the line under them says "Let go to stop" in place of "Slide to stop". A tap does not stop the alarm: the line says "Tap again to stop" for 3 seconds, in which a second tap does.

Behind them is a sky for the time of day, the same in light and dark mode and in every theme:

| Sky | From | What stands over the station's card |
|---|---|---|
| Dawn | 05:00 | A large sun, coming up |
| Morning | 08:00 | A small sun at the left, coming up, and a cloud |
| Afternoon | 12:00 | A small sun at the right, coming up, and two clouds |
| Evening | 17:00 | A large sun, going down |
| Night | 21:00 | The moon, coming up, under stars |

The hours are fixed, since the app does not know where the user is. The sun and the moon move evenly from behind the card as the alarm's volume rises, and are in their place at once when it does not rise, or with Android's animations off. They never reach the time: with less room they stay lower, and on a foldable or a tablet with less than 24 dp, as on a foldable open and held sideways, the sun or the moon is left out, since only a sliver of it would show. No star is among the letters of the day or the time, at any size. Until the page is drawn the window is black, in light mode too, since the room may be dark. Stop alone takes the theme's colours, `primary` on `primaryContainer`; Snooze and Keep listening take a tone of the sky, so that Stop comes first.

Leaving the page, by Back or Home, leaves the alarm ringing: only the three choices end it, and the notification opens the page again. The volume keys change the alarm volume. The page closes by itself once nothing rings, whatever ended it. It never brings the rest of the app over the lock screen: Keep listening opens Now playing under it. It is not among the recent apps.

### In the app

While the device is in use Android shows the alarm's notification at the top of the screen instead of the page. In the app, a card over the top of the window, in `primary`, says "Alarm" ("Test alarm" for Try it) and what plays, on every page and at every window size. Under that are Snooze and Stop, side by side and as wide as each other, and, once the station sounds, Keep listening across the card: last, so that the other two stay in place when it comes. An alarm from Try it, which cannot be snoozed, has Stop across the card. From medium width everything is in one line, with Keep listening, Snooze and Stop at its end. The card pushes the page down as it opens, and goes once nothing rings. Keep listening opens Now playing over the page shown, where Back returns; beside the pane, which shows it already, the page stays. Behind the card and the status bar is the page's colour, for which the status bar's icons are chosen: over Now playing upright on a phone, `primaryContainer`, so that the player's colour starts at the top of the window.

## Window sizes

| Window | What changes |
|---|---|
| All | Alarms are one column across the page, as Settings' pages are. The sheet of stations is at most 640 dp wide, as every sheet. The day buttons are no further apart than on a phone |
| Under 600 dp tall, for the time window; with 12-hour times, also under 360 dp wide or with text over 130% | The time is typed; there is no clock |
| Half open on a table (tabletop), for the ringing page | The station's card moves up, to end 16 dp over the fold, which runs across the middle of the window, in the gap between the card and the buttons. Snooze and Stop stay where they are, and the sun, the moon and the clouds keep the room left under the time. Text too large for the half above the fold takes the card down over it |
| Short, for the ringing page (under 480 dp tall and wider than tall) | Snooze and Stop beside the time and the station's card, each side scrolling when it does not fit, with the sky and no sun, moon or cloud |

## Accessibility

- A closed card reads as one item, its time, its station, its days in words, and that it is snoozed or rings; it says that it is closed, and that a tap edits it. Its switch is a control of its own, named by the time: "Alarm at 07:00".
- An open card says so on its top line, named by the time too, which closes it. The time is a control of its own there, and so is everything under it.
- A card's menu is its long click action, "Open menu", and holding Enter, the menu key or Shift+F10 opens it too. While selecting, a card reads whether it is selected ("selected", "not selected") and says what a tap does, "Select" or "Deselect"; the count is read as it changes.
- The day buttons read their days in full ("Monday"), and whether each is chosen; they change shape as well as colour when chosen.
- The rows of the choices say whether their choices are open, and these read as one group of radio buttons.
- The clock's numbers are read as hours and minutes ("7 hours", "45 minutes"). With 24-hour times Material puts its two rings of hours closer than 48 dp apart, and the minutes between two numbers need a drag: the time can be typed instead.
- Lengths are read in full, in the rows and the tiles too: "10 minutes", not "10 mins".
- The ringing page is named by its title as it opens. What plays, on the page and in the card in the app, is a polite live region, so that the station failing is said. The song is not: it would talk over the alarm.
- Every other button and row is a target at least 48 dp tall, and the ringing page's two main ones 96 dp. Stop needs no dragging: a second tap stops too, and a screen reader or a switch stops with one press of a plain button "Stop". The time and all text keep their contrast on every sky. At 200% text a card's parts go to further lines, and no word is cut; the ringing page scrolls, and the card's buttons over the app go to further lines.
- Right to left, the alarms' cards and the ringing alarm's card mirror. The hour stays on the left of the minute, as Material has it.

## Motion

| Change | Transition |
|---|---|
| Pages opening and closing, states of the list | As everywhere ([design-system.md](../design-system.md#motion)) |
| A card opening or closing alone | Its room is there at once; its content fades in once the cards below have moved, by the list's own move |
| A card opening as another closes | Both rooms change on one spring, so that the cards move with them and never apart (`Motion.openInStep`, `Motion.closeInStep`), and so does the line of a station that is under the time (`Motion.lineInStep`) |
| The choices of a row opening and closing | The rows and the cards below move with the edge of their room, on one spring when another row's close; they fade in once it has opened (`Motion.openInStep`, `Motion.closeInStep`). Then they are scrolled into view |
| A card's colour, its arrow turning over, and its station | They change at once |
| An alarm added or deleted, or taking another place with its time | The cards move apart or together (`Modifier.movesInTheList`); the open one is scrolled into view (`Motion.spatial`) |
| Selecting starting and ending | The selection bar and the header replace each other in place, by fade-through; on each card the switch and the tick cross-fade in the same place, and the arrow fades out and in, its room kept (`OrSelectionBar`, `CrossfadeContent`). The highlight comes and goes at once |
| A card about something in the way coming or going | As a card opening or closing alone: its room is there at once, and it fades in once the cards below have moved |
| The card over the app coming and going | It opens and closes its room, the page moving with its edge (`Motion.expand`, `Motion.collapse`), as Keep listening does in it, across where it is in the line (`Motion.expandAcross`, `Motion.collapseAcross`) |
| Now playing opening or closing under that card | The colour behind it changes to the page's at the default effects spring |
| A switch, a day, Vibrate, the windows, the snackbar | Material's own |
| The sun and the moon of the ringing page | Evenly, over what is left of the time the volume takes to rise (`Motion.withTheVolume`) |
| The arrows at both ends of Stop's track | They glide from the button towards the edges, 16 dp in 0.8 s, again and again, coming up beside the button and fading out before the edge (`Motion.arrows`); still with animations removed |
| Stop, let go too soon | Back to the middle at `Motion.spatial`; its colours change at `Motion.fastEffects` |

## How it is built

- `AlarmsEntries.kt` registers `Alarms` and `SetAlarm` ([architecture.md](../architecture.md#navigation)). `SetAlarm` is the same page (`AlarmsScreen`) under a key of its own, as Alarms may be a tab further down the back stack, where Back would not return to the page the user was on. The sheet of stations (`AlarmStationSheet`) has a view model of its own, `AlarmStationViewModel`, for its lists and its search; what is chosen goes to the page's, `AlarmsViewModel`.
- `AlarmCard.kt` draws a card, closed and open. Each change goes to `AlarmsViewModel` as what to do to an alarm, and to `AlarmRepository.change`, which does it to the one stored, in one transaction; a new time goes by `setTime` ([data.md](../data.md#alarms)).
- What is done to one alarm and to those selected is one function each, which take a list, from `AlarmsViewModel` (`setOn`, `delete`) and `AlarmsFrame` (its message and Undo) to `AlarmRepository`, which does it in one transaction ([data.md](../data.md#alarms)). The view model keeps the selection, and drops from it an alarm that has gone.
- `AlarmsFrame` is the frame's part: the windows before the permissions, the messages, and the check at each opening. Its view model lives as long as the activity, so that what follows a new alarm outlasts the page. It hears of an import from the backups' own outcomes.
- The view model keeps in its saved state the ID of the card open and, as JSON, what the time window and the sheet of stations were opened for. What another version of the app left there and cannot be read is taken for nothing.
- The pages set, try and end alarms only through `AlarmControls` (`playback`), and keep them only through `AlarmRepository` (`data`).
- `Sky` (`RingingSky.kt`) holds the skies' colours, the only ones in the app that no theme gives; `RingingScreenTest` checks their contrast.
- `RingingActivity` is opened only by the app's own notification: it is not exported. Its own window theme, `Theme.RadioHz.Ringing`, makes black the window that Android shows as it starts, before any of the app's code runs. It is a task of its own (`singleInstance`, with no affinity), so before Android 13, where the app applies a language chosen in Settings itself, it makes itself again when that changes; the alarm rings on. `MainActivity` is `singleTop`, so that `SHOW_ALARMS`, and `SHOW_NOW_PLAYING` from `RingingActivity`'s Keep listening, reach the app as it is while it is in front. Recent apps sends the intent that opened the app the last time again, which it ignores (`FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY`).
- The shortcut is a dynamic one (`AlarmsShortcut`), which the frame adds or takes away as it opens and as the switch in Settings or the app's language changes: Android lets no app take away a shortcut its manifest declares.
