# Pläne, Fehler und Wünsche

Was als Nächstes kommt, steht in der [Roadmap](roadmap.md) (englisch). Den aktuellen Stand zeigen die
[Meilensteine](https://github.com/mschabhuettl/dispofold/milestones) und
[Issues](https://github.com/mschabhuettl/dispofold/issues) auf GitHub.

## Was geplant ist

- **Nächste Version (0.58.0):** noch nichts festgelegt; der Meilenstein 0.58.0 sammelt, was hineinkommt.
- **1.0:** Regeln, Planung und Bewertung bleiben wie sie sind; jede Auslieferung ist auf ihrer echten Plattform
  geprüft, auch der erste Start unter Windows; eine vollständige Sicherung in einer Datei, im Desktop-Programm mit
  einem geführten Schritt zum Sichern und Zurückholen.
- **Später:** weitere Pakete (etwa Flathub, Intel-Macs) und Werkzeuge rund um die Bilder der Anleitung.

Dabei bleibt: Dispofold passt zu jeder Leitstelle, die Daten bleiben bei Ihnen, und es braucht keine bezahlten
Dienste.

## Einen Fehler melden oder etwas wünschen

Dafür braucht es ein kostenloses Konto bei GitHub.

1. Unter [Issues](https://github.com/mschabhuettl/dispofold/issues) suchen, ob es das schon gibt. Wenn ja, dort
   ergänzen statt neu melden.
2. **New issue** wählen, dann **Fehler melden** oder **Wunsch**. Das Formular fragt alles Nötige ab; Deutsch oder
   Englisch, beides ist recht.
3. Beschreiben, was Sie getan haben, was Sie erwartet haben und was stattdessen passiert ist, mit der Version
   von Dispofold (im Desktop-Programm unter **Einstellungen**, **Updates**; am Server weiß sie die IT).

**Keine echten Daten:** Bitte keine Dienstpläne, Namen, Codes von Schichten oder Dateien aus dem eigenen Betrieb
anhängen. Wenn möglich, den Fehler mit den Demodaten nachstellen (siehe [Schnellstart](anleitung/schnellstart.md))
und Bildschirmfotos davon nehmen.

## Entwicklung und Tests

Die CI (`.github/workflows/ci.yml`, ausgeführt von GitHub Actions) führt bei jedem Push alle Prüfungen dieser
Tabelle aus, außer den Screenshots:

| Teil | Befehle |
|---|---|
| Backend | `cd backend && ./mvnw -B test` (braucht Docker für die Test-Datenbank) |
| Backend auf H2 (wie Desktop) | siehe Job `backend-h2` in `.github/workflows/ci.yml` |
| Solver mit 150 Personen | `cd backend && ./mvnw -B test -Dtest=DemoSolveTest -Dsolver.longTest=true` |
| Frontend | `cd frontend && npm ci && npm test && npm run build`; `npm run dev` startet einen Mock-Server |
| Demodaten-Generator | `cd tools/demodata && pip install -r requirements-dev.txt && ruff check . && python -m pytest -q` |
| Programmfenster | `cd desktop-shell && cargo test --locked` (braucht die Entwicklungspakete von WebKitGTK 4.1) |
| Desktop Ende-zu-Ende | `backend/src/test/desktop/e2e.sh`: Selbsttest des Programmfensters aus dem gebauten deb, dazu Update, verändertes Update, Rollback und Passwortwechsel mit Wegwerf-Schlüssel (braucht ein gebautes `frontend/dist`; `DISPOFOLD_E2E_DEB=<deb>` nimmt ein fertiges Paket) |
| Desktop-Pakete | `scripts/desktop/package.sh <version> linux\|windows\|macos <ordner>` (Windows wird unter Linux gebaut) |
| Dokumentations-Website | `pip install -r tools/docs/requirements.txt && python tools/docs/build.py` (Zensical, Ausgabe in `site/`) |
| Repository-Prüfung | `scripts/check-repo.sh` (Text) und `scripts/check-images.sh` (Text in Bildern per OCR, braucht `tesseract-ocr` mit Deutsch und Englisch, `librsvg2-bin`, Pillow); Selbsttest `scripts/test-check-images.sh` |
| Screenshots | auf einem frischen Stack (`docker compose up -d --build --wait`, leere Datenbank, zweiter Benutzer mit Rolle `viewer`): `cd frontend && npx playwright install chromium && npm run build && SEED_DEMO=1 BASE_URL=http://localhost:8080 APP_USER=planer APP_PASSWORD=... VIEWER_USER=leser VIEWER_PASSWORD=... node scripts/screenshots.mjs ../docs/screenshots` (spielt das Beispiel der Anleitung mit Demodaten durch, nimmt alle Bilder der Anleitung und verkleinert sie mit `scripts/optimize-png.py`, braucht `pdftoppm` und Pillow; die Desktop-Bilder kommen vom Dev-Server, `fenster*.png` aus dem echten Programmfenster) |
| Stack mit Rauchtest | `docker compose up -d --build --wait`, dann `scripts/smoke-test.sh http://localhost:8080 planer <passwort>` (ersetzt die Stammdaten durch Demodaten) |

Synthetische Daten erzeugt der Generator in `tools/demodata` (nur für Entwicklung und Tests):
`cd tools/demodata && python -m demodata.generator --month 2027-01 --seed 1 --out demo.json`. Die Demodaten der
Oberfläche sind `tests/fixtures/synthetic/demo-dataset-2027-01.synthetic.json` (erzeugt mit `--habits`: dazu die
Dienste der Historienmonate je Schicht, damit Gewohnheiten zählen); das Backend bringt sie mit.
