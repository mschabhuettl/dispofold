#!/usr/bin/env python3
"""The dry run of .github/workflows/release.yml (docs/release.md, "Probelauf") against its rules:
- the mode is told only by github.event_name, in fixed forms that a tag run reduces to what it was before: a job or
  step condition ends in `&& github.event_name != 'workflow_dispatch'` (tag only) or `== ...` (dry run only), and an
  expression uses one of the guarded forms in FORMS;
- in what a dry run runs, no secret but the guarded RELEASE_TOKEN (which a dry run replaces by the job token) and the
  Store package identity (ALLOWED), and nothing that reaches outside the run (OUTWARD): no registry, Docker Hub,
  Snap Store, Pages, publish, tag or push; REGISTRY and DOCKERHUB_NAMESPACE are empty in a dry run;
- the jobs in TAG_ONLY never run in a dry run, probe-cleanup only there and also after a failure;
- the tag of the run (GITHUB_REF_NAME, github.ref_name) only in RELEASE_TAG and the version job; the uploads go to
  $RELEASE_TAG; REGISTRY, DOCKERHUB_NAMESPACE, RELEASE_TAG and API are never set again in a job;
- no trigger but the tag push and the dry run by hand (without inputs), no workflow from outside;
- needs.<job> only for a job in needs;
- the workflows a dry run calls (found by their uses:, also in turn) reach nothing outside either, and read github.event_name (the caller's there,
  workflow_dispatch in a dry run) only next to `&& inputs.version == ''`, in jobs that do not run when called;
- scripts/release/probe-paths.txt lists what each mode runs (--write to update it after a change).
Usage: scripts/release/check-probe-paths.py [--write | --self-test]"""
import pathlib
import re
import shutil
import sys
import tempfile

ROOT = pathlib.Path(__file__).resolve().parents[2]
LIST = "scripts/release/probe-paths.txt"
TAGONLY = "github.event_name != 'workflow_dispatch'"
PROBE = "github.event_name == 'workflow_dispatch'"
TAG_ONLY = {"publish", "pages", "package-repo-live", "dockerhub", "dockerhub-arm64", "dockerhub-promote",
            "snap-store", "flatpak-remote"}
PROBE_ONLY = {"probe-cleanup"}
ON = "on:\n  push:\n    tags: [\"v*\"]\n  workflow_dispatch:"
ALLOWED = {"MS_PACKAGE_IDENTITY_NAME", "MS_PUBLISHER_ID", "MS_PUBLISHER_DISPLAY_NAME"}
# the expressions that may name the mode; each is in a tag run what stood there before
FORMS = [re.compile(f + r"\Z") for f in (
    r"github\.event_name != 'workflow_dispatch' && secrets\.RELEASE_TOKEN \|\| (github\.token|'')",
    r"github\.event_name != 'workflow_dispatch' && vars\.(REGISTRY|DOCKERHUB_NAMESPACE) \|\| ''",
    r"github\.event_name == 'workflow_dispatch' && format\('probe-\{0\}', github\.run_id\) \|\| github\.ref_name",
    r"github\.event_name == 'workflow_dispatch' && 'release-probe' \|\| 'release'",
    r"vars\.SIGNPATH_ORGANIZATION_ID != '' && github\.event_name != 'workflow_dispatch' && 180 \|\| 60",
    r"github\.event_name == 'workflow_dispatch' && 'probe-' \|\| ''")]
ENV = {"REGISTRY": FORMS[1], "DOCKERHUB_NAMESPACE": FORMS[1], "RELEASE_TAG": FORMS[2]}
OUTWARD = re.compile(r"deploy-pages|upload-pages-artifact|snapcraft (upload|release)|publish-release\.sh .* publish\b"
                     r"|docker (login|push)|docker/(login|build-push)-action|buildx .*--push|push-images\.sh"
                     r"|hub-readme\.py\s+[^>\s]|git push|gh release (create|edit|upload|delete)|gh workflow run"
                     r"|signpath/|github-script|gh api .*(-X|--method|-f |-F |--field|--raw-field|--input)"
                     r"|curl .*(-X *(POST|PATCH|PUT|DELETE)|--request|-d |--data|-T |--upload-file|-F |--form)")
EXPRESSION = re.compile(r"\$\{\{(.*?)\}\}")
# a named secret (dot or brackets, any case), and secrets in any other use (toJSON(secrets), secrets[...], secrets.*)
SECRET = re.compile(r"""\bsecrets\s*(?:\.\s*([A-Za-z0-9_]+)|\[\s*(['"])([A-Za-z0-9_]+)\2\s*\])""", re.IGNORECASE)
EVERY = re.compile(r"""\bsecrets\b(?!\s*\.\s*[A-Za-z_]|\s*\[\s*['"][A-Za-z0-9_]+['"]\s*\])""", re.IGNORECASE)
STATUS = re.compile(r"\b(always|failure|cancelled|success)\(\)")
JOB = re.compile(r"""^  (["']?)([A-Za-z0-9_-]+)\1:\s*(#.*)?$""")


def code(lines):
    return [l for l in lines if not l.lstrip().startswith("#")]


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
    """both, tag or probe, from a job or step condition."""
    parts = conjuncts(cond)
    for p in parts[:-1]:
        if "event_name" in p:
            problems.append(f"{where}: the mode must be the last part of the condition ({cond})")
    if "event_name" in cond and parts[-1] not in (TAGONLY, PROBE):
        problems.append(f"{where}: the mode not in its fixed form ({cond})")
    if parts[-1] == TAGONLY or "env.REGISTRY != ''" in parts:
        return "tag"
    return "probe" if parts[-1] == PROBE else "both"


def secrets_ok(lines, where, problems):
    for line in code(lines):
        for e in EXPRESSION.findall(line):
            e = e.strip()
            if "event_name" in e and not any(f.match(e) for f in FORMS):
                problems.append(f"{where}: the mode in an expression of no fixed form ({e})")
            names = {(m.group(1) or m.group(3)).upper() for m in SECRET.finditer(e)}
            if EVERY.search(e) or names and not (names <= ALLOWED or FORMS[0].match(e)):
                problems.append(f"{where}: a secret in a dry run ({line.strip()})")


def check(root):
    """Problems, and the list of what each mode runs."""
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
        if m == "both" and not STATUS.search(job["if"]) and any(modes.get(n) == "tag" for n in job["needs"]):
            m = "tag"  # a need that does not run in a dry run skips this job there too
        modes[name] = m
        jtext = "\n".join(job["head"] + [l for s in job["steps"] for l in s["lines"]])
        for ref in set(re.findall(r"\bneeds\.([A-Za-z0-9_-]+)\.", jtext)):
            if ref not in job["needs"]:
                problems.append(f"{name}: needs.{ref} without {ref} in needs")
        for line in code(jtext.splitlines()):
            if re.search(r"GITHUB_REF_NAME|github\.ref_name", line) and name != "version":
                problems.append(f"{name}: the tag of the run in place of $RELEASE_TAG ({line.strip()})")
            if re.match(r"^\s+(REGISTRY|DOCKERHUB_NAMESPACE|RELEASE_TAG|API):", line):
                problems.append(f"{name}: {line.split(':')[0].strip()} set again in a job ({line.strip()})")
        listing.append(f"{name}: {m}")
        if m == "tag":
            continue
        secrets_ok(job["head"], name, problems)
        for line in code(job["head"]):
            if OUTWARD.search(line):
                problems.append(f"{name}: reaches outside in a dry run ({line.strip()})")
            if m := re.match(r"^    uses: (\S+)", line):
                if m.group(1).startswith("./.github/workflows/"):
                    called.append(m.group(1).removeprefix("./.github/workflows/"))
                else:
                    problems.append(f"{name}: a workflow from outside in a dry run ({m.group(1)})")
        for i, step in enumerate(job["steps"], 1):
            sm = mode(step["if"], f"{name} step {i}", problems)
            if sm != "both":
                listing.append(f"  {sm}: {step['name']}")
            if sm == "tag":
                continue
            secrets_ok(step["lines"], f"{name} step {i}", problems)
            for line in code(step["lines"]):
                if OUTWARD.search(line) and not ('[ -n "$REGISTRY" ]' in line and "push-images.sh" in line):
                    problems.append(f"{name} step {i}: reaches outside in a dry run ({line.strip()})")
    for name in sorted(TAG_ONLY):
        if modes.get(name) != "tag":
            problems.append(f"{name}: runs in a dry run")
    for name in sorted(PROBE_ONLY):
        if modes.get(name) != "probe" or not jobs[name]["if"].startswith("always() "):
            problems.append(f"{name}: not a job of the dry run only, also after a failure")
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
            if name == "desktop-packages.yml" and re.search(r"GITHUB_REF_NAME|github\.ref_name", line) \
                    and not line.startswith("  RELEASE_TAG: "):
                problems.append(f"{name}: the tag of the run in place of $RELEASE_TAG ({line.strip()})")
        for job_name, job in parse(text)[0].items():
            if "inputs.version == ''" in conjuncts(job["if"]):
                continue  # not when called
            for line in code(job["head"] + [l for st in job["steps"] for l in st["lines"]]):
                if OUTWARD.search(line) and not re.search(r'publish-release\.sh .*"\$RELEASE_TAG" upload', line):
                    problems.append(f"{name} {job_name}: reaches outside, and the dry run calls it ({line.strip()})")
    return problems, "\n".join(["# What the dry run of release.yml runs (both, tag only, dry run only), from",
                                "# scripts/release/check-probe-paths.py --write. Steps listed only where not both."]
                               + listing) + "\n"


def self_test():
    """The real workflow passes; each planted break is found."""
    real = (ROOT / ".github/workflows/release.yml").read_text(encoding="utf-8")
    cases = {
        "the workflow as it is": (lambda s: s, None),
        "publish without the mode": (lambda s: s.replace("\n      && github.event_name != 'workflow_dispatch'\n", "\n"),
                                     "publish: runs in a dry run"),
        "the real package key in a dry run": (lambda s: s.replace(
            "if: steps.gate.outputs.enabled == 'true' && github.event_name != 'workflow_dispatch'\n        env:\n"
            "          PACKAGES_GPG_KEY", "if: steps.gate.outputs.enabled == 'true'\n        env:\n          PACKAGES_GPG_KEY", 1),
            "a secret in a dry run"),
        "the real update key in a dry run": (lambda s: s.replace(
            "        if: github.event_name != 'workflow_dispatch'\n        env:\n          UPDATE_SIGNING_KEY",
            "        env:\n          UPDATE_SIGNING_KEY"), "a secret in a dry run"),
        "the registry in a dry run": (lambda s: s.replace(
            "REGISTRY: ${{ github.event_name != 'workflow_dispatch' && vars.REGISTRY || '' }}",
            "REGISTRY: ${{ vars.REGISTRY }}"), "env REGISTRY not in its fixed form"),
        "the release token unguarded": (lambda s: s.replace(
            "github.event_name != 'workflow_dispatch' && secrets.RELEASE_TOKEN || github.token",
            "secrets.RELEASE_TOKEN || github.token", 1), "a secret in a dry run"),
        "an upload to the tag of the run": (lambda s: s.replace('"$RELEASE_TAG" upload', '"$GITHUB_REF_NAME" upload', 1),
                                            "the tag of the run in place of $RELEASE_TAG"),
        "a secret in brackets and another case": (lambda s: s.replace(
            "        run: scripts/desktop/update-bundle.sh \"$VERSION\" release-assets \"$RUNNER_TEMP/key/update.key\"\n",
            "        env:\n          K: ${{ Secrets['update_signing_key'] }}\n"
            "        run: scripts/desktop/update-bundle.sh \"$VERSION\" release-assets \"$RUNNER_TEMP/key/update.key\"\n"),
            "a secret in a dry run"),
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
            "      - name: Draft of the dry run deleted, no tag of it\n",
            "      - uses: actions/deploy-pages@v5\n      - name: Draft of the dry run deleted, no tag of it\n"),
            "reaches outside in a dry run"),
        "the Flatpak repository in a dry run": (lambda s: s.replace(
            "    needs: [version, draft]\n    if: github.event_name != 'workflow_dispatch'\n", "    needs: [version, draft]\n"),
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
    }
    called = {
        "a called workflow reads the caller's event": ("msix.yml", lambda s: s.replace(
            "if: ${{ !github.event.inputs.version }}", "if: github.event_name != 'workflow_dispatch'"),
            "github.event_name in a workflow the dry run calls"),
        "the check jobs of the ARM workflow when called": ("desktop-packages.yml", lambda s: s.replace(
            "if: github.event_name == 'workflow_dispatch' && inputs.version == ''", "if: inputs.publish == false"),
            "reaches outside, and the dry run calls it"),
        "publish from a called workflow": ("desktop-packages.yml", lambda s: s.replace(
            '"$RELEASE_TAG" upload release-assets', '"$RELEASE_TAG" publish', 1),
            "reaches outside, and the dry run calls it"),
        "a workflow called in turn": ("flatpak.yml", lambda s: s.replace(
            "        uses: actions/upload-artifact@", "        run: git push origin HEAD\n      - uses: actions/upload-artifact@", 1),
            "flatpak.yml"),
    }
    failed = False
    for name, (change, expect) in cases.items():
        with tempfile.TemporaryDirectory() as d:
            root = pathlib.Path(d)
            shutil.copytree(ROOT / ".github/workflows", root / ".github/workflows")
            changed = change(real)
            if expect and changed == real:
                print(f"FAIL {name}: the change did not apply")
                failed = True
                continue
            (root / ".github/workflows/release.yml").write_text(changed, encoding="utf-8")
            problems, _ = check(root)
            hit = any(expect in p for p in problems) if expect else not problems
            print(("ok  " if hit else "FAIL") + f" {name}" + ("" if hit else f": {problems}"))
            failed |= not hit
    for name, (file, change, expect) in called.items():
        with tempfile.TemporaryDirectory() as d:
            root = pathlib.Path(d)
            shutil.copytree(ROOT / ".github/workflows", root / ".github/workflows")
            target = root / ".github/workflows" / file
            text = target.read_text(encoding="utf-8")
            target.write_text(change(text), encoding="utf-8")
            problems, _ = check(root)
            hit = change(text) != text and any(expect in p for p in problems)
            print(("ok  " if hit else "FAIL") + f" {name}" + ("" if hit else f": {problems}"))
            failed |= not hit
    sys.exit(1 if failed else 0)


if __name__ == "__main__":
    if sys.argv[1:] == ["--self-test"]:
        self_test()
    problems, listing = check(ROOT)
    for p in problems:
        print(p)
    if sys.argv[1:] == ["--write"]:
        (ROOT / LIST).write_text(listing, encoding="utf-8")
    elif not (ROOT / LIST).exists() or (ROOT / LIST).read_text(encoding="utf-8") != listing:
        problems.append(f"{LIST} is not what release.yml runs: scripts/release/check-probe-paths.py --write")
        print(problems[-1])
    if not problems:
        print("dry run paths ok")
    sys.exit(1 if problems else 0)
