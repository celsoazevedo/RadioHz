#!/usr/bin/env python3
"""Lists the libraries, plugins and tools that have a newer stable version, then the known security
faults of every file the build downloads. docs/release.md (Library updates) says when to run it and
what to do with what it finds. It changes nothing.

Run it from the repository root, with Python 3.11 or later, and JAVA_HOME and ANDROID_HOME set as
for any build:

    python3 scripts/check-library-updates.py

Versions come from the version catalogue, the Gradle wrapper and the workflows; the newest ones from
the repositories the build uses, from Gradle and from GitHub. The faults come from OSV (osv.dev),
which is sent the names and versions in gradle/verification-metadata.xml. Gradle says which of them
ship in the app: the play flavour's, as it has every library of the foss flavour and Google's Cast.

It does not look at the Android platform, its build tools, the JDK or newer versions of the libraries
that others bring in, nor for faults of Gradle itself and of the workflows' actions. The metadata file
keeps the entries of versions no longer used, so their faults stay listed as the build's.

It ends with an error when something could not be checked, never as if all were well.
"""

import json
import re
import subprocess
import sys
import tomllib
import urllib.error
import urllib.request
import xml.etree.ElementTree as ElementTree
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

REPOSITORIES = (
    "https://dl.google.com/dl/android/maven2/",
    "https://repo.maven.apache.org/maven2/",
)
# Asked for plugins alone, as it soon refuses many requests.
PLUGIN_REPOSITORY = "https://plugins.gradle.org/m2/"
# The Android jars of Robolectric, whose versions Robolectric itself asks for.
FOLLOWS_ANOTHER = {"org.robolectric:android-all-instrumented"}
UNSTABLE = re.compile(r"alpha|beta|rc|dev|snapshot|eap|preview|-m\d", re.IGNORECASE)

failures = []


def read(address, body=None):
    headers = {"Content-Type": "application/json"} if body else {}
    data = json.dumps(body).encode() if body else None
    request = urllib.request.Request(address, data, headers)
    with urllib.request.urlopen(request, timeout=30) as answer:
        return answer.read()


def order(version):
    """Sorts versions by their numbers, a release after its own release candidates."""
    numbers = re.findall(r"\d+", UNSTABLE.split(version)[0])
    return [int(number) for number in numbers], not UNSTABLE.search(version)


def catalogue():
    """The version in use of each library and plugin that names one, by its Maven coordinates."""
    file = tomllib.loads(Path("gradle/libs.versions.toml").read_text())
    used = {}
    for entry in file["libraries"].values():
        if "version" in entry:
            used[entry["module"]] = file["versions"][entry["version"]["ref"]]
    for entry in file["plugins"].values():
        marker = f"{entry['id']}:{entry['id']}.gradle.plugin"
        used[marker] = file["versions"][entry["version"]["ref"]]
    return {name: version for name, version in used.items() if name not in FOLLOWS_ANOTHER}


def newest_in_maven(name):
    """The newest stable version in any repository, as some hold only a plugin's old versions."""
    group, artifact = name.split(":")
    versions = []
    plugin = artifact.endswith(".gradle.plugin")
    for repository in (*REPOSITORIES, PLUGIN_REPOSITORY) if plugin else REPOSITORIES:
        path = f"{group.replace('.', '/')}/{artifact}/maven-metadata.xml"
        try:
            metadata = ElementTree.fromstring(read(repository + path))
        except urllib.error.HTTPError as error:
            if error.code == 404:
                continue
            raise
        versions += [element.text for element in metadata.iter("version")]
    return max((v for v in versions if not UNSTABLE.search(v)), key=order)


def newest_gradle(_):
    return json.loads(read("https://services.gradle.org/versions/current"))["version"]


def newest_action(name):
    owner, repository = name.split("/")[:2]
    address = f"https://api.github.com/repos/{owner}/{repository}/releases/latest"
    return json.loads(read(address))["tag_name"].removeprefix("v")


def in_use():
    """Each name in use, with its version and what finds its newest one."""
    for name, version in catalogue().items():
        yield name, version, newest_in_maven
    wrapper = Path("gradle/wrapper/gradle-wrapper.properties").read_text()
    yield "Gradle", re.search(r"gradle-([\d.]+)-", wrapper).group(1), newest_gradle
    actions = set()
    for workflow in Path(".github/workflows").glob("*.yml"):
        actions.update(re.findall(r"uses: ([^\s@]+)@\S+(?: # v?([\d.]+))?", workflow.read_text()))
    for name, version in sorted(actions):
        yield name, version, newest_action


def newest(use):
    name, version, find = use
    try:
        return name, version, find(name)
    except Exception as error:
        failures.append(f"{name}: {error}")
        return name, version, None


def print_updates():
    with ThreadPoolExecutor(12) as pool:
        found = list(pool.map(newest, in_use()))
    checked = [use for use in found if use[2]]
    behind = [use for use in checked if order(use[2]) > order(use[1])]
    print(f"Newer stable versions: {len(behind)} of {len(checked)} checked")
    for name, version, latest in sorted(behind):
        print(f"  {name}  {version or 'no version named'} -> {latest}")


def shipped():
    """The libraries of the play release, as group:name:version, in the versions Gradle settles on."""
    command = ["./gradlew", "-q", ":app:dependencies", "--configuration", "playReleaseRuntimeClasspath"]
    tree = subprocess.run(command, check=True, stdout=subprocess.PIPE, text=True).stdout
    found = set()
    for group, name, asked, settled in re.findall(r"--- ([\w.-]+):([\w.-]+)(?::(\S+))?(?: -> (\S+))?", tree):
        found.add(f"{group}:{name}:{settled or asked}")
    if not found:
        raise RuntimeError("Gradle listed no library")
    return found


def faults(components):
    """The identifiers of the known faults of each of [components] that has any."""
    queries = [
        {"package": {"ecosystem": "Maven", "name": f"{group}:{name}"}, "version": version}
        for group, name, version in components
    ]
    results = []
    for start in range(0, len(queries), 500):
        body = {"queries": queries[start : start + 500]}
        results += json.loads(read("https://api.osv.dev/v1/querybatch", body))["results"]
    if any("next_page_token" in result for result in results):
        raise RuntimeError("OSV gave only a part of a list")
    return {
        ":".join(component): [fault["id"] for fault in result["vulns"]]
        for component, result in zip(components, results, strict=True)
        if result.get("vulns")
    }


def print_faults():
    metadata = Path("gradle/verification-metadata.xml").read_text()
    pattern = r'<component group="([^"]+)" name="([^"]+)" version="([^"]+)"'
    components = sorted(set(re.findall(pattern, metadata)))
    try:
        with_faults, in_app = faults(components), shipped()
    except Exception as error:
        failures.append(f"Known faults: {error}")
        return
    print(f"\nKnown faults, of {len(components)} libraries and tools (https://osv.dev/<identifier>)")
    for title, wanted in (("In the app", True), ("In the build and its tests only", False)):
        listed = {name: ids for name, ids in with_faults.items() if (name in in_app) == wanted}
        print(f"  {title}: {len(listed)}")
        for name, ids in listed.items():
            print(f"    {name}  {', '.join(ids)}")


print_updates()
print_faults()
if failures:
    sys.stdout.flush()
    print("\nNot checked:", *failures, sep="\n  ", file=sys.stderr)
    sys.exit(1)
