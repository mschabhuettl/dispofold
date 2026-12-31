# Planen und Prüfen

Geplant wird im **Dienstplan** mit einem Klick auf **Planen**. Danach sagt die Zeile über dem Plan, ob er
verwendbar ist, und **Prüfen** listet alles auf, was nicht stimmt. Wie man einzelne Zellen ändert, steht unter
[Plan bearbeiten](plan-bearbeiten.md).

## Planen

1. Im **Dienstplan** auf **Planen** klicken. Hat der Plan schon Dienste, fragt das Programm zuerst, wie geplant
   werden soll (siehe [unten](#wie-soll-geplant-werden)). Die Planung rechnet im Hintergrund, die Laufzeit steht in
   der Zeile über dem Plan („Planung läuft (12 s)“, sobald ein besserer Plan gefunden ist mit „zuletzt besser vor
   3 s“). Man kann währenddessen auf anderen Seiten weiterarbeiten.
2. Während der Planung ist der Plan gesperrt: Zellen, Export, Monatsabschluss und Änderungen an den Daten dieses
   Monats gehen erst danach.
3. Die Planung endet von selbst nach der **Schrittzahl**, spätestens nach dem **Zeitlimit**. Beide legt die
   **Gründlichkeit** unter [Regeln, Erweitert](einstellungen.md#erweitert) fest: normal (Standard) 1 000 000
   Schritte, Zeitlimit 3600 Sekunden. Mit eigenen Daten von etwa 150 Personen dauert das auf einem üblichen
   Rechner einige Minuten, mit „schnell“ ein bis zwei. Die mitgelieferten Demodaten plant **Planen** bei „normal“
   mit den Schritten von „schnell“, also in ein bis zwei Minuten; die Zeile über dem Plan sagt das dazu. **Stopp** beendet sie früher; der beste Stand bis dahin bleibt erhalten. Am Ende meldet das Programm
   „Planung beendet“. Hat das Zeitlimit die Planung beendet, bevor sie ihre Schrittzahl erreichte, meldet es
   „Planung beendet: Zeitgrenze erreicht, Plan hängt vom Rechner ab“, und neben dem Status steht bis zur nächsten
   Planung **Zeitgrenze erreicht**: Derselbe Startwert ergibt dann auf einem anderen Rechner einen anderen Plan.
   Kürzere Schichten nach den Diensten für das Soll nimmt die Planung dann höchstens 30 Sekunden lang; was danach
   noch möglich ist, nimmt ein Lauf mit größerem Zeitlimit ([Regeln](../regeln.md)).

### Wie soll geplant werden?

![Die Frage, wie geplant werden soll](../screenshots/planen-frage.png)

Hat der Plan schon Dienste, fragt **Planen** „Wie soll geplant werden?“:

- **Nur Lücken füllen:** „Alle Dienste, freien Tage und Ersatzruhetage bleiben. Nur wo Besetzung fehlt, kommen
  Dienste dazu.“ Das Richtige für einen Plan, der schon ausgehängt ist, etwa nach einer Krankmeldung. Dienste, die
  keine Lücke schließen, nimmt die Planung am Ende wieder heraus.
- **Verbessern:** „Beginnt beim jetzigen Plan und darf alles ändern, was nicht fixiert ist.“ Auch Dienste anderer
  Personen können sich dabei verschieben.
- **Ganz neu planen:** „Beginnt von vorne. Nur fixierte Dienste und Vorgaben bleiben.“ Hilft, wenn der Plan in
  einer schlechten Lösung festsitzt, etwa nach großen Änderungen am Bedarf. Eine Wiederholung mit demselben
  Ergebnis gelingt nur so.

Vorgewählt ist **Nur Lücken füllen**, sobald der Plan gedruckt oder exportiert wurde oder der Monat begonnen hat;
das Fenster sagt es dann. Sonst ist **Verbessern** vorgewählt. **Abbrechen** plant nicht. Ein Plan ohne Dienste
wird ohne Frage geplant.

Fixierte Zellen (von Hand gesetzt) und Vorgaben bleiben bei jeder Art, wie sie sind. Eine Abwesenheit, die unter
**Eingaben** auf einen geplanten Dienst eingetragen wird, bleibt ein Konflikt, bis man den Dienst in der Zelle
entfernt; **Verbessern** und **Ganz neu planen** entfernen ihn auch, wenn er nicht fixiert ist, **Nur Lücken
füllen** nicht. Eine Krankmeldung trägt man deshalb besser in der Zelle ein (siehe
[Abwesenheit im Plan eintragen](plan-bearbeiten.md#abwesenheit-im-plan-eintragen)).

**Wann neu planen:** nach jeder Änderung, die den Hinweis
[„Plan veraltet: neu planen“](#hinweis-plan-veraltet-neu-planen) bringt, und wenn der Plan Regelverstöße oder
offene Dienste hat, die ein neuer Lauf beheben kann. Von Hand gesetzte Zellen bleiben dabei.

### Plan fixieren und Fixierungen lösen

Das Menü **Plan** neben **Planen** fixiert den ganzen Plan oder löst ihn:

- **Plan fixieren:** fixiert alle Dienste und Ersatzruhetage des Monats. Eine spätere Planung ändert sie nicht
  mehr; freie Tage bleiben offen. Meist reicht stattdessen **Nur Lücken füllen**.
- **Fixierungen lösen:** löst alle Fixierungen des Monats, auch die einzeln gesetzten, damit die nächste Planung
  auch diese Zellen ändern darf. Vorgaben aus den **Eingaben** bleiben.

### Eigene Planungswerte

> **Für den Anfang überspringen:** Die Standardwerte passen; diese Werte braucht man nur für eine zweite Variante
> oder einen schnellen Entwurf.

Startwert, Zeitlimit und Schrittzahl stehen unter **Einstellungen → Für Fachleute**, Teil **Planung**. Sie gelten
nur in diesem Browser und bis zum Abmelden. Alle Felder sind optional; ein leeres Feld
(„Standard“) nimmt den Wert, den die IT eingestellt hat (siehe [betrieb.md](../betrieb.md)). Weicht ein Wert ab,
steht im Dienstplan unter **Planen** die Zeile **Eigene Planungswerte aktiv** mit den Werten, auch nach dem
Neuladen und in anderen Tabs; auch die Frage vor dem Planen nennt sie. Ein Startwert 1 ist der Standard und
keine Abweichung. Beim Abmelden und bei jeder neuen Anmeldung, auch nach einer abgelaufenen
Sitzung, gelten wieder die Standardwerte: Am gemeinsamen Rechner der Leitstelle plant niemand mit den Werten
einer anderen Person. Im Desktop-Programm ohne Anmeldung bleiben sie bis zum Zurücksetzen. **Ändern** führt zu
den Feldern, **Auf Standard zurücksetzen** löscht alle drei Werte.

- **Startwert (Seed):** der Startwert für den Zufall der Planung, Standard 1. Gleiche Daten, gleicher
  Ausgangsplan, gleicher Startwert und gleiche Schrittzahl ergeben denselben Plan, sofern die Planung vor dem
  Zeitlimit endet. Ein anderer Startwert ergibt einen anderen, ähnlich guten Plan. **Wann ändern:** wenn man
  eine zweite Variante sehen will.
- **Zeitlimit (s):** wie viele Sekunden die Planung höchstens rechnet, mindestens 5, höchstens 86 400 (ein Tag); leer nach der
  Gründlichkeit (normal 3600). Ein Sicherheitsnetz für langsame Rechner.
- **Schrittzahl:** nach wie vielen geprüften Änderungen die Planung aufhört; leer nach der Gründlichkeit (normal
  1 000 000). Unabhängig von der
  Geschwindigkeit des Rechners, deshalb wiederholbar. **Wann ändern:** mehr Schritte für einen etwas besseren
  Plan, wenn die Zeit da ist; weniger für einen schnellen Entwurf.

Die **Bewertung** des Plans in Worten steht unter **Prüfen**, siehe [Kennzahlen des Plans](#kennzahlen-des-plans).

## Das Ergebnis lesen

Die Zeile über dem Plan sagt mit einem Urteil und einer Zahl, wie es um den Plan steht:

![Die Zeile über dem Plan, nummeriert](../screenshots/statuszeile.png)

1. **Überschrift** in Farbe:
   - grün „Plan verwendbar“: keine Regelverstöße, kein offener Dienst;
   - gelb „… Dienste offen (… Stunden unbesetzt)“: so viele Dienste fehlen noch, mit den unbesetzten Stunden
     (fehlende Personen mal Stunden), siehe [Offene Dienste](begriffe.md#offene-dienste);
   - rot „… Regelverstöße“: Der Plan verletzt eine Regel. Gibt es Regelverstöße und offene Dienste, stehen nur
     die Regelverstöße da; sie kommen zuerst;
   - ohne Farbe „Für diesen Monat gibt es noch keinen Plan.“;
   - während der Planung „Planung läuft (… s)“ und, sobald ein besserer Plan gefunden ist, „zuletzt besser vor
     … s“.

   Nie grün ist ein Plan ohne einen Dienst oder einer, in dem ein Bereich keinen Bedarf hat: Dort wird niemand
   eingeteilt, und offen kann dort gar nichts sein. Gelb steht dann „Kein Bereich hat Bedarf: niemand
   eingeteilt“ oder die Zahl der Bereiche ohne Bedarf; den Bedarf ändert man unter
   [Bereiche, Schichten und Bedarf](stammdaten.md).
2. **Status:** **noch kein Plan**, **Entwurf**, **Entwurf (abgebrochen)** oder **abgeschlossen**. **Entwurf
   (abgebrochen)** heißt: Die letzte Planung wurde mit **Stopp** beendet oder durch einen Neustart (etwa für ein
   Update) abgebrochen, der Plan ist ihr Stand bis dahin. Das bleibt so, bis der Monat wieder geplant wird. Ebenso
   heißt ein Plan nach dem Wiederöffnen des Monats, nach dem Einspielen eines Plans und wenn ein leerer Plan von Hand
   begonnen wurde. Der Grund steht daneben: **mit „Stopp“ beendet**, **durch einen Neustart abgebrochen**, **Monat
   wieder geöffnet**, **Plan eingespielt** oder **von Hand begonnen** (bei Plänen aus früheren Versionen fehlt er). Daneben,
   wenn es zutrifft:
   - **Plan veraltet: neu planen**, siehe [unten](#hinweis-plan-veraltet-neu-planen).
   - **Letzte Planung fehlgeschlagen**, wenn ein Lauf mit einem Fehler abgebrochen ist; dann noch einmal
     planen, bei Wiederholung mit **Ganz neu planen**.
3. **Kennzahlen und Hinweise unter „Prüfen“:** Wie gut der Plan sonst ist, steht unter **Prüfen**, siehe
   [Kennzahlen des Plans](#kennzahlen-des-plans).

![Die Zeile über dem Plan mit offenen Diensten](../screenshots/statuszeile-offen.png)

Mit offenen Diensten ist die Überschrift (1) gelb. **Zur ersten Lücke springen** (2) führt zur ersten Lücke im
Plan. Ein Klick auf die Zahl eines Tages in der Zeile **Lücken** des Dienstplans listet die Lücken dieses
Tages mit Bereich, Uhrzeit und fehlender Besetzung, jeweils mit der Liste
[Wer kann einspringen?](plan-bearbeiten.md#wer-kann-einspringen). Die Zahl der offenen Dienste ist nicht immer
die Zahl der Lücken: Lücken, die direkt aneinander anschließen, zählen zusammen als ein Dienst, soweit sie in die
längste Schicht des Bereichs passen; fehlen zwei Personen zugleich, sind es zwei.

![Die Zeile über dem Plan vor dem Planen](../screenshots/statuszeile-leer.png)

Vor dem Planen steht dort nur „Für diesen Monat gibt es noch keinen Plan.“

**Was ist ein guter Plan?** Keine Regelverstöße (sonst darf er so nicht verwendet werden) und keine offenen
Dienste, die sich besetzen lassen. Die Zahlen der Qualitätsregeln sind nie 0; sie helfen, zwei Läufe zu vergleichen. Wichtige
Regeln im Einzelnen (alle mit **i** auf der Seite **Regeln**, ausführlich in [regeln.md](../regeln.md)):

- **Freie Sonntage:** Jede Person hat im Kalendermonat mindestens so viele Sonntage ohne Dienst wie eingestellt
  (Standard 2; 0 schaltet die Regel aus). Ein Sonntag ist nur frei, wenn kein Dienst ihn berührt, auch kein
  Nachtdienst von Samstag auf Sonntag; Abwesenheiten zählen als frei.
- **Höchststunden im Monat:** Die Stunden einer Person im Monat (Dienste, angerechnete Abwesenheitstage und
  Ersatzruhe) dürfen das Soll (beim festen Anteil je Monat: das Ziel) höchstens um eine Toleranz übersteigen,
  voreingestellt 10 %. Das Programm plant nie
  darüber. Ein von Hand gesetzter Dienst darf darüber gehen, zählt dann aber als Regelverstoß. Die gesetzlichen
  Grenzen wie die Höchstarbeitszeit je Woche gelten unabhängig davon. Beim festen Anteil zählt für die Obergrenze
  das echte, nicht das verkleinerte Ziel.
- **Wochenschnitt:** Im Durchrechnungszeitraum (Standard: das Kalenderhalbjahr) arbeitet eine Person im Schnitt
  höchstens ihre eigenen Wochenstunden plus einen Spielraum (Standard 10 %), nie mehr als 46,16 h je Woche. Ein
  Regelverstoß ist das erst, wenn die Historie alle Vormonate des Zeitraums enthält.
- **Frei mitten in einer Abwesenheit:** Ein Feiertag, Samstag oder Sonntag zwischen zwei Werktagen mit Urlaub,
  Krankenstand oder einer anderen Abwesenheit, die das Soll senkt, bleibt frei (abschaltbar).
- **Lücken** sind kein Fehler der Planung: Reicht das Personal nicht, bleibt der Dienst offen. Ist
  jemand frei und darf den Dienst machen, wird eine Lücke immer zuerst gefüllt.

### Hinweis „Plan veraltet: neu planen“

Neben dem Status kann der Hinweis **Plan veraltet: neu planen** stehen. Er bedeutet: Der Plan passt nicht mehr
ganz zu den Daten, bitte neu planen. Den Grund zeigt das **i** neben dem Hinweis, mit der Maus oder mit Tab und
Enter; ein Bildschirmleser liest ihn vor:

- „Eingaben, Stammdaten, Regeln, Gewichte oder die Historie der Vormonate wurden nach dieser Planung geändert, oder
  eine neue Version bewertet Pläne anders (andere Standardgewichte oder Regeln).“ Nach einem Update auf eine solche
  Version zeigen geplante Monate den Hinweis deshalb einmal.
- „Der Plan des Vormonats wurde nach dieser Planung geändert (Ruhezeiten am Monatsanfang).“ Die Ruhezeiten am
  Monatsanfang hängen von den letzten Diensten des Vormonats ab, deshalb nimmt die Planung sie aus dem
  gespeicherten Plan des Vormonats.

Zellen, die man von Hand ändert, machen den Plan nicht veraltet: Sie sind Teil des Plans. Der Hinweis verschwindet
erst mit der nächsten Planung. Abschließen lässt sich ein veralteter Monat nur mit **Trotzdem abschließen**.

## Prüfen

Unter **Planen**, **Prüfen** stehen die Probleme des Plans. Daneben steht der Reiter **Fairness** (siehe
[Auswertungen](auswertungen.md#fairness)). Die Rolle „nur lesen“ sieht unter **Planen** nur **Dienstplan** und
**Fairness**.

### Probleme

![Prüfen, Probleme, nummeriert](../screenshots/pruefen.png)

Die Seite steht in der Reihenfolge, in der man arbeitet. Oben steht nur, was zu tun ist: das Urteil, dann die
Regelverstöße und die Lücken, jeweils nur, wenn es welche gibt. Darunter eine Klappe mit den Hinweisen zur
Qualität, zuletzt die Stammdaten. Regelverstöße und Lücken stehen offen. Die Hinweise haben eine gemeinsame
Kopfzeile mit Anzahl und den drei häufigsten Regeln. Was die Zahlen bedeuten, steht auch unter [Was die Zahlen bedeuten](zahlen.md#prüfen).

- **Das Urteil** oben: „Nichts zu tun: 0 Regelverstöße, 0 offene Dienste“ oder „Zuerst: …“ mit dem, was zuerst zu
  tun ist: neu planen, wenn der Plan veraltet ist, dann die Regelverstöße beheben, dann die offenen Dienste
  besetzen, etwa „Zuerst: 2 offene Dienste besetzen“. Darunter stehen die unbesetzten Stunden und der Status.
  Ein Knopf führt zum ersten Regelverstoß, sonst zur ersten Lücke. Sind beide erledigt, entfällt der Knopf.
- **Regelverstöße:** jeder Verstoß gegen eine Regel, die der Plan einhalten muss, nach Regel gruppiert, mit der
  Zahl der Einträge in einer kleinen Überschrift; alle Einträge sind sichtbar. Darüber je Regel ein roter
  Knopf, der Person und Tag listet.
- **Lücken**, siehe [unten](#lücken).
- **Hinweise zur Qualität** (mit der Zahl der Hinweise), zugeklappt. Der Plan ist trotzdem
  verwendbar; hier lässt er sich noch verbessern. Aufgeklappt:
  - „Am häufigsten“: die drei Regeln mit den meisten Hinweisen; ein Klick auf eine zeigt unter **Alle Hinweise**
    nur ihre Einträge.
  - **Alle Hinweise:** jede Überbesetzung, jeder Dienst ohne Bedarf und die Qualitätsregeln mit großem Anteil an
    den Abzügen der Planqualität (dieselben wie die Knöpfe unter **Kennzahlen des Plans**), ein Eintrag je Treffer:

  1. **Gruppieren nach** ordnet die Liste nach **Regel** (Standard), **Person** oder **Tag**.
  2. Die drei Auswahlen daneben zeigen nur eine **Regel**, eine **Person** oder einen **Tag** (Standard: alle).
     Darunter steht die Zahl der Einträge.
  3. Jede Gruppe steht offen unter einer kleinen Überschrift mit Namen und Anzahl. Es gibt keine weiteren
     Klappen innerhalb der Hinweise.
- **Kennzahlen des Plans**, nach der Hinweisliste in derselben Klappe, siehe [unten](#kennzahlen-des-plans).
- **Stundenkonto: Rest passt nicht in den Monat**, in derselben Klappe, wenn es Personen betrifft, siehe
  [Stunden treffen](einstellungen.md#schwerpunkte-der-planung).
- **Ersatztag 24./31.12. ohne Gutschrift**, in derselben Klappe, wenn eine Abwesenheit an einem Tag 0 h gutschreibt,
  weil kein Ersatztag offen war oder er erst ab dem Folgemonat eintragbar ist, siehe
  [Was die Zahlen bedeuten](zahlen.md#prüfen).
- **Stammdaten**, siehe [unten](#stammdaten).

Ein Eintrag nennt die Gruppe (**Regelverstoß**, **Bedarf**, **Qualität**), die Person (ein Klick öffnet ihre Seite)
oder bei Bedarfseinträgen die **Zeitachse** (sie öffnet sich auf Bereich und Tag des Eintrags), den Tag und eine
kurze Erklärung, etwa bei der täglichen Ruhezeit „Nur … h Ruhe nach Dienst … am …“.

**Wie man die Liste abarbeitet:** wie das Urteil sagt: zuerst die **Regelverstöße**, denn ein Plan mit
Regelverstößen darf so nicht verwendet werden; dann die Lücken; die Hinweise zur Qualität zuletzt und nur,
wo eine Zahl auffällt (eine Person mit vielen Treffern). Typische Regelverstöße und was zu tun ist:

| Eintrag | Ursache | Was tun |
|---|---|---|
| Abwesenheit | ein Dienst an einem Tag, für den unter **Eingaben** nachträglich eine Abwesenheit eingetragen wurde | die Zelle anklicken, **Dienst entfernen (frei)**, oder mit **Verbessern** neu planen. Eine Krankmeldung künftig in der Zelle eintragen (**Abwesenheit eintragen …**): Dann entsteht kein Konflikt |
| Tägliche Ruhezeit, Wöchentliche Ruhezeit | ein von Hand gesetzter Dienst oder eine Vorgabe zu knapp nach dem vorigen Dienst | einen anderen Dienst oder eine andere Person wählen, die Vorgabe ändern |
| Höchststunden im Monat | ein von Hand gesetzter Dienst bringt die Person über ihr Ziel plus Toleranz | jemand anderen einteilen |
| Beschäftigungszeitraum | ein Dienst vor dem Eintritt, nach dem Austritt oder nach dem Ausschluss aus dem Quellsystem | den Dienst entfernen oder neu planen |
| Einschränkung „nie“ | ein Dienst, den die Person laut Einschränkung „nie“ nicht macht | den Dienst entfernen oder die Einschränkung prüfen |

### Lücken

![Lücken mit der Liste Wer kann einspringen?](../screenshots/pruefen-bedarf.png)

Die offene Tabelle zeigt zunächst die ersten 20 Lücken mit Tag, Bereich, Zeit und der Zahl fehlender Personen.
Bei mehr Lücken zeigt der Knopf „Alle … Lücken zeigen“ unter der Tabelle die restlichen Zeilen. Beim erneuten
Öffnen der Seite beginnt die Tabelle wieder mit 20 Zeilen; im Druck sind immer alle Lücken sichtbar. Darüber
steht die Zahl der offenen Dienste wie in der Zeile über dem Plan. Der Bereich verlinkt auf die **Zeitachse**
für diesen Tag; das Info-Symbol daneben nennt die betroffenen Funktionen. **Wer kann einspringen?** öffnet die Personen
in einem Popover über der Seite; ein Klick auf einen Namen setzt den Dienst. Escape schließt den Popover und
setzt den Fokus zurück auf den Knopf. Siehe
[Wer kann einspringen?](plan-bearbeiten.md#wer-kann-einspringen). Während einer Planung und in einem
abgeschlossenen Monat fehlt dieser Knopf.

Bleibt eine Lücke, obwohl niemand einspringen kann, gibt es drei Wege: jemanden von Hand einteilen (die Prüfung
zeigt danach, ob das eine Regel verletzt), den Bedarf an diesem Tag prüfen oder die Lücke bewusst offen lassen und
den Monat mit **Trotzdem abschließen** abschließen.

### Kennzahlen des Plans

![Die Kennzahlen des Plans, die Liste hinter einem Knopf geöffnet](../screenshots/treffer.png)

Zahlen, die sagen, wie gut der Plan ist. Keine davon ist ein Fehler; auch ein sehr guter Plan hat sie.

- **Bewertung:** in Worten Regelverstöße, fehlende Besetzung und Überbesetzung in Personenstunden und die Abzüge
  der Planqualität, etwa „Regelverstöße 0, fehlende Besetzung 0 Personenstunden, Überbesetzung 74,5
  Personenstunden, Qualität: Abzüge vor allem durch Dienstblöcke 41 %, Einzelne freie Tage 22 %, Wünsche 9 %“ (die
  Qualitätsregeln mit dem größten Anteil an den Abzügen); die Abzüge als Zahl stehen hinter dem „i“, die Rohzahl im
  Tooltip (siehe
  [Begriffe](begriffe.md#bewertung)).
- **Überbesetzung:** Personenstunden über der Höchstbesetzung (wo keine gesetzt
  ist, über der Mindestbesetzung) und Dienste, die keinen Bedarf abdecken.
- **Einzelne freie Tage** und **Tage außerhalb der Blocklänge**, wenn ihre Regel keinen eigenen Knopf hat: freie
  Tage zwischen zwei Diensten und um wie viele Tage die Dienstblöcke kürzer oder länger sind als unter **Regeln**
  eingestellt. Beide sollen klein sein.
- **Betroffene Regeln:** je Qualitätsregel mit großem Anteil an der Bewertung (höchstens die fünf größten) ein
  Knopf mit der Zahl der Treffer; die roten Knöpfe der Regelverstöße stehen oben bei den Regelverstößen. Ein Klick
  listet Person und Tag mit einer kurzen Erklärung; ein Klick auf einen Eintrag öffnet die Seite der Person.

### Stammdaten

![Ein Eintrag der Prüfung der Stammdaten](../screenshots/pruefen-stammdaten.png)

Unabhängig vom Plan, was in den Stammdaten fehlt oder nicht zusammenpasst, manches mit dem Vermerk **Hinweis**. Jeder
Eintrag sagt, was zu tun ist, und verweist auf die Person, die **Stammdaten** (beim Bedarf auf seine Zeile) oder die
**Regeln**:

| Hinweis | Was tun |
|---|---|
| „… hat keinen Bereich und wird nie eingeplant.“ | auf der Seite der Person mindestens einen Bereich zuordnen |
| „In ihrem Bereich gibt es keine Schicht.“ | für den Bereich Schichten anlegen oder der Person einen anderen Bereich zuordnen |
| „Einschränkungen „Nie“ schließen jede Schicht ihrer Bereiche aus.“ | die Einschränkungen der Person prüfen |
| „Bereich … hat keinen Bedarf.“ | Bedarf für den Bereich anlegen, sonst zählt jeder Dienst dort als Überbesetzung |
| „Bereich …, Mo 07:00-15:00: an … Tagen kann niemand eingeplant werden (ab …).“ | für eine Bedarfszeile gibt es an diesen Tagen niemanden, der beschäftigt ist, den Bereich hat, nicht abwesend ist und eine Schicht des Bereichs zu dieser Zeit machen darf („Nur von Hand“ zählt als möglich): Personen den Bereich zuordnen, Einschränkungen „Nie“ und Abwesenheiten prüfen oder den Bedarf ändern. Der Verweis **Zum Bedarf** zeigt die Zeile in den Stammdaten |
| „Bereich …, Mo 05:00-13:00 am Folgetag: Kein Dienst des Starttags reicht bis zum Ende dieses Zeitraums, …“ (ab 0.81.0) | den Zeitraum früher enden lassen oder beim nächsten Tag selbst eintragen, siehe [Bedarf am Folgetag](stammdaten.md#bedarf-am-folgetag) |
| „Bereich …: Am … gibt es nur Bedarf am Folgetag. …“ (ab 0.81.0) | nichts, wenn das so gewollt ist; sonst für das Datum auch die Zeiträume des Tages selbst eintragen |
| „Bereich …: Für Feiertage gibt es nur Bedarf am Folgetag. …“ (ab 0.81.0) | nichts, wenn das so gewollt ist; sonst **Feiertag** beim Bedarf am Folgetag abwählen oder für **Feiertag** auch die Zeiträume des Tages selbst eintragen |
| „Die gewohnte Verteilung … ergibt … statt 100 %.“ | die Anteile so ändern, dass sie 100 % ergeben |
| „Die gewohnte Verteilung nennt den Bereich …, den die Person nicht hat.“ | den Anteil entfernen oder den Bereich zuordnen |
| „Der Nachtanteil der gewohnten Verteilung zählt nicht, …“ | nichts, wenn das so gewollt ist (Einstellung **Nachtdienste** oder nie Nacht) |
| „… bekommt keine Nachtdienste: …“ | soll die Person Nächte machen, einen Nachtanteil eintragen oder unter Regeln „Gleichmäßig“ wählen |

Ohne Plan zeigt die Seite nur die Prüfung der Stammdaten. Es lohnt sich, sie vor dem ersten Planen eines Monats
anzusehen.
