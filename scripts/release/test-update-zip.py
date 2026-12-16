#!/usr/bin/env python3
"""Test of scripts/release/check-update-zip.py: zips made from a good one, each refused for the reason the program's
verifier (BundleVerifier) refuses it. Run by scripts/release/test-sign-update.sh with the zip of its chain.
Usage: scripts/release/test-update-zip.py <good update.zip> <bundle.json> <bundle.json.sig> <public key Base64>"""
import importlib.util
import pathlib
import sys
import tempfile
import zipfile

spec = importlib.util.spec_from_file_location("check", pathlib.Path(__file__).with_name("check-update-zip.py"))
check = importlib.util.module_from_spec(spec)
spec.loader.exec_module(check)
good, manifest, signature, public = sys.argv[1:]
with zipfile.ZipFile(good) as z:
    entries = [(i.filename, z.read(i)) for i in z.infolist()]
app = next(n for n, _ in entries if n.startswith("app/"))


def write(path, items, prefix=b""):
    with zipfile.ZipFile(path, "w") as z:
        for item in items:
            if isinstance(item, zipfile.ZipInfo):
                z.writestr(item, b"x")
            else:
                z.writestr(*item)
    if prefix:
        path.write_bytes(prefix + path.read_bytes())


def link(name):
    info = zipfile.ZipInfo(name)
    info.external_attr = 0o120777 << 16
    return info


failed = False
with tempfile.TemporaryDirectory() as d:
    d = pathlib.Path(d)
    # (case, entries, bytes before the zip, bundle.json in place of the signed one, expected problem)
    cases = [
        ("a file added", entries + [("app/evil.jar", b"x")], b"", None, "not in bundle.json"),
        ("a file changed", [(n, b"other" if n == app else c) for n, c in entries], b"", None, "another SHA-256"),
        ("a file missing", [e for e in entries if e[0] != app], b"", None, "missing in the zip"),
        ("a name with ..", entries + [("app/../evil", b"x")], b"", None, "not a safe relative name"),
        ("an absolute name", entries + [("/evil", b"x")], b"", None, "not a safe relative name"),
        ("a backslash", entries + [("app\\\\evil", b"x")], b"", None, "not a safe relative name"),
        ("a colon", entries + [("app/c:evil", b"x")], b"", None, "not a safe relative name"),
        ("a name twice ignoring case", entries + [(app.upper().replace("APP/", "app/"), b"x")], b"", None,
         "a name twice"),
        ("a folder entry", entries + [("app/dir/", b"")], b"", None, "not a file"),
        ("a link", entries + [link("app/link")], b"", None, "not a file"),
        ("bytes before the zip", entries, b"junk" * 8, None, "something before the first entry"),
        ("bundle.json not first", entries[1:2] + entries[:1] + entries[2:], b"", None, "does not start with"),
        ("too many entries", entries + [(f"app/n{i}", b"") for i in range(check.MAX_ENTRIES)], b"", None,
         "more than"),
        ("a key twice in bundle.json", entries, b"", b'{"version": "1.2.3", "version": "9.9.9", "files": {}}',
         "no valid JSON"),
        ("a path with .. in bundle.json", entries, b"",
         b'{"version": "1.2.3", "files": {"../x": "' + b"0" * 64 + b'"}}', "invalid entry"),
        ("an upper-case SHA-256 in bundle.json", entries, b"",
         b'{"version": "1.2.3", "files": {"x": "' + b"A" * 64 + b'"}}', "invalid entry"),
        ("no version in bundle.json", entries, b"", b'{"files": {"x": "' + b"0" * 64 + b'"}}', "no valid version"),
        ("bundle.json over 8 MiB", None, b"", pathlib.Path(manifest).read_bytes() + b" " * check.MAX_JSON_BYTES,
         "over the limit"),
    ]
    found = check.check(good, manifest, signature, public)
    print(("ok" if not found else "FAIL") + f": the good zip passes {found or ''}")
    failed |= bool(found)
    for name, items, prefix, json_bytes, expected in cases:
        z = d / "case.zip"
        m = manifest
        if json_bytes is not None:
            m = d / "bundle.json"
            m.write_bytes(json_bytes)
        write(z, items or [("bundle.json", json_bytes)] + entries[1:], prefix)
        found = check.check(z, m, signature, public)
        hit = any(expected in p for p in found)
        print(("ok" if hit else "FAIL") + f": refused: {name}" + ("" if hit else f" {found}"))
        failed |= not hit
sys.exit(1 if failed else 0)
