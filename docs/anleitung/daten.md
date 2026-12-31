# Daten und Korrekturdatei

Das Menü **Daten übernehmen** ist für die Arbeit jeden Monat:

- **Übernehmen** liest die Daten für die Planung ein und übernimmt sie, siehe [Übernehmen](#übernehmen). Eine
  Erweiterung, die Daten liefert, richtet man hier in ihren Schritten ein; was sie im Detail einstellt, steht unter
  **Einstellungen → Für Fachleute** (siehe [Erweiterungen](erweiterungen.md)).

Unter **Ausgeben**, **Monate** stehen die Monate, offen oder abgeschlossen, siehe [Monate](#monate). Dateien zum
Sichern und Weitergeben stehen unter **Einstellungen → Für Fachleute**, siehe [Dateien](#dateien).

Die Rolle „nur lesen“ sieht diese Menüs nicht.

## Übernehmen

![Daten übernehmen mit einer Datensatz-Datei, nummeriert](../screenshots/daten.png)

Übernehmen geht in Schritten. Oben steht die Schrittleiste (1): Der aktuelle Schritt ist hervorgehoben, erledigte
haben ein Häkchen und bleiben anklickbar. Unten führen **Zurück** und **Weiter** (2) durch die Schritte. **Weiter**
ist aus, bis der Schritt fertig ist; daneben steht, was noch fehlt. Jeder Schritt hat eine eigene Adresse, so führen
ein Lesezeichen und das Zurück des Browsers dorthin. Ein Lesezeichen auf einen späteren Schritt öffnet den ersten,
der noch fehlt. Der Planungsmonat der Kopfzeile ist auf dieser Seite ausgeblendet.

1. **Quelle**: nur mit einer Erweiterung, die eine Quelle hat: deren Quelle oder eine **Datensatz-Datei**. Ist die
   Erweiterung noch ausgeschaltet, steht sie trotzdem hier; **Weiter** schaltet sie nach derselben Rückfrage wie unter
   [Erweiterungen](erweiterungen.md) ein und öffnet ihren nächsten Schritt. Die Wahl bleibt für das nächste Mal:
   **Daten übernehmen** öffnet dann gleich diese Quelle. Ohne solche Erweiterung beginnt der Ablauf bei **Datei
   laden**.
2. **Datei laden**: die Datei wählen, im Format von [datenformat.md](../datenformat.md) (vom Exportprogramm oder aus
   **Datensatz exportieren**). Sie wird gleich geprüft; das ändert noch nichts in Dispofold. Eine Datei, die kein
   Datensatz ist oder aus einer anderen Version stammt, wird hier schon abgelehnt. Wer die Seite verlässt, ohne zu
   übernehmen, wählt die Datei beim nächsten Mal neu.
3. **Ergebnis**: der Name der Datei und was in ihr steht: Personen, Bereiche, Schichten und Monate.
4. **Übernehmen**: Darüber steht, was sich ändert, etwa „Datei januar.json: 150 Personen, 5 Bereiche, Jänner 2027;
   ersetzt die Daten aus …“. Mit dem Häkchen **Änderungen aus Dispofold behalten** steht die Vorschau gleich darunter, siehe
   [Neuer Datensatz, Änderungen aus Dispofold behalten](#neuer-datensatz-änderungen-aus-dispofold-behalten). Der
   Knopf **Übernehmen** übernimmt ohne weitere Rückfrage. Nur wenn Stammdaten in Dispofold geändert wurden und das
   Häkchen aus ist, fragt die Seite zuerst, ob sie ersetzt oder behalten werden sollen (siehe unten).

Die Quelle einer Erweiterung zeigt nach **Quelle** ihre eigenen Schritte; die mitgelieferte Erweiterung hat dafür
eine eigene Hilfeseite (siehe [Erweiterungen](erweiterungen.md)).

Nach dem Übernehmen nennt die Seite, was übernommen wurde („Übernahme aus „…“: 150 Personen, 5 Bereiche, 13
Schichten, Monate 2027-01.“), stellt die Kopfzeile auf den ersten Planungsmonat der Daten und bietet **Bereiche
prüfen** und **Zum Dienstplan** an (siehe [Bereiche aller Personen](personen.md#bereiche-aller-personen)).

- Übernehmen ersetzt die Stammdaten und die Planungsmonate, die in der Datei stehen. Vorhandene Pläne offener
  Monate bleiben, verlieren aber die Dienste und Tage von Personen und Schichten, die es in den neuen Stammdaten
  nicht mehr gibt (etwa der Plan der Demodaten nach der Übernahme eigener Daten); bleibt in einem Plan nichts übrig,
  zeigt der Dienstplan „noch kein Plan“. Ebenso verlieren die Eingaben offener Monate, die nicht in der Datei
  stehen, die Abwesenheiten, Wünsche und Vorgaben dieser Personen und Schichten. Pläne und Eingaben abgeschlossener
  Monate und eines Monats, der gerade geplant wird, bleiben, wie sie sind.
- Fehlt in der Datei eine Schicht, die ein abgeschlossener Monat noch braucht, bleibt sie ab 0.80.0 in den Stammdaten
  und [ruht](stammdaten.md#eine-schicht-ruhen-lassen); ruhte sie vorher nicht, nennt sie eine Warnung. Ist sie
  in einer späteren Datei wieder enthalten, ruht sie weiter, bis jemand sie wieder aktiviert; auch das sagt eine
  Warnung. Neue Wünsche und Vorgaben auf eine ruhende Schicht lässt die Übernahme weg, ebenfalls mit einer Warnung.
- Ein abgeschlossener Monat kann nicht überschrieben werden.
- Während einer Planung eines Monats aus der Datei kann nicht übernommen werden.
- **Warnungen** (etwa zwei Abwesenheiten einer Person am selben Tag) stehen unter der Meldung; übernommen wird
  trotzdem.

**Wenn etwas falsch ist,** wird nichts übernommen, und die Liste aller Fehler erscheint, nur mit Ids, ohne Namen:

![Eine abgelehnte Übernahme mit der Liste der Fehler](../screenshots/daten-fehler.png)

Die Fehler sind im Quellsystem oder in der Datei zu beheben, dann neu einlesen und übernehmen. Häufige Fehler und
ihre Bedeutung stehen unter [Häufige Fragen und Fehlerbehebung](fragen.md#übernahme).

**Wenn Stammdaten in Dispofold geändert wurden** und das Häkchen **Änderungen aus Dispofold behalten** nicht gesetzt
ist, würde das Übernehmen diese Änderungen überschreiben. Das Programm fragt dann nach:

![Die Rückfrage, wenn Stammdaten in Dispofold geändert wurden](../screenshots/daten-rueckfrage.png)

- **Datensatz exportieren** sichert den jetzigen Stand als Datei.
- **Änderungen behalten** zeigt die Vorschau wie mit dem Häkchen.
- **Trotzdem übernehmen** ersetzt die Stammdaten; die Änderungen gehen verloren.
- **Abbrechen** übernimmt nichts.

**Demodaten** sind keine Quelle von **Daten übernehmen**. Es gibt sie nur, solange Dispofold keine echten Daten hat:
auf dem leeren Start **Demodaten zum Ausprobieren laden** (siehe [Schnellstart](schnellstart.md#3-demodaten-laden))
und über den Demodaten unter [Dateien](#dateien) **Demodaten laden (Jänner 2027)**. Sie laden 150 erfundene Personen
in fünf Bereichen mit Eingaben für Jänner 2027, ersetzen alle Stammdaten und löschen die Pläne und Eingaben der
offenen Monate. Sind echte Daten da, gibt es den Knopf nicht, und Dispofold lehnt die Demodaten ab.

## Neuer Datensatz, Änderungen aus Dispofold behalten

> **Für den Anfang überspringen:** Wichtig erst, wenn nach Änderungen in Dispofold ein neuer Datensatz aus dem
> Quellsystem kommt.

Wer Personen, Einschränkungen oder Bedarf in Dispofold ändert und später einen neuen Datensatz aus dem
Quellsystem übernimmt, würde diese Änderungen überschreiben. Dafür gibt es zwei Wege, die man auch zusammen
verwenden kann:

1. **Beim Übernehmen behalten:** unter **Daten übernehmen** den neuen Datensatz laden und im Schritt **Übernehmen**
   das Häkchen **Änderungen aus Dispofold behalten** setzen (es ist gesetzt, sobald seit der letzten Übernahme etwas
   geändert wurde). Gleich darunter nennt eine Vorschau, wie viele Änderungen übernommen werden, wo auch der neue
   Datensatz etwas geändert hat (dort gilt der Wert aus Dispofold; hat der neue Datensatz schon denselben Wert, etwa
   über die Korrekturdatei, steht das Feld nicht dort) und was nicht übernommen werden kann. **Übernehmen** führt die
   Übernahme aus. Eingaben eines Monats (Abwesenheiten, Wünsche, Vorgaben) behält das Häkchen nicht: Wird ein schon
   übernommener Monat noch einmal übernommen, kommen sie neu aus der Quelle, von Hand eingetragene gehen verloren.

   ![Die Vorschau einer Übernahme mit den Änderungen aus Dispofold](../screenshots/daten-vorschau.png)
2. **Im Quellsystem nachtragen:** **Änderungen als Korrekturdatei exportieren** speichert alle geltenden
   Korrekturen als Datei `korrekturen.json`: die, die das Exportprogramm bei der letzten Übernahme schon
   angewendet hatte, und die Änderungen seit der Übernahme, je Person und Feld mit dem neueren Wert. Die neue
   Datei ersetzt die bisherige `korrekturen.json` einfach; zusammenführen muss man nichts. Das Exportprogramm
   wendet sie bei jedem weiteren Export an, so kommen sie mit jedem neuen Datensatz wieder mit. Die Meldung nennt,
   wie viele Einträge aus früheren Korrekturen stammen und wie viele seit der Übernahme geändert wurden. Was die
   Datei nicht ausdrücken kann (zum Beispiel in Dispofold neu angelegte Personen), steht darunter als Liste: Das ist
   im Quellsystem nachzutragen.

   Nennt die letzte Übernahme die schon angewendeten Korrekturen nicht (ein älteres Exportprogramm oder eine andere
   Quelle), sagt die Meldung das: Dann enthält die Datei nur die Änderungen seit der Übernahme und darf eine
   bisherige Korrekturdatei nicht ersetzen. Abhilfe: das Exportprogramm aktualisieren, mit der bisherigen
   Korrekturdatei neu exportieren, mit **Änderungen aus Dispofold behalten** übernehmen (sonst gehen die
   Änderungen seit der letzten Übernahme verloren), dann die Korrekturdatei speichern. Nach den Demodaten erscheint
   dieser Hinweis immer, denn sie kommen nicht aus einem Exportprogramm.

In Dispofold neu angelegte Personen und geänderte Namen lassen sich weder mit der Korrekturdatei noch mit
**Änderungen aus Dispofold behalten** übernehmen (die Vorschau der Übernahme listet sie weiter auf): Man trägt sie im
Quellsystem ein, dann kommen sie mit dem nächsten Export, oder legt die Person nach der Übernahme in Dispofold wieder
an beziehungsweise ändert den Namen dort erneut.

Behalten werden Änderungen an Personen (Wochenstunden, Bereiche, Stundenkonto, Ersatzruhe, Eintritt und
Austritt, gewohnte Verteilung, Familienregeln), an ihren Einschränkungen, entfernte Personen, Personen, die nicht
mehr aus dem Quellsystem übernommen werden (oder wieder), und der Bedarf je Bereich. Nicht behalten werden neu
angelegte Personen, geänderte Namen und Kürzel sowie Änderungen an Bereichen, Schichten, Abwesenheitsarten und
Feiertagen. Der [Vorrang im Bereich](stammdaten.md#vorrang-im-bereich) bleibt bei jeder Übernahme stehen, die keinen
eigenen mitbringt.

## Monate

![Ausgeben, Monate](../screenshots/daten-monate.png)

Unter **Ausgeben**, **Monate** stehen die Monate mit Daten oder Plan, je Zeile der Zustand (**offen** oder
**abgeschlossen**) und der Stand des Plans. **Monat abschließen …** zeigt dieselbe Prüfliste wie auf **Ausgeben**,
**Monat wieder öffnen** öffnet einen abgeschlossenen Monat nach einer Rückfrage. Ein Klick auf den Monat wählt ihn und
öffnet den Dienstplan. Mehr dazu unter [Monat abschließen](monatsabschluss.md).

<!-- the former heading "Sichern": links to daten#sichern still land here -->
<a id="sichern"></a>

## Dateien

Unter **Einstellungen → Für Fachleute** stehen drei Teile, davor die Teile eingeschalteter Erweiterungen. **Planung** hält Startwert, Zeitlimit und Schrittzahl
für **Planen** in diesem Browser (siehe [Eigene Planungswerte](planen.md#eigene-planungswerte)). **Dateien** hat die
Dateien zum Sichern und Weitergeben, für den gewählten Monat: exportieren, die Korrekturdatei, pseudonymisieren und einen Plan zurückholen.
**Sicherung** sichert alle Daten in einer verschlüsselten Datei und stellt sie wieder her (siehe [Sicherung](sicherung.md)). Einen Datensatz holt
**Datensatz-Datei übernehmen** zurück, mit den Schritten unter **Daten übernehmen** (siehe [Übernehmen](#übernehmen)).
Ohne Daten oder über den Demodaten lädt **Demodaten laden (Jänner 2027)** nach einer Rückfrage die Demodaten neu; mit
echten Daten gibt es den Knopf nicht (siehe [Übernehmen](#übernehmen)).
Eine Erweiterung kann darunter eigene Dateien anbieten (siehe [Erweiterungen](erweiterungen.md)).

### Was die Dateien enthalten

Datensatz und Plan sind Dateien zum Zurückholen oder Weitergeben, keine vollständige Sicherung:

| Was | Datensatz | Plan (JSON, je Monat) | Vollständige Sicherung |
|---|---|---|---|
| Stammdaten (auch die hier geänderten) | ja | nein | ja |
| Eingaben der Monate (Abwesenheiten, Wünsche, Vorgaben) | ja | nein | ja |
| Plan eines Monats mit Fixierungen | nein | ja | ja |
| Abgeschlossene Monate und ihre Zahlen für die Historie | nein | nein | ja |
| Regeln und Gewichte, Einstellungen von Erweiterungen | nein | nein | ja |

Die vollständige Sicherung ist die Vollsicherung: alle Daten in einer verschlüsselten Datei, erstellt und
wiederhergestellt unter **Einstellungen → Für Fachleute → Sicherung** (siehe [Sicherung](sicherung.md)), im Programm
am eigenen Rechner wie am Server. Daneben bleibt im Programm am eigenen Rechner die Kopie der Ordner `daten` und
`versionen`, während Dispofold geschlossen ist (Einzelheiten in [betrieb.md](../betrieb.md#desktop-programm),
Abschnitt „Sicherung und Wiederherstellung“), und am Server die Sicherung der Datenbank durch die IT
([betrieb.md](../betrieb.md#sicherung-und-wiederherstellung)). Eine Sicherung aus einer älteren
Version bringt die neue Version beim Start selbst auf den aktuellen Stand; danach zeigen geplante Monate einmal
**Plan veraltet: neu planen**, wenn die neue Version Pläne anders bewertet.

Wer nur die Dateien hat: zuerst den Datensatz unter **Daten übernehmen** einlesen und übernehmen, dann je Monat den Monat
wählen und dessen Plan unter **Plan importieren** zurückholen.

### Exportieren

- **Datensatz exportieren** speichert alle Stammdaten und die Eingaben aller Monate als Datei im Format von
  [datenformat.md](../datenformat.md). Die Datei lässt sich später wieder einlesen und übernehmen. Sie enthält
  personenbezogene Daten (auch Stundenkonten, Einschränkungen und Familienregeln) und ist entsprechend sicher
  aufzubewahren.
- **Plan Jänner 2027 exportieren** (mit dem gewählten Monat) als XLSX (Excel), CSV oder JSON, hier oder auf der Seite
  **Ausgeben**. XLSX ist zum Weiterbearbeiten in einer Tabellenkalkulation, CSV für andere
  Programme, JSON zum späteren **Plan importieren**. Im Programmfenster der Desktop-Version landet die Datei im
  Ordner Downloads, eine Meldung nennt den Namen.
- Während einer Planung ist der Export gesperrt.
- Hat der Plan Regelverstöße, endet der Dateiname auf `-mit-verstoessen`. In XLSX heißt das Blatt „Dienstplan mit
  Verstößen“ und trägt den Hinweis „Achtung: … Regelverstöße, Plan nicht verwendbar“ (bei einem „Regelverstoß“); in
  CSV steht dieser Hinweis in der ersten Zeile.

### Korrekturdatei

![Die Meldung nach dem Speichern der Korrekturdatei](../screenshots/beispiel-korrekturdatei.png)

**Änderungen als Korrekturdatei exportieren** speichert alle geltenden Korrekturen (die bei der letzten Übernahme schon
angewendeten und die seit der Übernahme in Dispofold geänderten Stammdaten) als `korrekturen.json` für das
Exportprogramm; sie ersetzt die bisherige Datei, siehe
[Neuer Datensatz, Änderungen aus Dispofold behalten](#neuer-datensatz-änderungen-aus-dispofold-behalten). Die
Meldung danach sagt:

- wie viele Änderungen die Datei enthält („Korrekturdatei mit 2 Änderungen gespeichert.“) und, wenn die letzte
  Übernahme sie nennt, wie viele aus früheren Korrekturen stammen;
- ob die letzte Übernahme die schon angewendeten Korrekturen nennt; wenn nicht, enthält die Datei nur die
  Änderungen seit dieser Übernahme und darf eine bisherige Korrekturdatei nicht einfach ersetzen;
- was nicht in die Datei kommt und im Quellsystem nachzutragen ist, zum Beispiel neu angelegte Personen. Mit den
  Demodaten steht dort außerdem „1 Person hat keine Id aus E und Nummer; der Export aus dem Quellsystem überspringt
  diese Korrekturen.“: Das Exportprogramm kennt Personen nur unter Ids aus dem Buchstaben E und einer Nummer, die
  erfundenen Personen der Demodaten haben andere Ids.

Gibt es keine Korrektur, wird keine Datei gespeichert („Es gibt keine Änderung für die Korrekturdatei; es wurde
keine Datei gespeichert.“). Wurde seit der Übernahme aber etwas geändert und wieder zurückgenommen, etwa ein
Ausschluss (siehe [Nicht mehr aus dem Quellsystem übernehmen](personen.md#nicht-mehr-aus-dem-quellsystem-übernehmen)),
wird eine Datei ohne Einträge gespeichert, die eine dazwischen gespeicherte ersetzt, und die Meldung nennt, wie
viele Personen wieder übernommen werden.

**Wann:** nach jeder Änderung an Personen, Einschränkungen oder Bedarf, spätestens vor dem nächsten Export aus dem
Quellsystem. Die Datei bekommt die IT oder wer das Exportprogramm betreut.

#### Korrekturdatei laden

Wer bisher mit einem Exportprogramm und einer Korrekturdatei gearbeitet hat und nun direkt aus einer Erweiterung
übernimmt (siehe [Erweiterungen](erweiterungen.md)), bringt diese Datei einmal nach Dispofold, am besten vor der
ersten Übernahme. Ohne sie fehlen der Übernahme die Korrekturen daraus (Einschränkungen, Ausschlüsse, Wochenstunden
und so weiter), und der Plan gibt Personen Dienste, die sie nie machen. Laden lässt sie sich hier und unter **Daten
übernehmen** im Schritt **Übernehmen** einer Erweiterung, in der zugeklappten Klappe **Korrekturdatei laden**; ist
eine Datei geladen, nennt die Klappe das Datum.

![Die Zusammenfassung vor dem Laden einer Korrekturdatei](../screenshots/korrekturdatei-laden.png)

1. Unter **Vorhandene Korrekturdatei (JSON)** die Datei wählen (meist `korrekturen.json`) und **Korrekturdatei
   laden**. Gespeichert wird noch nichts.
2. Dispofold prüft die Datei wie das Exportprogramm. Ist sie keine Korrekturdatei, hat sie eine unbekannte
   Version (verstanden werden die Versionen 1 und 2) oder sind ihre Abschnitte kein Objekt, sagt die Meldung das und
   lädt nichts.
3. Sonst zeigt **Das bringt die Datei**: wie viele Personen sie nennt und wie viele davon schon in den Daten sind
   (auf einer leeren Datenbank zeigt das erst die Übernahme), die Einträge je Feld und unter **Wird nicht angewendet**
   die Einträge, die nicht wirken, mit dem Grund (ein unbekanntes Feld, ein ungültiger Wert, ein unbekannter
   Bereich, eine Person, die es nicht gibt, und so weiter). Die Erweiterung prüft jeden Eintrag bei der Übernahme
   noch einmal und meldet, was sie überspringt.
4. **Laden** speichert die Datei. Darunter steht dann „Geladene Korrekturdatei vom …: sie wartet auf die nächste
   Übernahme aus einer Erweiterung.“ mit derselben Zusammenfassung.

So wirkt die geladene Datei:

- Die nächste Übernahme aus einer Erweiterung wendet sie an, als hätte eine frühere Übernahme sie angewendet.
  Danach gehört sie zu den Korrekturen dieser Übernahme: Die Meldung „Geladene Korrekturdatei“ verschwindet, und
  **Änderungen als Korrekturdatei exportieren** enthält ihre Einträge weiter.
- Änderungen in Dispofold seit der letzten Übernahme gewinnen je Person und Feld. Hat man etwa die Wochenstunden
  einer Person in Dispofold geändert, gelten diese, ihre übrigen Einträge aus der Datei gelten weiter. Die
  Zusammenfassung sagt, wie viele Einträge so überdeckt werden.
- Die geladene Datei gewinnt je Eintrag: Was sie nennt, ersetzt den Eintrag der Korrekturen, die die letzte Übernahme
  angewendet hat; was sie nicht nennt, bleibt. Wer eine Korrektur zurücknehmen will, nennt sie in der Datei mit dem
  Wert aus der Quelle, oder nimmt den Bedarf eines Bereichs im Ergebnis des Einlesens wieder aus der Quelle (**Mindestbesetzung
  aus der Historie**, siehe die Anleitung der Erweiterung). Die Zusammenfassung nennt, wie viele Einträge so ersetzt werden.
- Erneutes Laden ersetzt die geladene Datei (die Schaltfläche heißt dann **Laden und die geladene Datei
  ersetzen**). **Geladene Datei entfernen** nimmt sie zurück, solange keine Übernahme sie angewendet hat.
- Das Übernehmen einer Datensatz-Datei ändert an der geladenen Datei nichts und wendet sie nicht an.
- Bis zur Übernahme aus einer Erweiterung bekommt auch **Änderungen als Korrekturdatei exportieren** die geladene
  Datei mit den Änderungen aus Dispofold darüber, auch auf einer leeren Datenbank.

Gibt es gar keine Korrekturen (keine geladene Datei, keine Änderung in Dispofold und keine Korrektur aus der letzten
Übernahme), steht über jeder Übernahme aus einer Erweiterung ein Hinweis; sein Link öffnet die Klappe **Korrekturdatei
laden** direkt darunter. Bei einer Datensatz-Datei gibt es weder Hinweis noch Klappe, weil sie die geladene Datei
nicht anwendet. Wer bisher mit einer Korrekturdatei exportiert hat, lädt sie
vor dem ersten Übernehmen: Sonst fehlen Einschränkungen, Ausschlüsse und Wochenstunden daraus, und der Plan gibt
Personen Dienste, die sie nie machen.

### Pseudonymisieren

> **Für den Anfang überspringen:** Nur nötig, wenn Daten für eine Fehlersuche weitergegeben werden.

![Pseudonymisieren mit den drei Dateien](../screenshots/daten-pseudonym.png)

**Pseudonymisierte Kopie erstellen** erstellt den Datensatz und den Plan des gewählten Monats mit Pseudonymen
(P001, P002, ...) statt Namen, zum Weitergeben, etwa für eine Fehlersuche. Namen, Kürzel und Ids der Personen
werden ersetzt, die Namen von Bereichen, Schichten und Abwesenheitsarten durch ihren Code, Notizen der
Familienregeln geleert. Danach speichern **Datensatz speichern** und **Plan speichern** die beiden Dateien zum
Weitergeben. **Schlüssel speichern** speichert die Zuordnung der Pseudonyme zu den Personen: Sie bleibt in der
Planung und wird nie weitergegeben. Steht nach dem Pseudonymisieren noch ein Name in den Dateien, exportiert das
Programm nichts und nennt die Stelle.

### Plan importieren

> **Für den Anfang überspringen:** Nur nötig, um einen früher exportierten Plan zurückzuholen.

**Plan importieren** ersetzt den Plan des gewählten Monats durch einen früher exportierten Plan desselben Monats
im JSON-Format, nach einer Rückfrage. Gehört die Datei zu einem anderen Monat, meldet das Programm „Die Datei
enthält den Plan für …, gewählt ist …“; dann zuerst den Planungsmonat umstellen. **Wann:** um einen früheren Stand
zurückzuholen, etwa nach einer missglückten Planung.
