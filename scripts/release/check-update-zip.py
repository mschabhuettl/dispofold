#!/usr/bin/env python3
"""The update bundle checked without the program's code (release.yml, linux-upload): bundle.json and bundle.json.sig
in the zip are byte for byte the files update-sign signed and checked, the signature verifies with openssl against
the public key, and the zip holds exactly the files bundle.json lists under app/, each with its SHA-256: nothing
extra, nothing missing, no folder entry, no link, no name twice.
Usage: scripts/release/check-update-zip.py <update.zip> <bundle.json> <bundle.json.sig> <public key, Base64 X.509>"""
import base64
import binascii
import hashlib
import json
import pathlib
import stat
import subprocess
import sys
import tempfile
import zipfile

OPENSSL = "/usr/bin/openssl"


def check(zip_path, json_path, sig_path, public):
    """Problems of the zip; empty when it is the signed bundle."""
    manifest_bytes = pathlib.Path(json_path).read_bytes()
    sig_bytes = pathlib.Path(sig_path).read_bytes()
    manifest = json.loads(manifest_bytes)
    files = manifest.get("files") if isinstance(manifest, dict) else None
    if not isinstance(files, dict) or not files:
        return ["bundle.json lists no files"]
    problems = []
    with zipfile.ZipFile(zip_path) as z:
        infos = z.infolist()
        names = [i.filename for i in infos]
        if len(names) != len(set(names)):
            problems.append("a name twice in the zip")
        if names[:2] != ["bundle.json", "bundle.json.sig"]:
            problems.append(f"the zip does not start with bundle.json and bundle.json.sig: {names[:2]}")
        for i in infos:
            if i.is_dir() or stat.S_ISLNK(i.external_attr >> 16):
                problems.append(f"not a file: {i.filename}")
        if "bundle.json" in names and z.read("bundle.json") != manifest_bytes:
            problems.append("bundle.json in the zip is not the one update-sign signed")
        if "bundle.json.sig" in names and z.read("bundle.json.sig") != sig_bytes:
            problems.append("bundle.json.sig in the zip is not the one update-sign made")
        app = {n.removeprefix("app/") for n in names if n.startswith("app/")}
        other = set(names) - {"bundle.json", "bundle.json.sig"} - {"app/" + n for n in app}
        problems += [f"not in bundle.json: {n}" for n in sorted(other | {"app/" + n for n in app - set(files)})]
        problems += [f"missing in the zip: app/{n}" for n in sorted(set(files) - app)]
        for n in sorted(app & set(files)):
            if hashlib.sha256(z.read("app/" + n)).hexdigest() != files[n]:
                problems.append(f"app/{n} has another SHA-256 than bundle.json names")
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
