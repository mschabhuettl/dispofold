# Flatpak

Dispofold gibt es für Linux auch als Flatpak: das Desktop-Programm in einer Sandbox, mit Java und allem, was es
braucht. Die Laufzeit (GNOME 51 von Flathub) teilt es sich mit anderen Flatpak-Programmen. Die App-ID lautet
`io.github.mschabhuettl.Dispofold`.

## Installieren

Voraussetzung ist Flatpak mit dem Flathub-Remote. Viele Distributionen bringen das mit. Sonst gibt es die
Anleitung für die eigene Distribution unter <https://flathub.org/setup>.

1. Von der Release-Seite die Datei `dispofold-<version>-x86_64.flatpak` laden. Für ARM-Rechner gibt es
   `dispofold-<version>-aarch64.flatpak`. Die Prüfsummen stehen in `dispofold-<version>-flatpak-SHA256SUMS.txt`:

   ```sh
   sha256sum -c --ignore-missing dispofold-<version>-flatpak-SHA256SUMS.txt
   ```

2. Installieren, nur für den eigenen Benutzer:

   ```sh
   flatpak install --user dispofold-<version>-x86_64.flatpak
   ```

   Flatpak lädt dabei die GNOME-Laufzeit von Flathub, falls sie noch nicht da ist (rund 450 MB).

3. Starten: im Programmmenü „Dispofold“, oder im Terminal mit `flatpak run io.github.mschabhuettl.Dispofold`.

### Aus dem Dispofold-Repository (ab Version 0.53.0)

Ab Version 0.53.0 gibt es Dispofold auch aus einem eigenen, signierten Flatpak-Repository. Dann kommen neue
Versionen mit `flatpak update`, ohne Bundle von der Release-Seite. Installieren, nur für den eigenen Benutzer:

```sh
flatpak install --user https://mschabhuettl.github.io/dispofold/flatpak/dispofold.flatpakref
```

Das richtet die Quelle `dispofold` ein, mit dem Signaturschlüssel des Projekts (Fingerabdruck
`D7A0 D622 4068 5C1B F8F6 3319 2681 44A2 7B1B C61E`), und lädt die GNOME-Laufzeit von Flathub, falls sie noch nicht
da ist. Das Repository hält die letzten drei Versionen.

## Erster Start

Wie bei den anderen Paketen fragt Dispofold beim ersten Start nach einem Passwort für die Datenbank. Ohne dieses
Passwort sind die Daten nicht lesbar; es gibt keinen Weg, es zurückzuholen. Danach ist die Datenbank leer. Der
[Schnellstart](anleitung/schnellstart.md) führt mit Demodaten durch einen ganzen Monat.

Die Oberfläche erscheint im Programmfenster, nicht im Browser (siehe [Grenzen](#grenzen)).

## Wo die Daten liegen

Alles, was Dispofold speichert, liegt im Ordner der App, `~/.var/app/io.github.mschabhuettl.Dispofold/`:

```text
data/dispofold/daten/       verschlüsselte Datenbank, Sicherungen vor Versionswechseln, Protokolle
data/dispofold/versionen/   state.json: welche Version zuletzt lief
data/app.dispofold/         Daten der Oberfläche (WebKit), etwa die zuletzt gewählte Ansicht
```

Der Rest des Benutzerordners ist für Dispofold nicht sichtbar. Ausnahmen:

- **Exporte** (Excel, CSV, JSON) landen im Ordner „Downloads“. Hat der Rechner keinen solchen Ordner
  eingerichtet, landen sie in `data/exporte/` im Ordner der App.
- **Importe** und Ordner wählt man im Dateidialog. Dispofold sieht dann nur, was dort gewählt wurde.

## Sichern

Am einfachsten mit der Vollsicherung im Programm: eine verschlüsselte Datei mit allen Daten, die sich auch in einer
anderen Ausgabe wiederherstellen lässt (siehe [Sicherung](anleitung/sicherung.md)). Wer stattdessen den ganzen Ordner
der App sichern will, beendet Dispofold und kopiert ihn:

```sh
cp -a ~/.var/app/io.github.mschabhuettl.Dispofold ~/dispofold-sicherung-$(date +%F)
```

Die Kopie bleibt verschlüsselt. Zum Zurückspielen wird sie bei beendetem Programm wieder an dieselbe Stelle
kopiert. Danach gilt das Passwort, das beim Sichern galt.

## Aktualisieren

Das Programm aktualisiert sich nicht selbst. Aus dem Dispofold-Repository (ab Version 0.53.0) kommen neue Versionen
mit der Softwareverwaltung (etwa GNOME Software oder Discover) oder mit:

```sh
flatpak update --user io.github.mschabhuettl.Dispofold
```

Wer aus einem Bundle installiert hat, wechselt einmal auf das Repository; der Ordner der App mit den Daten bleibt
dabei erhalten:

```sh
flatpak remote-add --user --if-not-exists dispofold https://mschabhuettl.github.io/dispofold/flatpak/dispofold.flatpakrepo
flatpak install --user --reinstall dispofold io.github.mschabhuettl.Dispofold
```

Ohne das Repository kommt eine neue Version als neues Bundle von der Release-Seite:

```sh
flatpak install --user --reinstall dispofold-<version>-x86_64.flatpak
```

`--reinstall` ersetzt das installierte Programm; der Ordner der App mit den Daten bleibt dabei erhalten. Unter
„Einstellungen“, „Updates“ stehen zu Updates nur die installierte Version und dieser Hinweis. Dispofold sucht in der Sandbox
nicht nach neuen Versionen, denn es hat dort kein Netz. Ebenso hält es das Paket `dispofold-bin` aus dem AUR; dort
kommen neue Versionen mit `yay -Syu dispofold-bin` (siehe [Arch Linux](betrieb.md#arch-linux-aur)).

Vor dem ersten Start einer neuen Version legt Dispofold wie sonst eine Sicherung der Datenbank in
`daten/sicherungen/` an.

## Deinstallieren

```sh
flatpak uninstall --user io.github.mschabhuettl.Dispofold
```

Der Datenordner bleibt dabei erhalten. `flatpak uninstall --user --delete-data io.github.mschabhuettl.Dispofold`
löscht ihn mit. Vorher sichern, denn die Daten sind dann weg. Die Quelle aus dem Dispofold-Repository entfernt
`flatpak remote-delete --user dispofold`.

## Berechtigungen

| Berechtigung | Wofür |
|---|---|
| `--socket=wayland`, `--socket=fallback-x11`, `--share=ipc` | das Programmfenster (X11 nur ohne Wayland) |
| `--device=dri` | Grafikbeschleunigung für die Oberfläche (WebKitGTK) |
| `--filesystem=xdg-download` | Exporte in den Ordner „Downloads“ |
| kein Netz | Programm und Backend sprechen nur über das Loopback der Sandbox miteinander |
| kein Zugriff auf den Benutzerordner | Importe und Ordner über den Dateidialog (Portal) |

Auf dem Sitzungsbus besitzt das Programm nur den Namen `io.github.mschabhuettl.Dispofold.SingleInstance`. Damit
holt ein zweiter Start das offene Fenster nach vorne.

## Grenzen

- **Kein Browser-Modus.** Das Programm zeigt die Oberfläche im Fenster. Der Browser des Rechners erreicht die Sandbox
  ohne Netz nicht. Auf Rechnern ohne Grafikbeschleunigung läuft das Fenster spürbar langsamer als ein Browser. Dann
  ist das deb- oder rpm-Paket die bessere Wahl, es öffnet dort von selbst den Browser. `--browser` ändert im Flatpak
  nichts. Bleibt das Fenster mit einem Grafiktreiber leer:
  `flatpak run --env=WEBKIT_DISABLE_DMABUF_RENDERER=1 io.github.mschabhuettl.Dispofold`.
- **Keine Updates aus dem Programm,** sondern aus dem Dispofold-Repository oder als Bundle, siehe oben. Signierte Update-Dateien lassen sich im Flatpak nicht einspielen.
- **Netzlaufwerke** sieht das Programm nur, wenn sie im Dateidialog gewählt werden.
- **Daten aus einer anderen Installation** (deb oder rpm) übernimmt das Flatpak nicht von selbst. Bei beendeten
  Programmen den ganzen Ordner `~/.local/share/dispofold/` (mit `daten/` und `versionen/`) nach
  `~/.var/app/io.github.mschabhuettl.Dispofold/data/dispofold/` kopieren. Das Flatpak muss dieselbe oder eine
  neuere Version sein als die zuletzt benutzte. Sonst startet es nicht und sagt das, denn eine ältere Version
  könnte die Daten einer neueren nicht sicher lesen.

## Bauen

Das Manifest `flatpak/io.github.mschabhuettl.Dispofold.yml` baut alles aus den Quellen: das Interface mit npm, das
Backend mit Maven, das Programmfenster mit Cargo und die Java-Laufzeit mit jlink aus der OpenJDK-21-Erweiterung des
SDK. Der Bau selbst läuft ohne Netz. Alle Abhängigkeiten stehen vorher als Quellen mit Prüfsumme fest:

```sh
flatpak/generate-sources.sh   # Listen der Abhängigkeiten nach flatpak/generated/ (braucht Netz)
flatpak/build.sh              # Laden, Bau ohne Netz, Lint, Bundle nach flatpak/out/
flatpak/smoke-test.sh flatpak/out/dispofold-<version>-x86_64.flatpak smoke   # Selbsttest in einer leeren Installation
```

`generate-sources.sh` erzeugt drei Listen:

- Maven: eigenes Skript `flatpak/maven-sources.py`. Das Werkzeug von flatpak-builder-tools kennt Maven nicht.
- npm und Cargo: flatpak-node-generator und flatpak-cargo-generator von flatpak-builder-tools, auf einen festen
  Commit gepinnt.

`build.sh` braucht Flatpak mit dem Flathub-Remote und die App `org.flatpak.Builder` von Flathub. Aus ihr kommen
`flatpak-builder` und `flatpak-builder-lint`, mit den Optionen, mit denen Flathub selbst baut. Eine Ausnahme: Die
Screenshots behalten in den AppStream-Daten die Adressen aus der Metainfo-Datei, statt auf `dl.flathub.org/media`
umgeschrieben zu werden; dort liegen Bilder nur für Programme auf Flathub. Der Lint des Repositorys läuft darum mit
den zwei Ausnahmen aus `flatpak/lint-exceptions.json`, und `build.sh` prüft, dass jede Screenshot-Adresse antwortet.
Auf Flathub spiegelt der Bau die Screenshots selbst; die Datei gehört nicht zur Einreichung. Die CI baut das Flatpak bei jedem Push, das Release legt die Bundles
mit ihrer Prüfsummendatei dazu.

Die Liste der Releases in `flatpak/io.github.mschabhuettl.Dispofold.metainfo.xml` kommt aus `CHANGELOG.md`. Beim
Versionswechsel `flatpak/releases.py --write` laufen lassen. Die CI prüft mit `--check`, dass beide übereinstimmen.

## Einreichung bei Flathub

Dispofold ist noch nicht auf Flathub. Die Einreichung macht der Inhaber des Repositorys selbst. So geht sie
(Stand der Flathub-Dokumentation, <https://docs.flathub.org/docs/for-app-authors/submission>):

1. **Voraussetzungen prüfen.** Flathub nimmt nur Programme, die der Einreicher selbst entwickelt oder mit Zustimmung
   der Entwickler einreicht. Das ist hier erfüllt. Die App-ID `io.github.mschabhuettl.Dispofold` gehört zum
   GitHub-Konto `mschabhuettl`, eine eigene Domain ist nicht nötig.
2. **Repository vorbereiten.** Auf GitHub `flathub/flathub` forken, dabei „Copy the master branch only“
   *abwählen*, und im Fork einen Branch vom Branch `new-pr` anlegen (nicht von `master`).
3. **Dateien hinzufügen** (im Wurzelordner des Branches):
   - `io.github.mschabhuettl.Dispofold.yml`: das Manifest aus `flatpak/`. Die Quelle `type: dir` wird ersetzt durch
     ```yaml
     - type: git
       url: https://github.com/mschabhuettl/dispofold.git
       tag: v<version>
       commit: <Commit des Tags>
     ```
     Die drei Pfade `generated/…-sources.json` zeigen auf die Dateien daneben.
   - `maven-sources.json`, `node-sources.json`, `cargo-sources.json`: von `flatpak/generate-sources.sh` am Tag
     erzeugt.
   - `flathub.json` mit `{"only-arches": ["x86_64", "aarch64"]}`.
   Metainfo- und Desktop-Datei bleiben im Projekt-Repository und kommen über die git-Quelle in den Bau.
4. **Lokal prüfen:** im Branch `flatpak run --command=flathub-build org.flatpak.Builder --install
   io.github.mschabhuettl.Dispofold.yml`, dann
   `flatpak run --command=flatpak-builder-lint org.flatpak.Builder manifest io.github.mschabhuettl.Dispofold.yml`
   und `… repo repo`. Danach das Programm starten und einen Monat mit den Demodaten planen.
5. **Pull Request** gegen den Branch `new-pr` von `flathub/flathub` öffnen, Titel
   „Add io.github.mschabhuettl.Dispofold“. Den Bau startet ein Kommentar `bot, build` im Pull Request.
6. **Review.** Die Prüfer achten vor allem auf
   - die Berechtigungen (siehe [Berechtigungen](#berechtigungen); jede einzelne begründen),
   - Metainfo: Beschreibung, Screenshots, Releases, Lizenz, Inhaltsbewertung,
   - den Bau ohne Netz aus gepinnten Quellen,
   - die Liste der Bryntum-Pakete (Community-Ausgabe, MIT) und die übrigen Lizenzen in `THIRD_PARTY.md`.
   Rückfragen kommen als Kommentare im Pull Request.
7. **Nach der Aufnahme** legt Flathub das Repository `flathub/io.github.mschabhuettl.Dispofold` an, mit
   Schreibrecht für den Einreicher. Jede neue Version ist dort ein Pull Request mit neuem Tag, Commit und neu
   erzeugten Quellenlisten.
8. **App-ID bestätigen:** im Flathub-Portal mit dem GitHub-Konto `mschabhuettl` anmelden und unter „Developer
   portal“ die App als „verified“ beantragen. Flathub prüft die ID über die Anmeldung am GitHub-Konto.

Ist das Programm auf Flathub, trägt die Release-Seite einen Hinweis darauf, und das Bundle auf der Release-Seite
kann bleiben oder entfallen.
