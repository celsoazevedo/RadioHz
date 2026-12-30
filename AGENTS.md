# AGENTS.md

Entry point for AI agents working on RadioHz, an Android internet-radio app (Kotlin, Jetpack Compose, Media3). Licence: MIT.

## Read first

1. [CONTRIBUTING.md](CONTRIBUTING.md): the nineteen rules and the workflow. They bind you.
2. [docs/README.md](docs/README.md): the index. Then the documents for the area you are changing.
3. The code you will touch, and the source of any library you call. Library versions in the version catalogue may be newer than your training data: read the real API of that version.

## The check command

```sh
./gradlew check
```

Requires JDK 25 (`JAVA_HOME`) and the Android SDK (`ANDROID_HOME`). A change is done when it passes. Other commands are in [docs/testing.md](docs/testing.md).

## The rules in brief

Full text and a check for each in [CONTRIBUTING.md](CONTRIBUTING.md).

- The documents are the specification. Code and documents agree; update them in the same change. New features need the owner's approval.
- Verify, do not assume. Cite file and line, or command and output, for every claim.
- Simplest code, smallest change, one implementation of each thing.
- Tests with every change; a bug fix starts with a failing test; tests never use the network.
- Accessibility, security and performance: follow [docs/quality.md](docs/quality.md).
- Local first, gentle on radio-browser: [docs/data.md](docs/data.md). No network use beyond radio-browser, streams and logos, the pictures stations send for songs and Bauer Media's documents that name them only while the user has Song artwork switched on, dir.xiph.org only while the user has the Icecast directory switched on, and the devices cast to on the local network.
- UK English with Oxford spelling; plain hyphens only, never em or en dashes; every user-visible string a resource: [docs/text.md](docs/text.md).
- Never copy code from RadioDroid, not even a few lines: read it for behaviour only.
- No new library without approval. Do not touch frozen contracts or generated files. Never commit keys, builds or design files.

## Working on a shared machine

- Clean up when you finish: scratch files, test output, and anything you started (emulators, local servers). Touch nothing you did not start.
- Do not stop Gradle daemons; other agents share them.
- Each agent that needs an emulator uses its own, named for its task, and always addresses it by serial.

## When you finish

Go through the checklist in [.github/pull_request_template.md](.github/pull_request_template.md). It is the one checklist for every change, whether or not you open a pull request, and your report answers it.
