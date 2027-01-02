// Playwright check of the accessibility: axe-core (rules for WCAG 2.1 A and AA) on every view, with its dialogs, lists
// and forms open, in the light and the dark design, in print and at phone width, for planners and viewers, on the
// server and in the desktop program. All folds of a page are open. Prints every violation as a table (view, rule,
// impact, elements, example) and ends with 1 for a serious or critical one that is not in a11y-known.json, and for an
// entry there that matches nothing any more. Entry: rule, view, element (a regular expression for the
// selector of every element it is about), reason (why it stays for now), fix (what would solve it).
// Before the views it shows that it finds something: an image without alternative text, put into the login page.
// axe finds about a third of the possible problems; the keyboard is in check-a11y-keyboard.mjs, a screen reader in none.
// Demo data of the dev server (mock API), fixed clock.
//   npm run build && node scripts/check-a11y.mjs     (Chromium via `npx playwright install chromium`)
// ONLY=<regular expression>: only the views whose name matches it (entries that match nothing are then not reported).
import { spawn } from 'node:child_process';
import { mkdtempSync, readFileSync, rmSync } from 'node:fs';
import { createServer } from 'node:net';
import { tmpdir } from 'node:os';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { launchBrowser } from './browser.mjs';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
const month = '2027-01';
const axe = readFileSync(join(root, 'node_modules', 'axe-core', 'axe.min.js'), 'utf8');
const known = JSON.parse(readFileSync(join(root, 'scripts', 'a11y-known.json'), 'utf8'));
const only = process.env.ONLY ?? '';
const FIXTURE = 'small-dataset-2027-01.synthetic.json'; // 20 people: the whole page stays small, and its kinds of parts the same
const TAGS = ['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa'];
const PASSWORD = 'ein langer Satz als Passwort';
const work = mkdtempSync(join(tmpdir(), 'check-a11y-'));

let failed = false;
const check = (name, ok, detail = '') => {
  console.log(`${ok ? 'ok  ' : 'FAIL'} ${name}${detail ? `: ${detail}` : ''}`);
  if (!ok) failed = true;
};

const servers = [];
async function startServer(env = {}) {
  const port = await new Promise((resolve) => {
    const s = createServer().listen(0, () => { const p = s.address().port; s.close(() => resolve(p)); });
  });
  const server = spawn(process.execPath, [join(root, 'scripts', 'dev-server.mjs'), String(port)], { stdio: ['ignore', 'pipe', 'inherit'], env: { ...process.env, ...env } });
  servers.push(server);
  await new Promise((resolve) => server.stdout.on('data', (d) => { if (String(d).includes('dev server on')) resolve(); }));
  return `http://localhost:${port}`;
}

const browser = await launchBrowser();

async function newPage({ width = 1360, height = 900, before = null } = {}) {
  const context = await browser.newContext({ locale: 'de-DE', timezoneId: 'Europe/Vienna', viewport: { width, height }, colorScheme: 'light', reducedMotion: 'reduce' });
  await context.addInitScript((m) => { if (!sessionStorage.getItem('month')) sessionStorage.setItem('month', m); }, month);
  if (before) await context.addInitScript(before);
  const page = await context.newPage();
  // the month has not begun: the pages offer the same on every day of the run
  await page.clock.setFixedTime(new Date('2026-12-15T12:00:00'));
  page.on('pageerror', (e) => check('no page error', false, e.message));
  page.on('dialog', () => {}); // a question stays open
  return page;
}

async function login(page, base, user) {
  await page.goto(`${base}/login.html`);
  await page.fill('#j_username', user);
  await page.fill('#j_password', 'x');
  await Promise.all([page.waitForURL((u) => !u.pathname.endsWith('login.html')), page.click('button[type=submit]')]);
  await page.locator('#nav a').first().waitFor();
}

const openFolds = (page) => page.evaluate(() => { for (const d of document.querySelectorAll('details')) d.open = true; });
/** Opens a page anew, with its folds, and waits until the view is drawn. */
async function open(page, base, hash, ready = '#main h1') {
  await page.goto(`${base}/#/${hash}`);
  await page.reload();
  await page.locator(ready).first().waitFor({ timeout: 30000 });
  if (await page.locator('#main > .alert-error').count()) check(`${hash} opens`, false, await page.locator('#main > .alert-error').innerText());
  await openFolds(page);
  await page.waitForTimeout(300);
}

const violations = []; // { view, rule, impact, count, example, targets, text }
const undecided = new Map(); // rule -> elements axe could not decide on
let scans = 0;

/** The violations of the page as it is now, or of one element of it; only the colours when asked. */
async function run(page, { within = null, colours = false } = {}) {
  await openFolds(page);
  await page.waitForTimeout(150);
  await page.evaluate(axe);
  return page.evaluate(([sel, runOnly]) => window.axe.run(sel ?? document, { runOnly, resultTypes: ['violations', 'incomplete'] })
    .then((r) => ({
      violations: r.violations.map((v) => ({ rule: v.id, impact: v.impact, count: v.nodes.length, example: v.nodes[0].target.join(' '), targets: v.nodes.map((n) => n.target.join(' ')),
        text: [...v.nodes[0].any, ...v.nodes[0].all, ...v.nodes[0].none].map((c) => c.message).join('; ') })),
      incomplete: r.incomplete.map((v) => ({ rule: v.id, count: v.nodes.length })),
    })), [within, colours ? { type: 'rule', values: ['color-contrast'] } : { type: 'tag', values: TAGS }]);
}

/**
 * Scans the page under a name, or what is open over it (within: the page below was scanned before). In the dark design
 * only the contrast: everything else is the same there. Print has only the light one.
 */
async function scan(page, view, { within = null, designs = ['light', 'dark'] } = {}) {
  if (!RegExp(only).test(view)) return;
  for (const design of designs) {
    await page.evaluate((d) => { document.documentElement.dataset.theme = d; }, design);
    const found = await run(page, { within, colours: design === 'dark' });
    scans++;
    const name = design === 'dark' ? `${view} (dunkel)` : view;
    for (const v of found.violations) violations.push({ view: name, ...v });
    for (const v of found.incomplete) undecided.set(v.rule, (undecided.get(v.rule) ?? 0) + v.count);
  }
  await page.evaluate(() => { document.documentElement.dataset.theme = 'light'; });
}

const button = (scope, name) => scope.getByRole('button', { name, exact: true });

async function plannerViews(base) {
  const page = await newPage();
  await page.goto(`${base}/login.html`);
  // the check finds something at all
  await page.evaluate(() => document.querySelector('main').append(Object.assign(document.createElement('img'), { src: 'favicon.svg', id: 'inserted' })));
  const inserted = await run(page);
  check('an image without alternative text is found', inserted.violations.some((v) => v.rule === 'image-alt' && v.impact === 'critical' && v.example === '#inserted'),
    inserted.violations.map((v) => v.rule).join(' '));
  await page.goto(`${base}/login.html?error=1`);
  await scan(page, 'Anmelden mit Fehler');
  await login(page, base, 'planung');

  await open(page, base, 'plan', 'table.roster');
  await scan(page, 'Dienstplan ohne Plan');
  await open(page, base, 'pruefen', '#check-data');
  await scan(page, 'Prüfen ohne Plan');
  await open(page, base, 'plan', 'table.roster');
  await button(page, 'Planen').click();
  await page.locator('.statusbar', { hasText: 'Planung läuft' }).waitFor();
  await scan(page, 'Dienstplan, Planung läuft');
  for (const end = Date.now() + 60000; await page.evaluate(async (m) => (await (await fetch(`/api/plans/${m}`)).json()).solving, month);) {
    if (Date.now() > end) throw new Error('the plan run did not end within 60 s');
    await page.waitForTimeout(500);
  }

  // gaps (duties taken out) and a duty on a day of absence
  const personId = await page.evaluate(async (m) => {
    const json = { 'Content-Type': 'application/json' };
    const { plan } = await (await fetch(`/api/plans/${m}`)).json();
    const duties = plan.assignments.filter((a) => a.shiftId && !a.pinned);
    for (const a of duties.slice(1, 4)) await fetch(`/api/plans/${m}/cells`, { method: 'PUT', headers: json, body: JSON.stringify({ ...a, shiftId: null, pinned: true }) });
    const { absenceTypes } = await (await fetch('/api/dataset')).json();
    const period = await (await fetch(`/api/periods/${m}`)).json();
    period.absences = [...period.absences, { personId: duties[0].personId, date: duties[0].date, typeCode: absenceTypes[0].code }];
    const res = await fetch(`/api/periods/${m}`, { method: 'PUT', headers: json, body: JSON.stringify(period) });
    if (!res.ok) throw new Error(`periods: ${res.status} ${await res.text()}`);
    return duties[0].personId;
  }, month);

  await open(page, base, 'plan', 'table.roster');
  await scan(page, 'Dienstplan');
  await page.locator('button[aria-controls="plan-menu"]').click();
  await scan(page, 'Dienstplan, Menü Plan', { within: '.menu' });
  await page.keyboard.press('Escape');
  await page.locator('.legend-button').click();
  await scan(page, 'Dienstplan, Legende', { within: '.popover' });
  await page.keyboard.press('Escape');
  await page.locator('button.cell-btn.cell-shift').first().click();
  await scan(page, 'Dienstplan, Zelle', { within: '.popover' });
  await button(page.locator('.popover'), 'Abwesenheit eintragen …').click();
  await page.locator('dialog[open]').waitFor();
  await scan(page, 'Dienstplan, Abwesenheit eintragen', { within: 'dialog[open]' });
  await page.keyboard.press('Escape');
  await page.locator('button.gap-btn').first().click();
  await page.locator('.popover .candidates[data-loaded]').first().waitFor();
  await scan(page, 'Dienstplan, Wer kann einspringen', { within: '.popover' });
  await page.keyboard.press('Escape');
  await button(page, 'Planen').click();
  await page.locator('dialog[open] .solve-modes').waitFor();
  await scan(page, 'Dienstplan, Frage vor dem Planen', { within: 'dialog[open]' });
  await page.keyboard.press('Escape');
  await button(page, 'Wünsche ansehen').click();
  await page.locator('dialog.wish-overview').waitFor();
  await scan(page, 'Dienstplan, Wünsche ansehen', { within: 'dialog[open]' });
  await page.keyboard.press('Escape');
  await page.locator('button[aria-controls="plan-menu"]').click();
  await button(page, 'Fixierungen lösen').click();
  await page.locator('dialog.question').waitFor();
  await scan(page, 'Dienstplan, Rückfrage', { within: 'dialog[open]' });
  await page.keyboard.press('Escape');
  await page.locator('.statusbar .info-btn').first().click();
  await scan(page, 'Dienstplan, Hilfe offen', { within: '.info-text' });

  await open(page, base, 'funktionen', 'table.functions');
  await scan(page, 'Plan nach Funktion');
  await page.locator('table.functions tr.gap-row .gap-marker').first().click();
  await page.locator('.popover .candidates[data-loaded]').first().waitFor();
  await scan(page, 'Plan nach Funktion, Wer kann einspringen', { within: '.popover' });
  await open(page, base, 'zeitachse', '.coverage svg');
  await page.locator('.b-sch-event:visible, .b-grid-empty:visible').first().waitFor();
  await scan(page, 'Zeitachse');

  await open(page, base, 'eingaben', '#inputs-filter');
  await scan(page, 'Eingaben');
  // the mock API knows no rule violation: one added to its answers
  const violation = { constraintId: 'absence', level: 'HARD', score: -1, date: `${month}-12`, personId, text: 'Dienst trotz Abwesenheit.' };
  await page.route(`**/api/plans/${month}/problems`, async (r) => r.fulfill({ json: [...await (await r.fetch()).json(), violation] }));
  await page.route(`**/api/plans/${month}/analysis`, async (r) => {
    const a = await (await r.fetch()).json();
    return r.fulfill({ json: { ...a, hardViolations: 1, constraints: [...a.constraints.filter((c) => c.id !== 'absence'), { id: 'absence', level: 'HARD', weight: 1, score: -1, matches: 1 }] } });
  });
  await open(page, base, 'pruefen', '#check-problems');
  await scan(page, 'Prüfen');
  await page.locator('#check-figures .chip').first().click();
  await page.locator('.popover .hit-list').filter({ hasNotText: 'Lädt' }).waitFor();
  await scan(page, 'Prüfen, Treffer einer Regel', { within: '.popover' });
  await page.unrouteAll();
  await open(page, base, 'fairness', '.spread svg');
  await scan(page, 'Fairness');

  await open(page, base, 'ausgeben', '#output-print');
  await scan(page, 'Ausgeben');
  await button(page, 'Monat abschließen …').click();
  await page.locator('dialog[open]').waitFor();
  await scan(page, 'Ausgeben, Monat abschließen', { within: 'dialog[open]' });
  await page.keyboard.press('Escape');
  await open(page, base, 'monate', '#months-table');
  await scan(page, 'Monate');

  await open(page, base, 'person', '[data-table="people"]');
  await scan(page, 'Personen');
  await open(page, base, `person/${encodeURIComponent(personId)}`, '#person-form');
  await scan(page, 'Person');
  await open(page, base, 'person/neu', '#person-form');
  await scan(page, 'Person anlegen');
  await open(page, base, 'bereiche', '#main table');
  await scan(page, 'Bereiche der Personen');

  await open(page, base, 'stammdaten', '[data-table="shifts"]');
  await scan(page, 'Stammdaten');
  for (const table of ['areas', 'shifts', 'demand']) {
    await page.locator(`[data-table="${table}"] tbody tr[data-row]`).first().locator('button', { hasText: 'Bearbeiten' }).click();
    await page.locator('tr.edit-row').waitFor();
    await scan(page, `Stammdaten, Formular ${table}`);
    await button(page.locator('tr.edit-row'), 'Abbrechen').click();
  }
  await page.locator('[data-priority]').first().click();
  await page.locator('[data-priority-propose]').click();
  await scan(page, 'Stammdaten, Vorrang');
  await button(page.locator('tr.edit-row'), 'Abbrechen').click(); // typed input would be asked about

  await open(page, base, 'regeln', '#h-goals');
  await button(page.locator('section[aria-labelledby="h-law"]'), 'Ändern').click();
  await scan(page, 'Regeln');
  await open(page, base, 'einstellungen', '#main h1');
  await scan(page, 'Einstellungen');
  await open(page, base, 'erweiterungen', '#main h1');
  await scan(page, 'Erweiterungen');
  await open(page, base, 'fachleute/planung', '#main h1');
  await scan(page, 'Für Fachleute, Planung');
  await open(page, base, 'fachleute/dateien', '#h-corrections');
  await scan(page, 'Für Fachleute, Dateien');
  await open(page, base, 'anleitung', '#main h1');
  await scan(page, 'Anleitung');
  await open(page, base, 'anleitung/plan-bearbeiten', '#main h1');
  await scan(page, 'Anleitung, Plan bearbeiten');
  await open(page, base, 'aenderungen', '#main h1');
  await scan(page, 'Alle Änderungen');

  await open(page, base, 'uebernehmen', '#main h1');
  await scan(page, 'Daten übernehmen');
  await open(page, base, 'uebernehmen/datei/laden', '#dataset-file');
  await page.setInputFiles('#dataset-file', join(root, '..', 'tests', 'fixtures', 'synthetic', FIXTURE));
  await page.locator('#dataset-read-result').waitFor();
  await scan(page, 'Daten übernehmen, Datei geladen');
  await page.locator('#take-over-next').click();
  await page.locator('#dataset-result').waitFor();
  await scan(page, 'Daten übernehmen, Ergebnis');
  await page.locator('#take-over-next').click();
  await page.locator('#take-over-run').waitFor();
  await scan(page, 'Daten übernehmen, Übernehmen');

  // print: the page as the print style sheet shows it
  for (const [view, name] of [['plan', 'Dienstplan'], ['funktionen', 'Plan nach Funktion']]) {
    await open(page, base, view, '.roster-wrap table');
    await page.emulateMedia({ media: 'print' });
    await scan(page, `Druck ${name}`, { designs: ['light'] });
    await page.emulateMedia({ media: 'screen' });
  }

  // phone width, the menu open
  await page.setViewportSize({ width: 390, height: 800 });
  await open(page, base, 'plan', 'table.roster');
  await page.locator('#nav-toggle').click();
  await scan(page, 'Dienstplan am Telefon');
  await page.context().close();

  const viewer = await newPage();
  await login(viewer, base, 'ansicht');
  for (const [hash, name, ready] of [['plan', 'Dienstplan', 'table.roster'], ['fairness', 'Fairness', '.spread svg'], [`person/${encodeURIComponent(personId)}`, 'Person', '#main h1']]) {
    await open(viewer, base, hash, ready);
    await scan(viewer, `Nur lesen, ${name}`);
  }
  await viewer.context().close();
}

async function startViews() {
  const base = await startServer({ MOCK_EMPTY: '1', MOCK_PLUGINS: '1', MOCK_RELEASE: '99.0.0' });
  const page = await newPage();
  await login(page, base, 'planung');
  await page.locator('#empty-start').waitFor();
  await page.locator('#banner button').first().waitFor();
  await scan(page, 'Leerer Start mit Hinweis auf eine Version');
  await page.locator('#banner button', { hasText: 'Was ist neu?' }).click();
  await page.locator('dialog.release-dialog').waitFor();
  await scan(page, 'Neue Version', { within: 'dialog[open]' });
  await page.context().close();
  // a browser that an earlier version used: what is new since then
  const old = await newPage({ before: () => { if (!localStorage.getItem('whats-new-from')) localStorage.setItem('whats-new-from', '0.58.0'); } });
  await login(old, base, 'planung');
  await old.locator('dialog.whats-new').waitFor();
  await scan(old, 'Was ist neu', { within: 'dialog[open]' });
  await old.context().close();
}

async function desktopViews() {
  const asks = await startServer({ MOCK_DESKTOP: '1', MOCK_FRONTEND: 'window', MOCK_FIXTURE: FIXTURE, MOCK_UPDATE_ASK: '1' });
  let page = await newPage();
  await page.goto(`${asks}/#/plan`);
  await page.locator('dialog#update-consent').waitFor();
  await scan(page, 'Programm, Frage nach Updates', { within: 'dialog[open]' });
  await page.context().close();

  const base = await startServer({ MOCK_DESKTOP: '1', MOCK_FRONTEND: 'window', MOCK_FIXTURE: FIXTURE, MOCK_UPDATE_SOURCE: 'https://updates.example.invalid/dispofold' });
  page = await newPage();
  await page.goto(`${base}/#/plan`);
  await open(page, base, 'einstellungen', '.settings');
  await button(page, 'Jetzt suchen').click();
  await page.locator('.settings .alert').first().waitFor();
  await scan(page, 'Programm, Updates');
  await open(page, base, 'fachleute/sicherung', '#backup-create');
  await scan(page, 'Sicherung');
  await page.fill('#backup-password', PASSWORD);
  await page.fill('#backup-password-repeat', PASSWORD);
  const download = page.waitForEvent('download');
  await page.click('#backup-create');
  const file = await download;
  const path = join(work, file.suggestedFilename());
  await file.saveAs(path);
  // the program window says that the file is saved
  await page.evaluate((name) => window.dispatchEvent(new CustomEvent('dispofold-download', { detail: { name, folder: 'Downloads' } })), file.suggestedFilename());
  await page.locator('#backup-create-status .alert:not(.alert-error)').waitFor();
  await page.setInputFiles('#backup-file', path);
  await page.fill('#backup-check-password', PASSWORD);
  await page.click('#backup-check');
  await page.locator('#backup-summary').waitFor();
  await page.check('#backup-restore-confirm');
  await scan(page, 'Sicherung, geprüft und Wiederherstellen');
  await page.context().close();
}

try {
  await plannerViews(await startServer({ MOCK_FIXTURE: FIXTURE }));
  await startViews();
  await desktopViews();
} finally {
  await browser.close();
  for (const s of servers) s.kill();
  rmSync(work, { recursive: true, force: true });
}

const used = new Set();
const isKnown = (v) => {
  const i = known.findIndex((k) => k.rule === v.rule && k.view === v.view && v.targets.every((x) => RegExp(k.element).test(x)));
  if (i >= 0) used.add(i);
  return i >= 0;
};
for (const v of violations) v.known = isKnown(v);
if (violations.length) {
  console.table(violations.map((v) => ({ view: v.view, rule: v.rule, impact: v.impact, elements: v.count, known: v.known ? 'yes' : '', example: v.example.slice(0, 80) })));
}
for (const v of violations.filter((x) => !x.known && ['serious', 'critical'].includes(x.impact))) {
  check(`${v.view}: ${v.rule} (${v.impact}, ${v.count} elements)`, false, `${v.example}: ${v.text}`);
}
if (!only) known.forEach((k, i) => { if (!used.has(i)) check(`a11y-known.json: ${k.rule} on ${k.view} is found`, false, 'no longer there, remove the entry'); });
console.log(`not decided by axe (elements, to look at by eye): ${[...undecided].map(([rule, n]) => `${rule} ${n}`).join(', ') || 'none'}`);
if (!scans) check('a view was looked at', false, `none is named ${only}`);
if (failed) process.exit(1);
console.log(`${scans} views without an unknown serious violation`);
