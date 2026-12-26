"""Stops a release whose version is already published or lacks a text for players, and writes its notes.

It prints the version, which is that of the first entry of the changelog.

Usage: changelog.py <changelog.json> <published tags, one per line> <owner/repo> <notes.md>
"""

import json
import re
import sys
from pathlib import Path

# What Google Play accepts in each language.
MAX_TEXT = 500


def numbers(version):
    """To compare versions, because 1.10.0 comes after 1.9.0."""
    if not re.fullmatch(r"\d+\.\d+\.\d+", version):
        sys.exit(f"{version} is not a version like 1.1.0")
    return tuple(map(int, version.split(".")))


if __name__ == "__main__":
    changelog, tags, repo, notes = sys.argv[1:]
    entries = json.loads(Path(changelog).read_text())
    if not entries:
        sys.exit("The changelog is empty")
    for entry in entries:
        for language in ("es", "en"):
            text = entry.get(language, "")
            if not text.strip():
                sys.exit(f"{entry['version']} has no text in '{language}'")
            if len(text) > MAX_TEXT:
                sys.exit(f"The text of {entry['version']} in '{language}' has {len(text)} characters, over {MAX_TEXT}")
    versions = [numbers(entry["version"]) for entry in entries]
    if versions != sorted(set(versions), reverse=True):
        sys.exit("The changelog does not go from the newest version to the oldest")
    version = entries[0]["version"]
    published = [tag.removeprefix("v") for tag in Path(tags).read_text().split()]
    if version in published:
        sys.exit(f"{version} is already published. Write the entry of the next version")
    previous = max(published, key=numbers)
    Path(notes).write_text(
        f"{entries[0]['en']}\n\n[All commits](https://github.com/{repo}/compare/v{previous}...v{version})\n"
    )
    print(version)
