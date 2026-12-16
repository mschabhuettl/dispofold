#!/usr/bin/env python3
"""The signing key of the package sources only in the job that runs no build code (docs/release.md,
"Paketquellen"): secrets.PACKAGES_GPG_KEY (also written secrets['PACKAGES_GPG_KEY'], in any case, as GitHub
ignores the case of secret names) may appear in .github/workflows/release.yml in the job package-repo only, and in
no other workflow (*.yml, *.yaml). Anything that hands more than named secrets to code is refused everywhere:
`secrets: inherit`, and in an expression `secrets` not followed by .NAME or ['NAME'] (toJSON(secrets),
secrets[<expression>], secrets.*, a bare secrets).
No cache of a Maven repository (~/.m2/repository, the Flatpak lists' ~/flatpak-m2) in the workflows that build
what a release ships (SHIPPING): other runs fill such a cache, so a release builds from fresh downloads. Only where it
is off in the release: the step with `if: ${{ !inputs.publish }}` or `if: ${{ !inputs.release }}` (the release calls
with publish, the CI and the Flatpak with release), or a job that does not run when called (`inputs.version == ''` in
its condition).
The Maven of the wrapper: in no workflow a cache of the unpacked folder (~/.m2/wrapper), which the wrapper would start
unchecked; only the cache of its archive (~/.cache/dispofold-maven) with the key ZIP_KEY and no restore-keys, also in
a release, as scripts/fetch-maven.sh checks the archive against the sum of the properties on every run.
Usage: scripts/release/check-key-jobs.py [--self-test]"""
import pathlib
import re
import sys
import tempfile

KEY = "PACKAGES_GPG_KEY"
SHIPPING = {"release.yml", "desktop-packages.yml", "appimage.yml", "msix.yml", "snap.yml", "flatpak.yml"}
BRANCH_ONLY = ("!inputs.publish", "!inputs.release")
NOT_CALLED = "inputs.version == ''"
ZIP_KEY = "maven-zip-${{ hashFiles('backend/.mvn/wrapper/maven-wrapper.properties') }}"
ALLOWED = {("release.yml", "package-repo")}
JOB = re.compile(r"""^  (["']?)([A-Za-z0-9_-]+)\1:\s*(#.*)?$""")
NAMED = re.compile(r"""\bsecrets\s*(?:\.\s*([A-Za-z0-9_]+)|\[\s*(['"])([A-Za-z0-9_]+)\2\s*\])""", re.IGNORECASE)
INHERIT = re.compile(r"\bsecrets\s*:\s*inherit\b", re.IGNORECASE)
EXPRESSION = re.compile(r"\$\{\{(.*?)\}\}")
# secrets in an expression without a plain name after it
EVERY = re.compile(r"""\bsecrets\b(?!\s*\.\s*[A-Za-z_]|\s*\[\s*['"][A-Za-z0-9_]+['"]\s*\])""", re.IGNORECASE)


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
                job = m.group(2)
            if INHERIT.search(code) or any(EVERY.search(e) for e in EXPRESSION.findall(code)):
                problems.append(f"{wf.name}:{n}: hands more than named secrets on ({code.strip()})")
            for m in NAMED.finditer(code):
                if (m.group(1) or m.group(3)).upper() == KEY:
                    found.add((wf.name, job))
        problems += maven_caches(wf, wf.name in SHIPPING)
    wrong = sorted(found - ALLOWED, key=str)
    if wrong:
        problems.append(f"{KEY} in jobs that build: " + ", ".join(f"{w}/{j}" for w, j in wrong))
    return problems, found


def maven_caches(wf, shipping):
    """Cache steps of wf against the rules of Maven caches above (shipping: wf builds what a release ships)."""
    problems, lines, called = [], wf.read_text(encoding="utf-8").splitlines(), True
    for n, line in enumerate(lines):
        if JOB.match(line):
            called = True
        elif re.match(r"^    if:", line) and NOT_CALLED in line:
            called = False
        m = re.match(r"^(\s*)- ", line)
        if not m:
            continue
        step, indent = [line], len(m.group(1))
        for nxt in lines[n + 1:]:
            if nxt.strip() and (len(nxt) - len(nxt.lstrip()) <= indent):
                break
            step.append(nxt)
        code = [l for l in step if not l.lstrip().startswith("#")]
        cache = any(re.search(r"\buses:\s*[\"']?actions/cache\b", l) for l in code)
        if not cache:
            continue
        repo = any(re.search(r"\.m2/repository|flatpak-m2", l) for l in code)
        off = not called or any(re.match(r"^\s*(- )?if:", l) and any(b in l for b in BRANCH_ONLY) for l in code)
        keys = [k.group(2) for l in code if (k := re.match(r"""^\s*key:\s*(["']?)(.*?)\1\s*(#.*)?$""", l))]
        if shipping and repo and not off:
            problems.append(f"{wf.name}:{n + 1}: a cache of Maven in a workflow that builds for the release")
        if any(re.search(r"\.m2/wrapper|\.m2/?\*?[\"']?\s*$", l) for l in code):
            problems.append(f"{wf.name}:{n + 1}: a cache of the unpacked Maven of the wrapper (only its archive)")
        if any("dispofold-maven" in l for l in code) and (keys != [ZIP_KEY] or any("restore-keys" in l for l in code)):
            problems.append(f"{wf.name}:{n + 1}: the cache of the Maven archive needs the key {ZIP_KEY} alone")
    return problems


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
        "lower case name": ("release.yml", ok_job + "  b:\n    steps:\n      - env:\n"
                            "          K: ${{ secrets.packages_gpg_key }}\n", True),
        "quoted job key": ("release.yml", ok_job + "  'build':\n    steps:\n      - env:\n"
                           "          K: ${{ secrets.PACKAGES_GPG_KEY }}\n", True),
        "object filter": ("release.yml", ok_job + "  b:\n    steps:\n      - run: echo '${{ join(secrets.*, ',') }}'\n",
                          True),
        "bare secrets": ("release.yml", ok_job + "  b:\n    steps:\n      - env:\n          K: ${{ secrets }}\n", True),
        "a Maven repository cache in the release": ("release.yml", ok_job + "  b:\n    steps:\n"
            "      - uses: actions/cache/restore@abc # v4\n        with:\n          path: ~/.m2/repository\n", True),
        "a Maven repository cache in a called workflow that ships": ("snap.yml", "jobs:\n  b:\n    steps:\n"
            "      - name: cache\n        uses: actions/cache@abc\n        with:\n          path: |\n"
            "            ~/.m2/repository\n", True),
        "the AppImage's cache, off in the release": ("appimage.yml", "jobs:\n  b:\n    steps:\n"
            "      - name: cache\n        if: ${{ !inputs.publish }}\n        uses: actions/cache/restore@abc\n"
            "        with:\n          path: ~/.m2/repository\n", False),
        "the same cache on in the release": ("appimage.yml", "jobs:\n  b:\n    steps:\n"
            "      - name: cache\n        uses: actions/cache/restore@abc\n"
            "        with:\n          path: ~/.m2/repository\n", True),
        "the wrapper's cache in the release": ("release.yml", ok_job + "  b:\n    steps:\n"
            "      - uses: actions/cache@abc\n        with:\n          path: ~/.m2/wrapper/dists\n", True),
        "the wrapper's unpacked cache, also off in the release": ("desktop-packages.yml", "jobs:\n  b:\n    steps:\n"
            "      - if: ${{ !inputs.publish }} # fresh in the release\n        uses: actions/cache@abc\n"
            "        with:\n          path: ~/.m2/wrapper/dists\n", True),
        "a cache only in a job not run when called": ("desktop-packages.yml", "jobs:\n  b:\n"
            "    if: github.event_name == 'workflow_dispatch' && inputs.version == ''\n    steps:\n"
            "      - uses: actions/cache@abc\n        with:\n          path: ~/.m2/repository\n", False),
        "then a cache in a job that runs when called": ("desktop-packages.yml", "jobs:\n  b:\n"
            "    if: github.event_name == 'workflow_dispatch' && inputs.version == ''\n    steps:\n"
            "      - uses: actions/cache@abc\n        with:\n          path: ~/.m2/repository\n"
            "  c:\n    steps:\n      - uses: actions/cache@abc\n        with:\n          path: ~/.m2/repository\n", True),
        "the Flatpak's wrapper cache on in the release": ("flatpak.yml", "jobs:\n  b:\n    steps:\n"
            "      - uses: actions/cache@abc\n        with:\n          path: ~/.m2/wrapper/dists\n", True),
        "the Flatpak lists' Maven repository, off in the release": ("flatpak.yml", "jobs:\n  b:\n    steps:\n"
            "      - if: ${{ !inputs.release }}\n        uses: actions/cache/restore@abc\n        with:\n"
            "          path: ~/flatpak-m2\n", False),
        "the Flatpak lists' Maven repository on in the release": ("flatpak.yml", "jobs:\n  b:\n    steps:\n"
            "      - id: m2\n        uses: actions/cache/restore@abc\n        with:\n          path: ~/flatpak-m2\n", True),
        "the whole ~/.m2 in the CI, quoted uses": ("ci.yml", "jobs:\n  b:\n    steps:\n"
            "      - uses: 'actions/cache@abc'\n        with:\n          path: ~/.m2\n", True),
        "the Maven archive's cache, quoted key and a comment": ("release.yml", ok_job + "  b:\n    steps:\n"
            "      - uses: actions/cache@abc\n        with:\n          path: ~/.cache/dispofold-maven\n"
            f"          key: \"{ZIP_KEY}\" # the sum is in the properties\n", False),
        "the wrapper's unpacked cache in the CI": ("ci.yml", "jobs:\n  b:\n    steps:\n"
            "      - uses: actions/cache@abc\n        with:\n          path: ~/.m2/wrapper/dists\n", True),
        "the Maven archive's cache in the release": ("release.yml", ok_job + "  b:\n    steps:\n"
            "      - uses: actions/cache@abc\n        with:\n          path: ~/.cache/dispofold-maven\n"
            f"          key: {ZIP_KEY}\n", False),
        "the Maven archive's cache with another key": ("ci.yml", "jobs:\n  b:\n    steps:\n"
            "      - uses: actions/cache@abc\n        with:\n          path: ~/.cache/dispofold-maven\n"
            "          key: maven-zip-${{ runner.os }}\n", True),
        "the Maven archive's cache with restore-keys": ("ci.yml", "jobs:\n  b:\n    steps:\n"
            "      - uses: actions/cache@abc\n        with:\n          path: ~/.cache/dispofold-maven\n"
            f"          key: {ZIP_KEY}\n          restore-keys: maven-zip-\n", True),
        "a Maven repository cache in the CI": ("ci.yml", "jobs:\n  b:\n    steps:\n"
            "      - uses: actions/cache@abc\n        with:\n          path: ~/.m2/repository\n", False),
        "other named secret": ("release.yml", ok_job + "  b:\n    secrets:\n      T: ${{ secrets.RELEASE_TOKEN }}\n"
                               "    steps:\n      - run: echo secrets are named\n", False),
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
    print(f"{KEY} only in: " + ", ".join(f"{w}/{j}" for w, j in sorted(found)) + "; no workflow hands every secret on;"
          " no cache of Maven in a release build; the Maven of the wrapper only as its checked archive")
