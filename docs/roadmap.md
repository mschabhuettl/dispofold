# Roadmap

What is planned for Dispofold, in rough order. Plans change; the
[milestones](https://github.com/mschabhuettl/dispofold/milestones) and
[issues](https://github.com/mschabhuettl/dispofold/issues) on GitHub track the current state. How to file an issue
or a pull request: [CONTRIBUTING.md](https://github.com/mschabhuettl/dispofold/blob/main/CONTRIBUTING.md).

## Principles

- **Site-neutral.** Dispofold fits any dispatch centre or shift-based team: areas, shifts, demand, rules and their
  weights are data and settings, not code. Nothing in the product names a particular organisation, region or
  agreement; default values are defaults and can be changed.
- **The data stay with the user.** The server runs in your own network, the desktop program on your own computer
  with its database encrypted in the data folder. The only connection to the internet at run time is the search for
  a new version on GitHub, which sends no data and can be switched off. Bug reports and tests use synthetic demo
  data, never real rosters.
- **No paid services.** Building, running and updating Dispofold needs no paid service, account or licence: open
  source components, GitHub Actions for CI and releases, packages that install without a store.
- **Rules frozen on the way to 1.0.** Since 0.44.0, solver, rules, scoring and the meaning of the import stay as they
  are; the versions up to 1.0 work on usability, packaging and documentation. A change to how plans are made needs
  an issue first and a note in the change log.

## Done

One or two lines per version; the details are in the
[change log](https://github.com/mschabhuettl/dispofold/blob/main/CHANGELOG.md).

- **0.1.0** First version: monthly planning with the solver, inputs, closing a month, exports, import of the data
  format, server with Docker and desktop program for Windows, Linux and macOS with signed updates.
- **0.2.0** Master data are edited in Dispofold; an import from another system is only needed at the start.
- **0.3.0** "Nur auf Anfrage" is never planned by the program itself; new view Plan nach Funktion.
- **0.4.0** Hard upper limit of hours per month; gaps shown once per area.
- **0.5.0** Overstaffing counts like missing demand on the middle level, so positions are not doubled to fill hours.
- **0.6.0** Targets scaled down when demand needs less work than all targets together; blocks instead of single days
  off.
- **0.7.0** Usual distribution of duties per person (shift kind and area) and free Sundays.
- **0.8.0** Printing from both plan views; decimal values in forms.
- **0.9.0** Simpler interface: what is wrong with the plan comes first; one name per term.
- **0.10.0** A setting for night duties and a simpler rules page.
- **0.11.0** New navigation, a page to check the plan, one page per person, help on every page.
- **0.12.0** Stronger weight for fair distribution; "nie Nacht" wins over the usual distribution.
- **0.13.0** Documentation website with search, and the guide inside the program.
- **0.14.0** Windows code signing prepared in the release workflow (files stay unsigned for now).
- **0.15.0** The corrections file holds every correction that applies.
- **0.16.0** People can be excluded from taking over data without removing them from closed months.
- **0.17.0** Only real days off count as single days off; the guide split into one page per task.
- **0.18.0** Plugins: extensions with their own pages, settings, import and help pages.
- **0.19.0** First bundled plugin: import from the old planning system, read only.
- **0.20.0** The import plugin's own pages: overview, report, mapping and comparison.
- **0.21.0** Weekly average measured against each person's own contract.
- **0.22.0** The import plugin suggests mapping entries from groups, members, demand and duties.
- **0.23.0** Guide for beginners: quick start in ten steps, what the numbers mean, how the program plans.
- **0.23.1, 0.23.2** Rule measurements repeated with today's demo data; website built with Zensical.
- **0.24.0** Mapping suggestions from families of shift names.
- **0.25.0, 0.25.1** Where a person's areas come from: groups, history, or history with the groups as reserve.
- **0.26.0** A person's areas are plannable, manual only or never.
- **0.27.0** One Daten menu for the monthly work: take over, months, backup; taking over in two steps.
- **0.28.0** More blocks and fewer changes between day and night duties.
- **0.29.0** Changes between day and night weigh more; the usual night share as an upper limit.
- **0.30.0** Usual shifts: a shift's share in the history of its area.
- **0.31.0** Usual shifts and duty lengths per person, from the history.
- **0.32.0** Sick note straight from a plan cell, with undo.
- **0.33.0, 0.34.0** Fourth thoroughness level "sehr gründlich" for the final plan of a month.
- **0.35.0, 0.35.1** Habits from the last months only (setting, default 4).
- **0.36.0, 0.37.0** A move against overstaffing in fixed windows, then taken out again.
- **0.38.0, 0.39.0** A move that staffs one area and day anew, with the people's habits.
- **0.40.0** API that counts what keeps duties from getting shorter shifts.
- **0.41.0** Final pass after the search: the best single change per day, round by round.
- **0.42.0** Flatpak for x86_64 and aarch64, built from source without network.
- **0.43.0, 0.43.1** The final pass keeps people within their target; fixes in the import plugin.
- **0.44.0** A newcomer's paths walked through before a first demonstration to planners: quick entry of wishes,
  what became of each wish, several planners on one server, first start on Windows explained.
- **0.45.0** AUR package `dispofold-bin`; no self-update when a package manager installed the program.
- **0.46.0** The newcomer's paths walked to the end: swap duties in one step, the plan refreshes itself, show
  password, what a full backup is, keyboard in the plan.
- **0.47.0** Ready for a first demonstration: a presenter's script, all wishes of the month in one view, the demo
  data planned in under a minute and with habits, a program window that fits the screen.
- **0.48.0** After a planning, people far under their target get a duty that hurts neither the hard rules nor the
  demand, so a more thorough planning no longer leaves more of them below their target than a normal one.
- **0.49.0** The program window on Linux instead of the browser, with hardware rendering where available; after the
  duties for the target, the shorter shifts that better the plan.
- **0.50.0** Usability from a newcomer's paths and a demonstration rehearsal: links from a person and day into the
  plan, "Plan veraltet" by keyboard, no lost input on Eingaben, a readable plan quality, a clearer update question,
  more room for the plan at 150 %.
- **0.51.0** The import also clears the inputs of open months from people and shifts that are gone; why shift wishes
  stay open; the new cell right after an undo; new pictures in the guide. The two open questions on the duties for
  the target were measured and left as they are.
- **0.52.0** Why a plan run was aborted, shown next to its status; at the time limit the shorter shifts after the
  duties for the target get at most 30 seconds; the Java programs of the Windows runtime keep their signature; an
  own Flatpak repository prepared, not yet live.

- **0.53.0** The own signed Flatpak repository live on the website, updates with `flatpak update`; screenshots in
  the software centre; a silent uninstall of the Windows setup.

- **0.54.0** An update with the Windows setup leaves no old program files behind; the Flatpak and desktop builds
  retry Maven downloads and keep them in a cache.

- **0.55.0** Concurrent changes to months, imports and closing stay consistent; import and master data changes are
  all or nothing; sign-in, server and import hardened.

- **0.56.0** A duty must not reach into a day protected as a whole calendar day (an absence or the day after the exit),
  with a setting per absence type; fixes around clock changes, averaging and fixed duties.

- **0.57.0** 24 and 31 December as free days from a month on, compensatory rest protects the whole day, a weekly
  rest of 42 hours, absences with a time span no longer taken over as whole days, and clearer words on every page.

- **0.58.0** A full backup in one encrypted file (create, check, restore), the edition and data folder shown in the
  settings, an AppImage for Linux, apt and dnf package sources, and a clean shell for the signing steps of the release.

- **0.58.1** The macOS disk image is signed over the whole app, the import extension checks the months of the source folder
  and says what a second import of a month replaces, and the package sources check names the reason it refuses an rpm.

- **0.59.0** The import extension derives the minimum staffing per post, a rarely worked shift is only set by hand,
  hours outside the demand cost, a person can have usual shift lengths, and the Windows setup installs WebView2 silently.

- **0.60.0** After an update the program shows what is new, once per version and switchable, and the full list of
  changes is built into the program and readable without internet.

- **0.61.0** An area can have a priority order of its people, preferred (a small tendency of the search) or strict, with
  a proposal from the history and a warning for strict.

- **0.62.0** After an update the browser shows the new interface at once (no day-long cache), and the pictures of
  the guide show the current menu and pages.

- **0.63.0** A loaded corrections file wins per entry, a take-over asks before it replaces entries made by hand, and the
  window of the new-areas rule ends at the last month with duties.

- **0.64.0** Sign-in costs the same work for every user, people can be marked as volunteers (never planned
  automatically, no target), and the take-over preview names the areas whose demand changes.

- **0.65.0** A hash with bcrypt cost 31 is refused, fixing and releasing pins check the revision of the month, the
  fixed duties of volunteers lower the demand the others have to cover, and the import extension counts months planned
  in Dispofold and areas with a minimum only on single dates.

- **0.66.0** Fix, release, plan, close a month, remove the corrections file and save the import extension's settings
  refuse a window that shows an older state, and a volunteer's duty set by hand stays when planning.

- **0.67.0** A browser check with two windows on the real server, and the import extension's months list, search in
  the messages to check, area names and ignored shifts with many duties.
- **0.68.0** A solver move over two days and two people, so a short gap is not covered by a whole second duty; the
  import extension's post minima for duties in turn, duties fixed on rare shifts, and steadier browser checks.
- **0.69.0** Logging out ends the session on the server, the import extension's peak line names the months it
  counted, and the Windows self-test says which headers got lost.
- **0.70.0** Logs with a limit in size and number, clear error codes for a failed write of a backup and for a restore
  that was rolled back, and two tests that left state behind for the next class.
- **0.71.0** A download of a backup that stands still for 60 seconds ends and cleans up, a failed rollback of a
  migration no longer leaves a half update, and the desktop window tells a lost request from a restart.
- **0.72.0** A hardened release chain (pinned Rust install, an environment for the key jobs, checks of the package
  sources without write right), a newer H2 that ends with an error instead of hanging on a tight heap, and a stricter
  test for SQL writes.
- **0.73.0** The update path to the newer H2 is checked on large and small database files and, in the CI, with the
  data of 0.71.0 opened by the new build, the self-test of every desktop package backs up and restores, and the release
  scripts for the archive check and the copy of the site have tests.
- **0.74.0** The self-test of the packages restores a backup into a fresh data folder, a search for places that answer
  differently in a sandbox with a test that keeps it so, the AUR package is started on aarch64 too, a prepared full
  backup for demonstrations, and pictures for the guide and the extension's help.
- **0.75.0** The self-test also runs on the rpm (in a Fedora container, x86_64 and arm64) and, with the run into a fresh
  data folder, on Windows; a data folder on a file system without locks gets its own message; the demonstration backup
  has three closed months; fixes and tests from a review of 0.68.0 to 0.74.0.
- **0.75.1** In the program window the questions of the interface ask again (before, each counted as yes).
- **0.76.0** Closing the window asks before input is lost, failed downloads are reported, printing on macOS, demo data with
  hours accounts near 0, the update path of older data on Windows and macOS, retries against outages of outside servers.
- **0.77.0** Forms of a person and of master data ask before input is lost, Cmd+Q and Quit in the Dock ask on macOS, zoom keys
  and dropped files in the program window, the timeline in older browsers.
- **0.78.0** More cases in which input is not lost silently (second form, Remove, ticked people, Back during a conflict
  question), German menu on macOS, a hanging test helper fixed.
- **0.79.0** Time limits for calls that could wait forever (update check, server start, folder choice, import extension),
  the last cases of lost input, the reason why logoff and shutdown are not held up.
- **0.80.0** A shift can rest (#43): evaluable in closed months, not planned in open ones, kept by an import that no longer
  has it; dataset version 3 and backup version 2 only with a resting shift.
- **0.81.0** The window of a demand rule on the day after (#115): exact demand after midnight, also from the import
  extension; dataset version 4 and backup version 3 only with such a window.
- **0.82.0** Proofs and fixes, no new feature: the start refuses data of a newer version, the screens run end to end against
  the real backend, new pictures of the guide, the night demand form measured.
- **0.84.0** Keyboard use and accessibility (automatic check with axe and a keyboard walkthrough), a clear message when the copy
  before an update fails, parts lists (SBOM) and a licence list with each release, a test that every old backup stays readable.
- **0.83.0** Proofs and fixes: the checks run with a clock set ahead (weekly and in CI), the desktop program says why it does
  not start on newer data, an end-to-end CI job against the real backend, the search move treats areas without a maximum
  like those with maximum equal to minimum.

## Next release (0.85.0)

Nothing is planned for it yet; the milestone 0.85.0 collects what goes in. Considered: a stamp in the data folder so that a launcher
refuses newer data even when the folder `versionen` is missing.

## 1.0

The [milestone 1.0](https://github.com/mschabhuettl/dispofold/milestone/2) holds what has to be true for a first
stable version:

- Rules, solver and scoring frozen (see principles).
- Every delivery tested on its real platform, including a first start on a real Windows machine and the AUR package
  on aarch64.
- A full backup as one file that restores an instance completely, and in the desktop program one guided step to
  make and restore it.

## Later

The [milestone later](https://github.com/mschabhuettl/dispofold/milestone/3) collects what comes after 1.0 or when
someone needs it:

- Packaging: the AUR update inside the release pipeline, an Intel dmg for macOS, Linux aarch64 with 16 KiB memory
  pages, Flathub (prepared, parked).
- Why some shift wishes in the demo data stay unfulfilled (waits for the end of the rule freeze).
- Tooling for the screenshots of the guide.

## Deliberately not

- **A cloud service or hosted version.** Dispofold runs where the data are.
- **Telemetry or tracking.** The program reports nothing about its use.
- **Paid or proprietary services** as a requirement for building, running or updating.
- **Rules or names of one particular organisation** in the product. Local agreements are settings.
