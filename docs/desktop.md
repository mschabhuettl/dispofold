# Desktop-Modus (Installer und portabel)

Dispofold läuft auch als Programm auf einem einzelnen Rechner, ohne Server und ohne Docker. Das Programm besteht
aus dem **Programmfenster** (Tauri, `desktop-shell/`), dem **Launcher** (`dispofold-launcher.jar`, reines Java
ohne Abhängigkeiten), der mitgelieferten **App** (die Quarkus-App aus dem Desktop-Build) und einer gebündelten
Java-Laufzeit. Die Daten liegen verschlüsselt in einer H2-Datenbankdatei.

Wo die Oberfläche erscheint:

- **Windows und macOS:** immer im Programmfenster (WebView2 bzw. WKWebView).
- **Linux:** im Programmfenster (WebKitGTK), wenn der Rechner Grafikbeschleunigung hat. Nur wenn nachweisbar in
  Software gerendert würde, öffnet sich die Oberfläche im Standardbrowser des Benutzers (Chromium-Browser im
  App-Modus, sonst ein normales Fenster), weil WebKitGTK ohne Grafikbeschleunigung nicht flüssig läuft. Nachweisbar
  heißt: kein Render-Node einer Grafikkarte unter `/dev/dri/renderD*` (und kein NVIDIA-Gerät `/dev/nvidiactl`), keiner,
  den der Benutzer öffnen darf, oder Mesa per Umgebung auf Software gestellt (`LIBGL_ALWAYS_SOFTWARE=1`,
  `GALLIUM_DRIVER=llvmpipe` oder `softpipe`). Im Zweifel das Fenster. Den Grund nennt eine Zeile auf stderr.
  `--window` erzwingt das Fenster, `--browser` den Browser. Mit Grafikbeschleunigung zeichnet WebKitGTK mit dem
  DMA-BUF-Renderer auf der GPU; nur bei Software-Rendering setzt das Programm `WEBKIT_DISABLE_DMABUF_RENDERER=1`
  (dort der schnellere Weg, der aber die Beschleunigung abschaltet), für das Programmfenster wie für das kleine
  Fenster im Browser (siehe `dmabuf_off` in `desktop-shell/src/main.rs`). Bleibt das Fenster mit einem Grafiktreiber leer,
  hilft `WEBKIT_DISABLE_DMABUF_RENDERER=1 dispofold` (dann ohne Beschleunigung). Im Browser öffnet das Programm einen Proxy auf
  `http://<zufälliger Name>.localhost:<port>` (nur Loopback, `127.0.0.1` und `[::1]` auf demselben Port) mit einem
  eigenen Sitzungs-Cookie und einem einmaligen Startcode; ein kleines Fenster "Dispofold läuft" bietet "Öffnen" und
  "Beenden", sein Schließen beendet Dispofold ebenfalls. Einzelheiten: `desktop-shell/`.
- **Flatpak:** immer im Programmfenster, auch mit `--browser`. Die Sandbox hat kein Netz, der Browser des Rechners erreicht ihren
  Loopback-Proxy also nicht (siehe [Flatpak](flatpak.md)).
- **Snap:** ebenso immer im Programmfenster, auch mit `--browser`. Ein strikter Snap startet kein Programm des Rechners,
  und sein `xdg-open` reicht nur Webadressen weiter, nicht die Startdatei (siehe [Snap](snap.md)).
- **AppImage:** wie Linux oben. Den Browser (und `xdg-settings`, das ihn nennt) startet das Programm ohne die
  Variablen, die das AppImage auf sich selbst stellt (`GTK_PATH`, `GTK_EXE_PREFIX`, `GTK_IM_MODULE_FILE`,
  `GIO_MODULE_DIR`, `GSETTINGS_SCHEMA_DIR`, `GDK_PIXBUF_MODULE_FILE` und jede andere, die in `$APPDIR` zeigt) und
  ohne die `$APPDIR`-Einträge in `PATH`, `XDG_DATA_DIRS` und `LD_LIBRARY_PATH` (eigene Einträge bleiben, eine leere
  Liste fällt weg): Der Browser des Systems lädt sonst Module und Bibliotheken des AppImage. Auch `GTK_THEME` fällt
  weg, wenn es vom GTK-Hook des AppImage kommt (`Adwaita:dark`, `Adwaita:light` oder der Wert von
  `APPIMAGE_GTK_THEME`): Der Hook überschreibt damit ein eigenes `GTK_THEME`, das sich so nicht zurückholen lässt;
  der Browser nimmt dann das Thema des Desktops. Ein eigenes `GTK_THEME` mit genau diesen Werten fällt deshalb
  ebenfalls weg. Gestartet werden beide im Ordner, aus dem das AppImage gestartet wurde (`OWD`), sonst im
  Benutzerordner, nie in `$APPDIR`: Ein Browser dort hielte den Mount des AppImage fest, und nach dem Ende des
  Programms gäbe es den Ordner nicht mehr. Die Laufzeit setzt `OWD` nur beim Einhängen mit FUSE; entpackt
  (`APPIMAGE_EXTRACT_AND_RUN=1`) startet der Browser im Benutzerordner, weil das Programm dort im entpackten Image
  arbeitet. Siehe `appimage_free_env` und `appimage_work_dirs` in
  `desktop-shell/src/browser.rs`.
- **Grafikbibliotheken (AppImage):** WebKitGTK lädt `libEGL.so.1` und `libGLESv2.so.2` erst zur Laufzeit über
  libepoxy, das ohne sie wortlos abbricht. Das deb und das rpm hängen über WebKitGTK von ihnen ab, das Flatpak und
  der Snap bringen sie mit, das AppImage nimmt sie vom System. Vor dem Fenster versucht das Programm unter Linux
  deshalb, sie zu laden; fehlt eine, zeigt es einen Hinweis mit dem Paket (Debian und Ubuntu `libegl1` bzw.
  `libgles2`, Fedora `libglvnd-egl` bzw. `libglvnd-gles`, openSUSE `libglvnd`, nach `/etc/os-release`; mit
  `--selftest` nur auf stderr) und startet dann trotzdem weiter: Fehlt die Bibliothek wirklich, bricht WebKitGTK danach
  ab wie zuvor, aber der Grund ist genannt; irrt die Prüfung (Bibliotheken außerhalb der Suchpfade von `dlopen`, ein
  späteres WebKitGTK), läuft das Programm. `DISPOFOLD_GL_CHECK=false` schaltet die Prüfung und den Hinweis ab.
  `libGLESv2.so.2` braucht nur der DMA-BUF-Renderer, also das Fenster mit
  GPU (oder mit `WEBKIT_DISABLE_DMABUF_RENDERER=0`); ohne ihn, im Browsermodus und im Fenster mit Software-Rendering,
  wird nur `libEGL.so.1` geprüft. Das stützt sich auf den Quelltext von WebKitGTK 2.48 bis 2.50: Mit der Variablen
  schaltet WebKitGTK die beschleunigte Darstellung ab, der Webprozess legt dann für eine Seite ohne WebGL keine
  EGL-Anzeige an, nach EGL fragt der UI-Prozess aber weiter (nach dem Render-Gerät). Bewiesen ist es erst mit dem
  Host-Test des AppImage ohne `libgles2`. Siehe `gl_needed`, `gl_check` und `gl_missing_text` in `desktop-shell/src/main.rs`.

In beiden Fällen ist das Programm der einzige Client der App: dasselbe Zeilenprotokoll, derselbe Beweis, dieselbe
Challenge und derselbe Header `X-Dispofold-Session` (siehe unten). Der Browser bekommt das Geheimnis der App nie
zu sehen; sein Cookie gilt nur für den Proxy des Programms.

## Zwei Builds aus einer Quelle

| | Server (Docker) | Desktop |
|---|---|---|
| Build | `./mvnw package` | `./mvnw package -Dquarkus.profile=desktop` |
| Datenbank | PostgreSQL | H2-Datei `daten/db/dispofold.mv.db`, `CIPHER=AES` |
| Anmeldung | Formular, Benutzer aus `APP_USERS` | Header `X-Dispofold-Session`, gesetzt vom Programm, Benutzer `lokal`, Rolle `planner` |
| Netzwerk | alle Adressen, `X-Forwarded-*` vertraut | nur `127.0.0.1`, keine Weiterleitungs-Header |
| `/api/me` | `"desktop": false` | `"desktop": true` |

Die Desktop-Beans (`app.dispofold.desktop.DesktopAuth`, `ChallengeResource`, `ReadyLine`,
`DesktopResource`, `UpdateService`, `DesktopExit`) tragen `@IfBuildProfile("desktop")`. Sie existieren nur im Desktop-Build. Der Server-Build lässt sich daher
nicht über Konfiguration oder Umgebungsvariablen in den Desktop-Modus schalten (geprüft in `ServerBuildTest`).
Die Konfiguration steht in `application.properties` unter `%desktop.`.

Der Build legt außerdem `backend/target/dispofold-launcher.jar` an (Pakete `app.dispofold.desktop.launcher` und
`app.dispofold.desktop.update`, Main-Class `Launcher`). Maven warnt dabei, dass `finalName` schreibgeschützt ist.
Der Name der Datei stimmt trotzdem.

## Programmordner

Aufbau, wie ihn das Programmfenster ausliefert (Packaging: siehe `scripts/desktop/`):

```
<Programmordner>/
  dispofold[.exe]          Programmfenster
  runtime/                 Java-Laufzeit (jlink)
  app/dispofold-launcher.jar
  app/bundle.json          Version der mitgelieferten App (unsigniert, siehe unten)
  app/app/quarkus-run.jar  die Quarkus-App aus backend/target/quarkus-app
  LICENSE, THIRD_PARTY.md, PORTABLE (nur portabel)
  PACKAGE_MANAGER          nur aus einem Paket, das die Paketverwaltung aktualisiert (AUR, MSIX, Chocolatey, Snap)
```

Das Fenster startet `runtime/bin/java[w] -jar app/dispofold-launcher.jar --shell --program-dir <Programmordner>`.
`--program-dir` bestimmt, wo `PORTABLE` gesucht und App Translocation erkannt wird. Die mitgelieferte App liegt im
Ordner der Launcher-Jar (`--app <Ordner>` überschreibt das für Tests). `bundle.json` erzeugt man nach dem Kopieren
der App:

```
java -cp dispofold-launcher.jar app.dispofold.desktop.update.SignTool manifest app <version> bundle.json
```

Die mitgelieferte App gilt als vertrauenswürdig und wird nicht auf eine Signatur geprüft.

**Updates von außen:** Im Flatpak (Datei `/.flatpak-info`) und in einem Paket mit der Datei `PACKAGE_MANAGER` im
Programmordner bringt Flatpak oder die Paketverwaltung die Updates. Dann startet der Launcher immer die mitgelieferte
App, nie eine selbst installierte aus `versionen/`, und übernimmt nichts aus `versionen/eingang/`. Die App fragt nicht
nach der Update-Suche, prüft keine Quelle und lehnt alle Update-Aufrufe ab (`desktop.update.flatpak`; mit
`PACKAGE_MANAGER` `desktop.update.packageManager` mit dem Befehl daraus als `command`, bei leerer erster Zeile
`desktop.update.packageSource` ohne Befehl). Die erste Zeile von `PACKAGE_MANAGER` ist der Befehl, den Einstellungen >
Updates und die Ablehnung nennen (im AUR-Paket `yay -Syu dispofold-bin`, im Snap `snap refresh dispofold`, im Chocolatey-Paket `choco upgrade dispofold`, das die Datei nach dem
Setup schreibt und dessen Uninstaller sie wieder entfernt; im MSIX-Paket für den Microsoft Store leer: der Store bringt
die Updates). Ohne die Datei aktualisiert sich das Programm selbst: deb und rpm (auch aus der Paketquelle), AppImage,
Installer und portabel. Launcher und App finden die Datei neben `runtime/`, also neben
`java.home` der mitgelieferten Laufzeit. Im Flatpak gilt nur das Flatpak.

Ohne `--shell` startet der Launcher Dispofold nicht ("Dispofold wird über das Programm geöffnet", Code 2). Übrig
bleibt nur `--change-password` (siehe unten).

Die App wird als Kindprozess gestartet:

```
<java.home>/bin/java -Ddispofold.desktop=true -Ddispofold.data-dir=<daten> -Ddispofold.versions-dir=<versionen>
  -Dquarkus.http.port=0 -jar <app>/quarkus-run.jar
```

Unter Windows wird `javaw.exe` verwendet, wenn es vorhanden ist. Die gebündelte Laufzeit muss also `bin/java`
enthalten, darf daher nicht mit `--strip-native-commands` gebaut werden. Sie braucht die Module des Launchers
(`java.base`, `java.desktop` für die Dialoge von `--change-password`) und die der App (unter anderem `java.sql`,
`java.naming`, `java.management`, `jdk.unsupported`, `java.net.http`).

## Datenordner

| Fall | Basisordner |
|---|---|
| Portabel: Datei `PORTABLE` im Programmordner | der Programmordner |
| Windows (Setup und MSIX-Paket) | `%LOCALAPPDATA%\Dispofold`; beim Store-Paket ohne schon vorhandenen Ordner eines Setups leitet Windows das in die private Kopie des Pakets um (siehe [Microsoft Store](release.md#microsoft-store-msix)) |
| macOS | `~/Library/Application Support/Dispofold` |
| Linux | `${XDG_DATA_HOME:-~/.local/share}/dispofold` |
| `--data <Ordner>` (Tests, Netzlaufwerke) | dieser Ordner |

Den Programmordner gibt das Programm mit `--program-dir` an: unter Windows den Installations- bzw. ZIP-Ordner,
unter Linux `/usr/lib/Dispofold`, unter macOS `Dispofold.app/Contents/Resources`. Die Angabe ist Pflicht; fehlt
sie, endet der Launcher mit `failed desktop.launcher.programDirMissing`.

macOS startet ein heruntergeladenes Programm, das nicht mit dem Finder verschoben wurde (etwa direkt aus dem
eingehängten dmg oder aus "Downloads"), aus einer schreibgeschützten Kopie unter
`/private/var/folders/.../AppTranslocation/` (App Translocation). Der Launcher erkennt das am Programmordner
(`--program-dir`, unter macOS `Dispofold.app/Contents/Resources`), startet nicht und erklärt auf Deutsch, was zu
tun ist: Dispofold im Finder in "Programme" ziehen oder `xattr -dr com.apple.quarantine <Ordner>/Dispofold.app`.

Unter macOS signiert der Paketbau das Bundle ad hoc (`"signingIdentity": "-"` in `desktop-shell/tauri.conf.json`),
bevor das dmg entsteht: eine Signatur ohne Zertifikat und ohne Apple-Konto über das ganze Bundle, also Programmdatei,
`Info.plist` und alle Ressourcen. Die Programme und Bibliotheken der Java-Laufzeit behalten die Signaturen ihres
Herstellers. Ohne diese Signatur trägt nur die Programmdatei die Signatur des Linkers, und macOS nennt ein
heruntergeladenes Programm auf Apple Silicon „beschädigt“, ohne Weg zum Öffnen (so bei den dmg bis einschließlich
0.58.0). Beglaubigt (notarisiert) ist das Programm nicht, macOS warnt deshalb beim ersten Start; was man dann sieht
und wie man das Programm öffnet, steht unter [Unsignierte Programme](betrieb.md#unsignierte-programme). Die
Beglaubigung verlangt ein Developer-ID-Zertifikat und damit die Mitgliedschaft im
[Apple Developer Program](https://developer.apple.com/programs/whats-included/) (99 US-Dollar im Jahr, Stand Jänner
2027). Ob das Projekt sie abschließt, entscheidet der Eigentümer; bisher gibt es sie nicht. Der Paketbau für macOS (`desktop-packages.yml`, im Release
und von Hand) prüft die App aus dem dmg vor und nach dem Selbsttest mit `codesign --verify --deep --strict` und
verlangt ein versiegeltes Bundle.

Der Pfad des Datenordners darf weder `;` noch `${` enthalten. Er wird Teil der Datenbankadresse, und `;` würde
dort H2-Einstellungen beginnen, `${` einen Konfigurationsausdruck. Der Launcher und die App lehnen solche Pfade
mit einer Meldung ab.

Im Basisordner:

```
daten/
  db/dispofold.mv.db       verschlüsselte Datenbank
  db/dispofold.version     die Version, die auf dieser Datenbank zuletzt bereit wurde (ab 0.85.0), eine Zeile "x.y.z"
  einstellungen.json       Update-Einstellungen { "update": { "source": "...", "checkOnStart": true } }
  instanz.json             laufende Instanz ohne Geheimnis: { "host", "pid", "version", "started" }
  dispofold.lock           Sperre: nur ein Launcher pro Datenordner
  sicherungen/             vor-<version>-<zeit>/ (vor einer neuen Version), fehlgeschlagen-<version>-<zeit>/
  tmp-sicherung/           eine Vollsicherung, während sie heruntergeladen oder geprüft wird; beim Start geleert
  logs/app-<version>.log   Ausgabe der App (nur Ids, keine Namen)
versionen/
  <version>/               installierte Updates (bundle.json, bundle.json.sig, app/)
  eingang/                 heruntergeladenes, geprüftes Update für den nächsten Start
  state.json               { "current", "previous", "trial", "backup", "lastStarted", "bad": [] }
```

Der Rechnername in `instanz.json` kommt unter Windows aus `COMPUTERNAME`, sonst aus
`InetAddress.getLocalHost()`.

**Datenordner auf einem Netzlaufwerk (A9):** davon wird abgeraten, H2 über SMB oder NFS kann die Datenbank
beschädigen. Der Launcher erkennt einen UNC-Pfad, ein Windows-Netzlaufwerk (Laufwerkstyp über
`sun.nio.fs.WindowsFileStore`, die Launcher-Jar öffnet das Paket mit `Add-Opens`) und unter Linux und macOS die
Dateisystemtypen cifs, smb*, nfs*, sshfs, 9p, afpfs und webdav. Existiert der Ordner noch nicht, entscheidet der
nächste vorhandene übergeordnete Ordner. Dann schickt er die Warnung `desktop.dataFolder.network`; das Fenster
zeigt sie einmal pro Start. Gestartet wird trotzdem.

## Programmfenster, Launcher und App

Die Prozesskette: Programmfenster, darunter der Launcher (`--shell`), darunter die App. Zwischen Fenster und
Launcher läuft ein Zeilenprotokoll, ein JSON-Objekt pro Zeile (Klasse `ShellUi`):

- Fenster an Launcher (stdin): zuerst einmal `{"type":"hello","secret":"<Base64, 32 Byte>","protocol":1}`, dann
  `{"type":"unlock","password":"..."}` auf Anfrage und `{"type":"quit"}`. Schließt das Fenster stdin, gilt das
  als `quit`.
- Launcher an Fenster (stdout, nichts anderes geht dorthin; Meldungen und das Protokoll der App gehen nach stderr
  bzw. `daten/logs/`): `needPassword` (`firstStart`, `error`: `desktop.password.wrong` oder
  `desktop.password.short`), `locked` (`desktop.lock.held`; kann das Dateisystem keine Sperren setzen, kommt
  stattdessen `failed` mit `desktop.lock.unsupported`), `starting` (`version`, vor jedem Start der App),
  `ready` (`port`, `pid`, `nonce`, `proof`), `warning` und `failed` (`code`, `params`) und als allerletzte Zeile
  `exit` (`code`).

Ablauf:

1. Der Launcher liest `hello`; fehlt es oder ist es falsch: `failed desktop.protocol.invalid`, `exit 2`.
2. Er sperrt `daten/dispofold.lock`. Ist die Sperre belegt: `locked`, `exit 1`. Kann das Dateisystem des Datenordners keine
   Sperren setzen: `failed desktop.lock.unsupported`, `exit 2`.
3. Er fragt mit `needPassword` nach dem Passwort. Beim ersten Start (noch keine Datenbank) verlangt er mindestens
   12 Zeichen, bevor er die App startet; die zweite Eingabe prüft die Seite des Fensters.
4. Er wählt die Version (siehe Updates), schickt `starting` und startet die App. Auf ihre Standardeingabe schreibt
   er eine JSON-Zeile `{"password", "secret"}` und lässt sie offen. Schließt sie sich, beendet sich die App.
5. `DesktopMain` prüft das Passwort an der Datenbank (falsch: Code 4, der Launcher fragt erneut mit
   `desktop.password.wrong`). Die App bindet `127.0.0.1:0`. Sobald der HTTP-Server lauscht, schreibt `ReadyLine`
   auf ihre Standardausgabe `{"type":"ready","port","pid","nonce","proof"}` mit
   `proof = HMAC-SHA256(secret, "ready|" + nonce + "|" + port + "|" + pid)` und einem neuen Nonce bei jedem
   Start. Das Protokoll der App geht in ihre Protokolldatei im Datenordner (`daten/logs`); die Konsole ist aus, nur ein Start des Jars ohne den Launcher schreibt es nach stderr.
6. Der Launcher prüft den Beweis, wartet, bis `/q/health/ready` auf diesem Port antwortet, und gibt die Zeile als
   `ready` weiter. Nach einem Update (Code 3) oder Rollback folgen erneut `starting` und `ready`.
7. Das Fenster prüft den Beweis und schickt `POST /api/desktop/challenge` mit `{"challenge":"<Base64, 16 Byte>"}`.
   Die App antwortet `{"response": HMAC-SHA256(secret, "challenge|" + challenge + "|" + port)}`. Erst dann leitet
   das Fenster Seiten an die App weiter.

Schlüssel und Nachrichten: Der HMAC-Schlüssel sind die 32 dekodierten Byte des Geheimnisses. Nonce und Challenge
gehen als ihr Base64-Text in die Nachricht ein, Port und PID dezimal, Ergebnisse sind Base64 mit Auffüllung
(`SessionKeys`, Testvektor in `SessionKeysTest`, derselbe wie im Fenster).

Beenden: "Beenden" in der Oberfläche (`POST /api/desktop/quit`) beendet die App mit Code 0, der Launcher schickt
`exit 0`. Beendet der Benutzer das Programm (Fenster schließen, unter Linux im Browser-Modus "Beenden" im kleinen
Fenster), schickt es `quit`; der Launcher schließt die Standardeingabe der
App, wartet bis zu 20 Sekunden und beendet sie notfalls.

**Fenster schließen:** Vor dem Schließen (X, Alt+F4, unter macOS auch Cmd+Q) fragt das Programmfenster die Seite, denn
ein `beforeunload` gibt es dabei nicht. Es ruft in der Seite `window.__dispofoldClose()` auf (`frontend/src/main.js`):
`true`, wenn die Seite auch beim Verlassen nicht fragt, sonst stellt sie dieselbe Frage wie dort (nicht gespeicherte
Regeln, Eingaben und Bereiche, ab 0.77.0 auch ein nicht gespeichertes Formular einer Person oder der Stammdaten, ab 0.78.0 auch angehakte Personen und Längen der Personenliste, laufende Sicherung oder laufendes Wiederherstellen). Die Antworten gehen an
`POST /__shell/close-answer` (`desktop-shell/src/close.rs`). Meldet sich die Seite 5 Sekunden lang nicht oder ist keine
geladen, schließt das Fenster ohne Frage; eine offene Frage hat keine Frist. Unter macOS gehen Cmd+Q, „Dispofold beenden“ im
Menü und „Beenden“ im Dock denselben Weg (`desktop-shell/src/quit_request.rs`); das Menü ist das übliche von Tauri mit deutschen
Beschriftungen (`desktop-shell/src/mac_menu.rs`, ab 0.78.0). Ohne Frage endet das Programm unter Windows und macOS
beim Abmelden, Neustarten oder Herunterfahren, nicht gespeicherte Eingaben gehen dabei verloren: Für die Frage müsste
Dispofold das System aufhalten, und das tut es nicht (für Windows rät auch
[Microsoft](https://learn.microsoft.com/en-us/windows/win32/shutdown/shutdown-changes-for-windows-vista) davon ab). Die Frage ist Teil des Fensters, also des Installers (ab 0.76.0, im Dock ab 0.77.0, das deutsche Menü ab 0.78.0): ein Update aus dem Programm ersetzt die Programmdatei des Fensters nicht.

**Rechte der Seite im Fenster:** Die Seite darf nur zwei Befehle der Fensterbibliothek (Tauri) aufrufen: unter macOS das
Drucken (`desktop-shell/capabilities/main.json`: `core:webview:allow-print`), weil Tauri dort `window.print()` durch
diesen Befehl ersetzt, und unter macOS und Linux die Größe der Darstellung (`capabilities/zoom.json`:
`core:webview:allow-set-webview-zoom`). Der Selbsttest prüft, dass `alert`, `confirm`, `prompt`, `open` und `print` die des Browsers
sind oder ein bekannter Ersatz.

**Größe der Darstellung:** Strg (macOS: Cmd) mit Plus, Minus und 0 und Strg mit dem Mausrad ändern sie im Fenster, unter
macOS und Linux in Schritten von 20 Prozent, bis die Seite neu lädt; unter Windows macht das WebView2 selbst.

**Webansicht unter macOS:** Das Programmfenster zeigt die Seite in der Webansicht des Systems (WKWebView), die laut
[Tauri](https://v2.tauri.app/reference/webview-versions/) mit den Updates von macOS erneuert wird. macOS 12.3 brachte
[Safari 15.4](https://developer.apple.com/documentation/safari-release-notes/safari-15_4-release-notes) mit, 12.4 Safari 15.5,
12.5 Safari 15.6, 13.0 Safari 16.1, 13.1 Safari 16.2, 13.2 Safari 16.3 und 13.3 Safari 16.4. Ob ein Safari, das unter macOS 12
oder 13 einzeln aktualisiert wurde, auch die Webansicht anderer Programme erneuert, ist nicht belegt; Dispofold rechnet nicht
damit. Ab wann Safari eine Funktion kennt, steht in den Daten von
[MDN](https://github.com/mdn/browser-compat-data): `<dialog>` und `:has()` 15.4, `@container` und `overflow: clip` 16.0,
`color-mix()` 16.2, Lookbehind in regulären Ausdrücken 16.4. Was nach 15.4 kam, braucht einen Ersatz
(`frontend/test/css-fallback.test.js`, `frontend/scripts/bryntum-source.mjs`).

**Dateien ins Fenster ziehen:** Ein Datei-Feld nimmt eine darauf gezogene Datei. An jeder anderen Stelle geschieht
nichts: die Webansicht will die Datei dort öffnen, und das Fenster lässt nur die eigene Adresse zu.

**Downloads:** Das Programmfenster meldet der Seite das Ende jedes Downloads mit dem Ereignis `dispofold-download` oder,
wenn die Datei nicht gespeichert wurde, `dispofold-download-failed` (jeweils `name`, `folder`). Die Seite zeigt beides
an; die Vollsicherung gilt im Programmfenster erst nach der Meldung als erstellt.

### Anmeldung an der App

Jede Anfrage braucht den Header `X-Dispofold-Session: base64(HMAC-SHA256(secret, "session|" + nonce))`, Vergleich
in konstanter Zeit. `nonce` ist der Base64-Text aus der `ready`-Zeile dieses Starts der App; ein Wert aus einem
früheren Start wird abgelehnt, nach einem Neustart rechnet das Programm den Header neu. Es gibt kein Cookie und keinen Schlüssel in einer Adresse; das Geheimnis steht in keiner
Befehlszeile, keiner Umgebungsvariable und keiner Datei. Zusätzlich gilt (`DesktopAuth`):

- Der `Host`-Header muss genau `127.0.0.1:<eigener Port>` sein. Das schützt vor DNS-Rebinding.
- Ein `Origin` muss `dispofold://localhost` oder `http://dispofold.localhost` sein, bei allen Methoden.
- `Sec-Fetch-Site` muss, wenn vorhanden, `same-origin` oder `none` sein.
- Offen sind nur `/q/health/*` und, ohne Session-Header, aber mit den übrigen Prüfungen,
  `POST /api/desktop/challenge` (eine ungültige Challenge gibt `400 desktop.challenge.invalid`).

Ohne gültigen Header antwortet `/api/*` mit `401` (`{"code": "security.desktopLogin", "params": {}, "error":
"..."}`), Seiten mit `401` und einer kurzen Seite "Bitte Dispofold über das Programm öffnen". Fremde Herkunft gibt
`403` (`security.desktopForeign`).

### Meldungen des Launchers

`warning`: `desktop.dataFolder.network`, `desktop.update.refused` (`reason`: der `desktop.bundle.*`-Code, dazu
dessen Parameter), `desktop.update.rolledBack` (`version`), `desktop.version.damaged` (`version`, `reason`),
`desktop.state.damaged`.

`failed`: `desktop.protocol.invalid`, `desktop.launcher.usage`, `desktop.launcher.programDirMissing`,
`desktop.launcher.error` (`type`), `desktop.lock.unsupported`,
`desktop.translocated`, `desktop.dataFolder.unsafe`, `desktop.version.dataNewer` (`version`, `lastStarted`),
`desktop.version.dataNewerPackage` (`version`, `lastStarted`, `command`: die erste Zeile von `PACKAGE_MANAGER`),
`desktop.version.formatNewer` (`version`, `found`: was die App gefunden hat und bis wohin sie es kennt),
`desktop.update.backupFailed` (`version`: die, vor deren erstem Start die Sicherung der Datenbank scheiterte),
`desktop.app.startFailed` (`version`), `desktop.app.crashed` (`version`, `code`).

### Passwort und Datenbank

Das eingegebene Passwort wird mit PBKDF2-HMAC-SHA256 (600 000 Iterationen) und einem zufälligen Salz von
16 Byte gestreckt. Das Salz liegt in `daten/db/dispofold.salt`, also im selben Ordner wie die Datenbank, damit
Sicherungen und Rollback es mitnehmen. Aus den 64 Byte entsteht das H2-Passwort
`"<Dateipasswort> <Benutzerpasswort>"` (beide hexadezimal), Benutzer `sa`. Eine neue Datenbank verlangt
mindestens 12 Zeichen. Das ist ein gespeichertes Format: Wer es ändert, macht bestehende Datenbanken unlesbar.
Fehlt `dispofold.salt` neben einer bestehenden Datenbank, startet die App nicht und sagt das.

**Passwort ändern:** Dispofold beenden, dann `java -jar app/dispofold-launcher.jar --change-password --program-dir <Programmordner>` (fragt das
bisherige und zweimal das neue Passwort in Dialogen oder auf der Konsole; ohne beides `DISPOFOLD_PASSWORD` und
`DISPOFOLD_NEW_PASSWORD`). Die App bekommt beide Passwörter als eine JSON-Zeile auf ihrer Standardeingabe. Der Launcher lässt die App die
geschlossene Datenbank in einer Kopie neu verschlüsseln (neues Salz, H2 `ChangeFileEncryption` und
`ALTER USER`), prüft, dass die Kopie sich mit dem neuen Passwort öffnen lässt, und tauscht erst dann die Ordner.
Bricht der Wechsel zwischen den beiden Umbenennungen ab, holt der nächste Start `daten/db.alt` zurück.

**Es gibt keine Wiederherstellung ohne Passwort.** Ein verlorenes Passwort bedeutet verlorene Daten. Auch die
Sicherungen unter `daten/sicherungen/` sind verschlüsselt, und zwar mit dem Passwort, das beim Anlegen der
Sicherung galt. Nach einem Passwortwechsel brauchen ältere Sicherungen das alte Passwort. Zum Weitergeben von Daten gibt es den Export (siehe `docs/api.md`).

Sichern, Wiederherstellen, den Test einer Wiederherstellung und den Umzug auf einen anderen Rechner beschreibt
[betrieb.md](betrieb.md#umzug-auf-einen-neuen-rechner) Schritt für Schritt: jeweils die Ordner `daten/` und
`versionen/` bei beendetem Programm kopieren.

## Protokolle

| Quelle | Ziel |
|---|---|
| App (Quarkus) | Die App schreibt selbst nach `daten/logs/app-<version>.log` (`quarkus.log.file.*`, vom Launcher in `ProcessRunner.logProperties` gesetzt; die Konsole ist aus). Rotation nach Größe: 10 MB, dazu 4 ältere Dateien (`.1` bis `.4`), nicht beim Start. Alles, was die JVM und `DesktopMain` vor dem Start von Quarkus an stderr schreiben (gescheiterter Start, Passwort, Passwortwechsel, Absturz), hängt der Launcher an `app-<version>.stderr.log`. Format wie im Server-Build (`quarkus.log.console.format`) |
| App, Standardausgabe | nur die `ready`-Zeile für den Launcher, oder `{"type":"newerData","found"}`, wenn die App Daten einer neueren Version ablehnt (`StoredVersionCheck`, `found`: was sie gefunden hat, für die Meldung `desktop.version.formatNewer`); andere Zeilen verwirft er (`app stdout: line ignored` auf seiner stderr) |
| Launcher (`--shell`) | stdout ist das Zeilenprotokoll, `System.out` ist auf stderr umgelenkt. Seine stderr erbt das Programmfenster |
| Programmfenster | stderr mit dem Präfix `[window]`. Unter Windows ist das Release-Build eine GUI-Anwendung (`windows_subsystem = "windows"`) ohne Konsole, die Ausgabe geht verloren. Unter Linux und macOS sieht man sie beim Start im Terminal |
| `--change-password` | Dialoge, ohne Bildschirm stderr und Konsole (`SystemUi`); die Meldungen stehen in `daten/logs/app-<version>.stderr.log` |

Meldungen an den Benutzer (`warning`, `failed`) nennen bei einem Absturz, einem gescheiterten Start, einem
zurückgenommenen Update und einem gescheiterten Passwortwechsel die Dateien `daten/logs/app-<version>.log` und `app-<version>.stderr.log`
(`Supervisor`). Ins Protokoll kommen nur interne Ids und Codes, keine Namen und keine Inhalte von Anfragen; das
Geheimnis und die Passwörter gehen nur über stdin (der Launcher entfernt `DISPOFOLD_PASSWORD` und
`DISPOFOLD_NEW_PASSWORD` aus der Umgebung der App). Wo die Ordner je System liegen und wie man Protokolle
weitergibt: [betrieb.md](betrieb.md#protokolle-des-desktop-programms).

## REST-Erweiterungen (nur Desktop, Rolle `planner`)

| Methode | Pfad | Antwort |
|---|---|---|
| `GET` | `/api/me` | zusätzlich `"desktop": true` (im Server-Build `false`) |
| `POST` | `/api/desktop/quit` | `204`, danach beendet sich die App (Code 0) und mit ihr der Launcher |
| `GET` | `/api/desktop/update?check=true\|false` | `{ "current", "source", "checkOnStart", "available": { "version", "notes", "title", "url" } \| null, "error", "errorCode", "errorParams", "ask", "releases", "flatpak", "packageManager" }` (die drei `error*` sind `null` ohne Fehler; `title` und `url`, die https-Seite des Release, nur von einer Releases-API; `flatpak` und `packageManager` siehe [Updates von außen](#programmordner)) |
| `PUT` | `/api/desktop/update/settings` | Body `{ "source": "...", "checkOnStart": bool }`, Antwort die gespeicherten Einstellungen. `400` bei ungültiger Quelle |
| `POST` | `/api/desktop/update/install` | lädt das neueste Update der Quelle, prüft es, `202 { "version" }`, dann Neustart (Code 3). `400` mit Grund |
| `POST` | `/api/desktop/update/file` | Body: die Update-Datei (`application/octet-stream`, bis 1 GiB), sonst wie `install` |

`check=false` liest nur die Einstellungen, `check=true` fragt die Quelle. Ist die Quelle nicht erreichbar, steht
der Grund in `errorCode` und `errorParams` (deutscher Ersatztext in `error`). Fehler von `settings`, `install` und
`file` haben die Form `{ "code", "params", "error" }` mit Codes `desktop.update.*` und `desktop.bundle.*` (Liste
in `docs/api.md`, Abschnitt "Fehlercodes"). Weder Codes noch Texte enthalten Pfade oder Meldungen von
Ausnahmen. Die Oberfläche zeigt ihn beim automatischen Prüfen nicht an.

Die Update-Quelle ist eine http(s)-Adresse oder ein Ordner. Eingebaut ist keine Quelle: Solange keine
eingetragen ist, stellt das Programm keine Verbindung ins Netz her, und `check=true` antwortet mit dem Fehlercode
`desktop.update.noSource`. Eine leere Quelle in den Einstellungen schaltet die Prüfung wieder ab.

**Zustimmung beim ersten Start:** Hat `einstellungen.json` noch kein `update.source` (neue Installation, oder ein
Update aus einer Version, in der nie gespeichert wurde), ist `ask` `true`. Die Oberfläche fragt dann einmal „Soll
Dispofold automatisch nach neuen Versionen suchen?“ (Ja vorausgewählt, Esc gilt nicht als Antwort) und speichert
die Antwort mit `PUT update/settings`: Ja als `{ "source": <releases>, "checkOnStart": true }`, Nein als
`{ "source": "", "checkOnStart": true }`. `releases` ist die Releases-API des Projekts
(`dispofold.update-check.url`, `https://api.github.com/repos/mschabhuettl/dispofold/releases/latest`). Jede
gespeicherte Quelle zählt als Antwort, auch eine leere oder eine eigene Adresse oder ein Ordner; gefragt wird dann
nicht mehr, und nichts wird überschrieben. Vor der Antwort fragt die Oberfläche nur `check=false` ab, das nie
ins Netz geht. Danach sucht sie bei jedem Start einmal mit `check=true`, wenn eine Quelle eingetragen und
`checkOnStart` an ist, und zeigt eine neuere Version als Hinweis mit „Jetzt installieren“ (dieselbe Installation
wie unter Einstellungen > Updates). Die Suche des Server-Builds (`ReleaseCheck`, `/api/release`) gibt es im
Desktop-Build nicht.

- **Adresse:** eine Releases-API im Format von GitHub (Gitea liefert dasselbe Format), entweder ein einzelnes Release (`.../releases/latest`)
  oder eine Liste davon. Aus `tag_name` wird die Version gelesen (mit oder ohne `v`), `body` sind die Notizen.
  Das Asset `dispofold-<version>-update.zip` wird geladen.
- **Ordner:** die neueste Datei `dispofold-<version>-update.zip` darin, zum Beispiel auf einem Netzlaufwerk.

Versionen aus der `bad`-Liste des Launchers werden nicht angeboten und nicht angenommen.

**Ordnerdialog für Erweiterungen:** `POST /__shell/pick-folder` beantwortet das Programmfenster selbst. Es öffnet
den Ordnerdialog des Systems und gibt einen gewählten Ordner im Backend frei (`POST /api/files/roots` mit der
Kopfzeile `X-Dispofold-Picked`, die es aus Anfragen der Seite entfernt), dann antwortet es mit `{ "id" }`, ohne
Wahl mit `{ "id": null }`. Gewählte Ordner stehen in der Datenbank und bleiben freigegeben (siehe
`docs/plugins.md`).

## Updates

### Format

`dispofold-<version>-update.zip` enthält:

```
bundle.json        { "version": "x.y.z", "files": { "<pfad unter app/>": "<sha256 hex>", ... } }
bundle.json.sig    Base64-Ed25519-Signatur über die exakten Bytes von bundle.json
app/...            die Quarkus-App des Desktop-Builds (platformunabhängig)
```

Laufzeit und Launcher ändern sich nur mit einem neuen Installer oder ZIP.

### Prüfung

Die Prüfung steckt in `BundleVerifier`. Die App verwendet sie vor dem Ablegen in `eingang/`, der Launcher beim
Entpacken und vor jedem Start einer installierten Version.

- Die Signatur wird mit dem einkompilierten öffentlichen Schlüssel (`BundleVerifier.PUBLIC_KEY`) geprüft.
  Ein Property oder eine Umgebungsvariable dafür gibt es nicht.
- Jede Datei unter `app/` muss ihren SHA-256-Wert haben. Es darf keine Datei fehlen, keine dazukommen, und es
  darf keine Verknüpfungen oder Sonderdateien geben.
- Die Version muss streng neuer sein als die laufende (`x.y.z`, numerisch). Gleiche oder ältere Versionen sind
  abgelehnt (kein Zurückspielen).
- Beim Entpacken gilt:
  - Erlaubt sind nur `bundle.json`, `bundle.json.sig` und `app/**`.
  - Pfade mit `..`, `/` am Anfang, `\` oder `:` sind abgelehnt.
  - Kein Name darf doppelt vorkommen.
  - Höchstens 20 000 Einträge und 1 GiB, gezählt an den tatsächlich gelesenen Bytes.
  - Zuerst werden `bundle.json` und die Signatur im Archiv geprüft (mit Größengrenze), bevor irgendetwas
    entpackt wird. Danach werden nur die in `bundle.json` gelisteten Dateien entpackt und dabei gehasht. Eine
    nicht gelistete Datei bricht die Prüfung ab, bevor etwas geschrieben wird. Die entpackten Dateien werden
    zum Schluss noch einmal geprüft.

### Ablauf

1. Die App legt das geprüfte Update als `versionen/eingang/dispofold-<v>-update.zip` ab und endet mit Code 3.
2. Der Launcher prüft es erneut, entpackt es atomar nach `versionen/<v>/` und kopiert `daten/db` nach
   `daten/sicherungen/vor-<v>-<zeit>/`. Danach setzt er in `state.json` `trial=<v>`. Die Datei in `eingang/`
   wird danach gelöscht, auch wenn sie abgelehnt wurde. Der Grund erscheint als Meldung. Scheitert die Kopie (kein
   Schreibrecht, kein Platz), setzt er `trial` nicht, entfernt eine angefangene Kopie und endet mit
   `desktop.update.backupFailed`; der nächste Start öffnet die bisherige Version.
3. Die Probeversion startet. Wird sie innerhalb von 3 Minuten (`--ready-timeout`) bereit, gilt
   `current=<v>`, `previous=<alt>`. Zuerst wird `state.json` geschrieben, dann werden ältere Versionsordner
   außer `previous` entfernt. Lässt sich ein Ordner nicht löschen (etwa eine Dateisperre unter Windows), läuft
   die neue Version trotzdem weiter, der Ordner wird beim nächsten Update erneut entfernt.
4. Endet sie vorher oder wird sie nicht bereit, stoppt der Launcher sie. Er legt die Datenbank des Fehlstarts
   unter `sicherungen/fehlgeschlagen-<v>-<zeit>/` ab, spielt die Sicherung zurück, trägt `<v>` in `bad` ein und
   startet die vorherige Version. Der Benutzer erhält eine Meldung. Auch hier wird `state.json` vor dem
   Löschen des Versionsordners geschrieben.

Von `vor-*` und `fehlgeschlagen-*` bleiben in `daten/sicherungen/` jeweils die neuesten 5 erhalten
(`--keep-backups <n>`), ältere werden nach jeder neuen Sicherung gelöscht. Andere Ordner dort bleiben unberührt.

Bei jedem Start gilt diese Reihenfolge:

1. die Probeversion
2. `current`, wenn sie neuer ist als die mitgelieferte
3. `previous`
4. die mitgelieferte Version

Eine installierte Version wird vor jedem Start vollständig geprüft. Ist sie beschädigt, wird sie übersprungen.
Versionen aus `bad` werden nie gestartet oder erneut angenommen. Bringt ein neuer Installer eine neuere Version
mit, gewinnt diese.

`lastStarted` ist die letzte Version, die bereit wurde. Die Datenbank hat deren Stand. Daraus folgt:

- **Neue Version:** Vor dem ersten Start einer anderen Version als `lastStarted` sichert der Launcher
  `daten/db` nach `daten/sicherungen/vor-<v>-<zeit>/`. Das gilt auch für die Version eines neuen Installers. Bei
  einer Probeversion ist diese Sicherung schon beim Ablegen entstanden. Scheitert sie, startet die neue Version nicht
  (`desktop.update.backupFailed`), auch beim nächsten Mal nicht, solange die Ursache besteht.
- **Ältere Version:** Eine Version, die älter ist als `lastStarted` oder als die Version in
  `daten/db/dispofold.version` (die höhere zählt), startet nicht. Das kann passieren, wenn
  `current` beschädigt ist und nur eine ältere übrig bleibt. Dann erscheint eine Meldung, man soll mindestens
  `lastStarted` neu installieren. Die Daten bleiben unverändert, eine ältere Version läuft also nie auf einem
  neueren Schema. In einem Paket mit `PACKAGE_MANAGER` (etwa nach `snap revert`) nennt die Meldung dessen Befehl
  (`desktop.version.dataNewerPackage`).

`daten/db/dispofold.version` (ab 0.85.0) schützt Daten, die ohne `versionen/` in eine ältere Version kommen:

- Der Launcher schreibt die Datei nach jedem Start, sobald die App bereit ist, nie vorher. Ein gescheiterter Start,
  auch der einer Probeversion, hinterlässt also nicht seine Version. Ob vor dem ersten Start einer Version eine
  Kopie entsteht, bestimmt weiter nur `lastStarted`.
- Sie liegt in `daten/db` und nicht in `daten`, damit jede Kopie unter `daten/sicherungen/` ihre eigene trägt: Wer eine
  Kopie von vor dem Update zurücklegt, wird nicht wegen der neueren Version abgewiesen. Ein Passwortwechsel nimmt sie mit.
- Fehlt sie (Daten bis 0.84.0), zählt nur `lastStarted`. Ist sie unlesbar, gilt dasselbe, und der Launcher schreibt eine
  Zeile auf die Standardfehlerausgabe: Ein Abweisen würde wegen weniger beschädigter Byte von unversehrten Daten
  aussperren. Lässt sie sich nicht schreiben, läuft die App trotzdem.
- Sie gehört dem Launcher, nicht zum Datenformat: Datensatz, Korrekturdatei und Vollsicherung (`.dfsicherung`) enthalten
  sie nicht.
- Launcher bis 0.84.0 schreiben und lesen sie nicht, auch wenn sie nach einem Update aus dem Programm eine neuere
  App starten: Ein solches Update ersetzt die App, nicht den Launcher.

`state.json` und `einstellungen.json` werden atomar geschrieben: temporäre Datei, `fsync`, dann Umbenennen. Ist
`state.json` trotzdem unlesbar, legt der Launcher sie als `state.json.beschaedigt` beiseite und meldet das. Er
setzt die neueste installierte Version, die die Prüfung besteht, als `current` und `lastStarted` und startet
normal.

### Bekannte Restrisiken

- **Gerätenamen unter Windows:** Signatur und Dateiliste werden geprüft, bevor etwas entpackt wird, und nur
  gelistete Dateien werden entpackt (siehe Prüfung). Windows-Gerätenamen wie `CON` oder `LPT1` in Pfaden einer
  signierten Dateiliste sind aber nicht eigens abgefangen; ein solches Update müsste mit dem Release-Schlüssel
  signiert sein.
- **Zeit zwischen Prüfung und Start:** Eine installierte Version wird geprüft, bevor sie startet. Die Jars lädt
  die JVM aber erst danach. Wer in diesem Moment in `versionen/` schreiben kann, kann Dateien tauschen. Das ist
  nur von Bedeutung, wenn andere Benutzer dort Schreibrechte haben, etwa im portablen Betrieb auf einer
  Netzwerkfreigabe.

Exit-Codes der App: 0 beendet, 3 Update abgelegt (Neustart), 4 falsches Passwort, alles andere ist ein Fehler.

### Signieren

Der private Schlüssel liegt nie im Repository. Lokal liegt er unter `~/.config/dispofold/update-signing.key`
(Base64 von PKCS#8-DER, Modus 600), im Release-Workflow im Secret `UPDATE_SIGNING_KEY`. Tests brauchen ihn nie.
Das Release signiert nur die `bundle.json` (`SignTool manifest`) in einem eigenen Job mit openssl
(`scripts/release/sign-update.sh`) und setzt das Paket danach ohne Schlüssel zusammen (`SignTool assemble`,
docs/release.md).

Der öffentliche Schlüssel kommt beim Bauen aus der Maven-Eigenschaft `dispofold.update.public-key` (Vorgabe in
`backend/pom.xml`: der echte Release-Schlüssel). Testbuilds setzen einen eigenen:
`./mvnw package -Dquarkus.profile=desktop -Ddispofold.update.public-key=<Base64 X.509>`.
`scripts/desktop/verify-bundle.sh <update.zip>` prüft eine Update-Datei gegen den Schlüssel im gebauten
`backend/target/dispofold-launcher.jar` (anderer Build: `LAUNCHER_JAR=...`) und endet sonst mit einem Fehler.

```
# Update-Datei aus einem Desktop-Build bauen und signieren
java -cp dispofold-launcher.jar app.dispofold.desktop.update.SignTool bundle <keyfile> backend/target/quarkus-app <version> <ausgabeordner>
# bundle.json einzeln signieren (schreibt bundle.json.sig daneben)
java -cp dispofold-launcher.jar app.dispofold.desktop.update.SignTool sign <keyfile> <bundle.json>
# dasselbe mit openssl, geprüft gegen den öffentlichen Schlüssel (Schlüssel aus der Datei oder UPDATE_SIGNING_KEY)
scripts/release/sign-update.sh <bundle.json> <öffentlicher Schlüssel> [<keyfile>]
# Update-Datei aus bundle.json, Signatur und App-Ordner, ohne Schlüssel (der Ordner muss genau bundle.json ergeben)
java -cp dispofold-launcher.jar app.dispofold.desktop.update.SignTool assemble <bundle.json> <signaturdatei> backend/target/quarkus-app <ausgabeordner>
# prüfen, mit dem einkompilierten Schlüssel oder --key <öffentlicher Schlüssel>
java -cp dispofold-launcher.jar app.dispofold.desktop.update.SignTool verify <update.zip>
# Schlüsselpaar für Tests
java -cp dispofold-launcher.jar app.dispofold.desktop.update.SignTool keygen <privat> <öffentlich>
```

Ein neuer Release-Schlüssel braucht einen neuen Launcher und eine neue App mit dem neuen öffentlichen Schlüssel. Er kommt
also nur mit einem neuen Installer.

## Prüfen

- Unit- und Quarkus-Tests: `cd backend && ./mvnw -B test`. Dazu gehören `BundleVerifierTest`, `SupervisorTest`
  (Zustandsautomat mit simulierter App), `DesktopAuthTest` und `DesktopResourceTest` (Profil `desktop`) sowie
  `ServerBuildTest`.
- Ende-zu-Ende unter Linux oder macOS, ohne Bildschirm: `backend/src/test/desktop/e2e.sh`. Das Skript baut
  0.9.0, 0.9.1 und eine absichtlich kaputte 0.9.2 in einer Kopie und prüft Erststart, Demoimport, Update mit
  erhaltenen Daten, abgelehnte manipulierte Datei (Upload und `eingang/`), Rollback, falsches Passwort und
  Passwortwechsel.
  Teil 1 baut mit `scripts/desktop/package.sh` das deb, entpackt es und lässt den Selbsttest des echten
  Programmfensters laufen (`dispofold --selftest`, unter Xvfb und D-Bus): Passwort, Prüfung der App, Oberfläche,
  Frage nach der Update-Suche (mit Nein beantwortet), Rückfrage beim Beenden (Abbrechen lässt das Programm offen), Funktionen des Browsers nicht ersetzt, Rückfrage beim Schließen des Fensters und beim Beenden des Programms mit nicht gespeicherten Eingaben, Tastatur der Rückfrage (Fokus auf OK, dann Abbrechen; die Tasten selbst drückt der Selbsttest nicht), Demodaten, Planen, Export, Sichern und Wiederherstellen, Beenden. Die Selbsttests der Pakete
  starten danach ein zweites Mal auf einem leeren Datenordner und stellen dort die Sicherung des ersten Laufs wieder her (derselbe Plan muss da sein). Das Passwort des Selbsttests ist
  zufällig; `DISPOFOLD_SELFTEST_PASSWORD` (mindestens 12 Zeichen) legt es fest, damit ein späterer Start den Datenordner öffnen kann. Die Variable
  ist nur für die Selbsttests der Pakete da und nie für echte Daten zu setzen; ohne `--selftest` beachtet das Programm sie nicht.
  Ebenso nur für diese Selbsttests: `DISPOFOLD_SELFTEST_OPEN_EXISTING=<result.json eines früheren Laufs>` öffnet mit demselben festen Passwort
  den Datenordner, den dieser Lauf hinterlassen hat (der Weg eines Updates: erster Lauf mit der alten, zweiter mit der neuen Version). Statt der
  Demodaten prüft der Lauf, dass der Plan die Bewertung aus dem früheren Ergebnis hat, die Frage nach der Update-Suche nicht noch einmal kommt und
  die automatische Kopie `daten/sicherungen/vor-<Version>-*` genau dann entsteht, wenn eine andere Version die Daten zuletzt gestartet hat; danach
  plant, exportiert und sichert er wie sonst. Das neue Ergebnis gehört in einen anderen Ordner. Scheitert der Start, zeigt ein Selbsttest kein Fenster, das auf einen Klick wartet:
  Der Schritt `launcher` im Ergebnis nennt den Code und den Text des Fensters, das Programm endet mit 1. So prüft `scripts/desktop/test-newer-data.ps1` in der CI unter Windows,
  dass das Programm Daten einer neueren Version ablehnt und die Datenbank gleich bleibt; das Fenster selbst prüft das Skript nicht. Der Schritt `backup and restore` prüft auch den
  Dateinamen der Sicherung (mit `Z`). Teil 2 prüft, was der
  Selbsttest nicht abdeckt (Updates, manipulierte Datei, Rollback, falsches Passwort, Passwortwechsel, abgelehnte Host-, Origin- und Session-Header, unter Linux ein
  Datenordner auf einem echten Dateisystem ohne Sperren: `backend/src/test/desktop/no-lock.py` hängt es ohne Root-Rechte über FUSE ein); dort spielt
  `backend/src/test/desktop/ShellDriver.java` das Fenster über das Zeilenprotokoll. Das deb zu bauen braucht
  mehrere GB: `TMPDIR` auf eine Platte legen; `DISPOFOLD_E2E_DEB=<deb>` nimmt ein fertiges deb.
  Es erzeugt bei jedem Lauf ein Wegwerf-Schlüsselpaar und baut die Testversionen mit dessen öffentlichem
  Schlüssel; der Release-Schlüssel wird nicht gebraucht. Es braucht `java`, `jq`, `zip`, `unzip`, `curl`,
  `rsync`, unter Linux `python3` und `fusermount3` (Paket `fuse3`), und ein gebautes `frontend/dist`. Fehlt etwas, schlägt es fehl. Mit `KEEP=1` bleibt der
  Arbeitsordner erhalten.
