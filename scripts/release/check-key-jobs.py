#!/usr/bin/env python3
"""The signing key of the package sources only in the job that runs no build code (docs/release.md,
"Paketquellen"): secrets.PACKAGES_GPG_KEY (also written secrets['PACKAGES_GPG_KEY']) may appear in
.github/workflows/release.yml in the job package-repo only, and in no other workflow (*.yml, *.yaml). Anything that
hands every secret to code, `secrets: inherit`, toJSON(secrets) or secrets[<expression>], is refused everywhere.
Usage: scripts/release/check-key-jobs.py [--self-test]"""
import pathlib
import re
import sys
import tempfile

KEY = "PACKAGES_GPG_KEY"
ALLOWED = {("release.yml", "package-repo")}
JOB = re.compile(r"^  ([A-Za-z0-9_-]+):\s*(#.*)?$")
NAMED = re.compile(r"""secrets\s*(?:\.\s*([A-Za-z0-9_]+)|\[\s*(['"])([A-Za-z0-9_]+)\2\s*\])""")
EVERY = re.compile(r"secrets\s*:\s*inherit\b|tojson\s*\(\s*secrets\s*\)|secrets\s*\[(?!\s*['\"][A-Za-z0-9_]+['\"]\s*\])",
                   re.IGNORECASE)


def check(root):
    """Problems of the workflows in root, and where the key is used."""
    problems, found = [], set()
    for wf in sorted(list(root.glob("*.yml")) + list(root.glob("*.yaml"))):
        job, in_jobs = None, False
        for n, line in enumerate(wf.read_text(encoding="utf-8").splitlines(), 1):
            if line.lstrip().startswith("#"):
                continue
            code = line
            if re.match(r"^jobs:\s*(#.*)?$", line):
                in_jobs = True
                continue
            if re.match(r"^\S", line):
                in_jobs = False
            m = JOB.match(line)
            if in_jobs and m:
                job = m.group(1)
            if EVERY.search(code):
                problems.append(f"{wf.name}:{n}: hands every secret on ({code.strip()})")
            for m in NAMED.finditer(code):
                if (m.group(1) or m.group(3)) == KEY:
                    found.add((wf.name, job))
    wrong = sorted(found - ALLOWED, key=str)
    if wrong:
        problems.append(f"{KEY} in jobs that build: " + ", ".join(f"{w}/{j}" for w, j in wrong))
    return problems, found


def self_test():
    """Each planted use is found; the allowed one passes."""
    ok_job = "jobs:\n  package-repo:\n    steps:\n      - env:\n          K: ${{ secrets.PACKAGES_GPG_KEY }}\n"
    cases = {
        "allowed": ("release.yml", ok_job, False),
        "dot in another job": ("release.yml", ok_job + "  desktop-linux:\n    steps:\n      - env:\n"
                               "          K: ${{ secrets.PACKAGES_GPG_KEY }}\n", True),
        "brackets": ("release.yml", ok_job + "  build:\n    steps:\n      - env:\n"
                     "          K: ${{ secrets['PACKAGES_GPG_KEY'] }}\n", True),
        "job head with a comment": ("release.yml", ok_job + "  build: # builds\n    steps:\n      - env:\n"
                                    "          K: ${{ secrets.PACKAGES_GPG_KEY }}\n", True),
        "yaml file": ("other.yaml", ok_job, True),
        "inherit": ("release.yml", ok_job + "  arm:\n    uses: ./x.yml\n    secrets: inherit\n", True),
        "toJSON": ("release.yml", ok_job + "  b:\n    steps:\n      - run: echo '${{ toJSON(secrets) }}'\n", True),
        "expression index": ("release.yml", ok_job + "  b:\n    steps:\n      - env:\n"
                             "          K: ${{ secrets[format('{0}', 'X')] }}\n", True),
    }
    failed = False
    for name, (file, text, expect) in cases.items():
        with tempfile.TemporaryDirectory() as d:
            root = pathlib.Path(d)
            (root / file).write_text(text, encoding="utf-8")
            if file != "release.yml":
                (root / "release.yml").write_text(ok_job, encoding="utf-8")
            problems, _ = check(root)
            if bool(problems) != expect:
                failed = True
                print(f"FAIL: {name}: {'not found' if expect else problems}")
            else:
                print(f"ok: {name}: {'found' if expect else 'passes'}")
    sys.exit(1 if failed else 0)


if __name__ == "__main__":
    if sys.argv[1:] == ["--self-test"]:
        self_test()
    problems, found = check(pathlib.Path(__file__).resolve().parents[2] / ".github" / "workflows")
    if problems:
        sys.exit("\n".join(problems))
    if not found:
        sys.exit(f"{KEY} is used nowhere: the job package-repo cannot sign")
    print(f"{KEY} only in: " + ", ".join(f"{w}/{j}" for w, j in sorted(found)) + "; no workflow hands every secret on")
