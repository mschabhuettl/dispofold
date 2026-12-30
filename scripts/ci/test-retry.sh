#!/usr/bin/env bash
# Self-test of the retries against outside servers, with stand-ins for the commands and no pauses:
# scripts/ci/retry.sh (tries, exit code, the try's number) and scripts/ci/container-packages.sh with apt-get and with
# dnf (a fresh list before each install, the lists emptied before each try, red with the message after the third
# failure; for Ubuntu on amd64 the third try from one mirror: the runner's, or the fixed one) and
# flatpak/lint.sh (again only when appid-url-not-reachable is the only error); scripts/ci/pull-image.sh (the
# runner's login, anonymous, anonymous over the mirror; other errors at once) and scripts/ci/hub-images.sh; the
# pauses of Maven in
# flatpak/generate-sources.sh, a fourth try only in the release run, which flatpak.yml tells it;
# scripts/ci/mvnw-retry.sh (again only after a refused download, never after tests have started) and that the
# workflows run Maven through it.
# shellcheck disable=SC2016,SC2034,SC2329 # the conditions in single quotes are evaluated by check()
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
WORK=$(mktemp -d)
trap 'rm -rf "${WORK:?}"' EXIT
fail=0
check() { if eval "$2"; then echo "ok    $1"; else echo "FAIL  $1"; fail=1; fi; }
calls() { if [ -f "$WORK/calls" ]; then wc -l < "$WORK/calls"; else echo 0; fi; }

# a command that fails until its call number reaches $SUCCEED_AT (0: never), with exit code 7
cat > "$WORK/flaky" <<'SH'
#!/usr/bin/env bash
echo "$* try=$RETRY_TRY" >> "$CALLS"
n=$(wc -l < "$CALLS")
[ "$SUCCEED_AT" != 0 ] && [ "$n" -ge "$SUCCEED_AT" ] && exit 0
exit 7
SH
chmod +x "$WORK/flaky"
export CALLS=$WORK/calls
retry() {
  rm -f "$WORK/calls"
  code=0
  SUCCEED_AT=$1 "$ROOT/scripts/ci/retry.sh" "$2" "$WORK/flaky" x 2> "$WORK/err" || code=$?
}
retry 1 "0 0"
check "retry: success at once, one try" '[ "$code" = 0 ] && [ "$(calls)" = 1 ]'
retry 3 "0 0"
check "retry: success at the third of three tries, each told its number" \
  '[ "$code" = 0 ] && [ "$(calls)" = 3 ] && [ "$(cut -d= -f2 "$WORK/calls" | paste -sd,)" = 1,2,3 ]'
retry 0 "0 0"
check "retry: three failures, the last exit code" '[ "$code" = 7 ] && [ "$(calls)" = 3 ] && grep -q "try 2 of 3" "$WORK/err"'
retry 4 "0 0 0"
check "retry: four pauses given, success at the fourth try" '[ "$code" = 0 ] && [ "$(calls)" = 4 ]'

# container-packages.sh: only stand-ins of the package tools in PATH, next to the few commands it needs
mkdir -p "$WORK/tools"
for c in bash rm sleep dirname wc ls grep touch awk sed paste; do ln -s "$(command -v "$c")" "$WORK/tools/$c"; done
stand_in() { # <name> <fail until call>: logs "<name> <arguments>" and the files in the lists
  mkdir -p "$WORK/bin-$1"
  cat > "$WORK/bin-$1/$1" <<SH
#!/usr/bin/env bash
uris=
[ ! -f "\$APT_SOURCES/ubuntu.sources" ] || uris=" uris=\$(grep '^URIs:' "\$APT_SOURCES/ubuntu.sources" | sed 's/^URIs: //' | paste -sd,)"
echo "$1 \$* lists=\$(ls -A "\$APT_LISTS" | wc -l)\$uris" >> "\$CALLS"
case "\$*" in *install*) n=\$(grep -c install "\$CALLS"); [ "\$n" -ge "\$SUCCEED_AT" ] && [ "\$SUCCEED_AT" != 0 ] || exit 100 ;; esac
[ "$1" != apt-get ] || [ "\$*" = "\${*#*update}" ] || touch "\$APT_LISTS/list-\$RANDOM"
exit 0
SH
  chmod +x "$WORK/bin-$1/$1"
}
stand_in apt-get
stand_in dnf
printf '#!/usr/bin/env bash\necho "$ARCH"\n' > "$WORK/bin-apt-get/dpkg"
chmod +x "$WORK/bin-apt-get/dpkg"
packages() { # <tool> <install succeeds at try>
  rm -f "$WORK/calls"
  rm -rf "$WORK/lists"
  mkdir "$WORK/lists"
  touch "$WORK/lists/old"
  code=0
  PATH="$WORK/bin-$1:$WORK/tools" APT_LISTS=$WORK/lists PACKAGE_PAUSES="0 0" SUCCEED_AT=$2 \
    "$ROOT/scripts/ci/container-packages.sh" flatpak ostree > "$WORK/out" 2>&1 || code=$?
}
packages apt-get 1
check "apt: update with emptied lists, then install, once" \
  '[ "$code" = 0 ] && [ "$(calls)" = 2 ] && grep -q "^apt-get -o Acquire::Retries=3 update -qq lists=0$" "$WORK/calls" && grep -q "^apt-get -o Acquire::Retries=3 install -y -qq flatpak ostree lists=1$" "$WORK/calls"'
packages apt-get 3
check "apt: install fails twice, three updates each on emptied lists, green" \
  '[ "$code" = 0 ] && [ "$(grep -c "update -qq lists=0$" "$WORK/calls")" = 3 ] && [ "$(grep -c install "$WORK/calls")" = 3 ]'
packages apt-get 0
check "apt: three failures, red with the message" \
  '[ "$code" = 1 ] && [ "$(grep -c install "$WORK/calls")" = 3 ] && grep -qx "::error::package mirror not in sync after 3 attempts; external, re-run later" "$WORK/out"'
packages dnf 2
check "dnf: clean, install; again after a failure, green" \
  '[ "$code" = 0 ] && [ "$(grep -c "^dnf clean all" "$WORK/calls")" = 2 ] && [ "$(grep -c "^dnf -y -q install flatpak ostree" "$WORK/calls")" = 2 ]'
packages dnf 0
check "dnf: three failures, red with the message" \
  '[ "$code" = 1 ] && [ "$(grep -c install "$WORK/calls")" = 3 ] && grep -q "package mirror not in sync after 3 attempts" "$WORK/out"'
rm -f "$WORK/calls"
code=0
PATH="$WORK/tools" PACKAGE_PAUSES="0 0" "$ROOT/scripts/ci/container-packages.sh" flatpak > "$WORK/out" 2>&1 || code=$?
check "neither apt-get nor dnf: red" '[ "$code" = 1 ] && grep -q "neither apt-get nor dnf" "$WORK/out"'

# Ubuntu: the third try from one mirror (the sources of the image ubuntu:24.04)
ubuntu() { # <install succeeds at try> <mirror file content, or "missing"> <architecture>
  rm -rf "$WORK/sources"
  mkdir "$WORK/sources"
  cat > "$WORK/sources/ubuntu.sources" <<'SRC'
Types: deb
URIs: http://archive.ubuntu.com/ubuntu/
Suites: noble noble-updates noble-backports
Components: main universe restricted multiverse
Signed-By: /usr/share/keyrings/ubuntu-archive-keyring.gpg

Types: deb
URIs: http://security.ubuntu.com/ubuntu/
Suites: noble-security
Components: main universe restricted multiverse
Signed-By: /usr/share/keyrings/ubuntu-archive-keyring.gpg
SRC
  rm -f "$WORK/mirrors.txt"
  [ "$2" = missing ] || printf '%b' "$2" > "$WORK/mirrors.txt"
  export APT_SOURCES=$WORK/sources PACKAGE_MIRRORS=$WORK/mirrors.txt ARCH=$3
  packages apt-get "$1"
  unset APT_SOURCES PACKAGE_MIRRORS ARCH
}
standard=http://archive.ubuntu.com/ubuntu/,http://security.ubuntu.com/ubuntu/
ubuntu 3 'http://azure.archive.ubuntu.com/ubuntu/\tpriority:1\nhttps://archive.ubuntu.com/ubuntu/\tpriority:2\n' amd64
check "ubuntu: tries 1 and 2 from the standard sources, the third from the runner's first mirror, logged" \
  '[ "$code" = 0 ] && [ "$(grep -c "install.*uris=$standard$" "$WORK/calls")" = 2 ] && grep -q "install.*uris=http://azure.archive.ubuntu.com/ubuntu/,http://azure.archive.ubuntu.com/ubuntu/$" "$WORK/calls" && grep -qx "container-packages: installed at try 3 of 3, from the mirror http://azure.archive.ubuntu.com/ubuntu/" "$WORK/out"'
check "ubuntu: the signatures stay checked (Signed-By kept, nothing trusted)" \
  '[ "$(grep -c "^Signed-By: /usr/share/keyrings/ubuntu-archive-keyring.gpg$" "$WORK/sources/ubuntu.sources")" = 2 ] && ! grep -qi trusted "$WORK/sources/ubuntu.sources"'
ubuntu 1 'http://azure.archive.ubuntu.com/ubuntu/\tpriority:1\n' amd64
check "ubuntu: green at once, from the standard sources, logged" \
  '[ "$code" = 0 ] && grep -q "uris=$standard$" "$WORK/calls" && grep -qx "container-packages: installed at try 1 of 3, from the standard sources" "$WORK/out"'
ubuntu 3 missing amd64
check "ubuntu: no mirror file, amd64: Azure's mirror" 'grep -q "from the mirror http://azure.archive.ubuntu.com/ubuntu/$" "$WORK/out"'
ubuntu 3 '' amd64
check "ubuntu: empty mirror file: the fixed mirror" 'grep -q "from the mirror http://azure.archive.ubuntu.com/ubuntu/$" "$WORK/out"'
ubuntu 3 '# comment\nnot a url\n' amd64
check "ubuntu: no URL in the file: the fixed mirror" 'grep -q "from the mirror http://azure.archive.ubuntu.com/ubuntu/$" "$WORK/out"'
ubuntu 3 'https://mirror.example/ubuntu/\tpriority:1\n' amd64
check "ubuntu: https first (no certificates yet in the image): the fixed http mirror" \
  'grep -q "from the mirror http://azure.archive.ubuntu.com/ubuntu/$" "$WORK/out"'
ubuntu 3 'http://azure.archive.ubuntu.com/ubuntu/\tpriority:1\n' arm64
check "ubuntu on arm64: no mirror, the third try from the standard sources" \
  'grep -qx "container-packages: installed at try 3 of 3, from the standard sources" "$WORK/out" && [ "$(grep -c "uris=$standard$" "$WORK/calls")" = 6 ]'
export PACKAGE_MIRRORS=$WORK/mirrors.txt ARCH=amd64
APT_SOURCES=$WORK/none packages apt-get 3
unset PACKAGE_MIRRORS ARCH
check "ubuntu without ubuntu.sources: the third try unchanged, not red" \
  '[ "$code" = 0 ] && grep -qx "container-packages: installed at try 3 of 3, from the standard sources" "$WORK/out"'
check "remote-test-container.sh mounts the runner's file where PACKAGE_MIRRORS points" \
  'grep -q "PACKAGE_MIRRORS=/run/runner-apt-mirrors.txt" "$ROOT/flatpak/remote-test-container.sh" && grep -q "/etc/apt/apt-mirrors.txt:/run/runner-apt-mirrors.txt:ro" "$ROOT/flatpak/remote-test-container.sh"'

ubuntu 0 'http://azure.archive.ubuntu.com/ubuntu/\n' amd64
check "ubuntu: the mirror fails too, red with the message" \
  '[ "$code" = 1 ] && grep -qx "::error::package mirror not in sync after 3 attempts; external, re-run later" "$WORK/out"'
mkdir -p "$WORK/sources"
printf 'URIs: http://deb.debian.org/debian\n' > "$WORK/sources/ubuntu.sources"
APT_SOURCES=$WORK/sources packages apt-get 3
check "without PACKAGE_MIRRORS (Debian): the third try unchanged" \
  'grep -qx "container-packages: installed at try 3 of 3, from the standard sources" "$WORK/out" && [ "$(grep -c "uris=http://deb.debian.org/debian$" "$WORK/calls")" = 6 ]'

# flatpak/lint.sh: a stand-in of flatpak that prints the linter's answer for its call number (LINT_1, LINT_2, ...;
# an empty one is a clean lint) and fails with it
mkdir -p "$WORK/bin-lint"
cat > "$WORK/bin-lint/flatpak" <<'SH'
#!/usr/bin/env bash
echo "$*" >> "$CALLS"
n=$(wc -l < "$CALLS")
var=LINT_$n
[ -n "${!var:-}" ] || exit 0
printf '%s\n' "${!var}"
exit 1
SH
chmod +x "$WORK/bin-lint/flatpak"
url='{"errors": ["appid-url-not-reachable"], "info": ["appid-url-not-reachable: Tried https://github.com/x | Status: 504"]}'
other='{"errors": ["appstream-missing-screenshots"]}'
both='{"errors": ["appid-url-not-reachable", "appstream-missing-screenshots"]}'
lint() {
  rm -f "$WORK/calls"
  code=0
  env "$@" PATH="$WORK/bin-lint:$PATH" LINT_PAUSE=0 "$ROOT/flatpak/lint.sh" repo flatpak/repo > "$WORK/out" 2> "$WORK/err" || code=$?
}
lint LINT_1="$url" LINT_2="$url" LINT_3="$url" LINT_4="$url"
check "lint: only appid-url-not-reachable, three tries, red" '[ "$code" = 1 ] && [ "$(calls)" = 3 ] && grep -q "try 2 of 3" "$WORK/err"'
lint LINT_1="$url"
check "lint: only appid-url-not-reachable, clean at the second try, green" '[ "$code" = 0 ] && [ "$(calls)" = 2 ]'
lint LINT_1="$both" LINT_2=
check "lint: appid-url-not-reachable and another error, red at once" '[ "$code" = 1 ] && [ "$(calls)" = 1 ] && grep -q appstream-missing-screenshots "$WORK/out"'
lint LINT_1="$other" LINT_2=
check "lint: another error alone, red at once" '[ "$code" = 1 ] && [ "$(calls)" = 1 ]'
lint LINT_1="not json" LINT_2=
check "lint: an answer that is not JSON, red at once" '[ "$code" = 1 ] && [ "$(calls)" = 1 ]'
lint LINT_1=
check "lint: clean, once" '[ "$code" = 0 ] && [ "$(calls)" = 1 ] && grep -q "^run --command=flatpak-builder-lint org.flatpak.Builder repo flatpak/repo$" "$WORK/calls"'

# the pauses of Maven: the lines of flatpak/generate-sources.sh that choose them, run on their own
maven_pauses() { FLATPAK_RELEASE=$1 bash -c "$(grep -E '^(pauses=|if \[ "\$\{FLATPAK_RELEASE)' "$ROOT/flatpak/generate-sources.sh")"'; echo "$pauses"'; }
check "maven: three tries outside the release" '[ "$(maven_pauses "")" = "60 180" ] && [ "$(maven_pauses false)" = "60 180" ]'
check "maven: four tries in the release run" '[ "$(maven_pauses true)" = "60 180 300" ]'
check "maven: generate-sources.sh runs Maven with these pauses" \
  'grep -q "scripts/ci/retry.sh\" \"\$pauses\" ./mvnw" "$ROOT/flatpak/generate-sources.sh"'
check "maven: flatpak.yml hands the release input to the lists" \
  'grep -B3 "run: MAVEN_REPO=~/flatpak-m2 flatpak/generate-sources.sh" "$ROOT/.github/workflows/flatpak.yml" | grep -qF "FLATPAK_RELEASE: \${{ inputs.release }}"'

# scripts/ci/mvnw-retry.sh: a stand-in of the wrapper in the current folder, the output of call number n in MVN_n (empty:
# it succeeds), exit code 3
mkdir -p "$WORK/backend"
cat > "$WORK/backend/mvnw" <<'SH'
#!/usr/bin/env bash
echo "$*" >> "$CALLS"
var=MVN_$(wc -l < "$CALLS")
[ -n "${!var:-}" ] || { echo "BUILD SUCCESS"; exit 0; }
printf '%s\n' "${!var}"
exit 3
SH
chmod +x "$WORK/backend/mvnw"
mvnw() {
  rm -f "$WORK/calls"
  code=0
  (cd "$WORK/backend" && env MVNW_PAUSES="0 0 0 0" "$@" "$ROOT/scripts/ci/mvnw-retry.sh" -B test "-Da=b c") > "$WORK/out" 2> "$WORK/err" || code=$?
}
# as Maven wrote it on 30 December 2026
central='[ERROR] Non-resolvable import POM: The following artifacts could not be resolved: io.quarkus:quarkus-bom:pom:3.40.1.1 (absent): Could not transfer artifact io.quarkus:quarkus-bom:pom:3.40.1.1 from/to central (https://repo.maven.apache.org/maven2): status code: 429, reason phrase: Too Many Requests (429) @ line 54, column 19'
absent='[ERROR] Failed to execute goal on project x: Could not find artifact a:b:jar:1 in central (https://repo.maven.apache.org/maven2)'
mvnw
check "mvnw: success at once, one try, the arguments as given" '[ "$code" = 0 ] && [ "$(cat "$WORK/calls")" = "-B test -Da=b c" ] && grep -q "BUILD SUCCESS" "$WORK/out"'
mvnw MVN_1="$central" MVN_2="$absent"
check "mvnw: 429, then a file not found, green at the third try" '[ "$code" = 0 ] && [ "$(calls)" = 3 ] && grep -q "try 2 of 5" "$WORK/err"'
mvnw MVN_1="$central" MVN_2="$central" MVN_3="$central" MVN_4="$central" MVN_5="$central"
check "mvnw: five times 429, red with the exit code of Maven" '[ "$code" = 3 ] && [ "$(calls)" = 5 ]'
mvnw MVN_1="[ERROR] COMPILATION ERROR"
check "mvnw: another error, red at once" '[ "$code" = 3 ] && [ "$(calls)" = 1 ]'
mvnw MVN_1="[ERROR] Tests run: 5, Failures: 1, Errors: 0, Skipped: 0
$central"
check "mvnw: a failure after tests have started, red at once" '[ "$code" = 3 ] && [ "$(calls)" = 1 ]'
check "mvnw: the pauses grow to 8 minutes" 'grep -qF "MVNW_PAUSES:-60 120 240 480}" "$ROOT/scripts/ci/mvnw-retry.sh"'
check "mvnw: no workflow runs Maven without it" \
  '! grep -nE "^[^#]*(run: |&& |^ +)(\./mvnw|mvn) " "$ROOT"/.github/workflows/*.yml'

# scripts/ci/pull-image.sh: stand-ins of docker (the answer of pull number n in PULL_n, empty: pulled), sudo and
# systemctl; the log line of each pull says with which configuration and whether dockerd had the mirror
mkdir -p "$WORK/bin-docker"
cat > "$WORK/bin-docker/docker" <<'SH'
#!/usr/bin/env bash
[ "$1" = pull ] || exit 0
config=login
[ -z "${DOCKER_CONFIG:-}" ] || config=anonymous
mirror=no
grep -q mirror.gcr.io "$DOCKER_DAEMON_JSON" 2> /dev/null && mirror=yes
echo "pull ${*: -1} config=$config mirror=$mirror" >> "$CALLS"
n=$(grep -c '^pull ' "$CALLS")
var=PULL_$n
[ -n "${!var:-}" ] || exit 0
printf '%s\n' "${!var}" >&2
exit "${PULL_RC:-1}"
SH
printf '#!/usr/bin/env bash\nexec "$@"\n' > "$WORK/bin-docker/sudo"
printf '#!/usr/bin/env bash\necho "systemctl $*" >> "$CALLS"\n' > "$WORK/bin-docker/systemctl"
chmod +x "$WORK/bin-docker/docker" "$WORK/bin-docker/sudo" "$WORK/bin-docker/systemctl"
refused='Error response from daemon: Head "https://registry-1.docker.io/v2/library/ubuntu/manifests/24.04": unauthorized: incorrect username or password'
locked='Error response from daemon: Head "https://registry-1.docker.io/v2/library/ubuntu/manifests/24.04": toomanyrequests: too many failed login attempts for username or IP address'
oauth='failed to resolve reference "docker.io/library/postgres@sha256:e5d2": failed to authorize: failed to fetch oauth token: unexpected status from POST request'
unknown='Error response from daemon: manifest for ubuntu:99.99 not found: manifest unknown: manifest unknown'
pull() {
  rm -f "$WORK/calls" "$WORK/env"
  printf '%s\n' "${DAEMON:-{\"log-level\": \"warn\"\}}" > "$WORK/daemon.json"
  [ "${DAEMON-x}" != none ] || rm "$WORK/daemon.json"
  read -r -a images <<<"$1"
  code=0
  env -u DOCKER_CONFIG "${@:2}" PATH="$WORK/bin-docker:$PATH" DOCKER_DAEMON_JSON="$WORK/daemon.json" RUNNER_TEMP="$WORK" \
    GITHUB_ENV="$WORK/env" "$ROOT/scripts/ci/pull-image.sh" "${images[@]}" > "$WORK/out" 2>&1 || code=$?
}
pull "ubuntu:24.04"
check "pull: with the runner's login at once, logged, nothing for later steps" \
  '[ "$code" = 0 ] && [ "$(calls)" = 1 ] && grep -qx "pull-image: ubuntu:24.04 at try 1 of 3, via the runner'"'"'s login" "$WORK/out" && [ ! -s "$WORK/env" ]'
pull "ubuntu:24.04" PULL_1="$refused"
check "pull: login refused, at once anonymously, later steps anonymous too" \
  '[ "$code" = 0 ] && grep -qx "pull ubuntu:24.04 config=anonymous mirror=no" "$WORK/calls" && grep -qx "pull-image: ubuntu:24.04 at try 2 of 3, anonymously" "$WORK/out" && grep -qx "DOCKER_CONFIG=$WORK/docker-anonymous" "$WORK/env"'
pull "ubuntu:24.04" PULL_1="$locked" PULL_2="$locked"
check "pull: locked twice, the third anonymously over the mirror, dockerd restarted, its other settings kept" \
  '[ "$code" = 0 ] && grep -qx "pull ubuntu:24.04 config=anonymous mirror=yes" "$WORK/calls" && grep -qx "systemctl restart docker" "$WORK/calls" && grep -qx "pull-image: ubuntu:24.04 at try 3 of 3, anonymously over the mirror mirror.gcr.io" "$WORK/out" && [ "$(jq -c . "$WORK/daemon.json")" = "{\"log-level\":\"warn\",\"registry-mirrors\":[\"https://mirror.gcr.io\"]}" ]'
pull "ubuntu:24.04" PULL_1="$oauth" PULL_2="$locked" PULL_3="$oauth"
check "pull: three failures, red with the message" \
  '[ "$code" = 1 ] && [ "$(grep -c "^pull " "$WORK/calls")" = 3 ] && grep -qx "::error::Docker Hub refused the runner after 3 attempts; external, re-run later" "$WORK/out"'
pull "ubuntu:99.99" PULL_1="$unknown" PULL_RC=18
check "pull: manifest unknown, red at once with docker's message and exit code" \
  '[ "$code" = 18 ] && [ "$(grep -c "^pull " "$WORK/calls")" = 1 ] && grep -q "manifest unknown" "$WORK/out" && ! grep -q "refused the runner" "$WORK/out"'
pull "alpine:3.22 postgres:17-alpine" PULL_1="$refused"
check "pull: after a refused login the next image starts anonymously (no further login)" \
  '[ "$code" = 0 ] && [ "$(grep -c "config=login" "$WORK/calls")" = 1 ] && grep -qx "pull postgres:17-alpine config=anonymous mirror=no" "$WORK/calls"'
pull "alpine:3.22 postgres:17-alpine" PULL_1="$refused" PULL_2="$locked"
check "pull: once over the mirror, the next image too, dockerd restarted once" \
  '[ "$code" = 0 ] && grep -qx "pull postgres:17-alpine config=anonymous mirror=yes" "$WORK/calls" && [ "$(grep -c "systemctl restart" "$WORK/calls")" = 1 ]'

check "pull: remote-test-container.sh and the job compose pull through pull-image.sh before they start" \
  'awk "/pull-image.sh\" \"\\\$IMAGE\"/{p=1} /^docker run/{f=1; exit !p} END{if (!f) exit 1}" "$ROOT/flatpak/remote-test-container.sh" && awk "/^  compose:/{c=1} c && /pull-image.sh/{p=1} c && /docker compose up/{f=1; exit !p} END{if (!f) exit 1}" "$ROOT/.github/workflows/ci.yml"'

check "pull: the job backend pulls the image of the Dev Services before the tests, and application.properties names one" \
  'awk "/^  backend:/{c=1} c && /pull-image.sh/{p=1} c && /mvnw-retry.sh -B test/{f=1; exit !p} END{if (!f) exit 1}" "$ROOT/.github/workflows/ci.yml" && [ -n "$(sed -n "s/^quarkus.datasource.devservices.image-name=//p" "$ROOT/backend/src/main/resources/application.properties")" ]'

pull "postgres:17-alpine" PULL_1='Error response from daemon: authentication required - incorrect username or password'
check "pull: the short answer of a refused login (no word unauthorized) counts too" \
  '[ "$code" = 0 ] && grep -q "at try 2 of 3, anonymously" "$WORK/out"'
pull "alpine:3.22" PULL_1='received unexpected HTTP status: 503 Service Unavailable'
check "pull: 503 of Docker Hub counts, anonymous next" '[ "$code" = 0 ] && grep -q "at try 2 of 3, anonymously" "$WORK/out"'
pull "alpine:3.22" PULL_1='Get "https://registry-1.docker.io/v2/": dial tcp 0.0.0.0:443: connect: connection refused' \
  PULL_2='Get "https://registry-1.docker.io/v2/": context deadline exceeded'
check "pull: refused connection and deadline count, over the mirror next" '[ "$code" = 0 ] && grep -q "at try 3 of 3" "$WORK/out"'
pull "alpine:3.22" PULL_1='write /var/lib/docker/tmp/x: no space left on device'
check "pull: a full disk is no error of Docker Hub, red at once" '[ "$code" = 1 ] && [ "$(grep -c "^pull " "$WORK/calls")" = 1 ]'
DAEMON=none pull "alpine:3.22" PULL_1="$refused" PULL_2="$locked"
check "pull: without daemon.json the mirror goes into a new one" \
  '[ "$code" = 0 ] && [ "$(jq -c . "$WORK/daemon.json")" = "{\"registry-mirrors\":[\"https://mirror.gcr.io\"]}" ]'
DAEMON='{"registry-mirrors": ["https://mirror.example"]}' pull "alpine:3.22" PULL_1="$refused" PULL_2="$locked"
check "pull: a mirror that was there stays" \
  '[ "$code" = 0 ] && [ "$(jq -c "[.\"registry-mirrors\"[]]" "$WORK/daemon.json")" = "[\"https://mirror.example\",\"https://mirror.gcr.io\"]" ]'
DAEMON='{"log-level": ' pull "alpine:3.22" PULL_1="$refused" PULL_2="$locked"
check "pull: a daemon.json that is no JSON stays as it was, red with a message" \
  '[ "$code" = 1 ] && [ "$(cat "$WORK/daemon.json")" = "{\"log-level\": " ] && grep -q "is no JSON, no mirror" "$WORK/out"'

# scripts/ci/hub-images.sh: what compose builds and starts from Docker Hub
mkdir -p "$WORK/hub/backend" "$WORK/hub/frontend" "$WORK/hub/scripts/ci"
cp "$ROOT/scripts/ci/hub-images.sh" "$WORK/hub/scripts/ci/"
printf '    image: ${POSTGRES_IMAGE:-postgres:17}\n' > "$WORK/hub/docker-compose.yml"
printf 'FROM --platform=$BUILDPLATFORM maven:3 AS build\nfrom build as test\nFROM ${BASE}\nFROM scratch\n' > "$WORK/hub/backend/Dockerfile"
printf 'FROM node:22 AS build\nFROM nginx:1 AS final\nCOPY --from=build /a /b\n' > "$WORK/hub/frontend/Dockerfile"
check "hub-images: platform flag, stages, variables, scratch and lower case" \
  '[ "$("$WORK/hub/scripts/ci/hub-images.sh" | paste -sd" ")" = "postgres:17 maven:3 node:22 nginx:1" ]'
check "hub-images: the database and the FROM lines, without scratch" \
  '[ "$("$ROOT/scripts/ci/hub-images.sh" | cut -d@ -f1 | paste -sd" ")" = "postgres:17-alpine maven:3.9-eclipse-temurin-21 eclipse-temurin:21-jre-alpine node:22-alpine nginxinc/nginx-unprivileged:1.30-alpine" ] && [ "$("$ROOT/scripts/ci/hub-images.sh" | grep -c "@sha256:")" = 5 ]'

exit "$fail"
