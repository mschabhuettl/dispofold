# Dispofold

[![Release](https://img.shields.io/github/v/release/mschabhuettl/dispofold?label=Release)](https://github.com/mschabhuettl/dispofold/releases/latest)
[![CI](https://github.com/mschabhuettl/dispofold/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/mschabhuettl/dispofold/actions/workflows/ci.yml)
[![License: AGPL-3.0](https://img.shields.io/badge/License-AGPL--3.0-blue)](LICENSE)
[![Platforms](https://img.shields.io/badge/Platforms-Docker%20%7C%20Windows%20%7C%20Linux%20%7C%20macOS-lightgrey)](#install)

Dispofold plans the monthly duty roster of an emergency dispatch centre: a solver computes the roster under the
rules of the collective agreement and the staff's qualifications, the planners check, change and close it.
[Deutsch](README.md)

The program, its guide and its documentation are in German; this page is a short English summary.

![The roster of one month](docs/screenshots/dienstplan.png)

- **Rules before demand before wishes:** rule violations, gaps and quality count strictly in this order; if there
  are too few people, a gap stays visible instead of a rule violation ([how it plans](docs/anleitung/wie-plant.md#wie-die-planung-abwägt), [planning rules](docs/regeln.md)).
- **Traceable:** for every shift the roster shows which rules applied ([Warum dieser Dienst?](docs/anleitung/auswertungen.md#warum-dieser-dienst)), and fairness over the previous months.
- **No cloud:** runs on your own computer or server; the data do not leave it ([Braucht Dispofold Internet?](docs/anleitung/fragen.md#häufige-fragen)).
- **Data in and out:** a dataset in the [documented JSON format](docs/datenformat.md) or through an extension;
  output as print, Excel, CSV and JSON ([Daten](docs/anleitung/daten.md)).

## Install

| System | Simplest way | More (German) |
|---|---|---|
| Server (Linux with Docker) | images from the release or from `ghcr.io/mschabhuettl`, see [Quick start](#quick-start) | [Betrieb](docs/betrieb.md#server-mit-docker) |
| Windows 10 and 11 | run `Dispofold-<version>-windows-setup.exe` (no admin rights); without installing: `Dispofold-<version>-windows-portable.zip` | [Windows](docs/betrieb.md#windows-setup) |
| Debian, Ubuntu | `sudo apt install ./Dispofold-<version>-linux-amd64.deb` | [Linux](docs/betrieb.md#linux-deb-und-rpm) |
| Fedora and other rpm systems | `sudo dnf install ./Dispofold-<version>-linux-x86_64.rpm` | [Linux](docs/betrieb.md#linux-deb-und-rpm) |
| Linux with Flatpak | `flatpak install --user https://mschabhuettl.github.io/dispofold/flatpak/dispofold.flatpakref` | [Flatpak](docs/flatpak.md) |
| Arch Linux | `yay -S dispofold-bin` | [AUR](docs/betrieb.md#arch-linux-aur) |
| macOS (Apple Silicon) | open `Dispofold-<version>-macos.dmg`, drag Dispofold to Applications | [macOS](docs/betrieb.md#macos-dmg) |

The files are in the [latest release](https://github.com/mschabhuettl/dispofold/releases/latest); deb, rpm, Flatpak
and the server images also exist for arm64. The desktop programs bring their own Java runtime and keep the data
encrypted with a password.

## Quick start

Server with Docker, in a folder with `docker-compose.yml`, `env.example` and the images archive of the release:

```bash
docker load -i dispofold-<version>-images.tar.gz
cp env.example .env && chmod 600 .env
nano .env            # enter secrets and users
docker compose up -d
```

What goes into `.env`: [Geheimnisse und Benutzer](docs/betrieb.md#geheimnisse-und-benutzer). Then sign in at
`http://<server>:8080`, choose **Demodaten zum Ausprobieren laden** (load the demo data) and **Planen** (plan). The
[Schnellstart in 10 Schritten](docs/anleitung/schnellstart.md) goes on from there.

## Privacy, signing, licence

Real data live only in the database (PostgreSQL on the server, encrypted in the data folder on a desktop); logs
name ids and codes only. At run time the only connection to the internet is the check for a new version, which can
be turned off on the server and needs consent on a desktop. The installers are not code-signed; check them with the
SHA-256 sums of the release ([Unsignierte Programme](docs/betrieb.md#unsignierte-programme),
[Code signing policy](docs/code-signing-policy.md)). Bugs and wishes: [CONTRIBUTING.md](CONTRIBUTING.md).

Copyright (c) 2026 Matthias Schabhüttl. Dispofold is licensed under the GNU Affero General Public License, version 3
(`AGPL-3.0-only`, [LICENSE](LICENSE)); third-party components: [THIRD_PARTY.md](THIRD_PARTY.md).
