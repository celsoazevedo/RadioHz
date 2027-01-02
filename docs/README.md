# RadioHz documentation

These documents are the specification of RadioHz: they describe how it works, and the code is built to match them. Every change keeps code and documents in step.

## Start here

| Document | Holds |
|---|---|
| [../README.md](../README.md) | What the app is, how to build it, licence |
| [../CONTRIBUTING.md](../CONTRIBUTING.md) | The rules for every change, and the workflow |
| [../AGENTS.md](../AGENTS.md) | The entry point for AI agents |
| [../PRIVACY.md](../PRIVACY.md) | What leaves the device, and what is stored on it |
| [../SECURITY.md](../SECURITY.md) | How to report a vulnerability |
| [../CHANGELOG.md](../CHANGELOG.md) | The changes in each version |

## How the app is built

| Document | Holds |
|---|---|
| [architecture.md](architecture.md) | Stack, libraries and licences, permissions, packages and the import rule, layers, data flow, start-up work, contracts, where code goes |
| [data.md](data.md) | radio-browser use, the Icecast directory, caching rules and numbers, what is stored, the database's schema, logos and song artwork, history, backup, names of saved files, clear cache |
| [playback.md](playback.md) | The player and its service, streams, song information and artwork, the notification, other apps' access, the sleep timer, alarms, recording, casting |
| [design-system.md](design-system.md) | Themes, type, icons, shared components, adaptive layouts |
| [settings.md](settings.md) | Every setting, its default and its effect |

## How the app behaves

One document per area. Each gives what the screen shows, every action, its states, how it changes with window size, and its accessibility points.

| Document | Area |
|---|---|
| [features/frame-and-navigation.md](features/frame-and-navigation.md) | Tabs, mini player, menu, window sizes, Exit |
| [features/stations.md](features/stations.md) | Stations: sections, chips, search, filters |
| [features/player.md](features/player.md) | Now playing, the Now playing pane, sleep timer, recording controls |
| [features/favourites.md](features/favourites.md) | Favourites: list, grid, sort, reorder |
| [features/alarms.md](features/alarms.md) | Alarms: the page and its cards, Add alarm and Set alarm, the ringing alarm, permissions and warnings |
| [features/history.md](features/history.md) | History: Listening and Tracks |
| [features/recordings.md](features/recordings.md) | History › Recordings |
| [features/settings-and-menu.md](features/settings-and-menu.md) | Settings and every page under it, Add a station and Edit station, Help, About and its debug log, Open-source licences, a licence's text |

## How work is checked and shipped

| Document | Holds |
|---|---|
| [quality.md](quality.md) | Accessibility, security and performance checklists |
| [testing.md](testing.md) | Kinds of test, what "covering everything" means, what each change needs |
| [text.md](text.md) | Writing style, spelling, the hyphen rule, translation rules, glossary |
| [release.md](release.md) | Versions, build types, the signing certificate, library updates, publishing a release, what a release carries, channels, changelog and store listing, F-Droid, before the first release |
