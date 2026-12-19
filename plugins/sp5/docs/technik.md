# Schichtplaner 5: Technik und Vergleich mit sp5-export

Diese Seite ist für die IT und für alle, die bisher mit dem Programm `sp5_export.py` aus sp5-export gearbeitet
haben. Für die Arbeit mit der Erweiterung braucht man sie nicht; der Weg für den Anfang steht unter
[Echte Daten aus Schichtplaner 5](plugin-sp5-echte-daten.md).

## Gleiches Ergebnis wie sp5_export.py

Die Erweiterung **Schichtplaner 5** soll für denselben Ordner, dieselben Monate, Optionen, Zuordnung und
Korrekturen dasselbe liefern wie `sp5_export.py`: denselben Datensatz, denselben Bericht und dieselben Warnungen,
Byte für Byte, ohne die Dateien vorher zu vereinheitlichen. Für synthetische Daten prüft das die CI bei jeder
Änderung; mit echten Daten prüft man es einmal so, wie unter
[Vergleich mit echten Daten](#vergleich-mit-echten-daten) beschrieben.

Es gibt zwei gewollte Unterschiede:

- **Nachtschichten automatisch fair verteilen:** `sp5_export.py` markiert jede Nachtschicht als „Fair verteilen“, wenn ihre
  Schichtregel in der Zuordnung dazu nichts sagt. Die Erweiterung tut das nur mit der Option **Nachtschichten
  automatisch fair verteilen**, die standardmäßig aus ist; Nächte haben in Dispofold ohnehin ihre eigene
  Fairness-Regel. Ist die Option aus, gibt `sp5-vergleich.py` dem Python-Programm eine Zuordnung, in der jede
  Schichtregel ohne Angabe „Fair verteilen: nein“ (`"unpopular": false`) sagt, und nennt das im Ergebnis
  („Nachtschichten nicht automatisch fair verteilt …“). Mit eingeschalteter Option rechnet es mit der Zuordnung,
  wie sie ist.
- **Zyklen ohne Ende oder Beginn:** Eine Zyklus-Zuordnung (`5CYASS`) ohne Ende oder ohne Beginn ergibt keine
  Dienste, wie in Schichtplaner 5 (so auch openschichtplaner5 ab 1.0.1). `sp5_export.py` liest eine Zuordnung
  ohne Ende dagegen als offen und setzt Dienste ein.

Sonst kennt die Erweiterung nur Unterschiede in Fällen, die in echten Daten kaum vorkommen:

- Ein Muster in der Zuordnung mit `[[` oder `--` in einer Zeichenklasse: Python schreibt dazu eine Warnung des
  Interpreters, die Erweiterung nicht. Ein Rückverweis innerhalb eines Lookbehind wird von der Erweiterung als
  ungültiges Muster abgelehnt.
- Zeichen, die erst Unicode 16 vergeben hat, in einer Meldung: Python und Java schreiben sie verschieden.
- Fälle, in denen `sp5_export.py` mit einem Python-Traceback abbricht, statt eine Meldung zu geben.
- Ganzzahl-Optionen über 2 147 483 647: Die Einstellungen lehnen sie ab.

Die Meldungen der Prüfung der Zuordnung zeigen die Seiten in einfachen Worten („Es ist noch kein Bereich
eingetragen.“); das Einlesen selbst prüft die Zuordnung genau wie `sp5_export.py`.

## Optionen und Kommandozeile

Die Optionen der Erweiterung entsprechen denen von `sp5_export.py`, mit denselben Standardwerten, bis auf **Bereiche
einer Person aus**: `sp5_export.py` kennt nur „Gruppen“. Mit „Historie“ oder „Historie, Gruppen als Reserve“
unterscheiden sich Bereiche und Einschränkungen der Personen deshalb gewollt; `sp5-vergleich.py` sagt das und
nennt die Zahl der Bereiche nach ihrer Herkunft (aus `anfrage.json`). Byte für Byte gleich ist ein Einlesen nur mit
„Gruppen“ und mit der Höchstbesetzung „übliche Spitze“; `anfrage.json` nennt sie als `demandMax`. Den Anteil
jeder Schicht in der Historie (`usage`, ab 0.30.0) schreibt nur Dispofold; `anfrage.json` sagt es mit
`shiftUsage`, und `sp5-vergleich.py` nimmt das Feld vor dem Vergleich aus dem Ergebnis von Dispofold und nennt die
Zahl der Schichten mit Anteil. Ebenso die Dienste jeder Person in der Historie (`dutyHistory`, ab 0.31.0, das letzte Feld
einer Person, ab 0.35.0 mit den Diensten je Monat in `months`): `anfrage.json` sagt es mit `dutyHistory`,
`sp5-vergleich.py` nimmt das ganze Feld heraus und nennt die Zahl der Personen damit. Die Abwesenheitsstunden jedes
Historienmonats (`absenceHours`, ab 0.59.0, das letzte Feld eines Historieneintrags: ganztägige Abwesenheiten der
Arten, die das Soll senken, an Werktagen mit Wochenstunden / 5) schreibt nur Dispofold, mit `skipTimeSpans` in
`anfrage.json`; `sp5-vergleich.py` nimmt sie heraus und nennt die Zahl der Monate damit. Zwei Abweichungen vom
Monatsabschluss: Die Wochenstunden sind die einer Person beim Einlesen, nicht die des jeweiligen Monats; und Tage mit
einem Dienst auf einer ignorierten Schicht zählen nicht, während sie in den zu planenden Monaten die Abwesenheit
`EXT` werden, die der Monatsabschluss mitzählt (Issue #106, für 0.60.0). Die neuen Bereiche (ab 0.32.0) stehen in `anfrage.json` als `newAreas` (die Ids), mit
`newAreaMonths` und `newAreaDemand`; ohne die Option ist das Ergebnis Byte für Byte das von `sp5_export.py`, und
`sp5-vergleich.py` nennt nur ihre Zahl. Mit der Option ruft `sp5-vergleich.py` `sp5_export.py` ein zweites Mal mit
`--history-months` gleich `newAreaMonths` auf und setzt im Ergebnis von `sp5_export.py` die Regeln jedes neuen
Bereichs aus diesem Lauf an die Stelle seiner ersten Regel (ohne Regel ans Ende), vor dem Schritt für „wie Minimum“;
die Erweiterung macht es ebenso. Eine Abwesenheit mit Zeitspanne (`5ABSEN` mit `INTERVAL`) in den eingelesenen
Monaten übernimmt nur die Kommandozeile wie `sp5_export.py` als ganztägige Abwesenheit (der erste Eintrag eines
Tages gewinnt); die Erweiterung übernimmt sie nicht (ab 0.57.0), lässt eine ganztägige Abwesenheit desselben Tages
gelten und warnt mit der Zahl. `anfrage.json` sagt es mit `skipTimeSpans` und `timeSpanAbsences` (die Zahl);
`sp5-vergleich.py` nennt die Zahl, und bei mehr als 0 sind Unterschiede bei den Abwesenheiten der Monate und bei den
Warnungen zu erwarten.

| Option in Dispofold | Kommandozeile von `sp5_export.py` |
|---|---|
| Monate Historie | `--history-months` |
| Bereiche einer Person aus | keine; `sp5_export.py` rechnet immer mit „Gruppen“ |
| Bereich aus der Historie ab … Diensten | keine (gilt nur für „Historie“ und „Historie, Gruppen als Reserve“) |
| Bei Gruppen: Bereiche aus der Historie ab … Diensten dazu | `--areas-from-history` |
| Schichten seltener als … Dienste nur von Hand | `--shifts-from-history` |
| Bedarf | `--demand` |
| Höchstbesetzung aus der Historie | keine; `sp5_export.py` rechnet immer mit der üblichen Spitze, „wie Minimum“ setzt nach den Korrekturen jedes Maximum auf das Minimum; `sp5-vergleich.py` macht dasselbe mit dem Ergebnis von `sp5_export.py` |
| Bedarf neuer Bereiche aus den letzten Monaten, Neue Bereiche: Vergleich mit den letzten … Monaten | keine; mit der Option nach den Korrekturen der Bedarf jedes neuen Bereichs aus einem Lauf mit `--history-months` gleich diesen Monaten; `sp5-vergleich.py` macht dasselbe mit dem Ergebnis von `sp5_export.py` |
| Gewohnte Verteilung übernehmen, ab … Diensten | `--no-shift-mix`, `--mix-min-duties` |
| Ausgeblendete Schichten mit Diensten in den … Monaten davor | `--hidden-shifts-months` |
| Bereiche ohne Dienst in den letzten … Monaten nur von Hand | `--recent-months` |
| Nachtschichten automatisch fair verteilen | keine; `sp5_export.py` tut das immer (siehe oben) |
| Anteil jeder Schicht in der Historie (keine Option, immer) | keine; `sp5_export.py` schreibt keinen Anteil |

Die Zuordnung hat das Format von `mapping.json` aus sp5-export. Die Korrekturdatei, die Dispofold aus den
Änderungen seit der letzten Übernahme bildet, wendet die Erweiterung so an wie `sp5_export.py` mit `--corrections`.

## Abwesenheiten auf Diensttagen

In Schichtplaner 5 bleibt ein geplanter Dienst stehen, wenn an seinem Tag eine ganztägige Abwesenheit
eingetragen wird. Die Erweiterung übernimmt solche Dienste nicht (der Bericht nennt sie, dazu eine Meldung unter **Zu prüfen**) und gibt
an der Abwesenheit auch keine Stunden mit, damit das Ergebnis Byte für Byte dem von `sp5_export.py` gleicht.

## Fehlermeldungen

Ein Fehler beim Einlesen nennt die Tabelle oder den Eintrag der Zuordnung. Ein unerwarteter Fehler nennt nur
Fehlerart, Datei und Zeile, nie Feldinhalte. Bericht und Warnungen enthalten keine Namen, aber die Ids und Codes
des Betriebs; Datensatz und Ergebnis-ZIP enthalten personenbezogene Daten. Für eine Fehlersuche die
pseudonymisierten Dateien von **Einstellungen → Für Fachleute** weitergeben.

## Vergleich mit echten Daten

### Was man braucht

- Dispofold mit der eingeschalteten und eingestellten Erweiterung (Server oder Programm am eigenen Rechner).
- Am Rechner mit dem Ordner von Schichtplaner 5: Python 3.10 oder neuer und sp5-export (der Ordner mit
  `sp5_export.py`), dazu `sp5-vergleich.py` aus dem Ordner `plugins/sp5/tools/` von Dispofold.

### Schritte

1. In Dispofold unter **Einstellungen → Für Fachleute**, **Von Erweiterungen**, **Ergebnis als Dateien speichern** den Monat
   wählen und **Ergebnis speichern**. Es kommt eine ZIP-Datei, etwa `dispofold-sp5-ergebnis-2027-01.zip`. Sie
   enthält personenbezogene Daten: nur auf diesem Rechner ablegen.
2. In einer Eingabeaufforderung (Windows) oder einem Terminal (Linux):

   ```text
   python -X utf8 sp5-vergleich.py --ergebnis dispofold-sp5-ergebnis-2027-01.zip --daten <Ordner von Schichtplaner 5> --sp5-export <Ordner von sp5-export>
   ```

   Das Skript ruft `sp5_export.py` mit genau den Optionen, der Zuordnung und der Korrekturdatei aus der ZIP-Datei
   auf (bei ausgeschalteter Option **Nachtschichten automatisch fair verteilen** mit der Zuordnung wie oben
   beschrieben) und vergleicht die drei Dateien.
3. Es zeigt das Ergebnis und speichert es als `sp5-vergleich.txt`. Diese Datei zurückschicken: Sie enthält nur, ob
   jede Datei identisch ist, und bei Unterschieden die Stellen im Datenformat mit Positionen statt Ids, Spalten des
   Berichts und Anzahlen, keine Namen, Codes, Ids, Daten oder Werte.
4. Die ZIP-Datei danach löschen.

Steht am Ende `ERGEBNIS: alles identisch`, liefert die Erweiterung mit diesen Daten dasselbe wie `sp5_export.py`.
Eine Zyklus-Zuordnung ohne Ende im Ordner zeigt sich dagegen als Unterschied (siehe oben).

### Vorschläge gegen die eigene Zuordnung

Wie nah kommt **Zuordnung vorschlagen** an eine Zuordnung, die man schon von Hand gepflegt hat? Die ZIP-Datei aus
Schritt 1 enthält dafür auch `vorschlag-vergleich.json`. Dispofold schlägt dazu für den Ordner eine Zuordnung von
Grund auf vor, nimmt alle Vorschläge an (bei einer Wahl den stärkeren Bereich) und vergleicht sie Code für
Code mit der eigenen Zuordnung. Die Bereiche werden über die Schichten einander zugeordnet, die sie gemeinsam
haben. Die Datei enthält nur Anzahlen.

```text
python -X utf8 sp5-vergleich.py --ergebnis dispofold-sp5-ergebnis-2027-01.zip --vorschlag
```

Dafür braucht es weder den Ordner noch sp5-export. Das Skript zeigt je Abschnitt (Bereiche, Schichten, Gruppen,
Ersatzruhe), wie viele Einträge gleich sind, wie viele verschieden, wie viele im Vorschlag fehlen und wie viele er
zusätzlich hat. Dasselbe steht in `sp5-vergleich.txt`, ohne Codes und ohne Namen, und lässt sich so
zurückschicken.
