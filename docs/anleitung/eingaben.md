# Abwesenheiten, Wünsche und Vorgaben

Unter **Eingaben** steht, was für den gewählten Monat feststeht oder gewünscht ist: wer abwesend ist, was sich
Personen wünschen und welche Dienste fest gelten. Die Eingaben kommen meist mit dem Datensatz aus dem Quellsystem;
hier ergänzt und ändert man sie, zum Beispiel bei einem Urlaub, der erst später bekannt wird. Eine Krankmeldung
nach dem Planen trägt man besser im Dienstplan ein (siehe [unten](#abwesenheiten)).

![Die Seite Eingaben, nummeriert](../screenshots/eingaben.png)

1. **Person für Abwesenheiten, Frei und Vorgaben:** Hier wählt man zuerst, für wen man etwas einträgt;
   alle Formulare darunter gelten für diese Person. Die Listen zeigen dann nur ihre Einträge, mit **Alle Personen** die aller (Formulare sagen dann, dass
   zuerst eine Person zu wählen ist).
2. [Abwesenheiten](#abwesenheiten)
3. [Frei](#frei)
4. [Wünsche](#wünsche) (schnell erfassen und Ergebnis im Plan)
5. [Vorgaben](#vorgaben)

Die Links **Abwesenheiten**, **Wünsche** und **Vorgaben** unter dem Titel springen zur jeweiligen Liste.

So trägt man etwas ein: Person wählen, in der Zeile über einer Liste die Felder ausfüllen, **Hinzufügen**. Der
Eintrag ist sofort gespeichert; unten erscheint „Hinzugefügt und gespeichert.“ mit **Rückgängig**, das ihn wieder
herausnimmt. **Entfernen** am Ende einer Zeile nimmt einen Eintrag ebenso sofort heraus („Entfernt und
gespeichert.“, auch mit **Rückgängig**). Ein eigenes Speichern gibt es nicht. Ist etwas eingetippt, aber noch nicht
hinzugefügt (auch im Schnellformular für Wünsche), fragt das Programm vor dem Wechsel der Seite oder des Monats „Es
gibt ungespeicherte Änderungen. Trotzdem verlassen?“; **Abbrechen** bleibt auf der Seite. Was schon hinzugefügt ist
oder leere Felder fragen nicht.

Datum: ein Datumsfeld des Browsers (mit kleinem Kalender, oder eintippen), nur Tage des Monats. **bis (optional)**
macht aus einem Tag einen Zeitraum: Bei Frei, Wünschen und Vorgaben entsteht ein Eintrag für jeden Tag.

Nach einer Änderung zeigt ein schon geplanter Monat „Plan veraltet: neu planen“: Der Plan kennt die neuen Eingaben noch
nicht. In einem abgeschlossenen Monat sind die Eingaben nur lesbar; zum Ändern den Monat zuerst unter **Ausgeben**,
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
  Ein fixierter Dienst oder eine Vorgabe bleibt auch beim Neu planen stehen; die Meldung nach **Hinzufügen** nennt
  solche Tage. Dann den fixierten Dienst im Dienstplan entfernen, eine Vorgabe unter **Vorgaben**.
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

### Schnell erfassen

Wünsche kommen oft als Text (Mail, Ticket): eine Person, ein paar Tage. Dafür steht oben auf der Seite **Wünsche
schnell erfassen**. Alles geht mit der Tastatur:

1. Bei **Person** einen Teil des Namens tippen; ist nur eine Person gemeint, genügt der Anfang („Ahornbichler A“),
   sonst aus der Liste wählen. **Tab**.
2. Bei **Frei an den Tagen** die Tage des Monats als Zahlen schreiben, mit Komma getrennt, Bereiche mit
   Bindestrich: `3, 5, 12-14`. **Tab**.
3. Bei **Dienstwunsch** mit den Pfeiltasten „arbeiten“ oder eine Schicht der Bereiche der Person wählen, bei **an den
   Tagen** die Tage schreiben. Beides darf leer bleiben. Dieselbe Person und derselbe Tag nur bei einem der beiden.
4. **Eingabetaste** (oder **Wünsche eintragen**). Alles ist sofort gespeichert; **Rückgängig** nimmt alle Wünsche
   dieser Zeile zusammen zurück. Das Feld **Person** ist danach leer und bereit für die nächste Person.

Eine fehlerhafte Zeile wird mit einem Satz abgelehnt, der sagt, welcher Teil nicht stimmt („„40“ liegt nicht im
Jänner 2027“), und nichts wird gespeichert. In der Liste darunter ändert **Ändern** einen Wunsch (er geht in die
Zeile oben; der neue Eintrag ersetzt ihn) und **Entfernen** löscht ihn.

### Was daraus wurde

Sobald es einen Plan gibt, zeigt die Liste in der Spalte **Im Plan** zu jedem Wunsch **erfüllt** oder **nicht
erfüllt**, bei nicht erfüllten den Grund, darüber die Zahl der erfüllten von den gezählten Wünschen:

| Grund | Bedeutung |
|---|---|
| Der Tag ist durch eine Vorgabe festgelegt. | eine Vorgabe oder fixierte Zelle am Tag ging vor |
| An dem Tag ist die Person abwesend. | eine Abwesenheit am Tag ging vor |
| Es zählen nur die ersten … Wünsche der Person nach Datum. | die Person hat mehr Wünsche als das Limit; die späteren zählen nicht mit (**nicht gezählt**) |
| Für die Person gilt an dem Tag für diese Schicht die Einschränkung „nie“. | der Schichtwunsch widerspricht einer Einschränkung der Person, siehe [Personen](personen.md) |
| Die Schicht ist für die Person an dem Tag „nur von Hand“ … | ebenso: Planen setzt diese Schicht für die Person nie selbst, von Hand geht sie |
| Im Plan: … Bedarf oder Regeln gingen vor, etwa weil die Schicht schon voll besetzt war. | ein Wunsch ist weich: Der Bedarf des Tages oder eine Regel hatte Vorrang. Ist die gewünschte Schicht schon voll besetzt, wäre die Person dort zu viel: Überbesetzung wiegt schwerer als jeder Wunsch, und ein Tausch mit jemandem aus der Schicht kostet oft mehr an Regeln (Dienstblöcke, einzelne freie Tage, Wechsel zwischen Tag und Nacht, Stunden), als der Wunsch bringt. Was die Person im Plan stattdessen hat, steht dabei |

Ist der Plan älter als die Eingaben, steht ein Hinweis dabei; nach dem nächsten Planen kann es anders sein.

Dieselbe Liste für alle Personen, mit einem Sprung zur Zelle im Plan, öffnet **Wünsche ansehen** im Dienstplan (siehe
[Wünsche ansehen](plan-bearbeiten.md#wünsche-ansehen)).

### Einzeln eintragen

Felder: **Datum**, **bis (optional)**, **Art** und **Schicht (bei Schichtwunsch)**. Die Arten:

| Art | Bedeutung |
|---|---|
| arbeiten | irgendein Dienst |
| Schicht … | genau die gewählte Schicht |
| nicht Schicht … | jede andere Schicht oder frei |

Einen freien Tag wünscht man unter [Frei](#frei). Gibt es in den Bereichen der Person keine Schicht, bietet das
Formular nur **arbeiten** an und sagt statt der Schichtauswahl, wo man das unter Stammdaten ändert.

- Eine [ruhende Schicht](stammdaten.md#eine-schicht-ruhen-lassen) steht ab 0.80.0 nicht zur Wahl, auch nicht bei den
  Vorgaben. Was vorher auf sie eingetragen wurde, bleibt stehen; einmal geändert oder entfernt, lässt es sich nicht
  wieder eintragen.
- Je Person und Tag gibt es einen Wunsch; ein neuer ersetzt den alten.
- Die Planung erfüllt Wünsche, so gut es geht, und verteilt die Erfüllung gleichmäßig: Wem in den Vormonaten
  weniger Wünsche erfüllt wurden, der kommt eher zum Zug.
- Je Person zählen höchstens so viele Wünsche, wie unter [Regeln](einstellungen.md#schwerpunkte-der-planung) eingestellt ist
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

Im Serverbetrieb können mehrere Personen zugleich planen. Die Seite holt den Stand des Monats etwa alle 30 Sekunden
von selbst, solange sie im Vordergrund ist, und sofort beim Zurückkehren in den Browser-Tab: Einträge anderer
erscheinen dann ohne Neuladen in den Listen. Steht der Cursor gerade in einem Feld, wartet das bis zum nächsten Mal;
Eingetipptes bleibt stehen. Hat jemand anderer die Eingaben desselben Monats gespeichert, seit die Seite sie zuletzt
geholt hat, lädt das Programm beim **Hinzufügen** oder **Entfernen** die neue
Fassung und wendet die eigene Änderung darauf an, wenn ihre Tage unverändert sind („Gespeichert. Jemand anderes
hatte inzwischen andere Einträge gespeichert; sie sind jetzt auch geladen.“). Hat die andere Person dieselben Tage
geändert, wird nichts gespeichert, und die Seite zeigt die neue Fassung („Nicht gespeichert: jemand anderes hat
diese Tage inzwischen geändert. Die neue Fassung ist geladen, bitte prüfen.“). Dieselbe Meldung kommt, wenn ein Wunsch
mit **Ändern** bearbeitet wird und jemand anderer genau diesen Wunsch inzwischen geändert oder entfernt hat. Ebenso
geht **Rückgängig** dann nicht mehr.
