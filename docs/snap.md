# Snap

Dispofold gibt es für Linux auch als Snap: das Desktop-Programm mit Java und allem, was es braucht, streng
abgeschottet (strict confinement). GTK und WebKitGTK für das Programmfenster kommen aus der GNOME-Laufzeit
`gnome-46-2404`, die snapd beim Installieren mitlädt und mit anderen Snaps teilt. Es gibt den Snap für amd64 und
arm64. Er enthält dasselbe Programm wie das deb des Release und ist rund 100 MB groß.

## Installieren

**Aus dem Snap Store:** ab 0.59.0 im Kanal `edge`, seit 0.63.0 auch in `stable`:

```sh
sudo snap install dispofold
```

Neue Versionen kommen zuerst in den Kanal `edge` (`sudo snap install dispofold --edge`) und werden nach dem
Test auf einem echten System von Hand nach `stable` gesetzt. snapd hält einen so installierten Snap von selbst aktuell.

**Aus der Datei des Release:**

1. Von der Release-Seite `dispofold_<version>_amd64.snap` laden (ARM-Rechner: `dispofold_<version>_arm64.snap`).
   Die Prüfsummen stehen in `dispofold-<version>-snap-SHA256SUMS.txt`:

   ```sh
   sha256sum -c --ignore-missing dispofold-<version>-snap-SHA256SUMS.txt
   ```

2. Installieren:

   ```sh
   sudo snap install --dangerous ./dispofold_<version>_amd64.snap
   ```

   `--dangerous` heißt: snapd prüft keine Signatur des Store. Die Prüfsumme oben belegt nur, dass die Datei
   unverändert angekommen ist, nicht, wer sie gebaut hat. Ein so installierter Snap bekommt keine Updates von
   selbst.

   Auch aus der Datei braucht die Installation den Snap Store: snapd lädt von dort die Basis `core24` und die
   Laufzeiten `gnome-46-2404`, `mesa-2404` und `gtk-common-themes`, falls sie noch nicht da sind.

3. Starten: im Programmmenü „Dispofold“, oder im Terminal mit `dispofold`.

**Ohne Netz** (nicht von der CI geprüft): Auf einem Rechner mit Netz und derselben Architektur die vier Snaps laden,
jeweils mit ihrer Signatur (`.assert`):

```sh
snap download core24
snap download gnome-46-2404
snap download mesa-2404
snap download gtk-common-themes
```

Auf dem Zielrechner für jeden zuerst die Signatur, dann den Snap, zuletzt Dispofold:

```sh
sudo snap ack core24_<rev>.assert && sudo snap install core24_<rev>.snap
# genauso gnome-46-2404, mesa-2404 und gtk-common-themes
sudo snap install --dangerous ./dispofold_<version>_amd64.snap
snap connections dispofold
```

In `snap connections dispofold` müssen die Zeilen `content[...]` einen Anbieter (Spalte „Slot“) haben, sonst
verbinden, etwa `sudo snap connect dispofold:gnome-46-2404 gnome-46-2404:gnome-46-2404`.

## Aktualisieren

Das Programm aktualisiert sich im Snap nicht selbst. Es fragt nicht nach der Update-Suche, sucht nicht und nimmt
keine Update-Dateien. Unter **Einstellungen > Updates** steht „snap refresh dispofold (aus dem Snap Store), sonst
die neue Snap-Datei installieren“, denn es gibt zwei Fälle:

- **Aus dem Store installiert:** `sudo snap refresh dispofold` (snapd macht das auch von selbst).
- **Aus der Datei installiert:** Die Datei der neuen Version genauso installieren; `snap refresh` tut hier nichts.
  Gibt es Dispofold später im Store, stellt `sudo snap refresh --amend dispofold` die Installation auf den Store um.

## Daten

Die Daten liegen im gemeinsamen Ordner des Snaps, für alle Revisionen derselbe:
`~/snap/dispofold/common/.local/share/dispofold`. Darin wie bei den anderen Linux-Varianten `daten/` (verschlüsselte
Datenbank, Sicherungen, Protokolle unter `daten/logs`) und `versionen/`.

- **Neue Revision** (Update oder neue Datei): Die Daten bleiben, wo sie sind; snapd kopiert sie nicht. Vor dem ersten
  Start einer neuen Version sichert das Programm die Datenbank nach `daten/sicherungen/vor-<version>-<zeit>/` (die
  neuesten 5 bleiben), wie bei den anderen Varianten.
- **Zurück:** `sudo snap revert dispofold` startet wieder die vorige Revision, nimmt die Daten aber nicht zurück. Hat
  die neuere Version sie schon geöffnet, startet die ältere nicht, sondern meldet, dass die Daten zuletzt mit der
  neueren Version verwendet wurden, und nennt den Befehl von oben; die Daten bleiben unverändert. Weiter geht es
  dann mit der neueren Version: aus dem Store `sudo snap refresh dispofold`, aus der Datei
  `sudo snap revert dispofold --revision <neuere Revision>` (`snap list --all dispofold` zeigt sie) oder die neue
  Datei noch einmal installieren. Wer wirklich mit dem alten Stand weiter
  will, braucht eine Kopie von `daten` und `versionen` von vor dem Update (siehe
  [Zurück zur vorigen Version von Hand](betrieb.md#updates)); Eingaben seit der Kopie fehlen dann. Die CI prüft
  beides: snapd lässt die Daten beim Zurückgehen unverändert, und die ältere Revision lehnt sie ab.
- **Warum nicht je Revision:** snapd kann die Daten auch je Revision halten (`~/snap/dispofold/<Revision>`). Dann
  kopiert es bei jedem Update den ganzen Ordner samt Sicherungen und Protokollen und behält eine Kopie je Revision.
  Ein Update bei laufendem Programm könnte die Datenbank teilen: Das laufende Programm schreibt weiter in die alte
  Revision, ein zweiter Start liefe in der neuen, weil auch die Sperre je Revision läge. Und `snap revert` setzte
  still auf den Stand vor dem Update zurück: Ein danach erstellter oder ausgegebener Plan wäre ohne Hinweis weg. Im
  gemeinsamen Ordner liegt auch die Sperre, so verliert niemand still Daten.
- **Entfernen:** `sudo snap remove dispofold` löscht den Ordner, legt aber vorher eine Sicherung an
  (Schnappschuss). `snap saved` zeigt sie, `sudo snap restore <Nummer>` holt sie nach einer neuen Installation
  zurück, `sudo snap forget <Nummer>` löscht sie. snapd behält solche Schnappschüsse standardmäßig 31 Tage.
  `sudo snap remove --purge dispofold` entfernt ohne Schnappschuss, die Daten sind dann weg. Die CI prüft beides.

Ein zweiter Start, während Dispofold schon läuft, holt das offene Fenster nicht nach vorn (dafür bräuchte der Snap
einen eigenen Namen auf dem Sitzungsbus, den er nicht beantragt). Er trifft auf die Sperre des Datenordners und zeigt
den Dialog „Dispofold läuft bereits mit diesem Datenordner. Bitte das schon geöffnete Fenster verwenden.“; nach dem
Schließen endet er. Die CI prüft das mit einem Bildschirmfoto.

## Ordner und Dateien

Der Snap ist abgeschottet: Ohne Weiteres liest und schreibt er nur im Benutzerordner (ohne versteckte Ordner wie
`~/.config`). Von den Netz-Verbindungen hat er nur `network-bind`, weil das Programmfenster mit seiner Anwendung auf
`127.0.0.1` spricht; `network` fehlt, denn im Snap braucht das Programm kein Netz nach außen (keine Update-Suche).

- **Ordner wählen** (etwa für den Import aus dem alten Programm, siehe [Erweiterungen](plugins.md)) öffnet die
  Dateiauswahl des Desktops über das Portal (`xdg-desktop-portal`). Das ist der Normalweg, auch für Ordner außerhalb
  des Benutzerordners: Was dort gewählt wird, gibt das Portal dem Programm frei.
- Ordner unter `/media` und `/mnt` (USB-Stick, eingehängte Laufwerke) gehen auch ohne Portal, nach einer einmaligen
  Verbindung von Hand:

  ```sh
  sudo snap connect dispofold:removable-media
  ```

  Ohne diesen Befehl ist die Verbindung aus; der Snap beantragt sie nicht automatisch.

**Was geprüft ist:** Die CI baut den Snap auf amd64 und arm64, installiert ihn ohne Store und startet das Programm
mit seinem Selbsttest. Sie prüft die Update-Angabe, den Datenordner eines normalen Starts, den zweiten Start,
`snap revert` und das Entfernen (siehe oben). Auf einem Branch nimmt sie dafür das deb des letzten veröffentlichten
Release; was ein Branch am Programm selbst ändert, läuft im Snap also erst mit dem nächsten Release.

Nicht geprüft:

- das Lesen eines Ordners außerhalb des Benutzerordners über das Portal: Auf den Rechnern der CI gibt es keine
  Desktop-Sitzung mit Portal und Dateiauswahl;
- wohin Exporte fallen (gedacht ist der Ordner „Downloads“);
- die Installation ohne Netz;
- ein Start auf einem echten Desktop (Grafik, Eingabemethoden).

Das ist auf einem echten Desktop zu prüfen.
