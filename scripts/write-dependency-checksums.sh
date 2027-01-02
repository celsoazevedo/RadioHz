#!/bin/sh
# Adds to gradle/verification-metadata.xml the SHA-256 of every file the build downloads that it
# lacks, keeping every entry already there. Run it from the repository root after any change of a
# dependency, a plugin or Gradle, then check the new entries as docs/testing.md says ("Dependency
# checksums").
#
# Gradle writes, and checks, only the files it reads from its download cache. A Gradle user home
# that has built the app before keeps each dependency's resolved metadata and does not read the
# parent POMs and BOMs behind it again, so a run there leaves them out, and a clean machine then
# fails. This script therefore builds with a new, empty Gradle user home, deleted at the end, and
# without a daemon, so that nothing is left running. It downloads every dependency, runs every JVM
# test and builds both releases, so it takes longer than a first ./gradlew check. JAVA_HOME and
# ANDROID_HOME are set as for any build.
#
# The tasks are those a contributor, CI and a release run, so that each configuration they resolve
# is resolved here. With ANDROID_SERIAL naming a running emulator, the emulator tests run too, for
# the files only they resolve (the test orchestrator and the Android Gradle plugin's test
# platform). Other systems' files are not added: docs/testing.md says which, and how.
#
# --continue: a task that fails, such as a test failing under load, does not stop the tasks that do
# not depend on it, so they still resolve what they read. Gradle writes the file whether the build
# passes or fails, and the build still fails, so this script does too: run it again until it passes
# (docs/testing.md says why).
set -eu

home=$(mktemp -d "${TMPDIR:-/tmp}/gradle-user-home.XXXXXX")
trap 'rm -rf "$home"' EXIT
trap 'exit 1' HUP INT TERM

set -- check assembleRelease bundlePlayRelease assembleDebug assembleFossDebugAndroidTest \
    assemblePlayDebugAndroidTest koverHtmlReportFossDebug koverHtmlReportPlayDebug librarySources
if [ -n "${ANDROID_SERIAL:-}" ]; then
    set -- "$@" connectedFossDebugAndroidTest
fi

GRADLE_USER_HOME="$home" ./gradlew --no-daemon --rerun-tasks --continue --write-verification-metadata sha256 "$@"
