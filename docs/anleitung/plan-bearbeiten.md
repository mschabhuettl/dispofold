# Plan bearbeiten

Der Reiter **Dienstplan** unter **Planen** zeigt den Plan des gewählten Monats in drei Ansichten, die man oben unter
**Ansicht** wählt: **Nach Personen** (eine Zeile je Person, eine Spalte je Tag), **Funktionen** (derselbe Plan je
Schicht, siehe [Plan nach Funktion](#plan-nach-funktion)) und **Zeitachse** (siehe
[Bereichs-Zeitachse](#bereichs-zeitachse)). Hier ändert man einzelne Zellen, trägt Krankmeldungen ein, besetzt offene
Dienste und druckt den Plan. Planen und das Ergebnis lesen: [Planen und Prüfen](planen.md).

## Dienstplan

![Die Bedienelemente des Dienstplans, nummeriert](../screenshots/dienstplan-teile.png)

1. **Bereich:** zeigt nur die Personen eines Bereichs (Standard: **Alle Bereiche**). Die Wahl gilt, bis der
   Browser geschlossen wird.
2. **Suche:** zeigt nur Personen, deren Name oder Kürzel den Text enthält.
3. **Anzeige:** „Nachname Vorname“ (Standard) oder „Kürzel“ in der ersten Spalte; der Browser merkt sich die Wahl.
4. **Ausgeben:** öffnet die Seite zum Drucken, Exportieren und Abschließen des Monats.
5. **Legende:** ein Knopf öffnet die Zeichen und Farben in einem zweispaltigen Popover über dem Plan.
   Escape oder der Schließen-Knopf schließt ihn und setzt den Fokus zurück. Beim nächsten Laden ist er geschlossen.
6. **Lücken:** die Zahl der Lücken je Tag. Die Zeile bleibt beim Scrollen unter den Tagen stehen; ein Klick
   auf eine Zahl listet die Lücken des Tages, jede mit der Liste
   [Wer kann einspringen?](#wer-kann-einspringen).

Darüber stehen **Planen**, **Stopp** und das Menü **Plan** (mit **Plan fixieren** und **Fixierungen lösen**), bei
eigenen Planungswerten die Zeile **Eigene Planungswerte aktiv**, und die Zeile mit dem Ergebnis; beides beschreibt [Planen und Prüfen](planen.md). Hat der Plan einen Konflikt oder eine Lücke, führt
**Zum ersten Konflikt springen** (oder **Zur ersten Lücke springen**) unter dieser Zeile zur ersten solchen Zelle,
auch wenn der Plan dafür seitlich scrollen muss. Sonst erreicht man die Tage am Monatsende, indem man den Plan
seitlich scrollt (Wischen, Umschalt und Mausrad oder die Bildlaufleiste unten).

### Was in den Zellen steht

![Die Legende](../screenshots/legende.png)

- **Code der Schicht**, zum Beispiel „A1“, in der Farbe der Schicht; **·** heißt frei.
- **Abwesenheiten** mit ihrem Code (kursiv, in ihrer Farbe), Ersatzruhe als „ER“.
- **Wochenenden** und **Feiertage** sind hinterlegt, der Kopf eines Feiertags trägt „Fei“.
- **Fixierte Zellen** sind eingerahmt, eine geplante Ersatzruhe ist gestrichelt eingerahmt.
- **Konflikt:** ein Dienst trotz Abwesenheit, rot, mit beiden Codes („K/A1“). Das ist ein Regelverstoß.
- **Nur von Hand:** ein von Hand gesetzter Dienst, der für die Person nur von Hand geht, hat unten links eine
  kleine Ecke.
- Neben dem Namen stehen Kürzel und Wochenstunden; der Name führt zur Seite der Person.

Mit den Pfeiltasten bewegt man sich durch die Zellen, **Pos1** und **Ende** springen an den Anfang oder das Ende
der Zeile (mit Strg an den Anfang oder das Ende des Plans), **Bild auf** und **Bild ab** um zehn Zeilen. Enter
öffnet die Auswahl der Zelle.

## Wünsche ansehen

**Wünsche ansehen** (oben neben **Ausgeben**; die Rolle „nur lesen“ sieht keine Wünsche) listet alle Wünsche des
Monats mit dem, was der Plan daraus gemacht hat: **erfüllt**, **nicht erfüllt** mit dem Grund oder **nicht gezählt**.
Die Gründe erklärt [Was daraus wurde](eingaben.md#was-daraus-wurde). Darüber steht die Zahl der erfüllten von den
gezählten Wünschen. **Person** zeigt nur die Wünsche einer Person, die Zahl in Klammern ist die ihrer Wünsche.

**Im Plan zeigen** schließt die Liste und setzt die Auswahl auf die Zelle des Tages, auch mit der Tastatur (Tab bis
zur Zeile, Enter). Zeigt der Plan gerade nur einen Bereich oder ein Suchergebnis ohne diese Person, zeigt er danach
wieder alle. Escape schließt die Liste ohne Sprung.

Genauso führen andere Seiten zur Zelle einer Person an einem Tag: unter **Prüfen** der Tag eines Eintrags bei den
Qualitätshinweisen (nach Tag gruppiert **Im Plan zeigen**) und in der Liste hinter einem Regel-Chip, auf der Seite einer Person der Tag
unter **Warum dieser Dienst?** und unter **Eingaben** der Tag einer Abwesenheit, einer Vorgabe oder eines Wunsches.
Der Dienstplan öffnet sich mit der Auswahl auf dieser Zelle, mit der Maus oder mit Tab und Enter.

Die Liste ist nur zum Ansehen. Wünsche eintragen und ändern geht unter [Eingaben](eingaben.md#wünsche). Vor dem
ersten Planen und während einer Planung stehen die Wünsche ohne Ergebnis da.

## Von Hand ändern und fixieren

![Die Auswahl einer Zelle](../screenshots/zelle.png)

Eine Zelle anklicken (oder mit den Pfeiltasten hingehen und Enter drücken). Es öffnet sich eine Auswahl mit den
Schichten der Bereiche der Person, **frei** und **Ersatzruhe**; die jetzige Wahl ist fett. Darunter stehen
**Fixieren** (oder **Fixierung lösen**), **Tauschen …** und **Abwesenheit eintragen …**.

- Einen Dienst, **frei** oder **Ersatzruhe** wählen. Eine von Hand gesetzte Zelle ist danach **fixiert**: Die
  nächste Planung behält sie bei.
- **Fixieren** oder **Fixierung lösen** schaltet die Fixierung einer Zelle um, ohne den Dienst zu ändern.
- Eine Vorgabe aus den **Eingaben** bleibt auch beim Lösen der Fixierungen bestehen und wird nur dort entfernt; die
  Auswahl sagt das.
- **Tauschen …** (nur in der Ansicht **Nach Personen**) tauscht den Dienst mit einer anderen Person, siehe
  [unten](#dienste-tauschen).
- **Abwesenheit eintragen …** (nur in der Ansicht **Nach Personen**) trägt ab diesem Tag eine Abwesenheit ein, etwa eine
  Krankmeldung, siehe [unten](#abwesenheit-im-plan-eintragen). Geändert oder entfernt werden Abwesenheiten unter
  **Eingaben**; die Auswahl einer Abwesenheit sagt nur, welche es ist.
- Bei einem **Konflikt** (Dienst trotz Abwesenheit, etwa nach einer Abwesenheit, die unter **Eingaben** auf einen
  geplanten Dienst eingetragen wurde) bietet die Auswahl nur **Dienst entfernen (frei)** an.
- In der Auswahl wechseln Tab und die Pfeiltasten auf und ab zwischen den Knöpfen; Escape schließt sie ohne
  Änderung.
- Nach einer Änderung bietet die Meldung unten, „Geändert und gespeichert: …“, **Rückgängig** an; nach **Fixieren**
  heißt sie „Fixiert: …“, nach **Fixierung lösen** „Fixierung gelöst: …“, jeweils mit Name und Tag. Im Plan macht
  Strg+Z dasselbe, auch wenn die Meldung schon verschwunden ist, solange danach nichts anderes geändert wurde.

Eine [ruhende Schicht](stammdaten.md#eine-schicht-ruhen-lassen) steht nicht zur Wahl.

Ein von Hand gesetzter Dienst kann eine Regel verletzen, etwa die Ruhezeit. Dann steigen die **Regelverstöße**; die
Überschrift wird rot. Deshalb nach Änderungen von Hand die Zeile über dem Plan ansehen und vor dem Abschluss prüfen.
Während einer Planung und in einem abgeschlossenen Monat lassen sich Zellen nicht ändern.

## Dienste tauschen

Tauschen zwei Personen einen Dienst, ist das ein Schritt statt zwei Änderungen:

1. Die Zelle der ersten Person anklicken (oder mit den Pfeiltasten hingehen und Enter drücken) und **Tauschen …**
   wählen. Über dem Plan steht jetzt, was zu tun ist, und die Zelle ist farbig umrandet.
2. Die Zelle der anderen Person wählen, mit einem Klick oder mit den Pfeiltasten und Enter:
   - am selben Tag: Die beiden tauschen, was sie an diesem Tag haben, etwa einen Dienst gegen frei oder einen
     Frühdienst gegen einen Nachtdienst;
   - an einem anderen Tag: Dann brauchen beide an ihrem Tag einen Dienst. Jede Person übernimmt den Dienst der
     anderen und hat am eigenen Tag frei; dazu muss jede am Tag der anderen frei sein.
3. Das Fenster **Dienste tauschen** zeigt für beide Personen, welche Zellen sich ändern, die Stunden vorher und
   nachher mit dem Ziel, und welche Regelverstöße oder Nachteile neu wären oder sich ändern würden (etwa die
   Ruhezeit) und welche wegfielen. **Tauschen** speichert beide Seiten zusammen; die geänderten Zellen sind danach
   fixiert. **Abbrechen** oder Escape ändert nichts.

Escape oder **Tauschen abbrechen** über dem Plan beendet das Tauschen schon vor der zweiten Zelle; die Tastatur steht
dann wieder auf der ersten Zelle. Die Meldung unten, „Getauscht und gespeichert: …“, bietet **Rückgängig** an: Das
stellt beide Personen wieder her, wie sie waren, mit ihrer Fixierung.

Was sich nicht tauschen lässt, sagt das Programm gleich, mit Name und Tag: zwei Zellen derselben Person, ein
Ersatzruhetag, ein Tag, der unter **Eingaben** fest vorgegeben ist, eine Abwesenheit an dem Tag, an dem jemand den
Dienst übernehmen soll, eine Schicht aus einem Bereich, der nicht zu der Person gehört, oder ein Dienst auf einer
ruhenden Schicht. Hat jemand anderes eine
der beiden Zellen inzwischen geändert, wird nichts getauscht, und die Seite zeigt den aktuellen Stand (siehe
[Fragen](fragen.md#planen)).

## Dienste einer ruhenden Schicht

Enthält ein offener Monat Dienste auf einer Schicht, die [ruht](stammdaten.md#eine-schicht-ruhen-lassen), steht ab
0.80.0 über dem Plan ein Hinweis: „Dieser Monat enthält Dienste einer ruhenden Schicht (…): Sie bleiben stehen und
werden nicht neu vergeben.“ Ein Klick auf „… Dienste anzeigen“ listet sie mit Person, Tag und Schicht. Der Hinweis ist
kein Regelverstoß und hält nichts auf.

- Eine neue Planung lässt diese Dienste stehen. Nur **Ganz neu planen** lässt davon weg, was nicht fixiert oder
  vorgegeben ist.
- Einen solchen Dienst kann man fixieren oder durch einen anderen ersetzen, aber nicht tauschen. Einmal geändert,
  lässt er sich nicht wieder eintragen; die Meldung danach bietet deshalb kein **Rückgängig** an.

## Abwesenheit im Plan eintragen

![Das Fenster Abwesenheit eintragen](../screenshots/beispiel-abwesenheit.png)

Für eine Krankmeldung nach dem Planen: die Zelle der Person am ersten Tag anklicken und **Abwesenheit eintragen …**
wählen. Das Fenster „Abwesenheit eintragen: …“ nennt den ersten Tag („Ab …“) und fragt:

- **Bis:** der letzte Tag, höchstens das Monatsende. Für einen einzelnen Tag bleibt der erste Tag stehen.
- **Art:** vorgewählt ist die Abwesenheitsart, die unter [Abwesenheitsarten](stammdaten.md#abwesenheitsarten) als
  **Krankmeldung** markiert ist; ohne markierte Art die erste, die keine Ersatzruhe ist.

**Eintragen** speichert die Abwesenheit unter **Eingaben** und entfernt zugleich die Dienste der Person an diesen
Tagen: Sie stehen sofort als offene Dienste im Plan, die Überschrift wird gelb, etwa „2 Dienste offen (17 Stunden
unbesetzt)“, und ein Konflikt entsteht nicht. Andere Dienste ändern sich nicht. Sind an diesen Tagen Dienste
[fixiert](begriffe.md#fixiert), nennt das Programm sie vorher („Fixierte Dienste werden entfernt: … Trotzdem
eintragen?“). Die Meldung unten, etwa „Krankenstand für … eingetragen (2 Tage)“, bietet **Rückgängig** an: Das holt
Abwesenheit und Dienste zurück, solange die Meldung steht und im Plan nichts anderes geändert wurde. Danach besetzt
man die offenen Dienste über [Wer kann einspringen?](#wer-kann-einspringen) oder plant mit **Nur Lücken füllen**
neu (siehe [Planen](planen.md#wie-soll-geplant-werden)). Ein Beispiel mit Bildern:
[Eine Krankmeldung nach dem Planen](beispiel.md#8-eine-krankmeldung-nach-dem-planen).

## Wer kann einspringen?

![Wer kann einspringen? bei einer Lücke](../screenshots/anfrage.png)

Diese Liste öffnet sich als Popover über der Seite bei jeder Lücke: im **Dienstplan** nach einem Klick auf die Zahl in der Zeile **Lücken**,
unter **Funktionen** nach einem Klick auf eine Zelle der Zeile „offen“, in der Lückenliste der **Zeitachse** und
unter **Prüfen**, **Lücken**. Sie nennt alle Personen des Bereichs, die an dem Tag frei sind (kein Dienst,
keine Abwesenheit, nicht fixiert) und eine Schicht des Bereichs in dieser Lücke übernehmen können, ohne dass ein
Regelverstoß entsteht (auch nicht bei den Höchststunden im Monat).

- Je Person stehen Schicht, Datum und Stunden, etwa „geplant 96,0 h von Ziel 114,0 h“ (das Ziel aus Soll und
  Stundenkonto, noch ohne Verkleinerung durch den Bedarf; auf der Seite der Person kann es deshalb kleiner sein).
  Wer am weitesten unter seinem Ziel liegt, steht oben.
- Personen, für die der Dienst [nur von Hand](#dienste-nur-von-hand) geht, sind mit **nur von Hand** markiert und
  stehen am Ende.
- Darüber steht „Klick auf einen Namen setzt den Dienst und fixiert ihn.“ Ein Klick auf einen Namen setzt den
  Dienst für diese Person und fixiert ihn; die nächste Planung behält ihn bei.
- Passt niemand, sagt die Liste: „Niemand passt. Infrage kommt, wer an dem Tag frei ist und den Dienst ohne
  Regelverstoß übernehmen kann.“ Dann jemanden von Hand einteilen (die leere Zelle der Person anklicken und die
  Schicht wählen; die Zeile über dem Plan zeigt, ob das eine Regel verletzt), neu planen oder die Lücke bewusst
  offen lassen.

## Dienste nur von Hand

Eine Einschränkung „Nur von Hand“ (auf der Seite der Person, siehe
[Einschränkungen](personen.md#einschränkungen)) heißt: Das Programm plant diese Schicht für diese Person nie von
selbst ein. Fehlt dadurch Personal, bleibt die Lücke im Plan stehen. Die Planung fragt die Person und setzt den
Dienst dann von Hand, am einfachsten über die Liste [Wer kann einspringen?](#wer-kann-einspringen), in der die
Person mit **nur von Hand** markiert ist.

- Im Plan ist ein solcher Dienst unten links mit einer kleinen Ecke markiert (**nur von Hand**). Er zählt
  nicht als Regelverstoß.

## Plan nach Funktion

![Plan nach Funktion](../screenshots/funktionen.png)

Die Ansicht **Funktionen** zeigt denselben Monat je Funktion: Eine Funktion ist eine Schicht eines Bereichs. Die Spalten
sind die Tage des Monats, die Zeilen die Funktionen, nach Bereichen gruppiert. Gezeigt werden Schichten mit mindestens
einem Dienst im Monat und Schichten, deren Zeit ein Bedarf des Bereichs überschneidet, eine ruhende Schicht in einem
offenen Monat nur mit einem Dienst. Diese Ansicht beantwortet die
Frage „Wer macht am 12. die Frühschicht in der Notrufannahme?“.

- **Eine Zeile je Position:** Arbeiten an einem Tag zwei Personen in derselben Schicht, stehen sie in zwei
  Zeilen untereinander (nach Namen sortiert). Eine Schicht hat so viele Zeilen, wie an ihrem vollsten Tag
  Personen eingeteilt sind.
- **In der Zelle** steht das Kürzel der Person, der ganze Name erscheint beim Darüberfahren. Unter **Anzeige**
  lässt sich stattdessen „Nachname Vorname“ wählen (Standard hier: „Kürzel“). Fixierte Dienste, Konflikte und
  Dienste nur von Hand sind markiert wie im Dienstplan.
- **Zeile „offen“** (rot): Hat ein Bereich im Monat Lücken, steht direkt unter seinem Namen eine Zeile
  „offen“. Beim Scrollen bleiben Name und Zeile „offen“ des obersten Bereichs unter den Tagen stehen. Jede Lücke
  steht dort genau einmal, am Tag ihres Beginns (eine Lücke von 19:00 bis 07:00 also am ersten Tag), mit der Zahl
  der fehlenden Personen und der Uhrzeit, zum Beispiel „1 · 07:00-19:00“. Hat ein Tag mehr als drei Lücken,
  zeigt die Zelle die ersten zwei und „+N weitere“; alle stehen im Hinweis der Zelle und im Ausdruck. Fehlt nach der
  Nacht des Monatsletzten am Ersten des Folgemonats jemand, steht die Lücke beim Monatsletzten, mit ihrem Datum davor.
- **Ein Klick auf einen Namen** öffnet dieselbe Auswahl wie im Dienstplan (Dienst ändern, frei, fixieren).
  **Ein Klick auf eine Zelle der Zeile „offen“** öffnet die Liste [Wer kann einspringen?](#wer-kann-einspringen)
  für die Lücken dieses Tages.
- Mit den Pfeiltasten bewegt man sich wie im Dienstplan durch die Zellen, Enter öffnet die Auswahl.
- **Ausgeben** öffnet die Seite zum Drucken, Exportieren und Abschließen des Monats.
- Bereich und Suche gibt es hier nicht; die Ansicht zeigt immer alle Bereiche.

## Bereichs-Zeitachse

![Bereichs-Zeitachse, nummeriert](../screenshots/zeitachse-teile.png)

Die Ansicht **Zeitachse** zeigt die Besetzung gegen den Bedarf eines Bereichs und darunter seine Dienste als Balken auf
einer Zeitachse. Sie beantwortet die Frage „Wann genau fehlt jemand, und wie lange?“.

1. **Bereich:** welcher Bereich (Standard: der erste, danach der zuletzt gewählte).
2. **Ansicht:** **Tag** (Standard) oder **Woche**.
3. **Datum:** der Tag oder der erste Tag der Woche; die Pfeile daneben gehen einen Tag oder eine Woche weiter oder
   zurück. Dienste aus dem Vormonat, die in den Monat hineinreichen, sind als „(Vormonat)“ markiert, fixierte als
   „(fixiert)“.
4. **Besetzung gegen Bedarf:** die Mindestbesetzung (gestrichelt), die Höchstbesetzung und die geplante Besetzung
   als Fläche. Wo die Fläche unter der Mindestbesetzung liegt, ist die Lücke rot schraffiert.
5. **Lücken im Zeitraum:** jede Lücke mit Von, Bis, der größten Zahl fehlender Personen und den Personenstunden.
   **Wer kann einspringen?** in einer Zeile (Spalte **Anfrage**) öffnet einen Popover mit den Personen, die diese
   Lücke übernehmen können. Escape schließt ihn und setzt den Fokus zurück auf den Knopf.

Die Bereichslinks in den Lücken und die Links **Zeitachse** unter **Prüfen** öffnen diese Ansicht gleich auf Bereich und
Tag des Eintrags. Liegt eine Lücke am Ersten des Folgemonats, weil der Bedarf des Monatsletzten bis dorthin reicht, zeigt
die Ansicht diesen Tag im gewählten Monat, mit einem Hinweis: Besetzen kann sie nur ein Dienst des Monatsletzten.

![Die Zeitachse im dunklen Design](../screenshots/zeitachse-dunkel.png)

## Ausgeben

Die Seite **Ausgeben** gilt für den oben gewählten Monat und hat drei Teile:

- **Drucken:** **Nach Personen** oder **Funktionen** wählen und **Drucken** klicken. Die gewählte Ansicht öffnet
  sich mit dem Druckdialog. Sind im **Dienstplan** ein Bereich oder eine Suche gewählt, druckt **Nach Personen** nur
  diese Zeilen; die Seite sagt das, und **Filter lösen** druckt wieder alle. Der Kopf des Ausdrucks nennt den Filter.
- **Export:** **Export XLSX**, **Export CSV** oder **Export JSON** speichert den Plan als Datei. Während einer
  Planung sind die Knöpfe gesperrt, auch wenn sie erst nach dem Öffnen der Seite beginnt (die Seite fragt das wie der
  **Dienstplan** nicht, solange der Browser-Tab im Hintergrund liegt oder 15 Minuten lang keine Eingabe kam).
- **Monat abschließen:** **Monat abschließen …** öffnet die Prüfliste. Während einer Planung und für einen Monat ohne
  Planungszeitraum ist der Knopf gesperrt. Ist der Monat abgeschlossen, führt ein Link zu **Ausgeben**, **Monate**,
  um ihn wieder zu öffnen.

## Drucken

![Die Seite Ausgeben](../screenshots/ausgabe.png)

Für Planer liegt **Drucken** auf **Ausgeben**: **Nach Personen** oder **Funktionen** wählen und **Drucken** klicken.
Die Rolle „nur lesen“ hat den Knopf **Drucken** direkt im **Dienstplan** in beiden Ansichten. Er öffnet den Druckdialog
des Browsers (im Desktop-Programm den Druckdialog des Systems) mit einer eigenen Druckansicht. Die Druckfunktion des
Browsers (Strg+P) liefert in der Planansicht dasselbe. Im Dialog lässt sich auch „Als PDF speichern“ wählen.

![Druckansicht Dienstplan, erste Seite](../screenshots/druck-dienstplan.png)

![Druckansicht Plan nach Funktion, erste Seite](../screenshots/druck-funktionen.png)

- **Papier:** A4 quer. Der Monat steht in zwei Tabellen, Tag 1 bis 15 und Tag 16 bis zum Monatsende; jede
  Hälfte beginnt auf einer neuen Seite. Reicht eine Hälfte über mehrere Seiten, steht der Tabellenkopf auf jeder
  Seite.
- **Kopf:** eine Zeile mit Ansicht und Monat, dem Status des Plans („Entwurf“ oder „abgeschlossen“) und dem
  Druckdatum, darunter eine kurze Legende der Markierungen.
- **Ohne Bedienelemente:** Menü, Kopfleiste, Schaltflächen und Statuszeile werden nicht gedruckt; gedruckt wird
  immer hell auf weißem Papier, auch im dunklen Design.
- **Dienstplan:** dieselben Personen in derselben Reihenfolge und Gruppierung wie am Bildschirm (also auch mit
  gewähltem **Bereich** oder einer **Suche**). In den Zellen stehen die Codes der Schichten, Abwesenheiten mit
  ihrem Code, Ersatzruhe als „ER“; Wochenenden und Feiertage sind hinterlegt, fixierte Dienste eingerahmt,
  Konflikte rot. Neben dem Namen stehen die Wochenstunden, rechts die geplanten Stunden des Monats (**Std.**),
  unten die Zeile **Lücken** mit der Zahl der Lücken je Tag.
- **Plan nach Funktion:** die Funktionen nach Bereichen wie am Bildschirm, die Zeile „offen“ mit den Lücken
  wird mitgedruckt.
- **Anzeige:** Der Druck zeigt die Namen so, wie unter **Anzeige** gewählt. In der Ansicht **Nach Personen** ist
  „Nachname Vorname“ voreingestellt, in der Ansicht **Funktionen** „Kürzel“.
- **Rolle „nur lesen“:** gedruckt wird nur, was diese Rolle auch am Bildschirm sieht (Abwesenheiten als „ABW“).

**Tipp:** Für einen Aushang je Bereich unter **Bereich** den Bereich wählen und dann drucken.

## Exportieren

Der Export als XLSX (Excel), CSV oder JSON auf **Ausgeben** speichert für Planer den Plan des Monats als Datei.
Einzelheiten, auch zum Dateinamen bei Regelverstößen: [Daten und Korrekturdatei](daten.md#exportieren).
