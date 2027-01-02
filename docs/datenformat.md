# Datenformate

Die Werkzeuge tauschen zwei JSON-Dokumente aus:

- **Datensatz** (`dispofold/dataset`, Version 2, mit einer ruhenden Schicht Version 3, mit Bedarf am Folgetag Version 4): Stammdaten und Planungsmonate. Jede Datenquelle liefert
  genau dieses Dokument (ein Export aus dem bisherigen Planungssystem, die synthetischen Demodaten, andere
  Systeme). Es wird unter **Daten übernehmen > Übernehmen** eingelesen und übernommen.
- **Plan** (`dispofold/plan`): der Dienstplan eines Monats. Das ist das JSON-Exportformat; ein
  exportierter Plan lässt sich wieder importieren.

Dazu kommt die **Vollsicherung** (`dispofold/backup`, Version 1, mit einer ruhenden Schicht Version 2, mit Bedarf am Folgetag Version 3, Endung `.dfsicherung`): alle Daten einer
Instanz in einer verschlüsselten Datei, siehe [Vollsicherung](#vollsicherung) unten.

Allgemeine Regeln:

- Schlüssel sind englisch, Texte für Menschen deutsch.
- Datum `YYYY-MM-DD`, Monat `YYYY-MM`, Uhrzeit `HH:MM` (beim Lesen ist auch `HH:MM:SS` erlaubt),
  Zeitpunkt ISO 8601 UTC.
- Wochentage als ISO-Zahl 1 (Montag) bis 7 (Sonntag). Bei Bedarfsregeln als Kürzel `MON` ... `SUN` und
  `HOL` für Feiertage.
- Ids sind Zeichenketten. Personen-Ids sind interne Ids; sie sind das Einzige, was in Logs erscheint.
- Endet eine Schicht oder ein Bedarfsfenster nicht nach dem Beginn (`end <= start`), endet es am Folgetag. Ein
  Fenster, das erst am Folgetag beginnt, trägt `nextDay` (siehe [Bedarf am Folgetag](#bedarf-am-folgetag)).
- Unbekannte Schlüssel werden ignoriert. Ein JSON-Schema für Version 2 bis 4 liegt in
  [`dataset.schema.json`](dataset.schema.json); Beispieldateien, die angenommen oder abgelehnt werden,
  liegen in `tests/fixtures/contract/accept` und `tests/fixtures/contract/reject`.

## Datensatz

```json
{
  "format": "dispofold/dataset",
  "version": 2,
  "source": "synthetic",
  "areas": [
    { "id": "AN", "name": "Notrufannahme", "color": "#0F766E" },
    { "id": "TV", "name": "Transportvermittlung", "color": "#2563EB" }
  ],
  "shifts": [
    { "id": "AN-F", "areaId": "AN", "code": "A1", "name": "Annahme früh 06:30",
      "start": "06:30", "end": "14:30", "category": "EARLY", "color": "#F6E3D3", "unpopular": false },
    { "id": "AN-N", "areaId": "AN", "code": "A3", "name": "Annahme Nacht 19:00",
      "start": "19:00", "end": "07:00", "category": "NIGHT", "color": "#D9D3F6", "unpopular": false },
    { "id": "TV-T", "areaId": "TV", "code": "T2", "name": "Vermittlung Tag 07:00",
      "start": "07:00", "end": "19:00", "category": "DAY", "color": "#D3E6F6", "unpopular": false }
  ],
  "demand": [
    { "areaId": "AN", "days": ["MON","TUE","WED","THU","FRI","SAT","SUN"], "date": null,
      "from": "06:30", "to": "07:00", "min": 1, "max": null },
    { "areaId": "TV", "days": null, "date": "2026-12-24",
      "from": "07:00", "to": "19:00", "min": 1, "max": 2 }
  ],
  "holidays": [ { "date": "2026-12-25", "name": "Christtag" } ],
  "absenceTypes": [
    { "code": "U", "name": "Urlaub", "reducesTarget": true, "chargesAccount": false,
      "compensatoryRest": false, "color": "#A3C585" },
    { "code": "ZA", "name": "Zeitausgleich", "reducesTarget": true, "chargesAccount": true,
      "compensatoryRest": false, "color": "#C9B8E8" },
    { "code": "K", "name": "Krankenstand", "reducesTarget": true, "chargesAccount": false,
      "compensatoryRest": false, "color": "#E8B8B8" },
    { "code": "ER", "name": "Ersatzruhe", "reducesTarget": true, "chargesAccount": false,
      "compensatoryRest": true, "color": "#8FD3C7" }
  ],
  "people": [
    { "id": "P0001", "firstName": "Anna", "lastName": "Beispiel", "shortName": "ABE",
      "weeklyHours": 40.0, "areaIds": ["AN", "TV"], "hoursAccount": 6.5, "compRestBalance": 2,
      "familyRules": [ { "weekdays": [2, 4], "latestEnd": "18:00", "earliestStart": null,
                         "noNights": true, "note": "Kinderbetreuung" } ],
      "externalId": "17", "entryDate": null, "exitDate": null,
      "shiftMix": { "categories": { "DAY": 0.8, "EARLY": 0.2 }, "areas": { "AN": 0.6, "TV": 0.4 } } },
    { "id": "P0002", "firstName": "Bernd", "lastName": "Muster", "shortName": "BMU",
      "weeklyHours": 40.0, "areaIds": ["AN"], "hoursAccount": 0.0, "compRestBalance": 0,
      "familyRules": [], "externalId": "18", "entryDate": "2026-12-14", "exitDate": null, "shiftMix": null }
  ],
  "restrictions": [
    { "personId": "P0001", "shiftId": "AN-F", "category": null, "weekday": 0, "kind": "NEVER",
      "validFrom": null, "validTo": null },
    { "personId": "P0002", "shiftId": null, "category": "NIGHT", "weekday": 0, "kind": "ON_REQUEST",
      "validFrom": "2026-12-14", "validTo": "2027-03-31" }
  ],
  "history": [
    { "personId": "P0001", "month": "2026-10", "source": "import", "nights": 3, "weekendsWorked": 2,
      "holidays": 0, "unpopular": 0, "wishes": 4, "wishesMet": 3, "hours": 171.5,
      "hoursAccountAfter": 6.5, "compRestBalanceAfter": 2, "compRestUsed": 1, "compRestEarned": 0 }
  ],
  "periods": [
    { "month": "2026-12",
      "absences": [ { "personId": "P0001", "date": "2026-12-07", "typeCode": "U" } ],
      "wishes": [ { "personId": "P0001", "date": "2026-12-24", "kind": "OFF", "shiftId": null } ],
      "fixed": [ { "personId": "P0001", "date": "2026-12-01", "shiftId": "TV-T" } ],
      "previousDuties": [ { "personId": "P0001", "date": "2026-11-30", "shiftId": "AN-N" } ] }
  ]
}
```

Alle Listen auf oberster Ebene und die vier Listen eines Planungsmonats müssen vorhanden sein, dürfen aber
leer sein. Felder, die im Beispiel `null` sind, dürfen fehlen.

### Felder

| Objekt | Feld | Bedeutung |
|---|---|---|
| Datensatz | `source` | Herkunft, frei wählbar (etwa der Name des Quellsystems). `synthetic` steht für die mitgelieferten Demodaten: Mit ihm plant **Planen** bei der Gründlichkeit „normal“ nur 250 000 Schritte, eigene Daten sollten es daher nicht verwenden |
| area | `id`, `name`, `color` | Planungsbereich, z. B. Notrufannahme, Disposition Rettung, Transportvermittlung, Lageführung |
| area | `priorityMode` | optional: wie der Vorrang der Personen (`areaPriority`) in diesem Bereich zählt, in Dispofold gesetzt. `SOFT` (Standard, auch wenn es fehlt): als Vorliebe (Regel `areaPriority`). `HARD`: vor allen anderen Qualitätsregeln, nach dem Bedarf und den Regelverstößen (Regel `areaPriorityFirst`, siehe [regeln.md](regeln.md)). Ohne Vorrang im Bereich ohne Wirkung |
| shift | `areaId` | Bereich, zu dem die Schicht gehört |
| shift | `code` | Code, wie die Schicht im Plan steht |
| shift | `start`, `end` | Dienstbeginn und -ende; die Dauer ist die bezahlte Dienstzeit (bezahlte Pausen sind enthalten). Höchstens so lang wie die Regel „Höchstdauer eines Dienstes" (`maxDutyHours`, Standard 12 Stunden) |
| shift | `category` | `EARLY`, `DAY`, `LATE`, `NIGHT`; fehlt sie, wird sie aus den Zeiten abgeleitet |
| shift | `unpopular` | „Fair verteilen“: Dienste dieser Schicht werden über die Fairness gleichmäßig auf alle verteilt, die sie machen können. Nur setzen, wo das gewollt ist; Nachtschichten brauchen es nicht, sie haben ihre eigene Fairness-Regel |
| shift | `usage` | optional: Anteil der Schicht an den Diensten ihres Bereichs in den Monaten der Historie, von 0 bis 1 (0,25 heißt: jeder vierte Dienst des Bereichs war auf dieser Schicht). Ein Import schreibt es (die Import-Erweiterung aus den Diensten der Historie). Die Regel „Gewohnte Schichten“ meidet Schichten, deren Anteil unter einer Schwelle liegt; unter 1 % (auch 0, eine Schicht ohne Dienst in der Historie) plant das Programm sie nur von Hand, wo eine nicht seltene Schicht ihres Bereichs jeden Mindestbedarf deckt, den sie berührt (ab 0.59.0). Fehlt es, gilt die Schicht als gewohnt |
| shift | `resting` | optional: `true`, wenn die Schicht ruht (siehe [Ruhende Schichten](#ruhende-schichten)). Wird nur geschrieben, wenn `true`; der Datensatz hat dann `version` 3 (mit Bedarf am Folgetag 4) |
| demand | `days` / `date` | Gültigkeit: Tagestypen `MON`..`SUN`, `HOL`, oder ein einzelnes Datum |
| demand | `from`, `to`, `min`, `max` | Zeitfenster und Mindest- (optional Höchst-) Besetzung des Bereichs. Überlappende Fenster zählen zusammen. Die Import-Erweiterung schreibt den Bedarf aus der Historie nach Mitternacht als Fenster am Folgetag (`nextDay`, siehe [Bedarf am Folgetag](#bedarf-am-folgetag)); nur ihre Kommandozeile schreibt ineinander liegende Fenster, die alle vor Mitternacht beginnen |
| demand | `nextDay` | optional: `true`, wenn das Fenster zum Tagestyp oder Datum der Regel gehört, aber am Kalendertag danach liegt (siehe [Bedarf am Folgetag](#bedarf-am-folgetag)). Wird nur geschrieben, wenn `true`; der Datensatz hat dann `version` 4 |
| absenceType | `code` | Code, auf den sich Abwesenheiten beziehen |
| absenceType | `reducesTarget` | „senkt das Soll": an Werktagen (Montag bis Freitag, kein Feiertag) sinkt das Soll um Wochenstunden / 5 |
| absenceType | `chargesAccount` | „belastet das Stundenkonto": die Stunden, um die das Soll sinkt, gehen vom Stundenkonto ab |
| absenceType | `compensatoryRest` | die Art ist Ersatzruhe und senkt die offenen Ersatzruhetage |
| absenceType | `credit` | optional: womit ein Tag angerechnet wird, wenn die Art das Soll senkt. `WEEKLY_HOURS` (Standard, auch wenn es fehlt): Wochenstunden / 5 an Werktagen. `PLANNED_DUTY`: die Stunden des Dienstes, den die Abwesenheit ersetzt hat (`replacedHours`), an jedem Wochentag; ohne diese Angabe Wochenstunden / 5. `FREE_DAY_HOURS`: der älteste offene Ersatztag für den 24. oder 31. Dezember (`freeDaysOpenAfter` der Historie), in seinen Stunden, an jedem Wochentag; ist keiner offen, 0. Ein Import ohne `credit` lässt die in Dispofold gewählte Gutschrift stehen |
| absenceType | `wholeDay` | optional: „ganzer Kalendertag geschützt“. Kein Dienst darf in einen Tag dieser Art hineinreichen, auch kein Nachtdienst vom Vortag. Fehlt es, schützt eine Art den ganzen Tag, wenn sie das Soll kürzt (`reducesTarget`) und nicht die Krankmeldung (`sick`) ist, auch Ersatzruhe (`compensatoryRest`): eine Nacht vor einem Ersatzruhetag kommt in der Praxis des Betriebs nicht vor. Fehlt es im Import, bleibt eine in Dispofold gesetzte Angabe |
| absenceType | `sick` | optional: die Art für Krankmeldungen. „Abwesenheit eintragen“ im Dienstplan schlägt sie vor; ohne markierte Art die erste Art, die keine Ersatzruhe ist. Höchstens eine Art darf markiert sein. Fehlt es, ist die Art keine Krankmeldung. Ein Import, der keine Art markiert, lässt die in Dispofold gewählte Markierung stehen |
| person | `weeklyHours` | Wochenstunden laut Vertrag, größer als 0 |
| person | `areaIds` | Bereiche, in denen die Person eingesetzt werden darf |
| person | `hoursAccount` | Stundenkonto aus Vormonaten (positiv: Plusstunden) |
| person | `compRestBalance` | offene Ersatzruhetage |
| person | `familyRules` | Familienregel je Wochentag (1..7): spätestes Ende, frühester Beginn, keine Nacht |
| person | `externalId` | Id im Quellsystem, z. B. Personalnummer |
| person | `entryDate`, `exitDate` | erster und letzter Tag der Beschäftigung, `null` = offen. Tage außerhalb werden nicht verplant, das Soll wird anteilig berechnet |
| person | `excludedFrom` | optional, nur in Datensätzen aus Dispofold: die Person wird nicht mehr aus dem Quellsystem übernommen und ab diesem Tag nicht geplant (wie nach einem Austritt); fehlt es oder ist es `null`, wird sie übernommen. Siehe [Anleitung](anleitung/personen.md#nicht-mehr-aus-dem-quellsystem-übernehmen) |
| person | `areaSources` | optional, nur zur Anzeige: woher jeder Bereich der Person kommt, als Text je Bereich-Id, etwa `{"AN": "Gruppe Team Annahme; Historie: 14 Dienste"}`. Ein Import schreibt es; die Seite der Person zeigt es neben dem Bereich. Fehlt ein angekreuzter Bereich darin, gilt er als von Hand gesetzt. Ändert nichts an der Planung |
| person | `areaStates` | optional: je Bereich-Id `ON_REQUEST` (nur von Hand) oder `NEVER` (nie) für alle Schichten des Bereichs an jedem Tag; ein Bereich ohne Eintrag ist planbar. Der Import legt jeden Eintrag als Einschränkungen an, je Schicht des Bereichs eine für jeden Tag ohne Zeitraum; Dateien aus Dispofold schreiben die Zustände nur so, damit jede Version sie gleich liest. Ein Bereich, den die Person nicht hat, gilt nicht |
| person | `shiftMix` | optional, gewohnte Verteilung der Dienste, z. B. aus der Historie: `{"categories": {"DAY": 0.9, "NIGHT": 0.1}, "areas": {"AN": 0.7, "DR": 0.3}}`. Anteile von 0 bis 1, jede nicht leere Liste ergibt zusammen 1 (±0,01), Bereiche nur aus `areaIds`. Fehlt sie oder ist sie `null`, gilt keine Verteilung. Mit Anteilen je Kategorie fällt die Person aus der Fairness Nachtdienste und der Abwechslung Dienste. Siehe Regel `shiftMix` in [regeln.md](regeln.md) |
| person | `dutyHistory` | optional: die Dienste der Person in den Monaten der Historie, je Schicht-Id und je Dienstlänge in Stunden, etwa `{"shifts": {"AN-T": 12, "AN-10": 30}, "hours": {"10": 30, "12": 12}}`. Beide Teile gehören dazu und zählen dieselben Dienste (gleiche Summe); Anzahlen ab 0, Längen als Zahl über 0 bis 24 Stunden; eine Schicht, die es nicht mehr gibt, zählt über ihre Länge weiter. Ein Import schreibt es (die Import-Erweiterung aus den Diensten der Historie); beim Bearbeiten der Person bleibt es. Ab 0.35.0 optional dazu `months`: dieselben Dienste je Monat, etwa `"months": {"2026-11": {"shifts": {"AN-10": 16}, "hours": {"10": 16}}, "2026-12": {"shifts": {"AN-T": 12, "AN-10": 14}, "hours": {"10": 14, "12": 12}}}`; jeder Monat `YYYY-MM` mit `shifts` und `hours` wie oben (ohne eigenes `months`), zusammen genau die Anzahlen von `shifts` und `hours`. Die Regeln zählen nur die Monate vor dem Planungsmonat, die `Rules.habitMonths` nennt (Standard 4); ohne Dienst in diesen Monaten alle. Ohne `months` (Dateien vor 0.35.0) zählen alle Dienste. Mit mindestens 10 Diensten in der ganzen Historie kosten Dienste auf einer Schicht, die die Person in den gezählten Monaten nicht hatte, und in einer Längenklasse, in der darin weniger als `Rules.usualLengthPercent` (Standard 25 %) ihrer Dienste lagen (Regeln `personShifts` und `personLengths` in [regeln.md](regeln.md)); mit weniger kostet nur ein Dienst in einer Längenklasse über allen der Historie. Fehlt es, gilt für die Person alles als gewohnt |
| person | `usualLengths` | optional, ab 0.59.0: die Dienstlängen, die für die Person gewohnt sind, je Längenklasse mit ihrer unteren Grenze in Stunden: `0` (unter 8), `8` (8 bis unter 10), `10` (10 bis unter 12), `12` (12 und mehr), jede höchstens einmal, etwa `[12]` oder `[10, 12]`. Gesetzt, zählt für die Regel `personLengths` nur diese Menge: jede andere Klasse kostet wie eine Länge, die die Person nicht hatte, auch ohne `dutyHistory`; was `dutyHistory` über Längen sagt, zählt dann nicht, für `personShifts` weiter. Leer oder fehlend: aus `dutyHistory` wie oben. Nur in Dispofold gesetzt (Seite der Person, Personenliste); keine Quelle liefert es, darum übernimmt jede Übernahme es je Person aus dem bisherigen Datensatz, mit und ohne Behalten der Änderungen, solange die Person in der Datei bleibt; eine Datei mit eigenem Wert gibt diesen vor. Es zählt zum Stand der Übernahme, nicht als Änderung seither |
| person | `areaPriority` | optional: der Platz der Person im Vorrang je Bereich-Id, in Dispofold gesetzt, etwa `{"AN": 1, "DR": 3}`. 1 kommt zuerst, gleiche Zahlen sind eine Gruppe, jeder Bereich hat seine eigene Reihenfolge; hat ein Bereich eine, zählen Personen ohne Platz zu seiner letzten Gruppe. Einträge für Bereiche außerhalb von `areaIds` fallen weg. Ein Import ohne jeden Vorrang (in keinem Feld `areaPriority` oder `priorityMode`) lässt den in Dispofold gesetzten stehen, solange Person und Bereich bleiben; bringt der Datensatz einen mit, gilt nur dieser. Dateien ohne das Feld planen wie bisher |
| person | `volunteer` | optional, ab 0.64.0: `true` für eine freiwillige Person: bleibt im Datensatz (Historie), wird nie automatisch eingeteilt und hat kein Soll; von Hand eingetragene Dienste zählen zur Besetzung, Ruhezeiten und die längste Dienstdauer werden weiter geprüft. Fehlt der Wert, gilt `false`; er wird nur geschrieben, wenn er gesetzt ist |
| restriction | `shiftId` / `category` | genau eines von beiden: eine Schicht oder alle Schichten einer Kategorie (z. B. `NIGHT`) |
| restriction | `weekday` | 1..7, 0 = jeden Tag |
| restriction | `kind` | `NEVER` (nie, Gruppe Regelverstoß) oder `ON_REQUEST` (nur von Hand: nie automatisch geplant, nur von Hand gesetzt) |
| restriction | `validFrom`, `validTo` | erster und letzter Tag, an dem die Einschränkung gilt, `null` = offen |
| history | | Kennzahlen früherer Monate für die Fairness über mehrere Monate |
| history | `source` | `import` (Istwerte aus dem Quellsystem) oder `plan` (beim Monatsabschluss geschrieben) |
| history | `hours` | geleistete Dienststunden im Monat |
| history | `hoursAccountAfter` | Stundenkonto nach dem Monat, `null` = unbekannt |
| history | `compRestBalanceAfter` | offene Ersatzruhetage nach dem Monat, `null` = unbekannt |
| history | `compRestUsed`, `compRestEarned` | im Monat genommene und (durch Feiertagsarbeit) erworbene Ersatzruhetage |
| history | `weeklyHours` | optional: Wochenstunden laut Vertrag in diesem Monat, für die eigene Grenze des Wochenschnitts; fehlt sie, gilt der Wert aus dem abgeschlossenen Plan desselben Monats, sonst die heutigen Wochenstunden der Person. Der Monatsabschluss schreibt sie |
| history | `freeDaysOpenAfter` | optional: offene Ersatztage für Dienst am 24. und 31. Dezember nach dem Monat, je Eintrag `date` (der Tag des Dienstes) und `hours` (über 0 bis 24: die Dienststunden in diesem Kalendertag), zum Beispiel `[{"date": "2026-12-24", "hours": 12}]`; `null` oder fehlend = unbekannt. Der Monatsabschluss schreibt sie; fehlt sie im Import, gilt der Wert aus dem abgeschlossenen Plan desselben Monats |
| period | `absences` | Abwesenheiten mit Abwesenheitsart |
| absence | `replacedHours` | optional, 0 bis 24: Stunden des Dienstes, den der Plan an diesem Tag hatte, als die Abwesenheit eingetragen wurde (0: der Monat war geplant, ohne Dienst an dem Tag). Dispofold schreibt es selbst für jede neue Abwesenheit in einem geplanten Monat; fehlt es, ist der ersetzte Dienst unbekannt |
| period | `wishes` | `OFF` (frei), `DUTY` (Dienst), `SHIFT` (diese Schicht), `NOT_SHIFT` (diese Schicht nicht); bei `SHIFT` und `NOT_SHIFT` ist `shiftId` Pflicht |
| period | `fixed` | Vorgaben; `shiftId: null` gibt einen freien Tag vor |
| period | `previousDuties` | Dienste der letzten Tage des Vormonats (Ruhezeit und Blöcke am Monatsanfang) |

Beispiele für Abwesenheitsarten:

| Art | `reducesTarget` | `chargesAccount` |
|---|---|---|
| Urlaub | `true` | `false` |
| Zeitausgleich (ZA) | `true` | `true` |
| Krankenstand | `true` | `false` |

Importierte Historieneinträge (`source: "import"`) sind Istwerte. Ein Monatsabschluss überschreibt sie
nicht; er schreibt eigene Einträge mit `source: "plan"`.

### Bedarf

Der Bedarf gilt je Bereich und Tageszeit, nicht je Schicht. Der Solver wählt unter den Schichten des
Bereichs. An einem Feiertag ersetzen die `HOL`-Regeln eines Bereichs dessen Wochentagsregeln (falls der
Bereich `HOL`-Regeln hat). Regeln mit `date` ersetzen für diesen Bereich an diesem Tag alle anderen.

### Bedarf am Folgetag

Eine Bedarfsregel mit `"nextDay": true` gehört zu ihrem Starttag (dem Tagestyp in `days` oder dem `date`), ihr Fenster
`from` bis `to` liegt aber am Kalendertag danach. So lässt sich der Bedarf einer Nacht nach Mitternacht genau
schreiben. Beispiel für die Nacht von Montag auf Dienstag, von 23:00 bis 05:00 genau eine Person, danach bis 07:00
höchstens eine:

```
{ "areaId": "DR", "days": ["MON"], "date": null, "from": "23:00", "to": "05:00", "min": 1, "max": 1 },
{ "areaId": "DR", "days": ["MON"], "date": null, "from": "05:00", "to": "07:00", "min": 0, "max": 1, "nextDay": true }
```

- `from` muss vor `to` liegen, sonst `import.badNextDayWindow`: Das Fenster beginnt und endet am Folgetag, auch 00:00
  als Ende ist nicht möglich. Fenster dürfen sich überlappen und zählen dann zusammen, auch mit denen des Folgetags.
- Der Starttag entscheidet, welche Regeln gelten. Ist er ein Feiertag und hat der Bereich `HOL`-Regeln, fallen die
  Regeln des Wochentags weg, auch die mit `nextDay`; der Morgen nach einem Feiertag braucht dann eigene `HOL`-Regeln
  mit `nextDay`. Umgekehrt ersetzt schon eine einzige `HOL`-Regel mit `nextDay` an Feiertagen alle Regeln des
  Wochentags: Hatte der Bereich bisher keine `HOL`-Regeln, braucht der Feiertag selbst dann auch welche.
  Ist nur der Folgetag ein Feiertag, gilt das Fenster trotzdem und zählt zu dessen `HOL`-Regeln dazu.
- Eine Regel mit `date` und `nextDay` ersetzt wie jede Regel mit `date` alle anderen Regeln des Starttags, nicht die
  des Folgetags. Hat der Bereich an dem Datum nur Regeln mit `nextDay`, bleibt der Starttag selbst ohne Bedarf
  (Warnung `import.nextDayReplacesDay`).
- Das Fenster zählt zum Monat des Starttags: Das des Monatsletzten liegt am Ersten des Folgemonats, gehört aber zum
  Plan des alten Monats, und seine Nacht deckt es. Der Folgemonat zählt es nicht.
- Ein Dienst des Starttags beginnt spätestens um 23:59 und endet damit spätestens eine Minute vor der Höchstdauer
  eines Dienstes (`maxDutyHours`) nach Mitternacht, bei 12 Stunden um 11:59. Endet das Fenster genau bei der
  Höchstdauer oder später (`to`, in ganzen Minuten nach Mitternacht, ist mindestens `maxDutyHours` mal 60; bei 12
  Stunden ab 12:00), reicht kein Dienst des Starttags bis an sein Ende (Warnung `import.nextDayLate`; bis 0.81.0
  erst bei einem späteren Ende, 12:01).
- Ein Datensatz mit mindestens einer solchen Regel hat `version` 4, auch wenn zugleich eine Schicht ruht. Programme bis
  0.80.0 übergehen den Schlüssel und legten das Fenster auf den Starttag; Version 4 lehnen sie mit `import.version`
  ab. Dateien ohne solche Regel bleiben Byte für Byte, wie sie waren.
- Gelesen werden die Versionen 2, 3 und 4, auch Version 4 ohne solche Regel. Eine Datei mit Version 2 oder 3 und
  `"nextDay": true` schreibt Dispofold nie; es liest sie wie Version 4. Wer Dateien selbst erzeugt, muss 4 schreiben,
  sonst plant ein älteres Programm den Bedarf am falschen Tag.
- Eine Korrekturdatei trägt das Feld in den Regeln eines Bereichs und bleibt Version 2: Die Import-Erweiterung bis
  0.80.0 übergeht den ganzen Bereich mit einer Warnung (`Regel mit unbekanntem Schlüssel`) und behält den Bedarf der
  Quelle.

### Angewendete Korrekturen

Ein Datensatz kann zusätzlich den Abschnitt `appliedCorrections` haben (optional, ab Dispofold 0.15.0
ausgewertet): die Korrekturen, die die Quelle beim Erstellen schon angewendet hat, im Format der
Korrekturdatei (`dispofold/corrections`, Version 2), nur die tatsächlich angewendeten Einträge. Die Werte
stehen also schon in den Personen und im Bedarf; der Import wendet den Abschnitt nicht noch einmal an und
prüft seine Einträge nicht.

```
"appliedCorrections": {
  "format": "dispofold/corrections", "version": 2,
  "people": { "P0001": { "weeklyHours": 30.0 }, "P0003": { "exclude": true } },
  "demand": { "TV": [ { "days": ["MON"], "date": null, "from": "07:00", "to": "19:00", "min": 2, "max": 2 } ] }
}
```

- `people` je Person die korrigierten Felder (`weeklyHours`, `areaIds`, `hoursAccount`, `compRestBalance`,
  `familyRules`, `entryDate`, `exitDate`, `shiftMix`, `restrictions` als ganze Liste ohne `personId`) oder
  `"exclude": true` für eine Person, die deshalb im Datensatz fehlt. Kennt Dispofold sie, behält der Import sie
  mit ihrer Historie und `excludedFrom` (siehe [REST-Schnittstelle](api.md#stammdaten-und-import)).
- `demand` je Bereich alle Bedarfsregeln ohne `areaId`.

Dispofold speichert den Abschnitt mit dem Stand des Imports. Die Korrekturdatei, die Dispofold danach
exportiert, enthält diese Korrekturen und die Änderungen seit dem Import und ersetzt damit die bisherige
Korrekturdatei (siehe [REST-Schnittstelle](api.md#stammdaten-und-import)). Fehlt der Abschnitt (ältere
Quellen) oder ist er kein Objekt mit `format` `dispofold/corrections` und `people`, enthält die
Korrekturdatei nur die Änderungen seit dem Import.
Die Version des Datensatzes bleibt 2: Ältere Versionen von Dispofold ignorieren den Abschnitt wie jeden
unbekannten Schlüssel.

### Ruhende Schichten

Eine ruhende Schicht (`"resting": true`) bleibt für die abgeschlossenen Monate, die sie verwenden: Sie werden
ausgewertet und exportiert, als ruhte sie nicht. In offenen Monaten lässt sie sich nicht mehr planen (siehe
[Regeln](regeln.md)).

- Ein Datensatz mit mindestens einer ruhenden Schicht hat `version` 3, mit [Bedarf am Folgetag](#bedarf-am-folgetag)
  4, jeder andere 2. Sonst sind sie gleich.
  Programme vor den ruhenden Schichten übergehen unbekannte Schlüssel und würden die Schicht planen; Version 3 lehnen
  sie mit `import.version` ab. Dateien ohne ruhende Schicht bleiben Byte für Byte, wie sie waren, und lassen sich in
  beiden Richtungen austauschen.
- Gelesen werden alle drei Versionen, auch Version 3 ohne ruhende Schicht. Eine Datei mit Version 2 und
  `"resting": true` schreibt Dispofold nie; es liest sie wie Version 3. Wer Dateien selbst erzeugt, muss 3 schreiben,
  sonst plant ein älteres Programm die Schicht.
- Fehlt eine Schicht in einem neuen Import und verwendet sie ein abgeschlossener Monat (Plan, Wünsche, Vorgaben oder
  Vormonatsdienste), bleibt sie als ruhende Schicht, mit ihrem Bereich und ihren Einschränkungen. Die Antwort nennt
  sie als Warnung `import.restingForClosedMonth`. Ihre Einschränkungen sind die von vorher; ein Zustand, den der neue
  Datensatz dem ganzen Bereich gibt, gilt nicht für sie, damit abgeschlossene Monate gleich bleiben.
- Eine ruhende Schicht ruht nach jedem Import weiter, bis sie jemand in Dispofold weckt, auch wenn der Datensatz sie
  ohne `resting` enthält. Fehlte sie im letzten Import oder ruhte sie in dessen Datensatz und kommt sie jetzt ohne
  `resting`, nennt die Antwort sie einmal als Warnung `import.restingReturned`.
- Neue Wünsche und Vorgaben mit einer ruhenden Schicht in offenen
  Monaten übernimmt ein Import nicht (Warnung `period.restingShift` je Eintrag), auch nicht aus einem eigenen Export
  in eine leere Instanz; für einen vollständigen Umzug ist die Vollsicherung da.
- Verwendet eine Schicht, die im neuen Import fehlt, kein abgeschlossener Monat, fällt sie weg wie bisher.

### Prüfung beim Import

Version 1 wird nicht mehr angenommen. Ein Datensatz wird nur als Ganzes übernommen: Findet die Prüfung
einen Fehler, wird nichts gespeichert und alle Fehler werden mit Code und Parametern gemeldet (siehe
[Fehlercodes beim Import](#fehlercodes-beim-import)). Einträge werden nie stillschweigend verworfen.
Warnungen betreffen harmlose Fälle; der Import läuft trotzdem.

Abgelehnt wird insbesondere:

- falsches `format` oder eine andere `version` als 2, 3 oder 4;
- ein Datensatz ohne Personen oder ohne Schichten;
- fehlende Pflichtwerte: Ids, Beginn und Ende einer Schicht, `from` und `to` einer Bedarfsregel, Datum
  von Feiertagen, Abwesenheiten, Wünschen, Vorgaben und Vormonatsdiensten, die Listen des Datensatzes
  und eines Planungsmonats;
- doppelte Ids bei Bereichen, Schichten, Personen und Abwesenheitsarten, doppelte Planungsmonate, zwei
  Vorgaben derselben Person am selben Tag, zwei Historieneinträge derselben Person im selben Monat;
- Verweise auf unbekannte Bereiche, Personen, Schichten oder Abwesenheitsarten;
- Monate in der Historie, die nicht `YYYY-MM` sind, und eine `source` außer `import` und `plan`;
- Wochenstunden kleiner oder gleich 0, `exitDate` vor `entryDate`, eine gewohnte Verteilung (`shiftMix`) mit
  Anteilen außerhalb von 0 bis 1, einer Summe ungleich 1 oder einem Bereich, der nicht zur Person gehört;
- Dienste der Historie einer Person (`dutyHistory`) ohne `shifts` oder `hours`, mit verschiedenen Summen der
  beiden, einer negativen Anzahl oder einer Länge, die keine Zahl über 0 bis 24 Stunden ist, und Monate (`months`),
  die nicht `YYYY-MM` heißen, selbst so einen Fehler oder eigene Monate haben oder zusammen andere Anzahlen ergeben;
- unbekannte Tagestypen im Bedarf, eine Bedarfsregel ohne `days` und ohne `date`, `min` kleiner als 0 oder
  `max` kleiner als `min`;
- Wochentage einer Einschränkung außerhalb von 0..7 oder einer Familienregel außerhalb von 1..7, eine
  Einschränkung ohne oder mit beiden von `shiftId` und `category`, `validTo` vor `validFrom`;
- ein Wunsch `SHIFT` oder `NOT_SHIFT` ohne `shiftId`;
- Abwesenheiten, Wünsche und Vorgaben außerhalb ihres Planungsmonats, Vormonatsdienste nicht vor
  dessen Beginn;
- Schichten, die länger als die Regel „Höchstdauer eines Dienstes" (`maxDutyHours`) sind (`end <= start` heißt Folgetag, gleiche
  Zeiten also 24 Stunden);
- die Schicht-Id `ER`; sie ist für geplante Ersatzruhe reserviert.

Dateien, die schon nicht zum Format passen (kein JSON, ein Monat eines Planungsmonats oder ein Datum, das
kein gültiges Datum ist, unbekannte Aufzählungswerte wie `kind`), werden vor dieser Prüfung abgelehnt.

Ein einzelner Planungsmonat, der in der Oberfläche erfasst wird, wird mit denselben Regeln gegen die
gespeicherten Stammdaten geprüft.

## Plan

```json
{
  "format": "dispofold/plan",
  "version": 1,
  "month": "2026-12",
  "status": "SOLVED",
  "score": "0hard/0medium/-123456soft",
  "seed": 42,
  "updated": "2026-11-12T10:00:00Z",
  "assignments": [
    { "personId": "P0001", "date": "2026-12-01", "shiftId": "AN-T", "compRest": false, "pinned": true },
    { "personId": "P0001", "date": "2026-12-02", "shiftId": null, "compRest": true, "pinned": false }
  ]
}
```

- Eine Zeile je Person und Tag. `shiftId: null` ist ein freier Tag, `compRest: true` ein geplanter
  Ersatzruhetag.
- `pinned: true` heißt: von der Planung festgelegt, der Solver ändert es beim Neuplanen nicht.
- `status`: `EMPTY`, `SOLVING`, `SOLVED`, `STOPPED`, `FAILED`, `CLOSED` (Monat abgeschlossen).
- `stopReason` (optional, nur bei `STOPPED`): warum der Plan so heißt. `STOP` (Planung mit „Stopp“ beendet),
  `RESTART` (durch einen Neustart des Servers abgebrochen), `REOPEN` (Monat wieder geöffnet), `PLAN_IMPORT` (Plan
  eingespielt, dessen Status `SOLVING`, `CLOSED` oder leer war), `BY_HAND` (leerer Plan von Hand begonnen). Fehlt
  bei anderen Status und bei Plänen aus früheren Versionen; beim Einspielen bleibt er bei `STOPPED` erhalten, bei
  anderen Status fällt er weg, ein unbekannter Wert wird abgelehnt.
- Die Bewertung `score` (im Programm „Bewertung“) hat drei Teile (Gruppen): `hard` (Regelverstoß: Regeln aus KV und Qualifikation, muss 0 sein), `medium` (Bedarf: nicht
  gedeckter Bedarf und Überbesetzung, siehe [regeln.md](regeln.md)) und `soft` (Qualität: Wünsche, Fairness, Blöcke
  usw.).

## Fehlercodes beim Import

Jeder Befund hat einen Code und Parameter. Die Parameter enthalten nur Ids, Zahlen und Daten
(`YYYY-MM-DD`, Monat `YYYY-MM`), nie Namen. Parameter ohne Wert fehlen. Die Oberfläche zeigt dazu einen
deutschen Text an.

`kind` nennt die Art des Eintrags: `dataset`, `area`, `shift`, `demand`, `holiday`, `absenceType`,
`person`, `familyRule`, `restriction`, `history`, `period`, `absence`, `wish`, `fixed`, `previousDuty`.
`index` ist die Position des Eintrags in seiner Liste (ab 0), `month` der Planungsmonat oder bei `history`
der Monat des Eintrags.

### Fehler

| Code | Parameter | Bedeutung |
|---|---|---|
| `import.format` | | kein Datensatz (`format` ist nicht `dispofold/dataset`) |
| `import.version` | `version` | Version wird nicht unterstützt (nur 2, 3 und 4) |
| `import.noPeople` | | keine Personen |
| `import.noShifts` | | keine Schichten |
| `import.missingField` | `kind`, `field`, `index`, `month` | Pflichtwert oder Pflichtliste fehlt (`field` fehlt, wenn der ganze Eintrag `null` ist) |
| `import.duplicateId` | `kind`, `id` | Id doppelt (`area`, `shift`, `person`, `absenceType`; bei `period` ist `id` der Monat) |
| `import.duplicateEntry` | `kind`, `personId`, `date` oder `month` | zwei Vorgaben derselben Person am selben Tag (`fixed`) oder zwei Historieneinträge derselben Person im selben Monat (`history`) |
| `import.unknownArea` | `kind`, `areaId`, `shiftId` / `personId` / `index` | Schicht, Person oder Bedarfsregel verweist auf einen unbekannten Bereich |
| `import.unknownPerson` | `kind`, `personId`, `date`, `month` | Einschränkung, Historie, Abwesenheit, Wunsch, Vorgabe oder Vormonatsdienst verweist auf eine unbekannte Person |
| `import.unknownShift` | `kind`, `personId`, `shiftId`, `date` | Einschränkung, Wunsch, Vorgabe oder Vormonatsdienst verweist auf eine unbekannte Schicht |
| `import.unknownAbsenceType` | `personId`, `typeCode`, `date` | unbekannte Abwesenheitsart |
| `import.sickTwice` | | mehr als eine Abwesenheitsart ist als Krankenstand markiert (`sick`) |
| `import.badMonth` | `personId`, `month` | Monat eines Historieneintrags ist nicht `YYYY-MM` |
| `import.badHistorySource` | `personId`, `month` | `source` eines Historieneintrags ist weder `import` noch `plan` |
| `import.badWeeklyHours` | `personId`, `weeklyHours` | Wochenstunden einer Person oder eines Historieneintrags kleiner oder gleich 0 oder nicht endlich |
| `import.badHistoryValue` | `personId`, `month`, `field`, `value` | Zahl oder Stunden eines Historieneintrags negativ oder nicht endlich (Kontostand: nicht endlich) |
| `import.badReplacedHours` | `personId`, `date`, `replacedHours` | Stunden des ersetzten Dienstes einer Abwesenheit nicht zwischen 0 und 24 |
| `import.badEmployment` | `personId` | `exitDate` liegt vor `entryDate` |
| `import.badShiftMix` | `personId` | gewohnte Verteilung ungültig: Anteil außerhalb von 0 bis 1, Summe ungleich 1 oder Bereich, der nicht zur Person gehört |
| `import.badDemandDay` | `areaId`, `index`, `day` | unbekannter Tagestyp im Bedarf (erlaubt `MON`..`SUN`, `HOL`) |
| `import.badDemand` | `areaId`, `index` | Bedarfsregel ohne `days` und ohne `date`, `min` kleiner als 0 oder `max` kleiner als `min` |
| `import.badNextDayWindow` | `areaId`, `index` | Bedarfsregel mit Fenster am Folgetag (`nextDay`), deren `from` nicht vor `to` liegt (auch `to` 00:00 und ein Fenster über Mitternacht) |
| `import.badWeekday` | `kind`, `personId`, `weekday` | Wochentag einer Einschränkung nicht in 0..7 oder einer Familienregel nicht in 1..7 |
| `import.restrictionTarget` | `personId` | Einschränkung hat nicht genau eines von `shiftId` und `category` |
| `import.badValidity` | `personId` | `validTo` einer Einschränkung liegt vor `validFrom` |
| `import.wishWithoutShift` | `personId`, `date` | Wunsch `SHIFT` oder `NOT_SHIFT` ohne `shiftId` |
| `import.dateOutsideMonth` | `kind`, `personId`, `date`, `month` | Abwesenheit, Wunsch oder Vorgabe außerhalb des Planungsmonats, Vormonatsdienst nicht vor dessen Beginn |
| `import.missingTime` | `shiftId` | Beginn oder Ende einer Schicht fehlt |
| `import.badShiftUsage` | `shiftId` | Anteil der Schicht in der Historie (`usage`) liegt nicht zwischen 0 und 1 |
| `import.usualLengths` | `personId`, `lengths` | Übliche Dienstlänge (`usualLengths`): ein Wert ist keine der Grenzen 0, 8, 10, 12 oder kommt doppelt vor |
| `import.areaPriority` | `personId` | Vorrang (`areaPriority`): ein Platz ist keine ganze Zahl ab 1 |
| `import.badDutyHistory` | `personId` | Dienste der Historie (`dutyHistory`): ein Teil fehlt, die Summen von `shifts` und `hours` sind verschieden, eine Anzahl ist negativ, eine Länge keine Zahl über 0 bis 24 Stunden, oder die Monate (`months`) sind falsch benannt, selbst fehlerhaft oder ergeben zusammen andere Anzahlen |
| `import.shiftTooLong` | `shiftId`, `minutes`, `maxMinutes` | Schicht ist länger als die Höchstdauer eines Dienstes (`maxDutyHours`); eine ruhende Schicht wird darauf nicht geprüft |
| `import.shiftIdReserved` | `shiftId` | Schicht-Id `ER` ist für Ersatzruhe reserviert |

### Warnungen

| Code | Parameter | Bedeutung |
|---|---|---|
| `import.duplicateAbsence` | `personId`, `date` | mehrere Abwesenheiten derselben Person am selben Tag; die erste gilt |
| `import.historyInFuture` | `personId`, `month` | Historieneintrag für einen geplanten Monat oder später |
| `import.duplicateRestriction` | `personId`, `shiftId` oder `category`, `weekday` | mehrere Einschränkungen derselben Person für dieselbe Schicht oder Kategorie am selben Wochentag |
| `import.nextDayLate` | `areaId`, `index`, `minutes`, `maxMinutes` | Fenster am Folgetag (`nextDay`) endet nach Mitternacht (`minutes`) genau bei der Höchstdauer eines Dienstes (`maxDutyHours`, `maxMinutes`) oder später: Kein Dienst des Starttags reicht bis zu seinem Ende, am Monatsletzten bleibt dort eine Lücke |
| `import.nextDayReplacesDay` | `areaId`, `date` | an diesem Datum hat der Bereich nur Regeln mit Fenster am Folgetag (`nextDay`): Sie ersetzen alle anderen Regeln des Tages, er selbst hat keinen Bedarf |

## Vollsicherung

Eine Vollsicherung (`dispofold/backup`, Version 1 bis 3) enthält alle Daten einer Instanz: Stammdaten mit dem Stand
des letzten Imports, Eingaben der Monate, Pläne, die Zähler geschlossener Monate, Regeln, geladene Korrekturen
und die Einstellungen der Erweiterungen. Nicht enthalten sind Passwörter und Anmeldedaten (die Server-Logins
stehen in `APP_USERS`, das Desktop-Passwort steckt nur im Schlüssel der Datenbank), die auf diesem Rechner
gewählten Ordner der Erweiterungen (`picked_root`), die Untergrenze der Revisionen (`revision_floor`, siehe unten), die Zahl der Abmeldungen je Benutzer (`session_epochs`),
die Update-Einstellungen und Protokolle des Desktop-Programms.
Dispofold schreibt und liest sie selbst; die Beschreibung hier reicht, um eine Sicherung ohne Dispofold zu lesen
(`backend/src/test/resources/backup/decode.py` zeigt das, nur mit der Standardbibliothek von Python; es ist eine
Hilfe, kein vollständiger Leser: es lehnt nicht alles ab, was Dispofold ablehnt).

Gelesen wird nur, was hier steht, in genau dieser Form; alles andere macht die Datei ungültig
(`backup.invalid`). Die allgemeine Regel dieses Dokuments, unbekannte Felder zu übergehen, gilt für die
Vollsicherung nicht. Jede Änderung an Schlüsselableitung, Verschlüsselung, Aufteilung in Blöcke oder an den Arten
der Werte bekommt eine neue `version`, damit ältere Programme sie mit `backup.newer` ablehnen statt mit
`backup.invalid`. Version 2 hat dieselbe Form wie Version 1 und steht nur, wenn die Stammdaten oder ihr Stand des
letzten Imports eine [ruhende Schicht](#ruhende-schichten) haben: Ein Programm, das sie nicht kennt, würde sie nach
dem Wiederherstellen planen und lehnt die Sicherung so ab. Ebenso steht Version 3, wenn sie
[Bedarf am Folgetag](#bedarf-am-folgetag) haben, mit oder ohne ruhende Schicht. Jede andere Sicherung bleibt Version 1. Fest für jede Version bleiben nur die Hülle und die Felder `format` und `version` des Kopfes.
Die Hülle ist die Datei, wie sie unter **Datei** beschrieben ist (höchstens 1 GiB, das ZIP mit genau diesen zwei
Einträgen in genau dieser Form), und darin der Kopf: entpackt höchstens 64 KiB, passend zu seiner Prüfsumme, ein
JSON-Objekt in UTF-8 wie unten beschrieben, ohne doppelte Namen. Der Kopf ist striktes JSON (RFC 8259) mit festen
Grenzen: jede Zahl höchstens 1000 Ziffern, höchstens 1000 Ebenen Schachtelung (das Objekt des Kopfes mitgezählt),
Namen und Zeichenketten nur durch die 64 KiB begrenzt; nach dem Objekt nur Leerraum (Leerzeichen, Tabulator,
Zeilenvorschub, Wagenrücklauf). Ein Kopf außerhalb dieser Grenzen ist `backup.invalid`, auch mit einer späteren
`version`. Jeder Leser prüft zuerst die Hülle, dann `format`, dann `version`, erst danach alles andere. Eine spätere Version darf jedes andere Feld des Kopfes ändern, weglassen
oder ergänzen und bleibt für ältere Programme `backup.newer`.

**Datei:** höchstens 1 GiB (`BackupFile.MAX_FILE`). Ein gewöhnliches ZIP, das jedes ZIP-Werkzeug liest (etwa
`unzip -p <datei> manifest.json` für den Kopf), mit genau den Einträgen `manifest.json` und
`payload.bin` in dieser Reihenfolge, beide mit dem Verfahren Deflate (8), Version 2.0 (20, auch als „erstellt
von“), den Flags `0x0808` (Namen in UTF-8, Größen und Prüfsumme in einem Datendeskriptor mit Signatur hinter den
Daten; im lokalen Kopf stehen Prüfsumme und Größen auf 0), ohne Extrafelder, Kommentare, Verschlüsselung und ZIP64;
Datei-Attribute (intern und extern) und Nummer der Disk sind 0, Datum und Uhrzeit werden nicht geprüft.
Der erste lokale Kopf steht am Anfang der Datei, die Einträge folgen lückenlos, danach das zentrale Verzeichnis (zwei
Einträge, 116 Byte) und der Endsatz ohne Kommentar am Ende der Datei. Namen, Größen und Prüfsummen von lokalem Kopf,
Datendeskriptor und zentralem Verzeichnis stimmen überein (sonst `backup.invalid`), die Prüfsumme (CRC-32) passt zu
den entpackten Daten.
Der Kopf ist entpackt höchstens 64 KiB groß.

**Kopf** (`manifest.json`, UTF-8 ohne Byte-Order-Mark und ohne Leerraum vor der öffnenden Klammer `{`, ohne
Passwort lesbar, aber erst nach dem ersten geprüften Block verwendet; UTF-16, UTF-32 oder fehlerhaftes UTF-8 sind
`backup.invalid`):

```text
{
  "format": "dispofold/backup", "version": 1,
  "created": "2027-01-02T08:00:00Z", "program": "0.58.0", "schema": "10", "edition": "server",
  "tables": { "dataset": 1, "history": 1, "loaded_corrections": 0, "period": 1, "plan": 1, "plugin_state": 1, "rules": 1 },
  "kdf": { "name": "PBKDF2-HMAC-SHA256", "iterations": 600000, "salt": "<16 Byte, Base64>", "check": "<32 Byte, Base64>" },
  "cipher": { "name": "AES-256-GCM", "noncePrefix": "<8 Byte, Base64>", "blockSize": 1048576 }
}
```

- Genau diese Felder, jedes einmal (doppelte Namen machen die Datei ungültig), die Reihenfolge ist frei.
- `version`, `iterations`, `blockSize` und die Zeilenzahlen sind ganze Zahlen ohne Nachkommastellen.
- `version`: eine ganze Zahl ab 1 mit höchstens 1000 Ziffern; jede größer als 3 ist neuer (auch 2147483648 oder
  eine noch längere), 0, negative Zahlen, Zahlen mit Nachkommastellen oder Exponent (`2.0`, `2e0`) oder mehr
  Ziffern und Text sind ungültig.
- Zeilenzahlen: 0 bis 9 223 372 036 854 775 807 (vorzeichenbehaftet 64 Bit, nicht negativ).
- `created`: UTC wie `2027-01-02T08:00:00Z`, Sekundenbruchteile mit 1 bis 9 Ziffern erlaubt (`…:00.123Z`).
- `program`: die Version von Dispofold, 1 bis 64 Zeichen aus Buchstaben, Ziffern und `.+-`, beginnend mit
  einem Buchstaben oder einer Ziffer.
- `schema`: die Version der Datenbank (Flyway), 1 bis 4 Zahlen aus je 1 bis 9 Ziffern mit Punkten; verglichen wird
  wie bei Flyway Zahl für Zahl.
- `edition`: `server` oder `desktop`.
- `tables`: Zeilen je Tabelle, höchstens 64 Tabellen, Namen klein (`[a-z][a-z0-9_]*`, höchstens 63 Zeichen).
  Die Zeilenzahlen stehen offen im Kopf (die Größe der Datei verrät den Umfang ohnehin); verglichen werden sie
  erst nach den geprüften Blöcken.
- Gelesen wird nur mit 600 000 bis 2 000 000 Iterationen (geschrieben werden 600 000), Salz 16 Byte, Präfix 8 Byte,
  Prüfwert 32 Byte und Blockgröße 1 048 576. Base64 nach RFC 4648 mit Auffüllung (`=`); ohne sie ist der Wert
  ungültig. Salz und Präfix sind je Datei neu und zufällig.
- Ist `version` größer als 3 oder `schema` neuer als die Datenbank des Programms, wird die Sicherung schon vor
  der Frage nach dem Passwort abgelehnt (`backup.newer`, mit `program`, falls es dem Muster oben entspricht, sonst
  `?`).
- „Die rohen Bytes von `manifest.json`“ (unten) sind der entpackte Inhalt dieses Eintrags, so wie er in der Datei
  steht; schon eine andere Leerstelle ändert sie.

**Passwort:** beim Sichern mindestens 12 Zeichen (Codepoints), gültiges Unicode (kein einzelnes Surrogat), nur
Zeichen, die Unicode 15.0 vergibt, und höchstens 1024 Byte in UTF-8, gezählt so, wie es eingegeben wurde, vor der
Normalform unten; anderes lehnt Dispofold ab (`backup.passwordShort`, `backup.passwordInvalid`,
`backup.passwordLong`). Die Normalform NFC ändert ein vergebenes Zeichen in keiner späteren Unicode-Version, ein
nicht vergebenes unter Umständen: So bildet jeder Leser aus dem Passwort dieselben Bytes. Die Mindestlänge gilt nur
beim Sichern. Beim Prüfen lehnt Dispofold nur ein Passwort ab, das kein gültiges UTF-8 oder länger ist
(`backup.passwordInvalid`, `backup.passwordLong`); sonst leitet es den Schlüssel aus dem gegebenen ab, wie lang es
auch ist. Ein falsches ist `backup.password`; auch ein kürzeres kann passen (sechs zerlegte `é` aus `e` und U+0301
sind 12 Codepoints und in NFC dieselben Bytes wie sechs zusammengesetzte). Beim Wiederherstellen ebenso; das
Desktop-Programm sichert die bisherigen Daten zuvor mit demselben Passwort, auch einem kürzeren. Öffnet das Passwort
die Datei und enthält es ein Zeichen, das Unicode 15.0 nicht vergibt (das geht nur in einer Datei, die nicht
Dispofold geschrieben hat), lehnt das Wiederherstellen ab (`backup.passwordInvalid`), bevor sich etwas ändert: Die
Sicherung der bisherigen Daten wäre mit diesem Passwort nicht dauerhaft lesbar. Das Prüfen nimmt es an.

**Schlüssel:** Zuerst PBKDF2-HMAC-SHA256 über die UTF-8-Bytes des Passworts in Unicode-Normalform NFC nach
Unicode 15.0 (der Version von Java 21; genau
diese Bytes, ohne etwas abzuschneiden), mit `salt` und `iterations`, 32 Byte. Daraus mit HMAC-SHA256 (Schlüssel:
diese 32 Byte) und festen ASCII-Texten ohne Zeilenende:

- AES-Schlüssel = HMAC(PBKDF2, `dispofold/backup 1 encryption`)
- Prüfschlüssel = HMAC(PBKDF2, `dispofold/backup 1 check key`)
- `check` = HMAC(Prüfschlüssel, `dispofold/backup 1 password check`)

Passt `check` nicht, ist das Passwort falsch (`backup.password`); das stellt sich vor dem ersten Block heraus.
Ein Kopf, in dem jemand `check` ersetzt und die Prüfsumme des Eintrags neu berechnet hat, sieht deshalb genauso aus
wie ein falsches Passwort: `backup.password` heißt „passt nicht zu diesem Kopf“, nicht sicher „falsch getippt“.
Beispiel: Passwort `Grüße, ein Passwort`, Salz die Bytes 0 bis 15, 600 000 Iterationen ergeben den AES-Schlüssel
`6664edc163fd2b0ea874c8044b9227ad5470fa60814b2a0cb6dd849215a42020` und `check`
`655f298a0d28bf8c034cabed4f86d47924f6dbb04523e4bf85fa1e962249a4dd` (hexadezimal).

**Inhalt** (`payload.bin`): der Klartext (unten) als genau ein zlib-Strom (RFC 1950), aufgeteilt in Blöcke von
`blockSize` Byte; jeder Block außer dem letzten ist voll, der letzte darf leer sein. Nach dem Ende des zlib-Stroms
folgt nichts mehr. Block `i` (ab 0) wird mit dem AES-Schlüssel AES-256-GCM-verschlüsselt:

- Nonce (12 Byte): `noncePrefix`, dann `i` als 4 Byte big-endian.
- Zusätzliche Daten (37 Byte): SHA-256 der rohen Bytes von `manifest.json`, `i` als 4 Byte big-endian, dann ein
  Byte `1` für den letzten Block, sonst `0`.
- Gespeichert: der Geheimtext, dahinter der Tag (16 Byte). `payload.bin` ist die Folge dieser Blöcke ohne
  Trennzeichen; jeder volle Block ist also `blockSize + 16` Byte lang, der letzte ist der Rest (mindestens 16 Byte).

Ein geänderter Kopf (außer einem ersetzten `check` mit neu berechneter Prüfsumme, siehe oben: `backup.password`),
ein vertauschter, fehlender, angehängter oder abgeschnittener Block, Blöcke aus einer anderen
Sicherung, Daten eines Eintrags, die nicht zu ihrer Prüfsumme passen, oder ein unvollständiger zlib-Strom lassen
die Datei als beschädigt gelten (`backup.unreadable`). Entpackt höchstens 4096 MiB (`BackupFile.MAX_PLAIN`, sonst
`backup.tooLarge`, beim Schreiben wie beim Lesen).

**Klartext:** ein JSON-Dokument (UTF-8 wie der Kopf: ohne Byte-Order-Mark, beginnend mit `{`, sonst
`backup.invalid`) mit den Zeilen aller Tabellen. Die Tabellen stehen nach Namen geordnet, die
Zeilen aufsteigend nach dem Primärschlüssel in der Ordnung der Datenbank; ein Leser darf sich auf die Reihenfolge
nicht verlassen.

Gekürzt, nur zwei Tabellen (eine echte Sicherung enthält jede Tabelle ihres Schemas, siehe unten; welche Tabellen und
Spalten eine Schemaversion hat, legen die Migrationen in `backend/src/main/resources/db/migration` fest, `V<n>__…sql`
für Schemaversion n):

```text
{ "tables": [
  { "name": "dataset", "columns": ["id", "doc", "updated", "revision", "imported_revision", "ids", "baseline"],
    "rows": [[1, "{…}", "2027-01-02T08:00:00Z", 3, 2, null, "{…}"]] },
  { "name": "period", "columns": ["ym", "doc", "revision"], "rows": [["2027-01", "{…}", 5]] }
] }
```

- Auf oberster Ebene genau `tables`; je Tabelle genau `name`, `columns`, `rows` in dieser Reihenfolge; nach der
  schließenden Klammer nichts, auch kein Leerraum.
- Genau die Tabellen des Schemas der Sicherung (`schema` im Kopf), jede einmal, jede mit genau ihren Spalten, jede
  Spalte einmal, die Reihenfolge der Spalten ist frei; höchstens 256 Spalten je Tabelle; jede Zeile hat so viele
  Werte wie Spalten. Die Tabellen des Schemas sind alle Tabellen der Datenbank in dieser Schemaversion außer
  `flyway_schema_history`, `picked_root`, `revision_floor` und `session_epochs`. Fehlt eine Tabelle oder eine Spalte, ist die Datei
  `backup.invalid`, auch wenn der Kopf für die Tabelle 0 Zeilen nennt. Diese Regel gilt für Schreiber und Leser jeder
  Version.
- Ein einzelner Wert ist höchstens 67 108 864 Zeichen lang (64 Mi, gezählt in UTF-16-Einheiten wie Java;
  `BackupTables.MAX_VALUE`), dieselbe Grenze, bis zu der Dispofold überhaupt einen Wert speichert
  (`Store.MAX_VALUE`, sonst `data.tooLarge`). Einen längeren kann nur eine ältere Version gespeichert haben:
  Dispofold schreibt ihn nicht in eine Sicherung und nennt Tabelle, Spalte und Länge (`backup.valueTooLarge`). Die
  Prüfung liest jeden Wert so wie das Wiederherstellen.

Revisionen (`revision`, `imported_revision`) sind ganze Zahlen von 0 bis 2^53 − 1 (9 007 199 254 740 991, die
größte ganze Zahl, die eine Seite in JavaScript genau hält); eine andere macht die Datei `backup.invalid`.
Revisionen sind Marken der Nebenläufigkeit: Nur ob zwei gleich sind, hat eine Bedeutung (`If-Match`; bei den
Stammdaten `revision` gleich `imported_revision`, also nicht seit dem Import geändert). Ihre Größe und ihre
Reihenfolge bedeuten nichts. **Pflicht für Schreiber:** eine Sicherung enthält die gespeicherten Werte, so wie sie
sind. **Verbot für Leser und Erweiterungen:** kein Leser, keine Erweiterung und keine Seite leitet aus der Größe
oder der Reihenfolge von Revisionen etwas ab (welche neuer ist, wie viele Änderungen dazwischen lagen). Ein
Architekturtest (`RevisionOrderArchitectureTest`) sucht solche Vergleiche in Programm, Erweiterungen und Seiten
nach Mustern (Vergleichszeichen, Maximum und Minimum, Sortieren, `Long.compare`, SQL `max`/`order by`): ein Wächter
nach Muster, kein Beweis; ein Vergleich über eine Hilfsmethode, über eine Kopie der Revision in einer Variablen mit
anderem Namen oder über zwei Zeilen fällt ihm nicht auf.

Beim Wiederherstellen bekommen alle Zeilen der Sicherung dieselbe neue Revision B: 1 über der höchsten Revision,
die vorher vergeben war, und über der Untergrenze (Tabelle `revision_floor`, die keine Sicherung enthält und kein
Wiederherstellen ersetzt). `imported_revision` wird B, wo sie in der Sicherung gleich `revision` war, sonst B − 1;
so bleibt erhalten, ob die Stammdaten seit dem Import geändert sind. Die Untergrenze wird B; eine Zeile, die danach
neu angelegt wird, beginnt darüber. Zwei Wiederherstellungen hintereinander heben die Revisionen also um je 1. So
passt eine Seite, die vor dem Wiederherstellen geöffnet wurde, nie zu einer Revision (`revision`) danach und kann
nichts überschreiben. Ausgenommen ist `imported_revision` = B − 1: Sie kann einer früher vergebenen Revision
gleichen. Das schadet nicht, weil eine Seite nur mit `revision` verglichen wird. Läge B über 2^53 − 1, lehnt das Wiederherstellen mit `409` `data.revisionLimit` ab, bevor sich etwas
ändert; ebenso jedes Speichern, dessen neue Revision die Grenze überschritte. Ein Schreiber schreibt keine Revision
außerhalb von 0 bis 2^53 − 1 (Dispofold: `data.revisionLimit` statt einer Datei, die kein Leser annimmt).

Werte sind nur `null`, Wahrheitswerte, ganze Zahlen (64 Bit) und Zeichenketten; ein Zeitpunkt mit Zeitzone ist
eine ISO-8601-Zeichenkette in UTC, einer ohne eine lokale (`2027-01-03T10:00:00`). Eine Spalte einer anderen
Art (etwa Gleitkomma) kann Dispofold nicht sichern, bis eine neue Version des Formats sie aufnimmt. Die Spalten `doc` usw. enthalten
die Dokumente als JSON-Text, wie die Datenbank sie speichert. Eine Beispieldatei (Schema 10, synthetische Daten)
liegt in `backend/src/test/resources/backup/schema10.synthetic.json`.

### Alte Sicherungen bleiben lesbar

**Jede Sicherung, die eine veröffentlichte Version je geschrieben hat, bleibt lesbar**, ebenso jeder exportierte
Datensatz: Eine neuere Version prüft sie, stellt sie wieder her oder übernimmt sie, mit denselben Daten. Umgekehrt gilt
das nicht, eine ältere Version lehnt eine neuere Form ab (`backup.newer`, beim Datensatz `import.version`).

Das prüft die CI bei jedem Lauf (Job `compat`, Test `OldReleaseFilesTest`) mit echten Dateien in
`backend/src/test/resources/compat/`, je Form von der ältesten Version, die sie schrieb, dazu von 0.83.0. Geschrieben
hat sie jeweils das veröffentlichte Server-Image mit einem kleinen erfundenen Datensatz: eine geänderte Regel, eine
geladene Korrekturdatei, ein abgeschlossener und ein offener Monat. Die erwarteten Werte (`.expected.json`) sind die
Antworten derselben alten Version, nicht die der heutigen. Herkunft und Prüfsummen stehen im `README.md` dort. Wird der
Test rot, ist das Programm zu ändern, nicht die Datei.

Kommt eine neue Form dazu (eine höhere `version` der Sicherung oder des Datensatzes), nach der Veröffentlichung der
Version, die sie als erste schreibt:

1. In `tools/compat/make-fixture.py` (`work`) den Schritt ergänzen, der die neue Form auslöst.
2. `tools/compat/make-fixture.py <version> backend/src/test/resources/compat` ausführen (braucht Docker). Vorhandene
   Dateien bleiben, wie sie sind.
3. Die ausgegebenen Zeilen in das `README.md` dort eintragen und die Versionsnummer in
   `OldReleaseFilesTest.everyGenerationHasAFile` ergänzen.

Schon mit der Änderung selbst, vor der Veröffentlichung, zieht der Test der abgelehnten Sicherung auf die neue höchste
Version um (`aBackupOfTheNextVersionIsRefusedAndChangesNothing`). Nicht dabei sind bisher Sicherungen des
Desktop-Programms und solche mit Einstellungen einer Erweiterung.
