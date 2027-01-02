# Änderungen

Jede Version steht auch als Release auf GitHub, mit Images, Installationsdateien und Prüfsummen. Installation
und Update: [docs/betrieb.md](docs/betrieb.md).

## 0.84.0 (2027-01-02)

Das Datenformat bleibt eingefroren (Datensatz 2 bis 4, Sicherung 1 bis 3, Korrekturdatei 2). Sichtbar für Benutzer: die Tastaturbedienung und zwei Meldungen beim Update.

**Tastatur und Barrierefreiheit.** Neu geprüft werden alle Ansichten automatisch mit axe-core (WCAG 2.1 A und AA, 114 Prüfungen) und mit einem Durchgang nur mit der Tastatur durch Planen, Bearbeiten und Prüfen; beide laufen in jedem CI-Lauf und in der Wochenprüfung mit vorgestellter Uhr. Behoben: Sprachsteuerung und Screenreader bekommen den sichtbaren Text der Zellen und der Schaltflächen „Wer kann einspringen“; eine per Tastatur erreichte Zelle liegt nicht mehr unter den festen Zeilen und Spalten; der Fokus bleibt nach dem Planen, beim Seitenwechsel, Sortieren, Entfernen und Abbrechen und nach dem Speichern einer Person; nach dem Planen steht er im Menü „Plan“ und nicht auf „Stopp“; gehaltenes Enter drückt eine Schaltfläche, einen Link oder eine Faltung nur einmal; die Meldung unten rechts weicht nach oben aus, solange sie über dem Element mit dem Fokus läge, und bleibt stehen, solange der Fokus auf ihrer Schaltfläche ist; nach dem Umschalten einer Erweiterung steht der Fokus wieder auf demselben Schalter. Die Anleitung sagt, dass „Rückgängig“ nach der Meldung mit Strg+Z im Dienstplan weiter geht und in den Eingaben nicht. Nicht in Ordnung und so festgehalten (`docs/barrierefreiheit.md`): die Zeitachse der Fremdkomponente (Gitterrollen nach axe kritisch, Dienste werden ohne Person angesagt); sie steht mit Grund auf der Liste bekannter Funde. Keine echte Screenreader-Prüfung, Firefox und das Programmfenster nicht getestet; axe findet nur einen Teil der möglichen Mängel, Kontrast wurde nur soweit axe ihn entscheiden konnte geprüft.

**Update.** Die Rückfrage beim Update aus einer Datei sagt, dass die Daten vorher gesichert werden (das geschah schon, jetzt steht es da). Lässt sich die Sicherung vor dem ersten Start einer neuen Version nicht anlegen (Ordner nicht beschreibbar, Laufwerk voll), erscheint die Meldung „konnte keine Sicherung der Daten anlegen“ statt „unerwarteter Fehler“; die Daten bleiben unverändert, eine halbe Kopie wird entfernt. Die Meldung gilt mit dem neuen Setup, ZIP, Paket oder dmg, nicht bei einem Update aus dem Programm heraus. `docs/betrieb.md` nennt die Lücke, wenn nur der Ordner `daten` ohne `versionen` in eine ältere Version kopiert wird (sie öffnet neuere Daten ohne Warnung; die Kopie `vor-<Version>` hat die heilen Daten). Belegt mit echten Release-Paketen: Updates von 0.58.0, 0.71.0, 0.80.0, 0.81.0 (mit `nextDay`) und 0.82.0 auf 0.83.0 ohne Datenverlust (im Browser-Modus, nicht im Programmfenster).

**Belege.** Jede alte Sicherung bleibt lesbar: acht Dateien, geschrieben von den veröffentlichten Versionen 0.2.0, 0.58.0, 0.80.0, 0.81.0 und 0.83.0 (Datensatz 2 bis 4, Sicherung 1 bis 3), werden in jedem CI-Lauf geprüft, wiederhergestellt und gegen die Antworten der alten Version verglichen; eine Sicherung der Stufe 4 und ein Datensatz der Version 5 werden abgelehnt (nicht geprüft: Sicherungen des Desktop-Programms und mit Einstellungen einer Erweiterung). Auf Windows belegt: der Start auf Daten der Version 5 endet mit Code 1 und `startup.dataNewer`, die Daten bleiben unverändert, und der Name einer Sicherung trägt das Z. Der Fehlerweg des CI-Jobs `e2e` ist bewiesen (Logs und Artefakt kommen an). Die Uhr-Prüfung baut jetzt auch die Doku (libfaketime braucht `FAKETIME_DONT_FAKE_MONOTONIC=1`); das Backend lief auf PostgreSQL mit verschobener Uhr (75 Klassen, beide Uhren, 630 Tests, auch mit verschobener Datenbankuhr). Die Unruhe der Plan-Tests hatte eine Ursache: das Speichern des Endplans wartet in der Test-Datenbank auf die Festplatte (bis 13,8 s); die Waits sind jetzt großzügig und benennen, worauf sie warten, die Test-Datenbank schreibt nicht mehr bei jedem Commit auf die Platte. Die Bilder der Anleitung sind unabhängig von Tag und Lauf (drei Läufe, 86 von 86 gleich); 20 Bilder haben dafür kleine Pixelabweichungen bekommen.

**Genaue Form des Nachtbedarfs, Messung.** Form und Suchzug wurden getrennt gemessen (fünf Fälle, je drei Startwerte, eine Million Züge). Ein genereller Vorteil der genauen Form ist nicht belegt: bei sinkendem Bedarf ist ihr weicher Wert mit dem Suchzug 1 bis 7 % schlechter (klar nur in einem Fall), ohne den Suchzug in keiner Gruppe sicher besser. Bei steigendem Bedarf kommt der Vorteil vom Suchzug, nicht von der Form (läuft der Suchzug auch in der alten Form, ist die Überbesetzung gleich). Die Form bleibt bewusst: das ausgelieferte Programm hat den Suchzug, ohne die genaue Form kostete das 37 bis 88 Stunden Überbesetzung bei steigendem Bedarf, das Format 4 ist eingefroren. Die vorab notierte Regel („zurück, wenn ohne Suchzug in keiner Gruppe besser“) hätte zurückgerollt; sie prüft einen Zustand, der nie ausgeliefert wurde, und die Kontrolle mit erweitertem Suchzug wurde erst nach den ersten Zahlen ergänzt. Der Fall `usage-history` zählt nicht als Paar (in beiden Formen gleicher Plan, weil eine vierte Person in der Nacht nie gewählt wird).

**Release.** Jedes Release enthält Stücklisten (SBOM, CycloneDX) der Java-Bibliotheken und der npm-Pakete (`-sbom-backend.cdx.json`, `-sbom-frontend.cdx.json`) und eine Lizenzliste (`-third-party-licenses.txt`), in der Prüfsummendatei des Linux-Pakets. Der Lauf von `desktop-packages.yml` auf dem zu taggenden Stand ist Pflicht vor dem Tag (`docs/release.md`); der macOS-Selbsttest läuft dort. Die macOS-App ist nicht beglaubigt (das kostet einen Apple-Entwicklerzugang, Sache des Besitzers).

## 0.83.0 (2027-01-01)

Nur Belege und Fehler, kein neues Merkmal; das Datenformat bleibt eingefroren (Datensatz 2 bis 4, Sicherung 1 bis 3, Korrekturdatei 2).

**Die Prüfungen mit vorgestellter Uhr.** Nach dem Tagesumbruch 2027-01-01 war ein Test rot, weil er einen festen Monat plante (0.82.0). Jetzt laufen alle Prüfungen mit den Uhren
2027-02-15, 2027-07-01, 2028-02-29 und 2028-12-31 23:30 (Ortszeit, dazu UTC und Los Angeles): Unit- und Browserprüfungen, Hilfswerkzeuge, der Bildlauf (Desktop-Teil) und das
Backend (voll bei 2028-12-31 23:30, sonst die 38 Klassen mit Datumsbezug). Funde: `check-backup.mjs` (am 1. Juli wird ein Text eine Zeile kürzer und ein Kasten endet bei 900,016 von 900 px:
falscher Test, jetzt ganze Pixel), der Test der Vorschläge der Import-Erweiterung (ab dem 29.1.2027 hätte er eine Hälfte der Regel nicht mehr geprüft; der Tag wird übergeben, kleine Änderung an der Vorschlagsklasse, Verhalten
gleich), `check-nextday.mjs` (ein Neuladen dauerte unter Last 9 bis 12 s bei 10 s Grenze, auch mit echter Uhr; jetzt 30 s), der Lauftest der Import-Erweiterung bei 2028-12-31 (libfaketime, nicht das Programm; im Workflow
`NO_FAKE_STAT=1`). Ein Programmfehler kam nicht heraus. Neu: der Workflow `clock-ahead.yml` läuft montags und von Hand mit einer Uhr ein Jahr voraus und mit „31. Dezember 23:30 des laufenden Jahres“
und zeigt alle Fehler (auf GitHub ein Lauf von Hand: alle vier Aufträge grün, Backend und Frontend mit beiden Uhren). Nicht geprüft: das Backend auf PostgreSQL mit vorgestellter Uhr (der Docker-Daemon hat die echte Zeit), der Bildlauf mit Docker (Server-Teil),
das Bauen der Doku unter libfaketime (hängt).

**CI.** Die Jobs `frontend`, `repo-checks`, `demo-data` und `plugin-compare` brechen nicht mehr beim ersten Fehler ab, sondern zeigen alle fehlschlagenden Prüfungen (der Job bleibt rot). Neuer Job
`e2e`: die Oberfläche gegen das echte Backend (Docker-Build, frische Datenbank, 39 Prüfungen, auf GitHub grün in 263 s), er hängt an `compose` und hält Veröffentlichungen mit zurück. Neu im
Frontend-Job: `check-exports.mjs`.

**Rückschritt-Schutz vollständig.** Startet das Desktop-Programm auf Daten einer neueren Version, zeigt es ein Fenster „kann diese Daten nicht öffnen: Eine neuere Version von Dispofold hat sie gespeichert. Gefunden:
Stammdaten im Format 5 (bekannt bis 4)“ mit dem Ausweg (neuere Version oder Sicherung von vor dem Update); bisher stand der Grund nur im Protokoll (Fenster „konnte nicht gestartet werden“). Gesehen am
echten Linux-Paket (Vorher/Nachher-Bild) und am Server-Image (Protokollzeile `startup.dataNewer`, Exit 1, Daten unverändert). Die Prüfung gilt jetzt auch für Regeln, Pläne, die geladene Korrekturdatei und die
Einstellungen vorhandener Erweiterungen; das Wiederherstellen prüft dasselbe (`backup.newer`). Bewusst ausgenommen: Einstellungen unbekannter Erweiterungen und die Version in `appliedCorrections` (Gründe in
`docs/betrieb.md`). Nicht geprüft: Windows und macOS. Bei einem gestaffelten Update wird eine neue Version, die die Daten verweigert, wie bisher zurückgerollt; die Meldung zeigt erst die vorige Version.

**Suchzug „Bereich und Tag neu besetzt“ berichtigt, Nachtbedarf neu gemessen.** Der Suchzug behandelte ein Fenster ohne Höchstbesetzung anders als eines mit Höchst gleich Mindest, obwohl die Bewertung beide gleich
zählt (`upper()`); er liest jetzt wie die Bewertung. Die mitgelieferten Beispielmonate haben keine Bereiche, in denen sich dadurch Pläne ändern würden. Neu gemessen (sechs Fälle mit je drei Startwerten und einer mit einem,
eine Million Züge, 0 harte Verstöße): Sinkt der Bedarf in der Nacht, läuft der Suchzug jetzt in beiden Schreibweisen; in allen neun Paaren ohne Lücken sind Lücken und Überbesetzung dann gleich, die Aussage
„Überbesetzung deutlich geringer“ aus 0.81.0 gilt dort also nicht. Der weiche Wert der genauen Form ist dort im Mittel 1 bis 7 % schlechter, klar über der Streuung nur in einem von vier Fällen; reichen die
Personen nicht, ist der Unterschied bei den Lücken nicht entscheidbar. Steigt der Bedarf in der Nacht, ist die genaue Form in allen sechs Paaren besser (8 statt 40 bis 48 und 28 statt 108 bis 124 Stunden über
der Höchstbesetzung); dort hat die alte Form aber kein Fenster mit Spielraum, der Suchzug läuft in ihr weiterhin nicht, und der Vorteil ist vermutlich ihm zuzuschreiben. Die genaue Form bleibt (in der vollen
Ordnung ist sie in 18 von 18 Paaren mit Unterschied besser). Offen: warum die Pläne von `usage-history` in beiden Formen gleich sind; nicht mit ausgeschaltetem Suchzug gemessen.

**Weiteres.** Der Name einer Sicherung trägt die Weltzeit mit Z (`Dispofold-Sicherung-2027-01-31-1645Z.dfsicherung`); alte Namen werden beim Aufräumen weiter erkannt. Das Vergleichswerkzeug der Import-Erweiterung
nennt bei fehlenden Feldern die Seiten nicht mehr vertauscht. Die Bilder von Sicherung tragen den neuen Namen. Nicht geprüft: die Datumsangabe der Bilder hängt von der Uhr des Laufs ab.

## 0.82.0 (2027-01-01)

Nur Belege und Fehler, kein neues Merkmal. Das Datenformat ist eingefroren: Datensatz 2 bis 4, Sicherung 1 bis 3, Korrekturdatei 2.

**Rückschritt-Schutz.** Das Programm prüft beim Start (nur lesend, ohne Datenbankänderung), ob die gespeicherten Stammdaten oder die
Baseline der letzten Übernahme eine höhere Version tragen, als es kennt, und startet dann **nicht**: `startup.dataNewer` nennt die gefundene
und die bekannten Versionen und was zu tun ist (neuere Version starten oder eine Sicherung dieser Version zurückspielen). Versionen 2 bis 4 und
eine leere Datenbank starten wie bisher; Flyway wies schon eine Datenbank mit unbekannter späterer Migration ab, dies deckt den Fall ab, dass nur das
Datenformat neuer ist. Gesehen: echter Start des Server-Pakets gegen PostgreSQL 17 mit Version 5 in Stammdaten und, getrennt, in der Baseline: Ende mit der
Meldung, gespeicherter Stand unverändert. Schutz gilt ab 0.82.0; ältere Versionen (auch 0.80.0 und 0.81.0) bleiben ungeschützt, die Betriebsdoku sagt
es und nennt die Wiederherstellung. Nicht geprüft: der Start des Desktop-Pakets mit der Ablehnung (auf H2 nur der Aufruf im Test), andere gespeicherte
Versionen (Plan, Regelgewichte, Einstellungen der Erweiterung); ein beschädigtes, nicht lesbares Dokument startet wie bisher.

**Der weiche Wert bei genauem Nachtbedarf (aus 0.81.0) ist geklärt: nicht entscheidbar, die Umstellung bleibt, die Begründung aus 0.81.0 gilt nur eingeschränkt.**
Derselbe Plan bekommt in beiden Schreibweisen denselben Wert, ein Maßstabseffekt ist es also nicht. Bei der Bewertung nach harten, mittleren und weichen Anteilen
ist der Plan aus der genauen Form in allen 18 Paaren mit Nachtänderung besser. Ursache des schlechteren weichen Werts: Der Suchzug, der Überbesetzung abbaut (nur in
Bereichen, in denen ein Fenster mit Höchst gleich Mindest neben einem mit Spielraum steht), läuft in den Beispielmonaten nur mit der genauen Form, weil dort die meisten Regeln
keine Höchstbesetzung haben; er baut Überbesetzung ab und nimmt dafür ungünstigere Dienstblöcke, einzelne freie Tage und ungewohnte Dienstlängen in Kauf. Schreibt man an
jedes Fenster eine Höchstbesetzung, läuft er in beiden Formen: Die Überbesetzung ist dann praktisch gleich, der weiche Wert im Mittel 1 bis 5 % schlechter (nicht gesichert). **Damit
ist die Aussage aus 0.81.0 „Überbesetzung deutlich geringer“ im Wesentlichen diesem Suchzug zuzuschreiben, nicht der Form.** Wo die alte Form ein Minimum anhob: bei gleicher
Bewertung zwischen 7 % besser und 8 % schlechter, ohne Kontrolle. Offen: warum die Pläne von `usage-history` in beiden Formen gleich sind; echte Exporte. Hinweis: Eine Regel
ohne Höchstbesetzung wird von diesem Suchzug anders behandelt als eine mit Höchst gleich Mindest, obwohl beide gleich bewertet werden (nicht geändert).

**Prüfen.** Ein Fenster am Folgetag, das genau so viele Stunden nach Mitternacht endet, wie ein Dienst höchstens dauert (Standard 12:00), gilt jetzt als zu spät, wie es
der Server zählt (der späteste Beginn ist 23:59). „Plan nach Funktion“ und die Lückenzeile des Dienstplans zeigen die Lücke am Ersten des Folgemonats beim Monatsletzten mit
ihrem Datum (sie gehört zum laufenden Monat), der Link öffnet den richtigen Tag.

**Oberfläche gegen das echte Backend.** Ruhende Schicht und Fenster am Folgetag wurden von Anfang bis Ende am Docker-Build durchgespielt (`check-e2e-resting-nextday`, 39 Prüfungen, 3 von 3
Läufen): Fenster anlegen, vom Server ablehnen lassen, speichern, Monat planen, Schicht ruhen lassen und wecken, Monat abschließen, Schicht löschen und „Stattdessen ruhen lassen“,
Sicherung und Wiederherstellung, Datensatz-Export Version 4. Kein Fehler im Backend oder in der Oberfläche gefunden. Der Entwicklungsserver lehnt jetzt Fenster, Bereiche und
Schichtzustände ab wie der Server. Nicht in der CI (der Job ohne Browser); nicht mit dem Desktop-Programm. Kleinigkeit: Der Dateiname der Sicherung trägt die Serverzeit (im
Container UTC), die Seite zeigt die Ortszeit.

**Anleitung.** Der Bildlauf `PHASE=desktop` brach bei den Sicherungsbildern ab (die Seite zählt eine Sicherung erst nach dem Ereignis des Programmfensters); behoben.
Alle Bilder der Anleitung sind neu vom Docker-Build (23 geändert, darunter `beispiel-bedarf*.png` und `stammdaten-schicht.png` mit Häkchen und Knopf), außer den Fensterbildern `fenster*.png`.

**Weiteres.** Alle Beispieldatensätze werden gegen `dataset.schema.json` geprüft (neuer Test; `resting-shift.synthetic.json` hatte `weekday` nicht). Der Selbsttest des AUR-Pakets prüft die
Ausgabe (`packageManager`). Das Vergleichswerkzeug der Import-Erweiterung nennt Folgetagsregeln der Korrekturdatei als Grund für Unterschiede (ein Fehler dort, vertauschte Seiten bei fehlenden Feldern, bleibt).
Aus 0.81.0: „Bekannt“ (Grenze der Warnung) und „Nicht geschützt“ (Rückschritt) sind oben erledigt bzw. beschrieben.

## 0.81.0 (2026-12-31)

**Ein Bedarfsfenster kann am Folgetag liegen (#115).** Neues, optionales Feld `nextDay` an einer Bedarfsregel (Standard aus, in
Dateien nur geschrieben, wenn es gesetzt ist): Die Regel gehört zum Tagestyp oder Datum ihres **Starttags**, ihr Fenster liegt aber am
Kalendertag danach. So steht „eine Person bis 05:00, danach höchstens eine“ genau da, ohne dass die Höchstbesetzung am Abend um die
Nachtreste aufgebläht wird. Der Solver rechnet das Fenster mit 24 Stunden Versatz, sonst ändert sich an der Planung nichts; das Fenster
des letzten Tags eines Monats liegt auf dem 1. des Folgemonats und zählt zum Monat des Starttags. In Stammdaten gibt es dafür das Häkchen
„Am Folgetag“ und das Zeichen „Folgetag“ in der Tabelle; bei gesetztem Häkchen muss „Von“ vor „Bis“ liegen. **Wo es kippt** (getestet und in
der Anleitung): Ist der Starttag ein Feiertag und der Bereich hat Regeln für Feiertage, entfallen die Wochentagsregeln samt ihren
Folgetagsfenstern, Feiertage brauchen dann eigene; eine Datumsregel ersetzt alle Regeln ihres Starttags (die Anleitung sagte bisher
„Ein Datum ersetzt den ganzen Tag“ und ist richtiggestellt: das Fenster vom Vortag bleibt); ein Fenster, das später endet als der längste
Dienst nach Mitternacht reicht, kann am Monatsletzten nicht gedeckt werden (Warnung). Prüfen meldet das, mit `nextDayLate`,
`nextDayReplacesDay` und einem Hinweis für Feiertage, die nur Folgetagsbedarf hätten. Überlappende Fenster zählen wie bisher zusammen.
Bekannt: Die Warnung „zu spät“ greift erst bei einem Ende **nach** dem längsten Dienst, nicht genau bei ihm (ein Fenster bis genau zur
längsten Dienstlänge ist am Monatsletzten um eine Minute nicht deckbar).

**Datenformat: nur additiv, ältere Versionen lehnen sauber ab.** Dateien ohne `nextDay` bleiben **byte-gleich** (Export, gespeicherter
Stand, Fingerabdruck; `UnchangedFilesTest` gegen die Summen von 0.79.0, 12 Beispieldateien). Ein Datensatz mit `nextDay` hat Version **4**
(nur ruhende Schicht: 3; sonst 2), eine Sicherung dann Manifest-Version **3** (2, 1); gelesen werden 2 bis 4 und 1 bis 3. Gemessen mit
0.80.0: Version 4 wird mit `import.version` abgelehnt, ein Manifest 3 mit `backup.newer`. **Version 3 wäre nicht gegangen:** 0.80.0 liest sie
und ließe `nextDay` still fallen; deshalb eine eigene 4. Die Korrekturdatei bleibt Version 2: Ein älteres Programm überspringt den
Bereich laut mit „Regel mit unbekanntem Schlüssel“, statt ihn falsch zu übernehmen. **Nicht geschützt:** 0.80.0 auf einer Datenbank zu
starten, die schon einen Datensatz der Version 4 speichert, nimmt Änderungen der Stammdaten ungeprüft an und verliert `nextDay` (es
gibt keine Datenbankmigration, die das sperrt); die Betriebsdoku verbietet einen Rückschritt und verlangt die Sicherung. Mit dieser
Version ist das Datenformat für 1.0 vorgesehen: Datensatz 2, 3, 4; Sicherung 1, 2, 3; Korrekturdatei 2.

**Die Import-Erweiterung schreibt den Bedarf nach Mitternacht jetzt genau.** Abschnitte der Nachtprofile ab 24:00 stehen als Fenster am
Folgetag, genau zu den Stunden der Historie (bisher ineinander liegende Fenster mit angehobener Höchstbesetzung); die Kommandozeile
bleibt wie sie war. Bei der ersten Übernahme nach dem Update
nennen Vorschau und Vergleich deshalb Bereiche, deren Nachtbesetzung sich nach Mitternacht ändert, einmal mit geändertem Bedarf, auch wenn die Quelldaten
gleich geblieben sind; bei der nächsten Übernahme unveränderter Daten gibt es keinen Unterschied mehr. Bereiche mit von Hand geändertem Bedarf behalten ihre
bisherigen Fenster; durch die Umstellung entsteht dort kein Konflikt, und die neuen Fenster bekommen sie erst, wenn ihr Bedarf ausdrücklich neu aus der Quelle
übernommen wird. Der Vergleich unterscheidet ein Fenster am Folgetag von einem gleichlautenden am selben Tag. Gemessen (synthetische Daten, ein Monat, drei
Seeds, eine Million Züge, 0 harte Verstöße in allen Läufen): Lücken gleich oder geringer (bei zu wenig Personal 32/38/31 auf 30/24/26), Überbesetzung deutlich
geringer (etwa 44 auf 8 Stunden, 200 auf 68 Stunden), Laufzeit zwischen 9 % kürzer und 14 % länger; **der weiche Wert ist in diesen Läufen um 5 bis 35 % schlechter**,
weil er andere Dinge bewertet als Lücken und Überbesetzung (Ursache nicht untersucht). Nicht gemessen: ein Profil, bei dem die alte Form ein Minimum anhob; echte Exporte.

**Belege zu 0.80.0 nachgereicht.** Die Ruhend-Logik und die Sicherungs-Abfrage laufen im CI auf PostgreSQL 17 (1228 Tests, 0 Fehler). Die Dateien eines
abgeschlossenen Monats mit ruhender Schicht sind in XLSX, CSV und JSON gleich denen ohne Ruhen (neue Prüfung, Entwurf und wieder geöffneter Monat ebenso;
PDF aus dem Druck nach Person und nach Funktion: Text gleich, nur vom Entwicklungsserver). Berichtigung: Es gibt keinen ICS-Export und keine Kalender-Zuflüsse;
die Zeile „XLSX/PDF/ICS nicht geprüft“ in 0.80.0 nannte ihn zu Unrecht. Neue Bilder in der Anleitung (ruhende Schicht, Bedarf am Folgetag, vom Entwicklungsserver).

## 0.80.0 (2026-12-31)

**Eine Schicht kann ruhen (#43).** Neues, optionales Feld `resting` an der Schicht (Standard aus, in Dateien nur geschrieben, wenn
es gesetzt ist). In **abgeschlossenen** Monaten bleibt eine ruhende Schicht auswertbar und exportierbar: Auswertung, Treffer,
Besetzung, Zählungen, CSV und JSON sind dieselben wie ohne Ruhen (Test: gleiche Zahlen). In **offenen** Monaten wird sie nicht
geplant: nicht vom Solver (kalt, warm, Lücken füllen, seltene Schichten), nicht in den Lückenvorschlägen, nicht von Hand (Zelle,
Tauschen, Rückgängig, Plan-Import), und neue Wünsche und Vorgaben auf ihr werden abgelehnt (beim Datensatz-Import weggelassen und
als Warnung genannt). Enthält ein offener Monat schon Dienste der Schicht, **bleiben sie stehen** (auch ohne Fixierung, beim
Weiterplanen und beim Lückenfüllen), die Plan-Seite nennt sie in einem Hinweis, und sie werden nicht neu vergeben; nur „Ganz neu
planen“ behält allein Fixiertes und Vorgegebenes. In Stammdaten gibt es die Kennzeichnung „ruht“, den Filter „ruhende Schichten
zeigen“ und das Ruhenlassen und Wiederaktivieren je mit Rückfrage; „Schicht entfernen“ in einem abgeschlossenen Monat bietet
„Stattdessen ruhen lassen“ an. **Import:** Fehlt eine Schicht in den eingelesenen Daten und braucht sie ein abgeschlossener Monat
(Plan oder Eingaben), wird sie auf ruhend gesetzt statt gelöscht (samt Bereich und Einschränkungen), sonst wie bisher gelöscht; liefert
die Quelle eine ruhende Schicht wieder, ruht sie **weiter** (Warnung `import.restingReturned`) bis jemand sie weckt. Gesehen:
Backend-Tests (1228 Läufe auf H2, 0 Fehler; rot vor der Umsetzung 17 von 21), Browser-Prüfung mit Dev-Server (`check-resting`, 41
Prüfungen), 10 von 10 Läufen. Die Review fand und der Test belegte: ein Import konnte neue Verstöße auf einen abgeschlossenen Monat
legen (behoben), „Mit der letzten Übernahme vergleichen“ meldete behaltene Schichten als Unterschied (behoben), Nachtanteil und
Fairness zählten ruhende Nachtschichten mit (behoben). Nicht geprüft: PostgreSQL, XLSX/PDF/ICS mit ruhender Schicht, Rückgängig
nach einem Neustart des Servers (lehnt ein ehrliches Rückgängig ab, weil sich der Server den Grund nur im Speicher merkt).

**Datenformat: nur additiv, ältere Versionen lehnen sauber ab.** Dateien ohne ruhende Schicht bleiben **byte-gleich** (geprüft für
Export, gespeicherten Stand und Fingerabdruck an allen 12 Beispieldateien gegen Summen von 0.79.0). Ein Datensatz mit einer ruhenden
Schicht hat Version 3 (sonst 2; gelesen werden 2 und 3), eine Sicherung dann Manifest-Version 2 (sonst 1). Gemessen mit 0.79.0:
Version 3 wird mit `import.version` abgelehnt, eine Sicherung mit `backup.newer` („bitte zuerst aktualisieren“) vor der
Passwortfrage. Davor galt: ein unbekanntes Feld wird still ignoriert (so auch `resting`, die Schicht bliebe planbar) und eine
Sicherung wurde ohne Prüfung der Datensatzversion wiederhergestellt; deshalb die Versionsanhebung nur bei Bedarf. Nicht geschützt:
ein Rückschritt auf 0.79.0 auf derselben Datenbank (die Betriebsdoku verbietet das, die Desktop-Ausgabe verweigert es).

**Nebenbei.** PostgreSQL-Verbindungen im Profil `prod` mit `tcpKeepAlive` (das Betriebssystem bemerkt eine verschwundene Datenbank;
eine hängende nicht, und laufende Abfragen haben weiter keine Grenze; Betriebsdoku sagt das). Die Import-Erweiterung und
ihr Vergleich akzeptieren Datensätze der Version 3.

## 0.79.0 (2026-12-31)

**Aufrufe, die ewig warten konnten, haben jetzt eine Grenze.** Im 0.78.0 war ein Hilfsaufruf der Tests aufgefallen (HTTP-Aufruf
ohne Zeitgrenze, Fehler zu einem Ersatzwert verschluckt). Die Durchsicht aller ausgehenden Aufrufe des Programms fand dieselbe Falle
viermal: (1) Die Update-Prüfung und der Download im Programm hingen ohne Ende, wenn die Quelle auf eine andere Adresse
weiterleitete und von dort nichts kam (das Zeitlimit des JDK gilt nicht für die Weiterleitung; im Versuch wartete eine Prüfung mit 2 s
Limit nach 20 s noch); die Grenze gilt jetzt bis zum Beginn der endgültigen Antwort. (2) Der Serverstart hing ohne Ende, wenn die
Datenbank die Verbindung annahm und dann schwieg: im Profil `prod` endet die Anmeldung nach 15 Sekunden (`?loginTimeout=N` in `DB_URL`
ändert das; in Compose startet `restart: unless-stopped` das Backend neu). (3) „Ordner wählen“ im Fenster machte aus einer
abgerissenen Antwort des Backends ein „200 mit leerem Inhalt“, jetzt 502 `desktop.requestLost`. (4) In der Import-Erweiterung wartete
die 3-Sekunden-Grenze für „letzter Lauf aktuell?“ auf eine Sperre. Jeder Fund war erst rot (Stub-Server, der nicht antwortet),
dann grün. Der Rest ist durchgesehen und in Ordnung (Release-Prüfung 15 s gesamt, Identitätsprüfung des Fensters 15 s, Healthchecks
5 s). Offen: laufende PostgreSQL-Abfragen haben weiter keine Grenze (ein Socket-Limit würde lange Abfragen beim Wiederherstellen
abbrechen können); eine stumme Netzfreigabe hält die eine Anfrage, die ihren Ordner liest.

**Weitere Fälle, in denen Eingaben verloren gingen.** „Person entfernen“ mit Konfliktantwort des Servers lässt die eigenen Eingaben im
Formular (auf der Version, auf der sie getippt wurden, ein späteres Speichern fragt wie gewohnt nach dem Konflikt; ein Hinweis nennt
„Abbrechen“ als Weg zur neuen Fassung); „Für die Auswahl setzen“ mit Konflikt behält Haken, Längen und Suche, und ein Doppelklick
sendet nicht mehr zweimal. Eine Frage („… entfernen?“) gehört zu ihrer Seite: wird die Seite verlassen, fragt sie nicht mehr und
löscht nichts; eine späte Antwort ändert weder die Adresse (auch nicht, während das Verlassen erfragt wird) noch springt sie zur
Liste. Gesehen: im Browser mit Playwright (jeder Fall erst rot, dann grün; 201 Prüfungen der Personenseiten), die 409-Antworten dort
simuliert. Weiter ohne Frage: das Einspielen eines Updates aus der Meldung, wenn man währenddessen woanders tippt, und eine Frage der
Erweiterung zur Übernahme (`take-over.js`), die über der nächsten Seite stehen kann.

**Windows: Abmelden und Herunterfahren (#132) wird nicht gemacht.** Windows erwartet die Antwort auf `WM_QUERYENDSESSION` sofort; die
Frage an den Benutzer müsste das Herunterfahren aufhalten, was Microsoft nicht empfiehlt, und die Fensterbibliothek bietet es nicht
an. Die Betriebsdoku sagt, dass das Programm dabei ohne Frage endet und warum. Nicht unter Windows gesehen, aus den Quellen und der
Dokumentation von Microsoft.

## 0.78.0 (2026-12-30)

**Weitere Fälle, in denen Eingaben nicht mehr still verloren gehen.** Es fragt jetzt auch: ein zweites Stammdaten-Formular öffnen
(Bearbeiten, Neu, Vorrang) oder „Entfernen“ in einer anderen Zeile, solange ein Formular ungespeicherte Eingaben hat; abgehakte
Personen und Längen in der Personenliste beim Verlassen der Seite und beim Schließen des Fensters. „Zurück“ während der
Konfliktfrage („jemand anderes hat geändert“) verwirft die eigenen Werte nicht mehr, solange man das Verlassen nicht bestätigt hat;
kann die neuere Fassung nach einem Konflikt nicht gelesen werden, bleibt das Formular mit den eigenen Werten. Kleinigkeiten: das
Zurücksetzen der Wiederholungsmarke geschieht auch bei einem Fehler, und die späte Antwort auf das Speichern einer neuen Person
ändert die Adresse einer inzwischen verlassenen Seite nicht mehr. Gesehen: im Browser mit Playwright (jede Lücke erst rot, dann
grün; 177 Prüfungen der Personenseiten). Weiter ohne Frage: das Entfernen einer Person und das Setzen von Längen, wenn der Server
einen Konflikt meldet (die Seite wird neu geladen), und „Entfernen“, wenn die Frage nach ungespeicherten Änderungen mit Zurück
beantwortet wird (die Entfernen-Frage erscheint dann über der neuen Seite, sie nennt aber, was entfernt wird).

**macOS: das Menü ist deutsch.** „Dispofold beenden“, „Ausblenden“ und so weiter statt der englischen Standardtexte; die Einträge
bleiben die vorgegebenen (Beenden ist `terminate:` mit Cmd+Q, Kopieren und Einfügen die nativen), nichts wird nach Position
ersetzt (`desktop-shell/src/mac_menu.rs`). Gesehen: Übersetzung und Selbsttest auf einem macOS-Läufer (Schritt „quit request“).
Nicht geprüft: das Menü auf einem Mac (ob macOS einzelne Einträge selbst englisch ergänzt). Das Menü gehört zum Fenster, also zum
Installer.

**Der selten rote Backend-Lauf (PinVersionTest, 409 beim Planen).** Ursache war ein Fehler im Hilfsaufruf der Tests, kein Fehler
des Programms: der Hilfsaufruf, der die Version des Plans holt, nutzte den JDK-HTTP-Client mit seiner Umschaltung auf HTTP/2; eine
Antwort, die währenddessen eintraf, ging verloren, der Aufruf wartete 30 Minuten bis zum Ende der Verbindung, und ein verschluckter
Fehler machte daraus `If-Match: none`, also 409 `plan.changed`. Belegt im CI-Log (Stacktrace im Hilfsaufruf, 1800 s, `If-Match=none`)
und mit Nachstellen (7 von 40.000 verlorenen Antworten mit HTTP/2 bei einem geplanten Monat, 0 von 80.000 mit HTTP/1.1). Der
Hilfsaufruf nutzt HTTP/1.1, wartet höchstens 60 Sekunden auf den Beginn der Antwort und scheitert mit der Ursache; derselbe Fehler
im Hilfsaufruf der Import-Erweiterung ist ebenso behoben. Nicht bewiesen: wo im JDK die Antwort verloren geht; den CI-Fall selbst
belegt kein Mitschnitt.

**Safari-Versionen geprüft.** Die Angaben des Repositorys (Lookbehind 16.4, `color-mix()` 16.2, `@container` 16.0, `<dialog>` und
`:has()` 15.4) stimmen mit MDN und den Release Notes von Apple überein; macOS 12.3 liefert Safari 15.4. Die Betriebsdoku sagt,
welche Safari-Version zu welcher macOS-Version gehört und was über die Web-Ansicht des Programms bekannt ist und was nicht.

## 0.77.0 (2026-12-30)

**Formulare einer Person und der Stammdaten fragen nach.** Beim Verlassen der Seite (Menü, Zurück, anderer Monat) und beim
Schließen des Programmfensters fragt die Seite jetzt auch dann, wenn im Formular einer Person oder der Stammdaten (Bereiche,
Dienste, Bedarf, Vorrang) etwas eingetippt, aber nicht gespeichert ist. Ein frisch geöffnetes oder gespeichertes Formular und
ein Wert, der wieder dem gespeicherten gleicht, fragen nicht. Auch der Schalter „Aus dem Quellsystem nicht mehr übernehmen“ fragt
zuerst, weil die Seite danach neu geladen wird. Eine Seite, die spät lädt, kann die Frage der inzwischen geöffneten Seite nicht
mehr entfernen. Gesehen: im Browser mit Playwright (Person: Zurück, anderes Menü, anderer Monat, Fenster schließen; Stammdaten:
dasselbe, dazu ein Konflikt mit einem anderen Bearbeiter). Weiter ohne Frage: ein zweites Stammdaten-Formular öffnen, „Entfernen“
in einer anderen Zeile, abgehakte Personen und Längen in der Personenliste.

**macOS: Cmd+Q und Beenden im Dock fragen.** Beide gingen am Fenster vorbei: macOS schickt `terminate:`, und das Fenster-Framework
beendete das Programm sofort. Jetzt fängt eine Methode `applicationShouldTerminate:` das ab und nimmt denselben Weg wie das
Schließen des Fensters (Frage, 5 Sekunden Rückfall). Abmelden, Neustart und Herunterfahren werden nie aufgehalten: bei jedem
Grund im Ereignis (auch einem unbekannten) endet das Programm sofort. Die Ersetzung des Menüpunkts nach Position entfällt; das
Menü ist wieder das Standardmenü (der Punkt „Quit“ ist englisch). Unter Windows endet das Programm beim Abmelden oder
Herunterfahren weiter ohne Frage. Gesehen: Selbsttest auf einem macOS-Läufer in der CI (Schritt „quit request“ schickt das echte
`terminate:`: fragt, Abbrechen lässt das Programm offen). Nicht geprüft: Beenden im Dock und Abmelden von Hand auf einem Mac.

**Selbsttest: Beenden und Tastatur.** Neuer Pflichtschritt „quit request“ (unter macOS das echte `terminate:`, sonst derselbe
Weg ohne Betriebssystem) und „keyboard in the question“: der Fokus steht auf OK, die Reihenfolge OK, Abbrechen, eine gehaltene
Taste zählt nicht, ein Schließen zählt als Abbrechen. Echte Tasten (Tab, Enter, Esc) lassen sich im Skript nicht auslösen; mit
`xdotool` im echten Fenster unter Linux gesehen: Esc schließt die Frage, Tab dann Enter bricht ab, Enter auf OK beendet mit Code 0
(kein CI-Schritt). Auf Windows und macOS nicht geprüft.

**Fenster: Dateien ablegen und Zoomen (#133, #134).** Eine Datei, die auf ein Datei-Feld gezogen wird, wird genommen (Linux:
echter Zug gesehen; woanders abgelegt bleibt die Seite, die Navigation ist gesperrt). Strg mit Plus, Minus, 0 und dem Mausrad
ändern die Größe der Seite (Linux gesehen; Windows hat das selbst); nach dem Neuladen der Seite beginnt sie wieder bei 100 %. Dafür
eine zweite Berechtigung, `core:webview:allow-set-webview-zoom` für macOS und Linux, Fenster `main`, sonst nichts (ein Test hält den
Inhalt der Dateien fest). Unter Windows und macOS sind beide Punkte nicht geprüft.

**Zeitleiste in älteren Browsern (macOS 12.3 bis 13).** Gelesen aus den Quellen, nicht auf einem Mac gesehen: Die Zeitleiste
brauchte `color-mix()` (Safari 16.2) und einen regulären Ausdruck mit Lookbehind (Safari 16.4); Letzteres ist ein Syntaxfehler, die
Zeitachse konnte dort gar nicht laden. Der Bau ersetzt den Ausdruck durch einen gleichwertigen (an über 100.000 Texten verglichen) und
bricht ab, wenn ein weiteres Lookbehind auftaucht; für `color-mix()` stehen Ersatzfarben in `app.css` (Kontrast mindestens 6,6, hell
und dunkel, Tag und Woche, in Chromium mit unbekanntem `color-mix` geprüft). Ein Test verlangt für neue Verwendungen einen Rückfall.

**Weg von Daten einer älteren Version, mit dem veröffentlichten Release.** Die Schritte der CI auf Windows und macOS nehmen das
veröffentlichte Release als ältere Seite (ab 0.76.0). Gesehen: der erste Lauf mit dem veröffentlichten 0.76.0 war auf Windows und
macOS grün (Kopie vor dem Update, Daten der älteren Version, Plan unverändert).

## 0.76.0 (2026-12-30)

**Fenster schließen fragt nach (Fehler).** Das Schließen des Programmfensters (X, Alt+F4, unter macOS Cmd+Q) beendete das
Programm, ohne die Seite zu fragen: ungespeicherte Eingaben auf den Seiten Regeln, Eingaben und Bereiche aller Personen und eine
laufende Sicherung gingen verloren. Jetzt fragt die Seite wie beim Verlassen einer Seite; meldet sie sich 5 Sekunden lang nicht,
schließt das Fenster wie bisher, damit es sich nie unschließbar macht. Das Fenster gehört zum Installer: ein Update aus dem
Programm ersetzt es nicht. Ohne Frage endet das Programm weiter beim Beenden über das Dock (macOS) und beim Abmelden oder
Herunterfahren; die Formulare für Personen und Stammdaten haben keine Prüfung auf ungespeicherte Eingaben (älter als diese Version).
Gesehen: im echten Fenster unter Linux und im Selbsttest auf Windows und macOS (Schritt „window close“). Nicht geprüft: Cmd+Q
und das Dock unter macOS (der Selbsttest schließt das Fenster unmittelbar), die Tastatur im Dialog.

**Weitere Funde im Fenster.** Eine Datei, die nicht gespeichert werden konnte, ist ein Fehler, und eine Sicherung gilt erst als
erstellt, wenn die Datei da ist. Der Link zum Quellcode, der im Fenster nichts tat, ist die Adresse zum Kopieren. Unter macOS
ist das Drucken aus dem Fenster erlaubt (eine Berechtigung, nur dafür; nicht auf einem Mac gedruckt). Ein Selbsttest-Schritt
„native functions“ prüft, dass `confirm`, `alert`, `prompt`, `print` und `open` die eingebauten oder bekannte Ersetzungen sind.
Das macOS-Paket verlangt jetzt macOS 12.3 (die Seiten brauchen `<dialog>` und Funktionen aus Safari 15.4); davor ließ es sich nicht
starten. Offen: Dateien auf ein Datei-Feld ziehen und Zoomen mit Strg+Plus gehen im Fenster nicht.

**Demodaten (Stundenkonten).** Der Bedarf der eingebauten Demodaten passt zur Arbeitszeit: nach dem Planen und Abschließen des
Jänners stehen die Konten im Mittel bei −6,9 Stunden statt −22,1, höchstens eine Person weiter als 20 Stunden von 0 (vorher 91).
Der Plan hat keine Lücken und keine harten Verstöße, bei Seed 1 und 250.000 Zügen. Die Ursache lag in den Daten, nicht im
Solver oder in der Kontenrechnung (Konto vor + geplant + angerechnet − Soll = Konto nach, Fehler 0). Die vorbereitete
Vollsicherung hat Oktober bis Dezember abgeschlossen (Mittel +5, +2, −4 Stunden). Die Zahlen und Bilder der Anleitung
(Rundgang, Beispiel) sind nachgezogen, `AreaPriorityPlanTest` hat den neuen aufgezeichneten Plan.

**Selbsttests: Weg von Daten einer älteren Version (Windows, macOS).** Mit `DISPOFOLD_SELFTEST_PASSWORD` (nur mit
`--selftest`, ein normaler Start ignoriert sie, mit Test) legt ein Lauf Daten an; `DISPOFOLD_SELFTEST_OPEN_EXISTING` öffnet sie
mit dem neuen Build, prüft den Plan, die Kopie vor dem Update und dass die Update-Frage nicht noch einmal kommt, und plant,
sichert und stellt wieder her. Gesehen: auf Windows und macOS in der CI mit dem Build selbst als älterer Seite; ab dem
veröffentlichten 0.76.0 nimmt der Schritt das Release als ältere Seite. Das Zeitlimit „Fenster startet die Seite nicht“ ist 6
Minuten ab dem geprüften Hintergrunddienst.

**Datenordner ohne Sperren, echt geprüft.** Ein FUSE-Dateisystem ohne Sperren (`backend/src/test/desktop/no-lock.py`, ohne
Root-Rechte) zeigt den echten Start: Meldung `desktop.lock.unsupported`, Beenden mit Code 2. Gesehen unter Linux; der Schritt
läuft in der CI (`desktop-linux`). Der Demo-Test der Sicherung läuft auch auf PostgreSQL (lokal 67 s).

**Release-Kette gegen Ausfälle fremder Server.** Maven (Central meldet 429) wird in der CI, in den Paketen und im Image-Bau nach
Pausen von bis zu 8 Minuten wiederholt, nie nach dem Beginn der Tests; das Spiegeln des Flatpak-Repositorys geht nach einem 503
weiter; Anfragen an GitHub gehen nach einem Fehler wieder; `docs/release.md` hat die Tabelle der Abrufe und sagt, dass ein
gescheiterter Probelauf neu gestartet wird. Der Kommentar zu `--allow-published` stimmt jetzt. Gesehen: nur die Skripte in
Tests und im Ersatzlauf, in der CI des Tag-Laufs erst mit diesem Release. #85: die Prüfung der Edition steht in allen
Paket-Selbsttests (AUR, e2e des deb neu).

## 0.75.1 (2026-12-30)

**Fehler: Im Fenster des Desktop-Programms fragte keine Rückfrage nach, und jede galt als Ja.** Das Fenster lädt seit seinem
ersten Stand (0.1.0) ein Dialog-Plugin, dessen Startskript `confirm()` durch eine asynchrone Funktion ersetzt. Sie liefert
ein Versprechen, also immer „wahr“, und zeigt nichts an; dem Fenster fehlt zudem die Berechtigung für den Dialog. Betroffen
waren alle Rückfragen der Oberfläche, die im Fenster liefen, zum Beispiel: Beenden, Monat wieder öffnen, Person entfernen,
Verlassen mit ungespeicherten Änderungen, Import über vorhandene Daten, Wechsel einer Erweiterung. Im Browser (Server-Betrieb,
Browser-Modus) war nichts davon betroffen. Die Rückfragen sind jetzt ein Dialog der Seite mit OK und Abbrechen (Esc und
„Zurück“ gelten als Abbrechen); ein Test verbietet `confirm`, `alert` und `prompt` im Kern und in der Erweiterung, und der
Selbsttest hat den Pflichtschritt „question“: Beenden muss fragen, Abbrechen lässt das Programm offen.
Gesehen: im echten Fenster unter Linux (vorher gab `confirm()` ein Versprechen zurück und Beenden beendete sofort; mit dem Fix
fragt die Seite, Abbrechen ließ den Monat geschlossen, OK öffnete ihn), und der neue Selbsttest-Schritt in der CI auf Linux,
macOS und Windows. Nicht geprüft: die Tastatur und der Fokus im Dialog in WebView2 und WKWebView, und auf älteren macOS-Versionen
(`<dialog>` braucht dort WebKit 15.4).

## 0.75.0 (2026-12-30)

**Selbsttest der Pakete.** Der rpm läuft jetzt in einem sauberen Fedora-Container (x86_64 und arm64): installiert mit dnf,
Fenster, Demodaten, Plan, Sicherung, Wiederherstellen in einen frischen Datenordner, wieder entfernt. Der amd64-deb macht
denselben zweiten Lauf. Unter Windows läuft der zweite Lauf jetzt auch: das Fenster legt die Sicherung selbst ab, statt sie
über den zweiten automatischen Download zu holen, den WebView2 nicht zulässt. Jeder Fehler im Paket-Selbsttest druckt das
Ende des Programmprotokolls, auch ohne Ergebnisdatei. Ein Fenster, das die Seite nie startet, endet nach 3 Minuten ab dem
geprüften Hintergrunddienst mit einer Diagnose (statt nach 20). Gesehen: x86_64-rpm, arm64-rpm, amd64-deb und der
Windows-Lauf in der CI mit gleichem Plan nach dem Wiederherstellen. Nicht geprüft: der Weg von 0.71.0 auf die neue
Datenbank an den Windows- und macOS-Paketen (die Selbsttests älterer Versionen nehmen ein zufälliges Passwort und haben
keinen Browser-Modus; auf Linux läuft die Prüfung weiter).

**Snap im lokalen Test.** Das leere Fenster nach „backend verified“ auf einem Rechner ohne Anzeige für das Desktop-Portal ist
geklärt: `xdg-desktop-portal-gtk` startet ohne Anzeige, jede Anfrage an das Portal läuft in eine Zeitüberschreitung. Mit
`GIO_USE_NETWORK_MONITOR=base GTK_USE_PORTAL=0` besteht derselbe Snap den Selbsttest vollständig; es liegt an der Umgebung,
nicht am Paket. Der Selbsttest nennt diese Ursache jetzt in seiner Meldung.

**Datenordner auf einem Dateisystem ohne Sperren.** Der Start sagt jetzt klar, dass das Dateisystem keine Sperren setzen
kann (`desktop.lock.unsupported`, Beenden mit Code 2), statt eines allgemeinen Fehlers; die Ursache steht im Protokoll.
Gesehen: Test mit einem Ersatz für das Sperren, kein echtes Dateisystem ohne Sperrunterstützung.

**Abgeschlossene Vormonate (#20).** Die vorbereitete Vollsicherung hat Oktober bis Dezember 2026 geplant und abgeschlossen,
Jänner 2027 offen; ein Test prüft das Stundenkonto von Monat zu Monat. Wieder Öffnen mit Rückfrage ist im Browser durchgespielt
(Rundgang). Nicht geprüft: im Fenster des Desktop-Programms.

**Fehler aus dem Rückblick auf 0.68.0 bis 0.74.0.**
- Ein Abmelden, das die Sitzungen am Server nicht beenden kann, wird protokolliert, antwortet `security.logoutFailed`, und die
  Seite bleibt stehen und sagt es.
- Die Sicherung vor einer Wiederherstellung behält bei fehlendem Schreibrecht und bei einem Schreibfehler ihren Code samt Ordner.
- Ein volles Laufwerk heißt auch dort `backup.noSpace`, wo das System den Speicher eines Ordners nicht nennen kann.
- Geht die Antwort auf „Jetzt installieren“ verloren, führt die Seite zur Neustart-Seite.
- Eine Verbindung, deren Rollback scheiterte, wird geschlossen, bevor sie in den Pool zurückgeht; ein Fehler dabei wird protokolliert.
- Die Texte für einen gescheiterten Start und einen Absturz nennen die Protokolldateien.
- Tests, die weniger bewiesen, als sie sagten (Abmelden gleichzeitig, Flyway auf der geschützten Verbindung, Protokoll-Rotation,
  abgewiesene Sitzungen), beweisen es jetzt.
- Workflows: erneut gestartete Jobs scheitern nicht mehr an vorhandenen Artefakten; die Ergebnisse des zweiten Laufs werden
  hochgeladen; Chocolatey und winget prüfen das Update ab 0.72.0 und winget deinstalliert mit seinem eigenen Befehl.
- Dokumentation: Pakete mit eigener Update-Verwaltung fragen nie nach Updates (Anleitung, README); der stille Einbau von
  WebView2 seit 0.59; eine fehlgeschlagene Datenbankänderung auf PostgreSQL nur, wie gemessen; Paketquellen seit 0.58.0 in Betrieb.

## 0.74.0 (2026-12-29)

**Selbsttest: Wiederherstellen in einen frischen Datenordner (alle Pakete).** Nach dem ersten Lauf startet der Selbsttest der
Linux- und macOS-Pakete, des Snaps und des Flatpaks ein zweites Mal auf einem leeren Datenordner und stellt dort die
Sicherung des ersten Laufs wieder her; derselbe Plan (gleiche Bewertung) muss danach da sein. So ist der Weg „Sicherung auf
einen neuen Rechner“ an jedem Paket geprüft, auch dort, wo eine Sandbox das Dateisystem anders beantwortet (der Fehler im
Snap von 0.73.0 wäre hier aufgefallen). Gesehen: AppImage, deb (amd64 und arm64), Flatpak, macOS; im Release-Lauf auch der Snap (amd64 und arm64). Ohne zweiten Lauf bleiben der rpm und das AUR-Paket (das veröffentlichte Paket kennt ihn noch nicht). Nicht geprüft:
Windows (das WebView2-Fenster lässt den zweiten automatischen Download nicht zu, die Sicherung wird dort nicht abgelegt; der
Schritt „backup and restore“ des ersten Laufs gilt weiter) und der Weg von 0.71.0 auf die neue Datenbank an den Windows- und
macOS-Paketen (derselbe H2, aber keine eigene Prüfung).

**Sandbox-Suche.** Ein Architekturtest erlaubt die Frage nach dem Speicher eines Pfades (`Files.getFileStore`, das im Snap
„Mount point not found“ meldet) nur in Klassen, die eine fehlgeschlagene Antwort als „unbekannt“ behandeln. Die Suche nach
weiteren Stellen fand sonst keine: Ordner im Netz, Platzprüfung der Sicherung und Verschieben innerhalb eines Ordners sind
abgesichert oder gelten nur innerhalb eines Laufwerks. Offene Grenze: Sperrdateien (`InstanceLock`) auf Dateisystemen ohne
Sperrunterstützung.

**AUR-Paket auf aarch64 wird gestartet (#2).** Ein neuer Workflow baut, installiert und prüft das AUR-Paket auf x86_64 und
nativ auf einem Arm-Runner mit dem Arch-Linux-ARM-Image; dort läuft jetzt auch der Selbsttest des Programms (unter Emulation
ging das nicht), keine Verbindung außer Loopback.

**Vorbereitete Vollsicherung für Vorführungen (#20).** `scripts/demo/make-demo-backup.sh` erzeugt aus den eingebauten
Demodaten eine Vollsicherung mit abgeschlossenem Dezember 2026 und offenem Jänner 2027; ein Test macht, schließt, stellt
wieder her und prüft sie. Die Rundgang-Seite sagt, wie man sie öffnet und was sich damit zeigen lässt.

**Hilfe und Anleitung.** Die Seite Sicherung hat Bilder (Prüfen, Wiederherstellen, wiederhergestellt, offener Ausgang) aus dem
Bilderlauf (#92); fünf Bilder der Hilfe der Erweiterung sind neu aufgenommen und wieder in den Seiten (#96, #105); die
Anleitung sagt, dass das einzeln installierte deb keine Paketquelle einrichtet. Ein Test bindet die Meldungen eines Einlesens
an ihre Klappe („Zu prüfen“ oder „Auskunft zum Lauf“), so dass ein geänderter Wortlaut rot wird (#102). Chocolatey-Paket und
winget-Manifest zeigen auf 0.73.0, ihre Prüfungen liefen auf der echten Version (#85).

## 0.73.0 (2026-12-29)

**Datenbank: der Weg von 0.71.0 auf H2 2.6.260 ist belegt (#73).** Eine verschlüsselte Datenbankdatei mit dem echten
Schema und sechs Jahren erfundener Daten (256 MB, Stammdaten zweimal 8 MB) wurde mit H2 2.4.240 geschrieben und mit 2.6.260
gelesen (gleiche Prüfsumme über alle Tabellen, die Migrationen fanden nichts zu tun); danach schrieb 2.6.260 in die Datei
(ändern, einfügen, löschen, `SHUTDOWN COMPACT`) und 2.4.240 las sie mit gleicher Prüfsumme, und umgekehrt. Dazu zwei
dauerhafte Prüfungen: ein Test öffnet eine kleine, mit 2.4.240 gemachte Datei (Fixture mit erfundenen Daten) mit dem
aktuellen H2 (gleiche Zeilen, Migrationslauf, Schreiben, erneutes Öffnen), und die CI legt mit dem Linux-Paket von 0.71.0
Daten an (Demodaten, Planung) und öffnet sie mit dem Paket dieses Stands: Plan, Export und Stammdaten sind
Byte für Byte dieselben, es lässt sich weiter planen, eine Vollsicherung lässt sich anlegen und wiederherstellen. Der
Schritt „Zeilen innerhalb der Datenbank in die echten Tabellen übertragen“ gehört jetzt zur Messung des Speicherbedarfs
beim Wiederherstellen; die Angabe dazu in docs/betrieb.md ersetzt die frühere Schätzung. Nicht geprüft: der Weg an den
Windows- und macOS-Paketen (dort gilt derselbe H2, aber keine eigene Prüfung); der Docker-Betrieb nutzt PostgreSQL, nicht H2.

**Snap: Wiederherstellen einer Sicherung (Fehler).** Im Snap scheiterte jede Wiederherstellung mit `backup.autoFailed`, weil
das System dort den Speicher eines Ordners nicht benennt (Java meldet „Mount point not found“) und das Programm das als
Fehler der Sicherung vor dem Wiederherstellen nahm; die Daten blieben dabei unverändert. Gefunden vom neuen Schritt des
Selbsttests (amd64 und arm64), die Ursache mit dem veröffentlichten Snap nachgestellt. Jetzt wird der freie Platz am Ordner
selbst gefragt, wenn der Speicher sich nicht benennen lässt. Die anderen Pakete waren nicht betroffen.

**Pakete: Selbsttest mit Sicherung und Wiederherstellung (#87, #85).** Der Selbsttest jedes Desktop-Pakets legt nach dem
Export eine Vollsicherung an, ändert den Plan und stellt die Sicherung wieder her; der Plan muss danach der gesicherte
sein. Die Selbsttests von Snap, Chocolatey und winget lesen jetzt auch die Edition, die das Programm nennt. Das Store-Paket
und das AUR-Paket lassen sich ohne den Eigentümer nicht so prüfen (#85 bleibt offen).

**Desktop-Fenster.** Geht die Antwort auf „Beenden“ unterwegs verloren, erscheint die Endseite erst, wenn das Programm
nicht mehr antwortet; antwortet es noch, sagt eine Meldung, dass die Anfrage nicht angekommen ist.

**Release-Kette (#75).** Die Prüfung des App-Archivs im Update-Bundle und das Prüfen-dann-Kopieren der Webseite sind eigene
Skripte (`scripts/release/unpack-app-tar.sh`, `copy-checked.sh`) mit einem Test, der zeigt, was sie ablehnen (absolute und
`..`-Pfade, Links, fremde Namen auf oberster Ebene; geänderte, hinzugefügte oder falsch summierte Dateien). Die Kopie nimmt
nur noch die Dateien, die in die Prüfsumme eingingen.

**Tests und Werkzeug (#79, #17, #18, #70).** Der Architekturtest für SQL-Schreibzugriffe findet auch SQL, das mit
`formatted`, `String.format`, `concat` oder einem `StringBuilder` zusammengesetzt wird (jeweils rot gesehen, auch mit einer
eingebauten Verletzung im Hauptcode). Das Screenshot-Skript nennt ein fehlendes Pillow mit dem Weg zur Abhilfe und nimmt
`PYTHON=<Pfad>`. Die Texte der Beispiel-Erweiterung stehen in `texts.js`, ihre Anleitung wird von der Anleitungsprüfung
gelesen und ist Teil der CI.

**Windows-Selbsttest (#113).** Die Serie zu 0.72.0 (5 Läufe) war grün, in jedem Lauf stand die Edition `installer` im
Bericht; zusammen mit den früheren Serien sind es 30 Läufe ohne den Fehler. Das Ticket bleibt offen.

## 0.72.0 (2026-12-29)

**Release-Kette (#80, #71, #74).** `rustup` kommt, wo ein Runner `cargo` nicht mitbringt, aus einem festen
`rustup-init` (1.28.2) mit geprüfter SHA-256 (`scripts/ci/ensure-rust.sh`) statt aus einem ungeprüften Skript. Die Jobs mit
Schlüsseln und Zugangsdaten (`update-sign`, `package-repo`, `desktop-windows`, `flatpak-remote`, `dockerhub`,
`dockerhub-promote`, `snap-store`) nennen die Umgebung `release`; ein Probelauf nennt keine (gezeigt: ein leerer Name heißt
keine Umgebung). Bis der Eigentümer die Umgebung mit der Tag-Regel `v*` und den Secrets eingerichtet hat, läuft alles wie
bisher; die Klickliste steht in [docs/release.md](docs/release.md). `package-repo-check` und `package-repo-test` laufen ohne
Schreibrecht und nehmen die Pakete aus dem Build-Artefakt, geprüft gegen die SHA-256 aus der Ausgabe von `package-repo`
(das den Entwurf nach dem Hochladen damit vergleicht). Eine Prüfung in `check-repo` liest jede Workflow-Datei als YAML.

**Datenbank: H2 2.6.260 (#73).** Mit H2 2.4.240 blieb das Schließen der Datenbankdatei bei zu knappem Speicher in einer
Endlosschleife eines H2-Threads hängen (nachgestellt, gesehen mit `jstack`: voller Prozessor in
`FileStore.saveChunkMetadataChanges`). Mit 2.6.260 endet derselbe Lauf mit einem Fehler nach Sekunden; der Build lässt
einen Lauf, der hängt, scheitern. Dateien beider Versionen lassen sich in der jeweils anderen öffnen (in beiden
Richtungen geprüft). Der Bedarf für `€`-Zeichen sinkt von 1024 auf 768 MiB Heap (docs/betrieb.md).

**Desktop-Fenster.** Die Antwort des Ordnerdialogs unterscheidet eine verlorene Anfrage (`502` `desktop.requestLost`) von
einem Neustart, und ein Beenden, dessen Antwort unterwegs verloren geht, zeigt die Endseite statt eines Fehlers.

**Tests (#79).** Der Architekturtest für SQL-Schreibzugriffe findet auch mit `+` zusammengesetztes SQL (auch ein
Schlüsselwort auf zwei Strings und ein Name in Anführungszeichen), und die Sicherungstabellen dürfen nur in ihrer
Lade-Methode schreiben, nicht mehr in der ganzen Klasse.

**Windows-Selbsttest (#113).** Die Serie zu 0.71.0 (5 Läufe) war grün; zusammen mit den 20 Läufen zu 0.69.0 sind es 25
von 25 ohne den Fehler `428`. Das Ticket bleibt offen.

## 0.71.0 (2026-12-29)

**Sicherung: Download mit Grenze für Stillstand (#76, #77).** Der Download einer Sicherung hat keine Gesamtfrist: Eine
langsame, aber laufende Leitung darf beliebig lange brauchen. Geht aber 60 Sekunden lang kein Byte mehr hinaus (der
Client liest nichts), schließt der Server die Verbindung und räumt die temporäre Datei auf; die Sicherung lässt sich neu
anfordern. Gezählt wird, was die Leitung annimmt; eine Leitung unter etwa 2 KB/s kann daher auch abbrechen. Ein neuer
Test in der CI liest einen Download durch den nginx des Frontend-Images langsam und prüft, dass nginx die Datei nicht
vorab abnimmt.

**Datenbank: kein halbes Update nach fehlgeschlagenem Zurücknehmen (#81).** Gemessen: Scheitert eine Migration und
scheitert dabei auch das Zurücknehmen, ließ Flyway auf H2 die erste Anweisung der Migration stehen (PostgreSQL nicht).
Flyway migriert jetzt mit Verbindungen, die nach einem gescheiterten Zurücknehmen nichts mehr bestätigen, sondern
geschlossen werden. Kein Format der Daten ändert sich.

**Desktop-Fenster (#89, #90).** Eine Anfrage, die nach dem Verbindungsaufbau verloren geht (zum Beispiel nach einem
Upload), antwortet nicht mehr als Neustart, sondern mit `502` `desktop.requestLost` („ob sie angekommen ist, ist
unklar“); nur eine Verbindung, die gar nicht zustande kam, antwortet `503` `desktop.restarting`. Lesezugriffe werden wie
bisher wiederholt. `GET /api/desktop/info` nennt zusätzlich `packageCopy`: ob der Datenordner die eigene Kopie des
Store-Pakets ist; der Hinweis auf der Sicherungsseite hängt daran, nicht mehr am Aussehen des Pfads. Siehe [API](docs/api.md).

**Belege.** Die Rotation des Protokolls ist als Test gezeigt (Grenze 50 KB: das Protokoll rotiert, höchstens vier
ältere Dateien bleiben); der Lauf „Zufällige Reihenfolge der Testklassen“ war auf beiden Datenbanken grün.

## 0.70.0 (2026-12-28)

**Tests: zwei Klassen scheiterten in anderer Reihenfolge (#130).** Der Lauf „Zufällige Reihenfolge der Testklassen“ hatte
auf H2 zwei Fehler gefunden. Nachgestellt mit den H2-Einstellungen des Laufs: `NeighbourMonthsTest` und
`ReadConsistencyTest` setzen eine Zelle im Vormonat und ließen dessen Plan stehen (`PlanFlowTest` las ihn als Quelle
der Vordienste), `VolunteerFinalizeTest` ließ das Merkmal „Ehrenamt“ an einer Person stehen (ein Import nimmt Änderungen
an Stammdaten nicht zurück, so gewollt; das veränderte die Kandidaten in `EndToEndTest`). Es war ein Fehler der Tests,
nicht des Programms: Das Programm behält nur, was es in der Datenbank speichert. Die drei Klassen räumen jetzt auf.

**Sicherung.** Scheitert das Schreiben der temporären Datei, nennt die Antwort den Grund: `backup.noSpace` (kein Platz,
auch bei einer Systemmeldung in anderer Sprache, dann am freien Platz des Ordners erkannt), `backup.noWriteRight` (kein
Schreibrecht, schreibgeschütztes Laufwerk) oder `backup.writeFailed` (anderer Grund; das Protokoll nennt ihn). Bisher war
jeder Fehler `backup.noSpace` (#78). Ein Wiederherstellen, das beim Ersetzen der Daten scheiterte und sauber
zurückgenommen wurde, antwortet `backup.rolledBack` („nichts wurde geändert“); `data.outcomeUnknown` bleibt für den Fall,
dass wirklich unklar ist, ob etwas gespeichert wurde (#84). Siehe [API](docs/api.md).

**Protokolle haben eine Grenze (#45).** Im Docker-Betrieb behält jeder Dienst höchstens 5 Dateien zu je 10 MB
(`docker-compose.yml`, `json-file`). Das Desktop-Programm schreibt sein Protokoll `daten/logs/app-<version>.log` selbst und
rotiert es bei 10 MB mit 4 älteren Dateien (`.1` bis `.4`); was die Java-Laufzeit vor dem Start und bei einem Absturz an
stderr schreibt, steht in `app-<version>.stderr.log`, und die Meldungen des Programms nennen beide Dateien. Siehe
[Betrieb](docs/betrieb.md).

**Abmelden (#44).** Ein Cookie, das vor dem Update auf 0.69.0 entstand, gilt bis zur ersten Abmeldung des Benutzers
weiter, und eine Abmeldung beendet alle Sitzungen des Benutzers; beides steht jetzt in der Betriebsanleitung.

**Windows-Selbsttest (#113).** Eine neue, von Hand gestartete Reihe führt den Selbsttest des veröffentlichten Setups auf
getrennten Läufern vielfach aus. In 20 Läufen mit 0.69.0 trat kein Fehler auf (weder 428 noch leere Edition); die Ursache
bleibt offen, das Issue bleibt offen.

## 0.69.0 (2026-12-28)

**Abmelden beendet die Sitzung am Server.** Bisher löschte das Abmelden nur das Cookie im Browser; eine Kopie davon galt
weiter, bis sie zwei Stunden nicht benutzt wurde. Jetzt zählt der Server je Benutzer die Abmeldungen (Tabelle
`session_epochs`, nicht in der Sicherung) und weist jedes Cookie ab, das vor der letzten Abmeldung entstand, auch nach
einem Neustart und auf anderen Geräten desselben Benutzers. Eine Abmeldung beendet alle Sitzungen dieses Benutzers.
Siehe [Betrieb](docs/betrieb.md). Im Desktop-Programm ändert sich nichts.

**Einlese-Erweiterung.** Bei neuen Bereichen mit dem Bedarf der letzten Monate nennt die Zeile „Spitze je Tagestyp“, wenn
die Historie früher endet, den letzten wirklich gezählten Monat („in den 3 Monaten bis 2026-12“) statt „davor“; die
Oberfläche erkennt beide Formen. Zu der Frage aus #118 (selten besetzte Schichten): Die Lesart je Abschnitt bleibt;
ein Umbau brächte im erfundenen Fall keinen Gewinn (124 Stunden Überbesetzung gegen 0, aber eine Schicht in 1 % der
Dienste würde täglich geplant).

**Windows-Selbsttest.** Ein Lauf auf Windows endete einmal mit 428 beim Planen (der Versions-Header fehlte). Die
Ursache ist nicht gefunden: Der Code gibt den Header weiter, und die Wiederholung lief grün. Jetzt benennt eine Antwort
428 die Header, die das Programm weitergegeben hat, der Selbsttest nennt bei einem Fehler, was die Seite gesendet hat,
was weitergegeben wurde und was geantwortet wurde, ein nicht angenommener Bericht lässt den Schritt scheitern, und
der Schritt „edition“ ist Pflicht. Das leere „edition:“ aus #113 ist damit nicht geklärt, aber der nächste Fall zeigt,
wo etwas verloren ging.

**Tests.** Jede Stelle der Aufräumarbeit nach einer fehlgeschlagenen Transaktion hat einen Test, der ohne ihr Abfangen
von Fehlern oder ihr Merkzeichen des Commits rot wird (#86). Der Lauf „Zufällige Reihenfolge der Testklassen“ fand
zwei Tests, die auf H2 in einer anderen Reihenfolge scheitern (#130); die Ursache ist offen.

## 0.68.0 (2026-12-28)

**Planung: eine kurze Lücke braucht keinen zweiten ganzen Dienst mehr.** Der Solver hat einen neuen Zug über zwei Tage
und zwei Personen (`hand_over`, im Log der Züge): Eine Person gibt einen Dienst ab, eine andere Person des Bereichs am
Vortag, am selben oder am Folgetag übernimmt im selben Zug einen Dienst, der die abgegebene Zeit deckt. Erfundener
Fall: sechs Personen, ein Nachtdienst bis 06:30, ein Frühdienst ab 06:00, samstags ab 05:30; ohne den Zug lag jeden
Samstag eine zweite ganze Nacht über der Höchstbesetzung (65 Stunden im Monat), mit ihm sind es 15. Der Zug hat nur
den Anteil 0,02 der Züge: Mit 0,2 stieg die Überbesetzung auf drei der fünf Vergleichsmonate um 0,2 bis 0,3 Punkte.
Mit 0,02 war sie auf den Vergleichsmonaten gleich oder bis 0,3 Punkte höher (ein Startwert) und mit zwei weiteren
Startwerten auf den kleinen Monaten gleich; die Planungszeit stieg nicht messbar. Pläne ändern sich damit, auch der
aufgezeichnete des Demomonats (gleiche harte und mittlere Wertung, die weiche 235.803 besser). Siehe
[Regeln](docs/regeln.md).

**Einlese-Erweiterung.** Zwei Dienste im Wechsel an je der Hälfte der Tage (etwa 06:00-14:00 an fünf Tagen und
10:00-18:00 an den anderen fünf) ergaben eine Mindestbesetzung für 06:00-18:00, die kein einzelner Dienst deckt. Posten,
die an keinem Tag zusammen vorkommen und sich überlappen, behalten jetzt nur die gemeinsame Zeit als Mindestbesetzung;
der Rest erscheint in „Zu prüfen“ (Zeile „auf 0 gefallen“). Das gilt nur für Posten, die untereinander paarweise
wechseln und selbst ein Minimum behalten; ein Posten an nur einem Tag nimmt anderen nichts. Bei neuen Bereichen mit dem
Bedarf der letzten Monate nennt die Zeile „Spitze je Tagestyp“ die Zählung dieser Monate. Ein im Zeitraum festgelegter
oder von Hand gesetzter Dienst auf einer Schicht, die nur wegen ihrer Seltenheit von Hand bleibt, gilt als von Hand:
kein Treffer „Dienst nur von Hand“ und keine Kosten (die Schicht bleibt für andere Personen und Tage gesperrt). Geprüft
und unverändert: Eine Nacht über den Monatswechsel zählt einmal, am Starttag, und ihre Stunden nach Mitternacht decken
den Morgen des Ersten; die Ausnahme für seltene Schichten prüft weiter jeden Abschnitt einzeln.

**Browser-Prüfungen.** Die Prüfung der Probleme-Seite („ein Tag einer Person öffnet den Dienstplan“) lief auf einem
ausgelasteten Rechner mit 10 Sekunden Wartezeit gegen eine Seite, die dann mehrere Sekunden zum Aufbau braucht: Sie
scheiterte mit 4 Auslastungen auf 2 Kernen in 1 von 12 Läufen. Die Wartezeiten sind jetzt 60 Sekunden; unter derselben
Last liefen 24 von 24 Läufen. Die Prüfung mit zwei Fenstern prüft die Einstellungen der Einlese-Erweiterung jetzt wie
die anderen fünf Fälle über die Seiten beider Fenster (Zuordnung gegen eine im anderen Fenster gespeicherte Option,
Abweisung mit dem Hinweis, Neuladen, Speichern); sie wartet nach einer Abweisung, bis die Seite den Plan neu gelesen hat.

## 0.67.0 (2026-12-28)

**Zwei Fenster, echter Server.** Eine neue Browser-Prüfung in der CI startet das echte Backend und öffnet zwei Fenster
eines Planers: Das zweite ändert etwas, dann benutzt das erste, das noch den alten Stand zeigt, je eine der geschützten
Aktionen (Plan fixieren, Fixierungen lösen, Planen, Monat abschließen, geladene Korrekturdatei entfernen, Einstellungen
der Einlese-Erweiterung). Das alte Fenster wird abgewiesen, zeigt den deutschen Hinweis, liest den aktuellen Stand und
handelt danach darauf. Das ist die Prüfung der Maßnahmen von 0.66.0 im Browser; die Einstellungen der Erweiterung sind
dort nur über die Schnittstelle geprüft.

**Einlese-Erweiterung.** Die Monatsliste im Schritt „Monat einlesen“ zählt ab dem Monat des Browsers (nicht des
Servers) und antwortet innerhalb von 10 Sekunden, auch wenn ein Netzlaufwerk nicht antwortet; sie liest dann nicht
ein zweites Mal, solange die erste Abfrage hängt. „Zu prüfen“ hat bei mehr als 20 Meldungen eine Suche, die Zahlen je
Bereich nennen den Namen neben dem Kürzel, und die ersten Hinweise nennen ignorierte Schichten, auf denen mindestens 5 %
der Dienste der Historie liegen, mit der Zahl der Dienste und einem Link zur Zuordnung.

**Kleineres.** Der Test, dass die Zielwerte von Lauf und Auswertung bei nicht fixierten Diensten übereinstimmen, steht
jetzt in der Testreihe; das Datum von 0.66.0 in dieser Datei ist der Tag seines Tags.

## 0.66.0 (2026-12-28)

**Fenster mit altem Stand.** Mehrere Aktionen wirkten bisher auf den gespeicherten Stand, auch wenn das Fenster einen
anderen zeigte (ein anderes Fenster hatte etwas geändert, oder eine Sicherung war wiederhergestellt worden). Sie tragen
jetzt den Stand mit, den das Fenster zeigt, und werden bei einem anderen mit `409` abgewiesen; die Seite liest dann neu.
Ohne den Stand ist es `428`. Das gilt für „Plan fixieren“, „Fixierungen lösen“, „Planen“ und „Monat abschließen“ (Stand
des Plans, `If-Match: <plan.updated>`; jede Änderung der Zellen setzt einen neuen), für das Entfernen der geladenen
Korrekturdatei (Stand der Datei) und für das Speichern der Einstellungen der Einlese-Erweiterung (`revision`). Skripte, die
diese Aufrufe direkt senden, lesen den Stand vorher und schicken ihn mit; docs/api.md nennt die Aufrufe. Unverändert
ohne Stand bleiben Aktionen, die nichts aus der alten Ansicht mitbringen: Erweiterung ein- oder ausschalten, eine Korrekturdatei
laden (sie ersetzt durch die eben gewählte Datei), Importe, Zellen setzen und Tauschen (sie prüfen den gesehenen Inhalt).

**Freiwillige.** Die festen Dienste von Freiwilligen senken den Bedarf nur um die Plätze, die nach den fest eingetragenen
anderen noch offen sind. Ein Dienst eines Freiwilligen, den jemand von Hand eingetragen hat, bleibt bei der Planung auch
nach „Fixierungen lösen“ im Plan; bisher verschwand er dann.

**Einlese-Erweiterung.** Ein Monat zählt als geplant, wenn sein Plan fertig, abgeschlossen oder angehalten ist, nicht
aber, wenn nur ein paar Zellen von Hand stehen oder ein Lauf durch einen Neustart abbrach (`GET /api/months` nennt dafür
`stopReason`). Die Texte zu Bereichen ohne Mindestbedarf stimmen jetzt auch für Bereiche mit einem Mindestbedarf nur an
einzelnen Daten.

**Kleineres.** Beim Start warnt Dispofold vor einem Passwort-Hash mit Kosten über 16 (jede falsche Anmeldung rechnet so
lange). Nach einem abgewiesenen Fixieren nimmt die Seite einen laufenden Lauf auf. Das Fenster der Korrekturdatei behält
seinen Stand, wenn der Server nicht antwortet. Der Test der Sicherungs-Wartezeit wartet über den Dienst statt über eigene
Anfragen.

## 0.65.0 (2026-12-27)

**Sicherheit.** Ein Hash in `APP_USERS` mit bcrypt-Kosten 31 (`$2b$31$...`) wurde bisher angenommen. Die verwendete
Bibliothek rechnet bei Kosten 31 gar nicht, weil ihre Rundenzahl überläuft: Ein Benutzer mit einem solchen Hash konnte
sich nie anmelden, und ein falsches Passwort für ihn kostete fast keine Zeit. Damit verriet die Antwortzeit, welche
Namen es gibt, und die Angleichung des Aufwands für andere Benutzer (seit 0.64.0) hätte für sie sehr lange gerechnet.
Betroffen sind nur Installationen, die einen Hash mit Kosten 31 eintragen. Der Start lehnt einen solchen Eintrag jetzt
ab; erlaubt sind die Kosten 04 bis 30. Wer einen Hash mit Kosten 31 hat, trägt einen neu berechneten mit niedrigeren
Kosten ein.

**Plan fixieren.** „Plan fixieren“ und „Fixierungen lösen“ prüfen wie jede andere Änderung die Revision des Monats: Ein
Fenster, das vor einer Wiederherstellung einer Sicherung oder vor geänderten Eingaben geöffnet war, wird mit `409`
abgewiesen und liest den Monat neu. Fehlt die Revision im Aufruf (`If-Match`), ist es `428`. Was die Revision nicht
deckt (Änderungen am Plan durch ein anderes Fenster, ein Monat ohne gespeicherte Eingaben), steht in
docs/api.md.

**Freiwillige.** Die festen Dienste von Freiwilligen senken bei der Planung den Bedarf, den die anderen mit ihrem Soll
decken müssen, soweit sie Plätze besetzen (nicht mehr als verlangt): Die Zielwerte der anderen sind dann nicht zu hoch.
Neue Tests: Der Abschluss schreibt das Stundenkonto eines Freiwilligen nicht fort, und der Haken, den jemand in Dispofold
gesetzt hat, bleibt auch bei der Übernahme der Einlese-Erweiterung. docs/api.md nennt das Feld `volunteer`.

**Einlese-Erweiterung.** Das Urteil über einen Lauf zählt einen Monat, der in Dispofold schon geplant oder
abgeschlossen ist, als geplant. Ein Bereich, der nur an einzelnen Daten einen Mindestbedarf hat, gilt als Bereich ohne
Mindestbedarf und wird mit diesen Daten genannt.

**Stammdaten.** Eine Bedarfszeile mit gleichem Von und Bis steht in der Tabelle als „rund um die Uhr (ab …)“.

## 0.64.0 (2026-12-27)

**Sicherheit.** Bei der Anmeldung dauerte ein falsches Passwort für einen vorhandenen Benutzer kürzer als für einen
unbekannten Namen, wenn der Hash dieses Benutzers in `APP_USERS` weniger Rechenaufwand (bcrypt-Kosten) hat als der
teuerste dort eingetragene. Wer die Antwortzeiten maß, konnte so erkennen, welche Benutzernamen es gibt. Betroffen sind
Installationen mit mehreren Benutzern, deren Hashes verschieden teuer sind; mit lauter gleich teuren Hashes bestand die
Lücke nicht. Ein falsches Passwort kostet jetzt für jeden Benutzer und jeden unbekannten Namen gleich viel Rechenarbeit.
Das Programm kann einen alten Hash nicht selbst neu berechnen, weil die Hashes in der Einstellung stehen: Wer auch den
Aufwand der Prüfung des richtigen Passworts angleichen will, trägt neue Hashes mit den gleichen Kosten ein. Der Start
warnt weiter vor Hashes mit zu niedrigen Kosten.

**Freiwillige.** Bei einer Person gibt es den Haken **Freiwillig** (Stammdaten → Personen). Freiwillige bleiben im
Datensatz, werden aber nie automatisch eingeteilt, auch nicht beim Lückenfüllen, und haben kein Soll, keine Obergrenze
aus dem Soll und keine Wertung bei der gerechten Verteilung (auch nicht auf der Seite Fairness). Von Hand eingetragene
oder festgesetzte Dienste bleiben und zählen für die Besetzung; Ruhezeiten und die längste Dienstlänge werden weiter
geprüft und erscheinen als Verstoß. Das Stundenkonto wird beim Abschluss nicht fortgeschrieben. Bei „Wer kann
einspringen?“ werden Freiwillige weiter angeboten. Der Haken bleibt bei jeder Übernahme, solange er von dem abweicht,
was die letzte Übernahme brachte (Handänderung vor Quelle). In der Zuordnung der Einlese-Erweiterung gibt es die Liste
**Gruppen der Freiwilligen**.

**Übernehmen.** Die Vorschau nennt die Bereiche, deren Bedarf sich durch die Übernahme ändert. Ein unbekannter Bereich
bei „Bedarf aus der Quelle“ wird mit einer Meldung abgelehnt, bevor etwas geändert wird. Die Anfragedatei der Erweiterung
nennt die Optionen des Mindestbedarfs je Dienstplatz, das Vergleichsskript führt sie auf.

**Snap.** Der Snap liegt jetzt im Kanal stable; die Installation in der Anleitung nennt keinen Kanal mehr.

**Tests.** Der Test der Anmeldung zählt die Prüfungen des Hashes, statt Zeiten zu messen, und fällt nicht mehr sporadisch
aus. Der Vergleich der Erweiterung mit dem Exportprogramm verträgt ein Ergebnis ohne Zuordnungsdatei.

## 0.63.0 (2026-12-25)

**Korrekturdatei laden.** Eine geladene Korrekturdatei gewinnt je Eintrag: Was sie nennt, ersetzt den Eintrag der letzten
Übernahme, was sie nicht nennt, bleibt (auch der Bedarf eines Bereichs). Wer bisher damit gerechnet hat, dass eine geladene
Datei die Korrekturen der letzten Übernahme ganz ersetzt, muss einen Eintrag, den er zurücknehmen will, in der Datei
nennen. Unter Stammdaten → Bedarf steht der Weg, einen Bereich wieder aus der Quelle zu nehmen.

**Übernehmen.** Bevor eine Übernahme von Hand eingetragene Eingaben eines Monats oder geänderte Namen und Kürzel ersetzt,
nennt das Programm Art und Anzahl und fragt nach; ohne Bestätigung ändert sich nichts.

**Einlesen.** Das Fenster der Regel für neue Bereiche endet am letzten Monat mit Diensten, leere Monate am Ende der
Historie nehmen einem neuen Bereich den Bedarf nicht mehr. Temporäre Sicherungsdateien nennen ihr Programm; das Aufräumen
beim Start löscht die Dateien eines anderen laufenden Programms im selben Ordner nicht mehr.

**Anleitung.** Die Erklärung, warum die Mindestbesetzung je Dienstplatz auf 0 fallen kann, ist überarbeitet.

**Bau.** Die Laufzeit des Desktop-Programms holt das JDK bei einem Ausfall der ersten Quelle aus der zweiten; die
festen Prüfsummen entscheiden weiterhin.

## 0.62.0 (2026-12-24)

**Neue Oberfläche nach einem Update.** Die Seiten und Skripte des Programms prüft der Browser nun bei jedem Besuch neu
(Last-Modified, Antwort 304), statt sie einen Tag lang zu behalten. Im Browsermodus des Desktop-Programms und auf dem
Server zeigt sich damit nach einem Update gleich die neue Oberfläche, nicht erst am Tag danach.

**Anleitung.** 52 Bilder der Anleitung und der README sind neu aufgenommen und zeigen das jetzige Menü und die jetzigen
Seiten (Dienstplan, Eingaben, Prüfen, Regeln, Daten, Einstellungen, Ausgeben). Die Texte daneben sind angepasst: Namen
der Seiten und Knöpfe, Markierungen und Zahlen. Das Aufnahmeskript arbeitet ohne Animationen, damit aufgeklappte
Bereiche vollständig im Bild stehen.

**Tests.** Ein Test der gleichzeitigen Zugriffe auf den Speicher läuft auf eigenen Threads und hängt nicht mehr davon
ab, was frühere Testklassen im gemeinsamen Pool der JVM hinterlassen.

## 0.61.0 (2026-12-23)

**Vorrang im Bereich.** Unter **Stammdaten → Bereiche** legt der Knopf **Vorrang** je Bereich fest, wer zuerst
eingeplant wird, etwa nach Dienstalter oder Funktion: eine Liste mit Plätzen, gleiche Plätze sind eine Gruppe, jeder
Bereich hat seine eigene Reihenfolge. **Vorschlag aus der Historie** füllt sie nach den Monaten und Diensten im Bereich
vor. Der Vorrang zählt **bevorzugt** (Standard: entscheidet zwischen sonst etwa gleich guten Plänen, neue Regel
**Vorrang im Bereich**, Gewicht 10) oder **streng** (geht vor allen anderen Qualitätsregeln, nie gegen Ruhezeiten,
Höchststunden, Qualifikation, Abwesenheiten oder den Bedarf; das gilt für die Mindestbesetzung). Bei **streng** kommen
die Ersten bis an ihre Obergrenze, die Letzten bleiben oft weit unter dem Soll. Mehr dazu in der Anleitung unter
[Vorrang im Bereich](docs/anleitung/stammdaten.md#vorrang-im-bereich).

Mit dem Standardgewicht 10 geht das Ziel bei den Stunden vor, und **bevorzugt** wirkt klein; gewählt ist es an
erfundenen Daten. Was eine Messung an einem echten Monat zeigte: Mit 100 wird der Vorrang sichtbar. Die Ersten bekommen
etwas mehr Dienste im Bereich und kommen etwas näher an ihr Soll, der Plan leidet kaum, nimmt aber kleine Abweichungen
vom Soll in Kauf. Ab etwa 200 wirkt er deutlich, dann liegen aber mehr Personen weit unter ihrem Soll. Er ersetzt keine
Stundenkorrektur: Wer schon ohne ihn weit unter dem Soll liegt, bleibt dort. **Streng** verschiebt die Dienste stark und
macht den Plan schlechter: mehr einzelne freie Tage, mehr ungewohnte Schichten, eine große Streuung der Stunden. Das
Formular warnt deshalb bei der Auswahl. Die Daten und Zahlen der Messung stehen nicht im Repository.

- Ohne Vorrang ändert sich nichts: Monate werden geplant wie bisher und gelten nach dem Update nicht als veraltet.
- Der Vorrang bleibt bei jeder Übernahme stehen, die keinen eigenen mitbringt; Datensatz und Vollsicherung enthalten
  ihn. Die Rolle „nur lesen“ sieht ihn nicht, in anonymisierten Dateien fehlt er.
- Datensatz: neu `person.areaPriority` und `area.priorityMode` (optional). API: `PUT /api/dataset/areas/{id}/priority`.

## 0.60.0 (2026-12-22)

**Was ist neu nach einem Update.** Nach einem Update zeigt Dispofold der Planung beim ersten Öffnen ein Fenster **Was
ist neu?** mit einigen kurzen Punkten je Version, seit der zuletzt gesehenen, die neueste zuerst, einmal je Version. Wer
von 0.58 oder früher kommt, sieht alles nach 0.58.0; eine neue Installation zeigt nichts. **Nach Updates nicht mehr
anzeigen** schaltet das Fenster ab, unter **Einstellungen → Updates** lässt es sich wieder einschalten, ohne dass
Älteres nachkommt. Was zuletzt gesehen wurde, merkt sich der Browser je Anmeldung; nichts davon geht an den Server oder
ins Netz. In einem Browser, der noch nie mit Dispofold gearbeitet hat, erscheint das Fenster erst nach dem nächsten
Update, ebenso in einem, den zuletzt eine Version vor 0.58.0 benutzt hat und der sich keine Wahl gemerkt hat (etwa die
Anzeige der Namen; das dunkle Design zählt nur am eigenen Rechner).

- **Alle Änderungen:** Die vollständige Liste aller Versionen ist jetzt im Programm enthalten und geht ohne Internet:
  über den Link unter dem Menü (auch für die Rolle „nur lesen“), aus dem Fenster **Was ist neu?** und unter
  **Einstellungen → Updates**.
- Einstellungen am Server: Der Reiter **Updates** ist auch dort da, mit der installierten Version und dem Schalter für
  das Fenster **Was ist neu?**. Die Suche nach Updates bleibt am Server Sache der IT.

## 0.59.0 (2026-12-20)

**Wer schon mit Dispofold plant: Bitte den laufenden Monat nach dem Update einmal neu planen.** Die Regeln
zählen anders (Dienstlänge ab einem Anteil, Dienststunden außerhalb des Bedarfs, fast nie gearbeitete Schichten nur von
Hand), offene, bereits geplante Monate gelten darum einmal als veraltet. Beim Import aus dem alten Planungsprogramm
ändern sich die Nachtfenster bei der nächsten Übernahme auch bei **je Abschnitt (alt)**; ein Bereich mit Änderung von
Hand behält seinen ganzen Bedarf, Bereiche ohne Änderung bekommen nach dem Umstellen auf **je Dienstplatz** still die
neue Ableitung; bei **Höchstbesetzung wie Minimum** hat eine Zeit mit Mindestbesetzung 0 keine Höchstbesetzung mehr.
Die Einzelheiten stehen unten.

**Gewohnte Dienstlänge erst ab einem Anteil.** Die Regel **Ungewohnte Dienstlänge** zählt eine Längenklasse jetzt nur
als gewohnt, wenn mindestens 25 % der Dienste der Person in den letzten Monaten darin lagen. Bisher genügte ein
einziger Dienst, etwa ein 12-Stunden-Dienst in Vertretung bei einer Kraft mit 10-Stunden-Diensten. Der Anteil ist in
den Regeln einstellbar (`usualLengthPercent`, 0 bis 25 %; 0 zählt wie bisher). Bei weniger als 10 Diensten in der
ganzen Historie bleibt es wie bisher. Von Hand ist jede Länge weiter möglich. Eine seltene Länge kostet halb so viel
wie eine, die die Person in diesen Monaten gar nicht hatte; die Seite der Person nennt beide getrennt.
**Das Gewicht der Regel steht jetzt auf 50000 (bisher 100000), eine Länge, die die Person nicht hatte, zählt doppelt
und kostet also wie bisher. Ein gespeichertes eigenes Gewicht dieser Regel wird beim Update einmal halbiert, aus
demselben Grund.**
**Offene, bereits geplante Monate gelten nach dem Update einmal als veraltet, weil die Regel anders zählt: Der Plan
zeigt „Plan veraltet: neu planen“, Prüfen „neu planen (der Plan ist veraltet)“. Wer den Plan behalten will, muss
nichts tun: Er bleibt, wie er ist, und lässt sich mit „Trotzdem abschließen“ abschließen und exportieren. Neu planen
zählt die Längen nach dem Anteil. Abgeschlossene Monate bleiben unverändert.**

**Übliche Dienstlänge je Person.** Auf der Seite der Person lässt sich unter **Person bearbeiten** eintragen, welche
Dienstlängen für sie üblich sind (je Längenklasse ein Häkchen), in der Personenliste auch für mehrere Personen auf
einmal. Eingetragen sind nur diese Längen gewohnt, jede andere kostet bei **Ungewohnte Dienstlänge** den vollen Abzug,
auch ohne Historie; was die Historie über Längen sagt, zählt für diese Person nicht mehr. Leer bleibt alles wie
bisher. Die Quelle kennt das Feld nicht: Jede Übernahme lässt es bei der Person stehen, mit und ohne Behalten der
Änderungen, solange die Person in der Datei bleibt (Feld `usualLengths`, Endpunkt `PUT /api/dataset/usual-lengths`).

**Dienststunden außerhalb des Bedarfs kosten.** Die Regel **Besetzung über dem Mindestbedarf** zählt jetzt auch die
Stunden eines Dienstes, die außerhalb jedes Bedarfsfensters seines Bereichs liegen, etwa die letzten zwei Stunden
eines Dienstes bis 21 Uhr bei einem Fenster bis 19 Uhr. Bisher kosteten sie nichts, und ein langer Dienst über die
Fenster hinaus war so billig wie ein passender. Ein Dienst ganz außerhalb des Bedarfs zählt wie bisher bei **Dienst ohne
Bedarf**. Offene, bereits geplante Monate gelten nach dem Update einmal als veraltet (derselbe Schritt wie bei der
Dienstlänge oben); neu planen zählt die Stunden mit.

**Fast nie gearbeitete Schichten nur von Hand.** Eine Schicht mit weniger als 1 % der Dienste ihres Bereichs in der
Historie plant Planen nicht mehr von selbst, für alle Personen, wie eine Sperre „nur von Hand“, wo eine nicht
seltene Schicht desselben Bereichs jeden Mindestbedarf decken kann, den sie berührt. Bisher kostete ein solcher
Dienst nur einen Abzug bei **Gewohnte Schichten** und konnte kommen, wenn er einen Tausch mit gewohnten Diensten
billiger machte, etwa eine lange Nacht neben einem kurzen Tagdienst. Deckt nur die seltene Schicht einen Teil eines
Mindestbedarfs, etwa eine, die die Quelle neu eingeführt hat und die darum noch keine Dienste hat, bleibt sie
wählbar, damit keine Lücke bleibt. Von Hand bleibt die Schicht immer möglich; wo sie nur von Hand geht, erscheint sie
als Treffer von **Dienst nur von Hand**, der Plan kennzeichnet den Dienst wie bei einer Sperre „nur von Hand“, und
die Kandidaten einer Lücke nennen sie. Ein solcher Dienst aus einem früheren Plan, der nicht fixiert ist, fällt beim
nächsten Planen weg („Nur Lücken füllen“ lässt ihn stehen). Die Schwelle ist fest und gilt auch, wenn **Gewohnte
Schichten** ausgeschaltet ist. Eine Schicht ohne Anteil (etwa in einem Datensatz von Hand) zählt nicht dazu.

**Import aus dem alten Planungsprogramm: Mindestbesetzung je Dienstplatz.** Neue Option **Mindestbesetzung aus der
Historie** für den Bedarf aus der Historie. **je Dienstplatz (neu)** fasst Dienste, die einander an den gleichen Tagen
ablösen, zu Dienstplätzen zusammen und zählt nur, was diese an der Hälfte der Tage ganz abgedeckt haben. Versetzte
Dienste verschiedener Tage ergeben so meist keine Mindestbesetzung mehr, die nur ein längerer Dienst abdeckt (bisher
zum Beispiel ein Zwölfer aus 10-Stunden-Diensten). Bei genau der Hälfte der Tage bleibt das möglich: Wechseln sich
zwei Dienste, die sich höchstens zur Hälfte überschneiden, an je der Hälfte der Tage ab (etwa 06:00 bis 14:00 und
10:00 bis 18:00), ergibt sich wie je Abschnitt 06:00 bis 18:00 einer, obwohl kein einzelner Dienst das abdeckt. Ein
Nachtdienst direkt nach einem Tagdienst behält seine
Mindestbesetzung. An den Rändern versetzter Dienste ist die Mindestbesetzung oft 0; bis zur Höchstbesetzung bleibt
dort Dienst möglich. Die Mindestbesetzung ist nie höher als **je Abschnitt (alt)**, die Höchstbesetzung bleibt
gleich, und bei weniger als 4 gleichen Tagen in der Historie gilt je Abschnitt. Neue Einstellungen stehen auf je
Dienstplatz, gespeicherte behalten je Abschnitt, bis jemand sie umstellt; die Kommandozeile bleibt je Abschnitt und
rechnet je Dienstplatz gar nicht, wie das alte Programm.
Das Ergebnis zeigt je Bereich die Personenstunden beider Arten unter **Mindestbesetzung aus der Historie**, mit der
Spalte **auf 0 gefallen (zu prüfen)** für die Stellen, an denen eine Mindestbesetzung je Dienstplatz auf 0 fällt; bei
je Dienstplatz und Bedarf aus der Historie nennt sie auch eine Zeile des Imports. Schlägt die Rechnung je Dienstplatz
für einen Bereich fehl, läuft der Import weiter, eine Warnzeile nennt den Bereich, und seine Zahlen fehlen im
Ergebnis; nur wo sie den Bedarf gibt (je Dienstplatz, Bedarf aus der Historie), bricht er mit einer Meldung ab, die
den Bereich nennt.
Ein Bereich, dessen Bedarf in Dispofold von Hand geändert wurde, behält bei jeder Übernahme seinen ganzen bisherigen
Bedarf, auch nach dem Umstellen auf je Dienstplatz, nicht nur die geänderte Regel; nur ein dort ausdrücklich
angekreuzter Bereich bekommt nach **Mit dieser Wahl neu einlesen** den Bedarf aus der Historie, mit und ohne
„Änderungen behalten“. Die Wahl gilt nur für diesen Lauf, ein neues Einlesen beginnt ohne Wahl. Bereiche ohne Änderung
von Hand bekommen nach dem Umstellen bei der nächsten Übernahme ohne Rückfrage die neue Ableitung. Alle anderen
Änderungen bleiben wie bisher.
Bei **Höchstbesetzung aus der Historie: wie Minimum** bekommt eine Zeit mit Mindestbesetzung 0 jetzt keine
Höchstbesetzung mehr (bis 0.58: höchstens niemand, jeder Dienst an den Rändern war so täglich eine Überbesetzung);
in Bedarf, den eine Korrektur ersetzt hat (auch von Hand geänderter Bedarf bei einer Übernahme ohne „Änderungen
behalten“), behält eine solche Zeit die Höchstbesetzung der Korrektur: keine bleibt keine, eine ausdrückliche 0 bleibt 0.

- Import aus dem alten Planungsprogramm, Bedarf aus der Historie nach Mitternacht: War früh in der Nacht eine höhere
  Mindestbesetzung als später, ging sie verloren, wenn die Höchstbesetzung später gleich blieb (etwa zwei bis 01:00,
  danach einer, an manchen Tagen auch danach zwei: geschrieben wurde 1 bis 2 für die ganze Nacht; oder einer bis
  05:00, danach keiner nötig: geschrieben wurde 0 bis 1). Jetzt bleibt die Mindestbesetzung dort, wo sie war, und
  keine Höchstbesetzung liegt unter der Historie; weil jedes Fenster nach Mitternacht schon vor Mitternacht beginnt,
  steigt dafür die Höchstbesetzung davor, wo es nötig ist: In solchen Nächten liegt sie früh über der Historie, etwa
  um so viel, wie die Mindestbesetzung danach sinkt (im Beispiel 1 bis 2 bis 05:00, danach 0 bis 1). Mit **je
  Dienstplatz** ist das der Normalfall, nicht die Ausnahme, und es kann mehr als eins sein. Ein zweiter Nachtdienst
  dort kostet nur wie jede Besetzung über dem Mindest, nicht als Überbesetzung. Ein Bedarfsfenster mit
  Mindestbesetzung unter 0 entsteht nicht mehr. Das gilt unabhängig von der Option **Mindestbesetzung aus der
  Historie**, also auch für bestehende Datensätze, die bei **je Abschnitt (alt)** bleiben: Ihre nächste Übernahme
  schreibt solche Nächte neu, Bedarf von Hand geänderter Bereiche bleibt. Die Kommandozeile rechnet wie das alte
  Programm ([Datenformat](docs/datenformat.md)).
- Windows-Setup: Fehlt die WebView2-Laufzeit (etwa unter Windows Server), installiert das Setup sie jetzt auch still
  (`/S`, wie Chocolatey, winget und Softwareverteilung es starten) und ohne Adminrechte. Microsofts
  WebView2-Bootstrapper liegt dafür im Setup (etwa 2 MB); der Bau prüft seine Signatur gegen Microsofts
  Stammzertifikate. Bis 0.58.1 brach das stille Setup ohne WebView2 nach einer Sekunde mit dem Exit-Code 2 ab.
  Gelingt die Installation von WebView2 nicht (keine Internetverbindung, eine Richtlinie verbietet es), endet das
  Setup mit dem Exit-Code 3 und nennt den Grund auf der Konsole und in `%TEMP%\Dispofold-setup.log`. Geprüft ist das
  auf einem Windows Server, auf dem die Registrierung von WebView2 entfernt war (als Administrator und als Benutzer ohne Adminrechte),
  nicht auf einem Rechner, der WebView2 nie hatte.

## 0.58.1 (2026-12-19)

- macOS: Das dmg ist jetzt ad hoc signiert, über das ganze Programm. Bis 0.58.0 trug nur die Programmdatei die
  Signatur des Linkers, und macOS auf Macs mit Apple Silicon meldete ein heruntergeladenes Dispofold als beschädigt,
  ohne Weg zum Öffnen. Bei Apple beglaubigt ist Dispofold weiterhin nicht; macOS warnt beim ersten Start, öffnen lässt
  es sich wie in [docs/betrieb.md](docs/betrieb.md#unsignierte-programme) beschrieben. Für ein schon
  heruntergeladenes dmg bis 0.58.0: Dispofold nach „Programme“ ziehen und im Terminal
  `xattr -dr com.apple.quarantine /Applications/Dispofold.app`.
- Import aus dem alten Planungsprogramm (Erweiterung): Bereiche ohne Mindestbedarf stehen im Ergebnis beim Namen,
  auch in der Kurzform, mit dem Grund (nach den gezählten Diensten: Dienste auf Schichten, die nicht übernommen
  werden, zählen nicht) und den Wegen: zuerst die Zuordnung prüfen, so lassen und von Hand einteilen, nach dem
  Übernehmen den Bedarf unter Stammdaten → Bedarf eintragen (er bleibt bei jeder weiteren Übernahme, bis eine
  Korrekturdatei ohne ihn geladen wird, und der Bereich bekommt so lange keinen Bedarf aus dem Einlesen) oder den Bereich samt seinen Regeln aus der Zuordnung nehmen; die
  Option „Bedarf“ erst zuletzt, denn sie ändert den Bedarf aller Bereiche außer den in Dispofold geänderten.
  Der Bericht listet diese Bereiche mit der Zahl ihrer gezählten Dienste in der Historie.
- Import aus dem alten Planungsprogramm (Erweiterung): Der Schritt Monat einlesen zeigt die Dienste je Monat im
  Quellordner (die letzten 6 Monate, die späteren bis zum letzten mit Diensten und jeden noch späteren mit Diensten);
  als geplant zählt ein Monat mit mindestens der Hälfte des Medians der letzten 12 Monate mit Diensten bis heute, ein
  Monat darunter steht mit seiner Zahl und „weniger als die Hälfte von …“. Haben bis heute weniger als 3 Monate
  Dienste, rechnet der Median mit den letzten 12 Monaten mit Diensten, auch den späteren; hat der Ordner insgesamt
  weniger als 3 Monate mit Diensten, stehen nur die Zahlen da. Vorbelegt bleibt der Monat nach dem letzten in
  Dispofold abgeschlossenen, ohne abgeschlossenen Monat der gewählte; ist er auch der
  Monat nach dem letzten im Quellordner geplanten, liegt vom Monat vor dem heutigen bis 12 Monate danach und ist in
  Dispofold nicht schon geplant, sagt der Schritt „Vorbelegt ist …“. Diese Monate sind immer wählbar. Liegt der gewählte Monat in der Vergangenheit oder ist er im Quellordner schon
  geplant, sagt der Schritt, dass Einlesen ihn in Dispofold plant und Bereiche, die es damals noch nicht gab, keinen
  Bedarf haben; ist sein Monat davor noch nicht geplant, sagt er das auch; hat er in Dispofold schon Eingaben oder
  einen Plan, sagt er, dass Übernehmen seine Eingaben ersetzt, auch mit „Änderungen aus Dispofold behalten“.
  Den Monat nach dem letzten im Quellordner geplanten nennt er nur, wenn er wählbar und in Dispofold weder geplant
  noch abgeschlossen ist. Verboten ist es nicht.
- Hilfe zu „Änderungen aus Dispofold behalten“: Das Häkchen behält Änderungen an Personen, Einschränkungen und Bedarf,
  keine Eingaben eines Monats; übernimmt man einen schon übernommenen Monat noch einmal, kommen diese neu aus der
  Quelle (#111).
- Import aus dem alten Planungsprogramm (Erweiterung): Hat der Monat vor dem ersten Planungsmonat im Quellordner
  weniger als die Hälfte der Dienste eines üblichen Monats (des Medians der letzten 12 Monate mit Diensten bis heute), während
  ein früherer Monat geplant ist, sagt das Ergebnis, dass er im Quellordner wohl noch
  nicht ganz geplant ist, nennt den Monat nach dem letzten geplanten als ersten Planungsmonat und sagt dann nicht,
  der Lauf sehe in Ordnung aus; einen in Dispofold schon geplanten oder abgeschlossenen Monat und einen Monat weit
  weg von heute empfiehlt es nicht. Das gilt unabhängig von „Monate Historie“. Liegen Monate der Historie ohne Dienste im
  Quellordner (etwa vor seinem ersten Monat mit Diensten), nennt der Kasten zu Bereichen ohne Mindestbedarf sie mit
  dem Weg, „Monate Historie“ zu kürzen.
- Import aus dem alten Planungsprogramm (Erweiterung), geändertes Verhalten für neue Installationen: Die Option
  „Bereiche ohne Dienst in den letzten … Monaten nur von Hand“ steht neu auf 6 statt 3 Monaten. Gespeicherte
  Einstellungen behalten ihren Wert: Wo Ordner, Zuordnung oder Optionen der Erweiterung schon einmal gespeichert
  wurden, bleibt es bei 3, bis jemand die Option ändert, auch wenn ein Programm beim Speichern nur einen
  Teil der Optionen schickt.
- Import aus dem alten Planungsprogramm (Erweiterung): Die Meldungen eines Einlesens stehen im Ergebnis getrennt. Unter
  „Zu prüfen“ steht nur, worum sich jemand kümmern muss (etwa Schichten mit Diensten ohne Regel, Schichten über 12
  Stunden, Personen ohne Bereich, ein Tag ohne Bedarf im Quellsystem, nicht übernommene Einschränkungen nur für
  Feiertage und halbe Feiertage), und nur das zählt die Zahl im Kopf; ist nichts zu prüfen, sagt die Klappe das. Eine
  unbekannte Meldung steht immer dort.
  Zählerstände und Hinweise stehen zugeklappt unter „Auskunft zum Lauf“, die Zahlen je Bereich als eine Tabelle.
  Die Meldungen selbst und die Datei warnings.txt im Ergebnis-ZIP bleiben unverändert.

## 0.58.0 (2026-12-17)

**Desktop: Ausgabe und Datenordner.** Unter Einstellungen > Updates steht jetzt unter „Dieses Programm“, welche
Ausgabe läuft (installiert, portabel, Microsoft Store, Paketverwaltung, Flatpak, AppImage) und in welchem Ordner ihre
Daten liegen, beim Store-Paket der Ordner, in den Windows tatsächlich schreibt. Neu dazu `GET /api/desktop/info`
(siehe [API](docs/api.md)).

**Linux: AppImage.** Neu je eine AppImage-Datei für x86_64 und aarch64 (`Dispofold-<version>-linux-x86_64.AppImage`,
`-aarch64.AppImage`): eine Datei ohne Installation und ohne Adminrechte, mit GTK und WebKitGTK, ab glibc 2.35 (siehe
[docs/betrieb.md](docs/betrieb.md), „Linux: AppImage“). Der eingebaute Updater erneuert die Anwendung im
Nutzerordner, die AppImage-Datei selbst bleibt alt.

**Linux: Paketquellen für deb und rpm.** Dispofold lässt sich unter Debian und Ubuntu mit apt und unter Fedora
mit dnf aus einer eigenen Quelle installieren und mit dem System aktualisieren (nur die neueste
Version, siehe [docs/betrieb.md](docs/betrieb.md), „Linux: .deb und .rpm“). Die rpm-Pakete werden ab dieser
Version signiert.
**Geändert:** Ein Patch einer älteren Version wird auf GitHub nicht mehr zum neuesten Release.

**Docker-Images: `latest` zieht erst nach dem Test der veröffentlichten Images um.** Bisher setzte das Release `latest`
gleich beim Push, jetzt erst, wenn die Images aus der Registry ohne Anmeldung gezogen, auf amd64 und arm64 gestartet
und mit dem Rauchtest geprüft sind. Ein Patch einer älteren Version verschiebt `latest` nicht mehr.

- Vollsicherung im Programm: **Einstellungen → Für Fachleute → Sicherung** sichert alle Daten in einer mit einem
  eigenen Passwort verschlüsselten Datei (das Passwort zweimal, mindestens 12 Zeichen; ein verlorenes Passwort macht
  die Sicherung unbrauchbar), prüft eine Sicherung (ohne Passwort nur, ob dieses Programm sie lesen kann; mit dem
  Passwort, was sie enthält, und wie lange das dauerte) und stellt sie wieder her, erst nach dieser Zusammenfassung
  und einer ausdrücklichen Bestätigung. Im Desktop-Programm sichert Dispofold vorher die bisherigen Daten im
  Datenordner, auf dem Server verlangt die Seite zuerst eine Sicherung der jetzigen Daten. Jede Fehlermeldung sagt,
  was zu tun ist; fehlt dem Benutzer der Datenbank das Recht, ein Schema anzulegen, steht die Anweisung zum Kopieren
  da. Die Seite Dateien verweist für eine vollständige Sicherung dorthin. Im Store-Paket (#58) nennt die Seite den
  Datenordner und rät, vor dem Deinstallieren eine Sicherung außerhalb davon aufzubewahren; liegen die Daten in der
  Kopie, die zum Paket gehört, sagt sie dazu, dass Windows diesen Ordner beim Deinstallieren mitlöscht.
- Anleitung: neue Seite „Sicherung“ (#19, #59): eine Vollsicherung erstellen, prüfen und wiederherstellen, die
  Meldungen dazu und der Wechsel vom Installer zum Store-Paket unter Windows mit dem Vergleich der Datenordner und,
  wenn sie sich unterscheiden, der Vollsicherung. Der Verweis zur
  Anleitung auf der Seite **Sicherung** führt dorthin.
- Docker-Images: neuer Tag `<major>.<minor>` (zum Beispiel `0.58`) für den neuesten Patch einer Version (siehe
  [docs/betrieb.md](docs/betrieb.md), „Erstinstallation aus der Registry“). Die Images tragen die Angaben der Open
  Container Initiative (Version, Commit, Lizenz, Quelle).
- Import aus dem alten Planungsprogramm (Erweiterung): **Daten übernehmen** führt in Schritten durch Ordner,
  Zuordnung, Monat einlesen, Ergebnis und Übernehmen, jeder Schritt mit eigener Adresse; ist alles eingerichtet,
  steht es auf einer Seite. Der gewählte Ordner ist gleich gespeichert, **Vorschläge annehmen** nimmt die Vorschläge
  der Zuordnung an und nennt die neuen Bereiche. Was die Planung verhindert (Bereiche ohne Mindestbedarf, Schichten
  mit Diensten ohne Regel), steht als Liste mit einem Link zum Schritt, der es behebt; weiter geht es dann mit
  **Trotzdem weiter** oder **Trotzdem übernehmen** statt einer Rückfrage. Das Ergebnis zeigt Warnungen, Bericht,
  Vergleich und die Optionen des Einlesens in Klappen. Ändern sich Ordner, Zuordnung, Optionen oder Korrekturdatei
  nach dem Einlesen, auch auf einer anderen Seite, verlangt der Ablauf ein neues Einlesen und führt zu diesem Schritt.
- Import aus dem alten Planungsprogramm: Die Optionen des Einlesens stehen jetzt unter **Einstellungen → Für Fachleute
  → Einlesen**, der Editor der Zuordnung unter **Einstellungen → Für Fachleute → Zuordnung**. Der Schritt **Monat einlesen** nennt die
  Optionen in Worten und verlinkt dorthin, ein Blocker, den eine Option behebt, führt direkt zu ihr. Die alte Adresse
  des Reiters Zuordnung führt in den Schritt Zuordnung.
- Erweiterungen: Die Klappen der Seiten des Kerns stehen auch Erweiterungen zur Verfügung, und ein Fehler beim
  Übernehmen kann zum Schritt verlinken, der ihn behebt. Mit `expert` bringt eine Erweiterung eigene Teile unter
  **Einstellungen → Für Fachleute** mit (siehe [docs/plugins.md](docs/plugins.md)).
- Erweiterungen: Ein Teil unter **Einstellungen → Für Fachleute** kann mit `month: false` ohne Monatswähler stehen
  (siehe [Erweiterungen](docs/plugins.md)); die Teile Einlesen und Zuordnung des Imports aus dem alten
  Planungsprogramm zeigen ihn nicht mehr, sie hängen an keinem Monat.
- Anleitung des Imports aus dem alten Planungsprogramm (Erweiterung): Die Seiten nennen Knöpfe, Optionen und
  Meldungen so, wie die Oberfläche sie heute zeigt; die CI prüft sie wie die Anleitung des Kerns.
- Desktop-Programm unter Linux als Snap für amd64 und arm64 (`dispofold_<version>_<arch>.snap` am Release, mit
  `sudo snap install --dangerous`; noch nicht im Snap Store): streng abgeschottet, Daten im gemeinsamen Ordner des
  Snaps (`snap revert` nimmt sie nicht zurück, die ältere Version lehnt Daten einer neueren ab und nennt den Befehl
  zum Aktualisieren), Updates über snapd, immer im Programmfenster. Siehe [docs/snap.md](docs/snap.md).
- Vollsicherung, Schnittstelle (#10): `POST /api/backup` schreibt alle Daten einer Instanz in eine mit einem
  Passwort verschlüsselte Datei (`.dfsicherung`, Format in [docs/datenformat.md](docs/datenformat.md)),
  `POST /api/backup/check` prüft eine solche Datei so, wie das Wiederherstellen sie liest, ohne etwas zu ändern;
  ein falsches Passwort ist von einer beschädigten Datei zu unterscheiden (nur ein gezielt ersetzter Prüfwert im
  Kopf sieht aus wie ein falsches Passwort). Das Hochladen darf höchstens 1024 Sekunden dauern
  (`backup.uploadTimeout` mit Status 400, nicht 408: eine Antwort 408 schicken Browser von selbst noch einmal).
  `POST /api/backup/restore` ersetzt alle Daten durch die einer
  Sicherung. Vor dem Wiederherstellen schreibt das Desktop-Programm die bisherigen Daten als Sicherung mit demselben
  Passwort nach `daten/vollsicherungen/` und behält dort die neuesten 5 davon. Nach dem Wiederherstellen tragen alle
  wiederhergestellten Daten eine neue Revision über jeder vorher vergebenen, auch nach mehreren Wiederherstellungen
  hintereinander; eine Seite von vorher kann nichts überschreiben, was eine Revision trägt, und „seit Import
  geändert“ bleibt erhalten. Würde eine Revision über 2^53 − 1 wachsen, ändert sich nichts (`409`
  `data.revisionLimit`). Scheitert eine Änderung und ihr Zurücknehmen, trennt Dispofold die Verbindung zur
  Datenbank, statt sie weiterzugeben (sonst würde das Halbfertige gespeichert); lässt auch sie sich nicht trennen,
  sagt die Antwort, dass der Ausgang unklar ist (`data.outcomeUnknown`). Eine Sicherung muss jede Tabelle ihrer Schemaversion mit allen Spalten
  enthalten; eine Sicherung eines neueren Programms mit höherer Version der Gewichte oder der Einstellungen einer
  Erweiterung lehnt es ab (`backup.newer`). Das Wiederherstellen wartet bis zu 5 Sekunden auf laufende Änderungen;
  Änderungen, die währenddessen kommen, warten bis zu 30 Sekunden und bekommen danach `409` `data.restoring`. Ein
  leerer Passwort-Header ist ein falsches Passwort. Es läuft immer nur eine Sicherung, Prüfung oder Wiederherstellung. Die
  Datei liegt solange auf der Platte: in Docker im neuen Volume `dispofold-tmp` des Backends, im Desktop-Programm in
  `daten/tmp-sicherung`. **Beim Aktualisieren** mit einer eigenen Compose-Datei das Volume ergänzen (siehe
  [docs/betrieb.md](docs/betrieb.md), „Update“); ohne es lehnt das Programm jede Sicherung mit einem Hinweis auf den
  Ordner ab. Ein eigener Reverse Proxy soll den Download nicht zwischenspeichern (bei nginx `proxy_buffering off`
  für `/api/backup`, siehe [docs/betrieb.md](docs/betrieb.md)). Damit alles Gespeicherte in eine Sicherung passt,
  speichert Dispofold keinen einzelnen Wert über 64 Mi Zeichen mehr: Eine Änderung, die einen längeren ergäbe,
  endet mit „Die Daten wären … zu groß zum Speichern“ (`data.tooLarge`), und es wird nichts gespeichert. Die
  Oberfläche folgt.
- Desktop-Programm aus einem Paket, das die Paketverwaltung oder ein Store aktualisiert: Lehnt das Programm ein
  Update ab, nennt es den Befehl des Pakets (AUR, Chocolatey, Snap) statt immer `yay -Syu dispofold-bin`, beim Paket
  aus dem Microsoft Store keinen; Einstellungen > Updates spricht von einer Paketverwaltung oder einem Store (#57).
  Ebenso nennt die Meldung „Daten neuer“ des Starters (etwa nach `snap revert`) den Befehl des Pakets ohne
  Anführungszeichen.
- Desktop-Programm unter Linux, als AppImage gestartet: Im Browsermodus bekommen der Browser des Systems und
  `xdg-settings` nicht mehr die GTK-, GIO- und Bibliothekspfade und das GTK-Thema des AppImage, und sie starten im
  Ordner, aus dem das AppImage gestartet wurde, statt in dessen Mount; entpackt ohne FUSE im Benutzerordner (siehe
  [docs/desktop.md](docs/desktop.md)).
- Desktop-Programm unter Linux ohne Grafikbeschleunigung: Auch das kleine Fenster „Dispofold läuft“ des Browsermodus
  zeichnet ohne den DMA-BUF-Renderer von WebKitGTK, wie schon das Programmfenster. Ohne die Bibliothek
  `libGLESv2.so.2` (ein AppImage auf einem System ohne `libgles2`) brach es bisher ohne Meldung ab. Fehlt eine
  Bibliothek, die WebKitGTK dann noch braucht, nennt vor dem Start ein Hinweis das Paket; das Programm startet danach
  trotzdem, abschaltbar mit `DISPOFOLD_GL_CHECK=false` (siehe [docs/desktop.md](docs/desktop.md)).
- Desktop-Programm unter Windows: ein MSIX-Paket für den Microsoft Store (Release-Job `desktop-msix`, nur mit der
  Paketidentität; siehe [docs/release.md](docs/release.md), „Microsoft Store (MSIX)“). Fehlt die WebView2-Laufzeit,
  sagt das Programm das auf Deutsch.
- Chocolatey-Paket für das Windows-Setup (siehe [docs/release.md](docs/release.md)). Läuft die Installation erhöht
  unter einem anderen Konto als dem angemeldeten, warnt sie davor und nennt beide Konten, denn das Programm landet
  dann im Profil des anderen Kontos.
- Daten übernehmen: Bei einer Übernahme aus einer Erweiterung lässt sich die Korrekturdatei jetzt direkt im Schritt
  **Übernehmen** laden, in der Klappe **Korrekturdatei laden**; der Hinweis, solange es keine Korrekturen gibt, öffnet
  sie. Eine Vorschau von vorher fällt nach dem Laden weg und wird neu gezeigt. Die Datensatz-Datei hat weder Hinweis
  noch Klappe (siehe [Daten](docs/anleitung/daten.md#korrekturdatei-laden)).
- Einstellungen: Die Seite **Sichern** ist jetzt der Reiter **Für Fachleute** unter **Einstellungen**, mit Export,
  Korrekturdatei, Pseudonymisieren, Plan importieren und den Dateien von Erweiterungen. Der Knopf
  **Datensatz-Datei übernehmen** auf dieser Seite führt zu **Daten übernehmen**, das eine Datensatz-Datei zurückholt.
  Ohne Daten oder über den Demodaten lädt dort **Demodaten laden (Jänner 2027)** die Demodaten nach einer Rückfrage
  neu; mit echten Daten gibt es den Knopf nicht, und Dispofold lehnt die Demodaten dann ab. Alte Adressen und Lesezeichen führen auf die neue Seite, auch die zur Korrekturdatei (siehe
  [Daten](docs/anleitung/daten.md#dateien)).
- Dienstplan: **Plan fixieren** und **Fixierungen lösen** stehen jetzt im Menü **Plan** neben **Planen**, der
  Abschnitt **Erweitert** fällt dort weg. Startwert, Zeitlimit und Schrittzahl stehen unter
  **Einstellungen → Für Fachleute**, Teil **Planung**, und gelten im Browser bis zum Abmelden, im
  Desktop-Programm bis zum Zurücksetzen. Weicht ein Wert ab, steht im Dienstplan die Warnung
  **Eigene Planungswerte aktiv**, auch nach dem Neuladen, mit **Auf Standard zurücksetzen**; die Frage vor dem
  Planen nennt die Werte ebenfalls (siehe [Planen](docs/anleitung/planen.md#eigene-planungswerte)). Negative
  Startwerte, ein Zeitlimit unter 5 oder über 86 400 Sekunden und Dezimalzahlen gelten nicht mehr: Es gilt der
  Standard. Der Server lehnt Werte außerhalb ihres Bereichs mit einer Meldung ab, die den Wert nennt. Das ist
  strenger als bisher: Ein Zeitlimit oder eine Schrittzahl von 0 oder darunter fiel früher still auf den Standard,
  ein negativer Startwert wurde angenommen; beides beantwortet der Server jetzt mit einem Fehler (siehe
  [API](docs/api.md)).
- Einstellungen: **Für Fachleute** zeigt seine Teile über eine Zeile mit Links: zuerst die Teile eingeschalteter
  Erweiterungen, dann **Planung** und **Dateien**. Bringen zwei Erweiterungen einen Teil mit demselben Namen mit,
  fehlen nur die Teile dieser beiden, und die Seite nennt sie; die übrigen Erweiterungen behalten ihre Teile.
- API: `GET /api/plans/{month}` gibt `hardViolations` nur noch, solange die gespeicherte Zahl zum Stand passt. Nach
  einer Änderung der Daten, Regeln oder des Vormonats seit der letzten Planung, auch für einen abgeschlossenen
  Monat, und für einen nie geplanten Plan ist das Feld `null`; die Zahl auf dem Stand von jetzt gibt die Analyse.
  Bisher stand dort etwa 0, während die Analyse Verstöße zählte. Die Seiten lesen die Analyse; ohne sie nennt die
  Liste vor dem Abschließen die Regelverstöße jetzt „nicht geprüft“ und die Zeile über dem Dienstplan „Plan noch nicht
  ausgewertet“ (siehe [API](docs/api.md)).
- Dokumentation: Die Seite heißt jetzt „Rundgang in 15 Minuten“ ([docs/rundgang.md](docs/rundgang.md)), statt
  „Vorführen in 15 Minuten“: ein Rundgang mit den Demodaten für alle, die das Programm kennenlernen oder anderen
  zeigen wollen; zu jedem Schritt steht, was man dabei sieht. Die alte Adresse `vorfuehren/` der Website leitet
  dorthin weiter.

**Behoben:** Sehr seltene Fälle in den bisherigen Versionen: Scheiterte eine Änderung, die mehrere Zeilen schreibt
(ein Monat mit seinem Plan, Stammdaten, Regeln, ein Import), nach dem ersten Schreiben und danach auch ihr
Zurücknehmen (etwa weil die Datenbank nicht mehr antwortete), scheiterte das Festschreiben selbst oder brach ein
schwerer Fehler im Programm sie ab (in den Tests mit einem eingeschleusten Fehler dieser Art nachgestellt, auch
einem, den das Zurücknehmen noch einmal wirft), konnte ein halber
Stand gespeichert werden. Jetzt wird sie in diesen Fällen zurückgenommen oder, wenn das scheitert, die Verbindung
zur Datenbank geschlossen und nicht wieder verwendet. Lässt sich auch die Verbindung nicht schließen oder riss sie
beim Festschreiben ab, können die Daten geändert sein, auch halb; die Antwort sagt dann, dass unklar ist, ob die
Änderung gespeichert wurde (`data.outcomeUnknown`, was zu tun ist: [Betrieb](docs/betrieb.md)), war dabei ein
schwerer Fehler im Programm im Spiel, ist sie ein allgemeiner Serverfehler (`500`), für den dasselbe gilt. Ein
Monat und ein Wiederherstellen werden erst festgeschrieben, wenn ihre Anweisung an die Datenbank geschlossen ist:
Scheiterte bisher erst dieses Schließen, kam ein Fehler, obwohl die Daten gespeichert waren.

## 0.57.0 (2026-12-15)

**Ersatzruhe schützt jetzt den ganzen Tag: Ohne eigene Angabe reicht kein Dienst mehr in einen Ersatzruhetag hinein,
auch keine Nacht vom Vortag, und das gilt auch für einen geplanten Ersatzruhetag. Nach dem Update schützt jede
Ersatzruhe-Art den ganzen Tag, auch wenn dort vorher „nein“ gewählt war und auch bei Arten aus dem Einlesen. Wer das
nicht will, stellt die Art nach dem Update in den Stammdaten auf „nein“.**
**Wochenruhe 42 h: Gespeicherte Regeln mit genau 36 h wöchentlicher Ruhe stehen nach dem Update auf 42 h, einmal beim
ersten Lesen. Jeder andere Wert bleibt, wie er gesetzt ist.**
**Offene, bereits geplante Monate gelten nach dem Update in der Regel als veraltet (wenn die Wochenruhe auf 36 stand
oder die Ersatzruhe-Art keine eigene Angabe hatte). Bitte neu planen oder den Plan bewusst behalten: Er bleibt, wie
er ist, und lässt sich abschließen und exportieren; die Analyse zeigt eine Nacht vor einem Ersatzruhetag oder eine
Woche mit weniger als 42 h Ruhe aber als Verstoß. Abgeschlossene Monate bleiben unverändert; ihre Analyse und ihr
Export zeigen solche Dienste als Verstoß.**
**Neue Einstellung „24. und 31. Dezember frei ab“, Standard aus: Wer sie nutzen will, schaltet sie unter Regeln ab
einem Monat ein, bevor dieser Dezember geplant wird; ein schon geplanter Dezember ab diesem Monat gilt danach als
veraltet. Ausgeschaltet bleiben Soll, Analyse, Export und der Stand bestehender Pläne unverändert.**
**Import aus dem alten Planungsprogramm (Erweiterung): Eine Abwesenheit mit Zeitspanne wird nicht mehr als ganzer Tag
übernommen; der Bericht zählt sie unter den Warnungen.**

Die Datenbank bekommt keine neue Migration; neue Werte stehen in den gespeicherten Dokumenten.

- **24. und 31. Dezember:** Neue Einstellung nach dem Kollektivvertrag (freie Tage). Ab dem gewählten Monat haben
  beide Tage von Montag bis Freitag kein Soll. Wer an ihnen Dienst hat, bekommt einen Ersatztag mit den Dienststunden
  dieses Kalendertags; die offenen Ersatztage stehen mit Datum und Stunden in der Historie und werden über eine
  Abwesenheitsart mit der Gutschrift `FREE_DAY_HOURS` abgebaut, der älteste zuerst, ab dem Folgemonat. Prüfen nennt
  Ersatztage ohne offenen Betrag mit ihrem Grund.
- **Ersatzruhe schützt den ganzen Tag:** Eine Nacht vor einem Ersatzruhetag kommt in der Praxis des Betriebs nicht
  vor; die frühere Annahme, sie sei üblich, traf nicht zu. Ausgenommen bleiben die Krankmeldung und Arten mit
  ausdrücklicher Angabe. Die Planung legt keine Nacht mehr vor einen geplanten Ersatzruhetag.
- **Wochenruhe 42 h:** Die wöchentliche Ruhezeit steht standardmäßig auf 42 h statt 36 h, wie es die
  Betriebsvereinbarung vorsieht; sie bleibt eine harte Regel.
- **Import aus dem alten Planungsprogramm:** Eine Abwesenheit mit Zeitspanne (ein paar Stunden statt eines ganzen
  Tages) gibt keine Gutschrift, keinen Tag vom Saldo und keinen gesperrten Tag mehr. Stehen an einem Tag eine
  ganztägige Abwesenheit und eine Zeitspanne, gilt die ganztägige. Ein Dienst auf einer ignorierten Schicht an so
  einem Tag wird jetzt wie an jedem Tag ohne Abwesenheit als Ersatz-Abwesenheit `EXT` übernommen; die Zahl der
  `EXT`-Tage und die Warnung zu Diensten auf ignorierten Schichten können sich dadurch verschieben. Die Zahl der nicht
  übernommenen Zeitspannen steht im Bericht unter den Warnungen und im gespeicherten Ergebnis in `warnings.txt` und
  `anfrage.json`.
- **Prüfen, Import und Zuordnung übersichtlicher:** Oben steht nur, was zu tun ist; Hinweise liegen in einem
  eingeklappten Abschnitt. Das Import-Ergebnis zeigt zuerst, was zu klären ist, die Zuordnung ihre Aktionen oben.
  Prüfen in einem Monat ohne Plan sagt das mit einem Knopf zum Dienstplan. Der leere Start bietet einen Knopf, der
  eine Erweiterung mit Importquelle einschaltet.
- **Einheitliche Begriffe:** Regelverstoß, Hinweis und Fehler, Code und Kürzel, Einschränkung sowie Einlesen,
  Übernehmen und Laden bedeuten auf allen Seiten, in der Anleitung und in den Erweiterungen je eine Sache. Die
  Gruppen der Qualitätsregeln heißen Schwerpunkte der Planung, fehlende Besetzung heißt Lücke, die Anleitung sagt
  „die Planung“ für den Teil, der plant, Schichtart ersetzt Kategorie, und die Seiten der Erweiterung sprechen vom
  ersten und letzten Planungsmonat.
- **Dienstplan:** Die Zelle eines Dienstes in einen geschützten Tag ist als Regelverstoß markiert, ebenso der Erste
  des Monats bei einem Dienst des Vormonats hinein, auch im Druck (#54).
- **Desktop-Start:** Ein Beenden aus dem Fenster, während der Start auf ein Passwort wartet, endet mit 0 statt mit
  dem Code für ein falsches Passwort (#52).
- **Regeln:** Die Beschreibung nennt beim Ersatzruhetag für Feiertagsdienst die Praxis des Betriebs als Grundlage
  und sagt, dass der Wortlaut offenlässt, ob der Satz für die Disposition gilt; beim Kalenderhalbjahr der
  Durchrechnung ist die Praxis der Abrechnung die Quelle. Parameter und Standardwerte bleiben.
- **Release-Bau:** Die Desktop-Pakete holen die Maven-Abhängigkeiten aus dem Cache der CI statt neu von Maven
  Central (#53).

## 0.56.0 (2026-12-14)

**Neue harte Regel „Geschützter Tag“: Kein Dienst darf in einen Tag mit einer Abwesenheit hineinreichen, deren Art
den ganzen Kalendertag schützt, auch kein Nachtdienst vom Vortag, und keiner in den ersten Tag, an dem eine Person
nicht mehr dabei ist. Ohne eigene Angabe schützen die Arten, die das Soll kürzen, außer Krankmeldung, Ersatzruhe und
der Ersatz-Art des Imports aus dem alten Planungsprogramm; umstellen lässt sich das je Art unter Stammdaten,
Abwesenheitsarten, „Ganzer Kalendertag geschützt“.**
**Offene, bereits geplante Monate gelten nach dem Update als veraltet. Wer den Plan behalten will, muss nichts tun:
Er bleibt, wie er ist, und lässt sich abschließen (mit „Trotzdem abschließen“) und exportieren; die Analyse zeigt
einen solchen Dienst aber als harten Verstoß. Abhilfe: neu planen (der Lauf hält die Regel ein), den Dienst ändern
oder die Art umstellen.**
**Abgeschlossene Monate bleiben unverändert; ihre Analyse und ihr Export zeigen einen solchen Dienst aber als
Verstoß (Dateiname mit „mit-verstoessen“).**

Die Datenbank bekommt keine neue Migration; der Standard je Art gilt, solange eine Art keine eigene Angabe hat.
Dazu kommen Korrekturen an Zeitumstellung, Durchrechnung und festen Vorgaben. Wie viele gespeicherte Pläne die neue
Regel berühren, zählt `GET /api/data/counts` ohne Namen.

- **Zellen an Tagen mit fester Vorgabe:** Ein importierter Plan, eine Zelle ohne Fixierung über die
  Schnittstelle, das Rückgängigmachen einer Abwesenheit oder das Löschen einer Schicht konnten an einem Tag mit fester
  Vorgabe eine andere Zelle hinterlassen, als die Auswertung annahm. Auf diesen Wegen wird die Zelle jetzt zur
  fixierten Vorgabe (#51).

- **Gutschrift über die Zeitumstellung:** Ersetzte eine Abwesenheit einen Dienst in der Nacht der
  Zeitumstellung, wurden die Stunden laut Schichtkatalog gutgeschrieben statt der echten (eine Stunde zu wenig oder
  zu viel). Die Gutschrift rechnet jetzt mit Datum und Zeitzone wie die Dienste selbst (#50).

- **Dienst in der übersprungenen Stunde:** Ein Dienst, der am Tag der Umstellung auf Sommerzeit in der
  übersprungenen Stunde beginnt und vor ihrem Ende auf der neuen Uhr endet, hatte eine negative Dauer. Das Ende liegt
  jetzt nie vor dem Beginn; ein solcher Dienst dauert an diesem Tag 0 Minuten (#49).

- **Durchrechnung ohne Dienste im Monat:** Lag eine Person mit vollständiger Historie schon allein mit
  ihren bisherigen Stunden über der Durchschnittsgrenze und hatte im Planungsmonat keinen Dienst, meldete die
  Prüfung keinen Verstoß. Personen ohne Dienst zählen jetzt mit 0 Minuten im Monat (#48).

- **Freie Sonntage bei einer Zeitumstellung am Samstag:** Ein Samstagsdienst, der in den Sonntag
  hineinreicht, zählte in einer Zeitzone mit einem 23-Stunden-Samstag nicht als Sonntagsdienst, wenn er weniger als
  24 echte Stunden nach Samstag 00:00 endete. Verglichen wird jetzt mit der tatsächlichen Mitternacht (#47).

- **Kein Dienst in einen geschützten Tag:** Ein Nachtdienst konnte in einen Urlaubstag oder in den Tag
  nach dem Austritt hineinreichen, weil Abwesenheit und Austritt nur den Tag sperrten, an dem ein Dienst beginnt.
  Neue harte Regel „Geschützter Tag“: Kein Dienst reicht in einen Tag mit einer Abwesenheit, deren Art den ganzen
  Kalendertag schützt, oder in den ersten Tag, an dem die Person nicht mehr dabei ist, auch über den Monatsrand.
  Abwesenheitsarten haben dafür die Eigenschaft „Ganzer Kalendertag geschützt“; ohne Angabe gilt sie für Arten, die
  das Soll kürzen, außer Krankmeldung und Ersatzruhe. Die Ersatz-Art des Imports aus dem alten Planungsprogramm für
  Dienste auf ignorierten Schichten schützt nie, und eine in Dispofold gesetzte Angabe bleibt bei einem Import ohne
  Angabe. Der Solver plant solche Dienste nicht, von Hand gesetzte oder importierte zeigen den Regelverstoß. Ein
  Dienst am Monatsletzten zählt in seinem Monat; der Folgemonat nennt ihn im Dienstplan („Vormonatsdienst in
  geschützten Tag“), zählt ihn aber nicht, damit ein abgeschlossener oder importierter Vormonat keinen unlösbaren
  Verstoß hinterlässt. Sperren „nie“ gelten weiter für den Tag, an dem ein Dienst beginnt. Neu:
  `GET /api/data/counts` zählt ohne Namen, wie viele gespeicherte Pläne die Regel und weitere Regelkandidaten
  berühren (#46). Wird eine Art ohne eigene Angabe zur Krankmeldung, verliert sie den Schutz, und Pläne mit ihr
  gelten als veraltet.

- **Export mit einem Verstoß:** Die erste CSV-Zeile und der Hinweis im XLSX-Blatt sagen „1 Regelverstoß“ in der
  Einzahl.

## 0.55.1 (2026-12-14)

- **Anmeldung nach dem Update:** Die Anmeldeseite verwirft einen gemerkten Rückweg, die Anmeldung führt also immer
  zur Oberfläche. Bisher erschien nach der Neuanmeldung einmal eine Datenseite statt der Oberfläche, wenn vorher
  eine Anfrage mit der beendeten Sitzung gelaufen war (offener Tab, Lesezeichen).

## 0.55.0 (2026-12-14)

**Nach dem Update melden sich alle Benutzer einmal neu an (die Sitzung ist jetzt an das Passwort gebunden).**
**bcrypt-Hashes mit Kosten unter 10 erzeugen bei jedem Start eine Warnung im Protokoll; ab 1.0 verhindern sie den
Start.**

Gleichzeitige Änderungen an Monaten, Import und Abschluss bleiben in sich stimmig, Import und Stammdatenänderung
laufen ganz oder gar nicht, und Anmeldung, Server und Import sind gehärtet. Am Solver ändert sich nur die Grenze der
Regelwerte; Pläne mit Regelwerten in diesen Grenzen bleiben gleich.

Sicherheit im Überblick: Schreibende Anfragen aus dem Browser nur von den eigenen Seiten (Origin-Prüfung im
Server-Betrieb); die Sitzung ist an den Passwort-Hash gebunden; Warnung bei bcrypt-Kosten unter 10; Name und Port
des Browser-Modus unter Linux nur für den eigenen Benutzer lesbar; Größen- und Aufwandsgrenzen im Import aus dem
alten Planungsprogramm; Regelwerte und Importzahlen begrenzt; die Leser-Rolle sieht weniger.

Grenzen: Während eines Imports oder einer Stammdatenänderung warten schreibende Anfragen, bis sie fertig sind. Die
Origin-Prüfung gilt nur im Server-Betrieb. Schwache bcrypt-Hashes verhindern den Start erst ab 1.0.

- **Gleichzeitige Änderungen am selben Monat:** Speicherte jemand den Planungsmonat genau zwischen zwei Lesezugriffen
  einer anderen Anfrage, konnte die Antwort den alten Inhalt mit der neuen Revision zeigen, und ein Planungslauf
  konnte als aktuell gelten, obwohl er auf dem Stand vor der Änderung plante. Planungsmonat und Revision kommen jetzt
  aus einem Lesen, und ein Lauf merkt sich die Eingabe, mit der er tatsächlich plant, auch den Vormonat. Ändert
  sich etwas währenddessen, ist der Plan danach als veraltet bzw. „Vormonat geändert“ markiert.

- **Abschließen und Wieder-Öffnen benachbarter Monate:** Wurde ein Monat abgeschlossen, während jemand gleichzeitig
  den Vormonat wieder öffnete, konnte ein abgeschlossener Monat hinter einem offenen stehen. Beide Schritte warten
  jetzt aufeinander. Historie und Status des Monats werden zusammen gespeichert: Schlägt das Speichern fehl, bleibt
  der Monat, wie er war, weder ein offener Monat mit Historie noch ein abgeschlossener ohne.

- **Import nach einem abgeschlossenen Monat:** Fehlte im nächsten Import eine Person, die in einem abgeschlossenen
  Monat vorkommt (etwa nach einem Austritt), verschwand sie aus den Stammdaten, und damit verschwanden ihre Dienste
  aus Export und Auswertung des abgeschlossenen Monats. Das betrifft jede Person, die beim Abschluss eines Monats in
  den Stammdaten war. Der Import behält sie jetzt wie eine ausgeschlossene Person,
  ab dem ersten Tag nach dem letzten abgeschlossenen Monat, und nennt sie unter den Warnungen. In offenen Monaten
  verliert sie ab diesem Tag ihre Dienste und Eingaben wie bisher. Kommt sie in einem späteren Import wieder, gilt
  sie wieder normal ([REST-Schnittstelle](docs/api.md#stammdaten-und-import)).

- **Vormonatsdienste mit einer Schicht, die es nicht mehr gibt:** Behält ein abgeschlossener Vormonat Dienste einer
  Schicht, die ein späterer Import nicht mehr enthält, prüft die Planung Ruhezeit, Wochenruhe und Blöcke am
  Monatsanfang nicht gegen diese Dienste. Das blieb bisher unbemerkt. Der Dienstplan zeigt jetzt „Vormonatsdienste
  ohne Schicht“ mit der Zahl, und der Planstatus hat dafür das Feld `previousUnknownShifts`. Am Planen und an der
  Bewertung ändert sich nichts.

- **Import und Stammdatenänderung ganz oder gar nicht:** Schlug beim Import oder beim Ändern der Stammdaten ein
  späterer Schreibschritt fehl, blieben die schon geschriebenen Teile stehen, etwa neue Stammdaten ohne den
  Planungsmonat oder ein Plan ohne die Zellen einer Person, die es noch gab. Beides läuft jetzt in einer
  Datenbanktransaktion: Schlägt ein Schritt fehl, bleibt alles, wie es war. Andere Anfragen lesen währenddessen den
  vorherigen Stand; Anfragen, die selbst schreiben wollen, warten, bis der Import fertig ist.

- **Import während einer Planung:** Der Import ist jetzt gesperrt, solange irgendein Monat geplant wird, nicht nur
  ein importierter (`409 import.solving`). Ein Lauf hätte sonst seinen Plan auf den alten Stammdaten gespeichert.

- **Härtung von Anmeldung, Server und Import:** Schreibende Anfragen aus dem Browser kommen im Server-Betrieb nur
  noch von den eigenen Seiten an (sonst `403 security.foreignOrigin`). Ein neuer Passwort-Hash beendet die Sitzungen
  des Benutzers; nach dem Update melden sich deshalb alle einmal neu an. Hat ein bcrypt-Hash in `APP_USERS` Kosten
  unter 10, warnt jeder Start im Protokoll (`startup.usersWeakHash`, mit Benutzer und Befehl). Der dokumentierte
  Befehl (`htpasswd -nBC 10`) erzeugt Kosten 10; Hashes, die mit `htpasswd -B` ohne `-C` erzeugt wurden (Kosten 5),
  bitte neu erzeugen. **Ab Version 1.0 verhindert ein solcher Hash den Start.** nginx sendet
  `Referrer-Policy: same-origin`. Der Browser-Modus unter Linux
  legt Name und Port nur für den eigenen Benutzer lesbar ab. Der Import aus dem alten Planungsprogramm liest nur
  reguläre Dateien in festen Größengrenzen, bricht zu aufwendige `re:`-Muster mit einer Meldung ab und übernimmt beim
  Import eines geprüften Laufs genau dessen Ergebnis ([Geheimnisse und Benutzer](docs/betrieb.md#geheimnisse-und-benutzer)).

- **Regeln: Speichern mit Versionsstand:** Speichern zwei Planerinnen die Regeln vom selben Stand aus, überschrieb
  die zweite bisher still die Änderung der ersten. Jetzt antwortet die zweite Speicherung mit einem Konflikt
  (`409` `rules.conflict`); die Seite Regeln liest die Regeln neu und behält nur die eigenen Änderungen zum erneuten
  Speichern. `GET /api/rules` liefert dafür `revision`, `PUT` verlangt sie (Kopfzeile `If-Match` oder Feld
  `revision`), wie beim Planungsmonat ([API](docs/api.md)).

- **Export: Verstöße nach dem aktuellen Stand:** Dateiname (`-mit-verstoessen`) und erste CSV-Zeile zählen die harten
  Verstöße jetzt auf den Eingaben, wie sie beim Export sind, nicht mehr die beim Speichern des Plans gezählte Zahl.

- **Freie Sonntage höchstens 5:** Kein Monat hat mehr Sonntage; hat ein Monat weniger als eingestellt, bleiben alle
  frei. Die Doku sagt das jetzt ausdrücklich.

- **Leser-Rolle:** Die Tabelle Personen → Bereiche zeigt Lesern nur noch „dabei“ oder „nicht dabei“
  ([Nur lesen](docs/anleitung/nur-lesen.md)).

- **Regeln (Doku):** Spielraum im Wochenschnitt, Monatsobergrenze und Kalenderhalbjahr als Planungsannahmen bzw.
  Standard benannt, nicht als Norm.

- **Grenzen für Regelwerte und Importzahlen:** Regelwerte müssen endliche Zahlen sein, Stunden höchstens 168,
  Prozentwerte höchstens 100; früher gespeicherte größere Stundenwerte rechnet die Planung mit 168 Stunden. Der
  Import lehnt nicht endliche oder negative Zähler und Stunden in der Historie ab, wie es das Datenformat verlangt.

- **Leser-Rolle strenger:** Leser sehen keine Fairness-Treffer, keinen Saldo der Ausgleichsruhe und keine
  Diensthistorie der Personen mehr. Ein Test legt für jedes Feld fest, ob Leser es sehen.

## 0.54.0 (2026-12-14)

Ein Update mit dem Windows-Setup lässt keine alten Programmdateien mehr liegen, und der Bau der Flatpak- und
Desktop-Pakete wiederholt Maven-Downloads und hält sie im Cache. Am Solver, an den Regeln, an der Bewertung und am
Backend ändert sich nichts.

- **Windows-Setup: Ein Update lässt keine alten Programmdateien mehr liegen:** Wer ein neues Setup über eine
  bestehende Installation ausführte, behielt Dateien der Vorversion, etwa `app\app\app\dispofold-backend-<alt>.jar`,
  und auch die Deinstallation entfernte sie nicht. Benutzt wurden sie nicht, sie blieben nur liegen. Das Setup
  schiebt jetzt vor dem Kopieren die Ordner `app\` und `runtime\` der Vorversion beiseite und löscht sie danach;
  `daten\` und `versionen\` bleiben unberührt. Ältere Reste verschwinden mit dem nächsten Setup. Die CI installiert
  dafür das veröffentlichte 0.52.0-Setup, dann das neu gebaute darüber, und prüft: genau eine Backend-Datei, Daten
  und Versionen noch da, Selbsttest bestanden, nach der Deinstallation nichts übrig. Grenzen: Läuft das Programm
  während des Setups, bleibt es beim alten Verhalten (das Setup kopiert nur darüber). Geprüft auf dem Windows-Server
  der CI, nicht auf Windows 10 oder 11 bei Endbenutzern ([Windows: Setup](docs/betrieb.md#windows-setup)).

- **Flatpak-Bau: Maven-Downloads mit Wiederholung:** Maven Central lehnte beim Erzeugen der Quellenliste für das
  Flatpak einzelne Downloads mit „429 Too Many Requests“ ab; der Bau scheiterte dann, zuletzt bei 0.51.0 bis 0.53.0,
  und musste von Hand neu gestartet werden. `flatpak/generate-sources.sh` versucht den Maven-Schritt jetzt bis zu
  dreimal, mit 30 und 60 Sekunden Pause, die übrigen Downloads ebenso. Die CI hält außerdem die dafür geladenen
  Maven-Dateien und die Downloads des Flatpak-Baus im Cache, solange sich die Abhängigkeiten nicht ändern, und fragt
  Maven Central dann gar nicht erst. Nur Läufe auf `main` schreiben diesen Cache, Branches und Tags lesen ihn.
  Die Flatpak-Dateien bleiben dieselben. Grenzen: Ein echter Fehler im Build fällt erst nach dem dritten Versuch auf,
  einige Minuten später; ändern sich die Abhängigkeiten, kann eine längere Sperre von Maven Central den Bau
  weiterhin aufhalten.

- **Desktop-Pakete: Maven-Downloads mit Wiederholung und Cache:** Derselbe Schutz für den Bau der Linux-Pakete und
  des Windows-Setups: `scripts/desktop/package.sh` versucht den Maven-Schritt bis zu dreimal, und die CI hält die
  Maven-Dateien des Desktop-Baus im Cache, mit den Eingaben als Schlüssel. Nur Läufe auf `main` schreiben ihn,
  Branches und Tags lesen ihn. Die Pakete bleiben dieselben. Grenzen: Nach einer Änderung der Eingaben lädt der
  erste Lauf auf `main` alles neu; bis dahin laden auch Branches und Tags neu.

## 0.53.0 (2026-12-13)

Das eigene, signierte Flatpak-Repository ist live: Dispofold lässt sich daraus installieren und mit `flatpak update`
aktualisieren. Die Flatpak-Dateien zeigen ihre Screenshots in der Softwareverwaltung, und das Windows-Setup lässt
sich still deinstallieren. Am Solver, an den Regeln und an der Bewertung ändert sich nichts.

- **Flatpak: Screenshots in der Softwareverwaltung:** Die AppStream-Daten der Flatpak-Dateien zeigten für die
  Screenshots auf einen Spiegel bei Flathub, der für Dispofold keine Bilder hat. GNOME Software oder Discover
  zeigten darum keine. Jetzt stehen dort die Adressen aus der Metainfo-Datei, und der Bau prüft, dass jede antwortet.
  Grenzen: gilt ab den Flatpak-Dateien dieser Version; die schon veröffentlichten bleiben, wie sie sind.

- **Eigenes Flatpak-Repository:** Mit dieser Version veröffentlicht das Release das signierte Flatpak-Repository auf
  der Website. `flatpak install --user https://mschabhuettl.github.io/dispofold/flatpak/dispofold.flatpakref` installiert Dispofold daraus,
  danach kommen neue Versionen mit `flatpak update`. Wer aus einer Flatpak-Datei installiert hat, wechselt einmal mit
  zwei Befehlen, die Daten bleiben erhalten ([Flatpak](docs/flatpak.md#aktualisieren)). Grenzen: Das Repository hält
  die letzten drei Versionen; die Flatpak-Dateien im Release gibt es weiter, sie holen aber keine Updates.

- **Windows-Setup: stilles Deinstallieren für winget und Softwareverteilung:** Das Setup schreibt in den
  Deinstallationseintrag jetzt auch den Befehl zum stillen Deinstallieren (`QuietUninstallString`,
  `uninstall.exe /S`). Bisher öffnete `winget uninstall` das Fenster des Deinstallationsprogramms und meldete
  sofort Erfolg, ohne dass etwas entfernt wurde. Die CI deinstalliert das gebaute Setup jetzt mit `winget uninstall`
  und prüft, dass Programmordner und Eintrag weg sind. Grenzen: Installationen aus einem älteren Setup bekommen den
  Eintrag erst mit dem nächsten Setup ([Windows: Setup](docs/betrieb.md#windows-setup)).

## 0.52.0 (2026-12-13)

Der Dienstplan nennt, warum ein Plan „Entwurf (abgebrochen)“ heißt; endet die Suche am Zeitlimit, bekommen die
kürzeren Schichten danach höchstens 30 Sekunden; unter Windows behalten die Programme der Java-Laufzeit ihre
Signatur; ein eigenes Flatpak-Repository ist vorbereitet, aber noch nicht live. Ohne erreichtes Zeitlimit ändern sich
die Pläne nicht. Die 30-Sekunden-Grenze griff auf echten Daten nie, ihr Gewinn ist nur auf einem synthetischen Monat
gemessen.

- **Windows: Die Java-Programme behalten ihre Signatur:** `runtime\bin\java.exe`, `javaw.exe` und die sechs
  anderen `.exe`-Dateien der mitgelieferten Java-Laufzeit tragen wieder die Signatur der Eclipse Foundation. Bisher
  schnitt der Build sie ab (die Dateien waren rund 10 KB kürzer und als signiert markiert, ohne Signatur); die
  Anleitung behauptete das Gegenteil. Die CI prüft jetzt im installierten Programm, dass alle Programme und DLLs
  der Laufzeit eine gültige Signatur haben. Das Setup wird dadurch um etwa 80 KB größer
  ([Unsignierte Programme](docs/betrieb.md#unsignierte-programme)).

- **Eigenes Flatpak-Repository vorbereitet, noch nicht live:** Die Release-Pipeline kann neben den Flatpak-Dateien
  ein eigenes, signiertes Flatpak-Repository auf der Website veröffentlichen (unter `flatpak/`), über das
  `flatpak update` neue Versionen holt. Es bleibt aus, bis der Signaturschlüssel eingerichtet ist; bis dahin läuft
  das Release wie bisher, und die Anleitung nennt das Repository noch nicht. Die CI prüft es bei jedem Push in einer
  Testumgebung mit einem Wegwerf-Schlüssel: Installation über die `.flatpakref`, Updates über drei Releases, die
  Ablehnung einer veränderten Signatur, der Wechsel einer Installation aus einer Flatpak-Datei auf das Repository
  und der Selbsttest, in Fedora-, Debian- und Ubuntu-Containern und auf aarch64. Grenzen: Die Flatpak-Dateien im
  Release holen keine Updates aus dem Repository; wer so installiert hat, wechselt einmal von Hand. Das Repository
  hält die letzten drei Releases ([Release](docs/release.md#flatpak-repository)).

- **Der Dienstplan nennt den Grund von „Entwurf (abgebrochen)“:** Neben dem Status steht jetzt, warum der Plan so
  heißt: **mit „Stopp“ beendet**, **durch einen Neustart abgebrochen**, **Monat wieder geöffnet**, **Plan
  eingespielt** oder **von Hand begonnen**. Der Server speichert den Grund im Plan (`stopReason`, nur bei `STOPPED`);
  Änderungen an Zellen behalten ihn, das nächste Planen und das Abschließen nehmen ihn weg. Der JSON-Export enthält
  ihn, das Einspielen eines Plans behält ihn bei `STOPPED` und lässt ihn bei anderen Status weg; ein unbekannter Wert
  wird abgelehnt. Grenzen: Pläne aus früheren Versionen haben keinen Grund und zeigen nur „Entwurf (abgebrochen)“
  wie bisher. Eine ältere Version lehnt eine Plan-Datei mit `stopReason` beim Einspielen nicht ab, nimmt den Grund
  aber nicht mit. Die Druckansicht und die Übersicht der Monate nennen den Grund nicht. Die Bilder der Anleitung
  mit einem abgebrochenen Plan sind neu aufgenommen und zeigen ihn ([Planen](docs/anleitung/planen.md), [Datenformat](docs/datenformat.md#plan)).

- **Kürzere Schichten am Zeitlimit begrenzt:** Endet die Suche am Zeitlimit, bekommen die kürzeren Schichten nach den
  Diensten für das Soll und die Dienste danach höchstens 30 Sekunden, zuerst für einen Durchgang über alle Personen.
  Bisher nahm dieser Schritt dann auch die Arbeit der Schlussrunde mit und die Planung dauerte weit über das
  Zeitlimit hinaus. Auf `usage~dips~old` (freier Rechner, Startwert 1, gegen 0.51.0) mit 30 Sekunden Zeitlimit 88
  statt 118 Sekunden insgesamt; der Preis sind 61 statt 63 gegebene Dienste und 16 statt 14 Personen jenseits der
  Toleranz, der Bedarfswert bleibt gleich. Mit 60 Sekunden griff die Grenze dort nicht, der Plan ist gleich (106
  statt 109 Sekunden). Die ersten Dienste für das Soll selbst sind nicht begrenzt: Auf `usage~long~nofix~old` mit
  60 Sekunden dauerte die Planung weiter 116 Sekunden (0.51.0: 119), die Grenze griff, der Plan blieb trotzdem gleich.
  Gemessen ist der Gewinn nur auf diesem einen synthetischen Monat.
  Auf echten Daten mit erreichtem Zeitlimit war die Grenze gesetzt, wurde aber nie erreicht: Alles nach der Suche
  dauerte dort etwa 5 Sekunden, ein Schnitt kam auf echten Daten nicht vor. Dass ein Schnitt mitten im Kürzen einen
  richtigen Plan hinterlässt, belegt nur ein Test, der an jeder Stelle abbricht. Ohne erreichtes Zeitlimit bleiben
  die Pläne gleich (geprüft auf zwei Benchmark-Monaten). Das Log der Züge sagt, wenn die Grenze griff; der Hinweis
  bei „Zeitgrenze erreicht“ nennt sie.

## 0.51.0 (2026-12-12)

Korrekturen nach 0.50.0: Der Import räumt auch die Eingaben offener Monate von weggefallenen Personen und Schichten
auf, die Liste der Wünsche sagt genauer, warum ein Schichtwunsch offen bleibt, der Dienstplan zeigt eine Zelle nach
Rückgängig sofort neu, und die Bilder der Anleitung sind neu aufgenommen. Am Solver, an den Regeln und an der
Bewertung ändert sich nichts. Nicht mit echten Daten geprüft ist der Import mit mehreren offenen Monaten.

- **Import: auch Eingaben anderer Monate ohne weggefallene Personen (Backend, außerhalb der Planung):** Seit 0.50.0
  nimmt der Import aus den Plänen offener Monate die Dienste von Personen und Schichten, die die neuen Stammdaten
  nicht mehr haben. Die Eingaben (Abwesenheiten, Wünsche, Vorgaben, Dienste des Vormonats) offener Monate, die nicht
  in der Datei stehen, behielten solche Einträge aber. Jetzt verlieren auch sie diese Einträge; alles andere bleibt.
  Ein neuer Test mit synthetischen Daten prüft den erneuten Import in einen offenen Monat mit Plan in drei Fällen
  (nichts fällt weg, eine Schicht fällt weg, Personen fallen weg): Kein Dienst einer verbliebenen Person geht
  verloren, und die gespeicherte Bewertung stimmt danach mit der Auswertung überein. Grenzen: Abwesenheiten mit
  einer Abwesenheitsart, die es nicht mehr gibt, bleiben stehen; abgeschlossene Monate und ein Monat, der gerade
  geplant wird, bleiben unverändert ([Daten](docs/anleitung/daten.md)).
- **Warum Schichtwünsche offen bleiben:** Gemessen mit den Demodaten und Seed 1 bleiben 37 Schichtwünsche offen. Bei 5
  widerspricht der Wunsch einer Ausnahme der Person („nie“ oder „nur von Hand“), bei 8 braucht der Bedarf die
  Person an dem Tag in einer anderen Schicht, bei 24 ist die Person frei, die gewünschte Schicht aber schon voll
  besetzt: Eine Person mehr wäre Überbesetzung, die schwerer wiegt als jeder Wunsch, und ein Tausch kostet mehr an
  Regeln, als der Wunsch bringt. Die Liste der Wünsche (unter **Eingaben** und **Wünsche ansehen**) nennt jetzt
  für einen Schichtwunsch gegen eine Ausnahme der Person diesen Grund („gesperrt“ oder „nur von Hand“), der
  allgemeine Grund nennt die volle Besetzung als Beispiel, und die Seiten
  [Eingaben](docs/anleitung/eingaben.md#was-daraus-wurde) und [Vorführen](docs/rundgang.md) erklären es. Grenzen:
  Die Planung und die Demodaten sind nicht geändert (die Regeln stehen bis 1.0 fest); ob die Schicht an dem Tag
  wirklich voll besetzt war, prüft die Liste nicht, deshalb „etwa“.
- **Nach Rückgängig keine alte Zelle mehr:** Nach dem Setzen einer Zelle, einem Tausch oder deren Rückgängig zeigte
  der Dienstplan die Zelle noch so lange wie vorher, bis die Kennzahlen des Plans geladen waren; ein Klick in dieser
  Zeit öffnete die Auswahl für den alten Stand. Jetzt zeigt die Tabelle die neue Zelle sofort, Kennzahlen und
  Bedarfslücken kommen danach. Grenze: Nach einer Abwesenheit und ihrem Rückgängig wartet die Tabelle weiter, bis
  Plan und Kennzahlen geladen sind.
- **Toleranz in den Regeln:** Die Regeln sagen jetzt bei der Toleranz, dass Personen innerhalb von ihr auch knapp am
  Rand enden, und dass eine kleinere Toleranz die Einstellung für mehr Abstand zum Soll ist. Zwei offene Fragen zu
  den Diensten für das Soll (ein Dienst ganz im Bedarfsfenster, Abstand zum Rand der Toleranz beim Kürzen) sind auf
  synthetischen Monaten gemessen und ohne Änderung geschlossen
  ([#32](https://github.com/mschabhuettl/dispofold/issues/32),
  [#34](https://github.com/mschabhuettl/dispofold/issues/34)).
- **Bilder der Anleitung neu:** Die Bilder sind mit den Demodaten neu aufgenommen und zeigen den Reiter
  **Nach Personen** und den Menüknopf auf breiten Bildschirmen wie in 0.50.0.

## 0.50.0 (2026-12-12)

Erleichterungen aus dem Durchgehen der Wege eines Neulings und der Probe einer Vorführung: Sprünge von Person und Tag
in den Dienstplan, „Plan veraltet“ mit der Tastatur, keine verlorenen Eingaben unter **Eingaben**, eine lesbare
Planqualität, eine verständlichere Update-Frage und mehr Platz für den Plan bei 150 %. Am Solver, an den Regeln und an
der Bewertung ändert sich nichts; im Server ändert sich nur der Import (alte Pläne beim Ersetzen der Daten).

- **Planqualität lesbar:** Die Bewertung unter **Prüfen** zeigte „Qualität: Abzüge 6 689 009“, eine Zahl in
  Millionen ohne Maßstab. Jetzt nennt sie die bis zu drei Qualitätsregeln mit dem größten Anteil an den Abzügen, etwa
  „Qualität: Abzüge vor allem durch Dienstblöcke 41 %, Einzelne freie Tage 22 %, Wünsche 9 %“. Die Zahl selbst steht
  hinter dem „i“, die Rohzahl weiter im Tooltip. Planung und Bewertung sind unverändert, nur die Anzeige. Grenze: Die
  Prozente sagen, woher die Abzüge kommen, nicht ob der Plan gut ist; ob ein Plan besser ist als ein anderer, zeigt
  weiter nur der Vergleich der Zahl ([Was die Zahlen bedeuten](docs/anleitung/zahlen.md)).
- **„Plan veraltet“ mit der Tastatur:** Die Gründe des Hinweises **Plan veraltet: neu planen** standen nur im
  Tooltip und brauchten die Maus. Jetzt stehen sie hinter dem **i** neben dem Hinweis: erreichbar mit Tab, Enter
  öffnet sie, ein Bildschirmleser liest sie als Status vor, Escape schließt
  ([Planen](docs/anleitung/planen.md#hinweis-plan-veraltet-neu-planen)). Grenzen: Der Hinweis
  „Zeitgrenze erreicht“ hat seinen Grund weiter nur als Tooltip.
- **Update-Frage verständlicher:** Im Programm am eigenen Rechner sagt das Fenster einer neuen Version vor **Jetzt
  installieren** jetzt in einfachen Worten, was passiert: Dispofold lädt die neue Version herunter, sichert vorher die
  Daten und startet neu, die Seite lädt von selbst wieder; Pläne, Eingaben, Personen, Regeln und Einstellungen
  bleiben erhalten. Derselbe Satz steht unter **Einstellungen**, **Updates** über **Update installieren**. Die Bilder
  der Seite [Updates](docs/anleitung/updates.md) sind neu aufgenommen. Grenzen: Ungespeichertes meldet das Programm
  weiterhin nur unter **Regeln** und **Eingaben**.
- **Meldung nach Fixieren:** Nach **Fixieren** oder **Fixierung lösen** in der Auswahl einer Zelle sagt die Meldung
  unten jetzt „Fixiert: <Name>, <Tag>“ oder „Fixierung gelöst: <Name>, <Tag>“ statt „Geändert und gespeichert“, mit
  **Rückgängig** wie bisher. Wird mit dem Dienst auch die Fixierung geändert (eine andere Schicht gewählt), bleibt es
  bei „Geändert und gespeichert“ ([Plan bearbeiten](docs/anleitung/plan-bearbeiten.md)).
- **Kurze Daten in Hinweisen:** Die Texte zu Regeln unter **Prüfen**, in der Vorschau eines Tauschs und auf der
  Seite einer Person schreiben Tage des Planungsmonats jetzt wie der Plan, etwa „am So 31.01.“ oder „Fr 01.03.
  08:00“, statt „am 31.01.2027“. Tage außerhalb des Monats, etwa der letzte Dienst im Vormonat, stehen weiter mit
  Jahr. Grenzen: Texte, die der Server fertig schickt (ohne Code), bleiben, wie sie sind.
- **Reiter „Nach Personen“:** Der erste Reiter des Dienstplans heißt jetzt **Nach Personen** statt „Personen“,
  neben **Funktionen** und **Zeitachse**; „Personen“ ist nur noch der Menüpunkt mit der Liste der Personen. Die
  Anleitung folgt, und ihre Prüfung meldet jetzt jedes „Reiter **…**“, das keinen Reiter der Oberfläche nennt.
  Grenzen: Die Bilder der Anleitung zeigen den Reiter noch mit dem alten Namen, bis sie neu aufgenommen werden
  ([Plan bearbeiten](docs/anleitung/plan-bearbeiten.md)).
- **Bedarf nach Bereich:** Unter **Einstellungen**, **Stammdaten**, **Bedarf** stehen die Zeilen jetzt nach Bereich
  gruppiert, in der Reihenfolge der Bereiche und mit dem Bereich als Überschrift; innerhalb eines Bereichs nach Art
  der Tage (jeden Tag, Montag bis Freitag, Wochenende, Feiertage, einzelne Daten) und Anfangszeit. Bearbeiten und
  Speichern gehen wie bisher. Grenzen: Nur die Anzeige ist sortiert, die gespeicherte Reihenfolge bleibt; ein neuer
  Bedarf erscheint nach dem Speichern an seinem Platz in der Gruppe
  ([Stammdaten](docs/anleitung/stammdaten.md#bedarf)).
- **Dienstplan bei 150 % Zoom:** Den Knopf mit den drei Strichen (☰) neben dem Namen gibt es jetzt auch auf breiten
  Bildschirmen: Er klappt das Menü zu einem schmalen Streifen ein und wieder auf, das Programm merkt sich die Wahl.
  Bis 1400 Bildpunkte Breite sind die Tages- und Namensspalten des Dienstplans schmaler, die Schrift im Plan etwas
  kleiner und der Rand daneben geringer. Bei 1280 × 720 (1920 × 1080 mit 150 %) passt mit eingeklapptem Menü der ganze
  Monat ohne seitliches Blättern. Grenzen: Bei 911 × 442 (1366 × 768 mit 150 %) gewinnt der Plan mit eingeklapptem
  Menü rund 175 Bildpunkte, der ganze Monat passt dort weiter nicht; die Zahl der sichtbaren Zeilen ändert sich nicht.
  Sehr lange Namen können die Namensspalte so verbreitern, dass der letzte Tag auch bei 1280 Bildpunkten aus dem Bild
  rückt ([Überblick](docs/anleitung/index.md)).
- **Sprung zu Person und Tag:** Wie **Im Plan zeigen** in der Wunschliste führen jetzt auch andere Seiten direkt zur
  Zelle: unter **Prüfen** der Tag eines Eintrags mit Person (nach Tag gruppiert **Im Plan zeigen**) und in der Liste
  hinter einem Regel-Chip **Im Plan zeigen** neben jeder Person, auf der Seite einer Person der Tag unter **Warum dieser Dienst?** und unter **Eingaben**
  der Tag einer Abwesenheit (ihr erster Tag), Vorgabe oder eines Wunsches. Der Dienstplan öffnet sich mit der Auswahl
  auf der Zelle; ein Bereichsfilter oder eine Suche ohne die Person wird dafür aufgehoben. Mit Maus und Tastatur
  (Tab, Enter). Grenzen: Einträge ohne Person oder für den ganzen Monat haben keinen Sprung; die Adresse
  `#/plan/<Person>/<Tag>` gilt im gewählten Monat ([Plan bearbeiten](docs/anleitung/plan-bearbeiten.md)).
- **Fairness sagt, warum jemand auffällt:** Unter **Fällt auf** steht nach dem Satz jetzt der Grund, wo die Daten
  einen hergeben, etwa „Möglicher Grund: 4 Dienste davon als Vorgabe oder fixiert; 2 Wünsche danach; Dienstsperre
  für T1.“ Gezählt werden Vorgaben und fixierte Dienste dieser Art, Wünsche danach (eine Schicht dieser Art oder
  Arbeit am Wochenende oder Feiertag), Dienstsperren der Person auf anderen Diensten ihrer Bereiche (bei Wochenenden:
  an Werktagen) und bei Nächten die gewohnte Verteilung. Grenzen: Es sind mögliche Gründe aus den Daten, keine
  Erklärung der Planung; Regeln wie Familienregeln oder der Vormonat werden nicht genannt. Ohne Grund bleibt der Satz
  wie bisher, der Name führt zur Seite der Person. Die Gründe sieht nur die Planung; wer nur lesen darf, sieht die
  Sätze wie bisher ([Auswertungen](docs/anleitung/auswertungen.md)).
- **Eingaben fragt vor dem Verlassen:** Unter **Eingaben** ging Eingetipptes, das noch nicht hinzugefügt war (etwa
  im Schnellformular für Wünsche oder ein Datum in einem der Formulare), beim Wechsel der Seite oder des Monats ohne
  Nachfrage verloren. Jetzt fragt die Seite wie **Regeln** und die Bereichs-Matrix vorher nach. Leere Felder und
  Werte, die schon hinzugefügt sind (die Formulare behalten ihr Datum danach), fragen nicht. Eine geänderte Auswahl
  allein (etwa die Art einer Abwesenheit) zählt nicht als Eingabe ([Eingaben](docs/anleitung/eingaben.md)).
- **Eingaben zeigt Änderungen anderer:** Die Seite holt den Stand des Monats wie der Dienstplan von selbst, etwa alle
  30 Sekunden, solange sie im Vordergrund ist, und sofort beim Zurückkehren in den Tab; Einträge anderer Planerinnen
  und Planer und ein neuer Plan (Spalte „Im Plan“) erscheinen ohne Neuladen. Steht der Cursor in einem Feld,
  ist ein Fenster offen oder wird gerade gespeichert, wartet sie bis zum nächsten Mal; Eingetipptes bleibt. Nach
  15 Minuten ohne Eingabe hört das auf, damit die Abmeldung nach Inaktivität greift. Grenzen: Eine fremde Änderung
  kann bis zu 30 Sekunden unsichtbar sein (gleichzeitiges Speichern derselben Tage wird wie bisher erkannt und nicht
  überschrieben), und schließt jemand den Monat ab, bleiben die Formulare bis zum Neuladen da; Einträge werden dann
  abgelehnt ([Mehrere Planerinnen und Planer](docs/betrieb.md#mehrere-planerinnen-und-planer-gleichzeitig)).
- **Abgebrochene Planung im Dienstplan sichtbar:** Endet eine Planung früher (mit **Stopp** oder durch einen
  Neustart, etwa für ein Update), stand im Dienstplan bisher nur „Entwurf“, unter **Monate** dagegen „Entwurf
  (abgebrochen)“. Jetzt steht auch im Dienstplan neben **Status:** „Entwurf (abgebrochen)“, bis der Monat wieder
  geplant wird. Grenze: Das Programm speichert dafür keinen eigenen Grund; dasselbe steht wie unter **Monate** auch
  nach dem Wiederöffnen eines Monats, nach dem Einspielen eines Plans und wenn ein leerer Plan von Hand begonnen
  wurde. Ausdrucke sagen weiter „Entwurf“ ([Planen](docs/anleitung/planen.md)).
- **Alte Pläne beim Ersetzen der Daten (Backend, außerhalb der Planung):** Wurden die Stammdaten ersetzt (etwa die
  Demodaten durch eigene Daten), blieben die Pläne mit den früheren Daten gespeichert und verwiesen weiter auf
  Personen und Schichten, die es nicht mehr gab. Jetzt nimmt der Import im Server (Datei, Demodaten,
  Import-Erweiterung) aus den Plänen offener Monate die Dienste und Tage von Personen und Schichten, die die neuen
  Stammdaten nicht mehr haben, und bewertet den Rest mit der bisherigen Bewertung neu. Sonst ändert sich am Import und
  an der Planung nichts: Ein erneuter Import aus derselben Quelle lässt einen Plan stehen, bis auf die Personen und
  Schichten, die weggefallen sind, und abgeschlossene Monate bleiben, wie sie sind. Grenzen: Bleibt in einem Plan
  nichts übrig, zeigt der Dienstplan „noch kein Plan“, unter **Monate** steht aber weiter der bisherige Status. Der
  Plan eines Monats, der während des Imports gerade geplant wird, bleibt, wie er ist. Eingaben (Abwesenheiten,
  Wünsche, Vorgaben) von Monaten, die nicht in der Datei stehen, bleiben unverändert, auch mit Personen, die es nicht
  mehr gibt ([Daten](docs/anleitung/daten.md)).

## 0.49.0 (2026-12-12)

Zwei Korrekturen: Unter Linux öffnet das Programm im Programmfenster statt im Browser (auf echter Grafikhardware nicht
gemessen), und nach den Diensten für das Soll übernimmt die Planung die kürzeren Schichten, die den Plan besser
machen. Vor dem Release wurde die Planung mit echten Daten geprüft, die Prüfung ist bestanden; die Daten und Zahlen
daraus stehen nicht im Repository.

- **Linux startet im Programmfenster:** Das deb, das rpm und das AUR-Paket öffneten die Oberfläche bisher immer im
  Standardbrowser, auch auf Rechnern mit Grafikkarte. Jetzt erscheint sie im Programmfenster, und nur wenn nachweisbar
  in Software gerendert würde (kein Render-Node unter `/dev/dri`, keiner, den der Benutzer öffnen darf, oder Mesa per
  `LIBGL_ALWAYS_SOFTWARE` bzw. `GALLIUM_DRIVER=llvmpipe`/`softpipe` auf Software gestellt), im Browser wie bisher
  (Chromium-Browser im App-Modus). Den Grund nennt eine Zeile auf stderr. Neu ist `--browser`, das den Browser
  erzwingt; `--window` erzwingt weiter das Fenster. Windows, macOS und das Flatpak (immer im Fenster) bleiben, wie sie
  sind ([Desktop-Modus](docs/desktop.md)). Gemessen nur ohne GPU (Xvfb, Planansicht mit 154 Zeilen): WebKitGTK
  scrollt mit rund 35 Bildern je Sekunde, Chromium mit 60; das ist der Fall, in dem weiter der Browser kommt. Das
  Zeichnen auf echter Grafikhardware ist nicht gemessen (kein Rechner mit GPU für die Messung). Wer das Fenster dort zu
  langsam findet oder den Browser vorzieht, kommt mit `dispofold --browser` zum Browser zurück.
- **Fenster unter Linux mit GPU beschleunigt:** Das Programm setzte für jedes Fenster unter Linux, auch im Flatpak,
  `WEBKIT_DISABLE_DMABUF_RENDERER=1`. Das schaltet in WebKitGTK die Grafikbeschleunigung ab (2.52: Richtlinie
  „never“ statt „always“), das Fenster zeichnete also auch mit Grafikkarte in Software. Jetzt setzt es die Variable
  nur noch bei Software-Rendering, wo sie der schnellere Weg ist (ohne sie dort 7 statt 35 Bilder je Sekunde beim
  Scrollen). Bleibt das Fenster mit einem Grafiktreiber leer, hilft `WEBKIT_DISABLE_DMABUF_RENDERER=1 dispofold`
  oder `dispofold --browser`. Auf echter Grafikhardware ist auch das nicht geprüft.
- **Kürzer nach dem Dienst für das Soll:** Wer nach der Planung einen Dienst für das Soll bekommt, kann damit so weit
  innerhalb der Toleranz liegen, dass eine kürzere Schicht an einem anderen seiner Dienste den Plan besser macht; die
  Auswertung der kürzeren Schichten (`GET .../shorter`) meldete das nach einer Planung als `better`. Hat die Planung
  Dienste für das Soll gegeben, übernimmt sie jetzt danach jede kürzere Schicht und jeden freien Tag, der den Plan
  besser macht, nach den Regeln der Schlussrunde und bei allen Personen (eine kürzere Schicht kann einer anderen
  Person eine kürzere erlauben), und gibt danach wieder Dienste für das Soll, bis sich nichts mehr ändert. Gemessen
  auf synthetischen Monaten mit „normal“: auf vier von sechs Läufen mit gebundenem Bereich dieselben Kennzahlen wie
  0.48.0, auf zwei je eine Schicht 4 Stunden kürzer; auf einem Nutzungsmonat 22 Stunden weniger über dem Minimum, auf
  einem anderen ein Dienst mehr für das Soll. Bedarfswert und Stunden über der Höchstbesetzung bleiben gleich.
  Gleicher Stand und Startwert geben weiter denselben Plan, teils aber andere Pläne als 0.48.0
  ([Regeln](docs/regeln.md)).
  Was die Prüfung mit echten Daten nicht abdeckt: Kein Lauf erreichte das Zeitlimit (dann dauert der Schritt länger,
  siehe Regeln), keiner lief ohne gegebene Dienste, keine Kürzung führte zu einem freien Tag und keine Planung brauchte
  eine zweite Runde mit Diensten für das Soll. Die Erweiterung auf alle Personen kam nach der Durchsicht des Codes und
  hatte keine eigene. Offen ist, ob das Kürzen Abstand zum Rand der Toleranz halten soll
  ([#34](https://github.com/mschabhuettl/dispofold/issues/34)).

## 0.48.0 (2026-12-12)

Eine Korrektur an der Planung: Eine gründlichere Planung lässt nicht mehr Personen weit unter ihrem Soll als eine
normale. Vor dem Release wurde die Planung mit echten Daten geprüft, die Prüfung ist bestanden; die Daten und Zahlen
daraus stehen nicht im Repository. An Regeln, Bewertung, Import und Oberfläche ändert sich nichts.

- **Dienste für das Soll nach der Planung:** Wer nach einer Planung mehr als die Toleranz unter seinem skalierten Soll
  liegt, bekommt an einem freien Tag einen Dienst, den nach der Bewertung besten, sofern keine harte Regel und der
  Bedarf nicht leiden: Der Dienst führt in keinem Bedarfsabschnitt seines Bereichs über die Höchstbesetzung und
  berührt mindestens einen, ein Teil seiner Stunden kann außerhalb jedes Abschnitts liegen (auf einem Nutzungsmonat 6
  von 10 Stunden). Wer am weitesten darunter liegt, kommt zuerst. Bisher nahm die Suche solche Dienste heraus, weil
  eine Stunde über dem Mindestbedarf mehr kostet als die Stunden knapp jenseits der Toleranz, und eine gründlichere
  Planung nahm mehr heraus: Personen, die nur in einem Bereich arbeiten dürfen, dessen Minimum ihr skaliertes Soll
  nicht hergibt, lagen nach „sehr gründlich“ teils öfter weit unter dem Soll als nach „normal“. Gemessen auf
  synthetischen Monaten mit 12 an einen Bereich gebundenen Personen, Startwerte 1 bis 3: jenseits der Toleranz vorher
  10 von 12 (kleiner Monat, normal und sehr gründlich 9 bis 10), 1 bis 3 (Demo, normal) und 9 bis 11 (Demo, sehr
  gründlich), nachher in allen Läufen 0. Personen mehr als 8 h unter dem skalierten Soll auf dem Demo-Monat: normal 3
  bis 4 vorher, 1 bis 3 nachher; sehr gründlich 9 bis 12 vorher, 0 bis 1 nachher. Bedarfswert und Stunden über der
  Höchstbesetzung bleiben gleich, die Dauer ändert sich nicht erkennbar; der weiche Wert wird schlechter und die
  Stunden zwischen Mindest- und Höchstbesetzung steigen (gewollt), auf einem Nutzungsmonat auch die Dienste auf einer
  für die Person neuen Schicht um 1 bis 2. „Sehr gründlich“ lief nur auf den Monaten mit gebundenem Bereich, Tabelle
  in den Regeln.
  Das Log zählt die gegebenen Dienste (`duties given for the target`). Gleicher Stand und Startwert geben weiter
  denselben Plan, aber andere Pläne als 0.47.0 ([Regeln](docs/regeln.md)).

## 0.47.0 (2026-12-10)

Bereit für eine Vorführung vor Planenden: Der Weg vom ersten Start bis zum gesicherten Monat ist mit den Demodaten
im Desktop-Programm (Linux, mit 4 Kernen) und am Server (Docker) mit der Stoppuhr durchgespielt, auf 1920x1080 und
1366x768, bei 100 % und 150 %. Behoben ist, was dabei hakte. Am Solver, an den Regeln, an der Bewertung und am
Import ändert sich nichts.

- **Vorführen in 15 Minuten:** Eine neue Seite der Dokumentation ([docs/rundgang.md](docs/rundgang.md)) führt
  in 13 Schritten durch die Vorführung mit den Demodaten: was man klickt, ein Satz dazu, die Dauer, was bei fehlendem
  Netz, langem Planen oder einem falschen Klick zu tun ist, und Antworten auf die drei häufigsten Fragen (wo die
  Daten liegen, wie die Wünsche hineinkommen, was bei einer Krankmeldung nach dem Abschluss geschieht).
- **Wünsche ansehen:** Im Dienstplan listet **Wünsche ansehen** alle Wünsche des Monats mit dem Ergebnis (erfüllt,
  nicht erfüllt mit Grund, nicht gezählt), filterbar nach Person; **Im Plan zeigen** springt zur Zelle, auch mit der
  Tastatur.
- **Demodaten planen in unter einer Minute:** Mit den Demodaten nimmt **Planen** die 250 000 Schritte der
  Gründlichkeit „schnell“, solange unter Regeln „normal“ eingestellt und keine Schrittzahl eingetragen ist; die Zeile
  über dem Plan und die Regeln sagen das dazu. Gemessen auf 4 Kernen: 44 Sekunden im Desktop-Programm, 47 am Server,
  **Verbessern** 40 (vorher 4 bis 4,5 Minuten). Das ist dieselbe Schrittzahl, die das Feld unter **Erweitert** schon
  schickt; der Solver ist unverändert.
- **Demodaten mit Gewohnheiten:** Die Monate der Historie tragen die Dienste je Schicht, die Schichten ihren Anteil
  an der Historie. Damit zeigt die Seite einer Person ihre **Gewohnten Schichten**, und die Regel „Gewohnte
  Schichten“ zählt in den Demodaten. Unter **Stammdaten** heißt die Quelle „Demodaten (erfunden)“ statt „synthetic“.
  Das Beispiel der Anleitung und seine Bilder sind neu aufgenommen (die Krankmeldung ist jetzt die von Rosa
  Erleneder am 19. und 20.).
- **Programmfenster:** Es öffnet höchstens so groß wie der Arbeitsbereich des Bildschirms, mindestens 800x400.
  Auf 1366x768 oder bei 150 % öffnete es bisher 1400x900, mit der Titelleiste oberhalb des Bildschirms. Unter Linux
  geprüft; unter Windows abgeleitet, nicht gesehen.
- **Auswahl einer Zelle in einem niedrigen Fenster:** Sie öffnet über der Zelle, wenn unten kein Platz ist (ein
  niedriges Fenster, ein Beamer bei 150 %), statt aus dem Bild zu laufen; neu geprüft in `check:phone`.
- **Kürzel in Regeltexten:** Die Texte der Treffer im Tausch-Fenster, unter **Prüfen** und auf der Seite einer
  Person nennen die Schicht mit ihrem Kürzel (A2) statt mit ihrer internen Id, auch die Schicht davor, von der und
  auf die gewechselt wird.
- **Wünsche schnell erfassen:** Die Meldung nach dem Speichern nennt, was gespeichert ist, etwa „Wünsche für …
  gespeichert: Schicht V2 Transport spät 11:30 am 28.“, denn die Felder sind danach leer.
- **Roadmap und Mitmachen:** Eine öffentliche Roadmap ([docs/roadmap.md](docs/roadmap.md), englisch), eine Seite
  zu Plänen, Fehlern und Wünschen ([docs/mitmachen.md](docs/mitmachen.md)), [CONTRIBUTING.md](CONTRIBUTING.md) und
  Formulare für Fehler und Wünsche auf GitHub, mit der Bitte, nie echte Daten anzuhängen. Die Issues und
  Meilensteine auf GitHub führen, was offen ist; was die Vorführprobe offen ließ, steht dort (Meilenstein 0.48.0).

## 0.46.0 (2026-12-09)

Die Wege eines Neulings zu Ende durchgegangen, im Desktop-Programm (Linux) und am Server (Docker): eine Sicherung
zurückholen, auch aus einer älteren Version, das Update des Desktop-Programms, der Dienstplan nur mit der Tastatur,
neu planen um fixierte Zellen und ein Import aus dem alten Planungsprogramm bis zum geprüften und exportierten Monat.
Behoben ist, was dabei hakte. Am Solver, an den Regeln, an der Bewertung und am Import ändert sich nichts.

- **Dienste tauschen in einem Schritt:** In der Auswahl einer Zelle steht **Tauschen …**; danach die Zelle der
  anderen Person wählen, am selben oder an einem anderen Tag. Das Fenster **Dienste tauschen** zeigt die Zellen, die
  sich ändern, die Stunden beider Personen gegen ihr Ziel und die Regelverstöße, die dazukämen oder wegfielen.
  **Tauschen** speichert beide Seiten zusammen, die Zellen sind danach fixiert, ein **Rückgängig** nimmt beides
  zurück. Alles geht mit der Tastatur, Escape bricht ab. API: `POST .../swap`, `.../swap/preview` und
  `.../swap/undo`; mit `expected` und `expectedOther` lehnt der Server einen Tausch ab, wenn jemand eine der Zellen
  inzwischen geändert hat (`409` `plan.cellConflict`), was sich nicht tauschen lässt, nennen die Codes `swap.*`
  ([docs/api.md](docs/api.md)).
- **Dienstplan aktualisiert sich selbst:** Solange die Seite im Vordergrund ist, holt der **Dienstplan** etwa alle
  30 Sekunden den Stand des Monats, so dass man Änderungen anderer Planender ohne Neuladen sieht. Nicht während eine
  Auswahl, ein Fenster oder ein Tausch offen ist oder in einem Feld getippt wird; nach 15 Minuten ohne Eingabe hört
  es auf, damit die Abmeldung nach Inaktivität weiter greift.
- **Passwörter:** Beim ersten Start, beim Entsperren und im Fenster von `--change-password` gibt es **Passwort
  anzeigen** und eine Prüfung schon beim Tippen (mindestens 12 Zeichen, Wiederholung gleich). Die Anmeldung im
  Browser hat ebenfalls **Passwort anzeigen**.
- **Sichern:** Die Seite sagt, dass Datensatz und Plan keine vollständige Sicherung sind: Der Datensatz enthält
  Stammdaten und Eingaben, aber keine Pläne, keine abgeschlossenen Monate und keine Regeln. Sie nennt den Weg zur
  vollständigen Sicherung (Desktop: die Ordner `daten` und `versionen` kopieren, Server: die IT sichert die
  Datenbank). Die Anleitung hat dazu eine Tabelle, was welche Datei enthält
  ([Was die Dateien enthalten](docs/anleitung/daten.md#was-die-dateien-enthalten)).
- **Datensatz einer anderen Version:** Eine Datensatz-Datei in einem anderen Format oder einer anderen Version des
  Formats lehnt schon **Einlesen** ab, nicht erst **Übernehmen**. Die Meldung nennt die Version der Datei und was zu
  tun ist (neuere Datei: zuerst Dispofold aktualisieren; ältere: mit der Version einlesen, aus der sie stammt, dann
  aktualisieren).
- **Update während einer Planung:** Läuft gerade eine Planung, fragt das Desktop-Programm vor dem Installieren eines
  Updates nach, denn der Neustart bricht sie ab; der Stand bis dahin bleibt als „Entwurf (abgebrochen)“. Die
  Anleitung sagt, was beim Update mit offener Arbeit geschieht.
- **Tastatur im Dienstplan:** Strg+Z im Plan nimmt die letzte Änderung zurück wie **Rückgängig** in der Meldung, auch
  wenn die Meldung schon verschwunden ist. In der Auswahl einer Zelle wechseln auch die Pfeiltasten auf und ab
  zwischen den Knöpfen.
- **Fixierte Dienste und Abwesenheiten:** Liegt eine Abwesenheit auf einem fixierten Dienst oder einer Vorgabe, sagen
  die Auswahl der Zelle und **Prüfen**, dass Neu planen diesen Dienst nicht ändert und der Konflikt bleibt, bis er
  entfernt ist. Dasselbe sagt die Meldung, wenn man unter **Eingaben** eine solche Abwesenheit hinzufügt,
  mit dem Ort, an dem der Dienst entfernt wird (Dienstplan oder **Vorgaben**).
- **Planen nach einem Import:** Die Frage, wie geplant werden soll, kommt nur, wenn der Plan Dienste von Personen
  hat, die es in den Daten gibt. Nach einem echten Import fragte sie bisher wegen der Dienste der Demodaten.
- **Kleineres:** Die Meldung nach einer Änderung im Plan endet nicht mehr mit zwei Punkten.

## 0.45.0 (2026-12-08)

- **Arch Linux:** Das Desktop-Programm gibt es als AUR-Paket `dispofold-bin` für x86_64 und aarch64:
  `yay -S dispofold-bin`. Es nimmt die deb-Dateien des Release und prüft sie mit ihren Prüfsummen; PKGBUILD und
  `.SRCINFO` liegen unter `packaging/aur/dispofold-bin/`, `tools/aur/update-pkgbuild.sh` stellt sie auf jedes neue
  Release um ([Arch Linux](docs/betrieb.md#arch-linux-aur)).
- **Updates aus der Paketverwaltung:** Liegt im Programmordner die Datei `PACKAGE_MANAGER` (das AUR-Paket legt sie
  an), aktualisiert sich das Programm wie im Flatpak nicht selbst: keine Frage nach der Update-Suche, keine Suche,
  kein Download, keine Update-Datei, und es startet immer die Version des Pakets, nie eine selbst installierte aus
  dem Benutzerordner. Unter **Einstellungen > Updates** steht der Befehl für das Update (`yay -Syu dispofold-bin`).
  Das Flatpak verhält sich wie bisher. Am Solver, an den Regeln und an der Planung ändert sich nichts.

## 0.44.0 (2026-12-08)

Ein Durchgang für die erste Vorführung vor Planenden: die Wege eines Neulings im echten Programm durchgegangen und
das behoben, was dabei hakte. Am Solver, an den Regeln, an der Bewertung und am Import ändert sich nichts.

- **Wünsche schnell erfassen:** Unter **Eingaben** steht oben ein Formular für Wünsche, die als Text kommen: Person
  durch Tippen finden, Tage als `3, 5, 12-14` schreiben, Dienstwunsch wählen, Eingabetaste. Alles einer Person wird
  in einem Zug gespeichert und mit einem **Rückgängig** zurückgenommen. Für zehn Personen mit je zwei freien Tagen und
  einem Schichtwunsch sind es statt 90 Mausklicks und 240 Tasten einer und 241 Tasten, geschätzt 69 statt 166
  Sekunden. In der Liste der Wünsche gibt es **Ändern** und **Entfernen**.
- **Was aus den Wünschen wurde:** Die Liste zeigt je Wunsch **erfüllt**, **nicht erfüllt** oder **nicht gezählt** mit
  dem Grund (Vorgabe am Tag, Abwesenheit, mehr Wünsche als das Limit, Bedarf oder Regeln gingen vor) und die Zahl der
  erfüllten Wünsche; unter **Prüfen** steht sie bei den Kennzahlen.
- **Mehrere Planende am Server:** Ändert jemand eine Zelle, die eine andere Person inzwischen geändert hat, wird die
  Änderung abgelehnt (`409` `plan.cellConflict`, mit dem Feld `expected` in `PUT .../cells`) und die Seite lädt den
  aktuellen Stand, statt still zu überschreiben. Läuft eine Planung oder ist der Monat abgeschlossen, zeigt die Seite
  das nach einer Ablehnung und beim Zurückkehren in den Tab. Was gleichzeitig geht und wo die Grenzen liegen, steht in
  [docs/betrieb.md](docs/betrieb.md#mehrere-planerinnen-und-planer-gleichzeitig).
- **Zellen im Dienstplan:** Eine von Hand gesetzte Zelle lässt sich mit **Rückgängig** zurücknehmen.
- **Erster Start unter Windows:** Der Schnellstart zeigt die Warnungen von Browser und SmartScreen mit Bildern und den
  Klicks, die Prüfsumme in PowerShell und empfiehlt das portable ZIP, wo nichts installiert werden darf. Die Bilder
  sind nachgezeichnet, nicht aufgenommen.
- **Kleineres:** Unter **Daten** steht beim **Sichern** der Export vor dem Import. Die Auswahl einer Zelle erklärt
  **Fixieren**. Das Suchfeld im Dienstplan zeigt seinen ganzen Text. Wird ein Monat geplant, dessen Vormonat noch
  offen ist, steht dabei, dass der Vormonat erst nach dem Abschluss ganz zählt. Die Ordnerwahl erklärt, wie man einen
  Ordner öffnet und speichert. Die Anleitung nennt die Planungsdauer ehrlich (drei bis sieben Minuten mit den
  Demodaten) und die Personenfelder auf **Eingaben** eindeutig.

## 0.43.1 (2026-12-02)

- **Kürzere Schichten (`GET .../shorter`):** Ein Versuch, den die Schlussrunde wegen des Solls nicht übernimmt (nur
  weich besser, die Person rutscht dabei weiter über die Toleranz unter ihr skaliertes Soll), zählt jetzt als eigener
  Ausgang `target` statt als `better`.
- **Import aus dem alten Planungsprogramm, Sonderdienste auf nicht übernommenen Schichten:** Ein Sonderdienst auf
  einer Schicht, die nicht übernommen wird (etwa eine Schulung), nimmt seine Zeiten dem geplanten Dienst weg. Der
  geplante Dienst zählt nur die Minuten daneben; deckt der Sonderdienst ihn ganz ab, gilt an dem Tag kein Dienst. Seit
  0.43.0 blieb der geplante Dienst ganz stehen.

## 0.43.0 (2026-12-02)

- **Soll in der Schlussrunde:** Die Schlussrunde nach der Suche übernimmt keine Änderung mehr, die nur den weichen
  Wert besser macht und eine Person dabei weiter als vorher über die Toleranz unter ihr skaliertes Soll drückt. Bisher nahm sie
  Personen am Rand der Toleranz ganze Dienste weg, weil das innerhalb der Toleranz bei den Sollstunden nichts kostet.
  Findet keine einzelne Änderung mehr etwas, gibt sie einen Dienst ganz von einer Person über dem Soll an eine Person
  unter dem Soll weiter (gleicher Tag, gleiche Schicht). Auf den synthetischen Monaten liegen statt 32 bis 44 nur
  noch 3 bis 4 Personen mehr als 8 Stunden unter dem skalierten Soll, der weiche Wert ist um rund ein Drittel besser,
  Bedarf und Dienste ab 12 Stunden bleiben gleich; die Planung dauert etwa ein Siebtel länger
  ([Regeln](docs/regeln.md)). Das Log zählt die Schlussrunde mit (`refused for the target`, `transfers`). Gleicher
  Stand und Startwert geben weiter denselben Plan, aber andere Pläne als 0.42.0.
- **Import aus dem alten Planungsprogramm, Istplan:** Abwesenheiten und Sonderdienste kommen nur noch aus dem Istplan. Der
  ursprüngliche Plan eines später geänderten Eintrags (etwa Urlaub unter einer Krankmeldung) nahm sonst Dienste der
  Historie weg.
- **Import aus dem alten Planungsprogramm, Sonderdienste:** Jeder Sonderdienst zählt mit seinen eigenen Zeiten, auch geteilte
  Dienste, statt als ganzer Dienst zu den Standardzeiten seiner Schicht, und ersetzt den geplanten Dienst des Tages
  nicht mehr. Beide zählen ihre eigenen Minuten für die Stunden der Historie und den Bedarf aus der Historie; der
  längste ist der Dienst des Tages.
- **Import aus dem alten Planungsprogramm, Krankmeldung:** Die Abwesenheitsart für Krankmeldungen ist nach dem Import markiert,
  so schlägt „Abwesenheit eintragen“ im Dienstplan sie vor (Kürzel `K`, `KR`, `KS`, `KH`, ein Name mit „Krank“ oder
  die neue Liste „Krankmeldung“ der Zuordnung). Ohne eine solche Art warnt der Import.
- **Import aus dem alten Planungsprogramm, ohne Mindestbedarf:** Gibt es für keinen Bereich einen Mindestbedarf, warnt
  „Übernehmen“ mit der Option und ihrem Wert, die zu ändern ist, und fragt vor dem Übernehmen nach.
- **Import aus dem alten Planungsprogramm, neue Bereiche:** „Bedarf neuer Bereiche aus den letzten Monaten“ ist für neue
  Einstellungen an. Gespeicherte Einstellungen behalten ihren Wert (ohne gespeicherten Wert aus). Auf Ordnern ohne
  neuen Bereich ändert die Option nichts.

## 0.42.0 (2026-12-02)

- **Flatpak:** Das Desktop-Programm gibt es für Linux auch als Flatpak, `dispofold-<version>-x86_64.flatpak` und
  `dispofold-<version>-aarch64.flatpak` mit eigener Prüfsummendatei (App-ID `io.github.mschabhuettl.Dispofold`,
  Laufzeit GNOME 51 von Flathub). Gebaut wird es ganz aus den Quellen und ohne Netz; die CI baut, prüft
  (`flatpak-builder-lint`) und startet es bei jedem Push in einer leeren Installation mit dem Selbsttest. In der
  Sandbox hat das Programm kein Netz und keinen Zugriff auf den Benutzerordner: Exporte gehen in „Downloads“,
  Importe und Ordner über den Dateidialog, die Daten liegen unter `~/.var/app/io.github.mschabhuettl.Dispofold/`.
  Die Oberfläche erscheint dort immer im Programmfenster. Das Programm aktualisiert sich im Flatpak nicht selbst:
  Unter „Einstellungen“, „Updates“ steht, wie eine neue Version kommt, und die Update-Aufrufe antworten mit
  `desktop.update.flatpak`. Anleitung und die Schritte einer Einreichung bei Flathub: docs/flatpak.md. Pläne und
  Planung ändern sich nicht.

## 0.41.0 (2026-12-01)

- **Schlussrunde:** Nach den Zügen der Suche probiert die Planung jeden Tag mit Dienst der Reihe nach gegen jede
  Schicht und frei und übernimmt je Tag die beste Änderung, die den Plan besser macht; danach Runde um Runde die Tage
  der geänderten Personen und um die geänderten Tage, bis eine Runde nichts mehr findet; ab der Zugzahl von gründlich
  auch die freien Tage. Die Suche kommt an jedes Paar aus Tag und Schicht nur etwa einmal und ließ so bessere einzelne
  Änderungen liegen, etwa kürzere Schichten. Auf den synthetischen Monaten mit voller Größe wird der weiche Wert um 5
  bis 15 % besser, der Bedarfswert gleich oder besser, und keine kürzere Schicht macht einen Dienst mehr besser; die
  Planung dauert dort etwa ein Zehntel länger (Zahlen in docs/regeln.md). Gleiche Daten und gleicher Startwert geben
  weiter denselben Plan, aber andere Pläne als 0.40.0. Das Log zählt die Schlussrunde mit (Runden, Versuche,
  Änderungen).

## 0.40.0 (2026-12-01)

- **Was kürzere Schichten verhindert:** `GET /api/plans/{month}/shorter` (nur für Planer) probiert auf dem
  gespeicherten Plan für jeden Dienst jede kürzere Schicht seines Bereichs und den freien Tag, mit dem Rest des Plans
  wie er ist und der vollen Bewertung, und zählt je Längenklasse, was jeden Versuch abhält: nicht wählbar, Lücke,
  harte Regel (welche), schlechter (welche Regel am meisten), gleich oder besser. Nur Zählungen und Regel-Kennungen,
  keine Personen, Schichten oder Tage (docs/api.md). Die Planung ändert sich nicht.

## 0.39.0 (2026-12-01)

- **Bereich und Tag neu besetzt, mit den Gewohnheiten:** Bei gleicher Besetzung wählt der Zug nach den Gewohnheiten
  der Person (neue Schicht, neue Länge, seltene Schicht, Dienst nur von Hand), und jeder geänderte Dienst wird vor dem
  Zug gegen die harten Regeln geprüft. Auf den synthetischen Monaten gibt er meist weniger 12-h-Dienste an Personen
  ohne 12 h, weniger neue Schichten und weniger Einzeldienste als 0.38.0, bei etwa gleichem Bedarfswert über alle
  Läufe; die Suche ist dort etwa ein Sechstel schneller, auf anderen Daten weniger (Zahlen in docs/regeln.md). Pläne
  mit Bereichen mit beiden Arten von Fenstern ändern sich beim nächsten Planen, andere nicht.
- **Züge im Log:** Die einfache Änderung, die der Zug nach fünf erfolglosen Versuchen gibt, zählt als eigene Art
  (`fallback`) statt als Änderung, und die Versuche des Zugs werden nach ihrem Ausgang gezählt.

## 0.38.0 (2026-11-30)

- **Bereich und Tag neu besetzt:** Hat ein Bereich Fenster mit Höchstbesetzung gleich der Mindestbesetzung neben
  Fenstern mit Spielraum, hat die Suche dort einen Zug, der die Dienste des Bereichs an einem Tag zusammen neu
  besetzt (die Personen dort und bis zu drei freie). Er kommt nur, wenn er die Besetzung des Bereichs senkt, und
  ändert dann nur die Dienste, die dafür nötig sind, meist einen Dienst aus dem Abschnitt über der Höchstbesetzung
  und eine Person, die den Teil übernimmt, der sonst eine Lücke wäre. Zwischen gleich guten Besetzungen wählt die
  volle Bewertung. Auf den synthetischen Monaten mit festen Senken und vom Startplan mit Lücken sinkt die
  Überbesetzung deutlich, mit festen Fenstern in Folge und mit mehr Bedarf mal mehr, mal weniger; Einzeldienste
  werden meist mehr (Zahlen in docs/regeln.md). Der Zug hat eine eigene Zählung im Log. Monate ohne einen solchen
  Bereich planen genau wie 0.37.0, andere Pläne ändern sich beim nächsten Planen.

## 0.37.0 (2026-11-30)

- **Übergabe-Zug wieder entfernt:** Der Zug aus 0.36.0, der einen Dienst aus einem festen Fenster über der
  Höchstbesetzung nimmt, senkte die Überbesetzung auf allen synthetischen Monaten, auf anderen Daten stieg sie damit
  aber, und nach dem ersten Plan ohne Lücken sank sie dort nicht mehr. Keine der synthetischen Varianten (feste
  Fenster in Folge, mehr Bedarf, Startplan mit Lücken; der Monat mit festen Senken mit 3 Startwerten, siehe
  docs/regeln.md) hat das nachgestellt. Die Suche hat wieder genau die Züge von 0.35.1: gleiche Daten, gleicher
  Startwert und gleiches Budget geben wieder die Pläne von 0.35.1; Pläne aus 0.36.0 mit Bereichen mit beiden Arten von
  Fenstern ändern sich beim nächsten Planen.
- **Züge im Log:** Am Ende jeder Planung stehen im Log je Art des Zugs (Änderung, Tausch, Zusammenlegen) die Zahl der
  ausgewählten Züge, der genommenen Schritte und der Schritte mit besserem Bedarf, für die ganze Suche und ab dem
  ersten Schritt ohne Lücke. Nur Zählungen, keine Daten.

## 0.36.0 (2026-11-29)

- **Überbesetzung in festen Fenstern:** Hat ein Bereich Fenster mit Höchstbesetzung gleich der Mindestbesetzung neben
  Fenstern mit Spielraum, blieb oft genau eine Person zu viel im festen Fenster: Ein langer Dienst, der das Fenster
  mit Spielraum deckt, reichte hinein und wurde dort gebraucht, weil `overMinimum` das Fenster mit Spielraum am
  Minimum hält. Ein neuer Zug der Suche nimmt einen solchen Dienst aus dem Abschnitt über der Höchstbesetzung (andere
  Schicht oder frei) und lässt, wo sonst eine Lücke entstünde, im selben Zug eine freie Person desselben Bereichs am
  selben Tag den Teil übernehmen. Im synthetischen Monat dazu (siehe docs/regeln.md) sinken die Stunden über der
  Höchstbesetzung von 12,75 und 14,25 auf 4,25 und 3,25 (Startwert 1 und 2); in diesem synthetischen Monat lag der
  Rest fast ganz an festgelegten Diensten, auf anderen Daten muss das nicht so sein. Weil der Bedarf vor der Qualität
  geht, kann das Blöcke kosten (im großen synthetischen Monat mehr Einzeldienste). Pläne ohne einen Bereich mit beiden
  Arten von Fenstern bleiben genau gleich, andere Pläne ändern sich beim nächsten Planen.
- **Monate der Gewohnheit immer in den Regeln:** Die Schnittstelle zeigt `habitMonths` auch dann mit dem wirksamen
  Wert (Standard 4), wenn keiner gespeichert ist. Der Standard wird nicht mehr als Wert gespeichert: Wer die Regeln
  speichert oder nach einem anderen Wert wieder 4 wählt, macht damit keine Pläne veraltet. Wer 4 unter 0.35
  gespeichert hat, sieht seine Pläne nach dem nächsten Speichern einmal veraltet.

## 0.35.1 (2026-11-29)

- **Kurze Historie nach der ganzen Historie:** Ob eine Person weniger als 10 Dienste hat (dann zählt nur eine Länge
  über der längsten als ungewohnt), entscheidet wieder die ganze Historie, nicht die gezählten Monate. Wer genug
  Dienste hat, aber in den gezählten Monaten nur wenige (Teilzeit, Rückkehr), bekommt die vollen Regeln mit den
  Schichten und Längen dieser Monate; ohne Dienst darin die ganze Historie.

## 0.35.0 (2026-11-29)

- **Gewohnheit aus den letzten … Monaten:** Unter Regeln bei **Gewohnte Schichten je Person** (Standard 4, 1 bis 12).
  Die Regeln **Ungewohnte Schicht** und **Ungewohnte Dienstlänge** und die Regel für eine kurze Historie (weniger als
  10 Dienste) zählen nur die Dienste dieser Monate vor dem Planungsmonat: Wer vor einem Jahr Dienste von 12 Stunden
  hatte, seither nicht, gilt dafür nicht mehr als gewohnt. Ohne Dienst in diesen Monaten zählt die ganze Historie.
  Eine Änderung macht geplante Monate veraltet. Die Seite der Person nennt die gezählten Monate.
- **Dienste der Historie je Monat:** Die Import-Erweiterung schreibt die Dienste je Person auch je Monat
  (`dutyHistory.months`, siehe docs/datenformat.md). Daten aus einem Einlesen davor haben keine Monate; für sie
  zählen alle Monate wie bisher, ihre Pläne bleiben gleich. Wer die Regeln speichert, speichert die Monate
  mit, danach gelten geplante Monate als veraltet.

## 0.34.0 (2026-11-28)

- **Planung, die ihre Tauschpaare unterwegs verliert:** Verschwinden während der Planung die Paare beweglicher
  Zellen am selben Tag, die ihre Dienste tauschen können (etwa wenn die Planung die Dienste der wenigen beweglichen
  Zellen wegnimmt), gibt der Tausch nach einer festen Zahl erfolgloser Versuche in Folge für den Rest der Planung auf,
  statt bis zur Zeitgrenze nach einem Partner zu suchen. Pläne mit genug Tauschpaaren bleiben gleich.
- **Sehr gründlich:** Die 10 000 000 Schritte entscheiden, das Zeitlimit ist jetzt 2 Stunden statt 1 und nur ein
  Sicherheitsnetz; die Dauer ist etwa 35 bis 80 Minuten.
- **Zeitgrenze erreicht:** Endet eine Planung an ihrem Zeitlimit, bevor sie ihre Schrittzahl erreicht hat, meldet das
  der Dienstplan nach der Planung („Planung beendet: Zeitgrenze erreicht, Plan hängt vom Rechner ab“) und in der
  Statuszeile, bis zur nächsten Planung. Gilt für jede Gründlichkeit.
- **Veraltet nach neuen Standardgewichten:** Ein Plan gilt auch dann als veraltet, wenn eine neue Version ein
  Standardgewicht oder die Zählweise einer Regel ändert, auch ohne gespeicherte Regeln (bisher zählten nur gespeicherte
  Gewichte). **Nach dem Update zeigen geplante Monate einmal „veraltet“**; neu planen oder einen
  Monat mit **Trotzdem abschließen** abschließen.
- **Seite der Person:** Ohne Dienste in der Historie sagt sie, dass nichts als ungewohnt zählt, statt die Regel für
  eine kurze Historie zu nennen.

## 0.33.0 (2026-11-28)

- **Gründlichkeit „sehr gründlich“:** Unter Regeln, Erweitert eine vierte Stufe für den endgültigen Plan eines
  Monats: 10 000 000 Schritte, höchstens 60 Minuten. Mit den Demodaten (150 Personen) etwa 35 Minuten auf einem
  Rechner, auf dem „normal“ 3 Minuten dauert. Auf einem langsameren endet die Planung nach 60 Minuten vor ihren
  Schritten, und der Plan hängt dann vom Rechner ab.
- **Stopp ohne Verbesserung** (`SOLVER_UNIMPROVED_SECONDS`) zählt ab dem ersten Schritt der Suche; bisher zählte
  auch die Zeit davor, und ein langsamer Start konnte die Planung ohne einen Schritt beenden. Er wirkt weiter nur mit
  `SOLVER_MOVE_LIMIT=0`: Mit einer Schrittzahl, auch der aus der Gründlichkeit, ist er aus.
- **Besetzung nahe am Mindestbedarf:** Das Gewicht der Regel **Besetzung über dem Mindestbedarf** ist jetzt 8000 statt
  2000 je Personenstunde. Wo der Bedarf eine Höchstbesetzung über dem Minimum hat (etwa aus der Historie), planten die
  Pläne bisher deutlich mehr Stunden als das Minimum, gehalten von Blöcken und Stunden; im synthetischen Monat mit
  Höchstbesetzung Minimum + 1 sinkt das von 5,4 % auf 3,1 % über dem Minimum, ohne Lücken, mit etwas mehr
  Einzeldiensten (171 statt 134, „schnell“). Gespeicherte Regeln auf einer
  Wichtigkeit von 0.32 bekommen den neuen Standard einmal; „weniger“ ist jetzt 4000. **Geplante Monate zeigen einmal
  „veraltet“**, wenn die Regeln schon einmal gespeichert wurden (das Gewicht ändert sich dann im Stand des Plans);
  neu planen ist nur nötig, wenn der Monat eine Höchstbesetzung über dem Minimum hat.
- **Ungewohnte Dienstlänge bei kurzer Historie:** Hat eine Person weniger als 10 Dienste in der Historie (etwa nach
  einem Eintritt), kostet jetzt ein Dienst, der länger ist als alle bisherigen (in einer höheren Längenklasse), etwa
  12 Stunden für jemanden mit wenigen Diensten von 10 Stunden. Bisher galt für solche Personen jede Länge als gewohnt
  und die Regel zählte keinen Treffer. Ungewohnte Schichten zählen bei kurzer Historie weiter nicht. Die Seite der
  Person nennt die Längenklassen, die dann ungewohnt sind.
- **Planung mit fast nur fixierten Zellen:** Gibt es kaum Paare beweglicher Zellen am selben Tag, die ihre Dienste
  tauschen können, plant die Planung ohne Tausch statt bis zur Zeitgrenze nach einem Partner zu suchen. Pläne mit
  genug Tauschpaaren bleiben gleich.
- **Wunsch bei einer Person ohne Schicht:** Statt einer leeren Schichtauswahl sagt das Formular, warum es keine gibt
  und wo man das ändert.
- **Speichern in einem Schritt:** Eingaben, die Dienste im Plan ersetzen (Krankmeldung, Vorgaben, Rückgängig),
  speichern Eingaben und Plan zusammen; ein Fehler dazwischen lässt nichts halb gespeichert.

## 0.32.0 (2026-11-28)

- **Krankmeldung in der Planzelle:** Das Menü einer Zelle im Dienstplan hat **Abwesenheit eintragen …**, mit Person
  und Tag vorbelegt, einem Ende bis höchstens Monatsende und der Art; vorgeschlagen ist die Abwesenheitsart, die unter
  Stammdaten als **Krankmeldung** markiert ist (neue Spalte, höchstens eine), sonst die erste ohne Ersatzruhe. Die
  Dienste der Person an diesen Tagen verschwinden sofort und sind offene Dienste, kein Regelverstoß mehr; fixierte
  Dienste und Vorgaben nennt vorher eine Rückfrage. **Rückgängig** bringt alles zurück, solange der Plan unverändert
  ist. Die Abwesenheit steht danach unter Eingaben.
- **Wer kann einspringen?** (bisher „Von Hand einsetzbar“): Die Liste an einer Lücke nennt jetzt alle, die an dem Tag
  frei sind und den Dienst ohne Regelverstoß übernehmen können; wer den Dienst nur von Hand machen darf, steht markiert
  am Ende. Ein Klick setzt den Dienst.
- **Planen bei einem Plan mit Diensten** fragt: **Nur Lücken füllen** (alle Dienste, freien Tage und Ersatzruhetage
  bleiben, nur wo Besetzung fehlt, kommen Dienste dazu), **Verbessern** (wie bisher) oder **Ganz neu planen** (wie
  bisher „Neu beginnen“). Vorgewählt ist „Nur Lücken füllen“, sobald der Plan gedruckt oder exportiert wurde oder der
  Monat begonnen hat. **Plan fixieren** und **Fixierungen lösen** stehen jetzt unter Erweitert.
- **Statuszeile:** über dem Plan ein Urteil mit einer Zahl, etwa „Plan verwendbar“, „2 Dienste offen (17 Stunden
  unbesetzt)“, „Kein Bereich hat Bedarf: niemand eingeteilt“. Bewertung, Überbesetzung und die Qualitätsregeln stehen
  unter Prüfen, **Kennzahlen des Plans (keine Fehler)**.
- **Fairness:** „Fällt auf“ in ganzen Sätzen, in Diensten gezählt („hat 9 Nächte, der Schnitt sind 3.“), gleich für
  Planung und Ansicht; die wichtigsten Kennzahlen (Nächte, Wochenenden, Feiertage, Stunden gegen Ziel) als
  Diagramme; die ganze Tabelle unter **Alle Kennzahlen**, in ihrem eigenen Kasten scrollbar.
- **Eingaben:** ein Personenfeld oben für alle Formulare; **Hinzufügen** und **Entfernen** speichern sofort, mit
  **Rückgängig**; ein eigener Abschnitt **Frei** mit „gewünscht“ (Wunsch) oder „sicher“ (Vorgabe); Wünsche
  „arbeiten“, „Schicht …“, „nicht Schicht …“; Datumsfelder mit Kalender und **bis (optional)**.
- **Import aus dem alten Planungsprogramm:** Ein Bereich, den erst die letzten Monate der Historie besetzen (über die
  ganze Historie gerechnet ohne Mindestbedarf), steht oben im Ergebnis und im Bericht unter **Neue Bereiche**. Die
  Option **Bedarf neuer Bereiche aus den letzten Monaten** (Standard aus) nimmt für solche Bereiche den Bedarf dieser
  Monate. Der Vergleich mit dem Python-Programm nennt beides.
- Nach dem Update kann ein schon geplanter Monat einmal „Plan veraltet“ zeigen: Der Fingerabdruck der Eingaben
  zählt jetzt nicht mehr die Reihenfolge der Einträge und nicht die Markierung der Krankmeldung.

## 0.31.0 (2026-11-28)

- **Gewohnte Schichten je Person:** Ein neues Planungsziel mit zwei Regeln. **Ungewohnte Schicht** (Gewicht 30000)
  kostet je Dienst auf einer Schicht, die die Person in der Historie nicht hatte, **Ungewohnte Dienstlänge**
  (Gewicht 100000) je Dienst in einer Längenklasse, die sie nie hatte (unter 8, 8 bis unter 10, 10 bis unter 12, ab
  12 Stunden). So bekommt etwa, wer nur 10 Stunden gearbeitet hat, keine 12-Stunden-Dienste. Gilt für Personen mit
  mindestens 10 Diensten in der Historie; von Hand bleibt jede Schicht möglich. Startplan und Zusammenlegen
  berücksichtigen es.
- **Dienste der Historie je Person:** Der Datensatz kann zu jeder Person ihre Dienste der Historie je Schicht und je
  Länge haben (Feld `dutyHistory`); die Seite der Person zeigt sie unter **Gewohnte Schichten der Person**. Die
  Import-Erweiterung schreibt sie beim nächsten Einlesen; der Vergleich mit dem Python-Programm nimmt das Feld heraus
  und nennt die Zahl der Personen damit.
- **Blöcke und Nächte wiegen doppelt:** Dienstblöcke 36000, Einzelne freie Tage 60000, Abstand zwischen Tag und
  Nacht 20000, Wechsel zwischen Tag und Nacht 60000, Nachtblöcke 12000. Mit den langen gewohnten Schichten aus
  0.30.0 hatte „normal“ mehr Einzeldienste als 0.29.0. Gespeicherte Gewichte, die noch auf einer Wichtigkeit von
  0.30.0 standen, bekommen die neuen einmal beim ersten Laden; von Hand gesetzte bleiben.
- **Einschränkungen der Länge im alten Planungsprogramm:** Dessen Daten kennen je Person nur Schichtsperren je
  Wochentag (schon übernommen), keine Höchstlänge eines Dienstes und keine Qualifikation; die Kategorie einer Schicht
  ist ein Recht der Benutzer. Darum gibt es keine neue harte Einschränkung; die Länge regelt die neue Regel.
- **Demo-Generator:** Das Profil `usage` gibt den Personen persönliche Muster in der Historie.
- **Gemessen** auf dem synthetischen Monat mit Anteilen und Historie, „normal“, 0.30.0 → 0.31.0 (Startwert 1 und 2):
  Dienste auf einer für die Person neuen Schicht 38 und 40 % → 13 und 14 %, in einer neuen Längenklasse 18 und 19 %
  → 0 und 1 %, Einzeldienste 206 und 208 → 137 und 134, einzelne freie Tage 30 und 30 → 21 und 17, Wechsel zwischen
  Tag und Nacht 81 und 71 → 66 und 67, einzelne Nächte 46 und 38 → 34 und 41, über dem Minimum 6,1 und 6,5 % → 5,8
  und 6,0 %. Ohne Anteile und Historie (großer Monat): Einzeldienste 191 → 177, Wechsel 98 → 83. Zahlen je
  Gründlichkeit: docs/regeln.md, Gewohnte Schichten je Person.
- **Stunden bei viel Spielraum:** Liegt der Bedarf weit unter den Zielen, gewinnen die schwereren Blöcke öfter gegen
  genaue Stunden (in einem kleinen Monat mit halbem Bedarf enden 11 statt 15 von 20 Personen nahe am Ziel).
  „Stunden treffen: mehr“ gleicht das aus.

## 0.30.0 (2026-11-26)

- **Gewohnte Schichten:** Ein neues Planungsziel. Jede Schicht kann ihren Anteil an den Diensten ihres Bereichs in
  der Historie haben (Feld `usage` im Datensatz, unter Stammdaten in der Spalte **Anteil in der Historie**). Ein
  Dienst auf einer Schicht unter **Seltene Schicht unter (%)** (Standard 5) kostet, je seltener, desto mehr (Gewicht
  300). Ohne Anteil gilt eine Schicht als gewohnt; von Hand bleibt jede Schicht möglich. Die Anteile kommen mit dem
  nächsten Einlesen über die Import-Erweiterung; bis dahin wirken die Regel und der Startplan nicht.
- **Suche:** Der Startplan nimmt gewohnte Schichten, wo sie etwa so gut passen wie seltene. Ein neuer Zug legt zwei
  Dienste eines Bereichs am selben Tag zu einem längeren zusammen, den die längere Schicht ganz enthält; einzelne
  Änderungen schafften das nicht, weil Verlängern zuerst überbesetzt.
- **Neue Standardwerte:** Gewohnte Verteilung 25 statt 100, Toleranz beim Ziel 8 statt 0 Stunden. Gespeicherte
  Regeln, die noch beim alten Standard standen, bekommen die neuen Werte einmal beim ersten Laden; von Hand gesetzte
  bleiben.
- **Import aus dem alten Planungsprogramm:** schreibt zu jeder Schicht ihren Anteil aus den Diensten der Historie;
  der Vergleich mit dem Python-Programm nimmt das Feld heraus und nennt die Zahl der Schichten mit Anteil.
- **Demo-Generator:** ein Profil `usage` mit Bedarf aus langen Schichten und den Anteilen aus drei Monaten.
- **Gemessen** auf dem großen synthetischen Monat mit Anteilen (150 Personen, 258 Schichten), „normal“, gegen die
  Regeln von 0.29.0: Stunden über dem Minimum 17,3 % → 6,1 %, Dienste unter 10 Stunden 1210 → 145, Dienste auf
  seltenen Schichten 1395 → 235, verschiedene Schichten 188 → 114, Einzeldienste 283 → 206, einzelne freie Tage
  101 → 30, Wechsel zwischen Tag und Nacht 139 → 81, einzelne Nächte 72 → 46; mehr Personen mehr als 8 Stunden unter
  dem Ziel (103 → 114). Zahlen je Gründlichkeit: docs/regeln.md, Gewohnte Schichten.

## 0.29.0 (2026-11-25)

- **Weniger Wechsel zwischen Tag und Nacht:** Die Regel **Wechsel zwischen Tag und Nacht** wiegt zehnmal so viel
  (30000 statt 3000). Eine Person mit kleinem gewohntem Nachtanteil bekommt dadurch eher keine Nacht als eine
  einzelne. Gespeicherte Regeln, deren drei Gewichte des Ziels noch auf einer Wichtigkeit von 0.28 standen, bekommen
  das neue Gewicht einmal beim ersten Laden; von Hand gesetzte Gewichte bleiben.
- **Gewohnter Nachtanteil als Obergrenze:** Über mehrere Monate macht eine Person höchstens ihren gewohnten
  Nachtanteil, dazu eine Toleranz (Standard 1 Nacht). Nächte aus den Vormonaten holt sie nicht nach, ein Monat ohne
  Nacht ist in Ordnung. **Fehlende Nächte nachholen** stellt das Nachholen wieder ein; 1 Monat bleibt wie bisher.
- **Besetzung nahe am Mindestbedarf:** Ein neues Planungsziel. Wo eine Höchstbesetzung mehr erlaubt als das
  Minimum, kostet jede Personenstunde darüber (Gewicht 2000); Prüfen zeigt die Treffer je Bereich und Tag.
- **Toleranz beim Ziel:** So viele Stunden über oder unter dem Ziel zählen bei **Stunden treffen** nicht (Standard
  0, einstellbar bis 40).
- **Import aus dem alten Planungsprogramm:** Neue Option **Höchstbesetzung aus der Historie**: übliche Spitze (wie
  bisher und Standard) oder wie Minimum.
- **Gemessen** auf dem großen synthetischen Monat (150 Personen, klare gewohnte Verteilungen für zwei Drittel,
  Höchstbesetzung Minimum + 1), „normal“, gegen 0.28.0: Wechsel zwischen Tag und Nacht 217 → 124, Personen mit Tag
  und Nacht 78 → 72, einzelne Nächte 112 → 94, einzelne freie Tage 135 → 117, Einzeldienste 309 → 306, Stunden über
  dem Minimum 17,7 % → 17,2 %; die gewohnte Verteilung weicht etwas mehr ab (0,28 → 0,38). Raster und Zahlen je
  Gründlichkeit: docs/regeln.md, Raster der Gewichte.

## 0.28.0 (2026-11-25)

- **Mehr Blöcke, weniger Wechsel zwischen Tag und Nacht:** Zwei neue Regeln unter Planungsziele, **Wechsel zwischen
  Tag und Nacht**: Nach der letzten Nacht eines Blocks kommen 2 freie Tage vor einem Dienst am Tag (vor der ersten
  Nacht 0, einstellbar 0 bis 4), jeder Wechsel kostet ein wenig, und Nächte liegen in Blöcken von 2 bis 4 Nächten.
  Abwesenheiten und Ersatzruhe zählen als frei, der Vormonat zählt mit; Prüfen zeigt die Treffer mit Person und
  Tagen.
- **Gemessen** auf dem großen synthetischen Monat (150 Personen, 253 Schichten), Standard gegen 0.27.0:
  Einzeldienste 217 → 40, einzelne freie Tage 55 → 7, mittlere Blocklänge 2,19 → 2,54, Wechsel zwischen Tag und
  Nacht 356 → 182, Personen mit Wechsel 107 → 86, einzelne Nächte 155 → 22, keine Lücken; Dauer 95 s → 423 s.
- **Blöcke wiegen mehr:** Die Gewichte von Dienstblöcken und einzelnen freien Tagen sind dreimal so hoch (18000 und
  30000). Gespeicherte Regeln, deren Gewichte noch auf den alten Standards standen (oder auf derselben Wichtigkeit
  davon), bekommen die neuen einmal beim ersten Laden; von Hand gesetzte Gewichte bleiben.
- **Gewohnter Nachtanteil über 3 Monate:** Der Nachtanteil einer Person gilt über diesen Monat und die Vormonate in
  der Historie zusammen, nicht in jedem Monat. So müssen nicht alle mit gemischtem Anteil jeden Monat Tag und Nacht
  arbeiten. 1 stellt das alte Verhalten ein.
- **Gründlichkeit der Planung:** Unter Regeln, Erweitert: schnell (wie bisher, 250 000 Schritte), normal (neuer
  Standard, 1 000 000) oder gründlich (3 000 000). Gleiche Daten, gleicher Startwert und gleiche Gründlichkeit
  ergeben weiter denselben Plan; das Zeitlimit (1800, 3600 und 10800 Sekunden) ist nur ein Sicherheitsnetz weit über
  der gemessenen Dauer. Die Zeile über dem Plan zeigt, wann die Planung zuletzt einen besseren Plan fand.
  **Beim Update:** `SOLVER_TIME_LIMIT_SECONDS=300` und `SOLVER_MOVE_LIMIT=250000` aus einer älteren `.env` leeren,
  sonst wirkt die Gründlichkeit nicht.
- **Bereiche aller Personen:** Kopfzeile und Namensspalte bleiben beim Blättern stehen. Ein Umschalter zeigt Personen
  oder Bereiche als Zeilen oder einen einzelnen Bereich mit seinen Personen nach Zustand, mit Anzahl; ein Klick
  schaltet weiter wie in der Tabelle.
- **Anleitung:** Eine Prüfung gleicht die Anleitung mit der Oberfläche ab: Menüwege und fett gesetzte Namen von
  Knöpfen, Reitern und Einstellungen müssen Texte der Oberfläche sein.

## 0.27.0 (2026-11-25)

- **Ein Menü Daten für die Arbeit jeden Monat:** **Übernehmen** holt die Daten, **Monate** zeigt die Monate offen
  oder abgeschlossen (abschließen und wieder öffnen hier), **Sichern** exportiert und holt Sicherungen zurück.
  Einstellungen hat nur noch Regeln, Stammdaten und Erweiterungen und öffnet mit dem zuletzt benutzten Reiter. Alte
  Lesezeichen führen auf die neuen Seiten.
- **Übernehmen in zwei Schritten:** Erst **Einlesen**, das noch nichts ändert und zeigt, was kommt, dann
  **Übernehmen**, das sagt, was es ersetzt. Danach ist der erste Monat der Daten gewählt, und „Bereiche prüfen“ führt
  zu den Bereichen aller Personen.
- **Die Import-Erweiterung an einem Ort:** Ordner, Zuordnung und Optionen stehen nur noch unter Daten, Übernehmen.
  Die Optionen sind immer die gespeicherten; eine Änderung wird gleich gespeichert und gilt für jedes weitere
  Einlesen, das Ergebnis nennt sie. Bericht und Vergleich klappen unter dem Ergebnis auf, die Kürzel ohne Regel
  stehen mit Namen dabei. Ändert man Ordner oder Optionen nach dem Einlesen, wartet Übernehmen auf ein neues
  Einlesen. Unter Erweiterungen bleibt nur Ein und Aus mit dem Weg dorthin.
- **Zuordnung mit Assistent:** Fehlt der Zuordnung etwas, nennt sie oben die Vorschläge und die neuen Bereiche;
  ein Knopf übernimmt und speichert alle. Der genaue Editor bleibt darunter, JSON nur noch für Fachleute.
- **Kleiner:** Der Stern in der Tabelle der Bereiche zeigt auch Ausnahmen für alle Schichten einer Art.

## 0.26.0 (2026-11-25)

- **Bereiche einer Person: planbar, nur von Hand, nie:** Auf der Seite einer Person hat jeder Bereich einen Zustand
  statt eines Hakens: planbar (jede Schicht darf geplant werden), nur von Hand (die Planung plant die Person dort nie
  selbst, ein Dienst lässt sich aber von Hand setzen) oder nie. Darunter stehen nur noch die Ausnahmen des Bereichs,
  eine Zeile je Schicht mit den Wochentagen und Zeiten. Gespeichert, geplant und in Dateien geschrieben wird
  dasselbe wie bisher, als Einschränkungen; ein Plan rechnet genau wie vorher.
- **Bereiche aller Personen:** Ein neuer Reiter unter Personen zeigt alle Personen und Bereiche in einer Tabelle.
  Ein Klick oder die Leertaste schaltet eine Zelle weiter, mehrere Personen und Bereiche lassen sich auf einmal
  setzen; ein Stern zeigt Ausnahmen, die Zeile darunter die Herkunft. Wer nur lesen darf, sieht sie ohne Ändern.
  Nach einem Import führt „Bereiche prüfen“ dorthin.
- **Keine falsche Entwarnung:** Die Zeile über dem Plan ist nie grün, wenn der Plan keinen Dienst hat oder ein
  Bereich keinen Mindestbedarf hat (dort wird niemand eingeteilt); sie sagt dann, wie viele Bereiche das sind. Der
  Bericht der Import-Erweiterung nennt solche Bereiche ebenso oben, mit dem Hinweis, die Option Bedarf zu prüfen.
- **Neues Wort:** „Nur auf Anfrage“ heißt jetzt überall „nur von Hand“, die Liste „Auf Anfrage verfügbar“ heißt
  „Von Hand einsetzbar“. Gemeint ist dasselbe.

## 0.25.1 (2026-11-25)

- **Vergleichsskript der Import-Erweiterung:** Es brach ab, sobald sich die Warnungen unterschieden, etwa bei
  „Bereiche einer Person aus: Historie“. Jetzt zählt es die Unterschiede wie vorgesehen.

## 0.25.0 (2026-11-25)

- **Woher die Bereiche einer Person kommen:** Die mitgelieferte Import-Erweiterung hat die Option „Bereiche einer
  Person aus“: aus den Gruppen (wie bisher), aus der Historie (nur Bereiche, in denen jemand genug Dienste hatte),
  oder aus der Historie mit den übrigen Bereichen der Gruppen als Reserve, deren Schichten nur auf Anfrage sind.
  Neue Einstellungen nehmen die Reserve, gespeicherte rechnen weiter wie bisher. Wer in keinem Bereich auf die Zahl
  kommt, etwa neu, behält die Bereiche seiner Gruppen.
- **Personenseite:** Neben jedem angekreuzten Bereich steht, woher er kommt (eine Gruppe, die Historie mit der Zahl
  der Dienste, „von Hand“), und ob seine Schichten nur oder teilweise auf Anfrage sind. Ein Haken heißt
  „grundsätzlich möglich“; wie, sagen die Einschränkungen.
- **Import für Einsteiger:** Die Optionen erklären sich mit Beispielen, die selten gebrauchten stehen unter
  „Erweitert“. Die Zuordnung hat Sprunglinks zu ihren Abschnitten, nach einem Lauf steht nur eine Aussage zur
  Korrekturdatei, und oben im Bericht steht, ob der Lauf in Ordnung aussieht und was man zuerst ansieht.
- **Vorschläge der Zuordnung:** Eine Schicht ohne Zeitraum im Kürzel und ohne Bedarf (etwa Ausbildung) wird zum
  Ignorieren vorgeschlagen, abschaltbar.

## 0.24.0 (2026-11-24)

- **Zuordnung vorschlagen aus Schichtnamen:** Die mitgelieferte Import-Erweiterung schlägt Bereiche jetzt auch aus
  Familien von Schichtnamen vor (`NW 7-19` und `NW 19-7` → NW; Varianten wie `LK-F` und `LK-S` kommen dazu, wenn
  dieselben Leute sie arbeiten), für Ordner, deren Gruppen grob sind und fast alle enthalten. Die Seite bietet
  „Bereiche aus Gruppen“ und „Bereiche aus Schichtnamen“ zur Wahl, empfiehlt eine davon und sagt warum; jede Regel
  einer Familie ist ein Muster und nennt die Kürzel, die es heute trifft, mit ihren Diensten. Die Schwellen sind
  Einstellungen der Vorschläge. Bestehende Einträge bleiben unverändert, Import und Export rechnen wie bisher.
- **Die Zuordnung erklärt sich:** Oben und über jedem Abschnitt sagt ein Satz, wofür er da ist; dazu, wie man den
  Grund eines Vorschlags liest und was man im Zweifel tut. Die Anleitung der Erweiterung sagt dasselbe, mit einem
  Bild der Vorschläge aus Schichtnamen.

## 0.23.2 (2026-11-24)

- **Website mit Zensical:** Die Dokumentations-Website wird mit Zensical gebaut, dem Nachfolger von Material for
  MkDocs, das nur noch gewartet wird. Adressen, Navigation, Suche (auch ohne Internet), hell und dunkel bleiben; die
  Seiten sehen etwas anders aus. Eine fehlende Seite, ein fehlender Anker, ein fehlendes Bild oder eine fehlende
  Datei lässt den Bau weiter scheitern. Die eingebaute Anleitung im Programm ist davon nicht berührt.

## 0.23.1 (2026-11-23)

- **Regeln neu gemessen:** Die Messungen in den [Regeln](docs/regeln.md), die noch mit früheren Demodaten
  entstanden, wurden mit den heutigen wiederholt (gewohnte Verteilung, Nachtverteilung, Wirkung der Wichtigkeit
  „Faire Verteilung“ samt den Proben mit 120 s, Gewichte der Dienstblöcke); der Vermerk dazu entfällt. Die Aussagen bleiben, die Zahlen
  ändern sich. Die Gewichte der Dienstblöcke sind jetzt gegen die alten Standards mit dem heutigen Ziel gemessen.
- **Prüfung des Repositorys:** Sie schlägt an, wenn ein Text für Benutzer eine Betriebsvereinbarung als Quelle
  eines Werts nennt; Standardwerte sind einstellbar.

## 0.23.0 (2026-11-23)

- **Anleitung für Einsteiger:** Neu vorn in der Anleitung und oben auf der Startseite der
  [Schnellstart in 10 Schritten](docs/anleitung/schnellstart.md): ein Probemonat mit den Demodaten, eine Handlung
  und ein ganzes Bild je Schritt, „So sieht es aus, wenn es geklappt hat“. Neu sind auch [Was die Zahlen
  bedeuten](docs/anleitung/zahlen.md) (Zeile über dem Plan, Prüfen, Fairness, Seite einer Person: was ein Fehler ist
  und was nicht) und [Wie das Programm plant](docs/anleitung/wie-plant.md) (bisher „So funktioniert es“ im
  Überblick). Der Überblick beginnt mit dem typischen Monat, Erste Schritte mit „Welche Form habe ich?“ (Abmelden am
  Server, Beenden am eigenen Rechner) und nennt den Weg aus dem bisherigen Planungsprogramm. Ein Monat Schritt für
  Schritt nennt Person und Tage der Krankmeldung, das seitliche Scrollen, „Zum ersten Konflikt springen“, einen Weg,
  wenn niemand passt, und ein bis zwei Minuten Planung; vor jedem Ausschnitt steht die ganze Seite. Die häufigen
  Fragen erklären Timefold, Hunderte Hinweise unter Prüfen bei einem grünen Plan, Überbesetzung in Personenstunden
  und Dienste, die neu planen verschoben hat (vorher „Plan fixieren“). Die Begriffe erklären Bewertung, Abzüge der
  Planqualität, Durchrechnung, Eingaben, Personenstunden, die Namen der Qualitätsregeln und die Abwesenheitscodes im
  Plan. Nachschlageseiten markieren, was man für den Anfang überspringen kann. Die eingebaute Anleitung zeigt die
  Hilfe einer Erweiterung auch, solange sie ausgeschaltet ist.
- **Der erste Start:** Ohne Daten zeigt der Dienstplan „Noch keine Daten“ mit **Demodaten zum Ausprobieren laden**
  (wechselt gleich zum Monat der Demodaten), **Datensatz importieren** und dem Weg zu den Erweiterungen statt einer
  leeren Tabelle; **Planen** ist bis dahin grau, der Status heißt „noch kein Plan“. Die Seite einer Person zeigt
  vor dem Planen nur, was ohne Plan feststeht, sagt „Noch kein Plan für …“ und nennt neben Ziel und Soll den Grund,
  wenn beide sich unterscheiden.
- **Prüfen in der Reihenfolge der Arbeit:** Oben steht ein Urteil („Nichts zu tun: 0 Regelverstöße, 0 Lücken“ oder
  „Zuerst: …“, auch „neu planen“ bei einem veralteten Plan), dann die Regelverstöße, der offene Bedarf, die
  **Hinweise zur Qualität (keine Fehler)** zugeklappt und die Stammdaten; jede Gruppe ist zugeklappt.
- **Klare Worte:** Statt „Score“ steht die **Bewertung** in Worten unter **Erweitert** („Regelverstöße 0, fehlende
  Besetzung 0 Personenstunden, …“, die Rohzahl im Tooltip), statt „Strafe“ überall „Abzug“. Die Zeile über dem Plan
  vermerkt bei Überbesetzung, einzelnen freien Tagen und den Knöpfen der Qualitätsregeln „kein Fehler“; die
  Fairness nennt über den Streifen, wer auffällt („Fällt auf“); das Fenster vor dem Monatsabschluss sagt, was danach
  gilt und wo man wieder öffnet.
- **Eingaben:** Links zu Abwesenheiten, Wünschen und Vorgaben unter dem Titel, **Speichern** in einer Leiste, die
  unten stehen bleibt, eine neue Zeile markiert („Hinzugefügt, noch nicht gespeichert“) und ins Bild gerückt, die
  Zahl der Wünsche mit der echten Grenze, das Feld Schicht nur bei Wunscharten, die eine brauchen.
- **Krankmeldung nach dem Planen:** **Plan fixieren** neben **Fixierungen lösen** fixiert alle Dienste und
  Ersatzruhetage des Monats (freie Tage bleiben offen, neu planen füllt Lücken dann nur dort); **Zum ersten Konflikt
  springen** oder **Zur ersten Lücke springen** führt auch seitlich zur Zelle; über **Auf Anfrage verfügbar** steht,
  was ein Klick tut, und die Stunden heißen „geplant … h von Ziel … h“.
- **Anleitung überall offline:** **Anleitung** und „Mehr dazu in der Anleitung“ öffnen in jeder Form die
  eingebaute Anleitung dieser Version, auch am Server und für die Rolle „nur lesen“; die Website steht nur noch als
  Link unter jeder Seite. Fehlt eine Seite, sagt das Programm es deutlich.
- **Kleinere Änderungen der Oberfläche:** sichtbares Feld „Planungsmonat“, Dateifelder ganz zu sehen, die Seite
  einer Person mit eigenem Seitentext, „= Mindestens“ bei Bedarf ohne Höchstbesetzung, jedes Filterfeld der
  Stammdaten nach seiner Tabelle benannt, auf der Zeitachse die Besetzung über den Diensten, die Rolle „nur lesen“
  ohne Knöpfe der Qualitätsregeln. Auf Telefonbreite klappt das Menü hinter einen Knopf (☰), und die Seite scrollt
  nicht seitlich. Oberfläche und Anleitung sagen **Code** bei Bereichen, Schichten und Abwesenheitsarten; der Knopf unter
  **Pseudonymisieren** heißt **Pseudonymisierte Kopie erstellen**; die Obergrenze der Monatsstunden steht als
  Prozent über dem Soll (beim festen Anteil über dem Ziel); gleitende Durchrechnung nennt mindestens 7 Wochen; ein Import in einen abgeschlossenen Monat nennt den
  nächsten Schritt.
- **Import-Erweiterung 1.3.0:** Probleme der Zuordnung und ungültige Einstellungen in deutschen Worten („Es ist
  noch kein Bereich eingetragen.“), „Die Zuordnung fehlt“ führt mit **Zur Zuordnung** gleich dorthin,
  Seitentitel wie ihre Reiter, ein Ort für den Import (**Lauf und Import**, nicht mehr auch unter Daten),
  Monatsfelder nicht mehr abgeschnitten, ein abgeschlossener Monat mit dem nächsten Schritt. Neue Hilfeseite für den
  Anfang, Schritt für Schritt mit Bildern: [Echte Daten übernehmen](plugins/sp5/docs/echte-daten.md); Vergleich und Hinweise
  für Entwickler auf einer Seite [Technik](plugins/sp5/docs/technik.md), die beide gewollten Unterschiede nennt
  (Zyklen, und Nachtschichten standardmäßig nicht als fair zu verteilen markiert).
- **Anleitung und Dokumentation an den Code angeglichen:** Die Planungsregeln rechnen einen Historienmonat beim
  Kalenderhalbjahr mit seinen Tagen / 7 (365,25 / 12 / 7 Wochen nur gleitend), das Beispiel zur eigenen Grenze ergibt
  38,46 h, die Höchststunden im Monat stehen unter „Stunden treffen“, und gleitend mit 1 bis 6 Wochen wird der
  Wochenschnitt nie zum Regelverstoß (jetzt beschrieben: mindestens 7 Wochen eintragen). Wochenstunden sind immer
  größer als 0; der Fall „ohne Wochenstunden“ ist aus Regeln, Hilfe und Änderungen entfernt. Die zwei freien
  Sonntage sind ein Standardwert, einstellbar. Die Listen der Regelverstöße nennen den Wochenschnitt mit der eigenen
  Grenze und den freien Tag mitten in einer Abwesenheit; Historie und Monatsabschluss nennen gearbeitete Stunden und
  Wochenstunden; die Kachel Wochenschnitt zeigt die eigene Grenze; das Ziel gleicht das Stundenkonto standardmäßig
  bis Ende des Halbjahrs aus. Die Schnittstelle beschreibt das Laden einer Korrekturdatei (`/api/data/corrections/state`,
  `check`, `loaded`) mit den Codes `corrections.load.*`. Repository und Images sind öffentlich (Betrieb).
- **Ein Begriff je Sache:** In der Anleitung heißt das Zeichen einer Schicht, eines Bereichs oder einer
  Abwesenheitsart **Code**, das Namenskürzel einer Person **Kürzel**; dazu **Pseudonymisieren**, **Regeln mit
  Treffern** und die drei Abschnitte **Erweitert** in den Begriffen. Regeln, Schnittstelle und Datenformat sagen
  „Bewertung“ und „Abzug“ wie die Oberfläche; Messungen in den Regeln, die noch mit den früheren Demodaten
  entstanden, sind als solche vermerkt.
- **Demodaten:** Keine Schicht ist mehr „Fair verteilen“ angekreuzt, auch keine Nacht; Nächte haben ihre eigene
  Fairness-Regel. Die Abwesenheitsart Dienstreise heißt jetzt „REI“ statt „DR“, das auch der Bereich Disposition
  Rettung trägt. Pläne der Demodaten fallen deshalb etwas anders aus.

## 0.22.0 (2026-11-23)

- **Zuordnung vorschlagen (Import-Erweiterung):** Auf der Seite Zuordnung schlägt Dispofold aus Gruppen,
  Mitgliedern, Bedarf und Diensten des Ordners Einträge vor, für alles, was die Zuordnung noch nicht trifft: neue
  Bereiche aus Gruppen mit eigenen Schichten, Schichtregeln (der Bedarf im bisherigen Planungssystem zuerst, sonst
  wer die Dienste gemacht hat; unter dem Anteil von 80 % die zwei stärksten Bereiche zur Wahl), Gruppenregeln,
  Sammelgruppen, Gruppen ohne Dienste, ausgeblendete und seltene Schichten zum Ignorieren und die Ersatzruhe. Jeder
  Vorschlag nennt seinen Grund mit Zahlen; übernommen wird er in den Editor, gespeichert erst mit „Zuordnung
  speichern“. Bestehende Einträge bleiben unverändert, verworfene Vorschläge kommen bis zum Zurücksetzen nicht
  wieder. Anteil, seltene Schichten, Zeitraum und die Wörter für die Ersatzruhe sind Einstellungen. Die Übersicht
  nennt nach einem Lauf die Zahl der neuen Vorschläge. Import und Export rechnen unverändert. Hilfe:
  [Zuordnung](plugins/sp5/docs/zuordnung.md).
- **Stundenkonto bis Ende des Halbjahrs ausgleichen (neuer Standard):** Das Ziel eines Monats ist das Soll minus
  Stundenkonto geteilt durch die Monate, die im Kalenderhalbjahr noch bleiben (Jänner ein Sechstel, Juni der
  ganze Rest), damit das Konto am Halbjahresende bei 0 steht. Im Jänner und Juli beginnt das Konto bei 0: ein Plus
  wird außerhalb des Plans abgerechnet, ein Minus verfällt oder kommt mit (Einstellung „Minus ins nächste
  Halbjahr mitnehmen“, Standard aus). Die Personenseite und die Kennzahlen zeigen den Stand am Ende des vorigen
  Halbjahrs. Das Ziel bleibt zwischen 0 und Soll plus der Toleranz der Obergrenze; ein Rest, der nicht hineinpasst,
  ist ein Hinweis auf der Seite Prüfen, kein Regelverstoß. Der bisherige feste Anteil je Monat (25 %) bleibt als
  Alternative und gilt immer bei gleitender Durchrechnung. Erklärt mit einem Beispiel über sechs Monate in
  [Regeln einstellen](docs/anleitung/einstellungen.md).
- **Gutschrift einer Abwesenheit:** Je Abwesenheitsart lässt sich wählen, womit ein Tag angerechnet wird:
  Wochenstunden / 5 an Werktagen (Standard) oder die Stunden des geplanten Dienstes, den die Abwesenheit ersetzt
  hat, an jedem Wochentag (ohne Dienst nichts). Dispofold merkt sich den Dienst, wenn eine Abwesenheit in einen
  schon geplanten Monat eingetragen wird (neues, optionales Feld `replacedHours` im Datenformat; `credit` an der
  Abwesenheitsart). Ohne diese Angabe gilt Wochenstunden / 5, und die Personenseite sagt es. Ein Import lässt die
  in Dispofold gewählte Gutschrift stehen.
- **Hinweis zum Update:** Der neue Ausgleich gilt auch für schon gerechnete, offene Pläne, ohne dass sie als
  veraltet markiert werden; Ziele und Obergrenzen können sich dadurch ändern. Offene Monate nach dem Update prüfen
  und bei Bedarf neu planen. Abgeschlossene Monate behalten ihren gespeicherten Kontostand.
- **Mac mit Apple Silicon und Linux auf ARM:** Neu im Release sind das dmg für Macs mit M-Prozessor, die
  Linux-Pakete für arm64 (`Dispofold-<version>-linux-arm64.deb`, `Dispofold-<version>-linux-aarch64.rpm`, mit
  eigener Java-Laufzeit für aarch64) und die Docker-Images für arm64 (in der Registry unter demselben Namen wie
  für amd64, dazu das Archiv `dispofold-<version>-images-arm64.tar.gz`). Jedes Paket wird vor dem Hochladen auf
  einem Runner seiner Plattform installiert und mit dem Selbsttest des Programms gestartet. Unsigniert wie unter
  Windows; wie man es beim ersten Start öffnet, steht in [docs/betrieb.md](docs/betrieb.md#unsignierte-programme).
- **Vorschläge gegen die eigene Zuordnung prüfen:** Das Vergleichsskript der Erweiterung zeigt mit `--vorschlag`
  und der ZIP-Datei aus „Ergebnis speichern“, wie nah der Vorschlag an die eigene Zuordnung kommt, nur als Anzahlen
  ([Technik und Vergleich](plugins/sp5/docs/technik.md#vorschläge-gegen-die-eigene-zuordnung)).

## 0.21.0 (2026-11-23)

- **Wochenschnitt je Person:** Die Regel zum Durchschnitt der Wochenstunden misst jede Person an ihrem eigenen
  Vertrag: Grenze sind die Wochenstunden plus ein Spielraum, neu auf der Seite Regeln (Standard 10 %, 0 erlaubt),
  höchstens 46,16 h. Eine Person mit 20 h hat so 22 h, mit 40 h 44 h.
  Ändern sich die Wochenstunden im Durchrechnungszeitraum, zählt jeder Monat mit seinen eigenen, gewichtet mit
  seinen Wochen; der Monatsabschluss schreibt dafür die Wochenstunden in die Historie (neues, optionales Feld
  `weeklyHours`). Die Personenseite und die Erklärung eines Verstoßes nennen die eigene Grenze. 12 h je Dienst und
  60 h je Woche gelten weiter für alle gleich.
- **Durchrechnung je Kalenderhalbjahr:** Der Wochenschnitt zählt standardmäßig die Monate des Kalenderhalbjahrs
  (Jänner bis Juni, Juli bis Dezember) bis zum geplanten Monat, wie bei der üblichen Abrechnung je Halbjahr; die
  gleitende Durchrechnung über eine Zahl Wochen (Standard 52) lässt sich auf der Seite Regeln wählen.
- **Frei mitten in einer Abwesenheit:** Ein Feiertag, Samstag oder Sonntag, an dem der nächste Werktag davor und
  danach eine Abwesenheit hat, die das Soll senkt (Urlaub, Krankenstand, Zeitausgleich usw.), bekommt keinen Dienst
  mehr, etwa der Feiertag am Mittwoch in einer Urlaubswoche oder das Wochenende zwischen zwei Urlaubswochen; ebenso
  ein Feiertag, wenn alle anderen Werktage seiner Woche so eine Abwesenheit haben (Pfingstmontag, Urlaub Dienstag
  bis Freitag). Am Monatsrand zählen die eingetragenen Abwesenheiten des Nachbarmonats. Eine Vorgabe an so einem
  Tag bleibt und wird als Regelverstoß gemeldet; Soll und Stundenkonto ändern sich nicht. Abschaltbar auf der Seite
  Regeln.
- **Hinweis zum Update:** Die neuen Standards (eigene Grenze, Kalenderhalbjahr, freie Tage mitten in einer
  Abwesenheit) gelten auch für schon gerechnete Pläne, ohne dass diese als veraltet markiert werden. Eine Vorgabe
  an einem jetzt freien Tag oder ein Schnitt über der eigenen Grenze erscheint in der Analyse als Regelverstoß;
  nach dem Update offene Monate prüfen und bei Bedarf neu planen.
- **„Fair verteilen“:** Das Häkchen an einer Schicht heißt **Fair verteilen**: Dienste dieser Schicht werden über
  die Fairness gleichmäßig auf alle verteilt, die sie machen können; das Wort, das eine Schicht bewertete, ist
  überall ersetzt. Die Kennzahlen heißen „fair verteilte Dienste“. Im Datenformat bleibt das Feld `unpopular`, die
  Regel `fairUnpopular`.
- **Keine automatische Markierung von Nachtschichten:** In der Zuordnung der Import-Erweiterung heißt eine
  Schichtregel ohne Angabe jetzt „nicht fair verteilen“; Nächte haben ihre eigene Fairness-Regel. Die neue Option
  **Nachtschichten automatisch fair verteilen** (Standard aus) stellt das alte Verhalten wieder her. Eine Regel mit
  „ja“ oder „nein“ gilt wie bisher. Hilfe: [Einstellungen der Erweiterung](plugins/sp5/docs/sp5.md).
- **Prüfen → Stammdaten:** Die Meldung zu Bedarf, für den niemand eingeplant werden kann, kennt die freien Tage
  mitten in einer Abwesenheit.
- **Planungsregeln:** Die Doku nennt, was der KV zur Durchrechnung, zu Teilzeit und zum Ersatzruhetag für
  Feiertagsarbeit sagt, und korrigiert die offenen Punkte dazu. Hilfe: [Planungsregeln](docs/regeln.md).

## 0.20.0 (2026-11-23)

- **Seiten der Import-Erweiterung:** Die Erweiterung für das bisherige Planungssystem hat eine eigene Menügruppe
  mit vier Seiten, so dass der ganze Weg in Dispofold geht:
  - **Übersicht:** den Export für einen oder mehrere Monate ausführen, ohne zu importieren, mit Optionen nur für
    diesen Lauf, seine Zahlen ansehen und genau diesen Lauf importieren, mit Vorschau und „Änderungen behalten“.
  - **Bericht:** die Zeilen des Berichts nach Art, mit Erklärung, Suche, Filtern und Sortieren, Links auf die
    Personen, und die Warnungen des Laufs; der Bericht als CSV bleibt.
  - **Zuordnung:** ein Editor für die Zuordnung mit derselben Prüfung und denselben Meldungen wie der Export,
    der für jede Schicht, Gruppe und Abwesenheitsart des Ordners zeigt, welche Regel gilt und was ohne Regel
    bleibt; Laden und Speichern als `mapping.json` bleiben.
  - **Vergleich:** der Lauf gegen den letzten Import oder eine frühere Datensatz-Datei, mit und ohne Korrekturen:
    Personen neu, entfernt und geändert (je Feld, mit den Einschränkungen), Dienste je Monat und Bereich und
    geänderter Bedarf.

  Hilfe: [Ablauf](plugins/sp5/docs/ablauf.md) vom ersten Start bis zum Import und eine Seite je Seite, mit
  Bildern.
- **Korrekturdatei laden:** Unter **Daten → Korrekturdatei** lässt sich eine vorhandene Korrekturdatei laden, etwa
  beim Umstieg von einem Exportprogramm, das mit Korrekturdatei lief. Dispofold prüft sie wie das Exportprogramm und
  zeigt vor dem Speichern, was sie bringt und was nicht wirkt. Der nächste Import über eine Importquelle wendet sie
  an, als hätte ein früherer Import sie angewendet; Änderungen in Dispofold seit dem letzten Import gewinnen je
  Person und Feld. Das geht auch auf einer leeren Datenbank. Gibt es gar keine Korrekturen, sagt ein Hinweis über
  dem Import das. Die CI vergleicht den Import nach dem Laden Byte für Byte mit dem Exportprogramm und derselben
  Datei. Hilfe: [Korrekturdatei laden](docs/anleitung/daten.md#korrekturdatei-laden).
- **Prüfen → Stammdaten:** Neue Meldung, wenn für Bedarf eines Bereichs an Tagen des Monats niemand eingeplant
  werden kann (niemand hat den Bereich, alle sind ausgeschlossen, abwesend oder dürfen keine passende Schicht), mit
  Link auf die Zeile unter **Stammdaten → Bedarf**.
- **Import auf der Übersicht der Erweiterung:** Die Vorschau eines weiteren Imports nennt die Personen mit ihren
  aktuellen Kurznamen.
- **Für Entwickler:** `PluginHost.corrections()` liefert auch die geladene Korrekturdatei;
  `PluginHost.lastImport` (die Stammdaten des letzten Imports und die Monate, wie Dispofold sie
  hat), `importFlow` (der Import des Kerns auf der Seite einer Erweiterung), `sortableTable` und Texte und
  Formatierungen des Kerns über `plugin-api.js`; Hilfeseiten von Erweiterungen können Bilder zeigen
  ([docs/plugins.md](docs/plugins.md)).

## 0.19.0 (2026-11-22)

- **Import aus dem bisherigen Planungssystem als Erweiterung:** Die erste ausgelieferte Erweiterung liest dessen
  Datenordner (nur lesend) und importiert Stammdaten, Abwesenheiten, Historie, Feiertage und Bedarf über die Seite
  **Daten**, mit Vorschau und „Änderungen behalten“. Sie ist ein Port des bisherigen Exportprogramms nach Java
  und liefert dieselben Dateien Byte für Byte; die CI vergleicht das bei jeder Änderung. Die Korrekturdatei kommt
  aus Dispofold selbst. Einstellungen (Ordner, Zuordnung, Optionen) unter **Einstellungen → Erweiterungen**.
  Hilfe: [plugins/sp5/docs/sp5.md](plugins/sp5/docs/sp5.md); Vergleich mit echten Daten:
  [plugins/sp5/docs/technik.md](plugins/sp5/docs/technik.md#vergleich-mit-echten-daten).
- **Betrieb:** Der Datenordner wird am Server wie andere Ordner schreibgeschützt eingebunden und freigegeben
  ([docs/betrieb.md](docs/betrieb.md#erweiterungen)).
- **Erweiterungen:** Eine Erweiterung ohne eigene Seite (nur Einstellungen, Import oder Hilfe) ließ sich nicht
  einschalten; jetzt geht das.
- **CI:** Der Maven des Wrappers liegt im Cache, und sein Download wartet zwischen den Versuchen länger.

## 0.18.0 (2026-11-21)

- **Erweiterungen (Plugins):** Dispofold kann Erweiterungen mitbringen, die eigene Seiten, Einstellungen, einen
  Import und Hilfeseiten haben und so aussehen wie der Rest des Programms. Jede ist aus, bis die Planung sie unter
  **Einstellungen → Erweiterungen** einschaltet; Ausschalten behält ihre Einstellungen. Die Seite gibt es jetzt
  auch am Server. Diese Version enthält noch keine Erweiterung; die Seite sagt das. Anleitung:
  [Erweiterungen](docs/anleitung/erweiterungen.md), Entwicklung: [docs/plugins.md](docs/plugins.md).
- **Betrieb:** `DISPOFOLD_PLUGINS_HIDDEN` blendet eine Erweiterung am Server ganz aus, `DISPOFOLD_PLUGIN_ROOTS` gibt
  Ordner frei, die Erweiterungen lesen dürfen (schreibgeschützt eingebunden, siehe
  [docs/betrieb.md](docs/betrieb.md#erweiterungen)); ohne Eintrag keiner. Im Programm am eigenen Rechner wählt man
  den Ordner im Ordnerdialog.
- **Für Entwickler:** Plugin-API im Backend (`app.dispofold.plugin.api`) und im Front End
  (`frontend/src/lib/plugin-api.js`), eine Beispiel-Erweiterung nur für Tests, die jeden Erweiterungspunkt
  beweist, und Architekturtests, die den Kern frei von Erweiterungen halten.

## 0.17.0 (2026-11-21)

- **Einzelne freie Tage:** zählen nur noch echte freie Tage. Ein einzelner Abwesenheits- oder Ersatzruhetag
  zwischen zwei Diensten ist Vorgabe, die die Planung nicht verschieben kann, und kostet nichts mehr.
- **Anleitung in Seiten je Aufgabe:** [docs/anleitung/](docs/anleitung/index.md) statt einer langen Seite, auf der
  Website unter „Anleitung“: Überblick, Erste Schritte (Server und Programm am eigenen Rechner), Personen,
  Bereiche, Schichten und Bedarf, Abwesenheiten, Wünsche und Vorgaben, Planen und Prüfen, Plan bearbeiten,
  Auswertungen, Monat abschließen, Daten und Korrekturdatei, Regeln einstellen, Updates, Hinweise für die Rolle
  „nur lesen“. Jede Seite beschreibt jede Einstellung mit Standardwert und wann man sie ändert.
- **Ein Monat Schritt für Schritt:** ein durchgespieltes Beispiel mit den Demodaten, vom Import über eine
  Krankmeldung nach dem Planen bis zum Abschluss und zur Korrekturdatei.
- **Häufige Fragen und Fehlerbehebung:** die Meldungen des Programms (Anmeldung, Import, Konflikte beim Speichern,
  Planen, Monatsabschluss, Programm am eigenen Rechner, Updates) mit Ursache und was zu tun ist. **Begriffe:** die
  Wörter des Programms von A bis Z.
- **Bilder:** Jede Seite der Anleitung zeigt ihre Ansichten und Dialoge, wo es hilft mit nummerierten Markierungen.
  Alle Bilder kommen aus `frontend/scripts/screenshots.mjs` (synthetische Demodaten), verkleinert mit
  `scripts/optimize-png.py`; neu sind unter anderem der Schalter „Aus dem Quellsystem nicht mehr übernehmen“, die
  Korrekturdatei und der Hinweis auf eine neue Version.
- **Eingebaute Anleitung im Programm am eigenen Rechner:** zeigt dieselben Seiten mit Links zur Übersicht und zur
  vorigen und nächsten Seite; „Mehr dazu in der Anleitung“ führt am Server und am eigenen Rechner zur passenden
  Seite und zum Abschnitt. Ältere Adressen der Website mit `#abschnitt` landen auf der Übersicht.
- **Regeln:** [docs/regeln.md](docs/regeln.md) nennt zu jeder Regel ein Beispiel, was sie verhindert, und was ihre
  Wichtigkeit in der Praxis ändert (gemessen oder ausdrücklich als nicht gemessen); die Formel der Wünsche ist
  berichtigt.
- **Betrieb:** [docs/betrieb.md](docs/betrieb.md) beschreibt Schritt für Schritt, wie man eine Wiederherstellung
  testet, auf einen neuen Server oder Rechner umzieht, ein Update prüft und zurücknimmt und wo die Protokolle
  liegen.
- **Hilfetexte:** Das **i** beim Bedarf „an einem Datum“ sagt, dass er an diesem Tag allen anderen Bedarf des
  Bereichs ersetzt; das **i** der Familienregeln deutet nicht mehr an, offener Bedarf könne gegen sie abgewogen
  werden.
- **Build robuster gegen Aussetzer von Maven Central:** Maven wiederholt fehlgeschlagene Downloads bis zu 5-mal,
  auch bei 500, 502 und 504, und fragt mit `-U` erneut nach, was ein früherer Lauf nicht gefunden hat
  (`backend/.mvn/maven.config`, gilt für Wrapper, CI und Image-Build). Der Wrapper lädt Maven in CI und Release
  mit bis zu 5 Versuchen (`scripts/fetch-maven.sh`). Das Backend-Image hält das lokale Maven-Repository in einem
  BuildKit-Cache und lädt die Abhängigkeiten mit bis zu 3 Versuchen, statt einen Fehler dabei zu übergehen. Ein
  wirklich fehlendes Artefakt lässt den Build weiterhin scheitern; was gebaut wird, ändert sich nicht.
- **Image-Build in CI und Release fast ohne Anfragen an Maven Central:** Maven Central begrenzt die Anfragen je
  Adresse, und der Image-Build auf einem frischen Runner lud bisher den ganzen Baum. Der Job `compose` und der
  Release-Job `images` füllen jetzt das Maven-Repository des Runners (eigener Actions-Cache, beim ersten Lauf aus
  dem der Maven-Jobs, dann `go-offline` und `package`) und geben es dem Backend-Build als Build-Kontext `m2seed` mit (`.github/compose-maven-seed.yml`,
  `MAVEN_SEED` in `scripts/release/build-images.sh`). Ohne diesen Kontext baut das Image wie bisher und lädt alles
  selbst. Die sonst von der Maven-Version abhängigen Plugins (clean, install, deploy, site, dependency) sind in
  `backend/pom.xml` fest, damit Wrapper und Image dieselben auflösen. Im Image ändert sich nur die in die Anwendung
  eingebettete `pom.xml`.

## 0.16.0 (2026-11-19)

- **Aus dem Quellsystem nicht mehr übernehmen:** neuer Schalter auf der Seite einer Person (nur für die Planung)
  für Personen, die nicht mehr geplant werden sollen, sich aber nicht entfernen lassen, weil sie in
  abgeschlossenen Monaten oder in der Historie vorkommen. Die Person bleibt dort unverändert und wird ab dem
  ersten Tag nach dem letzten abgeschlossenen Monat nicht mehr geplant, wie nach einem Austritt. Die
  Korrekturdatei enthält für sie `"exclude": true`; lässt das Exportprogramm sie im nächsten Datensatz weg,
  behält Dispofold sie beim Import mit ihrer Historie und weiter ausgeschlossen. Ausgeschaltet wird sie wieder
  geplant, und die nächste Korrekturdatei schließt sie nicht mehr aus, auch wenn der Ausschluss aus einer früheren
  Korrekturdatei stammt (dann speichert der Export auch eine Datei ohne Einträge). Ein Ausschluss, den das
  Exportprogramm angewendet hat, zeigt den Schalter eingeschaltet. In der Liste der Personen stehen solche
  Personen grau mit „nicht mehr übernommen“.
- **Datenformat:** neues optionales Feld `excludedFrom` je Person (Version bleibt 2), nur in Datensätzen aus
  Dispofold; das JSON-Schema beschreibt es.
- **REST-Schnittstelle:** `PUT /api/dataset/people/{id}/excluded`; die Korrekturdatei nennt mit `withdrawn` die
  zurückgenommenen Ausschlüsse.

## 0.15.0 (2026-11-18)

- **Korrekturdatei vollständig:** **Änderungen als Korrekturdatei exportieren** schreibt alle geltenden
  Korrekturen: die, die das Exportprogramm beim letzten Import schon angewendet hatte, und die Änderungen seit dem
  Import, je Person und Feld mit dem neueren Wert (Einschränkungen und Bedarf eines Bereichs als Ganzes). Ein auf
  den Wert der Quelle zurückgeänderter Wert bleibt ausdrücklich in der Datei. Die neue Datei ersetzt die
  bisherige `korrekturen.json`; von Hand zusammenführen muss man nichts mehr. Die Meldung nennt, wie viele
  Einträge aus früheren Korrekturen stammen und wie viele seit dem Import geändert wurden.
- **Datenformat:** neuer optionaler Abschnitt `appliedCorrections` im Datensatz (Version bleibt 2): die
  Korrekturen, die die Quelle angewendet hat, im Format der Korrekturdatei. Dispofold speichert ihn mit dem Stand
  des Imports. Fehlt er (ältere Exportprogramme, andere Quellen), enthält die Korrekturdatei wie bisher nur die
  Änderungen seit dem Import, und die Meldung sagt das. Ältere Versionen von Dispofold ignorieren den Abschnitt.
  Das JSON-Schema beschreibt jetzt auch die Korrekturdatei.
- **Import mit "Änderungen aus Dispofold behalten":** Eine Änderung, die der neue Datensatz schon mit demselben
  Wert enthält (etwa über die Korrekturdatei), gilt nicht mehr als Konflikt.

## 0.14.0 (2026-11-18)

- **Windows-Signatur vorbereitet:** Die Windows-Dateien bleiben vorerst unsigniert: Die SignPath Foundation hat
  den ersten Antrag im November 2026 abgelehnt, weil das Projekt noch jung ist; ein neuer Antrag folgt später.
  Der Release-Workflow kann Setup und portables ZIP signieren lassen, bevor die Prüfsummen entstehen; signiert
  werden das Setup und `dispofold.exe` im ZIP. Ohne die SignPath-Einstellungen läuft er wie bisher. Einrichtung,
  Antragstext und Freigabe je Release: [docs/release.md](docs/release.md#windows-signatur-mit-signpath); die
  Artefaktkonfiguration liegt in `.signpath/artifact-configuration.xml`.
- **Code signing policy:** nennt die Dateien, die signiert werden, und dass das Windows-Setup nur dann den
  WebView2-Bootstrapper von Microsoft lädt, wenn WebView2 fehlt, mit den Datenschutzerklärungen von Microsoft und
  GitHub.
- **Metadaten der Desktop-Programme:** Der Copyright-Vermerk nennt die AGPL-3.0 statt „Alle Rechte vorbehalten“
  (Windows-Dateien, deb, rpm, dmg).
- **THIRD_PARTY.md:** dazu die Java-Bibliotheken, die nicht unter Apache 2.0 stehen, die Laufzeitbibliotheken von
  Microsoft in der Java-Laufzeit für Windows, die Plugins des Windows-Setups und Brotli; der WebView2-Bootstrapper
  wird nicht mitgeliefert, sondern bei Bedarf geladen.
- **Betrieb:** Unter [Unsignierte Programme](docs/betrieb.md#unsignierte-programme) steht, wie man die Signatur
  prüft, sobald sie gilt.

## 0.13.0 (2026-11-18)

- **Dokumentations-Website:** `docs/` und `README.md` als Website mit Suche, hell und dunkel, unter
  <https://mschabhuettl.github.io/dispofold/>. Sie wird bei jedem Release neu veröffentlicht und zeigt die
  Dokumentation des neuesten Releases; die CI baut sie bei jedem Push im strengen Modus (fehlende Seiten, Anker
  oder Bilder lassen sie scheitern).
- **Menüpunkt „Anleitung“** für Planung und „nur lesen“, dazu „Mehr dazu in der Anleitung“ im Text unter jedem
  Seitentitel, zum passenden Abschnitt. Am Server führen beide auf die Website (neuer Tab). Das Programm am eigenen
  Rechner zeigt die eingebaute Anleitung genau dieser Version, auch ohne Internet.
- **Personenformular:** Wer nie Nacht macht, bekommt bei der gewohnten Verteilung einen eigenen Hinweis statt des
  Hinweises zur Einstellung der Nachtdienste.
- **Gewohnte Verteilung:** Zählt der Nachtanteil nicht (Nachtdienste „Gleichmäßig“ oder nie Nacht), zeigen die
  Personenseite (Spalte „Gilt (ohne Nächte)“) und das Formular die Anteile, die dann gelten.
- **Personenseite:** Eine Kachel **Stunden** mit geplanten und angerechneten Stunden gegen Ziel und Soll („48,4 h
  (davon 20,4 h angerechnet) von Ziel 112,9 h (Soll 129,2 h)“), wie die Planung sie vergleicht; die eigene Kachel
  „Angerechnet“ entfällt.
- **Anleitung:** wie man in Dispofold neu angelegte Personen und geänderte Namen bei einem neuen Datensatz
  behandelt.
- **Regeln, Fairness:** [docs/regeln.md](docs/regeln.md) erklärt mit Messungen im Demomonat, warum die
  Wichtigkeit „Faire Verteilung“ die Fairness kaum bewegt (kleiner Anteil an der Strafe, geringe Wirkung eines
  einzelnen Dienstes, Historie). Die Gewichte bleiben unverändert.
- **Neue Version verfügbar:** Die Planung sieht oben einen Hinweis, wenn es eine neuere Version gibt, mit den
  Notizen des Release (als Text) und einem Link auf seine Seite. Er lässt sich je Version ausblenden; die Rolle
  „nur lesen“ sieht ihn nie. Vorabversionen zählen nicht.
- **Server:** Das Backend fragt beim Start und einmal am Tag die öffentliche Releases-API von GitHub (eine
  anonyme Anfrage, gesendet wird nichts). Abschalten mit `DISPOFOLD_UPDATE_CHECK=false` in `.env` (neu in
  `docker-compose.yml` und `env.example`). Der Hinweis nennt die Schritte für das Update; der Server aktualisiert
  sich nie selbst.
- **Programm am eigenen Rechner:** Der erste Start ohne gespeicherte Update-Einstellungen, auch nach dem Update auf
  diese Version, fragt einmal „Soll Dispofold automatisch nach neuen Versionen suchen?“. „Ja“ trägt GitHub als
  Update-Quelle ein und sucht bei jedem Start, „Nein“ lässt die Quelle leer. Vorher geht keine Anfrage ins Netz;
  ist schon eine Quelle eingetragen (Adresse oder Ordner), bleibt sie, und das Programm fragt nicht. Der Hinweis
  bietet „Jetzt installieren“. Bisher fragte „Beim Start nach Updates suchen“ die Quelle nicht wirklich ab; jetzt
  tut es das.
- **Codesignatur:** [Code signing policy](docs/code-signing-policy.md) für den Antrag bei der SignPath
  Foundation, verlinkt aus README und Release-Notizen.
- **Bilder:** Screenshots mit Menüpunkt „Anleitung“ und der neuen Stundenkachel; die Desktop-Bilder aus dem echten
  Programmfenster. Die Browser-Checks laufen auf Deutsch wie die Screenshots.

## 0.12.0 (2026-11-17)

Nachträge zur neuen Oberfläche: stärkere Wichtigkeit für die faire Verteilung, „nie Nacht“ geht der gewohnten
Verteilung vor, dazu kleinere Verbesserungen.

- **Wichtigkeit „Faire Verteilung“:** weniger, normal, mehr setzt die Gewichte der Fairness-Regeln jetzt auf das
  0,25-, 1- oder 4-Fache ihres Standards (die anderen Ziele bleiben beim 0,5-, 1- oder 2-Fachen). „Normal“ ist
  unverändert, bestehende Regeln und Pläne ändern sich nicht.
- **Nie Nacht geht vor:** Wer nie Nacht macht (Sperre aller Nachtschichten für jeden Tag oder Familienregel
  „keine Nacht“ an allen Wochentagen), dem zählt der Nachtanteil der gewohnten Verteilung in beiden Einstellungen
  der Nachtdienste nicht; die übrigen Anteile gelten für die Dienste außer Nächten. Personenseite, Fairness und
  Prüfen sagen es. Pläne solcher Personen können sich bei der nächsten Planung ändern.
- **Prüfen:** Der Link „Zeitachse“ bei einer Überbesetzung oder Lücke öffnet die Zeitachse auf Bereich und Tag des
  Eintrags.
- **Hilfe:** eigene Texte je Feld bei Eingaben, gewohnter Verteilung, Familienregeln und den Gesetzeszeilen.
- **Dienstplan:** Einzelne freie Tage und Tage außerhalb der Blocklänge stehen in der Statuszeile nur noch einmal;
  die Zeile „offen“ im Plan nach Funktion zeigt an Tagen mit vielen Lücken einige Zeilen und „+N weitere“ (alle im
  Tooltip und im Ausdruck).
- **Personenformular:** Die Meldung zur gewohnten Verteilung nennt den Bereich mit Namen.
- **Bilder:** Screenshots mit deutschen Datumsfeldern, die Desktop-Bilder mit dem neuen Menü.

## 0.11.0 (2026-11-17)

Neue Gliederung der Oberfläche, eine Seite zum Prüfen, eine Seite je Person, Korrekturdatei und Anonymisieren auf
der Seite Daten, Hilfe auf jeder Seite. Die Planungsergebnisse sind unverändert.

- **Navigation:** fünf Menüpunkte statt neun: Dienstplan (Reiter Personen, Funktionen, Zeitachse), Prüfen
  (Probleme, Fairness), Eingaben, Personen, Einstellungen (Regeln, Stammdaten, Daten, auf dem Desktop Updates).
  Die Monatsauswahl steht nur auf Seiten, die zu einem Monat gehören. Die Rolle Lesen sieht Dienstplan, Personen
  und Fairness.
- **Prüfen:** alle Regelverstöße, Überbesetzungen und auffälligen Qualitätsregeln des Plans, nach Regel, Person
  oder Tag gruppiert und filterbar; der offene Bedarf nach Tag mit „Auf Anfrage verfügbar“; Prüfungen der
  Stammdaten (Personen ohne Bereich oder ohne planbare Schicht, Bereiche ohne Bedarf, unstimmige gewohnte
  Verteilung), jeweils mit dem, was zu tun ist.
- **Fairness:** zeigt die Belastungen, die die Fairness-Regeln vergleichen (Nächte, Wochenenden, Feiertage,
  fair verteilte Dienste je verfügbare Tage, mit den Vormonaten), statt der Umrechnung auf 40 Wochenstunden.
- **Personen:** eine durchsuchbare Liste und eine Seite je Person mit Kennzahlen, „Warum dieser Dienst?“ und einem
  einzigen Formular für Stammdaten, Eintritt und Austritt, gewohnte Verteilung, Einschränkungen und
  Familienregeln. Neu bei den Einschränkungen: je Bereich „ganzer Bereich: keine / nur auf Anfrage / nie“, mit
  „gemischt“, wenn die Schichten verschieden sind. Die Stammdaten enthalten keine Personen mehr; jede Tabelle hat
  ein Suchfeld.
- **Eingaben:** Abwesenheiten werden als Zeitraum eingegeben und angezeigt (eine Zeile je Zeitraum), ein Filter
  nach Person gilt für Abwesenheiten, Wünsche und Vorgaben.
- **Daten:**
  - **Änderungen als Korrekturdatei exportieren:** Was seit dem letzten Import in Dispofold an Personen,
    Einschränkungen und Bedarf geändert wurde, als Korrekturdatei (Version 2) für das Exportprogramm; was die Datei
    nicht ausdrücken kann (etwa neu angelegte Personen), steht als Hinweis daneben.
  - **Import mit „Änderungen aus Dispofold behalten“:** wendet diese Änderungen auf den neuen Datensatz an; eine
    Vorschau zeigt vorher, was übernommen wird und wo auch der neue Datensatz etwas geändert hat (dort gilt der Wert
    aus Dispofold).
  - **Anonymisieren:** Datensatz und Plan des Monats mit Pseudonymen (P001, P002, ...) zum Weitergeben, dazu ein
    getrennter Schlüssel, der bei der Planung bleibt. Findet die Prüfung danach noch einen Namen, wird nichts
    erzeugt.
- **Hilfe:** eine Einleitung auf jeder Seite und ein Hilfeknopf „i“ bei jeder Regel, jedem Gewicht, jeder
  Einstellung, jeder Kennzahl und jedem Formularfeld; mit Maus, Tastatur und Touch bedienbar.
- **Anleitung** neu gegliedert, mit „So funktioniert es“ und „Typischer Ablauf“, neue Bilder.
- **Rolle Lesen:** bekommt die Personalnummer (`externalId`) nicht mehr; die Seite Fairness zeigt ihr die Anzahlen ohne
  Umrechnung und ohne die neuen Belastungen, die Seite einer Person keine gewohnte Verteilung.
- **Schnittstelle:** neu `GET /api/plans/{m}/problems`, `POST /api/import/preview`, `POST /api/import/dataset?keep=true`,
  `GET /api/data/corrections`, `GET /api/data/anonymized?month=`; in den Kennzahlen je Person `weekendLoad`,
  `holidayLoad`, `unpopularLoad` (für die Rolle Lesen leer). Details: [docs/api.md](docs/api.md).
- **Betrieb:** eine Datenbankänderung (V4, der unveränderte letzte Import), die beim Start automatisch läuft. Nach
  dem Update gibt es den Ausgangsstand erst mit dem nächsten Import; bis dahin melden Korrekturdatei und
  „Änderungen behalten“ das. Keine Änderung an `docker-compose.yml` oder `.env`.

## 0.10.0 (2026-11-17)

Eine Einstellung für die Nachtdienste und eine einfachere Seite Regeln & Gewichte.

- **Nachtdienste:** neue Einstellung oben auf der Seite Regeln. „Wie bisher“ (Standard, Verhalten wie bisher):
  Personen mit gewohnter Verteilung behalten ihren Nachtanteil und sind nicht im Nachtausgleich. „Gleichmäßig“:
  der Nachtanteil der gewohnten Verteilung zählt nicht, alle sind im Nachtausgleich; die übrigen Anteile (Früh,
  Tag, Spät) gelten weiter für die Dienste außer Nächten, die Anteile je Bereich bleiben.
- **Nie Nacht:** In beiden Einstellungen ist nicht im Nachtausgleich und wird für fehlende Nächte nicht bestraft,
  wer eine Einschränkung „nie“ auf alle Nachtschichten seiner Bereiche hat (für jeden Tag) oder eine Familienregel
  „keine Nacht“ an allen sieben Wochentagen. Im Demomonat sinkt dadurch die Zahl der Verglichenen bei „Wie
  bisher“ etwas.
- **Sichtbar:** Die Seite Person zeigt in der Kachel „Nächte“, ob die Person ihrer Verteilung folgt, nie Nacht
  macht oder im Nachtausgleich ist (mit Belastung und Mittel); die Fairness-Übersicht markiert, wer nicht
  verglichen wird. Bei „Wie bisher“ und Gewicht 0 der gewohnten Verteilung warnt die Regelseite, dass Personen mit
  Verteilung dann keine Regel für Nächte haben.
- **Regeln & Gewichte** in drei Abschnitten:
  - Planungsziele: Nachtdienste, Dienstblöcke (von ... bis ... Tagen), Wünsche (höchstens ... je Person),
    Faire Verteilung (über die letzten ... Monate), Stunden treffen (höchstens ... % über dem Ziel, Stundenkonto
    ausgleichen ... % je Monat), Familienregeln; je mit **Wichtigkeit** weniger, normal, mehr (halbe, Standard-,
    doppelte Gewichte). Von Hand gesetzte Gewichte zeigen „angepasst“.
  - Gesetz und Betriebsvereinbarung: Ruhezeiten, Höchstwerte je Dienst, Woche und Monat, Wochenschnitt, freie
    Sonntage, Feiertagsarbeit; als Text, „Ändern“ schaltet die Felder frei.
  - Erweitert (zugeklappt): alle Gewichte einzeln, das Nachtfenster, die übrigen Regeln und der ganze
    Regelkatalog.
- Gespeicherte Regeln älterer Versionen laden unverändert; ohne Einstellung gilt „Wie bisher“.
- **Schnittstelle:** `rules.nightDistribution` (`HABIT`, `EVEN`); in den Kennzahlen je Person `nightPool`,
  `nightReason`, `nightLoad`, `nightMean` (für die Rolle Lesen leer).
- Betrieb: keine Änderung an Datenbank, `docker-compose.yml` oder `.env`.

## 0.9.0 (2026-11-17)

Einfachere Oberfläche: was am Plan nicht stimmt, steht oben; ein Name je Begriff. Die Planungsergebnisse sind
unverändert.

- **Dienstplan, Kopf:** Planen, Stopp und Fixierungen lösen stehen in einer Zeile. Startwert, Zeitlimit,
  Schrittzahl, Neu beginnen und der Score stehen unter „Erweitert“ (zugeklappt). Drucken, Export (XLSX, CSV,
  JSON) und Monat abschließen sind im Menü „Ausgabe“; Plan nach Funktion hat dasselbe Menü mit Drucken und
  Export. Die Legende ist zugeklappt und merkt sich ihren Zustand.
- **Statuszeile:** Eine farbige Schlagzeile statt des Scores, z. B. „Plan verwendbar: keine Regelverstöße,
  keine Lücken“, „3 Lücken (16 Personenstunden)“ oder „2 Regelverstöße“. Darunter ein Knopf je verletzter
  Regel und je Qualitätsregel mit großem Anteil am Score, meist mit der Zahl der Treffer; ein Klick listet, wen
  es an welchem Tag betrifft.
- **Lückenzeile:** Die Zeile „Bedarfslücken“ im Dienstplan und die Zeile „offen“ in Plan nach Funktion bleiben
  beim Scrollen oben stehen.
- **Regeln:** Speichern steht in einer Leiste, die immer sichtbar ist; vor dem Verlassen mit ungespeicherten
  Änderungen kommt eine Rückfrage. Gewichte sind Zahlenfelder mit Standardwert und „Zurücksetzen“. Die
  Regeltexte nennen die eingestellten Werte. „Ausgleich Stundenkonto je Monat“ wird in Prozent eingegeben
  (25 % statt 0,25; gespeichert wird wie bisher der Anteil).
- **Person:** Eine Kachel „x h von Ziel y h (Soll z h)“ mit einer Erklärung von Soll und Ziel statt fünf
  Kacheln. „Warum dieser Dienst?“ in Worten und Zahlen, ohne Score-Werte.
- **Begriffe, überall gleich (Oberfläche, Druck, Anleitung):**
  - Die drei Gruppen der Regeln heißen „Regelverstoß“, „Bedarf“ und „Qualität“ (statt hart, mittel, weich).
  - Die Regel „Sollstunden“ heißt „Stunden treffen“; für Stunden gibt es nur noch „Soll“ und „Ziel“.
  - „Fixe Dienste“ in den Eingaben heißen „Vorgaben“; „fixiert“ steht nur noch für fixierte Zellen im Plan.
  - „Plan veraltet: neu planen“ statt „Eingaben geändert“ und „Vormonat geändert“; der Grund steht im Tooltip.
  - „Familienregel“ statt „Familienwunsch“, „Gewohnte Verteilung“ als einziger Name der Verteilung.
  - „Tage außerhalb der Blocklänge“ statt „Blocktage abweichend“.
  - „Auf Anfrage verfügbar“ statt „Wer kann gefragt werden?“.
  - Stand des Plans am Bildschirm und im Druck: „Entwurf“ oder „abgeschlossen“.
- **Stammdaten:** Die Personentabelle zeigt Bereichsnamen statt Kürzel, das Formular Name und Kürzel, auch bei
  den Feldern der gewohnten Verteilung. Wo die gewohnte Verteilung bearbeitet oder gezeigt wird (Stammdaten,
  Person), steht: Wer Anteile je Schichtart hat, ist nicht im Nachtausgleich („Fairness Nachtdienste“) und
  nicht in der „Abwechslung Dienste“.
- **Monat abschließen:** Der Dialog zeigt eine Prüfliste (Regelverstöße, offene Lücken, Plan aktuell). Mit
  offenen Punkten braucht das Abschließen eine zweite Bestätigung. Neu auch im Menü „Ausgabe“ des Dienstplans.
- **Rolle Lesen:** Import/Export steht nicht mehr in der Navigation; die Adresse der Seite zeigt den Dienstplan.
  Die Legende zeigt nur, was diese Rolle sieht.
- **Import/Export:** Keine Dateipfade und Formatangaben mehr auf der Seite; „Demodaten laden“ steht unter
  „Erweitert“.
- **Schnittstelle:** neuer Lesezugriff `GET /api/plans/{month}/hits` liefert die Treffer des Plans je Regel in
  einer Anfrage (für die Liste hinter den Knöpfen der Statuszeile).
- Betrieb: keine Änderung an Datenbank, `docker-compose.yml` oder `.env`.

## 0.8.0 (2026-11-17)

Drucken aus beiden Planansichten, Dezimalwerte in den Formularen.

- **Drucken:** Dienstplan und Plan nach Funktion haben den Knopf „Drucken“. Die Druckansicht ist A4 quer, mit
  einer Kopfzeile (Monat, Stand „Entwurf“ oder „abgeschlossen“, Druckdatum) und einer Legende; der Monat steht
  in zwei Hälften (Tag 1 bis 15, Tag 16 bis Monatsende), jede auf einer neuen Seite, der Tabellenkopf auf jeder
  Seite. Menü und Bedienelemente werden nicht gedruckt. Der Dienstplan druckt dieselben Personen und Gruppen
  wie am Bildschirm, mit Abwesenheiten, Ersatzruhe, fixierten Diensten, geplanten Stunden und Bedarfslücken.
  Neu im Dienstplan: die Auswahl „Anzeige“ („Nachname Vorname“ oder „Kürzel“), auch für den Druck. Die Rolle
  Lesen druckt nur, was sie am Bildschirm sieht. Im Desktop-Programm öffnet sich der Druckdialog des Systems.
- **Formulare:** Wochenstunden und Stundenkonto mit zwei Nachkommastellen (z. B. 41,75 aus einem Import) ließen
  sich nicht speichern, auch wenn nur ein anderes Feld geändert wurde. Diese Felder und die Dezimalwerte auf der
  Seite Regeln nehmen jetzt jeden Wert, den das Programm speichert.
- Betrieb: keine Änderung an Datenbank, `docker-compose.yml` oder `.env`.

## 0.7.0 (2026-11-15)

Gewohnte Verteilung der Dienste je Person und freie Sonntage.

- **Gewohnte Verteilung:** Eine Person kann Anteile ihrer Dienste je Schichtart (Früh, Tag, Spät, Nacht) und
  je Bereich haben, z. B. aus der Historie exportiert (neues optionales Feld `shiftMix`). Die Planung folgt
  ihnen (weiche Regel „Gewohnte Verteilung“, Gewicht 100). Unter Stammdaten bearbeiten oder entfernen; die
  Personenansicht zeigt geplante gegen gewohnte Anteile. Für Personen mit Verteilung entfallen die
  Nacht-Fairness und die Abwechslung (sonst würden sie die Verteilung einebnen). Ältere Datensätze ohne das Feld
  laden unverändert.
- **Freie Sonntage:** Jede Person hat im Kalendermonat mindestens zwei Sonntage ohne Dienst (harte Regel,
  einstellbar auf der Seite Regeln, 0 schaltet sie aus). Ein Sonntag ist frei, wenn kein Dienst ihn von 0 bis
  24 Uhr berührt, auch kein Nachtdienst von Samstag auf Sonntag; Abwesenheiten zählen als frei.
- Rolle Lesen: Verteilung und ihre Treffer sind nur für die Planung sichtbar.
- Betrieb: keine Änderung an Datenbank, `docker-compose.yml` oder `.env`.

## 0.6.0 (2026-11-15)

Blöcke statt einzelner freier Tage, auch wenn der Bedarf weniger Arbeit braucht, als die Ziele hergeben.

- **Ziel für diesen Plan:** Braucht der Bedarf weniger Arbeit, als die Ziele aller Personen zusammen ergeben,
  wird jedes Ziel um denselben Anteil verkleinert (angerechnete Abwesenheiten und offene Ersatzruhe bleiben).
  Die weiche Sollstunden-Regel misst gegen dieses Ziel, die harte Obergrenze weiter gegen das echte Ziel. Die
  Personenansicht zeigt Soll, Ziel und Ziel für diesen Plan.
- **Blöcke bevorzugt:** Standardgewichte „Einzelner freier Tag“ 10000 (vorher 400) und „Blöcke von 2 bis 4
  Diensten“ 6000 (vorher 600). Im Demomonat sanken die einzelnen freien Tage von 261 auf 76, unerfüllte
  Wünsche stiegen von 24 auf 38. Gespeicherte Gewichte bleiben; auf der Seite Regeln lassen sie sich auf die
  neuen Standards setzen.
- **Statuszeile und Analyse:** Zahl der einzelnen freien Tage und der Blocktage außerhalb von 2 bis 4
  (`singleDaysOff`, `blockDays`); in den Kennzahlen je Person `goalHours` und `scaledGoalHours`.
- Rolle Lesen: Treffer zu Sollstunden und Höchststunden sind nur für die Planung sichtbar (sie enthalten das
  um das Stundenkonto korrigierte Ziel).
- Betrieb: keine Änderung an Datenbank, `docker-compose.yml` oder `.env`.

## 0.5.0 (2026-11-15)

Keine doppelt besetzten Positionen mehr, nur um Sollstunden zu füllen.

- **Überbesetzung zählt jetzt wie fehlender Bedarf auf der mittleren Stufe:** Personen über der Höchstbesetzung
  (ohne Höchstbesetzung über der Mindestbesetzung) und Dienste ganz ohne Bedarf wiegen schwerer als jede weiche
  Regel, auch die Sollstunden. Ist der Bedarf gedeckt, bleiben übrige Sollstunden offen, statt Positionen
  doppelt zu besetzen. Fehlender Bedarf wiegt weiter schwerer als jede mögliche Überbesetzung: Eine Lücke wird
  gefüllt, wenn jemand frei ist.
- **Statuszeile:** ungedeckter Bedarf und Überbesetzung getrennt in Personenstunden, auch während der Planung.
- Von Hand gesetzte und fixe Dienste dürfen überbesetzen; sie erscheinen dann in der mittleren Stufe.
- Regeln: Die Gewichte von `overstaffing` und `uselessDuty` sind fest. Gespeicherte Werte laden weiter und
  werden ignoriert.
- REST-Schnittstelle: Die Analyse liefert `uncoveredHours` und `overstaffedHours`.
- Betrieb: keine Änderung an Datenbank, `docker-compose.yml` oder `.env`.

## 0.4.0 (2026-11-15)

Der Solver plant niemanden mehr weit über sein Ziel, und Lücken stehen im Plan nach Funktion einmal je Bereich.
Passt zum Bedarf aus der tatsächlichen Besetzung der Vormonate, den der Export jetzt standardmäßig erzeugt.

- **Höchststunden im Monat (harte Regel `maxMonthHours`):** Die angerechneten Stunden einer Person (Dienste,
  angerechnete Abwesenheiten, Ersatzruhe) dürfen das Ziel des Monats um höchstens eine Toleranz überschreiten,
  Standard 10 %, auf der Seite Regeln einstellbar. Bisher füllte der Solver Lücken mit Teilzeitkräften bis zur
  gesetzlichen Wochengrenze auf. Von Hand gesetzte Dienste darüber erscheinen als harter Verstoß; die Liste
  „Wer kann gefragt werden?“ nennt niemanden, den der Dienst über die Grenze brächte.
- **Plan nach Funktion:** Eine Bedarfslücke steht nur noch einmal je Bereich, in der Zeile „offen“ mit Zahl und
  Uhrzeit, statt bei jeder Schicht, die sie überschneidet.
- Betrieb: keine Änderung an Datenbank, `docker-compose.yml` oder `.env`. Gespeicherte Regeln ohne die neue
  Toleranz bekommen 10 %.

## 0.3.0 (2026-11-15)

„Nur auf Anfrage“ heißt jetzt: Die Planung fragt, das Programm plant es nie selbst ein. Neu ist die Ansicht
Plan nach Funktion.

- **„Nur auf Anfrage“ plant das Programm nie selbst ein**, auch nicht, wenn dadurch eine Bedarfslücke bleibt.
  Die Planung fragt die Person und setzt den Dienst von Hand (fixiert) oder als fixen Dienst in den
  Eingaben; ein solcher Dienst ist kein Verstoß und bleibt als Anfrage-Dienst markiert. Ein nicht fixierter
  Anfrage-Dienst aus einem früheren Plan fällt bei der nächsten Planung weg.
- **Wer kann gefragt werden?** Zu jeder Bedarfslücke (Zeile „Bedarfslücken“ im Dienstplan, Lückenliste der
  Bereichs-Zeitachse, Plan nach Funktion) zeigt Dispofold die Personen, die den Dienst auf Anfrage übernehmen
  könnten, die mit den wenigsten Stunden zum Soll zuerst. Ein Klick auf den Namen setzt den Dienst.
- **Plan nach Funktion:** eine zweite Ansicht desselben Plans mit den Schichten je Bereich als Zeilen und den
  Tagen als Spalten; fehlende Besetzung steht als „fehlt“ in der Zelle. In den Zellen wahlweise Kürzel oder
  „Nachname Vorname“.
- Regeln: Das Gewicht von `onRequest` ist fest und auf der Seite Regeln nicht mehr einstellbar. Gespeicherte
  Einstellungen mit diesem Gewicht laden weiter.
- Betrieb: keine Änderung an der Datenbank, an `docker-compose.yml` oder `.env`.
- REST-Schnittstelle: neu `GET /api/plans/{month}/candidates`; `GET /api/constraints` liefert `tunable`.

## 0.2.0 (2026-11-15)

Stammdaten werden jetzt in Dispofold gepflegt. Ein Import aus dem bisherigen System ist nur noch zum Start nötig.

- **Stammdaten bearbeiten** (Rolle Planung): Personen, Bereiche, Schichten, Bedarf, Feiertage und
  Abwesenheitsarten anlegen, ändern und entfernen. Je Person auch Einschränkungen und Familienregeln; beide
  stehen jetzt auch in der Personenansicht.
- Jede Änderung wird mit derselben Prüfung wie ein Import geprüft; bei Fehlern wird nichts gespeichert.
- **Entfernen:** Was ein abgeschlossener Monat oder die importierte Historie verwendet, bleibt (für Personen
  stattdessen den Austritt eintragen). Verweise in offenen Monaten werden nach einer Rückfrage mit entfernt;
  betroffene Pläne zeigen „Eingaben geändert“.
- Neue Personen und Schichten bekommen ihre Id vom Programm (`PN1`, `SN1`, ...). Bereiche und
  Abwesenheitsarten behalten ihr Kürzel als Id; es wird beim Anlegen eingegeben und nach dem Entfernen nicht
  wieder vergeben.
- Hat jemand anderer inzwischen gespeichert, fragt Dispofold wie bei den Eingaben eines Monats nach.
- **Datensatz exportieren** unter Import/Export: Stammdaten und alle Planungsmonate als Datensatz zum
  Wiedereinspielen. Die Datei enthält Personaldaten.
- **Import:** Wurden die Stammdaten seit dem letzten Import in Dispofold geändert, fragt der Import vorher
  nach und bietet den Export an.
- Betrieb: Beim ersten Start ergänzt Dispofold die Datenbank selbst (Migration V3). `docker-compose.yml` und
  `.env` bleiben unverändert.
- REST-Schnittstelle: Der Endpunkt `PUT /api/dataset/people/{id}` verlangt jetzt die Revision (`If-Match`) und
  antwortet mit `MasterChange`; siehe [docs/api.md](docs/api.md).

## 0.1.0 (2026-11-13)

Erste Version: Monatsplanung mit Solver, Eingaben, Monatsabschluss, Exporte, Import aus dem Datenformat,
Server-Betrieb mit Docker und Desktop-Programm für Windows, Linux und macOS mit signierten Updates.
