# Bereiche, Schichten und Bedarf

Unter **Stammdaten** stehen die Daten, die für alle Monate gelten und sich selten ändern: Bereiche, Abwesenheitsarten,
Schichten, Bedarf und Feiertage. Sie kommen meist mit dem Datensatz aus dem Quellsystem. Personen haben eine eigene
Seite: [Personen](personen.md).

![Die Seite Stammdaten, nummeriert](../screenshots/stammdaten-teile.png)

Über den Tabellen nennt eine Zeile die Quelle der Daten (zum Beispiel „synthetic“ für die Demodaten) und wie viele
Personen, Bereiche und Schichten es gibt; **Personen bearbeiten** führt zur Liste der Personen. Jede Tabelle hat
dieselben Knöpfe:

1. **Neu** legt einen Eintrag an. Unter der Überschrift öffnet sich ein Formular.
2. **… filtern** (etwa **Bedarf filtern**) zeigt nur die Zeilen, in denen der eingegebene Text vorkommt.
3. **Bearbeiten** öffnet das Formular einer Zeile, **Entfernen** nimmt sie heraus (siehe
   [Entfernen](#entfernen)).

Es ist immer nur ein Formular offen. **Speichern** übernimmt die Änderung sofort, **Abbrechen** verwirft sie. Wer
die Seite mit einer nicht gespeicherten Änderung verlässt, wird ab 0.77.0 gefragt („Es gibt ungespeicherte Änderungen.
Trotzdem verlassen?“), ab 0.78.0 auch, wer ein anderes Formular öffnet oder einen Eintrag entfernt. Das
Programm prüft jede Änderung wie bei einer Übernahme: Ist etwas falsch, wird nichts gespeichert, und die Liste der
Fehler erscheint im Formular. Offene Monate, die eine Änderung betrifft, zeigen danach „Plan veraltet: neu
planen“. Während einer Planung sind Änderungen gesperrt, die den geplanten Monat betreffen.

Jedes **i** neben einem Feld erklärt es. Die Felder im Einzelnen:

## Bereiche

| Feld | Bedeutung |
|---|---|
| Code | kurzer Code des Bereichs, zugleich seine Id. Wird beim Anlegen eingegeben und lässt sich danach nicht ändern. |
| Name | wie der Bereich in Listen und im Plan heißt |
| Farbe | Farbe im Plan als `#RRGGBB`, zum Beispiel `#3A7BD5`; leer heißt ohne Farbe |

Ein Bereich lässt sich erst entfernen, wenn seine Schichten entfernt sind.

### Vorrang im Bereich

Soll in einem Bereich zuerst eingeplant werden, wer schon lange dabei ist oder eine bestimmte Funktion hat, legt der
Knopf **Vorrang** in der Zeile des Bereichs die Reihenfolge fest. Jeder Bereich hat seine eigene: Dieselbe Person kann
in einem Bereich vorne und in einem anderen hinten stehen.

![Das Formular Vorrang eines Bereichs, nummeriert](../screenshots/stammdaten-vorrang.png)

1. **Platz** eintragen oder mit den Pfeilen verschieben. Platz 1 kommt zuerst, gleiche Plätze sind eine Gruppe, in der
   Stunden und Wünsche entscheiden wie sonst. Wer keinen Platz hat, kommt zuletzt. Der Pfeil nach oben holt eine
   Person aus ihrer Gruppe nach vorne; steht sie allein auf ihrem Platz, kommt sie in die Gruppe davor.
2. **Vorschlag aus der Historie** füllt die Plätze aus den Diensten der Vormonate: zuerst, wer in mehr Monaten Dienste
   in diesem Bereich hatte, bei gleich vielen Monaten nach der Zahl dieser Dienste. Das ist ein Vorschlag zum
   Nachbessern, gespeichert wird er erst mit **Speichern**. Wie weit die Historie zurückreicht, hängt von der
   Übernahme ab; wer länger dabei ist, als sie zeigt, muss von Hand nach vorne.
3. **Wie der Vorrang zählt** wählen:
   - **bevorzugt** (Standard): Der Vorrang entscheidet zwischen sonst etwa gleich guten Plänen. Das ist eine Neigung
     der Suche, keine Zusage: Auch bei gleichen Stunden kann jemand weiter hinten einmal einen Dienst mehr haben. Die
     Zusage ist „streng“. Das Ziel bei den Stunden geht vor, deshalb ist die Wirkung klein. Wie stark er zählt, sagt
     das Gewicht der Regel **Vorrang im Bereich** ([Einstellungen](einstellungen.md), Standard 10): Ab etwa 100 wird er
     sichtbar und nimmt kleine Abweichungen vom Soll in Kauf. Ab etwa 200 bekommen die Ersten deutlich mehr Dienste,
     dafür liegen mehr Personen weit unter ihrem Soll. Der Vorrang ersetzt keine Stundenkorrektur: Wer schon ohne ihn
     weit unter dem Soll liegt, bleibt dort.
   - **streng**: Die Ersten bekommen die Dienste des Bereichs, solange die Arbeitszeitregeln es erlauben, erst dann
     kommen die Nächsten. Das gilt für die Mindestbesetzung nahezu lückenlos, aber nie gegen Ruhezeiten,
     Höchststunden, Qualifikation oder Abwesenheiten.

Nach dem Speichern steht in der Spalte **Vorrang** der Tabelle, wie viele Gruppen die Reihenfolge hat und wie sie zählt:

![Die Tabelle der Bereiche mit der Spalte Vorrang](../screenshots/stammdaten-vorrang-tabelle.png)

Vor „streng“ zu bedenken, das Formular warnt bei der Auswahl davor: Die Dienste verschieben sich stark. Die Ersten
werden bis an ihre Obergrenze im Monat eingeplant, die Letzten bleiben oft weit unter ihrem Soll. Wünsche, Dienstblöcke,
freie Wochenenden und gewohnte Schichten gehen in diesem Bereich nach, es gibt mehr einzelne freie Tage. Wer
weit unter dem Soll liegt, kann weiter Dienste über der Mindestbesetzung bekommen, auch wenn andere vorne stehen. Am
besten zuerst mit **bevorzugt** planen und das Ergebnis ansehen.

Dienste, die von Hand oder fest eingetragen sind, bleiben, wo sie sind. Eine Übernahme lässt den Vorrang stehen,
solange Person und Bereich in den Daten bleiben. Ohne Plätze gibt es keinen Vorrang, die Planung rechnet wie bisher.
Die Rolle „nur lesen“ sieht ihn nicht, und in anonymisierten Dateien fehlt er.

## Abwesenheitsarten

| Feld | Bedeutung |
|---|---|
| Code | wie die Abwesenheit im Plan steht, zugleich die Id; lässt sich nach dem Anlegen nicht ändern |
| Name | zum Beispiel „Urlaub“ |
| Senkt das Soll | An Arbeitstagen zählt der Tag mit Wochenstunden durch 5 wie gearbeitet. Ein für Urlaub und Krankenstand, aus für unbezahlte Abwesenheit. |
| Belastet das Stundenkonto | Die angerechneten Stunden gehen vom Stundenkonto ab, etwa bei Zeitausgleich. |
| Ersatzruhe | Die Abwesenheit ist Ersatzruhe: Sie verringert die offenen Ersatzruhetage der Person. |
| Krankmeldung | Die Art für Krankmeldungen: **Abwesenheit eintragen …** im Dienstplan schlägt sie vor (siehe [Abwesenheit im Plan eintragen](plan-bearbeiten.md#abwesenheit-im-plan-eintragen)). Höchstens eine Art kann es sein; ohne markierte Art wird die erste vorgeschlagen, die keine Ersatzruhe ist. In den Demodaten ist es „K Krankenstand“. |
| Gutschrift | Womit ein Tag angerechnet wird, wenn die Art das Soll senkt. **Wochenstunden / 5 an Werktagen** (Standard), oder **Stunden des geplanten Dienstes**: der Dienst, den die Abwesenheit ersetzt hat, an jedem Wochentag, ohne Dienst nichts. Wie in vielen Zeitaufzeichnungen bei Krankenstand oder Urlaub an einem Diensttag. Oder **offener Ersatztag 24./31.12.**: der älteste offene Ersatztag für einen Dienst am 24. oder 31. Dezember, in dessen Stunden, an jedem Wochentag; ist keiner offen, nichts. |
| Farbe | Farbe im Plan; leer heißt ohne Farbe |

**Stunden des geplanten Dienstes:** Dispofold merkt sich den Dienst, wenn eine Abwesenheit in einen Monat eingetragen
wird, der schon einen Plan hat: die Stunden des Dienstes an diesem Tag, oder 0, wenn an dem Tag kein Dienst geplant war.
Schon ein Probelauf der Planung gilt als Plan. Eine Abwesenheit, die schon vor der Planung da war, ersetzt keinen
Dienst; für sie und für Abwesenheiten aus einer Übernahme gilt Wochenstunden / 5 an Werktagen, und die Personenseite
sagt das. Eine neue Übernahme lässt die hier gewählte Gutschrift stehen.

Im Demodatensatz sind Urlaub und Krankenstand „senkt das Soll“, Zeitausgleich zusätzlich „belastet das
Stundenkonto“.

## Schichten

![Das Formular einer Schicht](../screenshots/stammdaten-schicht.png)

| Feld | Bedeutung |
|---|---|
| Bereich | zu welchem Bereich die Schicht gehört; nur Personen dieses Bereichs bekommen sie |
| Code | wie die Schicht im Plan steht, zum Beispiel „A1“ |
| Name | zum Beispiel „Annahme früh“ |
| Beginn, Ende | Liegt das Ende vor dem Beginn, endet die Schicht am nächsten Tag (Nachtdienst). Ein Dienst darf höchstens so lang sein wie unter Regeln eingestellt (Standard 12 Stunden). |
| Schichtart | die [Schichtart](begriffe.md#schichtart) Früh, Tag, Spät oder Nacht für Vorwärtsrotation, Abwechslung, gewohnte Verteilung und Einschränkungen. Standard **aus den Zeiten**: Nacht, wenn genug Stunden in der Nachtzeit liegen (Standard 2 Stunden zwischen 22 und 6 Uhr), sonst nach Beginn und Ende Früh, Tag oder Spät. |
| Farbe | Farbe im Plan; leer heißt ohne Farbe |
| Fair verteilen | Dienste dieser Schicht werden über die Fairness gleichmäßig auf alle verteilt, die sie machen können. Nur ankreuzen, wenn eine Schicht so verteilt werden soll; Nachtschichten brauchen das nicht, sie haben ihre eigene Fairness-Regel. |

Die Tabelle der Schichten zeigt dazu die Spalte **Anteil in der Historie**: welchen Teil der Dienste ihres Bereichs
die Schicht in den Monaten der Historie hatte. Eine Übernahme schreibt ihn, das Formular ändert ihn nicht; wird eine
Schicht in einen anderen Bereich gelegt, fällt er weg. Leer heißt: kein Anteil, die Schicht gilt als gewohnt (siehe
[Gewohnte Schichten](begriffe.md#gewohnte-schichten)).

Neue Schichten bekommen ihre Id vom Programm; der Code lässt sich ändern.

### Eine Schicht ruhen lassen

Eine Schicht, die es nicht mehr gibt, die aber in abgeschlossenen Monaten vorkommt, lässt sich nicht entfernen. Ab
0.80.0 kann sie stattdessen ruhen: **Ruhen lassen** in ihrer Zeile, nach einer Rückfrage. **Wieder aktivieren** an
derselben Stelle holt sie zurück, ebenfalls nach einer Rückfrage. Solange eine Planung läuft, lässt sich keine Schicht
neu ruhen lassen.

![Die Schichten eines Bereichs, eine davon ruht](../screenshots/stammdaten-ruht.png)

Eine ruhende Schicht trägt in der Liste das Zeichen **ruht**. Gibt es eine, steht neben dem Filter das Häkchen
**ruhende Schichten zeigen**; ohne Häkchen sind sie in der Liste ausgeblendet. Bearbeiten lässt sie sich weiter, sie
ruht danach immer noch.

- In offenen Monaten teilt die Planung niemanden mehr auf sie ein, und sie steht nirgends mehr zur Wahl: nicht in der
  Auswahl einer Zelle, nicht bei Wünschen, Vorgaben und neuen Einschränkungen. Dienste, die im Plan schon stehen,
  bleiben, und der Dienstplan nennt sie (siehe
  [Dienste einer ruhenden Schicht](plan-bearbeiten.md#dienste-einer-ruhenden-schicht)). Schon geplante offene
  Monate zeigen danach „Plan veraltet: neu planen“.
- In abgeschlossenen Monaten ändert sich nichts.
- Fehlt bei einer Übernahme eine Schicht in den neuen Daten, die ein abgeschlossener Monat noch braucht, wird sie
  nicht gelöscht, sondern ruht (siehe [Übernehmen](daten.md#übernehmen)). Bringt eine spätere Übernahme sie wieder mit,
  ruht sie weiter, und eine Warnung nennt sie: **Wieder aktivieren** macht sie planbar. Wer eine Schicht selbst ruhen
  lässt oder wieder aktiviert, behält das auch nach einer Übernahme; nur eine Schicht, die in den Daten fehlt und die
  ein abgeschlossener Monat braucht, ruht danach wieder.

## Bedarf

![Der Bedarf eines Bereichs](../screenshots/stammdaten-bedarf.png)

Der Bedarf sagt, wie viele Personen ein Bereich zu welcher Zeit braucht. Er ist die wichtigste Vorgabe für die
Planung: Jede fehlende Person ist eine [Lücke](begriffe.md#lücke).

Die Liste ist nach Bereichen gruppiert, in der Reihenfolge der Bereiche, mit dem Bereich als Überschrift. Innerhalb
eines Bereichs kommen zuerst die Zeilen für jeden Tag, dann Montag bis Freitag, Wochenende, Feiertage und zuletzt
einzelne Daten, jeweils nach der Anfangszeit, Zeiträume am Folgetag zuletzt.

| Feld | Bedeutung |
|---|---|
| Bereich | für welchen Bereich der Bedarf gilt; jeder Dienst des Bereichs in dieser Zeit zählt zur Besetzung |
| Gültig | **nach Tagen** (an den gewählten Wochentagen und Feiertagen) oder **an einem Datum** (nur an diesem einen Tag) |
| Tage | Montag bis Sonntag und **Feiertag** |
| Datum | der eine Tag bei „an einem Datum“ |
| Von, Bis | der Zeitraum; liegt „Bis“ vor „Von“, endet er am nächsten Tag; ist „Bis“ gleich „Von“, gilt der Bedarf rund um die Uhr, 24 Stunden ab „Von“ (die Tabelle zeigt „rund um die Uhr“) |
| Am Folgetag | ab 0.81.0: Der Zeitraum gehört zum gewählten Tag oder Datum, liegt aber erst am Tag danach; die Tabelle zeigt neben „Von“ das Zeichen **Folgetag** (siehe [Bedarf am Folgetag](#bedarf-am-folgetag)) |
| Mindestens | so viele Personen müssen da sein; jede fehlende ist eine Lücke |
| Höchstens | mehr Personen zählen als Überbesetzung; leer heißt: die Mindestbesetzung ist auch die Höchstbesetzung (die Tabelle zeigt dann „= Mindestens“) |

Wichtig, damit der Bedarf so wirkt wie gedacht:

- **Zeiträume nicht überlappen lassen.** Ein Tag wird in Abschnitte zerlegt, etwa 07:00 bis 14:00 mit 10 Personen
  und 14:00 bis 14:30 mit 14 Personen (Übergabe). Jeder Abschnitt hat seine eigene Mindestbesetzung.
- **Feiertage:** Hat ein Bereich Bedarf mit dem Tag **Feiertag**, ersetzt dieser an Feiertagen den Bedarf des
  Wochentags ganz. Ohne solchen Bedarf gilt an einem Feiertag der Bedarf seines Wochentags.
- **Ein Datum ersetzt den Bedarf, der zu diesem Tag gehört.** Gibt es für einen Bereich Bedarf „an einem Datum“,
  fällt für den Bereich aller Bedarf nach Tagen weg, der an diesem Tag beginnt oder ihm mit **Am Folgetag** zugeordnet
  ist. Für eine Veranstaltung am 20., die tagsüber eine Person mehr braucht, also alle Zeiträume des 20. eintragen,
  auch seine Nacht, nicht nur den zusätzlichen. Was der Bedarf des Vortags in den 20. legt, bleibt: Beginnt am 19. ein
  Zeitraum von 19:00 bis 07:00, gilt er am 20. bis 07:00 weiter. Diesen Morgen nicht noch einmal eintragen, sonst
  zählt er doppelt.
- **Höchstbesetzung:** Ohne Höchstwert ist jede Person über der Mindestbesetzung Überbesetzung, und die Planung
  vermeidet sie, auch wenn Personen dadurch unter ihrem Ziel bleiben. Mit einem Höchstwert darf sie bis dorthin
  einteilen, ohne dass es als Überbesetzung zählt. Einen Höchstwert setzt man also, wo zusätzliche Personen
  willkommen sind.
- **Wann ändern:** wenn sich die Besetzung dauerhaft ändert. Bedarf, der in Dispofold geändert wurde, kommt in die
  [Korrekturdatei](daten.md#korrekturdatei), sodass der nächste Datensatz ihn schon enthält. Wer aus einer
  Erweiterung übernimmt, beachtet: Ändert man den Bedarf eines Bereichs, kommt er danach nicht mehr aus dem Einlesen,
  auch nicht mit geänderten Quelldaten oder Einlese-Optionen. Eine geladene Korrekturdatei (**Korrekturdatei laden**)
  ändert das nicht: Sie gewinnt je Eintrag, und der Bedarf eines Bereichs, den sie nicht nennt, bleibt. Wieder aus der Quelle
  nehmen: im Ergebnis des Einlesens unter **Mindestbesetzung aus der Historie** den Haken beim Bereich setzen und mit
  dieser Wahl neu einlesen. Dasselbe steht als Hinweis über der Bedarfstabelle.

### Bedarf am Folgetag

Eine Nacht beginnt an einem Tag und endet am nächsten. Braucht sie gegen Morgen weniger Personen, lässt sich das ab
0.81.0 beim Tag eintragen, an dem sie beginnt: mit dem Häkchen **Am Folgetag**.

![Ein Zeitraum am Folgetag im Formular](../screenshots/stammdaten-folgetag.png)

Beispiel: In der Nacht von Montag auf Dienstag sollen bis 05:00 vier Personen da sein, danach bis 07:00 zwei bis vier.
Das sind zwei Einträge mit „Mo“: 21:00 bis 05:00 ohne Häkchen, denn dieser Zeitraum beginnt am Montag, und 05:00 bis
07:00 mit **Am Folgetag**, denn er beginnt erst am Dienstag.

- „Von“ muss vor „Bis“ liegen, „Bis“ ist spätestens 23:59. Ein Zeitraum über Mitternacht, der am Tag selbst beginnt,
  braucht das Häkchen nicht.
- Welcher Bedarf gilt, entscheidet der Tag, an dem die Nacht beginnt. Hat ein Bereich für **Feiertag** nur Bedarf am
  Folgetag, ersetzt dieser an jedem Feiertag trotzdem den ganzen Bedarf des Wochentags, und der Feiertag selbst hat
  keinen: dann auch die Zeiträume des Feiertags eintragen. Unter **Prüfen** steht dazu ein Hinweis, ebenso für ein
  Datum, zu dem es nur Bedarf am Folgetag gibt.
- Der Zeitraum zählt zum Monat dieses Tages. Der des Monatsletzten liegt am Ersten des Folgemonats, und nur die Nacht
  des Monatsletzten kann ihn besetzen. Fehlt dort jemand, nennt **Prüfen** die Lücke mit ihrem Datum; im Dienstplan und
  unter **Funktionen** steht sie beim Monatsletzten.
- Endet der Zeitraum so viele Stunden nach Mitternacht, wie ein Dienst höchstens dauert (Standard 12 Stunden, also um 12:00),
  oder später, reicht kein Dienst des Vortags bis an sein Ende (der späteste Beginn ist 23:59). **Prüfen** weist darauf hin; besser ist er dann ein eigener Bedarf des nächsten Tages.

## Feiertage

| Feld | Bedeutung |
|---|---|
| Datum | Der Tag zählt für Bedarf an Feiertagen, Feiertagsdienste, Ersatzruhe und die Arbeitstage des Solls. |
| Name | zum Beispiel „Neujahr“ |

Die Feiertage eines neuen Jahres kommen mit dem Datensatz oder werden hier eingetragen, bevor der erste Monat des
Jahres geplant wird.

## Ids und Codes

> **Für den Anfang überspringen:** Wichtig erst, wenn man selbst Bereiche oder Abwesenheitsarten anlegt.

Bereiche und Abwesenheitsarten haben als Id ihren Code. Er wird beim Anlegen eingegeben und lässt sich danach
nicht mehr ändern. Ein entfernter Code bleibt gesperrt und kann nicht neu vergeben werden, damit alte Pläne und
die Historie eindeutig bleiben. Schichten und Personen bekommen ihre Id vom Programm.

## Entfernen

- Wird ein Eintrag noch verwendet (in offenen Monaten oder in anderen Stammdaten, zum Beispiel eine Schicht in
  Einschränkungen oder im Plan), nennt das Programm die Zahl der Verweise und die Monate und fragt, ob er mit allen
  Verweisen entfernt werden soll.
- Kommt ein Eintrag in einem abgeschlossenen Monat vor, lässt er sich nicht entfernen. Bei einer Schicht bietet die
  Meldung ab 0.80.0 **Stattdessen ruhen lassen** an (siehe [oben](#eine-schicht-ruhen-lassen)).
- Ein Bereich lässt sich erst entfernen, wenn seine Schichten entfernt sind.

## Wenn jemand anderer inzwischen gespeichert hat

Wie bei den Eingaben fragt das Programm nach, wenn jemand anderer seit dem Öffnen der Seite Stammdaten gespeichert
hat: **OK** übernimmt die eigene Änderung in die neue Fassung, **Abbrechen** verwirft sie und lädt die neue
Fassung. Wurde derselbe Eintrag auch von der anderen Person geändert, speichert das Programm nicht von selbst: Die
eigenen Angaben stehen wieder im Formular, sie sind zu prüfen und noch einmal zu speichern.

Änderungen an Bereichen, Schichten, Abwesenheitsarten und Feiertagen kommen nicht in die Korrekturdatei und werden
bei der nächsten Übernahme durch die Werte des Datensatzes ersetzt (außer ob eine Schicht
[ruht](#eine-schicht-ruhen-lassen)). Sie gehören deshalb ins Quellsystem.
