# Betrieb (für die IT)

Dieses Dokument beschreibt Installation, Update, Sicherung, Wiederherstellung, Umzug, Protokolle und
Deinstallation jeder Auslieferung. Alle Dateien kommen aus dem Release einer Version auf GitHub
(<https://github.com/mschabhuettl/dispofold/releases>), zusammen mit SHA-256-Prüfsummen
(`dispofold-<version>-SHA256SUMS.txt` für die Images, `dispofold-<version>-linux-SHA256SUMS.txt`,
`-windows-SHA256SUMS.txt`, `-rpm-SHA256SUMS.txt` für die signierten `.rpm` und, falls gebaut, `-macos-SHA256SUMS.txt`). Repository und Releases sind öffentlich;
der Download braucht kein GitHub-Konto.

| Auslieferung | Dateien im Release | Für | Daten |
|---|---|---|---|
| Server (Docker) | `dispofold-<version>-images.tar.gz` (amd64) oder `dispofold-<version>-images-arm64.tar.gz` (arm64), `docker-compose.yml`, `env.example`; Images für beide Plattformen auch in den Registries `ghcr.io/mschabhuettl` und (ab 0.59.0) `docker.io/mschabhuettl` | mehrere Planerinnen und Planer im Netz | PostgreSQL im Docker-Volume |
| Windows-Setup | `Dispofold-<version>-windows-setup.exe` | ein Arbeitsplatz, ohne Adminrechte | verschlüsselte Datei im Benutzerprofil |
| Windows portabel | `Dispofold-<version>-windows-portable.zip` | ohne Installation | verschlüsselte Datei im Ordner `daten\` neben dem Programm |
| Linux (x86_64) | `Dispofold-<version>-linux-amd64.deb`, `Dispofold-<version>-linux-x86_64.rpm` | ein Arbeitsplatz | verschlüsselte Datei im Benutzerordner |
| Linux (arm64) | `Dispofold-<version>-linux-arm64.deb`, `Dispofold-<version>-linux-aarch64.rpm` | ein Arbeitsplatz mit ARM-Prozessor | verschlüsselte Datei im Benutzerordner |
| Linux AppImage (x86_64, aarch64) | `Dispofold-<version>-linux-x86_64.AppImage`, `Dispofold-<version>-linux-aarch64.AppImage` | ein Arbeitsplatz, ohne Installation und ohne Adminrechte | verschlüsselte Datei im Benutzerordner |
| Arch Linux (x86_64, aarch64) | Paket `dispofold-bin` im AUR, aus den deb-Dateien des Release | ein Arbeitsplatz | verschlüsselte Datei im Benutzerordner |
| Snap (amd64, arm64) | `dispofold_<version>_amd64.snap`, `dispofold_<version>_arm64.snap` | ein Arbeitsplatz, abgeschottet ([Snap](snap.md)) | verschlüsselte Datei im Ordner des Snaps |
| macOS (Apple Silicon) | `Dispofold-<version>-macos.dmg` | ein Mac mit M-Prozessor, ab macOS 12.3 | verschlüsselte Datei im Benutzerordner |
| Update für die Desktop-Varianten, die sich selbst aktualisieren ([Updates](#updates)) | `dispofold-<version>-update.zip` (signiert) | Updates ohne neuen Installer | |

Die Bedienung für die Dienstplanung steht in [der Anleitung](anleitung/index.md), technische Einzelheiten der
Desktop-Version in [desktop.md](desktop.md).

## Server mit Docker

### Voraussetzungen

- Linux mit Docker Engine 24 oder neuer und dem Compose-Plugin (`docker compose`).
- 2 CPU-Kerne und 4 GB RAM. Der Solver rechnet mit einem Kern je laufender Planung.
- Etwa 3 GB Plattenplatz für die Images.
- Zur Laufzeit stellt der Server nur eine Verbindung ins Internet her: die Suche nach einer neuen Version (siehe
  [Neue Version](#neue-version)), abschaltbar mit `DISPOFOLD_UPDATE_CHECK=false`. Mit dem Archiv braucht der Server
  auch für die Installation keinen Internetzugang: Es enthält alle drei Images.

Der Stack hat drei Dienste: `db` (PostgreSQL 17), `backend` (Java, Solver, REST) und `frontend` (nginx, liefert
die Oberfläche aus und leitet `/api` an das Backend weiter, Port 8080).

### Geheimnisse und Benutzer

Alle Einstellungen stehen in `.env` (Vorlage: `env.example` aus dem Release). Die Geheimnisse müssen echte,
zufällige Werte sein. Das Backend startet nicht, wenn der Sitzungsschlüssel kürzer als 32 Zeichen ist, wenn
Sitzungsschlüssel oder Datenbankpasswort wie ein Platzhalter aussehen (zum Beispiel `changeme`, `bitte-aendern`,
`example`, `passwort`, `dienstplanung`) oder wenn ein Benutzer kein bcrypt-Passwort hat. Hat ein bcrypt-Hash Kosten
unter 10 (`htpasswd -B` ohne `-C` nimmt 5), warnt jeder Start im Protokoll (`startup.usersWeakHash`, mit Benutzer,
Kosten und dem Befehl unten); ab Version 1.0 verhindert ein solcher Hash den Start.

```bash
openssl rand -hex 24      # Wert für DB_PASSWORD
openssl rand -base64 48   # Wert für SESSION_ENCRYPTION_KEY
```

Benutzer stehen in `APP_USERS` als `name:bcrypt-hash:rolle`, mehrere durch Komma getrennt. Klartext-Passwörter
werden abgelehnt. Einen Hash erzeugt (das Passwort wird zweimal abgefragt):

```bash
docker run --rm -it httpd:2.4-alpine htpasswd -nBC 10 planer
```

Die Ausgabe ist `planer:$2y$10$...`. Gebraucht wird der Teil nach dem ersten Doppelpunkt. Den ganzen Wert in
einfache Anführungszeichen setzen, damit Compose die `$` nicht ersetzt:

```bash
APP_USERS='planer:$2y$10$....:planner,leitung:$2y$10$....:viewer'
```

Ein neuer Hash für einen Benutzer (neues Passwort) beendet nach dem Neustart des Backends dessen Sitzungen.
Abmelden beendet am Server alle Sitzungen dieses Benutzers (auch an anderen Geräten; ein Cookie, das vor dem Update auf 0.69.0 entstand, gilt bis zur ersten Abmeldung des Benutzers weiter): Jede Kopie des Cookies wird
danach abgewiesen, auch nach einem Neustart (die Zahl der Abmeldungen je Benutzer steht in der Datenbank, nicht in
der Sicherung). Ein Cookie ohne Abmeldung gilt, bis es zwei Stunden nicht benutzt wurde. Ist ein Cookie in fremde Hände
geraten, ohne dass sich sein Besitzer abmelden kann, beendet ein neuer `SESSION_ENCRYPTION_KEY` mit Neustart sofort
alle Sitzungen; danach melden sich alle neu an. Das gilt auch nach dem Einspielen eines eigenen Datenbank-Auszugs (`pg_restore`): Er bringt die Zahl der Abmeldungen auf den Stand des Auszugs zurück, und früher beendete Sitzungen gelten wieder, solange das Cookie nicht abgelaufen ist; die Sicherung von Dispofold selbst enthält die Tabelle nicht und ändert nichts daran.

Rollen: `planner` darf alles (Import, Eingaben, Planen, Ändern, Gewichte, Export, Monatsabschluss). `viewer`
darf nur lesen: keine Exporte, keine Wünsche, keine Einschränkungen (auch nicht „nur von Hand“ oder „nie“ je
Bereich), Abwesenheiten nur als „abwesend“, keine
Stundenkonten, Ersatzruhe-Guthaben, gewohnte Verteilung und Fairness-Belastung (Einzelheiten:
`docs/api.md`, Leser-Rolle).

`scripts/make-env.sh` im Quellcode erzeugt eine `.env` mit Zufallswerten für Teststacks (CI). Für den Betrieb
die Werte selbst wählen wie oben.

| Variable | Standard | Bedeutung |
|---|---|---|
| `REGISTRY` | `dispofold.invalid` | Herkunft der Images: `dispofold.invalid` für Images aus dem Archiv (ein Name, den es im Netz nicht gibt, damit Docker nie versehentlich fremde Images lädt), sonst `ghcr.io/mschabhuettl` oder (ab 0.59.0) `docker.io/mschabhuettl` |
| `TAG` | (Pflicht) | Version der Images, z. B. `1.0.0` |
| `POSTGRES_IMAGE` | `postgres:17-alpine@sha256:...` | Datenbank-Image; die `env.example` des Releases setzt es auf das Image aus dem Archiv, bei Installation aus der Registry leer lassen |
| `HTTP_PORT` | `8080` | Port der Oberfläche am Server |
| `DB_NAME`, `DB_USER` | `dienstplanung` | Name und Benutzer der Datenbank |
| `DB_PASSWORD` | (Pflicht) | Passwort der Datenbank |
| `APP_USERS` | (Pflicht) | Benutzer, siehe oben |
| `SESSION_ENCRYPTION_KEY` | (Pflicht) | Schlüssel für das Anmelde-Cookie, mindestens 32 Zeichen |
| `SOLVER_TIME_LIMIT_SECONDS` | leer | Zeitlimit einer Planung als Sicherheitsnetz, wenn in der Oberfläche keines eingetragen ist. Leer: nach der Gründlichkeit unter Regeln (schnell 1800, normal 3600, gründlich 10800, sehr gründlich 7200). Das ist etwa das Acht- bis Zehnfache der gemessenen Dauer mit 150 Personen (etwa 2, 7 und 21 Minuten), damit die Planung auch auf einem deutlich langsameren Rechner nach der Schrittzahl endet und nicht am Zeitlimit; nur dann ergibt derselbe Startwert denselben Plan. Bei „sehr gründlich“ ist der Abstand am kleinsten: etwa 35 bis 80 Minuten (gemessen 35 Minuten auf einem Rechner, auf dem „normal“ 3 Minuten dauert), Zeitlimit 2 Stunden. Endet eine Planung am Zeitlimit vor ihren Schritten, zeigt der Dienstplan „Zeitgrenze erreicht“: Der Plan hängt dann vom Rechner ab |
| `SOLVER_UNIMPROVED_SECONDS` | `30` | Planung endet früher, wenn sich das Ergebnis so lange nicht verbessert, gezählt ab dem ersten Schritt der Suche (das Laden der Daten und der Aufbau des Modells zählen nicht). Wirkt nur mit `SOLVER_MOVE_LIMIT=0`: mit einer Schrittzahl, auch der aus der Gründlichkeit, ist es aus, weil es von der Geschwindigkeit des Rechners abhängt und derselbe Startwert sonst nicht mehr denselben Plan ergäbe |
| `SOLVER_SEED` | `1` | Startwert, wenn in der Oberfläche keiner eingetragen ist |
| `SOLVER_MOVE_LIMIT` | leer | Planung endet nach so vielen Zügen (0: aus). Leer: nach der Gründlichkeit unter Regeln (schnell 250000, normal 1000000, gründlich 3000000, sehr gründlich 10000000). Gleicher Startwert, gleiche Daten und gleiches Zuglimit ergeben denselben Plan, sofern die Planung vor dem Zeitlimit endet |
| `JAVA_OPTS` | `-XX:MaxRAMPercentage=75` | Speicher des Backends |
| `DISPOFOLD_UPDATE_CHECK` | `true` | Beim Start und einmal am Tag nach einer neuen Version suchen (siehe [Neue Version](#neue-version)); `false` schaltet das ab |

### Erstinstallation mit dem Archiv

```bash
mkdir -p /srv/dispofold && cd /srv/dispofold
# Release-Dateien hierher kopieren, dann:
sha256sum -c dispofold-1.0.0-SHA256SUMS.txt --ignore-missing
docker load -i dispofold-1.0.0-images.tar.gz
cp env.example .env
chmod 600 .env
nano .env          # TAG ist gesetzt; Geheimnisse und Benutzer eintragen (siehe oben)
docker compose up -d
docker compose ps  # alle Dienste "healthy"
```

Auf einem Server mit ARM-Prozessor (arm64) statt `dispofold-1.0.0-images.tar.gz` das Archiv
`dispofold-1.0.0-images-arm64.tar.gz` laden; die Images darin heißen gleich. `docker version` zeigt unter
`OS/Arch`, welche Plattform der Server hat.

Ist das Archiv im Release in Teile zerlegt (`...images.tar.gz.part-00`, `-01`, ...), vorher zusammensetzen:
`cat dispofold-1.0.0-images.tar.gz.part-* > dispofold-1.0.0-images.tar.gz`. Die SHA-256-Datei enthält dann das
ganze Archiv und die Teile.

Die Images im Archiv heißen `dispofold.invalid/dispofold-backend`, `dispofold.invalid/dispofold-frontend` und
`dispofold.invalid/dispofold-postgres`, jeweils mit der Version als Tag. Die `env.example` aus dem Release setzt dazu
`REGISTRY=dispofold.invalid` und `POSTGRES_IMAGE=dispofold.invalid/dispofold-postgres:<version>`; beides unverändert lassen.
Docker muss dann nichts nachladen.

### Erstinstallation aus der Registry

Die Images liegen öffentlich in der GitHub Container Registry unter `ghcr.io/mschabhuettl` und ab 0.59.0 auch auf
Docker Hub unter `docker.io/mschabhuettl` (`dispofold-backend`, `dispofold-frontend`); `docker compose pull` braucht
bei beiden keine Anmeldung. Für Docker Hub `REGISTRY=docker.io/mschabhuettl` setzen. Ohne Zugang zum Internet bleibt die Installation mit dem Archiv.

```bash
cd /srv/dispofold
# docker-compose.yml und env.example aus dem Release holen, .env anlegen wie oben,
# dazu REGISTRY=ghcr.io/mschabhuettl; POSTGRES_IMAGE weglassen (dann kommt PostgreSQL von Docker Hub)
docker compose pull
docker compose up -d
```

Die Registry hat die Images für amd64 und arm64 unter demselben Namen; Docker holt die des Servers. Tags: die
Version (`1.2.3`), `1.2` für den neuesten Patch dieser Version und `latest` für die neueste Version. Für `TAG`
in `.env` die Version eintragen: Ein Update ist dann ein bewusster Schritt (siehe [Update](#update)).

### Reverse Proxy, HTTPS und Anmeldebegrenzung

Die Oberfläche spricht nur HTTP auf `HTTP_PORT`. Für den Zugriff im Netz gehört ein Reverse Proxy mit HTTPS
davor (zum Beispiel der vorhandene der IT). Er soll `X-Forwarded-Proto` und `X-Forwarded-For` selbst setzen (nicht
die Werte des Browsers durchreichen) und den `Host` des Browsers unverändert weitergeben. Anfragen lässt er bis
50 MB durch, nur `/api/backup/check` und `/api/backup/restore` (das Hochladen einer Vollsicherung) bis 1 GiB, ohne
sie zwischenzuspeichern: bei nginx `proxy_request_buffering off` zusammen mit `proxy_http_version 1.1` (vor nginx
1.29.7 nicht Standard) und `proxy_set_header Connection ""` (mit HTTP/1.0 zum nächsten Server puffert nginx einen
Upload ohne Längenangabe doch ganz) und am besten `limit_conn` für diese Pfade, wie nginx im Container (2 gleichzeitige je
Client-Adresse; hinter einem Proxy teilen sich alle diese 2). Auf die Antwort dieser beiden Pfade wartet er lange
(nginx im Container: `proxy_read_timeout 3600s`): Das Backend antwortet erst, wenn alles fertig ist, nach dem
Hochladen (bis 1024 Sekunden) also auch nach Laden, Prüfen und Kopieren einer großen Sicherung. Ein kürzeres
Zeitlimit meldet dem Browser einen Fehler (`504`), während das Wiederherstellen weiterläuft. Bricht die Verbindung
ab, während das Wiederherstellen die Tabellen ersetzt, ist der Ausgang offen, auch wenn der Browser einen Fehler
zeigt: dann die Daten neu laden und ansehen, statt es zu wiederholen. Den Download einer Vollsicherung (`/api/backup`)
reicht er weiter, wie er kommt: bei nginx `proxy_buffering off` für diesen Pfad (das Backend schickt dazu
`X-Accel-Buffering: no`, das nginx ohne eigene Einstellung beachtet); sonst nimmt der Proxy bis zu 1 GiB auf und
das Backend gibt die nächste Sicherung frei, bevor der Browser die Datei hat. Der Port `HTTP_PORT`
sollte dann nur für den Proxy erreichbar sein: nginx im Container gibt ein mitgeschicktes `X-Forwarded-Proto` an
das Backend weiter, ohne Proxy davor bestimmt es also der Browser.

nginx im Container begrenzt Anmeldeversuche auf 10 je Minute (kurz bis zu 5 mehr) je Client-Adresse, danach
antwortet es mit `429`. Gezählt wird die Adresse, von der nginx die Verbindung bekommt. **Hinter einem Reverse
Proxy ist das die Adresse des Proxys.** Dann teilen sich alle Benutzer einen Zähler: Viele Fehlversuche einer
Person sperren die Anmeldung kurz für alle. Das ist so gewollt, solange der Proxy der einzige Client ist. Wer
eine Begrenzung je Benutzeradresse braucht, richtet sie im Proxy ein.

### Härtung

- `backend` und `frontend` laufen schreibgeschützt (`read_only`), ohne Linux-Capabilities (`cap_drop: [ALL]`),
  mit `no-new-privileges` und als unprivilegierter Benutzer (nginx in der Variante „unprivileged“). Beschreibbar
  sind nur `tmpfs`-Ordner und im `backend` das Volume `dispofold-tmp` unter `/var/tmp/dispofold`: Dort liegt eine
  Vollsicherung, während sie heruntergeladen, geprüft oder wiederhergestellt wird (immer nur eine, bis 1 GiB,
  verschlüsselt), auf der Platte des Docker-Hosts statt im Arbeitsspeicher. Jeder Start des Backends leert den
  Ordner. Auf dem Docker-Host dafür rund 1 GiB frei halten. Während eines Wiederherstellens braucht es mehr: die
  hochgeladene Datei, in der Datenbank das Hilfsschema mit allen Zeilen der Sicherung (entpackt, bis 4 GiB) und
  danach dieselben Zeilen noch einmal in den echten Tabellen, bis die Datenbank den Platz der ersetzten freigibt;
  im Desktop-Programm dazu die Sicherung der bisherigen Daten in `daten/vollsicherungen/`.
- `db` ist das offizielle PostgreSQL-Image ohne diese Einschränkungen; es ist von außen nicht erreichbar.
- Prüfen und Wiederherstellen einer Vollsicherung legen in der Datenbank kurz das Schema `dispofold_restore` an und
  entfernen es wieder; die echten Tabellen berührt eine Prüfung nicht. Mit einer eigenen PostgreSQL-Datenbank statt
  `db` braucht der Benutzer des Backends dafür das Recht `CREATE` auf die Datenbank (der Besitzer der Datenbank hat
  es), sonst lehnt das Programm beides mit `backup.noCreateRight` ab; die Meldung nennt die Anweisung mit den
  eigenen Namen. Erteilen, als Besitzer oder Administrator der Datenbank:
  `GRANT CREATE ON DATABASE dienstplanung TO dienstplanung;` (mit den eigenen Namen).
- Ab 0.79.0 bricht das Backend den Start ab, wenn die Datenbank die Anmeldung nicht innerhalb von 15 Sekunden
  beantwortet; `?loginTimeout=<Sekunden>` in der JDBC-Adresse `DB_URL` des Backends (in `docker-compose.yml`) ändert die Grenze.
  Ab 0.80.0 schaltet es auch `tcpKeepAlive` ein: das Betriebssystem bemerkt damit eine Datenbank, die verschwunden ist
  (Rechner aus, Netz getrennt); eine Datenbank, die verbunden bleibt und nur nicht antwortet, wird so nicht erkannt, und laufende
  Abfragen haben keine Zeitgrenze (sie würde lange Abfragen beim Wiederherstellen abbrechen).
- Wer das Backend mit eigener Konfiguration startet, lässt `quarkus.datasource.jdbc.validate-on-borrow` eingeschaltet
  (in Dispofolds `application.properties` auf `true` gesetzt; die Voreinstellung von Quarkus ist `false`): Ohne sie wurde auf H2 nach einem seltenen Datenbankfehler eine geschlossene Verbindung
  wieder ausgegeben, und die folgenden Anfragen scheiterten; auf PostgreSQL schadet die Prüfung nicht.
- nginx setzt eine Content-Security-Policy, `X-Frame-Options: DENY` und `X-Content-Type-Options: nosniff`.
- Die Images sind an die Version (`TAG`) gebunden, die Basis-Images mit Digest.

### Erweiterungen

Erweiterungen (Plugins) sind Teil von Dispofold und kommen mit den Images; nachgeladen wird nichts. Jede ist aus, bis
die Planung sie unter **Einstellungen → Erweiterungen** einschaltet (siehe [Anleitung](anleitung/erweiterungen.md)).
Eine eingeschaltete Erweiterung sieht alle Planungsdaten. Zwei Einstellungen in `.env` gehören dem Betrieb:

- `DISPOFOLD_PLUGINS_HIDDEN`: die Kennungen der Erweiterungen, die es auf diesem Server nicht geben soll, durch
  Kommas getrennt. Eine ausgeblendete Erweiterung steht nicht in der Liste, lässt sich nicht einschalten, und jede
  ihrer Adressen antwortet mit 404, auch wenn sie vorher eingeschaltet war. Ihre gespeicherten Einstellungen
  bleiben in der Datenbank.
- `DISPOFOLD_PLUGIN_ROOTS`: die Ordner, die Erweiterungen lesen dürfen, als Pfade im Container, durch Kommas
  getrennt. Leer (Standard) heißt: keiner. In der Oberfläche sind nur diese Ordner und ihre Unterordner wählbar;
  absolute Pfade, `..` und symbolische Links, die hinausführen, weist der Server ab.

Ein Ordner kommt schreibgeschützt in den Container, am einfachsten mit einer `docker-compose.override.yml` neben
`docker-compose.yml` (Compose liest sie von selbst):

```yaml
services:
  backend:
    volumes:
      - /srv/dispofold-quellen:/quellen:ro
```

Dazu in `.env` `DISPOFOLD_PLUGIN_ROOTS=/quellen`, dann `docker compose up -d`. Der Container läuft als
unprivilegierter Benutzer: Die Dateien müssen für alle lesbar sein (`chmod -R o+rX /srv/dispofold-quellen`).
Der Ordner gehört nicht in die Sicherung von Dispofold; seine Daten bleiben, wo sie sind.

Die Erweiterung für den Import aus dem bisherigen Planungssystem liest dessen Datenordner, nur lesend. Der Ordner
(oder eine Kopie, die regelmäßig erneuert wird) wird genau so eingebunden und freigegeben; in der Erweiterung
wählt die Planung ihn dann aus. Was sie liest und wie man sie einstellt, steht auf ihrer
[Hilfeseite](anleitung/plugin-sp5-sp5.md).

### Neue Version

Das Backend fragt beim Start und danach einmal am Tag die öffentliche Releases-API von GitHub nach dem neuesten
Release: eine Anfrage ohne Anmeldung an
`https://api.github.com/repos/mschabhuettl/dispofold/releases/latest`, mit kurzem Zeitlimit. Gesendet wird nichts,
GitHub sieht nur die IP-Adresse des Servers. Vorabversionen zählen nicht. Ist das Release neuer als die laufende
Version, zeigt die Oberfläche der Rolle `planner` oben den Hinweis „Neue Version x.y.z verfügbar“. Er öffnet die
Notizen des Release, einen Link auf seine Seite und die Schritte unter [Update](#update). Ausgeblendet wird er je
Version (im jeweiligen Browser), bei der nächsten Version erscheint er wieder. Die Rolle `viewer` sieht ihn nie,
`GET /api/release` antwortet ihr mit `403`. Einspielen muss die IT das Update selbst, der Server aktualisiert sich
nie von allein.

- **Abschalten:** `DISPOFOLD_UPDATE_CHECK=false` in `.env` (in Portainer bei den Umgebungsvariablen des Stacks)
  setzen, dann `docker compose up -d`. Dann stellt der Server keine Verbindung ins Internet her.
- **Netz:** Die Abfrage braucht eine ausgehende HTTPS-Verbindung (Port 443) des Backend-Containers zu
  `api.github.com`. Viele IT-Abteilungen erlauben Servern keine ausgehenden Verbindungen. Dann schlägt die
  Abfrage fehl, das Backend schreibt nur eine Zeile ins Log (`Release check failed` oder `Release check: HTTP
  <status>`) und läuft sonst normal weiter. Wer den Hinweis nicht braucht, schaltet die Abfrage ab.

### Update

1. Datenbank sichern (siehe unten).
2. Neue Images bereitstellen: Archiv prüfen und `docker load -i ...`, oder nach Schritt 3 `docker compose pull`.
3. In `.env` `TAG` auf die neue Version setzen (in Portainer bei den Umgebungsvariablen des Stacks). Die
   `docker-compose.yml` aus dem Release übernehmen; neue Einträge aus `env.example` in die eigene `.env`
   übertragen. Ab 0.28: `SOLVER_TIME_LIMIT_SECONDS=300` und `SOLVER_MOVE_LIMIT=250000` aus älteren Vorlagen leeren
   (`SOLVER_TIME_LIMIT_SECONDS=` und `SOLVER_MOVE_LIMIT=`), sonst gelten sie für jede Planung und die Gründlichkeit
   unter Regeln wirkt nicht. Mit der Vollsicherung braucht das Backend das Volume `dispofold-tmp` unter
   `/var/tmp/dispofold` (in der `docker-compose.yml` aus dem Release enthalten). Wer eine eigene Compose-Datei
   weiterführt, ergänzt beim `backend` unter `volumes:` die Zeile `- dispofold-tmp:/var/tmp/dispofold` und unten
   unter `volumes:` den Eintrag `dispofold-tmp:`. Ohne das Volume lehnt das Programm jede Sicherung mit
   `backup.noTempDir` und dem Pfad ab; alles andere läuft.
4. `docker compose up -d` (in Portainer: den Stack neu bereitstellen). Das Backend spielt Datenbankänderungen beim
   Start selbst ein. Scheitert dabei eine davon, wird sie zurückgenommen. Scheitert auch das Zurücknehmen
   (etwa weil die Datenbank währenddessen nicht mehr antwortet), blieb auf PostgreSQL in der Messung nichts von ihr
   stehen; seit 0.71.0 schließt das Backend die Verbindung dann, statt noch etwas zu bestätigen. Für den Weg zurück
   die Sicherung aus Schritt 1 einspielen (siehe unten, Zurück auf die vorige Version).
5. Prüfen: `docker compose ps` zeigt alle Dienste „healthy“, `docker compose logs backend` enthält die Zeile
   `dispofold-backend <neue Version> on JVM ... started` und keine Zeile mit `ERROR` (siehe
   [Protokolle](#protokolle)). Dann anmelden und einen Monat öffnen.
6. Alte Images erst entfernen, wenn die neue Version läuft. Bis dahin braucht ein Rückweg sie:
   `docker image rm dispofold.invalid/dispofold-backend:<alt> dispofold.invalid/dispofold-frontend:<alt>` (mit Registry deren
   Namen).

`docker compose up -d` legt die Container neu an. Damit sind auch ihre bisherigen Protokolle weg. Wer sie noch
braucht, sichert sie vor Schritt 4 (siehe [Protokolle](#protokolle)).

Zurück auf die vorige Version: `docker compose stop backend`, die Sicherung von vor dem Update einspielen (siehe
unten), `TAG` zurücksetzen, `docker compose up -d`. Die alte Version darf nicht auf der schon geänderten
Datenbank starten. Schritt für Schritt:

1. `docker compose stop frontend backend`
2. Die alten Images müssen vorhanden sein (`docker image ls | grep dispofold`); sonst das Archiv der alten Version
   wieder mit `docker load -i ...` laden oder mit Registry nach Schritt 4 `docker compose pull`.
3. Die Sicherung von vor dem Update einspielen:
   `docker compose exec -T db pg_restore -U dienstplanung -d dienstplanung --clean --if-exists < <sicherung>.dump`
4. In `.env` `TAG` auf die alte Version setzen und die `docker-compose.yml` der alten Version zurücklegen.
5. `docker compose up -d`, dann prüfen wie in Schritt 5 oben, mit der alten Version in der Startzeile.

Eingaben, die nach der Sicherung gemacht wurden, fehlen danach.

**Schutz beim Start (ab 0.82.0):** Findet das Backend beim Start Stammdaten oder einen letzten Import mit einer
höheren Version des [Datenformats](datenformat.md), als es kennt, startet es nicht und ändert an den Daten nichts. Ab
0.83.0 gilt das für alles in der Datenbank, das eine eigene Version trägt (Tabelle unten). Im
Protokoll steht `startup.dataNewer` mit der gefundenen Version und den Versionen, die dieses Programm kennt; der
Container startet dabei immer wieder neu. Dann `TAG` wieder auf die neuere Version setzen, oder die Sicherung von vor
dem Update einspielen (Schritte oben).

| Gespeichert | Version | Höher als bekannt |
|---|---|---|
| Stammdaten, letzter Import | Datensatz, 2 bis 4 | kein Start (ab 0.82.0) |
| Regeln | Stand der Gewichte | kein Start (ab 0.83.0): jedes Speichern schriebe den eigenen Stand darüber |
| Pläne | 1 | kein Start (ab 0.83.0): jede Änderung am Plan schriebe Version 1 |
| Einstellungen einer Erweiterung | Stand der Einstellungen | kein Start (ab 0.83.0), auch wenn sie ausgeschaltet ist. Die einer Erweiterung, die dieses Programm nicht hat, bleiben liegen und hindern nicht |
| Geladene Korrekturdatei | 1 bis 2 | kein Start (ab 0.83.0): die Seiten, die sie lesen, scheiterten |
| Angewendete Korrekturen im Stand des Imports | Korrekturdatei | startet: der Import übernimmt den Abschnitt ungeprüft von der Quelle, und Dispofold schreibt ihn nicht um |
| Monate, Historie, Zähler der Ids | keine | über die Version der Datenbank (Flyway) abgedeckt |

Eine Vollsicherung liegt nicht in der Datenbank: Ist sie neuer, lehnen Prüfen und Wiederherstellen sie mit
`backup.newer` ab. Dasselbe gilt ab 0.83.0 für eine Sicherung, deren Inhalt der Start ablehnen würde.

Der Schutz ersetzt die Sicherung nicht:

- Versionen bis 0.81.0 haben ihn nicht. 0.80.0 startet auf Daten, die 0.81.0 mit Bedarf am Folgetag gespeichert hat,
  nimmt Änderungen der Stammdaten ungeprüft an und verliert dabei die Kennzeichnung `nextDay`. Ist das schon
  passiert, hilft nur eine Sicherung von vorher.
- Er greift nur, wenn eine dieser Versionen höher ist als bekannt. Hat die neuere Version auch die Tabellen der
  Datenbank geändert, bricht der Start schon davor ab (`Detected applied migration not resolved locally`); die Abhilfe
  ist dieselbe. Trifft beides nicht zu, startet die alte Version.

### Sicherung und Wiederherstellung

Die Befehle laufen im Ordner mit `docker-compose.yml`. `dienstplanung` ist der Standard für `DB_USER` und
`DB_NAME`; wer sie in `.env` geändert hat, setzt die eigenen Werte ein.

Sicherung (im laufenden Betrieb):

```bash
docker compose exec -T db pg_dump -U dienstplanung -Fc dienstplanung > dispofold-$(date +%F).dump
```

Wiederherstellung (überschreibt den Inhalt der Datenbank):

```bash
docker compose stop backend
docker compose exec -T db pg_restore -U dienstplanung -d dienstplanung --clean --if-exists < dispofold-2027-01-15.dump
docker compose start backend
```

Die Sicherungsdatei enthält Personaldaten: sicher ablegen. Die Datenbank liegt im Docker-Volume
`dispofold_db-data`.

Zu einer vollständigen Sicherung gehören neben dem Dump die Dateien `.env` (Geheimnisse und Benutzer) und
`docker-compose.yml`. Ohne `.env` lässt sich der Dump zwar einspielen, aber Benutzer und Schlüssel müssen neu
angelegt werden. `.env` enthält Geheimnisse: getrennt vom Dump und genauso geschützt ablegen.

Es gibt keine eingebaute regelmäßige Sicherung. Ein Beispiel für eine tägliche Sicherung um 2 Uhr mit cron
(Ordner und Aufbewahrung anpassen; in der crontab muss `%` als `\%` stehen):

```bash
0 2 * * * cd /srv/dispofold && docker compose exec -T db pg_dump -U dienstplanung -Fc dienstplanung > sicherungen/dispofold-$(date +\%F).dump && find sicherungen -name 'dispofold-*.dump' -mtime +30 -delete
```

Den Ordner `sicherungen` vorher anlegen (`mkdir -m 700 /srv/dispofold/sicherungen`) und die Dumps zusätzlich auf
ein anderes System kopieren: Eine Sicherung auf demselben Server hilft nicht, wenn der Server ausfällt.

### Wiederherstellung testen

Eine Sicherung ist erst brauchbar, wenn sie sich einspielen lässt. Der Test spielt sie in eine zweite, leere
Datenbank im selben Container ein. Die laufende Datenbank bleibt unberührt, die Oberfläche läuft weiter.

1. Die Datei lesen lassen. Die Liste der Einträge muss erscheinen, ohne Fehlermeldung:
   `docker compose exec -T db pg_restore --list < dispofold-2027-01-15.dump | head`
2. Eine Testdatenbank anlegen und die Sicherung hinein spielen:

   ```bash
   docker compose exec -T db createdb -U dienstplanung restoretest
   docker compose exec -T db pg_restore -U dienstplanung -d restoretest < dispofold-2027-01-15.dump
   ```

3. Inhalt vergleichen, einmal mit `-d restoretest`, einmal mit `-d dienstplanung`. Die Zahlen und der Stand
   der Datenbank sollen zum Zeitpunkt der Sicherung passen:

   ```bash
   docker compose exec -T db psql -U dienstplanung -d restoretest \
     -c "select version from flyway_schema_history order by installed_rank desc limit 1" -c "select count(*) from plan" -c "select count(*) from dataset"
   ```

4. Testdatenbank wieder löschen: `docker compose exec -T db dropdb -U dienstplanung restoretest`

Wer auch die Oberfläche mit der Sicherung prüfen will, spielt sie auf einem Testserver ein, wie unter
[Umzug auf einen neuen Server](#umzug-auf-einen-neuen-server) beschrieben. `scripts/smoke-test.sh` aus dem
Quellcode taugt dafür nicht: Es ersetzt die Stammdaten durch Demodaten.

### Umzug auf einen neuen Server

Auf dem neuen Server läuft zuerst dieselbe Version wie auf dem alten. Ein Update folgt erst, wenn der Umzug
geprüft ist.

1. **Neuen Server vorbereiten:** Docker installieren (siehe [Voraussetzungen](#voraussetzungen)), den Ordner
   anlegen (`mkdir -p /srv/dispofold`) und die Images derselben Version bereitstellen: Archiv prüfen und
   `docker load -i dispofold-<version>-images.tar.gz`; aus der Registry holt sie später `docker compose pull`. Die Version
   steht in `.env` des alten Servers unter `TAG`. Noch nichts starten.
2. **Alten Server anhalten und sichern:** Ab hier keine Eingaben mehr. Im Ordner mit `docker-compose.yml`:

   ```bash
   docker compose stop frontend backend
   docker compose exec -T db pg_dump -U dienstplanung -Fc dienstplanung > dispofold-umzug.dump
   ```

   Die Datenbank läuft weiter, damit `pg_dump` sie lesen kann; Backend und Oberfläche sind aus, damit sich danach
   nichts mehr ändert.
3. **Dateien kopieren:** `.env`, `docker-compose.yml` und den Dump auf den neuen Server, zum Beispiel mit
   `scp .env docker-compose.yml dispofold-umzug.dump neuer-server.example.org:/srv/dispofold/`. Dort
   `chmod 600 .env`. `.env` unverändert übernehmen: `DB_PASSWORD` wird beim ersten Start in die neue Datenbank
   übernommen, `APP_USERS` behält die Benutzer, und mit demselben `SESSION_ENCRYPTION_KEY` bleiben auch
   Anmeldungen gültig (mit einem neuen müssen sich alle neu anmelden). Nur `HTTP_PORT` und, wenn die Images jetzt
   aus einer anderen Quelle kommen, `REGISTRY` und `POSTGRES_IMAGE` anpassen.
4. **Nur die Datenbank starten und die Sicherung einspielen** (auf dem neuen Server, in `/srv/dispofold`):

   ```bash
   docker compose up -d --wait db
   docker compose exec -T db pg_restore -U dienstplanung -d dienstplanung --clean --if-exists < dispofold-umzug.dump
   docker compose up -d
   docker compose ps   # alle Dienste "healthy"
   ```

5. **Prüfen:** Der Abgleich aus [Wiederherstellung testen](#wiederherstellung-testen), Schritt 3, gibt auf beiden
   Servern dieselben Zahlen (mit `-d dienstplanung`). `docker compose logs backend` zeigt
   `Schema "public" is up to date` und keine Zeile mit `ERROR`. `curl -fsS http://localhost:8080/q/health/ready`
   (mit dem eigenen `HTTP_PORT`) antwortet mit `"status": "UP"`. Dann mit einem Benutzer anmelden und einen Monat
   öffnen.
6. **Umschalten:** Reverse Proxy oder DNS-Namen auf den neuen Server richten.
7. **Alten Server abbauen:** erst, wenn der neue eine Weile läuft. Bis dahin bleibt er angehalten, sein Volume ist
   der Rückweg. Dann `docker compose down` und, wenn die Daten nicht mehr gebraucht werden, `docker compose down -v`
   (siehe [Deinstallation](#deinstallation)). Dump und Kopien von `.env` auf dem Weg dorthin löschen oder sicher
   ablegen.

Eine Datei aus einer Sicherung lässt sich genauso auf einem neuen Server einspielen, etwa nach einem Ausfall: ab
Schritt 1, dann Schritt 3 mit `.env` und `docker-compose.yml` aus der Sicherung und Schritt 4 mit dem Dump.

### Speicherbedarf beim Sichern und Wiederherstellen sehr großer Datenbestände

Sichern, Prüfen und Wiederherstellen lesen die Daten Zeile für Zeile. Im Arbeitsspeicher liegt dabei eine Zeile
ganz; das Wiederherstellen schickt die Zeilen in Stapeln an die Datenbank: ein Stapel endet nach 100 Zeilen oder
mit der Zeile, mit der seine Werte 1 Mi Zeichen erreichen. Er hält also höchstens knapp 1 Mi Zeichen und dazu die
größte Zeile. Die größte Zeile ist die der
Stammdaten (`dataset`): Sie trägt die Stammdaten wie in Dispofold (`doc`) und wie zuletzt importiert (`baseline`)
zusammen, gewöhnlich je 5 bis 11 MB. Dispofold speichert keinen Wert über 64 Mi Zeichen (siehe unten); für eine
Zeile mit beiden Werten an dieser Grenze brauchen Wiederherstellen und Sichern zusammen (gemessen bei jedem Build in
einer eigenen JVM, Heap in Stufen von 384 MiB bis 3 GiB; „passt“ heißt: laden, schreiben und die Datenbank wieder
schließen; seit 0.73.0 gehört auch der Schritt dazu, der die Zeilen innerhalb der Datenbank in die echten Tabellen
überträgt):

| Datenbank | zweimal 67 108 864 Zeichen aus einem Byte (ASCII, je 64 MiB) | zweimal 67 108 864 Zeichen aus drei Byte (etwa `€`, je 192 MiB) |
|---|---|---|
| PostgreSQL (Server) | 512 MiB Heap | 1024 MiB Heap |
| H2 (Desktop-Programm) | 640 MiB Heap | 640 bis 768 MiB Heap |

Mit H2 stimmten die Zahlen im Build und auf einem anderen Rechner überein. Bei zu wenig Speicher endet der Lauf mit
einem Fehler nach Sekunden, nie mit einem Hängen (der Build prüft das: ein Lauf, der nach 2 Minuten nicht endet,
lässt ihn scheitern). Das war mit H2 2.4.240 anders: Mit 384 und 512 MiB (ASCII) und mit 768 MiB (`€`) blieb der Lauf
nach dem Laden und Schreiben beim Schließen der Datenbank hängen; ein eigener Thread von H2 (`H2-serialization`) drehte
dabei in `FileStore.saveChunkMetadataChanges` in einer Schleife mit voller Prozessorlast, bis der Prozess beendet
wurde (nachgestellt, mit `jstack` gesehen). Mit H2 2.6.260, das Dispofold seit 0.72.0 mitbringt, tritt das nicht mehr
auf; die Dateien beider Versionen lassen sich in der jeweils anderen öffnen (in beiden Richtungen geprüft, auch nach
Schreiben und `SHUTDOWN COMPACT`). Ob das Hängen auch ohne Sicherung bei sehr knappem Speicher auftrat, wurde mit 2.4.240
nicht gesondert gemessen; die Ursache liegt im Schließen der Datei, nicht in der Sicherung. Nur Speichern und Lesen
derselben Zeile, ohne Sicherung, scheiterte bei zu wenig Speicher schon früher sofort mit einem Fehler.

Die Zahlen gelten ebenso für das Laden einer Vollsicherung in das Hilfsschema `dispofold_restore`, das Prüfen mit
Passwort und Wiederherstellen tun: Es liest die Zeilen genauso. Das Wiederherstellen überträgt sie danach innerhalb
der Datenbank in die echten Tabellen; mit H2 läuft die Datenbank im Programm selbst. Diesen Schritt misst der Build
seit 0.73.0 mit (dieselbe Zeile wird im Hilfsschema in eine zweite Tabelle kopiert). Mit H2 2.6.260 stieg der Bedarf
dadurch nicht über die Tabelle (die Grenze der `€`-Spalte lag in der Messung zu 0.72.0 ohne diesen Schritt bei 768 MiB
und in der zu 0.73.0 mit ihm bei 640 MiB, sie schwankt also um eine Stufe; als Bedarf gilt der größere Wert). Der Schritt allein, an H2 ohne Dispofold gemessen, lief schon mit 256 MiB (ASCII) und 384 MiB (`€`);
die frühere Angabe von 512 und 1024 MiB für ihn ließ sich nicht wiederholen. Im Programm, zusammen mit dem Laden davor
und dem übrigen Bedarf der Anwendung, ist der Bedarf der der Tabelle.

Der Container des Backends braucht für so große Datenbestände mindestens so viel Speicher für Java zusätzlich zum
gewöhnlichen Bedarf des Programms; Java bekommt dort 75 % des Speichers des Containers (`JAVA_OPTS`). Das
Desktop-Programm startet Java ohne Grenze, also mit einem Viertel des Arbeitsspeichers: Auf einem Rechner mit 8 GiB
(2 GiB für Java) passt eine Zeile an der Grenze; mit 4 GiB (1 GiB für Java) bliebe neben einer solchen Zeile aus
Zeichen wie `€` (bis 768 MiB) nur etwa 256 MiB für den gewöhnlichen Bedarf.

### Ein Wert zu lang für eine Sicherung

Dispofold speichert keinen einzelnen Wert über 64 Mi Zeichen (67 108 864): Eine Änderung oder ein Import, die einen
längeren ergäben, enden mit `422` `data.tooLarge`, und es wird nichts davon gespeichert. So passt alles Gespeicherte
in eine Vollsicherung. Ein längerer Wert kann nur aus einer älteren Version stammen; dann lehnt das Sichern mit
`409` `backup.valueTooLarge` ab und nennt Tabelle und Spalte. Abhilfe: den Inhalt dieser Tabelle kleiner machen (bei
`dataset` etwa die Stammdaten aus einer kleineren Datei neu übernehmen, bei `plugin_state` die Einstellungen der
Erweiterung neu speichern) oder den Fehler mit Tabelle und Spalte melden. Die Sicherung der Datenbank selbst (oben)
geht unabhängig davon.

### Unklar, ob die letzte Änderung gespeichert wurde (`data.outcomeUnknown`)

Die Antwort `500` `data.outcomeUnknown` (in der Oberfläche „Ob die letzte Änderung gespeichert wurde, ist unklar“)
kommt in zwei Fällen: Das Festschreiben einer Änderung scheiterte, und sie ließ sich danach nicht zurücknehmen, etwa
weil die Verbindung zur Datenbank genau dabei abriss (dann kann die Datenbank sie schon gespeichert haben). Oder eine
Änderung scheiterte, ließ sich nicht zurücknehmen, und auch die Verbindung zur Datenbank ließ sich nicht schließen.
War dabei ein schwerer Laufzeitfehler im Spiel (etwa Speichermangel), kann die Antwort statt dessen ein allgemeiner
Serverfehler (`500`) sein; dann gilt dasselbe: die Daten prüfen und bei Bedarf die Sicherung einspielen. Die Daten
können dann
geändert sein, auch halb: Ob die Änderung ganz, halb oder gar nicht gespeichert wurde, weiß niemand (bei einem
Wiederherstellen können die bisherigen Daten schon gelöscht sein). Im Protokoll des Backends steht dazu eine Zeile mit
`whether it was committed is unknown`. Vorgehen: die Ursache beheben (etwa die Datenbank wieder erreichbar machen), das Backend
neu starten (`docker compose restart backend`, im Desktop-Programm das Programm), dann die zuletzt geänderten Daten
prüfen. Betraf es ein Wiederherstellen und stimmen die Daten nicht, die Sicherung von vorher wiederherstellen: auf dem
Server eine vorher heruntergeladene (er legt selbst keine an, solange `dispofold.backup.auto-dir` nicht gesetzt ist),
im Desktop-Programm die, die es vor dem Wiederherstellen in `daten/vollsicherungen/` angelegt hat. Die Fehlerantwort
nennt diese Datei nicht.

### Das Passwort beim Prüfen und Wiederherstellen

Prüfen und Wiederherstellen nehmen das Passwort, wie es eingegeben wird, ohne Mindestlänge: Eine Sicherung, deren
Passwort mit zerlegten Zeichen (etwa `e` und ein eigener Akzent) erstellt wurde, öffnet sich auch mit den
zusammengesetzten (`é`). Das Desktop-Programm sichert vor dem Wiederherstellen die bisherigen Daten mit demselben
Passwort nach `daten/vollsicherungen/`. Nach einem gelungenen Wiederherstellen behält es dort von diesen
Sicherungen die eben angelegte und die vier zuletzt geänderten früheren und löscht die übrigen. Dazu zählt jede Datei mit dem reservierten Namensmuster
`Dispofold-Sicherung-JJJJ-MM-TT-HHMMZ-vor-Wiederherstellen(-n).dfsicherung`, auch eine selbst so genannte und die bis 0.82.0 ohne `Z`; andere
Dateien bleiben. Was sich nicht löschen lässt, bleibt liegen und steht im Protokoll; scheitert das Wiederherstellen, bleiben alle. Ist dafür kein Platz, lehnt es mit `backup.noSpace` ab, bevor sich etwas ändert. Enthält das Passwort einer Datei, die nicht Dispofold geschrieben hat, ein Zeichen, das Unicode 15.0 nicht
vergibt, lehnt das Wiederherstellen ab (`backup.passwordInvalid`), bevor sich etwas ändert: Die Sicherung der
bisherigen Daten wäre damit nicht dauerhaft lesbar. Prüfen lässt sich eine solche Datei.

### Mehrere Planerinnen und Planer gleichzeitig

Am Server können mehrere Personen in der Rolle Planung zugleich arbeiten, auch am selben Monat. Dispofold läuft
dafür als **eine** Instanz je Datenbank: Die Sperren je Monat, für die Stammdaten und für das Wiederherstellen einer
Vollsicherung liegen im Speicher des Programms. Zwei Backends an derselben Datenbank sind nicht vorgesehen. Echtes
gemeinsames Bearbeiten in Echtzeit gibt es nicht: Jede Seite zeigt den Stand vom Laden und holt den neuen Stand beim nächsten
eigenen Speichern, beim Zurückkehren in den Browser-Tab und nach einer Ablehnung. Der **Dienstplan** und die Seite
**Eingaben** holen den Stand des Monats außerdem von selbst etwa alle 30 Sekunden, solange die Seite im Vordergrund
ist; so sieht man ohne eigenes Zutun, dass jemand anderes geplant, Zellen geändert, Eingaben gespeichert oder (im
Dienstplan) den Monat abgeschlossen hat. Nach 15 Minuten ohne Eingabe
auf der Seite hört das auf, damit die Abmeldung nach längerer Inaktivität weiter greift; die nächste Taste oder der
nächste Klick setzt es fort. Ist dabei gerade eine Auswahl,
ein Fenster oder ein Tausch offen oder steht der Cursor in einem Eingabefeld, wartet die Aktualisierung bis zum
nächsten Mal; nichts Begonnenes wird geschlossen. Geprüft mit zwei Browsern am selben Monat:

| Fall | Was passiert |
|---|---|
| Beide ändern **verschiedene Zellen** im Dienstplan | Beide Änderungen bleiben. Der Server setzt jede Zelle einzeln auf den aktuellen Plan; die Antwort enthält den ganzen Plan, die eigene Seite zeigt also auch die Änderung der anderen Person. |
| Eine Person **tauscht** Dienste (**Tauschen …**), die andere ändert eine der Zellen | Wie bei einer Zelle: Hat sich eine der Zellen des Tauschs seit dem Laden geändert (an zwei Tagen auch die freien Tage, die den anderen Dienst bekommen), wird nichts getauscht („Nicht gespeichert: Jemand anderes hat diese Zelle inzwischen geändert.“), und die Seite lädt den aktuellen Stand. Ein Tausch wird ganz oder gar nicht gespeichert. |
| Beide ändern **dieselbe Zelle** | Die erste Änderung gilt. Die zweite wird abgelehnt: „Nicht gespeichert: Jemand anderes hat diese Zelle inzwischen geändert.“ Die Seite lädt den aktuellen Stand; nichts wird überschrieben. Die Zelle ist dann noch einmal zu wählen, falls die Änderung noch gebraucht wird. Die Programmschnittstelle prüft das, wenn die Anfrage `expected` mitschickt (siehe [API](api.md)); Anfragen ohne `expected` setzen die Zelle wie bisher. |
| Eine Person **plant**, die andere ändert Zellen | Während der Planung ist der Plan gesperrt. Die zweite Person bekommt „Gerade läuft eine Planung, sie sperrt den Plan bis zum Ende“, und ihre Seite zeigt ab da den Fortschritt und aktualisiert sich nach dem Ende. Das Abschließen des Monats ist in dieser Zeit ebenfalls gesperrt. |
| Eine Person **plant**, die andere trägt unter **Eingaben** etwas ein | Die Eingabe wird gespeichert, geht aber nicht in den laufenden Lauf ein. Nach dem Ende steht über dem Plan, dass er älter ist als die Eingaben; ein neues **Planen** berücksichtigt sie. |
| Eine Person **schließt den Monat ab**, die andere bearbeitet noch | Zellen, Eingaben und **Planen** werden mit „Der Monat … ist abgeschlossen“ abgelehnt, die Seite der zweiten Person zeigt danach den Abschluss. Nichts geht still verloren, nichts wird im abgeschlossenen Monat geändert. |
| Beide tragen unter **Eingaben** etwas ein | Jede Eingabe trägt die Version, auf der sie beruht. Hat die andere Person inzwischen gespeichert, lädt die Seite deren Stand und trägt die Änderung noch einmal ein, wenn ihre Tage unverändert sind; sonst wird sie mit einer Meldung verworfen. |

Grenzen:

- Nur der **Dienstplan** und **Eingaben** aktualisieren sich von selbst, und nur alle 30 Sekunden: Eine fremde
  Änderung kann also kurz unsichtbar sein, und wer genau dann dieselbe Zelle oder dieselben Tage ändert, bekommt die
  Ablehnung oben. Ein Tab im Hintergrund fragt nicht nach; beim Zurückkehren holt er den Stand sofort. Schließt
  jemand den Monat ab, bietet **Eingaben** die Formulare bis zum Neuladen weiter an; Einträge werden dann abgelehnt.
  Die anderen Seiten merken fremde Änderungen erst beim eigenen Speichern; wer dort lange offen hat, lädt neu
  (**F5**).
- Das Rückgängig einer eigenen Änderung wird abgelehnt, wenn jemand dieselben Daten inzwischen geändert hat; es
  überschreibt nichts.
- Stammdaten (Personen, Schichten, Bedarf) bearbeitet man besser nacheinander. Eine zwischenzeitliche Änderung wird
  erkannt und gemeldet; bei laufender Planung eines betroffenen Monats ist die Änderung gesperrt.
- Es gibt keine Anzeige, wer gerade angemeldet ist oder was jemand anderes bearbeitet, und keine Sperre einzelner
  Zellen. Bei mehreren Planenden gilt: kurz absprechen, wer plant und wer den Monat abschließt.

### Protokolle

Jeder Dienst schreibt sein Protokoll auf die Konsole des Containers. Docker hebt es auf, solange es den Container
gibt; `docker compose down` oder ein neu angelegter Container (etwa beim Update) löscht es. `docker-compose.yml`
setzt für jeden Dienst den Treiber `json-file` mit höchstens 5 Dateien zu je 10 MB (`max-size: "10m"`,
`max-file: "5"`); ältere Zeilen fallen weg. Wer mehr aufheben will, ändert die Werte am Anfang der Datei oder gibt die
Protokolle an einen eigenen Sammler weiter. Die Befehle laufen im Ordner mit `docker-compose.yml`:

```bash
docker compose logs backend                  # alles vom Backend
docker compose logs --since 2h --timestamps backend frontend db
docker compose logs -f --tail 100 backend    # laufend mitlesen, Ende mit Ctrl+C
```

| Dienst | Inhalt | Worauf achten |
|---|---|---|
| `backend` | Start, Datenbankänderungen (Flyway), Planungen, Suche nach neuer Version. Format `Datum Zeit Stufe [Klasse] Meldung`, Zeit in UTC | `startup.<code>` mit `ERROR`: das Backend startet nicht (`sessionKeyMissing`, `sessionKeyPlaceholder`, `sessionKeyShort`, `dbPasswordMissing`, `dbPasswordPlaceholder`; siehe [Geheimnisse und Benutzer](#geheimnisse-und-benutzer); `dataNewer`: eine neuere Version hat die Daten gespeichert, siehe [Update](#update)). `startup.noUsers`: `APP_USERS` ist leer. `APP_USERS: entry <n> ...`: Eintrag Nummer n ist falsch. `Solving <Monat> failed`: eine Planung ist abgebrochen. `Release check failed` oder `Release check: HTTP <status>`: siehe [Neue Version](#neue-version). Die Startzeile `dispofold-backend <version> on JVM ... started` nennt die laufende Version |
| `frontend` | ein Zugriff je Zeile (nginx): Adresse des Clients, Zeit, Anfrage, Status, Browser | Status `429` bei `j_security_check`: die Anmeldebegrenzung greift (siehe [Reverse Proxy, HTTPS und Anmeldebegrenzung](#reverse-proxy-https-und-anmeldebegrenzung)). `502` oder `504`: das Backend antwortet nicht, dann dessen Protokoll ansehen. Alle paar Sekunden `GET /login.html` von `127.0.0.1` ist der Gesundheitscheck |
| `db` | PostgreSQL | `password authentication failed`: `DB_PASSWORD` in `.env` passt nicht zur Datenbank. PostgreSQL übernimmt das Passwort nur beim ersten Start mit leerem Volume; ein später geänderter Wert in `.env` gilt dort nicht |

`docker compose ps` zeigt den Zustand der Gesundheitschecks. `http://<server>:<HTTP_PORT>/q/health/ready` ist auch
von außen erreichbar und meldet, ob das Backend die Datenbank erreicht.

**Protokolle für die Fehlersuche weitergeben:** Das Backend nennt in seinen Meldungen nur interne Ids und Codes,
keine Namen und keine Inhalte von Anfragen. Das Protokoll von `frontend` enthält dagegen die IP-Adressen der Clients
(hinter einem Proxy die des Proxys), Adressen der Anfragen und Browserkennungen. Deshalb nur den nötigen Zeitraum
weitergeben und IP-Adressen ersetzen:

```bash
docker compose logs --no-color --since 24h backend > backend.log
docker compose logs --no-color --since 24h frontend | sed -E 's/([0-9]{1,3}\.){3}[0-9]{1,3}/x.x.x.x/g' > frontend.log
```

Vor dem Versand jede Datei durchsehen. Meldungen von PostgreSQL (`db`) können bei Fehlern Werte aus der Datenbank
enthalten; sie nur weitergeben, wenn sie gebraucht werden, und dann genauso prüfen. `.env`, Dumps und Volumes
gehören nie dazu.

### Deinstallation

```bash
docker compose down       # Container weg, Volume mit den Daten bleibt
docker compose down -v    # löscht auch das Volume, also alle Daten
docker image rm dispofold.invalid/dispofold-backend:<version> dispofold.invalid/dispofold-frontend:<version>
```

## Desktop-Programm

### Gemeinsam für alle Systeme

- Das Programm bringt seine eigene Java-Laufzeit mit und braucht keinen Server. Es lädt zur Laufzeit nichts
  aus dem Netz, solange keine Update-Quelle eingetragen ist. Ob es nach neuen Versionen sucht, fragt es einmal
  beim ersten Start (siehe [Updates](#updates)).
- Die Oberfläche läuft im Programmfenster. Unter Linux öffnet sie sich nur auf Rechnern ohne Grafikbeschleunigung
  im Standardbrowser (siehe Linux).
- **Passwort:** Beim ersten Start legt man ein Passwort fest (mindestens 12 Zeichen). Damit ist die Datenbank
  verschlüsselt. **Wer das Passwort verliert, verliert die Daten.** Es gibt keine Hintertür und keine
  Wiederherstellung, auch nicht durch die IT.
- **Nur ein Start je Datenordner:** Ein zweiter Start holt das offene Fenster nach vorn.
- Eine Anmeldung mit Benutzer und Rolle gibt es nicht: Wer das Passwort kennt, hat die Rolle Planung.

**Wo die Daten liegen** (im Basisordner liegen `daten\` mit der Datenbank, Einstellungen, Sicherungen und Logs
und `versionen\` mit eingespielten Updates):

| Variante | Basisordner |
|---|---|
| Windows-Setup | `%LOCALAPPDATA%\Dispofold` (derselbe Ordner wie das Programm) |
| Windows portabel | der entpackte Programmordner (Datei `PORTABLE` darin) |
| Linux | `~/.local/share/dispofold` (bzw. `$XDG_DATA_HOME/dispofold`) |
| Snap | `~/snap/dispofold/common/.local/share/dispofold` (siehe [Snap](snap.md#daten)) |
| macOS | `~/Library/Application Support/Dispofold` |

Welche Variante läuft und wo ihre Daten liegen, steht im Programm unter **Einstellungen > Updates**, „Dieses
Programm“; beim Paket aus dem Microsoft Store der Ordner, in dem seine Daten wirklich liegen (die eigene Kopie des
Pakets oder der Ordner, den es mit einem Setup teilt). Getrennte Daten haben zwei Varianten auf demselben Rechner nur,
wenn jede einen eigenen Datenordner hat, etwa die portable Variante, Flatpak oder Snap. Sonst teilen sie den Ordner,
etwa das Setup unter Windows und Chocolatey, oder AppImage und das deb- oder rpm-Paket. Maßgeblich ist der angezeigte
Datenordner. Hat das Setup (oder Chocolatey) auf dem Rechner schon Daten in `%LOCALAPPDATA%\Dispofold`, arbeitet das Paket aus dem Microsoft Store mit genau diesen Daten weiter (dasselbe Passwort, kein neuer Datenordner), und sie bleiben beim Entfernen des Pakets erhalten; eigene, getrennte Daten hat es nur auf einem Rechner ohne diesen Ordner. Für einen Wechsel, etwa vom Setup zum
Store-Paket, eine Vollsicherung erstellen und in der neuen Variante wiederherstellen (siehe
[Sicherung](anleitung/sicherung.md#vom-installer-zum-store-paket-wechseln)).

Daneben legt das Programmfenster einen Ordner für den Zwischenspeicher der Webansicht an (unter Windows
`%LOCALAPPDATA%\app.dispofold`). Er enthält keine Planungsdaten.

**Datenordner auf einem Netzlaufwerk: davon raten wir ab.** Die Datenbank (H2) ist eine einzelne Datei. Über
SMB oder NFS kann sie bei Verbindungsabbrüchen oder durch Zwischenspeicher beschädigt werden. Liegt der
Datenordner auf einem Netzlaufwerk, einem UNC-Pfad oder einer Netzwerkfreigabe, warnt das Programm bei jedem
Start, startet aber trotzdem. Das portable ZIP gehört deshalb auf ein lokales Laufwerk.

### Windows: Setup

- **Installieren:** `Dispofold-<version>-windows-setup.exe` ausführen. Das Setup installiert nur für den
  angemeldeten Benutzer, standardmäßig nach `%LOCALAPPDATA%\Dispofold`, und braucht keine Adminrechte. Die
  Daten liegen immer in `%LOCALAPPDATA%\Dispofold`, auch wenn im Setup ein anderer Programmordner gewählt
  wird. Startmenü-Eintrag:
  Dispofold.
- **WebView2:** Das Programmfenster braucht die WebView2-Runtime von Microsoft. Unter Windows 10 und 11 ist sie
  meist vorhanden, unter Windows Server oft nicht. Fehlt sie, installiert das Setup sie mit Microsofts
  WebView2-Bootstrapper, der im Setup liegt und sie von Microsoft herunterlädt; ab Version 0.59 auch still (`/S`)
  und ohne Adminrechte (dann nur für den angemeldeten Benutzer). Rechner ohne Internetzugang brauchen vorher
  Microsofts eigenständigen WebView2-Installer („Evergreen Standalone Installer“), verteilt wie andere Software
  auch. Gelingt die Installation von WebView2 nicht, bricht das Setup ab, still mit dem Exit-Code 3 und einer Zeile
  in `%TEMP%\Dispofold-setup.log`, die den Grund nennt (bis 0.58 ohne Meldung mit dem Exit-Code 2). Diese Zeile
  steht bei jedem Abbruch, nach dem WebView2 fehlt, auch wenn das Setup aus einem anderen Grund abbrach. Geprüft ist
  die stille Installation auf einem Windows Server, auf dem die Registrierung von WebView2 entfernt war, nicht auf einem Rechner, der es
  nie hatte.
- **Update:** siehe [Updates](#updates). Für eine neue Java-Laufzeit oder ein neues Programmfenster das neue
  Setup über die bestehende Installation ausführen, am besten bei beendetem Programm. Die Daten bleiben; die
  Programmdateien der Vorversion (`app\`, `runtime\`) ersetzt das Setup ganz, ab Version 0.54.
- **Deinstallieren:** Einstellungen, Apps, Dispofold, Deinstallieren. Das Kästchen zum Löschen der App-Daten
  löscht nur den Zwischenspeicher der Webansicht. Die Ordner `daten\` und `versionen\` in
  `%LOCALAPPDATA%\Dispofold` bleiben. Wer auch die Daten löschen will, löscht danach diesen Ordner.
- **Still (Softwareverteilung, Skripte):** `Dispofold-<version>-windows-setup.exe /S` installiert ohne Fenster,
  `"%LOCALAPPDATA%\Dispofold\uninstall.exe" /S` deinstalliert ohne Fenster; beides ohne Adminrechte. Ab Version
  0.53 steht der Befehl zum stillen Deinstallieren auch im Deinstallationseintrag (`QuietUninstallString`), den
  `winget uninstall` und Werkzeuge zur Softwareverteilung benutzen.

### Windows: portables ZIP

- **Installieren:** Vor dem Entpacken die Sperre aufheben (siehe [Unsignierte Programme](#unsignierte-programme)),
  dann `Dispofold-<version>-windows-portable.zip` auf ein lokales Laufwerk entpacken und
  `Dispofold\dispofold.exe` starten. Der Ordner muss beschreibbar sein: Die Daten liegen in `daten\` daneben.
  Das ZIP installiert WebView2 nicht. Fehlt sie (selten unter Windows 10 und 11), vorher Microsofts
  eigenständigen WebView2-Installer ausführen.
- **Update:** siehe [Updates](#updates). Für eine neue Laufzeit: Programm beenden, das neue ZIP in einen neuen
  Ordner entpacken und die Ordner `daten\` und `versionen\` aus dem alten Ordner hinein verschieben.
- **Deinstallieren:** Programm beenden, Ordner löschen. Damit sind auch die Daten weg.

### Linux: .deb und .rpm

- **Installieren:** `sudo apt install ./Dispofold-<version>-linux-amd64.deb` oder
  `sudo dnf install ./Dispofold-<version>-linux-x86_64.rpm`; auf einem Rechner mit ARM-Prozessor (arm64,
  `uname -m` zeigt `aarch64`) `sudo apt install ./Dispofold-<version>-linux-arm64.deb` oder
  `sudo dnf install ./Dispofold-<version>-linux-aarch64.rpm`. Das Paket heißt `dispofold`, das Programm liegt in
  `/usr/lib/Dispofold`, der Befehl ist `dispofold`, dazu ein Eintrag im Anwendungsmenü. Voraussetzungen: GTK 3
  und WebKitGTK 4.1 (zieht der Paketmanager nach).
- **Aus der Paketquelle** (ab Version 0.58.0; Updates dann mit dem System): Die Quellen haben nur die neueste
  Version, für amd64/x86_64 und arm64/aarch64, signiert mit dem Schlüssel mit dem Fingerabdruck
  `B96E 3482 E993 0E39 4189 9575 570B 515E 97C2 C294`. Das einzeln installierte `.deb` richtet die Quelle nicht von
  selbst ein (kein Eintrag in `/etc/apt`, kein Schlüssel); wer die Updates mit dem System will, richtet sie mit den
  folgenden Befehlen bewusst ein.

  ```bash
  # Debian, Ubuntu
  sudo install -d /etc/apt/keyrings
  sudo curl -fsSL -o /etc/apt/keyrings/dispofold.asc https://mschabhuettl.github.io/dispofold/packages/dispofold.asc
  gpg --show-keys /etc/apt/keyrings/dispofold.asc   # Fingerabdruck vergleichen, siehe oben
  sudo curl -fsSL -o /etc/apt/sources.list.d/dispofold.sources https://mschabhuettl.github.io/dispofold/packages/dispofold.sources
  sudo apt update && sudo apt install dispofold
  # Fedora und andere mit dnf
  sudo curl -fsSL -o /etc/yum.repos.d/dispofold.repo https://mschabhuettl.github.io/dispofold/packages/dispofold.repo
  sudo dnf install dispofold
  ```

  Beim ersten Mal fragt dnf, ob es dem Schlüssel traut; der Fingerabdruck muss der obige sein. Die apt-Liste hat
  kein Ablaufdatum (`Valid-Until`): Wer eine ältere Liste untergeschoben bekommt, sieht keine neue Version, aber
  auch nichts Falsches, denn jede Liste ist signiert. Das eingebaute Update des Programms bleibt an: Beide Wege
  bringen dieselbe signierte Version, und der Starter nimmt die neuere. Wer nur über die Paketverwaltung
  aktualisieren will, schaltet unter Einstellungen > Updates „Beim Start nach Updates suchen“ ab. openSUSE: Die Quelle geht mit zypper nicht (zypper holt die Pakete an
  einem Ort, an dem sie nicht liegen); dort das `.rpm` von Hand installieren (`sudo zypper install
  ./Dispofold-<version>-linux-x86_64.rpm`) oder das [Flatpak](flatpak.md) nehmen.
- **Oberfläche:** Die Oberfläche erscheint im Programmfenster. Nur ohne Grafikbeschleunigung (kein Render-Node unter
  `/dev/dri`, oder Mesa per `LIBGL_ALWAYS_SOFTWARE` bzw. `GALLIUM_DRIVER=llvmpipe` auf Software gestellt) öffnet sie
  sich im Standardbrowser, weil die eingebaute Webansicht (WebKitGTK) dann zu langsam ist; den Grund nennt eine Zeile
  im Terminal. Ein kleines Fenster „Dispofold läuft“ hält das Programm dann in Betrieb. Der Browser bekommt einen
  einmaligen Startlink über eine Datei, die nur der Benutzer lesen kann, und erreicht das Programm nur über
  `127.0.0.1`. `dispofold --window` erzwingt das Programmfenster, `dispofold --browser` den Browser. Bleibt das
  Fenster leer (manche Grafiktreiber), mit `WEBKIT_DISABLE_DMABUF_RENDERER=1 dispofold` starten. Das AppImage nimmt
  die Grafikbibliotheken `libEGL.so.1` und `libGLESv2.so.2` vom System; fehlt eine, nennt ein Hinweis beim Start das
  Paket (unter Debian und Ubuntu etwa `libgles2`), danach startet es trotzdem. Irrt der Hinweis auf einem System, das
  läuft, schaltet ihn `DISPOFOLD_GL_CHECK=false dispofold` ab; siehe [Desktop-Programm](desktop.md).
- **Update:** siehe [Updates](#updates). Für eine neue Laufzeit das neue Paket genauso installieren.
- **Deinstallieren:** `sudo apt remove dispofold` oder `sudo dnf remove dispofold`. Die Daten in
  `~/.local/share/dispofold` bleiben.

### Linux: AppImage

Eine einzelne Datei, die ohne Installation und ohne Adminrechte läuft und GTK und WebKitGTK mitbringt. Gebaut
auf Ubuntu 22.04, braucht es mindestens glibc 2.35: Auf älteren Systemen wie Debian 11, Ubuntu 20.04 oder RHEL,
AlmaLinux und Rocky Linux 9 startet es nicht (dort das Flatpak nehmen).

- **Starten:** `chmod +x Dispofold-<version>-linux-x86_64.AppImage`, dann `./Dispofold-<version>-linux-x86_64.AppImage`
  (auf einem Rechner mit ARM-Prozessor die Datei mit `aarch64`). Das AppImage hängt sich dabei über FUSE ein (das
  Programm `fusermount` aus dem Paket `fuse3` oder `fuse`, auf den meisten Desktops vorhanden). Ohne FUSE:
  `./Dispofold-<version>-linux-x86_64.AppImage --appimage-extract-and-run`, dann entpackt es sich bei jedem Start
  in einen temporären Ordner. Fehlt FUSE, bricht der gewöhnliche Start mit der englischen Meldung der Laufzeit ab:
  „Cannot mount AppImage, please check your FUSE setup.“ (davor etwa „Error: No suitable fusermount binary found on
  the $PATH“). Dann entweder das Paket `fuse3` installieren (`libfuse2` braucht dieses AppImage nicht, auch wenn die
  verlinkte Seite es nennt) oder wie oben mit `--appimage-extract-and-run` starten. Einen Eintrag im Anwendungsmenü legt das AppImage selbst nicht an.
- **Was das System haben muss:** Einige Bibliotheken bringt das AppImage absichtlich nicht mit, weil sie zum
  Grafiktreiber oder zur Schriftdarstellung des Systems passen müssen: OpenGL, OpenGL ES und EGL, GBM (Mesa), DRM,
  X11 und xcb (auch libSM, libICE), expat, fontconfig, freetype, harfbuzz, fribidi und com_err. Jeder Desktop hat
  sie; ein Minimal-System ohne Desktop muss sie nachinstallieren:
  - Debian/Ubuntu: `sudo apt install libegl1 libgles2 libgl1 libgl1-mesa-dri libgbm1 libdrm2 libx11-6 libx11-xcb1
    libxcb1 libsm6 libice6 libexpat1 libfontconfig1 libfreetype6 libharfbuzz0b libfribidi0`
  - Fedora: `sudo dnf install mesa-libEGL libglvnd-gles mesa-libGL mesa-dri-drivers mesa-libgbm libdrm libX11
    libX11-xcb libxcb libSM libICE expat fontconfig freetype harfbuzz fribidi`
  - openSUSE: `sudo zypper install Mesa-libEGL1 libglvnd Mesa-libGL1 Mesa-dri libgbm1 libdrm2 libX11-6 libX11-xcb1
    libxcb1 libSM6 libICE6 libexpat1 fontconfig libfreetype6 libharfbuzz0 libfribidi0 libcom_err2`

  Dazu mindestens eine Schrift (etwa DejaVu). Fehlt eine Bibliothek, bricht der Start mit „error while loading
  shared libraries: …“ ab. EGL und OpenGL ES (`libEGL.so.1`, `libGLESv2.so.2`) lädt das Fenster erst beim Start,
  und nur mit Grafikbeschleunigung; fehlt eine davon, nennt das Programm vor dem Fenster das Paket, das sie bringt.
- **Oberfläche:** wie beim deb das Programmfenster, ohne Grafikbeschleunigung der Browser; `--window` und
  `--browser` legen es fest. Den Browser startet das AppImage im Ordner, aus dem es gestartet wurde; ohne FUSE
  (entpackt mit `--appimage-extract-and-run` bzw. `APPIMAGE_EXTRACT_AND_RUN=1`) im Benutzerordner.
- **Update:** siehe [Updates](#updates). Der eingebaute Updater erneuert nur die Anwendung im Nutzerordner
  (`~/.local/share/dispofold/versionen`); die AppImage-Datei selbst bleibt alt. Eine neue Laufzeit (Java, Fenster,
  GTK/WebKitGTK) braucht eine neue AppImage-Datei: herunterladen und statt der alten starten, die Daten bleiben.
- **Deinstallieren:** die Datei löschen. Die Daten in `~/.local/share/dispofold` bleiben.
- **Neben dem AUR-Paket:** Beide nutzen dieselben Daten in `~/.local/share/dispofold`. Hat sich das AppImage
  selbst auf eine neuere Version aktualisiert, verweigert das AUR-Paket den Start („Daten neuer“), bis es selbst
  auf dieselbe Version nachgezogen ist.
- **Nicht getestet:** echte Desktop-Umgebungen und Wayland (geprüft wird unter einem X-Server-Ersatz), das
  Einhängen über FUSE außer auf Ubuntu 24.04 x86_64, ein echter Browser statt des Programmfensters (ohne
  Grafikbeschleunigung oder mit `--browser`; geprüft ist nur, dass er ohne die Einrichtung des AppImage startet) und
  Systeme ohne FUSE mit anderem Aufbau
  als die Testsysteme (Ubuntu 24.04 und Container mit Debian 12, Ubuntu 22.04, Fedora 43, openSUSE Leap 16.0). Einzelheiten in
  [release.md](release.md#appimage).

### Arch Linux: AUR

- **Installieren:** `yay -S dispofold-bin` (oder ein anderes AUR-Hilfsprogramm; von Hand: `git clone
  https://aur.archlinux.org/dispofold-bin.git`, dann `makepkg -si` im Ordner). Das Paket nimmt das deb des Release
  für x86_64 oder aarch64 und prüft es mit der Prüfsumme aus `SHA256SUMS`. Programm, Befehl und Menüeintrag sind wie
  beim deb, dazu die Datei `/usr/lib/Dispofold/PACKAGE_MANAGER`. Das PKGBUILD liegt im Repository unter
  `packaging/aur/dispofold-bin/`.
- **Oberfläche:** wie beim deb das Programmfenster, ohne Grafikbeschleunigung der Browser; `--window` und
  `--browser` legen es fest.
- **Update:** `yay -Syu dispofold-bin` (oder mit dem ganzen System `yay -Syu`). Das Programm aktualisiert sich hier
  nicht selbst: Es fragt nicht nach der Update-Suche, sucht nicht, und unter **Einstellungen > Updates** stehen dazu
  nur die installierte Version und dieser Befehl.
- **Deinstallieren:** `sudo pacman -R dispofold-bin`. Die Daten in `~/.local/share/dispofold` bleiben.

### Linux: Snap

- **Installieren:** `sudo snap install --dangerous ./dispofold_<version>_amd64.snap` (ARM: `_arm64.snap`), nach der
  Prüfung mit `dispofold-<version>-snap-SHA256SUMS.txt`. Aus dem Snap Store: `sudo snap install dispofold`
  (ab 0.59.0 im Kanal `edge`, seit 0.63.0 auch in `stable`). Die Basis
  `core24` und die Laufzeiten `gnome-46-2404`, `mesa-2404` und `gtk-common-themes` lädt snapd auch dann aus dem
  Store; ohne Netz siehe [Snap](snap.md#installieren).
- **Oberfläche:** immer das Programmfenster, auch ohne Grafikbeschleunigung und mit `--browser`.
- **Ordner:** Der Snap liest ohne Weiteres nur im Benutzerordner. Ordner woanders wählt man mit **Ordner wählen** in
  der Dateiauswahl des Desktops (Portal); Ordner unter `/media` und `/mnt` gehen nach
  `sudo snap connect dispofold:removable-media`. Ob ein Ordner außerhalb des Benutzerordners über das Portal lesbar
  ist, prüft die CI nicht, dort gibt es keine Desktop-Sitzung mit Portal; das ist auf einem echten Desktop zu prüfen.
- **Update:** aus der Datei installiert die neue Datei genauso installieren, aus dem Store `snap refresh dispofold`.
  Das Programm aktualisiert sich im Snap nicht selbst; **Einstellungen > Updates** nennt beide Wege.
- **Zweiter Start:** Läuft Dispofold schon, zeigt ein zweiter Start den Dialog „Dispofold läuft bereits mit diesem
  Datenordner“ und endet; das offene Fenster kommt dabei nicht nach vorn.
- **Deinstallieren:** `sudo snap remove dispofold`. snapd legt dabei einen Schnappschuss der Daten an (`snap saved`);
  mit `--purge` nicht, dann sind die Daten weg. Einzelheiten, auch zu `snap revert`: [Snap](snap.md#daten).

### macOS: .dmg

Für Macs mit Apple Silicon (M-Prozessor) ab macOS 12.3. Ältere Macs mit Intel-Prozessor werden nicht unterstützt.
Die Oberfläche braucht mindestens die Webansicht von Safari 15.4 (WebKit), die mit macOS 12.3 kam; auf einem älteren
System lässt macOS das Programm nicht starten.

- **Installieren:** dmg öffnen und Dispofold in den Ordner „Programme“ ziehen. Erst von dort starten. Startet
  man direkt aus dem dmg oder aus „Downloads“, kopiert macOS das Programm in einen versteckten, schreibgeschützten
  Ordner (App Translocation). Dispofold erkennt das, startet nicht und erklärt, dass es nach „Programme“
  gehört.
- **Update:** siehe [Updates](#updates). Für eine neue Laufzeit das neue dmg genauso installieren.
- **Deinstallieren:** Dispofold aus „Programme“ in den Papierkorb ziehen. Die Daten in
  `~/Library/Application Support/Dispofold` bleiben.

### Updates

Ein Update (`dispofold-<version>-update.zip`) ersetzt die Anwendung, nicht die Daten. Es gilt für alle
Systeme.

- **Erster Start:** Sind noch keine Update-Einstellungen gespeichert (neue Installation oder erstes Update auf
  eine Version mit dieser Frage), fragt das Programm einmal: „Soll Dispofold automatisch nach neuen Versionen
  suchen?“ (**Ja** ist vorausgewählt, **Nein**). **Ja** trägt die Releases-API von GitHub
  (`https://api.github.com/repos/mschabhuettl/dispofold/releases/latest`) als Quelle ein und schaltet die Suche
  beim Start ein. **Nein** lässt die Quelle leer. Vor der Antwort geht keine Anfrage ins Netz. Wer schon eine
  Quelle eingetragen oder die Einstellungen einmal gespeichert hat, wird nicht gefragt; eine eingetragene Adresse
  oder ein Ordner bleibt unverändert.
- Unter **Einstellungen > Updates** lässt sich das jederzeit ändern: die **Update-Quelle** (die Adresse oben, eine
  andere Releases-API oder ein Ordner, etwa eine Netzwerkfreigabe, in den die IT die Update-Dateien legt) und
  **Beim Start nach Updates suchen**. Eine leere Quelle schaltet die Suche ganz ab. Das Programm schickt keine
  Anmeldedaten mit: Die Releases müssen ohne Anmeldung lesbar sein. Mit einer Quelle sucht das Programm beim Start
  (wenn eingeschaltet) oder mit **Jetzt suchen**. Gesendet wird dabei nichts, die Quelle sieht nur die IP-Adresse.
- Findet es eine neuere Version, erscheint oben der Hinweis „Neue Version x.y.z verfügbar“ mit den Notizen des
  Release und **Jetzt installieren**. Er lässt sich je Version ausblenden.
- **Ohne Quelle** greift das Programm nie aufs Netz zu und arbeitet vollständig offline.
- **Update aus Datei einspielen** nimmt eine Update-Datei direkt, für Rechner ohne Netz.
- Jedes Update ist signiert. Ein verändertes oder unsigniertes Update wird abgelehnt, ebenso eine gleiche oder
  ältere Version.
- Vor dem ersten Start einer neuen Version sichert das Programm die Datenbank. Wird die neue Version nicht
  innerhalb von 3 Minuten bereit, kehrt es mit dieser Sicherung zur vorigen Version zurück und meldet das.
- Java-Laufzeit, Launcher und Programmfenster werden nur mit einem neuen Setup, ZIP, Paket oder dmg erneuert.
- **Flatpak, AUR-Paket, Snap, Chocolatey und das Paket aus dem Microsoft Store** aktualisiert Flatpak, die
  Paketverwaltung (`yay -Syu dispofold-bin`, `choco upgrade dispofold`), snapd bzw. der Store, nicht das Programm (siehe
  [Flatpak](flatpak.md#aktualisieren), [Arch Linux](#arch-linux-aur) und [Snap](#linux-snap)). Dort gibt es weder die Frage noch die
  Suche, und Update-Dateien lassen sich nicht einspielen.
- **Zurück zur vorigen Version von Hand:** Ein Update lässt sich nicht mit einer älteren Update-Datei
  zurücknehmen, ältere Versionen lehnt das Programm ab. Wer zurück will, weil die neue Version zwar startet, aber
  nicht wie gewünscht arbeitet, braucht eine Kopie von `daten` und `versionen` von vor dem Update (siehe den
  nächsten Abschnitt): Programm beenden, beide Ordner durch die
  Kopie ersetzen, starten. Kam die neue Version mit einem neuen Setup, ZIP, Paket oder dmg, vorher auch die vorige
  Version davon wieder installieren, denn eine neuere mitgelieferte Version gewinnt. Eingaben seit der Kopie fehlen
  danach. Vor einem Update deshalb beide Ordner kopieren. Ohne eigene Kopie geht es mit der automatischen: Programm
  beenden, `daten/db` umbenennen, den Ordner `daten/sicherungen/vor-<version>-<zeit>/` als `daten/db` hineinkopieren
  (`<version>` ist die erste Version nach der, zu der es zurückgehen soll) und `versionen` umbenennen; dann die vorige Version
  installieren, wenn sie es nicht mehr ist, und starten. Bleibt `versionen` liegen, startet die neue Version wieder, oder
  die vorige lehnt die Daten ab. `versionen` nur zusammen mit dieser Kopie umbenennen, nie mit den jetzigen Daten.
- **`daten` nie ohne `versionen` in eine ältere Version mitnehmen:** In `versionen/state.json` steht, welche Version die Daten
  zuletzt geöffnet hat, und eine ältere startet darauf nicht („Die Daten wurden zuletzt mit der neueren Version … geöffnet“).
  Ab dem Setup, ZIP, Paket oder dmg von 0.85.0 steht die Version auch neben der Datenbank (`daten/db/dispofold.version`), und
  das Programm startet auch dann nicht auf neueren Daten, wenn nur `daten` mitkommt. Das gilt nur, wenn beide Seiten so
  installiert sind, die, die die Daten zuletzt geöffnet hat, und die, die sie öffnen soll; ein Update aus dem Programm
  oder aus einer Datei bringt diesen Schutz nicht. Ältere Ausgaben bleiben ungeschützt:
  Kommt nur `daten` mit, sieht die ältere Version nicht, dass eine neuere die Daten schon geöffnet hat, und öffnet sie ohne
  Warnung. Nur einen Teil davon fängt ein zweiter Schutz ab: Ab 0.82.0 startet das Programm nicht auf einer Datenbank,
  deren Daten eine neuere Version in einem neueren Datenformat gespeichert hat. Ab 0.83.0 sagt das ein Fenster
  („Dispofold … kann diese Daten nicht öffnen“) und nennt das gefundene und das bekannte Format; 0.82.0 zeigt nur, dass
  der Start gescheitert ist, und nennt das Protokoll, in dem `startup.dataNewer` steht. Die Daten bleiben unverändert. Dann die
  neuere Version installieren oder die Kopie von vor dem Update einsetzen. 0.80.0 dagegen startet ohne den Ordner auf Daten mit
  Bedarf am Folgetag und verliert die Kennzeichnung beim nächsten Speichern der Stammdaten. Ist das passiert: Vor diesem Start
  hat die ältere Version die Datenbank unverändert nach `daten/sicherungen/vor-<version>-<zeit>/` kopiert (`<version>` ist
  hier die ältere, also `vor-0.80.0-<zeit>`). Programm beenden, die neuere Version wieder installieren, `daten/db`
  umbenennen, diesen Ordner als `daten/db` hineinkopieren und starten; Eingaben seit dem Start der älteren Version fehlen
  danach. Gibt es nur eine Vollsicherung
  (`.dfsicherung`) von vorher: `daten` und `versionen` umbenennen, das Programm starten und sie in den neuen, leeren Daten
  wiederherstellen.

### Sicherung und Wiederherstellung

- **Automatisch:** Nur vor dem ersten Start einer neuen Version kopiert das Programm die Datenbank nach
  `daten/sicherungen/vor-<version>-<zeit>/`. Gelingt das nicht, startet die neue Version nicht, die Daten bleiben
  unverändert, und eine Meldung nennt den Ordner („Dispofold konnte vor dem ersten Start der Version … keine Sicherung der
  Daten anlegen“): Schreibrecht und freien Platz prüfen und neu starten; kam das Update aus dem Programm oder aus einer
  Datei, läuft dann die bisherige Version, und das Update ist erneut einzuspielen. Die Meldung gibt es ab dem Setup, ZIP,
  Paket oder dmg von 0.84.0; ältere zeigen dafür „ein unerwarteter Fehler“ (etwa `AccessDeniedException`). Nach einem gescheiterten Update liegt die Datenbank des Fehlstarts
  unter `daten/sicherungen/fehlgeschlagen-<version>-<zeit>/`. Von jeder Art bleiben die neuesten 5. Eine andere Zahl
  stellt der Programmstart mit `--keep-backups <n>` ein (zum Beispiel `dispofold --keep-backups 10`, unter
  Windows in der Verknüpfung). Es gibt keine regelmäßige automatische Sicherung.
- **Regelmäßig sichern:** die Ordner `daten` und `versionen` im Basisordner (siehe Tabelle oben) kopieren,
  **nur während das Programm geschlossen ist.** Eine Kopie im laufenden Betrieb kann unbrauchbar sein. Die
  Kopie ist mit dem Passwort verschlüsselt, das beim Kopieren galt.
- **Wiederherstellen:** Programm beenden. `daten` und `versionen` durch die Kopie ersetzen. Oder nur die
  Datenbank: `daten/db` umbenennen (zum Beispiel in `db.defekt`) und einen Ordner aus `daten/sicherungen/` als
  `daten/db` hineinkopieren (er enthält `dispofold.mv.db` und `dispofold.salt`). Dann starten und das Passwort
  eingeben, das zur Zeit der Sicherung galt. Eine Sicherung aus einer älteren Version bringt die neue Version
  beim Start selbst auf den aktuellen Stand.
- **Wiederherstellung testen:** Das Programm lässt sich mit einem anderen Basisordner starten
  (`--data <Ordner>`), so bleiben die echten Daten unberührt. Dispofold vorher beenden: Ein zweiter Start, auch mit
  `--data`, holt nur das offene Fenster nach vorn. Die Kopie von `daten` und `versionen` in
  einen leeren Testordner legen, dann mit diesem Ordner starten:

  ```
  Windows (Setup):   "%LOCALAPPDATA%\Dispofold\dispofold.exe" --data C:\Temp\dispofold-test
  Windows (ZIP):     <Ordner>\dispofold.exe --data C:\Temp\dispofold-test
  Linux:             dispofold --data ~/dispofold-test
  macOS:             /Applications/Dispofold.app/Contents/MacOS/dispofold --data ~/dispofold-test
  ```

  Das Passwort zur Zeit der Sicherung eingeben, einen Monat öffnen und die Daten ansehen. Danach Dispofold beenden
  und den Testordner löschen; er enthält Personaldaten.

### Umzug auf einen neuen Rechner

Die Daten hängen nicht am Rechner: Die Ordner `daten` und `versionen` lassen sich auf einen anderen Rechner,
auch mit einem anderen Betriebssystem oder von der portablen in die installierte Variante, übertragen. Das
Passwort bleibt dasselbe.

1. **Alter Rechner:** Dispofold beenden. Die Version steht in `versionen/state.json` unter `lastStarted`.
2. **Neuer Rechner:** Dispofold in dieser oder einer neueren Version installieren (siehe die Abschnitte oben).
   Eine ältere Version startet auf diesen Daten nicht. Möglichst noch nicht starten. Wurde es schon gestartet,
   wieder beenden; was dabei angelegt wurde, wird im nächsten Schritt ersetzt.
3. **Kopieren:** `daten` und `versionen` aus dem Basisordner des alten Rechners in den Basisordner des neuen
   kopieren (Tabelle unter [Gemeinsam für alle Systeme](#gemeinsam-für-alle-systeme)) und dort vorhandene Ordner
   gleichen Namens ersetzen. Unterwegs, etwa auf einem USB-Stick, ist die Datenbank mit dem Passwort
   verschlüsselt; `daten/logs` und `daten/einstellungen.json` sind es nicht.
4. **Prüfen:** Dispofold starten, das bisherige Passwort eingeben, einen Monat öffnen. Die Update-Einstellungen
   kommen in `daten/einstellungen.json` mit.
5. **Alter Rechner:** erst, wenn der neue läuft, Dispofold dort deinstallieren und die Ordner löschen (siehe die
   Abschnitte oben). Die Kopie auf dem Transportmedium ebenfalls löschen.

### Protokolle des Desktop-Programms

Die App schreibt ihr Protokoll in `daten/logs/app-<version>.log`, eine Datei je Version. Wird sie 10 MB groß,
wird sie in `app-<version>.log.1` umbenannt (die älteren rücken weiter, bis `.4`; die älteste fällt
weg): je Version höchstens 5 Dateien zu je 10 MB. Was vor dem Start der App und danach an der Fehlerausgabe der Java-Laufzeit
anfällt (ein gescheiterter Start, ein falsches Passwort, ein Absturz, ein gescheiterter Passwortwechsel), steht in
`app-<version>.stderr.log`; die Meldungen des Programms nennen beide Dateien.

| Variante | Ordner der Protokolle |
|---|---|
| Windows-Setup | `%LOCALAPPDATA%\Dispofold\daten\logs` |
| Windows portabel | `<Programmordner>\daten\logs` |
| Linux | `~/.local/share/dispofold/daten/logs` (bzw. `$XDG_DATA_HOME/dispofold/daten/logs`) |
| Snap | `~/snap/dispofold/common/.local/share/dispofold/daten/logs` |
| macOS | `~/Library/Application Support/Dispofold/daten/logs` |

Das Format ist dasselbe wie beim Server: `Datum Zeit Stufe [Klasse] Meldung`. Worauf achten: Zeilen mit `ERROR`,
`Solving <Monat> failed` (eine Planung ist abgebrochen), `Update <version> staged` (ein Update wurde abgelegt),
`versionen/state.json is unreadable` und `daten/einstellungen.json is unreadable, using defaults`. Meldet das
Programm einen Absturz, einen gescheiterten Start oder ein zurückgenommenes Update, nennt die Meldung die Datei,
zum Beispiel `daten/logs/app-1.2.0.log`.

Programmfenster und Launcher schreiben keine eigene Datei. Ihre Meldungen gehen auf die Standardfehlerausgabe und
sind nur zu sehen, wenn man das Programm in einem Terminal startet: unter Linux `dispofold`, unter macOS
`/Applications/Dispofold.app/Contents/MacOS/dispofold`. Unter Windows gibt es dafür keine Konsole.

**Protokolle für die Fehlersuche weitergeben:** Die App nennt in ihren Meldungen nur interne Ids und Codes,
keine Namen. Weitergeben nur die Datei der betroffenen Version, nie die Datenbank oder Ordner aus
`daten/sicherungen`. Vorher durchsehen; kommt doch ein Pfad mit dem Benutzernamen des Rechners vor (etwa
`C:\Users\<name>\...` oder `/home/<name>/...`), diesen Teil ersetzen.

### Passwort ändern

Programm beenden, dann den Launcher mit der mitgelieferten Java-Laufzeit aufrufen. Er fragt das bisherige und
zweimal das neue Passwort ab (mindestens 12 Zeichen); im Fenster steht beim Tippen, ob die Länge passt und die
Wiederholung übereinstimmt, und **Passwort anzeigen** zeigt das Getippte. Ältere Sicherungen bleiben mit dem alten
Passwort verschlüsselt.

```
Windows (Setup):   "%LOCALAPPDATA%\Dispofold\runtime\bin\java.exe" -jar "%LOCALAPPDATA%\Dispofold\app\dispofold-launcher.jar" --change-password --program-dir "%LOCALAPPDATA%\Dispofold"
Windows (ZIP):     <Ordner>\runtime\bin\java.exe -jar <Ordner>\app\dispofold-launcher.jar --change-password --program-dir <Ordner>
Linux:             /usr/lib/Dispofold/runtime/bin/java -jar /usr/lib/Dispofold/app/dispofold-launcher.jar --change-password
macOS:             /Applications/Dispofold.app/Contents/Resources/runtime/bin/java -jar /Applications/Dispofold.app/Contents/Resources/app/dispofold-launcher.jar --change-password
```

`--program-dir` ist beim ZIP nötig, damit der Launcher den portablen Datenordner findet. Wurde das Setup in
einen anderen Ordner installiert, die Pfade entsprechend anpassen. Ohne Bildschirm nimmt er
die Passwörter aus den Umgebungsvariablen `DISPOFOLD_PASSWORD` (bisher) und `DISPOFOLD_NEW_PASSWORD` (neu).

### Unsignierte Programme

Setup, ZIP und dmg sind nicht mit einem Code-Signing-Zertifikat signiert. Die Betriebssysteme warnen deshalb beim
ersten Start. Das Programm im dmg trägt nur eine Signatur ohne Zertifikat (ad hoc) über das ganze Programm, die macOS
auf Macs mit Apple Silicon verlangt; bei Apple beglaubigt (notarisiert) ist es nicht, dafür bräuchte das Projekt ein
Apple-Konto. Den dmg bis einschließlich 0.58.0 fehlte diese Signatur. Die Echtheit lässt sich mit den SHA-256-Prüfsummen aus dem Release prüfen. Die Update-Pakete sind
davon unabhängig mit einem eigenen Schlüssel signiert und werden immer geprüft.

Eine Signatur der Windows-Dateien über die SignPath Foundation gibt es derzeit nicht: Die Foundation hat den
ersten Antrag im November 2026 abgelehnt, weil das Projekt noch jung und wenig bekannt ist. Ein neuer Antrag ist
geplant, sobald das Projekt bekannter ist (siehe [Code signing policy](code-signing-policy.md)). Bis dahin die
Prüfsummen vergleichen: unter Windows `Get-FileHash -Algorithm SHA256 .\Dispofold-<version>-windows-setup.exe`
mit der Zeile in `dispofold-<version>-windows-SHA256SUMS.txt`, unter Linux und macOS
`sha256sum -c --ignore-missing dispofold-<version>-windows-SHA256SUMS.txt` im Download-Ordner. Sobald eine
Signatur gilt, steht das in den Notizen des Release, und
signiert sind dann das Setup und `Dispofold\dispofold.exe` im ZIP. Das vom Setup installierte `dispofold.exe` und
das Deinstallationsprogramm bleiben unsigniert. Die Programme und DLLs der Java-Laufzeit in `runtime\bin`
(`java.exe`, `javaw.exe` und andere) tragen die Signatur ihrer Hersteller, der Eclipse Foundation oder von
Microsoft; bis Version 0.51 fehlte sie bei den acht `.exe`-Dateien dort, weil der Build sie abschnitt. Prüfen lässt sich die Signatur so:

- **Explorer:** rechte Maustaste auf die Datei, **Eigenschaften**, Registerkarte **Digitale Signaturen**. Dort
  steht „SignPath Foundation“; **Details** zeigt, ob die Signatur gültig ist. Fehlt die Registerkarte, ist die
  Datei nicht signiert.
- **PowerShell:** `Get-AuthenticodeSignature .\Dispofold-<version>-windows-setup.exe | Format-List`. Erwartet:
  `Status` ist `Valid`, `SignerCertificate` nennt im Subject die SignPath Foundation. Für das ZIP erst entpacken
  und dann `Get-AuthenticodeSignature .\Dispofold\dispofold.exe` prüfen.
- Mit gültiger Signatur kann die IT das Setup und das Programm aus dem ZIP auch über eine Herausgeberregel
  (Zertifikat der SignPath Foundation, Produktname „Dispofold“) freigeben. Für das vom Setup installierte
  Programm bleibt es bei den Regeln unten.

Für Benutzerinnen und Benutzer:

- **Windows-Setup (SmartScreen):** „Der Computer wurde durch Windows geschützt“. Auf **Weitere Informationen**
  klicken, dann **Trotzdem ausführen**.
- **Windows-ZIP:** Vor dem Entpacken mit der rechten Maustaste auf die ZIP-Datei, **Eigenschaften**, unten
  **Zulassen** anhaken, **OK**. Erst dann entpacken. Sonst warnt Windows bei jeder Datei.
- **Kopie von einer Netzwerkfreigabe:** Wer Setup oder ZIP von einer Freigabe im eigenen Netz kopiert statt aus
  dem Browser herunterlädt, sieht in der Regel keine Warnung, weil die Datei keine Herkunftsmarke aus dem
  Internet trägt.
- **macOS (Gatekeeper):** Weil Dispofold nicht bei Apple beglaubigt ist, meldet macOS beim ersten Start, dass es
  den Entwickler oder das Programm nicht prüfen kann (der Wortlaut hängt von der macOS-Version ab). Vorher
  Dispofold nach „Programme“ ziehen (siehe macOS). Bis macOS 14: im Finder mit gedrückter Ctrl-Taste auf Dispofold
  klicken, **Öffnen** wählen und bestätigen. Ab macOS 15 gibt es diesen Weg nicht mehr, dort und immer wenn macOS
  ihn nicht anbietet: einmal starten, die Meldung mit **Fertig** schließen, dann **Systemeinstellungen**,
  **Datenschutz & Sicherheit**, unten **Dennoch öffnen** und mit dem Passwort des Macs bestätigen.
- **macOS, Dispofold sei „beschädigt“:** Diese Meldung ohne Weg zum Öffnen zeigt macOS bei einem heruntergeladenen
  Programm, dessen Signatur fehlt oder nicht über das ganze Programm reicht, so bei den dmg bis einschließlich
  0.58.0. Kaputt ist die Datei nicht, wenn die Prüfsumme stimmt: im Download-Ordner
  `shasum -a 256 -c dispofold-<version>-macos-SHA256SUMS.txt`. Dann Dispofold nach „Programme“ ziehen und einmal im
  Terminal `xattr -dr com.apple.quarantine /Applications/Dispofold.app` ausführen. Der Befehl nimmt die Marke
  „aus dem Internet geladen“ weg; danach startet Dispofold ohne diese Prüfung.
- **Linux:** keine Warnung.

Die Prüfsummen der übrigen Dateien stehen in `dispofold-<version>-linux-SHA256SUMS.txt`,
`dispofold-<version>-linux-arm64-SHA256SUMS.txt`, `dispofold-<version>-macos-SHA256SUMS.txt` und (Server)
`dispofold-<version>-SHA256SUMS.txt`, die der AppImage-Dateien in `dispofold-<version>-appimage-SHA256SUMS.txt`;
geprüft wird genauso. Die signierten `.rpm` (beide Architekturen) stehen
seit 0.58.0 (seit es die [Paketquellen](#linux-deb-und-rpm) gibt) in `dispofold-<version>-rpm-SHA256SUMS.txt`, die
apt-Dateien der Quelle in `dispofold-<version>-apt-SHA256SUMS.txt`.

Für die IT (Freigabe per Richtlinie, zum Beispiel mit AppLocker oder App Control for Business):

- **Regel über den Dateihash:** Die SHA-256-Werte von Setup und ZIP stehen in
  `dispofold-<version>-windows-SHA256SUMS.txt` des Releases. Sie gelten für diese Dateien, nicht für die
  installierten Programmdateien (`dispofold.exe`, `runtime\bin\java.exe`, `runtime\bin\javaw.exe`). Für deren
  Hashes das Setup einmal auf einem Testrechner installieren und die Hashes dort bilden
  (`Get-FileHash -Algorithm SHA256`). Hash-Regeln müssen mit jeder Version erneuert werden.
- **Regel über den Pfad:** einfacher und versionsunabhängig: den Programmordner freigeben, also den Ordner
  `Dispofold` unter `AppData\Local` im Benutzerprofil, oder einen festen Ordner für das ZIP. Wie der Pfad
  geschrieben wird (Variablen, Platzhalter), hängt vom Richtlinienwerkzeug ab. Der Pfad muss dann vor Schreibzugriffen anderer geschützt sein. Bei der
  Installation im Benutzerprofil kann der Benutzer selbst dort schreiben; das ist bei der Abwägung zu
  berücksichtigen.
- Neben `dispofold.exe` startet das Programm `runtime\bin\javaw.exe`. Beide brauchen die Freigabe.
