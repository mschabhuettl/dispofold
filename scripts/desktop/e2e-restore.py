#!/usr/bin/env python3
"""End-to-end test of a packaged Dispofold: backup, fresh data folder, restore, and the failure cases (demo data only).

Drives the program as its window does: the launcher line protocol (hello with a secret, unlock, ready), then the
HTTP API with the session header. Usage: e2e-restore.py <program folder> <work folder>; exit code 1 on a failed check."""
import base64, hashlib, hmac, json, os, queue, subprocess, sys, threading, time, urllib.request, urllib.error

def b64(b):
    return base64.b64encode(b).decode()

class App:
    def __init__(self, program, data, log):
        self.program, self.data, self.log = program, data, log
        self.secret = os.urandom(32)
        self.lines = queue.Queue()
        self.port = self.session = None

    def start(self, password, env=None):
        java = os.path.join(self.program, "runtime", "bin", "javaw.exe" if os.name == "nt" else "java")
        jar = os.path.join(self.program, "app", "dispofold-launcher.jar")
        os.makedirs(os.path.dirname(self.log), exist_ok=True)
        self.err = open(self.log, "ab")
        data = ["--data", self.data] if self.data else []
        self.p = subprocess.Popen([java, "-jar", jar, "--shell", "--program-dir", self.program] + data,
                                  cwd=self.program, stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=self.err,
                                  env=env)
        threading.Thread(target=self._read, daemon=True).start()
        self.send({"type": "hello", "secret": b64(self.secret), "protocol": 1})
        seen = []
        while True:
            m = self.lines.get(timeout=600)
            seen.append(m)
            t = m.get("type")
            if t == "needPassword":
                if m.get("error"):
                    return {"failed": m, "seen": seen}
                self.send({"type": "unlock", "password": password})
            elif t == "ready":
                proof = hmac.new(self.secret, f"ready|{m['nonce']}|{m['port']}|{m['pid']}".encode(), hashlib.sha256).digest()
                assert hmac.compare_digest(base64.b64decode(m["proof"]), proof), "ready proof"
                self.port = m["port"]
                self.session = b64(hmac.new(self.secret, f"session|{m['nonce']}".encode(), hashlib.sha256).digest())
                return {"ready": m, "seen": seen}
            elif t in ("failed", "locked", "exit"):
                return {"failed": m, "seen": seen}

    def _read(self):
        for raw in self.p.stdout:
            try:
                self.lines.put(json.loads(raw))
            except ValueError:
                pass
        self.lines.put({"type": "exit", "eof": True})

    def send(self, msg):
        self.p.stdin.write((json.dumps(msg) + "\n").encode())
        self.p.stdin.flush()

    def req(self, method, path, body=None, headers=None, raw=False, timeout=600):
        h = {"X-Dispofold-Session": self.session}
        data = None
        if body is not None:
            if isinstance(body, (bytes, bytearray)):
                data = bytes(body)
                h["Content-Type"] = "application/octet-stream"
            else:
                data = json.dumps(body).encode()
                h["Content-Type"] = "application/json"
        h.update(headers or {})
        r = urllib.request.Request(f"http://127.0.0.1:{self.port}{path}", data=data, headers=h, method=method)
        try:
            with urllib.request.urlopen(r, timeout=timeout) as resp:
                b = resp.read()
                return resp.status, dict(resp.headers), (b if raw else (json.loads(b) if b else None))
        except urllib.error.HTTPError as e:
            b = e.read()
            try:
                b = json.loads(b)
            except ValueError:
                pass
            return e.code, dict(e.headers), b

    def stop(self):
        try:
            self.send({"type": "quit"})
            self.p.stdin.close()
        except OSError:
            pass
        code = self.p.wait(timeout=300)
        self.err.close()
        return code

PROGRAM, WORK = os.path.abspath(sys.argv[1]), os.path.abspath(sys.argv[2])
ENV = dict(os.environ)
os.makedirs(WORK, exist_ok=True)
REPORT = []
LOG = open(os.path.join(WORK, "e2e.log"), "a", encoding="utf-8")
P1, P2, P3 = "folder-one-password-2026", "folder-two-password-2026", "folder-three-password-26"
B = "backup-password-demo-2026"
MONTH = "2027-01"

def log(*a):
    s = " ".join(str(x) for x in a)
    print(s, flush=True)
    LOG.write(s + "\n"); LOG.flush()

def check(name, ok, detail=""):
    REPORT.append({"check": name, "ok": bool(ok), "detail": detail})
    log(("PASS " if ok else "FAIL ") + name + (" | " + str(detail)[:400] if detail else ""))

def pw(p):
    return {"Dispofold-Password": base64.b64encode(p.encode()).decode()}

def strip(v):
    if isinstance(v, dict):
        return {k: strip(x) for k, x in v.items() if k not in ("revision", "importedRevision")}
    if isinstance(v, list):
        return [strip(x) for x in v]
    return v

def sha(v):
    return hashlib.sha256(json.dumps(v, sort_keys=True).encode()).hexdigest()[:16]

def fingerprint(a):
    _, _, ds = a.req("GET", "/api/dataset")
    _, _, months = a.req("GET", "/api/months")
    _, _, rules = a.req("GET", "/api/rules")
    _, _, counts = a.req("GET", "/api/data/counts")
    _, _, ext = a.req("GET", "/api/extensions")
    f = {"people": len(ds.get("people", [])), "history": len(ds.get("history", [])),
         "restrictions": len(ds.get("restrictions", [])), "changedSinceImport": ds.get("changedSinceImport"),
         "dataset": sha(strip(ds)), "months": months, "rules": sha(strip(rules)),
         "minFreeSundays": rules.get("minFreeSundays"), "counts": counts,
         "extensions": sorted((e["id"], e["enabled"]) for e in ext or []), "plans": {}}
    for m in months:
        _, _, per = a.req("GET", f"/api/periods/{m['month']}")
        _, _, st = a.req("GET", f"/api/plans/{m['month']}")
        plan = st.get("plan") or {}
        cells = sorted((x["personId"], x["date"], x.get("shiftId"), x.get("compRest"), x.get("pinned"))
                       for x in plan.get("assignments", []))
        f["plans"][m["month"]] = {"period": sha(strip(per)), "cells": len(cells), "cellsHash": sha(cells),
                                  "pinned": sum(1 for c in cells if c[4]), "status": plan.get("status"),
                                  "score": plan.get("score"), "hardViolations": st.get("hardViolations"),
                                  "stale": st.get("stale"), "solving": st.get("solving")}
    return f

def diff(x, y):
    return {k: (x.get(k), y.get(k)) for k in set(x) | set(y) if x.get(k) != y.get(k)}

def start(data, password, name, expect_first=None):
    a = App(PROGRAM, data and os.path.join(WORK, data), os.path.join(WORK, "launcher-" + (data or "default") + ".log"))
    t = time.time()
    r = a.start(password, ENV)
    seen = [m["type"] + ("(first)" if m.get("firstStart") else "") + ("(" + m["error"] + ")" if m.get("error") else "")
            for m in r["seen"]]
    check(f"{name}: start {data}", "ready" in r, f"{seen} in {time.time() - t:.0f}s")
    if expect_first is not None:
        first = any(m.get("type") == "needPassword" and m.get("firstStart") for m in r["seen"])
        check(f"{name}: first start is {expect_first}", first == expect_first, seen)
    if "ready" not in r:
        a.stop()
        return None
    return a

def solve(a, seconds):
    s, _, _ = a.req("POST", f"/api/plans/{MONTH}/solve")
    t = time.time()
    while time.time() - t < seconds:
        time.sleep(3)
        if not a.req("GET", f"/api/plans/{MONTH}")[2].get("solving"):
            break
    if a.req("GET", f"/api/plans/{MONTH}")[2].get("solving"):
        a.req("POST", f"/api/plans/{MONTH}/stop")
        while a.req("GET", f"/api/plans/{MONTH}")[2].get("solving"):
            time.sleep(1)
    return s

def code(b):
    return b.get("code") if isinstance(b, dict) else str(b)[:120]

def stop(a, name):
    check(f"{name}: program ends", a.stop() == 0)

# --- the program's own data folder and edition, when the caller names what they must be
EDITION, DEFAULT_DATA = os.environ.get("E2E_EDITION"), os.environ.get("E2E_DEFAULT_DATA")
if DEFAULT_DATA:
    a = start(None, P1, "default folder", expect_first=True)
    s, _, b = a.req("GET", "/api/desktop/info"); log("info, default folder", b)
    check("default folder: data folder", b.get("dataDir") == os.path.join(DEFAULT_DATA, "daten"), b.get("dataDir"))
    stop(a, "default folder")

# --- D1: demo data, rules, plan, manual cell, backup
a = start("d1", P1, "D1", expect_first=True)
s, _, b = a.req("GET", "/api/desktop/info"); log("info", b)
REPORT.append({"info": b})
if EDITION:
    check("edition", b.get("edition") == EDITION, b.get("edition"))
s, _, b = a.req("POST", "/api/import/demo?replace=true"); check("D1: demo data loaded", s == 200, b)
s, _, rules = a.req("GET", "/api/rules")
rules["minFreeSundays"] = 3
s, _, b = a.req("PUT", "/api/rules", rules); check("D1: rule changed", s == 200, s)
s = solve(a, 45); check("D1: plan computed", s == 202)
_, _, st = a.req("GET", f"/api/plans/{MONTH}")
cell = st["plan"]["assignments"][0]
new = dict(cell, shiftId=None if cell.get("shiftId") else st["plan"]["assignments"][1].get("shiftId"), pinned=True)
s, _, b = a.req("PUT", f"/api/plans/{MONTH}/cells", dict(new, expected={k: cell.get(k) for k in ("shiftId", "compRest", "pinned")}))
check("D1: cell changed by hand", s == 200, f"{s} {code(b) if s != 200 else ''}")
f1 = fingerprint(a); log("fingerprint D1", json.dumps(f1))
REPORT.append({"fingerprint": "D1", "value": f1})
check("D1: plan not stale before the backup", f1["plans"][MONTH]["stale"] is False, f1["plans"][MONTH])
s, h, file = a.req("POST", "/api/backup", {"password": B}, raw=True)
name = (h.get("Content-Disposition") or h.get("content-disposition") or "")
check("D1: backup written", s == 200 and len(file) > 1000, f"{s} {len(file)} bytes {name}")
backup = os.path.join(WORK, "backup.dfsicherung")
open(backup, "wb").write(file)
s, _, b = a.req("POST", "/api/backup", {"password": "short"}); check("D1: backup with a short password refused", s == 400, f"{s} {code(b)}")
corrupt = bytearray(file); mid = len(corrupt) // 2
for i in range(mid, mid + 64):
    corrupt[i] ^= 0xFF
truncated = file[: len(file) * 2 // 3]
for label, body, hdr in (("check, right password", file, pw(B)), ("check, wrong password", file, pw(B + "x")),
                         ("check, no password", file, {}), ("check, damaged file", bytes(corrupt), pw(B)),
                         ("check, truncated file", truncated, pw(B)), ("check, not a backup", b"plain text" * 100, pw(B))):
    s, _, b = a.req("POST", "/api/backup/check", body, hdr)
    log("D1", label, s, json.dumps(b)[:300])
    REPORT.append({"case": "D1 " + label, "status": s, "body": b})
    if label == "check, right password":
        check("D1: " + label, s == 200 and b.get("verified") is True, json.dumps(b)[:300])
        if os.environ.get("E2E_PROGRAM"):
            check("D1: the backup names the program version", b.get("program") == os.environ["E2E_PROGRAM"],
                  b.get("program"))
    elif label == "check, no password":
        check("D1: " + label + " (reads the head only)", s == 200, json.dumps(b)[:200])
    else:
        check("D1: " + label + " refused", 400 <= s < 500, f"{s} {code(b)}")
check("D1: data unchanged by the checks", fingerprint(a) == f1, diff(fingerprint(a), f1))
stop(a, "D1")

# --- D2: fresh folder, other password, restore
a = start("d2", P2, "D2", expect_first=True)
f0 = fingerprint(a); log("fingerprint D2 empty", json.dumps(f0))
check("D2: fresh folder is empty", f0["people"] == 0 and not f0["months"], {"people": f0["people"], "months": f0["months"]})
s, _, b = a.req("POST", "/api/backup/restore", file, pw(B))
log("D2 restore", s, json.dumps(b)[:400]); REPORT.append({"case": "D2 restore", "status": s, "body": b})
check("D2: restore", s == 200 and b.get("verified") is True, f"{s} {json.dumps(b)[:300]}")
check("D2: auto backup of the empty folder", s == 200 and b.get("autoBackup"), b.get("autoBackup") if isinstance(b, dict) else b)
f2 = fingerprint(a)
check("D2: data equal to D1 after the restore", f2 == f1, diff(f2, f1))
check("D2: plan not stale after the restore", f2["plans"].get(MONTH, {}).get("stale") is False, f2["plans"].get(MONTH))
s, _, b = a.req("PUT", f"/api/plans/{MONTH}/cells", dict(new, pinned=True, expected={k: new.get(k) for k in ("shiftId", "compRest", "pinned")}))
check("D2: saving works after the restore (same cell again)", s == 200, f"{s} {code(b) if s != 200 else ''}")
stop(a, "D2")
a = start("d2", P2, "D2 restart", expect_first=False)
if a:
    f2b = fingerprint(a)
    check("D2: data equal to D1 after a restart", f2b == f1, diff(f2b, f1))
    stop(a, "D2 restart")
else:
    a = start("d2", B, "D2 restart with the backup's password")
    if a:
        stop(a, "D2 restart with the backup's password")

# --- D3: other data, restore over it
a = start("d3", P3, "D3", expect_first=True)
s, _, b = a.req("POST", "/api/import/demo?replace=true"); check("D3: demo data loaded", s == 200)
s, _, rules = a.req("GET", "/api/rules"); rules["minFreeSundays"] = 1
s, _, b = a.req("PUT", "/api/rules", rules); check("D3: other rule value", s == 200)
s, _, b = a.req("POST", f"/api/plans/{MONTH}/solve")
time.sleep(5)
s, _, b = a.req("POST", "/api/backup/restore", file, pw(B))
check("D3: restore while a plan is computed refused", s == 409 and code(b) == "backup.solving", f"{s} {code(b)}")
a.req("POST", f"/api/plans/{MONTH}/stop")
while a.req("GET", f"/api/plans/{MONTH}")[2].get("solving"):
    time.sleep(1)
f3 = fingerprint(a); log("fingerprint D3", json.dumps(f3)); REPORT.append({"fingerprint": "D3", "value": f3})
for label, body, hdr in (("wrong password", file, pw(B + "x")), ("no password", file, {}),
                         ("damaged file", bytes(corrupt), pw(B)), ("truncated file", truncated, pw(B))):
    s, _, b = a.req("POST", "/api/backup/restore", body, hdr)
    REPORT.append({"case": "D3 restore, " + label, "status": s, "body": b})
    check(f"D3: restore, {label}, refused", 400 <= s < 500, f"{s} {code(b)}")
    check(f"D3: data unchanged after restore, {label}", fingerprint(a) == f3, diff(fingerprint(a), f3))
autodir = os.path.join(WORK, "d3", "daten", "vollsicherungen")
before = set(os.listdir(autodir)) if os.path.isdir(autodir) else set()
check("D3: no auto backup from the refused restores", not before, sorted(before))
s, _, b = a.req("POST", "/api/backup/restore", file, pw(B))
check("D3: restore over other data", s == 200, f"{s} {json.dumps(b)[:300]}")
auto = b.get("autoBackup") if isinstance(b, dict) else None
files = sorted(os.listdir(autodir)) if os.path.isdir(autodir) else []
check("D3: auto backup of the old data in daten/vollsicherungen", auto and auto in files, f"{auto} {files}")
f4 = fingerprint(a)
check("D3: data equal to D1 after the restore", f4 == f1, diff(f4, f1))
if auto and auto in files:
    old = open(os.path.join(autodir, auto), "rb").read()
    s, _, b = a.req("POST", "/api/backup/restore", old, pw(B))
    check("D3: auto backup restored (same password as the backup)", s == 200, f"{s} {json.dumps(b)[:200]}")
    f5 = fingerprint(a)
    check("D3: data equal to the old D3 data", f5 == f3, diff(f5, f3))
stop(a, "D3")

fails = [r for r in REPORT if "check" in r and not r["ok"]]
json.dump(REPORT, open(os.path.join(WORK, "report.json"), "w"), indent=1)
log(f"RESULT {sum(1 for r in REPORT if 'check' in r) - len(fails)} passed, {len(fails)} failed")
sys.exit(1 if fails else 0)
