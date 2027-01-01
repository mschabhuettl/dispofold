# Rundgang in 15 Minuten

Ein Rundgang durch Dispofold mit den eingebauten Demodaten, im Programm am eigenen Rechner: für alle, die das
Programm kennenlernen oder anderen zeigen wollen. Jeder Schritt sagt, was man klickt, was man dabei sieht und wie
lange er dauert. Der Weg selbst braucht etwa 12 Minuten. Am Ende stehen drei Fragen, die oft kommen, mit Antworten
aus dem, was das Programm heute kann.

Die Demodaten sind erfunden: 150 Personen in fünf Bereichen, der Monat Jänner 2027 mit Urlauben, anderen
Abwesenheiten und Wünschen, dazu die Dienste der Vormonate als Historie. Der Bedarf braucht fast die ganze Arbeitszeit
der Personen: Nach dem Planen und Abschließen steht das Stundenkonto im Durchschnitt bei −6 bis −7 Stunden, bei 149 der 150
Personen höchstens 20 Stunden von 0 entfernt.

## Vorher vorbereiten

Am besten vorher, am Rechner für den Rundgang:

1. **Einen eigenen Datenordner nehmen**, damit echte Daten unberührt bleiben. Dispofold mit `--data` und einem
   leeren Ordner starten, zum Beispiel unter Windows (Setup) eine Verknüpfung auf
   `"%LOCALAPPDATA%\Dispofold\dispofold.exe" --data C:\Temp\dispofold-rundgang` (weitere Systeme:
   [Desktop-Programm](betrieb.md#desktop-programm), Abschnitt „Sicherung und Wiederherstellung“). Läuft Dispofold
   schon, vorher beenden: Ein zweiter Start holt nur das offene Fenster nach vorn.
2. **Erster Start:** ein Passwort mit mindestens 12 Zeichen festlegen. Gleich danach fragt das Programm einmal:
   „Soll Dispofold automatisch nach neuen Versionen suchen?“ Diese Frage gleich jetzt beantworten
   (**Nein**: Dispofold geht dann gar nicht ins Netz). Danach **Beenden**.
3. **Den leeren Ordner kopieren**, solange Dispofold geschlossen ist, etwa nach `C:\Temp\dispofold-rundgang-leer`.
   Mit dieser Kopie fängt man jederzeit wieder ganz von vorne an.
4. **Einmal durchspielen** und danach den Ordner wieder durch die leere Kopie ersetzen. Die Wünsche in
   Schritt 6 kommen nur in genau dieser Reihenfolge so heraus wie beschrieben: frische Demodaten, **Planen** mit
   den Standardwerten, die zwei Wünsche, dann **Verbessern**. Zwischen dem ersten Planen und **Verbessern** nichts
   im Plan ändern (kein Tausch, kein Fixieren, keine Krankmeldung).
5. **Bildschirm:** 1920x1080 bei 100 % zeigt am meisten vom Plan. Bei 150 % (oder 1366x768) zeigt der Plan nur etwa
   12 bis 22 Tage; dann seitlich scrollen. Das Programmfenster öffnet höchstens so groß wie der Bildschirm.
6. **Strom und Ruhe:** Netzteil anstecken, andere Programme schließen. Auf einem ausgelasteten Rechner dauerte das
   Planen in der Probe mehr als doppelt so lange.

## Der Ablauf

| Schritt | Was | Dauer |
|---|---|---|
| 1 | Starten und entsperren | 0:30 |
| 2 | Demodaten laden | 0:30 |
| 3 | Personen, Bereiche, Bedarf | 1:30 |
| 4 | Planen | 1:30 |
| 5 | Das Ergebnis lesen | 1:30 |
| 6 | Zwei Wünsche erfassen | 1:30 |
| 7 | Verbessern | 1:00 |
| 8 | Wünsche ansehen | 1:00 |
| 9 | Zwei Dienste tauschen | 1:30 |
| 10 | Eine Zelle fixieren | 0:30 |
| 11 | Prüfen | 0:30 |
| 12 | Exportieren | 0:30 |
| 13 | Sichern | 0:30 |

### 1. Starten und entsperren

**Klicken:** Dispofold über die vorbereitete Verknüpfung starten, das Passwort eingeben, „Entsperren“.

**Was man hier sieht:** Die Daten liegen verschlüsselt auf diesem Rechner; ohne das Passwort kommt niemand an sie
heran, auch nicht die IT.

### 2. Demodaten laden

**Klicken:** Im **Dienstplan** auf dem leeren Start **Demodaten zum Ausprobieren laden**. Oben steht danach der
Monat **Jänner 2027**, der Plan zeigt 150 Personen mit Urlauben und Abwesenheiten, aber noch ohne Dienste.

**Was man hier sieht:** erfundene Daten: 150 Personen in fünf Bereichen, ein Monat mit Urlauben, Wünschen und den
Diensten der letzten Monate.

### 3. Personen, Bereiche, Bedarf

**Klicken:** Im Menü **Personen**, Reiter **Liste**, eine Person anklicken: Ihre Seite zeigt unter **Gewohnte
Schichten der Person**, was sie in den letzten Monaten gearbeitet hat. Dann
**Einstellungen**, Reiter **Stammdaten**: **Bereiche**, **Schichten** und **Bedarf**.

**Was man hier sieht:** Bereiche, Schichten, Bedarf und Regeln sind Daten, nicht Programmcode. Jeder Betrieb
trägt seine eigenen ein, oder sie kommen mit dem Import aus dem bisherigen System.

„Personen“ heißt auch ein Reiter im **Dienstplan**; das ist die Ansicht des Plans nach Personen, nicht die Liste.

### 4. Planen

**Klicken:** **Dienstplan**, **Planen**. Die Zeile über dem Plan zählt die Sekunden („Planung läuft (12 s), zuletzt
besser vor 3 s“) und sagt dazu, dass die Demodaten so kurz planen wie die Gründlichkeit „schnell“, meist ein bis
zwei Minuten. Gemessen: auf einem ruhigen Rechner mit 4 Kernen etwa 45 Sekunden, auf einem ausgelasteten bis 100
Sekunden.

**Was man hier sieht,** während es rechnet: Das Programm sucht einen Plan, der Bedarf und Arbeitszeitgesetz erfüllt,
und wägt dann ab: Wünsche, faire Verteilung von Nächten und Wochenenden, gewohnte Schichten, Dienstblöcke. Was zählt
und wie stark, stellt man unter Regeln ein. Mehr dazu: [Wie das Programm plant](anleitung/wie-plant.md).

### 5. Das Ergebnis lesen

**Klicken:** Die Überschrift über dem Plan ist grün: „Plan verwendbar“. Dann **Kennzahlen und Hinweise unter
„Prüfen“**.

**Was man hier sieht:** Nur die Farbe entscheidet: grün ist verwendbar, gelb heißt offene Dienste, rot heißt
Regelverstöße. Unter Prüfen steht, was zuerst zu tun ist; hier: nichts.

Drei Stellen, die oft Fragen aufwerfen:

- **„Qualität: Abzüge vor allem durch …“:** Die Prozente sagen, welche Qualitätsregeln am meisten abziehen, nicht
  wie gut der Plan ist. Die Zahl dahinter (hinter dem „i“, in Millionen) dient nur dem Vergleich zweier Pläne
  desselben Monats (kleiner ist besser), nicht als Note.
- **Überbesetzung:** Zeiten mit mehr Personen als nötig, meist wo eine Schicht über mehrere Abschnitte des Bedarfs
  reicht. Kein Fehler.
- **Fairness, „Fällt auf: … hat 15 Nächte“:** Das ist eine Person, die nie Spätdienst machen darf und in den Vormonaten
  nur Früh- und Nachtdienste hatte. Die Seite der Person zeigt das; ein Fehler ist es nicht.

### 6. Zwei Wünsche erfassen

**Klicken:** **Eingaben**, oben **Wünsche schnell erfassen**:

1. **Person** „Tannenbichler Sebastian“, **Frei an den Tagen** `18, 19`, **Wünsche eintragen**.
2. **Person** „Lärchenauer Katharina“, bei **Dienstwunsch** die Schicht V2 (Transport spät 11:30), **an den Tagen**
   `14`, **Wünsche eintragen**.

Nach jedem Eintrag steht unten, was gespeichert ist, etwa „Wünsche für Lärchenauer Katharina gespeichert: Schicht
V2 Transport spät 11:30 am 14.“

**Was man hier sieht:** Wünsche, die etwa per Mail kommen, gehen hier in einer Zeile je Person hinein, alles mit
der Tastatur und sofort gespeichert. Ein Wunsch heißt vielleicht, eine Vorgabe heißt sicher.

Andere Dienstwünsche gehen in den Demodaten nicht immer auf (etwa Ahornbichler Anna mit A1 am 27.): Ein Wunsch ist
weich, Bedarf und Regeln gehen vor. Gemessen mit den Demodaten und Seed 1 (35 Schichtwünsche bleiben offen): Bei 3
widerspricht der Wunsch einer Ausnahme der Person („nie“ oder „nur von Hand“; die Liste sagt das jetzt), bei 8
braucht der Bedarf die Person an dem Tag in einer anderen Schicht, und bei 24 ist die Person frei, die gewünschte
Schicht aber schon voll besetzt. Dann wäre sie dort zu viel, und Überbesetzung wiegt schwerer als jeder Wunsch; ein
Tausch mit jemandem aus der Schicht kostet mehr an Regeln (Dienstblöcke, einzelne freie Tage, Wechsel zwischen Tag
und Nacht, Stunden), als der Wunsch bringt. Für den Rundgang die zwei Wünsche oben
nehmen.

### 7. Verbessern

**Klicken:** **Dienstplan**, **Planen**. Das Fenster „Wie soll geplant werden?“ hat **Verbessern** vorgewählt; so
lassen und **Planen**. Etwa 40 Sekunden.

**Was man hier sieht:** Verbessern beginnt beim jetzigen Plan. Ist ein Plan schon ausgehängt, nimmt man Nur Lücken
füllen: Dann bleibt jeder Dienst, wie er ist.

### 8. Wünsche ansehen

**Klicken:** **Wünsche ansehen** (oben neben **Ausgeben**). Bei **Person** „Tannenbichler Sebastian“ wählen: beide Tage
**erfüllt**. Dann „Lärchenauer Katharina“: V2 am 14. **erfüllt**. **Im Plan zeigen** springt zur Zelle.

**Was man hier sieht:** jeder Wunsch mit seinem Ergebnis, und wenn er nicht erfüllt ist, warum: Abwesenheit,
Vorgabe, oder Bedarf und Regeln gingen vor.

### 9. Zwei Dienste tauschen

**Klicken:** Im Reiter **Nach Personen** eine Zelle mit Dienst anklicken, **Tauschen …**, dann die Zelle einer anderen
Person aus demselben Bereich am selben Tag. Das Fenster **Dienste tauschen** zeigt, welche Zellen sich ändern, die
Stunden beider Personen gegen ihr Ziel und was an Regelverstößen oder Nachteilen dazukäme oder wegfiele.
**Tauschen**.

**Was man hier sieht:** Ein Tausch ist ein Schritt. Bevor er gespeichert ist, zeigt das Fenster, was er für beide
bedeutet.

Ein Tausch in eine Schicht, die für eine Person gesperrt ist, geht trotzdem: Die Vorschau zeigt den Verstoß rot
(mit dem Code der Schicht, etwa A2), und die Überschrift wird danach rot. Das ist ein guter Moment für
**Rückgängig**.

### 10. Eine Zelle fixieren

**Klicken:** Eine Zelle anklicken, **Fixieren**. Die Meldung unten lautet „Geändert und gespeichert: …“ (sie sagt
nicht „fixiert“); die Zelle ist danach eingerahmt.

**Was man hier sieht:** Fixiert heißt: Jede neue Planung lässt diesen Dienst, wie er ist. Alles, was man von Hand
setzt, ist fixiert.

### 11. Prüfen

**Klicken:** Im Menü **Prüfen**, Reiter **Probleme**. Oben steht das Urteil („Nichts zu tun: 0 Regelverstöße, 0
offene Dienste“ oder was zuerst zu tun ist), darunter Regelverstöße, Lücken mit **Wer kann einspringen?**
und die Kennzahlen.

**Was man hier sieht:** Vor dem Aushang sagt Prüfen, ob noch etwas offen ist, und bei einer Lücke, wer einspringen
kann.

### 12. Exportieren

**Klicken:** **Ausgeben**, **Export XLSX** (oder **Drucken**).

**Was man hier sieht:** Der Plan geht als Excel-Datei, CSV oder JSON hinaus, oder gedruckt auf A4 quer.

Nach einem Export wählt **Planen** „Nur Lücken füllen“ vor, weil der Plan dann als ausgehängt gilt. Deshalb nach
dem Export nicht mehr neu planen, oder bewusst **Verbessern** wählen.

### 13. Sichern

**Klicken:** **Einstellungen → Für Fachleute → Sicherung**, unter **Passwort der Sicherung** und **Passwort
wiederholen** ein Passwort mit mindestens 12 Zeichen eingeben, **Sicherung erstellen**.

**Was man hier sieht:** Die Vollsicherung hält alle Daten in einer verschlüsselten Datei
`Dispofold-Sicherung-JJJJ-MM-TT-HHMMZ.dfsicherung`, im Programmfenster im Ordner Downloads; die Meldung nennt Name,
Größe und Dauer. Mit der Datei und ihrem Passwort lässt sich der ganze Stand wiederherstellen, auch am Server und
auf einem anderen Rechner. Dispofold speichert das Passwort nirgends: ohne es ist die Sicherung unbrauchbar.
Prüfen und Wiederherstellen erklärt [Sicherung](anleitung/sicherung.md).

## Abgeschlossene Vormonate zeigen

Die Demodaten sind ein Datensatz: Er enthält keine abgeschlossenen Monate und keine Pläne. Wer einen abgeschlossenen
Monat, sein Wiederöffnen oder das Stundenkonto über mehrere Monate zeigen will, nimmt eine vorbereitete
[Vollsicherung](anleitung/sicherung.md) mit denselben erfundenen Personen: Oktober, November und Dezember 2026 sind
der Reihe nach geplant und abgeschlossen, der Jänner 2027 ist offen. Damit Arbeitszeit und Bedarf über diese Monate
zusammenpassen, ist der Bedarf höher als in den eingebauten Demodaten (tagsüber sechs Dienste mehr, nachts gleich viele), und
fast jede Person hat von Oktober bis Dezember eine Woche Urlaub mehr.

**Vorher, einmal:** Die Datei entsteht mit einem Befehl aus dem Quelltext von Dispofold, auf einem Rechner mit Linux
oder macOS und Java 21 (JDK); öffnen lässt sie sich auf jedem System. Der Befehl dauert gut zwei Minuten, beim
ersten Mal länger, weil er Bibliotheken lädt:

```
scripts/demo/make-demo-backup.sh
```

Am Ende nennt er, wo die Datei liegt, und ihr Passwort: `Demodaten zum Zeigen`. Der Quelltext darf nicht
neuer sein als das Dispofold, in dem man sie öffnet.

**Öffnen,** in einem eigenen Datenordner wie oben, denn es ersetzt alle Daten:

1. **Einstellungen → Für Fachleute → Sicherung**, unter **Sicherung prüfen oder wiederherstellen** die Datei wählen,
   das Passwort eingeben, **Prüfen**.
2. Das Häkchen „Ja, alle Daten durch diese Sicherung vom … ersetzen“ setzen, **Alle Daten ersetzen**, danach
   **Neu laden**. Am Server vorher auf derselben Seite eine Sicherung der jetzigen Daten erstellen; erst dann lässt
   sich das Häkchen setzen.

**Was man damit zeigen kann:**

- **Ein abgeschlossener Monat:** im **Dienstplan** oben **Dezember 2026** wählen. Der Status ist **abgeschlossen**, der
  Plan ist nur lesbar.
- **Das Stundenkonto über mehrere Monate:** im Menü **Personen** eine Person anklicken und oben die Monate der Reihe nach
  wählen. Im Oktober ist **Stundenkonto vorher** der übernommene Stand von Ende September; danach ist **Stundenkonto
  danach** eines Monats der Wert **Stundenkonto vorher** des nächsten. Im Jänner beginnt ein neues Halbjahr: Der Stand vom
  Dezember steht unter **Abgerechnet Ende Vorhalbjahr**, und mit den Standardregeln beginnt das Konto wieder bei 0. Im
  Durchschnitt aller Personen steht das Konto Ende Oktober bei +5, Ende November bei +2 und Ende Dezember bei −4
  Stunden; Ende Dezember sind 146 der 150 Personen höchstens 20 Stunden von 0 entfernt. Diesen Punkt vor dem Wiederöffnen zeigen.
- **Monat wieder öffnen:** unter **Ausgeben**, **Monate** in der Zeile Dezember 2026 **Monat wieder öffnen**. Die Rückfrage
  lautet „Dezember 2026 wieder öffnen?“; bestätigt man sie, meldet das Programm „Dezember 2026 wieder geöffnet“, und in der
  Zeile stehen **offen**, **Entwurf (abgebrochen)** und **Monat abschließen …**. Ein Klick auf den Monat öffnet den
  Dienstplan; neben dem Status steht „Monat wieder geöffnet“, und der Plan lässt sich wieder ändern. **Monat
  abschließen …** schließt ihn wieder ab.
- **Die Reihenfolge:** Solange der Dezember abgeschlossen ist, geht der November nicht auf: „November 2026 kann erst wieder
  geöffnet werden, wenn Dezember 2026 wieder offen ist. Monate werden von hinten her geöffnet.“ Öffnet man danach auch den
  November, steht im Dezember „Plan veraltet: neu planen“, weil sich seine Historie geändert hat.

Für den Ablauf oben die eingebauten Demodaten nehmen: Mit mehr Bedarf und nach den geplanten Vormonaten kommt der
Jänner anders heraus, und die zwei Wünsche aus Schritt 6 sind hier nicht erprobt.

## Wenn etwas schiefgeht

- **Kein Netz:** Das Programm am eigenen Rechner braucht keines, auch die **Anleitung** hinter dem **?** oben rechts geht ohne Internet.
  Für den Rundgang am Server braucht der Rechner Zugang zum Server; ohne ihn das Programm am eigenen Rechner
  zeigen, der Ablauf ist derselbe.
- **Das Planen dauert lange:** Die Zeile über dem Plan zählt weiter; „zuletzt besser vor …“ zeigt, dass er noch
  Fortschritte macht. Nach zwei Minuten **Stopp**: Der beste Stand
  bis dahin bleibt, eine Lücke dabei ist dann gelb und ein guter Anlass für **Wer kann einspringen?** Wer sichergehen
  will, bereitet einen zweiten Datenordner vor, der schon bis zum Plan durchgespielt ist, und startet bei Bedarf mit
  ihm.
- **Ein falscher Klick:** Escape schließt eine Auswahl oder ein Fenster ohne Änderung. Nach einer Änderung im Plan
  bietet die Meldung unten etwa zehn Sekunden lang **Rückgängig** an; danach macht Strg+Z im Plan dasselbe, solange
  nichts anderes geändert wurde. **Tauschen abbrechen** beendet einen angefangenen Tausch. Ein falscher Wunsch: in
  der Meldung **Rückgängig**, das nimmt alle Wünsche dieser Zeile zurück. Eine falsche Planung: **Stopp**.
- **Alles von vorne:** **Beenden**, den Datenordner durch die leere Kopie ersetzen, neu starten (eine Minute).
  Demodaten über einen schon geplanten Monat neu zu laden führt nicht zum selben Ergebnis, weil der alte Plan
  bleibt.

## Am Server

Für das Arbeiten zu mehreren gibt es den Server mit Docker ([Betrieb](betrieb.md#server-mit-docker)). Der Ablauf ist
derselbe: statt Schritt 1 die Adresse im Browser öffnen, **Benutzername** und **Passwort**, **Anmelden**. Oben rechts
steht die Rolle: **Planung** darf alles, **nur lesen** sieht den Plan ohne Wünsche und ändert nichts. Planen am
Server mit 4 Kernen dauerte mit den Demodaten etwa so lange wie am eigenen Rechner (47 Sekunden).

## Drei Fragen, die oft kommen

### Wo liegen die Daten, und wer sieht sie?

- **Am eigenen Rechner:** in einer verschlüsselten Datenbankdatei im Benutzerprofil (Windows-Setup:
  `%LOCALAPPDATA%\Dispofold`). Ohne das Passwort ist sie nicht lesbar; ein vergessenes Passwort kann niemand
  zurücksetzen. Das Programm nimmt nur Verbindungen vom selben Rechner an.
- **Am Server:** in einer PostgreSQL-Datenbank im eigenen Netz, betrieben von der eigenen IT. Jede Person meldet
  sich mit Benutzername und Passwort an; die Rolle „nur lesen“ sieht keine Wünsche.
- **Ins Internet** geht Dispofold nur für die Suche nach einer neuen Version auf GitHub, wenn man es erlaubt
  (am Server abschaltbar). Dabei werden keine Daten gesendet. Es gibt keine Cloud, keine Telemetrie und kein Konto
  beim Hersteller.
- **Weitergeben** etwa für eine Fehlersuche: unter **Einstellungen → Für Fachleute**, **Pseudonymisieren** mit Pseudonymen
  statt Namen.

Ob das den Vorgaben des eigenen Betriebs genügt, entscheidet der Betrieb (Datenschutz, IT); das Programm sagt nur,
was es tut. Einzelheiten für die IT: [Betrieb](betrieb.md).

### Wie kommen die Wünsche hinein?

Die Planenden tragen sie ein: unter **Eingaben** einzeln oder mit **Wünsche schnell erfassen** aus einer Mail, oder
sie kommen mit dem Datensatz aus dem bisherigen System. Eine Seite, auf der die Mitarbeitenden ihre Wünsche selbst
eintragen, gibt es nicht. Ein Wunsch ist weich: Er wird erfüllt, wenn Bedarf und Regeln es zulassen; **Wünsche
ansehen** zeigt für jeden das Ergebnis und den Grund. Je Person zählen höchstens so viele Wünsche im Monat, wie
unter Regeln eingestellt ist (Standard 6), die ersten nach Datum. Wer bisher, auch in den Vormonaten, weniger
Wünsche erfüllt bekam, kommt zuerst dran. Mehr: [Wünsche](anleitung/eingaben.md#wünsche).

### Was passiert, wenn nach dem Abschluss jemand krank wird?

Das kommt darauf an, was „abgeschlossen“ heißt:

- **Der Plan ist fertig und ausgehängt** (gedruckt oder exportiert), der Monat läuft: im **Dienstplan** die Zelle
  der Person am ersten Tag anklicken, **Abwesenheit eintragen …**, bis zum letzten Tag. Ihre Dienste werden zu
  offenen Diensten, die Überschrift wird gelb. Dann über **Wer kann einspringen?** jemanden einsetzen, oder
  **Planen** mit **Nur Lücken füllen**: Alle anderen Dienste bleiben, wie sie sind. Siehe
  [Abwesenheit im Plan eintragen](anleitung/plan-bearbeiten.md#abwesenheit-im-plan-eintragen).
- **Der Monat ist mit „Monat abschließen“ abgeschlossen:** Er ist nur noch lesbar, seine Zahlen stehen in der
  Historie. Zum Ändern unter **Ausgeben**, **Monate** **Monat wieder öffnen** (Monate werden von hinten her geöffnet),
  die Abwesenheit eintragen, den Monat wieder abschließen. Schon geplante Folgemonate zeigen danach „Plan veraltet“,
  weil sich ihre Historie geändert hat. Siehe [Monat wieder öffnen](anleitung/monatsabschluss.md#monat-wieder-öffnen).
