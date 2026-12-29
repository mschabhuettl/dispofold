# Schichtplaner 5: Einlesen und Übernehmen

Unter **Daten übernehmen** mit der Quelle **Schichtplaner 5** wird aus Schichtplaner 5 eingelesen und übernommen.
Das ist die einzige Stelle dafür. Der Ablauf hat nach **Quelle** diese Schritte: **Ordner** und **Zuordnung** (die
Einrichtung), **Monat einlesen** (rechnet die Daten, ändert aber nichts), **Ergebnis** (was eingelesen wurde, was
die Planung verhindert) und **Übernehmen** (übernimmt genau das Eingelesene). Den ganzen Weg beschreibt
[Ablauf](plugin-sp5-ablauf.md), den kurzen Weg für den Anfang [Echte Daten aus Schichtplaner 5](plugin-sp5-echte-daten.md).

![Die Kurzform von Daten übernehmen mit der Quelle Schichtplaner 5: Monat einlesen mit den Diensten je Monat im Ordner, darunter das Ergebnis](img/uebersicht.png)

Beim ersten Mal steht oben die Schrittleiste. Erledigte Schritte haben ein Häkchen und bleiben anklickbar. **Weiter** ist aus, bis
der Schritt fertig ist; daneben steht, was noch fehlt. Die Adresse nennt den Schritt, etwa
`#/uebernehmen/sp5/zuordnung`: Ein Lesezeichen führt dorthin, und fehlt davor noch ein Schritt, öffnet die Seite
diesen mit einem Satz dazu.

Dispofold merkt sich die Quelle. Ist die Einrichtung fertig, zeigt **Daten übernehmen** die
[Kurzform](#kurzform) wie im Bild. Die Seiten „Lauf und Import“, „Bericht“ und „Vergleich“ früherer Versionen führen
ebenfalls hierher; Bericht und Vergleich stehen jetzt im Schritt **Ergebnis**.

## Ordner

Der Datenordner von Schichtplaner 5 (mit `5EMPL.DBF` und den anderen Tabellen). Am Server sind nur die Ordner
wählbar, die die IT freigegeben hat (siehe [Betrieb](../betrieb.md#erweiterungen)); am eigenen Rechner öffnet
**Ordner wählen …** den Ordnerdialog. Ein gewählter Ordner ist gleich gespeichert und geprüft: Darunter steht etwa
„✓ Ordner /quellen/ordner: 57 Personen gefunden“, oder was nicht stimmt. **Weiter** geht, sobald der
Ordner lesbar ist.

## Zuordnung

Welche Schichten, Gruppen und Abwesenheiten wohin gehören (siehe [Zuordnung](plugin-sp5-zuordnung.md)).

- **mapping.json laden:** Die Datei ersetzt die gespeicherte Zuordnung (mit Rückfrage, wenn es schon eine gibt)
  und ist gleich gespeichert. Hat sie Fehler, bleibt die Zuordnung, wie sie war, und die Fehler stehen darunter.
- **Vorschläge annehmen:** nimmt alle Vorschläge aus dem Ordner an und speichert sie. Vorschläge mit zwei Bereichen
  zur Wahl bleiben aus; der Satz danach nennt ihre Zahl, gewählt wird unter **Einstellungen → Für Fachleute → Zuordnung**.
- Darunter steht „Zuordnung: gespeichert.“ und, wenn Codes des Ordners keine Regel haben, ihre Zahl, etwa
  „1 Schicht, 1 Gruppe ohne Regel“, mit dem Link **Liste**. Sie sperren **Weiter** nicht; haben sie Dienste, nennt
  sie das Ergebnis als Blocker. Im Ergebnis steht dieselbe Zahl.
- **Zuordnung bearbeiten** führt zu **Einstellungen → Für Fachleute → Zuordnung** mit dem ganzen Editor. Die alte
  Adresse des Reiters Zuordnung führt in diesen Schritt.

**Weiter** geht, sobald eine Zuordnung gespeichert ist.

## Monat einlesen

- **Erster Planungsmonat** und **Letzter Planungsmonat:** der Zeitraum, als Monate mit Namen (Jänner 2027).
  **Letzter Planungsmonat** ist „nur der erste Planungsmonat“ oder bis zu 12 Monate danach. Üblich ist als erster
  Planungsmonat der Monat nach dem letzten, der in Schichtplaner 5 geplant ist. Die Historie endet mit dem Monat
  davor, und seine Dienste geben die Dienste vom Tag davor.
- **Dienste je Monat im Ordner:** Unter den Feldern stehen die Dienste der letzten 6 Monate bis heute, jedes
  späteren Monats bis zum letzten mit Diensten (höchstens 12 Monate voraus) und jedes noch späteren mit Diensten,
  etwa „Dezember 2026: 812 Dienste, geplant“, „Jänner 2027: 100 Dienste, weniger als die Hälfte von 806“ oder
  „Februar 2027: keine Dienste“. Als geplant zählt ein Monat mit mindestens der Hälfte des Medians der letzten 12
  Monate mit Diensten bis heute; die Zeile darüber nennt den Median und diese Schwelle. Haben bis heute weniger als
  3 Monate Dienste, rechnet der Median mit den letzten 12 Monaten mit Diensten, auch den späteren, und die Zeile
  sagt das. Ein erst begonnener Monat, ein paar vorab eingetragene Dienste oder ein vertipptes Datum bleiben so
  darunter, eine Zeit, in der der Standort größer war, zählt nicht mit. Hat der Ordner insgesamt weniger als 3
  Monate mit Diensten, gibt es keinen Median: Dann stehen nur die Zahlen da, kein Monat heißt geplant, und ein
  gewählter Monat mit Diensten wird mit seiner Zahl genannt. Gezählt werden die Dienste ohne den Soll-Plan und ohne die Zyklen (5CYASS): Ein Monat,
  der nur über Zyklen geplant ist, steht mit „keine Dienste“ da. Die Zahlen sind ein Anhalt: Ob ein Monat fertig
  geplant ist, weiß nur, wer ihn plant. Schwankt der Betrieb stark, etwa ein Monat mit halber Besetzung oder eine
  ruhige Saison, kann ein fertig geplanter Monat unter der Schwelle liegen, bis der Median nachzieht.
- **Vorbelegt** sind die Monate des letzten Einlesens. Gab es noch keines, ist es der Monat nach dem letzten in
  Dispofold abgeschlossenen, ohne abgeschlossenen Monat der gewählte. Ist der Monat nach dem letzten
  abgeschlossenen zugleich der Monat nach dem letzten im Ordner geplanten und liegt er vom Monat vor dem heutigen
  bis 12 Monate danach, ohne in Dispofold schon geplant zu sein, steht „Vorbelegt ist …“ darunter. Die Felder
  stehen sofort da, die Liste kommt nach; sie ändert die Felder nicht. Wählbar sind die 12 Monate vor und nach dem
  vorbelegten und immer die Monate vom Monat vor dem heutigen bis 12 Monate danach.
- Liegt der gewählte Monat in der Vergangenheit oder ist er im Ordner schon geplant, steht darunter, was das heißt,
  etwa: „März 2026 liegt in der Vergangenheit. Einlesen plant diesen Monat in Dispofold: Die Historie endet mit dem
  Monat davor, und Bereiche, die es damals noch nicht gab, haben keinen Bedarf. Der Monat nach dem letzten im
  Ordner geplanten ist Jänner 2027.“ (Den Monat nach dem letzten im Ordner geplanten nennt der Hinweis nur, wenn
  er vom Monat vor dem heutigen bis 12 Monate danach liegt und in Dispofold weder geplant noch abgeschlossen ist.) Bei einem geplanten Monat, der nicht vergangen ist: „Einlesen plant ihn in Dispofold neu“. Ist der Monat davor noch nicht geplant, ein früherer aber schon, steht dort „Der Monat davor, Jänner 2027,
  hat im Ordner erst 100 Dienste und ist dort wohl noch nicht ganz geplant: …“. Einlesen bleibt möglich, etwa um
  einen alten Monat bewusst nachzuplanen. Hat der Monat in Dispofold schon Eingaben oder einen Plan, sagt der
  Hinweis, was Übernehmen mit ihm macht: Es ersetzt seine Eingaben (Abwesenheiten, Wünsche, Vorgaben,
  Vormonatsdienste); von Hand eingetragene gehen verloren, auch mit „Änderungen aus Dispofold behalten“, denn das
  Häkchen behält nur Änderungen an Personen, Einschränkungen und Bedarf. Ein Plan bleibt und wird neu bewertet;
  Zellen, deren Vorgabe wegfällt, sind nicht mehr fixiert, und Zellen von Personen und Schichten, die es nicht mehr
  gibt, fallen weg. Würde Übernehmen einen in Dispofold abgeschlossenen Monat ändern, wird die ganze Übernahme
  verweigert, auch für die anderen Monate.
  Der Hinweis gilt dem ersten Planungsmonat; ob ein späterer Monat des Zeitraums schon geplant ist, sagt er nicht.
- **Optionen** (zugeklappt): mit welchen Optionen eingelesen wird, in Worten. Geändert werden sie unter
  [Einstellungen → Für Fachleute → Einlesen](#optionen); der Link **Optionen ändern** führt dorthin.
- **Einlesen:** liest den Ordner, wendet die Korrekturdatei von Dispofold an und rechnet den Datensatz, mit den
  gespeicherten Optionen. Das ändert noch nichts in Dispofold. Danach geht es von selbst zum Ergebnis.

Werden nach dem Einlesen Ordner, Zuordnung oder Optionen geändert oder eine Korrekturdatei geladen oder entfernt
(auch auf einer anderen Seite oder in einer anderen Sitzung), steht hier „Seit dem Einlesen wurden Ordner, Zuordnung,
Optionen oder die Korrekturdatei geändert: bitte zuerst neu einlesen.“, und **Weiter** ist aus, bis neu eingelesen
ist. Wird die Korrekturdatei im Schritt **Übernehmen** in der Klappe **Korrekturdatei laden** geladen oder entfernt,
geht der Ablauf von selbst hierher zurück. Antwortet der Ordner nicht binnen weniger Sekunden (etwa eine nicht erreichbare Netzfreigabe), lässt sich das
nicht prüfen: Dann steht hier „Der Ordner antwortet gerade nicht …“ mit dem Link zum Schritt **Ordner**, und
**Weiter** und **Übernehmen** bleiben aus, bis er wieder antwortet.

## Optionen

![Die Optionen unter Einstellungen → Für Fachleute → Einlesen, Erweitert aufgeklappt; Bedarf steht auf „aus Schichtplaner 5“](img/optionen.png)

Unter **Einstellungen → Für Fachleute → Einlesen** stehen die Optionen: wie das Einlesen rechnet. Sie gelten für jedes
Einlesen, bis man sie ändert; eine Änderung wird gleich gespeichert, daneben steht kurz „gespeichert“. Sie gilt ab
dem nächsten Einlesen; der Link **Daten übernehmen → Monat einlesen** führt zurück. Was jede Option tut, sagt ihr „i“
mit einem Beispiel und die Tabelle unter
[Übernahme aus Schichtplaner 5](plugin-sp5-sp5.md#einschalten-und-einstellen). Was man selten braucht, steht unter
**Erweitert**. Verhindert eine Option des letzten Einlesens die Planung (siehe [Ergebnis](#ergebnis)), führt der
Link des Blockers hierher, und der Cursor steht in dieser Option.

## Ergebnis

Ist der Monat vor dem ersten Planungsmonat im Ordner nicht geplant, ein früherer aber schon (nach derselben Regel wie
im Schritt **Monat einlesen**, unabhängig von **Monate Historie**), steht ganz oben, etwa: „Der Monat davor (Februar
2027) hat im Ordner nur 100 Dienste, ein Monat dort im Median 812: Er ist wohl noch nicht ganz geplant. Dann fehlen
die Dienste vom Tag davor, und Bedarf und neue Bereiche aus der Historie rechnen mit dem fast leeren Monat. Üblich ist,
als ersten Planungsmonat den Monat nach dem letzten im Ordner geplanten zu wählen: Jänner 2027.“ Ist dieser Monat in
Dispofold schon geplant oder abgeschlossen, empfiehlt der Hinweis ihn nicht. Der Link führt zum Schritt **Monat
einlesen**; dort den passenden Monat wählen und neu einlesen. Der fast leere Monat in der Historie kann
Bereiche ohne Mindestbedarf ergeben. Das Urteil „Der Lauf sieht in Ordnung aus“ steht dann nicht.

1. Oben „Zuerst ansehen:“ mit einer Zeile je Punkt, etwa Zeilen mit rotem Hinweis (ungültige Korrektur oder
   fehlende Person) oder neue Bereiche, deren jüngster Bedarf übernommen wurde. Nur wenn nichts zutrifft und nichts
   die Planung verhindert, heißt es „Der Lauf sieht in Ordnung aus“. Siehe [Bericht](plugin-sp5-bericht.md).
2. „Eingelesen am …“ mit den Monaten.
3. Drei Zahlen: Personen, Bereiche und Schichten. Hat die Korrekturdatei Einträge, steht darunter „Die
   Korrekturdatei wurde angewendet“ mit ihrer Zahl.
4. Zum Aufklappen: **Zu prüfen** (mit ihrer Zahl im Kopf: was jemand tun oder entscheiden muss), **Auskunft zum Lauf**
   (Zählerstände, die Zahlen je Bereich als Tabelle, mit einer Suche und Filtern nach Art und Bereich), **Bericht** (oben die übrigen
   Zahlen: Dienste, Bedarfsregeln, Berichtszeilen und Zeilen der Korrekturdatei; siehe
   [Bericht](plugin-sp5-bericht.md)), **Vergleich mit der letzten Übernahme** (siehe
   [Vergleich](plugin-sp5-lauf-vergleich.md)), **Eingelesen mit diesen Optionen** und, wenn Codes des Ordners keine
   Regel haben, „Zuordnung: 1 Schicht, 1 Gruppe ohne Regel“ mit der Liste (etwa „Schicht T1“, „Gruppe Projekt“).

Unten über **Weiter** steht „Das verhindert die Planung:“ mit einer Zeile je Blocker:

- Bereiche ohne Mindestbedarf, beim Namen, etwa „Für 1 Bereich gibt es keinen Mindestbedarf, dort würde niemand
  eingeteilt: Disposition“: Dort würde der Plan niemanden einteilen. Der Link führt zum Schritt **Ergebnis**, dessen
  Kasten oben den Grund und die Wege nennt (siehe [Bereiche ohne Mindestbedarf](#bereiche-ohne-mindestbedarf)).
- **Neue Bereiche** mit Diensten erst in den letzten Monaten der Historie: Ohne ihren jüngsten Bedarf hätten sie
  keinen Mindestbedarf. Der Link öffnet die Option **Bedarf neuer Bereiche aus den letzten Monaten**.
- **Schichten mit Diensten ohne Regel:** Ihre Dienste fehlen im Plan, bis die Zuordnung sie trifft. Der Link führt
  zum Schritt **Zuordnung**.

Mit Blockern ist **Weiter** erst frei, wenn **Trotzdem weiter** angehakt ist; das Häkchen gilt, solange die Seite
offen ist und dieselben Blocker dastehen. Ohne Blocker gibt es kein Häkchen.

Das Eingelesene bleibt, bis jemand neu einliest oder der Server neu startet. Danach fehlt der Schritt **Monat
einlesen** wieder; dann einfach noch einmal **Einlesen**.

### Bereiche ohne Mindestbedarf

Hat ein Bereich nach dem Einlesen keinen Mindestbedarf, würde der Plan dort niemanden einteilen. Oben im Ergebnis
steht dann ein Kasten mit den Bereichen beim Namen, dem Grund und den Wegen, in der Kurzform genauso. Hat kein
Bereich einen Mindestbedarf, steht dort zuerst die Option **Bedarf** (sie bestimmt, woher der Bedarf aller Bereiche
kommt), die übrigen Wege kurz darunter. Sonst:

- **Grund:** Beim Bedarf aus der Historie zählt Dispofold je Uhrzeit, wie viele an den gleichen Tagen (etwa allen
  Montagen) in den gezählten Diensten eingeteilt waren; der Mindestbedarf ist der mittlere Wert (Median). War dort an
  mehr als der Hälfte der gleichen Tage niemand eingeteilt, ergibt das 0. Gezählt werden nur Dienste auf übernommenen
  Schichten: Liegen die Dienste des Bereichs auf Schichten ohne Regel, ignorierten Schichten oder Schichten über 12
  Stunden, zählen sie nicht. Beim Bedarf aus Schichtplaner 5 ist dort keiner eingetragen. Kommt der Bedarf eines
  Bereichs aus Dispofold (eine Korrektur, siehe unten), sagt das der Kasten. Liegen Monate der Historie ohne
  Dienste im Ordner (etwa vor seinem ersten Monat mit Diensten), zählen sie als Tage, an denen niemand eingeteilt war;
  der Kasten nennt sie und den Weg, **Monate Historie** zu kürzen oder einen späteren ersten Planungsmonat zu wählen.
- **Zuerst die Zuordnung prüfen:** ob die Schichten des Bereichs eine Regel haben und nicht unter **Ignorierte
  Schichten** stehen.
- **So lassen:** nach dem Übernehmen dort von Hand einteilen, wenn der Bereich nur selten besetzt ist.
- **Bedarf eintragen:** nach dem Übernehmen unter **Stammdaten → Bedarf**. Er bleibt erhalten: Dispofold nimmt ihn
  in die Korrekturen auf, jedes weitere Einlesen wendet ihn an, der Bereich steht dann nicht mehr hier, und die
  nächste Übernahme behält ihn, auch ohne **Änderungen aus Dispofold behalten**. Das gilt für jede Änderung am
  Bedarf eines Bereichs, auch für eine andere Höchstbesetzung in einer Zeile eines Bereichs mit Bedarf aus dem
  Einlesen: Danach kommen alle Regeln dieses Bereichs aus Dispofold, Historie, Schichtplaner 5 und die Option
  **Bedarf** ändern sie nicht mehr. Nur **Höchstbesetzung aus der Historie** „wie Minimum“ setzt auch dort die
  Höchstbesetzung auf das Minimum; eine in Dispofold geänderte Höchstbesetzung bleibt dann nicht. Das gilt, bis mit
  **Korrekturdatei laden** eine Korrekturdatei geladen wird: Sie gewinnt je Eintrag; was die letzte Übernahme angewendet hat und
  die Datei nicht nennt, bleibt, auch der Bedarf eines Bereichs. Wieder aus der Quelle kommt er, wenn man den Bereich im
  Ergebnis unter **Mindestbesetzung aus der Historie** wählt und mit dieser Wahl neu einliest. Der Link öffnet
  die Stammdaten ohne vorgewählten Bereich: Vor dem Übernehmen gibt es den Bereich in Dispofold noch nicht.
- **Aus der Zuordnung nehmen:** Wird der Bereich nicht mehr geplant, ihn unter **Zuordnung** entfernen, samt den
  Schicht- und Gruppenregeln, die ihn nennen (sonst ist die Zuordnung ungültig), und seine Schichten unter
  **Ignorierte Schichten** eintragen; danach neu einlesen.
- **Zuletzt:** die Option **Bedarf** unter Einstellungen → Für Fachleute → Einlesen. Sie ändert den Bedarf aller Bereiche, nicht nur dieser, außer den in Dispofold geänderten.

Wie oft ein solcher Bereich in der Historie besetzt war, zeigt der [Bericht](plugin-sp5-bericht.md) im Abschnitt
**Bereiche ohne Mindestbedarf**.

## Übernehmen

Wurden Blocker übergangen, nennt sie die Zeile „Übergangen: …“ noch einmal. Darunter steht, was sich ändert.
Übernommen wird genau das Eingelesene, mit seinen Monaten und Optionen, also der Datensatz, den Bericht und
Vergleich zeigen. Der Knopf **Übernehmen** ist die Bestätigung, eine eigene Rückfrage gibt es nicht.

- Sonst etwas geändert (jemand hat neu eingelesen, die Zuordnung oder eine Korrektur in Dispofold): Dispofold
  lehnt das Übernehmen ab; dann neu einlesen, damit Bericht und Vergleich zeigen, was übernommen wird.
- **Änderungen aus Dispofold behalten** anhaken, wenn seit der letzten Übernahme in Dispofold etwas geändert wurde.
  Die Vorschau steht gleich darunter: was übernommen wird, Konflikte und was sich nicht übertragen lässt (siehe
  [Daten und Korrekturdatei](daten.md#neuer-datensatz-änderungen-aus-dispofold-behalten)).

![Die Vorschau beim Übernehmen mit den Änderungen aus Dispofold](img/import.png)

Nach dem Übernehmen steht die Zusammenfassung da, der erste Monat der Daten ist gewählt („Gewählt ist jetzt
Jänner 2027.“ mit **Zum Dienstplan**), und **Bereiche prüfen** führt zur Tabelle aller Personen und Bereiche (siehe
[Bereiche aller Personen](personen.md#bereiche-aller-personen)): Dort sieht man auf einen Blick, wer wo planbar,
nur von Hand oder nie ist, und ändert es für viele auf einmal.

### Ein Monat ist abgeschlossen

Ist ein Monat des Eingelesenen schon abgeschlossen, steht im Ergebnis ein Hinweis mit dem nächsten Schritt: Ändert
die Übernahme einen abgeschlossenen Monat, lehnt Dispofold sie ab. Dann einen späteren ersten Planungsmonat wählen
und neu einlesen, oder den Monat unter **Ausgeben → Monate** wieder öffnen (mehrere: den neuesten zuerst) und dann
übernehmen. Der Link **Unter Ausgeben → Monate wieder öffnen** führt dorthin (siehe [Monate](daten.md#monate)).

![Der Hinweis im Ergebnis, wenn ein Monat abgeschlossen ist](img/import-abgeschlossen.png)

### Noch keine Korrekturen

Gibt es noch gar keine Korrekturen (keine geladene Korrekturdatei, keine Änderung in Dispofold), steht über
**Übernehmen** ein Hinweis, der darunter die Klappe **Korrekturdatei laden** öffnet (siehe
[Korrekturdatei laden](daten.md#korrekturdatei-laden)). Wer bisher mit `sp5_export.py --corrections` exportiert
hat, lädt seine `korrekturen.json` dort einmal vor dem ersten Übernehmen.

![Der Hinweis über Übernehmen, solange es keine Korrekturen gibt](img/hinweis.png)

## Kurzform

Sind Ordner und Zuordnung gespeichert und lesbar, zeigt **Daten übernehmen** keine Schrittleiste, sondern eine
Seite: oben „Einrichtung: Ordner ✓ Zuordnung ✓“ mit **ändern** (führt zum Schritt **Ordner**), darunter **Monat
einlesen**, **Ergebnis** und **Übernehmen** untereinander. Nach dem Einlesen erscheinen Ergebnis und Übernehmen
gleich darunter. Bei Blockern steht **Trotzdem übernehmen** neben dem Knopf **Übernehmen**, und der Knopf ist aus,
bis es angehakt ist. Geht der Ordner nicht mehr oder fehlt die Zuordnung, beginnt der Ablauf beim ersten offenen
Schritt.

## Ergebnis als Dateien speichern

Unter **Einstellungen → Für Fachleute**, **Von Erweiterungen** speichert **Ergebnis als Dateien speichern** (mit eigenem ersten
und letztem Monat, Knopf **Ergebnis speichern**) Datensatz, Bericht und Warnungen eines Exports als ZIP-Datei, für den
Vergleich mit dem früheren Exportprogramm (siehe
[Technik und Vergleich mit sp5-export](plugin-sp5-technik.md#vergleich-mit-echten-daten)). Die Datei enthält
personenbezogene Daten.
