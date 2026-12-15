# Schichtplaner 5: Bericht

Der aufklappbare Abschnitt **Bericht** im Ergebnis von **1. Einlesen** unter
[Daten übernehmen → Übernehmen](plugin-sp5-uebersicht.md#1-einlesen) zeigt den Bericht und die Warnungen des letzten
Einlesens. Früher war das die Seite **Bericht**; sie führt jetzt dorthin. Der Bericht enthält keine Namen, nur Personen-Ids (`E` und die Id aus
Schichtplaner 5, wie in Dispofold), Bereichs- und Schicht-Codes und Zahlen.

![Der aufgeklappte Bericht mit der Suche und den Personen](img/bericht.png)

Über dem Ergebnis des Einlesens steht „Zuerst ansehen:“ mit einer Zeile je Punkt: zuerst Bereiche ohne
Mindestbedarf (dort würde niemand eingeteilt; der Knopf **Option „Bedarf“ öffnen** führt zur Option, etwa weil die
Historie zu kurz ist), dann Schichten mit Diensten ohne Regel (ihre Dienste fehlen im Plan, bis die Zuordnung sie trifft) und Zeilen mit
rotem Hinweis (eine ungültige Korrektur oder eine fehlende Person), danach die Warnungen. Fehlt für Bereiche der
Mindestbedarf, ist der Kasten gelb und sagt nie, dass alles in Ordnung ist. Gibt es nichts davon, heißt es „Der
Lauf sieht in Ordnung aus“.

Neue Bereiche (ab 0.32.0, siehe [Übernahme aus Schichtplaner 5](plugin-sp5-sp5.md)), für die nur die letzten Monate der
Historie einen Mindestbedarf geben, nennt der Satz mit ihren Wochentagen, etwa „1 neuer Bereich mit Diensten erst
seit 3 Monaten der Historie: Disposition (Mo, Di, Mi, Do, Fr); …; die Option „Bedarf neuer Bereiche aus den letzten
Monaten“ prüfen“, mit dem Knopf, der diese Option öffnet, und der Kasten ist gelb. Ist die Option an, sagt er „Bedarf aus den Diensten seit 3 Monaten für
1 neuen Bereich: …“. Der Abschnitt **Neue Bereiche** über der Suche listet sie; in der CSV-Datei stehen sie
nicht.

## Suchen, filtern, sortieren

- **Suchen** sucht in allen Spalten; mehrere Wörter müssen alle vorkommen.
- **Zeilenart** zeigt nur eine Art von Zeilen.
- **Person** und **Bereich** zeigen nur die Zeilen, die diese Person oder diesen Bereich nennen.
- Ein Klick auf eine Spaltenüberschrift sortiert nach ihr, ein zweiter umgekehrt; mit der Tastatur geht das mit
  Tab und Eingabe. Zahlen werden als Zahlen sortiert, Tagestypen in der Reihenfolge der Woche.
- Eine Person, die schon in Dispofold ist, ist ein Link auf ihre Seite.
- **Bericht als CSV** speichert den Bericht als Datei mit `;` als Trennzeichen und einem Punkt als
  Dezimaltrennzeichen, wie ihn das frühere Exportprogramm geschrieben hat.

## Die Zeilenarten

Jede Art hat ihren eigenen Abschnitt mit den Spalten, die sie füllt, und einem „i“ mit der Erklärung.

| Zeilenart | eine Zeile je |
|---|---|
| **Bedarf** | Bereich und Tagestyp (Mo bis So, Feiertag): Dienste und Spitzenbesetzung in der Historie, der Bedarf aus Schichtplaner 5, nicht übernommene Dienste |
| **Bereiche der Personen** | Person und Bereich aus ihren Gruppen oder mit Diensten |
| **Schichten der Personen** | Person und Schicht ihrer Bereiche, mit der Einschränkung („nur von Hand“, „aus Schichtplaner 5“, „zu kurze Historie“) |
| **Personen** | übernommene Person: Dienste, Wochenstunden, Bereiche, gewohnte Verteilung, Zahl der Einschränkungen „nur von Hand“ |
| **Schichten ohne Bereich**, **Ignorierte Schichten** | Schicht ohne Regel oder ignoriert, mit Diensten in der Historie |
| **Verworfene Dienste** | Grund und Schicht verworfener Dienste der Historie |
| **Wochenstunden** | Person, bei der HRSWEEK vom Wert nach CALCBASE abweicht |
| **Korrekturen** | Feld der Korrekturdatei, mit dem Status |
| **Ausgeblendete Schichten** | ausgeblendete Schicht mit Diensten: übernommen oder verworfen, mit dem letzten Dienst |
| **Bereiche, in denen jemand nicht mehr arbeitet** | Person und Bereich, in dem sie zuletzt nicht mehr gearbeitet hat; der Bereich wird „nur von Hand“ |

Korrekturen mit dem Status **ungültig** oder **Person fehlt** sind hervorgehoben. Was die Status bedeuten, steht
unter [Ablauf, Bereinigen](plugin-sp5-ablauf.md#6-bereinigen-und-wiederholen). Eine Zeilenart, die die
Seite nicht kennt, erscheint mit allen Spalten, die Werte haben.

## Warnungen

Die Warnungen des Einlesens stehen nicht im Bericht, sondern in der eigenen Klappe **Warnungen (…)** über ihm, mit
einer Suche und Filtern nach ihrer Art (dem ersten Wort) und nach dem Bereich, den sie nennen. Oben im Bericht
stehen die übrigen Zahlen des Laufs: Dienste, Bedarfsregeln, Berichtszeilen und Zeilen der Korrekturdatei.
Warnungen nennen nur Ids, Codes und Anzahlen, nie Namen. Welche man zuerst liest, steht unter
[Ablauf, Einlesen und lesen](plugin-sp5-ablauf.md#2-einlesen-und-lesen).
