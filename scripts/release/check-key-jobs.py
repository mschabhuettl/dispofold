#!/usr/bin/env python3
"""The signing keys only in the jobs that run no build code (docs/release.md): each secret of KEYS (also written
secrets['NAME'], in any case, as GitHub ignores the case of secret names) may appear only in its job of
.github/workflows/release.yml, and in no other workflow (*.yml, *.yaml), and there only in a step, not in the env of
the job. Anything that hands more than named secrets to code is refused everywhere: `secrets: inherit`, and in an
expression `secrets` not followed by .NAME or ['NAME'] (toJSON(secrets), secrets[<expression>], secrets.*, a bare
secrets).
Write access (issues #62, #65): every job of release.yml writes out its permissions; a job that may write anything
(a scope `write`, write-all) is named in WRITE with the scopes it may write, and runs no build command (BUILD) but
where WRITE says so, and neither does a job with a key of KEYS; RELEASE_TOKEN only in the jobs of WRITE that do not
build; no
workflow grants write access to all its jobs. Every checkout in every workflow with
persist-credentials: false, so no step finds the token in .git/config.
The checks read lines, not YAML, so whatever a line reader cannot judge is refused: anchors, aliases and merge keys,
quoted keys, an expression over more than one line, permissions, secrets, with and env not as a plain block, a
quoted uses, a mapping or nested list in flow style, defaults for the whole workflow. A signing key only in the env of a step of its job; a job with a key calls no workflow; a secrets: map
of a call hands each secret on under its own name; every job of a called workflow writes out its permissions. The
jobs with a key or write access (but where WRITE names "build") run only the actions of ACTIONS, the workflows of
CALLS (actions pinned to a commit) and the files of the repository in FILES (also after $GITHUB_WORKSPACE/; every
script a script of FILES calls is in FILES), no other relative path as a command, no file through an interpreter, no
./ command, no chmod, no cd into the repository, no defaults, no BASH_ENV, ENV, PATH, LD_* in an env map, nothing to
$GITHUB_PATH and to $GITHUB_ENV only the variables of ENV_WRITES.
This is a tripwire for the forms named here, not a boundary: inline shell is not parsed beyond them. The boundary is
that every change of the tag path shows in scripts/release/release-tag-path.txt and a second person reads it before
the merge.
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
import subprocess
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
# what the jobs with a key or write access may run or name (each reviewed): actions, called workflows, repo files
ACTIONS = {"actions/checkout", "actions/download-artifact", "actions/upload-artifact", "docker/setup-buildx-action"}
CALLS = {("release.yml", "desktop-arm"): "./.github/workflows/desktop-packages.yml",
         ("release.yml", "desktop-appimage"): "./.github/workflows/appimage.yml"}
FILES = {
    "backend/pom.xml", "docs/release.md", "flatpak/dispofold.gpg", "flatpak/publish-remote.sh",
    "packaging/repo/dispofold-packages.asc", "packaging/repo/dispofold.repo", "packaging/repo/dispofold.sources",
    "scripts/ci/apt-sources.sh", "scripts/release/check-release-packages.sh", "scripts/release/clean-env.py",
    "scripts/release/apt-repo.sh", "scripts/release/rpm-repo.sh", "scripts/release/check-release-sources.sh", "scripts/release/check-update-zip.py", "scripts/release/image-tags.sh",
    "scripts/release/mirror-rpm-source.sh", "scripts/release/package-sources.sh",
    "scripts/release/probe-artifacts.sh", "scripts/release/probe-cleanup.sh", "scripts/release/publish-release.sh",
    "scripts/release/push-images.sh", "scripts/release/sign-rpm.sh", "scripts/release/sign-sources.sh",
    "scripts/release/sign-update.sh", "scripts/release/test-package-repo.sh", "scripts/release/with-package-key.sh",
}
ROOT = pathlib.Path(__file__).resolve().parents[2]
# the folders of the repository, as git tracks them (not what a job made in the checkout); a path into one, also
# after $GITHUB_WORKSPACE/, is matched against FILES
REPO_DIRS = sorted({f.split("/")[0] for f in subprocess.run(["git", "-C", str(ROOT), "ls-files", "-z"], check=True,
                    capture_output=True, text=True).stdout.split("\0") if "/" in f})
REPO_PATH = re.compile(r"(?<![\w.-])((?:" + "|".join(map(re.escape, REPO_DIRS)) + r")/[A-Za-z0-9_./*-]+)")
# a relative path run as a command, whatever its folder; cd into the repository or a folder of it
COMMAND = re.compile(r"""(?:^|[;&|(]|\b(?:then|do|else)\s)\s*["']?([A-Za-z0-9_.-]+/[^\s;&|)"']*)""")
CD_REPO = re.compile(r"""\bcd\s+["']?(\$\{?GITHUB_WORKSPACE|\$\{\{\s*github\.workspace|\.\.?(\s|/|$)|(""" +
                     "|".join(map(re.escape, REPO_DIRS)) + r""")(/|\s|["']|$))""")
# variables that change what a shell runs, refused in an env: map of a job with a key or write access
HOOK_VARS = re.compile(r"^(BASH_ENV|ENV|PATH|LD_[A-Z_]*|BASH_FUNC_.*|SHELLOPTS|BASHOPTS|PS4|IFS)$")
# the variables a job with a key or write access may write to $GITHUB_ENV (none to $GITHUB_PATH)
ENV_WRITES = {"UPDATE_PUBLIC_KEY", "OLD"}
PIN = re.compile(r"@[0-9a-f]{40}$")
# scripts of FILES call others next to them like this
SIBLING = re.compile(r"""(?:\$\{?HERE\}?|\$\(dirname "\$0"\))"?/([A-Za-z0-9_.-]+\.(?:sh|py))""")
# a file run in a way the checks cannot follow: chmod, eval, sourcing, a ./ command, an interpreter (but python3 -I
# with inline code); inline shell is not parsed beyond these forms
RUNS_FILE = re.compile(r"\b(chmod|eval|exec)\b|(^|[;&|(`]|\$\()\s*(\.|source)\s+\S|(^|[;&|(`]|\$\()\s*\./|"
                       r"(^|[\s;&|(`]|\$\()[\"']?(/usr)?(/bin/)?(bash|sh|zsh|dash|python3?|perl|node|ruby)\b[\"']?"
                       r"(?!\s+-I\s+-c\s+')")
# the shell of every step with a key of KEYS: bash with only the variables of scripts/release/clean-env.py (issue #72)
CLEAN = ("/usr/bin/env -u BASH_ENV -u ENV -u LD_PRELOAD -u LD_LIBRARY_PATH -u LD_AUDIT -u GCONV_PATH -u LOCPATH "
         "LC_ALL=C PATH=/usr/sbin:/usr/bin:/sbin:/bin /usr/bin/python3 -I -S scripts/release/clean-env.py {0}")
# the shells a step of a job with a key or write access may name
SHELLS = {"bash", CLEAN}
BUILD = re.compile(r"mvnw|\bmvn\b|fetch-maven|scripts/desktop/package\.sh|\bnpm\b|\bnpx\b|\byarn\b|\bpnpm\b|"
                   r"\bcargo\b|\bgradle|\bmake\b|pip install|\bjava\b|JAVA_HOME|\.jar\b|docker (buildx )?build|"
                   r"buildx bake|build-push-action|flatpak-builder|snapcraft|setup-(java|node|python)")
SHIPPING = {"release.yml", "desktop-packages.yml", "appimage.yml", "msix.yml", "snap.yml", "flatpak.yml"}
BRANCH_ONLY = ("!inputs.publish", "!inputs.release")
NOT_CALLED = "inputs.version == ''"
ZIP_KEY = "maven-zip-${{ hashFiles('backend/.mvn/wrapper/maven-wrapper.properties') }}"
JOB = re.compile(r"""^  ([A-Za-z0-9_-]+):\s*(#.*)?$""")
KEY = re.compile(r"""^(\s*)(-\s+)?([A-Za-z0-9_.<-]+|"[^"]*"|'[^']*'):(\s|$)""")
NAMED = re.compile(r"""\bsecrets\s*(?:\.\s*([A-Za-z0-9_]+)|\[\s*(['"])([A-Za-z0-9_]+)\2\s*\])""", re.IGNORECASE)
INHERIT = re.compile(r"""\bsecrets\s*:\s*["']?\s*inherit\b""", re.IGNORECASE)
EXPRESSION = re.compile(r"\$\{\{(.*?)\}\}")
# secrets in an expression without a plain name after it
EVERY = re.compile(r"""\bsecrets\b(?!\s*\.\s*[A-Za-z_]|\s*\[\s*['"][A-Za-z0-9_]+['"]\s*\])""", re.IGNORECASE)


def scan(lines):
    """(index, line, structure, context) of each line: structure is False for comments, blank lines and the content
    of block scalars (run: |); context maps the column of each enclosing key to the key."""
    out, block, stack = [], None, []
    for i, line in enumerate(lines):
        indent = len(line) - len(line.lstrip())
        if block is not None and (not line.strip() or indent > block):
            out.append((i, line, False, dict(stack)))
            continue
        block = None
        if not line.strip() or line.lstrip().startswith("#"):
            out.append((i, line, False, dict(stack)))
            continue
        stack = [(c, k) for c, k in stack if c < indent]
        if m := KEY.match(line):
            col = len(m.group(1)) + len(m.group(2) or "")
            stack = [(c, k) for c, k in stack if c < col] + [(col, m.group(3))]
            if re.search(r":\s*[|>][-+0-9]*\s*(#.*)?$", line):
                block = col
        elif re.match(r"^\s*-\s+[|>][-+0-9]*\s*(#.*)?$", line):
            block = indent
        out.append((i, line, True, dict(stack)))
    return out


def value(line):
    """The value of a key line, without a comment."""
    return re.sub(r"\s+#.*$", "", line.split(":", 1)[1]).strip()


def forms(wf, lines):
    """What a line reader cannot judge, refused (see above)."""
    problems = []
    for i, line, structure, ctx in scan(lines):
        where = f"{wf.name}:{i + 1}"
        if "${{" in line and "}}" not in line.split("${{")[-1]:
            problems.append(f"{where}: an expression over more than one line")
        if not structure:
            continue
        m = KEY.match(line)
        if re.search(r"""(^|[\s:\[{,-])[&*][A-Za-z0-9_-]+""", re.sub(r"""(["'])(?:(?!\1).)*\1""", "", line)
                     .split(" #")[0]) and not re.search(r"\$\{\{", line) or re.match(r"^\s*<<\s*:", line):
            problems.append(f"{where}: an anchor, alias or merge key")
        if m and m.group(3)[0] in "\"'":
            problems.append(f"{where}: a quoted key")
        if m and m.group(3) in ("permissions", "secrets", "with", "env") and value(line):
            if not (m.group(3) == "permissions" and value(line) in ("read-all", "{}")):
                problems.append(f"{where}: {m.group(3)} not as a plain block")
        parent = max((c for c in ctx if c < len(line) - len(line.lstrip())), default=None)
        if parent is not None and ctx[parent] == "permissions" and \
                not re.match(r"^\s+[a-z-]+:\s*(read|write|none)\s*(#.*)?$", line):
            problems.append(f"{where}: a permission not as name: read|write|none")
        if m and m.group(3) == "uses" and re.match(r"""\s*["']""", line.split(":", 1)[1]):
            problems.append(f"{where}: a quoted uses")
        flow = value(line) if m else re.sub(r"^\s*-\s*", "", line) if re.match(r"^\s*-\s*[\[{]", line) else ""
        if flow.startswith("{") and not (m and m.group(3) == "permissions" and flow == "{}") and "matrix" not in \
                ctx.values() or flow.startswith("[") and not re.match(r"\[[^\[\]{}]*\]?\Z", flow):
            problems.append(f"{where}: a mapping or a nested list in flow style")
        if m and m.group(3) == "defaults" and not m.group(1):
            problems.append(f"{where}: defaults for every job of the workflow")
    return problems


def check(root):
    """Problems of the workflows in root, and where the keys are used."""
    problems, found = [], set()
    for wf in sorted(list(root.glob("*.yml")) + list(root.glob("*.yaml"))):
        lines = wf.read_text(encoding="utf-8").splitlines()
        problems += forms(wf, lines)
        for i, line, structure, ctx in scan(lines):
            if line.lstrip().startswith("#"):
                continue
            n, in_jobs = i + 1, ctx.get(0) == "jobs"
            job = ctx.get(2) if in_jobs else None
            if INHERIT.search(line) or any(EVERY.search(e) for e in EXPRESSION.findall(line)):
                problems.append(f"{wf.name}:{n}: hands more than named secrets on ({line.strip()})")
            if in_jobs and ctx.get(4) == "secrets" and len(ctx) > 3 and structure:
                key = KEY.match(line)
                names = {(m.group(1) or m.group(3)).upper() for m in NAMED.finditer(line)}
                if not key or names != {key.group(3).upper()}:
                    problems.append(f"{wf.name}:{n}: a secret handed on under another name ({line.strip()})")
            for m in NAMED.finditer(line):
                name = (m.group(1) or m.group(3)).upper()
                if name in KEYS:
                    found.add((name, wf.name, job))
                    if not (in_jobs and ctx.get(4) == "steps" and ctx.get(8) == "env" and 10 in ctx):
                        problems.append(f"{wf.name}:{n}: {name} not in the env of a step")
                if name == TOKEN and (wf.name, job) not in WRITE:
                    problems.append(f"{wf.name}:{n}: {TOKEN} in {job or 'the workflow'}, not a job of WRITE")
                elif name == TOKEN and "build" in WRITE[(wf.name, job)]:
                    problems.append(f"{wf.name}:{n}: {TOKEN} in {job}, a job that builds")
        problems += maven_caches(wf, wf.name in SHIPPING) + write_access(wf)
    wrong = sorted((n, w, j) for n, w, j in found if KEYS[n] != (w, j))
    if wrong:
        problems.append("signing keys in jobs that build: " + ", ".join(f"{n} in {w}/{j}" for n, w, j in wrong))
    return problems, found


def jobs_of(lines):
    """(name, first line, lines) of each job."""
    start = next((i for i, l in enumerate(lines) if re.match(r"^jobs:\s*(#.*)?$", l)), len(lines))
    end = next((i for i in range(start + 1, len(lines)) if re.match(r"^[^\s#]", lines[i])), len(lines))
    heads = [(m.group(1), i) for i in range(start + 1, end) if (m := JOB.match(lines[i]))]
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
    called = any(re.match(r"^  workflow_call:", l) for l in lines)
    for name, first, body in jobs_of(lines):
        code = [l for l in body if not l.lstrip().startswith("#")]
        where = f"{wf.name}:{first + 1}: {name}"
        perm = next((i for i, l in enumerate(code) if re.match(r"^    permissions:", l)), None)
        if perm is None and (wf.name == "release.yml" or called):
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
        if name in signing or allowed is not None and "build" not in allowed:
            problems += entry_points(where, wf.name, name, body)
        for i, l in enumerate(code):
            if m := re.match(r"^(\s*)-(\s|$)", l):
                step = [l] + list(itertools.takewhile(
                    lambda x: not x.strip() or len(x) - len(x.lstrip()) > len(m.group(1)), code[i + 1:]))
                keyed = {(k.group(1) or k.group(3)).upper() for x in step for k in NAMED.finditer(x)} & set(KEYS)
                # shell: as a key of the step itself, not deeper (the keys of a step are two columns right of its -)
                at = len(m.group(1)) + 2
                own = re.compile(" " * (at - 2) + r"-\s+shell:|" + " " * at + "shell:")
                if keyed and not any(own.match(x) and value(x) == CLEAN for x in step):
                    problems.append(f"{where}: a step with {', '.join(sorted(keyed))} without the shell CLEAN")
                if any(re.search(r"\buses:\s*[\"']?actions/checkout@", x) for x in step) and \
                        not any(re.match(r"^\s*persist-credentials:\s*false\b", x) for x in step):
                    problems.append(f"{where}: a checkout without persist-credentials: false")
    return problems


def entry_points(where, wf, job, body):
    """What a job with a key or write access runs, against ACTIONS, CALLS and FILES."""
    problems, continued = [], False
    for i, line, structure, ctx in scan(body):
        if line.lstrip().startswith("#"):
            continue
        after, continued = continued, line.rstrip().endswith("\\")
        if structure and (m := KEY.match(line)) and m.group(3) == "uses":
            target = value(line)
            if len(m.group(1)) + len(m.group(2) or "") == 4:
                if CALLS.get((wf, job)) != target:
                    problems.append(f"{where}: calls {target}, not the workflow CALLS names for it")
            elif target.split("@")[0] not in ACTIONS:
                problems.append(f"{where}: runs {target}, not an action of ACTIONS")
            elif not PIN.search(target):
                problems.append(f"{where}: {target} not pinned to a commit")
            continue
        for path in REPO_PATH.findall(re.sub(r"https?://\S+", "", line)):
            if path.rstrip(".") not in FILES:
                problems.append(f"{where}: names {path}, not a file of FILES")
        key = KEY.match(line) if structure else None
        if key and key.group(3) == "defaults":
            problems.append(f"{where}: defaults in a job with a key or write access")
        if key and ctx.get(len(key.group(1)) - 2) == "env" and HOOK_VARS.match(key.group(3)):
            problems.append(f"{where}: {key.group(3)} in an env map")
        if key and key.group(3) == "shell" and value(line) not in SHELLS:
            problems.append(f"{where}: a shell not of SHELLS ({value(line)})")
        shell = line.strip() if not structure else value(line) if key and key.group(3) == "run" else ""
        if RUNS_FILE.search(shell):
            problems.append(f"{where}: runs a file in a way not checked here ({line.strip()})")
        # the patterns of a case branch (a | b) ...) are no commands
        for path in [] if after else COMMAND.findall(re.sub(r"^[^()\s][^()]*\)(?=\s|;;|$)", "", shell)):
            if path not in FILES:
                problems.append(f"{where}: runs {path}, not a file of FILES")
        if CD_REPO.search(shell):
            problems.append(f"{where}: cd into the repository ({line.strip()})")
        if "GITHUB_PATH" in shell:
            problems.append(f"{where}: writes to $GITHUB_PATH")
        if "GITHUB_ENV" in shell and not (set(re.findall(r"\b([A-Z_][A-Z0-9_]*)=", shell)) or {""}) <= ENV_WRITES:
            problems.append(f"{where}: writes to $GITHUB_ENV, not only the variables of ENV_WRITES")
    return problems


def files_closed(root):
    """Every repository script a script of FILES calls is in FILES too."""
    problems = []
    for f in sorted(FILES):
        path = root / f
        if not path.is_file() or path.suffix not in (".sh", ".py"):
            continue
        for line in path.read_text(encoding="utf-8").splitlines():
            if line.lstrip().startswith("#"):
                continue
            called = {str(path.parent.relative_to(root) / m) for m in SIBLING.findall(line)}
            called |= {p for p in REPO_PATH.findall(line) if p.endswith((".sh", ".py"))}
            problems += [f"{f}: calls {c}, not a file of FILES" for c in sorted(called - FILES - {f})]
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
              "          K: ${{ secrets.PACKAGES_GPG_KEY }}\n        shell: " + CLEAN + "\n")
    read = "    permissions:\n      contents: read\n"
    W = "    permissions:\n      contents: write\n"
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
                               "      SIGNPATH_API_TOKEN: ${{ secrets.SIGNPATH_API_TOKEN }}\n    steps:\n      - run: x\n",
                               False),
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
            "      - env:\n          K: ${{ secrets.UPDATE_SIGNING_KEY }}\n        shell: " + CLEAN + "\n", False),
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
            "      RELEASE_TOKEN:\n        required: false\njobs:\n  build:\n" + read + "    steps:\n      - run: x\n",
            False),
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
        # forms a line reader cannot judge, each one a way around the rules above
        "write access quoted": ("release.yml", ok_job + "  b:\n    permissions:\n      contents: \"write\"\n"
            "    steps:\n      - run: x\n", "a permission not as name: read|write|none"),
        "a quoted permission name": ("release.yml", ok_job + "  b:\n    permissions:\n      \"contents\": write\n"
            "    steps:\n      - run: x\n", "a quoted key"),
        "permissions through an anchor": ("release.yml", ok_job + "  a:\n    permissions: &p\n      contents: write\n"
            "    steps:\n      - run: x\n  b:\n    permissions: *p\n    steps:\n      - run: x\n",
            "an anchor, alias or merge key"),
        "a secret through an anchor": ("release.yml", ok_job + "  b:\n" + read + "    steps:\n      - env:\n"
            "          K: &k x\n          L: *k\n        run: x\n", "an anchor, alias or merge key"),
        "a merge key": ("release.yml", ok_job + "  b:\n" + read + "    steps:\n      - env:\n          <<: x\n"
            "        run: x\n", "an anchor, alias or merge key"),
        "secrets: inherit quoted": ("release.yml", ok_job + "  b:\n" + read + "    uses: ./.github/workflows/x.yml\n"
            "    secrets: 'inherit'\n", "hands more than named secrets on"),
        "the update key renamed for a called workflow": ("release.yml", ok_job + "  b:\n" + read +
            "    uses: ./.github/workflows/x.yml\n    secrets:\n      FOO: ${{ secrets.UPDATE_SIGNING_KEY }}\n",
            "a secret handed on under another name"),
        "the release token renamed for a called workflow": ("release.yml", ok_job + "  desktop-arm:\n" + W +
            "    uses: ./.github/workflows/desktop-packages.yml\n    secrets:\n"
            "      T: ${{ secrets.RELEASE_TOKEN || '' }}\n", "a secret handed on under another name"),
        "the release token in the env of the workflow after the jobs": ("release.yml", ok_job + "env:\n"
            "  T: ${{ secrets.RELEASE_TOKEN }}\n", "RELEASE_TOKEN in the workflow, not a job of WRITE"),
        "a called workflow with a job without permissions": ("desktop-packages.yml", "on:\n  workflow_call:\n"
            "jobs:\n  macos:\n    steps:\n      - run: x\n", "macos without permissions of its own"),
        "a secret expression over two lines": ("release.yml", ok_job + "  b:\n" + read + "    steps:\n"
            "      - env:\n          K: ${{\n            secrets.UPDATE_SIGNING_KEY }}\n        run: x\n",
            "an expression over more than one line"),
        "setup-java's cache in flow style": ("release.yml", ok_job + "  b:\n" + read + "    steps:\n"
            "      - uses: actions/setup-java@abc\n        with: {cache: maven}\n", "with not as a plain block"),
        "the update key in the env of the container": ("release.yml", ok_job + "  update-sign:\n" + read +
            "    container:\n      image: x\n      env:\n        K: ${{ secrets.UPDATE_SIGNING_KEY }}\n"
            "    steps:\n      - run: x\n", "UPDATE_SIGNING_KEY not in the env of a step"),
        "the update key in a run line": ("release.yml", ok_job + "  update-sign:\n" + read + "    steps:\n"
            "      - run: echo ${{ secrets.UPDATE_SIGNING_KEY }}\n", "UPDATE_SIGNING_KEY not in the env of a step"),
        "a script not reviewed next to the update key": ("release.yml", ok_job + "  update-sign:\n" + read +
            "    steps:\n      - run: scripts/release/build-all.sh\n      - env:\n"
            "          K: ${{ secrets.UPDATE_SIGNING_KEY }}\n        run: scripts/release/sign-update.sh x y\n",
            "names scripts/release/build-all.sh, not a file of FILES"),
        "the update key in a step without the shell CLEAN": ("release.yml", ok_job + "  update-sign:\n" + read +
            "    steps:\n      - shell: bash\n        env:\n          K: ${{ secrets.UPDATE_SIGNING_KEY }}\n"
            "        run: scripts/release/sign-update.sh x y\n",
            "a step with UPDATE_SIGNING_KEY without the shell CLEAN"),
        "the shell CLEAN under env of a step with the update key": ("release.yml", ok_job + "  update-sign:\n" +
            read + "    steps:\n      - env:\n          K: ${{ secrets.UPDATE_SIGNING_KEY }}\n          shell: " + CLEAN
            + "\n        run: scripts/release/sign-update.sh x y\n",
            "a step with UPDATE_SIGNING_KEY without the shell CLEAN"),
        "a step with the update key after a bare dash": ("release.yml", ok_job + "  update-sign:\n" + read +
            "    steps:\n      -\n        env:\n          K: ${{ secrets.UPDATE_SIGNING_KEY }}\n"
            "        run: scripts/release/sign-update.sh x y\n",
            "a step with UPDATE_SIGNING_KEY without the shell CLEAN"),
        "a local action next to the update key": ("release.yml", ok_job + "  update-sign:\n" + read +
            "    steps:\n      - uses: ./.github/actions/build\n", "not an action of ACTIONS"),
        "a call from the job with the update key": ("release.yml", ok_job + "  update-sign:\n" + read +
            "    uses: ./.github/workflows/x.yml\n", "not the workflow CALLS names for it"),
        "a file of an artefact run through an interpreter in a job of WRITE": ("release.yml", ok_job +
            "  linux-upload:\n" + W + "    steps:\n      - run: |\n          bash update/run.sh\n",
            "runs a file in a way not checked here"),
        "an interpreter in a one-line run of a job of WRITE": ("release.yml", ok_job + "  linux-upload:\n" + W +
            "    steps:\n      - run: bash update/x.sh\n", "runs a file in a way not checked here"),
        "chmod in a one-line run": ("release.yml", ok_job + "  linux-upload:\n" + W + "    steps:\n"
            "      - run: chmod +x a && a\n", "runs a file in a way not checked here"),
        "an indented ./ command": ("release.yml", ok_job + "  linux-upload:\n" + W + "    steps:\n"
            "      - run: |\n          if true; then\n            ./x\n          fi\n", "runs a file in a way not checked here"),
        "a file piped into a shell": ("release.yml", ok_job + "  linux-upload:\n" + W + "    steps:\n"
            "      - run: |\n          cat x | bash\n", "runs a file in a way not checked here"),
        "bash -c with a file": ("release.yml", ok_job + "  linux-upload:\n" + W + "    steps:\n"
            "      - run: |\n          bash -c \"$(cat x)\"\n", "runs a file in a way not checked here"),
        "eval": ("release.yml", ok_job + "  linux-upload:\n" + W + "    steps:\n"
            "      - run: eval \"$(cat x)\"\n", "runs a file in a way not checked here"),
        "another shell in a job of WRITE": ("release.yml", ok_job + "  linux-upload:\n" + W + "    steps:\n"
            "      - shell: bash update/x.sh {0}\n        run: x\n", "a shell not of SHELLS"),
        "an interpreter by its path": ("release.yml", ok_job + "  linux-upload:\n" + W + "    steps:\n"
            "      - run: /usr/bin/python3 x\n", "runs a file in a way not checked here"),
        "a quoted interpreter": ("release.yml", ok_job + "  linux-upload:\n" + W + "    steps:\n"
            "      - run: |\n          \"bash\" x\n", "runs a file in a way not checked here"),
        "python3 -I with code from a file": ("release.yml", ok_job + "  linux-upload:\n" + W + "    steps:\n"
            "      - run: |\n          python3 -I -c \"$(cat f)\"\n", "runs a file in a way not checked here"),
        "python3 -I with inline code": ("release.yml", ok_job + "  linux-upload:\n" + W + "    steps:\n"
            "      - run: python3 -I -c 'print(1)'\n", False),
        "a ./ command in a job of WRITE": ("release.yml", ok_job + "  linux-upload:\n" + W + "    steps:\n"
            "      - run: |\n          cd app && ./run\n", "runs a file in a way not checked here"),
        "a quoted uses": ("ci.yml", "jobs:\n  b:\n    steps:\n      - uses: \"actions/checkout@abc\"\n"
            "        with:\n          persist-credentials: false\n", "a quoted uses"),
        "persist-credentials quoted": ("ci.yml", "jobs:\n  b:\n    steps:\n      - uses: actions/checkout@abc\n"
            "        with:\n          persist-credentials: 'false'\n", "without persist-credentials: false"),
        "a block scalar with YAML-like shell": ("release.yml", ok_job + "  b:\n" + read + "    steps:\n"
            "      - run: |\n          echo \"a\": b *x &y\n          ls *\n", False),
        "the release token in the job that builds the images": ("release.yml", ok_job + "  images:\n"
            "    permissions:\n      packages: write\n    steps:\n      - env:\n"
            "          T: ${{ secrets.RELEASE_TOKEN || github.token }}\n        run: x\n", "a job that builds"),
        # the forms named in the second review, one each
        "a job in flow style": ("release.yml", ok_job + "  extra: {runs-on: x, steps: [{run: mvn package}]}\n",
            "flow style"),
        "a step in flow style": ("release.yml", ok_job + "  b:\n" + read + "    steps:\n      - {run: mvn package}\n",
            "flow style"),
        "defaults for the workflow": ("release.yml", "defaults:\n  run:\n    shell: bash update/x.sh {0}\n" + ok_job,
            "defaults for every job"),
        "defaults in a job of WRITE": ("release.yml", ok_job + "  linux-upload:\n" + W + "    defaults:\n"
            "      run:\n        working-directory: x\n    steps:\n      - run: x\n", "defaults in a job"),
        "a script after $GITHUB_WORKSPACE": ("release.yml", ok_job + "  linux-upload:\n" + W + "    steps:\n"
            "      - run: '\"$GITHUB_WORKSPACE\"/scripts/build.sh'\n", "names scripts/build.sh"),
        "a script after github.workspace": ("release.yml", ok_job + "  linux-upload:\n" + W + "    steps:\n"
            "      - run: ${{ github.workspace }}/tools/x.sh\n", "names tools/x.sh"),
        "a relative command outside FILES": ("release.yml", ok_job + "  linux-upload:\n" + W + "    steps:\n"
            "      - run: |\n          if true; then bin/x.sh; fi\n", "runs bin/x.sh"),
        "cd into a folder of the repository": ("release.yml", ok_job + "  linux-upload:\n" + W + "    steps:\n"
            "      - run: |\n          cd scripts/release && x\n", "cd into the repository"),
        "cd into the workspace": ("release.yml", ok_job + "  linux-upload:\n" + W + "    steps:\n"
            "      - run: cd \"$GITHUB_WORKSPACE\"\n", "cd into the repository"),
        "BASH_ENV in the env of a step": ("release.yml", ok_job + "  linux-upload:\n" + W + "    steps:\n"
            "      - env:\n          BASH_ENV: x\n        run: x\n", "BASH_ENV in an env map"),
        "PATH in the env of the job": ("release.yml", ok_job + "  linux-upload:\n" + W + "    env:\n"
            "      PATH: /tmp/x\n    steps:\n      - run: x\n", "PATH in an env map"),
        "LD_PRELOAD in the env of the job with a key": ("release.yml", ok_job.replace("      - env:\n",
            "      - env:\n          LD_PRELOAD: x\n"), "LD_PRELOAD in an env map"),
        "another variable written to GITHUB_ENV": ("release.yml", ok_job + "  linux-upload:\n" + W + "    steps:\n"
            "      - run: echo \"BASH_ENV=x\" >> \"$GITHUB_ENV\"\n", "writes to $GITHUB_ENV"),
        "GITHUB_ENV written from a file": ("release.yml", ok_job + "  linux-upload:\n" + W + "    steps:\n"
            "      - run: cat x >> \"$GITHUB_ENV\"\n", "writes to $GITHUB_ENV"),
        "a named variable written to GITHUB_ENV": ("release.yml", ok_job + "  linux-upload:\n" + W + "    steps:\n"
            "      - run: echo \"UPDATE_PUBLIC_KEY=x\" >> \"$GITHUB_ENV\"\n", False),
        "GITHUB_PATH written": ("release.yml", ok_job + "  linux-upload:\n" + W + "    steps:\n"
            "      - run: echo x >> \"$GITHUB_PATH\"\n", "writes to $GITHUB_PATH"),
        "an action by its tag in a job of WRITE": ("release.yml", ok_job + "  linux-upload:\n" + W + "    steps:\n"
            "      - uses: actions/download-artifact@v4\n", "not pinned to a commit"),
        "an action by its commit in a job of WRITE": ("release.yml", ok_job + "  linux-upload:\n" + W + "    steps:\n"
            "      - uses: actions/download-artifact@aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\n", False),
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
            hit = any(expect in p for p in problems) if isinstance(expect, str) else bool(problems) == expect
            if not hit:
                failed = True
                print(f"FAIL: {name}: {problems or 'not found'}")
            else:
                print(f"ok: {name}: {'found' if expect else 'passes'}")
    with tempfile.TemporaryDirectory() as d:  # a script of FILES calls one next to it that is not in FILES
        root = pathlib.Path(d)
        (root / "scripts/release").mkdir(parents=True)
        (root / "scripts/release/sign-rpm.sh").write_text('"$HERE/evil.sh" x\n', encoding="utf-8")
        (root / "scripts/release/sign-update.sh").write_text('"$(dirname "$0")/sign-rpm.sh"\n', encoding="utf-8")
        found = files_closed(root)
        hit = found == ["scripts/release/sign-rpm.sh: calls scripts/release/evil.sh, not a file of FILES"]
        print(("ok" if hit else "FAIL") + f": a script called by a script of FILES, not in FILES {'' if hit else found}")
        failed |= not hit
    sys.exit(1 if failed else 0)


if __name__ == "__main__":
    if sys.argv[1:] == ["--self-test"]:
        self_test()
    problems, found = check(ROOT / ".github" / "workflows")
    problems += files_closed(ROOT)
    if problems:
        sys.exit("\n".join(problems))
    missing = sorted(set(KEYS) - {n for n, _, _ in found})
    if missing:
        sys.exit(f"{', '.join(missing)} used nowhere: its job cannot sign")
    print("signing keys only in: " + ", ".join(f"{n} in {w}/{j}" for n, w, j in sorted(found)) +
          "; no workflow hands every secret on; write access only in the jobs of WRITE, which do not build (but where"
          " named); every checkout without the token; no cache of Maven in a release build; the Maven of the wrapper"
          " only as its checked archive")
