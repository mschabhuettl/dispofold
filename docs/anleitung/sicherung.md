# Sicherung

Eine Vollsicherung hält alle Daten von Dispofold in einer einzigen, verschlüsselten Datei: Stammdaten, Eingaben und
Pläne aller Monate, die Zahlen abgeschlossener Monate, Regeln, geladene Korrekturen und die Einstellungen der
Erweiterungen. Nicht darin sind Passwörter und Anmeldedaten, die auf diesem Rechner gewählten Ordner der
Erweiterungen und die Update-Einstellungen. Mit der Datei und ihrem Passwort lässt sich der ganze Stand später
wiederherstellen, im Programm am eigenen Rechner wie am Server, auch auf einem anderen Rechner.

Die Seite liegt unter **Einstellungen → Für Fachleute → Sicherung**. Sie steht nur der Rolle Planung zur Verfügung. Die
Seite hat zwei Teile: **Sicherung erstellen** und **Sicherung prüfen oder wiederherstellen**.

## Sicherung erstellen

1. Unter **Passwort der Sicherung** ein Passwort mit mindestens 12 Zeichen eingeben. Ein Satz aus mehreren Wörtern
   lässt sich gut merken.
2. Dasselbe Passwort unter **Passwort wiederholen** noch einmal eingeben.
3. **Sicherung erstellen** wählen. Während die Sicherung entsteht, läuft das Programm weiter; die Seite zeigt, seit
   wie vielen Sekunden.
4. Der Browser lädt die Datei herunter, im Programmfenster am eigenen Rechner landet sie im Ordner Downloads. Sie
   heißt `Dispofold-Sicherung-JJJJ-MM-TT-HHMMZ.dfsicherung`, etwa
   `Dispofold-Sicherung-2027-01-31-1645Z.dfsicherung`. Datum und Uhrzeit im Namen sind Weltzeit (UTC), daran erinnert
   das `Z`: In Österreich ist es im Winter eine Stunde später, im Sommer zwei, hier also 17:45 Uhr. Die Seite zeigt
   unter **Erstellt am** die Uhrzeit vor Ort. Bis Version 0.82.0 fehlte das `Z`, der Name trug die Uhrzeit des
   Rechners, auf dem Dispofold läuft. Die Meldung danach nennt Name, Größe und Dauer.

!!! warning "Das Passwort nicht verlieren"
    Dispofold speichert das Passwort nirgends. Ohne das Passwort lässt sich die Sicherung weder prüfen noch
    wiederherstellen. Ist es verloren, ist die Sicherung unbrauchbar: Niemand kann es zurückholen. Das Passwort
    getrennt von der Datei aufbewahren.

Die Datei enthält Personaldaten. Sie gehört an einen sicheren Ort, am besten zusätzlich auf einen anderen Rechner oder
ein anderes Laufwerk: Eine Sicherung auf demselben Rechner hilft nicht, wenn dieser ausfällt.

## Sicherung prüfen

Prüfen ändert nichts an den Daten. Unter **Sicherung prüfen oder wiederherstellen**:

1. Unter **Sicherung (Datei mit der Endung .dfsicherung)** die Datei wählen.
2. Unter **Passwort der Sicherung** das Passwort eingeben, mit dem die Sicherung erstellt wurde. Hier gibt es keine
   Mindestlänge; Groß- und Kleinschreibung zählen.
3. **Prüfen** wählen. Die Seite zeigt, seit wie vielen Sekunden die Datei hochgeladen und gelesen wird.

Ohne Passwort sagt die Prüfung nur, ob dieses Programm die Datei lesen kann. Mit dem Passwort liest sie die ganze
Sicherung so wie beim Wiederherstellen; bei einer großen Sicherung dauert das genauso lange. Danach steht da „Die
Sicherung ist in Ordnung und lässt sich wiederherstellen“, und eine Übersicht zeigt:

- **Erstellt am**: Datum und Uhrzeit der Sicherung;
- **Programmversion**: die Version von Dispofold, die sie erstellt hat;
- **Erstellt mit**: **Desktop-Programm** oder **Server**;
- eine Tabelle mit **Inhalt** und **Zeilen**: wie viele Zeilen je Art von Daten die Sicherung hat (etwa **Pläne**,
  **Eingaben der Monate**, **Regeln**).

Eine Sicherung, die die Prüfung mit Passwort besteht, lässt sich wiederherstellen. Es lohnt sich, eine neue Sicherung
gleich einmal zu prüfen, solange das Passwort noch frisch ist.

![Das Ergebnis der Prüfung: Erstellt am, Programmversion, Erstellt mit und die Zeilen je Inhalt](../screenshots/sicherung-pruefen.png)

## Wiederherstellen

Wiederherstellen ersetzt alle Daten von Dispofold durch die der Sicherung. Was seit der Sicherung geändert wurde,
ist danach nicht mehr da. Der Teil **Wiederherstellen** erscheint erst, wenn die Sicherung mit ihrem Passwort geprüft
ist.

1. Die Sicherung wie oben mit ihrem Passwort prüfen und die Übersicht lesen: Stimmt das Datum unter **Erstellt am**?
2. Vor dem Ersetzen werden die jetzigen Daten gesichert:
   - Im Programm am eigenen Rechner macht Dispofold das selbst: Es sichert die jetzigen Daten mit demselben
     Passwort im Datenordner, im Ordner `daten/vollsicherungen`, als
     `Dispofold-Sicherung-JJJJ-MM-TT-HHMMZ-vor-Wiederherstellen.dfsicherung`. Dispofold behält davon die neuesten 5.
     Von dort lassen sie sich genauso wiederherstellen.
   - Ob der Server vorher selbst eine Sicherung anlegt, hängt von seiner Einrichtung ab. Deshalb zuerst oben auf
     derselben Seite eine Sicherung der jetzigen Daten erstellen, herunterladen und die Datei aufbewahren. Bis diese Sicherung heruntergeladen ist,
     steht da „Erst die jetzigen Daten sichern und herunterladen“, und das Häkchen lässt sich nicht setzen.
3. Andere offene Fenster mit Dispofold schließen; am Server allen Bescheid geben, die gerade damit arbeiten, auch
   anderen Nutzerinnen und Nutzern: speichern und Dispofold schließen. Änderungen aus einem Fenster, das schon vor dem
   Wiederherstellen offen war, lehnt Dispofold danach meist ab; manche nimmt es aber an (etwa im Dienstplan, bei
   Korrekturen oder bei Erweiterungen), und sie ändern dann die wiederhergestellten Daten.
4. Das Häkchen „Ja, alle Daten durch diese Sicherung vom … ersetzen“ setzen (mit dem Datum der Sicherung).

   ![Der Teil Wiederherstellen mit gesetztem Häkchen und der Schaltfläche Alle Daten ersetzen](../screenshots/sicherung-wiederherstellen.png)

5. **Alle Daten ersetzen** wählen. Die Seite zeigt, seit wie vielen Sekunden es läuft. Bitte warten und Dispofold
   nicht schließen.
6. Danach meldet die Seite, dass wiederhergestellt ist, in der Regel mit dem Tag der Sicherung, und wo die bisherigen
   Daten liegen, wenn Dispofold sie selbst gesichert hat. **Neu laden** wählen.
   - Im Programm am eigenen Rechner auch jedes andere Fenster mit Dispofold neu laden, das noch offen ist, bevor dort
     weitergearbeitet wird.
   - Am Server sehen alle anderen, die gerade angemeldet sind, den alten Stand, bis sie Dispofold neu laden. Deshalb
     allen Bescheid geben: erst neu laden, dann weiterarbeiten.

   ![Die Meldung nach dem Wiederherstellen mit dem Ort der bisherigen Daten und der Schaltfläche Neu laden](../screenshots/sicherung-wiederhergestellt.png)

Meldet Dispofold beim Wiederherstellen einen Fehler, der sagt, was zu tun ist, sind die bisherigen Daten unverändert;
anders nur in den zwei Fällen mit offenem Ausgang unten. Während Dispofold die Daten
ersetzt, warten Änderungen von anderen Seiten bis zu 30 Sekunden; danach speichert Dispofold sie nicht und bittet,
die Seite neu zu laden. Bricht die Verbindung ab, während die Daten ersetzt werden, oder kommt keine vollständige Antwort, ist
offen, ob das Wiederherstellen fertig wurde: dann nicht noch einmal starten, sondern die Seite neu laden und nachsehen, welche
Daten da sind; erst wenn noch die alten da sind, noch einmal wiederherstellen. Kann Dispofold selbst nicht
feststellen, ob gespeichert wurde, können die Daten schon teilweise ersetzt sein: die Seite neu laden und prüfen,
ob die Daten stimmen; stimmen sie nicht, die Sicherung der bisherigen Daten aus Schritt 2 einspielen. Bis das
geprüft ist, nicht weiterarbeiten.

![Die Meldung bei offenem Ausgang: nicht noch einmal starten, nur die Seite neu laden](../screenshots/sicherung-offen.png)

Ein Plan, der gerade berechnet wird, verhindert das Wiederherstellen; Pläne, die in der Sicherung gerade berechnet
wurden, sind danach angehalten. Eine Sicherung aus einer älteren Version bringt Dispofold beim
Wiederherstellen auf den eigenen Stand.

## Wenn etwas nicht klappt

| Meldung (gekürzt) | Bedeutung | Was tun |
|---|---|---|
| Das Passwort der Sicherung ist falsch. | Das Passwort passt nicht zu dieser Datei, oder das Feld ist leer | das Passwort eingeben, mit dem die Sicherung erstellt wurde; Groß- und Kleinschreibung zählen |
| Die Sicherung stammt von einer neueren Version von Dispofold (…). | Ein neueres Programm hat die Sicherung erstellt, oder eine neuere Fassung der Regeln oder einer Erweiterung steckt darin, die dieses Programm noch nicht kennt | zuerst Dispofold aktualisieren (siehe [Updates](updates.md)), dann noch einmal |
| Die Datei ist keine Sicherung von Dispofold oder unvollständig. | Eine andere Datei, ein abgebrochener Download oder eine Datei, in der Teile fehlen | die Datei mit der Endung `.dfsicherung` wählen, so wie Dispofold sie erstellt hat |
| Die Datei ließ sich nicht lesen oder die Verbindung brach ab. | Der Browser konnte die Datei nicht lesen, oder das Hochladen wurde unterbrochen | die Datei noch einmal wählen und noch einmal versuchen |
| Das Passwort der Sicherung enthält ein ungültiges Zeichen … | Beim Sichern: ein Zeichen, das Dispofold nicht annimmt. Beim Wiederherstellen: die Sicherung stammt nicht von Dispofold | beim Sichern ein Passwort ohne dieses Zeichen wählen; beim Prüfen das Passwort noch einmal eingeben; zum Wiederherstellen eine Sicherung nehmen, die Dispofold erstellt hat |
| Die Sicherung ist beschädigt und lässt sich nicht lesen. | Die Datei wurde verändert oder beim Kopieren beschädigt | eine andere Kopie dieser Sicherung oder eine andere Sicherung nehmen |
| Die Datei ist zu groß für eine Sicherung (höchstens 1 GiB). | Eine Sicherung ist nie größer | die richtige Datei wählen |
| Gerade läuft eine andere Sicherung, Prüfung oder Änderung der Daten. | Es läuft immer nur eine Sicherung, Prüfung oder Wiederherstellung | gleich noch einmal versuchen |
| Ein Plan wird gerade berechnet. … | Während einer Planung lässt sich nicht wiederherstellen | die Planung abwarten oder im Dienstplan stoppen, dann noch einmal |
| Im Ordner für Sicherungen (…) ist kein Platz mehr. | Für die Datei ist auf dem Rechner oder Server kein Platz; im Programm am eigenen Rechner auch für die Sicherung der bisherigen Daten vor dem Wiederherstellen (geändert wurde dann nichts) | im genannten Ordner Platz schaffen (eine Sicherung braucht bis 1 GiB, das Wiederherstellen kurz mehr) und noch einmal versuchen; am Server die IT fragen |
| Auf das Wiederherstellen kam keine eindeutige Antwort, etwa weil die Verbindung abbrach. Ob das Wiederherstellen fertig wurde, ist offen. … | Beim Wiederherstellen kam keine Antwort mehr, die bestätigt, dass es fertig ist: die Verbindung brach ab, ein Proxy gab auf, die Antwort kam unvollständig an, oder im Programm am eigenen Rechner erreichte das Fenster Dispofold nicht | **Neu laden** und nachsehen, welche Daten da sind; erst wenn noch die alten da sind, noch einmal wiederherstellen |
| Ob das Wiederherstellen gespeichert wurde, ist unklar. Die Daten können schon teilweise ersetzt sein. … | Dispofold selbst konnte nicht feststellen, ob gespeichert wurde; außer **Neu laden** ist alles aus | **Neu laden** und prüfen, ob die Daten stimmen; stimmen sie nicht, die Sicherung der bisherigen Daten einspielen (am Server die, die vor dem Wiederherstellen auf dieser Seite heruntergeladen wurde; im Programm am eigenen Rechner die, die Dispofold vor dem Wiederherstellen automatisch angelegt hat); bis das geprüft ist, nicht weiterarbeiten |
| Gerade werden Daten aus einer Sicherung wiederhergestellt. … | Eine Änderung kam, während jemand wiederherstellte; sie ist nicht gespeichert | die Seite neu laden und die Änderung danach noch einmal machen |
| Die Sicherung der bisherigen Daten ließ sich nicht schreiben. | Im Programm am eigenen Rechner: der Datenordner ist voll oder schreibgeschützt; geändert wurde nichts | im Datenordner Platz schaffen oder seine Schreibrechte prüfen, dann noch einmal |
| Der Benutzer der Datenbank darf kein Schema anlegen. … | Nur am Server mit eigener Datenbank: Prüfen und Wiederherstellen brauchen das Recht `CREATE` auf die Datenbank | die angezeigte Anweisung (etwa `GRANT CREATE ON DATABASE dienstplanung TO dienstplanung;`) mit **Anweisung kopieren** an die IT geben, die die Datenbank verwaltet; danach noch einmal (siehe [Betrieb](../betrieb.md)) |
| Die Daten wären mit … Zeichen zu groß zum Speichern … | Ein einzelner Teil der Daten ist zu groß; es wurde nichts gespeichert | in kleineren Teilen speichern, etwa einen Datensatz mit weniger Monaten übernehmen; sonst die IT mit dieser Meldung fragen |

Weitere Meldungen nennen selbst, was zu tun ist. Für die IT stehen die Einzelheiten zu Speicherort, Größe und Rechten
in [betrieb.md](../betrieb.md).

## Vom Installer zum Store-Paket wechseln

Unter Windows gibt es Dispofold als Installer (Setup) und als Paket aus dem Microsoft Store. Beide lassen sich
nebeneinander installieren. Hat das Setup (oder Chocolatey) auf dem Rechner schon Daten in `%LOCALAPPDATA%\Dispofold`,
arbeitet das Paket aus dem Microsoft Store mit genau diesen Daten weiter (dasselbe Passwort, kein neuer Datenordner),
und sie bleiben beim Entfernen des Pakets erhalten; eigene, getrennte Daten hat es nur auf einem Rechner ohne diesen
Ordner. Beide Programme brauchen mindestens die Version 0.58.0.

1. Im alten Programm (Installer) eine Sicherung erstellen, siehe [Sicherung erstellen](#sicherung-erstellen).
   Die Datei an einen sicheren Ort kopieren und das Passwort getrennt davon aufbewahren. Den Datenordner notieren,
   der unter **Einstellungen → Updates**, „Dieses Programm“ steht, und das Programm schließen: Solange es offen ist,
   holt der Start des Store-Pakets nur sein Fenster nach vorn.
2. Das Store-Paket aus dem Microsoft Store installieren und starten.
3. Im Store-Paket unter **Einstellungen → Updates**, „Dieses Programm“ nachsehen: Dort muss als Ausgabe das Paket aus
   dem Microsoft Store stehen. Seinen Datenordner mit dem notierten vergleichen.
   - Ist es derselbe Ordner, gibt es nichts zu übertragen: Beide arbeiten mit denselben Daten. Im Store-Paket nur
     prüfen, ob Personen, Monate und Pläne da sind, und nicht wiederherstellen. Die Sicherung aus Schritt 1 bleibt
     für den Notfall.
   - Ist es ein anderer Ordner, im Store-Paket unter **Einstellungen → Für Fachleute → Sicherung** die Datei mit
     ihrem Passwort prüfen (siehe [Sicherung prüfen](#sicherung-prüfen); die Übersicht sollte das Datum der Sicherung
     und **Desktop-Programm** zeigen), dann wiederherstellen (siehe [Wiederherstellen](#wiederherstellen)), danach
     **Neu laden** und prüfen, ob Personen, Monate und Pläne da sind. Die Daten des Installers in seinem eigenen
     Ordner bleiben dabei unberührt.
4. Erst danach den alten Installer deinstallieren (Windows: Einstellungen, Apps).

Im Store-Paket nennt die Seite **Sicherung** oben den Datenordner. Liegen die Daten in der Kopie, die zum Paket
gehört, sagt sie dazu: Windows löscht diesen Ordner, wenn das Store-Paket deinstalliert wird. Vor dem Deinstallieren
oder einem Wechsel des Rechners deshalb immer zuerst eine Sicherung erstellen und die Datei außerhalb des Programms
aufbewahren.
