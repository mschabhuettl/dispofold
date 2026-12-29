#!/usr/bin/env python3
"""The dry run of .github/workflows/release.yml (docs/release.md, "Probelauf") against its rules:
- the mode is told only by github.event_name, in fixed forms that a tag run reduces to what it was before: a job or
  step condition ends in `&& github.event_name != 'workflow_dispatch'` (tag only) or `== ...` (dry run only), and an
  expression uses one of the guarded forms in FORMS;
- in what a dry run runs, no secret but in the guarded form `github.event_name != 'workflow_dispatch' && secrets.X ||
  github.token` (or `|| ''`), nothing that reaches outside the run (OUTWARD, on lines joined at a trailing backslash):
  no registry, Docker Hub, Snap Store, Pages, publish, tag, push, issue or pull request, no gh api; actions only from
  actions/ and docker/, pinned to a commit; no `secrets: inherit`; REGISTRY and DOCKERHUB_NAMESPACE are empty;
- the jobs in TAG_ONLY never run in a dry run, probe-cleanup only there and also after a failure, after every job
  that runs in a dry run (needs);
- the ref of the run (GITHUB_REF, GITHUB_REF_NAME, GITHUB_REF_TYPE and github.ref*) only in RELEASE_TAG and the
  version job; the uploads go to
$RELEASE_TAG; REGISTRY, DOCKERHUB_NAMESPACE, RELEASE_TAG and API are never set again in a job;
- no trigger but the tag push and the dry run by hand (without inputs), no workflow from outside;
- needs.<job> only for a job in needs;
- the workflows a dry run calls (found by their uses:, also in turn) reach nothing outside either, and read github.event_name (the caller's there,
  workflow_dispatch in a dry run) only next to `&& inputs.version == ''`, in jobs that do not run when called;
- scripts/release/probe-paths.txt lists what each mode runs ("any": not told apart by the mode);
- scripts/release/release-tag-path.txt is the tag path: release.yml, desktop-packages.yml, msix.yml and appimage.yml
  without the dry run's jobs and steps, the fixed forms replaced by what they are in a tag run (TAG_RULES). Every change of the
  tag path, wanted or not, shows as a change of that file (--write updates both files after a change; read the diff).
This checks fixed forms and makes changes visible; it does not prove that a tag run is the same as before: that is
what the review of the diff of release-tag-path.txt is for.
Usage: scripts/release/check-probe-paths.py [--write | --self-test]"""
import pathlib
import re
import shutil
import sys
import tempfile

ROOT = pathlib.Path(__file__).resolve().parents[2]
LIST = "scripts/release/probe-paths.txt"
SNAPSHOT = "scripts/release/release-tag-path.txt"
TAG_PATH = ["release.yml", "desktop-packages.yml", "msix.yml", "appimage.yml"]
# called workflows that upload to the release: the tag only through RELEASE_TAG (inputs.tag in a dry run)
UPLOADERS = {"desktop-packages.yml", "appimage.yml"}
TAGONLY = "github.event_name != 'workflow_dispatch'"
PROBE = "github.event_name == 'workflow_dispatch'"
TAG_ONLY = {"publish", "pages", "package-repo-live", "dockerhub", "dockerhub-arm64", "dockerhub-promote",
            "snap-store", "flatpak-remote"}
PROBE_ONLY = {"probe-cleanup"}
# the jobs that run publish-release.sh (also in a workflow they call), by name: WAITED upload into the draft and
# publish and promote-images wait for each (publish also in its condition); AFTER may upload after publication
# (--allow-published, only there); OWN create and publish the release
WAITED = {"images-upload", "linux-upload", "windows-upload", "desktop-arm", "desktop-flatpak", "package-repo"}
AFTER = {"snap-upload", "desktop-appimage"}
OWN = {"draft", "publish"}
ON = "on:\n  push:\n    tags: [\"v*\"]\n  workflow_dispatch:"
# the expressions that may name the mode; each is in a tag run what stood there before
FORMS = [re.compile(f + r"\Z") for f in (
    r"github\.event_name != 'workflow_dispatch' && secrets\.[A-Za-z0-9_]+ \|\| (github\.token|'')",
    r"github\.event_name != 'workflow_dispatch' && vars\.(REGISTRY|DOCKERHUB_NAMESPACE) \|\| ''",
    r"github\.event_name == 'workflow_dispatch' && format\('probe-\{0\}', github\.run_id\) \|\| github\.ref_name",
    r"github\.event_name == 'workflow_dispatch' && 'release-probe' \|\| 'release'",
    r"github\.event_name != 'workflow_dispatch' && 'release' \|\| ''",
    r"vars\.SIGNPATH_ORGANIZATION_ID != '' && github\.event_name != 'workflow_dispatch' && 180 \|\| 60",
    r"github\.event_name == 'workflow_dispatch' && 'probe-' \|\| ''",
    r"github\.event_name == 'workflow_dispatch'")]
# what each fixed form is in a tag run (event push, ref_name the tag vX.Y.Z), for the tag path in SNAPSHOT
TAG_RULES = [
    (r"\$\{\{ github\.event_name != 'workflow_dispatch' && 'release' \|\| '' \}\}", "release"),  # the environment
    (r"^\s+&& github\.event_name != 'workflow_dispatch'$", ""),  # the last line of a folded condition: drop it
    (r"^\s*if: github\.event_name != 'workflow_dispatch'$", ""),  # a condition that is only the mode: true
    (r"\s*&& github\.event_name != 'workflow_dispatch'", ""),  # a && true is a
    (r"github\.event_name != 'workflow_dispatch' && ", ""),  # true && X || Y is X || Y
    (r"((secrets|vars)\.[A-Za-z0-9_]+) \|\| ''", r"\1"),  # X || '' is X
    (r"\$\{\{ github\.event_name == 'workflow_dispatch' && 'probe-' \|\| '' \}\}", ""),
    (r"\$\{\{ github\.event_name == 'workflow_dispatch' && 'release-probe' \|\| 'release' \}\}", "release"),
    (r"github\.event_name == 'workflow_dispatch' && format\('probe-\{0\}', github\.run_id\) \|\| github\.ref_name",
     "github.ref_name"),
    (r"\$\{\{ github\.event_name == 'workflow_dispatch' \}\}", "false"),
    (r"\$RELEASE_TAG\b", "$GITHUB_REF_NAME"),  # RELEASE_TAG is github.ref_name in a tag run
    (r'set-version\.sh "v\$VERSION"', 'set-version.sh "$GITHUB_REF_NAME"'),  # VERSION is the tag without its v
    (r" \|\| steps\.probe\.outputs\.[a-z]+", ""),  # the dry run's step does not run
]
ENV = {"REGISTRY": FORMS[1], "DOCKERHUB_NAMESPACE": FORMS[1], "RELEASE_TAG": FORMS[2]}
OUTWARD = re.compile(r"deploy-pages|upload-pages-artifact|snapcraft (upload|release)|publish-release\.sh .* publish\b"
                     r"|docker (login|push)|docker/(login|build-push)-action|buildx .*--push|push-images\.sh"
                     r"|hub-readme\.py\s+[^>\s]|git push|gh release (create|edit|upload|delete)|gh workflow run"
                     r"|signpath/|github-script|gh api .*(-X|--method|-f |-F |--field|--raw-field|--input)"
                     r"|curl .*(-X *(POST|PATCH|PUT|DELETE)|--request|-d |--data|-T |--upload-file|-F |--form)"
                     r"|gh (issue|pr|api)\b|imagetools create")
ACTION = re.compile(r"^\s*(- )?uses: (\./|(actions|docker)/[A-Za-z0-9_.-]+(/[A-Za-z0-9_.-]+)*@[0-9a-f]{40}(\s|$))")
INHERIT = re.compile(r"\bsecrets\s*:\s*inherit\b", re.IGNORECASE)
REF = re.compile(r"GITHUB_REF\b|GITHUB_REF_NAME|GITHUB_REF_TYPE|github\.ref\b|github\.ref_name|github\.ref_type")
EXPRESSION = re.compile(r"\$\{\{(.*?)\}\}")
# a named secret (dot or brackets, any case), and secrets in any other use (toJSON(secrets), secrets[...], secrets.*)
SECRET = re.compile(r"""\bsecrets\s*(?:\.\s*([A-Za-z0-9_]+)|\[\s*(['"])([A-Za-z0-9_]+)\2\s*\])""", re.IGNORECASE)
EVERY = re.compile(r"""\bsecrets\b(?!\s*\.\s*[A-Za-z_]|\s*\[\s*['"][A-Za-z0-9_]+['"]\s*\])""", re.IGNORECASE)
STATUS = re.compile(r"\b(always|failure|cancelled|success)\(\)")
JOB = re.compile(r"""^  (["']?)([A-Za-z0-9_-]+)\1:\s*(#.*)?$""")


def code(lines):
    return [l for l in lines if not l.lstrip().startswith("#")]


def logical(lines):
    """The lines without comments, a line ending in a backslash joined with the next."""
    out = []
    for line in code(lines):
        if out and out[-1].endswith("\\"):
            out[-1] = out[-1][:-1] + " " + line.strip()
        else:
            out.append(line)
    return out


def tag_path(text):
    """The workflow as a tag run takes it: no comments and blank lines, without the jobs and steps of the dry run
    only, the fixed forms by TAG_RULES."""
    lines = [l for l in text.splitlines() if l.strip() and not l.lstrip().startswith("#")]
    out, i = [], 0
    while i < len(lines):
        item, job = re.match(r"^(\s*)- ", lines[i]), JOB.match(lines[i])
        if item or job:
            base = len(item.group(1)) if item else 2
            j = i + 1
            while j < len(lines) and len(lines[j]) - len(lines[j].lstrip()) > base:
                j += 1
            key = " " * (base + 2) + "if: "
            cond = [re.sub(r"^(- )?if: ", "", l.strip()) for l in lines[i:j]
                    if l.startswith(key) or (item and l.startswith(item.group(0) + "if: "))]
            if cond and (cond[0] == PROBE or cond[0].endswith("&& " + PROBE)):
                i = j
                continue
        out.append(lines[i])
        i += 1
    text = "\n".join(out)
    for a, b in TAG_RULES:
        text = re.sub(a, b, text, flags=re.M)
    return "\n".join(l for l in text.splitlines() if l.strip()) + "\n"


def parse(text):
    """{job: {"if", "needs", "head" (lines outside the steps), "steps": [{"if", "name", "lines"}]}}, workflow env
    {name: value}, and the lines of the workflow env."""
    jobs, env, envlines, job, step, part = {}, {}, [], None, None, None
    lines = text.splitlines()
    for i, line in enumerate(lines):
        if line.lstrip().startswith("#") or not line.strip():
            continue
        if re.match(r"^\S", line):
            part = line.split(":")[0]
            job = None
            continue
        if part == "env":
            envlines.append(line)
            if m := re.match(r"^  ([A-Z_]+): (.*)$", line):
                env[m.group(1)] = m.group(2)
        if part != "jobs":
            continue
        if m := JOB.match(line):
            job = jobs[m.group(2)] = {"if": "", "needs": [], "head": [], "steps": []}
            step = None
            continue
        if re.match(r"^    \S", line):
            step = None
        if re.match(r"^      - ", line) and job is not None and (step is not None or re.match(r"^    steps:\s*(#.*)?$", (job["head"] or [""])[-1])):
            step = {"if": "", "name": "", "label": line.strip()[2:], "lines": []}
            job["steps"].append(step)
        target = step["lines"] if step is not None else job["head"]
        target.append(line)
        key = re.match(r"^(    |      - |        )(if|needs|name|id|uses): ?(.*)$", line)
        if not key:
            continue
        indent, name, value = key.groups()
        if value in (">-", ">", "|"):  # folded value: the lines below
            more = []
            for nxt in lines[i + 1:]:
                if len(nxt) - len(nxt.lstrip()) <= len(indent.replace("- ", "  ")):
                    break
                more.append(nxt.strip())
            value = " ".join(more)
        if name == "needs" and indent == "    ":
            if value.startswith("["):
                k = i
                while "]" not in value:
                    k += 1
                    value += " " + lines[k].strip()
                job["needs"] = [n.strip() for n in value.strip("[]").split(",") if n.strip()]
            else:
                job["needs"] = [value.strip()]
        elif name == "if":
            (step if indent != "    " else job)["if"] = value.strip()
        elif name in ("name", "id", "uses") and step is not None and indent != "    ":
            step["name"] = step["name"] if step["name"] and name != "name" else value.strip()
    return jobs, env, envlines


def conjuncts(cond):
    return [c.strip() for c in cond.split("&&")] if "||" not in cond else [cond.strip()]


def mode(cond, where, problems):
    """any (not told apart by the mode), tag or probe, from a job or step condition."""
    parts = conjuncts(cond)
    for p in parts[:-1]:
        if "event_name" in p:
            problems.append(f"{where}: the mode must be the last part of the condition ({cond})")
    if "event_name" in cond and parts[-1] not in (TAGONLY, PROBE):
        problems.append(f"{where}: the mode not in its fixed form ({cond})")
    if parts[-1] == TAGONLY or "env.REGISTRY != ''" in parts:
        return "tag"
    return "probe" if parts[-1] == PROBE else "any"


def secrets_ok(lines, where, problems):
    for line in code(lines):
        for e in EXPRESSION.findall(line):
            e = e.strip()
            if "event_name" in e and not any(f.match(e) for f in FORMS):
                problems.append(f"{where}: the mode in an expression of no fixed form ({e})")
            if EVERY.search(e) or SECRET.search(e) and not FORMS[0].match(e):
                problems.append(f"{where}: a secret in a dry run ({line.strip()})")


def check(root):
    """Problems, the list of what each mode runs and the tag path."""
    problems, listing = [], []
    wf = root / ".github/workflows"
    text = (wf / "release.yml").read_text(encoding="utf-8")
    block = re.search(r"^on:\n(?:[ #].*\n|\n)*", text, re.M)
    if not block or "\n".join(l for l in code(block.group(0).splitlines()) if l.strip()) != ON:
        problems.append("release.yml: triggers other than the tag push and the dry run by hand (without inputs)")
    jobs, env, envlines = parse(text)
    secrets_ok(envlines, "release.yml env", problems)
    for name, form in ENV.items():
        if not form.match(env.get(name, "").removeprefix("${{").removesuffix("}}").strip()):
            problems.append(f"release.yml: env {name} not in its fixed form ({env.get(name)})")
    modes, called = {}, []
    for name, job in jobs.items():  # in order: needs come first in release.yml
        m = mode(job["if"], name, problems)
        if m == "any" and not STATUS.search(job["if"]) and any(modes.get(n) == "tag" for n in job["needs"]):
            m = "tag"  # a need that does not run in a dry run skips this job there too
        modes[name] = m
        jtext = "\n".join(job["head"] + [l for s in job["steps"] for l in s["lines"]])
        for ref in set(re.findall(r"\bneeds\.([A-Za-z0-9_-]+)\.", jtext)):
            if ref not in job["needs"]:
                problems.append(f"{name}: needs.{ref} without {ref} in needs")
        for line in code(jtext.splitlines()):
            if REF.search(line) and name != "version":
                problems.append(f"{name}: the ref of the run in place of $RELEASE_TAG ({line.strip()})")
            if INHERIT.search(line):
                problems.append(f"{name}: secrets: inherit ({line.strip()})")
            if re.match(r"^\s+(REGISTRY|DOCKERHUB_NAMESPACE|RELEASE_TAG|API):", line):
                problems.append(f"{name}: {line.split(':')[0].strip()} set again in a job ({line.strip()})")
        listing.append(f"{name}: {m}")
        if m == "tag":
            continue
        secrets_ok(job["head"], name, problems)
        for line in logical(job["head"]):
            if OUTWARD.search(line):
                problems.append(f"{name}: reaches outside in a dry run ({line.strip()})")
            if m := re.match(r"^    uses: (\S+)", line):
                if m.group(1).startswith("./.github/workflows/"):
                    called.append(m.group(1).removeprefix("./.github/workflows/"))
                else:
                    problems.append(f"{name}: a workflow from outside in a dry run ({m.group(1)})")
        for i, step in enumerate(job["steps"], 1):
            sm = mode(step["if"], f"{name} step {i}", problems)
            if sm != "any":
                listing.append(f"  {sm}: {step['name']}")
            if sm == "tag":
                continue
            secrets_ok(step["lines"], f"{name} step {i}", problems)
            for line in logical(step["lines"]):
                if OUTWARD.search(line) and not ('[ -n "$REGISTRY" ]' in line and "push-images.sh" in line):
                    problems.append(f"{name} step {i}: reaches outside in a dry run ({line.strip()})")
                if re.match(r"^\s*(- )?uses: ", line) and not ACTION.match(line):
                    problems.append(f"{name} step {i}: an action not pinned or not from actions/ or docker/ ({line.strip()})")
    for name in sorted(TAG_ONLY):
        if modes.get(name) != "tag":
            problems.append(f"{name}: runs in a dry run")
    for name in sorted(PROBE_ONLY):
        if modes.get(name) != "probe" or not jobs[name]["if"].startswith("always() "):
            problems.append(f"{name}: not a job of the dry run only, also after a failure")
        # it cleans up after every job of the dry run: one still running could upload into the deleted draft
        for other in sorted(set(modes) - {name} - set(jobs.get(name, {}).get("needs", []))):
            if modes[other] != "tag":
                problems.append(f"{name}: does not wait for {other}, which runs in a dry run")
    # the release is published, and the images promoted, only once every file is in the draft (WAITED, AFTER, OWN)
    for name, job in jobs.items():
        lines = logical(job["head"] + [l for st in job["steps"] for l in st["lines"]])
        uses = [m.group(1) for l in lines if (m := re.match(r"^    uses: \./\.github/workflows/(\S+)", l))]
        lines += [l for u in uses for l in logical((wf / u).read_text(encoding="utf-8").splitlines())]
        if any("publish-release" in l for l in lines) and name not in WAITED | AFTER | OWN:
            problems.append(f"{name}: runs publish-release.sh, but is in no list of uploaders (WAITED, AFTER, OWN)")
        if any("allow-published" in l for l in lines) and name not in AFTER:
            problems.append(f"{name}: --allow-published outside the jobs of AFTER")
        if any(re.search(r"gh\s+release\s+(upload|create|edit|delete)|uploads\.github|/assets\b", l) for l in lines):
            problems.append(f"{name}: writes to a release other than through publish-release.sh")
    for name in sorted((WAITED | AFTER | OWN) - set(jobs)):
        problems.append(f"{name}: an uploader of the lists that release.yml does not have")
    for name in sorted(WAITED & set(jobs)):
        for waiting in ("publish", "promote-images"):
            if waiting in jobs and name not in jobs[waiting]["needs"]:
                problems.append(f"{waiting}: does not wait for {name}, which uploads to the draft")
        for waiting in ("publish", "promote-images"):
            cond = jobs.get(waiting, {}).get("if", "")
            if cond and f"needs.{name}.result == 'success'" not in cond:
                problems.append(f"{waiting}: its condition does not ask for the success of {name}")
    for name in called:  # and what they call in turn
        text = (wf / name).read_text(encoding="utf-8")
        for m in re.finditer(r"^    uses: (\S+)", text, re.M):
            if not m.group(1).startswith("./.github/workflows/"):
                problems.append(f"{name}: a workflow from outside, and the dry run calls it ({m.group(1)})")
            elif m.group(1).removeprefix("./.github/workflows/") not in called:
                called.append(m.group(1).removeprefix("./.github/workflows/"))
        for line in code(text.splitlines()):
            if "github.event_name" in line and "&& inputs.version == ''" not in line:
                problems.append(f"{name}: github.event_name in a workflow the dry run calls ({line.strip()})")
            if name in UPLOADERS and REF.search(line) and not line.startswith("  RELEASE_TAG: "):
                problems.append(f"{name}: the ref of the run in place of $RELEASE_TAG ({line.strip()})")
            if INHERIT.search(line):
                problems.append(f"{name}: secrets: inherit ({line.strip()})")
        for job_name, job in parse(text)[0].items():
            if "inputs.version == ''" in conjuncts(job["if"]):
                continue  # not when called
            for line in logical(job["head"] + [l for st in job["steps"] for l in st["lines"]]):
                if OUTWARD.search(line) and not re.search(r'publish-release\.sh .*"\$RELEASE_TAG" upload', line):
                    problems.append(f"{name} {job_name}: reaches outside, and the dry run calls it ({line.strip()})")
    listing = "\n".join(["# What the dry run of release.yml runs: any (not told apart by the mode), tag (only a tag",
                         "# run), probe (only a dry run). From scripts/release/check-probe-paths.py --write; steps",
                         "# listed only where not any."] + listing) + "\n"
    snapshot = "".join([f"# The tag path of {w} (scripts/release/check-probe-paths.py --write)\n"
                        + tag_path((wf / w).read_text(encoding="utf-8")) for w in TAG_PATH])
    for file, want in ((LIST, listing), (SNAPSHOT, snapshot)):
        have = (root / file).read_text(encoding="utf-8") if (root / file).exists() else ""
        if have != want:
            problems.append(f"{file} is not what the workflows do: the "
                            + ("tag path changed" if file == SNAPSHOT else "paths of the modes changed")
                            + "; scripts/release/check-probe-paths.py --write, then read its diff")
    return problems, listing, snapshot


def self_test():
    """The real workflow passes; each planted break is found."""
    real = (ROOT / ".github/workflows/release.yml").read_text(encoding="utf-8")
    sh = next(l for l in real.splitlines() if l.startswith("        shell: /usr/bin/env -u BASH_ENV")) + "\n"
    cases = {
        "the workflow as it is": (lambda s: s, None),
        "publish without the mode": (lambda s: s.replace("\n      && github.event_name != 'workflow_dispatch'\n", "\n"),
                                     "publish: runs in a dry run"),
        "the real package key in a dry run": (lambda s: s.replace(
            "if: steps.gate.outputs.enabled == 'true' && github.event_name != 'workflow_dispatch'\n" + sh + "        env:\n"
            "          PACKAGES_GPG_KEY", "if: steps.gate.outputs.enabled == 'true'\n" + sh + "        env:\n"
            "          PACKAGES_GPG_KEY", 1),
            "a secret in a dry run"),
        "the real update key in a dry run": (lambda s: s.replace(
            "        if: github.event_name != 'workflow_dispatch'\n" + sh + "        env:\n          UPDATE_SIGNING_KEY",
            sh + "        env:\n          UPDATE_SIGNING_KEY"), "a secret in a dry run"),
        "the registry in a dry run": (lambda s: s.replace(
            "REGISTRY: ${{ github.event_name != 'workflow_dispatch' && vars.REGISTRY || '' }}",
            "REGISTRY: ${{ vars.REGISTRY }}"), "env REGISTRY not in its fixed form"),
        "the release token unguarded": (lambda s: s.replace(
            "github.event_name != 'workflow_dispatch' && secrets.RELEASE_TOKEN || github.token",
            "secrets.RELEASE_TOKEN || github.token", 1), "a secret in a dry run"),
        "an upload to the tag of the run": (lambda s: s.replace('"$RELEASE_TAG" upload', '"$GITHUB_REF_NAME" upload', 1),
                                            "the ref of the run in place of $RELEASE_TAG"),
        "a secret in brackets and another case": (lambda s: s.replace(
            "        run: scripts/release/sign-update.sh sign/bundle.json \"$(cat",
            "        env:\n          K: ${{ Secrets['update_signing_key'] }}\n"
            "        run: scripts/release/sign-update.sh sign/bundle.json \"$(cat"),
            "a secret in a dry run"),
        "the cleanup not after a job of the dry run": (lambda s: s.replace(
            " desktop-appimage, appimage-missing,", " appimage-missing,"),
            "probe-cleanup: does not wait for desktop-appimage, which runs in a dry run"),
        "publish before the Windows files are in the draft": (lambda s: s.replace(
            "      windows-upload, desktop-arm, desktop-flatpak,", "      desktop-arm, desktop-flatpak,"),
            "publish: does not wait for windows-upload, which uploads to the draft"),
        "images promoted before the Linux files are in the draft": (lambda s: s.replace(
            "desktop-linux, linux-upload, desktop-windows, windows-upload,\n      desktop-arm,",
            "desktop-linux, desktop-windows, windows-upload,\n      desktop-arm,"),
            "promote-images: does not wait for linux-upload, which uploads to the draft"),
        "publish before a called workflow uploads": (lambda s: s.replace(
            "promote-images, desktop-linux, linux-upload, desktop-windows,\n      windows-upload, desktop-arm,",
            "promote-images, desktop-linux, linux-upload, desktop-windows,\n      windows-upload,"),
            "publish: does not wait for desktop-arm, which uploads to the draft"),
        "publish without the success of an upload job in its condition": (lambda s: s.replace(
            "      && needs.windows-upload.result == 'success'\n", ""),
            "publish: its condition does not ask for the success of windows-upload"),
        "a new upload job, quoted": (lambda s: s.replace("\n  probe-cleanup:\n", "\n  extra:\n    needs: [draft]\n"
            "    runs-on: ubuntu-latest\n    steps:\n      - run: scripts/release/publish-release.sh x y z \"upload\" d\n"
            "\n  probe-cleanup:\n", 1), "extra: runs publish-release.sh, but is in no list of uploaders"),
        "an upload job that may come after publication": (lambda s: s.replace(
            '"$RELEASE_TAG" upload release-assets\n', '"$RELEASE_TAG" upload release-assets --allow-published\n', 1),
            "--allow-published outside the jobs of AFTER"),
        "an upload with gh": (lambda s: s.replace(
            '"$RELEASE_TAG" upload release-assets\n', '"$RELEASE_TAG" upload release-assets\n'
            '          gh release upload "$RELEASE_TAG" x\n', 1), "writes to a release other than through"),
        "all secrets handed on": (lambda s: s.replace(
            "  probe-cleanup:\n", "  probe-cleanup:\n    env:\n      ALL: ${{ toJSON(secrets) }}\n"),
            "a secret in a dry run"),
        "a secret in the workflow env": (lambda s: s.replace(
            "\njobs:\n", "\n  K: ${{ secrets.UPDATE_SIGNING_KEY }}\njobs:\n", 1), "release.yml env: a secret"),
        "the registry set again in a job": (lambda s: s.replace(
            "    outputs:\n      # the pushed <version>", "    env:\n      REGISTRY: ${{ vars.REGISTRY }}\n    outputs:\n"
            "      # the pushed <version>"), "REGISTRY set again in a job"),
        "a push with buildx in a dry run": (lambda s: s.replace(
            "        run: scripts/release/set-version.sh \"v$VERSION\"\n", "        run: docker buildx build --push .\n", 1),
            "reaches outside in a dry run"),
        "a workflow from outside": (lambda s: s.replace(
            "    uses: ./.github/workflows/ci.yml", "    uses: someone/else/.github/workflows/ci.yml@v1"),
            "a workflow from outside"),
        "a scheduled run": (lambda s: s.replace("  workflow_dispatch:\n", "  workflow_dispatch:\n  schedule:\n"
                                                "    - cron: \"0 1 * * *\"\n", 1), "triggers other than"),
        "inputs for the dry run": (lambda s: s.replace("  workflow_dispatch:\n", "  workflow_dispatch:\n    inputs:\n"
                                                       "      version:\n        type: string\n", 1), "triggers other than"),
        "a job key with a comment": (lambda s: s.rstrip("\n") + "\n\n  extra: # more\n    runs-on: ubuntu-latest\n"
                                     "    steps:\n      - run: git push origin HEAD\n", "extra step 1: reaches outside"),
        "Pages deployed in a dry run": (lambda s: s.replace(
            "      - name: Artefacts of the dry run deleted but the self-test diagnostics, none left\n",
            "      - uses: actions/deploy-pages@v5\n      - name: Artefacts of the dry run deleted but the self-test diagnostics, none left\n"),
            "reaches outside in a dry run"),
        "the Flatpak repository in a dry run": (lambda s: s.replace(
            "    needs: [version, ci, draft]\n    if: github.event_name != 'workflow_dispatch'\n", "    needs: [version, ci, draft]\n"),
            "flatpak-remote: runs in a dry run"),
        "cleanup not after a failure": (lambda s: s.replace(
            "if: always() && github.event_name == 'workflow_dispatch'", "if: github.event_name == 'workflow_dispatch'"),
            "probe-cleanup: not a job of the dry run only"),
        "the mode in front": (lambda s: s.replace(
            "if: needs.package-repo.outputs.enabled == 'true' && github.event_name != 'workflow_dispatch'",
            "if: github.event_name != 'workflow_dispatch' && needs.package-repo.outputs.enabled == 'true'"),
            "the mode must be the last part"),
        "the mode in another form": (lambda s: s.replace(
            "github.event_name != 'workflow_dispatch' && vars.DOCKERHUB_NAMESPACE || ''",
            "github.event_name == 'push' && vars.DOCKERHUB_NAMESPACE || ''"), "not in its fixed form"),
        "an output of a job not in needs": (lambda s: s.replace(
            "  publish:\n", "  publish:\n    env:\n      V: ${{ needs.version.outputs.version }}\n"),
            "needs.version without version in needs"),
        "a tag pushed in a dry run": (lambda s: s.replace(
            '|| git tag "v$VERSION"', '|| git tag "v$VERSION" && git push origin "v$VERSION"', 1),
            "reaches outside in a dry run"),
        "secrets: inherit on a called workflow": (lambda s: s.replace(
            "    uses: ./.github/workflows/ci.yml\n", "    uses: ./.github/workflows/ci.yml\n    secrets: inherit\n"),
            "secrets: inherit"),
        "a curl DELETE over two lines": (lambda s: s.replace(
            "      - name: Artefacts of the dry run deleted but the self-test diagnostics, none left\n", "      - name: x\n        env:\n          T: ${{ github.token }}\n        run: |\n"
            "          curl -fsS -H \"Authorization: token $T\" \\\n            -X DELETE \"$API/repos/o/r/git/refs/tags/v1.0.0\"\n"
            "      - name: Artefacts of the dry run deleted but the self-test diagnostics, none left\n"), "reaches outside in a dry run"),
        "gh issue comment": (lambda s: s.replace(
            "      - name: Artefacts of the dry run deleted but the self-test diagnostics, none left\n", "      - name: x\n        run: gh issue comment 1 --body hi\n      - name: Artefacts of the dry run deleted but the self-test diagnostics, none left\n"), "reaches outside in a dry run"),
        "imagetools create": (lambda s: s.replace(
            "        run: scripts/release/image-tags.sh \"$VERSION\"\n",
            "        run: docker buildx imagetools create -t ghcr.io/o/x:latest ghcr.io/o/x:1\n"), "reaches outside in a dry run"),
        "an action from elsewhere": (lambda s: s.replace(
            "      - name: Artefacts of the dry run deleted but the self-test diagnostics, none left\n", "      - uses: softprops/action-gh-release@v2\n        with:\n          tag_name: v9.9.9\n      - name: Artefacts of the dry run deleted but the self-test diagnostics, none left\n"),
            "an action not pinned or not from actions/ or docker/"),
        "a tag-only step changed": (lambda s: s.replace(
            '          scripts/release/sign-update.sh sign/bundle.json "$public"\n', "          echo skipped\n", 1),
            "tag path changed"),
        "a tag deleted in the publish step": (lambda s: s.replace(
            '"$RELEASE_TAG" publish\n', '"$RELEASE_TAG" publish; git push origin --delete v0.1.0\n'), "tag path changed"),
        "the version of a tag run changed": (lambda s: s.replace(
            'scripts/release/set-version.sh "v$VERSION"', 'scripts/release/set-version.sh "v0.0.0"', 1), "tag path changed"),
        "a job told apart by github.ref_type": (lambda s: s.rstrip("\n") + (
            "\n\n  extra:\n    needs: [version]\n    if: github.ref_type == 'branch'\n    runs-on: ubuntu-latest\n"
            "    steps:\n      - run: gh pr create --fill\n"), "the ref of the run"),
        "GITHUB_REF as the tag": (lambda s: s.replace(
            '"$RELEASE_TAG" upload release-assets\n', '"${GITHUB_REF#refs/tags/}" upload release-assets\n', 1),
            "the ref of the run"),
        "the store identity read in a dry run": (lambda s: s.replace(
            "MS_PUBLISHER_ID: ${{ github.event_name != 'workflow_dispatch' && secrets.MS_PUBLISHER_ID || '' }}",
            "MS_PUBLISHER_ID: ${{ secrets.MS_PUBLISHER_ID }}"), "a secret in a dry run"),
    }
    called = {
        "a called workflow reads the caller's event": ("msix.yml", lambda s: s.replace(
            "if: ${{ !github.event.inputs.version }}", "if: github.event_name != 'workflow_dispatch'"),
            "github.event_name in a workflow the dry run calls"),
        "the check jobs of the ARM workflow when called": ("desktop-packages.yml", lambda s: s.replace(
            "if: github.event_name == 'workflow_dispatch' && inputs.version == ''", "if: inputs.publish == false"),
            "reaches outside, and the dry run calls it"),
        "publish from a called workflow": ("desktop-packages.yml", lambda s: s.replace(
            '"$RELEASE_TAG" upload macos', '"$RELEASE_TAG" publish', 1),
            "reaches outside, and the dry run calls it"),
        "the tag path of a called workflow changed": ("msix.yml", lambda s: s.replace(
            "inputs.test_identity && 'CN=Dispofold Test' || secrets.MS_PUBLISHER_ID", "'CN=Someone'"),
            "tag path changed"),
        "a workflow called in turn": ("flatpak.yml", lambda s: s.replace(
            "        uses: actions/upload-artifact@", "        run: git push origin HEAD\n      - uses: actions/upload-artifact@", 1),
            "flatpak.yml"),
    }
    failed = False
    for name, (change, expect) in cases.items():
        with tempfile.TemporaryDirectory() as d:
            root = pathlib.Path(d)
            shutil.copytree(ROOT / ".github/workflows", root / ".github/workflows")
            shutil.copytree(ROOT / "scripts/release", root / "scripts/release")
            changed = change(real)
            if expect and changed == real:
                print(f"FAIL {name}: the change did not apply")
                failed = True
                continue
            (root / ".github/workflows/release.yml").write_text(changed, encoding="utf-8")
            problems = check(root)[0]
            hit = any(expect in p for p in problems) if expect else not problems
            print(("ok  " if hit else "FAIL") + f" {name}" + ("" if hit else f": {problems}"))
            failed |= not hit
    for name, (file, change, expect) in called.items():
        with tempfile.TemporaryDirectory() as d:
            root = pathlib.Path(d)
            shutil.copytree(ROOT / ".github/workflows", root / ".github/workflows")
            shutil.copytree(ROOT / "scripts/release", root / "scripts/release")
            target = root / ".github/workflows" / file
            text = target.read_text(encoding="utf-8")
            target.write_text(change(text), encoding="utf-8")
            problems = check(root)[0]
            hit = change(text) != text and any(expect in p for p in problems)
            print(("ok  " if hit else "FAIL") + f" {name}" + ("" if hit else f": {problems}"))
            failed |= not hit
    sys.exit(1 if failed else 0)


if __name__ == "__main__":
    if sys.argv[1:] == ["--self-test"]:
        self_test()
    problems, listing, snapshot = check(ROOT)
    if sys.argv[1:] == ["--write"]:
        (ROOT / LIST).write_text(listing, encoding="utf-8")
        (ROOT / SNAPSHOT).write_text(snapshot, encoding="utf-8")
        problems = [p for p in problems if " --write, " not in p]
    for p in problems:
        print(p)
    if not problems:
        print("dry run paths ok")
    sys.exit(1 if problems else 0)
