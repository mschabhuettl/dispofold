# REST-Schnittstelle des Backends

Alle Endpunkte liegen unter `/api`, sprechen JSON und verlangen eine Anmeldung. Die Typen sind die Java-Records
in `backend/src/main/java/app/dispofold/model` (Felder wie dort, siehe auch `docs/datenformat.md`).

Rollen: `planner` (lesen und ändern) und `viewer` (nur lesen). Alle `GET` sind für beide Rollen erlaubt, alle
anderen Methoden nur für `planner`. Leser bekommen Gesundheits- und Personaldaten nicht zu sehen (siehe
[Leser-Rolle](#leser-rolle)).

## Anmeldung

| Methode | Pfad | Beschreibung |
|---|---|---|
| `POST` | `/j_security_check` | Formular-Login (`j_username`, `j_password`), setzt ein Sitzungs-Cookie |
| `POST` | `/api/logout` | meldet ab (löscht das Cookie und beendet alle Sitzungen des Benutzers am Server), Antwort `204`; scheitert das Beenden der Sitzungen am Server, `500` `security.logoutFailed` (das Cookie ist trotzdem gelöscht) |
| `GET` | `/api/me` | `{ "username": "...", "role": "planner" \| "viewer", "desktop": bool }` |
| `GET` | `/api/release` | nur Server-Build und Rolle `planner` (Leser: `403`): `{ "current", "available": { "version", "title", "notes", "url" } \| null }`, das Ergebnis der täglichen Suche nach einer neuen Version (`docs/betrieb.md`, Neue Version); `null` auch, wenn sie mit `DISPOFOLD_UPDATE_CHECK=false` abgeschaltet ist |

Die Anmeldeseite ist `/login.html`. Nicht angemeldete Aufrufe von `/api/*` bekommen `401`, andere Seiten
leiten auf `/login.html` um. Ohne Anmeldung erreichbar sind nur die Anmeldeseite mit ihrem Skript und dem
Theme-Skript (Dateinamen mit Inhalts-Hash), `/css/*`, `/fonts/*`, `/img/*`, `/favicon.*` und `/q/health/*`.
Im Docker-Betrieb begrenzt nginx die Anmeldeversuche auf 10 je Minute und Adresse (danach `429`).
Schreibende Anfragen (alles außer `GET`, `HEAD`, `OPTIONS`) aus einem Browser müssen von den eigenen Seiten kommen:
`Sec-Fetch-Site` ist dann `same-origin`, ohne diesen Kopf muss ein mitgeschicktes `Origin` Host und Port der Anfrage
nennen. Sonst antwortet der Server mit `403` (`security.foreignOrigin`). Skripte ohne beide Köpfe sind nicht
betroffen.

## Stammdaten und Import

| Methode | Pfad | Antwort |
|---|---|---|
| `GET` | `/api/dataset` | `{ ...Dataset, "revision": n, "changedSinceImport": bool }` mit allen Stammdaten, `periods` leer (vor dem ersten Import ein leerer Datensatz mit Revision 0); Einschränkungen eines ganzen Bereichs als `areaStates` der Person, in `restrictions` nur die übrigen (siehe unten) |
| `POST` | `/api/dataset/{kind}` | legt ein Objekt an (Body: das Objekt), Antwort `MasterChange` |
| `PUT` | `/api/dataset/{kind}/{key}` | ändert ein Objekt (Body: das ganze Objekt), Antwort `MasterChange` |
| `DELETE` | `/api/dataset/{kind}/{key}?confirm=true` | entfernt ein Objekt, Antwort `{ "revision": n, "removed": n }` |
| `PUT` | `/api/dataset/people/{personId}/restrictions` | ersetzt die Ausnahmen einer Person (Body: Liste von `Restriction`), die Zustände ihrer Bereiche bleiben; Antwort `MasterChange` mit der Liste als `item` |
| `PUT` | `/api/dataset/usual-lengths` | setzt die übliche Dienstlänge mehrerer Personen in einer Änderung (Body: `[{ "personId", "usualLengths" }]`, Werte 0, 8, 10, 12 wie `Person.usualLengths`; leer: wieder aus der Historie; Seite **Personen → Liste**); eine unbekannte Person: 404, ein falscher Wert: 400, dann ändert sich nichts; Antwort `MasterChange` |
| `PUT` | `/api/dataset/areas/{id}/priority` | setzt den Vorrang eines Bereichs als Ganzes (Body: `{ "mode": "SOFT" \| "HARD", "groups": [["P0002"], ["P0001", "P0004"]] }`, die erste Gruppe zuerst; wer in keiner Gruppe steht, hat keinen Platz mehr; ohne Gruppen kein Vorrang); eine unbekannte Person oder ein unbekannter Bereich: 404, eine leere Gruppe, jemand doppelt oder ohne diesen Bereich: 400 (`masterdata.priority`), dann ändert sich nichts; Antwort `MasterChange` mit dem Bereich als `item` |
| `PUT` | `/api/dataset/area-states` | setzt Bereiche und ihre Zustände mehrerer Personen in einer Änderung (Body: `[{ "personId", "areaIds", "areaStates" }]`, Seite **Personen → Bereiche**); ein weggelassener Bereich verliert seinen Zustand und seinen Anteil an der gewohnten Verteilung, Ausnahmen bleiben; Antwort `MasterChange` |
| `PUT` | `/api/dataset/people/{personId}/excluded` | Body `true`: die Person wird nicht mehr aus dem Quellsystem übernommen, `false` nimmt das zurück (siehe unten); Antwort `MasterChange` mit der Person als `item` |
| `GET` | `/api/dataset/export` | Datei-Download: Stammdaten und alle Planungsmonate als `Dataset` (Version 2, mit einer ruhenden Schicht 3, mit Bedarf am Folgetag 4), nur für `planner` |
| `POST` | `/api/import/dataset?replace=true` | lädt ein `Dataset`-Dokument (Body, siehe `docs/datenformat.md`), Antwort `ImportSummary` |
| `POST` | `/api/import/demo?replace=true` | lädt die mitgelieferten synthetischen Demodaten (150 Personen, Jänner 2027), Antwort `ImportSummary` |
| `POST` | `/api/import/dataset?keep=true` | Import, der die seit dem letzten Import in Dispofold geänderten Stammdaten übernimmt (siehe unten), Antwort `ImportSummary` |
| `POST` | `/api/import/dataset?askLoss=true` | Fragt zuerst: würde der Import von Hand Eingetragenes ersetzen (Namen und Kürzel von Personen, Namen von Bereichen, Eingaben der importierten Monate, die er nicht bringt), antwortet `409` `import.lossAsk` mit den Zahlen je Art (`people`, `areas`, `absences`, `wishes`, `fixed`, `previousDuties`, `months`) und ändert nichts. Die Seiten des Programms fragen so zuerst und bestätigen, indem sie die Frage weglassen; ohne `askLoss` gilt wie bisher alles |
| `POST` | `/api/import/preview` | Probelauf von `keep=true` ohne zu speichern (Body: `Dataset`), Antwort `{ "changed": bool, "kept": n, "conflicts": [{ "personId", "areaId", "field" }], "lost": { "people", "areas", "absences", "wishes", "fixed", "previousDuties", "months", "empty" }, "demandAreas": [areaId], "notes": [{ code, params }] }`; lehnt wie der Import ab (`import.invalid`), wenn der zusammengeführte Datensatz Fehler hätte |
| `GET` | `/api/data/corrections` | Alle geltenden Korrekturen (beim letzten Import angewendete und Änderungen seit dem Import; solange eine geladene Korrekturdatei wartet, diese mit den Änderungen seit dem Import darüber, siehe unten) als Korrekturdatei: `{ "file": { "format": "dispofold/corrections", "version": 2, "people": {...}, "demand": {...} }, "notes": [{ code, params }], "count": n, "earlier": n, "withdrawn": n, "complete": true }`, nur für `planner` |
| `GET` | `/api/data/corrections/state` | `{ "loaded": "<Zeitpunkt>" \| null, "summary": Summary \| null, "none": bool }`: die geladene Korrekturdatei, die auf einen Import wartet (wann geladen, was sie bringt), und ob es gar keine Korrekturen gibt; nur für `planner` |
| `POST` | `/api/data/corrections/check` | prüft eine Korrekturdatei, ohne zu speichern (Body: die Datei, `application/json` oder ihre Bytes als `application/octet-stream`), Antwort `Summary`; nur für `planner` |
| `PUT` | `/api/data/corrections/loaded` | lädt eine Korrekturdatei (Body wie bei `check`) und ersetzt eine vorher geladene, Antwort `Summary`; nur für `planner` |
| `DELETE` | `/api/data/corrections/loaded` | entfernt die geladene Korrekturdatei, Antwort `204`; nur für `planner`. Mit dem Stand der gezeigten Datei (Header `If-Match: <loaded aus state>`, ohne geladene Datei `none`, ab 0.66.0): ohne ihn `428` `corrections.versionMissing`, nach dem Laden einer anderen Datei oder einem Wiederherstellen `409` `corrections.changed` |
| `GET` | `/api/data/anonymized?month=YYYY-MM` | pseudonymisierter Datensatz (alle Planungsmonate) und Plan des Monats mit getrenntem Schlüssel: `{ "dataset", "plan", "key": "CSV", "people": n }`, nur für `planner` |
| `GET` | `/api/data/counts` | Zählung je gespeichertem Plan (offen oder abgeschlossen), ohne Namen: `[{ "month", "intoProtectedAbsence", "intoOtherAbsence", "intoExit", "againstFixedDuty", "weeksWithoutFreeDay", "over24Hours", "previousIntoProtectedDay" }]`. Dienste, die in einen Tag mit einer den ganzen Tag schützenden Abwesenheit, in einen Tag mit einer anderen Abwesenheit oder in den Tag nach dem Austritt reichen; gespeicherte, nicht gepinnte Zellen an einem Tag mit einem festen Dienst, die einen anderen oder keinen Dienst zeigen; Wochen (ganz im Monat) mit genug Wochenruhe, aber ohne dienstfreien Kalendertag; Dienste, nach deren Beginn binnen 24 Stunden mehr als die längste Dienstdauer gearbeitet wird. Gezählt werden nur die gespeicherten Pläne in Dispofold, mit den aktuellen Stammdaten und Planungsmonaten; die Historie geht nicht ein (ein Import bringt sie nur als Summen). Dienste des Vormonats zählen für Wochen und 24 Stunden am Monatsanfang mit, gezählt werden nur die des Monats; `previousIntoProtectedDay` zählt die Dienste des Vormonats, die in den ganz geschützten Ersten reichen (hat der Vormonat einen Plan, steht derselbe Dienst dort auch unter `intoProtectedAbsence` bzw. `intoExit`). Nur für `planner` |

Stammdaten bearbeiten:

- `kind` und `key`: `people` (Person, `key` = `id`), `shifts` (`ShiftType`, `id`), `areas` (`Area`, `id`),
  `absenceTypes` (`AbsenceType`, `code`), `holidays` (`Holiday`, Position in der Liste ab 0), `demand`
  (`DemandRule`, Position ab 0).
- Ids neuer Personen (`PN1`, `PN2`, ...) und Schichten (`SN1`, ...) vergibt das Backend; eine Id im Body wird
  beim Anlegen ignoriert und nie wieder vergeben. Bereiche und Abwesenheitsarten haben als Id ihren Code, der
  im Plan steht: Es wird beim Anlegen angegeben (`masterdata.idMissing`), danach nicht mehr geändert
  (`masterdata.idMismatch`) und ist nach dem Entfernen gesperrt (`masterdata.idTaken`).
- `MasterChange`: `{ "revision": n, "key": "<key>", "item": { ... } }`.
- Nicht mehr aus dem Quellsystem übernehmen (`PUT .../excluded`): Das Backend setzt `excludedFrom` der Person auf
  den ersten Tag nach dem letzten abgeschlossenen Monat (ohne abgeschlossenen Monat auf den ersten Tag des ersten
  Planungsmonats, ohne Planungsmonat des laufenden Monats); ist es schon gesetzt, bleibt der Tag. Ab diesem Tag
  gilt die Person als nicht beschäftigt, abgeschlossene Monate davor ändern sich nicht. `false` löscht das Feld.
  `PUT /api/dataset/people/{id}` übernimmt `excludedFrom` nicht aus dem Body, es bleibt, wie es ist. Ein Body
  anders als `true` oder `false`: `400` `masterdata.format`.
- Freiwillige (`volunteer` einer Person, ab 0.64.0, nur geschrieben, wenn `true`): Die Person wird nie automatisch
  eingeteilt und hat kein Soll; von Hand eingetragene oder festgesetzte Dienste zählen für die Besetzung, Ruhezeiten
  und längster Dienst gelten weiter, beim Abschluss wird das Stundenkonto nicht fortgeschrieben. Ein Body von
  `PUT /api/dataset/people/{id}` ohne das Feld lässt den Haken, wie er ist. Jeder Import (auch der der Erweiterung)
  behält einen Haken, der vom Wert des letzten Imports abweicht, solange die Person bleibt; sonst gilt der Wert des
  neuen Imports.
- Ruhende Schichten (`resting` einer Schicht, nur geschrieben, wenn `true`; siehe
  [Datenformat](datenformat.md#ruhende-schichten)): `PUT /api/dataset/shifts/{id}` mit `"resting": true` lässt die
  Schicht ruhen, mit `false` ist sie wieder planbar; ein Body ohne das Feld lässt es, wie es ist. Solange für einen
  Monat eine Planung läuft, lässt sich keine Schicht neu ruhend setzen (`409` `plan.solving`). Eine ruhende Schicht
  ruht nach jedem Import weiter, bis sie jemand weckt; eine seit dem letzten Import geweckte bleibt wach. Bis zum
  nächsten Import zählt der geänderte Zustand wie jede
  Änderung (`changedSinceImport`), danach nicht mehr; in `notes` steht er nie. Ausnahme: Eine geweckte Schicht, die der Import nicht hat und ein abgeschlossener Monat
  verwendet, ruht danach wieder.
- Bedarf am Folgetag (`nextDay` einer Bedarfsregel, nur geschrieben, wenn `true`; siehe
  [Datenformat](datenformat.md#bedarf-am-folgetag)): Das Fenster gehört zum Tagestyp oder Datum der Regel und liegt am
  Tag danach; liegt `from` nicht vor `to`, `400` `masterdata.invalid` mit `import.badNextDayWindow` in `errors`.
  `PUT /api/dataset/demand/{index}` ohne das Feld lässt es, wie es ist, `false` nimmt es weg.
- Zustände der Bereiche (`areaStates` einer Person, `ON_REQUEST` „nur von Hand“ oder `NEVER` „nie“): gespeichert,
  geplant und in Dateien geschrieben werden sie als Einschränkungen, je Schicht des Bereichs eine für jeden Tag
  ohne Zeitraum. `GET /api/dataset` liest solche Sätze als Zustand und lässt sie aus `restrictions` weg.
  `PUT /api/dataset/people/{id}` mit `areaStates` setzt die Zustände; ohne das Feld bleiben sie, wie sie sind.
  Eine neue Schicht eines Bereichs bekommt den Zustand, den Personen für den Bereich haben.
- Jede Änderung muss die gelesene Revision mitschicken (Header `If-Match: <n>`). Fehlt sie: `428`
  `masterdata.revisionMissing`; hat inzwischen jemand anderer Stammdaten gespeichert oder importiert: `409`
  `masterdata.conflict`.
- Das Backend prüft jede Änderung mit derselben Prüfung wie den Import (`DatasetValidator`), und zwar den ganzen
  Datensatz danach mit allen gespeicherten Planungsmonaten. Bei Fehlern speichert es nichts (`400`
  `masterdata.invalid` mit `errors` und `warnings` wie beim Import).
- Entfernen: Kommt das Objekt in einem abgeschlossenen Monat vor (Plan, Eingaben oder Historie, auch
  importierte), antwortet das Backend mit `409` `masterdata.inUseClosed`; bei einer Schicht, die noch nicht ruht, mit
  `canRest: true`: statt sie zu entfernen, kann man sie ruhen lassen. Kommt es nur in offenen Monaten vor
  (Eingaben, Pläne) oder in anderen Stammdaten (Einschränkungen, Bedarf, Bereiche einer Person), antwortet es
  ohne `confirm=true` mit `409` `masterdata.inUse` und der Zahl der Verweise; mit `confirm=true` entfernt es die
  Verweise mit. Ein Bereich mit Schichten lässt sich erst entfernen, wenn seine Schichten entfernt sind
  (`masterdata.areaHasShifts`). Läuft für einen betroffenen Monat eine Planung: `409` `plan.solving`.
- Offene Monate, deren Eingaben oder Stammdaten sich geändert haben, zeigen wie bisher "Eingaben geändert"
  (`stale`). Abgeschlossene Monate bleiben unverändert.
- Import: Wurden die Stammdaten seit dem letzten Import in Dispofold geändert (`changedSinceImport`), lehnt der
  Import ohne `replace=true` mit `409` `import.masterChanged` ab. Ein Planungsmonat im Datensatz, der hier
  abgeschlossen ist, muss gleich sein wie der gespeicherte (er bleibt dann unverändert), sonst `import.closed`.

Stand des letzten Imports: Jeder Import speichert die importierten Stammdaten unverändert als Ausgangsstand,
zusammen mit dem Abschnitt `appliedCorrections` des Datensatzes, falls er einen hat (die Korrekturen, die die
Quelle schon angewendet hat, siehe [Datenformat](datenformat.md#angewendete-korrekturen)).
Die Korrekturdatei enthält, was seit diesem Stand in Dispofold geändert wurde: je Person die geänderten Felder
(`weeklyHours`, `areaIds`, `hoursAccount`, `compRestBalance`, `familyRules`, `entryDate`, `exitDate`,
`shiftMix`), ihre Einschränkungen als ganze Liste, `"exclude": true` für in Dispofold entfernte Personen und für
Personen mit `excludedFrom` (dann nur dieser Eintrag) und `demand` je Bereich mit geänderten Bedarfsregeln. Was die Datei nicht ausdrücken kann (neue Personen, geänderte
Ids, Namen und Kürzel, geänderte Bereiche, Schichten, Abwesenheitsarten und Feiertage, Werte mit Ids, die es im
Ausgangsstand nicht gibt) steht in `notes` (nur Ids und Feldnamen). Anrechnung (`credit`) und „Ganzer Kalendertag
geschützt“ (`wholeDay`) einer Art zählen dort nicht: Sie bleiben bei jedem Import, der für die Art keine Angabe hat. Dazu kommen die Korrekturen aus
`appliedCorrections`, die noch gelten: je Person dieselben Felder mit dem Wert in Dispofold, `"exclude": true`
für Personen, die Dispofold nicht kennt, und der Bedarf je Bereich. Ein Ausschluss aus `appliedCorrections` für
eine Person, die in Dispofold ohne `excludedFrom` vorkommt, ist zurückgenommen und fehlt in der Datei. Je Person und Feld (Einschränkungen und Bedarf eines Bereichs als Ganzes) gilt der
neuere Wert; ein Feld, das in Dispofold auf den Wert der Quelle zurückgeändert wurde, bleibt mit diesem Wert in
der Datei. So ist die Datei vollständig und ersetzt die bisherige Korrekturdatei. `count` zählt Felder,
Ausschlüsse und Bereiche der Datei, `earlier` davon die aus `appliedCorrections` und dem Ausgangsstand, die seit
dem Import nicht geändert wurden, `withdrawn` die seit dem Import zurückgenommenen Ausschlüsse (nicht mehr in der
Datei; die Datei ersetzt die bisherige auch ohne Einträge). `complete` ist `false`, wenn der letzte Import keinen Abschnitt `appliedCorrections` hatte:
Dann enthält die Datei nur die Änderungen seit dem Import. `keep=true` wendet die Änderungen seit dem Import auf
den neuen Datensatz an; ein Feld, das auch der neue Import gegenüber dem alten Ausgangsstand ändert, ist ein
Konflikt, und der Wert aus Dispofold gilt. Hat der neue Import dort schon den Wert aus Dispofold (etwa weil die
Korrekturdatei dazwischen angewendet wurde), ist es kein Konflikt. Ein gesetztes oder zurückgenommenes
`excludedFrom` wird ebenso übernommen. Jeder Import eines Datensatzes (auch Vorschau, `replace=true` und ohne
Parameter, nicht die Demodaten) behält Personen, die der neue Datensatz nicht enthält, die aber in Dispofold
`excludedFrom` haben oder die sein Abschnitt `appliedCorrections` mit `"exclude": true` nennt: mit ihrer Historie,
ihren Einschränkungen auf bekannte Schichten und ihren bekannten Bereichen, mit `excludedFrom` (der Tag aus dem
alten Ausgangsstand oder aus Dispofold, sonst wie oben berechnet). Ebenso behält er Personen, die der neue
Datensatz nicht enthält, die aber in einem abgeschlossenen Monat vorkommen (in dessen Plan oder Historie; der
Abschluss schreibt für jede Person der damaligen Stammdaten einen Eintrag, es sind also alle, die beim Abschluss
da waren): Sie
bekommen `excludedFrom` am ersten Tag nach dem letzten abgeschlossenen Monat, verlieren in offenen Monaten ab diesem
Tag ihre Dienste und Eingaben, und die Antwort nennt jede in `warnings` (`import.keptForClosedMonth` mit `personId`
und `from`). So bleibt ein abgeschlossener Monat auswertbar und exportierbar; kommt die Person in einem späteren
Import wieder, gilt sie wieder ohne Ausschluss. Ebenso bleibt eine Schicht, die der neue Datensatz nicht enthält, die
aber ein abgeschlossener Monat verwendet, als ruhende Schicht; `warnings` nennt sie, wenn sie vorher nicht ruhte
(`import.restingForClosedMonth` mit `shiftId`). Weil es sie weiter gibt, behalten auch offene Monate ihre Dienste und
Eingaben mit ihr. Bringt der Datensatz für einen offenen Monat neue Wünsche oder Vorgaben mit einer ruhenden Schicht,
werden sie nicht übernommen, und `warnings` nennt jeden Eintrag (`period.restingShift` wie beim Speichern eines
Planungsmonats); Einträge, die der gespeicherte Monat schon hat, bleiben. Kommt eine Schicht, die beim letzten
Import ruhte, in einem späteren wieder, ruht sie weiter, und `warnings` nennt sie einmal (`import.restingReturned` mit
`shiftId`): Wer sie wieder planen will, weckt sie. Ein Zustand, den der neue Datensatz einem ganzen Bereich gibt, gilt
nicht für eine so behaltene Schicht; sie hat die Einschränkungen von vorher. Diese Personen und Schichten gehören zum Import und zum Ausgangsstand,
sind also keine Änderung seit dem Import und kein Hinweis `corrections.personMissing`. Danach ist der neue, unveränderte Import der Ausgangsstand; wurde
etwas übernommen, bleibt `changedSinceImport` wahr. Installationen aus älteren Versionen haben bis zum nächsten
Import keinen Ausgangsstand (`409` `corrections.noBaseline`).

Korrekturdatei laden (siehe [Korrekturdatei laden](anleitung/daten.md#korrekturdatei-laden)): Eine vorhandene
Korrekturdatei (Format `dispofold/corrections`, Version 1 oder 2) wartet nach `PUT .../loaded` auf den nächsten
Import über eine Importquelle (eine Erweiterung). Dieser wendet sie an, als hätte ein früherer Import sie
angewendet; nennt die Quelle die angewendeten Korrekturen und ist die geladene Datei noch dieselbe wie vor dem
Import, wartet sie danach nicht mehr. Ein Import einer Datensatz-Datei ändert an ihr nichts. Solange sie wartet,
liefert `GET /api/data/corrections` diese Datei mit den Änderungen seit dem letzten Import darüber (je Person und
Feld gewinnt Dispofold, eine in Dispofold entfernte oder ausgeschlossene Person ist ausgeschlossen, ein Bereich
mit geändertem Bedarf bekommt alle Regeln aus Dispofold); die Korrekturen, die der letzte Import angewendet hat,
ersetzt sie. Dann ist `complete` immer `true`, und auch ohne Ausgangsstand gibt es keinen Fehler
`corrections.noBaseline`.

Die Datei wird als Ganzes geprüft wie vom Exportprogramm: UTF-8 ohne Byte-Order-Mark, ein JSON-Objekt, dem nichts
folgt, das richtige Format, eine bekannte Version, `people` und (ab Version 2) `demand` als Objekte. Scheitert
eine Prüfung, antworten `check` und `PUT .../loaded` mit `400` und einem Code `corrections.load.*` (siehe
Fehlercodes) und speichern nichts. Einzelne Einträge werden nur für die Zusammenfassung angesehen; die
Importquelle prüft jeden beim Import noch einmal.

`Summary`: `{ "version", "people", "existing", "fields": { "<Feld>": n }, "skipped": [{ "code", "params" }],
"overridden", "replaced" }`. `version` ist die Version der Datei, `people` die Zahl ihrer Personeneinträge,
`existing` davon die Personen in den aktuellen Daten (`null`, solange es keine Personen gibt). `fields` zählt je
Feld die Einträge, die wirken können, in der Reihenfolge `weeklyHours`, `areaIds`, `hoursAccount`,
`compRestBalance`, `familyRules`, `entryDate`, `exitDate`, `shiftMix`, `restrictions`, `exclude` und `demand`
(Bereiche). `skipped` nennt die Einträge, die nicht wirken, je mit einem Hinweis-Code (siehe Fehlercodes,
Hinweise); er nennt Ids, Feldnamen, Bereichsschlüssel und Anzahlen, einen Personenschlüssel, der keine Id ist,
aber nicht (`personId` ist dann leer). `overridden` zählt die Einträge der Datei, die von Änderungen in Dispofold
seit dem letzten Import überdeckt werden, `replaced` die Einträge der Korrekturen des letzten Imports, die die Datei ersetzt (sie gewinnt je Eintrag; was sie nicht nennt, bleibt).

`ImportSummary`: `{ "source", "people", "areas", "shifts", "months": ["YYYY-MM"], "warnings": [{ "code", "params" }], "kept": n, "notes": [{ "code", "params" }] }`.
Ein Import ersetzt die Stammdaten und die Planungsmonate, die im Datensatz enthalten sind. Pläne offener Monate
bleiben ohne die Zellen von Personen und Schichten, die die neuen Stammdaten nicht mehr haben, und werden neu
bewertet; die gespeicherten Planungsmonate offener Monate, die der Datensatz nicht enthält, verlieren die
Abwesenheiten, Wünsche, Vorgaben und Vormonatsdienste dieser Personen und Schichten. Pläne und Planungsmonate
abgeschlossener Monate und von Monaten, die gerade geplant werden, bleiben unverändert.
Ein fehlerhafter Datensatz wird als Ganzes abgelehnt (`400` `import.invalid` mit allen Fehlern in `errors`);
nichts wird stillschweigend verworfen. Passt die Datei nicht zum Format (kein JSON, falsche Typen), nennt
`import.parse` nur die Stelle (Zeile, Spalte), nie den Inhalt. Während einer Planung (`import.solving`) und für
abgeschlossene Monate (`import.closed`) ist der Import gesperrt.

## Regeln und Gewichte

| Methode | Pfad | Antwort |
|---|---|---|
| `GET` | `/api/rules` | `Rules` mit `revision` (ab 0.55.0) |
| `PUT` | `/api/rules` | speichert `Rules` (Body), Antwort `Rules` mit der neuen `revision`; wie beim Planungsmonat nur mit der gelesenen Revision (Kopfzeile `If-Match` oder Feld `revision`), sonst `428` `rules.revisionMissing`, hat inzwischen jemand anderer gespeichert, `409` `rules.conflict`; die Mindestruhe ist mindestens 11 Stunden, jeder Stundenwert höchstens 168 (eine Woche), jeder Prozentwert höchstens 100, `minFreeSundays` höchstens 5, sonst `400` mit `rules.values` |
| `GET` | `/api/constraints` | `[{ "id", "level", "defaultWeight", "weight", "tunable" }]`; nur Regeln mit `tunable: true` nehmen ein Gewicht aus `Rules.weights` an, für die anderen gilt immer `defaultWeight`. Name und Beschreibung jeder Regel stehen in der Oberfläche |

`Rules.nightDistribution`: `"HABIT"` (Standard: wer eine gewohnte Verteilung je Kategorie hat, behält ihren
Nachtanteil und ist nicht im Nachtausgleich) oder `"EVEN"` (der Nachtanteil zählt nicht, alle sind im
Nachtausgleich); fehlt das Feld oder ist es `null` (Regeln aus älteren Versionen), gilt `"HABIT"`. Ein anderer
Wert ist ein Formatfehler (`400`). Siehe [regeln.md](regeln.md), Nachtverteilung.

`Rules.averageTolerancePercent` (Spielraum der eigenen Grenze des Wochenschnitts in Prozent der Wochenstunden,
mindestens 0, Standard 10), `Rules.freeInsideAbsence` (freie Tage mitten in einer Abwesenheit, Standard `true`)
und `Rules.averagingPeriod` (`"HALF_YEAR"`, Standard, oder `"ROLLING"` über `averagingWeeks`): fehlen sie oder sind
sie `null` (Regeln aus älteren Versionen), gilt der Standard, und sie werden dann auch nicht geschrieben. Siehe
[regeln.md](regeln.md), Regelverstoß.

Ab 0.28.0, ebenso optional (fehlt ein Feld oder ist es `null`, gilt der Standard): `Rules.nightRestDays` (freie
Tage nach Nächten, 0 bis 4, Standard 2), `Rules.dayToNightDays` (vor der ersten Nacht, 0 bis 4, Standard 0),
`Rules.nightBlockMin` und `Rules.nightBlockMax` (Nachtblöcke, Standard 2 und 4; der längste mindestens 1 und nicht
kürzer als der kürzeste, sonst `400` mit `rules.nightBlock`), `Rules.nightMixMonths` (Monate des gewohnten
Nachtanteils, 1 bis 12, Standard 3) und `Rules.thoroughness` (`"FAST"`, `"NORMAL"`, Standard, `"THOROUGH"` oder
`"VERY_THOROUGH"`: 250 000, 1 000 000, 3 000 000 oder 10 000 000 Züge und 1800, 3600, 10800 oder 7200 Sekunden als
Zeitlimit, wenn weder der Body von
`solve` noch `SOLVER_MOVE_LIMIT` und `SOLVER_TIME_LIMIT_SECONDS` andere setzen). Die Gründlichkeit zählt nicht zum
Stand, nach dem ein Plan veraltet. Neue Regel-Ids: `dayNightSwitch`, `dayNightSwitches`, `nightBlock`.

Ab 0.29.0, ebenso optional: `Rules.nightMixTolerance` (Nächte über dem gewohnten Anteil über die Monate, 0 bis 10,
Standard 1), `Rules.nightMixFloor` (fehlende Nächte nachholen, Standard `false`) und `Rules.targetToleranceHours`
(Stunden um das Ziel, die nicht zählen, 0 bis 40, Standard 0); außerhalb der Grenzen `400` mit `rules.values`. Sie
zählen zum Stand, nach dem ein Plan veraltet. Neue Regel-Id: `overMinimum` (Besetzung über dem Mindestbedarf, ein
Treffer je Bereich und Tag ohne Person, Parameter `areaId` und `hours`). Gespeicherte Gewichte von 0.28 bekommen
einmal den neuen Standard von `dayNightSwitches`, wenn sie unverändert waren (siehe [regeln.md](regeln.md)).

Ab 0.30.0, ebenso optional: `Rules.usualShiftPercent` (eine Schicht mit weniger als diesem Anteil der Dienste
ihres Bereichs in der Historie ist selten, 0 bis 50, Standard 5); außerhalb `400` mit `rules.values`. Der Standard
von `Rules.targetToleranceHours` ist jetzt 8. Neue Regel-Id: `usualShifts` (Gewohnte Schichten, ein Treffer je Dienst
auf einer seltenen Schicht, Parameter `shiftId`). Eine Schicht hat das optionale Feld `usage` (Anteil in der
Historie, 0 bis 1); eine Änderung der Schicht ohne das Feld behält es, in einen anderen Bereich verschoben fällt es
weg. Gespeicherte Regeln aus einer Version vor 0.30 bekommen einmal das neue Gewicht von `shiftMix` (25) und die Toleranz 8, wenn sie
beim alten Standard standen.

Ab 0.31.0: neue Regel-Ids `personShifts` (Ungewohnte Schicht) und `personLengths` (Ungewohnte Dienstlänge), ein
Treffer je Dienst mit Person und Tag, Parameter `shiftId`. Eine Person hat das optionale Feld `dutyHistory` (Dienste
der Historie je Schicht und Länge, siehe [datenformat.md](datenformat.md)); eine Änderung der Person behält es, nur
ein Import setzt es. Neue Standardgewichte: `blockLength` 36000, `isolatedDayOff` 60000, `dayNightSwitch` 20000,
`dayNightSwitches` 60000, `nightBlock` 12000; gespeicherte Regeln, deren Gewichte dieser zwei Ziele noch auf einer
Wichtigkeit von 0.30 standen, bekommen sie einmal (siehe [regeln.md](regeln.md)).

Ab 0.33.0: neues Standardgewicht `overMinimum` 8000; gespeicherte Regeln, deren Gewicht noch auf einer Wichtigkeit
von 0.32 stand (1000, 2000 oder 4000), bekommen es einmal auf derselben Wichtigkeit. `personLengths` zählt bei einer
Person mit weniger als 10 Diensten in `dutyHistory` die Dienste in einer Längenklasse über der längsten der Historie.

Ab 0.35.0, optional: `Rules.habitMonths` (die Regeln `personShifts` und `personLengths` zählen die Dienste so vieler
Monate vor dem Planungsmonat, 1 bis 12, Standard 4); außerhalb `400` mit `rules.values`. Es zählt zum Stand, nach
dem ein Plan veraltet. `dutyHistory` einer Person hat optional `months`, dieselben Dienste je Monat (siehe
[datenformat.md](datenformat.md)); ohne sie zählen alle Dienste wie bisher. Ab 0.35.1 entscheidet die ganze Historie,
ob eine Person weniger als 10 Dienste hat. Ab 0.36.0 liefert `GET /api/rules` `habitMonths` immer mit dem
wirksamen Wert (ohne gespeicherten Wert 4); ein `PUT` mit dem Standard 4 speichert keinen Wert, damit Pläne nicht
veralten, wenn der Standard zurückkommt. Wer 4 in 0.35 ausdrücklich gespeichert hat, sieht seine Pläne nach dem
nächsten Speichern einmal veraltet.

Ab 0.57.0, optional: `Rules.christmasEveNewYearsEveFrom` (Monat `YYYY-MM`, fehlt = aus): ab diesem Monat sind der
24. und der 31. Dezember freie Tage. Montag bis Freitag haben sie kein Soll, und die Dienststunden in diesen
Kalendertagen sind als Ersatztage geschuldet. Ein ungültiger Monat ergibt `400` mit `request.rulesFormat`. Die
Einstellung zählt zum Stand, nach dem ein Plan veraltet, nur in einem Dezember ab diesem Monat. `PersonStats` hat dazu
`freeDayHoursEarned` (Stunden im Dezember), `freeDaysOpenAfter` (offene Ersatztage nach dem Monat, je `date` und
`hours`, älteste zuerst), `freeDaysWithoutHours` (Tage einer Abwesenheit mit `credit` `FREE_DAY_HOURS`, für die
kein Ersatztag offen war) und `freeDaysEarnedInMonth` (solche Tage an oder nach einem im selben Dezember erworbenen
Ersatztag, der erst ab dem Folgemonat abbaubar ist); sie fehlen, wo sie nicht gelten.

Ab 0.59.0, optional: `Rules.usualLengthPercent` (fehlt = 25, 0 bis 25): die Regel `personLengths` zählt eine
Längenklasse als gewohnt, wenn mindestens dieser Anteil der Dienste der Person in den Monaten von `habitMonths` darin
lag (0: ein Dienst genügt, wie bis 0.58); außerhalb `400` mit `rules.values`. Es zählt zum Stand, nach dem ein Plan
veraltet; weil die Regel ohne gespeicherten Wert anders zählt als bis 0.58, sind geplante Monate nach dem Update
einmal veraltet.

## Planungsmonate

| Methode | Pfad | Antwort |
|---|---|---|
| `GET` | `/api/months` | `[{ "month": "YYYY-MM", "hasPeriod": bool, "status": "EMPTY"..., "score": "...", "stopReason": "BY_HAND" }]` (`stopReason` nur bei `STOPPED`) |
| `GET` | `/api/periods/{month}` | `{ ...Period, "revision": n }` (leer, wenn es noch keinen gibt) |
| `PUT` | `/api/periods/{month}` | speichert Abwesenheiten, Wünsche, fixe Dienste (Body `Period`), Antwort der gespeicherte Planungsmonat wie bei `GET` und `replacedCells`; siehe unten |

Ein `PUT` muss die gelesene Revision mitschicken (Header `If-Match: <n>` oder Feld `revision` im Body). Fehlt
sie, antwortet das Backend mit `428` `period.revisionMissing`; hat inzwischen jemand anderer gespeichert, mit
`409` `period.conflict`. Ungültige Einträge lehnen das ganze Speichern ab (`400` `period.invalid` mit `errors`).
Die Antwort ist der gespeicherte Planungsmonat (mit `replacedHours` der neuen Abwesenheiten), `replacedCells`: die
Zellen des Plans mit ihrer Fixierung, die neue oder geänderte Vorgaben ersetzt haben, und `planHash`, ein
Fingerabdruck der Zellen des Plans danach. Wer die Änderung rückgängig macht, schickt beide in den Feldern
`restoreCells` und `restoreHash` mit; eine Zelle, deren Vorgabe dabei wegfällt und die sie noch fixiert zeigt, wird
dann wieder zu dieser Zelle statt nur gelöst, solange der Plan noch so ist, wie die Änderung ihn hinterlassen hat
(sonst, etwa nach einer Planung, wird sie nur gelöst). Ungültige `restoreCells` geben `400`
(`request.periodFormat`, `cell.unknownPerson`, `cell.outsideMonth`, `cell.unknownShift`, `cell.compRestWithShift`).
Einen Dienst auf einer ruhenden Schicht bringt das Rückgängigmachen nur zurück, wenn ihn genau diese Änderung aus dem
Monat genommen hat, sonst `409` `cell.restingShift`, und nichts wird gespeichert. Nach einem Neustart des Programms weiß
es das nicht mehr und lehnt ab.
Ein neuer Wunsch oder eine neue Vorgabe mit einer ruhenden Schicht wird abgelehnt (`400` `period.invalid`, in `errors`
`period.restingShift` mit `kind` (`wish` oder `fixed`), `shiftId`, `personId`, `date`), auch beim Rückgängigmachen.
Einträge, die der gespeicherte Planungsmonat schon hat, bleiben; Vormonatsdienste sind immer erlaubt.
Gespeichert werden Planungsmonat und Plan nur zusammen: scheitert die Bewertung des Plans, bleibt beides, wie es war.

## Pläne

| Methode | Pfad | Antwort |
|---|---|---|
| `GET` | `/api/plans/{month}` | `PlanState`: `{ "plan", "solving", "elapsedMillis", "hardViolations", "stale", "previousMonthChanged", "previousFromPlan", "improvedMillis", "issued", "timeLimitReached", "previousUnknownShifts", "previousIntoProtectedDay", "restingDuties" }`; `hardViolations`: die Zahl der Regelverstöße des gespeicherten Plans, solange sich seit der letzten Planung nichts geändert hat, wovon sie abhängt (Stammdaten, Planungsmonat, Regeln und ihre Zählweise in einer neuen Version, Historie, Dienste des Vormonats, Abwesenheiten der Nachbarmonate an der Monatsgrenze), auch für einen abgeschlossenen Monat; sonst und für einen nie geplanten Plan `null`, dann zählt `/analysis` auf dem Stand von jetzt; während der Planung die Zahl der laufenden Planung, ohne Plan 0; `improvedMillis`: während der Planung die Zeit in der Planung, zu der zuletzt ein besserer Plan gefunden wurde (0: noch keiner, ebenso wenn nicht geplant wird); `issued`: wann der Plan zuletzt gedruckt oder exportiert wurde (ISO-Zeitpunkt, `null`: nie); `timeLimitReached`: die letzte Planung endete an ihrem Zeitlimit, bevor sie ihre Schrittzahl erreichte oder ihre Schlussrunde beendete (der Plan hängt dann vom Rechner ab; ohne Schrittzahl immer `false`); `previousUnknownShifts`: Dienste des Vormonats in der Woche vor dem Monat, deren Schicht die Stammdaten nicht mehr haben (etwa nach einem Import ohne sie); die Regeln am Monatsanfang (Ruhezeit, Wochenruhe, Blöcke) sehen sie nicht; `previousIntoProtectedDay`: Dienste des Vormonats (`[{ "personId", "date", "shiftId" }]`), die in den ganz geschützten Ersten des Monats reichen; hart zählen sie im Vormonat, wo sie sich ändern lassen, hier nur als Hinweis; `restingDuties`: die Zellen eines offenen Monats mit einer ruhenden Schicht (`[{ "personId", "date", "shiftId", "compRest", "pinned" }]`), nur als Hinweis, sie zählen nicht als Regelverstoß; in einem abgeschlossenen Monat leer; `plan.stopReason`: warum ein Plan `STOPPED` ist, siehe [Datenformat](datenformat.md#plan) |
| `POST` | `/api/plans/{month}/solve` | startet die Planung im Hintergrund, Antwort sofort `202` mit `PlanState`. Mit dem Stand des gezeigten Plans (Header `If-Match: <plan.updated>`, ohne Plan `none`, ab 0.66.0; Fehler wie bei `pin`). Body optional: `{ "seed", "timeLimitSeconds", "moveLimit", "coldStart", "gapsOnly" }`; `seed` 0 bis 2^53-1, `timeLimitSeconds` 1 bis 86 400, `moveLimit` 1 bis 2^53-1, sonst `400` `request.solveOptionRange` |
| `POST` | `/api/plans/{month}/stop` | beendet die Planung, der beste Stand bleibt |
| `PUT` | `/api/plans/{month}/cells` | ändert eine Zelle, Body `PlanAssignment`; eine von Hand gesetzte Zelle ist normalerweise `pinned: true`. Optional `expected` `{ shiftId, compRest, pinned }`: so sah der Absender die Zelle; hat sie sich inzwischen geändert, `409` `plan.cellConflict` und nichts wird geändert. Antwort `Plan` |
| `POST` | `/api/plans/{month}/pin` | fixiert alle Zellen mit Dienst oder Ersatzruhe („Plan fixieren“); freie Tage bleiben offen. Antwort `Plan`. Wie `unpin` nur mit dem Stand des gezeigten Plans (Header `If-Match: <plan.updated>`, ohne Plan `none`, ab 0.66.0): ohne ihn `428` `plan.versionMissing`, bei einem anderen `409` `plan.changed` |
| `POST` | `/api/plans/{month}/unpin` | löst alle Fixierungen, die nicht aus `Period.fixed` kommen; Stand wie bei `pin` |
| `POST` | `/api/plans/{month}/swap` | tauscht Dienste zweier Personen in einem Schritt, nur für `planner`; siehe unten |
| `POST` | `/api/plans/{month}/swap/preview` | was ein Tausch ändern würde, ohne zu speichern, nur für `planner`; siehe unten |
| `POST` | `/api/plans/{month}/swap/undo` | macht einen Tausch rückgängig, nur für `planner`; siehe unten |
| `POST` | `/api/plans/{month}/absence` | trägt eine Abwesenheit aus einer Zelle ein (Krankmeldung), nur für `planner`; siehe unten |
| `POST` | `/api/plans/{month}/absence/undo` | macht sie rückgängig, nur für `planner`; siehe unten |
| `POST` | `/api/plans/{month}/issued` | merkt, dass der Plan gedruckt wurde (die Druckansicht ruft es auf), nur für `planner`. Antwort `204`; ohne gespeicherten Plan merkt es nichts |
| `GET` | `/api/plans/{month}/analysis` | `PlanAnalysis` (Score, Summen je Regel, Bedarfslücken, Kennzahlen je Person, `uncoveredHours` und `overstaffedHours`: ungedeckter Bedarf und Überbesetzung in Personenstunden, zusammen die mittlere Stufe) |
| `GET` | `/api/plans/{month}/people/{personId}` | `PersonExplanation` (Kennzahlen und alle Regel-Treffer der Person) |
| `GET` | `/api/plans/{month}/hits?constraint={id}` | Regel-Treffer aller Personen je Regel aus einer Analyse; siehe unten |
| `GET` | `/api/plans/{month}/problems` | alle Abzüge des Plans aus einer Analyse für die Problemliste, nur für `planner`; siehe unten |
| `GET` | `/api/plans/{month}/coverage/{areaId}` | Liste von `CoverageSegment` für den ganzen Monat |
| `GET` | `/api/plans/{month}/candidates?areaId=&from=&to=` | wer eine Bedarfslücke übernehmen kann, nur für `planner`; siehe unten |
| `GET` | `/api/plans/{month}/shorter` | was jeden Dienst des gespeicherten Plans von einer kürzeren Schicht abhält, nur Zählungen, nur für `planner`; siehe unten |
| `POST` | `/api/plans/{month}/finalize` | schließt den Monat ab (Status `CLOSED`), Antwort Liste von `HistoryEntry` mit `source: "plan"`. Mit dem Stand des gezeigten Plans (`If-Match: <plan.updated>`, ab 0.66.0; Fehler wie bei `pin`) |
| `POST` | `/api/plans/{month}/reopen` | öffnet einen abgeschlossenen Monat wieder |
| `GET` | `/api/plans/{month}/export?format=xlsx\|csv\|json` | Datei-Download, nur für `planner`; merkt wie `issued`, dass der Plan exportiert wurde |
| `POST` | `/api/plans/{month}/import` | ersetzt den Plan durch ein `Plan`-JSON (Body) |

Planung:

- Ohne Angaben ist eine Planung reproduzierbar: gleicher Startwert, gleiche Daten und das voreingestellte
  Zuglimit ergeben denselben Plan, ebenso in jeder Art zu planen. `coldStart: true` („Ganz neu planen“) verwirft den
  gespeicherten Plan bis auf die Fixierungen. `gapsOnly: true` („Nur Lücken füllen“, nicht zusammen mit
  `coldStart`, sonst `400` `request.solveOptions`) lässt jeden Dienst, jeden freien Tag und jeden Ersatzruhetag des
  gespeicherten Plans, wie er ist: die Zellen mit Dienst oder Ersatzruhe sind nur für diese Planung fixiert (die
  Fixierungen des Plans ändern sich nicht), freie Tage können einen Dienst bekommen, aber keine Ersatzruhe. Nur an
  Tagen mit einer Abwesenheit, außerhalb der Beschäftigung oder frei innerhalb einer Abwesenheit wird die Zelle frei
  (etwa nach einer unter Eingaben eingetragenen Abwesenheit), und ihr Bedarf ist eine Lücke, die gefüllt wird. Am Ende
  wird jeder neue Dienst wieder entfernt, ohne den eine Lücke entstünde (nach Tag und Person der Reihe nach); es kommt
  also nur dazu, was Lücken schließt, keine Dienste für Stunden. Ohne Angabe beginnt die Planung beim gespeicherten
  Plan („Verbessern“).
- `issued` setzen nur `POST .../issued` und der Export. Es gehört nicht zum Plan (`plan.updated` bleibt) und nicht
  zu den Eingaben: ein gedruckter Plan wird dadurch nicht veraltet. Die Oberfläche schlägt bei „Planen“ „Nur Lücken
  füllen“ vor, sobald `issued` gesetzt ist oder der Monat begonnen hat.
- `stale: true` heißt, dass sich die Eingaben nach der Planung geändert haben. Die Reihenfolge der Einträge zählt dabei nicht,
  ebenso wenig, welche Abwesenheitsart als Krankmeldung markiert ist (`sick`). `previousMonthChanged: true`
  heißt, dass der Vormonat nach dieser Planung geändert wurde. Die Dienste der Vorwoche kommen aus dem
  gespeicherten Plan des Vormonats (`previousFromPlan: true`), sonst aus den importierten Vordiensten.
- Während einer laufenden Planung fragt die Oberfläche `GET /api/plans/{month}` etwa alle zwei Sekunden ab.
  Zellen, `pin`, `unpin`, `finalize`, `import`, Exporte und ein zweites `solve` sind dann gesperrt (`409`). Der beste
  Stand wird höchstens alle zwei Sekunden gespeichert, bei `gapsOnly` erst am Ende (nach einem Fehler oder Neustart
  bleibt so der Plan vom Start). Nach `stop` ist der Status `STOPPED`, nach Ablauf
  `SOLVED`, nach einem Fehler `FAILED`.

Wer eine Lücke übernehmen kann: `from` und `to` sind lokale Zeitpunkte wie in den Bedarfslücken der Analyse (z. B.
`2027-01-04T07:00`). Die Antwort `[{ "personId", "date", "shiftId", "plannedHours", "targetHours", "onRequest" }]`
nennt je Schicht des Bereichs, die die Lücke überschneidet, alle Personen des Bereichs, für die die Schicht an diesem
Tag erlaubt ist oder nur von Hand geht (`onRequest: true`), deren Tag frei ist (kein Dienst, keine Abwesenheit,
beschäftigt, nicht fixiert) und für die der Dienst keinen neuen harten Verstoß bringt. `plannedHours` sind die
Stunden, die bisher zum Soll zählen (Dienste und gutgeschriebene Tage). Sortiert: zuerst die ohne `onRequest`, dann
die nur von Hand; darin nach `plannedHours - targetHours`, die mit den wenigsten Stunden zuerst. Fehler: `400`
`candidates.span`, `404` `area.unknown`.

Was kürzere Schichten verhindert (`GET .../shorter`): Für jeden Dienst des gespeicherten Plans, den die Planung
gesetzt hat, probiert der Endpunkt jede kürzere Schicht seines Bereichs und den freien Tag, der Rest des Plans bleibt
wie er ist, und bewertet jeden Versuch mit der vollen Bewertung. Er plant nicht und ändert nichts; während einer
Planung des Monats nimmt er den zuletzt gespeicherten Stand. Jeder Versuch bekommt den ersten zutreffenden Ausgang:
`notSelectable` (die Schicht steht der Person für die Planung nicht zur Wahl: Einschränkung, nur von Hand, nicht an
diesem Wochentag, ein Bereich, der nicht mehr zur Person gehört; nicht bewertet), `gap` (insgesamt weniger Bedarf
gedeckt), `hard` (eine harte Regel schlechter), `target` (nur weich besser, senkt aber die Stunden der Person und
lässt sie weiter als vorher über die Toleranz unter dem skalierten Soll; die Schlussrunde nimmt so eine Änderung nicht),
`better` oder `equal` (volle Bewertung), `mediumWorse` (mehr Besetzung
über der Höchstbesetzung oder außerhalb jedes Bedarfs), `softWorse`. Die Antwort enthält nur Zählungen und
Regel-Kennungen, keine Personen, Schichten, Bereiche oder Tage: `{ "lengths": [{ "length", "duties", "pinned",
"shorter", "best", "drop", "hardBy", "worseBy", "softDelta" }] }`, je Längenklasse des Dienstes (`<8`, `8-10`,
`10-12`, `12+` Stunden). `duties`: Dienste der Klasse, `pinned`: von Hand fixierte (nicht probiert); `shorter`:
Versuche mit kürzerer Schicht je Ausgang; `best`: Dienste nach dem besten Ausgang ihrer kürzeren Schichten (`none`:
keine kürzere Schicht im Bereich); `drop`: der freie Tag je Ausgang; `hardBy`: harte Versuche nach der harten Regel
mit dem größten Verlust; `worseBy`: schlechtere Versuche nach der Regel mit dem größten Verlust auf ihrer Stufe;
`softDelta`: die Änderung der weichen Stufe je Regel (negativ: ein Verlust), summiert über die nach der vollen
Bewertung beste kürzere Schicht jedes Dienstes unter denen ohne Lücke und ohne harten Verstoß.
Beispiel mit einem Sitzungs-Cookie aus der Anmeldung (Adresse und Monat anpassen):
`curl -c k -d j_username=… -d j_password=… http://localhost:8080/j_security_check` und dann
`curl -b k http://localhost:8080/api/plans/2027-01/shorter`.

Tauschen (`POST .../swap`), Body `{ "a": { "personId", "date", "expected", "expectedOther" }, "b": { ... } }` mit
zwei Zellen verschiedener Personen; `expected` `{ shiftId, compRest, pinned }` ist wie bei `PUT .../cells` optional,
ebenso `expectedOther`: an zwei Tagen, wie der Absender die Zelle derselben Person am anderen Tag sah. Am selben
Tag tauschen die beiden Zellen ihren Inhalt (Dienst oder frei). An zwei Tagen brauchen beide Zellen einen Dienst: jede
Person übernimmt den Dienst der anderen und hat am eigenen Tag frei; dazu muss jede Person am anderen Tag frei sein.
Alle geänderten Zellen sind danach fixiert (`pinned: true`), wie jede von Hand gesetzte Zelle. Es wird alles oder
nichts gespeichert. Die Antwort `{ "plan", "before", "after" }` hat den Plan und die geänderten Zellen vorher (mit
ihrer Fixierung) und nachher. Fehler: `409` `plan.cellConflict`, wenn eine Zelle nicht mehr `expected` oder
`expectedOther` ist; `409` `swap.compRest` (ein Ersatzruhetag), `swap.fixed` (ein Tag ist unter Eingaben vorgegeben), `swap.absent`
(ein Dienst an einem Tag mit Abwesenheit), `swap.area` (eine Schicht, die nicht zu den Bereichen der Person gehört),
`swap.notFree` (an zwei Tagen: eine Person hat am anderen Tag schon Dienst oder Ersatzruhe), `cell.restingShift`
(einer der Dienste ist auf einer ruhenden Schicht); `400`
`swap.samePerson`, `swap.nothing` (am selben Tag beide frei oder derselbe Dienst), `swap.twoDays` (an zwei Tagen
ohne Dienst in beiden Zellen), `request.noCell`, `cell.unknownPerson`, `cell.outsideMonth`; dazu `plan.closed` und
`plan.solving` wie bei den Zellen.

Vorschau (`POST .../swap/preview`), derselbe Body: prüft wie `swap` und speichert nichts. Die Antwort
`{ "before", "after", "people" }` nennt die Zellen wie `swap` und je Person
`{ "personId", "before", "after", "added", "removed" }`: die Kennzahlen (`PersonStats`) vor und nach dem Tausch und
die Regel-Treffer mit Abzug, die neu wären oder sich ändern würden (`added`, etwa eine andere Zahl), und die, deren
Regel, Text und Tag ganz wegfielen (`removed`).

Rückgängig (`POST .../swap/undo`), Body `{ "before", "after" }` aus der Antwort von `swap`: die Zellen werden wieder
`before`, solange sie noch `after` sind (mit Fixierung), sonst `409` `plan.cellConflict` und nichts ändert sich.
Fehlerhafte Listen (leer, mehr als vier Zellen, ungleich lang, eine Zelle doppelt oder nicht dieselben Zellen) geben
`400` `swap.undoInvalid`, dazu die Fehler der Zellen wie bei `PUT .../cells`. Antwort `Plan`.

Abwesenheit aus einer Zelle (`POST .../absence`), Body
`{ "personId", "from", "to", "typeCode", "revision", "confirm" }` mit `from` und `to` im Monat (`to` nicht vor
`from`) und der Revision des Planungsmonats: in einem Schritt kommt für jeden Tag eine Abwesenheit in den
Planungsmonat (eine Abwesenheit, die an einem dieser Tage schon da war, wird ersetzt), die Dienste und
Ersatzruhetage der Person an diesen Tagen verlassen den Plan (sie werden zu Lücken), und Vorgaben mit Dienst an
diesen Tagen verlassen den Planungsmonat. `replacedHours` wird wie bei einer unter Eingaben eingetragenen Abwesenheit
aus dem Dienst des Plans an diesem Tag gesetzt. Fixierte Dienste oder Vorgaben im Zeitraum brauchen
`confirm: true`, sonst `409` `absence.confirm` mit `count` (Zahl der Tage). Die Antwort
`{ "revision", "period", "plan", "absences", "fixed", "cells" }` hat die neue Revision, den Planungsmonat, den Plan
und, was ersetzt wurde: die Abwesenheiten vorher, die entfernten Vorgaben und die Zellen vorher mit ihrer
Fixierung. Nicht in einem abgeschlossenen Monat (`409` `plan.closed`) und nicht während einer Planung (`409`
`plan.solving`); eine andere Revision gibt `409` `period.conflict`. Weitere Fehler: `400` `cell.unknownPerson`,
`cell.outsideMonth`, `absence.range`, `import.unknownAbsenceType`, `period.revisionMissing`. Planungsmonat und Plan
werden nur zusammen gespeichert. `planHash` in der Antwort ist ein Fingerabdruck der Zellen des Plans danach.

Rückgängig (`POST .../absence/undo`), Body
`{ "personId", "from", "to", "revision", "absences", "fixed", "cells", "planHash" }` mit der Revision, den Listen und
`planHash` aus der Antwort: die Abwesenheiten der Person im Zeitraum gehen, `absences` und `fixed` kommen zurück, die
Zellen werden wieder `cells`. Hat sich der Plan inzwischen in irgendeiner Zelle geändert (von Hand, durch eine
Planung, Fixieren oder Lösen; jemand könnte einen frei gewordenen Dienst übernommen haben) oder gibt es eine
Abwesenheitsart oder Schicht nicht mehr, antwortet es `409` `absence.undoGone`; hat sich der Planungsmonat geändert,
`409` `period.conflict`; stünde danach ein Dienst auf einer ruhenden Schicht, den nicht diese Abwesenheit
dort weggenommen hat (nach einem Neustart des Programms: jeder), `409` `cell.restingShift`. In allen Fällen ändert es nichts. Fehlerhafte Listen (leere Einträge, ein Tag einer Person
doppelt, fehlender `planHash`) geben `400` `absence.undoInvalid`, ebenso `cell.compRestWithShift`,
`cell.unknownPerson`, `cell.outsideMonth` und `import.badReplacedHours`. Die Antwort hat dieselbe Form (die Listen
leer).

Nachtausgleich in den Kennzahlen je Person (`PersonStats` in Analyse und Personenansicht):

- `nightPool`: `true`, wenn die Person in der Fairness Nachtdienste verglichen wird.
- `nightReason`: warum nicht: `"MIX"` (die gewohnte Verteilung bestimmt die Nächte, nur bei `HABIT`), `"NEVER"`
  (nie Nacht: keine Nachtschicht in den Bereichen, Sperren oder Familienregel); `null` im Nachtausgleich oder
  ohne verfügbaren Tag.
- `nightLoad`: die Last der Person, wie die Regel sie vergleicht: Nächte dieses Monats und der Vormonate je 30
  verfügbare Tage einer 40-Stunden-Kraft (die Treffer `hit.fairNights` nennen dieselbe Zahl in Tausendsteln);
  `null`, wenn nicht verglichen.
- `nightMean`: der Mittelwert dieser Last über alle Verglichenen.
- `weekendLoad`, `holidayLoad`, `unpopularLoad`: dieselbe Last für Wochenenden, Feiertagsdienste und fair verteilte
  Dienste, wie die Fairness-Regeln sie vergleichen (Treffer `hit.fairWeekends` usw.); `null`, wenn nicht verglichen.

Für `viewer` sind alle diese Felder `null`, und die Treffer der Fairness-Regeln (`hit.fairNights` usw.) fehlen:
Der Nachtausgleich würde die gewohnte Verteilung, Sperren oder Familienregeln verraten; die übrigen Lasten sieht wie
ihn nur die Planung.

Problemliste: eine Liste `[{ "personId", "constraintId", "level", "date", "score", "code", "params" }]` mit jedem
Treffer mit Abzug (`score < 0`), wie ihn `hits` liefert, und den Überbesetzungen (`overstaffing`), die keine Person
nennen (`personId: null`). Ungedeckter Bedarf steht nicht darin, er ist in den Bedarfslücken der Analyse.

Regel-Treffer des Plans: Die Antwort ist ein Objekt mit der Regel-Id als Schlüssel (Reihenfolge des Katalogs,
nur Regeln mit Treffern) und je Regel einer Liste `[{ "personId", "constraintId", "level", "date", "score",
"code", "params" }]`, also den Treffern der Personenansicht mit der Person. Mit `constraint` nur diese Regel
(bei einer unbekannten Id oder ohne Treffer `{}`). Die Treffer sind dieselben wie die aller Personenansichten
zusammen, auch für `viewer`, berechnet aber nur einmal.

Monatsabschluss: `finalize` speichert je Person die Kennzahlen des Monats, die geplanten Stunden (`hours`), die
Wochenstunden der Person (`weeklyHours`, für die eigene Grenze des Wochenschnitts), das Stundenkonto und die
Ersatzruhe nach dem Monat (verbraucht und neu erworben, Arbeit an einem Feiertag erwirbt eine). Importierte Ist-Werte (`source: "import"`) werden nie
überschrieben. Ein abgeschlossener Monat ist nur lesbar (`409` `plan.closed`), bis ihn `reopen` wieder öffnet.
Monate werden der Reihe nach abgeschlossen (`plan.previousOpen`) und rückwärts wieder geöffnet (`plan.nextClosed`).

Exporte: Hat der Plan harte Verstöße, endet der Dateiname auf `-mit-verstoessen` und die erste Zeile der CSV
nennt sie. Gezählt wird auf den Eingaben, wie sie beim Export sind (wie die Analyse), nicht die beim Speichern des
Plans gezählte Zahl: Eine Abwesenheit, ein geänderter Vormonat, eine Regel oder Stammdaten nach der Planung
zählen mit. CSV: Semikolon, UTF-8 mit BOM, eine Zeile je Person und Tag mit
`personId;Name;date;shiftCode;shiftId;start;end;hours;compRest;pinned;absenceCode` (Stunden mit Dezimalkomma).

## Vollsicherung

Nur für `planner`. Format der Datei: `docs/datenformat.md`, „Vollsicherung“.

| Methode | Pfad | Beschreibung |
|---|---|---|
| `POST` | `/api/backup` | Body `{ "password" }` (bis 16 KiB; das Passwort mindestens 12 Zeichen, höchstens 1024 Byte in UTF-8, gültiges Unicode): Datei-Download `Dispofold-Sicherung-<JJJJ-MM-TT-HHMM>Z.dfsicherung` (Zeitpunkt aus dem Kopf der Sicherung in UTC, bis 0.82.0 in der Ortszeit des Programms ohne `Z`; `Cache-Control: no-store`, `X-Accel-Buffering: no`) mit allen Daten, aus einem Stand der Datenbank (das Programm läuft weiter); das Passwort speichert Dispofold nirgends |
| `POST` | `/api/backup/check` | prüft eine Sicherung und ändert an den Daten nichts. Body: die Datei (`application/octet-stream`, bis 1 GiB); Header `Dispofold-Password`: das Passwort als Base64 seiner UTF-8-Bytes (beides streng: anderes ist `backup.invalid`, mehr als 1024 Byte `backup.passwordLong`, kein UTF-8 `backup.passwordInvalid`). Das Hochladen darf höchstens 1024 Sekunden dauern (`400` `backup.uploadTimeout`, geprüft bei jedem gelesenen Stück und am Ende; nicht `408`, das Browser still noch einmal senden); ein Upload, der ganz stehen bleibt, endet schon am Lesezeitlimit des Servers (`quarkus.http.read-timeout`) ohne diese Antwort. Mit Passwort: `{ "format", "version", "created", "program", "schema", "edition", "verified": true, "tables": { "<Tabelle>": n }, "millis" }`, nachdem die Sicherung so gelesen wurde wie beim Wiederherstellen: Dafür schreibt die Prüfung in die Datenbank, in das Hilfsschema (siehe unten), das danach wieder entfernt wird; die echten Tabellen bleiben unberührt. Was die Prüfung besteht, hat dieselben Prüfungen bestanden wie das Wiederherstellen bis zum Ersetzen, außer der des Passworts auf Zeichen, die Unicode 15.0 nicht vergibt (siehe unten); scheitern kann dieses noch an dem, was erst dort geschieht (die Sicherung der bisherigen Daten, Platz und Speicher beim Kopieren). Bei einer großen Sicherung dauert das so lange wie das Wiederherstellen; `millis` nennt die Dauer. Wie das Wiederherstellen nur für Planerinnen und Planer. Ein leerer Header gilt als falsches Passwort (`backup.password`). Ohne den Header nur, ob dieses Programm die Datei lesen kann: `{ "format", "version", "verified": false }` (`version` aus der Datei) oder `backup.newer`, `backup.invalid` bzw. `backup.unreadable` (der Kopf lässt sich nicht entpacken oder passt nicht zu seiner Prüfsumme); nichts aus dem Kopf, solange kein Block geprüft ist |
| `POST` | `/api/backup/restore` | ersetzt alle Daten durch die einer Sicherung. Body und Header wie bei `check`, das Passwort ist Pflicht (ohne: `backup.password`), ohne Mindestlänge wie bei `check`. Öffnet es die Datei und enthält es ein Zeichen, das Unicode 15.0 nicht vergibt (nur in einer Datei, die nicht Dispofold geschrieben hat), ist die Antwort `backup.passwordInvalid`, bevor sich etwas ändert (siehe docs/datenformat.md, „Passwort“). Antwort wie bei `check` (immer `verified: true`, mit `millis`), dazu `autoBackup`: der Name der Sicherung der ersetzten Daten oder `null` (siehe unten) |

Der Download einer Sicherung hat keine Gesamtfrist: Eine langsame, aber laufende Leitung darf beliebig lange brauchen. Geht 60 Sekunden lang kein Byte mehr hinaus (der Client liest nichts; gezählt wird, was die Leitung annimmt, eine Leitung unter etwa 2 KB/s kann also auch abbrechen), schließt der Server die Verbindung und räumt die Datei auf; die Sicherung gilt dann als nicht heruntergeladen und lässt sich neu anfordern.
Die Rolle wird geprüft, bevor der Body angenommen wird. Es läuft immer nur eine Sicherung, Prüfung oder
Wiederherstellung im ganzen Programm; eine zweite bekommt sofort `409` `backup.busy`. Ausgenommen ist das Sichern
(`POST /api/backup`), während ein Wiederherstellen gerade die Tabellen ersetzt: Es wartet wie jede Änderung (bis zu
30 Sekunden, sonst `409` `data.restoring`) und bekommt danach `backup.busy`, solange das Wiederherstellen noch
aufräumt. Ihre Datei liegt solange in
`dispofold.backup.temp-dir` (Server-Image: `/var/tmp/dispofold`, Desktop: `tmp-sicherung` im Datenordner);
das Ende der Anfrage löscht sie, auch ein abgebrochener Download oder Upload, und jeder Start löscht, was ein
früherer Lauf dort hinterließ. Beides geschieht so gut es geht: was sich nicht löschen lässt (etwa wegen fehlender
Rechte am Ordner), bleibt liegen und steht im Protokoll.

Wiederherstellen:

- Jede Sicherung geht erst in ein Hilfsschema (`dispofold_restore`): die Migrationen bis zu ihrer Version, ihre
  Zeilen, dann die Migrationen bis zur Version des Programms. Erst wenn alle Blöcke bis zum letzten geprüft sind und
  die Zeilen je Tabelle zum Kopf passen, ersetzt eine Transaktion die echten Tabellen; scheitert sie, bleibt der
  alte Stand, solange die Datenbank das Zurückrollen schafft (scheitert auch das, steht im Protokoll, dass ein
  Neustart nötig ist: H2 bleibt nach einem vollen Datenträger bis dahin geschlossen). Die auf diesem Rechner
  gewählten Ordner der Erweiterungen bleiben. Das Hilfsschema wird nach jeder Prüfung und jedem Wiederherstellen
  entfernt; was sich dabei nicht entfernen lässt, steht im Protokoll und geht beim nächsten Start.
- Eine Sicherung eines neueren Programms mit demselben Schema lehnt es ab (`backup.newer`), wenn ihre Stammdaten, der
  letzte Import, die Gewichte der Regeln, ein Plan, die geladene Korrekturdatei oder die Einstellungen einer
  Erweiterung, die dieses Programm hat, eine höhere Version tragen, als es kennt: Beim nächsten Speichern ginge
  verloren, was es nicht kennt, und der nächste Start lehnte die Daten ab ([betrieb.md](betrieb.md#update)). Die
  Programmversion allein ist kein Grund.
- Alle wiederhergestellten Monate, Regeln und Stammdaten bekommen dieselbe neue Revision, 1 über allen bisher
  vergebenen, auch über denen vor einem früheren Wiederherstellen; was danach neu angelegt wird, beginnt darüber
  (siehe docs/datenformat.md: Revisionen zählen nur nach Gleichheit, „seit Import geändert“ bleibt erhalten). Läge
  sie über 2^53 − 1, ist es `409` `data.revisionLimit`, bevor sich etwas ändert, auch ohne Sicherung vorher. Eine Seite, die vor dem Wiederherstellen geöffnet war, bekommt beim
  Speichern mit `If-Match` `409`. Ausgenommen ist nur, was weder vorher noch in der Sicherung gespeichert war
  (Revision 0): Dort ersetzt das Speichern nichts Wiederhergestelltes.
  Fixieren und Fixierungen lösen (`pin`, `unpin`), Planen (`solve`) und Monat abschließen (`finalize`) prüfen seit
  0.66.0 den Stand des Plans (`plan.updated`, jede Änderung der Zellen setzt einen neuen; ein Wiederherstellen ersetzt
  den Plan durch den der Sicherung): Ein Fenster, das einen anderen Plan zeigt, bekommt `409` `plan.changed`. Ebenso die
  geladene Korrekturdatei entfernen (Stand der Datei, `corrections.changed`) und das Speichern der Einstellungen der
  Einlese-Erweiterung (`revision` in Antwort und Body, `409` bei einem anderen Stand). Zellen setzen und Tauschen tragen keine Revision und prüfen das nicht (jede Zelle wird mit dem
  gesehenen Inhalt geprüft, `plan.cellConflict`); eine Abwesenheit im Plan prüft die Revision des Monats. Die Seite, die wiederhergestellt hat, lädt neu.
- Pläne, die in der Sicherung gerade berechnet wurden, sind danach angehalten (wie nach einem Neustart).
- Vorher werden die bisherigen Daten als Sicherung mit demselben Passwort in den Datenordner geschrieben
  (`dispofold.backup.auto-dir`, im Desktop-Programm `daten/vollsicherungen/`), Name
  `Dispofold-Sicherung-<JJJJ-MM-TT-HHMM>Z-vor-Wiederherstellen.dfsicherung`. Der Server-Container hat keinen
  beschreibbaren Datenordner: dort gibt es diese Sicherung nicht (`autoBackup: null`), die Oberfläche verlangt
  vorher den Download einer Sicherung. Nach einem gelungenen Wiederherstellen
  behält das Programm von diesen Sicherungen die eben angelegte und die vier zuletzt geänderten früheren (nach
  Änderungszeit) und löscht die übrigen. Dazu zählt jede gewöhnliche Datei,
  deren Name dem Muster `Dispofold-Sicherung-JJJJ-MM-TT-HHMMZ-vor-Wiederherstellen(-n).dfsicherung` folgt (bis 0.82.0 ohne `Z`), auch eine,
  die jemand selbst so genannt hat; dieses Muster ist reserviert. Andere Dateien (etwa heruntergeladene Sicherungen
  ohne `-vor-Wiederherstellen`) und Verknüpfungen bleiben. Das Löschen geschieht so gut es geht: was sich nicht
  löschen lässt, bleibt liegen (dann auch mehr als 5) und steht im Protokoll. Scheitert das Wiederherstellen, bleiben
  alle. Eine frühere Datei mit einer Änderungszeit in der Zukunft zählt zu den zuletzt geänderten. Scheitert diese Sicherung, ändert sich nichts: mit `backup.noSpace` (kein Platz für
  die Datei, auch im Ordner selbst geprüft, bevor sie dort hinkommt), `backup.noWriteRight` oder `backup.writeFailed`
  (die temporäre Datei ließ sich nicht schreiben), `backup.valueTooLarge` (ein Wert zu lang für eine Sicherung) oder
  `data.revisionLimit` (eine Revision außerhalb der Grenze), sonst `backup.autoFailed`.
- Abgelehnt mit `409`, solange eine Änderung länger als 5 Sekunden läuft (`backup.busy`; ebenso sofort bei einer
  Sicherung, Prüfung oder einem zweiten Wiederherstellen) oder ein Plan berechnet wird (`backup.solving`, schon
  vor dem Hochladen). Änderungen, die während des Wiederherstellens kommen, warten bis zu 30 Sekunden auf sein
  Ende, danach `409` `data.restoring` ohne etwas zu speichern. Lesen wartet nicht, außer ein Lesen, das dabei
  schreibt (gespeicherte Regeln mit alten Gewichten oder alte Einstellungen einer Erweiterung, einmal umgeschrieben):
  Es wartet wie eine Änderung.

## Erweiterungen

Erweiterungen (Plugins) sind in das Programm eingebaut, siehe `docs/plugins.md`. Jede ist aus, bis die Planung
sie einschaltet; der Betrieb kann sie ganz ausblenden (`DISPOFOLD_PLUGINS_HIDDEN`).

| Methode | Pfad | Antwort |
|---|---|---|
| `GET` | `/api/extensions` | `[{ "id", "name", "version", "description", "enabled", "importSource" }]`; für `viewer` nur die eingeschalteten |
| `PUT` | `/api/extensions/{id}` | `planner`; `{ "enabled": true \| false }`, Antwort wie ein Eintrag oben; Ausschalten behält die Einstellungen |
| beliebig | `/api/plugins/{id}/...` | die Routen der Erweiterung; `404` `plugin.unknown`, solange sie aus oder ausgeblendet ist |
| `POST` | `/api/import/plugin/{id}?replace=&keep=` | `planner`; Body: die Anfrage des Import-Formulars der Erweiterung; Import wie `/api/import/dataset` |
| `POST` | `/api/import/plugin/{id}/preview` | `planner`; Vorschau wie `/api/import/preview` |
| `GET` | `/api/files/roots` | `planner`; die Ordner, die Erweiterungen lesen dürfen: `[{ "id" }]` (absoluter Pfad) |
| `GET` | `/api/files/list?root=&path=` | `planner`; Ordner und Dateien darin: `[{ "name", "dir" }]`, Ordner zuerst; Einträge, die aus dem Ordner führen, fehlen |
| `POST` | `/api/files/roots` | nur Desktop, nur vom Programmfenster nach seinem Ordnerdialog (Kopfzeile `X-Dispofold-Picked`, die die Seite nicht senden kann); sonst `403` `files.pickInWindow` |

## Leser-Rolle

Für `viewer` enthalten `/api/dataset`, `/api/periods/{month}`, Pläne, Analyse, Personenansicht, Regel-Treffer,
Abdeckung und `/api/months` keine Wünsche, keine Einschränkungen und keine Familienregeln; Stundenkonto,
Ersatzruhe, gewohnte Verteilung und externe Id der Personen sind `null`, `dutyHistory` (Dienste der Vormonate je
Schicht und Länge), `usualLengths` (übliche Dienstlänge, ab 0.59.0), `areaPriority` samt `priorityMode` der Bereiche
(Vorrang, ab 0.61.0) und `areaStates` („nur von Hand“, „nie“ je Bereich, also Einschränkungen) fehlen; `areaIds`
bleibt. Abwesenheiten erscheinen nur als Art `ABW` (abwesend), ohne den Grund. Treffer der
Fairness-Regeln und des Ersatzruhe-Guthabens (`compRestBalance`) fehlen. Exporte antworten Lesern mit `403`.

## Desktop-Modus

Nur im Desktop-Build (siehe `docs/desktop.md`); im Server-Build gibt es diese Endpunkte nicht. Die Oberfläche
läuft im Programmfenster. Das Fenster reicht jede Anfrage an das Backend weiter und weist sich dabei mit einem
Geheimnis je Programmstart aus, das weder in einer Adresse noch in einem Cookie steht. `/api/me` antwortet mit
`lokal`, `planner`, `desktop: true`.

| Methode | Pfad | Antwort |
|---|---|---|
| `POST` | `/api/desktop/quit` | `204`, danach beendet sich das Programm |
| `GET` | `/api/desktop/info` | `{ "edition", "dataDir", "packageCopy" }` (`packageCopy`: der Datenordner ist die eigene Kopie des Store-Pakets, die Windows beim Entfernen des Pakets löscht); nur das Programmfenster mit dem Geheimnis des Programmstarts und, im Browser-Modus des Desktop-Programms, dessen Browser hinter dem Proxy des Programms mit Startcode und Sitzungs-Cookie (sonst `401` oder `403`), im Server-Build `404` für alle, sodass kein Pfad des Servers hinausgeht; `edition`: `installer` (Setup unter Windows, auch über winget, das dieses Setup ausführt; deb oder rpm; dmg unter macOS; diese tragen keine Kennzeichnung, `installer` ist also alles ohne eine der anderen), `portable` (ZIP, Datei `PORTABLE`), `store` (Paket aus dem Microsoft Store, Datei `PACKAGE_MANAGER` mit leerer erster Zeile), `packageManager` (Chocolatey, AUR, Snap: Datei `PACKAGE_MANAGER` mit Befehl), `flatpak` oder `appimage`; `dataDir`: der Ordner `daten`, im Store-Paket der, in den Windows tatsächlich schreibt (`%LOCALAPPDATA%\Packages\<Paketfamilie>\LocalCache\Local\Dispofold\daten`, wenn das Paket die Schreibzugriffe umleitet) |
| `GET` | `/api/desktop/update?check=true` | `{ "current", "source", "checkOnStart", "available": { "version", "notes", "title", "url" } \| null, "error", "errorCode", "errorParams", "ask", "releases", "flatpak", "packageManager" }`; `ask`: noch keine Einstellungen gespeichert, die Oberfläche fragt einmal; `releases`: die Quelle für „Ja“; `flatpak`: als Flatpak installiert, dann wird nichts geprüft oder gefragt und die drei Aufrufe unten antworten `400` mit `desktop.update.flatpak`; `packageManager`: `null` oder, aus einem Paket mit der Datei `PACKAGE_MANAGER` installiert (etwa aus dem AUR), der Befehl für Updates daraus (kann leer sein), dann ebenso mit `desktop.update.packageManager` (Parameter `command`) bzw. bei leerem Befehl `desktop.update.packageSource` |
| `PUT` | `/api/desktop/update/settings` | speichert `{ "source", "checkOnStart" }`; Quelle ist eine URL, ein Ordner oder leer (keine Updates, kein Netzzugriff) |
| `POST` | `/api/desktop/update/install` | lädt das neueste signierte Update, prüft es, `202`, danach Neustart |
| `POST` | `/api/desktop/update/file` | Update-Datei als Body (`application/octet-stream`, bis 1 GiB), Prüfung wie oben, `202` oder `400` |

Beim Prüfen (`check=true`) stehen Fehler in `errorCode`, `errorParams` und `error` der Antwort, nicht als
Fehlerantwort. Während das Programm neu startet, antwortet das Fenster mit `503` `desktop.restarting`.

## Fehlercodes

Jede Fehlerantwort hat die Form `{ "code": "<code>", "params": { ... }, "error": "<deutscher Ersatztext>" }`.
Die Oberfläche zeigt den Text zu `error.<code>` aus `frontend/src/lib/texts.js` und setzt die Parameter ein;
`error` gilt nur, wenn sie den Code nicht kennt. Parameter enthalten nur Ids, Zahlen und Datumsangaben, nie
Namen, Pfade oder Meldungen von Ausnahmen (Ausnahmen: `backup.noTempDir`, `backup.noSpace`, `backup.noWriteRight` und `backup.writeFailed` nennen den
eingestellten Ordner).
Anfragen über 50 MB (die Anfrage einer Vollsicherung `POST /api/backup`: über 16 KiB) enden mit `413`, Anfragen ohne Längenangabe mit `411`, beide ohne Body (Ausnahmen bis 1 GiB:
`/api/backup/check`, `/api/backup/restore` und im Desktop-Modus `/api/desktop/update/file`). Die `411` ohne
Längenangabe gilt über HTTP/2 nur für `POST`, `PUT` und `PATCH` (kein Endpunkt einer anderen Methode liest einen
Body); für jede Methode zählt außerdem beim Lesen mit, dass ein Body nicht über 50 MB wächst.

Anfrage und Daten:

| Code | Status | Parameter |
|---|---|---|
| `security.unauthenticated` | 401 | |
| `security.forbidden` | 403 | |
| `security.foreignOrigin` | 403 | |
| `security.logoutFailed` | 500 | |
| `request.month`, `request.solveOptions`, `request.noCell`, `request.periodMissing`, `request.periodFormat` | 400 | |
| `request.solveOptionRange` | 400 | `option` (`seed`, `timeLimitSeconds`, `moveLimit`), `min`, `max` |
| `dataset.missing` | 409 | |
| `person.unknown` | 404 | `personId` |
| `masterdata.kind` | 404 | `kind` |
| `masterdata.unknown` | 404 | `kind`, `key` |
| `masterdata.revisionMissing` | 428 | |
| `masterdata.conflict` | 409 | `revision` |
| `masterdata.invalid` | 400 | `count`; dazu `errors` und `warnings` |
| `masterdata.format` | 400 | `kind` |
| `masterdata.areaWithoutShifts` | 400 | `area` |
| `masterdata.priority` | 400 | `area` |
| `masterdata.idMissing` | 400 | `kind` |
| `masterdata.idMismatch` | 400 | `kind`, `key` |
| `masterdata.idTaken` | 400 | `kind`, `key` |
| `masterdata.inUse` | 409 | `kind`, `key`, `count`, `months` (durch Komma getrennt, kann leer sein) |
| `masterdata.inUseClosed` | 409 | `kind`, `key`, `months`; bei einer Schicht, die noch nicht ruht, `canRest: true` |
| `masterdata.areaHasShifts` | 409 | `key`, `count` |
| `area.unknown` | 404 | `areaId` |
| `candidates.span` | 400 | |
| `rules.missing`, `rules.nightWindow`, `rules.values`, `rules.block`, `rules.accountShare`, `rules.weights`, `rules.timeZone` | 400 | |
| `rules.minDailyRest` | 400 | `minHours` |
| `request.rulesFormat` | 400 | |
| `rules.revisionMissing` | 428 | |
| `rules.conflict` | 409 | |

Import:

| Code | Status | Parameter |
|---|---|---|
| `import.parse` | 400 | `line`, `column` |
| `import.invalid` | 400 | `count`; dazu `errors` und `warnings` als Listen von `{ code, params }` |
| `import.solving`, `import.closed` | 409 | `month` |
| `import.masterChanged` | 409 | |
| `import.lossAsk` | 409 | |
| `import.demandArea` | 400 | `areaId` (die Auswahl `demandFromSource` einer Erweiterung nennt einen Bereich, den die Quelle nicht kennt) |
| `import.demoMissing` | 500 | |
| `import.demoRealData` | 409 | (es sind echte Daten da: die Demodaten nur ohne Daten oder über den Demodaten) |
| `corrections.noBaseline` | 409 | |
| `corrections.load.unreadable` | 400 | (kein JSON-Objekt, Zeichen nach dem Objekt, kein UTF-8 oder mit Byte-Order-Mark) |
| `corrections.load.format`, `corrections.load.version`, `corrections.load.people`, `corrections.load.demand` | 400 | |
| `anonymize.leak` | 409 | `count`, `places` (JSON-Pfade, durch Komma getrennt, nie Namen) |

Erweiterungen:

| Code | Status | Parameter |
|---|---|---|
| `plugin.unknown` | 404 | |
| `files.notFound` | 404 | |
| `files.pickInWindow` | 403 | |

Codes einer Erweiterung beginnen mit `plugin.<id>.`; ihre Texte bringt sie in ihrem Front End mit.

Hinweise (`notes`) der Korrekturdatei und des Imports mit `keep=true`, alle mit Status 200:

| Code | Status | Parameter |
|---|---|---|
| `corrections.personAdded`, `corrections.personMissing`, `corrections.unknownArea`, `corrections.noArea`, `corrections.mixArea`, `corrections.unknownShift`, `corrections.dates`, `corrections.lastPerson` | 200 | `personId` |
| `corrections.identity` | 200 | `personId`, `field` |
| `corrections.master` | 200 | `kind`, `key`, `change` (`added`, `removed`, `changed`) |
| `corrections.demandArea` | 200 | `areaId` |
| `corrections.idFormat` | 200 | `count` |

Hinweise in `skipped` der Zusammenfassung einer Korrekturdatei (`check`, `PUT .../loaded`, `state`), alle mit
Status 200; dazu `corrections.idFormat` und `corrections.demandArea` wie oben:

| Code | Status | Parameter |
|---|---|---|
| `corrections.load.personMissing`, `corrections.load.notObject`, `corrections.load.unknownField` | 200 | `personId` |
| `corrections.load.fixedField`, `corrections.load.invalid`, `corrections.load.unknownArea`, `corrections.load.unknownShift` | 200 | `personId`, `field` |
| `corrections.load.versionIgnored` | 200 | `personId`, `field` (für `exclude`); nur `field` (für `demand`) |
| `corrections.load.demandInvalid` | 200 | `areaId` |

Die Codes in `errors` und `warnings` stehen in `docs/datenformat.md` unter "Fehlercodes beim Import".

Planungsmonate und Pläne:

| Code | Status | Parameter |
|---|---|---|
| `period.revisionMissing` | 428 | |
| `period.conflict` | 409 | `month`, `revision` |
| `period.invalid` | 400 | `count`; dazu `errors` |
| `plan.solving`, `plan.closed`, `plan.notClosed`, `plan.empty` | 409 | `month` |
| `plan.cellConflict` | 409 | `personId`, `date`, `shiftId` (die Schicht der Zelle jetzt) |
| `plan.previousOpen` | 409 | `month`, `previous` |
| `plan.nextClosed` | 409 | `month`, `next` |
| `plan.unavailable` | 503 | |
| `plan.startFailed` | 500 | |
| `cell.unknownPerson` | 400 | `personId` |
| `cell.outsideMonth` | 400 | `date`, `month` |
| `cell.unknownShift` | 400 | `shiftId` |
| `cell.compRestWithShift` | 400 | |
| `cell.restingShift` | 409 | `shiftId`, `personId`, `date`; eine ruhende Schicht, die der Plan dort nicht schon hat |
| `swap.samePerson`, `swap.nothing`, `swap.twoDays`, `swap.undoInvalid` | 400 | |
| `swap.compRest`, `swap.fixed`, `swap.absent`, `swap.notFree` | 409 | `personId`, `date` |
| `swap.area` | 409 | `personId`, `shiftId` |
| `absence.range` | 400 | |
| `absence.confirm` | 409 | `count` |
| `absence.undoGone` | 409 | `month` |
| `absence.undoInvalid` | 400 | |
| `planImport.format` | 400 | `format`, `version` |
| `planImport.month` | 400 | `month` |
| `planImport.duplicate` | 400 | |
| `planImport.row` | 400 | `personId`, `date`, `shiftId` |
| `planImport.restingShift` | 400 | `shiftId`, `personId`, `date`; eine ruhende Schicht, die der gespeicherte Plan dort nicht hat |
| `export.format` | 400 | |

Speichern (jede Änderung):

| Code | Status | Parameter |
|---|---|---|
| `data.tooLarge` | 422 | `table`, `length`, `maxValue`: ein Wert wäre länger, als Dispofold speichert (64 Mi Zeichen); es wurde nichts gespeichert |
| `data.revisionLimit` | 409 | `max`: eine Revision würde über 2^53 − 1 wachsen (beim Speichern oder Wiederherstellen) oder liegt außerhalb von 0 bis 2^53 − 1 (beim Schreiben einer Sicherung); es wurde nichts geändert |
| `data.outcomeUnknown` | 500 | das Festschreiben einer Änderung scheiterte, und sie ließ sich danach nicht zurücknehmen (etwa weil die Verbindung zur Datenbank genau dabei abriss: dann kann sie gespeichert sein), oder eine Änderung scheiterte, und weder ließ sie sich zurücknehmen noch die Verbindung zur Datenbank trennen: ob sie gespeichert wurde, ist unklar, und die Daten können geändert sein, auch halb (beim Wiederherstellen etwa schon gelöscht); die Seite neu laden und die Daten prüfen, beim nächsten Mal Dispofold neu starten (auf dem Server: der Betrieb, siehe docs/betrieb.md). Beim Wiederherstellen: stimmen die Daten nicht, im Desktop-Programm die Sicherung wiederherstellen, die es vorher in `daten/vollsicherungen/` angelegt hat, auf dem Server eine vorher heruntergeladene (ohne `dispofold.backup.auto-dir` legt er keine an); die Fehlerantwort nennt keine Datei. Beim Prüfen einer Sicherung kommt sie nicht: Dort wird nur das Hilfsschema geschrieben. War dabei ein schwerer Fehler des Programms im Spiel (etwa zu wenig Arbeitsspeicher), kommt statt dessen eine allgemeine `500` |
| `data.restoring` | 409 | `seconds`: eine Änderung hat so lange auf das Ende einer Wiederherstellung gewartet; es wurde nichts gespeichert, die Seite muss neu geladen werden |

Vollsicherung:

| Code | Status | Parameter |
|---|---|---|
| `backup.passwordShort` | 400 | `min` |
| `backup.passwordLong` | 400 | `max`: 1024 (Byte in UTF-8) |
| `backup.passwordInvalid` | 400 | (kein gültiges Unicode, etwa ein einzelnes Surrogat; beim Sichern und beim Wiederherstellen auch ein Zeichen, das Unicode 15.0 nicht vergibt) |
| `backup.invalid` | 400 | |
| `backup.password` | 400 | |
| `backup.unreadable` | 400 | |
| `backup.newer` | 400 | `program` |
| `backup.tooLarge` | 413 | `maxFile` |
| `backup.valueTooLarge` | 409 | `table`, `column`, `length`, `maxValue`: ein gespeicherter Wert ist zu lang für eine Sicherung; er stammt aus einer älteren Version, die solche Werte noch speicherte (siehe `docs/betrieb.md`) |
| `backup.noTempDir` | 503 | `path`: der Ordner für die temporäre Datei, in dem sich keine anlegen lässt |
| `backup.rolledBack` | 500 | Das Wiederherstellen schlug beim Ersetzen der Daten fehl und wurde zurückgenommen: nichts wurde geändert. Anders als `data.outcomeUnknown`, bei dem unklar ist, ob etwas gespeichert wurde |
| `backup.noWriteRight` | 503 | `path`: der Ordner für die temporäre Datei; das Programm darf dort nicht schreiben (Rechte, schreibgeschütztes Laufwerk) |
| `backup.writeFailed` | 503 | `path`: der Ordner; das Schreiben schlug aus einem anderen Grund fehl als Platz oder Rechte, das Protokoll nennt ihn |
| `backup.noCreateRight` | 503 | `grant`: die Anweisung, die das fehlende Recht gibt (`GRANT CREATE ON DATABASE … TO …;`); der Benutzer der Datenbank darf das Hilfsschema nicht anlegen, siehe docs/betrieb.md |
| `backup.noSpace` | 503 | `path`: der Ordner für die temporäre Datei, in dem kein Platz mehr ist |
| `backup.uploadTimeout` | 400 | `seconds`: so lange darf das Hochladen dauern (1024, die größte Datei mit 1 MiB/s) |
| `backup.busy`, `backup.solving` | 409 | |
| `backup.autoFailed` | 500 | |

Regel-Treffer (`ConstraintHit`: `{ constraintId, level, date, score, code, params }`) tragen den Code
`hit.<constraintId>`; die Oberfläche zeigt den Text zu diesem Schlüssel.

Desktop-Modus:

| Code | Status | Parameter |
|---|---|---|
| `security.desktopLogin` | 401 | |
| `security.desktopForeign` | 403 | |
| `desktop.restarting` | 503 | |
| `desktop.requestLost` | 502 | Die Anfrage ging nach dem Verbindungsaufbau verloren (eine Änderung kann angekommen sein); nur bei Änderungen, Lesezugriffe antworten wie beim Neustart |
| `desktop.challenge.invalid` | 400 | |
| `desktop.update.settingsMissing`, `desktop.update.sourceMissing`, `desktop.update.sourceInvalid`, `desktop.update.sourceUnsupported` | 400 | |
| `desktop.update.noSource`, `desktop.update.folderUnreachable`, `desktop.update.folderUnreadable`, `desktop.update.sourceUnreachable`, `desktop.update.checkInterrupted`, `desktop.update.sourceVersionInvalid`, `desktop.update.noneAvailable`, `desktop.update.downloadFailed`, `desktop.update.downloadInterrupted`, `desktop.update.storeFailed`, `desktop.update.incomingFolder`, `desktop.update.flatpak` (als Flatpak installiert), `desktop.update.packageSource` (aus einem Paket, das die Paketverwaltung oder ein Store aktualisiert, ohne Befehl) | 400 | |
| `desktop.update.packageManager` (ebenso, mit dem Befehl des Pakets) | 400 | `command` |
| `desktop.update.sourceStatus`, `desktop.update.downloadStatus` | 400 | `status` |
| `desktop.update.assetMissing` | 400 | `version` |
| `desktop.bundle.notZip`, `desktop.bundle.readFailed`, `desktop.bundle.tooManyFiles`, `desktop.bundle.unsafePath`, `desktop.bundle.duplicate`, `desktop.bundle.unexpectedFile`, `desktop.bundle.unsigned`, `desktop.bundle.manifestTooLarge`, `desktop.bundle.signature`, `desktop.bundle.manifestInvalid`, `desktop.bundle.unsignedFile`, `desktop.bundle.missingFile`, `desktop.bundle.changedFile`, `desktop.bundle.tooLarge`, `desktop.bundle.unpackFailed`, `desktop.bundle.folderMissing`, `desktop.bundle.appMissing`, `desktop.bundle.link` | 400 | |
| `desktop.bundle.notNewer` | 400 | `version`, `current` |
| `desktop.bundle.knownBad` | 400 | `version` |

Beim Start prüft das Backend seine Einstellungen und bricht mit einem dieser Codes im Log ab (nie in einer
Antwort): `startup.sessionKeyMissing`, `startup.sessionKeyShort`, `startup.sessionKeyPlaceholder`,
`startup.dbPasswordMissing`, `startup.dbPasswordPlaceholder`, `startup.dataNewer` (ab 0.82.0: die gespeicherten Daten
haben eine höhere Version, als das Programm kennt); `startup.noUsers` ist nur eine Warnung.
