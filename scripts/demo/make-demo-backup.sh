#!/usr/bin/env bash
# Makes the prepared full backup for a demonstration (docs/rundgang.md): the demo data with October, November and
# December 2026 planned and closed and January 2027 open, from the built-in demo data (invented) by the test
# DemoBackupTest, which adds demand and leave (so that the hours accounts stay near 0), plans, closes, restores and
# checks it. Takes a bit over two minutes, a first run longer (Maven fetches the libraries).
# Usage: scripts/demo/make-demo-backup.sh [file]     (default: backend/target/Dispofold-Demodaten.dfsicherung)
# Needs: a JDK 21. The database is H2 in memory, so no Docker and no data of an installed Dispofold.
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
OUT=${1:-$ROOT/backend/target/Dispofold-Demodaten.dfsicherung}
mkdir -p "$(dirname "$OUT")"
OUT=$(cd "$(dirname "$OUT")" && pwd)/$(basename "$OUT")
cd "$ROOT/backend"
rm -f "$OUT"
./mvnw -B test -Dtest=DemoBackupTest "-Ddemo.backup.out=$OUT" \
  -Dquarkus.datasource.db-kind=h2 -Dquarkus.datasource.devservices.enabled=false \
  "-Dquarkus.datasource.jdbc.url=jdbc:h2:mem:dispofold;DB_CLOSE_DELAY=-1;CIPHER=AES" \
  "-Dquarkus.datasource.password=filepw userpw" -Dquarkus.datasource.username=sa
[ -s "$OUT" ] || { echo "no backup written to $OUT" >&2; exit 1; }
echo
echo "Backup:   $OUT"
echo "Password: $(sed -n 's/.* PASSWORD = "\(.*\)";/\1/p' src/test/java/app/dispofold/backup/DemoBackupTest.java)"
