// Playwright check of the work with the keyboard alone (no click, no focus set by the script): log in, plan, change a
// duty, undo it with Ctrl+Z, swap, enter an absence, the dialogs and lists of the Dienstplan, the way from a finding of
// Prüfen to the person and to the cell, sorting under Fairness, removing an entry of Eingaben, the forms of Stammdaten
// and of a person, a file under Dateien, an extension switched on, and one that cannot be. At every stop of the keyboard:
// something has the focus, it is in the window and not covered, not even in part by the message (toast), and its focus
// ring shows. Every dialog and list has its role and a name, keeps the keyboard inside, closes with Escape and gives the
// keyboard back to what opened it. Every duty of the Zeitachse has a name with its person, shift, day and times.
// Demo data of the dev server (mock API), fixed clock.
//   npm run build && node scripts/check-a11y-keyboard.mjs     (Chromium via `npx playwright install chromium`)
import { spawn } from 'node:child_process';
import { createServer } from 'node:net';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { launchBrowser } from './browser.mjs';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
const month = '2027-01';
const servers = [];
/** A dev server of its own with these settings; its address. */
async function startServer(env = {}) {
  const port = await new Promise((resolve) => {
    const free = createServer().listen(0, () => { const { port: p } = free.address(); free.close(() => resolve(p)); });
  });
  const server = spawn(process.execPath, [join(root, 'scripts', 'dev-server.mjs'), String(port)], { stdio: ['ignore', 'pipe', 'inherit'],
    env: { ...process.env, MOCK_FIXTURE: 'small-dataset-2027-01.synthetic.json', ...env } });
  servers.push(server);
  await new Promise((resolve) => server.stdout.on('data', (d) => { if (String(d).includes('dev server on')) resolve(); }));
  return `http://localhost:${port}`;
}
const base = await startServer();

let failed = false;
const check = (name, ok, detail = '') => {
  console.log(`${ok ? 'ok  ' : 'FAIL'} ${name}${detail ? `: ${detail}` : ''}`);
  if (!ok) failed = true;
};

const browser = await launchBrowser();
const context = await browser.newContext({ locale: 'de-DE', timezoneId: 'Europe/Vienna', viewport: { width: 1360, height: 900 }, reducedMotion: 'reduce' });
await context.addInitScript((m) => { if (!sessionStorage.getItem('month')) sessionStorage.setItem('month', m); }, month);
const page = await context.newPage();
// the month has not begun: "Planen" asks with the same default on every day of the run
await page.clock.setFixedTime(new Date('2026-12-15T12:00:00'));
page.on('pageerror', (e) => check('no page error', false, e.message));
page.on('dialog', () => {}); // the questions stay open for the keyboard

/** What has the keyboard: a short name, and what is wrong with it ('' nothing). */
const focusedNow = () => page.evaluate(() => {
  const el = document.activeElement;
  if (!el || el === document.body) return { name: 'the page itself', problem: 'nothing has the focus', lost: true };
  const name = `${el.tagName.toLowerCase()}${el.id ? `#${el.id}` : ''} "${(el.getAttribute('aria-label') ?? el.textContent).trim().slice(0, 40)}"`;
  // the choices of the importance and the like: the field is hidden, its text shows the ring
  const shown = el.matches('.importance input') ? el.nextElementSibling : el;
  const style = getComputedStyle(shown);
  // the calendar button of a date field has the browser's own ring, which the page cannot read
  const inner = el.matches('input[type="date"], input[type="time"]') && !el.matches(':focus-visible');
  const ring = inner || (style.outlineStyle !== 'none' && parseFloat(style.outlineWidth) > 0);
  const r = shown.getBoundingClientRect();
  const [x, y] = [r.left + Math.min(r.width, innerWidth) / 2, r.top + Math.min(r.height, innerHeight) / 2];
  const inWindow = r.width > 0 && r.height > 0 && x >= 0 && y >= 0 && x <= innerWidth && y <= innerHeight;
  const hit = inWindow && document.elementFromPoint(x, y);
  const toast = document.getElementById('toast');
  const m = toast?.getBoundingClientRect();
  // a dialog lies over the message; the page as a whole is larger than it
  const underToast = m?.width > 0 && !el.closest('#toast, dialog') && !el.matches('main')
    && m.left < r.right && r.left < m.right && m.top < r.bottom && r.top < m.bottom;
  const problem = !el.matches('main, [role="dialog"]') && !ring ? 'no focus ring' : !inWindow ? 'outside the window'
    : underToast ? `under the message "${toast.textContent.slice(0, 30)}"`
    : !hit || !(shown.contains(hit) || hit.contains(shown) || hit.closest('label')?.contains(shown)) ? `covered by ${hit?.tagName}.${hit?.className}` : '';
  return { name, problem, lost: false };
});
/** A scroll or a layout that is still moving is not a defect: look again for up to 2 s before a position problem counts. */
async function focused() {
  let f = await focusedNow();
  for (let i = 0; i < 20 && /^(outside the window|covered by)/.test(f.problem); i++) {
    await page.waitForTimeout(100);
    f = await focusedNow();
  }
  return f;
}
const is = (selector) => page.evaluate((s) => document.activeElement.matches(s), selector);
const seen = new Set();
/** The stop the keyboard is on is visible; each place is reported once. */
async function visible(where) {
  const f = await focused();
  if (!f.problem || seen.has(f.name + f.problem)) return;
  seen.add(f.name + f.problem);
  check(`${where}: the focus is visible`, false, `${f.name} ${f.problem}`);
}
/** Goes on with the key until the element has the keyboard, looking at every stop on the way. */
async function reach(selector, { key = 'Tab', most = 120, name = selector } = {}) {
  for (let i = 0; i <= most; i++) {
    if (await is(selector)) return true;
    await page.keyboard.press(key);
    await visible(`on the way to ${name}`);
  }
  check(`${name} is reached with ${key}`, false, `not within ${most} stops`);
  return false;
}
/** Waits up to 15 s for the condition; the check after it says if it did not come. */
async function until(condition) {
  for (const end = Date.now() + 15000; !await condition() && Date.now() < end;) await page.waitForTimeout(100);
}
const settle = () => page.waitForTimeout(400);
/** The keyboard is on the element, not lost; a page that still loads has up to 15 s for it. */
async function on(selector, name) {
  await until(() => is(selector));
  const f = await focused();
  const ok = await is(selector);
  check(name, ok && !f.problem, ok ? f.problem : `it is on ${f.name}`);
}

/** The open dialog or list: role, name, the keyboard inside over a whole round; Escape closes it, the keyboard back on opener. */
async function dialog(selector, name, opener, { escape = true } = {}) {
  await page.locator(selector).waitFor();
  const about = await page.locator(selector).evaluate((d) => ({
    role: d.getAttribute('role') ?? (d.tagName === 'DIALOG' ? 'dialog' : null),
    label: d.getAttribute('aria-label') ?? document.getElementById(d.getAttribute('aria-labelledby') ?? '')?.textContent ?? '' }));
  check(`${name}: role and name`, /^(alert)?dialog$/.test(about.role ?? '') && about.label.trim() !== '', `${about.role} "${about.label}"`);
  check(`${name}: the keyboard is in it`, await page.evaluate((s) => document.querySelector(s).contains(document.activeElement), selector), (await focused()).name);
  const stops = await page.locator(selector).evaluate((d) => d.querySelectorAll('button:not([disabled]), a[href], input:not([disabled]), select:not([disabled])').length);
  let outside = '';
  for (let i = 0; i < stops + 2; i++) {
    await page.keyboard.press('Tab');
    // after the last stop of a modal dialog the browser's own bar has the keyboard: then the page itself is active
    const left = await page.evaluate((s) => document.activeElement !== document.body && !document.querySelector(s).contains(document.activeElement), selector);
    if (left) outside ||= (await focused()).name;
    else if (!await page.evaluate(() => document.activeElement === document.body)) await visible(name);
  }
  check(`${name}: Tab stays in it`, !outside, outside);
  if (!escape) return;
  await page.keyboard.press('Escape');
  await settle();
  check(`${name}: Escape closes it`, await page.locator(selector).count() === 0);
  await on(opener, `${name}: the keyboard is back where it was opened`);
}
const planState = () => page.evaluate(async (m) => (await fetch(`/api/plans/${m}`)).json(), month);
async function planned() {
  for (const end = Date.now() + 60000; (await planState()).solving;) {
    if (Date.now() > end) throw new Error('the plan run did not end within 60 s');
    await page.waitForTimeout(500);
  }
  await page.locator(`${SOLVE}:not([disabled])`).waitFor(); // the page asks every 2 s
  await settle();
}
const cellKey = () => page.evaluate(() => document.activeElement.dataset?.cell ?? '');
const cellCode = (key) => page.locator(`[data-cell="${key}"]`).innerText();
/** Waits until the cell shows something else (the check after it says if not). */
async function changed(key, code) {
  await until(async () => await cellCode(key) !== code);
  await settle();
}
const SOLVE = '.plan-actions .btn-primary';

try {
  // log in
  await page.goto(`${base}/login.html`);
  await settle();
  await on('#j_username', 'the login page starts on the user name');
  await page.keyboard.type('planung');
  await reach('#j_password');
  await page.keyboard.type('x');
  await Promise.all([page.waitForURL((u) => !u.pathname.endsWith('login.html')), page.keyboard.press('Enter')]);
  await page.locator('.roster-wrap table').waitFor();

  // plan
  await page.keyboard.press('Tab');
  await on('.skip-link', 'the first stop skips the menu');
  await page.keyboard.press('Enter');
  check('the skip link leads to the page', await is('main'));
  await reach(SOLVE, { name: 'Planen' });
  await page.keyboard.press('Enter');
  await page.locator('.statusbar', { hasText: 'Planung läuft' }).waitFor();
  await settle();
  await on('button[aria-controls="plan-menu"]', 'Planen started: the keyboard is on the menu next to it');
  await planned();
  await on('button[aria-controls="plan-menu"]', 'the plan is there: the keyboard is still there');
  check('the plan is there: said to screen readers', (await page.locator('#live').textContent()).startsWith('Planung beendet'), await page.locator('#live').textContent());
  await reach(SOLVE, { key: 'Shift+Tab', name: 'Planen again' });
  await page.keyboard.press('Enter');
  await dialog('dialog[open]', 'the question before planning', SOLVE);

  // the menu, a question, the lists
  await reach('button[aria-controls="plan-menu"]', { name: 'the menu Plan' });
  await page.keyboard.press('Enter');
  await reach('#plan-menu li:nth-child(2) button', { key: 'ArrowDown', most: 3, name: 'Fixierungen lösen' });
  await page.keyboard.press('Enter');
  await dialog('dialog.question', 'the question of Fixierungen lösen', 'button[aria-controls="plan-menu"]');
  await reach('.statusbar .info-btn', { name: 'a help button' });
  await page.keyboard.press('Enter');
  check('a help opens', await page.locator('.info-text').count() === 1);
  await page.keyboard.press('Escape');
  check('Escape closes the help', await page.locator('.info-text').count() === 0);
  await on('.statusbar .info-btn', 'the keyboard is back on the help button');
  await reach('.legend-button', { key: 'Shift+Tab', name: 'the legend' });
  await page.keyboard.press('Enter');
  await dialog('.popover', 'the legend', '.legend-button');
  await reach('#wish-overview-open', { name: 'Wünsche ansehen' });
  await page.keyboard.press('Enter');
  await dialog('dialog.wish-overview', 'the wishes', '#wish-overview-open');

  // change a duty and undo it
  await reach('.roster-wrap button.cell-btn', { name: 'the plan' });
  await page.keyboard.press('ArrowDown');
  for (let i = 0; i < 31 && !await is('.cell-shift'); i++) { await page.keyboard.press('ArrowRight'); await visible('in the plan'); }
  const key = await cellKey();
  const here = `[data-cell="${key}"]`;
  const before = await cellCode(key);
  await page.keyboard.press('Enter');
  await dialog('.popover', 'the choice of a cell', here);
  await page.keyboard.press('Enter');
  await page.locator('.popover').waitFor();
  await page.keyboard.press('ArrowDown');
  await page.keyboard.press('Enter');
  await changed(key, before);
  const after = await cellCode(key);
  check('a duty is changed with the keyboard', after !== before, `${before} -> ${after}`);
  await on(here, 'the keyboard is on the changed cell');
  // without the message and its Rückgängig; once the page has read the new figures: a key before that does nothing
  await page.locator('#toast').waitFor({ state: 'hidden' });
  for (let i = 0; i < 10 && await cellCode(key) === after; i++) {
    await page.keyboard.press('Control+z');
    await page.waitForTimeout(1000);
  }
  check('Ctrl+Z takes it back after the message has gone', await cellCode(key) === before, await cellCode(key));
  await on(here, 'the keyboard is still on the cell');

  // an absence, a swap: both stopped with Escape
  const choose = async (text) => {
    await page.keyboard.press('Enter');
    await page.locator('.popover').waitFor();
    const n = await page.locator('.popover button').evaluateAll((all, label) => all.findIndex((b) => b.textContent === label), text);
    for (let i = 0; i < 40 && !await page.evaluate((label) => document.activeElement.textContent === label, text); i++) await page.keyboard.press('Tab');
    check(`${text} is reached in the cell`, n >= 0 && await page.evaluate((label) => document.activeElement.textContent === label, text));
    await page.keyboard.press('Enter');
  };
  await choose('Abwesenheit eintragen …');
  await dialog('dialog[open]', 'the absence', here);
  await choose('Tauschen …');
  await on(here, 'swap: the keyboard stays on the first cell');
  // the next person who has another duty on the same day
  for (let i = 0; i < 40; i++) {
    await page.keyboard.press('ArrowDown');
    if (await is('.cell-shift') && await cellCode(await cellKey()) !== before) break;
  }
  await page.keyboard.press('Enter');
  const refused = () => page.locator('#toast.error').isVisible();
  await until(async () => await page.locator('dialog[open]').count() || await refused());
  if (await page.locator('dialog[open]').count()) await dialog('dialog[open]', 'the swap', here);
  else {
    // not possible for these two: said, and Escape ends it
    check('a swap that cannot be: said', await refused());
    await page.keyboard.press('Escape');
    await on(here, 'swap ended: the keyboard is on the first cell');
  }

  // who can take a gap
  await page.keyboard.press('Control+Home');
  for (let i = 0; i < 31 && !await is('.gap-btn'); i++) await page.keyboard.press('ArrowRight');
  const gap = `[data-cell="${await cellKey()}"]`;
  await page.keyboard.press('Enter');
  await page.locator('.popover .candidates[data-loaded]').first().waitFor();
  await dialog('.popover', 'who can take a gap', gap);

  // Prüfen: the list, a finding, the person; and the cell of a finding
  const openCheck = async (key) => {
    await reach('.page-tabs a[href="#/pruefen"]', { key, name: 'the tab Prüfen' });
    await page.keyboard.press('Enter');
    await page.locator('#check-data').waitFor();
    await settle();
  };
  await openCheck('Shift+Tab');
  await on('.page-tabs a[href="#/pruefen"]', 'the page has changed: the keyboard is on its tab');
  await reach('#check-verdict button', { name: 'the way to the first finding' });
  await page.keyboard.press('Enter');
  await settle();
  await on('#check-gaps tr, #check-problems li', 'the keyboard is on the first finding');
  await reach('#check-gaps .candidate-button', { name: 'Wer kann einspringen?' });
  await page.keyboard.press('Enter');
  await page.locator('.popover .candidates[data-loaded]').first().waitFor();
  await dialog('.popover', 'who can take the gap of a finding', '#check-gaps .candidate-button');
  await reach('#check-notes > summary', { name: 'the notes' });
  await page.keyboard.press('Enter');
  await settle();
  check('the notes open', await page.locator('#check-notes').evaluate((d) => d.open));
  await on('#check-notes > summary', 'the keyboard stays on the notes');
  await reach('#check-figures .chip', { most: 300, name: 'a rule' });
  await page.keyboard.press('Enter');
  await page.locator('.popover .hit-list').filter({ hasNotText: 'Lädt' }).waitFor();
  await dialog('.popover', 'the list of a rule', '#check-figures .chip');
  await reach('#check-quality .check-list a[href^="#/person/"]', { key: 'Shift+Tab', most: 300, name: 'the person of a finding' });
  await page.keyboard.press('Enter');
  await page.locator('#person-form').waitFor();
  await settle();
  check('the person of a finding opens: the keyboard is on the new page', await page.evaluate(() => document.querySelector('main').contains(document.activeElement)), (await focused()).name);
  await page.goBack(); // Alt and the left arrow: a key of the browser's own window, which the script cannot press
  await page.locator('#check-data').waitFor();
  await settle();
  check('back: the keyboard is on the page', !(await focused()).lost, (await focused()).name);

  // what is chosen in a list leads to another page, or draws this one anew
  await reach('#check-notes > summary', { name: 'the notes again' });
  await page.keyboard.press('Enter');
  await reach('#check-figures .chip', { most: 300, name: 'a rule again' });
  await page.keyboard.press('Enter');
  await page.locator('.popover .hit-list button').first().waitFor();
  await reach('.popover .hit-list button', { name: 'a person of the list' });
  await page.keyboard.press('Enter');
  await page.locator('#person-form').waitFor();
  await on('#main h1', 'the person of the list opens: the keyboard is on the title');
  await reach('#nav a[data-group="plan"]', { key: 'Shift+Tab', name: 'the menu entry Planen' });
  await page.keyboard.press('Enter');
  await page.locator('.roster-wrap table').waitFor();
  await openCheck('Tab');
  await reach('#check-gaps .candidate-button', { name: 'Wer kann einspringen? again' });
  await page.keyboard.press('Enter');
  await page.locator('.popover .candidates[data-loaded] button').first().waitFor();
  await reach('.popover .candidates button', { name: 'who steps in' });
  await page.keyboard.press('Enter');
  await on('#main h1', 'someone steps in: the keyboard is on the title');

  // Fairness: the table sorted; Eingaben: an entry removed
  await reach('.page-tabs a[href="#/fairness"]', { key: 'Shift+Tab', most: 300, name: 'the tab Fairness' });
  await page.keyboard.press('Enter');
  await page.locator('#fairness-table').waitFor();
  await settle();
  await reach('#fairness-table > summary', { name: 'all figures' });
  await page.keyboard.press('Enter');
  await reach('.fairness-table-wrap [data-sort="nights"]', { name: 'the header of a column' });
  await page.keyboard.press('Enter');
  await on('.fairness-table-wrap [data-sort="nights"]', 'sorted: the keyboard stays on the header');
  check('sorted by the column, upwards', await page.evaluate(() => document.activeElement.closest('th')?.getAttribute('aria-sort')) === 'ascending');
  await page.keyboard.down('Enter');
  await page.keyboard.down('Enter');
  await page.keyboard.up('Enter');
  check('Enter held down sorts once', await page.evaluate(() => document.activeElement.closest('th')?.getAttribute('aria-sort')) === 'descending');
  await reach('.page-tabs a[href="#/eingaben"]', { key: 'Shift+Tab', most: 300, name: 'the tab Eingaben' });
  await page.keyboard.press('Enter');
  await page.locator('#inputs-filter').waitFor();
  const absences = '[data-table="absences"] tbody tr';
  const entries = await page.locator(absences).count();
  await reach(`${absences}:nth-child(2) button`, { name: 'Entfernen of the second entry' });
  await page.keyboard.press('Enter');
  await until(async () => await page.locator(absences).count() < entries);
  await settle();
  check('an entry is removed', await page.locator(absences).count() === entries - 1);
  await on(`${absences}:nth-child(2)`, 'removed: the keyboard is on the row now in its place');

  // the message with Rückgängig goes after 10 s, but not while the keyboard is on its button
  await reach('.toast-action', { key: 'Shift+Tab', most: 300, name: 'Rückgängig' });
  await page.waitForTimeout(11000);
  await on('.toast-action', 'the message waits for the keyboard');
  await page.keyboard.press('Enter');
  await until(async () => await page.locator(absences).count() === entries);
  check('Rückgängig brings the entry back', await page.locator(absences).count() === entries);
  await on('main', 'the message is gone with its button: the keyboard is on the page');

  // an error stays until it is closed: the keyboard goes past it, through the page, then on at phone width
  await reach('#inputs-filter', { name: 'the choice of the person' });
  await page.keyboard.press('ArrowDown'); // the forms are there for one person
  await reach('section[aria-labelledby="h-absences"] .inputs-form > button', { name: 'Hinzufügen' });
  await page.keyboard.press('Enter');
  await page.locator('#toast.error').waitFor();
  await reach('#inputs-filter', { key: 'Shift+Tab', name: 'the choice of the person again' });
  await page.keyboard.press('Home'); // everyone: the page is long
  for (const width of [1360, 390]) {
    await page.setViewportSize({ width, height: 900 });
    await settle();
    let under = 0;
    for (let i = 0; i < 40; i++) {
      await page.keyboard.press('Tab');
      await page.waitForTimeout(50); // the page has scrolled to it
      await visible(`past the message, ${width} px wide`);
      // its usual place: 1.5rem from the lower edge
      under += await page.evaluate(() => {
        const [m, r] = [document.getElementById('toast'), document.activeElement].map((el) => el.getBoundingClientRect());
        const bottom = innerHeight - 24;
        return m.width > 0 && m.left < r.right && r.left < m.right && bottom - m.height < r.bottom && r.top < bottom;
      });
    }
    check(`${width} px wide: the message stays, and the keyboard comes to its usual place`, under >= 3, `${under} of 40 stops`);
  }
  await page.setViewportSize({ width: 1360, height: 900 });
  await reach('.toast-close', { key: 'Shift+Tab', most: 300, name: 'the cross of the message' });
  await page.keyboard.press('Enter');
  check('the message is closed', await page.locator('#toast').isHidden());
  await on('main', 'closed: the keyboard is on the page');

  // a wish changed: the form above takes it
  await reach('[aria-label^="Eintrag "][aria-label$=" ändern"]', { most: 300, name: 'Ändern of a wish' });
  await page.keyboard.press('Enter');
  await on('form input', 'Ändern of a wish: the keyboard is in the form');

  // a form of Stammdaten
  await reach('#nav a[data-group="masterdata"]', { key: 'Shift+Tab', most: 300, name: 'the menu entry Stammdaten' });
  await page.keyboard.press('Enter');
  await page.locator('dialog.question').waitFor(); // the wish is not saved
  await page.keyboard.press('Enter');
  await page.locator('[data-table="areas"]').waitFor();
  await settle();
  await on('#nav a[data-group="masterdata"]', 'the keyboard stays on the menu entry');
  const edit = '[data-table="areas"] tbody tr:first-child button[data-kind="areas"]';
  await reach(edit, { name: 'Bearbeiten' });
  await page.keyboard.press('Enter');
  await on('tr.edit-row :is(input, select)', 'the form opens with the keyboard in it');
  await reach('tr.edit-row button[type="button"].btn-secondary', { name: 'Abbrechen' });
  await page.keyboard.press('Enter');
  await settle();
  await on(edit, 'Abbrechen: the keyboard is back on Bearbeiten');

  // the form of a person: an exception removed, given up, saved; the switch that asks
  await page.goto(`${base}/#/person/${await page.evaluate(async () => (await (await fetch('/api/dataset')).json()).restrictions[0].personId)}`);
  await page.locator('#person-form').waitFor();
  await settle();
  await reach('#person-form [data-exception] button', { name: 'Entfernen of an exception' });
  await page.keyboard.press('Enter');
  await on('#person-form .area-state, #person-areas', 'an exception removed: the keyboard is on its area');
  await reach('#person-form [data-control="cancel"]', { name: 'Abbrechen' });
  await page.keyboard.press('Enter');
  await on('#person-form [data-control="cancel"]', 'given up: the keyboard stays on the button');
  await reach('#person-form button[type="submit"]', { key: 'Shift+Tab', name: 'Speichern' });
  await page.keyboard.press('Enter');
  await page.locator('#toast', { hasText: 'Gespeichert' }).waitFor();
  await settle();
  await on('#main h1', 'saved: the keyboard is on the title');
  await reach('#f-excluded', { name: 'the switch of the source' });
  await page.keyboard.press('Space');
  await page.locator('dialog.question').waitFor();
  await page.keyboard.press('Enter');
  await page.locator('#toast', { hasText: 'nicht mehr' }).waitFor();
  await settle();
  await on('#main h1', 'switched: the keyboard is on the title');

  // a button that is off while it works
  await reach('#nav a[data-group="settings"]', { key: 'Shift+Tab', name: 'the menu entry Einstellungen' });
  await page.keyboard.press('Enter');
  await reach('.page-tabs a[href="#/fachleute"]', { name: 'the tab Für Fachleute' });
  await page.keyboard.press('Enter');
  await reach('.page-views a[href="#/fachleute/dateien"]', { name: 'the part Dateien' });
  await page.keyboard.press('Enter');
  await page.locator('#h-corrections').waitFor();
  await settle();
  await on('.page-views a[href="#/fachleute/dateien"]', 'the part has changed: the keyboard is on its name');
  const corrections = 'section[aria-labelledby="h-corrections"] > .toolbar > button';
  await reach(corrections, { name: 'the corrections file' });
  await page.keyboard.press('Enter');
  await page.locator('section[aria-labelledby="h-corrections"] .alert').waitFor();
  await on(corrections, 'the file is made: the keyboard is back on its button');

  // the full backup: made, the keyboard back on its button
  await reach('.page-views a[href="#/fachleute/sicherung"]', { key: 'Shift+Tab', name: 'the part Sicherung' });
  await page.keyboard.press('Enter');
  await reach('#backup-password', { name: 'the password of the backup' });
  await page.keyboard.type('ein langes Kennwort');
  await reach('#backup-password-repeat', { name: 'the password again' });
  await page.keyboard.type('ein langes Kennwort');
  await reach('#backup-create', { name: 'Sicherung erstellen' });
  await page.keyboard.press('Enter');
  await page.locator('#backup-create-status [role="status"]:not(.backup-running)').waitFor();
  await on('#backup-create', 'the backup is made: the keyboard is back on its button');

  // the Zeitachse: each duty is named after the person of its row, the shift on it, its day and the times of the shift
  await page.goto(`${base}/#/zeitachse`);
  for (const mode of ['day', 'week']) {
    await page.locator('#tl-mode').selectOption(mode);
    await page.locator('.timeline-host .b-sch-event-wrap').first().waitFor();
    await settle();
    const duties = await page.evaluate(async () => {
      const { shifts } = await (await fetch('/api/dataset')).json();
      const rows = [...document.querySelectorAll('.timeline-host .b-grid-row')].filter((r) => r.querySelector('.b-grid-cell:not(.b-time-axis-cell)'))
        .map((r) => ({ person: r.textContent.trim(), box: r.getBoundingClientRect() }));
      return [...document.querySelectorAll('.timeline-host .b-sch-event-wrap')].map((el) => {
        const r = el.getBoundingClientRect();
        const middle = r.top + r.height / 2;
        const code = el.textContent.trim();
        return { name: el.getAttribute('aria-label') ?? '', code, person: rows.find(({ box }) => box.top <= middle && middle < box.bottom)?.person,
          times: shifts.filter((s) => s.code === code).map((s) => `${s.start.slice(0, 5)} bis ${s.end.slice(0, 5)}`) };
      });
    });
    const wrong = duties.filter((d) => !d.person || !d.code
      || !d.times.some((time) => d.name.startsWith(`${d.person}, Dienst ${d.code}, `) && / \d\d\.\d\d\., /.test(d.name) && d.name.endsWith(`, ${time}`)));
    check(`Zeitachse, ${mode}: every duty is named with person, shift, day and times`, duties.length > 0 && !wrong.length,
      `${duties.length} duties, ${wrong.length} wrong, such as "${(wrong[0] ?? duties[0])?.name}" in the row of ${(wrong[0] ?? duties[0])?.person}`);
    check(`Zeitachse, ${mode}: no two duties have the same name`, new Set(duties.map((d) => d.name)).size === duties.length);
  }

  // the desktop program: a look for updates
  await page.goto(`${await startServer({ MOCK_DESKTOP: '1', MOCK_PLUGINS: '1' })}/#/einstellungen`);
  await page.locator('#update-source').waitFor();
  await settle();
  const look = async () => page.evaluate(() => document.activeElement.textContent === 'Jetzt suchen');
  for (let i = 0; i < 40 && !await look(); i++) await page.keyboard.press('Tab');
  check('Jetzt suchen is reached', await look(), (await focused()).name);
  await page.keyboard.press('Enter');
  await settle();
  await until(look);
  check('looked for updates: the keyboard is back on the button', await look(), (await focused()).name);

  // an extension switched on and off: the program starts anew each time
  await reach('.page-tabs a[href="#/erweiterungen"]', { key: 'Shift+Tab', name: 'the tab Erweiterungen' });
  await page.keyboard.press('Enter');
  await page.locator('section.extension').first().waitFor();
  // the server refuses, after a moment in which the switch is off limits: the keyboard stays with it
  await page.route('**/api/extensions/*', async (route) => {
    await page.waitForTimeout(300);
    await route.fulfill({ status: 500, contentType: 'application/json', body: JSON.stringify({ error: 'Das ging nicht' }) });
  });
  await reach('section.extension .check input', { name: 'the switch of an extension' });
  const notSwitched = await page.evaluate(() => document.activeElement.id);
  await page.keyboard.press('Space');
  await page.locator('dialog.question').waitFor();
  await page.keyboard.press('Enter');
  await page.locator('#toast', { hasText: 'Das ging nicht' }).waitFor();
  await settle();
  check('an extension cannot be switched on: the keyboard is on the same switch', await is(`#${notSwitched}`) && !(await focused()).problem, (await focused()).name);
  check('the switch is still off', !await page.locator(`#${notSwitched}`).isChecked());
  await page.unroute('**/api/extensions/*');
  for (const state of ['on', 'off']) {
    await reach('section.extension .check input', { name: 'the switch of an extension' });
    const id = await page.evaluate(() => document.activeElement.id);
    await page.keyboard.press('Space');
    await page.locator('dialog.question').waitFor();
    await Promise.all([page.waitForEvent('load'), page.keyboard.press('Enter')]);
    await page.locator(`#${id}`).waitFor();
    await on(`#${id}`, `an extension is switched ${state}: the keyboard is on the same switch`);
    check(`the switch is ${state}`, await page.locator(`#${id}`).isChecked() === (state === 'on'));
  }
} finally {
  await browser.close();
  for (const s of servers) s.kill();
}
if (failed) process.exit(1);
console.log('everything done with the keyboard alone');
