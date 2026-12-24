#!/usr/bin/env python3
"""Updates gradle/verification-metadata.xml, Gradle's dependency verification checksums (#195).

Run it from anywhere after changing a dependency, a plugin or the Gradle wrapper, or on a
Dependabot Gradle pull request, then review and commit the diff:

    python3 gradle/update-verification-metadata.py

On Dependabot's Gradle pull requests, .github/workflows/dependabot-verification.yml runs it on
Linux and pushes the result to the pull request's branch.

It runs every Gradle task the CI workflows and actions run (read from .github), with the SBOM
init script, so that configurations resolved only while a task runs (lint, ktlint, detekt,
Roborazzi, CycloneDX) are recorded as well as the ones `help` resolves. Gradle records what it
resolves on this machine: on a Mac that is aapt2's -osx jar only, so the script then adds the
aapt2 jar of the other platform (Linux runs CI) after checking it against Google Maven's .sha256.

Gradle adds entries and never removes them. To prune versions no longer used, delete the file and
run the script again. A changed checksum for a version that didn't change is a red flag: find out
why before committing it.
"""

import hashlib
import pathlib
import re
import subprocess
import sys
import urllib.request

ROOT = pathlib.Path(__file__).resolve().parent.parent
METADATA = ROOT / "gradle" / "verification-metadata.xml"
SBOM_INIT = ".github/sbom/cyclonedx.init.gradle.kts"
AAPT2_PLATFORMS = ("linux", "osx")
GOOGLE_MAVEN = "https://dl.google.com/dl/android/maven2/com/android/tools/build/aapt2"


def ci_tasks() -> list[str]:
    """The tasks of every `./gradlew` line in .github's workflows and composite actions."""
    files = sorted((ROOT / ".github").glob("workflows/*.yml")) + sorted((ROOT / ".github").glob("actions/*/action.yml"))
    tasks: list[str] = []
    for path in files:
        lines = path.read_text().splitlines()
        i = 0
        while i < len(lines):
            match = re.match(r"^(\s*)(?:-\s+)?run:\s*(.*)$", lines[i])
            i += 1
            if not match:
                continue
            indent = len(match.group(1))
            command = [match.group(2)]
            # A folded (>-) or literal (|) block: the lines indented deeper than `run:`.
            while i < len(lines) and lines[i].strip() and len(lines[i]) - len(lines[i].lstrip()) > indent:
                command.append(lines[i].strip())
                i += 1
            text = " ".join(command)
            if "./gradlew" not in text:
                continue
            words = text.split("./gradlew", 1)[1].split()
            skip_next = False
            for word in words:
                if skip_next:
                    skip_next = False
                elif word == "--init-script":
                    skip_next = True
                elif not word.startswith("-") and word not in tasks:
                    tasks.append(word)
    return tasks


def write_metadata(tasks: list[str]) -> int:
    command = [
        str(ROOT / "gradlew"),
        "--write-verification-metadata", "sha256",
        "--no-configuration-cache",
        # Resolve as a runner with an empty cache does: a cached pom can hide the .module file
        # another repository (the plugin portal) serves for the same version.
        "--refresh-dependencies",
        # A failing test doesn't stop the other tasks from resolving what they need.
        "--continue",
        "--init-script", SBOM_INIT,
        "help", *tasks,
    ]
    print("Running:", " ".join(command), flush=True)
    return subprocess.run(command, cwd=ROOT, check=False).returncode


def sha256_of(url: str) -> str:
    with urllib.request.urlopen(url) as response:  # noqa: S310 (a fixed https host)
        return hashlib.sha256(response.read()).hexdigest()


def add_aapt2_platforms() -> None:
    """Adds the aapt2 jars Gradle didn't resolve here, so CI on Linux and a Mac both verify."""
    text = METADATA.read_text()
    pattern = re.compile(
        r'(<component group="com\.android\.tools\.build" name="aapt2" version="([^"]+)">)(.*?)(\n\s*</component>)',
        re.S,
    )

    def fill(match: re.Match[str]) -> str:
        head, version, body, tail = match.groups()
        for platform in AAPT2_PLATFORMS:
            name = f"aapt2-{version}-{platform}.jar"
            if f'name="{name}"' in body:
                continue
            url = f"{GOOGLE_MAVEN}/{version}/{name}"
            actual = sha256_of(url)
            with urllib.request.urlopen(url + ".sha256") as response:  # noqa: S310
                published = response.read().decode().split()[0]
            if actual != published:
                sys.exit(f"{name}: downloaded sha256 {actual} != published {published}")
            print(f"Adding {name} {actual}")
            body += (
                f'\n         <artifact name="{name}">'
                f'\n            <sha256 value="{actual}" origin="Google Maven, checked against its .sha256"/>'
                "\n         </artifact>"
            )
        return head + body + tail

    METADATA.write_text(pattern.sub(fill, text))


def main() -> None:
    tasks = ci_tasks()
    if len(tasks) < 10:
        sys.exit(f"Found only {len(tasks)} tasks in .github: has the workflow layout changed?")
    status = write_metadata(tasks)
    if not METADATA.is_file():
        sys.exit("Gradle wrote no verification metadata")
    add_aapt2_platforms()
    if status != 0:
        print(f"Gradle exited with {status} (a failing task?): check that every task above ran.")
    print(f"Updated {METADATA.relative_to(ROOT)}: review the diff before committing it.")


if __name__ == "__main__":
    main()
