# Ein Monat Schritt für Schritt

Dieses Beispiel führt durch einen ganzen Monat mit den Demodaten: Daten laden, Personen und Bedarf prüfen und
anpassen, Eingaben erfassen, planen, das Ergebnis lesen, eine Krankmeldung nach dem Planen behandeln, den Monat
abschließen und die Änderungen als Korrekturdatei zurückgeben. Die kurze Fassung ohne Änderungen an Personen und
Bedarf ist der [Schnellstart in 10 Schritten](schnellstart.md).

Die Demodaten sind erfunden: 150 Personen in fünf Bereichen (Notrufannahme, Disposition Rettung,
Transportvermittlung, Lageführung, Technik und Systeme) mit Abwesenheiten und Wünschen für Jänner 2027. Sie
ersetzen alle Stammdaten: also nur in einer Installation zum Ausprobieren laden, nie neben echten Daten.

Wer die Schritte genau so nachspielt, bekommt mit den Standardwerten denselben oder einen sehr ähnlichen Plan wie
in den Bildern. Hat die Person der Krankmeldung in Schritt 8 an den beiden Tagen keinen Dienst, eine andere Person
nehmen, die an zwei Werktagen hintereinander Dienst hat. Wer in der Liste **Wer kann einspringen?** steht, hängt
vom Plan ab. Wo ein Ausschnitt mit Nummern folgt, zeigt das Bild davor
die ganze Seite.

## 1. Demodaten laden

1. Im Menü **Daten**, Reiter **Übernehmen**, bei **Quelle** **Datensatz-Datei**.
2. **Erweitert** aufklappen und **Demodaten laden (Jänner 2027)** (1) klicken, die Rückfrage mit **OK**
   bestätigen.
3. Die Meldung (2) nennt, was geladen wurde: 150 Personen, 5 Bereiche, 13 Schichten, Monat 2027-01.
4. Der Monat der Demodaten ist danach gewählt: Darunter steht „Gewählt ist jetzt Jänner 2027.“ (3) mit dem Link
   **Zum Dienstplan**.

![Daten, Übernehmen nach dem Laden der Demodaten](../screenshots/beispiel-demodaten.png)

Auf einer leeren Installation geht es kürzer: Der **Dienstplan** zeigt dort **Demodaten zum Ausprobieren laden**,
und der Monat wechselt von selbst (siehe [Schnellstart](schnellstart.md#3-demodaten-laden)).

## 2. Die Stammdaten prüfen lassen

Bevor man plant, lohnt ein Blick auf **Prüfen** (1). Ohne Plan steht oben „Noch kein Plan für diesen Monat …“ (2),
und die Seite zeigt nur den Abschnitt **Stammdaten** (3): Personen ohne Bereich, Bereiche ohne Bedarf, gewohnte
Verteilungen, die nicht aufgehen.

![Prüfen vor dem Planen](../screenshots/schnellstart-05-pruefen.png)

Bei den Demodaten steht dort „Keine Auffälligkeiten in den Stammdaten.“ Mit echten Daten arbeitet man hier jeden
Hinweis ab (siehe [Stammdaten](planen.md#stammdaten)).

![Der Abschnitt Stammdaten](../screenshots/beispiel-stammdaten-pruefen.png)

## 3. Eine Person anpassen

Angenommen, Waltraud Erlenhuber arbeitet ab Jänner 30 statt 34 Wochenstunden, und das Quellsystem weiß es noch
nicht.

1. **Personen**, in **Suchen** „Erlenhuber“ eingeben, auf den Namen klicken.
2. Auf ihrer Seite **Bearbeiten** klicken; die Seite springt zum Formular.
3. **Wochenstunden** (1) auf 30 setzen und **Speichern** (2).

![Die Seite der Person mit dem Formular](../screenshots/beispiel-person-ganz.png)

![Die Wochenstunden im Formular der Person](../screenshots/beispiel-person.png)

Das [Soll](begriffe.md#soll) und das [Ziel](begriffe.md#ziel) der Person sind ab jetzt kleiner. Die Änderung merkt
sich Dispofold für die [Korrekturdatei](begriffe.md#korrekturdatei) (Schritt 11).

## 4. Den Bedarf anpassen

Angenommen, die Notrufannahme braucht an Werktagen von 14:30 bis 19:00 eine Person mehr.

1. **Einstellungen**, Reiter **Stammdaten**, Tabelle **Bedarf**.
2. Unter **Bedarf filtern** „Notrufannahme“ eingeben.
3. In der Zeile „Mo, Di, Mi, Do, Fr, 14:30 bis 19:00“ **Bearbeiten** klicken.
4. **Mindestens** (1) um eins erhöhen und **Speichern** (2).

![Die Seite Stammdaten mit dem Bedarf im Formular](../screenshots/beispiel-bedarf-ganz.png)

![Ein Zeitraum des Bedarfs im Formular](../screenshots/beispiel-bedarf.png)

[Bedarf](begriffe.md#bedarf) gilt in Abschnitten; jeder Abschnitt hat seine eigene Mindestbesetzung. Was dabei zu
beachten ist, etwa dass ein Bedarf „an einem Datum“ den ganzen Tag ersetzt, steht unter
[Bedarf](stammdaten.md#bedarf).

## 5. Eingaben erfassen

Die Demodaten bringen schon viele Abwesenheiten und Wünsche mit. Drei kommen dazu: Anna Ahornbichler hat vom
25. bis 29. Jänner Urlaub, Jakob Steinmayr wünscht sich den 15. frei, und am 22., den er sich schon frei
gewünscht hat, soll er sicher frei haben.

1. **Eingaben**, oben bei **Person für Abwesenheiten, Frei und Vorgaben** (1) „Ahornbichler Anna“ wählen. Die Seite zeigt dann nur ihre Einträge, und
   alles, was man darunter einträgt, gilt für sie.
2. In der Zeile über der Liste **Abwesenheiten** (2) **Von** 25.01., **Bis** 29.01. und **Art** „U Urlaub“
   eingeben, **Hinzufügen**. Der Eintrag ist sofort gespeichert, die neue Zeile (3) ist markiert, und unten steht
   „Hinzugefügt und gespeichert.“ mit **Rückgängig**.
3. Oben bei **Person für Abwesenheiten, Frei und Vorgaben** „Steinmayr Jakob“ wählen. Unter **Frei** **Datum** 15.01. und **Art** „gewünscht“,
   **Hinzufügen**; dann **Datum** 22.01. und **Art** „sicher“, **Hinzufügen**. Der 15. steht danach unter
   **Wünsche** („frei gewünscht“), der 22. unter **Vorgaben** („frei sicher“). Die Links **Abwesenheiten**,
   **Wünsche** und **Vorgaben** unter dem Titel springen zu den Listen.

![Eingaben mit dem neuen Urlaub](../screenshots/schnellstart-06-urlaub.png)

![Die Person und der Abschnitt Abwesenheiten mit der neuen Zeile](../screenshots/beispiel-eingaben.png)

![Eingaben mit dem neuen Wunsch und der neuen Vorgabe](../screenshots/schnellstart-07-wunsch-vorgabe.png)

[Abwesenheiten](begriffe.md#abwesenheit) sind fest: An diesen Tagen plant das Programm keinen Dienst.
[Wünsche](begriffe.md#wunsch) erfüllt es, so gut es geht. Was sicher gelten muss, ist eine
[Vorgabe](begriffe.md#vorgabe) (siehe [Vorgaben](eingaben.md#vorgaben)).

## 6. Planen

1. **Dienstplan**, Reiter **Personen**.
2. **Planen** klicken. Die Zeile über dem Plan zeigt „Planung läuft“ (2) mit der Laufzeit; **Stopp** (1) würde
   früher beenden. Bei den Demodaten dauert das je nach Rechner ein bis zwei Minuten: Sie planen so kurz wie die Gründlichkeit „schnell“, solange „normal“ eingestellt ist; die Zeile über dem Plan zählt die Sekunden mit.

![Die Planung läuft](../screenshots/beispiel-planen.png)

Ist die Planung fertig, meldet das Programm „Planung beendet“, und die Zeile zeigt das Ergebnis:

![Der Dienstplan nach dem Planen](../screenshots/schnellstart-08-planen.png)

![Das Ergebnis über dem Plan](../screenshots/beispiel-plan.png)

1. Grün: „Plan verwendbar“. Gelb stünde hier die Zahl der offenen Dienste, rot die der Regelverstöße. Nur diese
   Farbe entscheidet, ob der Plan verwendbar ist.
2. **Status:** **Entwurf**.
3. **Kennzahlen und Hinweise unter „Prüfen“** führt zu den Zahlen, die sagen, wie gut der Plan ist: die
   Bewertung, die [Überbesetzung](begriffe.md#überbesetzung) und die Qualitätsregeln mit den meisten Treffern.
   Sie sind keine Fehler (Schritt 7).

Der Plan ist breiter als der Bildschirm: Die Tage nach etwa dem 20. erreicht man, indem man den Plan seitlich
scrollt (Wischen, Umschalt und Mausrad oder die Bildlaufleiste unten).

## 7. Das Ergebnis prüfen

**Prüfen**, Reiter **Probleme**, steht in der Reihenfolge, in der man arbeitet; alle Gruppen sind zugeklappt:

![Prüfen nach dem Planen](../screenshots/beispiel-pruefen.png)

1. **Das Urteil:** „Nichts zu tun: 0 Regelverstöße, 0 offene Dienste“. Darunter steht, dass die Hinweise zur
   Qualität und die Stammdaten keine Fehler im Plan sind.
2. **Regelverstöße:** „Keine Regelverstöße.“
3. **Offener Bedarf:** „Kein offener Bedarf.“
4. **Kennzahlen des Plans (keine Fehler):** die [Bewertung](begriffe.md#bewertung) in Worten, die
   [Überbesetzung](begriffe.md#überbesetzung) in [Personenstunden](begriffe.md#personenstunden) und nach
   „Qualität, kein Fehler:“ die Qualitätsregeln mit den meisten Treffern, etwa **Dienstblöcke**, **Wechsel
   zwischen Tag und Nacht** und **Wünsche**. Sie sind ein Maß für die Güte; ein Klick listet Person und Tag.
5. **Hinweise zur Qualität (keine Fehler):** zugeklappt hinter „… Hinweise anzeigen“. Hier stehen viele Einträge,
   auch bei diesem grünen Plan, etwa **Überbesetzung · Bedarf**: Zeiten, in denen mehr Personen da sind als
   vorgesehen. Das entsteht, wo eine Schicht über mehrere Abschnitte des Bedarfs reicht. Kein Fehler.
6. **Stammdaten:** keine Auffälligkeiten.

Der Plan ist verwendbar. Typischerweise würde man jetzt einzelne Personen ansehen (auf den Namen klicken, dann
**Warum dieser Dienst?**, siehe [Auswertungen](auswertungen.md#warum-dieser-dienst)) und den Plan ausdrucken. Was
die Zahlen im Einzelnen bedeuten: [Was die Zahlen bedeuten](zahlen.md).

## 8. Eine Krankmeldung nach dem Planen

Nach dem Planen meldet sich Gabriele Rehgruber aus Technik und Systeme für Montag, 18., und Dienstag, 19. Jänner
krank. Gabriele Rehgruber hat an beiden Tagen Dienst „S1“. Die Krankmeldung trägt man dort ein, wo die Dienste
stehen: im Dienstplan.

1. **Dienstplan**, Reiter **Personen**, unter **Bereich** „Technik und Systeme“ wählen.
2. Ihre Zelle am 18. anklicken und **Abwesenheit eintragen …** (1) wählen.

![Die Auswahl einer Zelle mit Abwesenheit eintragen](../screenshots/beispiel-zelle.png)

3. Das Fenster „Abwesenheit eintragen: Rehgruber Gabriele“ nennt den ersten Tag („Ab Mo 18.01.“). Bei **Bis** den
   19.01. eingeben. **Art** ist schon „K · Krankenstand“: die Art, die unter
   [Abwesenheitsarten](stammdaten.md#abwesenheitsarten) als **Krankmeldung** markiert ist. **Eintragen** klicken.

![Das Fenster Abwesenheit eintragen](../screenshots/beispiel-abwesenheit.png)

Die Dienste der Person an diesen Tagen werden sofort entfernt und als offene Dienste gezeigt; ein Konflikt
(Dienst trotz Abwesenheit) entsteht so nicht. Unten steht „Krankenstand für Rehgruber Gabriele eingetragen
(2 Tage)“ mit **Rückgängig**: Das holt Abwesenheit und Dienste zurück, solange die Meldung steht und nichts anderes
im Plan geändert wurde. Die Abwesenheit steht danach auch unter **Eingaben**. Wäre an einem der Tage ein fixierter
Dienst, fragt das Programm vorher, ob er entfernt werden soll.

![Die offenen Dienste nach der Krankmeldung](../screenshots/beispiel-luecke.png)

1. Die Überschrift ist jetzt gelb, etwa „2 Dienste offen (17 Stunden unbesetzt)“. Daneben steht
   **Plan veraltet: neu planen**: Die Eingaben haben sich nach der Planung geändert.
2. Die Zeile **Bedarfslücken** zeigt an beiden Tagen eine 1. Ein Klick darauf öffnet die Lücken des Tages, jede
   mit der Liste **Wer kann einspringen?**.

![Wer für den offenen Dienst einspringen kann](../screenshots/beispiel-anfrage.png)

Über der Liste steht „Klick auf einen Namen setzt den Dienst und fixiert ihn.“ Die Liste nennt alle, die an dem Tag
frei sind und den Dienst ohne Regelverstoß übernehmen können, je Person mit Schicht, Tag und Stunden, etwa
„geplant 104,0 h von Ziel 114,0 h“. Wer am weitesten unter seinem Ziel liegt, steht oben. Personen, für die der
Dienst nur von Hand geht, sind mit **nur von Hand** markiert und stehen am Ende. Man fragt die Person und klickt
bei Zusage auf ihren Namen: Der Dienst ist gesetzt und [fixiert](begriffe.md#fixiert).

**Wenn niemand passt.** Dann sagt die Liste „Niemand passt. Infrage kommt, wer an dem Tag frei ist und den Dienst ohne
Regelverstoß übernehmen kann.“ Dann gibt es zwei Wege:

- **Von Hand einteilen:** jemanden fragen, die leere Zelle dieser Person am Tag der Lücke anklicken und die Schicht
  wählen (in Technik und Systeme „S1“). Danach in der Zeile über dem Plan prüfen, ob ein Regelverstoß entstanden
  ist; sonst den Dienst wieder entfernen und jemand anderen nehmen.
- **Neu planen** (Schritt 9): Das Programm sucht unter allen Personen, ohne die von Hand gesetzten Zellen zu
  ändern.

## 9. Neu planen

Im Beispiel ist an einem der beiden Tage noch ein Dienst offen. Angenommen, der Plan ist schon ausgehängt: Dann
soll das Programm diesen Dienst besetzen, ohne den übrigen Plan zu ändern.

1. **Planen** klicken. Weil der Plan schon Dienste hat, fragt das Programm „Wie soll geplant werden?“.
2. **Nur Lücken füllen** wählen. Wurde der Plan schon gedruckt oder exportiert oder hat der Monat begonnen, ist es
   vorgewählt („Vorgewählt, weil der Plan schon gedruckt oder exportiert wurde oder der Monat begonnen hat.“), wie
   im Bild.
3. **Planen** im Fenster klicken und warten.

![Die Frage, wie geplant werden soll](../screenshots/planen-frage.png)

Die drei Möglichkeiten stehen unter [Planen](planen.md#planen). **Nur Lücken füllen** behält alle Dienste, freien
Tage und Ersatzruhetage und setzt Dienste nur dort, wo Besetzung fehlt:

![Der Dienstplan nach dem neuen Planen](../screenshots/beispiel-neu-geplant-ganz.png)

![Nach dem neuen Planen](../screenshots/beispiel-neu-geplant.png)

1. Wieder grün: „Plan verwendbar“. Der Hinweis „Plan veraltet“ ist weg.
2. An den Krankentagen steht „K“; die Dienste haben andere übernommen, der über die Liste gesetzte ist eingerahmt
   (fixiert).

Vor dem Aushang, solange noch nichts gedruckt oder exportiert ist und der Monat nicht begonnen hat, ist
**Verbessern** vorgewählt: Das darf alle Dienste ändern, die nicht [fixiert](begriffe.md#fixiert) sind, auch die
anderer Personen.

## 10. Den Monat abschließen

1. **Dienstplan**, **Ausgabe** (1), **Monat abschließen** (3). **Drucken** (2) im selben Menü öffnet vorher die
   Druckansicht (siehe [Drucken](plan-bearbeiten.md#drucken)).

![Das Menü Ausgabe im Dienstplan](../screenshots/schnellstart-10-abschliessen.png)

2. Das Fenster prüft den Plan: keine Regelverstöße, keine offenen Lücken, Plan aktuell. Alles hat einen Haken.
   Darunter steht, was danach gilt: Der Monat ist nur noch lesbar, und wieder öffnen lässt er sich unter
   „Daten > Monate“.
3. **Monat abschließen** klicken.

![Das Fenster vor dem Abschluss](../screenshots/beispiel-abschluss.png)

Danach steht im Status **abgeschlossen** (1). Die Zahlen des Monats sind in der Historie, Plan und Eingaben sind nur
noch lesbar.

![Der Status nach dem Abschluss](../screenshots/beispiel-abgeschlossen.png)

Wäre noch etwas offen gewesen, etwa eine Lücke, die außerhalb des Programms besetzt wird, ginge der Abschluss erst
nach dem Häkchen **Trotzdem abschließen** (siehe [Monat abschließen](monatsabschluss.md)).

## 11. Die Korrekturdatei speichern

Die Wochenstunden von Waltraud Erlenhuber und der Bedarf der Notrufannahme wurden in Dispofold geändert. Damit der
nächste Datensatz aus dem Quellsystem sie schon enthält, bekommt das Exportprogramm eine Korrekturdatei:

1. **Daten**, Reiter **Sichern**, Abschnitt **Korrekturdatei**.
2. **Änderungen als Korrekturdatei exportieren** klicken. Der Browser speichert `korrekturen.json`.

![Daten, Sichern mit dem Abschnitt Korrekturdatei](../screenshots/beispiel-korrekturdatei-ganz.png)

![Die Meldung nach dem Speichern der Korrekturdatei](../screenshots/beispiel-korrekturdatei.png)

Die Meldung nennt die zwei Änderungen. Die beiden weiteren Hinweise gehören zu den Demodaten: Sie kommen nicht aus
einem Exportprogramm, deshalb kennt der Import keine früheren Korrekturen, und die erfundenen Personen haben keine
Ids, die das Exportprogramm versteht. Mit echten Daten fallen diese Hinweise weg. Die Datei geht an die IT oder an die Person,
die das Exportprogramm betreut (siehe [Korrekturdatei](daten.md#korrekturdatei)).

## Wie es weitergeht

- Der nächste Monat: Planungsmonat auf Februar stellen, Eingaben erfassen, planen. Die Historie des Jänners zählt
  für Fairness, Stundenkonto und Ersatzruhe mit.
- Zum Üben den Jänner wieder öffnen (**Daten**, **Monate**, **Monat wieder öffnen**), etwas ändern und neu
  abschließen.
- Die Regeln an die eigene Vereinbarung anpassen: [Regeln einstellen](einstellungen.md).
