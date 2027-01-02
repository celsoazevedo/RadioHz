# Security

## Reporting a vulnerability

Report it privately through GitHub's private vulnerability reporting: open the repository's **Security** tab at [github.com/celsoazevedo/RadioHz](https://github.com/celsoazevedo/RadioHz) and choose **Report a vulnerability**.

Do not open a public issue for a vulnerability.

Include what you can: the version of the app, the Android version and device, the steps or input that trigger the problem, and what an attacker gains.

## Supported versions

Fixes are made to the latest release.

## In scope

The app's own code in this repository, in particular:

- Handling of untrusted data: radio-browser responses, playlists, stream metadata, station logos and imported backups.
- The address rules: blocked schemes, private and local addresses, redirects, playlist entries and HLS segments.
- Any network access outside the app's one HTTP client factory, other than casting's own connections on the local network.
- Casting: what the app accepts from devices on the local network, and the server it opens there while what it casts goes through the phone.
- The media session, the notification, exported components and intents.
- Recordings and backups: file names, the media store, and what other apps can reach.
- Anything that sends data off the phone that [PRIVACY.md](PRIVACY.md) does not describe.

The app's security rules are listed in [docs/quality.md](docs/quality.md).

## Out of scope

- The radio-browser.info service, station streams and logo hosts themselves.
- Vulnerabilities in a library that the app's use does not expose. Report those to the library. If the app's use is affected, report it here too.
- Attacks that need a rooted or already compromised phone.
