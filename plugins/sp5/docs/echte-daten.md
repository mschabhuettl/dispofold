# Echte Daten aus Schichtplaner 5

Diese Seite zeigt Schritt für Schritt, wie die echten Daten aus Schichtplaner 5 zum ersten Mal in Dispofold
kommen: Erweiterung einschalten, Ordner wählen, Zuordnung vorschlagen lassen, einlesen, prüfen und übernehmen.
Jeder Schritt ist eine Handlung mit einem Bild; ein Rahmen im Bild zeigt, worauf es ankommt. Schichtplaner 5 selbst
bleibt dabei, wie es ist: Dispofold liest den Ordner nur.

Was man braucht: die Rolle Planung und den Datenordner von Schichtplaner 5 (der Ordner mit `5EMPL.DBF` und den
anderen Tabellen). Am Server muss die IT ihn vorher freigeben (siehe [Betrieb](../betrieb.md#erweiterungen)).

Wer bisher mit dem Exportprogramm und einer Korrekturdatei `korrekturen.json` gearbeitet hat, lädt diese Datei vor
Schritt 9 einmal unter **Einstellungen → Für Fachleute**, [Korrekturdatei laden](daten.md#korrekturdatei-laden).

## 1. Die Erweiterung einschalten

Unter **Einstellungen → Erweiterungen** bei **Schichtplaner 5** **Eingeschaltet** anhaken und die Rückfrage mit
**OK** bestätigen.

Ohne Daten geht es auch vom leeren Start: **Daten aus Schichtplaner 5 übernehmen** fragt dasselbe, schaltet die
Erweiterung ein und öffnet gleich **Daten übernehmen** im Schritt **Ordner**; dann weiter mit Schritt 2.

![Einstellungen → Erweiterungen, die Erweiterung noch aus](img/erweiterungen.png)

![Die Erweiterung eingeschaltet, mit dem Knopf Einrichten](img/echte-daten-01-einschalten.png)

So sieht es aus, wenn es geklappt hat: Bei der Erweiterung steht „Ordner und Zuordnung stehen unter Daten übernehmen, die Optionen und die Zuordnung im Detail unter Einstellungen → Für Fachleute.“ mit dem Knopf **Einrichten**. **Einrichten** anklicken.

## 2. Den Ordner wählen

**Daten übernehmen** ist offen, oben die Schrittleiste mit dem erledigten Schritt **Quelle** und dem Schritt **Ordner**. Den
Datenordner wählen: am Server die freigegebene Stelle in der Liste wählen und die Unterordner anklicken, bis der
Datenordner erreicht ist; am eigenen Rechner **Ordner wählen …** anklicken und den Ordner im Dialog wählen. Der
gewählte Ordner ist gleich gespeichert.

![Der Schritt Ordner, der Ordner gewählt und gefunden](img/echte-daten-02-ordner.png)

So sieht es aus, wenn es geklappt hat: Darunter steht „✓ Ordner …: 57 Personen gefunden“, und **Weiter** ist frei.
**Weiter** anklicken.

## 3. Zur Zuordnung

Der Schritt **Zuordnung** ist offen. Dort steht „Zuordnung: noch keine. Ohne sie kann nichts eingelesen werden.“;
das ist richtig so, und **Weiter** ist noch aus.

![Der Schritt Zuordnung mit Vorschläge annehmen](img/echte-daten-03-quelle.png)

Die [Zuordnung](plugin-sp5-zuordnung.md) übersetzt Schichtplaner 5 in Dispofold: welche Arbeitsplätze getrennt
geplant werden ([Bereiche](begriffe.md#bereich)), welcher Code zu welchem Bereich gehört (Schichtregeln),
welche Gruppe wo arbeiten darf (Gruppen) und welche Abwesenheit die Ersatzruhe ist.

## 4. Die Vorschläge annehmen

**Vorschläge annehmen** anklicken. Dispofold liest Gruppen, Bedarf und Dienste des Ordners, nimmt die Vorschläge
an und speichert die Zuordnung.

![Die Vorschläge angenommen, mit den Bereichen, die dazugekommen sind](img/echte-daten-04-assistent.png)

So sieht es aus, wenn es geklappt hat: Es steht „… Vorschläge angenommen und gespeichert.“ und darunter „Diese
Bereiche sind dazugekommen, bitte kurz prüfen:“ mit der Liste.

## 5. Die Bereiche kurz prüfen

Die Liste kurz lesen: Sind das die Arbeitsplätze, die getrennt geplant werden? Meist passt sie. Fehlt einer oder ist
einer zu viel, hilft **Zuordnung bearbeiten** weiter (siehe
[Vorschläge aus dem Ordner](plugin-sp5-zuordnung.md#vorschläge-aus-dem-ordner)); für die erste Übernahme ist das
nicht nötig. Steht dazu „… Vorschläge brauchen eine Wahl: unter Einstellungen → Für Fachleute → Zuordnung.“, dort bei jedem den passenden
Bereich mit **Annehmen: …** wählen und **Zuordnung speichern**.

![Die Zuordnung gespeichert, Weiter ist frei](img/echte-daten-05-gespeichert.png)

So sieht es aus, wenn es geklappt hat: Es steht „Zuordnung: gespeichert.“, und **Weiter** ist frei. Codes ohne
Regel stehen darunter mit ihrer Zahl; sie halten nicht auf. **Weiter** anklicken.

## 6. Den Monat wählen und einlesen

Gibt es vor dem ersten Planungsmonat noch keinen ganzen Monat mit Diensten, ist aber in Schichtplaner 5 die Besetzung
eingetragen, zuerst mit **Optionen ändern** unter **Einstellungen → Für Fachleute → Einlesen** bei **Bedarf** „aus
Schichtplaner 5“ wählen und mit dem Link **Daten übernehmen → Monat einlesen** zurück; die Bilder dieser Seite zeigen diesen Fall (im Ordner
stehen nur Dienste der letzten Woche im Dezember 2026).

Dann im Schritt **Monat einlesen** unter **Erster Planungsmonat** den ersten Monat wählen, der in Dispofold geplant
werden soll, üblich den Monat nach dem letzten, der in Schichtplaner 5 geplant ist. Darunter stehen die Dienste je
Monat im Ordner; als geplant zählt ein Monat ab der Hälfte des Medians der letzten 12 Monate mit Diensten bis heute.
Bei weniger als 3 Monaten mit Diensten stehen, wie im Bild, nur die Zahlen da.
Vorbelegt ist der Monat nach dem letzten in Dispofold abgeschlossenen, ohne abgeschlossenen Monat der gewählte; ist
das auch der Monat nach dem letzten im Ordner geplanten, steht „Vorbelegt ist …“ darunter. Dispofold sagt es, wenn der gewählte Monat in der Vergangenheit liegt oder im Ordner schon
geplant ist (dann würde ein alter Monat nachgeplant, und Bereiche, die es
damals noch nicht gab, hätten keinen Bedarf); **Letzter Planungsmonat** bleibt bei „nur der erste Planungsmonat“. Dann **Einlesen** anklicken. Das liest
den Ordner und rechnet die Daten, ändert aber noch nichts in Dispofold.

![Der Schritt Monat einlesen: Jänner 2027 gewählt, darunter die Dienste je Monat im Ordner und der Knopf Einlesen](img/echte-daten-06-einlesen.png)

So sieht es aus, wenn es geklappt hat: Der Schritt **Ergebnis** öffnet sich von selbst, mit „Eingelesen am …“.

## 7. Das Ergebnis ansehen

Zuerst unten „Das verhindert die Planung:“ lesen, wenn es dasteht: Bereiche ohne Mindestbedarf, in denen niemand
eingeteilt würde, oder Schichten mit Diensten ohne Regel. Jeder Punkt hat einen Link zum Schritt, der ihn behebt;
danach Schritt 6 wiederholen. Bereiche ohne Mindestbedarf stehen beim Namen, oben im Ergebnis mit dem Grund und den
Wegen: so lassen und von Hand einteilen, nach dem Übernehmen den Bedarf unter **Stammdaten → Bedarf** eintragen (er
bleibt bei jeder weiteren Übernahme, bis eine Korrekturdatei ohne ihn geladen wird) oder den Bereich aus der Zuordnung nehmen (siehe
[Bereiche ohne Mindestbedarf](plugin-sp5-uebersicht.md#bereiche-ohne-mindestbedarf)). Dann „Zuerst ansehen:“ oben und
die Zahlen: Personen, Bereiche, Schichten.

![Das Ergebnis mit „Zuerst ansehen:“, den Zahlen und den zugeklappten Klappen, als erste Zu prüfen mit 5 Meldungen](img/echte-daten-07-ergebnis.png)

So sieht es aus, wenn es geklappt hat: Die Zahl der Personen stimmt ungefähr mit dem Personalstand überein, und
nichts verhindert die Planung, oder das Übrige ist bekannt und soll für den Anfang so bleiben.

## 8. Den Bericht ansehen

Im Ergebnis die Klappe **Zu prüfen** aufklappen und lesen: Dort steht nur, worum sich jemand kümmern muss, etwa ob
Personen fehlen oder Schichten mit Diensten ohne Bereich geblieben sind. Die Zählerstände stehen zugeklappt unter
**Auskunft zum Lauf** (im Bild aufgeklappt); zu tun ist dort nichts. Danach **Bericht** aufklappen.

![Das Ergebnis mit den Klappen Zu prüfen, Auskunft zum Lauf und Bericht, alle drei aufgeklappt; vom Bericht der Anfang mit Suche und Filtern](img/echte-daten-08-bericht.png)

So sieht es aus, wenn es geklappt hat: Der Bericht nennt die Zahl seiner Zeilen und zeigt sie
darunter nach Art. Was die einzelnen Zeilen bedeuten, steht unter [Bericht](plugin-sp5-bericht.md).

## 9. Übernehmen

**Weiter** anklicken; steht etwas unter „Das verhindert die Planung:“, vorher **Trotzdem weiter** anhaken. Im
Schritt **Übernehmen** steht, was sich ändert, etwa „ersetzt die Daten aus …“. **Übernehmen** anklicken.

**Änderungen aus Dispofold behalten** bleibt dabei leer: Bei der ersten Übernahme aus Schichtplaner 5 gibt es in
Dispofold nichts zu behalten. Ist das Häkchen schon gesetzt, weil vorher etwa die Demodaten geändert wurden, es vor dem
Klick entfernen. Erscheint noch „Stammdaten wurden geändert.“, **Trotzdem übernehmen** wählen; die Stammdaten zum
Ausprobieren werden dann durch die echten ersetzt.

![Die Daten übernommen, der Monat gewählt](img/echte-daten-09-uebernommen.png)

So sieht es aus, wenn es geklappt hat: Darunter steht „Übernahme aus …“ mit der Zahl der Personen, Bereiche und
Schichten und den Monaten, dazu „Gewählt ist jetzt …“ mit dem Monat und dem Knopf **Zum Dienstplan** und der Link
**Bereiche prüfen** (siehe [Bereiche aller Personen](personen.md#bereiche-aller-personen)).

## 10. Den Dienstplan öffnen

**Zum Dienstplan** anklicken.

![Der Dienstplan des übernommenen Monats](img/echte-daten-10-dienstplan.png)

So sieht es aus, wenn es geklappt hat: Der Dienstplan zeigt den übernommenen Monat mit den Personen aus
Schichtplaner 5. Geplant wird wie unter [Planen](planen.md) beschrieben.

## Jeden Monat

**Daten übernehmen** öffnen: Die Einrichtung ist fertig, also steht alles auf einer Seite (die
[Kurzform](plugin-sp5-uebersicht.md#kurzform)). Bei **Erster Planungsmonat** den Monat wählen, **Einlesen**, das
Ergebnis darunter lesen und **Übernehmen**; bei Blockern daneben **Trotzdem übernehmen** anhaken. Vorbelegt sind die
Monate des letzten Einlesens.

## Wenn etwas nicht klappt

- **„Der Ordner von Schichtplaner 5 fehlt oder ist nicht lesbar“:** Schritt 2 wiederholen; am Server die IT
  fragen, ob der Ordner freigegeben ist.
- **„Zuordnung: noch keine.“** oder **„Die Zuordnung fehlt: …“:** Schritt 3 bis 5.
- **„Seit dem Einlesen wurden Ordner, Zuordnung, Optionen oder die Korrekturdatei geändert: bitte zuerst neu einlesen.“:** Schritt 6
  wiederholen.
- **Ein Monat ist abgeschlossen** (etwa der Monat, der vorher mit den Demodaten ausprobiert und abgeschlossen
  wurde): Im Ergebnis steht ein Hinweis mit dem nächsten Schritt. Am einfachsten einen späteren ersten
  Monat wählen und Schritt 6 wiederholen, oder den Monat mit **Unter Ausgeben → Monate wieder öffnen** wieder öffnen
  (siehe auch [Ein Monat ist abgeschlossen](plugin-sp5-uebersicht.md#ein-monat-ist-abgeschlossen)).

  ![Der Hinweis im Ergebnis, wenn ein Monat abgeschlossen ist](img/import-abgeschlossen.png)
- Weitere Runden (Korrekturen in Dispofold, neue Monate, der Vergleich mit der letzten Übernahme) beschreibt
  [Ablauf](plugin-sp5-ablauf.md).
