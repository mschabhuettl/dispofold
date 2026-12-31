# Begriffe

Die Wörter, die Dispofold auf seinen Seiten und in dieser Anleitung verwendet, jeweils mit einem Verweis auf die
Seite, die mehr dazu sagt. Jeder Begriff steht für genau eine Sache; die Oberfläche verwendet keine anderen Namen
dafür.

## Abgeschlossen

Status eines Monats, dessen Plan fertig ist. Seine Zahlen stehen in der [Historie](#historie), Plan und Eingaben
sind nur noch lesbar. Gegenstück: [Entwurf](#entwurf). Siehe [Monat abschließen](monatsabschluss.md).

## Abwesenheit

Ein Tag oder Zeitraum, an dem eine Person nicht da ist, etwa Urlaub oder Krankenstand. An diesen Tagen plant das
Programm keinen Dienst. Die **Abwesenheitsart** legt fest, ob die Tage das [Soll](#soll) senken, das
[Stundenkonto](#stundenkonto) belasten oder [Ersatzruhe](#ersatzruhe) sind. Siehe
[Abwesenheiten, Wünsche und Vorgaben](eingaben.md#abwesenheiten).

Im Plan steht eine Abwesenheit mit dem [Code](#code) ihrer Art, kursiv. Die Demodaten haben diese Arten; echte Daten
bringen ihre eigenen mit, die Liste steht unter **Stammdaten**, **Abwesenheitsarten**:

| Code | Abwesenheit | Code | Abwesenheit |
|---|---|---|---|
| U | Urlaub | KA | Karenz |
| K | Krankenstand | PF | Pflegefreistellung |
| ER | Ersatzruhe | SU | Sonderurlaub |
| ZA | Zeitausgleich | FB | Fortbildung |
| KUR | Kur und Rehabilitation | REI | Dienstreise |
| AU | Arbeitsunfall | PM | Papamonat |

Steht in einer Zelle ein Code mit Schrägstrich, etwa „K/S1“, ist das ein Konflikt: ein Dienst trotz Abwesenheit.

## Abzüge der Planqualität

Die Zahl der Gruppe [Qualität](#qualität) in der [Bewertung](#bewertung): Jede Qualitätsregel zieht für jede
Abweichung etwas ab, mal ihrem [Gewicht](#gewicht). Die Zahl ist nie 0 und hat für sich keine Bedeutung; sie hilft
nur, zwei Pläne desselben Monats zu vergleichen. Die Bewertung nennt deshalb statt der Zahl die Qualitätsregeln mit
dem größten Anteil daran, in Prozent; die Zahl selbst steht hinter dem „i“. Kein Fehler.

## Angerechnet

Stunden, die zählen, als wäre gearbeitet worden: Abwesenheitstage, die das Soll senken, und Ersatzruhetage, je
Arbeitstag Wochenstunden durch 5 oder, je nach Abwesenheitsart, die Stunden des Dienstes, den die Abwesenheit
ersetzt hat. Die Planung vergleicht geplante plus angerechnete Stunden mit dem [Ziel](#ziel).

## Bedarf

Wie viele Personen ein [Bereich](#bereich) zu welcher Uhrzeit braucht: eine **Mindestbesetzung** (Spalte
**Mindestens**) und auf Wunsch eine **Höchstbesetzung** (Spalte **Höchstens**; „= Mindestens“ heißt, es ist keine
eigene gesetzt, dann gilt die Mindestbesetzung auch als Höchstbesetzung), an bestimmten Wochentagen, an Feiertagen
oder an einem Datum. Fehlt jemand, ist das eine [Lücke](#lücke); sind mehr Personen da, ist das
[Überbesetzung](#überbesetzung). Der Bedarf ist neben den
Regeln die wichtigste Vorgabe für die Planung. Siehe [Bereiche, Schichten und Bedarf](stammdaten.md#bedarf).

## Belastung

Wie viele Nächte, Wochenenden, Feiertage und [fair verteilte Dienste](#fair-verteilte-dienste) eine Person hat, umgerechnet
auf 30 verfügbare Tage bei 40 Wochenstunden, mit den Vormonaten. So sind Teilzeit und lange Abwesenheit
vergleichbar. Die [Fairness](#fairness) vergleicht die Belastung. Siehe [Auswertungen](auswertungen.md#fairness).

## Bereich

Ein Arbeitsplatz oder Aufgabengebiet mit eigenen Schichten und eigenem Bedarf, im Demodatensatz zum Beispiel
„Notrufannahme“. Eine Person wird nur in ihren Bereichen eingeplant. Siehe
[Bereiche, Schichten und Bedarf](stammdaten.md).

## Betroffene Regeln

Die Knöpfe unter **Prüfen**: je Regel mit Regelverstößen einer bei den Regelverstößen, je Qualitätsregel mit
großem Anteil an der Bewertung einer unter **Hinweise zur Qualität**, **Kennzahlen des Plans**, mit der Zahl der
Treffer. Ein Klick listet Person und Tag. Siehe [Kennzahlen des Plans](planen.md#kennzahlen-des-plans).

## Bewertung

Wie gut ein Plan ist, in den drei Gruppen [Regelverstoß](#regelverstoß), Bedarf und [Qualität](#qualität), die
streng nacheinander zählen. Sie steht unter **Prüfen**, **Hinweise zur Qualität**, **Kennzahlen des
Plans** in Worten, etwa
„Regelverstöße 0, fehlende Besetzung 0 Personenstunden, Überbesetzung 74,5 Personenstunden, Qualität: Abzüge
vor allem durch Dienstblöcke 41 %, Einzelne freie Tage 22 %, Wünsche 9 %“. Je kleiner jede Zahl, desto besser; nur
Regelverstöße und fehlende Besetzung sind Fehler. Die [Abzüge der Planqualität](#abzüge-der-planqualität) als Zahl
stehen hinter dem „i“, die Rohzahl (technisch der Score, etwa `0hard/-5400medium/-5952198soft`) im Tooltip. Für den Alltag reicht die Farbe der
Überschrift über dem Plan. Siehe [Wie das Programm plant](wie-plant.md).

## Code

Wie eine Schicht, ein Bereich oder eine Abwesenheitsart im Plan steht, zum Beispiel „A1“ für eine Schicht oder „U“
für Urlaub. Bei Bereichen und Abwesenheitsarten ist der Code zugleich die Id und lässt sich nach dem Anlegen nicht
mehr ändern. Personen haben stattdessen ein [Kürzel](#kürzel). Siehe [Ids und Codes](stammdaten.md#ids-und-codes).

## Datensatz

Eine JSON-Datei mit allen [Stammdaten](#stammdaten) und den Eingaben von Planungsmonaten, wie sie das
[Exportprogramm](#exportprogramm) liefert oder Dispofold mit **Datensatz exportieren** speichert. Siehe
[Daten und Korrekturdatei](daten.md).

## Dienstblock

Mehrere Diensttage hintereinander. Die Planung bevorzugt Blöcke in der eingestellten Länge (Standard 2 bis 4 Tage);
kürzere und längere Blöcke kosten in der [Qualität](#qualität). Siehe [Regeln einstellen](einstellungen.md).

## Durchrechnung

Der Zeitraum, über den der Wochenschnitt einer Person zählt, Standard das Kalenderhalbjahr (Jänner bis Juni, Juli
bis Dezember). Im Schnitt dieses Zeitraums darf eine Person höchstens ihre eigenen Wochenstunden plus einen
Spielraum arbeiten (Standard 10 %, nie mehr als 46,16 h je Woche); einzelne Wochen dürfen darüber liegen. Die
Vormonate kommen aus der [Historie](#historie). Siehe [Regeln einstellen](einstellungen.md).

## Eingaben

Was in einem Monat dazukommt: Abwesenheiten, Wünsche und Vorgaben, unter **Planen**, **Eingaben**. Sie gelten nur für
ihren Monat. Gegenstück: die [Stammdaten](#stammdaten), die für alle Monate gelten. Siehe [Abwesenheiten, Wünsche und
Vorgaben](eingaben.md).

## Einlesen

Aus der Quelle lesen, unter **Daten übernehmen** vor dem Übernehmen: Dispofold liest die Quelle (eine Datensatz-Datei
im Schritt **Datei laden** oder, mit einer Erweiterung, deren Quelle) und zeigt, was darin steht. Das ändert noch
nichts in Dispofold; erst [Übernehmen](#übernehmen) tut das. Siehe [Übernehmen](daten.md#übernehmen).

## Einschränkung

Eine Abweichung vom [Zustand eines Bereichs](#zustand-eines-bereichs): eine Schicht oder alle Schichten einer
[Schichtart](#schichtart), an jedem Tag oder an einem Wochentag, auf Wunsch befristet. **nie** heißt: Das Programm
plant es nie, auch nicht von Hand ohne Regelverstoß. **nur von Hand** heißt: Das Programm plant es nie von selbst,
die Planung kann den Dienst aber nach Rückfrage setzen. Bis Version 0.25 hieß das „nur auf Anfrage“. Siehe
[Person bearbeiten](personen.md#person-bearbeiten).

## Einzelne freie Tage

Ein freier Tag zwischen zwei Diensten, ohne Abwesenheit und ohne Ersatzruhe an diesem Tag. Er erholt wenig und
kostet deshalb in der Qualität. Die Zahl steht unter **Prüfen** bei den Kennzahlen des Plans; sie ist ein Hinweis, kein Regelverstoß, sondern ein Maß für die
Güte des Plans.

## Entwurf

Status eines Plans, der noch geändert und neu geplant werden kann. Vor der ersten Planung steht als Status „noch
kein Plan“. „Entwurf (abgebrochen)“ heißt, die letzte Planung wurde gestoppt oder abgebrochen (siehe
[Planen](planen.md)). Gegenstück: [abgeschlossen](#abgeschlossen).

## Ersatzruhe

Ein freier Tag als Ausgleich für einen Dienst an einem Feiertag, im Plan „ER“. Wer einen Feiertagsdienst hat,
erwirbt einen Ersatzruhetag; offene Ersatzruhetage plant das Programm in den Folgemonaten ein.

## Erweitert

Ein zugeklappter Abschnitt mit Einstellungen, die man für den Anfang nicht braucht. Es gibt ihn unter
**Regeln** (Nachtzeit, die [Gewichte](#gewicht) und alle Regeln mit Beschreibung).

## Exportprogramm

Das Programm, das den [Datensatz](#datensatz) aus dem [Quellsystem](#quellsystem) erzeugt. Es wendet dabei die
[Korrekturdatei](#korrekturdatei) an. Es gehört nicht zu Dispofold; die IT richtet es ein.

## Fair verteilte Dienste

Dienste in Schichten, die in den Stammdaten **Fair verteilen** angekreuzt haben. Die Fairness verteilt sie
gleichmäßig auf alle, die sie machen können. Markiert wird nur, was jemand ankreuzt; Nächte haben ohnehin ihre
eigene Fairness-Regel.

## Fairness

Wie gleichmäßig die [Belastung](#belastung) verteilt ist. Die Planung gleicht über die letzten Monate aus. Siehe
[Auswertungen](auswertungen.md#fairness) und [regeln.md](../regeln.md#fairness).

## Familienregel

Eine persönliche Regel für bestimmte Wochentage, zum Beispiel wegen Kinderbetreuung: Ende spätestens, Beginn
frühestens oder keine Nacht. Die Planung hält sie ein, wenn es geht. Siehe
[Person bearbeiten](personen.md#person-bearbeiten).

## Fixiert

Eine Zelle im Plan, die die nächste Planung beibehält. Jede von Hand gesetzte Zelle ist fixiert; im Plan ist sie
eingerahmt. Im Menü **Plan** neben **Planen** fixiert **Plan fixieren** alle Dienste und Ersatzruhetage des Monats (freie Tage
bleiben offen), **Fixierungen lösen** gibt alle frei. Für einen ausgehängten Plan reicht meist
[Nur Lücken füllen](#planen-nur-lücken-füllen-verbessern-ganz-neu-planen). Anders als eine [Vorgabe](#vorgabe) gehört eine Fixierung zum
Plan, nicht zu den Eingaben. Siehe [Plan bearbeiten](plan-bearbeiten.md#von-hand-ändern-und-fixieren).

## Funktion

Eine Schicht eines Bereichs, so wie die Ansicht **Funktionen** den Plan zeigt: eine Zeile je besetzter Position. Siehe
[Plan nach Funktion](plan-bearbeiten.md#plan-nach-funktion).

## Gewicht

Wie stark eine Regel der Gruppe [Qualität](#qualität) zählt, eine ganze Zahl ab 0 (0 schaltet die Regel aus). Die
Gewichte stehen unter **Regeln**, **Erweitert**; meist reicht die [Wichtigkeit](#wichtigkeit).

## Gewohnte Schichten

Die Schichten, die in den Monaten der [Historie](#historie) die meisten Dienste ihres Bereichs hatten. Die
Übernahme aus einer Erweiterung schreibt zu jeder Schicht ihren Anteil (unter **Stammdaten** die Spalte **Anteil in
der Historie**). Eine Schicht unter **Seltene Schicht unter (%)** ist selten; die Regel **Gewohnte Schichten** meidet
sie. Siehe [Einstellungen](einstellungen.md).

## Gewohnte Schichten je Person

Die Schichten und Dienstlängen, die eine Person in den letzten Monaten der [Historie](#historie) vor dem Planungsmonat
selbst gearbeitet hat (**Gewohnheit aus den letzten … Monaten**, Standard 4). Die Übernahme aus einer Erweiterung zählt
sie je Person und Monat (zu sehen auf der Seite der Person unter **Gewohnte Schichten der Person**). Die Regel
**Ungewohnte Schicht** kostet je Dienst auf einer Schicht, die die Person darin nicht hatte, die Regel **Ungewohnte
Dienstlänge** mehr je Dienst in einer Längenklasse, die sie darin nicht oder nur selten hatte (etwa 12 Stunden für
jemanden, der zuletzt nur 10 Stunden gearbeitet hat). Selten heißt: weniger als 25 % ihrer Dienste darin; ein einzelner
Dienst in Vertretung macht eine Länge also nicht gewohnt. Hat die Person in der ganzen Historie weniger als 10 Dienste,
zählt keine Schicht als ungewohnt und nur eine Dienstlänge über ihrer längsten darin. Siehe [Einstellungen](einstellungen.md).

## Gewohnte Verteilung

Wie sich die Dienste einer Person üblicherweise verteilen, in Prozent je [Schichtart](#schichtart) und je Bereich,
zum Beispiel 90 % Tag und 10 % Nacht. Im Datensatz heißt das Feld `shiftMix`. Die Planung nähert die Dienste diesen
Anteilen an. Siehe [Person bearbeiten](personen.md#person-bearbeiten).

## Historie

Die Zahlen der abgeschlossenen Vormonate je Person: gearbeitete Stunden, Wochenstunden, Nächte, Wochenenden,
Feiertage, fair verteilte Dienste, Wünsche, Stundenkonto und Ersatzruhe. Sie zählt für die Fairness, für den
Wochenschnitt (Durchrechnung) und als Ausgangspunkt für Stundenkonto und Ersatzruhe des nächsten Monats.

## Höchststunden im Monat

Die Grenze, wie weit die Stunden einer Person über ihrem [Soll](#soll) liegen dürfen (Standard 10 %; beim festen
Anteil je Monat über ihrem [Ziel](#ziel)). Darüber ist es ein [Regelverstoß](#regelverstoß).

## Korrekturdatei

Die Datei `korrekturen.json` mit allen Änderungen, die in Dispofold an Personen, Einschränkungen und Bedarf gemacht
wurden. Das [Exportprogramm](#exportprogramm) wendet sie bei jedem Export an, so kommen die Änderungen mit jedem
neuen Datensatz wieder mit. Eine vorhandene Korrekturdatei lässt sich auch in Dispofold laden, etwa beim Umstieg
auf eine Erweiterung, die Daten liefert; die nächste Übernahme aus der Erweiterung wendet sie dann an. Siehe
[Daten und Korrekturdatei](daten.md#korrekturdatei) und [Korrekturdatei laden](daten.md#korrekturdatei-laden).

## Kürzel

Das Namenskürzel einer Person, zum Beispiel „WER“. Der Dienstplan kann statt der Namen die Kürzel zeigen (Anzeige
**Kürzel**). Schichten, Bereiche und Abwesenheitsarten haben stattdessen einen [Code](#code).

## Lücke

Eine Zeit, in der weniger Personen eingeplant sind, als der Bedarf verlangt (früher auch „Bedarfslücke“). Die Zeile
**Lücken** im Dienstplan zählt sie je Tag; die Überschrift über dem Plan zählt stattdessen die
[offenen Dienste](#offene-dienste). Eine Lücke ist kein Fehler des Programms, sondern heißt: Es war niemand mehr
frei, der den Dienst machen darf. Wer einspringen kann, nennt die Liste
[Wer kann einspringen?](#wer-kann-einspringen). Siehe [Planen und Prüfen](planen.md#lücken).

## Nachtausgleich

Die Fairness der Nachtdienste. Wer im Nachtausgleich ist, hängt von der Einstellung **Nachtdienste** ab: Bei „Wie
bisher“ folgen die Nächte der [gewohnten Verteilung](#gewohnte-verteilung), bei „Gleichmäßig“ werden sie auf alle
verteilt. Wer [nie Nacht](#nie-nacht) macht, ist nie im Nachtausgleich.

## Nie Nacht

Eine Person, die keine Nachtdienste macht, in einem dieser drei Fälle:

- Ihre Bereiche haben keine Nachtschicht.
- Sie hat Einschränkungen „Nie“ an **jedem Tag** (nicht sieben einzelne Wochentage), die zusammen jede Nachtschicht
  ihrer Bereiche abdecken, als Schichtart Nacht oder Schicht für Schicht, und die den ganzen Planungsmonat gelten. Eine Einschränkung nur für
  einige Wochentage, nur für einen Teil des Monats oder nur für eine von mehreren Nachtschichten genügt nicht.
- Sie hat eine Familienregel „keine Nacht“ an allen sieben Wochentagen.

Siehe [regeln.md](../regeln.md#nachtverteilung).

## Offene Dienste

Wie viele Dienste der Plan noch braucht, damit der Bedarf gedeckt ist, etwa „2 Dienste offen (17 Stunden
unbesetzt)“ in der Überschrift über dem Plan. Gezählt wird aus den [Lücken](#lücke): Lücken eines Bereichs, die
direkt aneinander anschließen, sind ein Dienst, soweit sie in die längste Schicht des Bereichs passen; fehlen zwei
Personen zugleich, sind es zwei. Die Stunden in Klammern sind fehlende Personen mal Stunden. Nach einer
Krankmeldung aus dem Dienstplan sind die Dienste der Person offene Dienste. Siehe
[Das Ergebnis lesen](planen.md#das-ergebnis-lesen).

## Personenstunden

Fehlende oder überzählige Personen mal Stunden. „8,5 Stunden unbesetzt“ heißt zum Beispiel: Eine Person
fehlt 8,5 Stunden lang, oder zwei Personen fehlen je 4 Stunden und 15 Minuten. „Überbesetzung 74,5 Personenstunden“
im ganzen Monat heißt: Zusammengezählt waren 74,5 Stunden lang eine Person mehr da als nötig, verteilt auf viele
Tage. Siehe [Lücke](#lücke) und [Überbesetzung](#überbesetzung).

## Plan veraltet

Hinweis über dem Dienstplan: Seit der letzten Planung haben sich Eingaben, Stammdaten, Regeln, die Historie oder
der Plan des Vormonats geändert. Abhilfe: neu planen. Siehe
[Hinweis „Plan veraltet: neu planen“](planen.md#hinweis-plan-veraltet-neu-planen).

## Planen: Nur Lücken füllen, Verbessern, Ganz neu planen

Die drei Arten, einen Plan zu planen, der schon Dienste hat; **Planen** fragt danach („Wie soll geplant werden?“).
**Nur Lücken füllen** lässt alle Dienste, freien Tage und Ersatzruhetage und setzt Dienste nur, wo Besetzung fehlt;
vorgewählt, sobald der Plan gedruckt oder exportiert wurde oder der Monat begonnen hat. **Verbessern** beginnt beim
jetzigen Plan und darf alles ändern, was nicht [fixiert](#fixiert) ist. **Ganz neu planen** beginnt von vorne;
nur fixierte Dienste und [Vorgaben](#vorgabe) bleiben. Siehe [Wie soll geplant werden?](planen.md#wie-soll-geplant-werden).

## Planungsmonat

Der Monat, um den es auf einer Seite geht. Er steht oben auf jeder Seite, die zu einem Monat gehört.

## Pseudonymisieren

Namen, Kürzel und Ids der Personen durch Pseudonyme (P001, P002, ...) ersetzen, damit Datensatz und Plan ohne
Personendaten weitergegeben werden können, etwa für eine Fehlersuche. Der Schlüssel dazu bleibt in der Planung.
Siehe [Pseudonymisieren](daten.md#pseudonymisieren).

## Qualität

Die dritte Gruppe der [Bewertung](#bewertung) eines Plans: wie gut der Plan ist, wenn er keine Regel verletzt und
den Bedarf deckt. Die Qualitätsregeln heißen im Programm so, auch auf den Knöpfen unter **Prüfen**
([Betroffene Regeln](#betroffene-regeln)): **Stunden treffen**, **Fairness Nachtdienste**, **Fairness
Wochenenden**, **Fairness Feiertage**, **Fairness fair verteilte Dienste**, **Wünsche**, **Dienstblöcke**,
**Einzelne freie Tage**, **Vorwärtsrotation**, **Abstand zwischen Tag und Nacht**, **Wechsel zwischen Tag und
Nacht**, **Nachtblöcke**, **Ganze Wochenenden frei**, **Ersatzruhe abbauen**, **Abwechslung
Dienste**, **Abwechslung Bereiche**, **Gewohnte Verteilung**, **Gewohnte Schichten**, **Ungewohnte Schicht**, **Ungewohnte Dienstlänge**,
**Vorrang im Bereich**, **Vorrang im Bereich, streng**, **Familienregel**, **Dienst nur von Hand**.
Treffer dieser Regeln sind Hinweise, keine Regelverstöße: Der Plan ist trotzdem verwendbar. Siehe
[Wie das Programm plant](wie-plant.md).

## Quellsystem

Das System, in dem die Personen und ihre Verträge gepflegt werden, etwa die Personalverwaltung. Dispofold bekommt
die Daten als [Datensatz](#datensatz) über das [Exportprogramm](#exportprogramm).

## Regelverstoß

Die erste und wichtigste Gruppe der Bewertung: Ruhezeiten, Höchstarbeitszeiten je Dienst und Woche, Höchststunden
im Monat, der Wochenschnitt über die Durchrechnung (je Person die eigenen Wochenstunden plus Spielraum), freie
Sonntage, frei mitten in einer Abwesenheit, Qualifikation, Abwesenheiten, Einschränkungen „nie“. Ein Plan mit Regelverstößen darf so nicht verwendet werden. Siehe
[regeln.md](../regeln.md#regelverstoß).

## Schicht

Ein Dienst mit Beginn und Ende in einem Bereich, im Plan mit seinem [Code](#code), zum Beispiel „A1“. Jede Schicht hat eine
[Schichtart](#schichtart) (früher „Kategorie“): Früh, Tag, Spät oder Nacht, oder „aus den Zeiten“.

Eine Schicht kann ab 0.80.0 [ruhen](stammdaten.md#eine-schicht-ruhen-lassen): Sie bleibt für abgeschlossene Monate
erhalten und wird in offenen nicht mehr geplant.

## Schichtart

Früh, Tag, Spät oder Nacht. Einschränkungen, die gewohnte Verteilung und die Abwechslung der Dienste beziehen sich
auf die Schichtart, nicht auf die einzelne Schicht.

## Soll

Die vertraglichen Stunden des Monats: Wochenstunden durch 5 je Arbeitstag (Montag bis Freitag ohne Feiertage),
ohne die Tage vor dem Eintritt und nach dem Austritt.

## Solver

Der Teil des Programms, der plant; die Anleitung sagt dafür „die Planung“. Er probiert in vielen Schritten Änderungen
am Plan aus und behält, was die Bewertung verbessert.

## Stammdaten

Was sich selten ändert: Personen, Bereiche, Schichten, Bedarf, Abwesenheitsarten und Feiertage. Sie kommen meist
als [Datensatz](#datensatz) aus dem Quellsystem und lassen sich in Dispofold ändern.

## Stand der letzten Übernahme

Was Dispofold bei der letzten Übernahme gespeichert hat, um später zu erkennen, was seither in Dispofold geändert wurde.
Daraus entstehen die [Korrekturdatei](#korrekturdatei) und die Vorschau von **Änderungen aus Dispofold behalten**.

## Stundenkonto

Die Plus- oder Minusstunden einer Person. Ein Teil davon fließt in das [Ziel](#ziel) jedes Monats; nach dem
Monatsabschluss steht der neue Stand in der Historie.

## Zustand eines Bereichs

Für jede Person und jeden ihrer Bereiche: **planbar** (die Planung darf sie in jeder Schicht des Bereichs
einplanen), **nur von Hand** (die Planung plant sie dort nie selbst, ein Dienst lässt sich aber von Hand setzen)
oder **nie** (ein Dienst dort ist ein Regelverstoß). Was für einzelne Schichten, Tage oder Zeiten abweicht, ist eine
[Einschränkung](#einschränkung). Siehe [Person bearbeiten](personen.md#person-bearbeiten) und
[Bereiche aller Personen](personen.md#bereiche-aller-personen).

## Überbesetzung

Mehr Personen eingeplant, als die Höchstbesetzung erlaubt (wo keine gesetzt ist, als die Mindestbesetzung
verlangt), oder Dienste, die gar keinen Bedarf abdecken. Gehört zur Gruppe Bedarf und steht in
[Personenstunden](#personenstunden). Kein Fehler: Sie entsteht vor allem, wo eine Schicht über mehrere Abschnitte
des Bedarfs reicht und der nächste Abschnitt weniger Personen braucht. Siehe
[Was die Zahlen bedeuten](zahlen.md#überbesetzung).

## Übernehmen

Der letzte Schritt unter **Daten übernehmen**, nach dem [Einlesen](#einlesen): Das Eingelesene ersetzt
die [Stammdaten](#stammdaten) und die Planungsmonate, die darin stehen, auf Wunsch mit den Änderungen aus Dispofold.
Siehe [Übernehmen](daten.md#übernehmen).

## Vorgabe

Ein Dienst oder freier Tag, der für einen Tag fest gilt, eingetragen unter **Eingaben**. Die Planung ändert ihn
nie, auch nicht beim Lösen der Fixierungen. Siehe [Abwesenheiten, Wünsche und Vorgaben](eingaben.md#vorgaben).

## Wer kann einspringen?

Die Liste der Personen, die einen [offenen Dienst](#offene-dienste) übernehmen können: Sie sind an dem Tag frei,
und der Dienst ergibt für sie keinen Regelverstoß. Personen, für die der Dienst nur von Hand geht, sind markiert und
stehen am Ende. Ein Klick auf einen Namen setzt den Dienst und fixiert ihn. Bis Version 0.31 hieß die Liste „Von
Hand einsetzbar“ und nannte nur diese Personen. Siehe [Wer kann einspringen?](plan-bearbeiten.md#wer-kann-einspringen).

## Wichtigkeit

Die Wahl **weniger**, **normal** oder **mehr** bei einem Schwerpunkt der Planung auf der Seite **Regeln**. Sie setzt
die [Gewichte](#gewicht) der Regeln dieses Schwerpunkts auf einmal. Siehe [Regeln einstellen](einstellungen.md#schwerpunkte-der-planung).

## Wunsch

Was sich eine Person für einen Tag wünscht: frei, Dienst, eine bestimmte Schicht oder eine Schicht nicht. Die
Planung erfüllt Wünsche, so gut es geht, und verteilt die Erfüllung gleichmäßig. Siehe
[Abwesenheiten, Wünsche und Vorgaben](eingaben.md#wünsche).

## Ziel

Die Stunden, die die Planung für eine Person im Monat anstrebt: das [Soll](#soll), korrigiert um einen Teil des
[Stundenkontos](#stundenkonto). Plusstunden senken das Ziel, Minusstunden erhöhen es. Standard: Das Konto soll am
Ende des Kalenderhalbjahrs bei 0 stehen, jeder Monat gleicht seinen Teil aus. Beispiel: Soll 160 h und
Stundenkonto +20 h im April (bis Ende Juni noch drei Monate) ergeben ein Ziel von 160 - 20 / 3 = 153,3 h. Statt
dessen lässt sich ein fester Anteil je Monat einstellen (25 %), siehe [Regeln einstellen](einstellungen.md). Braucht der Bedarf weniger Arbeit, als alle Ziele
zusammen ergeben, plant das Programm gegen ein **verkleinertes Ziel**: Jedes Ziel schrumpft um denselben Anteil.
