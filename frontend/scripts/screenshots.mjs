// Takes the PNG screenshots of the guide (docs/anleitung/) and the README with Playwright (dev dependency, Chromium via
// `npx playwright install chromium`), synthetic demo data only:
//   npm run build && SEED_DEMO=1 BASE_URL=http://localhost:8080 APP_USER=planer APP_PASSWORD=... \
//     VIEWER_USER=leser VIEWER_PASSWORD=... node scripts/screenshots.mjs ../docs/screenshots
// 1. Server phase against BASE_URL, a fresh instance of the Docker build (no data at all: the first pictures show the
//    empty start; SEED_DEMO=1 confirms that its master data may be replaced, so never use it against production): the
//    quick start (schnellstart-*.png, full window, at most three marks) and the worked example of the guide
//    (beispiel-*.png, the full window first, then the detail) done through the interface as a planner would (login,
//    the empty start, demo data from there, a person, demand, inputs, planning,
//    a sick note after
//    planning from a cell, who can take the open duty, planning again with "Nur Lücken füllen", closing the month, the
//    corrections file and the summary of one to load, with print and closing on Ausgeben),
//    then the month is opened again and the screens and dialogs of every page are taken, a few with numbered marks
//    (the guide refers to the numbers), last Stammdaten with a resting shift and with demand for the day after, which
//    change the plans. A release notice is answered in the browser (GET /api/release), the instance
//    checks nothing. The person and days of the sick note are SICK below if that person has duties on both days, else
//    the first two working days in a row someone has; the choice is logged ("sick note: ...") and the guide names it
//    (beispiel.md step 8).
// 2. Desktop phase: the pages of the program window (password on the first start, the small window "Dispofold läuft")
//    from desktop-shell/pages, and the desktop-only screens of the interface (update question, Updates page, update
//    notice with "Jetzt installieren") from the dev server in desktop mode (MOCK_DESKTOP=1), which this script starts
//    itself on a free port.
//    It ends with the pages of Sicherung (sicherung-*.png) on the same mock.
//    PHASE=server or PHASE=desktop runs one phase only.
// The window frame pictures fenster*.png come from the real program window and are not made here.
// Every request to another host is blocked and makes the script fail. At the end scripts/optimize-png.py shrinks the
// files (256 colours, the strongest compression that scripts/check-repo.sh accepts); it needs Python with Pillow
// (PYTHON=<path> names one, default python3; without Pillow the run says so and ends with 1).
// German throughout: the full Chromium (see browser.mjs) with the context locale de-DE renders date fields in German.
import { spawn, spawnSync } from 'node:child_process';
import { mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { createServer } from 'node:net';
import { tmpdir } from 'node:os';
import { basename, dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { launchBrowser } from './browser.mjs';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
const base = process.env.BASE_URL ?? 'http://localhost:8080';
const user = process.env.APP_USER ?? 'planer';
const password = process.env.APP_PASSWORD ?? '';
const viewerUser = process.env.VIEWER_USER ?? 'leser';
const viewerPassword = process.env.VIEWER_PASSWORD ?? '';
const month = process.env.MONTH ?? '2027-01';
// the clock of every page: the month before, as a planner would do it, so that the empty start offers the month and the
// pictures (the print date among them) do not change with the day of the run
const CLOCK = new Date('2026-12-15T12:00:00+01:00');
// what the guide names but the run did not show: reported at the end, the run fails
const mismatches = [];
// the sick note of the worked example as the guide names it (beispiel.md step 8), if the plan allows
const SICK = { firstName: 'Rosa', lastName: 'Erleneder', from: `${month}-11`, to: `${month}-12` };
const outDir = resolve(process.argv[2] ?? 'screenshots-out');
if (process.env.SEED_DEMO !== '1') throw new Error('SEED_DEMO=1 is required: the script replaces the master data with demo data');
mkdirSync(outDir, { recursive: true });
const VIEWPORT = { width: 1360, height: 850 };
const saved = [];
const external = [];
const work = mkdtempSync(join(process.env.TMPDIR ?? tmpdir(), 'shots-'));

// without the flag Chromium redraws only the parts that changed, and the edges next to them differ by a shade now and then
const browser = await launchBrowser(['--disable-partial-raster']);

/** A context that blocks requests to other hosts, answers every question of the page with OK and starts in the given month (null: as a
 * fresh browser does). */
async function newPage(origin, startIn = month) {
  const context = await browser.newContext({ viewport: VIEWPORT, locale: 'de-DE', timezoneId: 'Europe/Vienna', colorScheme: 'light', reducedMotion: 'reduce' });
  await context.route('**/*', (route) => {
    const url = route.request().url();
    if (url.startsWith(origin) || url.startsWith('data:') || url.startsWith('blob:')) return route.continue();
    external.push(url);
    return route.abort();
  });
  if (startIn) await context.addInitScript((m) => sessionStorage.setItem('month', m), startIn);
  const page = await context.newPage();
  await page.clock.setFixedTime(CLOCK);
  page.on('pageerror', (e) => console.error('page error:', e.message));
  page.on('dialog', (d) => d.accept());
  return page;
}

// ---------------------------------------------------------------------------------------------------------------
// helpers on a page

/** Numbered marks for the guide: [selector or locator, number, side ('left', 'right', 'top', 'bottom', 'inside', 'end'), box?]. */
async function mark(page, marks) {
  for (const [target, n, side = 'left', box = false] of marks) {
    const loc = typeof target === 'string' ? page.locator(target).first() : target;
    await loc.waitFor({ state: 'visible', timeout: 15000 });
    await loc.evaluate((el, [num, where, outline]) => {
      const r = el.getBoundingClientRect();
      const x0 = r.left + scrollX;
      const y0 = r.top + scrollY;
      const add = (style, text = '') => {
        const d = document.createElement('div');
        d.className = 'shot-mark';
        d.textContent = text;
        Object.assign(d.style, { position: 'absolute', zIndex: '2147483647', pointerEvents: 'none' }, style);
        document.body.append(d);
      };
      if (outline) {
        add({ left: `${x0 - 4}px`, top: `${y0 - 4}px`, width: `${r.width + 8}px`, height: `${r.height + 8}px`,
          border: '3px solid #c2410c', borderRadius: '7px', boxSizing: 'border-box' });
      }
      const size = 26;
      let x = where === 'right' ? x0 + r.width + 6 : where === 'inside' ? x0 + 4 : where === 'end' ? x0 + r.width - size - 4 : x0 - size - 6;
      let y = where === 'top' ? y0 - size - 4 : where === 'bottom' ? y0 + r.height + 4 : y0 + r.height / 2 - size / 2;
      if (where === 'top') x = x0;
      if (where === 'bottom') x = x0 + r.width / 2 - size / 2;
      x = Math.max(2 + scrollX, x);
      y = Math.max(2 + scrollY, y);
      add({ left: `${x}px`, top: `${y}px`, width: `${size}px`, height: `${size}px`, borderRadius: '50%',
        background: '#c2410c', color: '#fff', font: '700 15px/26px system-ui, sans-serif', textAlign: 'center',
        boxShadow: '0 0 0 2px #fff, 0 2px 6px rgba(0,0,0,.35)' }, String(num));
    }, [n, side, box]);
  }
}
const unmark = (page) => page.evaluate(() => document.querySelectorAll('.shot-mark').forEach((m) => m.remove()));

async function file(name) {
  const path = join(outDir, `${name}.png`);
  saved.push(path);
  console.log('saved', path);
  return path;
}

/** No toast (unless toast), no hover and no focus ring in the picture (unless an explanation is open, which needs its
 * button). */
async function quiet(page, toast = false) {
  await page.mouse.move(0, 0);
  await page.evaluate((keep) => {
    if (!keep) document.getElementById('toast')?.setAttribute('hidden', '');
    if (!document.querySelector('.info-text')) document.activeElement?.blur();
  }, toast);
}

/** The window as it is; toast: with the toast (it stands fixed in the window, so only in a picture of the window). */
async function shot(page, name, fullPage = false, toast = false) {
  await page.waitForTimeout(400);
  await quiet(page, toast);
  await page.screenshot({ path: await file(name), fullPage });
  await unmark(page);
}

/** A part of the page: the box around the given elements (and their marks), with some room. */
async function clip(page, name, targets, pad = 14) {
  await page.waitForTimeout(400);
  await quiet(page);
  const boxes = [];
  for (const target of [...targets, '.shot-mark']) {
    const all = typeof target === 'string' ? page.locator(target) : target;
    for (const b of await all.evaluateAll((els) => els.map((e) => {
      const r = e.getBoundingClientRect();
      return r.width && r.height ? [r.left + scrollX, r.top + scrollY, r.right + scrollX, r.bottom + scrollY] : null;
    }))) if (b) boxes.push(b);
  }
  if (!boxes.length) throw new Error(`${name}: nothing to take`);
  const size = await page.evaluate(() => [document.documentElement.scrollWidth, document.documentElement.scrollHeight]);
  const x = Math.max(0, Math.min(...boxes.map((b) => b[0])) - pad);
  const y = Math.max(0, Math.min(...boxes.map((b) => b[1])) - pad);
  const right = Math.min(size[0], Math.max(...boxes.map((b) => b[2])) + pad);
  const bottom = Math.min(size[1], Math.max(...boxes.map((b) => b[3])) + pad);
  await page.screenshot({ path: await file(name), fullPage: true, clip: { x, y, width: right - x, height: bottom - y } });
  await unmark(page);
}

/** The full window with the marks, then the detail with the same marks: the guide shows both, in this order. */
async function both(page, full, detail, marks, targets) {
  await mark(page, marks);
  await shot(page, full);
  await mark(page, marks);
  await clip(page, detail, targets);
}

async function open(page, origin, hash, ready) {
  const target = `${origin}/#/${hash}`;
  // the same address again would not draw the page anew
  if (page.url() === target) await page.reload();
  else await page.goto(target);
  await page.locator(ready).first().waitFor({ timeout: 30000 });
  await page.waitForTimeout(600);
}

const api = (page, method, path, body) => page.evaluate(async ([m, p, b]) => {
  const r = await fetch(p, { method: m, headers: { 'Content-Type': 'application/json' }, body: b ? JSON.stringify(b) : undefined });
  if (!r.ok) throw new Error(`${m} ${p}: ${r.status} ${await r.text()}`);
  const text = await r.text();
  return text ? JSON.parse(text) : null;
}, [method, path, body]);

/** A change of the master data, on the newest revision. */
const master = (page, method, path, body) => page.evaluate(async ([m, p, b]) => {
  const { revision } = await (await fetch('/api/dataset')).json();
  const r = await fetch(p, { method: m, headers: { 'Content-Type': 'application/json', 'If-Match': String(revision) },
    body: b ? JSON.stringify(b) : undefined });
  if (!r.ok) throw new Error(`${m} ${p}: ${r.status} ${await r.text()}`);
  return r.json();
}, [method, path, body]);

async function login(page, origin, name, pw) {
  await page.goto(`${origin}/login.html`);
  await page.fill('#j_username', name);
  await page.fill('#j_password', pw);
  await Promise.all([page.waitForURL((u) => !u.pathname.endsWith('login.html')), page.click('button[type=submit]')]);
  await page.locator('#nav a').first().waitFor();
}

/** Waits until the plan of the month is no longer being solved. */
async function solved(page) {
  for (;;) {
    const state = await api(page, 'GET', `/api/plans/${month}`);
    if (!state.solving) return state;
    await page.waitForTimeout(2000);
  }
}

const select = async (page, selector, value) => {
  await page.selectOption(selector, value);
  await page.locator(selector).dispatchEvent('change');
};

// ---------------------------------------------------------------------------------------------------------------
// 1. server phase

async function serverPhase() {
  const origin = new URL(base).origin;
  // a browser as on the first visit: no month chosen, so the next month with no data
  const fresh = await newPage(origin, null);

  // Erste Schritte and Schnellstart 1: the login page, then with the message after a wrong password
  await fresh.goto(`${base}/login.html`);
  // the page puts the focus there with its first frame: wait for it, else its ring may come back after quiet()
  await fresh.locator('#j_username:focus').waitFor();
  await clip(fresh, 'anmelden', ['main.center-box']);
  await mark(fresh, [['#j_username', 1], ['#j_password', 2], ['button[type=submit]', 3]]);
  await shot(fresh, 'schnellstart-01-anmelden');
  await fresh.goto(`${base}/login.html?error=1`);
  await fresh.locator('#j_username:focus').waitFor();
  await clip(fresh, 'anmelden-fehler', ['main.center-box']);
  await login(fresh, base, user, password);

  const first = await api(fresh, 'GET', `/api/plans/${month}`).catch(() => null);
  if (first?.plan?.assignments?.length) throw new Error(`${month} has a plan already: the script needs a fresh instance`);

  // ---- the quick start, then the worked example ----
  // Schnellstart 2: the empty start
  await open(fresh, base, 'plan', '#empty-start');
  const solveButton = (p) => p.getByRole('button', { name: 'Planen', exact: true });
  await mark(fresh, [['#nav a[data-group="plan"]', 1, 'end'], ['#empty-start h2', 2], [solveButton(fresh), 3, 'bottom']]);
  // the window down to the text of the empty start, without its buttons: they name the plugins that are there, and a
  // guide picture outside a plugin's help may not show the old program's name (scripts/check-images.sh)
  const textEnd = await fresh.locator('#empty-start > p').first().evaluate((e) => e.getBoundingClientRect().bottom + scrollY);
  await fresh.waitForTimeout(400);
  await quiet(fresh);
  await fresh.screenshot({ path: await file('schnellstart-02-leerer-start'), clip: { x: 0, y: 0, width: VIEWPORT.width, height: Math.ceil(textEnd) + 14 } });
  await unmark(fresh);
  // Schnellstart 3: demo data from the empty start, which changes to their month by itself
  await fresh.getByRole('button', { name: 'Demodaten zum Ausprobieren laden', exact: true }).click();
  await fresh.locator('.roster-wrap table.roster').waitFor({ timeout: 60000 });
  await fresh.waitForTimeout(1000);
  await mark(fresh, [['.month-picker', 1], ['.roster-wrap table.roster tbody tr[data-row="1"] th.person', 2], [solveButton(fresh), 3, 'bottom']]);
  await shot(fresh, 'schnellstart-03-demodaten');
  // Schnellstart 4: menu, link to the guide, the line above the plan
  await mark(fresh, [['#nav a[data-group="plan"]', 1, 'end'], ['#main h1 + p.page-intro a', 2, 'right'], ['.statusbar', 3]]);
  await shot(fresh, 'schnellstart-04-rundgang');
  await fresh.context().close();

  const page = await newPage(origin);
  await login(page, base, user, password);
  const dataset = await api(page, 'GET', '/api/dataset');
  const areaName = (id) => dataset.areas.find((a) => a.id === id)?.name ?? id;
  // the area with the fewest people (there a sick note leaves a gap) and the one with the most (more demand there is
  // covered without gaps)
  const bySize = [...dataset.areas].sort((a, b) => dataset.people.filter((p) => p.areaIds.includes(a.id)).length
    - dataset.people.filter((p) => p.areaIds.includes(b.id)).length);
  const small = bySize[0].id;
  const large = bySize.at(-1).id;
  const smallPeople = dataset.people.filter((p) => p.areaIds.includes(small));

  // 2. Prüfen without a plan: only the check of the master data (Schnellstart 5: the whole window)
  await open(page, base, 'pruefen', '#check-data');
  await mark(page, [['#nav a[data-group="plan"]', 1, 'end'], ['#main p.alert', 2], ['#check-data h2', 3]]);
  await shot(page, 'schnellstart-05-pruefen');
  await mark(page, [['#check-data h2', 1]]);
  await clip(page, 'beispiel-stammdaten-pruefen', ['#main h1', '#check-data']);

  // 3. a person works fewer hours from this month on; her page before the plan first
  const parttime = smallPeople.find((p) => p.weeklyHours >= 30) ?? smallPeople[0];
  console.log('person of step 3:', parttime.firstName, parttime.lastName);
  if (parttime.lastName !== 'Erlenhuber') mismatches.push(`step 3 is ${parttime.firstName} ${parttime.lastName}, the guide names Waltraud Erlenhuber`);
  await open(page, base, `person/${encodeURIComponent(parttime.id)}`, '#person-form');
  await shot(page, 'person-ohne-plan');
  await page.locator('#person-form #f-weeklyHours').fill(String(parttime.weeklyHours - 4));
  const personSave = page.locator('#person-form button[type=submit], #person-form .btn-primary').first();
  // the form is taller than the window: the whole page from its top, else the number of a field above the window slips
  await page.evaluate(() => scrollTo(0, 0));
  const personMarks = [['#person-form #f-weeklyHours', 1, 'left', true], [personSave, 2]];
  await mark(page, personMarks);
  await shot(page, 'beispiel-person-ganz', true);
  await mark(page, personMarks);
  await clip(page, 'beispiel-person', ['#h-edit', '#person-form #f-firstName', '#person-form #f-weeklyHours', personSave]);
  await personSave.click();
  await page.waitForTimeout(1500);

  // 4. demand: one more person on working days in the late afternoon in the large area
  await open(page, base, 'stammdaten', '[data-table="demand"]');
  await page.fill('#filter-demand', areaName(large));
  const rows = page.locator('[data-table="demand"] tbody tr:visible', { hasText: 'Mo' });
  const late = rows.filter({ hasText: /14:30\s*19:00/ });
  const demandRow = (await late.count()) ? late.first() : rows.first();
  await demandRow.locator('button', { hasText: 'Bearbeiten' }).click();
  const form = page.locator('tr.edit-row');
  const min = form.locator("#f-min");
  await min.fill(String(Number(await min.inputValue()) + 1));
  await form.evaluate((e) => e.scrollIntoView({ block: 'center' }));
  await both(page, 'beispiel-bedarf-ganz', 'beispiel-bedarf', [[min, 1, 'bottom', true], [form.getByRole('button', { name: 'Speichern', exact: true }), 2, 'bottom']],
    ['section:has([data-table="demand"]) h2', '[data-table="demand"] thead', 'tr:has(+ tr.edit-row)', 'tr.edit-row']);
  await form.getByRole('button', { name: 'Speichern', exact: true }).click();
  await page.waitForTimeout(1500);

  // 5. inputs: a holiday (Schnellstart 6), then a day off wished and one for sure for another person (Schnellstart 7),
  // each for the person chosen at the top; every "Hinzufügen" saves at once, the toast offers "Rückgängig"
  const holidayPerson = dataset.people.find((p) => p.areaIds.includes(small) && p.id !== parttime.id) ?? dataset.people[1];
  const wishPerson = dataset.people.find((p) => p.areaIds.length === 1 && p.id !== holidayPerson.id) ?? dataset.people[2];
  console.log('inputs of step 5:', holidayPerson.firstName, holidayPerson.lastName, '/', wishPerson.firstName, wishPerson.lastName);
  if (holidayPerson.lastName !== 'Ahornbichler' || wishPerson.lastName !== 'Steinmayr') {
    mismatches.push(`step 5 is ${holidayPerson.lastName} / ${wishPerson.lastName}, the guide names Ahornbichler / Steinmayr`);
  }
  const inputForm = (section) => page.locator(`section[aria-labelledby="${section}"] .inputs-form`);
  // a click while the last change is being saved is ignored: wait for its answer
  const addInput = async (section) => {
    await Promise.all([page.waitForResponse((r) => r.request().method() === 'PUT' && r.url().includes(`/api/periods/${month}`)),
      inputForm(section).getByRole('button', { name: 'Hinzufügen', exact: true }).click()]);
    await page.locator('#toast .toast-action').waitFor();
    await page.waitForTimeout(400);
  };
  const undoButton = page.locator('#toast .toast-action');
  await open(page, base, 'eingaben', '#inputs-filter');
  await select(page, '#inputs-filter', holidayPerson.id);
  await page.fill('#abs-from', `${month}-25`);
  await page.fill('#abs-to', `${month}-29`);
  await select(page, '#abs-type', dataset.absenceTypes.find((a) => /urlaub/i.test(a.name))?.code ?? dataset.absenceTypes[0].code);
  await addInput('h-absences');
  await page.evaluate(() => scrollTo(0, 0));
  const added = (section) => page.locator(`section[aria-labelledby="${section}"] tr.row-added`);
  await mark(page, [[inputForm('h-absences'), 1], [added('h-absences'), 2], [undoButton, 3, 'bottom']]);
  await shot(page, 'schnellstart-06-urlaub', false, true);
  await mark(page, [['#inputs-filter', 1, 'right'], [inputForm('h-absences'), 2], [added('h-absences'), 3]]);
  await clip(page, 'beispiel-eingaben', ['#inputs-filter', '#h-absences', inputForm('h-absences'), added('h-absences')]);
  await select(page, '#inputs-filter', wishPerson.id);
  await page.fill('#free-from', `${month}-15`);
  await select(page, '#free-kind', 'wish');
  await addInput('h-free');
  await page.fill('#free-from', `${month}-22`);
  await select(page, '#free-kind', 'fixed');
  await addInput('h-free');
  await page.locator('#h-free').evaluate((e) => { e.scrollIntoView(); scrollBy(0, -20); });
  await mark(page, [[inputForm('h-free'), 1], [added('h-fixed'), 2], [undoButton, 3, 'bottom']]);
  await shot(page, 'schnellstart-07-wunsch-vorgabe', false, true);

  // 6. plan (Schnellstart 8: the whole window afterwards); the status line before (no plan yet) and after (usable)
  await open(page, base, 'plan', 'table.roster, #main .btn-primary');
  await clip(page, 'statuszeile-leer', ['.statusbar']);
  // the running times come from the server and differ from run to run: in the picture those the guide names (planen.md)
  await page.route(`**/api/plans/${month}`, async (route) => {
    if (route.request().method() !== 'GET') return route.fallback();
    const response = await route.fetch();
    const running = await response.json();
    return route.fulfill({ response, json: running.solving ? { ...running, elapsedMillis: 12000, improvedMillis: 9000 } : running });
  });
  await solveButton(page).click();
  await page.locator('.statusbar', { hasText: 'Planung läuft (12 s), zuletzt besser vor 3 s' }).waitFor({ timeout: 30000 });
  await mark(page, [[page.getByRole('button', { name: 'Stopp', exact: true }), 1, 'top'], ['.statusbar .plan-headline', 2]]);
  await clip(page, 'beispiel-planen', ['.plan-actions', '.statusbar']);
  await page.unrouteAll({ behavior: 'wait' });
  const planned = await solved(page);
  console.log('planned in', Math.round(planned.elapsedMillis / 1000), 's');
  await open(page, base, 'plan', 'table.roster');
  const toCheck = page.locator('.statusbar .status-details a[href="#/pruefen"]');
  const statusMarks = [['.statusbar .plan-headline', 1], ['.statusbar .status-details strong', 2, 'right'], [toCheck, 3, 'right']];
  await mark(page, [[solveButton(page), 1, 'top'], ['.statusbar .plan-headline', 2], [toCheck, 3, 'right']]);
  await shot(page, 'schnellstart-08-planen');
  await mark(page, statusMarks);
  await clip(page, 'beispiel-plan', ['.plan-actions', '.statusbar', '.legend-button']);
  await mark(page, statusMarks);
  await clip(page, 'statuszeile', ['.statusbar']);
  const usable = await page.locator('.statusbar .plan-headline').innerText();
  if (usable !== 'Plan verwendbar') mismatches.push(`after planning the headline is "${usable}", the guide shows "Plan verwendbar"`);

  // 7. Prüfen
  // (a usable plan: neither rule violations nor open demand, only the verdict, the fold of notes and the master data)
  await open(page, base, 'pruefen', '#check-data');
  await mark(page, [['#check-verdict', 1], ['#check-notes > summary', 2], ['#check-data h2', 3]]);
  // the whole page: the Stammdaten may end below the window
  await shot(page, 'beispiel-pruefen', true);

  // 8. a sick note after planning: SICK if that person works in the small area on both days, else someone of the
  // small area with duties there on two working days in a row
  let state = await api(page, 'GET', `/api/plans/${month}`);
  const shiftArea = new Map(dataset.shifts.map((s) => [s.id, s.areaId]));
  const duty = (pid, date) => state.plan.assignments.find((a) => a.personId === pid && a.date === date)?.shiftId;
  const dates = [...new Set(state.plan.assignments.map((a) => a.date))].sort().filter((d) => d >= `${month}-18`);
  const working = (d) => ![0, 6].includes(new Date(`${d}T12:00:00Z`).getUTCDay());
  // preferably on days where nobody else works there, so that the sick note leaves a gap
  const there = (d) => smallPeople.filter((x) => shiftArea.get(duty(x.id, d)) === small);
  const named = smallPeople.find((p) => p.firstName === SICK.firstName && p.lastName === SICK.lastName);
  let sick = named && there(SICK.from).includes(named) && there(SICK.to).includes(named) ? { person: named, from: SICK.from, to: SICK.to } : null;
  for (const alone of [true, false]) {
    for (let i = 0; i + 1 < dates.length && !sick; i++) {
      const [d1, d2] = [dates[i], dates[i + 1]];
      if (!working(d1) || !working(d2)) continue;
      const p = there(d1).find((x) => there(d2).includes(x) && (!alone || (there(d1).length === 1 && there(d2).length === 1)));
      if (p) sick = { person: p, from: d1, to: d2 };
    }
  }
  if (!sick) throw new Error(`nobody of ${small} works there on two working days in a row`);
  console.log(`sick note: ${sick.person.firstName} ${sick.person.lastName} ${sick.from} to ${sick.to}`);
  if (sick.person !== named || sick.from !== SICK.from) {
    mismatches.push(`sick note is ${sick.person.firstName} ${sick.person.lastName} ${sick.from} to ${sick.to}, the guide names `
      + `${SICK.firstName} ${SICK.lastName} ${SICK.from} to ${SICK.to}: change beispiel.md step 8 and SICK`);
  }
  // from the cell: its menu, the form (the type preset to the sick note's), then the duties are open at once
  await page.evaluate((a) => sessionStorage.setItem('roster-area', a), small);
  await open(page, base, 'plan', 'table.roster');
  const cell = (d) => page.locator(`button.cell-btn[data-cell="${sick.person.id}|${d}"]`);
  const headline = page.locator('.statusbar .plan-headline');
  await cell(sick.from).scrollIntoViewIfNeeded();
  await cell(sick.from).click();
  const enter = page.locator('.popover').getByRole('button', { name: 'Abwesenheit eintragen …', exact: true });
  // the popover may scroll: its last button into view
  await enter.scrollIntoViewIfNeeded();
  await mark(page, [[enter, 1, 'right']]);
  await clip(page, 'beispiel-zelle', ['.popover', cell(sick.from)]);
  await enter.click();
  const absenceForm = page.locator('dialog.dialog[open]');
  await absenceForm.waitFor();
  await page.fill('#absence-to', sick.to);
  const preset = await page.locator('#absence-type').inputValue();
  if (preset !== 'K') mismatches.push(`the absence form presets "${preset}", the guide names K Krankenstand`);
  await clip(page, 'beispiel-abwesenheit', ['dialog.dialog[open]']);
  await absenceForm.getByRole('button', { name: 'Eintragen', exact: true }).click();
  await page.locator('#toast .toast-action').waitFor({ timeout: 30000 });
  await headline.filter({ hasText: 'offen' }).waitFor({ timeout: 30000 }).catch(() => {});
  const opened = await headline.innerText();
  console.log('after the sick note:', opened);
  if (!/^2 Dienste offen /.test(opened)) mismatches.push(`after the sick note the headline is "${opened}", the guide names 2 open duties`);
  if (!(await page.locator('.statusbar .badge-warn').count())) mismatches.push('after the sick note the plan is not out of date, the guide says so');
  const gap = (d) => page.locator(`button.gap-btn[data-cell="gaps|${d}"]`);
  await mark(page, [['.statusbar .plan-headline', 1], [cell(sick.from), 2, 'top', true], ['#toast .toast-action', 3, 'bottom']]);
  await shot(page, 'schnellstart-09-krankmeldung', false, true);
  await gap(sick.to).scrollIntoViewIfNeeded();
  await mark(page, [['.statusbar .plan-headline', 1], [gap(sick.to), 2, 'top', true]]);
  await clip(page, 'beispiel-luecke', ['.statusbar', 'tr.sticky-gaps', gap(sick.to)]);
  // who can take it, on the first of the two days with a name in the list: one click sets the duty
  let asked = false;
  for (const d of [sick.from, sick.to]) {
    await gap(d).click();
    await page.locator('.popover .candidates[data-loaded]').first().waitFor({ timeout: 30000 });
    const candidate = page.locator('.popover .candidates li button').first();
    if (!(await candidate.count())) {
      await page.keyboard.press('Escape');
      continue;
    }
    await clip(page, 'beispiel-anfrage', ['.popover', gap(d)]);
    await candidate.click();
    await page.waitForTimeout(1500);
    asked = true;
    break;
  }
  if (!asked) {
    // nobody on either day: the empty list ("Niemand passt.")
    mismatches.push('nobody can take the open duties of the sick note: the guide shows a list with names');
    await gap(sick.to).click();
    await page.locator('.popover .candidates[data-loaded]').first().waitFor({ timeout: 30000 });
    await clip(page, 'beispiel-anfrage', ['.popover', gap(sick.to)]);
    await page.keyboard.press('Escape');
  }

  // 9. plan again once the plan is out (printed here): "Planen" asks how, "Nur Lücken füllen" is preset
  await api(page, 'POST', `/api/plans/${month}/issued`);
  await open(page, base, 'plan', 'table.roster');
  await solveButton(page).click();
  const question = page.locator('dialog.dialog[open]');
  await question.waitFor();
  if (!(await question.locator('input[value="gaps"]').isChecked())) {
    mismatches.push('"Nur Lücken füllen" is not preset after printing');
    await question.locator('input[value="gaps"]').check();
  }
  await clip(page, 'planen-frage', ['dialog.dialog[open]']);
  await question.getByRole('button', { name: 'Planen', exact: true }).click();
  await page.locator('.statusbar', { hasText: 'Planung läuft' }).waitFor({ timeout: 30000 });
  await solved(page);
  await open(page, base, 'plan', 'table.roster');
  const again = await headline.innerText();
  if (again !== 'Plan verwendbar') mismatches.push(`after planning again the headline is "${again}", the guide shows "Plan verwendbar"`);
  await cell(sick.to).scrollIntoViewIfNeeded();
  await both(page, 'beispiel-neu-geplant-ganz', 'beispiel-neu-geplant', [['.statusbar .plan-headline', 1], [cell(sick.from), 2, 'top', true]],
    ['.statusbar', cell(sick.from), cell(sick.to)]);

  // 10. print and close the month on Ausgeben (Schnellstart 10)
  await open(page, base, 'ausgeben', '#output-print');
  await mark(page, [['#nav a[data-group="output"]', 1, 'end'],
    [page.getByRole('button', { name: 'Drucken', exact: true }), 2, 'left'],
    [page.getByRole('button', { name: 'Monat abschließen …', exact: true }), 3, 'left']]);
  await shot(page, 'schnellstart-10-abschliessen');
  await page.getByRole('button', { name: 'Monat abschließen …', exact: true }).click();
  await page.locator('dialog.dialog').waitFor();
  await clip(page, 'beispiel-abschluss', ['dialog.dialog']);
  await page.locator('dialog.dialog .btn-primary').click();
  await page.waitForTimeout(1500);
  await open(page, base, 'plan', 'table.roster');
  await mark(page, [['.statusbar .status-details', 1]]);
  await clip(page, 'beispiel-abgeschlossen', ['.statusbar']);

  // 11. the corrections file
  await open(page, base, 'fachleute/dateien', '#h-corrections');
  await page.getByRole('button', { name: 'Änderungen als Korrekturdatei exportieren', exact: true }).click();
  await page.locator('section[aria-labelledby="h-corrections"] .alert').waitFor();
  await page.locator('#h-corrections').evaluate((e) => e.scrollIntoView());
  await shot(page, 'beispiel-korrekturdatei-ganz');
  await clip(page, 'beispiel-korrekturdatei', ['#h-corrections', 'section[aria-labelledby="h-corrections"] > p.muted',
    'section[aria-labelledby="h-corrections"] > .toolbar', 'section[aria-labelledby="h-corrections"] > div[aria-live] .alert']);
  // loading a corrections file: the summary before it is saved (cancelled, nothing loaded)
  const twoPeople = (await api(page, 'GET', '/api/dataset')).people.slice(0, 2).map((p) => p.id);
  await page.setInputFiles('#corrections-file', { name: 'korrekturen.json', mimeType: 'application/json',
    buffer: Buffer.from(JSON.stringify({ format: 'dispofold/corrections', version: 2, people: {
      [twoPeople[0]]: { weeklyHours: 30, hoursAccount: 12.5 }, [twoPeople[1]]: { weeklyHours: 'viel' }, E999999: { exclude: true } }, demand: {} })) });
  await page.getByRole('button', { name: 'Korrekturdatei laden', exact: true }).click();
  await page.locator('#corrections-confirm').waitFor();
  await clip(page, 'korrekturdatei-laden', ['#corrections-confirm']);
  await page.locator('#corrections-confirm').getByRole('button', { name: 'Abbrechen' }).click();

  // Ausgeben, Monate with the closed month; open the month again for the screens below
  await open(page, base, 'monate', '#months-table');
  await shot(page, 'daten-monate');
  await clip(page, 'monat-oeffnen', ['#months-table']);
  await page.locator('#months-table [data-reopen]').first().click();
  await page.locator('#months-table [data-close]').first().waitFor({ timeout: 30000 });

  // ---- the screens of every page ----
  // a few gaps on the 12th (duties pinned free) for the views of open demand
  state = await solved(page);
  const freed = state.plan.assignments.filter((a) => a.shiftId && a.date === `${month}-12`).slice(0, 3);
  for (const a of freed) await api(page, 'PUT', `/api/plans/${month}/cells`, { personId: a.personId, date: a.date, shiftId: null, compRest: false, pinned: true });
  const analysis = await api(page, 'GET', `/api/plans/${month}/analysis`);
  const gapArea = analysis.gaps[0]?.areaId;
  const gapDay = analysis.gaps[0]?.from.slice(0, 10);
  const someone = parttime.id;
  await page.evaluate(() => sessionStorage.removeItem('roster-area'));

  // Überblick: the parts of every page
  await open(page, base, 'plan', 'table.roster');
  await mark(page, [['#nav a[data-group="plan"]', 1, 'end'], ['.month-picker', 2, 'left'], ['.page-tabs', 3],
    ['#main h1 + p.page-intro a', 4, 'right'],
    ['.statusbar .info-btn', 5, 'right'], ['#user-role', 6, 'bottom'], ['.theme-toggle', 7, 'bottom']]);
  await shot(page, 'uebersicht');
  await page.locator('.statusbar .with-info .info-btn').first().click();
  await clip(page, 'hilfe', ['.statusbar .plan-headline', '.info-text']);
  await page.keyboard.press('Escape');

  // Dienstplan
  for (const dark of [false, true]) {
    await page.emulateMedia({ colorScheme: dark ? 'dark' : 'light' });
    await open(page, base, 'plan', 'table.roster');
    // in the dark the text of a select stands a pixel higher or lower from run to run: laid out anew, always the same
    if (dark) {
      await page.evaluate(() => document.querySelectorAll('select').forEach((e) => {
        e.style.display = 'none';
        e.getBoundingClientRect();
        e.style.display = '';
      }));
    }
    await shot(page, dark ? 'dienstplan-dunkel' : 'dienstplan');
  }
  await page.emulateMedia({ colorScheme: 'light' });
  await open(page, base, 'plan', 'table.roster');
  await mark(page, [['#area', 1], ['#search', 2], ['#roster-names', 3], ['#main a[href="#/ausgeben"]', 4],
    ['.legend-button', 5], ['tr.sticky-gaps th', 6]]);
  await shot(page, 'dienstplan-teile');
  await page.locator('.legend-button').click();
  await clip(page, 'legende', ['.legend-popover']);
  await page.locator('.legend-button').click();
  const anyCell = page.locator(`button.cell-btn[data-cell="${someone}|${month}-05"]`);
  await anyCell.click();
  await page.locator('.popover').waitFor();
  await clip(page, 'zelle', ['.popover', anyCell]);
  await page.keyboard.press('Escape');
  await open(page, base, 'ausgeben', '#output-print');
  await clip(page, 'ausgabe', ['#main']);
  // the close dialog with open points (the gaps of the 12th): closing only after "Trotzdem abschließen"
  await page.getByRole('button', { name: 'Monat abschließen …', exact: true }).click();
  await page.locator('dialog.dialog #close-anyway').waitFor();
  await clip(page, 'abschluss-offen', ['dialog.dialog']);
  await page.locator('dialog.dialog').getByRole('button', { name: 'Abbrechen', exact: true }).click();
  await open(page, base, 'plan', 'table.roster');
  // the status line with the open duties of the 12th
  await open(page, base, 'plan', 'table.roster');
  await mark(page, [['.statusbar .plan-headline', 1], ['.jump-first button', 2, 'right']]);
  await clip(page, 'statuszeile-offen', ['.statusbar', '.jump-first']);

  // Funktionen with the list of who could be asked at the first gap
  await open(page, base, 'funktionen', 'table.functions');
  await shot(page, 'funktionen');
  const markers = page.locator('table.functions tr.gap-row .gap-marker');
  const count = Math.min(await markers.count(), 60);
  for (let i = 0; i < count; i++) {
    await markers.nth(i).click();
    await page.locator('.popover .candidates[data-loaded]').first().waitFor({ timeout: 30000 });
    if (await page.locator('.popover .candidates li').count() || i === count - 1) break;
    await page.keyboard.press('Escape');
  }
  if (count) await shot(page, 'anfrage');

  // Zeitachse at the first gap
  for (const dark of [false, true]) {
    await page.emulateMedia({ colorScheme: dark ? 'dark' : 'light' });
    await page.evaluate(([a]) => { if (a) sessionStorage.setItem('timeline-area', a); sessionStorage.setItem('timeline-mode', 'day'); }, [gapArea]);
    await page.goto(`${base}/#/zeitachse`);
    await page.locator('.coverage svg').waitFor({ timeout: 30000 });
    if (gapDay) await select(page, '#tl-date', gapDay);
    await page.locator('.b-sch-event:visible, .b-grid-empty:visible').first().waitFor({ timeout: 30000 });
    await page.waitForTimeout(1000);
    await shot(page, dark ? 'zeitachse-dunkel' : 'zeitachse', true);
    if (!dark) {
      await mark(page, [['#tl-area', 1], ['#tl-mode', 2], ['#tl-date', 3], ['.coverage', 4, 'inside'], ['.gap-list', 5]]);
      await shot(page, 'zeitachse-teile', true);
    }
  }
  await page.emulateMedia({ colorScheme: 'light' });

  // Prüfen: the figures of the plan with the list behind a chip, the notes on quality opened with their grouping and
  // filters
  await open(page, base, 'pruefen', '#check-data');
  await page.locator('#check-notes > summary').click();
  await page.locator('#check-figures').evaluate((e) => { e.scrollIntoView(); scrollBy(0, -20); });
  await page.locator('#check-figures button.chip').first().click();
  // the list loads after the click
  await page.locator('.popover .hit-list').filter({ hasNotText: 'Lädt' }).waitFor({ timeout: 30000 });
  await clip(page, 'treffer', ['#check-figures', '.popover']);
  // the picture took the focus from the list: Escape would not close it
  await open(page, base, 'pruefen', '#check-data');
  await page.locator('#check-notes > summary').click();
  await page.locator('#check-quality').evaluate((e) => { e.scrollIntoView(); scrollBy(0, -20); });
  await mark(page, [['#check-group', 1], ['#check-filter-rule', 2, 'bottom'], ['#check-quality .check-subheading', 3]]);
  await shot(page, 'pruefen');
  // The gap table with its candidate popover.
  const ask = page.locator('#check-gaps .candidate-button').first();
  if (await ask.count()) {
    await ask.click();
    await page.locator('.popover .candidates[data-loaded]').first().waitFor({ timeout: 30000 });
    await page.locator('#check-gaps').evaluate((el) => { el.scrollIntoView(); window.scrollBy(0, -20); });
    await shot(page, 'pruefen-bedarf');
  }
  // a finding of the master data check: an area without demand, for the picture only (removed again)
  await master(page, 'POST', '/api/dataset/areas', { id: 'BX', name: 'Beispielbereich', color: null });
  await open(page, base, 'pruefen', '#check-data');
  await page.locator('#check-data').evaluate((el) => el.scrollIntoView());
  await clip(page, 'pruefen-stammdaten', ['#check-data']);
  await master(page, 'DELETE', '/api/dataset/areas/BX?confirm=true');

  await open(page, base, 'fairness', '.spread svg');
  await shot(page, 'fairness');

  // Eingaben
  await open(page, base, 'eingaben', '#inputs-filter');
  // one person with entries in all three lists, so that everything fits on the screen
  const period = await api(page, 'GET', `/api/periods/${month}`);
  const has = (list, id) => period[list].some((x) => x.personId === id);
  const filled = dataset.people.find((p) => has('absences', p.id) && has('wishes', p.id) && has('fixed', p.id))
    ?? dataset.people.find((p) => has('fixed', p.id)) ?? dataset.people[0];
  await select(page, '#inputs-filter', filled.id);
  await mark(page, [['#inputs-filter', 1], ['#h-absences', 2], ['#h-free', 3], ['#h-wishes', 4], ['#h-fixed', 5]]);
  // the whole page: the Vorgaben may end below the window
  await shot(page, 'eingaben', true);

  // Personen: the person page, its parts and the form
  await open(page, base, `person/${encodeURIComponent(someone)}`, '.hits-day, .alert');
  await shot(page, 'person');
  await page.locator('#h-why').evaluate((e) => e.scrollIntoView());
  await clip(page, 'person-warum', ['#h-why', page.locator('section[aria-labelledby="h-why"] .hits-day').nth(2)]);
  // the form of someone with restrictions and family rules
  const rich = dataset.people.find((p) => p.familyRules?.length && dataset.restrictions.some((r) => r.personId === p.id)) ?? parttime;
  await open(page, base, `person/${encodeURIComponent(rich.id)}`, '#person-form');
  await clip(page, 'person-bearbeiten', ['#h-edit', '#person-form']);

  // Stammdaten
  await open(page, base, 'stammdaten', '[data-table="shifts"]');
  await shot(page, 'stammdaten');
  await mark(page, [['[data-new="areas"]', 1, 'right'], ['#filter-areas', 2], ['[data-table="areas"] tbody tr:first-child button', 3, 'left']]);
  await shot(page, 'stammdaten-teile');
  // the order of an area's people: the form with the proposal from the history and one group of two, then the table with
  // one area preferred and one strict; both orders go again, so that the plan and the later pictures stay as they are
  const order = async (areaId, change) => {
    await page.locator(`[data-priority="${areaId}"]`).click();
    await change(page.locator(`[data-priority-form="${areaId}"]`));
    await page.locator('[data-priority-form] button[type=submit]').click();
    await page.locator('[data-priority-form]').waitFor({ state: 'detached' });
  };
  const listed = '[data-priority-list] tbody tr';
  const next = bySize[1].id;
  await order(small, async (form) => {
    await form.locator('[data-priority-propose]').click();
    await page.locator(listed).nth(2).locator('[data-control="up"]').click();
    await mark(page, [[`${listed}:first-child [data-control="place"]`, 1], ['[data-priority-propose]', 2], ['[data-priority-form] fieldset', 3]]);
    await clip(page, 'stammdaten-vorrang', [form]);
  });
  await order(next, async (form) => {
    await form.locator('[data-priority-propose]').click();
    await form.locator('input[name="priority-mode"][value="HARD"]').check();
  });
  await clip(page, 'stammdaten-vorrang-tabelle', ['section:has([data-table="areas"]) h2', '[data-table="areas"]']);
  for (const id of [small, next]) {
    await order(id, async (form) => {
      await form.locator('[data-priority-clear]').click();
      await form.locator('input[name="priority-mode"][value="SOFT"]').check();
    });
  }
  await page.locator('[data-table="shifts"] tbody tr').first().locator('button', { hasText: 'Bearbeiten' }).click();
  await page.locator('tr.edit-row').waitFor();
  await clip(page, 'stammdaten-schicht', ['section:has([data-table="shifts"]) h2', 'tr.edit-row']);
  await page.locator('tr.edit-row').getByRole('button', { name: 'Abbrechen', exact: true }).click();
  await page.fill('#filter-demand', areaName(large));
  await page.locator('[data-table="demand"]').evaluate((e) => e.scrollIntoView());
  await clip(page, 'stammdaten-bedarf', ['section:has([data-table="demand"]) h2', '[data-table="demand"]']);

  // Regeln
  await open(page, base, 'regeln', '#h-goals');
  await shot(page, 'regeln');
  await mark(page, [['fieldset.night', 1], ['.goal[data-group="blocks"] fieldset.importance', 2], ['.save-bar', 3]]);
  await shot(page, 'regeln-teile');
  await page.locator('#h-law').evaluate((e) => e.scrollIntoView());
  await page.locator('section[aria-labelledby="h-law"]').getByRole('button', { name: 'Ändern', exact: true }).click();
  // at the end of the page the sticky save bar stands below the section instead of over its last fields
  await page.evaluate(() => window.scrollTo(0, document.documentElement.scrollHeight));
  await clip(page, 'regeln-gesetz', ['section[aria-labelledby="h-law"]']);
  await open(page, base, 'regeln', '#h-goals');
  await page.locator('details#rules-advanced > summary').click();
  await page.locator('.rule-row').first().evaluate((e) => e.scrollIntoView({ block: 'center' }));
  await shot(page, 'regeln-erweitert');

  // Daten übernehmen with a dataset file: the step bar and Weiter after loading, the preview keeping changes in the
  // step Übernehmen, the question before replacing them, an error list
  await open(page, base, 'uebernehmen/datei/laden', '#dataset-file');
  const exported = await page.evaluate(async () => (await fetch('/api/dataset/export')).text());
  const good = join(work, 'datensatz.json');
  writeFileSync(good, exported);
  const broken = JSON.parse(exported);
  broken.people[0].weeklyHours = 0;
  broken.demand[0].areaId = 'XX';
  const bad = join(work, 'datensatz-fehler.json');
  writeFileSync(bad, JSON.stringify(broken));
  // the file loaded, then Weiter to Ergebnis and to Übernehmen (the file stays between the steps of the page)
  const load = async (file) => {
    await open(page, base, 'uebernehmen/datei/laden', '#dataset-file');
    await page.setInputFiles('#dataset-file', file);
    await page.locator('#dataset-read-result').waitFor({ timeout: 30000 });
  };
  const toTake = async () => {
    await page.locator('#take-over-next').click();
    await page.locator('#dataset-result').waitFor({ timeout: 30000 });
    await page.locator('#take-over-next').click();
    await page.locator('#take-over-run').waitFor({ timeout: 30000 });
  };
  await load(good);
  await mark(page, [['#take-over-steps', 1], ['#take-over-nav', 2, 'top']]);
  await shot(page, 'daten');
  await toTake();
  await page.locator('#take-over-keep').check();
  await page.locator('#take-over-preview .alert').waitFor({ timeout: 30000 });
  await clip(page, 'daten-vorschau', ['#take-over-preview']);
  await page.locator('#take-over-keep').uncheck();
  await page.locator('#take-over-run').click();
  await page.locator('#take-over-result .alert[role=alert]').first().waitFor({ timeout: 30000 });
  await clip(page, 'daten-rueckfrage', ['#take-over-result .alert[role=alert]']);
  await page.locator('#take-over-result .alert[role=alert]').getByRole('button', { name: 'Abbrechen', exact: true }).click();
  await load(bad);
  await toTake();
  // kept changes are preset, and without their preview (a file with errors has none) the button stays off
  await page.locator('#take-over-keep').uncheck();
  await page.locator('#take-over-run').click();
  await page.locator('#main .alert-error').first().waitFor({ timeout: 30000 });
  await clip(page, 'daten-fehler', ['#main .alert-error']);
  await open(page, base, 'fachleute/dateien', '#h-anonymize');
  await page.locator('section[aria-labelledby="h-anonymize"] button.btn').first().click();
  await page.locator('section[aria-labelledby="h-anonymize"] .alert').waitFor({ timeout: 30000 });
  await page.locator('#h-anonymize').evaluate((e) => e.scrollIntoView());
  await clip(page, 'daten-pseudonym', ['section[aria-labelledby="h-anonymize"]']);

  // print layouts: the PDF of the browser, first page as an image
  for (const [view, ready] of [['plan', 'table.roster'], ['funktionen', 'table.functions']]) {
    await open(page, base, view, ready);
    await page.emulateMedia({ media: 'print' });
    const pdf = join(work, `${view}.pdf`);
    await page.pdf({ path: pdf, preferCSSPageSize: true, printBackground: true });
    await page.emulateMedia({ media: 'screen' });
    const target = await file(view === 'plan' ? 'druck-dienstplan' : 'druck-funktionen');
    const r = spawnSync('pdftoppm', ['-png', '-r', '110', '-f', '1', '-l', '1', '-singlefile', pdf, target.slice(0, -4)]);
    if (r.status !== 0) throw new Error(`pdftoppm: ${r.stderr}`);
  }

  // the person who is no longer taken over from the source: switch, note and the list of people (switched back after)
  await open(page, base, `person/${encodeURIComponent(holidayPerson.id)}`, '#f-excluded');
  await page.locator('#f-excluded').check();
  await page.waitForTimeout(1500);
  await open(page, base, `person/${encodeURIComponent(holidayPerson.id)}`, '#f-excluded');
  await page.locator('#h-source').evaluate((e) => { e.scrollIntoView(); scrollBy(0, -20); });
  await mark(page, [['#f-excluded', 1, 'left']]);
  await clip(page, 'person-ausschluss', ['section[aria-labelledby="h-source"]']);
  await open(page, base, 'person', '[data-table="people"]');
  await page.fill('#person-search', holidayPerson.lastName);
  await page.waitForTimeout(600);
  await page.fill('#person-search', '');
  await page.waitForTimeout(600);
  const row = page.locator('[data-table="people"] tbody tr', { hasText: holidayPerson.lastName }).first();
  await row.scrollIntoViewIfNeeded();
  await page.evaluate(() => scrollTo(0, 0));
  await mark(page, [['#person-search', 1], [page.getByRole('link', { name: 'Person anlegen', exact: true }).or(page.getByRole('button', { name: 'Person anlegen', exact: true })), 2, 'right'],
    [page.getByText(/^\d+ Personen/), 3], ['[data-table="people"] .badge', 4, 'right']]);
  await shot(page, 'personen');
  await open(page, base, `person/${encodeURIComponent(holidayPerson.id)}`, '#f-excluded');
  await page.locator('#f-excluded').uncheck();
  await page.waitForTimeout(1500);

  // Updates: the notice of a new version and its dialog (the answer of the release check given here)
  await page.route('**/api/release', (r) => r.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({
    current: '0.16.1', available: { version: '0.17.0', title: 'Dispofold 0.17.0',
      notes: 'Neu\n- Beispieltext der Release-Notizen\n- Kleinere Korrekturen', url: 'https://github.com/mschabhuettl/dispofold/releases' } }) }));
  await page.reload();
  await page.locator('#banner :is(button, a)').first().waitFor({ timeout: 30000 });
  await clip(page, 'version-hinweis', ['#banner']);
  await page.locator('#banner button', { hasText: 'Was ist neu?' }).click();
  await page.locator('dialog.release-dialog').waitFor();
  await clip(page, 'version-dialog', ['dialog.release-dialog']);
  await page.keyboard.press('Escape');
  await page.unroute('**/api/release');

  // the role "nur lesen"
  const viewer = await newPage(origin);
  await login(viewer, base, viewerUser, viewerPassword);
  await open(viewer, base, 'plan', 'table.roster');
  await mark(viewer, [['#nav a[data-group="plan"]', 1, 'end'], ['#user-role', 2, 'bottom'],
    ['button[data-print]', 3]]);
  await shot(viewer, 'nur-lesen');
  await viewer.context().close();

  await masterdataPictures(page, await api(page, 'GET', '/api/dataset'));
  await page.context().close();
}

// ---------------------------------------------------------------------------------------------------------------
// 2. desktop phase: the dev server in desktop mode

async function startDevServer(env) {
  const port = await new Promise((done) => {
    const s = createServer().listen(0, () => { const p = s.address().port; s.close(() => done(p)); });
  });
  const server = spawn(process.execPath, [join(root, 'scripts', 'dev-server.mjs'), String(port)], {
    stdio: ['ignore', 'pipe', 'inherit'], env: { ...process.env, ...env } });
  await new Promise((done) => server.stdout.on('data', (d) => { if (String(d).includes('dev server on')) done(); }));
  return { origin: `http://localhost:${port}`, server };
}

/**
 * A page of the program window itself (desktop-shell/pages, served by the window process under /__shell/): the files
 * from the repository, /__shell/state answered with the given state, nothing else reachable.
 */
async function shellPage(name, state, viewport) {
  const pages = join(root, '..', 'desktop-shell', 'pages');
  const assets = { 'icon.svg': join(root, '..', 'branding', 'icon.svg'),
    'fonts/plex-400.woff2': join(root, 'public', 'fonts', 'ibm-plex-sans-latin-400-normal.woff2'),
    'fonts/plex-600.woff2': join(root, 'public', 'fonts', 'ibm-plex-sans-latin-600-normal.woff2') };
  const types = { html: 'text/html; charset=utf-8', js: 'text/javascript', css: 'text/css', svg: 'image/svg+xml', woff2: 'font/woff2' };
  const context = await browser.newContext({ viewport, locale: 'de-DE', colorScheme: 'light', reducedMotion: 'reduce' });
  await context.route('**/*', (route) => {
    const url = new URL(route.request().url());
    const asset = url.pathname.replace(/^\/__shell\//, '');
    if (url.origin !== 'http://dispofold.localhost' || asset === url.pathname) {
      external.push(url.href);
      return route.abort();
    }
    if (asset === 'state') return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(state) });
    const path = assets[asset] ?? join(pages, /\.\w+$/.test(asset) ? asset : `${asset}.html`);
    return route.fulfill({ status: 200, contentType: types[path.split('.').pop()], body: readFileSync(path) });
  });
  const page = await context.newPage();
  await page.goto(`http://dispofold.localhost/__shell/${name}`);
  await page.waitForTimeout(800);
  return page;
}

async function desktopPhase() {
  // the window process: the password on the first start and the small window of the browser front end (Linux)
  let page = await shellPage('unlock', { phase: 'needPassword', firstStart: true }, { width: 1000, height: 640 });
  await clip(page, 'desktop-passwort', ['main.card']);
  await page.context().close();
  page = await shellPage('running', {}, { width: 420, height: 260 });
  await shot(page, 'desktop-laeuft');
  await page.context().close();
  // first start: the question whether to look for new versions
  const ask = await startDevServer({ MOCK_DESKTOP: '1', MOCK_FRONTEND: 'window', MOCK_UPDATE_ASK: '1' });
  try {
    const page = await newPage(ask.origin);
    page.removeAllListeners('dialog');
    await page.goto(`${ask.origin}/#/plan`);
    await page.locator('dialog#update-consent').waitFor({ timeout: 30000 });
    await clip(page, 'desktop-frage', ['dialog#update-consent']);
    await page.context().close();
  } finally { ask.server.kill(); }
  // an update source that offers a new version: the notice with "Jetzt installieren" and the Updates page
  const offer = await startDevServer({ MOCK_DESKTOP: '1', MOCK_FRONTEND: 'window', MOCK_UPDATE_SOURCE: 'https://updates.example.invalid/dispofold' });
  try {
    const page = await newPage(offer.origin);
    await page.goto(`${offer.origin}/#/plan`);
    await page.locator('#banner button', { hasText: 'Was ist neu?' }).waitFor({ timeout: 30000 });
    await page.locator('#banner button', { hasText: 'Was ist neu?' }).click();
    await page.locator('dialog.release-dialog').waitFor();
    await clip(page, 'desktop-version', ['dialog.release-dialog']);
    await page.keyboard.press('Escape');
    await open(page, offer.origin, 'einstellungen', '.settings');
    await page.getByRole('button', { name: 'Jetzt suchen', exact: true }).click();
    await page.locator('.settings .alert').first().waitFor({ timeout: 30000 });
    await mark(page, [['#update-source', 1], ['#update-on-start', 2, 'left'], [page.getByRole('button', { name: 'Jetzt suchen', exact: true }), 3, 'right'],
      ['.settings .alert', 4], ['#update-file', 5]]);
    await shot(page, 'updates', true);
    await page.context().close();
  } finally { offer.server.kill(); }
}

/**
 * The page Sicherung (docs/anleitung/sicherung.md) on the dev server in desktop mode: a backup made and checked with
 * its password (summary), the restore with its confirmation, the restored result, and the open outcome when the
 * connection breaks off. The mock answers; no container.
 */
async function backupPictures() {
  const PASSWORD = 'ein langer Satz als Passwort';
  // a fixed time of the backup, the one the guide names (sicherung.md): the pictures do not change with the day of the run
  const mock = await startDevServer({ MOCK_DESKTOP: '1', MOCK_FRONTEND: 'window', MOCK_BACKUP_TIME: '2027-01-31T16:45:00Z' });
  try {
    const page = await newPage(mock.origin);
    await page.goto(`${mock.origin}/#/plan`);
    await page.evaluate(() => fetch('/api/import/demo', { method: 'POST' }));
    const backup = join(work, 'Dispofold-Sicherung-2027-01-31-1645Z.dfsicherung');
    const show = async () => {
      await open(page, mock.origin, 'fachleute/sicherung', '#backup-create');
      await page.reload();
      await page.locator('#backup-create').waitFor();
    };
    await show();
    await page.fill('#backup-password', PASSWORD);
    await page.fill('#backup-password-repeat', PASSWORD);
    const download = page.waitForEvent('download');
    await page.click('#backup-create');
    await (await download).saveAs(backup);
    // the page counts the backup only once the program window says that the file is saved; here nobody else says it
    await page.evaluate((name) => window.dispatchEvent(new CustomEvent('dispofold-download', { detail: { name, folder: 'Downloads' } })), basename(backup));
    await page.locator('#backup-create-status .alert:not(.alert-error)').waitFor();
    const checkIt = async () => {
      await page.setInputFiles('#backup-file', backup);
      await page.fill('#backup-check-password', PASSWORD);
      await page.click('#backup-check');
      await page.locator('#backup-summary').waitFor();
    };
    await checkIt();
    await clip(page, 'sicherung-pruefen', ['#backup-check-status', '#backup-summary']);
    await page.check('#backup-restore-confirm');
    await clip(page, 'sicherung-wiederherstellen', ['#backup-restore']);
    await page.click('#backup-restore-run');
    await page.locator('#backup-restored').waitFor();
    await clip(page, 'sicherung-wiederhergestellt', ['#backup-restored']);
    // the connection breaks off while the data are replaced: the outcome is open
    await show();
    await checkIt();
    await page.check('#backup-restore-confirm');
    await page.route('**/api/backup/restore', (r) => r.abort());
    await page.click('#backup-restore-run');
    await page.locator('#backup-restore-unknown').waitFor();
    await clip(page, 'sicherung-offen', ['#backup-restore-unknown']);
    await page.context().close();
  } finally { mock.server.kill(); }
}

/**
 * Stammdaten with a resting shift, and with demand for the day after in the form (docs/anleitung/stammdaten.md): the last
 * pictures of the server phase, since both would change the plans of the others.
 */
async function masterdataPictures(page, dataset) {
  const { areas, shifts, demand } = dataset;
  const nameOf = (id) => areas.find((a) => a.id === id).name;
  await open(page, base, 'stammdaten', '[data-table="shifts"]');
  await page.locator('[data-table="shifts"]').getByRole('button', { name: `Schicht ${shifts.find((s) => s.id === 'AN-S').code} ruhen lassen`, exact: true }).click();
  await page.locator('[data-table="shifts"] tr[data-row="AN-S"] .badge').waitFor({ timeout: 30000 });
  await page.fill('#filter-shifts', nameOf('AN'));
  await clip(page, 'stammdaten-ruht', ['section:has([data-table="shifts"]) h2', '[data-table="shifts"]']);
  // the night of the working days as in the example of the guide: until 05:00, then one rule for the morning after
  const night = demand.find((d) => d.areaId === 'DR' && d.days?.includes('MON') && d.from.startsWith('21:00'));
  const morning = demand.find((d) => d.areaId === 'DR' && d.days?.includes('MON') && d.from.startsWith('00:00'));
  await master(page, 'PUT', `/api/dataset/demand/${demand.indexOf(night)}`, { ...night, to: '05:00:00' });
  const { key } = await master(page, 'POST', '/api/dataset/demand', { ...night, from: '05:00:00', to: '07:00:00', min: 2, max: 4, nextDay: true });
  await master(page, 'DELETE', `/api/dataset/demand/${demand.indexOf(morning)}`);
  await open(page, base, 'stammdaten', '[data-table="demand"]');
  await page.fill('#filter-demand', nameOf('DR'));
  await page.locator(`[data-table="demand"] tr[data-row="${Number(key) - 1}"] button`, { hasText: 'Bearbeiten' }).click();
  await clip(page, 'stammdaten-folgetag', ['section:has([data-table="demand"]) h2', 'tr.edit-row']);
}

try {
  if (process.env.PHASE !== 'desktop') await serverPhase();
  if (process.env.PHASE !== 'server') { await desktopPhase(); await backupPictures(); }
} finally {
  await browser.close();
  rmSync(work, { recursive: true, force: true });
}
if (external.length) {
  console.error('requests to other hosts (blocked):', [...new Set(external)]);
  process.exit(1);
}
if (mismatches.length) {
  console.error('the guide names what this run did not show (pictures taken, text to change):', mismatches);
  process.exitCode = 1;
}
console.log('no requests to other hosts');
// the Python that shrinks the pictures needs Pillow: PYTHON=<python with Pillow> (e.g. a virtual environment's) names it
const python = process.env.PYTHON || 'python3';
if (spawnSync(python, ['-c', 'import PIL'], { stdio: 'ignore' }).status !== 0) {
  console.error(`${python} has no Pillow: the pictures are taken but not shrunk. Install it (pip install pillow) or name a Python that has it (PYTHON=.venv/bin/python).`);
  process.exit(1);
}
const optimize = spawnSync(python, [join(root, '..', 'scripts', 'optimize-png.py'), ...saved], { stdio: 'inherit' });
if (optimize.status !== 0) process.exit(1);
