#!/usr/bin/env python3
"""The signing key of the package sources only in jobs that run no build code (docs/release.md, "Paketquellen"):
secrets.PACKAGES_GPG_KEY may appear in .github/workflows/release.yml in the job package-repo only, and in no other
workflow. Usage: scripts/release/check-key-jobs.py"""
import pathlib
import re
import sys

ALLOWED = {("release.yml", "package-repo")}
root = pathlib.Path(__file__).resolve().parents[2] / ".github" / "workflows"
found = set()
for wf in sorted(root.glob("*.yml")):
    job = None
    for line in wf.read_text(encoding="utf-8").splitlines():
        m = re.match(r"^  ([A-Za-z0-9_-]+):\s*$", line)
        if m:
            job = m.group(1)
        if "secrets.PACKAGES_GPG_KEY" in line and not line.lstrip().startswith("#"):
            found.add((wf.name, job))
wrong = sorted(found - ALLOWED)
if wrong:
    sys.exit("PACKAGES_GPG_KEY in jobs that build: " + ", ".join(f"{w}/{j}" for w, j in wrong))
if not found:
    sys.exit("PACKAGES_GPG_KEY is used nowhere: the job package-repo cannot sign")
print("PACKAGES_GPG_KEY only in: " + ", ".join(f"{w}/{j}" for w, j in sorted(found)))
