# Dispofold

[![Release](https://img.shields.io/github/v/release/mschabhuettl/dispofold?label=Release)](https://github.com/mschabhuettl/dispofold/releases/latest)
[![CI](https://github.com/mschabhuettl/dispofold/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/mschabhuettl/dispofold/actions/workflows/ci.yml)
[![Lizenz: AGPL-3.0](https://img.shields.io/badge/Lizenz-AGPL--3.0-blue)](LICENSE)
[![Plattformen](https://img.shields.io/badge/Plattformen-Docker%20%7C%20Windows%20%7C%20Linux%20%7C%20macOS-lightgrey)](#installieren)

Dispofold plant den Monatsdienstplan einer Leitstelle: Ein Solver rechnet den Plan nach den Regeln aus
Kollektivvertrag und Qualifikation, die Dienstplanung prüft, ändert und schließt ihn ab.
[In English](README.en.md)

![Der Dienstplan eines Monats](docs/screenshots/dienstplan.png)

- **Regeln vor Bedarf vor Wünschen:** Regelverstöße, Lücken und Qualität zählen streng nacheinander; reicht das
  Personal nicht, bleibt eine Lücke sichtbar statt eines Regelverstoßes ([Wie das Programm plant](docs/anleitung/wie-plant.md#wie-die-planung-abwägt), [Planungsregeln](docs/regeln.md)).
- **Nachvollziehbar:** Für jeden Dienst steht, welche Regeln gegriffen haben ([Warum dieser Dienst?](docs/anleitung/auswertungen.md#warum-dieser-dienst)), dazu Fairness über die Vormonate.
- **Ohne Cloud:** auf dem eigenen Rechner oder Server, die Daten verlassen ihn nicht ([Braucht Dispofold Internet?](docs/anleitung/fragen.md#häufige-fragen)).
- **Daten übernehmen und ausgeben:** Datensatz im [dokumentierten JSON-Format](docs/datenformat.md) oder über eine
  Erweiterung, Ausgabe als Druck, Excel, CSV und JSON ([Daten](docs/anleitung/daten.md)).

## Installieren

| System | Einfachster Weg | Mehr |
|---|---|---|
| Server (Linux mit Docker) | Images aus dem Release oder aus `ghcr.io/mschabhuettl`, siehe [Schnellstart](#schnellstart) | [Betrieb](docs/betrieb.md#server-mit-docker) |
| Windows 10 und 11 | `Dispofold-<version>-windows-setup.exe` ausführen (ohne Adminrechte); ohne Installation: `Dispofold-<version>-windows-portable.zip` | [Windows](docs/betrieb.md#windows-setup) |
| Debian, Ubuntu | `sudo apt install ./Dispofold-<version>-linux-amd64.deb` | [Linux](docs/betrieb.md#linux-deb-und-rpm) |
| Fedora und andere mit rpm | `sudo dnf install ./Dispofold-<version>-linux-x86_64.rpm` | [Linux](docs/betrieb.md#linux-deb-und-rpm) |
| Linux mit Flatpak | `flatpak install --user https://mschabhuettl.github.io/dispofold/flatpak/dispofold.flatpakref` | [Flatpak](docs/flatpak.md) |
| Arch Linux | `yay -S dispofold-bin` | [AUR](docs/betrieb.md#arch-linux-aur) |
| macOS (Apple Silicon) | `Dispofold-<version>-macos.dmg` öffnen, Dispofold nach „Programme“ ziehen | [macOS](docs/betrieb.md#macos-dmg) |

Die Dateien liegen beim [neuesten Release](https://github.com/mschabhuettl/dispofold/releases/latest), für arm64
gibt es deb, rpm, Flatpak und die Server-Images ebenfalls. Die Programme für den eigenen Rechner bringen ihre
Java-Laufzeit mit und speichern die Daten verschlüsselt mit einem Passwort.

## Schnellstart

Server mit Docker, in einem Ordner mit `docker-compose.yml`, `env.example` und dem Images-Archiv aus dem Release:

```bash
docker load -i dispofold-<version>-images.tar.gz
cp env.example .env && chmod 600 .env
nano .env            # Geheimnisse und Benutzer eintragen
docker compose up -d
```

Was in `.env` gehört, steht unter [Geheimnisse und Benutzer](docs/betrieb.md#geheimnisse-und-benutzer). Danach unter
`http://<server>:8080` anmelden, **Demodaten zum Ausprobieren laden** und **Planen**. Weiter geht es mit dem
[Schnellstart in 10 Schritten](docs/anleitung/schnellstart.md); die ganze [Anleitung](docs/anleitung/index.md) ist
auch in das Programm eingebaut.

## Bilder

| Daten übernehmen | Bereichs-Zeitachse | Person |
|---|---|---|
| ![Daten übernehmen](docs/screenshots/daten.png) | ![Bereichs-Zeitachse](docs/screenshots/zeitachse.png) | ![Person](docs/screenshots/person.png) |

Alle Bilder zeigen synthetische Daten. Mehr Bilder, auch im dunklen Design, stehen in der [Anleitung](docs/anleitung/index.md).

## Dokumentation

Als Website mit Suche: <https://mschabhuettl.github.io/dispofold/>. Dieselben Texte liegen in `docs/`:
[Anleitung](docs/anleitung/index.md), [Vorführen](docs/vorfuehren.md), [Betrieb](docs/betrieb.md),
[Desktop](docs/desktop.md), [Erweiterungen](docs/plugins.md), [Planungsregeln](docs/regeln.md),
[Datenformat](docs/datenformat.md), [Schnittstelle](docs/api.md), [Releases](docs/release.md),
[Roadmap](docs/roadmap.md) und [Mitmachen](docs/mitmachen.md).

## Datenschutz

Echte Daten liegen nur in der Datenbank, am Server in PostgreSQL, am Arbeitsplatz verschlüsselt im Datenordner; die
CI bricht ab, wenn Datendateien eingecheckt werden. Logs nennen nur Ids und Codes. Die Rolle `viewer` sieht keine
Wünsche, Einschränkungen und Abwesenheitsgründe, exportieren kann nur `planner`. Ins Netz geht zur Laufzeit nur die
Suche nach einer neuen Version, am Server abschaltbar mit `DISPOFOLD_UPDATE_CHECK=false`, am eigenen Rechner nur
nach Zustimmung ([Braucht Dispofold Internet?](docs/anleitung/fragen.md#häufige-fragen)).

## Signatur

Setup, ZIP und dmg sind nicht mit einem Code-Signing-Zertifikat signiert, die Betriebssysteme warnen beim ersten
Start. Die Echtheit lässt sich mit den SHA-256-Prüfsummen aus dem Release prüfen; die Update-Pakete sind mit einem
eigenen Schlüssel signiert. Was bei den Warnungen zu tun ist: [Unsignierte Programme](docs/betrieb.md#unsignierte-programme);
wie gebaut wird: [Code signing policy](docs/code-signing-policy.md).

## Entwicklung

Backend in Java mit Quarkus und [Timefold Solver](docs/anleitung/wie-plant.md#wer-rechnet), Oberfläche ohne
Framework, Programmfenster in Rust. Die CI prüft jeden Push; die Befehle für jeden Teil stehen unter
[Entwicklung und Tests](docs/mitmachen.md#entwicklung-und-tests), Issues und Pull Requests in
[CONTRIBUTING.md](CONTRIBUTING.md).

## Lizenz

Copyright (c) 2026 Matthias Schabhüttl. Dispofold steht unter der GNU Affero General Public License, Version 3
(`AGPL-3.0-only`, [LICENSE](LICENSE)). Wer eine veränderte Fassung über ein Netzwerk anbietet, muss deren Quellcode
anbieten; die Oberfläche verweist dafür auf der Anmeldeseite und in der Seitenleiste auf den Quellcode
(`frontend/public/index.html` und `login.html`). Fremdkomponenten: [THIRD_PARTY.md](THIRD_PARTY.md).
