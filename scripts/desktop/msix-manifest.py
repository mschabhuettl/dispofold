#!/usr/bin/env python3
"""Fills the MSIX manifest template (desktop-shell/windows/AppxManifest.xml).

Usage: msix-manifest.py <template> <version x.y.z> <out> [U|V]
The package identity comes from the environment: MS_PACKAGE_IDENTITY_NAME, MS_PUBLISHER_ID (CN=...),
MS_PUBLISHER_DISPLAY_NAME. Prints none of them. The Store refuses a first version section of 0 and keeps the fourth
for itself, so x.y.z becomes (x+1).y.z.0: above every earlier package also after 1.0.0. The program itself keeps
showing x.y.z.
Variant U (default) keeps the lines of the template marked <!--U-->: file system write virtualization off. Variant V
(the fallback) drops them: virtualization on, without the restricted capability unvirtualizedResources.
"""
import os
import re
import sys
from pathlib import Path
from xml.sax.saxutils import escape

KEYS = {"IDENTITY_NAME": "MS_PACKAGE_IDENTITY_NAME", "PUBLISHER": "MS_PUBLISHER_ID",
        "PUBLISHER_DISPLAY_NAME": "MS_PUBLISHER_DISPLAY_NAME"}


def package_version(version: str) -> str:
    m = re.match(r"(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)\Z", version)
    if not m:
        raise SystemExit(f"version must be x.y.z, not {version!r}")
    parts = [int(m[1]) + 1, int(m[2]), int(m[3])]
    if any(p > 65535 for p in parts):
        raise SystemExit("a version section is above 65535")
    return ".".join(map(str, parts)) + ".0"


def main() -> None:
    if len(sys.argv) not in (4, 5):
        raise SystemExit(__doc__)
    template, version, out = Path(sys.argv[1]), sys.argv[2], Path(sys.argv[3])
    variant = sys.argv[4] if len(sys.argv) == 5 else "U"
    if variant not in ("U", "V"):
        raise SystemExit(f"variant must be U or V, not {variant!r}")
    values = {"VERSION": package_version(version)}
    for key, env in KEYS.items():
        value = os.environ.get(env, "").strip()
        if not value:
            raise SystemExit(f"{env} is not set")
        values[key] = value
    if not values["PUBLISHER"].startswith("CN="):
        raise SystemExit("MS_PUBLISHER_ID must start with CN=")
    text = template.read_text(encoding="utf-8")
    if variant == "V":
        text = "".join(line for line in text.splitlines(keepends=True) if "<!--U-->" not in line)
    text = re.sub(r"\{\{([A-Z_]+)\}\}", lambda m: escape(values[m[1]], {'"': "&quot;"}), text)
    out.write_text(text, encoding="utf-8")


if __name__ == "__main__":
    main()
