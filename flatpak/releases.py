#!/usr/bin/env python3
"""Keeps the <releases> of the metainfo file equal to the versions in CHANGELOG.md.

Usage: flatpak/releases.py --write   writes the list into flatpak/io.github.mschabhuettl.Dispofold.metainfo.xml
       flatpak/releases.py --check   ends with 1 when the file holds another list (run in CI)

A version is a heading "## x.y.z (yyyy-mm-dd)" of the change log; "## Unveröffentlicht" is left out. Each release
links to its section of the change log on the project's site.
"""
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
METAINFO = ROOT / "flatpak" / "io.github.mschabhuettl.Dispofold.metainfo.xml"
NOTES = "https://github.com/mschabhuettl/dispofold/releases/tag/v{0}"


def releases():
    found = re.findall(r"^## (\d+\.\d+\.\d+) \((\d{4}-\d{2}-\d{2})\)$", (ROOT / "CHANGELOG.md").read_text(), re.M)
    lines = ["  <releases>"]
    for version, date in found:
        lines.append(f'    <release version="{version}" date="{date}">')
        lines.append(f'      <url type="details">{NOTES.format(version)}</url>')
        lines.append("    </release>")
    lines.append("  </releases>")
    return "\n".join(lines)


def main():
    text = METAINFO.read_text()
    new = re.sub(r"  <releases>.*?</releases>", lambda _: releases(), text, count=1, flags=re.S)
    if sys.argv[1:] == ["--write"]:
        METAINFO.write_text(new)
    elif sys.argv[1:] == ["--check"]:
        if new != text:
            sys.exit("the releases of the metainfo file differ from CHANGELOG.md: run flatpak/releases.py --write")
    else:
        sys.exit("usage: releases.py --write | --check")


if __name__ == "__main__":
    main()
