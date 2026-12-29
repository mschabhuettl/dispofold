# Ablauf: von Schichtplaner 5 zur Übernahme

Diese Seite beschreibt den ganzen Weg in der Reihenfolge, in der man ihn geht: die Erweiterung einrichten,
einlesen, Bericht und Meldungen lesen, die Zuordnung anpassen, mit der letzten Übernahme vergleichen, übernehmen und in
Dispofold bereinigen. Alles geschieht in Dispofold, unter **Daten übernehmen** mit der Quelle **Schichtplaner 5**
und unter **Einstellungen → Für Fachleute**; eine Kommandozeile, eine `mapping.json` von Hand oder
eine `korrekturen.json` braucht es nicht. Wer von `sp5_export.py` kommt und dort eine `korrekturen.json` hatte, lädt sie
einmal (Einrichten, Schritt 5), danach nur noch Dispofold. Den kürzesten Weg für die erste Übernahme zeigt
[Echte Daten aus Schichtplaner 5](plugin-sp5-echte-daten.md).

Alle Beispiele sind erfunden: die Bereiche und Codes (`AN`, `DR`, `A1`, `R1` usw.) und die Personen-Ids
(`E1001` usw.) eines synthetischen Ordners.

## 1. Einrichten

1. Unter [Einstellungen → Erweiterungen](erweiterungen.md#einschalten-und-ausschalten) die Erweiterung
   **Schichtplaner 5** einschalten und **Einrichten** wählen. Das öffnet **Daten übernehmen** im Schritt **Ordner**
   der Quelle **Schichtplaner 5**; unter **Einstellungen → Für Fachleute** kommen die Teile **Einlesen** (die
   Optionen) und **Zuordnung** dazu. Die Rolle **nur lesen** sieht **Daten übernehmen** nicht.
2. Im Schritt **Ordner** den Datenordner von Schichtplaner 5 wählen (siehe
   [Ordner](plugin-sp5-uebersicht.md#ordner)); er ist gleich gespeichert, darunter steht, wie viele Personen darin
   stehen. Am Server sind nur die Ordner wählbar, die die IT freigegeben hat; am eigenen Rechner öffnet **Ordner
   wählen …** den Ordnerdialog. Der Ordner wird nur gelesen. Dann **Weiter**.
3. Im Schritt **Zuordnung** die Zuordnung anlegen: **Vorschläge annehmen** nimmt alle Vorschläge aus Gruppen,
   Bedarf und Diensten des Ordners an, die keine Wahl brauchen, und speichert. Wer schon eine `mapping.json` hat,
   lädt sie stattdessen mit **mapping.json laden**. Wer genauer prüfen will, öffnet mit **Zuordnung bearbeiten** den
   Teil [Einstellungen → Für Fachleute → Zuordnung](plugin-sp5-zuordnung.md): Dort stehen die Vorschläge einzeln mit ihren
   Gründen ([Vorschläge aus dem Ordner](plugin-sp5-zuordnung.md#vorschläge-aus-dem-ordner)), und die Tabelle **Im
   Ordner** zeigt, welche Schicht und welche Gruppe des Ordners noch keine Regel hat. Dann **Weiter**.

   ![Vorschläge für Schichten und Gruppen mit ihren Gründen](img/zuordnung-vorschlaege.png)
4. Die **Optionen** unter **Einstellungen → Für Fachleute → Einlesen** passen meist mit ihren Standardwerten; eine
   Änderung wird gleich gespeichert.
   **Bereiche einer Person aus** steht auf „Historie, Gruppen als Reserve“: Eine Person bekommt die Bereiche, in
   denen sie gearbeitet hat, ganz, und die übrigen Bereiche ihrer Gruppen nur von Hand. Die Option **Schichten
   seltener als … Dienste nur von Hand** unter **Erweitert** braucht es dazu meist nicht (siehe
   [Übernahme aus Schichtplaner 5](plugin-sp5-sp5.md#einschalten-und-einstellen)).

5. Umstieg von `sp5_export.py`: Wer bisher `sp5_export.py --corrections korrekturen.json` aufgerufen hat, lädt
   diese `korrekturen.json` einmal unter **Einstellungen → Für Fachleute**,
   [Korrekturdatei laden](daten.md#korrekturdatei-laden), vor dem ersten Übernehmen. Die Übernahme wendet sie genau
   so an wie `sp5_export.py` mit `--corrections`; danach enthält Dispofold die Korrekturen selbst, und die Datei
   wird nicht mehr gebraucht. Ohne die Datei steht über **Übernehmen** ein Hinweis, solange es gar keine
   Korrekturen gibt.

## 2. Einlesen und lesen

1. Im Schritt [Monat einlesen](plugin-sp5-uebersicht.md#monat-einlesen) **Erster Planungsmonat** und, für
   mehrere Monate, **Letzter Planungsmonat** wählen und **Einlesen**. Das rechnet den Datensatz genau so, wie
   ihn **Übernehmen** schreiben würde, mit der Korrekturdatei von Dispofold, ändert aber nichts. Danach steht das
   [Ergebnis](plugin-sp5-uebersicht.md#ergebnis) da.
2. Zuerst unten „Das verhindert die Planung:“ lesen: Bereiche ohne Mindestbedarf, neue Bereiche ohne ihren
   jüngsten Bedarf und Schichten mit Diensten ohne Regel. Jeder Punkt führt mit seinem Link zum Schritt, der ihn
   behebt; danach neu einlesen. Dann den Satz oben im Ergebnis und die Zahlen: Personen, Bereiche, Schichten.
   Weicht die Zahl der Personen vom erwarteten Personalstand ab, zuerst im Bericht nachsehen.

   ![Die Kurzform nach dem Einlesen: oben Monat einlesen, darunter das Ergebnis mit dem Satz, den Zahlen und den Klappen](img/uebersicht.png)

3. Die Klappe **Zu prüfen** aufklappen und lesen, danach den [Bericht](plugin-sp5-bericht.md). Dort steht nur, worum
   sich jemand kümmern muss; ihre Zahl steht im Kopf. Ist nichts zu prüfen, sagt sie das. Häufig sind:
   - „… Mitarbeiter nicht übernommen (ohne Bereich)“: mit dem erwarteten Personalstand vergleichen;
   - „Schicht '…' nicht zugeordnet: … Dienste …“ und „Gruppe ohne Zuordnung …“: in der Zuordnung ergänzen;
   - „Schicht '…' … dauert mehr als 12 Stunden …“: die Schicht in Schichtplaner 5 prüfen.

   Die Zählerstände und sonstigen Hinweise stehen zugeklappt unter **Auskunft zum Lauf**, die Zahlen je Bereich als
   Tabelle. Zu tun ist dort nichts; die Spalten „Mit Diensten, ohne den Bereich aus Gruppen“ und „Mit dem Bereich aus
   Gruppen, ohne Dienst“ zeigen, ob Gruppen und Zuordnung zu dem passen, was die Leute tatsächlich arbeiten. Die
   Spalte „Bedarfsspitze je Tagestyp“ zeigt die Spitzen aus der Historie; ein Bereich mit lauter `0-0` bekommt keinen
   Bedarf.
4. Dann die Zeilen des Berichts nach Art: **Personen**, **Bereiche der Personen**, **Schichten der Personen**,
   **Wochenstunden**, **Verworfene Dienste** und, sobald es Korrekturen gibt, **Korrekturen**.

   ![Der aufgeklappte Bericht mit der Suche und den Personen](img/bericht.png)

## 3. Zuordnung anpassen

Was der Bericht, die Zeile **Zuordnung: … ohne Regel** im Ergebnis (etwa „1 Schicht, 1 Gruppe“) oder die Tabelle **Im Ordner** als
„keine Regel“ zeigt, unter **Einstellungen → Für Fachleute → Zuordnung** ergänzen: mit **Alle Vorschläge annehmen und speichern**
oder **Zuordnung vorschlagen**, oder von Hand mit einer Schichtregel mit Muster und Bereich, einer Gruppenregel mit
ihren Bereichen, oder dem Code in einer der Listen zum Ignorieren. Die Prüfung unter der Zuordnung meldet jeden
Fehler mit dem Eintrag, etwa „Schichtregel 2: Das Muster fehlt.“ **Zuordnung speichern**, dann unter **Daten
übernehmen** noch einmal **Einlesen**.

![Die Schichten und Gruppen im Ordner mit ihren Regeln](img/zuordnung-ordner.png)

## 4. Vergleichen

Vor dem Übernehmen zeigt der aufklappbare [Vergleich mit der letzten Übernahme](plugin-sp5-lauf-vergleich.md) im
Ergebnis, was das Eingelesene gegenüber der letzten Übernahme ändern würde: neue und entfernte Personen, geänderte
Felder und Einschränkungen, Dienste je Monat und Bereich und geänderter Bedarf. Mit **Korrekturen anwenden**
(Standard) ist das genau die Übernahme; ohne zeigt der Vergleich auch, was die Korrekturen ausmachen. Vor der
allerersten Übernahme gibt es nichts zu vergleichen; dann lässt sich eine frühere Datensatz-Datei wählen.

![Der aufgeklappte Vergleich mit der letzten Übernahme](img/vergleich.png)

## 5. Übernehmen

Mit **Weiter** nach dem Ergebnis (bei Blockern erst mit **Trotzdem weiter**) kommt der Schritt **Übernehmen**.
Übernommen wird genau das Eingelesene, mit seinen Monaten und Optionen, also der Datensatz,
den Bericht und Vergleich zeigen. Darüber steht, was es ändert. Die Schritte sind dieselben wie bei einer
Datensatz-Datei (siehe [Übernehmen](daten.md#übernehmen)):

- Ohne Änderungen in Dispofold seit der letzten Übernahme: **Übernehmen**. Ist etwas falsch, wird nichts
  übernommen und die Fehler erscheinen.
- **Mit Änderungen in Dispofold:** **Änderungen aus Dispofold behalten** anhaken. Die Vorschau zeigt, was
  übernommen wird, wo die eingelesenen Daten dasselbe Feld geändert haben (es gilt der Wert aus Dispofold) und was
  sich nicht übertragen lässt; **Übernehmen** führt die Übernahme dann aus.
- **Ordner oder Optionen seit dem Einlesen geändert:** Der Ablauf führt zurück zu **Monat einlesen**, bis man neu
  einliest.
- **Ein Monat ist abgeschlossen:** Der Hinweis im Ergebnis nennt ihn. Einen späteren ersten Planungsmonat wählen
  und neu einlesen, oder den Monat unter **Ausgeben → Monate** mit **Monat wieder öffnen** öffnen und dann
  übernehmen.

![Die Vorschau beim Übernehmen mit den Änderungen aus Dispofold](img/import.png)

Danach ist der erste Monat der Daten gewählt, und **Bereiche prüfen** zeigt alle Personen und Bereiche in einer
Tabelle (siehe [Bereiche aller Personen](personen.md#bereiche-aller-personen)).

## 6. Bereinigen und wiederholen

Was in Schichtplaner 5 falsch oder veraltet ist, korrigiert man in Dispofold: auf der Seite der Person
(Wochenstunden, Bereiche, Eintritt und Austritt, gewohnte Verteilung, Einschränkungen, **Aus dem Quellsystem nicht
mehr übernehmen**) und unter **Stammdaten → Bedarf**. Die Erweiterung wendet diese Korrekturen bei jedem weiteren
Einlesen von selbst an; Dispofold bildet die Korrekturdatei aus den Änderungen seit der letzten Übernahme und
den Korrekturen, die die letzte Übernahme schon enthielt. Im Bericht stehen sie als Zeilen **Korrekturen**:

- **angewendet:** Die Korrektur steht im Datensatz.
- **gleich wie die Quelle:** Sie steht im Datensatz, ihr Wert ist aber derselbe wie der aus Schichtplaner 5. Sie
  wirkt weiter, auch wenn sich der Wert dort später ändert.
- **ausgeschlossen:** Die Person fehlt im Datensatz; Dispofold behält sie bei der Übernahme ausgeschlossen.
- **Person fehlt:** Schichtplaner 5 liefert die Person gar nicht mehr. Die Korrektur fällt von selbst weg.
- **ungültig:** Das Feld wurde übersprungen (Grund in der Spalte **Grund**); in Dispofold neu korrigieren.

Jede weitere Runde geht genauso, in der Kurzform auf einer Seite: korrigieren, **Einlesen**, Blocker, den Satz
oben, Bericht und Vergleich ansehen, **Übernehmen**. In
Dispofold angelegte Personen und geänderte Namen kann die Korrekturdatei nicht ausdrücken; die Vorschau der
Übernahme listet sie unter „Nicht übernommen“. Sie gehören in Schichtplaner 5.

## 7. Fehlerbehebung

- „Die Zuordnung fehlt: …“ oder „Zuordnung: noch keine.“: im Schritt **Zuordnung** **Vorschläge annehmen**.
- **„Der Ordner … fehlt“:** im Schritt **Ordner** den Ordner wählen.
- Ein Fehler beim Einlesen nennt die Tabelle oder den Eintrag der Zuordnung. Mehr für die IT steht unter
  [Technik](plugin-sp5-technik.md#fehlermeldungen).
- **Bereich ohne Bedarf:** Schon das Ergebnis des Einlesens nennt ihn beim Namen unter „Das verhindert die Planung:“,
  oben im Ergebnis mit dem Grund und den Wegen. Nach dem Übernehmen meldet der Dienstplan „1 Bereich ohne Bedarf:
  dort niemand eingeteilt“. Im Bericht zeigt der Abschnitt **Bereiche ohne Mindestbedarf** seine Dienste in der
  Historie. Den Bereich so lassen und von Hand einteilen, den Bedarf unter **Stammdaten → Bedarf** anlegen (er wird
  zur Korrektur und bleibt bei jeder weiteren Übernahme, bis eine Korrekturdatei ohne ihn geladen wird) oder den Bereich aus der Zuordnung nehmen, wenn er nicht
  mehr geplant wird. Erst zuletzt die Option **Bedarf**: Sie ändert den Bedarf aller Bereiche (siehe
  [Bereiche ohne Mindestbedarf](plugin-sp5-uebersicht.md#bereiche-ohne-mindestbedarf)).
- **Ausgeblendete Schichten in Gebrauch:** Die Zeilen **Ausgeblendete Schichten** nennen je Schicht, ob sie
  übernommen wurde, und den letzten Dienst. Eine verworfene Schicht mit spätem letzten Dienst spricht für eine
  größere Zahl bei **Ausgeblendete Schichten mit Diensten in den … Monaten davor**.
- **Wochenstunden:** Die Zeilen **Wochenstunden** nennen Personen, bei denen HRSWEEK vom Wert nach CALCBASE
  abweicht. Ist der Wert im Datensatz falsch, in Schichtplaner 5 die Grundlage berichtigen oder die Wochenstunden
  in Dispofold korrigieren.
- Nach einem Neustart des Servers ist das Eingelesene weg: Der Ablauf beginnt wieder bei **Monat
  einlesen**. Einfach noch einmal **Einlesen**.

Bericht und Meldungen enthalten keine Namen, aber die Ids und Codes des Betriebs; Datensatz und Ergebnis-ZIP
enthalten personenbezogene Daten. Für eine Fehlersuche die pseudonymisierten Dateien von **Einstellungen → Für Fachleute**
weitergeben.
