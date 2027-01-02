#!/usr/bin/env python3
"""Makes the files of one release for backend/src/test/resources/compat/ with that release itself.

Starts the published server image of the release on an empty PostgreSQL, loads the small invented dataset of the
release's own tag, works on it over the API (rules, a loaded corrections file, a closed and an open month; a resting
shift and demand on the day after where the release has them) and saves what the release writes: the full backup and
the dataset export. The .expected.json next to each file is made of the same release's own API answers, never of a
later version's. Needs docker, git with the tags, Python 3 (standard library only).

Usage: tools/compat/make-fixture.py <release, e.g. 0.58.0> <folder> [backup|dataset]...   (default: both)
"""

import hashlib
import http.cookiejar
import json
import subprocess
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

IMAGE = "ghcr.io/mschabhuettl/dispofold-backend"
POSTGRES = "postgres:17-alpine"
DATASET = "tests/fixtures/synthetic/small-dataset-2027-01.synthetic.json"
PASSWORD = "Sicherung aus alten Zeiten"  # invented data only, so it may be named (also in OldReleaseFilesTest)
# the login planer/planpw of the backend's tests
USERS = "planer:$2b$04$iCj70OyOjOM3M./1DkDrOuWSMZ6Tl9QAtGjxatohuHZeMs0eOr6fO:planner"
NAME = "dispofold-compat"
MOVES = 20_000


def run(*command):
    return subprocess.run(command, check=True, capture_output=True, text=True).stdout.strip()


class Api:
    def __init__(self, base):
        self.base = base
        self.opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))

    def raw(self, method, path, body=None, content="application/json", **headers):
        data = body if body is None or isinstance(body, bytes) else json.dumps(body).encode()
        request = urllib.request.Request(self.base + path, data, method=method)
        if data is not None:
            request.add_header("Content-Type", content)
        for name, value in headers.items():
            request.add_header(name.replace("_", "-"), str(value))
        try:
            with self.opener.open(request, timeout=120) as answer:
                return answer.read()
        except urllib.error.HTTPError as e:
            sys.exit(f"{method} {path}: {e.code} {e.read().decode(errors='replace')[:600]}")

    def __call__(self, method, path, body=None, **headers):
        answer = self.raw(method, path, body, **headers)
        return json.loads(answer) if answer else None

    def login(self):
        form = urllib.parse.urlencode({"j_username": "planer", "j_password": "planpw"}).encode()
        try:
            self.opener.open(self.base + "/j_security_check", form, timeout=60).close()
        except urllib.error.HTTPError as e:
            if e.code != 404:  # it leads on to the page /, which only the frontend's image has
                raise
        assert self("GET", "/api/me")["role"] == "planner"


def start(release):
    stop()
    run("docker", "network", "create", NAME)
    run("docker", "run", "-d", "--name", NAME + "-db", "--network", NAME, "--tmpfs", "/var/lib/postgresql/data",
        "-e", "POSTGRES_PASSWORD=compat", "-e", "POSTGRES_USER=dienstplanung", "-e", "POSTGRES_DB=dienstplanung", POSTGRES)
    for _ in range(60):
        # over TCP: the server that sets the database up listens on the socket only
        if subprocess.run(["docker", "exec", NAME + "-db", "pg_isready", "-q", "-h", "127.0.0.1", "-U", "dienstplanung"]).returncode == 0:
            break
        time.sleep(1)
    run("docker", "run", "-d", "--name", NAME, "--network", NAME, "-p", "127.0.0.1::8080",
        "-e", f"DB_URL=jdbc:postgresql://{NAME}-db:5432/dienstplanung", "-e", "DB_PASSWORD=compat",
        "-e", "SESSION_ENCRYPTION_KEY=" + hashlib.sha256(b"compat").hexdigest(), "-e", "APP_USERS=" + USERS,
        "-e", "JAVA_OPTS=-Xmx2g", "-e", "DISPOFOLD_UPDATE_CHECK=false", f"{IMAGE}:{release}")
    base = "http://" + run("docker", "port", NAME, "8080/tcp").splitlines()[0]
    for _ in range(120):
        try:
            urllib.request.urlopen(base + "/q/health/ready", timeout=5).close()
            return Api(base)
        except OSError:
            time.sleep(1)
    sys.exit(run("docker", "logs", "--tail", "40", NAME))


def stop():
    subprocess.run(["docker", "rm", "-f", "-v", NAME, NAME + "-db"], capture_output=True)
    subprocess.run(["docker", "network", "rm", NAME], capture_output=True)


def change(api, kind, key, field, value):
    data = api("GET", "/api/dataset")
    item = next(i for i in data[kind] if i["id"] == key)
    api("PUT", f"/api/dataset/{kind}/{key}", {**item, field: value}, If_Match=data["revision"])


def solve(api, month):
    def version():
        return (api("GET", f"/api/plans/{month}")["plan"] or {}).get("updated") or "none"

    api("POST", f"/api/plans/{month}/solve", {"seed": 1, "moveLimit": MOVES}, If_Match=version())
    while api("GET", f"/api/plans/{month}")["solving"]:
        time.sleep(1)
    return version()


def work(api, tag, number):
    """The same steps in every release, as far as it has them; the accounts the closed month wrote."""
    api("POST", "/api/import/dataset", run("git", "-C", str(Path(__file__).parent), "show", f"{tag}:{DATASET}").encode())
    rules = api("GET", "/api/rules")
    api("PUT", "/api/rules", {**rules, "maxBlock": 5, "weights": {**rules["weights"], "wishes": 77}},
        If_Match=rules.get("revision", 0))
    if number >= (0, 20):
        api("PUT", "/api/data/corrections/loaded", {"format": "dispofold/corrections", "version": 2,
            "people": {"P0003": {"weeklyHours": 30.0}}})
    if number == (0, 80) or number >= (0, 82):  # 0.81 without, so that one file has demand on the day after alone
        change(api, "shifts", "TV-S", "resting", True)
    if number >= (0, 81):
        api("POST", "/api/dataset/demand", {"areaId": "DR", "days": ["SAT"], "from": "05:00", "to": "07:00",
            "min": 1, "max": 2, "nextDay": True}, If_Match=api("GET", "/api/dataset")["revision"])
    updated = solve(api, "2027-01")
    closed = api("POST", "/api/plans/2027-01/finalize", If_Match=updated)
    change(api, "people", "P0002", "weeklyHours", 30.0)  # a change since the import
    period = api("GET", "/api/periods/2027-02")
    period["wishes"] = [{"personId": "P0001", "date": "2027-02-10", "kind": "OFF", "shiftId": None}]
    period["absences"] = [{"personId": "P0002", "date": f"2027-02-{d:02}", "typeCode": "U"} for d in range(15, 20)]
    api("PUT", "/api/periods/2027-02", period, If_Match=period["revision"])
    solve(api, "2027-02")
    return closed


# The fields compared per list: those every release has (a later field is no difference), named the same in
# OldReleaseFilesTest.
FIELDS = {
    "areas": ["id", "name", "color"],
    "shifts": ["id", "areaId", "code", "name", "start", "end", "category", "color", "unpopular", "resting"],
    "demand": ["areaId", "days", "date", "from", "to", "min", "max", "nextDay"],
    "holidays": ["date", "name"],
    "absenceTypes": ["code", "name", "reducesTarget", "chargesAccount", "compensatoryRest", "color"],
    "people": ["id", "firstName", "lastName", "shortName", "weeklyHours", "areaIds", "hoursAccount", "compRestBalance",
               "familyRules", "externalId", "entryDate", "exitDate"],
    "restrictions": ["personId", "shiftId", "category", "weekday", "kind", "validFrom", "validTo"],
    "history": ["personId", "month", "source", "nights", "weekendsWorked", "holidays", "unpopular", "wishes", "wishesMet",
                "hours", "hoursAccountAfter", "compRestBalanceAfter", "compRestUsed", "compRestEarned"],
    "absences": ["personId", "date", "typeCode"],
    "wishes": ["personId", "date", "kind", "shiftId"],
    "fixed": ["personId", "date", "shiftId"],
    "previousDuties": ["personId", "date", "shiftId"],
    "assignments": ["personId", "date", "shiftId", "pinned"],
}


def text(value):
    """A value as text; members of an object by name, without those that are null or false (the same as missing)."""
    if isinstance(value, dict):
        return "{" + ",".join(f"{k}={text(v)}" for k, v in sorted(value.items()) if v is not None and v is not False) + "}"
    if isinstance(value, list):
        return "[" + ",".join(text(v) for v in value) + "]"
    if isinstance(value, bool):
        return "true" if value else "false"
    if isinstance(value, (int, float)):
        return repr(float(value))
    return str(value)


def digest(kind, entries):
    """Number and SHA-256 of the entries, in no particular order."""
    lines = sorted(text({f: e.get(f) for f in FIELDS[kind]}) + "\n" for e in entries)
    return f"{len(lines)} {hashlib.sha256(''.join(lines).encode()).hexdigest()}"


def master(api):
    """What OldReleaseFilesTest.master reads from the current version, the same way."""
    data = api("GET", "/api/dataset")
    result = {
        "version": data["version"],
        "nextDayRules": sum(r.get("nextDay", False) for r in data["demand"]),
        "restingShifts": [s["id"] for s in data["shifts"] if s.get("resting", False)],
        "lists": {k: digest(k, data[k]) for k in ("areas", "shifts", "demand", "holidays", "absenceTypes", "people",
                                                  "restrictions", "history")},
        "periods": {},
    }
    for month in ("2027-01", "2027-02"):
        period = api("GET", f"/api/periods/{month}")
        result["periods"][month] = {k: digest(k, period[k]) for k in ("absences", "wishes", "fixed", "previousDuties")}
    return result


def everything(api, closed):
    """What OldReleaseFilesTest.everything reads from the current version, the same way."""
    rules = api("GET", "/api/rules")
    result = {
        **master(api),
        "changedSinceImport": api("GET", "/api/dataset")["changedSinceImport"],
        # every value the release has (the test compares those named here), and the weight that was changed
        "rules": {k: text(v) for k, v in rules.items() if k not in ("weights", "revision") and v is not None},
        "wishesWeight": rules["weights"]["wishes"],
        "corrections": text(api("GET", "/api/data/corrections")["file"]["people"]),
        "closedMonth": digest("history", closed),
        "plans": {},
    }
    for month in api("GET", "/api/months"):
        plan = api("GET", f"/api/plans/{month['month']}")["plan"]
        result["plans"][month["month"]] = {"status": plan["status"], "score": plan["score"],
                                           "assignments": digest("assignments", plan["assignments"])}
    return result


def main():
    release, folder = sys.argv[1], Path(sys.argv[2])
    kinds = sys.argv[3:] or ["backup", "dataset"]
    number = tuple(int(n) for n in release.split(".")[:2])
    run("docker", "pull", "-q", f"{IMAGE}:{release}")
    digest = run("docker", "image", "inspect", "-f", "{{index .RepoDigests 0}}", f"{IMAGE}:{release}")
    print(f"{release}: {digest}")
    try:
        api = start(release)
        api.login()
        closed = work(api, "v" + release, number)
        for kind in kinds:
            if kind == "backup":
                file = api.raw("POST", "/api/backup", {"password": PASSWORD})
                header = api("POST", "/api/backup/check", file, content="application/octet-stream")
                version, suffix, expected = header["version"], "dfsicherung", everything(api, closed)
            else:
                file = api.raw("GET", "/api/dataset/export")
                version, suffix, expected = json.loads(file)["version"], "json", master(api)
            name = f"{kind}-v{version}-{release}"
            (folder / f"{name}.{suffix}").write_bytes(file)
            (folder / f"{name}.expected.json").write_text(json.dumps(expected, indent=2, ensure_ascii=False) + "\n")
            print(f"| `{name}.{suffix}` | {release} | {len(file)} | `{hashlib.sha256(file).hexdigest()}` |")
    finally:
        stop()


if __name__ == "__main__":
    main()
