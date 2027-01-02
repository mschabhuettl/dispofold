# CI und Releases auf GitHub (für den Eigentümer)

GitHub Actions führt die Workflows in `.github/workflows/` aus:

- **CI** (`ci.yml`) bei jedem Push und Pull Request: Repository-Prüfung (Text und Bilder), Backend-Tests auf
  PostgreSQL und auf H2, Solver-Lauf mit 150 Personen, Demodaten- und Frontend-Tests, Tests des
  Programmfensters (`cargo test`), Linux-Pakete mit Selbsttest des installierten Programms, Prüfung der
  Browser-Oberfläche und Desktop-Ende-zu-Ende-Test (Update, Rollback, Passwortwechsel, mit einem
  Wegwerf-Schlüssel je Lauf), Start des ganzen Stacks mit Rauchtest (`compose`), danach die Oberfläche im Browser gegen
  einen ebenso gebauten, frischen Stack (`e2e`: planen, Monat abschließen, Sicherung wiederherstellen). Mit `WINDOWS_TEST` zusätzlich der Windows-Test (siehe unten).
  Dazu baut die CI die Dokumentations-Website (mit Zensical, `python tools/docs/build.py`, siehe `mkdocs.yml`); eine fehlende Seite,
  ein fehlender Anker oder ein fehlendes Bild lässt sie scheitern.
- **Release** (`release.yml`) bei einem Tag `v*`, siehe [Release](#release); von Hand als [Probelauf](#probelauf).

Die Workflows enthalten keine Adressen. Was je Installation verschieden ist, kommt aus den Einstellungen des
Repositorys (siehe unten).

## Repository-Einstellungen

Auf GitHub unter **Settings**, **Secrets and variables**, **Actions**:

1. Variable `REGISTRY` = `ghcr.io/mschabhuettl`: Ziel für den Push der Images. Ohne die Variable werden keine
   Images gepusht; das Archiv im Release gibt es trotzdem.
2. Secret `UPDATE_SIGNING_KEY`: der private Ed25519-Schlüssel für die Update-Pakete (Inhalt der
   Schlüsseldatei, eine Zeile Base64 von PKCS#8). Ohne ihn schlägt das Release fehl. Nur ein Schritt des Jobs
   `update-sign` bekommt ihn, der keinen Baucode ausführt: Er signiert die `bundle.json` aus `desktop-linux`
   (geprüft gegen deren SHA-256) mit openssl (`scripts/release/sign-update.sh`) und prüft die Signatur gegen den
   öffentlichen Schlüssel aus `backend/pom.xml`. `update-bundle` setzt das Update-Paket ohne Schlüssel daraus
   zusammen (`SignTool assemble`, das Programm muss genau diese `bundle.json` ergeben) und prüft es gegen den im
   Programm eingebauten öffentlichen Schlüssel. `linux-upload` prüft es danach ohne Code des Programms
   (`scripts/release/check-update-zip.py`: `bundle.json` und Signatur bytegleich mit denen aus `update-sign`, die
   Signatur mit openssl gegen den öffentlichen Schlüssel, genau die Dateien der `bundle.json` mit ihrer SHA-256) und
   lädt es erst dann hoch. Die CI braucht ihn nie. Den
   privaten Schlüssel zusätzlich sicher außerhalb von GitHub aufbewahren.
3. Variable `WINDOWS_TEST` = `true`: Die CI installiert das unter Linux gebaute Setup auf einem Windows-Runner
   (`windows-latest`) und startet den Selbsttest.
4. Optional die Variable `MACOS_RUNNER` mit dem Label eines anderen macOS-Runners; ohne sie baut das Release das
   dmg auf dem gehosteten Runner `macos-15` (Apple Silicon), der für öffentliche Repositorys kostenlos ist.
5. Einmalig unter **Settings**, **Pages** die **Source** auf **GitHub Actions** stellen. Ohne diese Einstellung
   scheitert der letzte Schritt des Releases (Dokumentations-Website), das Release selbst ist dann schon
   veröffentlicht.
   Dazu unter **Settings**, **Environments**, `github-pages` bei **Deployment branches and tags** die Tags
   `v*` erlauben; sonst lehnt GitHub das Deployment eines Tags ab. Beides ist für dieses Repository eingestellt.
6. Optional die Einstellungen für die Windows-Signatur, siehe
   [Windows-Signatur mit SignPath](#windows-signatur-mit-signpath). Ohne die Variable
   `SIGNPATH_ORGANIZATION_ID` bleiben die Windows-Dateien unsigniert und der Workflow läuft wie bisher.
7. Für das eigene Flatpak-Repository (siehe [Flatpak-Repository](#flatpak-repository)) das Secret
   `FLATPAK_GPG_KEY`: der private GPG-Signaturschlüssel ohne Passphrase, ASCII-armored. Dazu gehört der
   öffentliche Schlüssel als Datei `flatpak/dispofold.gpg` im Repository. Ohne beides läuft das Release wie bisher.

8. Für das MSIX-Paket für den Microsoft Store (siehe [Microsoft Store (MSIX)](#microsoft-store-msix)) die
   Secrets `MS_PACKAGE_IDENTITY_NAME`, `MS_PUBLISHER_ID` (`CN=...`) und `MS_PUBLISHER_DISPLAY_NAME`: die
   Paketidentität aus Partner Center (**Produktidentität**). Ohne sie überspringt das Release den Job
   `desktop-msix`. Die Variable `MSIX_VARIANT` (`V` oder `U`, ohne sie `V`) wählt die Variante des Pakets.
9. Für Docker Hub die Variablen `DOCKERHUB_NAMESPACE` (das Konto auf Docker Hub) und `DOCKERHUB_USERNAME` und das
   Secret `DOCKERHUB_TOKEN` (Zugriffstoken mit Lesen, Schreiben und Löschen; Löschen braucht die API für die
   Beschreibung der Repositories). Das Release kopiert die Images aus `REGISTRY` nach
   `docker.io/<namespace>/dispofold-backend` und `-frontend`; der erste Push legt diese Repositories an, wenn es sie
   noch nicht gibt (Sichtbarkeit nach der Einstellung des Kontos, gebraucht wird öffentlich; der Job `dockerhub`
   prüft das). Ohne die Variable läuft das Release ohne Docker Hub.

   Seit 0.59.0 läuft der Weg (Jobs `dockerhub*` grün, Images unter `docker.io/mschabhuettl` ohne Anmeldung
   ladbar), und die Doku nennt ihn: `docs/betrieb.md` (Zeile „Server (Docker)“, Variable `REGISTRY`, „Erstinstallation
   aus der Registry“), `.env.example` und README. Der Text auf Docker Hub folgt beim nächsten Release, das `latest`
   setzt.
10. Für den Snap Store (siehe [Snap](#snap)) die Variable `SNAP_PUBLISH` = `edge` oder `candidate` und das Secret
    `SNAPCRAFT_STORE_CREDENTIALS`. Ohne die Variable lädt das Release nichts in den Store; die Snap-Dateien hängen
    trotzdem am Release.

11. Für die Paketquellen für deb und rpm (siehe [Paketquellen](#paketquellen)) das Secret `PACKAGES_GPG_KEY`: der
    private GPG-Signaturschlüssel ohne Passphrase, ASCII-armored. Dazu gehört der öffentliche Schlüssel als Datei
    `packaging/repo/dispofold-packages.asc` im Repository. Ohne die Datei läuft das Release ohne Paketquellen.

`RELEASE_TOKEN` und `API_URL` braucht es auf GitHub nicht: Das automatische Job-Token darf Releases anlegen und
Images nach `ghcr.io` pushen, und die Uploads gehen an die Standardadresse der API. Neue Pakete in `ghcr.io` sind
zunächst privat; die Sichtbarkeit stellt man unter **Packages** des Kontos ein.

### Umgebung `release` (Klickliste für den Eigentümer)

Die Jobs, die Schlüssel und Zugangsdaten brauchen, nennen die Umgebung `release`: `update-sign`, `package-repo`,
`desktop-windows` (SignPath), `flatpak-remote`, `dockerhub`, `dockerhub-promote` und `snap-store`. Ein Lauf von Hand
(Probelauf) nennt keine Umgebung (`github.event_name != 'workflow_dispatch' && 'release' || ''`; ein leerer Name heißt
keine Umgebung, gezeigt auf einem Wegwerf-Zweig: der Job lief, es entstand keine Umgebung) und braucht keine Secrets.
Bis die Umgebung eingerichtet ist, läuft alles wie bisher: Secrets des Repositorys sind auch in einem Job mit
Umgebung lesbar, und GitHub legt eine fehlende Umgebung beim ersten Tag-Lauf ohne Schutzregeln an. Was nur der
Eigentümer in der Oberfläche einstellen kann, in dieser Reihenfolge:

1. **Settings**, **Environments**, `release` öffnen (nach dem ersten Tag-Lauf mit dieser Änderung gibt es sie; sonst
   **New environment**, Name `release`).
2. Bei **Deployment branches and tags** **Selected branches and tags** wählen, **Add deployment branch or tag rule**,
   als Typ **Tag** und das Muster `v*`. Keine Regel für Zweige: Ein Workflow auf einem Zweig (oder `main`) bekommt dann
   die Secrets der Umgebung nicht. Keine **Required reviewers** (das Release läuft ohne Aufsicht).
3. Unter **Environment secrets** Kopien dieser Secrets anlegen (die Werte aus der Offline-Sicherung, GitHub zeigt
   Secrets nicht wieder an): `UPDATE_SIGNING_KEY`, `PACKAGES_GPG_KEY`, `FLATPAK_GPG_KEY`, `DOCKERHUB_TOKEN`,
   `SNAPCRAFT_STORE_CREDENTIALS` und, solange SignPath benutzt wird, `SIGNPATH_API_TOKEN`.
4. Das nächste Release (ein Tag `v*`) laufen lassen und prüfen, dass `update-sign`, `package-repo`, `flatpak-remote`,
   `dockerhub`, `snap-store` und `desktop-windows` grün sind (die Secrets der Umgebung haben Vorrang vor denen des
   Repositorys gleichen Namens). Erst danach unter **Settings**, **Secrets and variables**, **Actions** die Kopien im
   Repository dieser sechs löschen.
5. Als Secrets des Repositorys bleiben `RELEASE_TOKEN` und `MS_PACKAGE_IDENTITY_NAME`, `MS_PUBLISHER_ID`,
   `MS_PUBLISHER_DISPLAY_NAME` (Paketidentität, kein Schlüssel).

Nach dem Löschen der Kopien gilt: Ein Lauf auf `main` oder einem Zweig kommt an keinen dieser Schlüssel, der
Probelauf signiert mit Wegwerf-Schlüsseln, und die Prüfung, ob der Snap Store eingerichtet ist, steht im Job
`snap-store` (ohne das Secret eine Warnung und kein Upload, wie bisher).

Gitea hält nur eine Kopie des Codes (`main` und Tags per Push) und führt keine Workflows aus.

## Windows- und macOS-Pakete

- **Windows:** braucht keinen eigenen Runner. Setup und portables ZIP entstehen auf dem Linux-Runner
  (Cross-Build mit `cargo-xwin`; dabei lädt es das Windows-SDK von Microsoft, etwa 1 GB).
  Ins Setup kommt Microsofts WebView2-Bootstrapper (etwa 2 MB, von `go.microsoft.com`): `package.sh` prüft vor dem
  Bau mit `osslsigncode` seine Authenticode-Signatur gegen Microsofts Stammzertifikate (aus Microsofts PKI, per
  SHA-256 festgehalten, mit Sperrlisten) und bricht bei einer anderen Datei ab.
- **macOS:** nur auf Apple-Hardware (Lizenzbedingung von Apple). Die gehosteten Runner von GitHub genügen
  (`macos-15`, Apple Silicon). Ein dmg für Intel-Macs bräuchte einen zweiten Job auf `macos-15-intel` mit der
  Intel-JDK (in `build-runtime.sh` schon hinterlegt) und ein eigenes dmg; das gibt es derzeit nicht.
- **Linux arm64:** auf dem gehosteten Runner `ubuntu-24.04-arm` (deb, rpm, mit der aarch64-Laufzeit).
- **Prüflauf, Pflicht vor jedem Release:** **Actions**, **ARM packages and images** (`desktop-packages.yml`), **Run
  workflow** auf dem Stand, der das Tag bekommt; er muss grün sein. Die CI baut und startet das Programm für macOS
  nicht. Ein grüner [Probelauf](#probelauf) desselben Stands enthält die Jobs `macos` und `linux-arm64` mit dem
  Selbsttest (als `desktop-arm`) und ersetzt den Prüflauf dafür, nicht für die Image-Jobs `images-arm64` und
  `release-images`. Auch der Tag-Lauf führt den Selbsttest aus, und ohne ihn bleibt das Release ein Entwurf; das Tag
  und die Images unter `<version>` gibt es dann aber schon. Der Prüflauf baut dmg und arm64-Pakete,
  installiert sie, startet jeweils den Selbsttest des Programms (Fenster, Laufzeit, Backend: Demodaten, Planen,
  Export) und legt Ergebnis und Bildschirmfotos als Artefakte ab; dazu den Docker-Stack nativ auf arm64 mit dem
  Smoke-Test und die Image-Schritte des Releases für beide Plattformen, dazu die Schritte für die Registry
  (Push, Kopie nach Docker Hub, Test der gepushten Images, dann `latest` und `<major>.<minor>`) gegen zwei
  Registries auf dem Runner. Veröffentlicht nichts.

## Microsoft Store (MSIX)

Das MSIX-Paket (x64) entsteht aus dem portablen ZIP derselben Version auf einem Windows-Runner
(`scripts/desktop/msix.ps1`, Manifest-Vorlage `desktop-shell/windows/AppxManifest.xml`, Logos aus
`branding/build-icons.py` unter `branding/msix/`):

- **Paketidentität** (Name, Herausgeber, Anzeigename des Herausgebers) kommt beim Bauen aus der Umgebung
  (`scripts/desktop/msix-manifest.py`), im Release aus den Secrets oben; im Repository steht sie nicht.
- **Version:** Der Store lehnt eine erste Stelle 0 ab und verwendet die vierte selbst. Aus `x.y.z` wird daher
  `(x+1).y.z.0`, aus 0.57.0 also 1.57.0.0 und aus einem späteren 1.0.0 dann 2.0.0.0, immer höher als das Paket davor.
  Das ist nur die Paketversion für den Store; das Programm selbst zeigt weiter seine Version x.y.z.
- **Programmordner** wie im ZIP, ohne `PORTABLE` und mit der Datei `PACKAGE_MANAGER` (erste Zeile leer): Das
  Programm aktualisiert sich nicht selbst, die Updates kommen über den Store (siehe `docs/desktop.md`).
- **Datenordner, Variante V (Store-Paket, Variable `MSIX_VARIANT` = `V`):** Die Schreib-Virtualisierung des
  Dateisystems bleibt an, das Paket braucht keine eingeschränkte Fähigkeit außer `runFullTrust`. Nur wenn es auf dem
  Rechner noch keinen Ordner `%LOCALAPPDATA%\Dispofold` eines Setups gibt, liegen die Daten in der privaten Kopie des
  Pakets (`%LOCALAPPDATA%\Packages\<Paketfamilie>\LocalCache\Local\Dispofold`) und gehen beim Entfernen des Pakets
  ohne Rückfrage mit; sonst arbeitet V mit den Daten in diesem Ordner weiter, und sie bleiben (gemessen). Ein
  MSIX-Paket führt beim Entfernen keinen Code aus. Ohne Gegenmittel startet das
  Backend dort nicht: Java weckt seinen Selektor über einen Unix-Socket im Temp-Ordner; der Bind gelingt, die
  Verbindung im virtualisierten AppData scheitert („Unable to establish loopback connection“, belegt im
  #39-Experiment, Lauf 49129524867; mit dem Socket-Ordner außerhalb von AppData lief derselbe Selbsttest durch, Lauf
  49130753810). V trägt deshalb in `runtime\conf\net.properties` einen ungültigen Socket-Ordner ein
  (`jdk.net.unixdomain.tmpdir`); dann scheitert schon der Bind, und Java nimmt eine Loopback-Verbindung über TCP. Ein
  fester Ordner ginge auch, lässt sich dort aber nicht je Benutzer angeben (keine Variablen), und im Ordner des Pakets
  wäre der Socket-Pfad mit dem echten Paketnamen länger als die erlaubten 107 Zeichen.
- **Variante U** (`msix.ps1 -Variant U`, Standard des Skripts): Die Schreib-Virtualisierung ist aus
  (`desktop6:FileSystemWriteVirtualization`, eingeschränkte Fähigkeit `unvirtualizedResources`). Die Daten liegen wie
  beim Setup im echten `%LOCALAPPDATA%\Dispofold` und bleiben beim Entfernen des Pakets. Microsoft beschreibt diese
  Fähigkeit als derzeit nur für bestimmte Spiele von Microsoft und seinen Partnern gedacht; eine Ablehnung bei der
  Zertifizierung ist wahrscheinlich. Ein Wechsel zwischen U und V nach der Veröffentlichung ist kein reiner
  Bau-Schalter: Ohne vorhandenen Ordner eines Setups lägen die Daten bestehender Nutzer am jeweils anderen Ort.
- **Fähigkeiten:** `runFullTrust` (Desktop-Programm mit eigenem Backend auf `127.0.0.1`), in U dazu
  `unvirtualizedResources`.
- **Neben dem Setup:** Für Windows sind Setup-Programm und Store-Paket dieselbe Anwendung. Ist eines offen, holt ein
  Start des anderen nur dessen Fenster nach vorn, auch in V mit eigenem Datenordner; wer mit dem Store-Paket arbeiten
  will, schließt vorher das Programm des Setups. Gleichzeitig laufen sie nur ohne diese Regel (Selbsttest), dann mit
  eigenem Port und eigener Sperre je Datenordner.
- **Aufruf:** Der Ausführungsalias `dispofold` startet das Programm aus dem Paket mit Optionen (etwa `--data`).
- **WebView2:** Das Setup installiert die WebView2-Laufzeit bei Bedarf nach, das MSIX-Paket kann das nicht (eine
  Paketabhängigkeit darauf gibt es nur bei Verteilung über App Installer). Windows 11 bringt sie mit, Windows 10 in
  aller Regel über Windows Update. Fehlt sie, zeigt das Programmfenster vor dem Start des Launchers eine deutsche
  Meldung mit der Download-Adresse und beendet sich (`desktop-shell/src/main.rs`, `webview_missing`).

Die CI (`msix-test`, mit `WINDOWS_TEST`) baut das Paket in den Varianten U und V mit einer Test-Identität (Name in
der größten erlaubten Länge), signiert eine Kopie mit einem
Wegwerf-Zertifikat, installiert sie, startet das Programm normal und mit dem Selbsttest über den Alias und entfernt
es wieder. Sie prüft dabei: Daten dort, wo die Variante sie hinlegt, und nicht am anderen Ort, keine Datei im
Programmordner geschrieben, keine Update-Frage, in `versionen\` nur `state.json`, die Programmversion unverändert,
neben dem installierten Setup: in beiden Reihenfolgen läuft nur das zuerst geöffnete Programm, und beide Selbsttests
gleichzeitig enden erfolgreich (Bildschirmfotos als Artefakt `msix-parallel-<Variante>`); nach dem Entfernen die
Daten in U noch da und in V weg. Danach prüft das Windows App Certification Kit des Runners das Paket (die lokale Vorprüfung des
Stores; der Bericht liegt als Artefakt `msix-wack-report-<Variante>` bei). Wie der Windows-Test gehört `msix-test` zur
CI, die auch vor jedem Release läuft; nur das Certification Kit hält dort ein Release nicht auf: Im Lauf eines
Release-Tags ist sein Schritt bei einem Fehlschlag nur markiert, auf Branches schlägt er fehl, auch wenn das Kit auf dem
Runner fehlt.

Das Release (Job `desktop-msix`, Workflow `msix.yml`) baut das Paket mit der Identität aus den Secrets, unsigniert
(der Store signiert es), und legt es als Artefakt des Laufs ab (`Dispofold-<version>-windows-x64-msix`). Es hängt
nicht am Release und hält die Veröffentlichung nicht auf. Hochladen und Einreichen in Partner Center macht der
Eigentümer, binnen 30 Tagen: dann löscht GitHub das Artefakt. Danach baut **Actions**, **MSIX package**, **Run
workflow** mit der Version das Paket neu aus dem portablen ZIP des veröffentlichten Release (Skripte und Logos vom
gewählten Branch); Release und Signatur bleiben unberührt.

## Release

Eine Version entsteht nur aus einem Tag der Form `vMAJOR.MINOR.PATCH` (zum Beispiel `v1.0.0`, ohne Zusätze wie
`-rc1`). Andere Tags `v*` lassen den Release-Workflow im ersten Schritt scheitern.

```bash
git tag -a v1.0.0 -m "Version 1.0.0"
git push origin v1.0.0   # GitHub; danach dasselbe Tag auch zur Kopie auf Gitea pushen
```

Vorher die Version in `CHANGELOG.md` als Abschnitt `## MAJOR.MINOR.PATCH (Datum)` beschreiben und mit
`scripts/release/set-version.sh vMAJOR.MINOR.PATCH` in alle Builds schreiben, dann mit `flatpak/releases.py --write`
in die Liste der Releases der Metainfo-Datei des Flatpaks (alles committen). Der Abschnitt wird der Text des
Releases. In `highlights.json` steht für die Version, was sie für die Planung ändert: einige kurze Punkte in einfachen
Worten, auf Deutsch (`de`) und Englisch (`en`); das Programm zeigt sie nach dem Update. Ohne diesen Eintrag scheitert
`scripts/check-repo.sh` und damit die CI, ein Eintrag für eine spätere Version darf schon dastehen. Ein Tag auf einem anderen Zweig als `main` (Patch einer älteren Minor): Der Zweig muss die Release-Skripte
mit den Paketquellen enthalten, sonst sind apt- und rpm-Quelle danach für alle weg (siehe
[Paketquellen](#paketquellen), „Patch-Release von einem Zweig“).

`snap-store` lässt sich ohne Tag nicht ausprobieren (`desktop-snap` mit den debs des Laufs und `snap-upload` zeigt der
[Probelauf](#probelauf)). Mit 0.59.0 ist er das erste Mal durchgelaufen (siehe [Snap](#snap)).

Der Release-Workflow macht dann:

1. **Versionsprüfung** des Tags und **die ganze CI** (`ci.yml`). Erst wenn beides grün ist, geht es weiter;
   vorher wird nichts veröffentlicht.
2. Das Release wird als **Entwurf** angelegt; niemand außer den Berechtigten sieht es.
3. Danach parallel, jeweils mit der Version aus dem Tag in allen Builds (`scripts/release/set-version.sh`):
   - **Images:** baut `backend` und `frontend` für amd64 und für arm64 (die Anwendung auf dem Runner, nur die
     letzte Stufe für arm64 unter QEMU), hängt die Archive `dispofold-<version>-images.tar.gz` (amd64) und
     `dispofold-<version>-images-arm64.tar.gz` (jeweils mit dem PostgreSQL-Image der Plattform), die
     SHA-256-Datei, `docker-compose.yml` und `env.example` an das Release und pusht die Images in die Registry,
     wenn `REGISTRY` gesetzt ist: je Plattform als `<version>-amd64` und `<version>-arm64`, dazu `<version>` für
     beide. Danach prüft **images-check** die gepushten Images so, wie ein Betreiber sie bekommt: ohne Anmeldung
     gezogen, nativ auf amd64 und auf arm64, mit `docker-compose.yml` gestartet und mit dem Rauchtest geprüft, und
     zwar genau die Images, die `images` gepusht hat (ihre Digests gehen an alle folgenden Image-Jobs). Erst
     dann, und erst wenn auch alle anderen Teile des Releases (Linux, Windows, macOS und arm64, Flatpak) erfolgreich
     waren, setzt **promote-images** `latest`, `latest-amd64`, `latest-arm64` und `<major>.<minor>`, und zwar nur,
     wenn die Version die höchste ist bzw. der höchste Patch ihrer Minor (`scripts/release/image-tags.sh`): Ein
     Patch einer älteren Minor verschiebt `latest` nicht. Die Tags zeigen auf die geprüften Digests, Tag für Tag
     für beide Images, `latest` zuletzt. Beide Jobs braucht die Veröffentlichung.
   - **Docker Hub** (nur mit `DOCKERHUB_NAMESPACE`, Jobs `dockerhub`, `dockerhub-arm64`, `dockerhub-promote`,
     nach `promote-images`): kopiert `<version>` unverändert aus `REGISTRY` (gleiche Digests), prüft, dass beide
     Repositories öffentlich sind, testet die Images wie oben auf amd64 (mit Vergleich der Digests) und arm64 und
     setzt dann dieselben Tags und, nur wenn die Version `latest` bekommt, die Beschreibung der Repositories
     (Auszug aus `docs/betrieb.md`, `scripts/release/hub-readme.py`). Docker Hub hält das Release nie auf: Die Veröffentlichung wartet nicht auf
     diese Jobs, und ein Fehler bleibt eine Warnung im Protokoll des Laufs. Danach den Job neu starten; ein
     privates Repository vorher auf Docker Hub öffentlich stellen.
     **Geändert gegenüber Version 0.57.0:** Bis dahin setzte der Job `images` `latest` gleich beim Push, vor
     jedem Test. Jetzt bleibt `latest` stehen, wenn etwas vor `promote-images` scheitert.
   - **Linux:** `.deb` und `.rpm`, dazu das signierte Update-Paket `dispofold-<version>-update.zip`. Das
     Update-Paket wird gleich danach gegen den eingebauten öffentlichen Schlüssel geprüft. Fehlt der Schlüssel
     oder scheitert die Prüfung, scheitert das Release. Sind die [Paketquellen](#paketquellen) an, geben die
     Bau-Jobs (auch der arm64-Job) die `.rpm` nicht selbst ins Release: Sie reichen sie als Artefakt an
     `package-repo` weiter und geben die SHA-256 von deb und rpm als Ausgabe des Jobs an; `package-repo` signiert
     die rpm und lädt sie mit einer eigenen Prüfsummendatei (`dispofold-<version>-rpm-SHA256SUMS.txt`) hoch. Ohne
     Paketquellen bleiben sie unsigniert in der Prüfsummendatei des Bau-Jobs.
     Dazu die Stücklisten (SBOM, CycloneDX JSON) `Dispofold-<version>-sbom-backend.cdx.json` (die Java-Bibliotheken,
     die das Programm unter Linux x86_64 mitbringt; die native Bibliothek von brotli4j ist je System eine andere) und `Dispofold-<version>-sbom-frontend.cdx.json` (die npm-Pakete der Oberfläche) und
     aus beiden `Dispofold-<version>-third-party-licenses.txt` mit Name, Version und Lizenz
     (`scripts/release/sbom.sh`; nennt ein Paket eine falsche Lizenz, steht die richtige dort in `CORRECTIONS`). Die Java-Laufzeit, die Rust-Crates, Schriften, Icons und Basis-Images stehen nur in
     `THIRD_PARTY.md`. Die Prüfsummen stehen in `dispofold-<version>-linux-SHA256SUMS.txt`.
   - **Paketquellen** (Jobs `package-repo`, `package-repo-check` und `package-repo-test`, nach Linux und arm64):
     siehe [Paketquellen](#paketquellen).
   - **Windows:** Setup und portables ZIP, auf dem Linux-Runner gebaut. Ist SignPath eingerichtet, werden sie
     vor den Prüfsummen signiert (siehe [Windows-Signatur mit SignPath](#windows-signatur-mit-signpath)).
   - **macOS und Linux arm64** (Workflow `desktop-packages.yml`): das dmg und die arm64-Pakete, jeweils
     installiert und mit dem Selbsttest des Programms geprüft, bevor sie hochgeladen werden. macOS verlangt eine
     Version, die nicht mit 0 beginnt; eine Version `0.y.z` wird dort als `1.y.z` verpackt, die Anwendung darin
     behält `0.y.z`.
   - **Snap** (Workflow `snap.yml`, Job `desktop-snap`): `dispofold_<version>_amd64.snap` und
     `dispofold_<version>_arm64.snap`, je Architektur auf einem eigenen Runner aus dem deb dieses Release gebaut,
     ohne Store installiert und mit dem Selbsttest gestartet. Hochgeladen werden sie vom Job `snap-upload`, der
     keinen Code des Baus ausführt (siehe [Snap](#snap)).
   - **Flatpak:** `dispofold-<version>-x86_64.flatpak` und `dispofold-<version>-aarch64.flatpak`. Gebaut hat sie
     schon die CI dieses Tags (Workflow `flatpak.yml`): je Architektur auf einem eigenen Runner aus den Quellen
     ohne Netz, mit `flatpak-builder-lint` geprüft, in eine leere Installation installiert und mit dem Selbsttest
     gestartet (siehe [Flatpak](flatpak.md)). Der Release-Job lädt diese Bundles hoch.
   - **AppImage** (Job `desktop-appimage`, Workflow `appimage.yml`): `Dispofold-<version>-linux-x86_64.AppImage`
     und `Dispofold-<version>-linux-aarch64.AppImage` mit `dispofold-<version>-appimage-SHA256SUMS.txt`, gebaut,
     geprüft und hochgeladen wie unter [AppImage](#appimage) beschrieben; kein Tor für das Release (Job
     `appimage-missing` warnt).

   Jeder dieser Teile lädt seine Dateien mit einer eigenen `*-SHA256SUMS.txt` hoch.
4. Erst wenn alle Teile erfolgreich waren, wird der Entwurf **veröffentlicht**. Scheitert ein
   Teil, bleibt es beim Entwurf. Ausnahme: Die Images liegen dann schon unter `<version>` in der Registry
   (Schritt 3), sind aber noch keinem veröffentlichten Release zugeordnet. `latest` und `<major>.<minor>` zeigen
   weiter auf die vorige Version: `promote-images` läuft erst, wenn alle Teile erfolgreich waren. Das veröffentlichte
   Release wird nur dann zum neuesten Release („Latest“), wenn sein Tag die höchste Version ist; ein Patch einer
   älteren Minor lässt „Latest“ (und damit die apt-Quelle) bei der neuesten Version. **Geändert gegenüber Version
   0.57.0:** Bis dahin wurde jedes veröffentlichte Release zum neuesten.
5. Nach dem Veröffentlichen baut der Job `pages` die Dokumentations-Website aus `docs/` und `README.md` dieses Tags
   und stellt sie auf GitHub Pages: <https://mschabhuettl.github.io/dispofold/>. Die Website zeigt immer die
   Dokumentation des neuesten Releases.
6. **AUR-Paket** (von Hand, nach dem Veröffentlichen): `tools/aur/update-pkgbuild.sh <version>` setzt in
   `packaging/aur/dispofold-bin/PKGBUILD` und `.SRCINFO` die Version, `pkgrel=1` und die SHA-256-Summen der beiden
   deb-Dateien aus den `SHA256SUMS`-Dateien des Release (auf Arch zusätzlich gegen `makepkg --printsrcinfo`
   geprüft). Beide Dateien committen und genau diese zwei in das AUR-Repository `dispofold-bin` pushen. Die
   Release-Pipeline macht das nicht selbst, weil sie dafür nach dem Release auf `main` und ins AUR pushen müsste.
7. **winget-Manifest** (fester Teil jedes Releases, von Hand, nach dem Veröffentlichen; das Paket `mschabhuettl.Dispofold`
   ist in `microsoft/winget-pkgs` angenommen): Unter `packaging/winget/manifests/` liegt das Manifest des Windows-Setups
   in der Drei-Dateien-Form dieses Repositorys. Für eine neue Version den Ordner umbenennen und in allen drei Dateien
   `PackageVersion`, in der Installer-Datei `InstallerUrl`, `InstallerSha256` (aus
   `dispofold-<version>-windows-SHA256SUMS.txt`, Großbuchstaben) und `ReleaseDate`, in der Sprachdatei die Links auf den
   Tag anpassen und committen. Der Workflow `winget.yml` prüft es beim Push: `winget validate`, die Prüfsumme gegen die
   Datei des Release, stille Installation (`/S`) und Deinstallation (`uninstall.exe /S`) als Standardbenutzer. Danach
   den Ordner der neuen Version in den Fork `mschabhuettl/winget-pkgs` unter
   `manifests/m/mschabhuettl/Dispofold/<version>/` legen, auf einem Zweig `mschabhuettl.Dispofold-<version>`
   pushen und einen Pull Request an `microsoft/winget-pkgs` öffnen (Titel: `New version: mschabhuettl.Dispofold version
   <version>`, Text sachlich: Paket, Version, Verweis auf das Release). Dessen Prüfungen (Validierung, Virenprüfung,
   Installationstest) abwarten und bei Rückfragen antworten; erst mit dem Zusammenführen ist die Version in winget.
8. **Chocolatey-Paket** (von Hand, nach dem Veröffentlichen): `tools/chocolatey/update.sh <version>` setzt in
   `packaging/chocolatey/dispofold.nuspec` die Version und die Links auf den Tag, in `tools/chocolateyInstall.ps1` und
   `tools/VERIFICATION.txt` Adresse und SHA-256 des Windows-Setups (aus `dispofold-<version>-windows-SHA256SUMS.txt`);
   dann committen. `tools/LICENSE.txt` ist eine Kopie von `LICENSE` (die CI vergleicht beide). `VERIFICATION.txt`
   und `LICENSE.txt` verlangt das Community-Repository nur für eingebettete Programmdateien; sie liegen trotzdem bei,
   damit die Moderation Bezugsquelle, Prüfsumme und Lizenz ohne Rückfrage findet. Das
   Paket enthält keine Programmdateien, es lädt das Setup des Release und installiert es still (`/S`) für das
   ausführende Konto. Läuft es erhöht unter einem anderen Konto als dem in der Sitzung angemeldeten (eigenes
   Administratorkonto), warnt es mit beiden Namen (`tools/account.ps1`; die CI prüft die Entscheidung). Danach schreibt es `PACKAGE_MANAGER` mit `choco upgrade dispofold` in den Programmordner: Das
   Programm aktualisiert sich nicht selbst (`docs/desktop.md`); der Uninstaller des Setups entfernt die Datei wieder.
   Der Workflow `chocolatey.yml` prüft es beim Push: `choco pack` für diese und die vorige Version (mit
   `update.sh` erzeugt), Installation der vorigen, `choco upgrade`, die Datei `PACKAGE_MANAGER` auch nach einem
   erneuten Lauf des Setups, Selbsttest des Programms, `choco uninstall` und was übrig bleibt. Hochgeladen
   (`choco push`) wird das Paket nicht automatisch: Das Einreichen macht die Betreuung des Releases von Hand. Seit
   0.58.0 ist das Paket eingereicht (Stand: in der Moderation); dazu ist sonst nichts zu tun.
   Die Community nimmt eine neuere Version erst an, wenn die erste Version eines neuen Pakets freigegeben ist: Der
   Server lehnt sie sonst mit 403 ab (ohne Text). Eine Korrektur während der Moderation geht als erneuter Push
   derselben Version. Das Paket hängt von `webview2-runtime` ab: Chocolatey installiert WebView2 vorher, wo
   sie fehlt, zum Beispiel auf Windows Server. Das stille Setup installiert sie seit 0.59 auch selbst (Exit-Code 3, wenn es
   das nicht kann; bis 0.58 brach es mit Exit-Code 2 ab); die CI prüft, dass die Abhängigkeit auch in dem Paket bleibt, das
   `update.sh` erzeugt.

### Probelauf

Vor einem Release, wenn sich am Release-Workflow oder an den Bauskripten etwas geändert hat: **nach** dem Commit,
der die neue Version schreibt (`set-version.sh`, CHANGELOG), und vor dem Tag, unter **Actions**, **Release**,
**Run workflow** auf `main`. Der Lauf nimmt die Version, die auf `main` steht (`backend/pom.xml`), und geht den Weg
des Release in einen Entwurf `probe-<Lauf-Nummer>`, den der Job `probe-cleanup` am Ende löscht, auch wenn etwas
scheitert. Aus einem anderen Zweig bricht er im ersten Job ab. Steht auf `main` noch eine schon veröffentlichte
Version, nimmt er den Weg einer schon getaggten Version und die Schritte, die das Tag nur im Checkout setzen, laufen
nicht. Bestanden ist er, wenn alle Jobs grün sind, `probe-cleanup` eingeschlossen.

Der Entwurf ist eine Vorabversion („pre-release“, wird also nie das neueste Release) mit dem Namen
„Probelauf <Nummer>: nicht veröffentlichen“ und einem Text, der das sagt. Nie veröffentlichen: Seine Dateien sind
mit Wegwerf-Schlüsseln signiert, die apt-Liste darin würde den Nutzern Pakete mit fremder Signatur anbieten.

Anders als ein Release: Nichts verlässt den Lauf. Kein Push in die Registry und zu Docker Hub (`REGISTRY` und
`DOCKERHUB_NAMESPACE` sind leer), kein Snap Store, kein Flatpak-Repository, keine Website, kein Veröffentlichen,
kein Tag, keine SignPath-Anfrage. `probe-cleanup` prüft am Ende, dass es kein Tag `probe-<Nummer>` gibt, dass das
Tag `v<version>` auf GitHub dasselbe ist wie beim Start und dass das neueste Release ein echtes `vX.Y.Z` bleibt.
Statt der Schlüssel für Updates und Paketquellen erzeugt der Lauf Wegwerf-Schlüssel (`desktop-linux` baut das
Programm mit dem öffentlichen Wegwerf-Schlüssel und gibt das Paar als Artefakt `probe-update-key` an `update-sign`,
`package-repo` signiert mit dem eigenen, und `package-repo-check` prüft mit dessen öffentlichem Teil). Die MSIX entsteht mit der Test-Identität der CI (`msix-test`), nicht mit der des Store.
Kein Schritt bekommt ein Secret außer dem Job-Token. Ist die Version noch nicht getaggt, setzt der Lauf das Tag
`v<version>` nur im Checkout von `promote-images`, `package-repo` und `package-repo-check`, damit er den Weg der
neuesten Version nimmt; gepusht wird es nie (die Checkouts haben keine Anmeldung). `package-sources-live.yml` läuft
nach einem Probelauf nicht.

Was er zeigt: alle Bau-, Test- und Upload-Jobs mit dem Entwurf, die Signatur des Update-Pakets in einem eigenen
Job und seinen Zusammenbau ohne Schlüssel, die Übergabe der SHA-256 der Pakete von
`desktop-linux` und aus `desktop-packages.yml` (Ausgabe eines Schritts, eines Jobs, des aufgerufenen Workflows) an
`package-repo`, die Snaps aus den debs des Laufs und `snap-upload`, die MSIX aus der portablen ZIP des Laufs. Was er
nicht zeigt: alles, was nach außen geht (siehe oben), `pages`, die echten Schlüssel (das Release-Token statt des
Job-Tokens, die Signatur mit SignPath, die Schritte, die nur mit `REGISTRY` laufen, `snap-channel` und
`snap-store`, die Prüfung des Tag-Namens im Job `version`). Die Pakete für arm64, macOS, Windows und das Flatpak
baut auch der Probelauf mit dem echten öffentlichen Update-Schlüssel, nur `desktop-linux` mit dem Wegwerf-Schlüssel.
Die CI des Laufs (`ci`) läuft wie bei einem Push auf `main`, also mit Teilen, die ein Tag überspringt (der Test des
Flatpak-Repositorys, die strenge WACK-Prüfung der MSIX); scheitert sie, bricht der Probelauf vor dem Entwurf ab.

Ein Tag-Lauf soll bleiben, wie er war. Der Modus steht nur in festen Formen, die bei einem Tag den alten Ausdruck
ergeben (`... && github.event_name != 'workflow_dispatch'` am Ende einer Bedingung, `$RELEASE_TAG` ist dort der
Tag). `scripts/release/check-probe-paths.py` prüft in der CI diese Formen, dass im Probelauf kein Secret und nichts
nach außen geht (auch in den aufgerufenen Workflows), die Jobs, die nie im Probelauf laufen dürfen, und zwei
eingecheckte Dateien: `scripts/release/probe-paths.txt` (welcher Job und Schritt nur im Tag-Lauf, nur im Probelauf
oder unabhängig vom Modus läuft) und `scripts/release/release-tag-path.txt` (der Tag-Pfad: `release.yml`,
`desktop-packages.yml`, `msix.yml` und `appimage.yml` ohne die Teile des Probelaufs, die festen Formen durch ihren Wert im Tag-Lauf
ersetzt). Jede Änderung am Workflow ändert eine der beiden; nach einer Änderung mit `--write` neu schreiben und den
Diff lesen, ein Diff an `release-tag-path.txt` ist eine Änderung des Release selbst. Das Skript prüft Formen und
macht Änderungen sichtbar, es beweist nicht, dass ein Tag-Lauf gleich bleibt: Das leistet nur das Lesen dieses
Diffs. In aufgerufenen Workflows ist `github.event_name` der des Aufrufers, also auch im Probelauf
`workflow_dispatch`; dort unterscheidet ein Lauf von Hand sich deshalb an den eigenen Eingaben.

Aufräumen: `probe-cleanup` (`scripts/release/probe-cleanup.sh`) löscht nur ein Release mit genau dem Tag
`probe-<Nummer>`, das ein Entwurf ist, zweimal geprüft und über seine Nummer. Danach löscht
`scripts/release/probe-artifacts.sh` alle Artefakte des Laufs (auch wenn der erste Schritt gescheitert ist), bis
auf die Diagnose der Selbsttests (Ergebnis, Log, Bildschirmfotos von macOS, Linux arm64 und Flatpak), und prüft,
dass nichts anderes übrig ist; das schließt die Diagnose der CI des Laufs ein. Beides ist gegen eine Attrappe der
API getestet (`test-probe-cleanup.sh`). Die Artefakte, die nur `release.yml` erzeugt und liest, heißen im
Probelauf `probe-...` und bleiben auch ohne Aufräumen höchstens 7 Tage (der Wegwerf-Schlüssel einen). Bleibt trotzdem etwas stehen, von Hand löschen: den
Entwurf unter **Releases**, die Artefakte auf der Seite des Laufs.

Dateien aus einem Probelauf sind mit Wegwerf-Schlüsseln signiert und nicht weiterzugeben. Solange der Lauf läuft,
kann jeder mit Zugriff auf das Repository seine Artefakte laden; sie tragen die echte Versionsnummer und das
Programm aus `desktop-linux` den öffentlichen Wegwerf-Schlüssel für Updates. Einen gescheiterten Probelauf nicht mit
„Re-run failed jobs“ wiederholen (Entwurf und Artefakte sind dann schon gelöscht), sondern neu starten.

### Ausfälle fremder Server

Antwortet ein fremder Server kurz nicht oder mit einem Fehler (Maven Central mit 429, GitHub Pages mit 503), soll das
keinen Lauf kosten. Die Befehle laufen darum über `scripts/ci/retry.sh` (Pausen in Sekunden als erstes Argument),
Maven über `scripts/ci/mvnw-retry.sh`, Images der Tests über `scripts/ci/pull-image.sh`. „Eigene“ heißt: Das Programm
wiederholt selbst, der Workflow fügt nichts hinzu; die Zahlen dazu sind die Vorgaben der Programme, nicht im Lauf
nachgemessen. „Blockiert“ nennt, was bei einem längeren Ausfall stehen bleibt.

| Quelle | Wo | Wiederholung | Blockiert |
| --- | --- | --- | --- |
| Maven Central | alle Maven-Aufrufe der CI, der Pakete und des Image-Builds | nach 60, 120, 240, 480 s, nur nach einem gescheiterten Download und nie nach Beginn der Tests | Tag, Probelauf |
| Maven Central | Quellenliste des Flatpaks (`flatpak/generate-sources.sh`) | nach 60, 180, im Release auch 300 s | Tag, Probelauf |
| Maven-Archiv des Wrappers | `scripts/fetch-maven.sh` | 5 Versuche, Pausen 30 bis 120 s, dazu ein Cache | Tag, Probelauf |
| Quellen des Flatpaks, Flathub | `flatpak/build.sh`, `flatpak/smoke-test.sh`, `flatpak.yml` | nach 30, 60, 120 s, die Quellen nach 60, 120, 240 s | Tag, Probelauf |
| Website (Flatpak-Repository) | `flatpak/publish-remote.sh` | Zusammenfassung: curl, 6-mal; Spiegeln nach 30, 60, 120, 240 s | nur die Seite (Job `flatpak-remote`), nicht das Release |
| Website (rpm-Quelle) | `scripts/release/mirror-rpm-source.sh` | curl, 3-mal | Tag, Probelauf |
| GitHub, API der Releases | `publish-release.sh`, `probe-cleanup.sh`, `probe-artifacts.sh` | curl, 6-mal; Entwurf anlegen und Uploads nach 15, 60, 180 s | Tag, Probelauf |
| GitHub, Dateien und Repositorys | `gh release`, `git clone` und der Bau des Windows-Setups (NSIS-Plugin) | nach 30, 60, 120 s | Tag, Probelauf |
| Artefakte, Caches, Checkout | Aktionen `actions/*` | nur eigene | Tag, Probelauf |
| Docker Hub, Images der Tests | `compose`, `e2e`, `backend`, Paketquellen, `flatpak-remote` | `pull-image.sh`: 3 Wege (Anmeldung, anonym, Spiegel) | Tag, Probelauf |
| Docker Hub, Basis-Images und Datenbank | `build-images.sh`, `save-images.sh` | nach 30, 60 s, die Datenbank auch nach 120 s | Tag, Probelauf |
| Registry der Images | `push-images.sh`, `check-registry-images.sh` | nach 30, 60, 120 s | Tag |
| `docker login`, Images von `setup-qemu` und `setup-buildx` | `images`, `promote-images` | keine | Tag, die Images auch den Probelauf |
| Alpine-Pakete | Smoke-Test der Images | einmal nach 60 s | Tag, Probelauf |
| npm | `npm ci` | eigene (2-mal) | Tag, Probelauf |
| Browser der Oberflächenprüfung | `playwright install` | nach 30, 60, 120 s | Tag, Probelauf |
| crates.io, rustup | Programmfenster | eigene (cargo 3-mal), der Installer von rustup mit curl 3-mal | Tag, Probelauf |
| Windows-SDK (`cargo-xwin`), WebView2, Zertifikate | Windows-Setup | eigene, curl 3-mal | Tag, Probelauf |
| PyPI | `pip install` | eigene (5-mal, kurze Pausen) | Tag, Probelauf |
| Ubuntu-Pakete | `apt-get` auf dem Runner | eigene, wie der Runner sie einstellt; `apt-sources.sh` entfernt vorher fremde Quellen | Tag, Probelauf |
| apt und dnf in Containern | `container-packages.sh` (rpm-Test, Flatpak-Test) | nach 120, 240 s | Tag, Probelauf |
| apt und dnf in Containern | Prüfung der Paketquellen (`check-release-sources.sh`, `test-package-repo.sh`) | nur eigene | Tag, Probelauf |
| Snap Store, AppImage, MSIX, Docker Hub (Veröffentlichung) | `snap-*`, `desktop-appimage`, `desktop-msix`, `dockerhub*` | Maven wie oben, sonst nichts ergänzt | nicht die Veröffentlichung |
| winget, Chocolatey, AUR, Microsoft Store | eigene Workflows oder von Hand | nicht untersucht | nichts |
| SignPath | `desktop-windows` | noch nicht eingerichtet, nicht untersucht | nach der Einrichtung den Tag |

Weist Maven Central die Adresse eines Runners länger als etwa 35 Minuten ab, hilft nur ein neuer Lauf auf einem anderen
Runner: beim Tag „Re-run failed jobs“, beim Probelauf ein neuer Start. Die Zeitgrenzen der Jobs mit Maven lassen
diese Pausen zu.

## AppImage

`.github/workflows/appimage.yml` baut das AppImage für x86_64 und aarch64 auf Ubuntu 22.04 (damit es ab glibc 2.35
läuft) mit `scripts/desktop/package.sh <version> appimage`. Der AppImage-Bauschritt der Tauri-CLI lädt seine
Werkzeuge sonst beim Bau herunter, teils als „continuous“. `scripts/desktop/appimage-tools.sh` holt sie vorher in
festen Versionen, prüft die SHA-256 und legt sie in den Werkzeugordner (`~/.cache/tauri`); stimmt eine Prüfsumme
nicht, bricht der Bau ab. Nach dem Bau prüft `appimage-tools.sh --check`, dass dort kein anderes Werkzeug liegt
(etwa weil eine neuere CLI ein anderes linuxdeploy erwartet und ungeprüft geladen hat).

| Werkzeug | Quelle | SHA-256 x86_64 / aarch64 |
|---|---|---|
| AppRun | `tauri-apps/binary-releases`, Release `apprun-old` | `f30140a43a0a59e46db21bdefdf749b9e9f2c6946e92afabbacf98b8ae73fb4f` / `072f17c0895a85c490282fe5395c5007e5fc75da727e553b3b8fb680feb11578` |
| linuxdeploy | `tauri-apps/binary-releases`, Release `linuxdeploy-07333c6` | `36a2d7e274d12e1050d0e9ecfe11d339ed54720b2bec464c286d53f8b07f5c62` / `556ab80baa98e600aa80f0dcedfb70bca0e1ce7e9f147fb345be3fcc3e91b2b1` |
| linuxdeploy-plugin-appimage | `linuxdeploy/linuxdeploy-plugin-appimage`, Release `1-alpha-20250213-1` | `992d502a248e14ab185448ddf6f6e7d25558cb84d4623c354c3af350c25fccb3` / `83c292149274965a865dcd44c135cfca8ba28c6b7de3eb628d4b8b5f248af17c` |
| AppImage-Laufzeit (type2-runtime) | `AppImage/type2-runtime`, Release `20251108` | `2fca8b443c92510f1483a883f60061ad09b46b978b2631c807cd873a47ec260d` / `00cbdfcf917cc6c0ff6d3347d59e0ca1f7f45a6df1a428a0d6d8a78664d87444` |

Die Plugin-Skripte für GTK und GStreamer sind in die Tauri-CLI eingebaut, deren npm-Paket fest in
`desktop-shell/package-lock.json` steht. Die Laufzeit ist der Teil des AppImage, der auf dem Rechner der Nutzer
läuft; `appimagetool` bekommt sie über `LDAI_RUNTIME_FILE`, statt die neueste zu laden, und
`scripts/desktop/check-appimage-runtime.py` prüft nach dem Bau, dass die Datei mit genau dieser Laufzeit beginnt
(abgesehen von den Abschnitten, die `appimagetool` füllt). `libjvm.so` ist für linuxdeploy ausgenommen, weil die
Java-Laufzeit sie selbst lädt.

Geprüft wird bei jedem Push, der diese Dateien ändert, und in jedem Release (dort ruft `release.yml` den Workflow
mit der Version des Tags auf):

- **Updater:** Zuerst entsteht ein AppImage mit einem Wegwerf-Schlüssel für Updates.
  `scripts/desktop/test-appimage-update.sh` entpackt es, macht den Programmordner wie ein Einhängen schreibgeschützt,
  startet daraus Launcher und Java-Laufzeit des AppImage direkt (nicht über AppRun und das Programmfenster, das ein
  Testtreiber spielt), lässt den eingebauten Updater ein mit diesem Schlüssel signiertes Update der nächsten Version
  aus einer Ordner-Quelle nach `~/.local/share/dispofold/versionen` holen und prüft, dass der nächste Start (von
  einem anderen Pfad, wie bei einem neuen Einhängen) die neue Version nimmt.
- **Release-Schlüssel:** Danach wird dasselbe noch einmal ohne den Wegwerf-Schlüssel gebaut. Ein Schritt
  prüft, dass Launcher und Anwendung darin den öffentlichen Update-Schlüssel aus `backend/pom.xml` tragen. Nur
  diese Datei geht in die Fenster-Tests und ins Release; der Updater-Test lief mit ihrem Zwilling, der sich nur im
  Schlüssel unterscheidet.
- **Ohne FUSE:** `scripts/desktop/test-appimage.sh` führt den Fenster-Selbsttest mit `APPIMAGE_EXTRACT_AND_RUN=1`
  aus, auf Ubuntu 24.04 (x86_64 und arm64, `libfuse2` entfernt) und in Containern von Debian 12, Ubuntu 22.04,
  Fedora 43 und openSUSE Leap 16.0 (aarch64: Debian 12 und Fedora 43), in denen weder FUSE noch GTK oder WebKitGTK
  installiert ist, nur die Bibliotheken, die ein Desktop ohnehin hat (Liste in
  [betrieb.md](betrieb.md#linux-appimage)). Vor dem Fensterstart muss jede Bibliothek gefunden werden, die das
  Programm braucht; EGL und OpenGL ES, die erst zur Laufzeit geladen werden, prüft der Test mit ihrem Paket. In den
  Containern zuerst der gewöhnliche Start ohne `APPIMAGE_EXTRACT_AND_RUN`: Ohne `/dev/fuse` muss die Laufzeit mit
  ihrer Meldung „Cannot mount AppImage, please check your FUSE setup.“ abbrechen, die das Log festhält.
- **Ohne und mit OpenGL ES:** Auf Ubuntu 24.04 zuerst ohne `libgles2`: der Selbsttest mit Software-Rendering, der
  Browsermodus, und mit dem Weg einer Grafikkarte (`WEBKIT_DISABLE_DMABUF_RENDERER=0`) die Meldung mit dem Paket,
  im Selbsttest auf stderr und beim Start wie aus dem Menü als Dialog „Dispofold“, nach dem der Start weitergeht
  (und an der fehlenden Bibliothek endet, nicht mit 0; entpackt gibt die Laufzeit für ein durch ein Signal beendetes
  Programm 127 zurück, eingehängt kommt der Code des Programms). Danach mit `libgles2`: der Selbsttest auf dem Weg der Grafikkarte (EGL
  von Mesa) und der Browsermodus.
- **Mit FUSE:** derselbe Selbsttest ohne `APPIMAGE_EXTRACT_AND_RUN` auf Ubuntu 24.04 x86_64 mit `fuse3` und ohne
  `libfuse2`: Das AppImage hängt sich über FUSE 3 schreibgeschützt ein (geprüft in `/proc/mounts`), so wie es ein
  Nutzer startet.
- **Hochladen:** nur im Release, nach allen Tests, mit `dispofold-<version>-appimage-SHA256SUMS.txt`.

**Kein Tor für das Release:** Das AppImage ist wie die Snaps keine Bedingung von `publish` und `promote-images`.
Scheitert es, erscheint das Release ohne AppImage, und der Job `appimage-missing` warnt in der Zusammenfassung des
Laufs; der Upload darf deshalb nach dem Veröffentlichen kommen. Nachholen mit „Re-run failed jobs“.

Nicht getestet: echte Desktop-Umgebungen (der Test läuft unter einem X-Server-Ersatz), Wayland, das Einhängen über
FUSE auf aarch64 und in den Containern, der Updater im eingehängten AppImage, der Browsermodus mit einem echten
Browser (geprüft wird mit einem Skript als `BROWSER`, dass er keine Variablen der GTK/GIO-Einrichtung des AppImage
und keine Werte im AppImage erbt, eigene `LD_LIBRARY_PATH`-Einträge behält und eingehängt im Startordner läuft,
entpackt im Home-Ordner, weil das Programm dort im entpackten Image läuft und es kein `OWD` gibt; auf Ubuntu
24.04 entpackt und, auf x86_64, eingehängt), Systeme ohne FUSE mit anderem Aufbau als den genannten. AppImageUpdate und
`.zsync`-Dateien gibt es nicht; das Programm aktualisiert sich über den eingebauten Updater.

## Snap

Der Snap (`packaging/snap/snapcraft.yaml`, Anleitung für Nutzer: [Snap](snap.md)) nimmt das deb des Release
unverändert und legt die Datei `PACKAGE_MANAGER` mit `snap refresh dispofold` dazu. Strikt abgeschottet, auf
`core24` mit der GNOME-Erweiterung (GTK und WebKitGTK aus `gnome-46-2404`), amd64 und arm64. Gebaut wird nur in der
CI (`snap.yml`): bei Änderungen unter `packaging/snap/` oder `scripts/desktop/` auf einem Branch aus dem deb des
letzten veröffentlichten Release, im Release aus den debs dieses Laufs. Jeder Lauf installiert den Snap mit
`--dangerous`, startet den Selbsttest, prüft die Update-Angabe, einen zweiten Start, `snap revert` mit den Daten
(die ältere Revision lehnt Daten einer neueren Version ab) und das Entfernen mit und ohne Schnappschuss. Das Icon für
den Store nimmt der Workflow aus dem deb (256x256).

**Kein Tor für das Release:** Die Snaps sind keine Bedingung von `publish` und `promote-images`. Scheitert der Bau
oder der Upload, erscheint das Release ohne Snaps, und der Job `snap-missing` warnt in der Zusammenfassung des Laufs.
Nachholen mit „Re-run failed jobs“: Die debs liegen 7 Tage als Artefakte `deb-amd64` und `deb-arm64` im Lauf, danach
geht das nur mit einem neuen Bau der debs. Ob die Snaps nach dem ersten echten Lauf ein Tor werden, ist offen.

**Store:** Der Name `dispofold` ist im Snap Store reserviert. Hochgeladen wird nur, wenn `SNAP_PUBLISH` und das
Secret gesetzt sind (die Variable prüft der Job `version`, das Secret erst `snap-store`; ohne Secret warnt er und lädt
nichts hoch) und die Version das neueste Release
ist (`scripts/release/snap-channel.sh`, Job `snap-channel`): snapd bringt alle im Kanal auf das, was dort
freigegeben ist, und ein Patch einer älteren Minor träfe auf Daten einer neueren Version, die der Launcher ablehnt.
`SNAP_PUBLISH` darf nur `edge` oder `candidate` sein, alles andere lässt `snap-channel` scheitern. `stable` setzt kein
Workflow, das geht nur von Hand nach einem Test auf einem echten System.

Der Job `snap-store` läuft nach dem Veröffentlichen und nur, wenn die Snaps im Release liegen. Er lädt sie aus dem
Release, prüft sie gegen `dispofold-<version>-snap-SHA256SUMS.txt`, lädt beide ohne Freigabe hoch (ein zweiter Lauf
überspringt, was der Store von dieser Version schon hat) und gibt danach beide Revisionen im Kanal frei (`snapcraft
release` nimmt eine Revision je Aufruf). snapcraft ist auf `9.x/stable` festgelegt. Das Secret erzeugt

```sh
snapcraft export-login --snaps=dispofold --acls=package_upload,package_release --channels=edge,candidate -
```

und erreicht nur den Schritt, der hochlädt und freigibt; der Job führt keinen Code des Baus aus. Der Snap beantragt
keine automatische Verbindung von `removable-media`.

**Von Hand reparieren**, wenn `snap-store` mittendrin scheitert: `snapcraft revisions dispofold` zeigt, was
hochgeladen ist; fehlt eine Architektur, den Job neu starten. Sind beide da, aber nicht beide freigegeben:
`snapcraft release dispofold <Revision> <Kanal>` für die fehlende.

**Geprüft mit 0.59.0:** Wie `snap-store` die Revisionen ausliest (die vierte Spalte, Version, aus `snapcraft
revisions dispofold --arch <arch>` und die Nummer aus der Zeile `Revision <N> created for 'dispofold'` von `snapcraft
upload`), lief beim ersten echten Upload durch: beide Revisionen waren danach im Kanal `edge`. Findet der Job keine
Revision, bricht er ab, bevor er etwas freigibt.

**Probelauf:** Die debs als Artefakte `deb-amd64`/`deb-arm64` an `snap.yml` (`release: true`), `snap-upload` in
den Entwurf und `snap-missing` zeigt der [Probelauf](#probelauf), `snap-store` nur ein Release. Jeder Lauf auf einem Branch prüft nur den Bau aus dem deb des letzten Release, die Installation und
den Selbsttest; `snap-channel.sh` prüft die CI mit `test-snap-channel.sh`. Beim ersten Release mit Snap deshalb den Lauf bei
den Snap-Jobs beobachten. Scheitern sie, erscheint das Release trotzdem,
ohne Snaps (siehe oben). Die Lücke steht auch am Anfang von [Release](#release).

Seit 0.59.0 steht der Snap im Kanal `edge` des Stores, seit 0.63.0 (Revisionen 9 und 10) auch in `stable`, und
`docs/snap.md`, `docs/betrieb.md` (Abschnitt „Linux: Snap“) und README nennen `sudo snap install dispofold`. Jede neue
Version kommt über die Veröffentlichung nach `edge`; `stable` setzt man von Hand mit `snapcraft release dispofold
<Revision> stable` nach dem Selbsttest des Store-Snaps auf einem echten System (`scripts/desktop/selftest-package.sh
/snap/bin/dispofold <Ordner im Home>` in einer Benutzersitzung, siehe das Skript).

## Flatpak-Repository

Neben den Flatpak-Dateien im Release veröffentlicht die Release-Pipeline ein eigenes Flatpak-Repository auf GitHub
Pages, unter `flatpak/` der Website. Wer es einmal als Quelle hinzufügt, bekommt Updates mit `flatpak update`
(Anleitung für Nutzer: [Flatpak](flatpak.md#aus-dem-dispofold-repository-ab-version-0530)). Der Signaturschlüssel ist
eingerichtet: `flatpak/dispofold.gpg` mit dem Fingerabdruck `D7A0 D622 4068 5C1B F8F6 3319 2681 44A2 7B1B C61E`
und das Secret `FLATPAK_GPG_KEY`; das erste Release mit dem Repository ist 0.53.0. Die Regeln des Jobs:

- Ohne `flatpak/dispofold.gpg` überspringt der Job `flatpak-remote` alles mit einer Zeile im Log, und `pages`
  stellt die Website wie bisher bereit. Liegt auf der Website aber schon ein Repository, scheitert der Job, damit
  es nicht verschwindet.
- Liegt `flatpak/dispofold.gpg` im Repository, aber das Secret `FLATPAK_GPG_KEY` fehlt (oder passt nicht zur
  Datei), scheitert `flatpak-remote`, und `pages` läuft nicht. Die Website mit dem Repository bleibt dann, wie sie
  war.
- Mit beidem holt `flatpak/publish-remote.sh` das Repository von der Website (die signierte Zusammenfassung wird
  geprüft; nur „nicht vorhanden“ beginnt ein neues), legt die beiden Bundles dieses Laufs als neue, signierte
  Commits darauf, erzeugt Deltas vom vorigen Release, kürzt auf die letzten drei Releases und schreibt
  `dispofold.flatpakrepo` und `dispofold.flatpakref` daneben. Über 900 MB bricht der Job ab (GitHub Pages erlaubt
  1 GB). Die Bundles sind dieselben, die die CI gebaut und getestet hat.

Jedes Deployment ersetzt die ganze Website. **Darum den Job `pages` eines älteren Releases nicht neu starten,
wenn das Repository live ist:** Dessen Workflow kennt das Repository vielleicht nicht und würde es löschen. Neu
starten nur im letzten Release-Lauf, und dann `flatpak-remote` und `pages` zusammen (das Repository dazwischen hält
GitHub 7 Tage), oder ein neues Release taggen.

**Probelauf:** Der Workflow `flatpak-remote-check.yml` (unter **Actions** von Hand starten) macht den signierenden
Schritt auf den Bundles des letzten Releases, mit einem Wegwerf-Schlüssel aus dem Runner statt des Secrets (ein Lauf
von Hand kann von jedem Branch kommen), stellt das Repository nur im Runner bereit und installiert daraus über die
`.flatpakref`. Er veröffentlicht nichts. Ob das Secret zu `flatpak/dispofold.gpg` passt, prüft erst der Job
`flatpak-remote` des Releases, bevor er etwas signiert.

Der private Schlüssel gehört zusätzlich offline gesichert. Geht er verloren, braucht es einen neuen Schlüssel, und
alle Nutzer müssen die Quelle neu hinzufügen. Die CI prüft das Repository bei jedem Push in einer Testumgebung mit
einem Wegwerf-Schlüssel (`flatpak/remote-test.sh`, Job `remote` in `flatpak.yml`): Installation über die
`.flatpakref`, Updates über drei Releases, Ablehnung einer veränderten Zusammenfassung und der Selbsttest, in
Fedora-, Debian- und Ubuntu-Containern und auf aarch64. Scheitert dort oder in einem anderen Container eines Tests
apt mit „404 Not Found“ oder „Mirror sync in progress“ von einem Server 91.189.91.x, oder endet der Job mit
„package mirror not in sync after 3 attempts; external, re-run later“ (drei Versuche, auf x86_64 der dritte
über den Spiegel des Runners: `scripts/ci/container-packages.sh`), sind die Server des Ubuntu-Archivs nicht im
Gleichstand: kein Fehler in Dispofold, den Job später neu starten. Ähnlich bei Docker Hub: Die Runner von GitHub
bringen eine eigene Anmeldung bei Docker Hub mit, und lehnt Docker Hub sie ab („unauthorized: incorrect username or
password“, „toomanyrequests“, „failed to fetch oauth token“), zieht `scripts/ci/pull-image.sh` die Images der Tests
(Jobs `compose`, `e2e` und `backend`, die Container von `flatpak-remote`) gleich ohne Anmeldung und im dritten Versuch über den Spiegel
`mirror.gcr.io`. Endet der Job mit „Docker Hub refused the runner after 3 attempts; external, re-run later“, den Job
später neu starten.

**Wenn ein Release scheitert:** Ursache beheben und den fehlgeschlagenen Lauf (oder einzelne Jobs) auf GitHub
neu starten. Das ist sicher: Ein Upload ersetzt eine vorhandene Datei gleichen Namens im Release, statt zu scheitern.
Die Übergaben zwischen Bau-, Signier- und Upload-Jobs liegen 7 Tage als Artefakte im Lauf (die Zwischenstände
innerhalb von `desktop-windows` einen Tag); einzelne Jobs lassen sich so lange neu starten, danach nur der ganze Lauf. Mit SignPath gilt für den Windows-Teil die Einschränkung unter
[Was sich am Release ändert](#was-sich-am-release-ändert).
**Nicht den ganzen Lauf eines schon veröffentlichten Releases neu starten**, nur die fehlgeschlagenen Jobs: Der Job
`images` würde `<version>` neu bauen und in die Registry pushen (das `backend`-Image ist nicht bitgleich), und die
Images unter `<version>` wären andere als die geprüften. `promote-images` und `dockerhub-promote` lassen sich
dagegen gefahrlos wiederholen: Sie setzen die Tags erneut auf die geprüften Images.
Muss der Code geändert werden, das Tag auf dem alten Commit lassen und eine neue Version taggen (zum Beispiel
`v1.0.1`). Ein schon veröffentlichtes Tag nicht verschieben.

**Schreibrechte:** Ein Job, der baut, darf nichts schreiben (`contents: read`). Die Dateien gehen als Artefakte
mit ihrer SHA-256 in der Ausgabe des Jobs (bei zwei Architekturen ein Schlüssel je Architektur) an einen eigenen
Upload-Job (`linux-upload`, `windows-upload`, `images-upload`, `upload` in `desktop-packages.yml` und
`appimage.yml`, `snap-upload`, `desktop-flatpak`). Der nimmt nur die erwarteten Dateinamen, prüft die SHA-256 und
lädt mit dem Release-Token hoch, ohne Baucode auszuführen; `flatpak-remote` signiert ebenso nur die geprüften
Bundles. `publish` und `promote-images` warten auf jeden dieser Jobs außer `snap-upload` und dem AppImage-Upload:
Diese beiden dürfen auch nach dem Veröffentlichen hochladen (`--allow-published`), dann in ein schon
veröffentlichtes Release. Noch
eine Ausnahme: `images` baut die Images und pusht `<version>` mit `packages: write` an die Registry, angemeldet mit
dem Job-Token, nie mit dem Release-Token. Kein Checkout behält das Token in `.git/config` (`persist-credentials: false`).
`scripts/release/check-key-jobs.py` hält das in der CI fest: Jeder Job von `release.yml` nennt seine Rechte, ein
Job mit Schreibrecht steht mit seinen Rechten in der Liste `WRITE` und baut nicht (außer `images` und `pages`), das
Release-Token steht nur in diesen Jobs, und jeder Signaturschlüssel nur in einem Schritt seines einen Jobs
(`UPDATE_SIGNING_KEY` in `update-sign`, `PACKAGES_GPG_KEY` in `package-repo`, `FLATPAK_GPG_KEY` in
`flatpak-remote`, je nur im `env:` eines Schritts). Jobs mit Schlüssel oder Schreibrecht rufen nur die dort
benannten Aktionen, Workflows und Dateien des Repositorys auf (`ACTIONS`, `CALLS`, `FILES`). Was das Skript als
Zeilenleser nicht beurteilen kann (Anker, Aliasse, Schlüssel in Anführungszeichen, `permissions`, `secrets`, `with`
und `env` nicht als einfacher Block, ein Ausdruck über mehrere Zeilen, Flow-Stil, `defaults`), lehnt es ab. Das ist
ein Stolperdraht für die bekannten, in der Datei benannten Formen, keine Grenze: Shell-Code liest das Skript nicht
weiter als diese Formen. Die Grenze ist, dass jede Änderung am Tag-Pfad in `scripts/release/release-tag-path.txt`
sichtbar wird und eine zweite Person sie vor dem Merge liest. Welche Jobs hochladen und auf
welche `publish` und `promote-images` warten, steht benannt in `scripts/release/check-probe-paths.py` (`WAITED`,
`AFTER`, `OWN`). Der Schutz ist, dass diese Jobs keinen Baucode ausführen; zusätzlich laufen die Schritte mit
einem Schlüssel in einer Shell, die nur die Variablen der Liste in `scripts/release/clean-env.py` sieht, einen
festen `PATH` und `HOME` des Kontos (Zeile `shell:`, wie `env -i` mit einer erlaubten Liste): Was ein früherer Schritt
nach `$GITHUB_ENV` schreibt, etwa eine exportierte Funktion, `GNUPGHOME` oder `PYTHONPATH`, erreicht sie nicht. Die
Skripte setzen `PATH` noch einmal, bevor sie Programme starten.

**Signaturschlüssel:** Der öffentliche Gegenschlüssel zu `UPDATE_SIGNING_KEY` ist in jedes Programm
eingebaut. Geht der private Schlüssel verloren, kann kein installiertes Programm mehr ein Update annehmen. Dann
braucht es einen neuen Schlüssel, einen Build mit dessen öffentlichem Schlüssel (Maven-Eigenschaft
`dispofold.update.public-key` in `backend/pom.xml`) und auf jedem Rechner einen neuen Installer (Setup, ZIP, Paket
oder dmg). Dasselbe gilt, wenn der Schlüssel in fremde Hände gerät.

Das Image `frontend` ist bitgleich reproduzierbar (Zeitstempel aus dem Commit, Basis-Images mit festem
Digest). Das `backend`-Image unterscheidet sich zwischen zwei Builds: Die
Timefold-Erweiterung von Quarkus erzeugt beim Build eine Klasse (`Roster$Timefold$SolutionCloner`) jedes Mal mit
anderem Bytecode. Inhaltlich sind die Builds gleich. Beim Flatpak ist es genauso: Zwei Builds desselben Commits
ohne Cache unterscheiden sich nur in `quarkus/generated-bytecode.jar` (diese Klasse) und in `bundle.json`, das
dessen Prüfsumme enthält; alle anderen Dateien, auch Programmfenster und Java-Laufzeit, sind bitgleich.

Die Basis-Images sind in den Dockerfiles mit Digest festgelegt. Für Sicherheitsupdates den Digest erneuern, z. B.
`docker buildx imagetools inspect eclipse-temurin:21-jre-alpine`.

## Paketquellen

Eine apt-Quelle für die `.deb` und eine rpm-Quelle für die `.rpm` (dnf, siehe unten zu openSUSE), beide für amd64/x86_64 und
arm64/aarch64 und beide **nur mit der neuesten Version**; ältere Versionen gibt es auf der Release-Seite. Die
Einrichtung beim Nutzer steht in [Betrieb](betrieb.md#linux-deb-und-rpm). Das eingebaute Update des Programms
bleibt an, wie bei einem von Hand installierten Paket.

- **apt:** ein flaches Repository unter den Dateien des Release. Der Job `package-repo` hängt `Packages`,
  `Packages.gz`, `Release`, `InRelease` und `Release.gpg` an den Entwurf; die Quelle
  `https://github.com/mschabhuettl/dispofold/releases/latest/download/ ./` zeigt mit dem Veröffentlichen auf das
  neue Release (Vorlage `packaging/repo/dispofold.sources`, `scripts/release/apt-repo.sh`).
- **rpm:** nur die Metadaten (`repodata/`, `repomd.xml` signiert) liegen auf GitHub Pages unter
  `packages/rpm/`; jede Datei verweist mit `xml:base` auf die Download-Adresse im Release (Vorlage
  `packaging/repo/dispofold.repo` mit `gpgcheck=1` und `repo_gpgcheck=1`, `scripts/release/rpm-repo.sh`). Die
  Pakete selbst liegen nicht auf Pages: Das Flatpak-Repository braucht dort schon den größten Teil des Platzes.
  Ein Patch einer älteren Minor übernimmt die rpm-Quelle der neuesten Version von der Website
  (`scripts/release/mirror-rpm-source.sh`, Signatur gegen den öffentlichen Schlüssel geprüft), damit das Deployment
  sie nicht auf die ältere Version zurücksetzt (Signatur und die SHA-256 jeder geholten Datei geprüft). Dafür muss
  der Zweig des Patches diesen Stand der Release-Skripte haben (bei Bedarf zurückportieren). openSUSE (zypper) beachtet `xml:base` nicht und holt die Pakete
  relativ zu `packages/rpm/`, wo sie nicht liegen; die rpm-Quelle ist darum nur für dnf.
- **Signieren und Prüfung im Release:** `package-repo` holt die zwei deb aus dem Entwurf und die zwei rpm aus
  den Artefakten `rpm-unsigned-x86_64` und `rpm-unsigned-aarch64` (je beim Namen, nicht „alle Artefakte des
  Laufs“) und nimmt nur genau diese vier Dateien `Dispofold-<version>-linux-{amd64,arm64}.deb` und
  `-{x86_64,aarch64}.rpm` an, jede mit der SHA-256, die `desktop-linux` bzw. der arm64-Job als Ausgabe des Jobs
  angegeben hat, und mit Name, Version, Release und Architektur, die sie haben muss (`dpkg-deb -f`, `rpm -qp`;
  `scripts/release/check-release-packages.sh`). Eine Liste aus demselben Artefakt oder dem Entwurf würde nur den
  Transport belegen: Beide kann jeder Job des Laufs ändern, die Ausgabe eines Jobs nur dieser Job. Danach
  signiert ein Schritt nur die rpm (`scripts/release/sign-rpm.sh`), die Listen der Quellen entstehen ohne
  Schlüssel (`scripts/release/package-sources.sh build`, prüft vorher die Signatur jedes rpm), ein zweiter
  Schritt signiert nur sie (`scripts/release/sign-sources.sh`), und ein dritter prüft `InRelease`, `Release.gpg`
  und `repomd.xml.asc` gegen den öffentlichen Schlüssel allein. Die apt-Dateien bekommen wie jeder Teil des
  Release eine eigene Prüfsummendatei (`dispofold-<version>-apt-SHA256SUMS.txt`). Danach prüft
  `package-repo-check` ohne Secret, nur mit der Datei `packaging/repo/dispofold-packages.asc`, genau das, was
  veröffentlicht wird (seit 0.72.0 aus dem Artefakt `package-repo-files`, geprüft gegen die SHA-256 aus der Ausgabe von
  `package-repo`; `package-repo` vergleicht den Entwurf nach dem Hochladen damit): die Signaturen, dass das Artefakt
  genau die vier Pakete der Version hat und jedes rpm die Signatur des Schlüssels trägt (auch beim Patch einer älteren Minor), dass jedes Paket der rpm-Quelle
  (`xml:base` und Dateiname) eine Datei des Artefakts mit derselben SHA-256 ist, eine Installation mit apt aus den
  Dateien des Artefakts (Debian 12) und das Laden der rpm-Quelle mit dnf und `repo_gpgcheck` (Fedora 43;
  installieren kann dnf vor dem Veröffentlichen nicht, die Dateien des Entwurfs sind unter `xml:base` noch nicht
  abrufbar) (`scripts/release/check-release-sources.sh`).
- **Schlüssel:** „Dispofold Packages“, RSA 4096, ohne Ablaufdatum, Fingerabdruck
  `B96E 3482 E993 0E39 4189 9575 570B 515E 97C2 C294`. Der öffentliche Teil liegt in
  `packaging/repo/dispofold-packages.asc` und auf Pages unter `packages/dispofold.asc`, der private nur im Secret
  `PACKAGES_GPG_KEY` und in der Offline-Sicherung des Eigentümers, mit Widerrufszertifikat. Das Secret ist, bis der
  Eigentümer die Umgebung `release` eingerichtet hat (siehe [Umgebung `release`](#umgebung-release-klickliste-für-den-eigentümer)),
  ein Secret des Repositorys: Erreichbar ist es für jeden Workflow des Repositorys, der es nennt, auch auf einem
  Zweig; danach nur in einem Lauf für einen Tag `v*`. Genannt wird es nur in den zwei signierenden
  Schritten des Jobs `package-repo` in `release.yml`, der keinen Baucode ausführt; dort laufen nur
  `scripts/release/with-package-key.sh` und darunter `rpmsign` bzw. `gpg`. Der Wrapper nimmt das Secret aus der
  Umgebung, bevor er ein Programm startet, gibt es nur gpg zum Import und prüft, dass es zu einem Schlüssel der
  Datei passt.
  `scripts/release/check-key-jobs.py` hält das in der CI fest und lehnt in jedem Workflow ab, was alle Secrets
  weitergibt (`secrets: inherit`, `toJSON(secrets)`). Erzeugt wird der Schlüssel auf einem eigenen Rechner, nie in
  der CI:

  ```bash
  export GNUPGHOME=$(mktemp -d)
  gpg --batch --passphrase '' --quick-gen-key "Dispofold Packages" rsa4096 sign never
  gpg --armor --export "Dispofold Packages" > packaging/repo/dispofold-packages.asc
  gpg --armor --export-secret-keys "Dispofold Packages"   # Inhalt des Secrets PACKAGES_GPG_KEY
  gpg --gen-revoke "Dispofold Packages"                   # Widerrufszertifikat, mit dem Schlüssel sichern
  ```

- **Schlüsselwechsel:** apt-Listen (`InRelease`, `Release.gpg`) tragen eine Signatur je Schlüssel, den das Secret
  hat und die Datei `packaging/repo/dispofold-packages.asc` nennt; rpm-Pakete und `repomd.xml` tragen nur eine,
  vom ersten dieser Schlüssel in der Reihenfolge der Datei (`scripts/release/with-package-key.sh`). Ablauf:
  1. Neuen Schlüssel wie oben erzeugen. Die Datei bekommt beide öffentlichen Schlüssel, **der alte zuerst**, das
     Secret beide privaten Schlüssel. Ab dem nächsten Release sind die apt-Listen mit beiden signiert; rpm und
     `repomd.xml` weiter mit dem alten. Bestehende Nutzer merken nichts.
  2. Die Nutzer bitten, die Schlüsseldatei neu zu laden (Befehle in [Betrieb](betrieb.md#linux-deb-und-rpm); apt
     liest nur die lokale Datei unter `/etc/apt/keyrings/`). dnf holt fehlende Schlüssel aus der `gpgkey`-Adresse,
     sobald es einem Paket oder einer Liste mit dem neuen Schlüssel begegnet, und fragt dabei nach.
  3. Nach einer Übergangszeit den neuen Schlüssel in der Datei nach vorn: rpm und `repomd.xml` jetzt mit dem
     neuen, die apt-Listen weiter mit beiden.
  4. Später den alten aus Datei und Secret nehmen. Wer bis dahin die Schlüsseldatei nicht neu geladen hat, bekommt
     bei apt `NO_PUBKEY` und muss sie laden.

  Den Ablauf testet `package-repo.yml` mit zwei Wegwerf-Schlüsseln (Listen mit beiden, nur mit dem neuen, Client
  mit beiden, rpm mit dem anderen Schlüssel). **Gerät der private Schlüssel in fremde Hände:** neuen Schlüssel
  erzeugen, Datei und Secret nur noch mit ihm, sofort ein Release, und die Nutzer informieren: Schlüsseldatei neu
  laden (apt), unter dnf zusätzlich den alten Schlüssel entfernen: `rpm -qa 'gpg-pubkey*'` zeigt ihn mit dem Ende
  seines Fingerabdrucks (ältere rpm: `gpg-pubkey-97c2c294-…`, ab rpm 6 wie in Fedora 43 mit dem ganzen
  Fingerabdruck `gpg-pubkey-b96e3482…97c2c294-…`), `sudo rpm -e <dieser Name>`. Ein
  Widerruf nur in der Datei auf Pages erreicht niemanden: apt liest die lokale Datei, dnf holt einen schon
  importierten Schlüssel nicht neu.
- **Ein- und Ausschalten:** Ohne die Datei `packaging/repo/dispofold-packages.asc` überspringt `package-repo` alles,
  und die rpm-Pakete bleiben unsigniert. Ohne die Datei, aber mit einer Quelle auf der Website, scheitert der Job,
  damit ein Deployment nie eine laufende Quelle löscht. Mit der Datei, aber ohne passendes Secret, scheitert das
  Release.
- **Test je Release:** `package-repo-test` baut die Quellen mit den Paketen des Release und einem
  Wegwerf-Schlüssel (der echte erreicht nur die Signierschritte), stellt sie im Runner bereit und installiert
  daraus in Debian 12, Ubuntu 24.04 und Fedora 43 die vorige Version, aktualisiert auf die neue und prüft, dass
  eine veränderte Paketliste und eine veränderte signierte Liste aus dem jeweils richtigen Grund abgelehnt werden
  (Prüfsumme bzw. Signatur), dazu die Fälle des Schlüsselwechsels (`scripts/release/test-package-repo.sh`). Erst
  wenn `package-repo-check` und `package-repo-test` grün sind, wird veröffentlicht und zieht `latest` der Images
  um. Nach dem Deployment der Website installiert `package-repo-live` aus den echten Adressen; das hält das
  Release nicht mehr auf, ein Fehler ist aber rot. Der Workflow `package-repo.yml` macht den Test bei jeder
  Änderung an den Skripten mit einem Wegwerf-Schlüssel und den Paketen der zwei letzten Releases, und spielt die
  Signier-, Quellen-, Upload- (gegen eine Attrappe der API) und Prüfschritte des Release mit einem
  Wegwerf-Schlüssel an Stelle des echten durch (Job `release-steps`), mit den Fällen, die abgelehnt werden
  müssen: ein rpm gleichen Namens mit anderem Inhalt, ein zusätzliches rpm oder deb, ein noarch-rpm unter dem
  Namen des x86_64-rpm, das amd64-deb unter dem Namen des arm64-deb (`scripts/release/test-release-packages.sh`),
  im Entwurf ein rpm ohne Signatur des Schlüssels und ein zusätzliches rpm (Schritt in `release-steps`). Die
  Signaturprüfung selbst (`scripts/release/sign-rpm.sh`) prüft `scripts/release/test-sign-rpm.sh` mit zwei
  Wegwerf-Schlüsseln: ein mit dem Schlüssel signiertes rpm geht durch, ein unsigniertes, ein mit einem anderen
  Schlüssel signiertes, das veröffentlichte (Signatur eines Schlüssels, der nicht angegeben ist) und ein nach dem
  Signieren beschädigtes werden abgelehnt, jedes mit der Ausgabe von rpm und dem Grund.
- **Wächter:** Der Workflow `package-sources-live.yml` prüft nach jedem Lauf des Release-Workflows und einmal am
  Tag, dass `latest/download/InRelease` und `packages/rpm/repodata/repomd.xml` erreichbar und mit dem Schlüssel
  signiert sind (`scripts/release/check-live-sources.sh`), sobald ein veröffentlichtes Release `InRelease` hat.
  Er läuft immer in der Fassung von `main`, also auch nach einem Tag von einem älteren Zweig. Er meldet nur
  (roter Lauf), er verhindert nichts.
- **Patch-Release von einem Zweig:** Der Zweig muss diesen Stand der Release-Skripte enthalten (bei Bedarf `main`
  hineinmergen oder zurückportieren). Ein Zweig ohne ihn macht jedes Release zum neuesten, auch einen Patch einer
  älteren Minor, ohne apt-Listen (`latest/download/InRelease` wird 404), und sein Job `pages` stellt die Website
  ohne `packages/` bereit: Beide Quellen sind dann für alle Nutzer weg, bis ein Release mit diesem Stand folgt.
  Der Wächter meldet das, verhindert es aber nicht.
- **`pages` nach mehr als 7 Tagen neu starten:** Die Artefakte `package-repo` (und `flatpak-remote`) hält GitHub
  7 Tage, und `package-repo` lässt sich nach dem Veröffentlichen nicht neu starten (seine Uploads gingen in
  ein veröffentlichtes Release, das `scripts/release/publish-release.sh` ablehnt). Ein Neustart von `pages` scheitert
  dann am Download des Artefakts. Stattdessen ein neues Patch-Release taggen; bis dahin bleibt die Website, wie sie
  ist. Scheitert `pages` innerhalb des Tages an der Artefakt-API von GitHub, die Artefakte `github-pages` des Laufs
  löschen und `pages` neu starten.
- **In Betrieb seit 0.58.0:** `package-repo` signiert in jedem Release mit dem echten Secret, danach laufen
  `package-repo-check`, `pages` mit `packages/` und `package-repo-live`, dazu der Wächter `package-sources-live.yml`. Ein
  Update über die echten Adressen prüft kein Job (`package-repo-live` installiert nur); den Weg von der vorigen auf die neue Version prüft
  `package-repo-test` mit einem Wegwerf-Schlüssel und einem Server im Runner.
- **Kurz nach dem Veröffentlichen:** Paketliste (Website bzw. `latest/download`) und Download können für kurze
  Zeit auseinanderlaufen (Zwischenspeicher von GitHub). Wer genau dann aktualisiert, bekommt einen 404 für das
  Paket; das nächste `apt update` bzw. `dnf upgrade` holt es.
- **Ein veröffentlichtes Release nicht neu starten** (siehe oben): Uploads gehen nur noch in einen Entwurf,
  `scripts/release/publish-release.sh` lehnt sie in ein veröffentlichtes Release ab. Ausnahmen sind nur
  `snap-upload` und der Upload der AppImages (`upload` in `appimage.yml`), beide mit `--allow-published`, weil Snaps und
  AppImages keine Bedingung für das Veröffentlichen sind und danach kommen dürfen; apt, rpm und alle übrigen Teile
  gehen nur in den Entwurf.

## Windows-Signatur mit SignPath

Die SignPath Foundation signiert Open-Source-Projekte kostenlos mit ihrem Zertifikat. Den ersten Antrag hat
sie am 2026-11-18 abgelehnt, weil das Projekt noch zu wenig öffentlich sichtbar ist; ein neuer Antrag ist
willkommen und geplant, sobald das Projekt bekannter ist. Bis dahin bleiben die Windows-Dateien unsigniert und
die Signaturschritte im Release-Workflow aus. Die Schritte unten gelten für diesen künftigen Antrag. Den Antrag
stellt der Eigentümer selbst; das Repository ist dafür vorbereitet: die
[Code signing policy](code-signing-policy.md), die Metadaten der Windows-Dateien (Produktname „Dispofold“,
Datei- und Produktversion gleich der Release-Version), die Artefaktkonfiguration
`.signpath/artifact-configuration.xml` und die abschaltbaren Schritte im Release-Workflow.

Signiert werden das Setup `Dispofold-<version>-windows-setup.exe` als Ganzes und `Dispofold\dispofold.exe` im
portablen ZIP. Das vom Setup installierte Programm und sein Deinstallationsprogramm bleiben unsigniert, weil
SignPath keine Dateien in einem NSIS-Setup signiert. Die Java-Laufzeit (`runtime\`) bringt Dateien von Eclipse
Adoptium und Microsoft mit, die deren Hersteller schon signiert haben; sie werden nicht noch einmal signiert. Das
Update-Paket enthält keine Windows-Programme und behält seine eigene Signatur.

### Antrag

Ein neuer Antrag geht über das Formular auf <https://signpath.org/apply>. Vorher den Text auf den aktuellen
Stand bringen (Versionen, Verbreitung des Projekts). Der Text dafür (Englisch, weil SignPath ihn
liest):

```text
Project name: Dispofold
Repository: https://github.com/mschabhuettl/dispofold
Homepage and documentation: https://mschabhuettl.github.io/dispofold/
Download / release page: https://github.com/mschabhuettl/dispofold/releases
License: AGPL-3.0-only. All bundled components are under OSI-approved licences or are system
  libraries; the list is in THIRD_PARTY.md
  (https://github.com/mschabhuettl/dispofold/blob/main/THIRD_PARTY.md).
Code signing policy: https://mschabhuettl.github.io/dispofold/code-signing-policy/
  (source: https://github.com/mschabhuettl/dispofold/blob/main/docs/code-signing-policy.md)

Description:
Dispofold is a duty roster planner for dispatch centres. Planners maintain staff, qualifications,
demand, wishes and absences; a solver (Timefold Solver Community Edition) computes the monthly roster
under working time rules, and planners check, change, fix and export it (Excel, CSV, JSON). It runs
as a server (Docker: Quarkus backend, PostgreSQL, web interface) or as a desktop program for one
computer: a Tauri program window (Rust) with a bundled Java runtime (Eclipse Temurin) and an
encrypted local database. The desktop program makes no network request without the user's consent;
the update check is asked for on the first start and can be switched off at any time.

Files to sign:
The Windows release files: Dispofold-<version>-windows-setup.exe (NSIS installer, per-user
installation) and dispofold.exe (the program window) inside Dispofold-<version>-windows-portable.zip.
Both have been published unsigned on the release page since version 0.1.0.

How the files are built:
Every release is built by the workflow .github/workflows/release.yml on GitHub-hosted runners from
the tagged commit of the public repository; nothing is built on a developer machine. A tag
vMAJOR.MINOR.PATCH starts it. It first runs the complete CI (tests, packaging, self tests of the
installed programs), then builds the Windows files on an ubuntu-latest runner (cross-build with
cargo-xwin and NSIS, pinned Windows SDK, Temurin JDK checked against pinned SHA-256 values). The
unsigned files are uploaded as a GitHub Actions artifact and submitted with
signpath/github-action-submit-signing-request; checksums are computed after signing, then the files
are attached to the release.

Team: mschabhuettl (https://github.com/mschabhuettl) is author, reviewer and approver. Every release
is approved individually in SignPath. MFA is enabled on GitHub and will be enabled on SignPath.
```

### Nach der Zusage

Auf SignPath (<https://app.signpath.io>). Was die Foundation bei der Zusage schon angelegt hat (Organisation,
Projekt, Policies), nur prüfen und die Slugs übernehmen. Die Namen der Menüs und Rollen folgen der Dokumentation von SignPath
(<https://docs.signpath.io>) und können in der Oberfläche abweichen:

1. Für das eigene Konto die Zwei-Faktor-Anmeldung einschalten; auf GitHub ebenso (verlangt SignPath für alle
   Beteiligten).
2. In der Organisation unter **Trusted Build Systems** das vordefinierte System **GitHub.com** hinzufügen. Die
   GitHub-App von SignPath braucht es nur für Prüfungen der GitHub-Regelsätze; ohne sie geht es auch.
3. Ein Projekt anlegen (Slug zum Beispiel `dispofold`), mit dem Repository
   `https://github.com/mschabhuettl/dispofold`, und das Trusted Build System **GitHub.com** mit dem Projekt
   verknüpfen.
4. Im Projekt eine Artefaktkonfiguration anlegen (Slug zum Beispiel `windows`) und den Inhalt von
   `.signpath/artifact-configuration.xml` einfügen. Sie erwartet den Parameter `version`, den der Workflow
   mitgibt. Ob SignPath die Versionsangaben als `0.14.0` oder als `0.14.0.0` vergleicht, ist noch nicht
   ausprobiert; scheitert die erste Anfrage an `product-version` oder `file-version`, dort `${version}.0`
   eintragen.
5. Eine Signing Policy mit dem Slug `release-signing` für das Zertifikat der Foundation anlegen (oder die von
   SignPath vorgegebene nehmen und ihren Slug als Variable eintragen, siehe unten), mit dem eigenen Konto als
   Approver und manueller Freigabe jeder Anfrage. Als Submitter einen CI-Benutzer anlegen und ihm die Policy
   erlauben; sein API-Token kommt als Secret nach GitHub.
6. Die Organisations-ID (unter **Settings** der Organisation) notieren.

Auf GitHub unter **Settings**, **Secrets and variables**, **Actions**:

| Art | Name | Inhalt |
|---|---|---|
| Secret | `SIGNPATH_API_TOKEN` | API-Token des CI-Benutzers aus SignPath |
| Variable | `SIGNPATH_ORGANIZATION_ID` | Organisations-ID; schaltet die Signatur ein |
| Variable | `SIGNPATH_PROJECT_SLUG` | Slug des Projekts, zum Beispiel `dispofold` |
| Variable | `SIGNPATH_ARTIFACT_CONFIGURATION_SLUG` | Slug der Artefaktkonfiguration, zum Beispiel `windows` |
| Variable | `SIGNPATH_SIGNING_POLICY_SLUG` | nur nötig, wenn die Policy nicht `release-signing` heißt |

Ist `SIGNPATH_ORGANIZATION_ID` gesetzt, fehlt aber das Secret oder `SIGNPATH_PROJECT_SLUG`, scheitert der
Windows-Teil des Releases mit einer Meldung; der Entwurf wird dann nicht veröffentlicht. Ohne
`SIGNPATH_ARTIFACT_CONFIGURATION_SLUG` nimmt SignPath die Standard-Artefaktkonfiguration des Projekts.

Danach in der [Code signing policy](code-signing-policy.md) den Abschnitt „Signing status“ auf „live“ ändern und
die Zeile „Free code signing provided by SignPath.io, certificate by SignPath Foundation“ aufnehmen, ebenso in
der Vorlage der Release-Notizen (`scripts/release/publish-release.sh`) und in `docs/betrieb.md`
(Unsignierte Programme). Erst dann, nicht vorher.

### Was sich am Release ändert

- Ablauf und Tag bleiben gleich. Neu: Der Windows-Teil lädt Setup und ZIP als Artefakt `windows-unsigned` hoch,
  schickt sie an SignPath und **wartet auf die Freigabe**. SignPath benachrichtigt die Approver; der Eigentümer
  gibt die Anfrage in SignPath unter **Signing Requests** frei (oder lehnt sie ab). Der Job wartet höchstens 2 Stunden; ohne
  Freigabe scheitert er und das Release bleibt Entwurf. Dann den Job neu starten, das baut neu und stellt eine
  neue Anfrage. Verbietet die Signing Policy Wiederholungen (Prüfung `disallow_reruns`), lehnt SignPath die
  Anfrage eines neu gestarteten Jobs ab; dann braucht es ein neues Tag (neue Version).
- Erst nach der Signatur prüft der Workflow, dass Setup und `dispofold.exe` im ZIP eine Signatur tragen, ersetzt
  die unsignierten Dateien und bildet `dispofold-<version>-windows-SHA256SUMS.txt`. Die Prüfsummen gelten damit
  für die signierten Dateien.
- Vor der Freigabe in SignPath prüfen, dass die Anfrage aus dem erwarteten Lauf kommt (Repository, Tag, Commit
  stehen in der Anfrage). Unerwartete Anfragen ablehnen.
- Nach dem Veröffentlichen eine Datei stichprobenartig prüfen, zum Beispiel unter Windows in PowerShell
  `Get-AuthenticodeSignature .\Dispofold-<version>-windows-setup.exe` (Status `Valid`, Aussteller SignPath
  Foundation).
- SmartScreen kann neue Versionen trotz Signatur anfangs noch melden, bis das Zertifikat genug Ansehen
  gesammelt hat.
