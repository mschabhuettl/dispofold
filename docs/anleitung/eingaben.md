# Abwesenheiten, Wünsche und Vorgaben

Unter **Eingaben** steht, was für den gewählten Monat feststeht oder gewünscht ist: wer abwesend ist, was sich
Personen wünschen und welche Dienste fest gelten. Die Eingaben kommen meist mit dem Datensatz aus dem Quellsystem;
hier ergänzt und ändert man sie, zum Beispiel bei einem Urlaub, der erst später bekannt wird. Eine Krankmeldung
nach dem Planen trägt man besser im Dienstplan ein (siehe [unten](#abwesenheiten)).

![Die Seite Eingaben, nummeriert](../screenshots/eingaben.png)

1. **Person:** Hier wählt man zuerst, für wen man etwas einträgt; alle Formulare darunter gelten für diese
   Person. Die Listen zeigen dann nur ihre Einträge, mit **Alle Personen** die aller (Formulare sagen dann, dass
   zuerst eine Person zu wählen ist).
2. [Abwesenheiten](#abwesenheiten)
3. [Frei](#frei)
4. [Wünsche](#wünsche)
5. [Vorgaben](#vorgaben)

Die Links **Abwesenheiten**, **Wünsche** und **Vorgaben** unter dem Titel springen zur jeweiligen Liste.

So trägt man etwas ein: Person wählen, in der Zeile über einer Liste die Felder ausfüllen, **Hinzufügen**. Der
Eintrag ist sofort gespeichert; unten erscheint „Hinzugefügt und gespeichert.“ mit **Rückgängig**, das ihn wieder
herausnimmt. **Entfernen** am Ende einer Zeile nimmt einen Eintrag ebenso sofort heraus („Entfernt und
gespeichert.“, auch mit **Rückgängig**). Ein eigenes Speichern gibt es nicht.

Datum: ein Datumsfeld des Browsers (mit kleinem Kalender, oder eintippen), nur Tage des Monats. **bis (optional)**
macht aus einem Tag einen Zeitraum: Bei Frei, Wünschen und Vorgaben entsteht ein Eintrag für jeden Tag.

Nach einer Änderung zeigt ein schon geplanter Monat „Plan veraltet: neu planen“: Der Plan kennt die neuen Eingaben
noch nicht. In einem abgeschlossenen Monat sind die Eingaben nur lesbar; zum Ändern den Monat zuerst unter **Daten**,
**Monate** wieder öffnen (siehe [Monat abschließen](monatsabschluss.md#monat-wieder-öffnen)).

## Abwesenheiten

Felder: **Von**, **Bis** (der letzte Tag zählt mit; für einen einzelnen Tag dasselbe Datum) und **Art**
(eine Abwesenheitsart aus den Stammdaten, zum Beispiel „U Urlaub“ oder „K Krankenstand“). Eine Abwesenheit über
mehrere Tage steht als ein Eintrag mit Zeitraum und Zahl der Tage in der Liste.

- An diesen Tagen plant das Programm keinen Dienst. Ein Dienst trotz Abwesenheit ist ein Regelverstoß
  (Konflikt); er ist im Plan rot.
- Ob die Tage wie gearbeitet zählen (das Soll senken) oder vom Stundenkonto gehen, legt die Abwesenheitsart fest
  (siehe [Abwesenheitsarten](stammdaten.md#abwesenheitsarten)).
- **Wann ändern:** sobald eine Abwesenheit bekannt wird. Hat der Monat schon einen Plan, speichert **Hinzufügen**
  hier nur die Abwesenheit: Geplante Dienste an diesen Tagen bleiben stehen und sind Konflikte, bis man sie in der
  Zelle mit **Dienst entfernen (frei)** entfernt oder neu plant (siehe [Planen](planen.md#wie-soll-geplant-werden)).
- **Krankmeldung nach dem Planen:** im **Dienstplan** die Zelle der Person am ersten Tag anklicken und
  **Abwesenheit eintragen …** wählen. Dann werden die Dienste der Person an diesen Tagen sofort zu offenen
  Diensten, ohne Konflikt; die Abwesenheit steht danach auch hier. Siehe
  [Abwesenheit im Plan eintragen](plan-bearbeiten.md#abwesenheit-im-plan-eintragen) und
  [Ein Monat Schritt für Schritt](beispiel.md#8-eine-krankmeldung-nach-dem-planen).

## Frei

Felder: **Datum**, **bis (optional)** und **Art**:

- **gewünscht:** ein Wunsch, an diesem Tag frei zu haben (in der Liste der Wünsche „frei gewünscht“). Die Planung
  erfüllt ihn, wenn es geht.
- **sicher:** ein fest zugesagter freier Tag, eine Vorgabe (in der Liste der Vorgaben „frei sicher“). Die Planung
  plant an diesem Tag nie einen Dienst.

## Wünsche

Felder: **Datum**, **bis (optional)**, **Art** und **Schicht (bei Schichtwunsch)**. Die Arten:

| Art | Bedeutung |
|---|---|
| arbeiten | irgendein Dienst |
| Schicht … | genau die gewählte Schicht |
| nicht Schicht … | jede andere Schicht oder frei |

Einen freien Tag wünscht man unter [Frei](#frei). Gibt es in den Bereichen der Person keine Schicht, bietet das
Formular nur **arbeiten** an und sagt statt der Schichtauswahl, wo man das unter Stammdaten ändert.

- Je Person und Tag gibt es einen Wunsch; ein neuer ersetzt den alten.
- Die Planung erfüllt Wünsche, so gut es geht, und verteilt die Erfüllung gleichmäßig: Wem in den Vormonaten
  weniger Wünsche erfüllt wurden, der kommt eher zum Zug.
- Je Person zählen höchstens so viele Wünsche, wie unter [Regeln](einstellungen.md#planungsziele) eingestellt ist
  (Standard 6), und zwar die ersten nach Datum. Die Spalte **Wünsche dieser Person (max. 6)** zeigt, wie viele es
  sind (in der Überschrift steht die eingestellte Zahl), und
  „(zu viele)“, wenn es mehr sind; die späteren zählen dann nicht.
- Ein Wunsch ist keine Zusage. Was fest gelten muss, ist eine Vorgabe.

## Vorgaben

Felder: **Datum**, **bis (optional)** und **Dienst**: eine Schicht aus den Bereichen der Person. Einen fest
zugesagten freien Tag trägt man unter [Frei](#frei) als **sicher** ein.

- Eine Vorgabe gilt fest. Die Planung ändert sie nie, auch nicht beim **Fixierungen lösen**. Entfernen lässt sie
  sich nur hier.
- Je Person und Tag gibt es eine Vorgabe; eine neue ersetzt die alte.
- **Wann verwenden:** für Dienste, die schon vereinbart sind (eine Schulung als Dienst, ein Tausch, ein Termin),
  und für freie Tage, die fest zugesagt sind. Für Änderungen, die nur diesen Plan betreffen, reicht es, die Zelle
  im Dienstplan von Hand zu setzen (sie ist dann [fixiert](begriffe.md#fixiert)).
- Eine Vorgabe kann eine Regel verletzen, etwa die Ruhezeit nach einem Nachtdienst. Dann zeigt die Prüfung einen
  Regelverstoß, und die Vorgabe ist zu ändern.

## Wenn jemand anderer inzwischen gespeichert hat

Im Serverbetrieb können mehrere Personen zugleich planen. Hat jemand anderer die Eingaben desselben Monats
gespeichert, seit man die Seite geöffnet hat, lädt das Programm beim **Hinzufügen** oder **Entfernen** die neue
Fassung und wendet die eigene Änderung darauf an, wenn ihre Tage unverändert sind („Gespeichert. Jemand anderes
hatte inzwischen andere Einträge gespeichert; sie sind jetzt auch geladen.“). Hat die andere Person dieselben Tage
geändert, wird nichts gespeichert, und die Seite zeigt die neue Fassung („Nicht gespeichert: jemand anderes hat
diese Tage inzwischen geändert. Die neue Fassung ist geladen, bitte prüfen.“). Ebenso geht **Rückgängig** dann nicht
mehr.
