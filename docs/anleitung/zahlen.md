# Was die Zahlen bedeuten

Dispofold zeigt an vier Stellen Zahlen zum Plan: in der Zeile über dem Dienstplan, unter **Prüfen**, in der
Fairness-Übersicht und auf der Seite einer Person. Diese Seite sagt für jede Stelle, welche Zahl ein Problem ist
und welche nur ein Hinweis. Die Kurzfassung: **Nur Regelverstöße und offene Dienste sind Fehler.** Alles andere
sagt, wie gut ein Plan ist, und darf stehen bleiben.

## Die Zeile über dem Plan

![Die Zeile über dem Plan, nummeriert](../screenshots/statuszeile.png)

Die Zeile sagt ein Urteil mit einer Zahl, mehr nicht:

1. **Die Überschrift.** Nur ihre Farbe zählt:
   - grün, „Plan verwendbar“: keine Regelverstöße, kein offener Dienst;
   - gelb, etwa „2 Dienste offen (17 Stunden unbesetzt)“: An manchen Tagen fehlt jemand, siehe
     [Offene Dienste](begriffe.md#offene-dienste);
   - rot, etwa „2 Regelverstöße“: Der Plan verletzt eine Regel und darf so nicht verwendet werden, siehe
     [Regelverstoß](begriffe.md#regelverstoß). Offene Dienste nennt die Überschrift erst, wenn die Regelverstöße
     behoben sind;
   - gelb, „Kein Bereich hat Bedarf: niemand eingeteilt“: Ohne Bedarf plant das Programm niemanden ein;
   - ohne Farbe, „Für diesen Monat gibt es noch keinen Plan.“: Es wurde noch nicht geplant.
2. **Status:** „noch kein Plan“, „Entwurf“ (kann geändert werden), „Entwurf (abgebrochen)“ (die letzte Planung
   wurde gestoppt oder abgebrochen, siehe [Planen](planen.md)) oder „abgeschlossen“ (nur lesen). Daneben
   **Plan veraltet: neu planen**, wenn sich seit der Planung etwas geändert hat, siehe
   [Plan veraltet](begriffe.md#plan-veraltet).
3. **Kennzahlen und Hinweise unter „Prüfen“:** Die Zahlen, die sagen, wie gut der Plan ist, stehen nicht hier,
   sondern unter **Prüfen**, siehe [unten](#prüfen).
4. **Stunden:** die Summen über alle Personen, wie auf den Personenseiten (Soll, gutgeschrieben, erwartet
   abwesend, verfügbar, geplant), dazu der **Bedarf**: die Personenstunden des Mindestbedarfs der Tage des Monats.
   Liegt der Bedarf über „verfügbar“, reicht das Soll nach den erwarteten Abwesenheiten nicht, und die Planung plant
   über dem Soll. Nur zur Auskunft und nur für die Planung; die Zeile erscheint, sobald der Monat geplant ist.

![Die Zeile über dem Plan mit offenen Diensten](../screenshots/statuszeile-offen.png)

Gelb mit offenen Diensten (1): **Zur ersten Lücke springen** (2) führt zur ersten Lücke, die Zeile **Lücken**
im Plan zeigt sie je Tag, und ein Klick darauf nennt, [wer einspringen kann](plan-bearbeiten.md#wer-kann-einspringen).

## Prüfen

![Prüfen nach dem Planen, nummeriert](../screenshots/beispiel-pruefen.png)

Die Seite **Prüfen** steht in der Reihenfolge, in der man arbeitet. Regelverstöße und Lücken stehen offen. Nur die
Hinweise zur Qualität sind aufklappbar, mit Anzahl und den drei häufigsten Regeln in der Kopfzeile.

1. **Das Urteil** oben: „Nichts zu tun: 0 Regelverstöße, 0 offene Dienste“ (grün), sonst „Zuerst: …“ mit dem, was
   zuerst zu tun ist, etwa „Zuerst: 2 Regelverstöße beheben, dann 2 offene Dienste besetzen“. Darunter stehen
   die unbesetzten Stunden und der Status. Der Knopf führt zum ersten Regelverstoß, sonst zur ersten Lücke.
2. **Regelverstöße:** jeder Verstoß gegen eine Regel, die der Plan einhalten muss, nur wenn es welche gibt. Diese
   zuerst beheben.
3. **Lücken:** eine Tabellenzeile je Lücke mit Tag, Bereich, Zeit und fehlenden Personen; mit **Wer kann einspringen?**, nur wenn es welche gibt.
4. **Hinweise zur Qualität** (mit der Zahl der Hinweise), zugeklappt; aufgeklappt zuerst die drei Regeln
   mit den meisten Hinweisen und **Alle Hinweise**, dann die **Kennzahlen des Plans**: die [Bewertung](begriffe.md#bewertung) in Worten,
   etwa „Regelverstöße 0, fehlende Besetzung 0 Personenstunden, Überbesetzung 74,5 Personenstunden, Qualität: Abzüge
   vor allem durch Dienstblöcke 41 %, Einzelne freie Tage 22 %, Wünsche 9 %“: Bei der Qualität stehen die drei
   Qualitätsregeln mit dem größten Anteil an den [Abzügen](begriffe.md#abzüge-der-planqualität); die Abzüge als Zahl
   stehen hinter dem „i“. Dann die [Überbesetzung](#überbesetzung), **Einzelne freie Tage** und **Tage außerhalb der
   Blocklänge** und die Knöpfe der [betroffenen Regeln](begriffe.md#betroffene-regeln): die Qualitätsregeln, die am
   meisten zur Bewertung beitragen, etwa **Dienstblöcke**. Ein Klick zeigt Person und Tag. Ein guter Plan hat diese
   Knöpfe auch. Unter **Alle Hinweise** stehen: Überbesetzung, Dienste ohne Bedarf und die Qualitätsregeln mit großem Anteil
   an den Abzügen der Planqualität. Hier stehen oft Hunderte Einträge, auch bei einem grünen Plan: Jede Abweichung von
   einer Qualitätsregel ist ein Eintrag. Man liest sie nur, wenn eine Person auffällt.
5. **Stammdaten:** was in den Stammdaten fehlt oder nicht zusammenpasst, unabhängig vom Plan. Dazu als Auskunft
   **wenig Dienst im Verhältnis zum Soll:** Eine Person hatte in den bis zu zwölf Monaten der Historie weniger als
   50 % ihrer Wochenstunden mal Wochen gearbeitet (Dienste plus angerechnete Abwesenheiten, wo die Historie sie
   hat). Das ist etwa jemand, der im Quellsystem meist anderes macht. Die Planung plant sie trotzdem nach dem vollen
   Soll. Soll das nicht sein, ihre Schichten auf **nur von Hand** setzen. Der Hinweis braucht mindestens drei
   Historienmonate und steht auch auf der Seite der Person. Die Schwelle ist in den Regeln einstellbar.

Bleibt eine Person mit dem Plusstunden-Ausgleich hängen, steht in der Klappe der Hinweise noch **Stundenkonto:
Rest passt nicht in den Monat**; auch das ist kein Regelverstoß. Ebenso dort
**Ersatztag 24./31.12. ohne Gutschrift**: Eine Abwesenheit mit der Gutschrift **offener Ersatztag 24./31.12.**
schreibt an den genannten Tagen 0 h gut, mit dem Grund je Person: „ohne offenen Ersatztag“ (es war keiner offen)
oder „im selben Monat erworben, ab dem Folgemonat eintragbar“ (ein Ersatztag aus einem Dienst am 24. oder 31.
Dezember lässt sich erst ab Jänner eintragen). Wie man die Einträge abarbeitet:
[Planen und Prüfen](planen.md#probleme).

### Überbesetzung

„Überbesetzung: 74,5 Personenstunden“ heißt: Über den ganzen Monat zusammengezählt waren 74,5 Stunden
lang eine Person mehr da, als der Bedarf verlangt; bei 150 Personen und 31 Tagen sind das im Schnitt keine drei
Stunden am Tag. Das entsteht vor allem, wo eine Schicht über mehrere Abschnitte des Bedarfs reicht: Braucht der
nächste Abschnitt weniger Personen, ist dort jemand mehr da. Zu tun ist nichts. Ist die Zahl auffällig groß, lohnt
ein Blick auf den [Bedarf](stammdaten.md#bedarf) und die Schichten des Bereichs.

## Fairness

![Die Fairness-Übersicht](../screenshots/fairness.png)

Unter **Planen**, **Fairness**. Oben **Fällt auf**: in ganzen Sätzen, wer deutlich mehr Nächte, Wochenenden, Feiertage
oder fair verteilte Dienste hat als der Schnitt, etwa „hat 9 Nächte, der Schnitt sind 3.“, mit dem Grund, wo die Daten
einen hergeben (siehe [Auswertungen](auswertungen.md)). Fällt niemand auf, ist die Verteilung ausgeglichen. Darunter
zeigen **Die wichtigsten Kennzahlen** jede Person als Punkt, und **Alle Kennzahlen** hat die ganze Tabelle.

Die wichtigste Zahl ist die [Belastung](begriffe.md#belastung): Nächte, Wochenenden, Feiertage und fair verteilte
Dienste mit den Vormonaten, umgerechnet auf gleiche Arbeitszeit. Wer diesen Monat mehr Nächte hat, kann in den
Vormonaten weniger gehabt haben. Eine Auffälligkeit ist kein Fehler; sie lohnt einen Blick auf die Person. Mehr
unter [Fairness](auswertungen.md#fairness).

## Die Seite einer Person

![Die Seite einer Person vor dem Planen](../screenshots/person-ohne-plan.png)

Vor dem Planen sagt die Seite „Noch kein Plan für Jänner 2027: …“ und zeigt nur, was ohne Plan feststeht: die
Kachel **Stunden** mit [Ziel](begriffe.md#ziel) und [Soll](begriffe.md#soll), im Bild „Ziel 109,2 h (Soll 129,2 h)“,
und darunter den Grund, wenn beide sich unterscheiden, im Bild „20,0 h weniger, weil der Bedarf …“ (ein
[verkleinertes Ziel](begriffe.md#ziel)). Dazu das [Stundenkonto](begriffe.md#stundenkonto) vorher, was am Ende des
vorigen Halbjahrs abgerechnet wurde, wie viel vom Stundenkonto in diesen Monat fließt, die verfügbaren Tage und die
Historie.

![Die Seite einer Person nach dem Planen](../screenshots/person.png)

Nach dem Planen kommen die Zahlen des Plans dazu:

- **Stunden:** etwa „96,0 h (davon 24,0 h angerechnet) von Ziel 101,1 h (Soll 114,0 h)“. Geplante und
  [angerechnete](begriffe.md#angerechnet) Stunden zusammen sollen nahe am Ziel liegen, nicht am Soll.
- **Stundenkonto danach:** der Stand nach diesem Plan.
- **Wochenschnitt (Durchrechnung):** etwa „41,2 h von 44,0 h“: der Schnitt je Woche über die
  [Durchrechnung](begriffe.md#durchrechnung) und die eigene Grenze der Person. Die Planung bleibt unter der Grenze;
  steht „Historie unvollständig“ davor, ist der Wert nur ein Hinweis.
- **Belastung und Wünsche** und **Warum dieser Dienst?**: Hinweise zur Qualität, keine Regelverstöße.

Jede Kachel hat ein **i** mit einer Erklärung. Alle Kacheln im Einzelnen:
[Die Zahlen einer Person](auswertungen.md#die-zahlen-einer-person).
