#!/usr/bin/env python3
"""The signing keys only in the jobs that run no build code (docs/release.md): each secret of KEYS (also written
secrets['NAME'], in any case, as GitHub ignores the case of secret names) may appear only in its job of
.github/workflows/release.yml, and in no other workflow (*.yml, *.yaml), and there only in a step, not in the env of
the job. Anything that hands more than named secrets to code is refused everywhere: `secrets: inherit`, and in an
expression `secrets` not followed by .NAME or ['NAME'] (toJSON(secrets), secrets[<expression>], secrets.*, a bare
secrets).
Write access (issues #62, #65): every job of release.yml writes out its permissions; a job that may write anything
(a scope `write`, write-all) is named in WRITE with the scopes it may write, and runs no build command (BUILD) but
where WRITE says so, and neither does a job with a key of KEYS; RELEASE_TOKEN only in the jobs of WRITE; no
workflow grants write access to all its jobs. Every checkout in every workflow with
persist-credentials: false, so no step finds the token in .git/config.
No cache of a Maven repository (~/.m2/repository, the Flatpak lists' ~/flatpak-m2, setup-java's cache: maven or
gradle) in the workflows that build
what a release ships (SHIPPING): other runs fill such a cache, so a release builds from fresh downloads. Only where it
is off in the release: the step with `if: ${{ !inputs.publish }}` or `if: ${{ !inputs.release }}` (the release calls
with publish, the CI and the Flatpak with release), or a job that does not run when called (`inputs.version == ''` in
its condition).
The Maven of the wrapper: in no workflow a cache of the unpacked folder (~/.m2/wrapper), which the wrapper would start
unchecked; only the cache of its archive (~/.cache/dispofold-maven) with the key ZIP_KEY and no restore-keys, also in
a release, as scripts/fetch-maven.sh checks the archive against the sum of the properties on every run.
Usage: scripts/release/check-key-jobs.py [--self-test]"""
import itertools
import pathlib
import re
import sys
import tempfile

# each signing key and the one job that may read it
KEYS = {"PACKAGES_GPG_KEY": ("release.yml", "package-repo"), "UPDATE_SIGNING_KEY": ("release.yml", "update-sign"),
        "FLATPAK_GPG_KEY": ("release.yml", "flatpak-remote")}
TOKEN = "RELEASE_TOKEN"
# the jobs that may write, with what they may write and whether they may build (the exceptions say why)
WRITE = {
    ("release.yml", "draft"): {"contents"},
    ("release.yml", "images-upload"): {"contents"},
    ("release.yml", "linux-upload"): {"contents"},
    ("release.yml", "windows-upload"): {"contents"},
    ("release.yml", "snap-upload"): {"contents"},
    ("release.yml", "desktop-flatpak"): {"contents"},
    ("release.yml", "package-repo"): {"contents"},
    # read the draft (a draft only with write access); package-repo-test runs the packages in containers
    ("release.yml", "package-repo-check"): {"contents"},
    ("release.yml", "package-repo-test"): {"contents"},
    ("release.yml", "publish"): {"contents"},
    # exception (left for later): pages builds the documentation (pip, tools/docs) in the job that deploys it
    ("release.yml", "pages"): {"pages", "id-token", "build"},
    ("release.yml", "probe-cleanup"): {"contents", "actions"},
    # exception (issue #65, left for later): images builds and pushes <version> to REGISTRY in one job
    ("release.yml", "images"): {"packages", "build"},
    ("release.yml", "promote-images"): {"packages"},
    # calls: the most the called workflow may have; there only its job upload writes
    ("release.yml", "desktop-arm"): {"contents"},
    ("release.yml", "desktop-appimage"): {"contents"},
    ("desktop-packages.yml", "upload"): {"contents"},
    ("appimage.yml", "upload"): {"contents"},
}
BUILD = re.compile(r"mvnw|\bmvn\b|fetch-maven|scripts/desktop/package\.sh|\bnpm\b|\bnpx\b|\byarn\b|\bpnpm\b|"
                   r"\bcargo\b|\bgradle|\bmake\b|pip install|\bjava\b|JAVA_HOME|\.jar\b|docker (buildx )?build|"
                   r"buildx bake|build-push-action|flatpak-builder|snapcraft|setup-(java|node|python)")
SHIPPING = {"release.yml", "desktop-packages.yml", "appimage.yml", "msix.yml", "snap.yml", "flatpak.yml"}
BRANCH_ONLY = ("!inputs.publish", "!inputs.release")
NOT_CALLED = "inputs.version == ''"
ZIP_KEY = "maven-zip-${{ hashFiles('backend/.mvn/wrapper/maven-wrapper.properties') }}"
JOB = re.compile(r"""^  (["']?)([A-Za-z0-9_-]+)\1:\s*(#.*)?$""")
NAMED = re.compile(r"""\bsecrets\s*(?:\.\s*([A-Za-z0-9_]+)|\[\s*(['"])([A-Za-z0-9_]+)\2\s*\])""", re.IGNORECASE)
INHERIT = re.compile(r"\bsecrets\s*:\s*inherit\b", re.IGNORECASE)
EXPRESSION = re.compile(r"\$\{\{(.*?)\}\}")
# secrets in an expression without a plain name after it
EVERY = re.compile(r"""\bsecrets\b(?!\s*\.\s*[A-Za-z_]|\s*\[\s*['"][A-Za-z0-9_]+['"]\s*\])""", re.IGNORECASE)


def check(root):
    """Problems of the workflows in root, and where the keys are used."""
    problems, found = [], set()
    for wf in sorted(list(root.glob("*.yml")) + list(root.glob("*.yaml"))):
        job, in_jobs, key4 = None, False, None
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
            if k := re.match(r"^    ([A-Za-z-]+):", line):
                key4 = k.group(1)
            if INHERIT.search(code) or any(EVERY.search(e) for e in EXPRESSION.findall(code)):
                problems.append(f"{wf.name}:{n}: hands more than named secrets on ({code.strip()})")
            for m in NAMED.finditer(code):
                name = (m.group(1) or m.group(3)).upper()
                if name in KEYS:
                    found.add((name, wf.name, job))
                    if in_jobs and key4 == "env":
                        problems.append(f"{wf.name}:{n}: {name} in the env of the job {job}, not of its step")
                if name == TOKEN and (wf.name, job if in_jobs else None) not in WRITE:
                    where = job if in_jobs else "the workflow"
                    problems.append(f"{wf.name}:{n}: {TOKEN} in {where}, not a job of WRITE")
        problems += maven_caches(wf, wf.name in SHIPPING) + write_access(wf)
    wrong = sorted((n, w, j) for n, w, j in found if KEYS[n] != (w, j))
    if wrong:
        problems.append("signing keys in jobs that build: " + ", ".join(f"{n} in {w}/{j}" for n, w, j in wrong))
    return problems, found


def jobs_of(lines):
    """(name, first line, lines) of each job."""
    start = next((i for i, l in enumerate(lines) if re.match(r"^jobs:\s*(#.*)?$", l)), len(lines))
    end = next((i for i in range(start + 1, len(lines)) if re.match(r"^[^\s#]", lines[i])), len(lines))
    heads = [(m.group(2), i) for i in range(start + 1, end) if (m := JOB.match(lines[i]))]
    return [(name, i, lines[i:nxt]) for (name, i), nxt in zip(heads, [i for _, i in heads[1:]] + [end])]


def writes(lines, at, indent):
    """The scopes a permissions key at lines[at] (indented by indent) grants write, in block or flow style."""
    scopes = set(re.findall(r"([a-z-]+):\s*write\b", lines[at].split(":", 1)[1]))
    if re.search(r"write-all", lines[at]):
        scopes.add("write-all")
    for l in lines[at + 1:]:
        if l.strip() and not l.startswith(indent + "  "):
            break
        if s := re.match(r"^\s+([a-z-]+):\s*write\b", l):
            scopes.add(s.group(1))
    return scopes


def write_access(wf):
    """Permissions, write access, build commands of writing jobs and checkouts of wf against the rules above."""
    problems, lines = [], wf.read_text(encoding="utf-8").splitlines()
    top = next((i for i, l in enumerate(lines) if re.match(r"^permissions:", l)), None)
    if top is not None and writes(lines, top, ""):
        problems.append(f"{wf.name}:{top + 1}: write access for every job of the workflow")
    signing = {j for w, j in KEYS.values() if w == wf.name}
    for name, first, body in jobs_of(lines):
        code = [l for l in body if not l.lstrip().startswith("#")]
        where = f"{wf.name}:{first + 1}: {name}"
        perm = next((i for i, l in enumerate(code) if re.match(r"^    permissions:", l)), None)
        if perm is None and wf.name == "release.yml":
            problems.append(f"{where} without permissions of its own")
        scopes = writes(code, perm, "    ") if perm is not None else set()
        allowed = WRITE.get((wf.name, name))
        if scopes and allowed is None:
            problems.append(f"{where} may write ({', '.join(sorted(scopes))}) but is not a job of WRITE")
        elif scopes - (allowed or set()):
            problems.append(f"{where} may write {', '.join(sorted(scopes - allowed))} beyond WRITE")
        if (name in signing or allowed is not None and "build" not in (allowed or set())) \
                and any(BUILD.search(l) for l in code):
            problems.append(f"{where} may write or has a key, and builds: " +
                            next(l.strip() for l in code if BUILD.search(l)))
        for i, l in enumerate(code):
            if m := re.match(r"^(\s*)- ", l):
                step = [l] + list(itertools.takewhile(
                    lambda x: not x.strip() or len(x) - len(x.lstrip()) > len(m.group(1)), code[i + 1:]))
                if any(re.search(r"\buses:\s*[\"']?actions/checkout@", x) for x in step) and \
                        not any(re.match(r"^\s*persist-credentials:\s*false\b", x) for x in step):
                    problems.append(f"{where}: a checkout without persist-credentials: false")
    return problems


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
        java = any(re.search(r"\buses:\s*[\"']?actions/setup-java\b", l) for l in code) and \
            any(re.match(r"""^\s*cache:\s*["']?(maven|gradle)\b""", l) for l in code)
        cache = any(re.search(r"\buses:\s*[\"']?actions/cache\b", l) for l in code)
        if not cache and not java:
            continue
        repo = java or any(re.search(r"\.m2/repository|flatpak-m2", l) for l in code)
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
    ok_job = ("jobs:\n  package-repo:\n    permissions:\n      contents: write\n    steps:\n      - env:\n"
              "          K: ${{ secrets.PACKAGES_GPG_KEY }}\n")
    read = "    permissions:\n      contents: read\n"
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
        "the Maven archive's cache, quoted key and a comment": ("release.yml", ok_job + "  b:\n" + read + "    steps:\n"
            "      - uses: actions/cache@abc\n        with:\n          path: ~/.cache/dispofold-maven\n"
            f"          key: \"{ZIP_KEY}\" # the sum is in the properties\n", False),
        "the wrapper's unpacked cache in the CI": ("ci.yml", "jobs:\n  b:\n    steps:\n"
            "      - uses: actions/cache@abc\n        with:\n          path: ~/.m2/wrapper/dists\n", True),
        "the Maven archive's cache in the release": ("release.yml", ok_job + "  b:\n" + read + "    steps:\n"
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
        "other named secret": ("release.yml", ok_job + "  b:\n" + read + "    secrets:\n"
                               "      T: ${{ secrets.SIGNPATH_API_TOKEN }}\n    steps:\n      - run: x\n", False),
        "setup-java's Maven cache in the release": ("release.yml", ok_job + "  b:\n" + read + "    steps:\n"
            "      - uses: actions/setup-java@abc\n        with:\n          distribution: temurin\n"
            "          cache: 'maven'\n", True),
        "setup-java's Gradle cache in a called workflow that ships": ("msix.yml", "jobs:\n  b:\n    steps:\n"
            "      - uses: \"actions/setup-java@abc\"\n        with:\n          cache: gradle # faster\n", True),
        "setup-java's Maven cache, off in the release": ("appimage.yml", "jobs:\n  b:\n    steps:\n"
            "      - if: ${{ !inputs.publish }}\n        uses: actions/setup-java@abc\n        with:\n"
            "          cache: maven\n", False),
        "setup-java's Maven cache in the CI": ("ci.yml", "jobs:\n  b:\n    steps:\n"
            "      - uses: actions/setup-java@abc\n        with:\n          cache: maven\n", False),
        "the update key in its job and step": ("release.yml", ok_job + "  update-sign:\n" + read + "    steps:\n"
            "      - env:\n          K: ${{ secrets.UPDATE_SIGNING_KEY }}\n", False),
        "the update key in a job that builds": ("release.yml", ok_job + "  desktop-linux:\n" + read +
            "    steps:\n      - env:\n          K: ${{ secrets.UPDATE_SIGNING_KEY }}\n", True),
        "the update key in another workflow": ("desktop-packages.yml", "jobs:\n  update-sign:\n    steps:\n"
            "      - env:\n          K: ${{ secrets['update_signing_key'] }}\n", True),
        "the update key in the env of its job": ("release.yml", ok_job + "  update-sign:\n" + read +
            "    env:\n      K: ${{ secrets.UPDATE_SIGNING_KEY }}\n    steps:\n      - run: x\n", True),
        "the Flatpak key in a workflow started by hand": ("flatpak-remote-check.yml", "jobs:\n  check:\n"
            "    steps:\n      - env:\n          K: ${{ secrets.FLATPAK_GPG_KEY }}\n", True),
        "a job of release.yml without permissions": ("release.yml", ok_job + "  b:\n    steps:\n"
            "      - run: x\n", True),
        "a call of release.yml without permissions": ("release.yml", ok_job + "  b:\n"
            "    uses: ./.github/workflows/x.yml\n", True),
        "a new job that writes": ("release.yml", ok_job + "  b:\n    permissions:\n      contents: write\n"
            "    steps:\n      - run: x\n", True),
        "a new job with write-all": ("release.yml", ok_job + "  b:\n    permissions: write-all\n"
            "    steps:\n      - run: x\n", True),
        "a job of WRITE that writes more": ("release.yml", ok_job + "  linux-upload:\n    permissions:\n"
            "      contents: write\n      packages: write\n    steps:\n      - run: x\n", True),
        "a job of WRITE that builds": ("release.yml", ok_job + "  linux-upload:\n    permissions:\n"
            "      contents: write\n    steps:\n      - run: scripts/desktop/package.sh 1.0.0 linux out\n", True),
        "a job of WRITE that sets up Java": ("release.yml", ok_job + "  windows-upload:\n    permissions:\n"
            "      contents: write\n    steps:\n      - uses: actions/setup-java@abc\n", True),
        "a job that writes in a called workflow": ("desktop-packages.yml", "jobs:\n  macos:\n    permissions:\n"
            "      contents: write\n    steps:\n      - run: x\n", True),
        "the upload job of a called workflow": ("desktop-packages.yml", "jobs:\n  upload:\n    permissions:\n"
            "      contents: write\n    steps:\n      - env:\n          RELEASE_TOKEN: ${{ secrets.RELEASE_TOKEN }}\n"
            "        run: x\n", False),
        "the release token in a job that builds": ("release.yml", ok_job + "  desktop-linux:\n" + read +
            "    steps:\n      - env:\n          T: ${{ secrets.RELEASE_TOKEN || github.token }}\n", True),
        "the release token declared by a called workflow": ("appimage.yml", "on:\n  workflow_call:\n    secrets:\n"
            "      RELEASE_TOKEN:\n        required: false\njobs:\n  build:\n    steps:\n      - run: x\n", False),
        "a build step next to the update key": ("release.yml", ok_job + "  update-sign:\n" + read + "    steps:\n"
            "      - run: ./mvnw -B package\n      - env:\n          K: ${{ secrets.UPDATE_SIGNING_KEY }}\n", True),
        "the preinstalled java in a job of WRITE": ("release.yml", ok_job + "  linux-upload:\n    permissions:\n"
            "      contents: write\n    steps:\n      - run: \"$JAVA_HOME_21_X64/bin/java\" -cp x.jar Main\n", True),
        "the release token in the env of the workflow": ("release.yml", "env:\n  T: ${{ secrets.RELEASE_TOKEN }}\n"
            + ok_job, True),
        "write access in flow style": ("release.yml", ok_job + "  b:\n    permissions: { contents: write }\n"
            "    steps:\n      - run: x\n", True),
        "write access for the whole workflow": ("desktop-packages.yml", "permissions:\n  contents: write\n"
            "jobs:\n  macos:\n    steps:\n      - run: x\n", True),
        "read access for the whole workflow": ("desktop-packages.yml", "permissions:\n  contents: read\n"
            "jobs:\n  macos:\n    steps:\n      - run: x\n", False),
        "a checkout that keeps the token": ("ci.yml", "jobs:\n  b:\n    steps:\n"
            "      - uses: actions/checkout@abc # v4\n      - run: x\n", True),
        "a checkout with persist-credentials true": ("chocolatey.yml", "jobs:\n  b:\n    steps:\n"
            "      - uses: actions/checkout@abc\n        with:\n          persist-credentials: true\n", True),
        "a checkout below its condition, without the token": ("release.yml", ok_job + "  b:\n" + read +
            "    steps:\n      - if: always()\n        uses: actions/checkout@abc\n        with:\n"
            "          fetch-depth: 0\n          persist-credentials: false\n      - run: x\n", False),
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
    missing = sorted(set(KEYS) - {n for n, _, _ in found})
    if missing:
        sys.exit(f"{', '.join(missing)} used nowhere: its job cannot sign")
    print("signing keys only in: " + ", ".join(f"{n} in {w}/{j}" for n, w, j in sorted(found)) +
          "; no workflow hands every secret on; write access only in the jobs of WRITE, which do not build (but where"
          " named); every checkout without the token; no cache of Maven in a release build; the Maven of the wrapper"
          " only as its checked archive")
