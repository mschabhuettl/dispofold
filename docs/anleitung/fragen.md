# Häufige Fragen und Fehlerbehebung

Oben die Fragen, die beim Planen oft kommen, darunter die Meldungen des Programms nach Bereich: was sie bedeuten
und was zu tun ist. Die Meldungen stehen hier so, wie sie im Programm erscheinen; „…“ steht für einen Namen, ein
Datum oder eine Zahl. *Kursiv* steht, was keine Meldung ist, sondern beschreibt, was man sieht. Fehlermeldungen
erscheinen unten rechts und bleiben, bis man sie schließt; Fehler einer Übernahme oder eines Formulars stehen als Liste
auf der Seite.

## Häufige Fragen

**Was ist Timefold?** Timefold Solver ist die freie Planungs-Engine, die in Dispofold rechnet: Sie probiert sehr
viele mögliche Pläne aus und behält einen guten. Sie ist ein Teil des Programms und läuft auf dem eigenen Rechner
oder dem eigenen Server; Dispofold nutzt weder einen Cloud-Dienst noch die kommerzielle Plattform von Timefold.
Was Timefold rechnet und was Dispofold dazu beiträgt, steht unter [Wie das Programm plant](wie-plant.md).

**Braucht Dispofold Internet?** Nein. Geplant wird auf dem eigenen Rechner oder dem eigenen Server, ohne Cloud-Dienst,
und keine Daten verlassen ihn. Auch diese Anleitung ist in jede Form eingebaut, am Server wie im Programm am eigenen
Rechner, und geht ohne Internet: über das **?** oben rechts in der Kopfzeile und über „Mehr dazu in der Anleitung“. Ins
Netz gehen kann Dispofold nur für zwei Dinge:

- die Suche nach einer neuen Version: Der Server fragt beim Start und einmal am Tag anonym bei GitHub nach; die IT
  kann das abschalten. Das Programm am eigenen Rechner fragt beim ersten Start, ob es suchen soll, und geht nach
  **Nein** nie ins Netz (siehe [Updates](updates.md)). Flatpak, Snap, AUR-Paket, Chocolatey und das Paket aus dem
  Microsoft Store fragen und suchen nie; sie aktualisieren sich über ihr eigenes Werkzeug.
- unter Windows das Setup, wenn die WebView2-Runtime von Microsoft fehlt: Dann lädt es sie herunter. Ohne
  Internet installiert die IT sie vorher.

**Warum ist eine Lücke geblieben, obwohl noch Leute frei sind?** Frei heißt nicht, dass jemand den Dienst machen
darf. Meist verhindert es eine Regel: die tägliche Ruhezeit nach einem Dienst am Vortag, die Höchststunden im
Monat, der Wochenschnitt (die eigene Grenze der Person), die freien Sonntage, ein freier Tag mitten in einer
Abwesenheit, eine Einschränkung „Nie“ oder ein anderer Bereich. Wer einspringen kann, ohne dass eine Regel
verletzt wird, steht in der Liste **Wer kann einspringen?** an der Lücke; Personen, für die die Schicht nur von Hand
geht, sind dort markiert. Ist die Liste leer, kann man jemanden von Hand einteilen und in der Zeile über dem Plan
sehen, ob das eine Regel verletzt. Siehe [Lücken](planen.md#lücken).

**Warum hat jemand mehr oder weniger Stunden als das Soll?** Die Planung zielt auf das [Ziel](begriffe.md#ziel),
nicht auf das Soll: Ein Plus auf dem Stundenkonto senkt das Ziel, ein Minus erhöht es. Braucht der Bedarf weniger
Arbeit, als alle Ziele zusammen ergeben, werden alle Ziele um denselben Anteil kleiner. Die Kachel **Stunden** auf
der Seite der Person nennt beide Zahlen, **Warum dieser Dienst?** den Grund.

**Warum wurde ein Wunsch nicht erfüllt?** Wünsche sind Qualitätsregeln: Bedarf und Regeln gehen vor, und die
Erfüllung wird gleichmäßig verteilt. Je Person zählen höchstens 6 Wünsche (einstellbar). Was sicher gelten muss,
trägt man als [Vorgabe](eingaben.md#vorgaben) ein.

**Wie bekommt jemand an einem Tag sicher frei?** Unter **Eingaben**, **Frei** den Tag mit der Art **sicher**
eintragen, oder eine Abwesenheit, wenn es eine ist. **gewünscht** ist nur ein Wunsch.

**Neu planen hat Dienste anderer Personen verschoben.** Mit **Verbessern** oder **Ganz neu planen** darf die
Planung alles ändern, was nicht [fixiert](begriffe.md#fixiert) ist, auch Dienste, die mit der Änderung nichts zu tun
haben. Ist der Plan schon ausgehängt, bei der Frage „Wie soll geplant werden?“ **Nur Lücken füllen** wählen: Alle
Dienste, freien Tage und Ersatzruhetage bleiben, nur wo Besetzung fehlt, kommen Dienste dazu. Nach dem Drucken oder
Exportieren und ab dem ersten Tag des Monats ist es vorgewählt. Einzelne Zellen fixiert man in ihrer Auswahl mit
**Fixieren**. Ist es schon passiert, die verschobenen Dienste von Hand zurücksetzen oder einen vorher exportierten
Plan mit **Plan importieren** zurückholen (siehe [Daten](daten.md#plan-importieren)). Siehe
[Wie soll geplant werden?](planen.md#wie-soll-geplant-werden).

**Prüfen zeigt Hunderte Einträge, obwohl der Plan grün ist.** Das sind die **Hinweise zur Qualität**,
keine Regelverstöße: jede Überbesetzung und jede Abweichung von einer Qualitätsregel, etwa ein Dienstblock, der kürzer ist als
eingestellt. Auch ein sehr guter Plan hat davon viele. Zählt nur das Urteil oben: „Nichts zu tun: 0 Regelverstöße,
0 offene Dienste“ heißt, der Plan ist verwendbar. Die Hinweise liest man nur, wenn eine Person auffällt. Siehe
[Was die Zahlen bedeuten](zahlen.md#prüfen).

**Was heißt „Überbesetzung: 90 Personenstunden“?** Über den ganzen Monat zusammengezählt waren 90 Stunden lang eine
Person mehr eingeteilt, als der Bedarf verlangt, verteilt auf viele Tage und Bereiche. Das ist kein Fehler: Es
entsteht vor allem, wo eine Schicht über mehrere Abschnitte des Bedarfs reicht und der nächste Abschnitt weniger
Personen braucht. Siehe [Überbesetzung](zahlen.md#überbesetzung).

**Was tun bei einer Krankmeldung nach dem Planen?** Im Dienstplan die Zelle der Person am ersten Tag anklicken,
**Abwesenheit eintragen …** wählen, den letzten Tag eingeben und **Eintragen**: Ihre Dienste an diesen Tagen sind
sofort offene Dienste. Dann in der Zeile **Lücken** auf die Zahl klicken und in **Wer kann einspringen?**
einen Namen wählen, oder neu planen mit **Nur Lücken füllen**, wenn der Plan schon ausgehängt ist. Unter
**Eingaben** eingetragen, bleiben die Dienste stehen und sind ein Konflikt, bis man sie in der Zelle entfernt.
Schritt für Schritt mit Bildern: [Ein Monat Schritt für Schritt](beispiel.md#8-eine-krankmeldung-nach-dem-planen).

**Ich habe in Dispofold etwas geändert. Was passiert bei der nächsten Übernahme?** Mit dem Häkchen **Änderungen aus
Dispofold behalten** bleiben Änderungen an Personen, Einschränkungen und Bedarf erhalten. Damit sie dauerhaft
bleiben, die [Korrekturdatei](daten.md#korrekturdatei) an das Exportprogramm geben. Eingaben eines Monats
(Abwesenheiten, Wünsche, Vorgaben) behält das Häkchen nicht: Übernimmt man einen schon übernommenen Monat noch
einmal, kommen sie neu aus der Quelle.

**Jemand ist ausgeschieden. Wie wird er nicht mehr geplant?** Den **Austritt** im Formular der Person eintragen.
Fehlt der Austritt im Quellsystem und lässt sich die Person nicht entfernen, **Aus dem Quellsystem nicht mehr
übernehmen** einschalten (siehe [Personen](personen.md#nicht-mehr-aus-dem-quellsystem-übernehmen)).

**Kann ich einen abgeschlossenen Monat noch ändern?** Ja: unter **Ausgeben**, **Monate** **Monat wieder öffnen**,
ändern, prüfen und wieder abschließen. Ist schon der Folgemonat abgeschlossen, zuerst diesen öffnen.

**Die Planung dauert lange.** Mit der Gründlichkeit normal endet sie nach 1 000 000 Schritten, spätestens nach
3600 Sekunden; mit etwa 150 Personen dauert das etwa 7 Minuten. Man kann in der Zwischenzeit weiterarbeiten oder
mit **Stopp** den bisher besten Stand behalten. Für einen schnellen Entwurf unter
**Einstellungen > Regeln > Erweitert** die Gründlichkeit „schnell“ wählen oder unter
**Einstellungen → Für Fachleute**, Teil **Planung**, eine kleinere Schrittzahl eintragen.

**Ich sehe Prüfen, Eingaben oder Einstellungen nicht.** Dann ist man mit der Rolle „nur lesen“ angemeldet (oben
rechts steht die Rolle). Die Rolle vergibt die IT. Siehe [Rolle „nur lesen“](nur-lesen.md).

**Wie sichere ich meine Daten?** Am Server ist die Sicherung der Datenbank Sache der IT (siehe
[betrieb.md](../betrieb.md#sicherung-und-wiederherstellung)); im Programm am eigenen Rechner die Ordner `daten` und
`versionen` kopieren, während Dispofold geschlossen ist. Zusätzlich speichert **Datensatz exportieren** unter
**Einstellungen → Für Fachleute** alle Stammdaten und Eingaben als Datei; Pläne exportiert man je Monat als JSON. Was diese
Dateien nicht enthalten, steht unter [Was die Dateien enthalten](daten.md#was-die-dateien-enthalten).

## Anmeldung

![Die Meldung nach einem falschen Passwort](../screenshots/anmelden-fehler.png)

| Meldung | Ursache | Was tun |
|---|---|---|
| Anmeldung fehlgeschlagen. Bitte Benutzername und Passwort prüfen. | Benutzername oder Passwort falsch | erneut eingeben; ein vergessenes Passwort setzt die IT neu |
| *Fehler 429 im Browser* | mehr als zehn Anmeldeversuche in einer Minute | eine Minute warten |
| *die Anmeldeseite erscheint mitten in der Arbeit* | die Sitzung ist nach zwei Stunden ohne Aktivität abgelaufen | neu anmelden; nicht Gespeichertes ist verloren |
| Server nicht erreichbar | der Server oder das Netz antwortet nicht | Verbindung prüfen, Seite neu laden, sonst die IT fragen |
| Keine Berechtigung für diese Aktion | die Rolle „nur lesen“ hat versucht, etwas zu ändern | mit einem Benutzer der Planung anmelden |

## Übernahme

Eine abgelehnte Übernahme nennt alle Fehler auf einmal, nur mit Ids, ohne Namen. Nichts wird übernommen.

![Eine abgelehnte Übernahme](../screenshots/daten-fehler.png)

![Die Rückfrage, wenn Stammdaten in Dispofold geändert wurden](../screenshots/daten-rueckfrage.png)

| Meldung | Ursache | Was tun |
|---|---|---|
| Der Datensatz wurde nicht übernommen: … Fehler. | mindestens ein Fehler in der Datei, die Liste darunter nennt alle | die Einträge im Quellsystem oder in der Datei beheben, neu einlesen und übernehmen |
| Die Datei ist kein gültiges JSON (Zeile …, Spalte …). | die Datei ist beschädigt oder keine JSON-Datei | die richtige Datei wählen oder neu exportieren |
| Die Datei ist kein Dispofold-Datensatz. (beim Einlesen: Die Datei ist kein Datensatz von Dispofold.) | eine andere Datei, etwa ein exportierter Plan | einen Datensatz aus dem Exportprogramm oder aus **Datensatz exportieren** wählen |
| Die Datei stammt aus einer anderen Version von Dispofold (Datensatzformat …), die diese Version nicht lesen kann. … (schon beim Einlesen) | die Datei ist neuer oder älter, als dieses Programm lesen kann | neuere Datei: zuerst Dispofold aktualisieren; ältere Datei: mit der Version einlesen, aus der sie stammt, dann Dispofold aktualisieren |
| Person …: Wochenstunden müssen größer als 0 sein | ein Fehler in den Daten einer Person | im Quellsystem korrigieren |
| … verweist auf den unbekannten Bereich … (*ebenso Person, Schicht, Abwesenheitsart*) | ein Eintrag nennt etwas, das es im Datensatz nicht gibt | im Quellsystem den Eintrag oder den fehlenden Bereich ergänzen |
| Person …: Die gewohnte Verteilung ist ungültig | die Anteile ergeben nicht 100 % oder nennen einen fremden Bereich | im Quellsystem korrigieren |
| Schicht … dauert … h, erlaubt sind höchstens … h. | eine Schicht ist länger als die Höchstdauer eines Dienstes | die Schicht oder die Regel prüfen |
| Schicht … fehlt in den eingelesenen Daten, kommt aber in einem abgeschlossenen Monat vor. Sie bleibt erhalten und ruht: … (*Warnung*) | die Quelle kennt die Schicht nicht mehr, ein abgeschlossener Monat braucht sie noch | nichts; siehe [Eine Schicht ruhen lassen](stammdaten.md#eine-schicht-ruhen-lassen) |
| Schicht … ist in den eingelesenen Daten wieder enthalten, ruht aber weiter: … (*Warnung*) | die Quelle liefert eine Schicht wieder, die bei Dispofold ruht | nichts, oder unter **Stammdaten** wieder aktivieren, siehe [Eine Schicht ruhen lassen](stammdaten.md#eine-schicht-ruhen-lassen) |
| Bedarfsregel Nr. … in Bereich …: Am Folgetag muss „Von“ vor „Bis“ liegen, „Bis“ spätestens 23:59. | ein Zeitraum am Folgetag geht über Mitternacht oder endet um 00:00 | im Quellsystem oder in der Datei korrigieren: Was am Tag selbst beginnt, braucht die Kennzeichnung nicht, siehe [Bedarf am Folgetag](stammdaten.md#bedarf-am-folgetag) |
| Bedarfsregel Nr. … in Bereich …: Der Zeitraum am Folgetag endet … h nach Mitternacht, ein Dienst dauert höchstens … h. … (*Warnung*) | kein Dienst, der am Vortag beginnt, reicht bis an das Ende des Zeitraums | den Zeitraum früher enden lassen oder unter **Stammdaten** als Bedarf des nächsten Tages selbst eintragen |
| Bereich …: Am … gibt es nur Bedarf am Folgetag. Er ersetzt allen anderen Bedarf dieses Tages, … (*Warnung*) | Bedarf „an einem Datum“ ersetzt den Bedarf nach Tagen, auch wenn er erst am Tag danach liegt | nichts, wenn es so gewollt ist; sonst für das Datum auch die Zeiträume des Tages selbst eintragen, siehe [Bedarf](stammdaten.md#bedarf) |
| Der Monat … ist abgeschlossen; die Übernahme würde ihn ändern. Zuerst unter „Ausgeben → Monate“ wieder öffnen, … | die Datei enthält einen abgeschlossenen Monat mit anderen Eingaben | den Monat unter **Ausgeben**, **Monate** wieder öffnen oder eine Datei ohne diesen Monat übernehmen |
| Während der Planung von … lässt sich nichts übernehmen. | für einen Monat der Datei läuft eine Planung | warten oder **Stopp** |
| Stammdaten wurden geändert. … | seit der letzten Übernahme wurde in Dispofold etwas geändert | siehe [Übernehmen](daten.md#übernehmen): exportieren, behalten oder bewusst ersetzen |
| Der Stand der letzten Übernahme ist nicht gespeichert (…) | die Installation stammt aus einer älteren Version | einmal neu einlesen und übernehmen, danach gehen Vorschau und Korrekturdatei |
| Die Daten sind zu groß (höchstens 50 MB). | die Datei ist zu groß | die IT fragen |
| … Warnungen: | die Übernahme ist gelungen, aber etwas ist auffällig, etwa zwei Abwesenheiten am selben Tag | die genannten Einträge im Quellsystem prüfen |

## Speichern und Konflikte

| Meldung | Ursache | Was tun |
|---|---|---|
| Gespeichert. Jemand anderes hatte inzwischen andere Einträge gespeichert; sie sind jetzt auch geladen. | jemand anderer hat die Eingaben desselben Monats gespeichert, andere Tage | nichts; die eigene Änderung ist gespeichert, die Seite zeigt beide |
| Nicht gespeichert: jemand anderes hat diese Tage inzwischen geändert. Die neue Fassung ist geladen, bitte prüfen. | jemand anderer hat dieselben Tage geändert | die neue Fassung prüfen und die Änderung, wenn nötig, noch einmal eintragen |
| Rückgängig ist nicht mehr möglich: inzwischen wurde etwas geändert. Die Seite zeigt jetzt den aktuellen Stand. | nach einem Eintrag unter **Eingaben** oder **Abwesenheit eintragen …** im Dienstplan wurden dieselben Daten geändert | den aktuellen Stand prüfen und von Hand ändern |
| Die Stammdaten wurden inzwischen von jemand anderem geändert. OK: … Abbrechen: … | jemand anderer hat Stammdaten gespeichert | wie oben; wurde derselbe Eintrag geändert, stehen die eigenen Angaben wieder im Formular |
| Die Änderung wurde nicht gespeichert: … Fehler. | das Formular enthält einen Fehler, die Liste nennt ihn | den Fehler im Formular beheben und speichern |
| … wird noch …-mal verwendet (in …). Mit allen Verweisen entfernen? | der Eintrag steht noch in offenen Monaten oder anderen Stammdaten | **OK** entfernt ihn mit allen Verweisen, sonst abbrechen |
| Der Eintrag kommt in abgeschlossenen Monaten vor (…) und kann nicht entfernt werden. | der Eintrag gehört zur Historie | stehen lassen; bei Personen den Austritt eintragen oder nicht mehr übernehmen; eine Schicht [ruhen lassen](stammdaten.md#eine-schicht-ruhen-lassen) (**Stattdessen ruhen lassen** in der Meldung) |
| Wunsch (*oder* Vorgabe) von Person … am … nicht eingetragen: Die Schicht … ruht. (*auch als Warnung einer Übernahme*) | die Schicht wird in offenen Monaten nicht mehr geplant | eine andere Schicht wählen oder sie unter **Stammdaten** wieder aktivieren |
| Der Bereich … hat noch … Schichten. Bitte zuerst diese Schichten entfernen. | ein Bereich mit Schichten | zuerst die Schichten entfernen |
| Der Code … ist vergeben oder war schon vergeben und bleibt gesperrt. | Codes von Bereichen und Abwesenheitsarten sind eindeutig, auch nach dem Entfernen | einen anderen Code wählen |
| Es gibt ungespeicherte Änderungen. Trotzdem verlassen? | die Seite hat Änderungen, die noch nicht gespeichert sind | **Abbrechen** und speichern, oder **OK**, um sie zu verwerfen |

## Planen

![Die Zeile über dem Plan mit offenen Diensten](../screenshots/statuszeile-offen.png)

| Meldung | Ursache | Was tun |
|---|---|---|
| … Regelverstöße (*rot über dem Plan*) | ein Dienst verletzt eine Regel, meist von Hand gesetzt, durch eine Vorgabe oder eine Abwesenheit, die unter **Eingaben** nachträglich eingetragen wurde | **Prüfen** nennt Person und Tag; ändern oder neu planen. Siehe [Probleme](planen.md#probleme) |
| … Dienste offen (… Stunden unbesetzt) (*gelb*) | der Bedarf ist nicht gedeckt, etwa nach einer Krankmeldung; es war niemand mehr frei, der den Dienst machen darf | **Wer kann einspringen?** an der Lücke, von Hand einteilen, mit **Nur Lücken füllen** neu planen oder den Bedarf prüfen |
| Kein Bereich hat Bedarf: niemand eingeteilt (*gelb*) | in den Stammdaten hat kein Bereich Bedarf | den Bedarf unter **Stammdaten** anlegen. Siehe [Bedarf](stammdaten.md#bedarf) |
| Plan veraltet: neu planen | Eingaben, Stammdaten, Regeln, die Historie oder der Vormonat haben sich nach der Planung geändert, oder eine neue Version bewertet Pläne anders (andere Standardgewichte) | neu planen. Siehe [Plan veraltet](planen.md#hinweis-plan-veraltet-neu-planen) |
| Planung beendet: Zeitgrenze erreicht, Plan hängt vom Rechner ab (in der Zeile über dem Plan: **Zeitgrenze erreicht**) | die Planung hat ihr Zeitlimit erreicht, bevor sie alle Schritte ihrer Gründlichkeit gemacht hat; derselbe Plan kommt dann nicht sicher wieder | den Plan verwenden oder mit einer kleineren Gründlichkeit oder einem größeren Zeitlimit neu planen. Siehe [Gründlichkeit](einstellungen.md) |
| Konflikt: …, aber Dienst … geplant. Das ist ein Regelverstoß. | ein Dienst an einem Tag mit Abwesenheit, die unter **Eingaben** nachträglich eingetragen wurde | **Dienst entfernen (frei)** in der Auswahl der Zelle |
| Niemand passt. Infrage kommt, wer an dem Tag frei ist und den Dienst ohne Regelverstoß übernehmen kann. | an der Lücke gibt es niemanden, der einspringen kann | jemanden von Hand einteilen, neu planen oder die Lücke bewusst offen lassen |
| Fixierte Dienste werden entfernt: … Trotzdem eintragen? | beim **Abwesenheit eintragen …** sind an diesen Tagen Dienste fixiert | **OK** entfernt sie mit, **Abbrechen** trägt nichts ein |
| Gerade läuft eine Planung, sie sperrt den Plan bis zum Ende. / Während der Planung ist der Plan gesperrt. | eine Planung läuft, auch wenn jemand anderes sie gestartet hat | warten oder **Stopp** |
| Nicht gespeichert: Jemand anderes hat diese Zelle inzwischen geändert. … | zwei Personen haben dieselbe Zelle geändert; die zweite Änderung überschreibt die erste nicht. Ebenso beim **Tauschen …**, wenn eine der beiden Zellen inzwischen geändert wurde: dann wird nichts getauscht | den geladenen Stand ansehen und die Zelle noch einmal wählen oder noch einmal tauschen, wenn die Änderung noch gebraucht wird |
| Tauschen geht nur zwischen zwei Personen. … / Hier gibt es nichts zu tauschen: … | beim **Tauschen …** wurde eine Zelle derselben Person gewählt, oder beide haben an dem Tag dasselbe | die Zelle der anderen Person wählen; Escape beendet das Tauschen |
| An zwei verschiedenen Tagen lässt sich nur tauschen, wenn beide an ihrem Tag Dienst haben. / … hat am … schon Dienst oder Ersatzruhe. | ein Tausch über zwei Tage braucht in beiden gewählten Zellen einen Dienst, und jede Person muss am Tag der anderen frei sein | eine andere Zelle wählen oder die beiden Zellen einzeln ändern |
| Ein Ersatzruhetag lässt sich nicht tauschen (…). / …: Der Tag ist unter „Eingaben“ fest vorgegeben … | Ersatzruhe gehört zur Person; eine Vorgabe aus den **Eingaben** gilt, bis sie dort geändert wird | Ersatzruhe von Hand ändern; die Vorgabe unter **Eingaben** ändern |
| … ist am … abwesend und kann den Dienst nicht übernehmen. / … arbeitet nicht im Bereich der Schicht … | der Tausch gäbe einer Person einen Dienst an einem Tag mit Abwesenheit oder in einem Bereich, der nicht ihrer ist | jemand anderen wählen, etwa über [Wer kann einspringen?](plan-bearbeiten.md#wer-kann-einspringen) |
| Die Schicht … ruht: … / Planzeile Person …: Die Schicht … ruht, und der gespeicherte Plan hat sie dort nicht. … | eine ruhende Schicht lässt sich in einem offenen Monat weder eintragen noch tauschen, auch nicht mit einem gespeicherten Plan zurückholen | eine andere Schicht wählen oder sie unter **Stammdaten** wieder aktivieren, siehe [Eine Schicht ruhen lassen](stammdaten.md#eine-schicht-ruhen-lassen) |
| Nicht getauscht: Person … | wie oben, aber erst der Server hat es bemerkt, weil sich der Plan oder die Eingaben inzwischen geändert haben | den geladenen Stand ansehen und noch einmal tauschen |
| Letzte Planung fehlgeschlagen | der letzte Lauf ist mit einem Fehler abgebrochen | noch einmal planen, bei Wiederholung mit **Ganz neu planen**; hilft das nicht, die IT fragen |
| Die Planung ist gerade nicht verfügbar. Bitte später noch einmal versuchen. / Die Planung konnte nicht gestartet werden. | der Server ist überlastet oder hat einen Fehler | später noch einmal; sonst die IT fragen |
| Status nicht abrufbar: … | die Abfrage des Planungsstands scheitert wiederholt, etwa weil das Netz weg ist | Verbindung prüfen; die Planung läuft am Server weiter |
| Der Monat … ist abgeschlossen und kann nicht geändert werden. | Planen, Zellen oder Eingaben in einem abgeschlossenen Monat | den Monat wieder öffnen, wenn er wirklich geändert werden soll |

## Monat abschließen

| Meldung | Ursache | Was tun |
|---|---|---|
| … kann erst abgeschlossen werden, wenn … abgeschlossen ist. Monate werden der Reihe nach abgeschlossen. | der Vormonat hat einen Plan und ist offen | zuerst den Vormonat abschließen |
| … kann erst wieder geöffnet werden, wenn … wieder offen ist. Monate werden von hinten her geöffnet. | der Folgemonat ist abgeschlossen | zuerst den Folgemonat öffnen |
| Für … gibt es noch keinen Plan. | es gibt nichts abzuschließen | zuerst planen |
| Es gibt offene Punkte. … | Regelverstöße, offene Dienste oder ein veralteter Plan | beheben, oder bewusst **Trotzdem abschließen** |

## Daten weitergeben

| Meldung | Ursache | Was tun |
|---|---|---|
| Nach dem Pseudonymisieren steht noch ein Name in den Dateien (… Stelle(n): …). Es wurde nichts exportiert; bitte dort umbenennen. | ein Personenname steht in einem anderen Feld, etwa im Namen einer Schicht | an den genannten Stellen umbenennen und noch einmal pseudonymisieren |
| Während der Planung kann nicht exportiert werden. | eine Planung läuft | warten |
| Die Datei enthält den Plan für …, gewählt ist … | beim Plan importieren passt der Monat nicht | den Planungsmonat umstellen |

## Programm am eigenen Rechner

Beim Start und während der Arbeit:

| Meldung | Ursache | Was tun |
|---|---|---|
| Das Passwort ist falsch. | beim Start ein falsches Passwort | erneut eingeben; ohne Passwort gibt es keinen Zugang zu den Daten |
| Das Passwort muss mindestens 12 Zeichen lang sein. / Die beiden Passwörter stimmen nicht überein. | beim ersten Start | ein längeres Passwort wählen, zweimal gleich eingeben |
| Dispofold läuft bereits mit diesem Datenordner. Bitte das schon geöffnete Fenster verwenden. | das Programm ist schon offen | das offene Fenster verwenden |
| Das Dateisystem des Datenordners kann keine Sperren setzen, … Bitte einen Datenordner auf einem lokalen Laufwerk wählen. | der Datenordner liegt auf einem Laufwerk ohne Sperren, etwa auf manchen Netzlaufwerken; Dispofold startet dort nicht, weil es sonst zweimal mit denselben Daten laufen könnte | das portable Programm samt Daten auf ein lokales Laufwerk verschieben; sonst die IT um einen lokalen Datenordner bitten |
| Der Datenordner liegt auf einem Netzlaufwerk. Das kann die Datenbank beschädigen. … | der Datenordner liegt nicht lokal | die IT fragen; ein lokaler Ordner ist empfohlen |
| Dispofold braucht die Microsoft Edge WebView2-Laufzeit. … | Windows: die Laufzeit für das Programmfenster fehlt (etwa beim Programm aus dem Microsoft Store oder dem ZIP) | sie von der genannten Seite installieren oder die IT fragen, dann neu starten |
| Dispofold startet neu … | ein Update wird eingespielt oder das Programm startet seinen Hintergrunddienst neu | warten, die Seite lädt von selbst |
| Kein Zugriff: Bitte Dispofold über das Programm öffnen. | die Seite wurde nicht über das Programm geöffnet, etwa aus einem Lesezeichen | Dispofold über das Programm starten |
| Dispofold … wurde unerwartet beendet (Code …). / Dispofold … konnte nicht gestartet werden. | ein Fehler im Hintergrunddienst | neu starten; kommt es wieder, die IT mit dem Protokoll fragen (siehe [betrieb.md](../betrieb.md#protokolle-des-desktop-programms)) |
| Die Programmdateien von Dispofold sind unvollständig. … / Programmfenster und Hintergrunddienst von Dispofold passen nicht zusammen. … | die Installation ist beschädigt | Dispofold neu installieren; die Daten bleiben |
| Die Daten wurden zuletzt mit der neueren Version … geöffnet. Version … kann sie nicht verwenden. … | eine ältere Version wurde auf neueren Daten gestartet, siehe unten bei Updates | die neuere Version installieren |
| Gespeichert: … im Ordner … | ein Export wurde gespeichert | die Datei liegt im Ordner Downloads |

Updates:

![Die Frage beim ersten Start, ob Dispofold nach Updates suchen soll](../screenshots/desktop-frage.png)

| Meldung | Ursache | Was tun |
|---|---|---|
| Keine Update-Quelle eingestellt: Dispofold sucht nicht nach Updates und geht nicht ins Netz. | so eingestellt (nach **Nein** beim ersten Start) | nichts, oder unter **Updates** eine Quelle eintragen |
| Die Update-Quelle ist nicht erreichbar. / Der Update-Ordner ist nicht erreichbar. | kein Internet, falsche Adresse oder Netzlaufwerk nicht verbunden | Verbindung und Adresse prüfen |
| Kein Update verfügbar. | die installierte Version ist die neueste | nichts |
| Die Datei ist kein Update-Paket (kein ZIP-Archiv). | beim Einspielen aus einer Datei die falsche Datei | das Update-Paket `dispofold-…-update.zip` wählen |
| Die Signatur des Update-Pakets ist ungültig. / Eine Datei im Update-Paket wurde verändert. | das Paket ist beschädigt, unvollständig geladen oder nicht von Dispofold | das Paket neu herunterladen |
| Version … ist nicht neuer als die installierte Version … | das Paket ist alt | nichts; eine ältere Version lässt sich so nicht einspielen |
| Ein Update wurde abgelehnt, weil es die Prüfung nicht bestanden hat (Grund: …). Dispofold arbeitet mit der bisherigen Version weiter. | beim Start nach einem Update | das Paket neu besorgen |
| Die Version … ist nicht gestartet. Dispofold arbeitet wieder mit der vorherigen Version. | die neue Version ist beim Probestart gescheitert und wurde zurückgenommen | weiterarbeiten; das Update später noch einmal versuchen oder die IT fragen |
| Dispofold konnte vor dem ersten Start der Version … keine Sicherung der Daten anlegen und hat diese Version deshalb nicht gestartet. Die Daten sind unverändert. … | im Ordner `daten/sicherungen` darf nicht geschrieben werden, oder das Laufwerk ist voll | Platz schaffen oder die IT fragen, dann Dispofold neu starten; läuft noch die bisherige Version, das Update erneut einspielen |
| Die Daten wurden zuletzt mit der neueren Version … geöffnet. Version … kann sie nicht verwenden. … | auf diesem Rechner ist eine ältere Version installiert als die, die die Daten zuletzt geöffnet hat, etwa nach dem Kopieren der Daten von einem anderen Rechner | mindestens die genannte neuere Version installieren; die Daten bleiben unverändert |
