# Planungsregeln

Dieses Dokument beschreibt alle Regeln, nach denen der Solver den Dienstplan rechnet: was jede Regel tut,
in welcher Gruppe sie wirkt, woher sie kommt und welcher Parameter sie steuert. Es richtet sich an die
Dienstplanung und an alle, die die Betriebsvereinbarung dazu abstimmen.

Quelle der Standardwerte: ein für Leitstellen typischer Kollektivvertrag, im Folgenden "KV". Wo es auf eine
bestimmte Stelle ankommt, nennt dieses Dokument sie (siehe [Offene Punkte](#offene-punkte-für-die-betriebsvereinbarung));
ob sie im eigenen KV gleich lautet, prüft die einführende Organisation. Wo der Text eine Frage offenlässt oder die
Betriebsvereinbarung entscheidet, ist der Wert ein Parameter. Das Programm legt dort nichts
selbst aus.

Messungen am Demomonat (auch `demo~…`) stammen aus Versionen vor 0.76.0. Damals brauchte der Bedarf der Demodaten nur
rund vier Fünftel der Arbeitszeit, seit 0.76.0 fast die ganze. Die Zahlen sind mit den heutigen Demodaten nicht neu
gemessen.

## Gruppen

Die Bewertung eines Plans (technisch der Score) hat drei Teile (Gruppen), die streng nacheinander zählen.
Technisch heißen sie `hard`, `medium` und `soft`:

| Gruppe | Score | Bedeutung | Ziel |
|---|---|---|---|
| Regelverstoß | `hard` | Regeln aus KV und Qualifikation | muss 0 sein |
| Bedarf | `medium` | nicht gedeckter Bedarf in Personenminuten | 0, sonst Lückenliste |
| Qualität | `soft` | Wünsche, Fairness, Blöcke usw., mit sichtbaren Gewichten | so gut wie möglich |

Ist der Bedarf mit dem vorhandenen Personal nicht erfüllbar, bleibt die Gruppe Regelverstoß trotzdem bei 0. Die
fehlende Besetzung steht dann als Lücke je Bereich und Zeitabschnitt in der Analyse.

Alle Parameter stehen in `Rules` (Oberfläche: Einstellungen > Regeln). Gewichte gibt es nur für Qualitätsregeln;
die Regeln der Gruppe Regelverstoß und der Bedarf haben kein einstellbares Gewicht.

## Grundmodell

- Je Person und Tag gibt es genau eine Zelle: kein Dienst, ein Dienst aus den Schichten des Bereichs oder
  ein Ersatzruhetag. Mehr als ein Dienst am Tag ist damit ausgeschlossen.
- Der Bedarf gilt je Bereich und Tageszeit. Der Solver wählt die Schichtvariante.
- Alle Zeiten gelten in der Zeitzone `timeZone` (Standard Europe/Vienna). Dauer, Stunden und Ruhezeiten sind
  echte Minuten: In der Nacht der Umstellung auf Sommerzeit dauert ein Nachtdienst 20:00 bis 06:00 neun
  Stunden, bei der Umstellung auf Winterzeit elf; so zählen sie für Stunden, Ruhe und Bedarf. Die Höchstdauer
  eines Dienstes wird dagegen an der Dauer laut Schichtkatalog gemessen: Ein regulärer 12-Stunden-Nachtdienst in
  der Herbstnacht (13 echte Stunden) ist kein Verstoß.
- Ein Dienst, der nach Mitternacht endet (Nachtdienst), zählt für Ruhezeit, Wochenstunden und Bedarf mit
  seinen echten Uhrzeiten. Für die Monatsstunden zählt er ganz zum Tag seines Beginns.
- Vormonatsdienste gehen in Ruhezeit, Wochenruhe, Wochenstunden, Blöcke, Rotation und das Wochenende am
  Monatsanfang ein. Sie werden nicht geändert. Sie kommen aus dem gespeicherten Plan des Vormonats; nur wenn es
  keinen gibt, aus dem Import (`previousDuties`). Ändert sich der Plan des Vormonats, nachdem dieser Monat
  geplant wurde, zeigt die Oberfläche das an. Berücksichtigt werden die Dienste ab dem Montag der ersten Woche,
  mindestens eine Woche zurück; für die Abwechslung zählt der ganze Vormonat.
- Ein Wochenende, das im Vormonat beginnt (der 1. ist ein Sonntag), zählt mit dem Samstag aus den
  Vormonatsdiensten. Ein Samstag am Monatsende, dessen Sonntag im Folgemonat liegt, wird erst im Folgemonat
  bewertet.
- Beschäftigung: Tage vor `entryDate` oder nach `exitDate` einer Person werden nicht verplant, ebenso Tage ab
  `excludedFrom` (nicht mehr aus dem Quellsystem übernommen).
- Ändern sich nach einer Planung die Eingaben (Stammdaten, Planungsmonat, Regeln, Vormonat), gilt der Plan
  als veraltet, bis er neu geplant wird. Die Planung ist ohne Angabe reproduzierbar: Sie endet nach einer
  festen Zahl von Zügen, die die Gründlichkeit unter Regeln, Erweitert festlegt (schnell 250 000, normal
  1 000 000, gründlich 3 000 000, sehr gründlich 10 000 000; `SOLVER_MOVE_LIMIT` überschreibt sie).
  Gleicher Stand, gleicher Startwert und gleiche Gründlichkeit geben denselben Plan, sofern die Planung vor ihrem
  Zeitlimit endet. **Schlussrunde:** Nach den Zügen nimmt die Planung ihren besten Plan und probiert jeden Tag mit
  Dienst, der nicht fixiert ist, der Reihe nach gegen jede Schicht seiner Auswahl und frei; von diesen übernimmt sie
  die beste Änderung, wenn sie den Plan besser macht. Danach probiert sie nur noch die Tage der Personen, deren Dienst
  sich geändert hat, und die Tage um eine Änderung herum, Runde um Runde, bis eine Runde nichts mehr findet; was eine
  Änderung über die Regeln über alle Personen anderswo besser machen könnte, probiert sie nicht nach. Ab der Zugzahl
  von gründlich (3 000 000, auch über `SOLVER_MOVE_LIMIT`) probiert sie auch die freien Tage gegen jede Schicht. Die
  Suche wählt ihre Züge zufällig und kommt in einer normalen Planung an jedes Paar aus Tag und Schicht im Mittel etwa
  einmal; so blieben einzelne bessere Änderungen liegen, etwa kürzere Schichten, die weniger über dem Minimum
  besetzen. Die Schlussrunde ist ebenso reproduzierbar. Endet die Planung mit ihrem Zeitlimit oder wird sie beendet,
  entfällt die Schlussrunde oder bricht ab und behält, was sie schon übernommen hat; mit Zugzahl gilt der Plan dann
  als am Zeitlimit beendet (`timeLimitReached`). Während der Schlussrunde meldet die Planung keinen Zwischenstand.
  Beim Füllen von Lücken und ohne Zugzahl (nur mit Zeitlimit) gibt es sie nicht. Gemessen auf den synthetischen
  Monaten mit voller Größe (normal, Startwerte 1/2/3, je Bedarfswert, weicher Wert in Millionen, Einzeldienste,
  Dienste ab 12 h, Dauer; zwei Läufe gleichzeitig):

  | Monat | Startwert 1 | Startwert 2 | Startwert 3 |
  |---|---|---|---|
  | `usage~dips~old`, ohne Schlussrunde | 195, 17,17, 168, 438, 650 s | 735, 17,20, 160, 435, 642 s | 195, 17,08, 178, 437, 656 s |
  | `usage~dips~old`, mit Schlussrunde | 195, 15,16, 173, 437, 696 s | 195, 14,55, 164, 434, 754 s | 195, 14,90, 182, 435, 762 s |
  | `usage~long~nofix~old`, ohne Schlussrunde | 585, 20,28, 203, 437, 710 s | 390, 20,78, 220, 437, 750 s | 1185, 23,56, 233, 432, 657 s |
  | `usage~long~nofix~old`, mit Schlussrunde | 555, 19,30, 202, 433, 670 s | 390, 19,33, 219, 433, 825 s | 1140, 22,22, 232, 427, 735 s |

  Die Schlussrunde übernimmt dort 52 bis 83 Änderungen in 3 Runden (360 000 bis 450 000 Versuche), meist einen Dienst
  weniger, eine kürzere oder eine andere Schicht, und die Planung dauert etwa ein Zehntel länger; danach findet die
  Auswertung der kürzeren Schichten (`GET .../shorter`) keinen Dienst mehr, den eine kürzere Schicht besser macht. Auf
  denselben Plänen brachte eine einzige Runde über alle Tage weniger für etwa dieselbe Zeit wie die Runden über die
  Tage mit Dienst; alle Tage in allen Runden brachten etwa ein Fünftel mehr für etwa das Dreifache der Zeit.
  **Soll in der Schlussrunde (ab 0.43.0):** Eine Änderung, die nur den weichen Wert besser macht, übernimmt die
  Schlussrunde nicht, wenn sie die gezählten Stunden einer Person senkt und die Person danach mehr als die Toleranz
  unter ihrem skalierten Soll liegt, weiter jenseits der Toleranz als vorher. Wer von weit über dem Soll knapp
  jenseits der Toleranz darunter landet, kommt dem Soll näher und wird nicht gehalten. Innerhalb der Toleranz kostet ein Dienst weniger bei „Stunden treffen“ nichts, und
  „Besetzung über dem Mindestbedarf“ allein drängte so Personen Dienst um Dienst aus der Toleranz. Eine Lücke, eine
  Überbesetzung oder eine harte Regel gehen weiter vor. Findet keine einzelne Änderung mehr etwas, gibt die
  Schlussrunde einen Dienst ganz weiter (gleicher Tag, gleiche Schicht): von einer Person über ihrem skalierten Soll,
  die ohne ihn innerhalb der Toleranz bleibt, an eine Person unter ihrem skalierten Soll, die an dem Tag frei ist, wenn
  das den Plan besser macht; Bedarf und Besetzung bleiben dabei gleich. Wo das Minimum auch das Maximum ist, schafft
  das keine einzelne Änderung: Die eine öffnet eine Lücke, die andere überbesetzt. Danach geht es mit den Tagen der
  beiden Personen weiter. Auf denselben Monaten (je Startwert 1/2/3; Personen mehr als 8 h unter dem skalierten Soll,
  Dienste ab 12 h, weicher Wert in Millionen, Dauer):

  | Monat | 0.42.0 | nur das Soll in der Schlussrunde | dazu das Weitergeben |
  |---|---|---|---|
  | `usage~dips~old` | 40/35/36, 437/434/435, 15,16/14,55/14,90, 831 s | 35/32/34, 438/433/433, 15,01/14,85/14,82, 779 s | 4/3/3, 438/434/433, 10,13/9,67/9,42, 948 s |
  | `usage~long~nofix~old` | 44/43/41, 433/433/427, 19,30/19,33/22,22, 860 s | 44/41/40, 435/435/429, 19,48/19,44/22,29, 794 s | 4/3/3, 434/433/427, 12,60/12,69/14,32, 995 s |

  Die Bedarfswerte bleiben gleich (einmal 1125 statt 1140). Die Schlussrunde gibt dort 181 bis 231 Dienste weiter
  (27 000 bis 40 000 Versuche) und braucht 9 bis 16 Runden; die Planung dauert etwa ein Siebtel länger. Ein
  Kaltstart beginnt ohne den bisherigen Plan (nur fixierte Zellen bleiben).
  **Dienste für das Soll nach der Planung (ab 0.48.0):** Wer nach der Suche und der Schlussrunde mehr als die Toleranz
  unter seinem skalierten Soll liegt, bekommt an einem freien, nicht fixierten Tag einen Dienst: von allen Schichten
  seiner Auswahl an allen solchen Tagen den, mit dem der Plan am besten bewertet ist, sofern weder eine harte Regel
  noch der Bedarfswert schlechter wird (Ersatzruhe zählt nicht). Der Dienst führt also in keinem Bedarfsabschnitt
  seines Bereichs über die Höchstbesetzung und berührt mindestens einen; ein Teil seiner Stunden kann außerhalb jedes
  Abschnitts liegen, denn dort zählt weder Überbesetzung noch `uselessDuty`, ab 0.59.0 nur `overMinimum` (unten auf
  `usage~long~nofix~old` 6 von 10 Stunden). Die Person, die am weitesten jenseits der Toleranz liegt, kommt zuerst, so lange, bis niemand mehr
  jenseits liegt oder kein solcher Dienst mehr passt. Das gilt für jede Planung außer dem Füllen von Lücken, auch wenn
  sie am Zeitlimit endet oder beendet wird, und ist ebenso reproduzierbar. Der weiche Wert wird dabei schlechter, und
  das ist gewollt: Ein Dienst zwischen Mindest- und Höchstbesetzung kostet bei „Besetzung über dem Mindestbedarf“ 8000
  je Stunde, die Stunden innerhalb der Toleranz kosten bei „Stunden treffen“ nichts und die knapp jenseits wenig.
  Einer Person 3 Stunden unter dem skalierten Soll einen Dienst von 10 Stunden über dem Minimum zu nehmen, macht den
  weichen Wert um 72 000 besser (80 000 gegen 8000). Die Suche nimmt solche Dienste deshalb Zug um Zug heraus, eine
  längere mehr als eine kürzere. Das trifft Personen, die nur in einem Bereich arbeiten dürfen, dessen Minimum ihnen
  ihr skaliertes Soll nicht geben kann: Die Ziele schrumpfen mit einem Anteil für den ganzen Monat, den der Bedarf
  aller Bereiche bestimmt, und brauchen die anderen Bereiche verhältnismäßig mehr, liegt das skalierte Soll dieser
  Personen über dem, was ihr Bereich am Minimum hergibt. So lagen auf dem Demo-Monat nach „sehr gründlich“ mehr von
  ihnen weit unter dem Soll als nach „normal“, je um etwa einen Dienst. Die Schlussrunde nimmt die gegebenen Dienste
  nicht wieder heraus (oben). Derselbe Schutz schon in der Suche war gemessen die schlechtere Wahl: Ein Zug, der eine
  Person weiter über die Toleranz drückt, ist auch die Übergabe eines Dienstes an eine freie Person, sobald die
  abgebende Person weniger als eine Dienstlänge über dem Rand der Toleranz steht. Ohne solche Züge kam auf dem kleinen
  Monat nicht einmal die Hälfte der Täusche zum Zug, die Suche plante dort mehr Dienste zu 12 Stunden für Personen mit
  10-Stunden-Diensten und brauchte mit „sehr gründlich“ 41 % länger; ließ man die Täusche zu, nahm sie die Dienste in
  zwei Schritten weiter heraus (erst übergeben, dann beim Empfänger gestrichen: 7 statt 10 von 12 Personen jenseits
  der Toleranz).
  Gemessen auf einem synthetischen Bereich, an den 12 Personen gebunden sind (`~bound` im Benchmark, auf dem
  kleinen und dem Demo-Monat), und auf zwei Monaten ohne einen solchen Bereich, je Startwert 1/2/3 vorher (0.47.0)
  und nachher. „Normal“ lief auf allen vier Monaten, „sehr gründlich“ nur auf den beiden mit gebundenem Bereich.
  Spalten: gebundene Personen jenseits der Toleranz, Personen mehr als 8 h unter dem skalierten Soll, gegebene
  Dienste, Stunden zwischen Mindest- und Höchstbesetzung, weicher Wert in Millionen, Dauer in Sekunden:

  | Monat, Planung | gebunden | unter Soll | gegeben | über Minimum | weicher Wert | Dauer |
  |---|---|---|---|---|---|---|
  | `small~bound`, normal | 10/10/10 → 0/0/0 | 10/10/10 → 0/0/0 | 13/12/12 | 0/0/0 → 78/72/72 | 0,63/0,44/0,44 → 1,12/0,96/0,98 | 140/125/107 → 123/95/95 |
  | `small~bound`, sehr gründlich | 10/9/9 → 0/0/0 | 10/9/9 → 0/0/0 | 12/13/12 | 0/0/0 → 72/78/72 | 0,52/0,37/0,45 → 1,06/0,94/0,95 | 988/985/993 → 914/918/899 |
  | `demo~bound`, normal | 2/3/1 → 0/0/0 | 3/4/4 → 1/1/3 | 3/5/1 | 62/50/70 → 80/80/76 | 7,37/7,39/6,51 → 7,42/7,56/6,52 | 188/166/136 → 138/119/121 |
  | `demo~bound`, sehr gründlich | 9/11/10 → 0/0/0 | 9/12/11 → 0/1/1 | 13/14/13 | 0/0/0 → 78/84/78 | 2,64/2,51/2,46 → 3,17/3,11/2,99 | 1286/1246/1267 → 1473/1103/1097 |
  | `usage~dips~old`, normal | | 4/3/3 → 0/1/1 | 4/2/2 | 94/148/112 → 138/168/130 | 10,13/9,67/9,42 → 10,50/9,98/9,68 | 635/715/674 → 624/650/642 |
  | `usage~long~nofix~old`, normal | | 4/3/3 → 3/2/3 | 1/1/0 | 26/27/35 → 30/31/35 | 12,60/12,69/14,32 → 12,69/12,77/14,32 | 748/833/641 → 599/893/625 |

  Nach „sehr gründlich“ liegen damit nicht mehr Personen unter dem Soll als nach „normal“. Die geplanten Stunden
  steigen um die Stunden über dem Minimum (`small~bound` 2228 auf 2300 bis 2306, `demo~bound` normal 12678 bis 12698
  auf 12704 bis 12708, sehr gründlich 12628 auf 12706 bis 12712, `usage~dips~old` 11902/11957/11921 auf
  11946/11977/11939), auf `usage~long~nofix~old` bei Startwert 1 und 2 um 10 statt 4 (11845/11839/11859 auf
  11855/11849/11859): Der gegebene Dienst von 10 Stunden liegt dort 6 Stunden außerhalb des Bedarfs. In allen Läufen
  gleich bleiben der Bedarfswert, die Stunden über der Höchstbesetzung und die Zahl der Personen mehr als 8 h über
  dem skalierten Soll und mehr als 8 h unter oder über dem nicht skalierten Soll. Schlechter werden der weiche Wert
  und die Stunden über dem Minimum (gewollt, siehe oben), auf `usage~dips~old` die Dienste auf einer für die Person
  neuen Schicht (um 1/1/2) und dort bei Startwert 1 die Dienste ab 12 h (440 statt 438). Dienste zwischen zwei freien
  Tagen ändern sich um bis zu 2 nach oben oder unten. Die Dauer ändert sich nicht erkennbar, die Läufe streuen
  stärker (Demo-Monat „sehr gründlich“: Startwert 1 15 % länger, 2 und 3 13 % kürzer). Wer nachher noch mehr als 8 h
  unter dem skalierten Soll liegt, liegt innerhalb der Toleranz oder hat an keinem freien Tag einen Dienst, der weder
  eine harte Regel noch den Bedarfswert schlechter macht.
  **Kürzer nach dem Dienst für das Soll (ab 0.49.0):** Mit dem gegebenen Dienst kann eine Person so weit innerhalb der
  Toleranz liegen, dass eine kürzere Schicht an einem anderen ihrer Dienste (oder ein freier Tag dort) den Plan besser
  macht und sie dabei innerhalb der Toleranz bleibt. Die Schlussrunde nähme so eine Änderung, lief aber vor dem Geben,
  und die Auswertung der kürzeren Schichten (`GET .../shorter`) meldete sie als `better`. Eine kürzere Schicht kann
  zudem anders liegen und so einer anderen Person eine kürzere erlauben oder Platz für einen Dienst schaffen. Hat die
  Planung Dienste für das Soll gegeben, übernimmt sie deshalb danach in Durchgängen über alle Personen jede kürzere
  Schicht des Bereichs und jeden freien Tag, der den Plan besser macht, nach den Regeln der Schlussrunde (also ohne
  jemanden weiter jenseits der Toleranz unter das skalierte Soll zu bringen), und gibt danach wieder Dienste für das
  Soll, bis sich nichts mehr ändert. Danach findet die Auswertung keinen Dienst mehr, den eine kürzere Schicht oder
  ein freier Tag besser macht, und eine Schlussrunde änderte nichts. Ohne gegebenen Dienst bleibt der Plan wie bisher.
  Gemessen mit „normal“ gegen 0.48.0: auf `small~bound` (Startwert 1/2/3) und `demo~bound` Startwert 3 dieselben
  Kennzahlen; auf `demo~bound` Startwert 1 und 2 je eine Schicht 4 Stunden kürzer (geplante Stunden 12708 auf 12704,
  über dem Minimum 80 auf 76, weicher Wert je um 32 000 besser); auf `usage~dips~old` (Startwert 1) 22 Stunden weniger
  über dem Minimum (138 auf 116, geplant 11946 auf 11924), weicher Wert um 103 772 besser, eine Person mehr als 8 h
  unter dem nicht skalierten Soll (139 auf 140), Einzeldienste 74 auf 76, Dienste ab 12 h 440 auf 439; auf
  `usage~long~nofix~old` (Startwert 1) ein zweiter Dienst für das Soll (Personen mehr als 8 h unter dem skalierten
  Soll 3 auf 2, weicher Wert um 58 931 schlechter, gewollt). Bedarfswert, Stunden über der Höchstbesetzung und
  gebundene Personen jenseits der Toleranz bleiben in allen Läufen gleich. Die Dauer streut wie bisher (0.48.0 auf den
  Nutzungsmonaten 599 bis 893 Sekunden; hier 816 und 907). Endet die Suche am Zeitlimit, bevor die Schlussrunde fertig
  ist, nahm der Schritt bis 0.51.0 auch deren Arbeit mit und dauerte länger, die Gesamtzeit lag dann deutlich über dem
  Zeitlimit: auf `usage~dips~old` mit 30 Sekunden Zeitlimit 128 statt 61 Sekunden insgesamt (63 statt 48 gegebene
  Dienste, Bedarfswert -615 statt -735). Seitdem bekommen in diesem Fall die kürzeren Schichten und die Dienste danach
  ab dem Ende der ersten Dienste für das Soll höchstens 30 Sekunden, zuerst für einen Durchgang über alle Personen;
  jede Änderung wird ganz oder gar nicht genommen. Gemessen auf einem freien Rechner (Load vor jedem Lauf 0,1 bis
  0,9), Startwert 1, gegen 0.51.0: auf `usage~dips~old` mit 30 Sekunden Zeitlimit 88 statt 118 Sekunden insgesamt,
  61 statt 63 gegebene Dienste, 16 statt 14 Personen jenseits der Toleranz, Bedarfswert gleich (-615); mit 60
  Sekunden griff die Grenze nicht, der Plan ist gleich (106 statt 109 Sekunden). Auf `usage~long~nofix~old` mit 30
  Sekunden gab es keine Dienste für das Soll (56 statt 58 Sekunden, die Pläne unterscheiden sich nur durch die Suche
  am Zeitlimit); mit 60 Sekunden griff die Grenze, der Plan blieb aber gleich (116 statt 119 Sekunden). Die ersten
  Dienste für das Soll selbst sind nicht begrenzt, die Gesamtzeit liegt deshalb weiter deutlich über dem Zeitlimit
  (hier bei 30 Sekunden fast das Dreifache, bei 60 Sekunden fast das Doppelte). Den Gewinn zeigt bisher nur dieser synthetische Monat; auf echten Daten mit
  erreichtem Zeitlimit dauerte alles nach der Suche etwa 5 Sekunden, die Grenze griff dort nie. Einen Schnitt mitten
  im Kürzen belegt nur ein Test, der an jeder Stelle abbricht. Ohne erreichtes Zeitlimit sind die Pläne gleich wie in
  0.51.0.
- Der Solver startet mit einem einfachen Startplan: Tag für Tag deckt er den offenen Bedarf jedes Bereichs mit
  Personen, die am weitesten unter ihrem Soll liegen, und hält dabei die Regeln der Gruppe Regelverstoß ein. Einen Dienst, der
  keinen offenen Bedarf deckt, setzt er nicht, auch nicht für das Soll (das geschieht erst nach der Planung, oben).
  Danach verbessert die lokale Suche den Plan gegen alle Regeln.
- Vorgaben (`fixed`) und von Hand fixierte Zellen ändert der Solver nicht. Verletzen sie eine Regel,
  zeigt die Analyse das als Treffer.
- Ist eine Zelle im Plan von Hand fixiert (`pinned`), gilt ihr Wert auch dann, wenn für denselben Tag ein
  eine Vorgabe in `fixed` steht. Nicht fixierte Zellen, etwa aus einer früheren Planung, ersetzt die Vorgabe.

## Regelverstoß

Diese Regeln haben weder ein Gewicht noch eine Wichtigkeit: Ein Plan mit einem Verstoß ist immer schlechter als
einer ohne, gleich wie viel Bedarf dafür offen bleibt oder wie viel Qualität es kostet. Ein Verstoß entsteht
deshalb praktisch nur durch von Hand gesetzte Dienste und Vorgaben; die Analyse zeigt ihn. Ändern lassen sich nur
die Parameter (Seite Regeln, „Gesetz und Betriebsvereinbarung“; die Höchststunden im Monat,
`maxOverTargetPercent`, unter „Stunden treffen“).

| Id | Regel | Quelle | Parameter (Standard) |
|---|---|---|---|
| `dailyRest` | Mindestens 11 h Ruhe zwischen zwei Diensten | KV, Ruhezeit | `minDailyRestHours` (11) |
| `weeklyRest` | Mindestens 42 h ununterbrochene Ruhe je Kalenderwoche | Betriebsvereinbarung | `minWeeklyRestHours` (42) |
| `maxDutyLength` | Ein Dienst dauert höchstens 12 h | KV, Durchrechnung | `maxDutyHours` (12) |
| `maxWeekHours` | Höchstens 60 h Dienst je Kalenderwoche | KV, Durchrechnung | `maxWeekHours` (60) |
| `maxMonthHours` | Im Monat höchstens das Soll (beim festen Anteil je Monat: das Ziel) plus eine Toleranz (Dienste, angerechnete Abwesenheiten und Ersatzruhe) | Planungsannahme (Betriebswert, keine Norm) | `maxOverTargetPercent` (10 %) |
| `freeSundays` | Mindestens N Sonntage je Kalendermonat ohne Dienst | Standardwert, einstellbar | `minFreeSundays` (2, 0 = aus) |
| `averageWeekHours` | Im Durchschnitt des Durchrechnungszeitraums höchstens die eigenen Wochenstunden plus Spielraum, nie mehr als 46,16 h je Woche | KV, Durchrechnung (46,16 h); der Spielraum ist eine Planungsannahme, keine Norm; Teilzeit siehe unten | `maxAverageWeekHours` (46,16), `averageTolerancePercent` (10 %), `averagingPeriod` (Kalenderhalbjahr), `averagingWeeks` (52, nur gleitend) |
| `qualification` | Nur Personen, die für den Bereich eingeteilt werden dürfen | Stammdaten | `areaIds` der Person |
| `absence` | Kein Dienst und keine Ersatzruhe an Abwesenheitstagen | Abwesenheiten | |
| `freeInsideAbsence` | Kein Dienst an einem Feiertag, Samstag oder Sonntag mitten in einer Abwesenheit, und an einem Feiertag in einer sonst ganz abwesenden Woche | Planungsregel des Betriebs | `freeInsideAbsence` (ein) |
| `employment` | Kein Dienst vor dem Eintritt oder nach dem Austritt | Stammdaten | `entryDate`, `exitDate`, `excludedFrom` |
| `dutyIntoProtectedDay` | Kein Dienst, der in einen ganz geschützten Tag hineinreicht: einen Tag mit einer Abwesenheit, deren Art den ganzen Kalendertag schützt, einen geplanten Ersatzruhetag oder den ersten Tag, an dem die Person nicht mehr dabei ist (nach dem Austritt oder ab einem Ausschluss); auch über den Monatsrand | Betrieb (ein Urlaubstag ist ein ganzer Kalendertag) | `wholeDay` der Abwesenheitsart |
| `neverRestriction` | Sperren der Art "nie" (Person, Dienst oder Kategorie, Wochentag, Gültigkeit); sie gelten für den Tag, an dem der Dienst beginnt | Stammdaten | |
| `compRestBalance` | Nicht mehr Ersatzruhetage planen als offen sind | Guthaben | `compRestBalance` |
| `missingShift` | Eine fixierte Schicht gibt es im Schichtkatalog nicht mehr (z. B. nach einem neuen Import) | Plan | |

Einzelheiten:

- **Tägliche Ruhezeit.** Der Abzug ist die fehlende Ruhe in Minuten. Die Verkürzung auf 9 h, die der
  KV für unvorhersehbare Ereignisse im Betrieb erlaubt, ist nicht für die Planung gedacht. Der Parameter kann
  deshalb nicht unter 11 h gesetzt werden (die Regeln werden sonst abgelehnt), und der Solver plant nie
  darunter. Ein Dienst, der noch während der Ruhe nach einem langen Dienst beginnt, zählt ebenfalls.
- **Durchschnitt je Woche.** Gezählt werden die gearbeiteten Stunden der Historie (`hours` der Monate im
  Durchrechnungszeitraum) und die geplanten Dienststunden dieses Monats, geteilt durch die Wochen. Abwesenheiten
  zählen nicht als gearbeitet. Die Regel gehört dann zur Gruppe Regelverstoß, wenn die Historie den ganzen Zeitraum vor diesem Monat
  abdeckt; sonst wird der Durchschnitt nur angezeigt (Kennzahl `averageWeekHours`, `averageComplete` falsch).
- **Durchrechnungszeitraum.** Der KV erlaubt eine Durchrechnung über bis zu 52 Wochen und überlässt die
  Einzelheiten einer Betriebsvereinbarung. Standard (`averagingPeriod` = `HALF_YEAR`) ist das Kalenderhalbjahr
  (Jänner bis Juni und Juli bis Dezember), ein Standard nach der Praxis der Abrechnung, kein vorgeschriebener Zeitraum. Gezählt werden die Monate des
  Halbjahrs vor dem geplanten Monat und der geplante Monat, geteilt durch die Wochen vom Beginn des Halbjahrs bis
  zum Monatsende (Tage / 7). Vollständig ist die Historie, wenn alle Monate des Halbjahrs vor dem geplanten Monat
  darin stehen; im Jänner und im Juli zählt nur der geplante Monat, und die Regel gilt sofort. Im Juli zählen
  die Monate davor nicht mehr. Zum Stundenkonto am Halbjahresende siehe Stunden treffen. Gleitend
  (`ROLLING`): die letzten `averagingWeeks` Wochen (Standard 52) bis zum Monatsende, jeder Historienmonat mit
  365,25 / 12 / 7 Wochen. Die Vormonate, die zählen, ergeben sich aus `averagingWeeks` × 7 / (365,25 / 12),
  gerundet, minus dem geplanten Monat. Bei 1 bis 6 Wochen ist das kein Vormonat: Der Durchschnitt umfasst dann nur
  den geplanten Monat, wird nur angezeigt und nie vollständig, die Regel wird also nie zum Regelverstoß. Wer gleitend
  rechnet, setzt deshalb mindestens 7 Wochen (ein Vormonat).
- **Eigene Grenze des Durchschnitts.** Jede Person wird an ihrem eigenen Vertrag gemessen: Grenze = Wochenstunden
  plus `averageTolerancePercent` Prozent davon (Standard 10 %, 0 erlaubt), höchstens `maxAverageWeekHours`
  (46,16 h). Die 10 % sind eine Planungsannahme, keine Norm. Bei 10 % sind das für 40 h 44 h, für 20 h 22 h; für 42 h wären es 46,2 h, es gilt also 46,16 h.
  Wochenstunden sind immer größer als 0 (Import und Stammdaten lehnen anderes ab). Kennzahl `averageLimitHours`;
  die Erklärung eines Verstoßes nennt diese Grenze.
- **Wochenstunden geändert.** Jeder Monat des Zeitraums zählt mit seinen eigenen Wochenstunden, gewichtet mit
  seinen Wochen: Ein Historienmonat zählt beim Kalenderhalbjahr seine Tage / 7, gleitend 365,25 / 12 / 7 Wochen,
  dieser Monat immer seine Tage / 7. Die Wochenstunden
  eines Historienmonats stehen im Feld `weeklyHours` des Historieneintrags; der Monatsabschluss schreibt sie.
  Fehlt das Feld in einem importierten Eintrag, gilt der Wert aus dem abgeschlossenen Plan desselben Monats; gibt
  es keinen, zählen die heutigen Wochenstunden der Person.
  Beispiel (Kalenderhalbjahr): Juli mit 40 h, August mit 20 h, September und der geplante Oktober mit 40 h,
  Spielraum 10 %: die Grenze liegt bei (31 × 44 + 31 × 22 + 30 × 44 + 31 × 44) / 123 = 4730 / 123 = 38,46 h je
  Woche.
- **Frei mitten in einer Abwesenheit.** Ein Feiertag, Samstag oder Sonntag, an dem die Person keine Abwesenheit
  hat, ist frei, wenn der nächste Werktag davor und der nächste Werktag danach (Montag bis Freitag, kein Feiertag)
  beide eine Abwesenheit haben, die das Soll senkt (`reducesTarget`: Urlaub, Krankenstand, Zeitausgleich usw.;
  die Arten dürfen verschieden sein). Ein Feiertag von Montag bis Freitag ist außerdem frei, wenn alle anderen
  Werktage seiner Kalenderwoche (im Beschäftigungszeitraum, mindestens einer) so eine Abwesenheit haben; das
  Wochenende dieser Woche wird dadurch nicht frei. Der Solver plant dort keinen Dienst. Eine Vorgabe oder ein von Hand fixierter
  Dienst an so einem Tag bleibt stehen und wird als Regelverstoß gemeldet. Der Tag ist keine Abwesenheit: Er
  ändert weder Soll noch Stundenkonto noch die Abwesenheitslisten. Am Monatsrand zählen die Abwesenheiten des
  Vor- bzw. Folgemonats, die eingetragen sind (Eingaben des Nachbarmonats); ist dort nichts eingetragen, ist der
  Tag nicht frei. Eine neue Abwesenheit im Nachbarmonat kann deshalb einen gerechneten Plan veralten lassen.
  Ausschalten mit `freeInsideAbsence` (Seite Regeln, „Gesetz und Betriebsvereinbarung“).
- **Fehlende Schicht.** Ist eine fixierte Zelle mit einer Schicht belegt, die es nicht mehr gibt, wird sie
  nicht stillschweigend zu einem freien Tag, sondern als Regelverstoß gemeldet.
- **Ruhende Schicht.** Eine Schicht, die ruht (`resting`, siehe [Datenformat](datenformat.md#ruhende-schichten)),
  zählt in abgeschlossenen Monaten wie jede andere. In offenen Monaten setzt sie niemand mehr neu: nicht die Planung,
  nicht von Hand, nicht durch Tauschen, einen importierten Plan, neue Wünsche oder Vorgaben, und für eine Lücke wird
  niemand mit ihr vorgeschlagen. Der Bedarf nennt Bereich und Uhrzeit, keine Schicht; er gilt weiter und wird mit den
  anderen Schichten gedeckt. Dienste, die ein offener Monat schon mit ihr hat, bleiben und werden als Hinweis genannt
  (`restingDuties`), auch beim Weiterplanen und beim Füllen von Lücken; „Ganz neu planen“ behält nur die fixierten und
  die unter Eingaben vorgegebenen. Ein Tag mit einer Abwesenheit wird frei wie sonst. Schon eingetragene Wünsche nach
  ihr bleiben unerfüllt. Eine selten verwendete Schicht, deren Bedarf nur die ruhende Schicht noch deckte, plant das
  Programm wieder selbst. Ruht eine Schicht oder wird sie geweckt, zeigen geplante offene Monate
  „Plan veraltet: neu planen“. Ruhen alle Nachtschichten der Bereiche einer Person, zählt sie in offenen Monaten wie
  jemand ohne Nächte: Sie ist nicht im Nachtvergleich, und der Nachtanteil ihrer gewohnten Verteilung entfällt.
- **Wöchentliche Ruhezeit.** Geprüft wird je Kalenderwoche von Montag 00:00 bis Sonntag 24:00. Gesucht ist
  die längste dienstfreie Zeit innerhalb der Woche; Dienste über die Wochengrenze werden an der Grenze
  abgeschnitten. Für die erste Woche zählen die Vormonatsdienste mit. Zeit vor den gelieferten
  Vormonatsdiensten und Zeit nach dem Monatsende gilt als frei; die Planung des Folgemonats prüft diese Woche
  dann mit ihren eigenen Vormonatsdiensten.
- **Wochenstunden.** Je Kalenderwoche zählen die Minuten der Dienste, die in die Woche fallen; ein Dienst
  über Sonntag 24:00 wird geteilt. Vormonatsdienste zählen in der ersten Woche mit.
- **Ersatzruhe-Guthaben.** Bereits als Abwesenheit eingetragene Ersatzruhetage (Abwesenheitsart mit
  `compensatoryRest`) verringern das Guthaben, das der Solver noch verplanen darf. Im Monat durch
  Feiertagsarbeit neu erworbene Ersatzruhe wird bewusst nicht im selben Monat verplant (einfach und
  nachvollziehbar; sie steht in den Kennzahlen als `compRestEarned`).

Beispiele, was jede Regel verhindert (Personen und Schichten erfunden, Standardwerte):

- **Beispiel `dailyRest`:** Anna hat Spät 14-22 und am nächsten Morgen Früh 06-14. Dazwischen lägen nur 8 h Ruhe,
  also 180 Minuten zu wenig; der Solver plant ihr das nicht.
- **Beispiel `weeklyRest`:** Ben hat Montag bis Freitag Früh 06-14 und am Samstag Spät 14-22. Der Sonntag ist frei,
  die längste Ruhe der Woche (Samstag 22 Uhr bis Sonntag 24 Uhr) sind aber nur 26 h. Ohne den Samstag wären es
  58 h (Freitag 14 Uhr bis Sonntag 24 Uhr).
- **Beispiel `maxDutyLength`:** Steht im Schichtkatalog eine Schicht Lang 06-20 (14 h), plant der Solver sie nie
  ein. Setzt die Planung sie von Hand, ist das ein Verstoß von 120 Minuten.
- **Beispiel `maxWeekHours`:** Carla hat in einer Woche fünfmal Tag 07-19, das sind 60 h. Ein sechster Dienst in
  derselben Woche ist ausgeschlossen, auch wenn dafür Bedarf offen bleibt.
- **Beispiel `maxMonthHours`:** Dora arbeitet Teilzeit, ihr Ziel im Monat sind 80 h. Mit 10 % Toleranz bekommt sie
  höchstens 88 h, auch wenn der Bereich jemanden für eine Lücke sucht.
- **Beispiel `freeSundays`:** Emil hätte im Monat mit vier Sonntagen an drei Sonntagen Dienst. Mit dem Standard 2
  darf er an höchstens zwei arbeiten; auch eine Nacht 19-07 von Samstag auf Sonntag nimmt den Sonntag.
- **Beispiel `averageWeekHours`:** Frida hat 20 Wochenstunden, ihre Grenze ist mit 10 % Spielraum 22 h. Sie hat im
  Durchrechnungszeitraum schon fast 22 h je Woche gearbeitet. In diesem Monat bekommt sie nur so viele Stunden,
  dass der Durchschnitt nicht darüber steigt, auch wenn ihre Monatsgrenze mehr zuließe. Bei Vollzeit gilt
  dasselbe mit 44 h (40 h plus 10 %), höchstens 46,16 h.
- **Beispiel `qualification`:** Gustav ist nur für Bereich A eingeteilt. In Bereich B bekommt er keinen Dienst,
  auch wenn dort jemand fehlt.
- **Beispiel `absence`:** Hanna hat am 10. Urlaub. An diesem Tag gibt es für sie weder Dienst noch Ersatzruhe.
- **Beispiel `freeInsideAbsence`:** Der Mittwoch ist ein Feiertag, Hanna hat Montag, Dienstag, Donnerstag und
  Freitag Urlaub: Der Mittwoch bleibt frei. Hat sie zwei Wochen hintereinander Urlaub (Montag bis Freitag), bleibt
  das Wochenende dazwischen frei. Hat sie nur eine Woche Urlaub, Montag bis Freitag, bleibt das Wochenende danach
  planbar. Urlaub am Freitag und Krankenstand am Montag machen das Wochenende dazwischen ebenfalls frei. Ist der
  Pfingstmontag ein Feiertag und hat Hanna Dienstag bis Freitag Urlaub, bleibt der Montag frei, obwohl davor kein
  Urlaubstag liegt; fehlt der Urlaub an einem dieser Tage, ist der Montag planbar.
- **Beispiel `employment`:** Ida tritt am 15. ein. Vorher bekommt sie keinen Dienst, ebenso nach einem Austritt
  und ab dem Tag, ab dem sie nicht mehr aus dem Quellsystem übernommen wird.
- **Beispiel `dutyIntoProtectedDay`:** Lena hat am Dienstag Urlaub. Eine Nacht 21:30-06:30 am Montag reicht in
  den Dienstag hinein; der Solver plant sie ihr nicht, und von Hand gesetzt oder importiert ist sie ein
  Regelverstoß. Ein Spätdienst bis 22:00 am Montag ist erlaubt. Ob eine Abwesenheitsart den ganzen Kalendertag
  schützt, steht bei der Art (`wholeDay`, Stammdaten > Abwesenheitsarten); ohne Angabe schützt eine Art den ganzen
  Tag, wenn sie das Soll kürzt und nicht die Krankmeldung ist, auch Ersatzruhe (eine Nacht vor einem Ersatzruhetag
  kommt in der Praxis des Betriebs nicht vor). Ebenso geschützt ist ein Ersatzruhetag, der im Monat verplant ist, von
  der Planung oder von Hand, solange keine Abwesenheitsart der Ersatzruhe den ganzen Tag ausdrücklich nicht schützt;
  eine Nacht des Vormonats in einen am Ersten geplanten Ersatzruhetag ist im Monat der
  Ersatzruhe ein Verstoß, weil sie dort verplant wird. Der erste Tag, an dem die Person nicht mehr dabei ist, ist immer geschützt: der Tag nach dem Austritt,
  ebenso der erste Tag eines Ausschlusses (etwa wenn der Import eine ausgetretene Person nach einem abgeschlossenen
  Monat behält). Am Monatsrand zählen die Abwesenheiten des Folgemonats, wenn die Daten ihn haben: Ein Dienst am
  letzten Tag des Monats, der in einen geschützten Ersten hineinreicht, ist im Monat des Dienstes ein Verstoß, wo er
  sich ändern lässt. Der Folgemonat zählt ihn nicht, sondern nennt ihn im Dienstplan („Vormonatsdienst in geschützten
  Tag“, mit Person und Tag): Ist der Vormonat noch offen, dort den Dienst ändern; ist er abgeschlossen oder nur
  importiert, nur zur Kenntnis. Die Ersatzruhe-Regel („keine Ersatzruhe an Abwesenheitstagen“) bleibt,
  wie sie ist.
- **Beispiel `neverRestriction`:** Jonas hat die Sperre „nie Nacht am Freitag“. Freitags plant der Solver ihm
  keine Nacht 19-07. Eine Nacht am Donnerstag, die in den Freitag hineinreicht, verletzt die Sperre nicht: Sie
  gilt für den Tag, an dem der Dienst beginnt.
- **Beispiel `compRestBalance`:** Klara hat zwei Ersatzruhetage offen. Der Solver plant ihr höchstens zwei, nicht
  drei.
- **Beispiel `missingShift`:** Am 3. ist ein Dienst Früh 06-14 fixiert, nach einem neuen Import fehlt diese Schicht
  im Katalog. Statt den Tag still frei zu machen, meldet die Analyse einen Verstoß.

## Bedarf: Lücken und Überbesetzung

| Id | Regel | Gewicht (fest) |
|---|---|---|
| `demand` | Fehlende Besetzung je Bereich und Zeitabschnitt, in Personenminuten | 1 000 000 000 je Personenminute |
| `overstaffing` | Überbesetzung: Personen über der Höchstbesetzung, ohne Höchstbesetzung über der Mindestbesetzung, in Personenminuten | 1 je Personenminute |
| `uselessDuty` | Dienst, der keinen Bedarfsabschnitt seines Bereichs berührt, mit seinen ganzen Minuten | 1 je Minute |

- Warum Überbesetzung in der Gruppe Bedarf steht: Gehörte sie zur Qualität, würde der Solver Positionen doppelt besetzen,
  nur um Personen auf ihr Ziel zu bringen; die Abweichung vom Ziel (quadriert) wiegt dort schwerer. In der
  Gruppe Bedarf wiegt jede Minute über dem Bedarf schwerer als alle Qualitätsregeln zusammen. Ist der Bedarf
  gedeckt, bleiben Personen unter ihrem Soll, statt Positionen doppelt zu besetzen.
- Warum fehlender Bedarf 1 000 000 000 wiegt: Eine fehlende Minute wiegt mehr als alle Überbesetzung, die ein
  ganzer Monatsplan haben kann (auch mit 20 000 Personen). Der Solver lässt also nie eine Lücke offen, um
  Überbesetzung zu vermeiden, auch wenn das Schließen mehrere Dienste verschiebt. Weil die Überbesetzung unter
  diesem Gewicht bleibt, lassen sich beide Teile genau aus dem Score `medium` lesen: ungedeckte Minuten =
  Wert von `medium` / 1 000 000 000, überbesetzte Minuten = der Rest.
- Von Hand gesetzte Dienste und Vorgaben dürfen überbesetzen; sie erscheinen dann in der Gruppe Bedarf und in
  der Analyse. Die Statuszeile zeigt ungedeckten Bedarf und Überbesetzung getrennt in Personenstunden.
- Gespeicherte Gewichte für `overstaffing` und `uselessDuty` (früher Qualität) werden ignoriert.
- Die Gewichte dieser Gruppe sind fest, es gibt keine Wichtigkeit. Keine Wichtigkeit und kein Gewicht einer
  Qualitätsregel lässt eine Lücke offen oder eine Überbesetzung zu, um Wünsche, Blöcke oder Stunden zu verbessern.
- **Beispiel `demand`:** Bereich A braucht in der Nacht 19-07 zwei Personen, geplant ist eine: 720 Personenminuten
  Lücke. Ist jemand frei und darf (Ruhezeit, Qualifikation, Sperren), plant der Solver ihn ein, auch wenn das
  einen Wunsch, einen Block oder das Ziel dieser Person kostet.
- **Beispiel `overstaffing`:** Bereich A braucht tagsüber drei Personen, ohne Höchstbesetzung. Lukas liegt unter
  seinem Ziel, bekommt dort aber trotzdem keinen vierten Tagdienst: Jede Minute über dem Bedarf wiegt mehr als
  alle Qualitätsregeln zusammen.
- **Beispiel `uselessDuty`:** Ein Dienst Spät 14-22 in Bereich B, wo es zwischen 14 und 22 Uhr gar keinen Bedarf
  gibt, zählt mit 480 Minuten. Meist fehlt dann in den Stammdaten der Bedarf für diese Zeit.

- **Besetzung über dem Mindestbedarf** (`overMinimum`, ab 0.29.0, eine Qualitätsregel, Gewicht 8000 je
  Personenstunde, bis 0.32.0 2000): Wo ein Bedarf eine Höchstbesetzung über der Mindestbesetzung hat, kostet jede Person über dem
  Minimum, bis zur Höchstbesetzung. Darüber zählt die Überbesetzung oben. Die Personenminuten eines Bereichs und
  Tages werden erst zusammengezählt und dann auf ganze Personenstunden gerundet (eine halbe aufgerundet), so kostet
  eine Personenstunde das Gewicht, auch wenn sie in kurzen Abschnitten liegt. Ohne die Regel füllte die Planung
  bis zur Höchstbesetzung auf, wenn das Blöcken oder Stunden half. **Beispiel:** Bereich A braucht tagsüber
  mindestens zwei Personen, höchstens drei. Eine dritte Person von 7 bis 19 Uhr kostet 12 × 8000.
  **Ab 0.59.0** zählen auch die Minuten eines Dienstes außerhalb jedes Bedarfsfensters seines Bereichs dazu (auch der
  Fenster des Vor- und Folgetags; ein Fenster mit Mindestbesetzung 0 ohne Höchstbesetzung ist kein Bedarf), zusammen
  mit den Minuten über dem Minimum desselben Tages. Bisher kosteten sie
  nichts, und ein Dienst, der über die Fenster hinausreicht, war so billig wie einer, der passt. **Beispiel:** Fenster
  7-19 Uhr, mindestens eine Person; ein Dienst 7-21 Uhr kostet 2 × 8000, einer 7-19 Uhr nichts. Ein Dienst ganz
  außerhalb des Bedarfs zählt weiter nur bei `uselessDuty`.
  **Gemessen** am großen synthetischen Monat (150 Personen, Höchstbesetzung überall Minimum + 1, „schnell“):
  Gewicht 0 plant 22,5 % über dem Minimum, 2000 21,4 %, 8000 21,5 %, 50 000 20,5 %. Mit sehr hohem Gewicht
  steigen die Einzeldienste (50 000: 356 statt 296), deshalb war der Standard bis 0.32.0 2000. Den größeren Teil der
  Mehrstunden senkt mehr Rechenzeit, nicht das Gewicht: „normal“ plant 17,7 % über dem Minimum.
  **Ab 0.33.0 ist der Standard 8000.** Gemessen am synthetischen Monat mit Anteilen und Diensten der Historie
  (Profil `usage`, Höchstbesetzung überall Minimum + 1, „schnell“, Startwert 1): Mit 2000 lagen 84 Dienste
  (845 Stunden) über dem Bedarf, die einzeln wegfallen könnten, ohne eine Lücke zu öffnen. Gehalten haben sie die
  Blöcke (`blockLength` bei 53 davon, `isolatedDayOff` bei 14), **Stunden treffen** (36; Stunden bis 8 über dem
  skalierten Ziel kosten nichts) und die Nachtblöcke (10); gegen sie zog nur `overMinimum`, mit 2000 je Stunde
  schwächer als die Blockregeln je Dienst. Über dem Minimum (alle Dienststunden gegen die Mindestbesetzung) und
  Einzeldienste je Gewicht:

  | Gewicht | über Minimum | Einzeldienste | Wechsel zwischen Tag und Nacht | Lücken |
  |---|---|---|---|---|
  | 2000 | +5,4 % | 134 | 66 | 0 |
  | 4000 | +5,0 % | 144 | 63 | 0 |
  | 5000 | +4,2 % | 152 | 63 | 0 |
  | 8000 | +3,1 % | 171 | 55 | 0 |
  | 30000 | +1,2 % | 214 | 74 | 0 |
  | 100000 | +0,8 % | 282 | 82 | 0 |

  Mit „normal“ (Startwert 1): 2000 +6,0 %, 118 Einzeldienste, 48 Wechsel; 8000 +3,1 %, 133 Einzeldienste, 40
  Wechsel; je ohne Lücke. Toleranz 0 beim Ziel statt 8 senkte die Stunden über dem Minimum nicht (+6,5 %).
  Im großen synthetischen Monat (250 Schichtvarianten, ohne Anteile, „schnell“) reicht das Gewicht nicht unter 5 %:
  Mit der Höchstbesetzung des Datensatzes bleibt er bei +11,4 %, fast alles davon über der Höchstbesetzung
  (Überbesetzung, auf die keine Qualitätsregel wirkt); mit Minimum + 1 sinkt er von +15,3 % auf +12,9 %, davon
  +4,0 % über der Höchstbesetzung. Dort liegt der größere Teil an den Schichten, die nicht zum Bedarf passen, und
  an der Rechenzeit, wie oben gemessen. 8000 bringt den Monat unter 5 %
  über dem Minimum, ohne Lücke, mit etwas mehr Einzeldiensten; wem Blöcke wichtiger sind, stellt die Wichtigkeit
  auf „weniger“ (4000). Monate ohne Höchstbesetzung über dem Minimum ändern sich nicht: Dort ist jede Person über
  dem Minimum Überbesetzung. Gespeicherte Regeln mit 2000 (oder 1000 und 4000 als Wichtigkeit) bekommen den neuen
  Standard einmal (8000, 4000 und 16000); ein anderes Gewicht bleibt.
  **Über der Höchstbesetzung und Personen unter dem Soll (gemessen für 0.35.0):** Eine Personenstunde über der
  Höchstbesetzung zählt nur die Überbesetzung (Gruppe Bedarf, 60 je Personenstunde; `overMinimum` zählt nur bis zur
  Höchstbesetzung), eine zwischen Mindest- und Höchstbesetzung nur `overMinimum` (Qualität, 8000). Weil die Gruppe
  Bedarf vor der Qualität kommt, kostet die Stunde über der Höchstbesetzung bei jedem Gewicht mehr; ein Test hält
  das fest. Gemessen mit „normal“, Startwert 1 / 2 (0.32.0 plant mit 2000 dieselben Pläne wie heute mit 2000):

  | Monat | Gewicht | über Minimum | über der Höchstbesetzung | mehr als 8 h unter dem Soll | mehr als 24 h darunter | 12 h und mehr | Einzeldienste | Lücken |
  |---|---|---|---|---|---|---|---|---|
  | `usage`, Minimum + 1 | 2000 | +6,0 % / +5,9 % | 0 h | 113 / 112 | 41 / 47 | 437 / 434 | 118 / 119 | 0 |
  | `usage`, Minimum + 1 | 8000 | +3,1 % / +3,2 % | 0 h | 125 / 121 | 49 / 52 | 421 / 426 | 133 / 126 | 0 |
  | groß, Minimum + 1 | 2000 | +13,9 % / +12,9 % | 314 h / 262 h | 92 / 88 | 16 / 19 | 343 / 365 | 52 / 67 | 0 |
  | groß, Minimum + 1 | 8000 | +11,1 % / +11,4 % | 295 h / 281 h | 98 / 103 | 23 / 25 | 326 / 345 | 65 / 72 | 0 |
  | klein, Minimum + 1 (nur Startwert 1) | 2000 / 8000 | +2,2 % / +1,2 % | 0 h | 18 / 20 | 6 / 6 | 84 / 88 | 3 / 2 | 0 |

  Die Monate mit der Höchstbesetzung der Datensätze (keine über dem Minimum) planen mit beiden Gewichten genau
  gleich (`usage` 56 h, groß 943 h über der Höchstbesetzung). Die Stunden über der Höchstbesetzung steigen also mit
  8000 nicht; im großen Monat liegt der Unterschied im Rauschen der Startwerte, und dort ließe sich bei 63 bis 119 Diensten
  (groß und groß mit Minimum + 1) mit einer einzelnen Änderung ohne Regelverstoß Überbesetzung sparen, je Dienst für
  sich zusammen höchstens 49 bis 75 Stunden (eine Frage der Rechenzeit, nicht des Gewichts). Mehr Personen enden dagegen mehr als 8 Stunden unter ihrem Soll. Der Grund ist das [verkleinerte
  Ziel](#stunden-treffen): Hier liegt es bei 145 von 150 Personen schon mehr als 8 Stunden unter dem Soll, und näher
  ans Soll kommt nur, wer Stunden über dem Minimum bekommt, genau die, die `overMinimum` kostet. Gegen sie zieht
  **Stunden treffen**: Es hält einen Dienst von h Stunden zwischen Mindest- und Höchstbesetzung bei einer Person, die
  d Stunden jenseits der Toleranz unter ihrem verkleinerten Ziel liegt, nur, wenn 20 × 16 × (2d + h) mehr ist als
  das Gewicht von `overMinimum`: mit 2000 ab 2d + h > 6,25, mit 8000 erst ab 2d + h > 25, bei einem Dienst von 12
  Stunden also erst 6,5 Stunden jenseits der Toleranz. Von den Diensten über dem Bedarf, die einzeln ohne Lücke
  wegfallen könnten (`usage`, Minimum + 1, Startwert 1), hielt **Stunden treffen** mit 2000 38 von 76, mit 8000 10
  von 14. Mit „schnell“ (Startwert 1, 2000: 115 Personen mehr als 8 h unter dem Soll, 8000: 119) gibt mit 8000
  Toleranz 0 132, Toleranz 4 129, Gewicht 40 von **Stunden treffen** 128 und 80 131: Die Regel zieht zum
  verkleinerten Ziel, also weg vom Soll, und die Toleranz von 8 ist hier nicht zu weit (gilt, wo das verkleinerte
  Ziel weit unter dem Soll liegt; Monate mit Zielen nahe am Bedarf sind nicht gemessen). Toleranz 16 („normal“) bringt die
  Zahl auf 111 / 110 zurück, bei +3,1 % / +3,2 % über dem Minimum und weniger Einzeldiensten (112 / 113), aber nur,
  weil sich die Stunden breiter verteilen: mehr als 24 h unter dem Soll sind dann 57 / 57 Personen (Toleranz 8:
  49 / 52), mehr als 8 h unter dem verkleinerten Ziel 38 / 44 (26 / 29). Die Standards bleiben.
- **Feste Fenster neben Fenstern mit Spielraum:** Hat ein Bereich Fenster mit Höchstbesetzung gleich der
  Mindestbesetzung (oder ohne Höchstbesetzung) und daneben Fenster mit Spielraum über dem Minimum, hält `overMinimum`
  die Fenster mit Spielraum am Minimum. Ein langer Dienst, der ein solches Fenster deckt und in das feste
  hineinreicht, wird dann dort gebraucht: Ihn kürzen oder streichen öffnet eine Lücke, und der Weg über eine zweite
  Person, die den Teil zuerst übernimmt, kostet erst `overMinimum` (Qualität), bevor die Überbesetzung (Bedarf) sinkt.
  Übrig bleibt oft genau eine Person zu viel, fast nur in den festen Fenstern. 0.36.0 hatte dafür einen eigenen Zug
  der Suche (Übergabe: ein Dienst verlässt den Abschnitt über der Höchstbesetzung, eine freie Person des Bereichs
  übernimmt im selben Zug den Teil, der sonst eine Lücke wäre). Auf den synthetischen Monaten senkte er die Stunden
  über der Höchstbesetzung, auf anderen Daten stieg die Überbesetzung damit aber, und nach dem ersten Plan ohne
  Lücken sank sie dort gar nicht mehr. Keine synthetische Variante hat das nachgestellt, also ist der Zug seit
  0.37.0 wieder entfernt; die Suche hat wieder genau die Züge von 0.35.1 und gibt dieselben Pläne.
  Seit 0.68.0 gibt es einen anderen Zug der Übergabe über zwei Tage und zwei Personen (`hand_over` im Log): Eine
  Person gibt einen Dienst ab, eine andere Person des Bereichs am Vortag, am selben oder am Folgetag übernimmt im
  selben Zug einen Dienst, der die abgegebene Zeit deckt. Er hat nur den Anteil 0,02 (wie der Zug „Bereich und Tag neu
  besetzt“); mit 0,2 stieg die Überbesetzung der Vergleichsfälle um bis zu 0,3 Punkte. Messfall: sechs Personen, nachts
  ein Dienst bis 06:30 und morgens ab 06:00, samstags ab 05:30: ohne den Zug 65 Stunden über der Höchstbesetzung (jeden
  Samstag eine zweite ganze Nacht), mit ihm 15. Auf den fünf Vergleichsmonaten gleich oder bis 0,3 Punkte darüber bei
  Startwert 1, gleich bei Startwert 2 und 3 (beide Monate des Kleinen Falls).
  Woher die eine Person zu viel kommt (`usage~dips~old`, „normal“, Startwert 1 / 2; über der Höchstbesetzung in
  Personenstunden, davon an Abschnitten mit einem von Hand festgelegten Dienst; neue Schicht gegen die letzten 4
  Monate):

  | Stand | über der Höchstbesetzung | davon mit festem Dienst | über Minimum | neue Schicht | Einzeldienste | Lücken |
  |---|---|---|---|---|---|---|
  | 0.31.0 | 6,75 h / 12,0 h | 3,25 h / 3,5 h | +3,6 % / +3,7 % | 215 von 1129 / 230 von 1134 | 190 / 201 | 0 |
  | 0.35.1 | 12,75 h / 14,25 h | 3,25 h / 3,25 h | +1,5 % / +1,9 % | 98 von 1104 / 98 von 1109 | 163 / 156 | 0 |

  In 0.35.1 hat jeder Abschnitt über der Höchstbesetzung genau eine Person zu viel. Woher der Unterschied zwischen
  0.31.0 und 0.35.1 kommt (Startwert 1): 0.35.1 mit 12 Monaten der Gewohnheit 19,5 h, dazu `overMinimum` 2000 statt
  8000 6,75 h, genau der Plan von 0.31.0. Das höhere Gewicht von `overMinimum` (0.33.0) hält die Fenster mit
  Spielraum am Minimum und sperrt so die Überbesetzung ein; die 4 Monate der Gewohnheit senken sie wieder etwas.
  **Gemessen** (`StaffingBenchmarkTest`, Monat mit Anteilen und Diensten der Historie, „normal“; Bedarfswert am
  Ende in Personenminuten über der Höchstbesetzung, dahinter Einzeldienste; ohne den Zug ist der Stand von 0.35.1
  und 0.37.0; die Monate mit festen Senken mit 3 Startwerten):

  | Monat | Startwert | ohne den Zug | mit dem Zug (0.36.0) |
  |---|---|---|---|
  | `usage~dips~old` | 1 | 765, 163 | 255, 163 |
  | `usage~dips~old` | 2 | 855, 156 | 195, 196 |
  | `usage~dips~old` | 3 | 255, 162 | 195, 175 |
  | `usage~chain~old` | 1 | 480, 192 | 375, 207 |
  | `usage~busy~chain~old` (+10 %) | 1 | 5235, 213 | 3585, 243 |
  | `usage~busy~chain~old` (+15 %) | 1 | 5880, 205 | 4455, 229 |
  | `usage~busy~dips~old` (+10 %) | 1 | 2550, 207 | 2355, 220 |
  | `usage~dips~cold~old` | 1 | 9300, 337 | 8115, 328 |
  | `usage~dips~cold~old` | 2 | 9555, 328 | 8160, 337 |
  | `usage~dips~cold~old` | 3 | 9870, 318 | 6885, 347 |
  | `usage~chain~cold~old` | 1 | 19260, 284 | 14385, 330 |

  `~dips`: Fenster ohne Höchstbesetzung bekommen in den Senken zwischen belebteren Fenstern, etwa abends und nachts,
  die Höchstbesetzung gleich dem Minimum, alle anderen Minimum + 1. `~chain`: alle Fenster außer dem belebtesten ihres
  Bereichs und ihrer Tage fest, so dass ein langer Dienst durch mehrere feste Fenster läuft und jeder Bereich mit
  mehreren Fenstern beide Arten hat. `~busy`: mehr Bedarf (`-Dsolver.staffing.busy`, Prozent), so dass wenige Personen
  eines Bereichs am Tag frei sind; mit +20 % und mehr bleiben auch ohne den Zug Lücken. `~cold`: der Startplan mit
  jedem vierten Dienst wieder gestrichen, so dass die Suche erst Lücken schließt (die übrigen Monate sind schon im
  Startplan ohne Lücke). In allen Fällen senkte der Zug die Stunden über der Höchstbesetzung und sie sanken auch nach
  dem ersten Plan ohne Lücken weiter; meist kostete er Einzeldienste. Mit dem Zug (0.36.0) lag im synthetischen Monat
  `usage~dips~old` der Rest fast ganz an Abschnitten mit einem von Hand festgelegten Dienst; das ist ein Befund dieses
  Monats, auf anderen Daten liegt die Überbesetzung auch ohne festgelegte Dienste.
  **Bereich und Tag neu besetzt:** Hat ein Bereich Fenster, deren Höchstbesetzung der
  Mindestbesetzung entspricht (ausdrücklich gleich oder ohne Höchstbesetzung: beides zählt die Bewertung gleich), und
  daneben Fenster mit einer Höchstbesetzung über dem Minimum, hat die Suche für diesen Bereich
  einen weiteren Zug (`RestaffMoves`, nur zusammen mit dem Tausch, also nicht beim reinen Lückenschließen). Er nimmt
  den Bereich an einem Tag, in der Hälfte der Versuche einen mit einem Abschnitt über der Höchstbesetzung, sonst einen
  beliebigen, und besetzt dessen Dienste dort neu: zuerst die Personen, die dort schon arbeiten, dann bis zu drei
  freie Personen des Bereichs, je Dienst die Schicht oder frei, die die Besetzung des Bereichs an Vortag, Tag und
  Folgetag am besten deckt (Lücken, Personen über der Höchstbesetzung, Dienste außerhalb jedes Fensters). Bei gleicher
  Besetzung entscheiden die Gewohnheiten der Person mit den Gewichten ihrer Regeln (`personShifts`, `personLengths`,
  `usualShifts`, `onRequest`), so dass eine Schicht oder Länge, die neu für die Person ist, vor allem dann kommt, wenn
  sie die Besetzung besser deckt. Jeder Dienst, der allein oder mit einem zweiten so bleiben kann, wie er war, ohne
  dass die Besetzung schlechter wird oder bei gleicher Besetzung die Gewohnheiten, bleibt so; ein Wechsel, der nur
  besser zu den Gewohnheiten passt, kann so mit dem Zug kommen. Jeder geänderte Dienst wird für sich gegen die harten
  Regeln geprüft (sie gelten je Person, und jeder Dienst gehört einer anderen Person); verletzt er eine, wird er in
  diesem Versuch nicht mehr gewählt und der Plan neu gemacht, in höchstens drei Runden. Von bis zu vier Plänen
  gleicher Besetzung wählt die volle Bewertung. Der Zug kommt nur, wenn er die Besetzung senkt, und ändert dann meist
  einen oder zwei Dienste: ein Dienst verlässt den Abschnitt über der Höchstbesetzung, und eine andere Person
  übernimmt den Teil, der sonst eine Lücke wäre, in einem Schritt. Monate ohne einen solchen Bereich (alle
  mitgelieferten Beispielmonate) planen genau wie 0.37.0. **Gemessen** (wie oben, „normal“; je Startwert Bedarfswert
  am Ende, Einzeldienste, 12-h-Dienste an Personen ohne 12 h in den letzten 4 Monaten, Dienste auf einer für die
  Person neuen Schicht; 0.38.0 wählte nach der Besetzung allein und prüfte die harten Regeln erst mit dem ganzen Zug):


  | Monat | Startwert 1 | Startwert 2 | Startwert 3 |
  |---|---|---|---|
  | `usage~dips~old`, 0.37.0 | 765, 163, 2, 98 | 855, 156, 1, 98 | 255, 162, 1, 93 |
  | `usage~dips~old`, 0.38.0 | 195, 179, 3, 90 | 195, 186, 2, 86 | 195, 157, 1, 79 |
  | `usage~dips~old`, mit Gewohnheiten | 195, 168, 1, 85 | 735, 160, 0, 88 | 195, 178, 0, 70 |
  | `usage~chain~old`, 0.37.0 | 480, 192, 1, 79 | 1170, 186, 0, 103 | 645, 200, 3, 83 |
  | `usage~chain~old`, 0.38.0 | 435, 274, 6, 98 | 375, 247, 2, 90 | 945, 246, 4, 93 |
  | `usage~chain~old`, mit Gewohnheiten | 315, 236, 3, 78 | 375, 225, 3, 82 | 360, 190, 6, 86 |
  | `usage~busy~dips~old` (+10 %), 0.37.0 | 2550, 207, 3, 146 | 2295, 193, 2, 130 | 3495, 204, 3, 127 |
  | `usage~busy~dips~old` (+10 %), 0.38.0 | 2715, 213, 4, 135 | 2295, 226, 2, 164 | 3255, 239, 7, 136 |
  | `usage~busy~dips~old` (+10 %), mit Gewohnheiten | 3795, 233, 2, 137 | 2175, 221, 5, 147 | 3855, 234, 3, 154 |
  | `usage~dips~cold~old`, 0.37.0 | 9300, 337, 18, 431 | 9555, 328, 15, 407 | 9870, 318, 14, 451 |
  | `usage~dips~cold~old`, 0.38.0 | 2445, 369, 20, 283 | 4365, 397, 24, 306 | 4395, 382, 23, 300 |
  | `usage~dips~cold~old`, mit Gewohnheiten | 5325, 339, 16, 237 | 2295, 310, 15, 210 | 2235, 321, 9, 222 |
  | `usage~long~nofix~old`, 0.38.0 | 495, 222, 5, 98 | 675, 216, 10, 96 | 570, 243, 7, 117 |
  | `usage~long~nofix~old`, mit Gewohnheiten | 585, 203, 3, 97 | 390, 220, 7, 81 | 1185, 233, 5, 121 |
  | `usage~long~nofix~cold~old`, 0.38.0 | 9075, 408, 26, 466 | 11520, 406, 29, 502 | 13935, 404, 21, 514 |
  | `usage~long~nofix~cold~old`, mit Gewohnheiten | 13935, 389, 25, 453 | 7875, 379, 18, 401 | 11340, 382, 26, 444 |

  `~long`: Fenster von 3 Stunden und mehr ohne Höchstbesetzung bekommen die Höchstbesetzung gleich dem Minimum,
  kürzere Minimum + 1. `~nofix`: der Monat ohne von Hand festgelegte Dienste. Mit festen Senken und vom Startplan mit
  Lücken sinkt die Überbesetzung mit dem Zug deutlich, mit festen Fenstern in Folge und mit mehr Bedarf mal mehr, mal
  weniger. Seit die Gewohnheiten mitwählen, gibt der Zug meist weniger 12-h-Dienste an Personen ohne 12 h und weniger
  neue Schichten als 0.38.0 (mit festen Senken und vom Startplan mit Lücken auf oder unter dem Stand von 0.37.0, mit
  festen Fenstern in Folge und mit mehr Bedarf noch etwas darüber) und weniger Einzeldienste; der Bedarfswert streut
  je Startwert stärker, ist über alle Läufe aber etwa gleich wie in 0.38.0. Die Suche dauert bei gleicher Zahl von
  Zügen etwa ein Sechstel kürzer als mit 0.38.0. Nach dem ersten Plan ohne Lücken findet der Zug fast nichts mehr: in
  mehr als 99 von 100 Versuchen gibt es mit den Personen des Bereichs an diesem Tag und bis zu drei freien keinen Plan
  mit besserer Besetzung. Auf dem Plan am Ende von `usage~long~nofix~old` erreicht auch keine Änderung eines oder
  zweier Dienste mit allen freien Personen des Bereichs eine bessere Besetzung, auch nicht am Vortag; die übrige
  Überbesetzung, auch mit zwei Personen zu viel, braucht dort mehr als zwei Änderungen auf einmal. **Züge im Log:** Am
  Ende jeder Planung schreibt das Backend je Art des Zugs (Änderung, Tausch, Zusammenlegen, Übergabe über zwei Tage, Bereich und Tag neu
  besetzt, ohne den Zug 0/0/0, und die einfache Änderung, die dieser Zug nach fünf erfolglosen Versuchen statt seiner
  gibt) drei Zahlen ins Log: ausgewählt, als Schritt genommen, davon mit niedrigerer Überbesetzung oder weniger Lücken
  (`Moves of 2027-01: all change 451515/3653/1278, ...`), einmal für die ganze Suche und einmal ab dem ersten Schritt,
  der ohne Lücke beginnt (mit dem Bedarfswert davor). Dazu zählt es die Versuche des Zugs: Bereich und Tag gewählt,
  davon mit einem Abschnitt über der Höchstbesetzung, niemand dort im Dienst, kein Plan mit besserer Besetzung, in
  drei Runden kein besserer Plan, der die harten Regeln hält. Am Ende steht die Schlussrunde: Runden, Versuche,
  übernommene Änderungen, wegen des Solls nicht übernommene und weitergegebene Dienste von den versuchten
  (`final pass rounds 11, tries 722251, improvements 72, refused for the target 15, transfers 187 of 31832`, mit
  `cut`, wenn sie abbrach) und danach die Zahl der Dienste, die Personen für ihr Soll bekamen
  (`duties given for the target 3`, ab 0.48.0). Nur
  Zählungen, keine Daten. Bei der Änderung fehlen die Züge auf dieselbe Schicht, die die Suche gar nicht bewertet.

- Die Bedarfsfenster eines Tages werden an allen Beginn- und Endzeiten der Schichten des Bereichs und an
  den Fenstergrenzen geteilt. In jedem Abschnitt ist die Besetzung konstant.
- Ein Fenster gehört zum Tag seines Beginns. Ein Fenster mit `to <= from` endet am Folgetag. Ein Fenster mit `nextDay`
  gehört zum Tag davor und liegt am Folgetag (siehe [Datenformat](datenformat.md#bedarf-am-folgetag)): Tagestyp,
  Feiertag, Datum und Monat sind die des Starttags. Das Fenster des Monatsletzten liegt am Ersten des Folgemonats und
  zählt zum alten Monat.
- Gültigkeit: Regeln mit `date` ersetzen für den Bereich an diesem Tag alle anderen. An Feiertagen ersetzen
  die `HOL`-Regeln eines Bereichs dessen Wochentagsregeln, wenn der Bereich `HOL`-Regeln hat, auch die mit
  `nextDay`: Der Morgen nach einem Feiertag braucht dann eigene `HOL`-Regeln mit `nextDay`.
- Überlappen sich zwei Fenster desselben Bereichs, werden die Mindestbesetzungen addiert.
- Ein Abschnitt ohne einen einzigen Dienst wird voll gezählt (Mindestbesetzung mal Minuten).
- Vormonatsdienste zählen zur Besetzung, z. B. die Nacht vom 31. auf den 1.

## Qualität

Jede Qualitätsregel hat eine Id, ein Gewicht (Standard in Klammern) und erscheint mit ihren Treffern in
der Erklärung je Person.

| Id | Regel | Wirkung | Standardgewicht |
|---|---|---|---|
| `targetHours` | Stunden treffen | Abweichung in Viertelstunden über der Toleranz, quadriert | 20 |
| `overMinimum` | Besetzung über dem Mindestbedarf | je Personenstunde zwischen Mindest- und Höchstbesetzung und (ab 0.59.0) außerhalb jedes Bedarfs | 8000 (bis 0.32.0: 2000) |
| `fairNights` | Fairness Nachtdienste | Abweichung der Lasten vom Mittelwert, siehe Fairness | 3 |
| `fairWeekends` | Fairness Wochenenden | siehe Fairness | 3 |
| `fairHolidays` | Fairness Feiertage | siehe Fairness | 3 |
| `fairUnpopular` | Fairness fair verteilte Dienste | siehe Fairness | 2 |
| `wishes` | Wünsche mit gleicher Quote | siehe Wünsche | 300 |
| `blockLength` | Blöcke von 2 bis 4 Diensten | je Tag zu kurz oder zu lang | 36000 (bis 0.30.0: 18000) |
| `isolatedDayOff` | Kein einzelner freier Tag zwischen Diensten | je Fall | 60000 (bis 0.30.0: 30000) |
| `forwardRotation` | Vorwärtsrotation | je Rückwärtswechsel | 500 |
| `dayNightSwitch` | Abstand zwischen Tag und Nacht: 2 freie Tage nach Nächten, 0 vor der ersten Nacht | je fehlendem freien Tag | 20000 (bis 0.30.0: 10000) |
| `dayNightSwitches` | Wechsel zwischen Tag und Nacht | je Wechsel | 60000 (bis 0.30.0: 30000) |
| `nightBlock` | Nachtblöcke von 2 bis 4 Nächten | je Nacht zu kurz oder zu lang | 12000 (bis 0.30.0: 6000) |
| `splitWeekend` | Ganze Wochenenden | je Wochenende mit nur einem Diensttag | 300 |
| `compRestUse` | Ersatzruhe abbauen | Bonus je geplantem Ersatzruhetag | 500 |
| `shiftVariety` | Abwechslung der Dienste | je Paar Dienste gleichen Bereichs und gleicher Kategorie, mit Vormonat | 5 |
| `areaVariety` | Abwechslung der Bereiche | je Paar Dienste im selben Bereich, mit Vormonat (nur bei mehreren Bereichen) | 1 |
| `shiftMix` | Gewohnte Verteilung | quadrierte Abweichung in Zehntel-Diensten je Kategorie und Bereich, siehe unten | 25 |
| `usualShifts` | Gewohnte Schichten | je Dienst auf einer seltenen Schicht, 1 bis 100 nach Seltenheit, siehe unten | 300 |
| `personShifts` | Ungewohnte Schicht | je Dienst auf einer Schicht, die die Person in den letzten Monaten der Historie nicht hatte, siehe unten | 30000 |
| `personLengths` | Ungewohnte Dienstlänge | je Dienst in einer Längenklasse, die die Person in den letzten Monaten der Historie nicht hatte (doppelt), oder mit weniger als 25 % ihrer Dienste darin (einfach), siehe unten | 50000 (bis 0.58: 100000, je Dienst gleich) |
| `areaPriority` | Vorrang im Bereich | je Dienststunde 0 (erste Gruppe) bis 100 (letzte Gruppe des Bereichs), siehe unten | 10 |
| `areaPriorityFirst` | Vorrang im Bereich, streng | je Dienstminute und je Gruppe vor der Person, siehe unten; Gewicht fest, nicht einstellbar | 20000 |
| `family` | Familienregel | je Dienst gegen die Regel | 800 |
| `onRequest` | Dienst, der nur von Hand geht, von Hand gesetzt | je solchem Dienst; Gewicht fest, nicht einstellbar | 1000 |

**Wichtigkeit.** Die Seite Regeln fasst sechzehn Qualitätsregeln zu Schwerpunkten der Planung zusammen. Die Wichtigkeit eines
Ziels setzt die Gewichte seiner Regeln auf ein Vielfaches ihres Standards, gerundet auf ganze Zahlen:

| Schwerpunkt | Regeln | weniger / normal / mehr | Gewichte |
|---|---|---|---|
| Dienstblöcke | `blockLength`, `isolatedDayOff` | 0,5 / 1 / 2 | 18000 / 36000 / 72000 und 30000 / 60000 / 120000 |
| Wechsel zwischen Tag und Nacht | `dayNightSwitch`, `dayNightSwitches`, `nightBlock` | 0,5 / 1 / 2 | 10000 / 20000 / 40000, 30000 / 60000 / 120000 und 6000 / 12000 / 24000 |
| Wünsche | `wishes` | 0,5 / 1 / 2 | 150 / 300 / 600 |
| Faire Verteilung | `fairNights`, `fairWeekends`, `fairHolidays`, `fairUnpopular` | 0,25 / 1 / 4 | 1 / 3 / 12, fair verteilte 1 / 2 / 8 |
| Stunden treffen | `targetHours` | 0,5 / 1 / 2 | 10 / 20 / 40 |
| Besetzung nahe am Mindestbedarf | `overMinimum` | 0,5 / 1 / 2 | 4000 / 8000 / 16000 |
| Gewohnte Schichten | `usualShifts` | 0,5 / 1 / 2 | 150 / 300 / 600 |
| Gewohnte Schichten je Person | `personShifts`, `personLengths` | 0,5 / 1 / 2 | 15000 / 30000 / 60000 und 25000 / 50000 / 100000 |
| Familienregeln | `family` | 0,5 / 1 / 2 | 400 / 800 / 1600 |

- `forwardRotation`, `splitWeekend`, `compRestUse`, `shiftVariety`, `areaVariety`, `shiftMix` und `areaPriority` gehören zu keinem
  Ziel: Sie haben keine Wichtigkeit, nur ihr Gewicht unter Erweitert. `onRequest` und `areaPriorityFirst` haben ein festes Gewicht.
- Was die Wichtigkeit sicher bewirkt: Sie verschiebt nur das Verhältnis der Qualitätsregeln untereinander. Regeln
  der Gruppe Regelverstoß und der Bedarf gehen wegen der strengen Reihenfolge der Gruppen immer vor; keine Wahl
  erlaubt einen Verstoß oder lässt eine Lücke offen.
- Es zählen nur die Verhältnisse: das Doppelte bei einem Ziel wirkt wie die Hälfte bei allen anderen
  Qualitätsregeln zugleich. Werden alle Gewichte mit derselben Zahl malgenommen, bleibt die Reihenfolge aller
  Pläne gleich.
- Gemessen ist die Wirkung bisher nur für die faire Verteilung (siehe Fairness): dort ist sie vom Rauschen
  zwischen zwei Läufen nicht zu unterscheiden. Für die anderen Ziele ist das 0,5- und 2-Fache nicht gemessen; was unten dazu
  steht, folgt aus den Formeln und ist eine Erwartung, keine Messung. Nachmessen lässt es sich mit
  `WeightFactorBenchmarkTest` im Backend (z. B. `-Dsolver.weightFactor=2 -Dsolver.weightFactor.ids=wishes`).
- Die Wahl einer Wichtigkeit überschreibt Gewichte, die unter Erweitert von Hand gesetzt wurden.

### Stunden treffen

- Soll = Wochenstunden / 5 × Anzahl der Tage Montag bis Freitag, die kein Feiertag sind und in der
  Beschäftigung liegen (anteilig bei Eintritt oder Austritt im Monat). Mit der Einstellung für den 24. und
  31. Dezember zählen auch diese beiden Tage nicht (siehe Freie Tage 24. und 31. Dezember).
- Abwesenheiten: Eine Abwesenheitsart mit `reducesTarget` ("senkt das Soll") senkt das Soll an solchen
  Werktagen um Wochenstunden / 5. Hat sie zusätzlich `chargesAccount` ("belastet das Stundenkonto", z. B.
  Zeitausgleich), werden diese Stunden vom Stundenkonto abgebucht. Urlaub: senkt das Soll, belastet das Konto
  nicht. Krankenstand: ebenso. Zeitausgleich: beides. Geplante Ersatzruhetage senken das Soll ebenfalls um
  Wochenstunden / 5.
- Gutschrift einer Abwesenheitsart (`credit`): `WEEKLY_HOURS` (Standard) wie oben. `PLANNED_DUTY`: angerechnet
  werden die Stunden des Dienstes, den die Abwesenheit ersetzt hat, an jedem Wochentag (auch Samstag, Sonntag,
  Feiertag), ohne Dienst 0, wie Zeitaufzeichnungen Krankenstand oder Urlaub an einem Diensttag gutschreiben. Den
  ersetzten Dienst schreibt Dispofold an die Abwesenheit (`replacedHours`), wenn sie in einen Monat mit Plan
  eingetragen wird. Ein Monat, der noch geplant wird, hat keinen Dienst, den eine Abwesenheit ersetzt: Ohne
  `replacedHours` gilt Wochenstunden / 5 an Werktagen, und die Personenseite nennt die Tage.
- Ausgleich des Stundenkontos (`accountBalancing`). Standard `PERIOD_END`, bis Ende des Kalenderhalbjahrs: Am Ende
  des Durchrechnungszeitraums soll das Konto bei 0 stehen, denn über den Zeitraum sind die vereinbarten Stunden
  geschuldet, bei Teilzeit die Stunden laut Vertrag (die Normalarbeitszeit der Teilzeitkraft). Ziel = Soll -
  Stundenkonto / verbleibende Monate des Halbjahrs einschließlich des geplanten (Jänner und Juli 6, April 3, Juni
  1: der ganze Rest). Im Jänner und im Juli beginnt das Konto bei 0: Plusstunden vom Halbjahresende werden
  außerhalb des Plans abgerechnet (zum Beispiel als Überstunden) und nie mitgenommen; ein Minus verfällt
  (`carryMinusRest` aus, Standard) oder kommt mit (`carryMinusRest` ein). Das Konto am Ende des vorigen Halbjahrs
  zeigt die Personenseite als „Abgerechnet Ende Vorhalbjahr“, auch unter den Kennzahlen der Fairness. Das Ziel
  bleibt zwischen 0 und Soll plus `maxOverTargetPercent` Prozent; was darüber hinaus ausgeglichen werden müsste,
  ist der Rest: ein Hinweis auf der Seite Prüfen und auf der Personenseite (Person, Rest, Obergrenze), kein
  Regelverstoß. Alternative `MONTHLY_SHARE`: Ziel = Soll - `accountCarryShare` × Stundenkonto (Standard 0,25; die
  Oberfläche fragt „Ausgleich Stundenkonto je Monat (%)“ und nimmt 25 %), das Konto läuft über das Halbjahr
  weiter. Mit gleitender Durchrechnung (`averagingPeriod` = `ROLLING`) gilt immer der feste Anteil. Plusstunden
  senken also das Ziel, Minusstunden erhöhen es. Das Stundenkonto am Monatsbeginn ist das Konto nach dem
  Vormonat aus der Historie, sonst der Wert der Person im Import (bis Ende des Halbjahrs im Jänner und Juli 0,
  siehe oben). Schon geschlossene Monate behalten ihren gespeicherten Kontostand.
- Stundenkonto nach dem Monat = vorher + geplant + Soll-Senkung - Soll - abgebuchte Stunden.
- Obergrenze (`maxMonthHours`, Gruppe Regelverstoß): Die angerechneten Stunden des Monats (Dienste, angerechnete
  Abwesenheiten und Ersatzruhe) dürfen das Ziel um höchstens `maxOverTargetPercent` Prozent des Ziels
  überschreiten (Standard 10 %, auf der Seite Regeln einstellbar, 0 erlaubt). Diese Obergrenze ist eine
  Planungsannahme (ein Betriebswert), keine Norm. Beim Ausgleich bis Ende des
  Halbjahrs liegt sie immer bei Soll plus diesem Anteil, auch wenn Plusstunden das Ziel senken: Angerechnete
  Abwesenheiten müssen darunter Platz haben; zum Ziel zieht die Regel „Stunden treffen“. Abwesenheiten zählen mit, senken
  also, was für Dienste bleibt. Abzug: Minuten darüber. Warum Regelverstoß: Ungedeckter Bedarf (Gruppe Bedarf) wiegt
  immer schwerer als das Ziel (Qualität); ohne Obergrenze füllt der Solver Lücken mit Teilzeitkräften bis
  zur gesetzlichen Wochengrenze auf. Die gesetzlichen Grenzen gelten weiter. Ein von Hand gesetzter oder fixer
  Dienst darf die Grenze überschreiten, erscheint dann aber als Regelverstoß; die Liste „Von Hand
  einsetzbar“ nennt niemanden, den der Dienst über die Grenze brächte. Regeln, die vor dieser Grenze gespeichert
  wurden, bekommen den Standard.
- **Toleranz** (`targetToleranceHours`, Standard 8, bis 0.29.0 Standard 0, 0 bis 40 Stunden, ab 0.29.0): So viele Stunden über oder unter
  dem Ziel zählen bei „Stunden treffen“ nicht; erst die Abweichung darüber zählt, in Viertelstunden quadriert.
  Beispiel mit 8: 12 h unter dem Ziel zählen wie 4 h, (16)² × 20. Gemessen („normal“, siehe
  [Raster der Gewichte](#raster-der-gewichte)): 8 Stunden geben weniger Einzeldienste (276 statt 306), aber mehr
  Stunden über dem Mindestbedarf (18,6 % statt 17,2 %), weil auch Stunden über dem Ziel nichts mehr kosten. Ab
  0.30.0 ist der Standard 8, zusammen mit der gewohnten Verteilung 25: Beide zusammen senken die Einzeldienste
  um ein Drittel und die Wechsel zwischen Tag und Nacht um 40 % (283 → 191 und 139 → 81, gemessen unter
  [Gewohnte Schichten](#gewohnte-schichten)). Gespeicherte Regeln mit dem alten Standard 0 bekommen einmal die 8; wer
  0 wieder will, setzt es auf der Seite Regeln. Die Obergrenze über dem Ziel (Regelverstoß) gilt bei jeder Toleranz.
  Innerhalb der Toleranz kostet jede Stunde gleich nichts, deshalb enden Personen auch knapp am Rand (auf den
  synthetischen Monaten liegen je Plan bis zu 15 Personen weniger als 1 Stunde davon entfernt). Wer mehr Abstand zum
  Soll will, stellt eine kleinere Toleranz ein; einen eigenen Abstand zum Rand gibt es nicht
  ([#34](https://github.com/mschabhuettl/dispofold/issues/34)).
- Verkleinertes Ziel: Braucht der Bedarf weniger Arbeit, als die Ziele aller Personen zusammen ergeben,
  wird das Ziel jeder Person um denselben Anteil verkleinert. Angerechnete Abwesenheitstage bleiben, der Rest
  des Ziels (die Arbeit) wird mit Bedarf / Summe der Arbeit malgenommen. Der Bedarf ist die Mindestbesetzung
  aller Abschnitte des Monats in Personenminuten, vor der Planung fest. Teilzeitkräfte bekommen so anteilig
  weniger. Warum: Überbesetzung gehört zur Gruppe Bedarf, die vollen Ziele sind dann nicht erreichbar,
  und die quadrierte Abweichung würde alle anderen Qualitätsregeln überdecken; der Solver würde nur noch
  ausgleichen, wer wie weit unter dem Ziel bleibt, statt Blöcke zu bilden. Braucht der Bedarf alle Arbeit oder
  mehr, ändert sich nichts. Wer seinen Anteil nicht arbeiten kann (Sperren, wenige erlaubte Schichten), wird
  nicht eigens berücksichtigt: Die quadrierte Abweichung verteilt den Rest gleichmäßig auf die anderen, und die
  Obergrenze bleibt beim echten Ziel. Personenansicht und Analyse zeigen beide Ziele.
- Der Abzug ist die Abweichung in Viertelstunden (vom verkleinerten Ziel), quadriert, damit sie sich auf viele Personen verteilt statt
  bei wenigen hängen zu bleiben. Beispiel: 4 h Abweichung sind 16 Viertelstunden, Abzug 256 mal Gewicht.
- **Beispiel:** Mia und Noah bleiben zusammen 8 h unter ihren Zielen. Mia allein 8 h darunter kostet 32² = 1024
  mal Gewicht, Mia und Noah je 4 h darunter nur 2 × 256 = 512. Die Regel verhindert also, dass eine Person weit
  daneben liegt, während andere ihr Ziel genau treffen.
- **Wichtigkeit („Stunden treffen“, Gewicht 10, 20 oder 40):** Nicht gemessen. Erwartbar: „mehr“ bringt die
  Stunden näher an das Ziel und nimmt dafür eher schlechtere Blöcke, unerfüllte Wünsche und Abweichungen von der
  gewohnten Verteilung in Kauf; „weniger“ umgekehrt. Die Obergrenze über dem Ziel und der Ausgleich des
  Stundenkontos, die beim Ziel auf der Seite Regeln stehen, sind Parameter und ändern sich mit der Wichtigkeit
  nicht.

### Freie Sonntage

- Jede Person hat im Kalendermonat mindestens `minFreeSundays` Sonntage ohne Dienst (Standardwert 2, einstellbar
  von 0 bis 5, 0 schaltet die Regel aus). Gruppe Regelverstoß: ein Abzug je Sonntag zu viel. Hat ein Monat weniger
  Sonntage als eingestellt (5 in einem Monat mit vier Sonntagen), bleiben alle Sonntage frei.
- Ein Sonntag ist frei, wenn kein Dienst ihn von 0 bis 24 Uhr berührt. Ein Nachtdienst von Samstag auf Sonntag
  nimmt den Sonntag also mit, auch wenn er am Morgen endet; so ist der Sonntag wirklich frei. Ein Nachtdienst
  ab Sonntagabend nimmt ihn ebenfalls.
- Abwesenheiten (Urlaub, Krankenstand usw.) und Tage außerhalb der Beschäftigung haben keinen Dienst und
  zählen damit als frei. Wer im Monat ein- oder austritt oder an den meisten Sonntagen abwesend ist, erfüllt
  die Regel so ohne Sonderfall.
- Von Hand gesetzte Dienste und Vorgaben dürfen die Regel verletzen; sie erscheint dann als Regelverstoß. Die
  Liste „Wer kann einspringen?“ nennt niemanden, dem der Dienst einen freien Sonntag zu wenig ließe.

### Gewohnte Verteilung

- Eine Person kann eine gewohnte Verteilung haben (`shiftMix` in den Stammdaten, z. B. aus der Historie
  exportiert): Anteile ihrer Dienste je Kategorie (Früh, Tag, Spät, Nacht) und je Bereich. Die Planung
  korrigiert sie in den Stammdaten oder entfernt sie.
- Je Kategorie und Bereich wird verglichen: geplante Dienste des Monats gegen Anteil mal alle geplanten
  Dienste der Person. Der Abzug ist die quadrierte Abweichung in Zehntel-Diensten, summiert. Beispiel: Eine
  Person mit 90 % Tag und 10 % Nacht hat 10 Dienste; 9 Tag und 1 Nacht kosten nichts, 5 und 5 kosten
  2 × 40² = 3200 mal Gewicht. Quadriert, damit kleine Abweichungen wenig und eine ganz andere Verteilung viel
  kosten. Gewicht 100 (bis 0.29.0 der Standard, seit 0.30.0 25), damit die Verteilung den Plan sichtbar prägt: Im Demomonat mit klaren Verteilungen für
  92 Personen (je 300 s) sinkt die Abweichung der Anteile von 0,59 auf 0,29; ein höheres Gewicht (200: 0,25)
  kostet deutlich mehr Abweichung vom Ziel (Abzug bei „Stunden treffen“ fast doppelt so hoch) und mehr Tage außerhalb
  der Blocklänge (476 statt 435). Bedarf und Überbesetzung (Gruppe Bedarf) gehen immer vor.
- Wechselwirkung: Wer eine Verteilung je Kategorie hat (Früh, Tag, Spät, Nacht), zählt nicht für die
  Abwechslung Dienste, solange die Verteilung besteht; sonst würde diese Regel die Verteilung wieder einebnen.
  Für die Fairness Nachtdienste (den Nachtausgleich) entscheidet die Nachtverteilung (siehe unten). Wer eine
  Verteilung je Bereich hat, zählt nicht für die Abwechslung der Bereiche. Wochenenden, Feiertage und
  fair verteilte Dienste bleiben gleichmäßig verteilt. Personen ohne Verteilung werden geplant wie bisher.
- **Nachtanteil über mehrere Monate** (`nightMixMonths`, Standard 3, ab 0.28.0, nur bei der Nachtverteilung „Wie
  bisher“; bei „Gleichmäßig“ zählt der Nachtanteil ohnehin nicht): Über diesen Monat und die Vormonate davor,
  soweit die Historie sie hat, macht eine Person höchstens ihren gewohnten Nachtanteil (ab 0.29.0 eine
  Obergrenze). Erlaubt sind diesen Monat: Anteil mal alle Dienste des Zeitraums minus die Nächte der Vormonate,
  mindestens 0, dazu die Toleranz `nightMixTolerance` (Standard 1 Nacht, 0 bis 10). Erst Nächte darüber zählen,
  quadriert in Zehntel-Diensten wie die übrigen Anteile. Weniger Nächte zählen nicht: Nächte, die in den
  Vormonaten fehlten, holt die Planung nicht nach, und ein Monat ganz ohne Nacht ist in Ordnung. Die Dienste der
  Vormonate schätzt die Planung aus ihren Stunden und der mittleren Dienstlänge dieses Monats. Die übrigen
  Kategorien teilen sich die übrigen Dienste im Verhältnis ihrer Anteile; die Bereiche bleiben je Monat.
  Beispiel: Ein Anteil von 30 % Nacht, 20 Dienste im Monat, in den zwei Vormonaten 12 Nächte: erlaubt sind
  0,3 × 60 − 12 + 1 = 7 Nächte, 0 bis 7 kosten nichts, 9 kosten 2² × 100 mal Gewicht. Die Nachtdienste deckt
  weiter der Bedarf; die Obergrenze hält sie bei denen, die sie gewohnt sind.
- **Fehlende Nächte nachholen** (`nightMixFloor`, Standard aus): Eingeschaltet zählen auch zu wenige Nächte, unter
  Anteil mal alle Dienste des Zeitraums minus die Nächte der Vormonate minus die Toleranz. Mit Toleranz 0 ist das
  die Regel von 0.28.0: Wer in den Vormonaten wenige Nächte hatte, bekommt jetzt mehr. Mit **1 Monat** gilt die
  Obergrenze nicht: jeder Monat für sich, nach oben und nach unten, genau wie bis 0.28.0. Ohne Historie gilt
  ebenfalls jeder Monat für sich. Die Nächte der Historie sind die gezählten Nachtdienste der Monate (nach der
  Nachtzeit), die Planung zählt Dienste der Kategorie Nacht.
- Die Personenansicht zeigt die geplante Verteilung neben der gewohnten.
- **Beispiel:** Olga macht seit Jahren fast nur Tagdienste (90 % Tag, 10 % Nacht). Die Regel verhindert, dass sie
  in einem Monat plötzlich zur Hälfte Nächte bekommt, nur weil das bei anderen Regeln etwas spart.
- **Wichtigkeit:** Die Regel gehört zu keinem Schwerpunkt, ihr Gewicht steht nur unter Erweitert. Der Standard ist
  ab 0.30.0 **25** (bis 0.29.0: 100): Mit 25 gibt es etwa halb so viele Einzeldienste, die Verteilung weicht etwas
  stärker ab (siehe [Raster der Gewichte](#raster-der-gewichte) und [Gewohnte Schichten](#gewohnte-schichten)).
  Gespeicherte Regeln mit dem alten Standard 100 bekommen einmal die 25, ein von Hand gesetztes Gewicht bleibt.

### Nachtverteilung

Eine Einstellung der Regeln, `nightDistribution`:

- `HABIT` (Standard, „Wie bisher: jede Person behält ihren gewohnten Nachtanteil“): Wer eine Verteilung je
  Kategorie hat (auch einen Nachtanteil oder keinen), ist nicht im Nachtausgleich; die Nächte folgen dem
  Nachtanteil der Verteilung. Ausnahme: wer nie Nacht macht (siehe unten). Regeln, die vor der Einstellung
  gespeichert wurden (ohne das Feld), gelten als `HABIT` und planen unverändert.
- `EVEN` („Gleichmäßig: Nachtdienste fair auf alle verteilen“): Nur der Nachtanteil der Verteilung zählt nicht.
  Die übrigen Anteile (Früh, Tag, Spät) werden auf zusammen 100 % hochgerechnet und gelten für die Dienste
  der Person, die nicht der Kategorie Nacht angehören: verglichen wird je Kategorie die Zahl der geplanten
  Dienste gegen Anteil mal Zahl dieser Dienste. Beispiel: 45 % Früh, 45 % Tag, 10 % Nacht wird 50 % Früh und
  50 % Tag; bei 8 Diensten außer Nächten kosten 4 Früh und 4 Tag nichts, gleich wie viele Nächte dazukommen.
  Die Verteilung je Bereich bleibt unverändert und zählt alle Dienste. Die Person ist im Nachtausgleich. Für die
  Abwechslung Dienste zählt sie weiter nicht, solange ohne den Nachtanteil Anteile übrig bleiben; eine
  Verteilung nur aus Nächten fällt ganz weg.
- In beiden Fällen ist nicht im Nachtausgleich (wird also auch für fehlende Nächte nicht bestraft), wer nie
  Nacht macht:
  - keine Nachtschicht in den eigenen Bereichen;
  - eine Sperre „nie“ für jeden Wochentag (Wochentag 0), die den ganzen Planungsmonat gilt, deckt jede
    Nachtschicht der eigenen Bereiche ab, als Kategorie Nacht oder Schicht für Schicht. Eine Sperre nur für
    einige Wochentage, nur für einen Teil des Monats oder nur für eine von mehreren Nachtschichten genügt
    nicht;
  - eine Familienregel „keine Nacht“ gilt an allen Wochentagen 1 bis 7 (eine Regel ohne Wochentage wirkt wie die
    Regel `family` selbst an keinem Tag).
  „Nie Nacht“ geht vor der gewohnten Verteilung: Für eine solche Person zählt in beiden Fällen der Nachtanteil
  ihrer Verteilung nicht, genau wie bei `EVEN`. Die übrigen Anteile werden auf zusammen 100 % hochgerechnet und
  gelten für die Dienste außer Nächten, auch für die Abwechslung Dienste. Beispiel: 90 % Tag und 10 % Nacht wird
  100 % Tag. Wer im Nachtausgleich ist oder bei `HABIT` wegen seiner Verteilung nicht, bleibt unverändert.
- Demomonat mit klaren Verteilungen für 92 von 150 Personen, je 300 s: `HABIT` vergleicht 41 Personen (Nächte je
  Person 0 bis 9, Mittel 1,1), `EVEN` 120 (0 bis 12, Mittel 2,3); der Abzug der Verteilung sinkt von rund
  8,1 auf 3,5 Millionen, einzelne freie Tage 112 und 111, Bedarf in beiden Fällen gedeckt.
- Die Personenansicht zeigt bei den Nächten „folgt gewohnter Verteilung (10 % Nacht)“, „im Nachtausgleich:
  Belastung x, Mittel y“ (die Last der Fairness Nachtdienste, siehe unten, als Nächte je 30 verfügbare Tage)
  oder „nicht im Nachtausgleich (nie Nacht)“. Hat eine Person, die nie Nacht macht, einen Nachtanteil, sagen
  die Kachel der Nächte und der Hinweis bei der Verteilung, dass dieser Anteil nicht zählt. Die Seite Fairness
  markiert, wer nicht verglichen wird, und warum, ebenso den nicht gezählten Nachtanteil. Für Ansichtsrollen bleibt beides leer, weil es die Verteilung, Sperren oder Familienregeln verraten
  würde.

### Fairness

- Gezählt werden je Person Nachtdienste, gearbeitete Wochenenden, Dienste an Feiertagen und fair verteilte
  Dienste (Schicht mit `unpopular`), jeweils zusammen mit den Summen der letzten `historyMonths` Monate
  (Standard 3) aus der Historie.
- Verglichen wird die Last: Dienste je 30 verfügbare Tage einer 40-Stunden-Kraft, in Tausendsteln. Verfügbar
  sind die Tage in der Beschäftigung ohne Abwesenheit, dazu je Historienmonat rund 30 Tage. Wer im Monat
  eintritt oder lange abwesend war, bekommt dadurch nicht alle Nachtdienste; Teilzeit trägt anteilig weniger.
- Verglichen werden alle, die solche Dienste machen können (z. B. Nachtdienste nur Personen im Nachtausgleich,
  siehe Nachtverteilung). Der Abzug ist die Wurzel aus der Summe der quadrierten Abweichungen vom Mittelwert:
  0, wenn alle gleich belastet sind. Die Erklärung je Person zeigt die Abweichung vom Mittelwert und nur bei
  Personen über dem Mittelwert einen Treffer.
- **Beispiel `fairNights`:** Paul und Rita, beide Vollzeit und im Nachtausgleich: Paul hatte in den letzten drei
  Monaten zwölf Nächte, Rita vier. Neue Nächte gehen eher an Rita als an Paul.
- **Beispiel `fairWeekends`:** Sven hat in den letzten drei Monaten an acht Wochenenden gearbeitet, Tina an drei.
  Das nächste Wochenende im Dienst bekommt eher Tina.
- **Beispiel `fairHolidays`:** Uwe hatte im Vormonat Dienst an einem Feiertag, Vera nicht. Am nächsten Feiertag
  ist eher Vera dran.
- **Beispiel `fairUnpopular`:** Die Schicht Kurz 18-22 hat im Katalog „Fair verteilen“ angekreuzt. Sie geht nicht immer
  an dieselben, sondern verteilt sich auf alle, die sie machen können.
- Die Beispiele zeigen, was die Regeln vergleichen und bevorzugen. Wie wenig das den fertigen Plan bewegt, steht
  im nächsten Punkt.
- Wirkung der Wichtigkeit „Faire Verteilung“ (im Demomonat mit klaren Verteilungen, je 300 s; keine Schicht ist
  dort „Fair verteilen“ angekreuzt, es zählen also Nächte, Wochenenden und Feiertage): Das 0,25-, 1- oder 4-Fache
  (Gewichte 1, 3 oder 12, fair verteilte 1, 2 oder 8) ist vom Rauschen zwischen zwei Läufen nicht zu
  unterscheiden, und keine Richtung gilt für alle drei Regeln. Bei allen drei Faktoren (das 1-Fache in zwei
  Läufen) lag die Wurzel (siehe oben) für Nächte zwischen 6850 und 7270, für Wochenenden zwischen 9170 und 9960
  und für Feiertage zwischen 4780 und 5020. Die Gründe:
  - Die Fairness-Regeln sind zusammen rund 0,4 % der Abzüge der Planqualität. Den Rest tragen gewohnte Verteilung
    (48 %), Stunden treffen (24 %), Blocklänge (16 %), einzelne freie Tage (7 %) und Wünsche (6 %).
  - Der Abzug ist eine Wurzel über alle Verglichenen. Wandert ein Dienst von einer Person über dem Mittel zu
    einer darunter, sinkt sie typisch nur um rund 15 bis 60 Punkte (mal Gewicht: 40 bis 185). Ein solcher Tausch zweier
    Personen am selben Tag kostet dagegen vor allem bei „Stunden treffen“ und Verteilung im Median 80 000 bis 110 000.
    Er lohnt sich im Median erst beim rund 700- bis 1700-Fachen des Gewichts; zwischen 0,25 und 4 lohnen sich
    praktisch dieselben Tausche.
  - Die Historie (3 Monate) trägt 80 bis 93 % der Last. Sie macht den Ausgleich nicht unmöglich: Ein Monat, der
    nur auf Fairness achtet und sonst nichts beachtet, senkte den Abzug höchstens um rund 20 bis 40 %; der fertige
    Plan liegt aber meist etwas über dem Abzug der Historie allein.
  - Der Solver ist nach 300 s nicht am Ende (die Abzüge der Planqualität sinken auch in der letzten Minute um rund
    6 %) und verbessert vor allem die großen Posten. Die Fairness schwankt dabei ohne Richtung, von einem
    Zwischenstand zum nächsten meist um bis zu 10 %, einmal um 20 %.
  - Die Fairness wirkt deshalb wie ein Ausgleich unter sonst gleichwertigen Plänen. Proben mit 120 s (je ein Lauf,
    verglichen mit den Läufen oben nach 120 s): Ohne sie (Gewicht 0) lag keine der drei Regeln außerhalb des
    Rauschens; das 100-Fache brachte bei Nächten rund 12 % und bei Wochenenden rund 9 % mehr Ausgleich, Feiertage
    im Rauschen. Der Bereich 0,25 bis 4 ist also viel zu klein, um die Fairness spürbar zu verschieben; die
    Gewichte bleiben, wie sie sind. Nachrechnen: `FairnessAnalysisTest` im Backend.
- Nachtdienst: ein Dienst, der mindestens `nightMinHours` (2 h) im Nachtfenster `nightStart` bis `nightEnd`
  (22:00 bis 06:00) liegt.
- Wochenende gearbeitet: ein Dienst beginnt am Samstag oder Sonntag.
- Feiertagsdienst: ein Dienst beginnt an einem Feiertag.

### Wünsche

- Je Person zählen höchstens `maxWishesPerPerson` Wünsche des Monats (Standard 6), die ersten nach Datum.
- Arten: frei, Dienst, bestimmte Schicht, bestimmte Schicht nicht.
- Ziel ist eine gleiche Erfüllungsquote je Person, nicht die Reihenfolge der Eingabe. Der Abzug ist
  100 × (U² - V²) / W: U die nicht erfüllten Wünsche mit den Vormonaten, V die nicht erfüllten der Vormonate
  allein, W alle Wünsche mit den Vormonaten. Ein weiterer unerfüllter Wunsch kostet bei der Person am meisten,
  deren Quote schon am schlechtesten ist.
- **Beispiel:** Sara und Tom wünschen beide den 24. frei, aber nur eine Person kann frei bekommen. Beide hatten
  in den Vormonaten zehn Wünsche; Sara bekam alle erfüllt, Tom drei nicht. Toms Wunsch geht vor: Bei ihm kostet
  der unerfüllte Wunsch 100 × (16 - 9) / 11 = 63, bei Sara 100 × 1 / 11 = 9 (mal Gewicht). Ein Wunsch, der
  einen Regelverstoß oder eine Lücke bedeuten würde, bleibt bei jedem Gewicht unerfüllt.
- **Wichtigkeit („Wünsche“, Gewicht 150, 300 oder 600):** Das 0,5- und 2-Fache ist nicht gemessen. Erwartbar
  erfüllt „mehr“ mehr Wünsche und nimmt dafür eher einzelne freie Tage, Blöcke außerhalb der Blocklänge und
  Abweichungen vom Ziel in Kauf. Dass Wünsche und Blöcke gegeneinander stehen, legt 0.6.0 nahe: Mit viel
  höheren Blockgewichten (und zugleich dem verkleinerten Ziel) stiegen die unerfüllten Wünsche von 24 auf 38.

### Blöcke, Rotation, Wochenenden

- Blöcke: aufeinanderfolgende Tage mit Dienst. Kürzer als `minBlock` (2) oder länger als `maxBlock` (4)
  kostet je Tag Unterschied. Ein Block, der am Monatsende endet, gilt nicht als zu kurz, weil er im
  Folgemonat weitergehen kann. Ersatzruhe zählt als freier Tag.
- Einzelner freier Tag: genau ein freier Tag zwischen zwei Diensten. Ein einzelner Abwesenheits- oder
  Ersatzruhetag zwischen zwei Diensten zählt nicht, weil die Planung ihn nicht verschieben kann.
- **Beispiel `blockLength`:** Wim hätte Dienst am Montag, Mittwoch und Freitag, mit je einem freien Tag dazwischen:
  drei Einzeldienste, je ein Tag zu kurz (dazu zwei einzelne freie Tage). Ein Block von sechs Tagen wäre zwei
  Tage zu lang. Beides vermeidet die Regel, sie bevorzugt etwa drei Tage Dienst und dann mehrere freie.
- **Beispiel `isolatedDayOff`:** Xenia hätte Dienst am Montag und Dienstag, frei am Mittwoch, Dienst am Donnerstag
  und Freitag. Der einzelne freie Mittwoch erholt wenig; die Regel zieht die freien Tage zusammen.
- Gewichte: Einzelner freier Tag 60000 je Fall, Blocklänge 36000 je Tag (ab 0.31.0; ab 0.28.0 30000 und 18000,
  siehe [Gewohnte Schichten je Person](#gewohnte-schichten-je-person); ab 0.6.0 10000 und 6000). Ab 0.6.0: Mit dem verkleinerten
  Ziel prägen sie den Plan sichtbar. Im Demomonat (je 300 s) gibt es mit ihnen statt mit den alten Standards
  (600 und 400) 48 statt 211 einzelne freie Tage und 293 statt 592 Tage außerhalb der Blocklänge (2 bis 4); der
  Preis: 42 statt 26 unerfüllte Wünsche. Mit deutlich weniger Bedarf als Arbeit (Bedarf mal 0,6) sind es 12 statt
  91 einzelne freie Tage. Wer die Gewichte auf der Seite Regeln einmal gespeichert hat, behält die gespeicherten
  Werte; dort lassen sie sich auf die neuen Standards setzen. Die Analyse zeigt beide Zahlen (`singleDaysOff`, `blockDays`).
- **Wichtigkeit („Dienstblöcke“, Gewichte 18000, 36000 oder 72000 je Tag und 30000, 60000 oder 120000 je
  einzelnem freien Tag):** Gemessen ist für 0.6.0 nur der Sprung von den alten Standards (600 und 400, also das 10- und
  25-Fache) auf die heutigen, mit den Zahlen oben. Das 0,5- und 2-Fache
  ist nicht gemessen. Erwartbar wirkt es in dieselbe Richtung, aber schwächer: „mehr“ gibt weniger Einzeldienste
  und einzelne freie Tage und kostet eher Wünsche und Stunden nahe am Ziel, „weniger“ umgekehrt.
- **Abstand zwischen Tag und Nacht** (`dayNightSwitch`, ab 0.28.0): Zwei Dienste einer Person, die aufeinander
  folgen (freie Tage dazwischen übersprungen), der eine eine Nacht (Kategorie Nacht), der andere nicht. Nach der
  letzten Nacht eines Blocks sollen `nightRestDays` (Standard 2) freie Tage vor einem Dienst am Tag liegen, nach
  Tagdiensten vor der ersten Nacht `dayToNightDays` (Standard 0, denn Tag auf Nacht ist Vorwärtsrotation). Abzug
  je fehlendem Tag, Gewicht 20000 (bis 0.30.0 10000). Abwesenheiten und Ersatzruhe zählen als freie Tage, Dienste des Vormonats
  zählen mit. Beide Zahlen gehen von 0 bis 4; 0 schaltet die Richtung aus.
- **Wechsel zwischen Tag und Nacht** (`dayNightSwitches`): ein Abzug (Gewicht 60 000, bis 0.30 30 000, bis 0.28 3000) für jeden
  solchen Wechsel, auch über freie Tage hinweg, damit nicht nur der Abstand stimmt, sondern auch weniger gewechselt
  wird. Gewicht 0 schaltet ihn aus. Schon bei 30 000 kostet eine einzelne Nacht zwei Wechsel, mehr als eine Person mit
  kleinem Nachtanteil (etwa 10 %) an Abweichung von ihrer gewohnten Verteilung spart: Sie bekommt dann eher keine
  Nacht. **Gemessen** am großen synthetischen Monat (150 Personen, klare Verteilungen für zwei Drittel,
  Höchstbesetzung Minimum + 1, „normal“), gegen die Regeln von 0.28.0: Wechsel 217 → 124, Personen mit Tag und
  Nacht 78 → 72, Einzeldienste 309 → 306, einzelne Nächte 112 → 94 (mit der Obergrenze für den Nachtanteil). Das
  Raster dazu steht unter [Raster der Gewichte](#raster-der-gewichte).
- **Nachtblöcke** (`nightBlock`): aufeinanderfolgende Nächte, gewünscht `nightBlockMin` (2) bis `nightBlockMax`
  (4). Abzug je Nacht zu wenig oder zu viel, Gewicht 12000 (bis 0.30.0 6000); ein Block, der am Monatsende endet, ist nicht zu kurz.
  Kürzester Block 0 oder 1 schaltet die Untergrenze aus. Die Regel „Dienstblöcke“ zählt alle Dienste gleich; erst
  diese Regel sieht, dass Tag, Tag, Nacht nur eine einzelne Nacht ist.
- **Beispiel `dayNightSwitch`:** Anna hat Nacht am Montag und Dienstag, frei am Mittwoch und Tagdienst am
  Donnerstag: ein freier Tag nach den Nächten statt zwei, Abzug 1 × 20000, dazu 60 000 für den Wechsel. Mit Tagdienst
  erst am Freitag fällt nur der Wechsel an.
- Vorwärtsrotation: die Reihenfolge Früh, Tag, Spät, Nacht. Ein Wechsel von einem Tag auf den nächsten in
  eine frühere Kategorie kostet. Nacht auf Früh ohne genug Ruhe ist ohnehin als Regelverstoß verboten.
- Kategorie einer Schicht: aus dem Schichtkatalog; fehlt sie, gilt Nacht (siehe oben), Früh (Beginn vor
  7:00), Tag (Ende bis 19:00), sonst Spät.
- **Beispiel `forwardRotation`:** Yvonne hat Spät 12-20 und am nächsten Tag Tag 08-16. Die Ruhezeit von 12 h ist
  eingehalten, der Wechsel geht aber rückwärts (Spät auf Tag) und kostet. Tag 08-16 und danach Spät 12-20 kostet
  nichts.
- **Wichtigkeit:** Die Regel gehört zu keinem Schwerpunkt, ihr Gewicht (500) steht nur unter Erweitert. Nicht
  gemessen; erwartbar gibt ein höheres Gewicht weniger Rückwärtswechsel, auf Kosten von Blöcken, Wünschen und
  Stunden.
- Ganze Wochenenden: Samstag und Sonntag desselben Wochenendes, von denen nur einer einen Dienst hat (ein
  Wochenende über den Monatsbeginn zählt mit dem Samstag aus dem Vormonat). Ist einer der beiden Tage ein Abwesenheitstag, zählt das Wochenende nicht. Die faire Verteilung der
  gearbeiteten Wochenenden steckt in `fairWeekends`.
- **Beispiel `splitWeekend`:** Zoe hätte am Samstag Dienst und am Sonntag frei. Die Regel bevorzugt ein ganz
  freies oder ein ganz gearbeitetes Wochenende: Mit nur einem freien Tag ist das Wochenende kaum Erholung.
- **Wichtigkeit:** Die Regel gehört zu keinem Schwerpunkt, ihr Gewicht (300) steht nur unter Erweitert. Nicht
  gemessen; erwartbar gibt ein höheres Gewicht mehr ganze Wochenenden, auf Kosten von Blöcken, Wünschen und
  Stunden. Die freien Sonntage (Regelverstoß) gelten bei jedem Gewicht.

### Raster der Gewichte

Gemessen für 0.29.0 am großen synthetischen Monat (150 Personen, Jänner 2027, Startwert 1) mit klaren gewohnten
Verteilungen für zwei Drittel der Personen und einer Höchstbesetzung von Minimum + 1 auf jeder Bedarfsregel, wie
sie der Bedarf aus der Historie hat. Alle Läufe mit **Besetzung über dem Mindestbedarf** 2000, Gründlichkeit
„schnell“ (250 000 Züge). Die Spalten: Gewichte von `dayNightSwitches`, `nightBlock` und `shiftMix`, die Toleranz
beim Ziel, dann die Kennzahlen des Plans. Ein Lauf schwankt mit einem anderen Startwert etwa um 10 %.

| Wechsel | Nachtblöcke | Verteilung | Toleranz | Einzeldienste | einzelne freie Tage | Wechsel | Personen mit Tag und Nacht | einzelne Nächte | über Minimum |
|---|---|---|---|---|---|---|---|---|---|
| 3 000 | 6 000 | 100 | 0 h | 320 | 122 | 303 | 98 | 133 | 21,4 % |
| 3 000 | 6 000 | 100 | 8 h | 314 | 135 | 300 | 101 | 132 | 22,9 % |
| 3 000 | 6 000 | 25 | 0 h | 161 | 42 | 295 | 102 | 90 | 21,4 % |
| 3 000 | 6 000 | 25 | 8 h | 114 | 33 | 262 | 98 | 81 | 21,3 % |
| 3 000 | 18 000 | 100 | 0 h | 283 | 122 | 290 | 96 | 109 | 22,0 % |
| 3 000 | 18 000 | 100 | 8 h | 293 | 120 | 280 | 98 | 109 | 22,8 % |
| 3 000 | 18 000 | 25 | 0 h | 152 | 45 | 264 | 98 | 55 | 21,1 % |
| 3 000 | 18 000 | 25 | 8 h | 132 | 38 | 248 | 94 | 52 | 21,7 % |
| 10 000 | 6 000 | 100 | 0 h | 320 | 145 | 259 | 98 | 130 | 21,8 % |
| 10 000 | 6 000 | 100 | 8 h | 337 | 121 | 279 | 97 | 141 | 22,4 % |
| 10 000 | 6 000 | 25 | 0 h | 143 | 18 | 228 | 100 | 71 | 21,0 % |
| 10 000 | 6 000 | 25 | 8 h | 148 | 34 | 228 | 98 | 87 | 22,0 % |
| 10 000 | 18 000 | 100 | 0 h | 254 | 112 | 231 | 93 | 81 | 21,8 % |
| 10 000 | 18 000 | 100 | 8 h | 280 | 133 | 229 | 89 | 82 | 23,2 % |
| 10 000 | 18 000 | 25 | 0 h | 152 | 36 | 215 | 93 | 37 | 20,6 % |
| 10 000 | 18 000 | 25 | 8 h | 117 | 34 | 195 | 92 | 41 | 22,1 % |
| 30 000 | 6 000 | 100 | 0 h | 305 | 168 | 171 | 89 | 104 | 22,2 % |
| 30 000 | 6 000 | 100 | 8 h | 310 | 154 | 182 | 82 | 116 | 23,9 % |
| 30 000 | 6 000 | 25 | 0 h | 190 | 60 | 136 | 80 | 56 | 22,0 % |
| 30 000 | 6 000 | 25 | 8 h | 189 | 43 | 126 | 76 | 53 | 22,2 % |
| 30 000 | 18 000 | 100 | 0 h | 332 | 155 | 170 | 84 | 72 | 21,7 % |
| 30 000 | 18 000 | 100 | 8 h | 336 | 149 | 196 | 86 | 85 | 23,0 % |
| 30 000 | 18 000 | 25 | 0 h | 187 | 58 | 159 | 82 | 40 | 22,1 % |
| 30 000 | 18 000 | 25 | 8 h | 155 | 64 | 139 | 83 | 32 | 22,6 % |

Bestätigt mit „normal“ (1 000 000 Züge), gegen die Regeln von 0.28.0:

| Einstellung | Einzeldienste | einzelne freie Tage | Wechsel | Personen mit Tag und Nacht | einzelne Nächte | Abweichung der Verteilung | über Minimum |
|---|---|---|---|---|---|---|---|
| Regeln von 0.28.0 | 309 | 135 | 217 | 78 | 112 | 0,28 | 17,7 % |
| Wechsel 30 000, Verteilung 100, Toleranz 0 | 306 | 117 | 124 | 72 | 94 | 0,38 | 17,2 % |
| Wechsel 30 000, Verteilung 100, Toleranz 8 | 276 | 134 | 117 | 68 | 73 | 0,35 | 18,6 % |
| Wechsel 30 000, Verteilung 25, Toleranz 8 | 137 | 54 | 96 | 67 | 34 | 0,45 | 17,8 % |

- Gewählt war für 0.29.0 die zweite Zeile (seit 0.30.0 gelten Verteilung 25 und Toleranz 8, die vierte): Wechsel und Personen mit Tag und Nacht sinken deutlich, Einzeldienste nicht mehr
  als mit 0.28.0, und die Stunden über dem Minimum steigen nicht. Die Abweichung der Verteilung ist die mittlere
  Abweichung der Anteile je Kategorie in diesem Monat (0: genau die gewohnte); sie steigt, weil Personen mit
  kleinem Nachtanteil keine einzelne Nacht mehr bekommen und der Nachtanteil über drei Monate gilt.
- Die gewohnte Verteilung mit Gewicht 25 halbiert die Einzeldienste, weicht aber deutlich stärker von den
  gewohnten Anteilen ab. Wer Blöcke wichtiger findet als die gewohnte Verteilung, setzt sie unter Erweitert
  niedriger.
- Die Toleranz von 8 Stunden spart Einzeldienste, plant aber mehr Stunden über dem Minimum.

Je Gründlichkeit, dieselben Daten, Regeln von 0.28.0 gegen die von 0.29.0 (je zwei Läufe gleichzeitig auf einem
Rechner, daher die Dauer):

| Gründlichkeit | Regeln | Einzeldienste | einzelne freie Tage | Wechsel | Personen mit Tag und Nacht | einzelne Nächte | Abweichung der Verteilung | über Minimum | Dauer |
|---|---|---|---|---|---|---|---|---|---|
| schnell | 0.28.0 | 346 | 186 | 278 | 89 | 138 | 0,30 | 23,6 % | 160 s |
| schnell | 0.29.0 | 305 | 168 | 171 | 89 | 104 | 0,38 | 22,2 % | 191 s |
| normal | 0.28.0 | 309 | 135 | 217 | 78 | 112 | 0,28 | 17,7 % | 559 s |
| normal | 0.29.0 | 306 | 117 | 124 | 72 | 94 | 0,38 | 17,2 % | 536 s |
| gründlich | 0.28.0 | 260 | 86 | 184 | 70 | 103 | 0,23 | 14,6 % | 2188 s |
| gründlich | 0.29.0 | 253 | 83 | 107 | 68 | 62 | 0,32 | 14,5 % | 2509 s |

Lücken und Regelverstöße: in allen Läufen 0. Zwei Läufe mit demselben Startwert geben denselben Plan. Die Stunden
über dem Minimum sinken mit der Gründlichkeit, nicht mit den Regeln: Der Plan besteht zu drei Vierteln aus Diensten
unter 10 Stunden (bei „normal“ 1256 von 1595), die die Abschnitte des Bedarfs ungenau füllen. Weder ein höheres
Gewicht für **Besetzung über dem Mindestbedarf** noch ein Abzug je Dienst noch ein Startplan, der längere Dienste
bevorzugt, hat daran auf dem synthetischen Monat etwas geändert.

### Gewohnte Schichten

- **Anteil einer Schicht** (`usage` der Schicht, siehe [Datenformat](datenformat.md)): Anteil der Schicht an den
  Diensten ihres Bereichs in den Monaten der Historie, von 0 bis 1. Die Import-Erweiterung schreibt ihn aus den
  Diensten der Historie; eine Schicht ohne Anteil (etwa in einem Datensatz von Hand) gilt als gewohnt.
- **Regel** `usualShifts` (ab 0.30.0, Gewicht 300): Ein Dienst des Monats auf einer Schicht mit weniger als
  `usualShiftPercent` (Standard 5 %, 0 bis 50, 0 schaltet sie aus) der Dienste ihres Bereichs ist selten. Abzug je
  solchem Dienst: der fehlende Teil dieses Anteils, von 1 bis 100. Beispiel mit 5 %: eine Schicht ohne Dienst in der
  Historie kostet 100 × 300, eine mit 2,5 % 50 × 300, eine mit 5 % oder mehr nichts. Von Hand bleibt jede Schicht
  möglich; ein von Hand gesetzter Dienst auf einer seltenen Schicht erscheint nur als Treffer der Regel.
- **Fast nie gearbeitet** (ab 0.59.0, fest): Eine Schicht mit weniger als 1 % der Dienste ihres Bereichs in der
  Historie plant der Solver an einem Tag für niemanden mehr von selbst, wie eine Sperre „nur von Hand“ für alle
  Personen, wenn jeder Abschnitt mit Mindestbedarf, den sie an dem Tag berührt, auch von einer nicht seltenen Schicht
  ihres Bereichs gedeckt werden kann (Beginn an dem Tag, am Vor- oder am Folgetag, aber im Monat: am Monatsersten
  und am Monatsletzten zählt eine Schicht des Nachbarmonats nicht, die der Plan nicht setzen kann). Deckt nur sie
  einen Teil eines Mindestbedarfs, etwa eine Schicht, die die Quelle neu eingeführt hat, bleibt sie wählbar, damit
  keine Lücke bleibt;
  dann kostet sie wie bisher bei `usualShifts`. Von Hand bleibt sie immer möglich; wo sie nur von Hand geht, erscheint
  sie dann als Treffer von `onRequest`, und der Plan kennzeichnet den Dienst für Bearbeiter als „nur von Hand“ (wo
  die Ausnahme sie wählbar lässt, gibt es weder Treffer noch Kennzeichen). So bleiben
  Schichten, die es nur für Ausnahmen gab, Ausnahmen, auch wenn sie einen Tausch mit gewohnten Diensten billiger
  machten. Eine Schicht ohne Anteil zählt nicht dazu.
- **Startplan:** Der Startplan der Suche zählt eine seltene Schicht so, als deckte sie entsprechend weniger offenen
  Bedarf (eine Schicht ohne Dienst wie eine, die nichts deckt). Er nimmt also die gewohnten Schichten, wo sie etwa so
  gut passen. Ohne Anteile ändert sich am Startplan nichts.
- **Zusammenlegen** (ab 0.30.0, ein Zug der Suche, immer an): Ein Dienst wird in einem Schritt auf eine längere
  Schicht seines Bereichs gelegt, die ihn ganz enthält, und ein anderer Dienst desselben Bereichs am selben Tag, den
  die längere Schicht ebenfalls enthält, fällt weg. Aus zwei kurzen Diensten wird so ein langer. Mit einzelnen
  Änderungen geht das nicht: Erst verlängern überbesetzt, erst streichen lässt eine Lücke. Gibt es keinen solchen
  zweiten Dienst, verlängert der Zug nur. Er kommt auf 0,2 Züge je Änderung und je Tausch.
- **Gemessen** am großen synthetischen Monat mit Anteilen (Profil `usage` des Generators: dieselben 150 Personen und
  Varianten wie der große Monat, der Bedarf aus Schichten von 10 und 12 Stunden, die in drei Monaten Historie die
  meisten Dienste tragen; die übrigen Varianten haben zusammen 8 % auf etwa der Hälfte von ihnen; 258 Schichten, davon
  113 mit Diensten), mit klaren gewohnten Verteilungen für zwei Drittel der Personen und einer Höchstbesetzung von
  Minimum + 1, Startwert 1, „normal“:

  | Lauf | über Minimum | Dienste unter 10 h | auf seltenen Schichten | verschiedene Schichten | Einzeldienste | einzelne freie Tage | Wechsel | einzelne Nächte |
  |---|---|---|---|---|---|---|---|---|
  | Regeln von 0.29.0 | +17,3 % | 1210 von 1583 | 1395 | 188 | 283 | 101 | 139 | 72 |
  | Verteilung 25, Toleranz 8, Regel mit Gewicht 100 | +16,9 % | 1175 von 1572 | 1352 | 191 | 191 | 46 | 81 | 46 |
  | dazu der Startplan | +9,9 % | 367 von 1280 | 474 | 182 | 179 | 33 | 74 | 44 |
  | dazu das Zusammenlegen | +7,2 % | 219 von 1204 | 331 | 121 | 215 | 34 | 79 | 45 |
  | ebenso, Gewicht 300 | +5,6 % | 144 von 1176 | 234 | 106 | 187 | 23 | 81 | 37 |
  | ebenso, Gewicht 1000 | +6,0 % | 35 von 1157 | 83 | 59 | 280 | 45 | 96 | 62 |
  | Gewicht 300, Zusammenlegen 0,5 statt 0,2 | +5,9 % | 137 von 1177 | 225 | 102 | 194 | 22 | 63 | 40 |
  | Startplan ohne die Regel (Gewicht 0) | +10,2 % | 411 von 1290 | 543 | 183 | 194 | 36 | 93 | 52 |
  | nur das Zusammenlegen, ohne Startplan | +10,3 % | 657 von 1340 | 833 | 159 | 189 | 36 | 75 | 39 |
  | Regel mit Gewicht 100 000, ohne Startplan und Zusammenlegen | +18,3 % | 1146 von 1579 | 1304 | 171 | 678 | 369 | 347 | 199 |

  Lücken und Regelverstöße: in allen Läufen 0. Allein wirkt die Regel kaum, auch mit einem riesigen Gewicht nicht:
  Jeder einzelne Wechsel auf eine lange Schicht überbesetzt zuerst, und Überbesetzung geht jeder Qualitätsregel vor.
  Erst der Startplan und das Zusammenlegen bringen die Planung zu den gewohnten Schichten. Gewählt ist Gewicht 300:
  ein Drittel der Stunden über dem Minimum von bisher und ein Achtel der kurzen Dienste, ohne mehr
  Einzeldienste; 1000 hält sich an noch weniger Schichten, gibt aber deutlich mehr Einzeldienste. Personen mehr als
  8 Stunden unter ihrem Ziel: 103 mit den Regeln von 0.29.0, 116 mit Gewicht 300 (im synthetischen Monat liegen die
  Ziele aller zusammen weit über dem Mindestbedarf).
- **Je Gründlichkeit**, dieselben Daten, die Regeln von 0.29.0 gegen die von 0.30.0 (je zwei Läufe gleichzeitig auf
  einem Rechner, daher die Dauer):

  | Gründlichkeit | Regeln | über Minimum | zwischen Minimum und Höchstbesetzung | über der Höchstbesetzung | Dienste | verschiedene Schichten | unter 8 h | 8 bis unter 10 h | 10 bis unter 12 h | 12 h und mehr | Einzeldienste | einzelne freie Tage | Wechsel | Personen mit Tag und Nacht | einzelne Nächte | mehr als 8 h unter dem Ziel | Dauer |
  |---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
  | schnell | 0.29.0 | +24,0 % | 1762 h | 880 h | 1666 | 206 | 0 | 1274 | 188 | 204 | 327 | 141 | 173 | 79 | 95 | 90 | 204 s |
  | schnell | 0.30.0 | +6,7 % | 753 h | 1 h | 1187 | 115 | 0 | 138 | 593 | 456 | 267 | 43 | 92 | 65 | 55 | 125 | 281 s |
  | normal | 0.29.0 | +17,3 % | 1395 h | 488 h | 1583 | 188 | 0 | 1210 | 217 | 156 | 283 | 101 | 139 | 73 | 72 | 103 | 692 s |
  | normal | 0.30.0 | +6,1 % | 695 h | 0 h | 1183 | 114 | 0 | 145 | 589 | 449 | 206 | 30 | 81 | 59 | 46 | 114 | 887 s |
  | gründlich | 0.29.0 | +15,0 % | 1259 h | 369 h | 1548 | 166 | 0 | 1172 | 217 | 159 | 234 | 70 | 104 | 59 | 38 | 110 | 2494 s |
  | gründlich | 0.30.0 | +5,6 % | 630 h | 0 h | 1176 | 108 | 0 | 142 | 584 | 450 | 165 | 26 | 59 | 47 | 31 | 123 | 2190 s |

  Lücken und Regelverstöße: in allen Läufen 0. Der Generator hat keine Schicht unter 8 Stunden. Mit derselben
  Gründlichkeit, denselben Daten und demselben Startwert gibt die Planung denselben Plan, auch mit dem Zusammenlegen.
  Die Läufe mit 0.30.0 hier sind nach einer Korrektur des Zusammenlegens gemessen (findet es nichts, ändert es eine
  zufällige Zelle, statt nichts zu tun); die Tabelle oben davor, mit fast gleichen Zahlen („normal“, Gewicht 300:
  +5,6 % gegen +6,1 %, Einzeldienste 187 gegen 206).
- **Ohne Anteile** (bis zum nächsten Einlesen, oder ein Datensatz von Hand) wirken nur die neuen Standards und das
  Zusammenlegen. Auf dem großen synthetischen Monat ohne Anteile, „normal“, gegen 0.29.0 (siehe
  [Raster der Gewichte](#raster-der-gewichte)): Einzeldienste 306 → 150, einzelne freie Tage 117 → 32, Wechsel
  zwischen Tag und Nacht 124 → 85, Personen mit Tag und Nacht 72 → 63, einzelne Nächte 94 → 34, über Minimum
  17,2 % → 12,9 %, Dienste unter 10 Stunden 1256 → 1038 von 1465; keine Lücken, 652 s.
- **Gewohnte Schichten je Person:** siehe den nächsten Abschnitt (ab 0.31.0).

### Gewohnte Schichten je Person

- **Dienste der Historie einer Person** (`dutyHistory` der Person, siehe [Datenformat](datenformat.md)): je Schicht
  und je Dienstlänge, wie viele Dienste die Person in den Monaten der Historie hatte, ab 0.35.0 auch je Monat. Die
  Import-Erweiterung schreibt sie aus denselben Diensten wie die Anteile der Schichten; die Seite der Person zeigt
  sie unter **Gewohnte Schichten der Person**, mit den gezählten Monaten.
- **Monate der Gewohnheit** (`habitMonths`, Seite Regeln „Gewohnheit aus den letzten … Monaten“, Standard 4, 1 bis
  12, ab 0.35.0): Beide Regeln zählen nur die Dienste dieser Monate vor dem
  Planungsmonat (beim Jänner 2027 mit 4: September bis Dezember 2026). Handgemachte Pläne geben einen Dienst von 12
  Stunden oder eine neue Schicht nur, wer sie in den letzten Monaten hatte; wer vor einem Jahr 12 Stunden gearbeitet
  hat, seither nicht, ist sie nicht mehr gewohnt. Ohne Dienst in diesen Monaten (etwa nach einer langen
  Abwesenheit) zählt die ganze Historie, damit für die Person nicht alles gewohnt ist. Dienste ohne Monate (ein
  Einlesen vor 0.35.0) zählen alle, wie bisher; Pläne darauf bleiben gleich und aktuell. Eine Änderung des Werts
  macht geplante Monate veraltet. Die Monate zählen vom Planungsmonat zurück, die Dienste schreibt nur ein Einlesen
  (der Monatsabschluss nicht): Wer weiter vorausplant, ohne neu einzulesen, hat weniger gezählte Monate, und ohne
  Dienst darin gilt wieder die ganze Historie. Am besten vor jedem Planungsmonat neu einlesen.
- **Anteil einer gewohnten Länge** (`usualLengthPercent`, ab 0.59.0, Standard 25 %, 0 bis 25): Eine Längenklasse ist
  für die Person gewohnt, wenn mindestens dieser Anteil ihrer Dienste in den gezählten Monaten darin lag. Gilt nur
  bei mindestens 10 Diensten in der ganzen Historie; bei einer kürzeren Historie ist ein Anteil nicht aussagekräftig,
  dort zählen wie bisher nur die Längen über der längsten Klasse, die die Person hatte. Eine Änderung des Werts macht
  geplante Monate veraltet; die Pläne aus 0.58 und früher sind nach dem Update einmal veraltet.
- **Gemessen** (0.59.0, `StaffingBenchmarkTest`, Monat mit Anteilen und Diensten der Historie, „normal“, Anteil
  25 %, Startwert 1 / 2 / 3; „ohne Abstufung“: eine seltene Länge kostet so viel wie eine neue; zum Vergleich Anteil
  0, Startwert 1, wie bis 0.58):

  | | Anteil 0 | ohne Abstufung | mit Abstufung (0.59.0) |
  |---|---|---|---|
  | Dienste in einer Länge unter 25 % der Dienste der Person in den letzten 4 Monaten | 117 | 44 / 49 / 37 | 60 / 65 / 56 |
  | Dienste in einer Länge, die die Person in der ganzen Historie nie hatte | 3 | 28 / 32 / 26 | 13 / 12 / 13 |
  | Dienste ab 12 Stunden für Personen mit weniger als einem Viertel 12 Stunden in ihrer ganzen Historie | 61 | 7 / 4 / 3 | 26 / 17 / 12 |
  | Einzeldienste | 63 | 71 / 93 / 85 | 87 / 84 / 69 |
  | einzelne freie Tage | 13 | 4 / 17 / 10 | 11 / 14 / 8 |
  | mehr als die Toleranz unter dem skalierten Soll | 3 | 3 / 4 / 10 | 7 / 5 / 2 |

  Stunden über dem Minimum +0,3 bis +0,4 %, ungedeckt 0 Stunden, keine Lücke, in allen Läufen. Die Regel senkt
  seltene Längen; die Abstufung hält dabei neue Längen nahe am Stand mit Anteil 0. Für die Dienste ab 12 Stunden bei
  Personen mit wenig 12 Stunden verspricht sie nichts: Diese Zeile steigt mit der Abstufung gegenüber ohne sie und
  schwankt stark mit dem Startwert. Einzeldienste, freie Tage und Soll liegen im Rahmen der
  Streuung zwischen den Startwerten.
- **Gemessen** (0.35.0, `StaffingBenchmarkTest`, Monat mit Anteilen und Diensten der Historie, „normal“, Startwert
  1): Der Monat des Generators hat drei Monate Historie ohne Monate; mit 4 und mit 12 ist der Plan dort derselbe.
  Sichtbar wird es mit `~old`: die Dienste jeder Person im Vormonat, und wer keine Dienste ab 12 Stunden hat, bekommt
  zehn auf der häufigsten solchen Schicht seiner Bereiche acht Monate vor dem Planungsmonat (148 Personen mit
  Historie, 47 davon ohne 12 Stunden). 12 Monate steht für das Verhalten bis 0.34.0 (alle Monate zählen), gezählt
  wird gegen die letzten 4 Monate: Dienste ab 12 Stunden für Personen ohne solche darin 97 → 2; Dienste auf einer
  Schicht, die die Person darin nicht hatte, 280 von 1121 → 123 von 1101; Dienste ab 12 Stunden im Plan 426 → 426;
  Stunden über dem Minimum +1,4 % → +0,5 %; Einzeldienste 227 → 187; ungedeckt 0 → 0 Stunden, keine Lücke.
  Kosten die 4 Monate bei „normal“ Blöcke? Nachgemessen mit 0.35.1 (0.36.0 plant diesen Monat gleich), Startwert 1 /
  2, 12 → 4 Monate: Einzeldienste 227 → 187 / 246 → 175, Wechsel zwischen Tag und Nacht 65 → 55 / 69 → 51, einzelne
  freie Tage 39 → 35 / 36 → 28, mittlerer Block 1,86 → 1,96 / 1,87 → 1,99. Mit festen Senken (`~dips~old`, siehe
  [Bedarf](#bedarf-lücken-und-überbesetzung), Startwert 1) ebenso 209 → 163 Einzeldienste. Im synthetischen Monat
  kosten die 4 Monate also keine Blöcke, sie sparen welche; der Standard bleibt.
- **Regel** `personShifts` (Ungewohnte Schicht, Gewicht 30000): je Dienst auf einer Schicht, die die Person in den
  gezählten Monaten nicht hatte. Nur Schichten mit einem Anteil in der Historie zählen; eine Schicht, die nach dem Einlesen
  von Hand dazukam, ist für niemanden ungewohnt.
- **Regel** `personLengths` (Ungewohnte Dienstlänge, Gewicht 50000): je Dienst in einer Längenklasse, die die Person
  in den gezählten Monaten nicht hatte, das doppelte Gewicht; in einer Klasse, in der weniger als `usualLengthPercent`
  ihrer Dienste darin lagen (selten, ab 0.59.0, Standard 25 %, 0 bis 25; 0: ein Dienst macht die Länge gewohnt, wie
  bis 0.58), das einfache. Ein einzelner Dienst in Vertretung macht eine Länge also nicht mehr gewohnt: Wer zuletzt 30
  Dienste von 10 Stunden und zwei von 12 hatte, bekommt 12 Stunden nur, wenn es nicht anders geht; umgekehrt ebenso,
  wer meist 12 Stunden und selten 10 arbeitet. Eine seltene Länge kostet aber nur halb so viel wie eine, die die
  Person gar nicht hatte: Ohne diese Abstufung gingen Dienste einer seltenen Länge an Personen, die sie nie hatten
  (gemessen 26 bis 32 statt 12 bis 13, siehe unten). Bis 0.58 war das Gewicht 100000 je Dienst; ein neuer Dienst kostet also wie bisher,
  und gespeicherte Gewichte dieser Regel werden beim Update einmal halbiert.
  Klassen: unter 8 Stunden, 8 bis unter 10, 10 bis unter 12, 12 und mehr.
  Ab 0.59.0 lässt sich die übliche Dienstlänge je Person fest eintragen (`Person.usualLengths`, Seite der Person oder
  mehrere auf einmal in der Personenliste): Dann sind nur diese Klassen gewohnt, jede andere kostet das doppelte
  Gewicht, keine ist selten, und die Historie zählt für die Längen dieser Person nicht, auch die Grenze von 10 Diensten
  nicht; die gewohnten Schichten (`personShifts`) kommen weiter aus der Historie.
- Beide gelten ganz nur für Personen mit mindestens 10 Diensten in der ganzen Historie (ab 0.35.1; in 0.35.0 in den
  gezählten Monaten); mit weniger (etwa nach einem Eintritt) wäre alles ungewohnt. Ab 10 Diensten in der ganzen
  Historie kommen Schichten und Längen aus den gezählten Monaten, auch wenn darin weniger als 10 liegen (Teilzeit,
  Rückkehr); ohne Dienst darin aus der ganzen Historie. Ab 0.33.0 zählt `personLengths` bei einer solchen kurzen Historie die Längen
  über der längsten Klasse, die die Person in der ganzen Historie hatte: Wer nur einige Dienste von 10 Stunden hatte, bekommt keinen von
  12 Stunden, solange es anders geht; `personShifts` gilt dann nicht. Bis 0.32.0 zählte bei weniger als 10
  Diensten nichts, auch nicht ein Dienst von 12 Stunden für jemanden, der nie einen hatte. Gemessen am
  synthetischen Monat mit Anteilen und Diensten der Historie, Höchstbesetzung Minimum + 1, jede dritte Person mit nur
  5 Diensten Historie, „schnell“, Startwert 1, Gewicht `overMinimum` 2000: Dienste dieser Personen, die länger sind
  als alle bisherigen, 72 → 4; Dienste ab 12 Stunden im ganzen Plan 445 → 421; Einzeldienste 161 → 127; Lücken 0.
  Ohne Dienste der Historie, oder mit Gewicht 0, ändert sich an der Planung nichts, auch nicht am Startplan. Von
  Hand ist jede Schicht möglich; ein solcher Dienst erscheint unter Prüfen als Treffer mit Person und Tag.
- **Startplan und Zusammenlegen:** Der Startplan zählt eine für die Person ungewohnte Schicht wie eine, die etwas
  weniger deckt (eine ungewohnte Länge doppelt so viel). Das Zusammenlegen verlängert einen Dienst nicht in eine
  Länge, die die Person nie hatte.
- **Blöcke und Nächte doppelt gewichtet** (ab 0.31.0): `blockLength` 36000, `isolatedDayOff` 60000,
  `dayNightSwitch` 20000, `dayNightSwitches` 60000, `nightBlock` 12000. Mit den gewohnten Schichten aus 0.30.0 hat
  jede Person weniger, dafür längere Dienste; „normal“ fand dann weniger gute Blöcke als 0.29.0 (Einzeldienste 158
  und 168 mit 0.29.0, 206 und 208 mit 0.30.0, Startwert 1 und 2). Ein stärkerer Blockbonus im Startplan
  (Einzeldienste 244 und 265) und das Zusammenlegen vorzugsweise am Rand eines Blocks (202) halfen nicht; ohne
  Zusammenlegen waren es 237. Erst die Gewichte der Blöcke halfen, und mit ihnen allein stiegen die Wechsel zwischen
  Tag und Nacht (großer Monat ohne Anteile 98 → 128); mit beiden Zielen doppelt bleibt ihr Verhältnis wie bisher.
  Gespeicherte Gewichte auf einer Wichtigkeit von 0.30.0 bekommen die neuen einmal.
- **Längen:** Im synthetischen Monat folgen die Dienste von 12 Stunden dem Bedarf (450 im Plan, 443 in den
  Schichten, aus denen der Bedarf entsteht), mit und ohne Zusammenlegen (439) und Startplan; eine Ursache für zu
  viele lange Dienste fand sich dort nicht. Dienste von 12 Stunden für Personen, die nie 12 Stunden hatten,
  verhindert jetzt `personLengths`.
- **Was die Dienste von 12 Stunden hält** (0.33.0, Monat mit Anteilen und Historie, Höchstbesetzung Minimum + 1,
  `StaffingBenchmarkTest` mit `-Dsolver.staffing.twelve=true`): Für jeden Dienst ab 12 Stunden der beste Ersatz
  durch eine kürzere Schicht oder zwei kürzere (die zweite für jemanden, der an dem Tag frei ist), ohne Lücke und
  ohne mehr Überbesetzung. Mit „normal“ hatten von 417 solchen Diensten 274 keinen solchen Ersatz (der Bedarf
  braucht die lange Schicht, jede Teilung überbesetzt); bei den übrigen kostete der Ersatz vor allem **Ungewohnte
  Schicht** (bei 122), **Gewohnte Schichten** (118; die kürzeren Varianten sind in der Historie selten),
  **Besetzung über dem Mindestbedarf** (79, die Überlappung zweier Teile) und **Ungewohnte Dienstlänge** (50);
  Blöcke und Stunden hielten sie kaum. Ohne Höchstbesetzung über dem Minimum hatten 419 von 425 keinen Ersatz.
  Personen mit Historie bekamen 418 Dienste ab 12 Stunden, nach den Anteilen ihrer Historie wären es 351.
- **Versuche, sie zu senken** (gleicher Monat, „schnell“, Startwert 1; ohne Änderung 434 Dienste ab 12 Stunden,
  +3,1 % über dem Minimum, 171 Einzeldienste, 55 Wechsel zwischen Tag und Nacht, keine Lücke): ohne Zusammenlegen
  425, +4,0 %; eine Regel für Dienste ab 12 Stunden bei Personen mit weniger als einem Viertel davon in der
  Historie, je nach Seltenheit, 428 (Gewicht 1000, Wechsel 77) und 433 (3000, Einzeldienste 186), mit der Hälfte als
  Schwelle 422 (Einzeldienste 181, Wechsel 75); dieselbe Regel für jede seltene Länge 428 bis 453 (sie verlagert
  Dienste auch zu 12 Stunden); **Gewohnte Schichten** 3000 statt 300 443, 30 431, dazu **Ungewohnte Schicht** 3000
  425 bei +5,2 %. Keiner senkt sie deutlich; die Regel nach Anteilen verteilt sie nur um (Dienste ab 12 Stunden bei
  Personen mit weniger als einem Viertel davon 48 → 8 bis 27). Die Standards bleiben.
- **Synthetische Daten:** Das Profil `usage` des Generators gibt jeder Person, die vor dem Monat eingetreten ist,
  Dienste in drei Monaten Historie: ein Viertel arbeitet alle Schichten ihrer Bereiche, wie sie vorkommen, die
  anderen bleiben bei einer Länge (oder zwei) und zwei bis drei gewohnten Schichten davon, ab und zu eine seltene.
- **Gemessen** am synthetischen Monat mit Anteilen und Diensten der Historie (Profil `usage`, 150 Personen, klare
  gewohnte Verteilungen für zwei Drittel, Höchstbesetzung Minimum + 1). „Neue Schicht“ und „neue Länge“: Anteil der
  Dienste von Personen mit Historie auf einer Schicht bzw. in einer Längenklasse, die sie nicht hatten; „davon
  nicht selten“ auf einer Schicht mit mindestens 5 % ihres Bereichs (alle Anteile an allen Diensten dieser Personen).
  0.29.0 mit Verteilung 25 und Toleranz 8, ohne Anteile und Historie; je zwei Läufe gleichzeitig auf einem Rechner:

  | Gründlichkeit | Version | Startwert | über Minimum | Dienste | verschiedene Schichten | unter 8 h / 8 bis <10 / 10 bis <12 / ab 12 h | auf seltenen Schichten | neue Schicht | davon nicht selten | neue Länge | Personen mit neuer Länge | Einzeldienste | einzelne freie Tage | mittlerer Block | Wechsel | Personen mit Tag und Nacht | einzelne Nächte | mehr als 8 h unter dem Ziel | Dauer |
  |---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
  | schnell | 0.30.0 | 1 | +6,7 % | 1187 | 115 | 0 / 138 / 593 / 456 | 217 | 36 % | 18 % | 18 % | 72 | 267 | 43 | 1,83 | 92 | 65 | 55 | 125 | 280 s |
  | schnell | 0.31.0 | 1 | +5,8 % | 1162 | 77 | 0 / 40 / 659 / 463 | 87 | 12 % | 5 % | 0 % | 3 | 175 | 19 | 2,02 | 80 | 58 | 38 | 114 | 229 s |
  | normal | 0.29.0 | 1 | +18,1 % | 1589 | – | – | – | – | – | – | – | 158 | 48 | 2,28 | 78 | 54 | 38 | 93 | 1079 s |
  | normal | 0.29.0 | 2 | +17,9 % | 1592 | – | – | – | – | – | – | – | 168 | 44 | 2,26 | 89 | 59 | 37 | 90 | 1125 s |
  | normal | 0.30.0 | 1 | +6,1 % | 1183 | 114 | 0 / 145 / 589 / 449 | 235 | 38 % | 19 % | 18 % | 70 | 206 | 30 | 1,95 | 81 | 59 | 46 | 114 | 1023 s |
  | normal | 0.30.0 | 2 | +6,5 % | 1190 | 119 | 0 / 159 / 581 / 450 | 249 | 40 % | 19 % | 19 % | 78 | 208 | 30 | 1,95 | 71 | 52 | 38 | 121 | 1056 s |
  | normal | 0.31.0 | 1 | +5,8 % | 1166 | 87 | 0 / 53 / 659 / 454 | 125 | 13 % | 4 % | 0 % | 2 | 137 | 21 | 2,05 | 66 | 52 | 34 | 111 | 1142 s |
  | normal | 0.31.0 | 2 | +6,0 % | 1166 | 78 | 0 / 58 / 643 / 465 | 127 | 14 % | 4 % | 1 % | 5 | 134 | 17 | 2,10 | 67 | 55 | 41 | 114 | 1022 s |
  | gründlich | 0.30.0 | 1 | +5,6 % | 1176 | 108 | 0 / 142 / 584 / 450 | 222 | 38 % | 20 % | 18 % | 69 | 165 | 26 | 2,05 | 59 | 47 | 31 | 123 | 2727 s |
  | gründlich | 0.31.0 | 1 | +5,3 % | 1158 | 81 | 0 / 54 / 644 / 460 | 121 | 13 % | 3 % | 0 % | 4 | 121 | 11 | 2,14 | 52 | 44 | 25 | 119 | 2792 s |

  Lücken und Regelverstöße: in allen Läufen 0. Die gewohnte Verteilung wird etwas ungenauer (mittlere Abweichung
  0,41 und 0,43 mit 0.30.0, 0,56 und 0,56 mit 0.31.0, „normal“).
- **Ohne Anteile und Historie** (der große synthetische Monat, „normal“, Startwert 1, mit der Höchstbesetzung
  des Datensatzes statt Minimum + 1, darum andere Zahlen als oben), 0.30.0 → 0.31.0:
  Einzeldienste 191 → 177, einzelne freie Tage 53 → 38, Wechsel zwischen Tag und Nacht 98 → 83, Personen mit Tag
  und Nacht 66 → 58, einzelne Nächte 49 → 35, über Minimum 9,5 % → 9,0 %, über der Höchstbesetzung 985 → 943 h,
  mehr als 8 h unter dem Ziel 102 → 97; keine Lücken, 863 s.
- **Stunden bei viel Spielraum:** Wo der Bedarf weit unter den Zielen liegt (ein kleiner Monat mit halbem Bedarf),
  gewinnen die schwereren Blöcke öfter gegen die Stunden: 11 von 20 Personen enden innerhalb von 12 Stunden um ihr
  skaliertes Ziel, mit den Gewichten von 0.30.0 15. Ein doppeltes Gewicht für **Stunden treffen** (40) brachte dort
  17, machte aber die großen Monate schlechter (Einzeldienste 122 → 150, einzelne Nächte 27 → 34, mehr Personen unter
  dem Ziel) und ist darum nicht Standard; „Stunden treffen: mehr“ stellt es ein.
- **Gewichte gewählt** (je „normal“, Startwert 1 und 2): Mit den Block- und Nachtgewichten von 0.30.0 senkten
  `personShifts` 3000 und `personLengths` 10000 die neuen Schichten nur auf 28 und 29 % und die neuen Längen auf
  10 %. Mit den doppelten Block- und Nachtgewichten und `personLengths` 100000 gab `personShifts` 10000 neue
  Schichten 22 und 21 %, neue Längen 1 %, Einzeldienste 122 und 136, Wechsel 61 und 71; `personShifts` 30000 neue
  Schichten 13 und 14 %, neue Längen 0 und 1 %, Einzeldienste 137 und 134, Wechsel 66 und 67, über Minimum 5,8 und
  6,0 %. Standard ist 30000: Etwa jeder siebte Dienst liegt dann auf einer für die Person neuen Schicht,
  kaum einer in einer neuen Länge, ohne mehr Einzeldienste oder Wechsel als mit 0.30.0.

### Vorrang im Bereich

Ab 0.61.0 kann jeder Bereich eine Reihenfolge seiner Personen haben, etwa nach Dienstalter oder Funktion
(`Person.areaPriority`, **Stammdaten → Bereiche → Vorrang**): Plätze ab 1, gleiche Plätze sind eine Gruppe, wer keinen
Platz hat, gehört zur letzten Gruppe. Jeder Bereich hat seine eigene Reihenfolge; dieselbe Person kann in einem Bereich
vorne und in einem anderen hinten stehen. Es zählen nur Personen, die im Monat beschäftigt sind. Ohne Plätze, oder wenn
alle in einer Gruppe stehen, gilt nichts davon, und der Monat wird geplant wie bis 0.60.0. Wie der Vorrang zählt, sagt
`Area.priorityMode`:

- **Bevorzugt** (`SOFT`, Standard), Regel `areaPriority`: je Dienststunde 0 für die erste Gruppe bis 100 für die letzte,
  dazwischen gleichmäßig, mal Gewicht 10. Ein Dienst von 10 Stunden kostet bei der letzten Gruppe 10 000 mehr als bei
  der ersten, zwischen benachbarten Plätzen einer langen Reihenfolge nur einen kleinen Teil davon. Bei `targetHours`
  kosten so viel gut fünf Stunden jenseits der Toleranz bei einer Person; ein ganzer Dienst jenseits davon kostet das
  Dreifache. Das Ziel bei den Stunden geht also vor, gegen Regelverstöße und Bedarf kommt der Vorrang nie an. Die
  gewohnte Verteilung der Bereiche (`shiftMix`) wirkt dagegen, wo die Historie anders war als die Reihenfolge.
  „Bevorzugt“ ist eine Neigung der Suche, keine Zusage: Sie verschiebt einzelne Dienste und tauscht keine ganzen Monate
  zwischen zwei Personen, auch wo nur der Vorrang dafür spräche.
- **Das Gewicht von bevorzugt.** 10 ist das höchste gemessene Gewicht, bei dem 31 Dienste von 12 Stunden zwischen drei,
  vier oder fünf gleichen Personen in jedem Fall gleichmäßig verteilt bleiben (höchstens ein Dienst Unterschied; mit 15
  hielt es bei fünf Personen nicht mehr). Mit 100 waren es bei vier Personen 9, 9, 7 und 6 Dienste. An einem echten
  Monat gemessen verschiebt der Vorrang auch mit 100 noch wenig, und der Plan leidet kaum. Ab etwa 200 bekommen die
  Ersten deutlich mehr Dienste, dafür liegen mehr Personen weit unter ihrem Soll. Wer schon ohne Vorrang weit unter dem
  Soll liegt, bleibt dort: Er ersetzt keine Stundenkorrektur. Es war ein Monat; für andere Betriebe kann die Schwelle
  anders liegen.
- **Streng** (`HARD`), Regel `areaPriorityFirst`: je Dienstminute und je Gruppe vor der Person, mal 20000, für 10 Stunden
  also 12 Millionen je Gruppe. Das ist mehr, als jede andere Qualitätsregel mit ihrem Standardgewicht an einem Dienst
  ausmacht, und weniger als eine ungedeckte Minute (`demand`) oder ein Regelverstoß: Der Vorrang erzeugt nie einen
  Verstoß, und wo niemand weiter vorne den Dienst nehmen darf, bekommt ihn die nächste Gruppe. Er steht bei der Qualität
  und nicht bei den Regelverstößen, weil sonst eine Stelle eher leer bliebe, als an die Nächste zu gehen.
- Nach der Suche gehen in strengen Bereichen Dienste, die noch bei einer späteren Gruppe liegen, an die beste freie
  Person weiter vorne, solange der Plan dadurch besser wird (gleicher Tag, gleiche Schicht, ohne neuen Regelverstoß).
  Dieser Schritt läuft vor und nach dem Auffüllen des Solls; danach nur noch für Dienste, die der Mindestbedarf
  braucht. Wurde die Planung gestoppt oder endete sie am Zeitlimit, bekommt er je Durchgang höchstens 30 Sekunden.
  Ein Dienst über dem Mindestbedarf, den jemand weit unter dem Soll dabei bekommen hat, bleibt.

**Folgen von streng.** Die Ersten bekommen Dienste bis an ihre Obergrenze im Monat (Soll plus 10 %, Ruhezeiten,
Wochenstunden), die Letzten bleiben deutlich unter dem Soll. Wünsche, Blöcke, Wochenenden und gewohnte Schichten gehen
in diesem Bereich nach. Fest eingetragene Dienste bleiben, wo sie sind. In der Messung an einem echten Monat wurde der
Plan dadurch deutlich schlechter: mehr einzelne freie Tage, mehr ungewohnte Schichten und eine große Streuung der
Stunden. Das Formular warnt deshalb bei der Auswahl.

### Ersatzruhe

- Personen mit offenem Guthaben bekommen Ersatzruhetage geplant (Bonus je Tag), höchstens bis zum Guthaben
  (Gruppe Regelverstoß).
- **Beispiel `compRestUse`:** Anton hat drei Ersatzruhetage offen. Ohne den Bonus plante der Solver sie nur, wo
  sie anderswo helfen (ein Ersatzruhetag zählt für das Ziel wie ein angerechneter Tag); so könnten sie Monat für
  Monat stehen bleiben. Der Bonus verhindert das.
- **Wichtigkeit:** Die Regel gehört zu keinem Schwerpunkt, ihr Gewicht (500 je Tag) steht nur unter Erweitert.
  Nicht gemessen; erwartbar baut ein höheres Gewicht mehr Ersatzruhe ab, höchstens bis zum Guthaben. Bei 0 plant
  der Solver Ersatzruhe nur, wenn sie aus anderen Gründen passt.
- Feiertagsarbeit: Arbeit an einem Feiertag, der kein Sonntag ist, bringt einen Ersatzruhetag
  (`holidayWorkEarnsCompRest`, Standard ja). Das ist die Praxis des Betriebs; der Wortlaut des KV lässt offen, ob
  der Satz für die Disposition gilt (siehe Offene Punkte). Im Programm ist das eine Kennzahl (`compRestEarned`)
  und erhöht das Guthaben nach dem Monat, aber keine Regel im Solver.

### Freie Tage 24. und 31. Dezember

Quelle: Kollektivvertrag (freie Tage). Beide Tage sind dienstfrei bei vollem Entgelt; wer Dienst hat, bekommt einen
bezahlten Ersatztag im Ausmaß der Arbeitszeit an diesem Tag. Einstellung `christmasEveNewYearsEveFrom` (ein Monat,
Standard aus): Sie wirkt ab diesem Monat, nie auf frühere, auch nicht auf abgeschlossene.

- Soll: Fällt der Tag auf Montag bis Freitag, hat er kein Soll, wie ein Feiertag. Eine Abwesenheit, die Wochenstunden
  / 5 gutschreibt, bringt an ihm nichts. Bedarf, Feiertagsdienste, Fairness der Feiertage und der Ersatzruhetag für
  Feiertagsarbeit bleiben, wie sie sind: Die beiden Tage sind keine Feiertage. Nur für freie Tage zwischen
  Abwesenheiten (`freeInsideAbsence`) zählen sie wie Feiertage: Ein freier 24. zwischen zwei Urlaubstagen bleibt frei.
- Ersatztag: Jeder Dienst bringt die Stunden, die er im Kalendertag 00:00 bis 24:00 Uhr leistet, auch an Samstag und
  Sonntag und bei Teilzeit ohne Deckel. Eine Nacht vom 23. auf den 24. zählt mit ihrem Teil am 24., eine Nacht vom
  24. auf den 25. nur bis 24:00 Uhr; der Rest läuft nach den übrigen Regeln (am 25. ein Feiertagsdienst nur, wenn
  der Dienst dort beginnt). Kennzahl `freeDayHoursEarned`.
- Offen bleibt je Tag ein Eintrag mit Datum und Stunden (`freeDaysOpenAfter`, etwa 12 h vom 24.12.); der
  Monatsabschluss schreibt die Liste in die Historie, ein Import kann sie mitbringen. Sie verfällt nicht und ist nicht
  begrenzt.
- Abbau: Eine Abwesenheitsart, die das Soll senkt, mit der Gutschrift `FREE_DAY_HOURS` ist der Ersatztag. Jeder
  solche Tag nimmt den ältesten offenen Eintrag und schreibt dessen Stunden gut, an jedem Wochentag. Offen ist, was
  nach dem Vormonat offen war: Im Dezember erworbene Ersatztage sind ab dem Jänner abbaubar, wie im Monat erworbene
  Ersatzruhe (ihre Stunden hängen vom Plan des Dezembers ab). Ist keiner offen, schreibt der Tag nichts gut; das ist
  kein Regelverstoß, Prüfen nennt die Tage mit ihrem Grund: ohne offenen Betrag (`freeDaysWithoutHours`) oder an oder
  nach einem im selben Monat erworbenen Ersatztag, der erst ab dem Folgemonat eintragbar ist
  (`freeDaysEarnedInMonth`). Der Solver plant Ersatztage nicht selbst.
- **Beispiel:** Anna hat am 24.12. (einem Mittwoch) einen Tagdienst 07:00 bis 19:00 und am 30.12. eine Nacht 19:00 bis
  07:00. Ihr Soll im Dezember sinkt um zwei Tage, offen sind danach 12 h vom 24.12. und 7 h vom 31.12. Im Jänner trägt
  sie einen Ersatztag ein: Er schreibt 12 h gut, offen bleiben 7 h vom 31.12.
- Bestehende Pläne: Nach dem Einschalten wird ein offener Dezember ab dem Startmonat veraltet; andere Monate nicht.
  Abgeschlossene Monate behalten ihre Historie.

## Monatsabschluss

- Ein geplanter Monat wird abgeschlossen ("Monat abschließen"). Dann werden je Person die Kennzahlen, das
  Stundenkonto nach dem Monat und das Ersatzruhe-Guthaben nach dem Monat (genommene und neu erworbene Tage) in
  die Historie geschrieben, und der Monat ist schreibgeschützt (Status "abgeschlossen").
- Der Folgemonat beginnt mit diesen Salden. Importierte Ist-Werte (Historie mit `source: import`) haben
  Vorrang vor den Werten eines abgeschlossenen Plans und werden nie überschrieben.
- Ein abgeschlossener Monat kann nur ausdrücklich wieder geöffnet werden; seine Abschlusswerte verlassen dann
  die Historie, bis er erneut abgeschlossen wird.
- Weil die Salden von Monat zu Monat weitergegeben werden, werden Monate der Reihe nach abgeschlossen (ein
  geplanter Vormonat zuerst) und rückwärts wieder geöffnet (ein abgeschlossener Folgemonat zuerst).

### Familie, Sperren nur von Hand, Bedarf

- Familienregel je Person und Wochentag: spätestes Dienstende, frühester Dienstbeginn, keine Nacht. Die
  Uhrzeiten beziehen sich auf den Tag des Dienstbeginns; ein Nachtdienst endet also immer nach einem
  spätesten Ende am selben Tag.
- **Beispiel `family`:** Clara holt montags ihr Kind ab und hat die Familienregel „spätestes Ende 16:00“. Spät
  14-22 am Montag verstößt dagegen und kostet; Früh 06-14 nicht. Fehlt am Montag sonst jemand für den Spätdienst
  und kann nur Clara ihn machen, bekommt sie ihn trotzdem, bei jedem Gewicht, weil der Bedarf vorgeht.
- **Wichtigkeit („Familienregeln“, Gewicht 400, 800 oder 1600):** Nicht gemessen. Die Wichtigkeit entscheidet nur
  zwischen Plänen mit gleicher Besetzung: „mehr“ bricht die Regel erwartbar seltener für bessere Blöcke, Wünsche
  oder Stunden, „weniger“ öfter. Soll ein Dienst auch bei einer Lücke ausgeschlossen sein, braucht es eine Sperre
  „nie“ (Regelverstoß).
- Sperren der Art "nur von Hand" plant der Solver nie ein, auch nicht, wenn sonst eine Bedarfslücke bleibt:
  Die Planung fragt die Person und trägt den Dienst dann von Hand ein (fixiert) oder als Vorgabe in den
  Eingaben. Ein solcher Dienst ist kein Regelverstoß; er erscheint als Treffer der Regel `onRequest`, damit
  er sichtbar bleibt. Ihr Gewicht ist fest; ein gespeichertes Gewicht für `onRequest` wird ignoriert. Ein nicht
  fixierter Anfrage-Dienst aus einem früheren Plan fällt bei der nächsten Planung weg. Zu jeder Lücke zeigt die
  Oberfläche, wer gefragt werden kann (siehe [api.md](api.md), `candidates`). Ebenso geht eine Schicht mit weniger
  als 1 % der Dienste ihres Bereichs nur von Hand, wo gewohnte Schichten ihren Bedarf decken (siehe
  [Gewohnte Schichten](#gewohnte-schichten)).
- **Beispiel `onRequest`:** Für David ist Nacht 19-07 nur von Hand. Der Solver plant ihm nie eine Nacht, auch
  nicht für eine Lücke. Sagt David zu, setzt die Planung den Dienst von Hand; der Treffer zeigt dann, dass es eine
  Ausnahme ist. Das feste Gewicht ändert keinen Plan, weil der Solver solche Dienste ohnehin nie setzt.
- Sperren gelten für eine Schicht oder für alle Schichten einer Kategorie (z. B. keine Nachtdienste), je
  Wochentag und optional nur von `validFrom` bis `validTo`.
- Abwechslung: gezählt werden Paare von Diensten im selben Bereich und derselben Kategorie (Früh, Tag, Spät,
  Nacht) bzw. im selben Bereich, einschließlich der Dienste des Vormonats.
- **Beispiel `shiftVariety`:** Emma hat keine gewohnte Verteilung. Zehn Frühdienste in Bereich A ergeben
  10 × 9 / 2 = 45 Paare, fünf Früh und fünf Spät nur 2 × 10 = 20. Die Regel verhindert, dass jemand ohne Grund
  immer dieselbe Art Dienst bekommt.
- **Beispiel `areaVariety`:** Felix darf in Bereich A und B arbeiten und hat keine Anteile je Bereich. Zehn Dienste
  nur in A ergeben 45 Paare, fünf in A und fünf in B nur 20; so bleibt er in beiden Bereichen geübt.
- **Wichtigkeit:** Beide Regeln gehören zu keinem Schwerpunkt, ihre Gewichte (5 und 1 je Paar) stehen nur unter
  Erweitert. Nicht gemessen; erwartbar bringt ein höheres Gewicht mehr Abwechslung, auf Kosten von Blöcken,
  Wünschen und Stunden. Für Personen mit Anteilen je Schichtart bzw. je Bereich gelten sie nicht (siehe Gewohnte
  Verteilung).

## Offene Punkte für die Betriebsvereinbarung

Diese Punkte legt der KV-Text nicht eindeutig fest. Das Programm verwendet die genannten Standardwerte; jeder
ist ein Parameter, entscheidet die Betriebsvereinbarung.

1. **Teilzeit im Durchschnitt.** Die Durchrechnungsregel gilt für die Disposition: Der regionale Anhang des KV
   nennt Leitstellendisponentinnen und Leitstellendisponenten ausdrücklich (Punkt 6.1) und erlaubt im Rettungs- und
   Krankentransportdienst eine Durchrechnung über 52 Wochen mit bis zu 12 h am Tag und einzelnen Wochen bis 60 h,
   wenn die Wochenarbeitszeit im Schnitt 46,16 h nicht übersteigt (Punkt 6.1.1). 46,16 h ist also der
   Vollzeitschnitt dieser Regelung; die allgemeine Vollzeit sind 40 h je Woche (§ 15). Teilzeit ist ein Vertrag
   unter der Vollzeit (§ 38); wie 46,16 h für Teilzeit gilt, sagen weder KV noch Anhang. Nach dem
   Arbeitszeitgesetz (§ 19d) ist die vereinbarte Stundenzahl die Normalarbeitszeit einer Teilzeitkraft, was darüber
   liegt, ist Mehrarbeit; § 38 KV gibt einen Anspruch auf mehr Vertragsstunden, wenn der Schnitt über sechs Monate
   die vereinbarten Stunden um zwei oder mehr übersteigt. Das Programm misst deshalb jede Person an ihren eigenen
   Wochenstunden plus einem Spielraum (`averageTolerancePercent`, Standard 10 %), höchstens 46,16 h. Wie groß der
   Spielraum sein darf, entscheidet die Betriebsvereinbarung. 12 h je Dienst und 60 h je Woche sind als
   gesetzliche Höchstgrenzen eingestellt; ob für einzelne Gruppen engere Grenzen gelten, bildet das Programm nicht
   ab. Parameter `maxDutyHours`, `maxWeekHours`, `maxAverageWeekHours`,
   `averageTolerancePercent`.
2. **Ersatzruhetag für Feiertagsarbeit.** Ob und für wen Arbeit an einem Feiertag, der kein Sonntag ist, einen
   zusätzlichen Ersatzruhetag bringt, ist offen: Der Standard (ja) folgt der Praxis des Betriebs; der Wortlaut
   lässt offen, ob der Satz für die Disposition gilt. Das Programm bildet es als Parameter ab. Parameter
   `holidayWorkEarnsCompRest`. Eine Regel gegen Dienste an einem Feiertag mitten im Urlaub enthält der KV nicht;
   `freeInsideAbsence` ist eine Planungsregel des Betriebs.
3. **Nachtzeit.** Der für die Leitstelle maßgebliche KV-Teil definiert keine Nacht. 22:00 bis 06:00 ist nur ein
   Standardwert. Parameter `nightStart`, `nightEnd`, `nightMinHours`.
4. **Woche.** Wochenruhe und Wochenstunden werden je Kalenderwoche (Montag bis Sonntag) geprüft, nicht über
   ein gleitendes 7-Tage-Fenster.
5. **Durchschnitt.** Er wird je Kalenderhalbjahr (Standard) oder gleitend über `averagingWeeks` Wochen aus der
   Historie und dem Monat gerechnet, je Person gegen ihre eigene Grenze (Punkt 1), und gehört zur Gruppe
   Regelverstoß, wo die Historie den Zeitraum abdeckt. Der KV erlaubt bis zu 52 Wochen und überlässt die
   Einzelheiten einer Betriebsvereinbarung; der Standard folgt der Praxis der Abrechnung je Kalenderhalbjahr
   (`averagingPeriod`), vorgeschrieben ist dieser Zeitraum nicht. Ob Abwesenheiten als Arbeitszeit zählen, ist festzulegen. Das Stundenkonto gleicht sich
   standardmäßig bis Ende des Halbjahrs aus (`accountBalancing`); `accountCarryShare` ist der feste Anteil der
   Alternative.
6. **Abwesenheitsarten.** Welche Abwesenheiten das Soll senken und welche das Stundenkonto belasten
   (`reducesTarget`, `chargesAccount`), legt der Import je Art fest; die Zuordnung ist mit der
   Personalverrechnung abzustimmen. Ebenso die Gutschrift (`credit`): Wochenstunden / 5 oder der ersetzte Dienst.
7. **Zeitumstellung.** Ein 12-Stunden-Nachtdienst dauert in der Herbstnacht 13 echte Stunden. Das Programm
   zählt diese Stunden, misst die Höchstdauer aber an der Dauer laut Schichtkatalog; ob das so gelten soll,
   entscheidet die Betriebsvereinbarung.
8. **KV: 24.12. und 31.12.** Umgesetzt als Einstellung (siehe Freie Tage 24. und 31. Dezember), Standard aus. Ab
   wann sie gilt und welche Abwesenheitsart der Ersatztag ist, legt der Betrieb fest.
9. **KV: Vorlaufzeit.** Der Dienstplan ist zwei Wochen, der Rahmendienstplan einen Monat im Voraus
   bekanntzugeben. Das betrifft den Ablauf der Planung, nicht den Solver.
10. **Gewichte der Qualitätsregeln.** Die Standardgewichte sind ein Startpunkt. Welche Regel wie viel zählt,
    ist eine Entscheidung der Dienstplanung und der Betriebsvereinbarung.
