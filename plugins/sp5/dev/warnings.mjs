// Invented warnings of the import plugin for the unit tests of its pages (frontend/test/import-plugin-pages.test.js)
// and the dev mock: the texts as the import writes them, so that the pages are tested against their real form.

// One example of each kind of warning the import writes (plugins/sp5/backend/.../port/Sp5Import.java and others, by
// their line there), invented: to check (someone has to act or decide) or information about the run (counts, notes).
export const WARNING_KINDS = [
  // to check
  ['check', 'Tabelle 5RESTR fehlt, wird als leer behandelt'], // 431
  ['check', "Schicht ohne Dienstzeit ignoriert: SP5-Id 7, Kürzel 'X'"], // 535
  ['check', "Schicht 'D1' (SP5-Id 9) hat je Wochentag andere Zeiten; verwendet wird 08:00-16:00"], // 544
  ['check', "Schicht 'NA' (SP5-Id 12) dauert mehr als 12 Stunden (07:00-07:00) und wird nicht übernommen"], // 549
  ['check', "Gruppe ohne Zuordnung: SP5-Id 8, Kürzel 'Projekt'"], // 666
  ['check', 'Mitarbeiter E1002 hat keine Wochenstunden (CALCBASE 1) und wird nicht übernommen'], // 751
  ['check', '1 Mitarbeiter nicht übernommen (ohne Bereich)'], // 789
  ['check', '1 Mitarbeiter nicht übernommen (ohne Wochenstunden)'], // 789
  ['check', '1 Mitarbeiter nicht übernommen (Austritt vor Eintritt)'], // 789
  ['check', 'Mitarbeiter E1003 hat Gesamtstunden (CALCBASE 3) ohne abgeschlossene Beschäftigung (EMPSTART bis EMPEND) und wird nicht übernommen'], // 817
  ['check', "3 Einschränkungen ohne gültigen Grad (RESTRICT) als 'nie' übernommen"], // 872
  ['check', "Keine Abwesenheitsart als Krankmeldung erkannt ('sickAbsences' in der Zuordnung); in Dispofold unter Stammdaten, Abwesenheitsarten die Art für Krankmeldungen markieren"], // 934
  ['check', '4 Abwesenheiten mit Zeitspanne (5ABSEN INTERVAL) nicht als Abwesenheit übernommen'], // 974
  ['check', 'Keine Feiertage in SP5 (5HOLID); verwendet werden die österreichischen Feiertage'], // 1086
  ['check', "Schicht 'T1' nicht zugeordnet: 30 Dienste, 240.0 Stunden in den 12 Monaten davor"], // 1585
  ['check', '2 Dienste 2027-01-01..2027-01-31 mit nicht zugeordneter Schicht ignoriert'], // 1819
  ['check', '2 Mitarbeiter ohne Bereich aus Gruppen haben in den 12 Monaten davor zugeordnete Schichten gearbeitet'], // 2059, more than 0
  ['check', 'Korrektur für E1004 übersprungen: Mitarbeiter nicht exportiert'], // Corrections.java
  ['check', 'Korrektur E1005 exclude übersprungen: muss true oder false sein'], // Corrections.java
  ['check', 'Korrektur E1006 weeklyHours übersprungen: muss eine Zahl größer 0 sein'], // Corrections.java
  ['check', 'Korrektur demand übersprungen: unbekannte Bereichs-Id'], // Corrections.java
  ['check', '1 Sonderdienste 2027-01-01..2027-01-31 (5SPSHI) ohne Schicht nicht übernommen'], // 1753
  ['check', '3 Dienste 2027-01-01..2027-01-31 an Tagen mit ganztägiger Abwesenheit nicht übernommen'], // 1851
  ['check', '2 Einschränkungen nur für Feiertage nicht übernommen'], // 869: restrictions of people dropped
  ['check', '2 halbe Feiertage (5HOLID INTERVAL) nicht als Feiertag übernommen'], // 1099
  ['check', 'Bereich AN: am 2027-01-06 kein Bedarf in SP5, es gilt der Wochentagsbedarf'], // 1316: closed that day?
  ['check', 'Eine Warnung, die es heute noch nicht gibt'], // unknown: to check, so that nothing new is hidden
  // later wordings that begin like a kind of information: to check, as every unknown kind
  ['check', 'Verworfene Dienste 2026-01-01..2026-12-31: 40 Dienste ohne Mitarbeiter, bitte in SP5 prüfen'],
  ['check', 'Schichten aus Diensten: Tabelle 5MASHI beschädigt'],
  ['check', 'Korrekturen Version 2: Datei nicht lesbar'],
  ['check', 'Bedarf aus der Historie: zu wenige Monate'],
  ['check', "Schicht 'U' ignoriert: 30 Dienste, aber 2 davon in den Planungsmonaten"],
  // information about the run
  ["info", "Schicht ohne Bereich ignoriert: SP5-Id 41, Kürzel 'T1'"], // 529
  ['info', 'Ausgeblendete Schichten: 1 übernommen, weil in Gebrauch (Dienste in den Planungsmonaten oder den 3 Monaten davor), 3 nicht übernommen'], // 592
  ['info', '2 Mitarbeiter nur teilweise im Monat beschäftigt; Ein- und Austritt sind übernommen'], // 784
  ['info', '3 Mitarbeiter nicht übernommen (ausgeschlossene Gruppe)'], // 789
  ['info', '1 Mitarbeiter nicht übernommen (nicht beschäftigt im Monat)'], // 789
  ['info', '1 Mitarbeiter nicht übernommen (ausgeblendet)'], // 789
  ['info', 'Wochenstunden nach CALCBASE: 0 (Tag) 10, 1 (Woche) 20, 2 (Monat) 5, 3 (gesamt) 0; HRSWEEK weicht bei 2 davon ab'], // 795
  ['info', 'Stundenkonto und offene Ersatzruhetage werden aus SP5 nicht übernommen (0)'], // 797
  ['info', '1 weitere Abwesenheiten am selben Tag ignoriert'], // 971
  ['info', "Dienste auf ignorierten Schichten im 2027-01: 4 Tage, 32.0 Stunden als Abwesenheit 'EXT' übernommen"], // 1035
  ['info', 'Bedarf im Bereich AN, Spitze je Tagestyp aus der Historie/aus SP5: MON 3-4/4, SAT 2-2/2; 900 Dienste in den 12 Monaten davor gezählt, davon 4 von Mitarbeitern, die nicht übernommen werden; 0 nicht gezählt (ausgeschlossene Gruppe)'], // 1526
  ['info', 'Bedarf im Bereich AN, Spitze je Tagestyp aus der Historie/aus SP5: MON 3-4/4, SAT 2-2/2; 900 Dienste in den 3 Monaten bis 2026-12 gezählt, davon 4 von Mitarbeitern, die nicht übernommen werden; 0 nicht gezählt (ausgeschlossene Gruppe)'], // 1526
  ['info', 'Bedarf aus der Historie: Median je Bereich und Tagestyp über die 12 Monate davor'], // 1535
  ['info', 'Bedarf aus SP5 (5SHDEM, 5SPDEM); die Historie nur zum Vergleich'], // 1538
  ['info', "Schicht 'U' ignoriert: 30 Dienste, 240.0 Stunden in den 12 Monaten davor"], // 1585, ignoreShifts
  ['info', 'Schichten ohne Bereich: 2 Schichten, 60 Dienste, 480.0 Stunden in den 12 Monaten davor'], // 1596
  ['info', 'Verworfene Dienste 2026-01-01..2026-12-31, Schicht nicht zugeordnet: 30 Dienste, 240.0 Stunden'], // 1653 to 1656
  ['info', 'Verworfene Dienste 2026-01-01..2026-12-31, Schicht länger als 12 Stunden oder ohne Dienstzeit: 0 Dienste, 0.0 Stunden'],
  ['info', 'Verworfene Dienste 2026-01-01..2026-12-31, sonstige: 3 Dienste, 24.0 Stunden (1 ohne Schicht in 5SHIFT, 2 an Tagen mit ganztägiger Abwesenheit, 0 neben einem anderen Eintrag desselben Tags)'], // 1659
  ['info', 'Verworfene Dienste 2026-01-01..2026-12-31, Mitarbeiter nicht übernommen: 4 Dienste, 32.0 Stunden auf übernommenen Schichten (im Bedarf gezählt außer ausgeschlossene Gruppe), dazu 0 Dienste, 0.0 Stunden auf Schichten, die nicht übernommen werden'], // 1671
  ['info', "Verworfene Dienste 2026-01-01..2026-12-31: zusammen 30 Dienste übernommener Mitarbeiter auf Schichten, die nicht übernommen werden (wie die Warnung '... Dienste 2026-01-01..2026-12-31 mit nicht zugeordneter Schicht ignoriert')"], // 1668
  ['info', 'Bereich AN: 12 Mitarbeiter mit Diensten in den 12 Monaten davor ohne den Bereich aus Gruppen, 3 mit dem Bereich aus Gruppen ohne Dienst darin'], // 2053
  ['info', '0 Mitarbeiter ohne Bereich aus Gruppen haben in den 12 Monaten davor zugeordnete Schichten gearbeitet'], // 2059, 0
  ['info', 'Bereiche aus Diensten (mindestens 10): 2 Bereiche ergänzt, davon für 1 Mitarbeiter ohne Bereich aus Gruppen, die damit übernommen werden'], // 2104
  ['info', 'Bereiche einer Person aus der Historie (ab 10 Diensten, Gruppen als Reserve): 40 Bereiche aus der Historie, 0 aus Gruppen als Reserve nur von Hand, 3 aus Gruppen weggelassen; 1 Mitarbeiter ohne Bereich mit 10 Diensten behalten die Bereiche aus Gruppen'], // 2161
  ['info', 'Bereiche einer Person aus der Historie (ab 10 Diensten): 40 Bereiche aus der Historie, 0 aus Gruppen als Reserve nur von Hand, 3 aus Gruppen weggelassen; 1 Mitarbeiter ohne Bereich mit 10 Diensten behalten die Bereiche aus Gruppen'], // 2161
  ['info', "Bereiche aus Gruppen als Reserve: 4 Einschränkungen 'nur von Hand' ergänzt"], // 2212
  ['info', 'Schichten im Bereich AN: 5 Mitarbeiter mit keinem Dienst in mindestens einer Schicht des Bereichs in den 12 Monaten davor, 9 Paare aus Mitarbeiter und Schicht'], // 2284
  ['info', 'Schichten aus Diensten: 3 Mitarbeiter mit zu kurzer Historie (weniger als 20 Dienste in ihren Bereichen oder Eintritt nach 2026-07-01) nicht bewertet, 2 Paare aus Mitarbeiter und Schicht mit Einschränkung aus SP5 belassen'], // 2288
  ['info', "Schichten aus Diensten (mindestens 3): 7 Einschränkungen 'nur auf Anfrage' ergänzt"], // 2292
  ['info', "Bereiche nicht mehr gearbeitet (kein Dienst in den letzten 6 Monaten mit Diensten): 2 Mitarbeiter, 2 Paare aus Mitarbeiter und Bereich, 6 Einschränkungen 'nur auf Anfrage' ergänzt; 4 Mitarbeiter mit weniger als 6 Monaten mit Diensten oder Eintritt ab 2026-07-01 nicht bewertet"], // 2351
  ['info', 'Schichtmix aus der Historie: 30 Mitarbeiter mit Mix, 10 mit weniger als 20 Diensten in den 12 Monaten davor ohne Mix'], // 2398
  ['info', 'Korrekturen: 3 Mitarbeiter korrigiert, 5 Felder angewendet, 1 Felder übersprungen'], // Sp5Export.java 431
  ['info', 'Korrekturen Version 2: 1 Mitarbeiter ausgeschlossen, Bedarf in 1 Bereichen ersetzt, 0 Bereiche übersprungen'], // Corrections.java 685
];

// Lines of the information about a run: the counts per area as the table shows them, its column titles, and two
// lines that stay lines (one shortened, so not of the table's form).
export const AREA_TABLE = {
  lines: [
    'Bereich AN: 12 Mitarbeiter mit Diensten in den 12 Monaten davor ohne den Bereich aus Gruppen, 3 mit dem Bereich aus Gruppen ohne Dienst darin',
    'Bereich DR: 0 Mitarbeiter mit Diensten in den 12 Monaten davor ohne den Bereich aus Gruppen, 1 mit dem Bereich aus Gruppen ohne Dienst darin',
    'Schichten im Bereich AN: 5 Mitarbeiter mit keinem Dienst in mindestens einer Schicht des Bereichs in den 12 Monaten davor, 9 Paare aus Mitarbeiter und Schicht',
    'Bedarf im Bereich DR, Spitze je Tagestyp aus der Historie/aus SP5: MON 1-2/2; 174 Dienste in den 12 Monaten davor gezählt, davon 0 von Mitarbeitern, die nicht übernommen werden; 0 nicht gezählt (ausgeschlossene Gruppe)',
    'Bereich AN: 12 Mitarbeiter mit Diensten in den 12 Monaten davor', // shortened: not the form of the table
    'Stundenkonto und offene Ersatzruhetage werden aus SP5 nicht übernommen (0)',
  ],
  labels: ['Bereich', 'Mit Diensten, ohne den Bereich aus Gruppen',
    'Mit dem Bereich aus Gruppen, ohne Dienst', 'Mit keinem Dienst in einer Schicht des Bereichs', 'Paare aus Mitarbeiter und Schicht',
    'Bedarfsspitze je Tagestyp (Historie von-bis/Schichtplaner 5)', 'Dienste gezählt', 'Davon nicht übernommener Mitarbeiter', 'Nicht gezählt (ausgeschlossene Gruppe)'],
};
