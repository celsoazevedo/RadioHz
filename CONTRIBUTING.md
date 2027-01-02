# Contributing to RadioHz

These rules bind everyone who changes the repository: the owner, contributors, and the AI agents of both. Each rule ends with a check you can run against your own change.

Contributions are licensed under the MIT License, like the project.

## Before you start

- Read [docs/README.md](docs/README.md) and the documents for the area you are changing. They are the specification.
- A feature that is not in the documentation needs the owner's approval first. Open an issue and wait for it.
- Library versions in the version catalogue may be newer than what you know. Read the real API of the version in the catalogue before using it.

## Workflow for a change

1. **Read the documents** for the area, and the code you will touch.
2. **Verify instead of assuming.** Read the code and the library source, run it, test it. Write down the file and line, or the command and its output, behind each thing you rely on.
3. **Make the smallest change** that does the job.
4. **Add or update tests.** A bug fix starts with a test that fails without the fix.
5. **Update the documents** in the same change if behaviour, settings or design changed. Leave `CHANGELOG.md` alone: its entries are written at the release.
6. **Review your own change critically**: read the whole diff as a reviewer would, against these rules and the documents.
7. **Run `./gradlew check`.** It must pass. Anywhere but on macOS on Apple silicon, add `-Proborazzi.test.verify=false`, which leaves the screenshots to CI, and say so in your report.
8. **Report with evidence.** Go through the checklist in [.github/pull_request_template.md](.github/pull_request_template.md), the one checklist for every change. Say what you checked and how, list any departure from the documents and any open issue.

## The rules

1. **Follow the documentation.** It says how the app works. Code and documentation must agree. A feature that is not in the documentation needs the owner's approval first.
   *Check:* every behaviour your change adds or alters is described in `docs/`, or you have the owner's approval in writing.

2. **Verify; do not assume.** Read the code and the library source, run it, test it. A report cites the file and line, or the command and its output, for each claim.
   *Check:* each claim in your report has a file and line, or a command and its output, next to it.

3. **Review your own change critically** before calling it finished.
   *Check:* you have read the full diff once more, looking for mistakes, and your report says what you checked.

4. **Write the simplest code** that does the job and follows these rules. No interface with a single implementation unless a test fake needs it.
   *Check:* every new interface has at least two implementations, or one plus a test fake. No layer, option or abstraction exists without a present use.

5. **Change only what the task needs.**
   *Check:* every changed line serves the task. No unrelated renames, reformatting or clean-ups.

6. **Reuse before writing.** One implementation of each thing. Anything used twice is shared.
   *Check:* you searched for an existing function, component or string before adding one, and nothing in your change duplicates existing code.

7. **Update the documentation in the same change** when behaviour, settings or design change.
   *Check:* you searched all the documents for what you changed, not only the one on its area, and the diff corrects each place that is no longer true. If what leaves the phone or what is stored changed, `PRIVACY.md` is still true. Pages for users follow [docs/text.md](docs/text.md#pages-for-users).

8. **Update and add tests with every change.** A bug fix starts with a failing test. Tests never use the network.
   *Check:* the diff includes tests; for a bug fix, the new test fails without the fix. No test opens a real network connection. See [docs/testing.md](docs/testing.md).

9. **One command runs every check** (`./gradlew check`). A change is done when it passes.
   *Check:* you ran `./gradlew check` on the final state of the change and it passed. Quote the result.

10. **Accessibility.** WCAG 2.2 AA; TalkBack labels and order; 48 dp targets; text to 200%; Android's contrast and animation settings; colour never the only signal.
    *Check:* the accessibility checklist in [docs/quality.md](docs/quality.md) holds for every screen you touched.

11. **Performance.** Assume long lists: 100,000 history rows, thousands of stations. Page, index, size images, keep work off the main thread.
    *Check:* the performance checklist in [docs/quality.md](docs/quality.md) holds for your change.

12. **Security.** Network data is untrusted.
    *Check:* the security checklist in [docs/quality.md](docs/quality.md) holds for your change.

13. **Data.** Local first; go easy on radio-browser.
    *Check:* screens read from the database only, and every request follows the rules and numbers in [docs/data.md](docs/data.md).

14. **No other network use.** The app contacts only radio-browser, station streams and their playlists, station logos, the pictures stations send for songs and the documents on Bauer Media's server that name them for its stations, both fetched as logos are and only while the user has switched Song artwork on, and the Icecast directory's list at dir.xiph.org, only while the user has switched the Icecast directory on, through the one HTTP client factory; and, for casting, the devices it casts to on the local network, from the files the forbidden-routes test names. The one exception is Google's Cast library, in the Google Play version only.
    *Check:* your change adds no host, no network library and no route to the network outside the client factory and casting's local-network files, and fetches a song's picture, or the document that names it, only as a logo is, while Song artwork is on. The forbidden-routes test passes.

15. **Text.** UK English with Oxford spelling. Short and direct everywhere. Plain hyphens (-) only: no em dashes or en dashes in anything that goes to the repository, including text in the app. Comments say what the code does, and why it must be so; never what changed. Text in the app is short and formal.
    *Check:* your change follows [docs/text.md](docs/text.md), and the typography check passes.

16. **Translatable.** Every string the user sees is a resource. No joined-up fragments; plurals and formats done properly.
    *Check:* no user-visible literal in code; plurals use plural resources; values go in through placeholders; a new string is translated, or listed as not yet translated; see the translation rules in [docs/text.md](docs/text.md).

17. **Dependencies.** Open source under a permissive licence (or MPL-2.0), and worth their weight. The one exception is Google's Cast library, in the Google Play version only. A new library needs approval and is recorded with its licence. Those in use are kept up to date as [docs/release.md](docs/release.md#library-updates) says.
    *Check:* you added no library, or you have the owner's approval. The licence check passes, which records every library with its licence ([docs/architecture.md](docs/architecture.md#libraries-and-their-licences)). If you changed a dependency, a plugin or Gradle, you added the new checksums with `scripts/write-dependency-checksums.sh`, from an empty Gradle home, and checked each against its repository ([docs/testing.md](docs/testing.md#dependency-checksums)).

18. **Leave alone:** frozen contracts (without approval), generated files (regenerate them), and anything outside the task.
    *Check:* the diff does not touch a contract listed in [docs/architecture.md](docs/architecture.md) without approval, edits no generated file by hand, and stays inside the task.

19. **Never commit** keys, builds or design files.
    *Check:* `git status` and the diff show no signing keys, keystores, APKs, bundles, build output, local configuration or design files.

## References

- radio-browser.info's own documentation and rules for client apps are the authority for how its API is used.
- RadioDroid (github.com/segler-alex/RadioDroid, GPLv3) is radio-browser's own Android app. When in doubt about how to use the API or handle a stream, read how it does it. It is a reference for behaviour, not for current Android APIs. **Never copy its code**: not a function, not a few lines, not a translation into Kotlin. Its code is under the GPL and is not ours to relicense, so copied code would bind RadioHz to its licence. Always write RadioHz's own code.
