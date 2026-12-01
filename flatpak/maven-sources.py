#!/usr/bin/env python3
"""Lists a Maven local repository as flatpak-builder sources, so that the backend builds offline in the sandbox.

Usage: flatpak/maven-sources.py <local repository> <output.json>

The repository is the one a build with an empty -Dmaven.repo.local filled (flatpak/generate-sources.sh runs it).
Every artifact file becomes a "file" source with its Maven Central URL and SHA-256, placed at the same path below
maven-repo/ in the build folder. Maven's bookkeeping files (_remote.repositories, *.lastUpdated, metadata of a
repository, stored checksums) are left out: offline, Maven takes the files as installed locally. A file that came from another
repository than Central stops the script.
"""
import hashlib
import json
import sys
from pathlib import Path

CENTRAL = "https://repo.maven.apache.org/maven2/"
SKIP_NAMES = {"_remote.repositories", "resolver-status.properties"}
# checksums Maven stored next to some files: not needed offline, and not always the bytes the server sends
SKIP_SUFFIXES = (".lastUpdated", ".sha1", ".md5", ".sha256", ".sha512", ".asc")


def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for block in iter(lambda: f.read(1 << 20), b""):
            h.update(block)
    return h.hexdigest()


def origins(repo):
    """File name -> repository id, from the _remote.repositories files ("name>id=")."""
    found = {}
    for marker in repo.rglob("_remote.repositories"):
        for line in marker.read_text().splitlines():
            if line.startswith("#") or ">" not in line:
                continue
            name, rest = line.split(">", 1)
            found[marker.parent / name] = rest.rstrip("=")
    return found


def main():
    repo = Path(sys.argv[1]).resolve()
    out = Path(sys.argv[2])
    where = origins(repo)
    sources = []
    for f in sorted(p for p in repo.rglob("*") if p.is_file()):
        if f.name in SKIP_NAMES or f.name.endswith(SKIP_SUFFIXES) or f.name.startswith("maven-metadata"):
            continue
        origin = where.get(f)
        if origin not in ("central", None):
            sys.exit(f"{f.relative_to(repo)} came from the repository {origin}, not from Central")
        rel = f.relative_to(repo).as_posix()
        sources.append({"type": "file", "url": CENTRAL + rel, "sha256": sha256(f),
                        "dest": "maven-repo/" + str(Path(rel).parent), "dest-filename": f.name})
    out.write_text(json.dumps(sources, indent=1) + "\n")
    print(f"{len(sources)} files from {repo}")


if __name__ == "__main__":
    main()
