# Regeln einstellen

**Einstellungen** hat die Reiter **Regeln**, **Updates** (siehe [Updates](updates.md)), **Erweiterungen** (siehe
[Erweiterungen](erweiterungen.md)) und **Für Fachleute**; sie öffnet immer mit dem Reiter **Regeln**.
**Stammdaten** ist ein eigener Menüpunkt (siehe [Bereiche, Schichten und Bedarf](stammdaten.md)). Übernehmen steht
im Menü **Daten übernehmen**, Dateien und Sicherung unter **Für Fachleute**, die Monate unter
**Ausgeben**, **Monate** (siehe [Daten und Korrekturdatei](daten.md)). Diese Seite beschreibt den Reiter **Regeln**: wonach die Planung einen Plan bewertet. Die
Regeln gelten für alle Monate und wirken ab der nächsten Planung; schon geplante Monate zeigen nach dem Speichern „Plan
veraltet: neu planen“.

![Die Seite Regeln, nummeriert](../screenshots/regeln-teile.png)

1. **Nachtdienste:** wie Nächte verteilt werden, siehe unten.
2. **Wichtigkeit** eines Schwerpunkts: **weniger**, **normal** oder **mehr**.
3. **Speichern:** Die Leiste bleibt beim Blättern sichtbar und zeigt **Nicht gespeichert**, solange Änderungen
   offen sind; wer die Seite dann verlässt, wird gefragt.

Jede Regel, jede Einstellung und jedes Feld hat ein **i** mit einer Erklärung, was ein höherer oder niedrigerer
Wert bewirkt. Die Regeln im Einzelnen, mit Beispielen, was jede verhindert, stehen in [regeln.md](../regeln.md).

**Vor dem ersten Monat:** die Werte unter [Gesetz und Betriebsvereinbarung](#gesetz-und-betriebsvereinbarung) mit
der eigenen Vereinbarung vergleichen. Die Schwerpunkte der Planung kann man zunächst auf **normal** lassen und erst ändern,
wenn ein Plan in einer Richtung auffällt.

## Schwerpunkte der Planung

**Nachtdienste** ganz oben:

- **Wie bisher** (Standard): Jede Person behält ihren gewohnten Nachtanteil. Die Nächte einer Person mit Anteilen
  je Schichtart ergeben sich aus ihrem Nachtanteil; sie ist nicht im Nachtausgleich (Fairness Nachtdienste) und
  nicht in der Abwechslung Dienste.
- **Gleichmäßig:** Nachtdienste werden fair auf alle verteilt. Der Nachtanteil der gewohnten Verteilung zählt
  nicht: Die Person ist im Nachtausgleich, die übrigen Anteile gelten für ihre Dienste außer Nächten.
- In beiden Fällen ist nicht im Nachtausgleich, wer [nie Nacht](begriffe.md#nie-nacht) macht.
- **Gewohnter Nachtanteil über 3 Monate höchstens, dazu bis zu 1 Nächte** (Standard 3 Monate und 1 Nacht, nur bei
  „Wie bisher“ zu sehen): Über diesen Monat und die Vormonate in der Historie macht eine Person höchstens ihren
  gewohnten Nachtanteil, dazu die eingestellten Nächte. Fehlende Nächte holt sie nicht nach, ein Monat ganz ohne
  Nacht ist in Ordnung. Die Nachtdienste deckt weiter der Bedarf. 1 Monat heißt: jeder Monat für sich, nach oben
  und nach unten, wie bis Version 0.28.
- **Fehlende Nächte aus den Vormonaten nachholen** (Standard aus): Eingeschaltet zählen auch zu wenige Nächte über
  die Monate. Wer in den Vormonaten weniger Nächte hatte als gewohnt, bekommt sie in diesem Monat nachgeholt; mit 0
  Nächten Toleranz genau wie in Version 0.28.
- Ist „Wie bisher“ gewählt und das Gewicht von **Gewohnte Verteilung** 0, warnt die Seite: Personen mit gewohnter
  Verteilung hätten dann keine Regel für Nachtdienste.
- **Wann ändern:** „Gleichmäßig“, wenn die Nächte bewusst neu verteilt werden sollen, etwa nach einer neuen
  Vereinbarung. Personen mit hohem Nachtanteil bekommen dann weniger, andere mehr.

Darunter die Ziele, jedes mit seinen Werten und einer **Wichtigkeit**:

| Ziel | Werte (Standard) | Was es bewirkt |
|---|---|---|
| Dienstblöcke | Blöcke von 2 bis 4 Tagen | Dienste in Blöcken dieser Länge, ohne einzelne freie Tage dazwischen |
| Wechsel zwischen Tag und Nacht | nach der letzten Nacht eines Blocks 2 freie Tage vor einem Dienst am Tag, vor der ersten Nacht 0; Nächte in Blöcken von 2 bis 4 Nächten | Nächte liegen in Blöcken, danach kommt Erholung, und eine Person wechselt selten zwischen Tag und Nacht |
| Wünsche | höchstens 6 je Person und Monat | so viele Wünsche je Person zählen, die ersten nach Datum |
| Faire Verteilung | über die letzten 3 Monate | Wochenenden, Feiertage, fair verteilte Dienste und Nächte gleichmäßig verteilen |
| Stunden treffen | Toleranz beim Ziel 8 Stunden, höchstens 10 % über dem Soll (beim festen Anteil über dem Ziel), Stundenkonto ausgleichen bis Ende des Kalenderhalbjahrs (fester Anteil 25 % je Monat als Alternative), Minus am Halbjahresende verfällt | geplante und angerechnete Stunden nahe am Ziel; die Obergrenze ist ein Regelverstoß |
| Besetzung nahe am Mindestbedarf | keine Werte | wo eine Höchstbesetzung mehr erlaubt, möglichst nur so viele Personen wie der Mindestbedarf |
| Gewohnte Schichten | selten ist eine Schicht mit weniger als 5 % der Dienste ihres Bereichs in der Historie | die Planung nimmt die Schichten, die in der Historie die meisten Dienste hatten, und meidet die seltenen |
| Gewohnte Schichten je Person | Gewohnheit aus den letzten 4 Monaten | jede Person bei den Schichten und vor allem den Dienstlängen, die sie in diesen Monaten gearbeitet hat |
| Familienregeln | keine Werte | die persönlichen Regeln der Personen einhalten, wenn es geht |

- **Toleranz beim Ziel** (Standard 8 Stunden, bis 0.29.0 0 Stunden; 0 bis 40): So viele Stunden über oder unter dem Ziel zählen bei
  **Stunden treffen** nicht. Mehr gibt etwas längere Blöcke, aber auch mehr Stunden über dem Mindestbedarf, weil
  dann auch Stunden über dem Ziel nichts kosten. **Wann ändern:** wenn Blöcke wichtiger sind als genaue Stunden.
- **Besetzung nahe am Mindestbedarf** (ab 0.29.0): Wo der Bedarf eine Höchstbesetzung über dem Minimum hat, etwa
  aus der Historie, plant das Programm möglichst nur das Minimum ein. Jede Personenstunde darüber kostet (Regel
  **Besetzung über dem Mindestbedarf**, Gewicht 8000, bis 0.32.0 2000). Über der Höchstbesetzung ist es immer eine Überbesetzung.
  **Wann ändern:** „mehr“, wenn Pläne deutlich mehr Stunden haben als der Mindestbedarf; „weniger“, wenn Blöcke
  wichtiger sind.
- **Gewohnte Schichten** (ab 0.30.0): Die Übernahme aus einer Erweiterung schreibt zu jeder Schicht ihren Anteil an den
  Diensten ihres Bereichs in den Monaten der Historie (unter **Stammdaten** in der Spalte **Anteil in der Historie** der
  Schichten). Eine Schicht mit weniger als **Seltene Schicht unter (%)** (Standard 5) gilt als selten, und jeder Dienst
  darauf kostet (Regel **Gewohnte Schichten**, Gewicht 300), je seltener, desto mehr. So plant das Programm wie die
  Planerinnen und Planer mit wenigen, meist langen Schichten statt mit vielen kurzen Varianten. Von Hand ist jede
  Schicht möglich. Ohne Anteile (ohne Übernahme) gilt jede Schicht als gewohnt. **Wann ändern:** „mehr“ oder eine höhere
  Schwelle, wenn Pläne noch viele selten genutzte Schichten haben; „weniger“, wenn Blöcke oder Stunden wichtiger sind.
- **Gewohnte Schichten je Person** (ab 0.31.0): Die Übernahme aus einer Erweiterung zählt je Person die Dienste der
  Historie je Schicht und je Länge, ab 0.35.0 auch je Monat (auf der Seite der Person unter **Gewohnte Schichten der
  Person**). Gewohnt ist, was die Person in den letzten Monaten vor dem Planungsmonat gearbeitet hat: **Gewohnheit aus
  den letzten … Monaten** (Standard 4, 1 bis 12). Ein Dienst auf einer Schicht, die die Person darin nicht hatte, kostet
  (Regel **Ungewohnte Schicht**, Gewicht 30000), ein Dienst in einer Längenklasse, die sie darin nicht hatte, mehr
  (Regel **Ungewohnte Dienstlänge**, das doppelte Gewicht 50000), in einer seltenen Länge halb so viel. Selten ist eine
  Länge mit weniger als 25 % der Dienste der Person darin (ab 0.59.0, einstellbar von 0 bis 25 %; 0: ein Dienst macht
  sie gewohnt). So bekommt etwa,
  wer zuletzt meist 10 Stunden gearbeitet hat, keine 12-Stunden-Dienste, auch wenn er vor einem Jahr welche oder
  zuletzt einen in Vertretung hatte. Personen ohne diese Zahlen betrifft das nicht; mit
  weniger als 10 Diensten in diesen Monaten kostet nur ein Dienst, der länger ist als alle darin; ohne Dienst darin
  (etwa nach einer langen Abwesenheit) zählt die ganze Historie, ebenso nach einer Übernahme vor 0.35.0, die keine
  Monate kennt. Die Dienste schreibt nur die Übernahme: Am besten vor jedem Planungsmonat neu einlesen und übernehmen,
  sonst fehlen die jüngsten Monate. Von Hand ist jede Schicht möglich. **Wann ändern:** „mehr“, wenn Personen noch oft
  Schichten oder Längen bekommen, die sie nicht kennen; „weniger“, wenn Blöcke oder Stunden wichtiger sind; mehr Monate,
  wenn Personen Schichten im Wechsel über ein halbes Jahr arbeiten.
- **Ausgleich des Stundenkontos:** Standard ist **bis Ende des Kalenderhalbjahrs**. Am Ende jedes Halbjahrs soll
  das Stundenkonto bei 0 stehen, denn über das Halbjahr sind die vereinbarten Stunden geschuldet, bei Teilzeit
  die Stunden laut Vertrag. Jeder Monat gleicht seinen Teil aus: Ziel = Soll minus Stundenkonto geteilt durch die
  Monate, die im Halbjahr noch bleiben. Im Jänner und im Juli beginnt das Konto bei 0. Was am Halbjahresende
  übrig war, wird außerhalb des Plans abgerechnet; die Personenseite zeigt es als **Abgerechnet Ende
  Vorhalbjahr**. Beispiel, eine Person mit 168 h Soll in jedem Monat:

  | Monat | Konto vorher | Monate übrig | Ziel | geplant | Konto danach |
  |---|---|---|---|---|---|
  | Jänner | 0 h | 6 | 168 h | 180 h | +12 h |
  | Februar | +12 h | 5 | 165,6 h | 165,6 h | +9,6 h |
  | März | +9,6 h | 4 | 165,6 h | 160 h | +1,6 h |
  | April | +1,6 h | 3 | 167,5 h | 167,5 h | +1,1 h |
  | Mai | +1,1 h | 2 | 167,5 h | 172 h | +5,1 h |
  | Juni | +5,1 h | 1 | 162,9 h | 162,9 h | 0 h |

  Wer den Zielen folgt, kommt am Ende auf 0; im Juni ist der ganze Rest dran. Das Ziel geht dabei höchstens bis Soll plus 10 % (die Obergrenze) und nicht
  unter 0 h; was nicht hineinpasst, zeigt die Seite **Prüfen** unter **Stundenkonto: Rest passt nicht in den
  Monat**, kein Regelverstoß. **Minus ins nächste Halbjahr mitnehmen:** aus (Standard), dann verfällt ein Minus
  am Halbjahresende; ein, dann beginnt das neue Halbjahr damit. Ein Plus kommt nie mit.
  Die Alternative **mit festem Anteil je Monat** zieht jeden Monat denselben Anteil des Kontos ab (Standard 25 %:
  ein Viertel), das Konto läuft über das Halbjahr hinaus weiter. Bei gleitender Durchrechnung gilt immer der feste
  Anteil.
- **Höchstens über dem Soll:** Mit 10 % darf eine Person mit Soll 120 h bis 132 h bekommen (beim festen Anteil des Stundenkontos gilt das Ziel statt des Solls). Höher: mehr Spielraum
  für den Bedarf. Niedriger: Stunden bleiben enger am Ziel, eher Lücken.

**Wichtigkeit:** **weniger**, **normal** oder **mehr** setzt die Gewichte der Regeln dieses Schwerpunkts auf das 0,5-, 1-
oder 2-Fache ihres Standards, bei der fairen Verteilung auf das 0,25-, 1- oder 4-Fache. Wurde ein Gewicht des Schwerpunkts
unter **Erweitert** von Hand geändert, steht dort **angepasst**; die Wahl einer Wichtigkeit überschreibt diese
Gewichte wieder. Was eine Wichtigkeit in der Praxis ändert und wie sicher das ist, steht je Ziel in
[regeln.md](../regeln.md#qualität). Kurz: Sie verschiebt nur die Qualitätsregeln gegeneinander; Regelverstöße und
Lücken gehen immer vor. Gemessen ist die Wirkung bisher nur für die faire Verteilung, und dort ist sie
klein.

**Wann ändern:** wenn ein Plan in einer Richtung auffällt, zum Beispiel viele unerfüllte Wünsche (Wünsche auf
„mehr“), zu viele kurze Blöcke (Dienstblöcke auf „mehr“) oder zu viele Wechsel zwischen Tag und Nacht (Wechsel
zwischen Tag und Nacht auf „mehr“). Danach neu planen und die Zahlen über dem Plan vergleichen.

**Wechsel zwischen Tag und Nacht** im Einzelnen:

- **Freie Tage nach Nächten** (Standard 2, 0 bis 4): nach der letzten Nacht eines Blocks so viele freie Tage,
  bevor wieder ein Dienst am Tag kommt. Abwesenheiten und Ersatzruhe zählen als frei.
- **Freie Tage vor der ersten Nacht** (Standard 0, 0 bis 4): nach Tagdiensten vor der ersten Nacht. 0 erlaubt
  Tag direkt auf Nacht; das ist Vorwärtsrotation.
- **Kürzester Nachtblock** und **Längster Nachtblock** (Standard 2 und 4 Nächte): Eine einzelne Nacht oder fünf
  Nächte hintereinander kosten. Ein Block am Monatsende darf im nächsten Monat weitergehen.
- Jeder Wechsel zwischen Nacht und Dienst am Tag kostet außerdem, auch über freie Tage hinweg (Regel
  **Wechsel zwischen Tag und Nacht** unter Erweitert, Gewicht 30 000; 0 schaltet das ab). Eine Person mit kleinem
  gewohntem Nachtanteil bekommt dadurch eher gar keine Nacht als eine einzelne.
- 0 freie Tage oder Gewicht 0 schaltet die jeweilige Regel aus.

## Gesetz und Betriebsvereinbarung

![Gesetz und Betriebsvereinbarung nach Ändern](../screenshots/regeln-gesetz.png)

Grenzen aus Kollektivvertrag und Betriebsvereinbarung. Sie gelten immer; ein Plan, der sie verletzt, hat
Regelverstöße. Die Seite zeigt sie als Text; erst **Ändern** macht die Felder bearbeitbar. Nur ändern, wenn sich
die Vereinbarung ändert.

| Feld | Standard | Bedeutung |
|---|---|---|
| Tägliche Ruhezeit (h) | 11 | Ruhe zwischen zwei Diensten; nicht unter 11 einstellbar |
| Wöchentliche Ruhezeit (h) | 42 | Ruhe am Stück je Kalenderwoche |
| Höchstdauer eines Dienstes (h) | 12 | kein Dienst länger |
| Höchstarbeitszeit je Woche (h) | 60 | Stunden je Kalenderwoche |
| Durchschnittliche Wochenarbeitszeit bei Vollzeit (h) | 46,16 | Obergrenze des Wochenschnitts für alle |
| Durchrechnung | je Kalenderhalbjahr | Zeitraum des Wochenschnitts: je Kalenderhalbjahr (Jänner bis Juni, Juli bis Dezember) oder gleitend über den Durchrechnungszeitraum |
| Durchrechnungszeitraum (Wochen) | 52 | nur bei gleitender Durchrechnung; mindestens 7 eintragen, bei 1 bis 6 Wochen zählt kein Vormonat und der Schnitt wird nie zum Regelverstoß |
| Spielraum über den eigenen Wochenstunden (%) | 10 | eigene Grenze des Wochenschnitts: Wochenstunden plus dieser Anteil, höchstens der Vollzeitschnitt; 0 = genau die Wochenstunden |
| Freie Sonntage je Monat | 2 | Sonntage ohne Dienst je Person und Kalendermonat; 0 schaltet die Regel aus |
| Frei mitten in einer Abwesenheit | ja | ein Feiertag, Samstag oder Sonntag zwischen zwei Werktagen mit Urlaub, Krankenstand oder Zeitausgleich bekommt keinen Dienst |
| Feiertagsdienst ergibt Ersatzruhe | ja | ein Dienst an einem Feiertag bringt einen Ersatzruhetag |
| 24. und 31. Dezember frei ab | leer (aus) | Kollektivvertrag (freie Tage): ab diesem Monat sind der 24. und der 31. Dezember frei. Von Montag bis Freitag senken sie das Soll wie ein Feiertag, Urlaub an ihnen schreibt nichts gut; die Seite einer Person zeigt die Stunden ihrer Dienste an diesen Tagen als **Ersatz 24./31.12.** Bedarf, Feiertage und Ersatzruhe bleiben gleich; nur für freie Tage zwischen Abwesenheiten zählen die beiden Tage wie Feiertage. Wirkt nur im Dezember, ein späterer Monat ab dem nächsten Dezember; geplante Dezember ab dem Monat werden veraltet |

**Wochenschnitt:** Jede Person wird an ihrem eigenen Vertrag gemessen. Mit 10 % Spielraum darf eine Person mit
20 Wochenstunden im Schnitt des Durchrechnungszeitraums 22 Stunden arbeiten, mit 40 Wochenstunden 44, nie mehr
als 46,16. Standard ist die Durchrechnung je Kalenderhalbjahr: Im März zählen Jänner, Februar und März, im Juli
nur der Juli. Ein Regelverstoß ist der Schnitt erst, wenn die Historie alle Vormonate des Zeitraums enthält; die
Personenseite zeigt den Schnitt und die eigene Grenze.

**Frei mitten in einer Abwesenheit:** Ist der Mittwoch ein Feiertag und hat die Person Montag, Dienstag, Donnerstag
und Freitag Urlaub, bleibt der Mittwoch frei. Ebenso das Wochenende zwischen zwei Urlaubswochen; nach einer
einzelnen Urlaubswoche bleibt das Wochenende planbar. Ein Feiertag ist auch frei, wenn die Person an allen
anderen Werktagen seiner Woche abwesend ist, etwa am Pfingstmontag bei Urlaub von Dienstag bis Freitag. Soll und Stundenkonto ändern sich dadurch nicht. Einzelheiten
in den [Planungsregeln](../regeln.md).

Die Höchststunden im Monat stehen hier als Text („Im Monat höchstens 10 % über dem Soll, beim festen Anteil über dem Ziel“), eingestellt werden sie
beim Ziel **Stunden treffen**.

## Erweitert

Der Abschnitt öffnet sich über **anzeigen** und schließt sich über **ausblenden**. Im Druck ist er offen.

> **Für den Anfang überspringen:** Die Schwerpunkte der Planung oben reichen fast immer; die einzelnen Gewichte sind für
> Fortgeschrittene.

![Erweitert: Nachtzeit und Gewichte](../screenshots/regeln-erweitert.png)

Zugeklappt. Darin:

**Gründlichkeit:** wie lange die Planung nach einem besseren Plan sucht.

| Wahl | Schritte | Dauer mit etwa 150 Personen | Wann |
|---|---|---|---|
| schnell | 250 000 | etwa 2 Minuten | zum Ausprobieren; so plante Dispofold bis Version 0.27 |
| normal (Standard) | 1 000 000 | etwa 7 Minuten | für den Monatsplan |
| gründlich | 3 000 000 | etwa 20 Minuten | wenn der Plan noch besser werden soll, etwa über Nacht |
| sehr gründlich | 10 000 000 | etwa 35 bis 80 Minuten | für den endgültigen Plan eines Monats |

Ausnahme Demodaten: Solange „normal“ eingestellt ist, plant **Planen** die mitgelieferten Demodaten mit den
250 000 Schritten von „schnell“, damit ein Rundgang mit den Demodaten nicht sieben Minuten wartet; eine eigene
**Schrittzahl** (siehe [Eigene Planungswerte](planen.md#eigene-planungswerte)) oder eine andere Gründlichkeit gilt wie sonst. Eigene Daten plant es immer mit der eingestellten
Gründlichkeit.

Die Dauer hängt vom Rechner und von der Größe des Monats ab, mit weniger Personen ist sie kürzer. Die Zahl der
Schritte hängt nicht davon ab: Gleiche Daten, gleicher Startwert und gleiche Gründlichkeit ergeben denselben
Plan. Das Zeitlimit jeder Stufe ist nur ein Sicherheitsnetz, bei „sehr gründlich“ 2 Stunden. Endet eine Planung
doch am Zeitlimit, bevor sie ihre Schritte gemacht hat, meldet der Dienstplan **Zeitgrenze erreicht**: Der Plan hängt
dann vom Rechner ab, derselbe Startwert ergibt auf einem anderen Rechner einen anderen Plan. Während die Planung läuft, zeigt die Zeile über dem Plan, wie lange sie schon rechnet und vor wie vielen
Sekunden sie zuletzt einen besseren Plan gefunden hat.

**Nachtzeit:** wann ein Dienst als Nacht zählt.

| Feld | Standard |
|---|---|
| Nachtzeit Beginn | 22:00 |
| Nachtzeit Ende | 06:00 |
| Mindeststunden in der Nachtzeit | 2 (so viele Stunden eines Dienstes müssen in der Nachtzeit liegen) |

**Alle Regeln mit Beschreibung,** nach Qualität, Regelverstoß und Bedarf. Die Gewichte der Qualitätsregeln sind
Zahlenfelder (ganze Zahlen ab 0) mit dem Standardwert daneben und **Zurücksetzen**; bei den Regeln eines
Schwerpunkts steht, zu welchem sie gehören. Die Standardgewichte:

| Regel | Standard | Schwerpunkt |
|---|---|---|
| Stunden treffen | 20 | Stunden treffen |
| Besetzung über dem Mindestbedarf | 8000 (bis 0.32.0: 2000) | Besetzung nahe am Mindestbedarf |
| Fairness Nachtdienste, Wochenenden, Feiertage | je 3 | Faire Verteilung |
| Fairness fair verteilte Dienste | 2 | Faire Verteilung |
| Wünsche | 300 | Wünsche |
| Dienstblöcke | 36000 (bis 0.30.0: 18000) | Dienstblöcke |
| Einzelne freie Tage | 60000 (bis 0.30.0: 30000) | Dienstblöcke |
| Abstand zwischen Tag und Nacht | 20000 (bis 0.30.0: 10000) | Wechsel zwischen Tag und Nacht |
| Wechsel zwischen Tag und Nacht | 60000 (bis 0.30.0: 30000) | Wechsel zwischen Tag und Nacht |
| Nachtblöcke | 12000 (bis 0.30.0: 6000) | Wechsel zwischen Tag und Nacht |
| Familienregel | 800 | Familienregeln |
| Gewohnte Schichten | 300 | Gewohnte Schichten |
| Ungewohnte Schicht | 30000 | Gewohnte Schichten je Person |
| Ungewohnte Dienstlänge | 50000 (bis 0.58: 100000) | Gewohnte Schichten je Person |
| Gewohnte Verteilung | 25 (bis 0.29.0: 100) | keines |
| Vorrang im Bereich | 10 | keines |
| Vorrang im Bereich, streng | 20000, fest | keines |
| Vorwärtsrotation | 500 | keines |
| Ganze Wochenenden frei | 300 | keines |
| Ersatzruhe abbauen | 500 | keines |
| Abwechslung Dienste | 5 | keines |
| Abwechslung Bereiche | 1 | keines |
| Dienst nur von Hand | 1000, fest | keines |

Die Zahlen sind nur im Verhältnis zueinander wichtig, nicht für sich. Das Gewicht von **Dienst nur von Hand**
ist fest: Solche Dienste plant das Programm ohnehin nie selbst ein. Ebenso das von **Vorrang im Bereich, streng**
([Vorrang im Bereich](stammdaten.md#vorrang-im-bereich)). Regeln der Gruppen Regelverstoß und Bedarf
haben kein Gewicht. **Wann ändern:** selten, und nur eine Regel auf einmal; meist reicht die Wichtigkeit eines
Schwerpunkts. Ein Gewicht 0 schaltet eine Regel aus.

Die Beschreibungen der Regeln nennen die eingestellten Werte. Regeln, die mit einer älteren Version gespeichert
wurden, laden unverändert; ohne Einstellung der Nachtdienste gilt „Wie bisher“. Ausnahme ab Version 0.28: Stehen
die Gewichte von **Dienstblöcke** und **Einzelne freie Tage** noch auf den alten Standards (6000 und 10000, oder
beide auf derselben Wichtigkeit davon), bekommen sie beim ersten Laden die heutigen (36000 und 60000, oder
dieselbe Wichtigkeit davon). Von Hand gesetzte Gewichte bleiben. Die neuen Regeln und die Gründlichkeit beginnen mit
ihrem Standard. Ebenso ab Version 0.29: Stehen die drei Gewichte des Schwerpunkts **Wechsel zwischen Tag und Nacht** noch
auf einer Wichtigkeit von 0.28 (normal: 10000, 3000 und 6000), bekommt **Wechsel zwischen Tag und Nacht** den neuen
Standard von 0.29 (30000) auf derselben Wichtigkeit. Die neue Regel **Besetzung über dem Mindestbedarf**, die Toleranz beim
Ziel und die Einstellungen zum Nachtanteil beginnen mit ihrem Standard. Ebenso ab Version 0.31: Stehen
**Dienstblöcke** und **Einzelne freie Tage** noch auf einer Wichtigkeit von 0.30 (normal: 18000 und 30000),
bekommen sie das Doppelte auf derselben Wichtigkeit (normal: 36000 und 60000); ebenso die drei Gewichte des Schwerpunkts
**Wechsel zwischen Tag und Nacht** (normal: 10000, 30000 und 6000 werden 20000, 60000 und 12000). Die neuen Regeln **Ungewohnte
Schicht** und **Ungewohnte Dienstlänge** beginnen mit ihrem Standard. Ebenso ab Version 0.33: Steht **Besetzung über
dem Mindestbedarf** noch auf einer Wichtigkeit von 0.32 (normal: 2000), bekommt die Regel das Vierfache auf derselben
Wichtigkeit (normal: 8000).
