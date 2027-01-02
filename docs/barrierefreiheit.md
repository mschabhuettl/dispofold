# Barrierefreiheit

Was an der Oberfläche von Dispofold geprüft ist, was nicht in Ordnung ist und was nicht geprüft ist. Diese Seite ist
keine Erklärung, dass Dispofold eine Norm erfüllt.

## Was automatisch geprüft wird

Zwei Prüfungen laufen in einem Browser (Chromium) mit den Demodaten, ohne echten Server dahinter:

- **Regeln:** axe-core prüft die Seiten mit ihren Dialogen, Listen und Formularen gegen seine Regeln für WCAG 2.1,
  Stufen A und AA, hell und dunkel, dazu den Druck, den Dienstplan in der Breite eines Telefons, die Rolle „nur lesen“
  und Seiten des Desktop-Programms. Ein ernster oder kritischer Fund lässt die Prüfung scheitern, außer er steht mit
  Begründung in `frontend/scripts/a11y-known.json`. Solche Regeln finden nur einen Teil der möglichen Hürden.
- **Tastatur:** ein Durchgang ohne Maus durch Planen, Bearbeiten und Prüfen: anmelden, planen, einen Dienst ändern und
  mit Strg+Z zurücknehmen, tauschen, eine Lücke ansehen, von einem Fund unter **Prüfen** zur Person, dazu Fairness,
  Eingaben, Stammdaten, das Formular einer Person, Dateien, Sicherung, Updates und Erweiterungen. An jeder Station, an
  der die Prüfung vorbeikommt, muss die Tastatur auf etwas Sichtbarem stehen, mit Rahmen und nicht unter einer Meldung.
  In der Zeitachse muss der Name jedes Dienstes Person, Schicht, Tag und Uhrzeit nennen.

## Was nicht in Ordnung ist

- **Zeitachse:** Die Ansicht kommt aus einer fremden Bibliothek. Ihr Raster hat Rollen, zu denen die Dienste darin nicht
  passen; axe meldet das als kritisch (`aria-required-children`). Der Fund steht mit Begründung in der Liste der bekannten
  Funde, weil das Raster nicht aus Dispofold kommt. Der Name eines Dienstes für Bildschirmleser nennt Person, Schicht, Tag
  und Uhrzeit, etwa „Müller Anna, Dienst A4, Sa 02.01., 22:00 bis 06:00“. Die Ansichten **Nach Personen** und
  **Funktionen** zeigen die Dienste ohne dieses Raster. An den Hersteller der Bibliothek ist nichts gemeldet; ob das
  geschieht, entscheidet der Eigentümer von Dispofold.
- **Rückgängig mit Zeitgrenze:** Eine Meldung mit **Rückgängig** verschwindet nach zehn Sekunden, außer die Tastatur
  steht gerade auf ihrem Knopf. Im Dienstplan nimmt Strg+Z (macOS: Cmd+Z) die letzte Änderung auch danach zurück. Unter
  **Eingaben** gibt es das nicht: Dort entfernt man den Eintrag wieder oder trägt ihn neu ein.

## Was nicht geprüft ist

- Kein Bildschirmleser (etwa NVDA, JAWS, VoiceOver oder Orca) wurde verwendet. Geprüft sind nur Namen und Rollen im
  Aufbau der Seite, nicht, wie sie vorgelesen werden.
- Die Prüfungen laufen nicht in Firefox, Safari und den Programmfenstern der Desktop-Programme.

## Die Prüfungen starten

Im Ordner `frontend`, mit Node.js:

```
npm ci
npx playwright install chromium
npm run check:a11y
```
