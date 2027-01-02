# Fremdkomponenten und Lizenzen

Für Dispofold selbst gilt `LICENSE`. Die folgenden Fremdkomponenten behalten ihre eigenen Lizenzen. Diese Datei liegt
auch in den Images (`/app/THIRD_PARTY.md`, `/usr/share/nginx/html/THIRD_PARTY.md`) und in den Desktop-Paketen.

Lizenzen stehen hier ausgeschrieben (EPL 1.0, MPL 2.0). Die Tabelle der Rust-Crates und die je Release erzeugte Liste
übernehmen die Schreibweise der Pakete (`EPL-1.0` oder `EPL 1.0`); gemeint ist dieselbe Lizenz.

## Vereinbarkeit mit der AGPL-3.0

Dispofold steht unter `AGPL-3.0-only`. Die Lizenzen unten sind damit vereinbar (eine technische Einschätzung, keine
Rechtsberatung):

- Freizügige Lizenzen (MIT, MIT-0, Apache 2.0, BSD, EDL 1.0, UPL 1.0, ISC, Zlib, Unicode-3.0, Unlicense, CC0, 0BSD,
  PostgreSQL License, SIL OFL 1.1 für Schriften, CC BY 4.0 für Icons) dürfen in ein AGPL-Werk aufgenommen werden.
- MPL 2.0 (fünf Crates, H2 mit Wahl der MPL 2.0) erlaubt die Weitergabe unter der GPL-Familie (Abschnitt 3.3);
  keine dieser Komponenten trägt den Vermerk "Incompatible With Secondary Licenses".
- EPL 1.0 und 2.0 allein wären es nicht; jede dieser Bibliotheken steht aber wahlweise unter einer zweiten Lizenz, und
  Dispofold nutzt sie unter dieser: Vert.x unter Apache 2.0, H2 unter MPL 2.0, JTS unter EDL 1.0, die
  Jakarta-Schnittstellen und Eclipse Parsson unter GPL 2.0 mit Classpath Exception.
- GPL 2.0 mit Classpath Exception bei Java-Bibliotheken der Anwendung (SmallRye JDK Classfile API Backport, dazu die
  eben genannten von Jakarta und Parsson): Das ist die GPL nur in Version 2, ohne die Ausnahme also nicht vereinbar.
  Die Ausnahme erlaubt, die Bibliothek mit Programmen unter beliebiger Lizenz zu verbinden und das Ergebnis
  weiterzugeben.
- LGPL 2.1 (JBoss Transaction SPI): Die Lizenz erlaubt die Nutzung in Programmen unter anderen Lizenzen (Abschnitt 6)
  und den Wechsel zur GPL auch in neueren Versionen (Abschnitt 3); die GPL 3.0 lässt sich mit der AGPL 3.0 verbinden.
  Dasselbe gilt für zwei Klassen in `narayana-jta`[^narayana] und für die LGPL-Bibliotheken im AppImage.
- GPL 2.0 oder später (`libjbig0` im AppImage, von der TIFF-Bibliothek verwendet): "oder später" schließt die GPL 3.0
  ein. Copyright-Dateien weiterer Pakete im AppImage nennen die GPL für einzelne Dateien, neben der Lizenz der
  Bibliothek selbst.
- Eclipse Temurin (GPL 2.0 mit Classpath Exception) und die Alpine-Pakete der Basis-Images (darunter GPL 2.0 und GPL
  3.0) sind eigenständige Programme, die nur mitgeliefert werden (Zusammenstellung nach Abschnitt 5 der AGPL), nicht
  Teil von Dispofold.
- CPL 1.0 (LZMA-Entpacker von NSIS) ist mit der GPL-Familie nicht vereinbar, betrifft aber nur das Setup-Programm, das
  Dispofold als Daten enthält; die Ausnahme dieser Lizenz nimmt damit gelinkten Code ausdrücklich aus.
- Die C- und C++-Laufzeit von Microsoft (die Visual-C++-Laufzeit in `dispofold.exe` statisch gelinkt, in der
  Java-Laufzeit für Windows als DLLs) sind Systembibliotheken im Sinne der GPL-Familie.
- Der WebView2-Bootstrapper von Microsoft liegt unverändert im Windows-Setup, mit Microsofts Signatur (der Bau
  prüft sie). Das Setup führt ihn nur aus, wenn WebView2 fehlt; er lädt WebView2 von Microsoft und installiert es.

[^narayana]: Das POM und 417 Quelldateien von `narayana-jta` 7.3.4.Final stehen unter Apache 2.0, zwei Klassen zu
    Infinispan (`InfinispanStoreEnvironmentBean` und `InfinispanStoreEnvironmentBeanMBean`) nur unter LGPL 2.1.

## Im Repository enthalten

| Komponente | Version | Lizenz | Ort |
|---|---|---|---|
| IBM Plex Sans (fontsource-Build) | 5.3.0 | SIL Open Font License 1.1 | `frontend/public/fonts/` (Lizenztext: `frontend/public/fonts/OFL.txt`) |

## Beim Bauen bezogen (nicht im Repository)

| Komponente | Version | Lizenz | Verwendung |
|---|---|---|---|
| Bryntum Scheduler Community (`@bryntum/scheduler-community`, `@bryntum/core-community`, `@bryntum/grid-community`, `@bryntum/engine-community`) | 8.0.0 | MIT | Zeitachse je Bereich; ausgeliefert mit der Lizenz (`vendor/bryntum/LICENSE.txt`) und Bryntums Liste der darin verwendeten fremden Teile (`vendor/bryntum/licenses.md`) |
| Font Awesome Free (Teil von `@bryntum/core-community`) | 6.7.2 | Icons CC BY 4.0, Schrift SIL OFL 1.1, Code MIT | Icons der Zeitachse; der Lizenztext der Schrift liegt als `vendor/fontawesome/OFL.txt` bei |
| esbuild | 0.25.10 | MIT | Frontend-Build |
| axe-core | 4.14.1 | MPL 2.0 | nur die Prüfung der Barrierefreiheit in der Entwicklung, nicht ausgeliefert |
| marked | 18.1.2 | MIT | Frontend-Build: die eingebaute Anleitung aus `docs/anleitung/` und die Seite „Alle Änderungen“ (der Code selbst wird nicht ausgeliefert) |
| Zensical und seine Python-Pakete | siehe `tools/docs/requirements.txt` | MIT, BSD, Apache 2.0, MPL 2.0 | Dokumentations-Website (nur beim Bauen der Website, nicht ausgeliefert) |
| Playwright | 1.65.0 | Apache 2.0 | nur für Screenshots in der Entwicklung |
| Quarkus | 3.40.1.1 | Apache 2.0 | Backend |
| Timefold Solver Community Edition | 2.8.0 | Apache 2.0 | Solver |
| Apache POI | 5.4.1 | Apache 2.0 | Excel-Export |
| H2 Database | über Quarkus | MPL 2.0 oder EPL 1.0 | verschlüsselte Datenbank der Desktop-Version |
| Eclipse Temurin JDK 21 (über jlink, für Linux, Windows und macOS) | 21.0.13+9 | GPL 2.0 mit Classpath Exception | mitgelieferte Java-Laufzeit der Desktop-Version (`runtime/`); Lizenztexte im Ordner `legal/` der Laufzeit. Ausnahme Flatpak: dort entsteht die Laufzeit aus dem OpenJDK 21 der Erweiterung `org.freedesktop.Sdk.Extension.openjdk21`, unter derselben Lizenz |
| Tauri und die Rust-Crates des Programmfensters | siehe unten | siehe unten | Programmfenster der Desktop-Version (`desktop-shell/`) |
| NSIS (Laufzeit des Windows-Setups mit den Plugins System, nsDialogs und StartMenu) | 3 | zlib-Lizenz; LZMA-Entpacker CPL 1.0 mit Ausnahme für das Linken | Windows-Setup |
| nsis_tauri_utils | über Tauri | MIT oder Apache 2.0 | Windows-Setup |
| Microsoft Edge WebView2 (Bootstrapper `MicrosoftEdgeWebview2Setup.exe`) | beim Bau von `go.microsoft.com` geladen | Lizenzbedingungen von Microsoft | im Windows-Setup, von Microsoft signiert; `scripts/desktop/package.sh` prüft die Signatur gegen Microsofts Stammzertifikate. Nur wenn WebView2 fehlt, führt das Setup ihn aus; er lädt WebView2 von Microsoft und installiert es |
| Microsoft Visual C++ Runtime und Universal C Runtime (`vcruntime140.dll`, `vcruntime140_1.dll`, `msvcp140.dll`, `ucrtbase.dll`, `api-ms-win-*.dll`) | mit Temurin 21.0.13+9 | weitergebbare Systembibliotheken nach den Lizenzbedingungen von Microsoft | Teil der Java-Laufzeit für Windows (`runtime\bin`), von Microsoft signiert |
| Microsoft Visual-C++-Laufzeit (statisch) und Windows SDK (über `cargo-xwin`) | CRT 14.44.17.14, SDK 10.0.26100 | Lizenzbedingungen von Microsoft | Visual-C++-Laufzeit statisch in `dispofold.exe` gelinkt (`static_vcruntime`); die Universal C Runtime nimmt es aus Windows; das SDK liefert beim Bauen nur Importbibliotheken |
| Flyway | über Quarkus | Apache 2.0 | Datenbankmigrationen |
| Brotli4j mit der nativen Brotli-Bibliothek (im JAR `native-<System>`) | 1.23.0 | Apache 2.0, Brotli selbst MIT | über Quarkus; je System eine eigene native Bibliothek (Linux x86_64, Linux aarch64, macOS aarch64); unter Windows, im Update-Paket und im Backend-Image (auch arm64) liegt die für Linux x86_64 bei; wo sie nicht zum System passt, wird sie nicht geladen |
| PostgreSQL JDBC-Treiber | über Quarkus | BSD-2-Clause | Datenbankzugriff |
| PostgreSQL (Docker-Image `postgres:17-alpine`) | 17 | PostgreSQL License | Datenbank |
| nginx (Docker-Image `nginxinc/nginx-unprivileged:1.30-alpine`) | 1.30 | BSD-2-Clause | Auslieferung der Oberfläche, Weiterleitung an das Backend |
| Alpine Linux (Basis aller Images) | siehe Images | verschiedene freie Lizenzen der Pakete | Betriebssystem in den Images |
| Eclipse Temurin (Docker-Images) | 21 | GPL 2.0 mit Classpath Exception | Java-Laufzeit |
| Apache httpd (Docker-Image `httpd:2.4-alpine`, nur `htpasswd`) | 2.4 | Apache 2.0 | nur `scripts/make-env.sh` für Test-Stacks, nicht ausgeliefert |
| pytest, ruff | siehe `tools/demodata/requirements-dev.txt` | MIT | nur Tests und Lint des Demodaten-Generators |
| GTK 3, WebKitGTK 4.1, GLib, libsoup 3 und ihre Abhängigkeiten (Pakete von Ubuntu 22.04) | Ubuntu 22.04 | überwiegend LGPL 2.1 oder später, dazu BSD, MIT und weitere freie Lizenzen der Pakete | im AppImage (`usr/lib`), von linuxdeploy mitgenommen; die Copyright-Datei jedes Pakets, dessen Bibliotheken es mitbringt, liegt im AppImage unter `usr/share/doc/<Paket>/copyright`, die Pakete mit ihren Versionen in `usr/share/doc/PACKAGES.txt` (der Bau scheitert, wenn eine fehlt) |
| AppImage type2-runtime (statisch gelinkt mit libfuse 3, squashfuse, zstd, zlib und musl) | 20251108 | MIT; libfuse LGPL 2.1, squashfuse BSD-2-Clause, zstd BSD-3-Clause, zlib zlib-Lizenz, musl MIT | Laufzeit am Anfang jeder AppImage-Datei; Quelltext mit Bauanleitung der statischen Bibliotheken: <https://github.com/AppImage/type2-runtime/tree/20251108> |
| AppRun (aus `tauri-apps/binary-releases`, Release `apprun-old`) | apprun-old | MIT | Startprogramm im AppImage |

Bei Bryntum gilt: Ausgeliefert wird nur die Community-Stufe. Die Pakete `-trial` und `-thin-trial` sind
kommerzielle Testversionen und dürfen nicht verwendet werden, ebenso die Stufen Business und Enterprise ohne Lizenz.

## Java-Bibliotheken der Anwendung

Neben den oben genannten liefert die Anwendung (Images, Desktop-Pakete, Update-Paket) rund 200 Java-Bibliotheken
aus, die Quarkus, Timefold und Apache POI mitbringen. Die vollständige Liste mit Versionen und Lizenzen wird je
Release erzeugt (`scripts/release/sbom.sh`), siehe `Dispofold-<version>-third-party-licenses.txt` beim Release. Alle
stehen unter Apache 2.0 außer den folgenden und den oben genannten (H2, PostgreSQL JDBC-Treiber):

| Bibliothek | Version | Lizenz |
|---|---|---|
| Vert.x Core, Web, Web Client, Web Common, Auth Common, Bridge Common, URI Template | 4.5.35 | EPL 1.0 bzw. 2.0 oder Apache 2.0 |
| Jakarta Annotations, Interceptors, Resource, Transaction, RESTful WS, Expression Language, JSON Processing; Eclipse Parsson | verschieden | EPL 2.0 oder GPL 2.0 mit Classpath Exception |
| SmallRye JDK Classfile API Backport | 26 | GPL 2.0 mit Classpath Exception |
| Jakarta Activation, Jakarta XML Binding, Eclipse Angus Activation, JAXB Core, JAXB Runtime, TXW2, istack commons runtime | verschieden | EDL 1.0 (BSD-3-Clause) |
| JTS Topology Suite (`jts-core`, über Apache POI) | 1.19.0 | EDL 1.0 oder EPL 2.0 |
| curvesapi (über Apache POI) | 1.08 | BSD-3-Clause |
| CRaC API (`org.crac`) | 1.5.0 | BSD-2-Clause |
| HdrHistogram | 2.2.2 | BSD-2-Clause oder CC0 |
| GraalVM SDK (`nativeimage`, `word`) | 25.0.4.1 | UPL 1.0 (Universal Permissive License) |
| Reactive Streams | 1.0.4 | MIT-0 |
| SLF4J API | 2.0.18 | MIT |
| JBoss Transaction SPI | 8.0.0.Final | LGPL 2.1 oder später (das POM nennt "Public Domain"; maßgeblich sind die Köpfe der Quelldateien, eine davon, `ImportedTransaction`, nennt nur die Version 2.1) |

## Quellcode

Quelltexte der Bestandteile unter MPL, LGPL und GPL mit Classpath Exception, die Dispofold unverändert verwendet:

- H2 Database: <https://github.com/h2database/h2database>
- SmallRye JDK Classfile API Backport: <https://github.com/smallrye/jdk-classfile-backport>
- JBoss Transaction SPI: <https://repo.maven.apache.org/maven2/org/jboss/jboss-transaction-spi/8.0.0.Final/>
  (`-sources.jar`)
- Eclipse Temurin 21.0.13+9: <https://github.com/adoptium/temurin21-binaries/releases/tag/jdk-21.0.13%2B9>
  (`OpenJDK21U-jdk-sources_21.0.13_9.tar.gz`)
- Crates unter MPL 2.0: `cssparser` und `cssparser-macros` <https://github.com/servo/rust-cssparser>, `selectors`
  <https://github.com/servo/stylo>, `dtoa-short` <https://github.com/upsuper/dtoa-short>, `option-ext`
  <https://github.com/soc/option-ext>
- Jakarta-Schnittstellen und Eclipse Parsson: Die Adresse des Repositorys steht im POM der jeweiligen Bibliothek.

## Weitergabe als Images

Die Release-Archive und Registries enthalten fertige Images. Damit werden neben dem eigenen Code auch die
Basis-Images weitergegeben: Eclipse Temurin JRE (Backend), nginx (Frontend) und PostgreSQL
(Datenbank, nur im Archiv), jeweils mit Paketen von Alpine Linux. Darunter sind Pakete unter GPL 2.0 (z. B. BusyBox
und apk-tools) und unter GPL 3.0 oder später (z. B. GnuPG und coreutils im Backend, bash in der Datenbank).

Die Lizenztexte dieser Pakete liegen nicht in den Images. Welches Paket unter welcher Lizenz steht, sagt in jedem
Image die Paketdatenbank `/lib/apk/db/installed` (Felder `P` Paket, `V` Version, `L` Lizenz, `c` Commit der
Bauanleitung); die Bauanleitungen mit den Adressen der Quelltexte und den Patches stehen in
<https://gitlab.alpinelinux.org/alpine/aports>. Lizenztexte liegen nur für die Java-Laufzeit
(`/opt/java/openjdk/legal` im Backend) und für nginx mit seinen Modulen (`/usr/share/licenses/nginx*/COPYRIGHT` im
Frontend, diese Pakete kommen von nginx.org) bei.

## Rust-Crates des Programmfensters

Alle Crates aus `desktop-shell/Cargo.lock` für Linux, Windows und macOS, einschließlich der Build-Abhängigkeiten.
Lizenzen nach den Angaben der Crates; bei "A OR B" gilt eine der Lizenzen nach Wahl.

| Crate | Version | Lizenz |
|---|---|---|
| adler2 | 2.0.1 | 0BSD OR MIT OR Apache-2.0 |
| aho-corasick | 1.1.5 | Unlicense OR MIT |
| alloc-no-stdlib | 3.0.0 | BSD-3-Clause |
| alloc-stdlib | 0.3.0 | BSD-3-Clause |
| anyhow | 1.0.104 | MIT OR Apache-2.0 |
| async-broadcast | 0.7.2 | MIT OR Apache-2.0 |
| async-channel | 2.5.0 | Apache-2.0 OR MIT |
| async-executor | 1.14.1 | Apache-2.0 OR MIT |
| async-io | 2.6.0 | Apache-2.0 OR MIT |
| async-lock | 3.5.0 | Apache-2.0 OR MIT |
| async-process | 2.5.0 | Apache-2.0 OR MIT |
| async-recursion | 1.2.0 | MIT OR Apache-2.0 |
| async-signal | 0.2.14 | Apache-2.0 OR MIT |
| async-task | 4.7.1 | Apache-2.0 OR MIT |
| async-trait | 0.1.92 | MIT OR Apache-2.0 |
| atk | 0.18.2 | MIT |
| atk-sys | 0.18.2 | MIT |
| atomic-waker | 1.1.2 | Apache-2.0 OR MIT |
| autocfg | 1.5.1 | Apache-2.0 OR MIT |
| base64 | 0.21.7 | MIT OR Apache-2.0 |
| base64 | 0.22.1 | MIT OR Apache-2.0 |
| base64 | 0.23.1 | MIT OR Apache-2.0 |
| bit-set | 0.8.0 | Apache-2.0 OR MIT |
| bit-vec | 0.8.0 | Apache-2.0 OR MIT |
| bitflags | 1.3.2 | MIT/Apache-2.0 |
| bitflags | 2.13.2 | MIT OR Apache-2.0 |
| block-buffer | 0.10.4 | MIT OR Apache-2.0 |
| block2 | 0.6.2 | MIT |
| blocking | 1.7.0 | Apache-2.0 OR MIT |
| brotli | 9.1.1 | BSD-3-Clause AND MIT |
| brotli-decompressor | 6.3.1 | BSD-3-Clause/MIT |
| bs58 | 0.5.1 | MIT/Apache-2.0 |
| byteorder | 1.5.0 | Unlicense OR MIT |
| bytes | 1.12.1 | MIT |
| cairo-rs | 0.18.5 | MIT |
| cairo-sys-rs | 0.18.2 | MIT |
| camino | 1.2.6 | MIT OR Apache-2.0 |
| cargo-platform | 0.1.9 | MIT OR Apache-2.0 |
| cargo_metadata | 0.19.2 | MIT |
| cargo_toml | 1.0.1 | Apache-2.0 OR MIT |
| cc | 1.11.1 | MIT OR Apache-2.0 |
| cfb | 0.14.0 | MIT |
| cfg-expr | 0.15.8 | MIT OR Apache-2.0 |
| cfg-if | 1.0.5 | MIT OR Apache-2.0 |
| chrono | 0.4.45 | MIT OR Apache-2.0 |
| concurrent-queue | 2.5.0 | Apache-2.0 OR MIT |
| cookie | 0.18.2 | MIT OR Apache-2.0 |
| core-foundation | 0.10.1 | MIT OR Apache-2.0 |
| core-foundation-sys | 0.8.7 | MIT OR Apache-2.0 |
| core-graphics | 0.25.0 | MIT OR Apache-2.0 |
| core-graphics-types | 0.2.0 | MIT OR Apache-2.0 |
| cpufeatures | 0.2.17 | MIT OR Apache-2.0 |
| crc32fast | 1.5.5 | MIT OR Apache-2.0 |
| crossbeam-channel | 0.5.17 | MIT OR Apache-2.0 |
| crossbeam-utils | 0.8.23 | MIT OR Apache-2.0 |
| crypto-common | 0.1.7 | MIT OR Apache-2.0 |
| cssparser | 0.37.0 | MPL-2.0 |
| cssparser-macros | 0.7.1 | MPL-2.0 |
| ctor | 1.0.13 | Apache-2.0 OR MIT |
| darling | 0.24.1 | MIT |
| darling_core | 0.24.1 | MIT |
| darling_macro | 0.24.1 | MIT |
| dbus | 0.9.12 | Apache-2.0/MIT |
| deranged | 0.5.9 | MIT OR Apache-2.0 |
| derive_more | 2.1.1 | MIT |
| derive_more-impl | 2.1.1 | MIT |
| digest | 0.10.7 | MIT OR Apache-2.0 |
| dirs | 6.0.0 | MIT OR Apache-2.0 |
| dirs | 7.0.0 | MIT OR Apache-2.0 |
| dirs-sys | 0.5.0 | MIT OR Apache-2.0 |
| dispatch2 | 0.3.1 | Zlib OR Apache-2.0 OR MIT |
| displaydoc | 0.2.7 | MIT OR Apache-2.0 |
| dlopen2 | 0.8.2 | MIT |
| dlopen2_derive | 0.4.3 | MIT |
| dom_query | 0.28.0 | MIT |
| dpi | 0.1.2 | Apache-2.0 AND MIT |
| dtoa | 1.0.11 | MIT OR Apache-2.0 |
| dtoa-short | 0.3.5 | MPL-2.0 |
| dunce | 1.0.5 | CC0-1.0 OR MIT-0 OR Apache-2.0 |
| dyn-clone | 1.0.20 | MIT OR Apache-2.0 |
| embed-resource | 3.0.12 | MIT |
| embed_plist | 1.2.2 | MIT OR Apache-2.0 |
| endi | 1.1.1 | MIT |
| enumflags2 | 0.7.12 | MIT OR Apache-2.0 |
| enumflags2_derive | 0.7.12 | MIT OR Apache-2.0 |
| equivalent | 1.0.3 | Apache-2.0 OR MIT |
| erased-serde | 0.4.11 | MIT OR Apache-2.0 |
| errno | 0.3.15 | MIT OR Apache-2.0 |
| event-listener | 5.4.2 | Apache-2.0 OR MIT |
| event-listener-strategy | 0.5.4 | Apache-2.0 OR MIT |
| fastrand | 2.5.0 | Apache-2.0 OR MIT |
| fdeflate | 0.3.7 | MIT OR Apache-2.0 |
| field-offset | 0.3.6 | MIT OR Apache-2.0 |
| find-msvc-tools | 0.1.15 | MIT OR Apache-2.0 |
| flate2 | 1.1.11 | MIT OR Apache-2.0 |
| fnv | 1.0.7 | Apache-2.0 / MIT |
| foldhash | 0.2.0 | Zlib |
| foreign-types | 0.5.0 | MIT/Apache-2.0 |
| foreign-types-macros | 0.2.4 | MIT/Apache-2.0 |
| foreign-types-shared | 0.3.1 | MIT/Apache-2.0 |
| form_urlencoded | 1.2.2 | MIT OR Apache-2.0 |
| futures-channel | 0.3.34 | MIT OR Apache-2.0 |
| futures-core | 0.3.34 | MIT OR Apache-2.0 |
| futures-executor | 0.3.34 | MIT OR Apache-2.0 |
| futures-io | 0.3.34 | MIT OR Apache-2.0 |
| futures-lite | 2.6.1 | Apache-2.0 OR MIT |
| futures-macro | 0.3.34 | MIT OR Apache-2.0 |
| futures-sink | 0.3.34 | MIT OR Apache-2.0 |
| futures-task | 0.3.34 | MIT OR Apache-2.0 |
| futures-util | 0.3.34 | MIT OR Apache-2.0 |
| gdk | 0.18.2 | MIT |
| gdk-pixbuf | 0.18.5 | MIT |
| gdk-pixbuf-sys | 0.18.0 | MIT |
| gdk-sys | 0.18.2 | MIT |
| gdkwayland-sys | 0.18.2 | MIT |
| gdkx11 | 0.18.2 | MIT |
| gdkx11-sys | 0.18.2 | MIT |
| generic-array | 0.14.7 | MIT |
| getrandom | 0.3.4 | MIT OR Apache-2.0 |
| getrandom | 0.4.3 | MIT OR Apache-2.0 |
| gio | 0.18.4 | MIT |
| gio-sys | 0.18.1 | MIT |
| glib | 0.18.5 | MIT |
| glib-macros | 0.18.5 | MIT |
| glib-sys | 0.18.1 | MIT |
| glob | 0.3.4 | MIT OR Apache-2.0 |
| gobject-sys | 0.18.0 | MIT |
| gtk | 0.18.2 | MIT |
| gtk-sys | 0.18.2 | MIT |
| gtk3-macros | 0.18.2 | MIT |
| hashbrown | 0.12.3 | MIT OR Apache-2.0 |
| hashbrown | 0.17.1 | MIT OR Apache-2.0 |
| heck | 0.4.1 | MIT OR Apache-2.0 |
| heck | 0.5.0 | MIT OR Apache-2.0 |
| hex | 0.4.3 | MIT OR Apache-2.0 |
| hmac | 0.12.1 | MIT OR Apache-2.0 |
| html5ever | 0.39.0 | MIT OR Apache-2.0 |
| http | 1.5.0 | MIT OR Apache-2.0 |
| http-body | 1.1.0 | MIT |
| http-body-util | 0.1.5 | MIT |
| httparse | 1.10.1 | MIT OR Apache-2.0 |
| httpdate | 1.0.3 | MIT OR Apache-2.0 |
| hyper | 1.12.0 | MIT |
| hyper-util | 0.1.21 | MIT |
| iana-time-zone | 0.1.65 | MIT OR Apache-2.0 |
| ico | 0.6.0 | MIT |
| icu_collections | 2.4.0 | Unicode-3.0 |
| icu_locale_core | 2.4.0 | Unicode-3.0 |
| icu_normalizer | 2.4.0 | Unicode-3.0 |
| icu_normalizer_data | 2.4.0 | Unicode-3.0 |
| icu_properties | 2.4.0 | Unicode-3.0 |
| icu_properties_data | 2.4.0 | Unicode-3.0 |
| icu_provider | 2.4.0 | Unicode-3.0 |
| ident_case | 1.0.1 | MIT/Apache-2.0 |
| idna | 1.1.0 | MIT OR Apache-2.0 |
| idna_adapter | 1.2.2 | Apache-2.0 OR MIT |
| indexmap | 1.9.3 | Apache-2.0 OR MIT |
| indexmap | 2.14.2 | Apache-2.0 OR MIT |
| infer | 0.22.0 | MIT |
| ipnet | 2.12.2 | MIT OR Apache-2.0 |
| itoa | 1.0.19 | MIT OR Apache-2.0 |
| javascriptcore-rs | 1.1.2 | MIT |
| javascriptcore-rs-sys | 1.1.1 | MIT |
| jiff | 0.2.43 | Unlicense OR MIT |
| jiff-core | 0.1.5 | Unlicense OR MIT |
| jiff-tzdb | 0.1.9 | Unlicense OR MIT |
| jiff-tzdb-platform | 0.1.3 | Unlicense OR MIT |
| json-patch | 4.2.0 | MIT/Apache-2.0 |
| jsonptr | 0.7.1 | MIT OR Apache-2.0 |
| keyboard-types | 0.8.3 | MIT OR Apache-2.0 |
| libappindicator | 0.9.0 | Apache-2.0 OR MIT |
| libappindicator-sys | 0.9.0 | Apache-2.0 OR MIT |
| libc | 0.2.191 | MIT OR Apache-2.0 |
| libdbus-sys | 0.2.7 | Apache-2.0/MIT |
| libloading | 0.7.4 | ISC |
| linux-raw-sys | 0.12.1 | Apache-2.0 WITH LLVM-exception OR Apache-2.0 OR MIT |
| litemap | 0.8.3 | Unicode-3.0 |
| lock_api | 0.4.14 | MIT OR Apache-2.0 |
| log | 0.4.35 | MIT OR Apache-2.0 |
| markup5ever | 0.39.0 | MIT OR Apache-2.0 |
| memchr | 2.8.3 | Unlicense OR MIT |
| memoffset | 0.9.1 | MIT |
| mime | 0.3.18 | MIT OR Apache-2.0 |
| miniz_oxide | 0.8.9 | MIT OR Zlib OR Apache-2.0 |
| miniz_oxide | 0.9.1 | MIT OR Zlib OR Apache-2.0 |
| mio | 1.2.4 | MIT |
| muda | 0.20.0 | Apache-2.0 OR MIT |
| new_debug_unreachable | 1.0.6 | MIT |
| num-conv | 0.2.2 | MIT OR Apache-2.0 |
| num-traits | 0.2.19 | MIT OR Apache-2.0 |
| objc2 | 0.6.5 | MIT |
| objc2-app-kit | 0.3.2 | Zlib OR Apache-2.0 OR MIT |
| objc2-core-foundation | 0.3.2 | Zlib OR Apache-2.0 OR MIT |
| objc2-core-graphics | 0.3.2 | Zlib OR Apache-2.0 OR MIT |
| objc2-encode | 4.1.0 | MIT |
| objc2-exception-helper | 0.1.1 | Zlib OR Apache-2.0 OR MIT |
| objc2-foundation | 0.3.2 | MIT |
| objc2-io-surface | 0.3.2 | Zlib OR Apache-2.0 OR MIT |
| objc2-quartz-core | 0.3.2 | Zlib OR Apache-2.0 OR MIT |
| objc2-web-kit | 0.3.2 | Zlib OR Apache-2.0 OR MIT |
| once_cell | 1.21.4 | MIT OR Apache-2.0 |
| option-ext | 0.2.0 | MPL-2.0 |
| ordered-stream | 0.2.0 | MIT OR Apache-2.0 |
| pango | 0.18.3 | MIT |
| pango-sys | 0.18.0 | MIT |
| parking | 2.2.1 | Apache-2.0 OR MIT |
| parking_lot | 0.12.5 | MIT OR Apache-2.0 |
| parking_lot_core | 0.9.12 | MIT OR Apache-2.0 |
| percent-encoding | 2.3.2 | MIT OR Apache-2.0 |
| phf | 0.13.1 | MIT |
| phf_codegen | 0.13.1 | MIT |
| phf_generator | 0.13.1 | MIT |
| phf_macros | 0.13.1 | MIT |
| phf_shared | 0.13.1 | MIT |
| pin-project-lite | 0.2.17 | Apache-2.0 OR MIT |
| piper | 0.2.5 | MIT OR Apache-2.0 |
| pkg-config | 0.3.34 | MIT OR Apache-2.0 |
| plist | 1.10.3 | MIT |
| png | 0.18.1 | MIT OR Apache-2.0 |
| polling | 3.11.0 | Apache-2.0 OR MIT |
| potential_utf | 0.1.6 | Unicode-3.0 |
| powerfmt | 0.2.1 | MIT OR Apache-2.0 |
| precomputed-hash | 0.1.1 | MIT |
| proc-macro-crate | 1.3.1 | MIT OR Apache-2.0 |
| proc-macro-crate | 2.0.2 | MIT OR Apache-2.0 |
| proc-macro-crate | 3.5.0 | MIT OR Apache-2.0 |
| proc-macro-error | 1.0.4 | MIT OR Apache-2.0 |
| proc-macro-error-attr | 1.0.4 | MIT OR Apache-2.0 |
| proc-macro2 | 1.0.107 | MIT OR Apache-2.0 |
| quick-xml | 0.42.0 | MIT |
| quote | 1.0.47 | MIT OR Apache-2.0 |
| raw-window-handle | 0.6.2 | MIT OR Apache-2.0 OR Zlib |
| ref-cast | 1.0.27 | MIT OR Apache-2.0 |
| ref-cast-impl | 1.0.27 | MIT OR Apache-2.0 |
| regex | 1.13.1 | MIT OR Apache-2.0 |
| regex-automata | 0.4.18 | MIT OR Apache-2.0 |
| regex-syntax | 0.8.11 | MIT OR Apache-2.0 |
| reqwest | 0.13.5 | MIT OR Apache-2.0 |
| rfd | 0.17.2 | MIT |
| rustc-hash | 2.1.3 | Apache-2.0 OR MIT |
| rustc_version | 0.4.1 | MIT OR Apache-2.0 |
| rustix | 1.1.6 | Apache-2.0 WITH LLVM-exception OR Apache-2.0 OR MIT |
| same-file | 1.0.6 | Unlicense/MIT |
| schemars | 0.8.22 | MIT |
| schemars | 0.9.0 | MIT |
| schemars | 1.2.3 | MIT |
| schemars_derive | 0.8.22 | MIT |
| scopeguard | 1.2.0 | MIT OR Apache-2.0 |
| selectors | 0.38.0 | MPL-2.0 |
| semver | 1.0.28 | MIT OR Apache-2.0 |
| serde | 1.0.229 | MIT OR Apache-2.0 |
| serde-untagged | 0.1.9 | MIT OR Apache-2.0 |
| serde_core | 1.0.229 | MIT OR Apache-2.0 |
| serde_derive | 1.0.229 | MIT OR Apache-2.0 |
| serde_derive_internals | 0.29.1 | MIT OR Apache-2.0 |
| serde_json | 1.0.154 | MIT OR Apache-2.0 |
| serde_repr | 0.1.21 | MIT OR Apache-2.0 |
| serde_spanned | 0.6.9 | MIT OR Apache-2.0 |
| serde_spanned | 1.1.3 | MIT OR Apache-2.0 |
| serde_with | 3.24.0 | MIT OR Apache-2.0 |
| serde_with_macros | 3.24.0 | MIT OR Apache-2.0 |
| serialize-to-javascript | 0.1.2 | MIT OR Apache-2.0 |
| serialize-to-javascript-impl | 0.1.2 | MIT OR Apache-2.0 |
| servo_arc | 0.4.3 | MIT OR Apache-2.0 |
| sha2 | 0.10.9 | MIT OR Apache-2.0 |
| shlex | 2.0.1 | MIT OR Apache-2.0 |
| signal-hook-registry | 1.4.8 | MIT OR Apache-2.0 |
| simd-adler32 | 0.3.10 | MIT |
| siphasher | 1.0.4 | MIT OR Apache-2.0 |
| slab | 0.4.12 | MIT |
| smallvec | 1.16.5 | MIT OR Apache-2.0 |
| socket2 | 0.6.5 | MIT OR Apache-2.0 |
| softbuffer | 0.4.8 | MIT OR Apache-2.0 |
| soup3 | 0.5.0 | MIT |
| soup3-sys | 0.5.0 | MIT |
| stable_deref_trait | 1.2.1 | MIT OR Apache-2.0 |
| static_vcruntime | 3.0.0 | MIT OR Apache-2.0 OR Zlib |
| string_cache | 0.9.0 | MIT OR Apache-2.0 |
| string_cache_codegen | 0.6.1 | MIT OR Apache-2.0 |
| strsim | 0.11.1 | MIT |
| subtle | 2.6.1 | BSD-3-Clause |
| swift-rs | 1.0.9 | MIT OR Apache-2.0 |
| syn | 1.0.109 | MIT OR Apache-2.0 |
| syn | 2.0.119 | MIT OR Apache-2.0 |
| syn | 3.0.10 | MIT OR Apache-2.0 |
| sync_wrapper | 1.0.2 | Apache-2.0 |
| synstructure | 0.14.0 | MIT |
| system-deps | 6.2.2 | MIT OR Apache-2.0 |
| tao | 0.37.2 | Apache-2.0 |
| target-lexicon | 0.12.16 | Apache-2.0 WITH LLVM-exception |
| tauri | 2.12.5 | Apache-2.0 OR MIT |
| tauri-build | 2.7.4 | Apache-2.0 OR MIT |
| tauri-codegen | 2.7.4 | Apache-2.0 OR MIT |
| tauri-macros | 2.7.4 | Apache-2.0 OR MIT |
| tauri-plugin | 2.7.2 | Apache-2.0 OR MIT |
| tauri-plugin-dialog | 2.8.4 | Apache-2.0 OR MIT |
| tauri-plugin-fs | 2.7.1 | Apache-2.0 OR MIT |
| tauri-plugin-single-instance | 2.5.5 | Apache-2.0 OR MIT |
| tauri-runtime | 2.12.2 | Apache-2.0 OR MIT |
| tauri-runtime-wry | 2.12.3 | Apache-2.0 OR MIT |
| tauri-utils | 2.10.2 | Apache-2.0 OR MIT |
| tauri-winres | 0.3.7 | MIT |
| tendril | 0.5.1 | MIT OR Apache-2.0 |
| thiserror | 1.0.69 | MIT OR Apache-2.0 |
| thiserror | 2.0.21 | MIT OR Apache-2.0 |
| thiserror-impl | 1.0.69 | MIT OR Apache-2.0 |
| thiserror-impl | 2.0.21 | MIT OR Apache-2.0 |
| time | 0.3.55 | MIT OR Apache-2.0 |
| time-core | 0.1.9 | MIT OR Apache-2.0 |
| time-macros | 0.2.32 | MIT OR Apache-2.0 |
| tinystr | 0.8.5 | Unicode-3.0 |
| tinyvec | 1.13.3 | Zlib OR Apache-2.0 OR MIT |
| tokio | 1.54.1 | MIT |
| tokio-util | 0.7.20 | MIT |
| toml | 0.8.2 | MIT OR Apache-2.0 |
| toml | 1.2.1+spec-1.1.0 | MIT OR Apache-2.0 |
| toml_datetime | 0.6.3 | MIT OR Apache-2.0 |
| toml_datetime | 1.1.3+spec-1.1.0 | MIT OR Apache-2.0 |
| toml_edit | 0.19.15 | MIT OR Apache-2.0 |
| toml_edit | 0.20.2 | MIT OR Apache-2.0 |
| toml_edit | 0.25.19+spec-1.1.0 | MIT OR Apache-2.0 |
| toml_parser | 1.1.5+spec-1.1.0 | MIT OR Apache-2.0 |
| toml_writer | 1.2.0+spec-1.1.0 | MIT OR Apache-2.0 |
| tower | 0.5.3 | MIT |
| tower-http | 0.6.11 | MIT |
| tower-layer | 0.3.3 | MIT |
| tower-service | 0.3.3 | MIT |
| tracing | 0.1.44 | MIT |
| tracing-attributes | 0.1.31 | MIT |
| tracing-core | 0.1.36 | MIT |
| tray-icon | 0.25.1 | MIT OR Apache-2.0 |
| try-lock | 0.2.5 | MIT |
| typeid | 1.0.3 | MIT OR Apache-2.0 |
| typenum | 1.20.1 | MIT OR Apache-2.0 |
| unicode-ident | 1.0.27 | (MIT OR Apache-2.0) AND Unicode-3.0 |
| unicode-segmentation | 1.13.3 | MIT OR Apache-2.0 |
| url | 2.5.8 | MIT OR Apache-2.0 |
| urlpattern | 0.6.0 | MIT |
| utf8_iter | 1.1.0 | Apache-2.0 OR MIT |
| utf_types | 1.0.0 | Apache-2.0 OR MIT |
| uuid | 1.29.2 | Apache-2.0 OR MIT |
| version-compare | 0.2.1 | MIT |
| version_check | 0.9.5 | MIT/Apache-2.0 |
| vswhom | 0.1.0 | MIT |
| vswhom-sys | 0.1.3 | MIT |
| walkdir | 2.5.0 | Unlicense/MIT |
| want | 0.3.2 | MIT |
| web-time | 1.1.0 | MIT OR Apache-2.0 |
| web_atoms | 0.2.6 | MIT OR Apache-2.0 |
| webkit2gtk | 2.0.2 | MIT |
| webkit2gtk-sys | 2.0.2 | MIT |
| webview2-com | 0.39.1 | MIT |
| webview2-com-macros | 0.8.1 | MIT |
| webview2-com-sys | 0.39.1 | MIT |
| winapi-util | 0.1.11 | Unlicense OR MIT |
| window-vibrancy | 0.8.1 | Apache-2.0 OR MIT |
| windows | 0.62.2 | MIT OR Apache-2.0 |
| windows-collections | 0.3.2 | MIT OR Apache-2.0 |
| windows-core | 0.62.2 | MIT OR Apache-2.0 |
| windows-future | 0.3.2 | MIT OR Apache-2.0 |
| windows-implement | 0.60.2 | MIT OR Apache-2.0 |
| windows-interface | 0.59.3 | MIT OR Apache-2.0 |
| windows-link | 0.2.1 | MIT OR Apache-2.0 |
| windows-numerics | 0.3.1 | MIT OR Apache-2.0 |
| windows-result | 0.4.1 | MIT OR Apache-2.0 |
| windows-strings | 0.5.1 | MIT OR Apache-2.0 |
| windows-sys | 0.61.2 | MIT OR Apache-2.0 |
| windows-threading | 0.2.1 | MIT OR Apache-2.0 |
| windows-version | 0.1.7 | MIT OR Apache-2.0 |
| winnow | 0.5.40 | MIT |
| winnow | 1.0.5 | MIT |
| winreg | 0.56.0 | MIT |
| writeable | 0.6.4 | Unicode-3.0 |
| wry | 0.57.2 | Apache-2.0 OR MIT |
| x11 | 2.21.0 | MIT |
| x11-dl | 2.21.0 | MIT |
| yoke | 0.8.4 | Unicode-3.0 |
| yoke-derive | 0.8.4 | Unicode-3.0 |
| zbus | 5.19.0 | MIT |
| zbus_macros | 5.19.0 | MIT |
| zbus_names | 4.3.5 | MIT |
| zcheapstr | 1.2.0 | MIT |
| zerofrom | 0.1.8 | Unicode-3.0 |
| zerofrom-derive | 0.1.8 | Unicode-3.0 |
| zerotrie | 0.2.5 | Unicode-3.0 |
| zerovec | 0.11.9 | Unicode-3.0 |
| zerovec-derive | 0.11.7 | Unicode-3.0 |
| zlib-rs | 0.6.8 | Zlib |
| zmij | 1.0.23 | MIT |
| zvariant | 5.15.1 | MIT |
| zvariant_derive | 5.15.1 | MIT |
| zvariant_utils | 4.2.0 | MIT |
