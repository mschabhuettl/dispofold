# Snap

Dispofold gibt es für Linux auch als Snap: das Desktop-Programm mit Java und allem, was es braucht, streng
abgeschottet (strict confinement). GTK und WebKitGTK für das Programmfenster kommen aus der GNOME-Laufzeit
`gnome-46-2404`, die snapd beim Installieren mitlädt und mit anderen Snaps teilt. Es gibt den Snap für amd64 und
arm64. Er enthält dasselbe Programm wie das deb des Release und ist rund 100 MB groß.

## Installieren

**Aus dem Snap Store:** noch nicht. Bis zur ersten Veröffentlichung dort gibt es den Snap nur als Datei im Release
(ab der ersten Version mit Snap).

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

   `--dangerous` heißt: snapd prüft keine Signatur des Store, die Prüfsumme oben ist die einzige Prüfung. Ein so
   installierter Snap bekommt keine Updates von selbst.

3. Starten: im Programmmenü „Dispofold“, oder im Terminal mit `dispofold`.

## Aktualisieren

Das Programm aktualisiert sich im Snap nicht selbst. Es fragt nicht nach der Update-Suche, sucht nicht, nimmt keine
Update-Dateien, und unter **Einstellungen > Updates** steht `snap refresh dispofold`. Aus dem Store kommen die
Updates mit `snap refresh` (snapd macht das auch von selbst). Aus der Datei installiert: die Datei der neuen Version
genauso installieren.

## Daten

Die Daten liegen im Ordner des Snaps, je Revision:
`~/snap/dispofold/<Revision>/.local/share/dispofold` (der Ordner `current` zeigt auf die laufende Revision). Darin
wie bei den anderen Linux-Varianten `daten/` (verschlüsselte Datenbank, Sicherungen, Protokolle unter
`daten/logs`) und `versionen/`.

- **Neue Revision** (Update oder neue Datei): snapd kopiert den Ordner der bisherigen Revision in den der neuen und
  behält die vorige Revision mit ihrem Ordner (wie viele, legt `refresh.retain` fest).
- **Zurück:** `sudo snap revert dispofold` startet wieder die vorige Revision mit ihrem Ordner, also mit dem
  Datenstand vom Zeitpunkt des Updates. Was danach in der neuen Revision eingegeben wurde, ist dort nicht enthalten;
  es liegt noch im Ordner der neueren Revision, solange snapd sie behält. Die CI prüft das: Daten in der ersten
  Revision anlegen, die zweite installieren, dort ändern, zurück, der Stand der ersten ist unverändert.
- **Entfernen:** `sudo snap remove dispofold` löscht die Ordner, legt aber vorher eine Sicherung an
  (Schnappschuss). `snap saved` zeigt sie, `sudo snap restore <Nummer>` holt sie nach einer neuen Installation
  zurück, `sudo snap forget <Nummer>` löscht sie. snapd behält solche Schnappschüsse standardmäßig 31 Tage.
  `sudo snap remove --purge dispofold` entfernt ohne Schnappschuss, die Daten sind dann weg. Die CI prüft beides.

## Ordner und Dateien

Der Snap ist abgeschottet: Ohne Weiteres liest und schreibt er nur im Benutzerordner (ohne versteckte Ordner wie
`~/.config`) und darf ins Netz (das Programmfenster spricht mit seiner Anwendung auf `127.0.0.1`).

- **Ordner wählen** (etwa für den Import aus dem alten Programm, siehe [Erweiterungen](plugins.md)) öffnet die
  Dateiauswahl des Desktops über das Portal (`xdg-desktop-portal`). Das ist der Normalweg, auch für Ordner außerhalb
  des Benutzerordners: Was dort gewählt wird, gibt das Portal dem Programm frei.
- Ordner unter `/media` und `/mnt` (USB-Stick, eingehängte Laufwerke) gehen auch ohne Portal, nach einer einmaligen
  Verbindung von Hand:

  ```sh
  sudo snap connect dispofold:removable-media
  ```

  Ohne diesen Befehl ist die Verbindung aus; der Snap beantragt sie nicht automatisch.

**Was geprüft ist:** Die CI installiert den Snap auf amd64 und arm64, startet das Programm mit seinem Selbsttest im
Benutzerordner, prüft die Update-Angabe, `snap revert` und das Entfernen (siehe oben). Nicht geprüft ist das Lesen
eines Ordners außerhalb des Benutzerordners über das Portal: Auf den Rechnern der CI gibt es keine Desktop-Sitzung
mit Portal und Dateiauswahl. Das ist auf einem echten Desktop zu prüfen.
