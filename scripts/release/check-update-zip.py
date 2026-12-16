#!/usr/bin/env python3
"""The update bundle checked without the program's code (release.yml, linux-upload), with the rules of the
program's verifier (BundleVerifier): nothing before the first entry, at most 20000 entries, safe relative names
(no "..", no absolute path, no backslash, no colon), no name twice ignoring case, no folder or link entry;
bundle.json (at most 8 MiB, no key twice, a version, files with safe paths and lowercase SHA-256) and
bundle.json.sig (at most 4096 bytes) first and byte for byte the files update-sign signed; the signature verifies
with openssl against the public key; exactly the files bundle.json lists under app/, each with its SHA-256, read
with a limit of 1 GiB in all.
Usage: scripts/release/check-update-zip.py <update.zip> <bundle.json> <bundle.json.sig> <public key, Base64 X.509>"""
import base64
import binascii
import hashlib
import json
import pathlib
import re
import stat
import subprocess
import sys
import tempfile
import zipfile

OPENSSL = "/usr/bin/openssl"
# the limits of BundleVerifier
MAX_ENTRIES = 20_000
MAX_TOTAL_BYTES = 1 << 30
MAX_JSON_BYTES = 8 << 20
MAX_SIG_BYTES = 4096
VERSION = re.compile(r"(0|[1-9]\d{0,8})\.(0|[1-9]\d{0,8})\.(0|[1-9]\d{0,8})\Z")


def safe(path):
    """BundleVerifier.safeRelativePath."""
    return (0 < len(path) <= 512 and not path.startswith("/") and "\\" not in path and ":" not in path
            and not any(ord(c) < 0x20 for c in path)
            and all(s not in ("", ".", "..") for s in path.split("/")))


def no_twice(pairs):
    keys = [k for k, _ in pairs]
    if len(keys) != len(set(keys)):
        raise ValueError("a key twice")
    return dict(pairs)


def manifest_problems(data):
    """The files bundle.json lists and its problems."""
    try:
        doc = json.loads(data.decode("utf-8"), object_pairs_hook=no_twice)
    except ValueError as e:  # also UnicodeDecodeError
        return None, [f"bundle.json is no valid JSON: {e}"]
    if not isinstance(doc, dict) or not isinstance(doc.get("version"), str) or not VERSION.match(doc["version"]):
        return None, ["bundle.json has no valid version"]
    files = doc.get("files")
    if not isinstance(files, dict) or not files:
        return None, ["bundle.json lists no files"]
    bad = [p for p, h in files.items() if not safe(p) or not isinstance(h, str) or not re.match(r"[0-9a-f]{64}\Z", h)]
    return files, [f"bundle.json has an invalid entry: {p!r}" for p in bad]


def read(z, info, budget):
    """The bytes of one entry, at most budget of them read."""
    with z.open(info) as f:
        data = f.read(budget + 1)
    if len(data) > budget:
        raise OverflowError(info.filename)
    return data


def check(zip_path, json_path, sig_path, public):
    """Problems of the zip; empty when it is the signed bundle."""
    manifest_bytes = pathlib.Path(json_path).read_bytes()
    sig_bytes = pathlib.Path(sig_path).read_bytes()
    files, problems = manifest_problems(manifest_bytes)
    if files is None or problems:
        return problems
    with open(zip_path, "rb") as f:
        if f.read(4) != b"PK\x03\x04":
            return ["something before the first entry of the zip"]
    with zipfile.ZipFile(zip_path) as z:
        infos = z.infolist()
        if len(infos) > MAX_ENTRIES:
            return [f"more than {MAX_ENTRIES} entries"]
        if not infos or infos[0].header_offset != 0:
            return ["something before the first entry of the zip"]
        names = [i.filename for i in infos]
        problems += [f"not a safe relative name: {n!r}" for n in names if not safe(n.removesuffix("/"))]
        if len({n.removesuffix("/").lower() for n in names}) != len(names):
            problems.append("a name twice in the zip (ignoring case)")
        # no Unix file type (as the program writes it) counts as a file
        problems += [f"not a file: {i.filename}" for i in infos
                     if i.is_dir() or stat.S_IFMT(i.external_attr >> 16) not in (0, stat.S_IFREG)]
        if names[:2] != ["bundle.json", "bundle.json.sig"]:
            problems.append(f"the zip does not start with bundle.json and bundle.json.sig: {names[:2]}")
        if problems:
            return problems
        app = {n.removeprefix("app/") for n in names if n.startswith("app/")}
        other = set(names) - {"bundle.json", "bundle.json.sig"} - {"app/" + n for n in app}
        problems += [f"not in bundle.json: {n}" for n in sorted(other | {"app/" + n for n in app - set(files)})]
        problems += [f"missing in the zip: app/{n}" for n in sorted(set(files) - app)]
        if problems:
            return problems
        try:
            if read(z, infos[0], MAX_JSON_BYTES) != manifest_bytes:
                problems.append("bundle.json in the zip is not the one update-sign signed")
            if read(z, infos[1], MAX_SIG_BYTES) != sig_bytes:
                problems.append("bundle.json.sig in the zip is not the one update-sign made")
            budget = MAX_TOTAL_BYTES - len(manifest_bytes) - len(sig_bytes)
            for i in infos[2:]:
                data = read(z, i, budget)
                budget -= len(data)
                if hashlib.sha256(data).hexdigest() != files[i.filename.removeprefix("app/")]:
                    problems.append(f"{i.filename} has another SHA-256 than bundle.json names")
        except OverflowError as e:
            return problems + [f"over the limit of the program at {e}"]
    try:
        sig = base64.b64decode(sig_bytes.strip(), validate=True)
        key = base64.b64decode(public.strip(), validate=True)
    except binascii.Error:
        return problems + ["signature or public key not Base64"]
    if len(sig) != 64:
        return problems + ["not an Ed25519 signature (64 bytes)"]
    with tempfile.TemporaryDirectory() as d:
        (pathlib.Path(d) / "sig").write_bytes(sig)
        (pathlib.Path(d) / "public.der").write_bytes(key)
        r = subprocess.run([OPENSSL, "pkeyutl", "-verify", "-rawin", "-pubin", "-keyform", "DER",
                            "-inkey", f"{d}/public.der", "-sigfile", f"{d}/sig", "-in", json_path],
                           capture_output=True, text=True, env={"PATH": "/usr/bin:/bin"})
        if r.returncode != 0:
            problems.append("the signature does not verify against the public key: " + (r.stdout + r.stderr).strip())
    return problems


if __name__ == "__main__":
    if len(sys.argv) != 5:
        sys.exit(__doc__.rsplit("Usage: ", 1)[1])
    found = check(*sys.argv[1:])
    if found:
        sys.exit("\n".join(found))
    print(f"{sys.argv[1]}: exactly the signed bundle.json, its signature and the files it lists")
