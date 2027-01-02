## What and why

<!-- What this change does and why. Link the issue if there is one. -->

## Evidence

<!-- What you checked and how: the file and line, or the command and its output, for each claim. -->

## Departures and open issues

<!-- Anything that differs from the documents, and anything left open. Write "None" if there is nothing. -->

## Checklist

The one checklist for every change, whether or not it becomes a pull request.

- [ ] `./gradlew check` passes on the final state of this change.
- [ ] Tests are added or updated. A bug fix has a test that fails without the fix. No test uses the network.
- [ ] What the JVM tests cannot show of this change was tested on an emulator with the classes that cover it (docs/testing.md, When to run them), or there is nothing of the kind. The whole emulator suite runs before a release.
- [ ] I searched all the documents for what this changes in behaviour, settings or design, and corrected each place. Pages for users (`PRIVACY.md`, `README.md`, Help) are still true and easy to read.
- [ ] The change does only what the task needs, reuses what exists, and adds no interface with a single implementation unless a test fake needs it.
- [ ] Accessibility, security and performance checklists in `docs/quality.md` hold for what changed.
- [ ] Every user-visible string is a resource. Text is UK English with Oxford spelling and uses plain hyphens only.
- [ ] No new library, or the owner approved it and the licence check, which records its licence, passes.
- [ ] A changed dependency, plugin or Gradle version has its checksums, added and checked as `docs/testing.md` says (Dependency checksums), or none changed.
- [ ] No frozen contract is changed without the owner's approval, and no generated file is edited by hand.
- [ ] No keys, builds, local configuration or design files are committed.
- [ ] I reviewed my own change critically before opening this pull request.
- [ ] Every claim under Evidence cites a file and line, or a command and its output.
- [ ] Departures from the documents and open issues are listed above.
- [ ] Scratch files are removed, and nothing I started is left running.
