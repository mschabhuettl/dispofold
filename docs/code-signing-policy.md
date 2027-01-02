# Code signing policy

*Hinweis: Diese Seite ist auf Englisch, weil sie für die Prüfung der Codesignatur durch die SignPath Foundation
gedacht ist.*

## Signing status

The Windows binaries are currently not signed with a code signing certificate. The SignPath Foundation
declined the first application in November 2026 because the project is still young and not yet widely known; a
new application is planned once the project is better known. [docs/betrieb.md](betrieb.md#unsignierte-programme)
describes what to do about the warnings of Windows and macOS.

The macOS app is signed ad hoc only (no certificate) and is not notarized by Apple, so macOS warns at the first
start that it cannot check the app. To open it, up to macOS 14, Control-click the app in the Finder and choose
**Open**; from macOS 15 on, start it once, then choose **Open Anyway** in System Settings, Privacy & Security.
Notarization needs a Developer ID certificate, which needs a paid membership in the
[Apple Developer Program](https://developer.apple.com/programs/whats-included/) (99 USD per year, as of January
2027). The project has none; whether to get one is the owner's decision.

Until the Windows binaries are signed, verify a download against the checksums published with each release: every
release has a file `dispofold-<version>-windows-SHA256SUMS.txt` (and one each for Linux, Linux arm64, macOS, the
images and, since 0.58.0, the signed `.rpm` files and the apt lists). On Windows,
compare the output of `Get-FileHash -Algorithm SHA256 .\Dispofold-<version>-windows-setup.exe` with the line for
that file; on Linux and macOS, run `sha256sum -c --ignore-missing dispofold-<version>-windows-SHA256SUMS.txt` in
the download folder.

Once signing is live, the release workflow signs, before it computes the checksums: the Windows setup
`Dispofold-<version>-windows-setup.exe` and the program `Dispofold\dispofold.exe` inside the portable ZIP. The
program that the setup installs and its uninstaller are not signed separately, because SignPath does not sign
files inside an NSIS setup. The bundled Java runtime (`runtime\`) contains binaries of Eclipse Adoptium and
Microsoft, which their makers have signed already; they are not signed again.

The update packages of the desktop program (`dispofold-<version>-update.zip`) are signed separately with the
project's own Ed25519 key. The program checks that signature against the public key built into it before
installing an update.

The Linux `.rpm` files and the package sources (apt lists, rpm metadata) are signed with the project's OpenPGP
key of the package sources. Only two steps of the release job `package-repo` name that key, and that job runs no
build code: the build jobs hand their unsigned `.rpm` files over as artifacts and give the SHA-256 of their `.deb`
and `.rpm` files as job outputs; `package-repo` accepts exactly the expected files with exactly these checksums,
names, versions and architectures, signs the `.rpm` files and uploads them with their own checksum file
`dispofold-<version>-rpm-SHA256SUMS.txt`.

## Team

| Role | Member |
|---|---|
| Author (committer) | [mschabhuettl](https://github.com/mschabhuettl) |
| Reviewer | [mschabhuettl](https://github.com/mschabhuettl) |
| Approver | [mschabhuettl](https://github.com/mschabhuettl) |

Only the approver can start a release, by pushing a version tag `vMAJOR.MINOR.PATCH`. Every release is
approved by the owner individually.

## How binaries are built

- All release binaries are built by GitHub Actions on GitHub-hosted runners, from the tagged commit of this
  public repository, by the workflow [`.github/workflows/release.yml`](https://github.com/mschabhuettl/dispofold/blob/main/.github/workflows/release.yml).
  Nothing is built or uploaded from a developer machine.
- The release workflow first runs the complete CI (tests, packaging and self tests of the installed programs).
  Only when it passes are the binaries built and attached to a draft release, which is published after all
  parts succeeded.
- Each part of a release uploads a `*-SHA256SUMS.txt` file with the SHA-256 checksums of its files, so
  downloads can be checked with `sha256sum -c`.
- Third-party components bundled with the program are listed in
  [THIRD_PARTY.md](https://github.com/mschabhuettl/dispofold/blob/main/THIRD_PARTY.md). From 0.84.0 on, a release
  also carries CycloneDX parts lists (SBOM) of its Java libraries (as in the Linux x86_64 package) and of the npm
  packages of the interface, and a text file with their licences.

## Privacy

Dispofold transfers no data to other networked systems unless specifically requested by the user or the person
installing or operating it.

- The desktop program (the signed Windows binaries among them) keeps its data encrypted in its local data
  folder. It makes no network request before the user has agreed. On the first start without saved update
  settings (a new installation, or the first start after updating to a version with this question) it asks
  once: "Soll Dispofold automatisch nach neuen Versionen suchen?" ("Should Dispofold check for new versions
  automatically?", Yes or No). Only "Ja" sets the project's GitHub releases API as the update source and turns
  on the check at start; "Nein" leaves the source empty, and then the program never uses the network. An
  update source the user entered earlier is kept and not asked about. The choice can be changed at any time in
  Einstellungen → Updates; clearing the update source switches the check off again.
- The Windows setup checks whether Microsoft Edge WebView2 is installed (on Windows 10 and 11 it nearly always
  is). Only if it is missing does the setup run Microsoft's WebView2 bootstrapper, which it carries unchanged and
  signed by Microsoft (the build checks that signature against Microsoft's root certificates), and the
  bootstrapper downloads WebView2 from Microsoft and installs it; for that download the
  [Microsoft Privacy Statement](https://privacy.microsoft.com/privacystatement) applies. The portable ZIP does
  not do this.
- The server version (Docker) checks for a new release on start and once a day. This is an operator setting,
  not part of the signed Windows binaries: it is on by default and switched off with
  `DISPOFOLD_UPDATE_CHECK=false` in the Compose `.env` file ([docs/betrieb.md](betrieb.md#neue-version)).
  Apart from that check it makes no calls to the internet at runtime. Its data stays in its own PostgreSQL
  database.
- What a check sends: one anonymous HTTPS GET request to
  `https://api.github.com/repos/mschabhuettl/dispofold/releases/latest`, without credentials, cookies or any
  data of the user; it carries only the standard headers of the Java HTTP client. GitHub sees the IP address the
  request comes from; the
  [GitHub General Privacy Statement](https://docs.github.com/site-policy/privacy-policies/github-general-privacy-statement)
  applies. When the user installs an
  update in the desktop program, it also downloads the update package from the release. Nothing is uploaded,
  and updates are never installed without the user's action (the server never updates itself).
