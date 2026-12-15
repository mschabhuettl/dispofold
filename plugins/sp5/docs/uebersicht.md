# Schichtplaner 5: Einlesen und Übernehmen

Unter **Daten übernehmen → Übernehmen** mit der Quelle **Schichtplaner 5** wird aus Schichtplaner 5 eingelesen und
übernommen. Das ist die einzige Stelle dafür. Die Seite hat drei Teile: **Quelle** (Ordner, Zuordnung, Optionen),
**1. Einlesen** (rechnet die Daten und zeigt sie, ändert aber nichts) und **2. Übernehmen** (übernimmt genau das
Eingelesene). Den ganzen Weg beschreibt [Ablauf](plugin-sp5-ablauf.md), den kurzen Weg für den Anfang
[Echte Daten aus Schichtplaner 5](plugin-sp5-echte-daten.md).

![Daten übernehmen → Übernehmen mit der Quelle Schichtplaner 5 nach dem Einlesen](img/uebersicht.png)

Dispofold merkt sich die Quelle: Das nächste Mal öffnet **Daten übernehmen** gleich hier. Die Seiten
**Lauf und Import**, **Bericht** und **Vergleich** früherer Versionen führen ebenfalls hierher; Bericht und
Vergleich stehen jetzt im Ergebnis des Einlesens.

## Quelle

Ein aufklappbarer Abschnitt. Er ist offen, bis Ordner und Zuordnung eingerichtet sind; danach ist er zu einer Zeile
zugeklappt, etwa „Quelle: Ordner /srv/dispofold/quellen/ordner: 40 Personen gefunden“.

![Die Quelle aufgeklappt, mit den Optionen und Erweitert](img/optionen.png)

- **Ordner von Schichtplaner 5:** der Datenordner (mit `5EMPL.DBF` und den anderen Tabellen). Am Server sind nur
  die Ordner wählbar, die die IT freigegeben hat (siehe [Betrieb](../betrieb.md#erweiterungen)); am eigenen
  Rechner öffnet **Ordner wählen …** den Ordnerdialog. **Ordner speichern** speichert ihn.
- **Zuordnung:** Die Zeile darunter sagt, ob es eine gibt: „Zuordnung: gespeichert.“ mit dem Link **Zuordnung
  bearbeiten**, oder „Zuordnung: noch keine. Ohne sie kann nichts eingelesen werden.“ mit dem Link **Zuordnung
  einrichten**. Beide führen zu [Daten übernehmen → Zuordnung](plugin-sp5-zuordnung.md).
- **Optionen:** wie das Einlesen rechnet. Sie gelten für jedes Einlesen, bis man sie ändert; eine Änderung wird
  gleich gespeichert, daneben steht kurz „gespeichert“. Was jede Option tut, sagt ihr „i“ mit einem Beispiel und
  die Tabelle unter [Übernahme aus Schichtplaner 5](plugin-sp5-sp5.md#einschalten-und-einstellen). Was man selten
  braucht, steht unter **Erweitert**.

## 1. Einlesen

- **Erster Planungsmonat** und **Letzter Planungsmonat:** der Zeitraum, als Monate mit Namen (Jänner 2027).
  **Letzter Planungsmonat** ist „nur der erste Planungsmonat“ oder bis zu 12 Monate danach. Vorbelegt sind die
  Monate des letzten Einlesens; gab es noch keines, der Monat nach dem letzten abgeschlossenen Monat, ohne
  abgeschlossenen Monat der gewählte.
- **Einlesen:** liest den Ordner, wendet die Korrekturdatei von Dispofold an und rechnet den Datensatz, mit den
  gespeicherten Optionen. Das ändert noch nichts in Dispofold.

Darunter steht das Ergebnis:

1. Oben „Zuerst ansehen:“ mit einer Zeile je Punkt, das Dringende zuerst. Bereiche ohne Mindestbedarf (dort würde
   der Plan niemanden einteilen) und neue Bereiche ohne ihren jüngsten Bedarf haben einen Knopf, etwa **Option
   „Bedarf“ öffnen**: Er klappt die **Quelle** auf und setzt den Cursor in diese Option; danach neu einlesen. Dann
   folgen Schichten mit Diensten ohne Regel (mit **Zuordnung bearbeiten**) und Zeilen mit rotem Hinweis. Gibt es einen der
   Knöpfe, ist der Kasten gelb. Nur wenn nichts davon zutrifft, heißt es „Der Lauf sieht in Ordnung aus“. Siehe
   [Bericht](plugin-sp5-bericht.md).
2. „Eingelesen am …“ mit den Monaten; zugeklappt darunter **Eingelesen mit diesen Optionen** mit allen Optionen,
   mit denen gerechnet wurde.
3. Drei Zahlen: Personen, Bereiche und Schichten; die Zahl der Warnungen steht an ihrer Klappe darunter. Hat die
   Korrekturdatei Einträge, steht dort „Die Korrekturdatei wurde angewendet“ mit ihrer Zahl.
4. Zum Aufklappen: **Warnungen (…)** mit einer Suche und Filtern nach Art und Bereich, **Bericht** (oben die übrigen
   Zahlen: Dienste, Bedarfsregeln, Berichtszeilen und Zeilen der Korrekturdatei; siehe
   [Bericht](plugin-sp5-bericht.md)), **Vergleich mit der letzten Übernahme** (siehe
   [Vergleich](plugin-sp5-lauf-vergleich.md)) und, wenn Codes des Ordners keine Regel haben, **Zuordnung: 1 Schicht,
   1 Gruppe ohne Regel** mit der Liste (etwa „Schicht T1“, „Gruppe Projekt“) und dem Link zur Zuordnung.

Das Eingelesene bleibt, bis jemand neu einliest oder der Server neu startet. Danach ist das Ergebnis leer, und bei
**2. Übernehmen** steht „Erst nach dem Einlesen: dann steht hier, was sich ändert.“; dann einfach noch einmal
**Einlesen**.

## 2. Übernehmen

**Übernehmen** geht erst nach dem Einlesen. Darüber steht, was es ändert, etwa „40 Personen, 5 Bereiche, Jänner
2027; ersetzt die Daten aus …“. Übernommen wird genau das Eingelesene, mit seinen Monaten und Optionen, also der
Datensatz, den Bericht und Vergleich zeigen. Eine eigene Rückfrage gibt es nicht.

- **Ordner oder Optionen seit dem Einlesen geändert:** **Übernehmen** ist dann aus, und darüber steht „Seit dem
  Einlesen wurden Ordner oder Optionen geändert: bitte zuerst neu einlesen.“
- **Sonst etwas geändert** (jemand hat neu eingelesen, die Zuordnung oder eine Korrektur in Dispofold): Dispofold
  lehnt das Übernehmen ab; dann neu einlesen, damit Bericht und Vergleich zeigen, was übernommen wird.
- **Änderungen aus Dispofold behalten** anhaken, wenn seit der letzten Übernahme in Dispofold etwas geändert wurde.
  Die Vorschau zeigt, was übernommen wird, Konflikte und was sich nicht übertragen lässt (siehe
  [Daten und Korrekturdatei](daten.md#neuer-datensatz-änderungen-aus-dispofold-behalten)).

![Die Vorschau beim Übernehmen mit den Änderungen aus Dispofold](img/import.png)

Nach dem Übernehmen steht die Zusammenfassung da, der erste Monat der Daten ist gewählt („Gewählt ist jetzt
Jänner 2027.“ mit **Zum Dienstplan**), und **Bereiche prüfen** führt zur Tabelle aller Personen und Bereiche (siehe
[Bereiche aller Personen](personen.md#bereiche-aller-personen)): Dort sieht man auf einen Blick, wer wo planbar,
nur von Hand oder nie ist, und ändert es für viele auf einmal.

### Ein Monat ist abgeschlossen

Ist ein Monat des Eingelesenen schon abgeschlossen, steht über **Übernehmen** ein Hinweis mit dem nächsten
Schritt: Ändert die Übernahme einen abgeschlossenen Monat, lehnt Dispofold sie ab. Dann einen späteren ersten
Planungsmonat wählen und neu einlesen, oder den Monat unter **Ausgeben → Monate** wieder öffnen (mehrere: den neuesten
zuerst) und dann übernehmen. Der Link **Unter Ausgeben → Monate wieder öffnen** führt dorthin (siehe
[Monate](daten.md#monate)).

![Der Hinweis über Übernehmen, wenn ein Monat abgeschlossen ist](img/import-abgeschlossen.png)

### Noch keine Korrekturen

Gibt es noch gar keine Korrekturen (keine geladene Korrekturdatei, keine Änderung in Dispofold), steht über
**Übernehmen** ein Hinweis, der darunter die Klappe **Korrekturdatei laden** öffnet (siehe
[Korrekturdatei laden](daten.md#korrekturdatei-laden)). Wer bisher mit `sp5_export.py --corrections` exportiert
hat, lädt seine `korrekturen.json` dort einmal vor dem ersten Übernehmen.

![Der Hinweis über Übernehmen, solange es keine Korrekturen gibt](img/hinweis.png)

## Ergebnis als Dateien speichern

Unter **Daten übernehmen → Sichern**, **Für Fachleute** speichert **Ergebnis als Dateien speichern** (mit eigenem ersten
und letztem Monat, Knopf **Ergebnis speichern**) Datensatz, Bericht und Warnungen eines Exports als ZIP-Datei, für den
Vergleich mit dem früheren Exportprogramm (siehe
[Technik und Vergleich mit sp5-export](plugin-sp5-technik.md#vergleich-mit-echten-daten)). Die Datei enthält
personenbezogene Daten.
