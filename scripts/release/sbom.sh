#!/usr/bin/env bash
# Writes the parts lists of a release (docs/release.md): the Java libraries the program ships (Quarkus' own goal
# dependency-sbom, runtime only) and the npm packages of the interface (npm sbom, without the build tools), each as
# CycloneDX JSON, and the names, versions and licences of both as plain text. The version comes from backend/pom.xml
# and frontend/package.json (scripts/release/set-version.sh).
# Usage: scripts/release/sbom.sh <version> <output-dir>     Needs: JDK 21, Node.js 22, python3.
set -euo pipefail
VERSION=${1:?version}
mkdir -p "${2:?output directory}"
OUT=$(cd "$2" && pwd)
cd "$(dirname "$0")/../.."
backend=$OUT/Dispofold-$VERSION-sbom-backend.cdx.json
frontend=$OUT/Dispofold-$VERSION-sbom-frontend.cdx.json
(cd backend && ../scripts/ci/mvnw-retry.sh -B -q quarkus:dependency-sbom -Dquarkus.dependency.sbom.runtime-only=true \
  -Dquarkus.dependency.sbom.pretty-print=true -Dquarkus.dependency.sbom.output-file="$backend")
(cd frontend && npm sbom --package-lock-only --omit=dev --sbom-format cyclonedx) > "$frontend"
python3 -I - "$VERSION" "$backend" "$frontend" > "$OUT/Dispofold-$VERSION-third-party-licenses.txt" <<'PY'
import json, sys
version, *files = sys.argv[1:]
# Licences the package states wrongly, by name and version. Only with proof from its source, explained in THIRD_PARTY.md.
CORRECTIONS = {
    # the POM inherits "Public Domain" from jboss-parent; the headers of the source files name the LGPL
    "org.jboss:jboss-transaction-spi 8.0.0.Final": "LGPL-2.1-or-later (das POM nennt Public Domain, siehe THIRD_PARTY.md)",
}
print(f"""Dispofold {version}: Fremdkomponenten und ihre Lizenzen

Erzeugt aus den Stücklisten (SBOM, CycloneDX) dieses Release, mit den Angaben der Hersteller in den Paketen. Mehrere
Lizenzen stehen so da, wie das Paket sie nennt (meist zur Wahl). Die Java-Bibliotheken sind die des Pakets für Linux
x86_64; für andere Systeme kann die native Bibliothek von brotli4j eine andere sein. Nicht in dieser Liste: die
Java-Laufzeit, die Rust-Crates des Programmfensters, Schriften, Icons, die Bibliotheken im AppImage und die
Basis-Images; sie stehen in THIRD_PARTY.md.

Nicht einzeln aufgeführt sind Teile, die in einer Bibliothek stecken: FastDoubleParser und Schubfach in jackson-core,
SCRAM und stringprep in postgresql (ihre Lizenztexte liegen in der JAR-Datei unter META-INF), JCTools in netty-common
(Apache-2.0, in der JAR-Datei nur als POM genannt).""")
for title, file in zip(("Java-Bibliotheken", "npm-Pakete der Oberfläche"), files):
    bom = json.load(open(file, encoding="utf-8"))
    if bom["metadata"]["component"]["version"] != version or not bom["components"]:
        sys.exit(f"{file}: not the parts list of {version}")
    rows = []
    for c in bom["components"]:
        if c["type"] == "application":  # Dispofold itself
            continue
        licences = [x.get("expression") or x["license"].get("id") or x["license"]["name"] for x in c.get("licenses", [])]
        name = f"{c['group']}:{c['name']}" if c.get("group") else c["name"]
        library = f"{name} {c['version']}"
        rows.append(f"{library}: {CORRECTIONS.get(library) or ', '.join(licences) or 'keine Angabe'}")
    print(f"\n{title} ({len(rows)})\n")
    print("\n".join(sorted(rows)))
PY
ls -l "$backend" "$frontend" "$OUT/Dispofold-$VERSION-third-party-licenses.txt"
