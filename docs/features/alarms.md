# Alarms

An alarm plays a station at a time the user sets, once or on chosen days of the week. How an alarm is set with Android, and how it rings, is in [playback.md](../playback.md#alarms); how alarms are kept and backed up is in [data.md](../data.md#alarms).

The code is in `ui/alarms`.

## The rules

What the user is promised, wherever the code for it is:

- An alarm rings at its time in the device's time zone, on each of its days, or, with no day chosen, once: at the next time the clock shows its time. An alarm for once turns off after it has rung.
- An alarm takes over from whatever plays, at the device's alarm volume. A recording of another station stops, and its file is kept. When the alarm's own station is playing already, it goes on, and so does its recording; Stop then ends both, and the file is kept. The sleep timer is cleared.
- When two alarms are set for the same minute, the one added first rings. An alarm whose time comes while another rings, or is snoozed, takes over from it.
- During a call an alarm makes no sound; it shows, and vibrates if it is set to.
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
| Set alarm, in Now playing's menu, in the press-and-hold menu of a station in Stations and in Favourites, and at the foot of the sleep timer's sheet | Add alarm, with the station chosen |

Set alarm opens Add alarm over the page shown, so that Back, and Save, return there. Android's own next alarm and "Missed alarm" open Alarms over the page the app shows, or over the start page. While an alarm's form is open, or Choose a station over it, they leave it there, and bring it back when another page is over it, so that its choices are not lost. The launcher's shortcut starts the app's pages afresh, on the start page with Alarms over it, as Android starts every shortcut of its kind: pages open then are closed, an unsaved form among them, and what plays goes on.

## Alarms

A page with the title "Alarms", and a back button, or, as a tab, the app menu as the other tabs have it. Its tab tapped while it shows scrolls it to its top. From the top:

1. When the next alarm rings: "Next alarm in 7 hrs, 12 mins", or, a day away or more, "Next alarm: Mon 28 Dec, 07:00". A snooze counts. An alarm for once that is ringing does not, since it is over once it has rung; with no other on, there is no line. With every alarm off, "All alarms are off". It is kept current as each minute begins.
2. A card for each thing in the way of alarms ([What is in the way](#what-is-in-the-way)). While alarms are not allowed to ring at all, the first line is left out, since it would not be true.
3. The alarms, one group ([design-system.md](../design-system.md#groups)), by time of day, then in the order they were added. Each row has the time, large; its days, as "Weekdays", "Mon and Thu", "Every day", "Once, today" or "Once, tomorrow" ("Once" while it is off), or "Snoozed until 07:10", or "Ringing now", in the accent colour in their place; its station's logo and name; and a switch. An alarm that is off is in the quieter colour. The weekend is that of the user's region.
4. **Add alarm**, a tonal button with the alarm icon.

| Action | Result |
|---|---|
| Tap an alarm | Opens Edit alarm |
| Its switch | Turns it on or off at once. Turned on, it is followed as a saved one is ([After Save](#after-save)). Turned off, or on again, it is no longer snoozed |
| Add alarm | Opens Add alarm |

| State | What it shows |
|---|---|
| Reading | The loading indicator |
| No alarms | "No alarms yet", "Wake up to a station at a time you choose.", and Add alarm |
| Alarms that cannot be read | "Could not load alarms", with Retry |
| A switch that cannot be saved | The switch stays as it was, and the snackbar says so |

## Add alarm and Edit alarm

One form under two titles, with a back button. A new alarm starts with every choice of the alarm saved or turned on last, its station too, unless it was opened for a station; the first starts at 07:00, once, with no station. From the top:

1. **The time**: Material's time input, as the sleep timer's At a time has ([player.md](player.md#the-sleep-timer)), following the device's 12 or 24-hour setting. The form opens without the keyboard, and with the minutes chosen, so that touching the hour chooses it: Material's hour field moves on to the minutes when it is touched while chosen. While what is typed is not a time, such as 25 for the hour, Save and Try it are unavailable: the time input shows the error, and keeps the last time that was one.
2. **Days**: seven round buttons, each with its day's letter, from the first day of the week where the user is, any number of them chosen. Under them, in words, when it rings, as in the list.
3. **Alarm**, a group:
   - **Station**, with its logo and name, or "Choose a station". Opens [Choose a station](#choose-a-station).
   - **Snooze**: 5, 10, 15, 20 or 30 minutes. 10 at first.
   - **Snooze at most**: Once, 3 times, 5 times or No limit. No limit at first.
   - **Volume rises over**: Off, 30 seconds, 1 minute or 5 minutes. 1 minute at first.
   - **Play for**: 15 minutes, 30 minutes, 1 hour, 2 hours or Until I stop it. 30 minutes at first.
   - **Vibrate**, a switch, off at first.
4. "The station plays at this device's alarm volume.", and the cards for a low alarm volume and for Do Not Disturb when they apply ([What is in the way](#what-is-in-the-way)).
5. **Try it**, once a station is chosen: rings the alarm as the form shows it one minute later, saved or not, so that the user can check it with the screen off. Nothing of it is kept. A message says that it is coming. It needs the permission for alarms, and asks for it when it is missing.
6. **Save**, at the page's foot, enabled once a station is chosen.
7. **Delete alarm**, on Edit alarm, in the error colour under Save. It deletes at once and goes back, and "Alarm deleted" offers Undo, which puts the alarm back as it was.

The windows of Snooze, Snooze at most, Volume rises over and Play for are the shared `ChoiceDialog`: a choice sets it and closes the window.

Back, and the page's back button, leave without saving. When a choice or the time differs from what the form started with, they ask first: "Discard changes?", "Your changes to this alarm will not be saved.", with Cancel and Discard. Choosing a tab leaves without asking. What is chosen stays through a rotation and comes back after Android ends the app in the background. An alarm that cannot be read shows "Could not load the alarm", with Retry.

### After Save

Save stores the alarm, turned on whatever it was before, with any snooze over, and goes back. A save that fails says so in the snackbar, and the page stays open with everything in it. Then, on whichever page shows:

1. Any permission needed is asked for ([Permissions](#permissions)).
2. The snackbar says when it rings: "Alarm set. It rings in 7 hrs, 12 mins.", or "Alarm set for Mon 28 Dec, 07:00" a day away or more. If alarms are still not allowed, "Your alarms cannot ring" takes its place, so that the app never promises an alarm that will not come.

An alarm saved, or turned on, while it rings is a new alarm from then on: ending the ringing leaves it on, and Alarms gives its days and counts its next time again.

A page still takes taps as it leaves the screen, so a second tap does nothing: Save adds one alarm, Delete alarm deletes and nothing more, and a station tapped twice leaves the form open. The window for a permission comes 400 ms after what it follows, so that a second tap neither refuses it nor answers it unread.

### Choose a station

A page with a back button and a search bar. Without a search it lists the favourites, in Your order, and the stations the user added, by name. What is typed keeps those whose names hold it, and, from as many characters as Stations' own search needs, adds "Search results", what the directories find under the same rules ([data.md](../data.md#search)). The station chosen so far is ticked. A tap chooses, goes back and plays nothing.

Without favourites, stations of the user's own or a search: "No favourites yet", "Search for a station by its name." A search still loading, finding nothing or failing says so under its heading, as Stations does.

## Permissions

Each is asked for only when it is needed, after a window that says why in a few words, with Cancel and Continue. Continue opens Android's own question or page. For notifications, Android shows no question before Android 13, once the user has refused twice, or when only the alarms' own kind is off: the app's notification settings open instead.

| Permission | When | Without it |
|---|---|---|
| Alarms & reminders (Android 12 and later) | An alarm is saved or turned on, or Try it is tapped | No alarm rings |
| Notifications (Android 13 and later) | After the first alarm is saved | No Snooze and Stop outside the app, nothing over the lock screen, no "Missed alarm" |
| Full-screen notifications (Android 14 and later) | After the first alarm is saved | The ringing alarm does not open over the lock screen |

The two that an alarm can ring without are asked for once, after the first alarm; the page of alarms says what is missing from then on.

**At each opening of the app**, not at a rotation, when an alarm is on and alarms are not allowed to ring: the snackbar says "Your alarms cannot ring", with **Allow**, which asks for the permission. The same is checked after an import, and after Undo puts an alarm back. Not over the page of alarms, which has a card for it. Only this one is said so, as it is the only one that stops every alarm.

## What is in the way

A card for each, on the page of alarms in this order, with a button that opens Android's own setting for it. They are read again each time the page comes back on screen, so a card goes once its reason has.

| What | The card says | Button |
|---|---|---|
| Alarms not allowed | "Alarms will not ring until you allow them in Android's settings.", in the error colours | Allow |
| Do Not Disturb silences alarms, or the alarm volume is muted | "Do Not Disturb silences alarms now. You can allow alarms in its settings." | Open settings |
| The alarm volume is very low | "The alarm volume is very low, so you may not hear an alarm." | Change volume, which shows Android's volumes over the page |
| Android stops apps not opened for months, and an alarm repeats | "Android turns off the alarms of an app you do not open for a few months." and where to turn that off | Open settings |
| Notifications off | "Notifications are off, so a ringing alarm cannot show over the lock screen, and you are not told of a missed alarm." | Open settings |
| Full-screen notifications not allowed | "A ringing alarm cannot show over the lock screen until you allow full-screen notifications." | Open settings |

A device without the page for one opens the app's own page in Android's settings.

## While an alarm rings

The same three choices everywhere, the notification included:

- **Snooze** stops the sound, and the alarm rings again after its snooze. Not offered once it has been snoozed as often as Snooze at most allows, for Try it, nor for an alarm changed as it rings: its snooze would show nowhere, and could not be turned off.
- **Stop** ends the alarm and the station with it.
- **Keep listening** ends the alarm and leaves the station playing as usual, at the media volume. Offered while the station plays, not while the device's alarm sound does.

### Over the lock screen

With the screen off or locked, a page of its own turns the screen on and keeps it on. From the top it shows:

1. "Alarm" ("Trying the alarm" for Try it) with the day, and the time now, very large, with "am" or "pm" small beside it.
2. The station's card: its logo, its name, the song when the station sends it, and Keep listening. When the station does not play it says "Could not play Harbour Jazz" and "The alarm sound is playing instead", with no song and no Keep listening. Until the station, or that the device's sound plays, is known, the card is empty.
3. **Snooze**, a tall button across the page: one tap.
4. **Stop**, as tall, a button in the middle of a track, which slides to the left or to the right. Let go after 80% of the way to an end it stops the alarm; before that it goes back. Past that point the button and its track exchange their colours, with a short vibration, and the line under them says "Let go to stop" in place of "Slide either way to stop". A tap does not stop the alarm: the line says "Tap again to stop" for 3 seconds, in which a second tap does.

Behind them is a sky for the time of day, the same in light and dark mode and in every theme:

| Sky | From | What stands over the station's card |
|---|---|---|
| Dawn | 05:00 | A large sun, coming up |
| Morning | 08:00 | A small sun at the left, coming up, and a cloud |
| Afternoon | 12:00 | A small sun at the right, coming up, and two clouds |
| Evening | 17:00 | A large sun, going down |
| Night | 21:00 | The moon, coming up, under stars |

The hours are fixed, since the app does not know where the user is. The sun and the moon move evenly from behind the card as the alarm's volume rises, and are in their place at once when it does not rise, or with Android's animations off. They never reach the time: with less room they stay lower. Stop alone takes the theme's colours, `primary` on `primaryContainer`; Snooze and Keep listening take a tone of the sky, so that Stop comes first.

Leaving the page, by Back or Home, leaves the alarm ringing: only the three choices end it, and the notification opens the page again. The volume keys change the alarm volume. The page closes by itself once nothing rings, whatever ended it. It never brings the rest of the app over the lock screen, and it is not among the recent apps.

### In the app

While the device is in use Android shows the alarm's notification at the top of the screen instead of the page. In the app, a bar over the top of the window says "Alarm" and what plays, with Stop, Snooze and Keep listening, on every page and at every window size. It pushes the page down as it opens, and goes once nothing rings.

## Window sizes

| Window | What changes |
|---|---|
| All | Alarms, the form and Choose a station are one column across the page, as Settings' pages are. The day buttons are no further apart than on a phone |
| Short, for the ringing page (under 480 dp tall and wider than tall) | Snooze and Stop beside the time and the station's card, each side scrolling when it does not fit, with the sky and no sun, moon or cloud |

## Accessibility

- An alarm's row reads as one item, its time, its days and its station, and says that a tap edits it. Its switch is a control of its own, named by the time: "Alarm at 07:00".
- The day buttons read their days in full ("Monday"), and whether each is chosen; they change shape as well as colour when chosen.
- Lengths are read in full: "10 minutes", not "10 mins".
- The ringing page is named by its title as it opens. What plays, on the page and in the bar, is a polite live region, so that the station failing is said. The song is not: it would talk over the alarm.
- Every button is at least 48 dp tall, and the ringing page's two main ones 96 dp. Stop needs no dragging: a second tap stops too, and a screen reader or a switch stops with one press of a plain button "Stop". The time and all text keep their contrast on every sky. At 200% text the ringing page scrolls, and the bar's buttons go to another line.
- Right to left, the rows and the bar mirror. The hour stays on the left of the minute, as Material has it.

## Motion

| Change | Transition |
|---|---|
| Pages opening and closing, states of the list | As everywhere ([design-system.md](../design-system.md#motion)) |
| The bar coming and going | It opens and closes its room, the page moving with its edge (`Motion.expand`, `Motion.collapse`) |
| A switch, a day, the windows, the snackbar | Material's own |
| The sun and the moon of the ringing page | Evenly, over what is left of the time the volume takes to rise (`Motion.withTheVolume`) |
| Stop, let go too soon | Back to the middle at `Motion.spatial`; its colours change at `Motion.fastEffects` |

## How it is built

- `AlarmsEntries.kt` registers `Alarms`, `AlarmForm` and `AlarmStation` ([architecture.md](../architecture.md#navigation)). The station chosen goes back to the form through `StationChoice`, which the entries share: the form, under the page that chooses, takes it once it shows again.
- `AlarmsFrame` is the frame's part: the windows before the permissions, the messages, and the check at each opening. Its view model lives as long as the activity, so that what follows Save outlasts the form. It hears of an import from the backups' own outcomes.
- The form keeps its choices in its saved state as JSON, as the stations' filters are kept, so that another version of the app can read them.
- The pages set, try and end alarms only through `AlarmControls` (`playback`), and keep them only through `AlarmRepository` (`data`).
- `Sky` (`RingingSky.kt`) holds the skies' colours, the only ones in the app that no theme gives; `RingingScreenTest` checks their contrast.
- `RingingActivity` is opened only by the app's own notification: it is not exported. It is a task of its own (`singleInstance`, with no affinity). `MainActivity` is `singleTop`, so that `SHOW_ALARMS` reaches the app as it is while it is in front.
- The shortcut is in `res/xml/shortcuts.xml`. It names the package it opens, which differs between builds, so the build makes that string from its own app ID (`application_id`, in `app/build.gradle.kts`).
