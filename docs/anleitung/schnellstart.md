# Schnellstart in 10 Schritten

Diese Seite führt in zehn kurzen Schritten durch einen Probemonat mit erfundenen Demodaten: vom ersten Öffnen bis
zum abgeschlossenen Monat. Jeder Schritt ist eine Handlung mit einem Bild. Die roten Zahlen im Bild zeigen, wohin
man klickt oder schaut. Erklärungen kommen später; die Wörter in Links erklärt [Begriffe](begriffe.md).

Diese Anleitung ist in jede Form von Dispofold eingebaut, am Server wie im Programm am eigenen Rechner, und geht auch
ohne Internet: über das **?** oben rechts in der Kopfzeile und über **Mehr dazu in der Anleitung** unter jedem
Seitentitel.

Wer gleich mit echten Daten anfangen will: [Echte Daten aus dem bisherigen Planungsprogramm
übernehmen](plugin-sp5-echte-daten.md) oder einen [Datensatz übernehmen](daten.md#übernehmen). Der Probemonat hier
lohnt sich trotzdem vorher, am besten in einer Installation zum Ausprobieren.

## Vorher unter Windows: der erste Start ohne Signatur

Dieser Abschnitt gilt nur für Windows. Dispofold ist nicht mit einem Zertifikat signiert, deshalb warnen der
Browser und Windows beim ersten Mal. Die Warnung heißt nicht, dass etwas nicht stimmt, sondern nur, dass Microsoft
den Herausgeber nicht kennt. Die Bilder sind nachgezeichnet, nicht von einem Rechner aufgenommen: Die Texte können
je nach Windows-Version und Browser etwas anders lauten, die Schaltflächen sind dieselben.

**Welche Datei?** Auf der Seite des Release gibt es das **Setup** (`Dispofold-<Version>-windows-setup.exe`) und das
**portable ZIP** (`Dispofold-<Version>-windows-portable.zip`). Das Setup braucht keine Administratorrechte und
legt Dispofold in das eigene Benutzerprofil. Darf auf dem Rechner nichts installiert werden (Firmenrechner), ist
das **portable ZIP** der richtige Weg: entpacken, `Dispofold\dispofold.exe` starten, fertig. Die Daten liegen dann
im Ordner `daten` daneben.

**1. Der Browser warnt beim Herunterladen.** Edge und Chrome sagen, die Datei werde nicht häufig heruntergeladen.
In Edge zeigt der Download **Beibehalten** (1), danach **Trotzdem beibehalten** (2); in Chrome genügt **Behalten** (1).

![Die Warnung von Edge und Chrome beim Herunterladen](../screenshots/windows-download-warnung.png)

**2. Windows warnt beim Start des Setups.** „Der Computer wurde durch Windows geschützt“: auf **Weitere
Informationen** klicken (1).

![SmartScreen, erster Schritt](../screenshots/windows-smartscreen-1.png)

Dann erscheint **Trotzdem ausführen** (2). Der Herausgeber heißt „Unbekannter Herausgeber“, weil es keine Signatur
gibt.

![SmartScreen, zweiter Schritt](../screenshots/windows-smartscreen-2.png)

**3. Beim ZIP vor dem Entpacken:** mit der rechten Maustaste auf die ZIP-Datei, **Eigenschaften**, unten
**Zulassen** anhaken (1), **OK** (2). Erst danach entpacken; sonst warnt Windows bei jeder einzelnen Datei.

![Eigenschaften der ZIP-Datei mit Zulassen](../screenshots/windows-zip-zulassen.png)

**4. Wer sichergehen will: die Prüfsumme.** Im Release liegt `dispofold-<Version>-windows-SHA256SUMS.txt` mit je
einer Zeile pro Datei. In PowerShell im Ordner der Datei `Get-FileHash -Algorithm SHA256 .\<Dateiname>` eingeben
und die Zeichen (1) mit der Zeile der Datei vergleichen; sie müssen gleich sein.

![Die Prüfsumme in PowerShell](../screenshots/windows-pruefsumme.png)

Stimmen die Zeichen nicht überein, die Datei nicht starten und neu herunterladen. Mehr dazu, auch für die IT
(Freigabe per Richtlinie): [Unsignierte Programme](../betrieb.md#unsignierte-programme).

## 1. Anmelden oder starten

**Am Server:** Die Adresse von Dispofold im Browser öffnen, **Benutzername** (1) und **Passwort** (2) eingeben
und **Anmelden** (3) klicken. Beides kommt von der IT. **Am eigenen Rechner:** das Programm Dispofold starten und
das Passwort für die Daten eingeben (beim allerersten Start legt man es fest, siehe
[Erste Schritte](erste-schritte.md#programm-am-eigenen-rechner-starten)).

![Die Anmeldeseite am Server](../screenshots/schnellstart-01-anmelden.png)

So sieht es aus, wenn es geklappt hat: Links steht das Menü, oben rechts die Rolle **Planung** und daneben
**Abmelden** (am Server) oder **Beenden** (am eigenen Rechner).

## 2. Den leeren Start ansehen

Im Menü **Planen** (1) anklicken; der **Dienstplan** öffnet sich zuerst und ist beim ersten Öffnen schon offen.

![Der Dienstplan ohne Daten](../screenshots/schnellstart-02-leerer-start.png)

So sieht es aus, wenn es geklappt hat: Der Dienstplan sagt **Noch keine Daten** (2), und **Planen** (3) ist grau.
Ohne [Stammdaten](begriffe.md#stammdaten) (Personen, Bereiche, Schichten, Bedarf) gibt es nichts zu planen.

## 3. Demodaten laden

Auf dem leeren Start **Demodaten zum Ausprobieren laden** klicken.

![Der Dienstplan von Jänner 2027 mit den Demodaten, noch ohne Dienste](../screenshots/schnellstart-03-demodaten.png)

So sieht es aus, wenn es geklappt hat: Oben steht der [Planungsmonat](begriffe.md#planungsmonat) „Jänner 2027“
(1). Der Dienstplan zeigt 150 erfundene Personen (2), schon mit Urlauben und anderen
[Abwesenheiten](begriffe.md#abwesenheit), aber noch ohne Dienste. **Planen** (3) ist nicht mehr grau.

Die Demodaten gibt es nur, solange keine echten Daten da sind: hier auf dem leeren Start und, um sie neu zu laden,
unter **Einstellungen → Für Fachleute**. Sie ersetzen alle Stammdaten und löschen die Pläne und Eingaben der offenen
Monate; mit echten Daten bietet Dispofold sie nicht an.

## 4. Einen kurzen Rundgang machen

Die drei Stellen ansehen, die auf jeder Seite gleich sind.

![Die wichtigsten Stellen jeder Seite](../screenshots/schnellstart-04-rundgang.png)

1. **Menü:** **Daten übernehmen**, **Planen**, **Ausgeben**, **Personen**, **Stammdaten** und **Einstellungen**. Auf
   einem schmalen Bildschirm, etwa am Telefon, steckt das Menü hinter dem Knopf mit den drei Strichen (☰) oben. Auf
   einem breiten Bildschirm klappt derselbe Knopf das Menü zu einem schmalen Streifen ein, damit der Dienstplan mehr
   Platz hat.
2. **Mehr dazu in der Anleitung:** Unter jedem Seitentitel sagt ein kurzer Text, wozu die Seite da ist; der Link
   öffnet den passenden Abschnitt dieser Anleitung. Ein **i** neben einer Zahl oder einem Feld erklärt sie.
3. **Die Zeile über dem Plan:** Sie sagt nach dem Planen in Farbe, ob der Plan verwendbar ist. Jetzt steht dort
   „Für diesen Monat gibt es noch keinen Plan.“

So sieht es aus, wenn es geklappt hat: Ein Klick auf das **?** oben rechts in der Kopfzeile öffnet die Anleitung zur
aktuellen Seite. Oben führt **Alle Seiten der Anleitung** zur Übersicht. Der Planungsmonat bleibt dabei Jänner 2027.

## 5. Die Stammdaten prüfen lassen

Unter **Planen**, **Prüfen** (1) anklicken.

![Prüfen vor dem Planen](../screenshots/schnellstart-05-pruefen.png)

So sieht es aus, wenn es geklappt hat: Oben steht „Für diesen Monat gibt es noch keinen Plan.“ mit dem Knopf
**Zum Dienstplan** (2), darunter unter **Stammdaten** (3) „Keine Auffälligkeiten in den Stammdaten.“ Mit echten
Daten steht hier, was fehlt oder nicht zusammenpasst, jeweils mit dem nächsten Schritt.

## 6. Einen Urlaub eintragen

Unter **Planen**, **Eingaben** oben bei **Person für Abwesenheiten, Frei und Vorgaben** „Ahornbichler Anna“ wählen.
Unter **Abwesenheiten** (1) **Von** 25.01., **Bis** 29.01. und **Art** „U Urlaub“ eingeben und **Hinzufügen** klicken.

![Eingaben mit dem neuen Urlaub](../screenshots/schnellstart-06-urlaub.png)

So sieht es aus, wenn es geklappt hat: Die neue Zeile (2) ist markiert und schon gespeichert; ein eigenes Speichern
gibt es nicht. Unten steht kurz „Hinzugefügt und gespeichert.“ mit **Rückgängig** (3), das den Eintrag wieder
herausnimmt.

## 7. Einen Wunsch und eine Vorgabe eintragen

Ein [Wunsch](begriffe.md#wunsch) heißt: vielleicht. Eine [Vorgabe](begriffe.md#vorgabe) heißt: sicher. Bei
**Person für Abwesenheiten, Frei und Vorgaben** „Steinmayr Jakob“ wählen. Unter **Frei** (1) **Datum** 15.01. und **Art** „gewünscht“ eingeben,
**Hinzufügen**. Für den 22. hat er sich schon frei gewünscht; das soll sicher gelten: **Datum** 22.01. und **Art**
„sicher“, **Hinzufügen**.

![Eingaben mit dem neuen Wunsch und der neuen Vorgabe](../screenshots/schnellstart-07-wunsch-vorgabe.png)

So sieht es aus, wenn es geklappt hat: Unter **Wünsche** steht der 15. als „frei gewünscht“, unter **Vorgaben** der
22. als „frei sicher“ (2); markiert ist die Zeile des letzten Eintrags. Unten steht wieder **Rückgängig** (3). Am
15. bekommt Jakob Steinmayr frei, wenn es geht; am 22. bekommt er sicher frei.

## 8. Planen

Unter **Planen**, **Dienstplan**, dann auf **Planen** (1) klicken und warten. Das dauert mit den Demodaten je nach
Rechner ein bis zwei Minuten (sie planen so kurz wie die [Gründlichkeit](einstellungen.md#erweitert) „schnell“); die
Zeile über dem Plan zählt die Sekunden mit und sagt, wann der Plan zuletzt besser wurde.

![Der Dienstplan nach dem Planen](../screenshots/schnellstart-08-planen.png)

So sieht es aus, wenn es geklappt hat: Die Überschrift über dem Plan (2) ist grün: „Plan verwendbar“. Nur die Farbe
dieser Überschrift zählt: grün ist gut, gelb heißt [offene Dienste](begriffe.md#offene-dienste), rot heißt
[Regelverstöße](begriffe.md#regelverstoß). Wie gut der Plan sonst ist, steht unter **Prüfen**; dorthin führt der
Link **Kennzahlen und Hinweise unter „Prüfen“** (3). Das sind Hinweise, keine Regelverstöße.

## 9. Eine Krankmeldung einarbeiten

Eine Person, die schon Dienste hat, meldet sich für zwei Tage krank. Im **Dienstplan** ihre Zelle am ersten Tag
anklicken und **Abwesenheit eintragen …** wählen. Im Fenster bei **Bis** den zweiten Tag eingeben; **Art** ist
schon „K · Krankenstand“. **Eintragen** klicken. Im Bild ist es eine Person aus Technik und Systeme.

![Der Dienstplan nach der Krankmeldung](../screenshots/schnellstart-09-krankmeldung.png)

So sieht es aus, wenn es geklappt hat: An beiden Tagen steht „K“ (2), die Dienste der Person sind weg. Die
Überschrift (1) ist gelb, etwa „2 Dienste offen (17 Stunden unbesetzt)“: An den beiden Tagen fehlt jemand. Unten
bietet **Rückgängig** (3) an, alles zurückzunehmen. Ein Klick auf die Zahl in der Zeile **Lücken** zeigt
[Wer kann einspringen?](begriffe.md#wer-kann-einspringen): alle, die an dem Tag frei sind und den Dienst ohne
Regelverstoß übernehmen können. Ein Klick auf einen Namen setzt den Dienst. Ist die Überschrift wieder grün, ist
alles erledigt.

Tauschen zwei Personen einen Dienst, geht das in einem Schritt: die Zelle der einen anklicken, **Tauschen …**
wählen, dann die Zelle der anderen; das Fenster zeigt, was sich für beide ändert, **Tauschen** speichert es (siehe
[Dienste tauschen](plan-bearbeiten.md#dienste-tauschen)).

Ist der Plan schon ausgehängt und soll das Programm den Rest füllen: **Planen** fragt dann „Wie soll geplant
werden?“; **Nur Lücken füllen** lässt alle anderen Dienste, wie sie sind. Alle Schritte mit Bildern:
[Eine Krankmeldung nach dem Planen](beispiel.md#8-eine-krankmeldung-nach-dem-planen).

## 10. Drucken und den Monat abschließen

Unter **Ausgeben** (1) die Ansicht wählen und **Drucken** (2) klicken. Danach **Ausgeben**, **Monat abschließen …** (3)
und im Fenster noch einmal **Monat abschließen** klicken.

![Die Seite Ausgeben](../screenshots/schnellstart-10-abschliessen.png)

So sieht es aus, wenn es geklappt hat: Im **Dienstplan** steht neben **Status:** **abgeschlossen**, und der Plan ist nur
noch lesbar. Zum Üben lässt sich der Monat unter **Ausgeben**, **Monate** mit **Monat wieder öffnen** wieder öffnen.

## Wie es weitergeht

- Denselben Monat ausführlicher, mit einer Änderung an einer Person und am Bedarf:
  [Ein Monat Schritt für Schritt](beispiel.md).
- Was die Überschrift, **Prüfen**, die Fairness und die Seite einer Person sagen:
  [Was die Zahlen bedeuten](zahlen.md).
- Mit echten Daten weiterarbeiten: [Erste Schritte](erste-schritte.md#die-ersten-daten).
- Etwas klappt nicht: [Häufige Fragen und Fehlerbehebung](fragen.md).

> **Mehr Hintergrund:** Wie die Planung abwägt und was fest ist und was nur gewünscht, steht unter
> [Wie das Programm plant](wie-plant.md); jede Regel im Einzelnen in [regeln.md](../regeln.md).
