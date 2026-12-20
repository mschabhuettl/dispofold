# Schichtplaner 5: Bericht

Der aufklappbare Abschnitt **Bericht** im Schritt [Ergebnis](plugin-sp5-uebersicht.md#ergebnis) unter
**Daten übernehmen** zeigt den Bericht und die Meldungen des letzten
Einlesens. Früher war das die Seite **Bericht**; sie führt jetzt dorthin. Der Bericht enthält keine Namen, nur Personen-Ids (`E` und die Id aus
Schichtplaner 5, wie in Dispofold), Bereichs- und Schicht-Codes und Zahlen.

![Der aufgeklappte Bericht mit der Suche und den Personen](img/bericht.png)

Was die Planung blockiert, nennt der Schritt Ergebnis über dem Haken **Trotzdem weiter** (in der Kurzform über
**Trotzdem übernehmen**), je Punkt mit einem Link:
Bereiche ohne Mindestbedarf, beim Namen (dort würde niemand eingeteilt; der Link führt zum Schritt Ergebnis, dessen
Kasten oben den Grund und die Wege nennt, siehe [Bereiche ohne Mindestbedarf](plugin-sp5-uebersicht.md#bereiche-ohne-mindestbedarf)), neue Bereiche, für die nur
die letzten Monate der Historie einen Mindestbedarf geben (der Link öffnet die Option **Bedarf neuer Bereiche aus den
letzten Monaten**), und Schichten mit Diensten ohne Regel (ihre Dienste fehlen im Plan, bis die Zuordnung sie trifft;
der Link führt zum Schritt Zuordnung). Neue Bereiche (ab 0.32.0, siehe [Übernahme aus Schichtplaner 5](plugin-sp5-sp5.md))
stehen dort mit ihren Wochentagen, etwa „1 neuer Bereich mit Diensten erst seit 3 Monaten der Historie: Disposition
(Mo, Di, Mi, Do, Fr); …“.

Über dem Ergebnis steht „Zuerst ansehen:“ mit dem Übrigen: Zeilen mit rotem Hinweis (eine ungültige Korrektur oder eine
fehlende Person) und neue Bereiche, deren Bedarf aus den letzten Monaten kommt („Bedarf aus den Diensten seit 3 Monaten
für 1 neuen Bereich: …“), danach die Zahl der Meldungen unter **Zu prüfen**. Solange etwas blockiert, heißt es nie, dass alles in Ordnung ist. Gibt
es nichts davon und nennt das Ergebnis keinen ungeplanten Monat davor, heißt es „Der Lauf sieht in Ordnung aus“. Der Abschnitt **Neue Bereiche** über der Suche listet die
neuen Bereiche, der Abschnitt **Bereiche ohne Mindestbedarf** alle Bereiche ohne Mindestbedarf (neue auch) mit der Zahl
ihrer gezählten Dienste in der Historie: 0 heißt, in den Monaten der Historie wurde dort kein Dienst gezählt (auch,
wenn seine Schichten nicht übernommen werden), eine kleine Zahl, selten (ohne Historie steht „–“). In der CSV-Datei stehen beide nicht.

## Suchen, filtern, sortieren

- **Suchen** sucht in allen Spalten; mehrere Wörter müssen alle vorkommen.
- **Zeilenart** zeigt nur eine Art von Zeilen.
- **Person** und **Bereich** zeigen nur die Zeilen, die diese Person oder diesen Bereich nennen.
- Ein Klick auf eine Spaltenüberschrift sortiert nach ihr, ein zweiter umgekehrt; mit der Tastatur geht das mit
  Tab und Eingabe. Zahlen werden als Zahlen sortiert, Tagestypen in der Reihenfolge der Woche.
- Eine Person, die schon in Dispofold ist, ist ein Link auf ihre Seite.
- **Bericht als CSV** speichert den Bericht als Datei mit `;` als Trennzeichen und einem Punkt als
  Dezimaltrennzeichen, wie ihn das frühere Exportprogramm geschrieben hat.

## Die Zeilenarten

Jede Art hat ihren eigenen Abschnitt mit den Spalten, die sie füllt, und einem „i“ mit der Erklärung.

| Zeilenart | eine Zeile je |
|---|---|
| **Bedarf** | Bereich und Tagestyp (Mo bis So, Feiertag): Dienste und Spitzenbesetzung in der Historie, der Bedarf aus Schichtplaner 5, nicht übernommene Dienste |
| **Bereiche der Personen** | Person und Bereich aus ihren Gruppen oder mit Diensten |
| **Schichten der Personen** | Person und Schicht ihrer Bereiche, mit der Einschränkung („nur von Hand“, „aus Schichtplaner 5“, „zu kurze Historie“) |
| **Personen** | übernommene Person: Dienste, Wochenstunden, Bereiche, gewohnte Verteilung, Zahl der Einschränkungen „nur von Hand“ |
| **Schichten ohne Bereich**, **Ignorierte Schichten** | Schicht ohne Regel oder ignoriert, mit Diensten in der Historie |
| **Verworfene Dienste** | Grund und Schicht verworfener Dienste der Historie |
| **Wochenstunden** | Person, bei der HRSWEEK vom Wert nach CALCBASE abweicht |
| **Korrekturen** | Feld der Korrekturdatei, mit dem Status |
| **Ausgeblendete Schichten** | ausgeblendete Schicht mit Diensten: übernommen oder verworfen, mit dem letzten Dienst |
| **Bereiche, in denen jemand nicht mehr arbeitet** | Person und Bereich, in dem sie zuletzt nicht mehr gearbeitet hat; der Bereich wird „nur von Hand“ |

Korrekturen mit dem Status **ungültig** oder **Person fehlt** sind hervorgehoben. Was die Status bedeuten, steht
unter [Ablauf, Bereinigen](plugin-sp5-ablauf.md#6-bereinigen-und-wiederholen). Eine Zeilenart, die die
Seite nicht kennt, erscheint mit allen Spalten, die Werte haben.

## Zu prüfen und Auskunft zum Lauf

Die Meldungen des Einlesens stehen nicht im Bericht, sondern in zwei eigenen Klappen über ihm:

- **Zu prüfen** (mit ihrer Zahl im Kopf): was jemand tun oder entscheiden muss, etwa Schichten mit Diensten ohne
  Regel, Schichten über 12 Stunden, Personen, die ohne Bereich oder ohne Wochenstunden nicht übernommen werden,
  Abwesenheiten mit Zeitspanne oder übersprungene Korrekturen, auch Daten aus Schichtplaner 5, die der Plan nicht
  beachtet: ein Tag ohne Bedarf dort (es gilt der Bedarf des Wochentags), Einschränkungen nur für Feiertage und halbe
  Feiertage, die nicht übernommen werden. Die Zeile „… Dienste … mit nicht zugeordneter Schicht ignoriert“ zählt auch
  die Dienste auf Schichten unter **Ignorierte Schichten** mit; so bleibt sie auch dort, wo Schichten mit Absicht
  ignoriert werden. Eine Meldung, die die Erweiterung nicht kennt, steht immer hier, auch eine, die nur so beginnt wie
  eine bekannte Auskunft. Ist nichts zu prüfen, steht dort „Nichts zu prüfen: …“, und die Zahl im Kopf ist 0.
- **Auskunft zum Lauf** (zugeklappt, ohne Zahl): Zählerstände und Hinweise, um die sich niemand kümmern muss. Die
  Zahlen je Bereich (Personen mit Diensten ohne den Bereich aus Gruppen und umgekehrt, Personen mit keinem Dienst in
  einer Schicht des Bereichs, Spitze des Bedarfs und gezählte Dienste) stehen als eine Tabelle, die übrigen Hinweise
  darunter, mit einer Suche und Filtern nach ihrer Art (dem ersten Wort) und nach dem Bereich; der Bereich filtert
  auch die Tabelle. Bei jedem Lauf steht dort „Stundenkonto und offene Ersatzruhetage werden aus SP5 nicht übernommen
  (0)“: Beides kommt nicht aus dem Ordner, man trägt es in Dispofold bei der Person ein. Steht in dieser Zeile eine
  andere Zahl als 0, kommt sie unter **Zu prüfen**.
- **Mindestbesetzung aus der Historie** (zugeklappt): je Bereich die Mindestbesetzung **je Abschnitt (alt)** und **je
  Dienstplatz (neu)** in Personenstunden, die Zeiten, die **auf 0 gefallen (zu prüfen)** sind, und die Bereiche mit
  von Hand geändertem Bedarf zum ausdrücklichen Ersetzen (siehe die Option **Mindestbesetzung aus der Historie** in
  der Beschreibung der Erweiterung).

Oben im Bericht stehen die übrigen Zahlen des Laufs: Dienste, Bedarfsregeln, Berichtszeilen und Zeilen der
Korrekturdatei. Meldungen nennen nur Ids, Codes und Anzahlen, nie Namen. Die Datei `warnings.txt` im Ergebnis-ZIP
enthält alle Meldungen beider Klappen unverändert. Welche man zuerst liest, steht unter
[Ablauf, Einlesen und lesen](plugin-sp5-ablauf.md#2-einlesen-und-lesen).
