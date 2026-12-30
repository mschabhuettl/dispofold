# Erweiterungen entwickeln

Eine Erweiterung (Plugin) bringt eigene Seiten, Einstellungen, Routen, einen Import und Hilfeseiten in Dispofold.
Sie wird mit Dispofold gebaut und ausgeliefert, in diesem Repository; zur Laufzeit lädt das Programm keinen fremden
Code. Eine eingeschaltete Erweiterung sieht alle Planungsdaten, deshalb ist jede aus, bis die Planung sie unter
**Einstellungen → Erweiterungen** einschaltet, und der Betrieb kann sie ganz ausblenden
(`DISPOFOLD_PLUGINS_HIDDEN`, siehe [Betrieb](betrieb.md#erweiterungen)).

Das Beispiel `plugins/beispiel/` nutzt jeden Erweiterungspunkt einmal. Es gibt es nur in den Tests: Es ist in
keinem Image und keinem Programmpaket. Ausgeliefert wird `plugins/sp5/`, der Import aus dem bisherigen
Planungssystem (siehe [unten](#eine-ausgelieferte-erweiterung)).

## Aufbau

Alles einer Erweiterung liegt an einer Stelle:

```text
plugins/<id>/
  plugin.json                      id, name, version, description, testOnly
  backend/src/main/java/app/dispofold/plugins/<id>/   Java: das Plugin, seine Routen
  backend/src/test/java/app/dispofold/plugins/<id>/   seine Backend-Tests
  frontend/index.js                sein Front End (Seiten, Einstellungen, Import-Formular, Texte)
  docs/<seite>.md                  seine Hilfeseiten
  docs/img/<name>.png              Bilder seiner Hilfeseiten (optional)
  dev/mock.mjs                     seine Routen für den Entwicklungsserver (optional)
```

Die `id` besteht aus Kleinbuchstaben und Ziffern und beginnt mit einem Buchstaben; der Ordner heißt wie sie. Die
`version` ist die der Erweiterung, unabhängig von der Version von Dispofold. `testOnly: true` hält eine
Erweiterung aus allen ausgelieferten Builds.

Gebaut wird sie mit dem Rest:

- **Backend:** Das Maven-Modul bleibt eines. `build-helper-maven-plugin` in `backend/pom.xml` nimmt die Quellen
  und `plugin.json` jeder Erweiterung auf, eine ausgelieferte mit `add-source` und `add-resource`, eine mit
  `testOnly` nur mit `add-test-source` und `add-test-resource`. `plugin.json` landet unter
  `META-INF/dispofold-plugins/<id>/plugin.json`. Eine ausgelieferte Erweiterung braucht außerdem
  `COPY plugins/<id> …` in `backend/Dockerfile` und `frontend/Dockerfile`.
- **Front End:** `frontend/scripts/build.mjs` bündelt `frontend/index.js` jeder Erweiterung als Modul
  `dispofold:plugins` und baut ihre Hilfeseiten in die eingebaute Anleitung. Erweiterungen mit `testOnly` nur mit
  `--test-plugins --out <ordner>`, nie nach `dist/`.
- **Website:** `tools/docs/build.py` stellt die Hilfeseiten vor dem Bauen als
  `anleitung/plugin-<id>-<seite>.md` unter „Anleitung“ ein, nach den Seiten des Kerns.

## Regeln

- **Der Kern kennt keine Erweiterung.** Nichts unter `backend/src/main/java` und `frontend/src` verweist auf
  `plugins/` oder `app.dispofold.plugins`.
- **Eine Erweiterung nutzt nur die Plugin-API.** Java: `app.dispofold.plugin.api`, das Datenmodell
  `app.dispofold.model`, dazu `java`, `jakarta`, Jackson und MicroProfile Config. Front End: nur
  `frontend/src/lib/plugin-api.js` und eigene Dateien.
- **Routen** liegen unter `/api/plugins/<id>`, jede mit `@RolesAllowed("planner")` oder, was die Rolle „nur
  lesen“ sehen darf, `@RolesAllowed({"planner", "viewer"})`. Ohne Annotation ist eine Route gesperrt. Personendaten
  für Leser gibt eine Erweiterung so wenig heraus wie der Kern (siehe [API](api.md#leser-rolle)).
- **Keine eigenen Styles.** Eine Erweiterung nutzt die Elemente und Klassen des Kerns (`section`, `field`,
  `toolbar`, `btn`, `alert`, `muted`, …); CSS-Dateien und Stylesheets im Code weist der Build ab.
- **Texte** sind deutsch und heißen `plugin.<id>.…`, Fehlertexte `error.plugin.<id>.…`. Ein Text des Kerns oder
  einer anderen Erweiterung lässt sich nicht ersetzen.
- **Fehler** meldet das Backend mit `PluginErrors.error(status, "plugin.<id>.<fall>", params, ersatztext)`.
  Parameter enthalten nur Ids, Zahlen und Datumsangaben, nie Namen, Pfade oder Meldungen von Ausnahmen.
- **Keine echten Daten** im Repository, auch nicht in den Tests einer Erweiterung (siehe
  `scripts/check-repo.sh`).

`backend/src/test/java/app/dispofold/PluginArchitectureTest.java` und `frontend/test/plugins.test.js` prüfen diese
Regeln; der Build bricht sonst.

## Backend

Das Plugin ist eine CDI-Bean, die `Plugin` umsetzt:

```java
@ApplicationScoped
public class BeispielPlugin implements Plugin {
    @Override
    public String id() {
        return "beispiel";
    }
}
```

| Erweiterungspunkt | So geht es | Bewiesen von |
|---|---|---|
| Ein und aus | `PUT /api/extensions/<id>`; aus heißt: jede Route `404` `plugin.unknown` | `BeispielPluginTest.listedWithItsManifestAndOffByDefault`, `HiddenPluginTest` |
| Routen | JAX-RS-Ressource unter `/api/plugins/<id>` | `BeispielPluginTest.routesFollowTheRolesOnceOn`, `readersSeeOnlyViewerRoutesAndNothingToSwitch`, `anonymousGets404WhileOffAnd401WhileOn`, `oddSpellingsOfThePathAreClosedToo` |
| Einstellungen | `PluginHost.settings(id)` und `saveSettings(id, json)`; `settingsVersion()` und `migrateSettings(von, json)` | `BeispielPluginTest.settingsAreMigratedValidatedAndKeptWhenSwitchedOff` |
| Schreiben gegen das Wiederherstellen | `@ChangesData` an der Ressource: jede Anfrage außer `GET` wartet, solange eine Sicherung eingespielt wird, und liest danach deren Stand; `saveSettings` gilt nur in einer solchen Anfrage | `WritesArchitectureTest.everyChangingRequestHoldsTheLock`; mit den Einstellungen der ausgelieferten Erweiterung die Tests in `plugins/sp5/backend/src/test` |
| Import | `importSource()` liefert eine `ImportSource`, deren `load(anfrage)` einen `Dataset` und die angewendeten Korrekturen | `BeispielPluginTest.importSourceGoesThroughTheImportPath` |
| Korrekturdatei | `PluginHost.corrections()`: die kumulierte Korrekturdatei, solange eine geladene Korrekturdatei wartet diese mit den Änderungen aus Dispofold darüber (auch vor dem ersten Import); leer ohne gespeicherten Import und ohne geladene Datei. Ein Import der Quelle, der die angewendeten Korrekturen nennt, übernimmt die geladene Datei | ebenda |
| Letzter Import | `PluginHost.lastImport(monate)`: die Stammdaten des letzten Imports (mit den Korrekturen, die seine Quelle angewendet hat) und die genannten Monate, wie Dispofold sie jetzt hat; leer vor dem ersten Import | `PluginHostTest.lastImportIsTheBaselineWithThePeriodsAsTheyAreNow` |
| Dateien | `PluginHost.files().resolve(ordner, pfad)` | `BeispielPluginTest.filesStayInsideTheAllowedFolders`, `PickedRootTest` |

**Einstellungen** sind JSON, je Erweiterung eine Zeile in der Tabelle `plugin_state`, mit der Version ihrer Form.
Liest die Erweiterung sie und ist die gespeicherte Version kleiner als `settingsVersion()`, ruft der Kern
`migrateSettings` (Version 0: noch nie gespeichert, ein leeres Objekt) und speichert das Ergebnis. Ausschalten
behält sie. `saveSettings` nimmt der Kern nur in einer Anfrage an eine Ressource mit `@ChangesData` an, die nicht
`GET` ist; sonst wirft es `IllegalStateException` und speichert nichts. So landet ein Wiederherstellen nie zwischen
dem, was die Erweiterung gelesen hat, und dem, was sie schreibt.

**Import:** Der Kern stellt `POST /api/import/plugin/<id>` und `…/preview` bereit; der Body ist die Anfrage des
Import-Formulars der Erweiterung. Der Datensatz läuft durch denselben Weg wie ein hochgeladener: Prüfung, Vorschau,
`keep=true` mit Konflikten, Stand des Imports, `appliedCorrections`. Vorschau und Import rufen `load` je einmal;
für dieselbe Anfrage und dieselben Dateien muss es denselben Datensatz liefern. Wendet die Quelle die
Korrekturdatei selbst an, gibt sie sie als `appliedCorrections` mit. Nennt die Anfrage `"demandFromSource":
[<Bereichs-ID>, …]`, kommt der Bedarf dieser Bereiche wieder aus der Quelle: Die Quelle wendet für sie keine
Korrektur des Bedarfs an, und `keep=true` übernimmt ihren in Dispofold geänderten Bedarf nicht. Alles andere bleibt
wie ohne die Liste; etwas anderes als eine Liste von IDs ist `400` (`import.parse`), ebenso ein Bereich, den der Datensatz der
Quelle nicht hat (`import.demandArea`). Die Vorschau nennt als `demandAreas` die Bereiche, deren Bedarf sich mit dem Import ändert.

**Dateien:** Lesen darf eine Erweiterung nur in freigegebenen Ordnern: am Server die aus
`DISPOFOLD_PLUGIN_ROOTS`, im Programm am eigenen Rechner die, die jemand im Ordnerdialog gewählt hat. `resolve`
gibt den echten Pfad zurück oder antwortet `404` `files.notFound`: für absolute Pfade, `..`, symbolische Links
nach außen und fehlende Dateien. Den Ordnerdialog öffnet das Programmfenster (`POST /__shell/pick-folder`); es gibt
den Ordner selbst frei, mit einer Kopfzeile, die keine Seite senden kann. Gewählte Ordner bleiben freigegeben.

## Front End

`frontend/index.js` exportiert ein Objekt (alle Beschriftungen sind Textschlüssel):

```js
import { ask, folderPicker, guarded, h, info, t } from '../../../frontend/src/lib/plugin-api.js';

export default {
  id: 'beispiel',
  texts: { 'plugin.beispiel.group': 'Beispiel', /* … */ },
  group: { label: 'plugin.beispiel.group' },  // eigener Menüeintrag oder die Id einer Gruppe des Kerns ('data', …); nur mit pages
  pages: [{ path: 'start', tab: '…', intro: '…', help: 'beispiel', viewer: true, after: null, render(root, ctx, params) {} }],
  moved: { alt: 'uebernehmen/beispiel' },     // frühere Seiten: #/plugin/<id>/alt führt dorthin
  settings: { render(root, ctx) {} },        // unter Einstellungen → Erweiterungen, solange eingeschaltet
  importSource: { label: '…', render(root, ctx) { return () => anfrage; } },  // eine Quelle unter Daten übernehmen, ein Schritt
  // oder in Schritten (statt render): steps: [{ id, label, missing, setup, ready(ctx), render(root, ctx, next) }],
  //   request(ctx), setUp(ctx), blockers(ctx)
  backup: { label: '…', render(root, ctx) {} },  // unter Einstellungen → Für Fachleute, „Von Erweiterungen“
  expert: [{ id: 'optionen', label: '…', help: 'beispiel#optionen', month: false, render(root, ctx, params) {} }],  // Für Fachleute, #/fachleute/optionen
  help: [{ page: 'beispiel', title: 'Beispiel-Erweiterung' }],
};
```

| Erweiterungspunkt | Wo | Bewiesen von |
|---|---|---|
| Menüeintrag | eigene Gruppe oder als Reiter einer Gruppe des Kerns, mit `after` nach einem bestimmten Reiter (etwa `after: 'uebernehmen'` unter **Daten übernehmen**); nennt sie eine Gruppe, die der Kern nicht mehr hat, stehen ihre Seiten unter der Gruppe, die deren Seiten jetzt hat (`inputs`, `check`, `fairness` unter `plan`, `guide` unter `settings`) | `frontend/scripts/check-plugins.mjs`, `frontend/test/plugins.test.js` |
| Umgezogene Seiten | `moved`: alte Adressen und Lesezeichen führen zur neuen Adresse | `plugins/sp5/dev/check.mjs` |
| Seiten | `#/plugin/<id>/<seite>`, mit Einleitung und Link in die Hilfe; `viewer: true` auch für „nur lesen“ | ebenda |
| Einstellungen | unter dem Eintrag der Erweiterung in **Einstellungen → Erweiterungen** | ebenda |
| Import | eine Quelle im geführten Ablauf **Daten übernehmen**, Adresse `#/uebernehmen/<id>`. Ohne `steps` ist sie ein Schritt: Gibt `render` eine Funktion zurück, liefert das Formular die Anfrage und der Kern setzt seinen Schritt **Übernehmen** darunter. Gibt es nichts zurück, zeichnet die Erweiterung ihre Schritte selbst (**Einlesen**, das nichts ändert, dann **Übernehmen** mit `importFlow`) | ebenda; `plugins/sp5/dev/check.mjs` |
| Import in Schritten | `steps`: die Schritte der Quelle bis zum Ergebnis, je mit der Adresse `#/uebernehmen/<id>/<schritt>`. Der Kern zeichnet die Schrittleiste, **Zurück** und **Weiter** und hängt seinen Schritt **Übernehmen** an, mit der Anfrage aus `request(ctx)`. **Weiter** ist aus, bis `ready(ctx)` wahr ist; `missing` (Textschlüssel) sagt daneben, was fehlt. Wird ein Schritt fertig, ruft `render` `next()`, `next({ go: true })` geht gleich weiter. Jeder Schritt zeichnet die Seite neu: den Zustand hält die Quelle selbst (Server). `setUp(ctx)` wahr: Die Seite zeigt die Kurzform (Schritte ohne `setup: true` untereinander, dann **Übernehmen**). `blockers(ctx)` gibt `[{ text, href }]`: Die Seite zeigt sie vor dem Häkchen, `href` (eine Adresse im Programm, `#/…`) als Link. Dann ist **Weiter** nach dem letzten Schritt erst mit **Trotzdem weiter** frei (in der Kurzform **Übernehmen** erst mit **Trotzdem übernehmen**), und **Übernehmen** nennt sie noch einmal. Der Kern fragt sie beim Zeichnen und bei jedem `next()` des letzten Schritts; schlägt die Frage fehl, gilt das selbst als Blocker. `ready`, `request`, `setUp` und `blockers` dürfen ein Promise geben. Schritt-Ids `quelle` und `uebernehmen` und die Ids `datei` und `quelle` für Erweiterungen gehören dem Kern. Die Textschlüssel von `label`, `steps[].label` und `steps[].missing` prüft schon das Registrieren. Wirft die Quelle, ein Schritt oder `request` trotzdem, zeigt die Seite den Fehler mit dem Weg zurück zum Schritt **Quelle**; die anderen Quellen bleiben wählbar. Nennt ein Fehler der Route der Quelle in `params.href` eine Adresse im Programm (`#/…`), verlinkt ihn die Meldung beim Übernehmen dorthin | `frontend/test/plugins.test.js`, `frontend/test/take-over-steps.test.js`, `frontend/test/take-over.test.js` |
| Dateien | `backup`: ein Abschnitt unter **Einstellungen → Für Fachleute**, „Von Erweiterungen“ | `plugins/sp5/dev/check.mjs` |
| Für Fachleute | `expert`: eigene Teile unter **Einstellungen → Für Fachleute**, vor denen des Kerns, je mit der Adresse `#/fachleute/<id>` (`id` aus Kleinbuchstaben, Ziffern und `-`); `render` bekommt in `params` die Teile der Adresse nach der `id`, etwa `#/fachleute/optionen/feld` gibt `['feld']` für einen Link auf ein Feld. `label` ist ein Textschlüssel, `help` wie bei den Seiten; `month: false` zeigt den Teil ohne Monatswähler, wenn er an keinem Monat hängt (ohne Angabe mit). Die Ids `planung`, `dateien` und `sicherung` gehören dem Kern, bringen zwei eingeschaltete Erweiterungen denselben Teil mit, fehlen die Teile dieser beiden und die Seite nennt sie; die übrigen Erweiterungen behalten ihre Teile; die Textschlüssel prüft schon das Registrieren. Den Kopf (die Überschrift **Für Fachleute** und die Leiste der Teile) zeichnet der Kern, der Teil nur seinen Inhalt; gibt `render` eine Funktion zurück, ruft der Kern sie beim Verlassen auf, wie bei den Seiten. Ist die Erweiterung aus, gibt es ihre Teile nicht | `frontend/test/plugins.test.js`, `frontend/scripts/check-plugins.mjs`, `plugins/sp5/dev/check.mjs` |
| Ordner | `folderPicker(ctx, { id, files })`: freigegebene Ordner und darunter, am eigenen Rechner mit Ordnerdialog | ebenda, auch im Desktop-Modus |
| Rückfragen | `await ask(frage)`: die Rückfrage mit **OK** und **Abbrechen** auf der Seite, `true` bei OK. Nie `confirm()`, `alert()` oder `prompt()`: Im Programmfenster fragt `confirm()` nicht und zählt als Ja | `frontend/test/ask.test.js` prüft alle Seiten des Kerns und der Erweiterungen |
| Klappen | `disclosure({ title, count, info, variant, id }, ...inhalt)`: eine Klappe wie auf den Seiten des Kerns (`details.fold-a`, mit Zahl und kurzer Erklärung im Kopf); `openAndFocus(klappe, element)` öffnet sie und fokussiert das Element, sobald es den Fokus nehmen kann, nie weg von dort, wohin der Nutzer gegangen ist | `plugins/sp5/dev/check.mjs` |
| Import auf eigener Seite | `importFlow(ctx, '<id>', () => anfrage, { result, current, label, confirmFirst, onDone })`: derselbe Import wie unter **Übernehmen** (Vorschau, „Änderungen behalten“, Konflikte, Zusammenfassung mit dem ersten Monat gewählt, Fehler); gibt das Element für die Seite zurück, `element.setEnabled(an)` sperrt den Schritt bis zum Einlesen | `frontend/test/import-flow.test.js`, `frontend/scripts/check-data.mjs` und `check-plugins.mjs` |
| Korrekturdatei im Ablauf | Im Schritt **Übernehmen** einer Erweiterung (auch unter `importFlow`) steht die Klappe **Korrekturdatei laden**. Nach dem Laden oder Entfernen sendet der Kern das Ereignis `corrections-changed` an `document` und verwirft eine gezeigte Vorschau. Hängt das Eingelesene der Quelle von den Korrekturen ab, verwirft sie es dann und verlangt ein neues Einlesen | `frontend/test/import-flow.test.js`, `frontend/test/take-over.test.js` |
| Tabellen | `sortableTable(spalten, { label, sort })`: `table.data`, die sich per Klick oder Tastatur auf die Spaltenköpfe sortiert, Zahlen als Zahlen, Text in deutscher Reihenfolge; `searchTerms` und `matchesTerms` für eine Suche aus mehreren Wörtern | `frontend/test/table.test.js` |
| Hilfeseiten | `docs/<seite>.md`, in der Anleitung als `plugin-<id>-<seite>`, nach den Seiten des Kerns; Bilder aus `docs/img/` | ebenda; die Website im CI-Job `docs` |
| Texte und Styles | Texte unter `plugin.<id>.`, keine eigenen Styles | `frontend/test/plugins.test.js`, `scripts/build.mjs` |

`ctx` ist derselbe wie für die Seiten des Kerns: `ctx.api` mit `ctx.api.plugin('<id>').get/put/post(pfad)` für die
eigenen Routen, `ctx.canEdit`, `ctx.me`, `ctx.month` und die übrigen. Hilfeseiten sind so geschrieben, als
lägen sie in `docs/anleitung/`: Links auf `daten.md` oder `erweiterungen.md#einschalten-und-ausschalten` gehen
auf die Seiten des Kerns. Bilder liegen in `docs/img/<name>.png` und stehen in der Seite als
`![Text](img/<name>.png)`; Programm und Website zeigen sie unter `plugin-<id>-img/`. Eine Seite des Kerns zeigt
ein solches Bild als `![Text](plugin-<id>-img/<name>.png)`.

Für den Entwicklungsserver liefert `dev/mock.mjs` die Routen der Erweiterung (`mock()` gibt eine Funktion
`(methode, pfad, body, rolle, query)` zurück; `route.load(anfrage, vorschau)` prüft die Anfrage ihres Imports).
`MOCK_PLUGINS=1` nimmt die ausgelieferten Erweiterungen dazu, `MOCK_TEST_PLUGINS=1` auch die mit `testOnly`. Eine
ausgelieferte Erweiterung mit eigenen Seiten prüft sie in `dev/check.mjs` im Browser; `npm run check:plugin-pages`
führt diese Prüfungen aus.

## Eine ausgelieferte Erweiterung

`plugins/sp5/` zeigt, was eine Erweiterung braucht, die mit Dispofold ausgeliefert wird:

- **Build:** in `backend/pom.xml` je ein Eintrag unter `add-source` (ihre Java-Quellen), `add-resource` (ihre
  `plugin.json`) und `add-test-source` (ihre Tests); in `backend/Dockerfile` die Zeilen `COPY plugins/sp5/…` für
  `plugin.json` und `backend/src/main`, in `frontend/Dockerfile` für `plugin.json`, `frontend` und `docs`. Das
  Front-End-Image baut mit dem Aufbau des Repositorys (`/src/frontend`, `/src/plugins`, `/src/docs`), damit die
  relativen Importe stimmen.
- **Nachweis der Auslieferung:** `scripts/smoke-test.sh` (Server) und `backend/src/test/desktop/e2e.sh` (Programm)
  prüfen, dass jede Erweiterung ohne `testOnly` in `/api/extensions` steht.
- **Aufbau im Code:** Die Logik liegt in einem Unterpaket ohne CDI (`…plugins.sp5.port`), die Anbindung an
  Dispofold (Plugin, Routen, Einstellungen) daneben. So lässt sich die Logik ohne Quarkus testen und von einem
  Kommandozeilenprogramm aufrufen.
- **Vergleich mit einem bestehenden Programm:** Die Erweiterung portiert ein Python-Programm. Der CI-Job
  `plugin-compare` (`plugins/sp5/tools/ci/compare.sh`) lässt dessen eigene Tests an einem festen Commit laufen und
  vergleicht jeden Lauf Byte für Byte mit dem Java-Port. `plugins/sp5/tools/sp5-vergleich.py` vergleicht
  dasselbe einmal mit echten Daten und gibt nur ein anonymes Ergebnis aus.
- **Bilder der Hilfe:** `plugins/sp5/tools/screenshots.mjs` macht sie an einer frischen Instanz des Docker-Builds
  mit einem synthetischen Ordner aus dem Generator des Vergleichsjobs (Aufruf im Kopf des Skripts).
- **Namen:** Begriffe des Systems, aus dem sie importiert, stehen nur in `plugins/sp5/` (Code, Texte,
  Hilfeseiten); im Kern nur die technischen Tokens, die `scripts/check-repo.sh` zulässt.

## Prüfen

```bash
cd backend && ./mvnw test -Dtest='PluginArchitectureTest,BeispielPluginTest,HiddenPluginTest,PickedRootTest'
cd frontend && npm test && npm run check:plugins
DISPOFOLD_DOCS_TEST_PLUGINS=1 python tools/docs/build.py /tmp/site-plugins
scripts/check-no-test-plugins.sh frontend/dist
```

`check:plugins` baut das Front End mit den Test-Erweiterungen nach `frontend/dist-plugins/` und prüft es im
Browser am Entwicklungsserver (`MOCK_TEST_PLUGINS=1`), am Server und im Desktop-Modus.
`scripts/check-no-test-plugins.sh` prüft, dass ein Build keine Erweiterung mit `testOnly` enthält; die CI ruft es
für `frontend/dist` und das Linux-Paket auf.
