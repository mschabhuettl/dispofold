# Übernahme aus Schichtplaner 5

Die Erweiterung **Schichtplaner 5** liest einen Datenordner von Schichtplaner 5 und übernimmt daraus Stammdaten,
Abwesenheiten, die Dienste der letzten Monate als Historie, Feiertage und den Bedarf in Dispofold. Den Ordner liest
sie nur; in Schichtplaner 5 ändert sich nichts. Den Weg Schritt für Schritt beschreibt
[Echte Daten aus Schichtplaner 5](plugin-sp5-echte-daten.md).

> „Schichtplaner 5“ ist eine Marke ihres Inhabers. Diese Erweiterung ist ein unabhängiges Projekt und steht in
> keiner Verbindung zum Hersteller von Schichtplaner 5.

## Einschalten und einstellen

1. Unter [Einstellungen → Erweiterungen](erweiterungen.md#einschalten-und-ausschalten) die Erweiterung
   **Schichtplaner 5** einschalten. Ihre Karte sagt dann „Ordner und Zuordnung stehen unter Daten übernehmen, die
   Optionen und die Zuordnung im Detail unter Einstellungen → Für Fachleute.“; **Einrichten** öffnet **Daten
   übernehmen** mit der Quelle **Schichtplaner 5**.
2. Dort in den Schritten (siehe [Einlesen und Übernehmen](plugin-sp5-uebersicht.md)):
   - **Ordner:** der Datenordner (mit `5EMPL.DBF` und den anderen Tabellen); gewählt ist er gleich gespeichert. Am
     Server sind nur die Ordner wählbar, die die IT freigegeben hat (siehe [Betrieb](../betrieb.md#erweiterungen));
     am eigenen Rechner öffnet **Ordner wählen …** den Ordnerdialog.
   - **Zuordnung:** welche Schichten, Gruppen und Abwesenheiten zu welchen Bereichen gehören. **Vorschläge
     annehmen** nimmt die Vorschläge aus dem Ordner an; den ganzen Editor hat
     [Einstellungen → Für Fachleute → Zuordnung](plugin-sp5-zuordnung.md).
   - **Optionen** unter **Einstellungen → Für Fachleute → Einlesen**: wie das Einlesen rechnet. Jede hat ein „i“ mit der Erklärung und einem Beispiel; die
     Standardwerte passen meist. Oben stehen die, die man kennen sollte; die übrigen stehen unter **Erweitert**.
     Die wichtigste ist **Bereiche einer Person aus** (siehe unten). Eine Änderung wird gleich gespeichert und
     gilt für jedes weitere Einlesen.
3. Ausschalten der Erweiterung behält Ordner, Zuordnung und Optionen.

| Einstellung | Standard |
|---|---|
| Monate Historie | 12 |
| Bereiche einer Person aus | Historie, Gruppen als Reserve (bei Einstellungen aus einer Version vor 0.25.0: Gruppen) |
| Bereich aus der Historie ab … Diensten | 3 |
| Bedarf | aus der Historie |
| Höchstbesetzung aus der Historie | übliche Spitze (9 von 10 Tagen) |
| Bedarf neuer Bereiche aus den letzten Monaten | an (bei Einstellungen aus einer Version vor 0.43.0: wie dort gespeichert, ohne gespeicherten Wert aus) |
| Erweitert: Bei Gruppen: Bereiche aus der Historie ab … Diensten dazu | leer (aus) |
| Erweitert: Schichten seltener als … Dienste nur von Hand | leer (aus) |
| Erweitert: Gewohnte Verteilung übernehmen, ab … Diensten | an, 10 |
| Erweitert: Ausgeblendete Schichten mit Diensten in den … Monaten davor | 3 |
| Erweitert: Bereiche ohne Dienst in den letzten … Monaten nur von Hand | 6 (bis 0.58.0: 3; gespeicherte Einstellungen behalten ihren Wert) |
| Erweitert: Neue Bereiche: Vergleich mit den letzten … Monaten | 3 |
| Erweitert: Nachtschichten automatisch fair verteilen | aus |

**Bereiche einer Person aus** sagt, in welchen Bereichen eine Person geplant werden kann:

- **Gruppen:** alle Bereiche ihrer Gruppen in Schichtplaner 5, auch wenn sie dort nie Dienst hatte. So rechnet
  auch `sp5_export.py`. Mit **Bei Gruppen: Bereiche aus der Historie ab … Diensten dazu** kommen Bereiche dazu, in
  denen sie in der Historie genug Dienste hatte.
- **Historie:** nur die Bereiche, in denen sie in der Historie mindestens so viele Dienste hatte wie bei **Bereich
  aus der Historie ab … Diensten** eingestellt (Standard 3), auch ohne passende Gruppe.
- **Historie, Gruppen als Reserve** (empfohlen): wie „Historie“; die übrigen Bereiche ihrer Gruppen bleiben, aber
  als „nur von Hand“: Dispofold plant die Person dort nicht von selbst, man kann sie von Hand einsetzen. Auf der
  Seite der Person und unter **Personen → Bereiche** steht das als Zustand des Bereichs, nicht als Liste von
  Einschränkungen.

Wer in keinem Bereich auf die Zahl kommt, etwa weil neu oder mit sehr wenigen Diensten, behält bei „Historie“ und
„Historie, Gruppen als Reserve“ die Bereiche seiner Gruppen. Beispiel: Wer in einer Gruppe für Annahme und
Disposition ist und in der Historie 10 Dienste in der Annahme und keinen in der Disposition hatte, bekommt bei
„Gruppen“ beide Bereiche, bei „Historie“ nur die Annahme und bei „Historie, Gruppen als Reserve“ die Annahme und
die Disposition nur von Hand. Die Seite der Person zeigt neben jedem Bereich, woher er kommt
(„Gruppe …“, „Historie: 10 Dienste“) und ob er nur von Hand ist.

**Höchstbesetzung aus der Historie** (ab 0.29.0) gilt nur für den Bedarf aus der Historie. Die Mindestbesetzung je
Bereich, Tagesart und Uhrzeit ist die Besetzung, die an der Hälfte der gleichen Tage mindestens Dienst hatte (der
Median). Die Höchstbesetzung ist bei **übliche Spitze** (Standard, wie `sp5_export.py`) die Besetzung, die an 9 von
10 solchen Tagen erreicht wurde; bis dahin ist mehr Besetzung erlaubt, und die Regel „Besetzung über dem
Mindestbedarf“ hält sie klein. Bei **wie Minimum** ist jede Person über dem Minimum eine Überbesetzung. Zu Zeiten
mit Minimum 0 schreibt der Import keine Höchstbesetzung (sonst wäre jeder Dienst an den Rändern täglich eine
Überbesetzung). In Bedarf, den eine Korrektur ersetzt hat (auch von Hand geänderter Bedarf bei einer Übernahme ohne
„Änderungen behalten“), bekommt ein Fenster mit Minimum über 0 das Maximum wie das Minimum, eines mit Minimum 0
behält das Maximum der Korrektur: keines bleibt keines, eine ausdrückliche 0 bleibt 0. Gemessen am großen synthetischen Monat plant „wie Minimum“ nicht weniger, sondern mehr
Stunden (24 % statt 21 % über dem Minimum, „schnell“), alles darüber als Überbesetzung. Einstellungen aus einer Version davor behalten „übliche Spitze“.

**Mindestbesetzung aus der Historie** (ab 0.59.0) gilt ebenfalls nur für den Bedarf aus der Historie und sagt, wie
die Mindestbesetzung gezählt wird:

- **je Dienstplatz (neu)**, Standard für neue Einstellungen: Ein Dienstplatz fasst die Dienste zusammen, die
  einander an den gleichen Tagen (etwa allen Montagen) ablösen: zu ähnlicher Zeit und selten am selben Tag, etwa ein
  Tagdienst, der mal um 7:00, mal um 7:20 beginnt. Der Tagdienst und der Nachtdienst danach sind zwei Dienstplätze.
  Besetzt sein muss eine Uhrzeit nur so oft, wie Dienstplätze sie an der Hälfte der Tage ganz abgedeckt haben;
  seltene Dienste eines Platzes zählen dabei nicht mit. Beginnt der Tagdienst etwa gleich oft um 7 und um 8 Uhr,
  muss von 7 bis 8 Uhr niemand da sein: Dort kann jemand Dienst haben, muss aber nicht (bis zur Höchstbesetzung).
  Zwei Dienste, die einander an allen Tagen ablösen und sich zeitlich überschneiden (etwa 6:00 bis 14:00 und 10:00
  bis 18:00, an je der Hälfte der Tage), zählen als Wechsel: Besetzt sein muss nur die gemeinsame Zeit (10:00 bis
  14:00), nie etwas, das kein einzelner Dienst abdeckt; der Rest steht unter „auf 0 gefallen (zu prüfen)“.
  Die Mindestbesetzung ist nie höher als je Abschnitt, die Höchstbesetzung bleibt gleich. Bei weniger als 4 gleichen
  Tagen in der Historie gilt je Abschnitt.
- **je Abschnitt (alt)**, wie bis 0.58: jeder Zeitabschnitt für sich. Versetzte Dienste verschiedener Tage ergeben so
  zusammen eine Mindestbesetzung, die nur ein längerer Dienst abdeckt. Einstellungen aus einer Version davor behalten
  diese Art, bis jemand sie umstellt.

Beide Arten rechnet jedes Einlesen. Das Ergebnis zeigt sie unter **Mindestbesetzung aus der Historie** nebeneinander,
je Bereich in Personenstunden über die Tagestypen (je ein Tag), etwa „Annahme: 90 je Abschnitt, 72 je Dienstplatz“
(erfundene Zahlen), und nennt in der Spalte **auf 0 gefallen (zu prüfen)** die Zeiten, wo je Abschnitt jemand da sein
musste, je Dienstplatz aber niemand, etwa „Sa 19:00–21:00“. Dort war an etwa der Hälfte der Tage ein Dienst ganz darüber, aber
meist nicht jedes Mal derselbe: an den Rändern versetzter Dienste, bei zwei Diensten gleicher Länge, die sich
abwechseln, oder wo an manchen Tagen nur ein kürzerer Dienst stand. Wer dort eine Mindestbesetzung will, setzt sie unter **Stammdaten → Bedarf** von Hand; sie
bleibt bei jeder Übernahme erhalten, solange der Bereich nicht ausdrücklich neu aus der Historie eingelesen wird.

**Bedarf nach Mitternacht** (ab 0.81.0): Ein Nachtdienst zählt im Bedarf aus der Historie zu dem Tag, an dem er
beginnt. Ändert sich die Besetzung im Lauf der Nacht, etwa von 23:00 bis 5:00 eine Person und von 5:00 bis 7:00 keine
bis eine, dann schreibt der Import die Zeit nach der Änderung als eigenes Fenster am Folgetag, mit genau der Mindestbesetzung
der Historie und der Höchstbesetzung nach der Option **Höchstbesetzung aus der Historie**. Bis 0.80 begannen alle Fenster einer Nacht vor Mitternacht, und die
Höchstbesetzung vor der Änderung war dadurch oft um eine Person zu hoch. Bei der ersten Übernahme mit 0.81.0 nennen
Vorschau und Vergleich deshalb solche Bereiche einmal mit geändertem Bedarf. Ein Bereich mit von Hand geändertem
Bedarf behält seine bisherigen Fenster.

**Bedarf neu aus der Historie für einen bestehenden Datensatz:** Unter **Einstellungen → Für Fachleute → Einlesen**
die Option auf **je Dienstplatz (neu)** stellen, neu einlesen und im Ergebnis die beiden Arten vergleichen. Die
nächste Übernahme gibt jedem Bereich, dessen Bedarf in Dispofold nie von Hand geändert wurde, still die neue
Ableitung. Ein Bereich mit von Hand geändertem Bedarf dagegen behält seinen ganzen bisherigen Bedarf, nicht nur die
geänderte Regel: Das Ergebnis nennt diese Bereiche unter **Mindestbesetzung aus der Historie**, jeden mit einem
Kästchen. Nur ein angekreuzter Bereich bekommt nach **Mit dieser Wahl neu einlesen** und der Übernahme den Bedarf aus
der Historie, auch mit „Änderungen behalten“. Die Wahl gilt nur für diesen Lauf, für seine Vorschau und seine
Übernahme; ein neues Einlesen beginnt ohne Wahl, und eine spätere Änderung von Hand bleibt wieder. Alle anderen
Änderungen aus Dispofold, etwa an Personen, bleiben wie sonst.

**Neue Bereiche** (ab 0.32.0): Ein Bereich, den es erst seit einigen Monaten gibt, hat über die ganze Historie
gerechnet keinen Mindestbedarf. Beispiel: Die Disposition hat erst ab dem 9. von 12 Monaten Dienste, an den
Werktagen zu zweit; an mehr als der Hälfte der gleichen Tage der Historie hatte dort niemand Dienst, der Median ist
0, und der Plan ließe sie leer. Die Erweiterung rechnet deshalb den Bedarf aus der Historie ein zweites Mal, nur über
die letzten Monate (**Neue Bereiche: Vergleich mit den letzten … Monaten**, unter **Erweitert**, Standard 3, 0 heißt
aus; wirkt nur mit weniger Monaten als die Historie). Die Monate zählen vom letzten Monat mit Diensten zurück: endet
die Historie mit leeren Monaten, bleiben diese außen vor. Gibt das für einen Bereich an einem Wochentag einen
Mindestbedarf, die ganze Historie aber keinen, nennt ihn der Satz oben im Ergebnis
(„1 neuer Bereich mit Diensten erst seit 3 Monaten der Historie: Disposition (Mo, Di, Mi, Do, Fr); …“) und der Bericht im
Abschnitt **Neue Bereiche**. Mit **Bedarf neuer Bereiche aus den letzten Monaten** (Standard an) bekommt jeder
solche Bereich den Bedarf dieser Monate, so wie ihn ein Einlesen mit so vielen Monaten Historie ergäbe; die
anderen Bereiche behalten den Bedarf der ganzen Historie. Bedarf, den eine Korrekturdatei ersetzt hat, bleibt, und
solche Bereiche nennt der Bericht nicht. Mit der Höchstbesetzung „wie Minimum“ ist auch beim übernommenen Bedarf
das Maximum das Minimum. Ohne die Option bleibt der Bedarf, wie er war. Datensatz, Bericht als CSV und Warnungen nennen neue Bereiche nicht;
der Abschnitt im Bericht und der Satz oben stehen nur auf der Seite.

**Anteil jeder Schicht in der Historie:** (ab 0.30.0, ohne Option) Die Erweiterung zählt die Dienste der
Personen in den Monaten der Historie je Schicht (wie für die Bereiche aus der Historie, auch derer ohne Gruppe mit
Bereich) und schreibt jeder Schicht ihren Anteil an den Diensten
ihres Bereichs (`usage`, unter **Stammdaten → Schichten** in der Spalte „Anteil in der Historie“). Die Regel
**Gewohnte Schichten** meidet damit Schichten, die selten vorkamen. Ohne Historie oder in einem Bereich ohne solchen
Dienst bekommt keine Schicht einen Anteil; sie gelten dann alle als gewohnt.

**Dienste je Person in der Historie:** (ab 0.31.0, ohne Option) Aus denselben Diensten schreibt die Erweiterung
jeder Person mit Diensten in den Monaten der Historie, wie viele sie je Schicht und je Dienstlänge hatte
(`dutyHistory`, auf der Seite der Person unter **Gewohnte Schichten der Person**), ab 0.35.0 auch je Monat. Die Regeln
**Ungewohnte Schicht** und **Ungewohnte Dienstlänge** halten jede Person damit bei den Schichten und Längen der
letzten Monate vor dem Planungsmonat (unter Regeln **Gewohnheit aus den letzten … Monaten**, Standard 4; mit weniger
als 10 Diensten darin nur bei Längen bis zur längsten). Wer vor einem Jahr Dienste von 12 Stunden hatte, seither
nicht, gilt dafür nicht mehr als gewohnt. Nach einem Einlesen vor 0.35.0 fehlen die Monate; dann zählt die ganze
Historie, bis die Erweiterung neu einliest. Die Monate zählen vom Planungsmonat zurück; am besten vor jedem
Planungsmonat neu einlesen, sonst fehlen die jüngsten. Ohne Historie bekommt
niemand solche Zahlen. Das Programm kennt je Person nur gesperrte Schichten je Wochentag (übernommen als
Einschränkungen), keine Höchstlänge eines Dienstes und keine Qualifikation; die Kategorie einer Schicht ist dort ein
Recht der Benutzer, keine Eigenschaft der Mitarbeiter.

**Schichten seltener als … Dienste nur von Hand** braucht es mit „Historie, Gruppen als Reserve“ meist nicht:
Dort hat eine Person ohnehin nur die Bereiche ganz, in denen sie gearbeitet hat. Mit echten Daten zeigt sich:
Reserve und diese Option zusammen geben einer Person viele Zeilen mit Einschränkungen je Schicht; bleibt die Option leer,
hat jeder Bereich einer Person einen klaren Zustand (planbar oder nur von Hand) ohne lange Liste darunter. Die
Option bleibt deshalb unter **Erweitert** und ist leer.

Einstellungen aus einer Version vor 0.25.0 bleiben bei „Gruppen“, damit dasselbe Einlesen dasselbe ergibt; die
Option **Bei Gruppen: Bereiche aus der Historie ab …** wirkt nur dort. **Bereiche ohne Dienst in den letzten …
Monaten nur von Hand** gilt bei jedem Wert, für Bereiche, in denen jemand früher gearbeitet hat und zuletzt
nicht mehr.

Ohne die letzte Option wird eine Schicht nur fair verteilt, wenn ihre Schichtregel in der Zuordnung „Fair
verteilen: ja“ sagt; Nächte haben ohnehin ihre eigene Fairness-Regel. Eine Regel mit „ja“ oder „nein“ gilt immer
so.

## Übernehmen

Übernommen wird an einer Stelle: unter [Daten übernehmen](plugin-sp5-uebersicht.md) mit der Quelle
**Schichtplaner 5**. Jeden Monat: **Daten übernehmen** öffnen (die Quelle ist gemerkt, die Einrichtung fertig: die
[Kurzform](plugin-sp5-uebersicht.md#kurzform)), den Monat wählen, **Einlesen**, das Ergebnis und was die Planung
verhindert lesen, dann **Übernehmen**. **Änderungen aus Dispofold behalten** anhaken, wenn seit der
letzten Übernahme in Dispofold etwas an den Stammdaten geändert wurde; die Vorschau zeigt, was übernommen wird und wo
es Konflikte gibt (siehe [Daten und Korrekturdatei](daten.md#neuer-datensatz-änderungen-aus-dispofold-behalten)).

Die Korrekturen kommen von selbst: Die Erweiterung wendet die Korrekturdatei an, die Dispofold aus den Änderungen
seit der letzten Übernahme bildet, und vermerkt sie im Datensatz. Eine Datei `korrekturen.json` braucht es dafür
nicht mehr.

Den ganzen Weg mit Bericht, Zuordnung und Vergleich beschreibt [Ablauf](plugin-sp5-ablauf.md).

## Abwesenheiten auf Diensttagen

In Schichtplaner 5 bleibt ein geplanter Dienst stehen, wenn an seinem Tag eine ganztägige Abwesenheit
eingetragen wird. Die Erweiterung übernimmt solche Dienste nicht (der Bericht nennt sie, dazu eine Meldung unter **Zu prüfen**) und gibt
an der Abwesenheit auch keine Stunden mit. Die Gutschrift „Stunden des geplanten Dienstes“ einer Abwesenheitsart
(Seite Stammdaten) gilt deshalb nur für Abwesenheiten, die nach der Planung in Dispofold eingetragen werden;
übernommene Abwesenheiten zählen mit Wochenstunden / 5, und die Personenseite sagt das. Die Erweiterung lässt die
Gutschrift aller Arten beim Standard. Name, Farbe, **Senkt das Soll** und **Belastet das Stundenkonto** einer
eingelesenen Art, auch einer Ersatzruhe-Art, kommen bei jeder Übernahme aus dem Ordner; **Ganzer Kalendertag
geschützt** und **Gutschrift** bleiben, wie sie in Dispofold gesetzt sind.

Eine Abwesenheit mit Zeitspanne (`5ABSEN` mit `INTERVAL`, etwa ein paar Stunden Ersatzruhe oder Zeitausgleich) ist
kein freier Tag. In den eingelesenen Monaten übernimmt die Erweiterung sie deshalb nicht als Abwesenheit: keine
Gutschrift, kein Tag vom Saldo, kein gesperrter Tag. Eine Meldung unter **Zu prüfen** nennt ihre Zahl („… Abwesenheiten mit Zeitspanne
(5ABSEN INTERVAL) nicht als Abwesenheit übernommen“), ohne Namen. Stehen an einem Tag eine ganztägige Abwesenheit und
eine Zeitspanne, gilt die ganztägige, gleich in welcher Reihenfolge. In der Historie war eine Zeitspanne schon immer
keine Abwesenheit: der Dienst des Tages zählt dort mit. Ein Dienst auf einer ignorierten Schicht an so einem Tag wird
wie an jedem Tag ohne Abwesenheit zur Abwesenheit `EXT`. Der Kommandozeilen-Import rechnet wie `sp5_export.py` mit
einer ganztägigen Abwesenheit (siehe [Technik](plugin-sp5-technik.md)).

## Istplan und Sonderdienste

Von `5MASHI`, `5SPSHI` und `5ABSEN` zählt nur der Istplan: `TYPE` 1 ist der ursprüngliche Plan eines später
geänderten Eintrags (Krankmeldung, Tausch). Jeder Sonderdienst (`5SPSHI`) mit Schicht ist ein Dienst mit seinen
eigenen Zeiten aus `STARTEND` (alle Abschnitte, getrennt durch `;` oder Leerzeichen; ein Ende nicht nach dem Anfang
liegt am nächsten Tag) im Bereich seiner Schicht. Der geplante Dienst des Tages (`5MASHI` oder Zyklus) bleibt
daneben erhalten. Jeder zählt seine eigenen Minuten für die Stunden der Person und die Besetzung seines Bereichs im
Bedarf aus der Historie; gleichzeitige Minuten zählen einmal, beim Sonderdienst. Ein Sonderdienst auf einer Schicht,
die nicht übernommen wird (etwa eine Schulung), nimmt seine Zeiten (`STARTEND`, sonst die seiner Schicht) dem
geplanten Dienst weg: diese Minuten zählen nirgends, der geplante Dienst zählt nur den Rest, und ohne Rest ist er kein
Dienst des Tages. Der Datensatz kennt einen Dienst je
Person und Tag: der längste ist der Dienst des Tages (Dienste davor, Nächte, Wochenenden, Feiertage, Bereiche aus der
Historie).

Die Abwesenheitsart für Krankmeldungen ist markiert, damit Dispofold sie beim Eintragen einer Abwesenheit im
Dienstplan vorschlägt: die erste Art mit dem Code `K`, `KR`, `KS`, `KH` oder einem Namen, der mit „Krank“
beginnt, oder die erste aus dem Abschnitt **Krankmeldung** der [Zuordnung](plugin-sp5-zuordnung.md). Findet die
Erweiterung keine, warnt sie; die Art lässt sich dann unter Stammdaten, Abwesenheitsarten markieren.

## Für die IT

Wie sich die Erweiterung zum früheren Programm `sp5_export.py` verhält (gleiches Ergebnis, die gewollten
Unterschiede, die Optionen der Kommandozeile) und wie man das mit echten Daten prüft, steht unter
[Technik und Vergleich mit sp5-export](plugin-sp5-technik.md).
