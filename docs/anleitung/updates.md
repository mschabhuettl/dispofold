# Updates

Neue Versionen von Dispofold erscheinen auf GitHub. Das Programm sagt Bescheid, wenn es eine gibt; einspielen muss
man sie selbst: am Server die IT, am eigenen Rechner ein Klick. Was sich geändert hat, zeigt Dispofold nach dem
Update, siehe [Was ist neu](#was-ist-neu). Ausgenommen sind Flatpak, Snap, das AUR-Paket für Arch Linux, Chocolatey und
das Paket aus dem Microsoft Store: Dort bringt das jeweilige Werkzeug die neue Version, das Programm fragt und sucht
nicht (siehe [betrieb.md](../betrieb.md#updates)).

## Neue Version

![Der Hinweis auf eine neue Version](../screenshots/version-hinweis.png)

Gibt es eine neuere Version von Dispofold, steht oben der Hinweis **Neue Version x.y.z verfügbar**. Ihn sieht nur
die Planung, die Rolle **nur lesen** nie. Vorabversionen zählen nicht.

- **Was ist neu?** öffnet ein Fenster mit den Notizen zu dieser Version und einem Link auf die Seite der Version
  auf GitHub.
- Das **×** blendet den Hinweis für diese Version aus; der Browser merkt sich das. Erst bei der nächsten Version
  erscheint er wieder.

### Am Server

![Das Fenster des Hinweises am Server, mit den Schritten für die IT](../screenshots/version-dialog.png)

Der Server sucht selbst, beim Start und einmal am Tag; die Planung sieht den Hinweis spätestens zehn Minuten
danach beim nächsten Seitenwechsel. Einspielen muss die IT das Update; das Fenster nennt die Schritte: zuerst die
Datenbank sichern, `TAG` auf die neue Version setzen, die neuen Images holen, neu starten. Das Backend übernimmt
Änderungen an der Datenbank beim Start selbst. Ausführlich: [betrieb.md](../betrieb.md#update). Die IT kann die
Suche abschalten; dann erscheint nie ein Hinweis.

Für die Planung heißt das: Bescheid geben, wann ein Update passt (nicht während einer laufenden Planung), und
danach kurz prüfen, ob alles wie gewohnt aussieht. Daten, Pläne und Regeln bleiben bei einem Update erhalten.

### Am eigenen Rechner

![Das Fenster des Hinweises im Programm am eigenen Rechner](../screenshots/desktop-version.png)

Flatpak, Snap, AUR-Paket, Chocolatey und Store-Paket fragen nicht und zeigen keinen Hinweis; die neue Version bringt ihr
eigenes Werkzeug. In allen anderen Ausgaben gilt:

Beim ersten Start fragt das Programm einmal: **Soll Dispofold automatisch nach neuen Versionen suchen?** Mit **Ja**
sucht es bei jedem Start auf GitHub, mit **Nein** nicht. Gesendet werden dabei keine Daten; GitHub sieht nur die
IP-Adresse. Das Fenster des Hinweises sagt vor dem Knopf in einfachen Worten, was beim Installieren passiert.
**Jetzt installieren** lädt die neue Version herunter und spielt sie ein; Dispofold startet danach neu
(„Dispofold startet neu …“) und lädt die Seite von selbst wieder. Vorher legt es eine Sicherung der Daten an. Pläne,
Eingaben, Personen, Regeln und Einstellungen bleiben erhalten.
Läuft gerade eine Planung, fragt es vorher nach: Der Neustart bricht sie ab, der Stand bis dahin bleibt als
„Entwurf (abgebrochen)“. Besser die Planung erst fertig laufen lassen. Ungespeicherte Änderungen unter **Regeln**
und **Bereiche aller Personen**, unter **Eingaben** Eingetipptes, das noch nicht hinzugefügt ist, und ab 0.77.0 ein
nicht gespeichertes Formular einer Person oder der Stammdaten (ab 0.78.0 auch angehakte Personen und Längen in der
Liste der Personen) meldet es ebenfalls; anderes Eingetipptes, das noch
nicht gespeichert ist, geht verloren.
Ändern lässt sich das jederzeit unter
[Updates im Programm am eigenen Rechner](#updates-im-programm-am-eigenen-rechner).

## Was ist neu

Nach einem Update zeigt Dispofold der Planung beim ersten Öffnen ein Fenster **Was ist neu?**: je Version ein paar
kurze Punkte, was sich für die Arbeit ändert. Wurden Versionen übersprungen, stehen alle seit der zuletzt gesehenen da,
die neueste zuerst. Ist das Fenster geschlossen, kommt es erst nach dem nächsten Update wieder. Bei einer neuen
Installation erscheint nichts, und die Rolle **nur lesen** sieht das Fenster nie.

- **Alle Änderungen** öffnet die vollständige Liste aller Versionen. Derselbe Link steht links unter dem Menü, auch für
  die Rolle **nur lesen**. Die Liste ist im Programm enthalten und geht ohne Internet.
- **Nach Updates nicht mehr anzeigen** schaltet das Fenster ab. Unter **Einstellungen**, **Updates** lässt es sich mit
  **Nach einem Update zeigen, was neu ist** wieder einschalten, am Server wie im Programm am eigenen Rechner. Was in
  der Zwischenzeit neu war, kommt dann nicht nach, es steht unter **Alle Änderungen**.

Der Browser merkt sich je Anmeldung, welche Version zuletzt gesehen wurde und ob das Fenster aus ist. An einem anderen
Rechner oder in einem anderen Browser beginnt das neu: War Dispofold dort noch nie offen, erscheint das Fenster erst
nach dem nächsten Update. Ins Netz geht dabei nichts.

## Updates im Programm am eigenen Rechner

![Einstellungen, Updates, nummeriert](../screenshots/updates.png)

Unter **Einstellungen** steht im Reiter **Updates** oben die installierte Version. Am Server gibt es dort sonst nur
noch **Was ist neu?**, im Programm am eigenen Rechner auch das Folgende.

1. **Update-Quelle:** wo das Programm nach neuen Versionen sucht. Nach **Ja** beim ersten Start die Liste der
   Versionen auf GitHub, nach **Nein** leer. Möglich sind auch eine andere Adresse (http oder https) oder ein
   Ordner, zum Beispiel auf einem Netzlaufwerk, in den die IT die Update-Pakete legt. Leer heißt: Das Programm
   sucht nicht und geht nicht ins Netz.
2. **Beim Start nach Updates suchen:** ob das Programm bei jedem Start die Quelle fragt. **Speichern** übernimmt
   Quelle und Häkchen.
3. **Jetzt suchen** fragt die Quelle sofort.
4. Gibt es eine neue Version, steht sie mit ihren Notizen oben unter der installierten Version, dazu
   derselbe Satz wie im Fenster des Hinweises: was beim Installieren passiert und was erhalten bleibt. **Update installieren** spielt sie ein, und Dispofold
   startet neu. Sonst steht dort „Kein Update verfügbar.“ oder der Grund, warum die Suche nicht ging
   (etwa „Die Update-Quelle ist nicht erreichbar.“).
5. **Update aus Datei einspielen** ist für Rechner ohne Internetzugang: ein signiertes Update-Paket
   (`dispofold-…-update.zip`) wählen, **Update einspielen**, die Rückfrage bestätigen. Dispofold startet danach
   neu. Vor dem ersten Start der neuen Version legt es auch hier von selbst eine Sicherung der Daten an; gelingt das
   nicht, startet die neue Version nicht, und eine Meldung sagt, was zu prüfen ist.

Ganz unten steht unter **Dieses Programm**, welche Ausgabe von Dispofold läuft (installiert, portabel, aus dem
Microsoft Store, über eine Paketverwaltung, Flatpak oder AppImage) und in welchem Ordner ihre Daten liegen. Zwei
Ausgaben auf demselben Rechner haben nur dann getrennte Daten, wenn jede einen eigenen Datenordner hat, etwa die
portable Ausgabe, Flatpak oder Snap. Sonst teilen sie den Ordner, etwa die installierte Ausgabe unter Windows und die
über Chocolatey, oder das AppImage und das deb- oder rpm-Paket. Maßgeblich ist der Ordner, der hier steht. Für einen
Wechsel, etwa zum Store-Paket, eine Sicherung erstellen und in der neuen Ausgabe wiederherstellen, siehe
[Sicherung](sicherung.md#vom-installer-zum-store-paket-wechseln).

Jedes Update-Paket ist signiert; ein verändertes oder fremdes Paket lehnt das Programm ab und arbeitet mit der
bisherigen Version weiter. Startet eine neue Version nicht, kehrt Dispofold von selbst zur vorigen zurück und sagt
das beim nächsten Start. Die Meldungen dazu stehen unter
[Häufige Fragen und Fehlerbehebung](fragen.md#programm-am-eigenen-rechner), technische Einzelheiten in
[desktop.md](../desktop.md#updates).
