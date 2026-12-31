# Schichtplaner 5: Vergleich mit der letzten Übernahme

Der aufklappbare Abschnitt **Vergleich mit der letzten Übernahme** im Schritt
[Ergebnis](plugin-sp5-uebersicht.md#ergebnis) unter **Daten übernehmen** zeigt, was das Eingelesene gegenüber der letzten
Übernahme ändern würde, bevor man übernimmt. Früher war das die Seite **Vergleich**; sie führt jetzt dorthin.

![Der aufgeklappte Vergleich mit der letzten Übernahme](img/vergleich.png)

## Womit verglichen wird

- **Vergleichen mit** **der letzten Übernahme** (Standard): mit den Stammdaten, wie sie zuletzt übernommen wurden, und
  den Monaten des Eingelesenen, wie Dispofold sie jetzt hat. Personen, die schon bei der letzten Übernahme mit **Aus
  dem Quellsystem nicht mehr übernehmen** ausgeschlossen waren und im Eingelesenen fehlen, zählen nicht als
  Unterschied: Die Übernahme behält sie.
  Dasselbe gilt für ruhende Schichten, die im Eingelesenen fehlen und die ein abgeschlossener Monat noch braucht.
- **Vergleichen mit einer Datensatz-Datei:** mit einem früheren Datensatz, etwa aus **Einstellungen → Für Fachleute**,
  **Datensatz exportieren**, oder aus einem gespeicherten Ergebnis. Vor der ersten Übernahme ist das der einzige
  Vergleich.
- **Korrekturen anwenden** (Standard an): Das Eingelesene ist dann genau das, was **Übernehmen** schreiben würde. Ohne
  zeigt der Vergleich auch die Unterschiede, die die Korrekturen ausmachen.

## Was er zeigt

- **Anzahl je Abschnitt:** Personen, Bereiche, Schichten, Bedarfsregeln, Feiertage, Abwesenheitsarten,
  Einschränkungen, Historie und, für die Monate des Eingelesenen, Dienste, Dienste davor, Abwesenheiten und Wünsche,
  alt, neu und die Differenz.
- **Personen neu** und **Personen entfernt**, nach Id sortiert; eine Person, die schon in Dispofold ist, ist ein
  Link auf ihre Seite. Wer seit der letzten Übernahme in Dispofold ausgeschlossen wurde, steht unter **Personen
  entfernt** mit dem Hinweis, dass die Übernahme die Person behält; ihre Historie und ihre Einträge der Monate
  zählen dann in der Anzahl mit.
- **Geänderte Felder:** je Person und Feld der alte und der neue Wert; **Einschränkungen** als neu (+) und
  entfernt (−).
- **Dienste je Monat und Bereich:** wo sich die Zahl der Dienste geändert hat.
- **Bedarf geändert:** je Bereich, Tagen oder Datum und Zeit die Besetzung alt und neu, als mindestens bis
  höchstens; eine Zahl allein heißt: die Mindestbesetzung ist auch die Höchstbesetzung, „–“: keine Regel. „am
  Folgetag“ steht bei einem Fenster, das zum genannten Tag gehört, aber am Morgen danach liegt.
