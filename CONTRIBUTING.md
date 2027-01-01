# Contributing to Dispofold

Thanks for your interest. Dispofold is a duty roster planner for dispatch centres; the program and its guide are in
German, the code, commit messages and developer notes in English. What is planned next is in the
[roadmap](docs/roadmap.md).

## Reporting a bug or a wish

Use the [issues](https://github.com/mschabhuettl/dispofold/issues) on GitHub, German or English. Search first; if
the topic is already there, add to it. **New issue** offers two forms, **Fehler melden / Report a bug** and
**Wunsch / Wish**, which ask for what is needed.

**No real data.** Never attach rosters, names, shift codes, exports, backups or database files from a real
organisation, not even in screenshots. Reproduce the problem with the demo data (the
[quick start](docs/anleitung/schnellstart.md) shows how to load them) and show that instead. The repository's CI
refuses data files, and issues are public.

## Labels and milestones

| Label | Meaning |
|---|---|
| `bug` | Something does not work as described |
| `usability` | Easier or clearer to use for planners |
| `accessibility` | A barrier for people with disabilities, including keyboard-only use |
| `planning quality` | Solver, rules and scoring: the plans it makes |
| `import` | Data import and the import plugin |
| `desktop` | Desktop program: window, launcher, updates |
| `packaging` | Installers, Flatpak, AUR, images and the release pipeline |
| `docs` | Guide, website and developer docs |
| `needs real Windows` | Can only be checked on a real Windows machine |
| `needs owner` | Needs a step or decision of the repository owner |

Milestones: the next release (its version number), `1.0`, and `later`. An issue without a milestone is not planned
yet.

## Pull requests

Small pull requests that solve one issue are easiest to review. For anything larger, open an issue first so the
approach can be agreed before you write the code.

1. Fork the repository and create a branch from `main`.
2. Make the change and add or adjust tests for it.
3. Run the checks of the part you changed (the table in [README.md](README.md#entwicklung-und-tests) lists them all):

   ```sh
   cd backend && ./mvnw -B test                        # needs Docker for the test database
   cd frontend && npm ci && npm test && npm run build
   cd desktop-shell && cargo test --locked             # needs the WebKitGTK 4.1 development packages
   pip install -r tools/docs/requirements.txt && python tools/docs/build.py   # docs website, strict
   scripts/check-repo.sh
   ```

   Two backend test runs at the same time need two checkouts: each run keeps the temporary files of its backups and
   the backups before a restore in its own `backend/target`, and the run clears those folders.

4. Open the pull request against `main` and say which issue it closes and how you tested it. CI runs every check on
   each push.

Conventions:

- **Rules are frozen on the way to 1.0.** Solver, rules, scoring and the meaning of the import stay as they are
  (see the [roadmap](docs/roadmap.md#principles)); a change to how plans are made needs an issue first and a note in
  `CHANGELOG.md`.
- **Site-neutral.** No names of real organisations, regions, areas or shift codes, and no company agreement named as
  the source of a value. `scripts/check-repo.sh` checks part of this; the demo world in `tools/demodata` is invented.
- **Only synthetic test data,** in `tests/fixtures/synthetic/`, with `synthetic` in the file name.
- **Texts for users** are German and plain, and the guide in `docs/anleitung/` changes together with the interface.
  New user-facing behaviour gets a line in `CHANGELOG.md` (German); what matters to planners also gets a short point
  under the next version in `highlights.json` (German and English), which the program shows after the update.
- Match the style of the surrounding code; no reformatting of code you do not otherwise change.
- **Backend test classes share one database** and run in any order: a test sets up the state it needs itself (a month
  another class closed: `ClosedMonths.reopenAll`). The workflow `random-order.yml` runs them in a random order each
  night and by hand, and logs its seed; the order goes through `junit.quarkus.orderer.secondary-orderer`, as
  `junit.jupiter.testclass.order.default` stops Quarkus. The seed repeats the order only on the same sources, so a red
  run is noted with its seed and the order of the classes in its log. A fix is shown in a fixed order of the classes
  concerned, red before and green after it: on a check branch `-Dtest=A,B` with the secondary orderer
  `org.junit.jupiter.api.ClassOrderer$ClassName` (by class name).
- **No test depends on the day it runs.** The program rightly acts differently once a month has begun, so a test with a
  fixed month also fixes the clock: `page.clock.setFixedTime` in a browser check, the day handed in elsewhere. The
  workflow `clock-ahead.yml` runs the tests once a week with a clock a year ahead and at the end of the year; locally
  `FAKETIME_DONT_FAKE_MONOTONIC=0 NO_FAKE_STAT=1 faketime -f "@2028-02-29 12:00:00" node scripts/check-<name>.mjs`.
  The documentation site needs `FAKETIME_DONT_FAKE_MONOTONIC=1` instead: with the monotonic clock shifted too, its build
  never ends.
- **A new Maven version** for the wrapper changes `distributionUrl` and `distributionSha256Sum` in
  `backend/.mvn/wrapper/maven-wrapper.properties` together: the SHA-256 of the `-bin.zip` of Maven Central, taken only
  after the zip matched the SHA-512 of archive.apache.org, the SHA-1 of Maven Central and its signature (`.asc`) by a
  key of the Apache Maven `KEYS`; version, date and these checks go into the comment above it. CI checks the archive
  against this sum on every run (`scripts/fetch-maven.sh`). Without `unzip`, `./mvnw` fetches the `.tar.gz` instead
  and refuses it for its other sum.

By contributing you agree that your contribution is licensed under the
[GNU Affero General Public License v3.0](LICENSE) like the rest of the project.
