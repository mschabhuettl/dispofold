// Playwright check of demand for the day after its start day: Stammdaten sets it in the form with "Am Folgetag",
// refuses a window over midnight, marks the row and keeps it behind the windows of the day itself; saving with and
// without the tick, Prüfen with its warnings and the way to the rule; an exported dataset (version 4) is read again
// under Daten übernehmen. The gap of the last day's window, on the first of the next month, in the views of the plan.
// Demo data of the dev server (mock API), month 2027-01.
//   npm run build && node scripts/check-nextday.mjs     (Chromium via `npx playwright install chromium`)
import { spawn } from 'node:child_process';
import { createServer } from 'node:net';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { launchBrowser } from './browser.mjs';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
const month = '2027-01';
const port = await new Promise((resolve) => {
  const s = createServer().listen(0, () => { const p = s.address().port; s.close(() => resolve(p)); });
});
const server = spawn(process.execPath, [join(root, 'scripts', 'dev-server.mjs'), String(port)], { stdio: ['ignore', 'pipe', 'inherit'] });
await new Promise((resolve) => server.stdout.on('data', (d) => { if (String(d).includes('dev server on')) resolve(); }));
const base = `http://localhost:${port}`;

let failed = false;
const check = (name, ok, detail = '') => {
  console.log(`${ok ? 'ok  ' : 'FAIL'} ${name}${detail ? `: ${detail}` : ''}`);
  if (!ok) failed = true;
};

const browser = await launchBrowser();
try {
  const context = await browser.newContext({ locale: 'de-DE', viewport: { width: 1360, height: 900 } });
  await context.addInitScript((m) => sessionStorage.setItem('month', m), month);
  const page = await context.newPage();
  page.setDefaultTimeout(10000);
  page.on('pageerror', (e) => check('no page error', false, e.message));
  await page.goto(`${base}/login.html`);
  await page.fill('#j_username', 'planung');
  await page.fill('#j_password', 'x');
  await Promise.all([page.waitForURL((u) => !u.pathname.endsWith('login.html')), page.click('button[type=submit]')]);
  page.on('dialog', (d) => d.accept());
  /** A request as the page sends it (on the newest master data), its answer. */
  const send = (method, path, body) => page.evaluate(async ([m, p, b]) => {
    const { revision } = m === 'GET' ? {} : await (await fetch('/api/dataset')).json();
    const res = await fetch(p, { method: m, headers: { 'Content-Type': 'application/json', 'If-Match': String(revision) }, body: b == null ? undefined : JSON.stringify(b) });
    if (!res.ok) throw new Error(`${m} ${p}: ${res.status} ${await res.text()}`);
    return res.json();
  }, [method, path, body]);
  const dataset = () => send('GET', '/api/dataset');
  /** Opens a page anew, with the data as the server has them. */
  const open = async (hash, ready) => {
    await page.goto(`${base}/#/${hash}`);
    // the page it leaves may still be drawing a planned month: about 10 s on a busy machine
    await page.reload({ timeout: 30000 });
    await page.locator(ready).first().waitFor();
  };
  const table = page.locator('[data-table="demand"]');
  const form = table.locator('tr.edit-row');
  const row = (index) => table.locator(`tr[data-row="${index}"]`);
  const save = () => form.getByRole('button', { name: 'Speichern', exact: true }).click();
  /** The page after saving: the form is gone and the row shows the text. */
  const saved = async (index, text) => {
    await form.waitFor({ state: 'detached' });
    await row(index).filter({ hasText: text }).waitFor();
  };
  /** Fills the form for new demand of an area and saves it. */
  const add = async ({ area, days = [], date = null, from, to, min }) => {
    await page.locator('[data-new="demand"]').click();
    await page.selectOption('#f-areaId', area);
    await page.selectOption('#f-mode', date ? 'date' : 'days');
    for (const day of days) await form.locator(`input[name="days"][value="${day}"]`).check();
    if (date) await page.fill('#f-date', date);
    await page.fill('#f-from', from);
    await page.fill('#f-to', to);
    await page.locator('#f-nextDay').check();
    await page.fill('#f-min', String(min));
    await save();
  };
  const WEEKDAYS = ['MON', 'TUE', 'WED', 'THU', 'FRI'];

  await send('POST', '/api/import/demo');
  const first = await dataset();
  const index = first.demand.length; // of the rule added below
  await open('stammdaten', '[data-table="demand"]');
  check('without such a rule nothing is marked', await table.locator('.badge').count() === 0 && first.version === 2, `version ${first.version}`);

  // The form: over midnight it is refused, with the reason in the form.
  await add({ area: 'DR', days: WEEKDAYS, from: '23:00', to: '05:00', min: 1 });
  await form.locator('.form-problems .alert').waitFor();
  const refused = await form.locator('.form-problems').innerText();
  check('a window over midnight is refused in the form', refused.includes('„Von“ muss vor „Bis“ liegen') && (await dataset()).demand.length === index, refused);
  await page.fill('#f-from', '05:00');
  await page.fill('#f-to', '07:00');
  await save();
  await saved(index, '05:00');
  let now = await dataset();
  check('then it is saved for the day after, as version 4', now.version === 4 && now.demand[index].nextDay === true, JSON.stringify(now.demand[index]));
  const cells = await row(index).locator('td').allInnerTexts();
  check('its row says so next to the time', cells[2].replace(/\s+/g, ' ') === '05:00 Folgetag' && cells[3] === '07:00', cells.join(' | '));
  check('only its row', await table.locator('.badge').count() === 1);
  // the windows of Monday to Friday of the area, in the order of the table
  const times = await table.locator('tbody tr', { hasText: 'Disposition Rettung' }).filter({ hasText: 'Mo, Di, Mi, Do, Fr' })
    .evaluateAll((trs) => trs.map((tr) => `${tr.children[2].textContent}-${tr.children[3].textContent}`));
  check('it stands behind the windows of the day itself', times.length > 3 && times.at(-1).startsWith('05:00 Folgetag') && times[0].startsWith('00:00'), times.join(', '));
  await page.fill('#filter-demand', 'folgetag');
  check('the filter finds it by its mark', await table.locator('tbody tr[data-row]:visible').count() === 1);
  await page.fill('#filter-demand', '');

  // Changing it keeps the tick; a body without the field keeps it too; without the tick it is a window of the day itself.
  const edit = () => row(index).getByRole('button', { name: /05:00-07:00 am Folgetag bearbeiten$/ }).click();
  await edit();
  check('the form shows the tick', await page.locator('#f-nextDay').isChecked());
  await page.fill('#f-min', '2');
  await save();
  await saved(index, /05:00 Folgetag07:002/);
  now = await dataset();
  check('changing it keeps the day after', now.demand[index].nextDay === true && now.demand[index].min === 2, JSON.stringify(now.demand[index]));
  const { nextDay, ...without } = now.demand[index];
  await send('PUT', `/api/dataset/demand/${index}`, { ...without, min: 1 });
  now = await dataset();
  check('a change without the field keeps it', nextDay && now.demand[index].nextDay === true && now.demand[index].min === 1);

  // The dataset with it is read again.
  const file = { ...now, periods: [] };
  await open('uebernehmen/datei/laden', '#dataset-file');
  await page.setInputFiles('#dataset-file', { name: 'daten.json', mimeType: 'application/json', buffer: Buffer.from(JSON.stringify(file)) });
  await page.waitForFunction(() => document.querySelector('#take-over-next')?.disabled === false, null, { timeout: 5000 }).catch(() => {});
  check('Daten übernehmen reads the file of version 4', file.version === 4 && await page.locator('#take-over-next').isEnabled(), `version ${file.version}`);

  await open('stammdaten', '[data-table="demand"]');
  await edit();
  await page.locator('#f-nextDay').uncheck();
  await save();
  await table.locator('.badge').waitFor({ state: 'detached' });
  now = await dataset();
  check('without the tick it lies on the day itself, as version 2', !('nextDay' in now.demand[index]) && now.version === 2, JSON.stringify(now.demand[index]));
  await row(index).getByRole('button', { name: /entfernen$/ }).click();
  await row(index).waitFor({ state: 'detached' });

  // Prüfen: nothing to say about a fitting window, then a late one, a date and holidays without demand of their own.
  const findings = page.locator('#check-data li');
  const kinds = async () => (await findings.evaluateAll((list) => list.map((li) => li.dataset.kind))).filter((k) => /NextDay|nextDay/.test(k)).sort();
  await add({ area: 'DR', days: WEEKDAYS, from: '05:00', to: '07:00', min: 1 });
  await saved(index, '05:00');
  await open('pruefen', '#check-data');
  check('Prüfen has nothing against a window the night covers', (await kinds()).length === 0
    && await findings.filter({ hasText: 'am Folgetag' }).count() === 0, (await findings.allInnerTexts()).join(' | '));
  await open('stammdaten', '[data-table="demand"]');
  await add({ area: 'DR', days: ['SAT'], from: '05:00', to: '13:00', min: 0 });
  await saved(index + 1, '13:00');
  await add({ area: 'TS', date: `${month}-13`, from: '05:00', to: '07:00', min: 0 });
  await saved(index + 2, '13.01.2027');
  await add({ area: 'LF', days: ['HOL'], from: '05:00', to: '07:00', min: 1 });
  await saved(index + 3, 'Feiertag');
  await open('pruefen', '#check-data');
  check('Prüfen warns of each', (await kinds()).join() === 'holidayOnlyNextDay,nextDayLate,nextDayReplacesDay', (await kinds()).join());
  const textOf = async (kind) => (await page.locator(`#check-data li[data-kind="${kind}"]`).innerText()).replace(/\s+/g, ' ');
  check('a window later than the longest duty', /Disposition Rettung, Sa 05:00-13:00 am Folgetag: .*höchstens 12 Stunden/.test(await textOf('nextDayLate')), await textOf('nextDayLate'));
  check('a date without demand of its own', /Technik und Systeme: Am 13\.1\. gibt es nur Bedarf am Folgetag/.test(await textOf('nextDayReplacesDay')), await textOf('nextDayReplacesDay'));
  check('holidays without demand of their own', /Lageführung: Für Feiertage gibt es nur Bedarf am Folgetag/.test(await textOf('holidayOnlyNextDay')), await textOf('holidayOnlyNextDay'));
  await page.locator('#check-data li[data-kind="holidayOnlyNextDay"] a').click();
  await table.locator('tr.row-target').waitFor();
  check('and leads to the rule', await table.locator('tr.row-target').getAttribute('data-row') === String(index + 3));

  // The window of the last day (31 January 2027, a Sunday) lies on 1 February and belongs to January: its gap stands at
  // the last day with its date, and Prüfen leads to that day on the timeline.
  await add({ area: 'DR', days: ['SUN'], from: '05:00', to: '07:00', min: 9 });
  await saved(index + 4, '05:00');
  await send('POST', `/api/plans/${month}/solve`, { seed: 1, timeLimitSeconds: 1 });
  while ((await send('GET', `/api/plans/${month}`)).solving) await page.waitForTimeout(300);
  const popover = page.locator('.popover');
  await open('funktionen', 'table.functions');
  const lastCell = page.locator(`table.functions [data-cell="gaps|DR|${month}-31"]`);
  check('Funktionen names the gap after the month at the last day', /Mo 01\.02\. 05:00-07:00/.test(await lastCell.getAttribute('title')), await lastCell.getAttribute('title'));
  await lastCell.click();
  await popover.locator('.candidates[data-loaded]').first().waitFor();
  check('with who can take it', /Disposition Rettung, Mo 01\.02\. 05:00-07:00: fehlt/.test(await popover.innerText()), (await popover.innerText()).slice(0, 200));
  await open('plan', 'table.roster');
  const rosterCell = page.locator(`table.roster [data-cell="gaps|${month}-31"]`);
  await rosterCell.click();
  await popover.locator('.candidates[data-loaded]').first().waitFor();
  check('the Dienstplan does too', (await popover.innerText()).includes('Mo 01.02. 05:00-07:00'), (await popover.innerText()).slice(0, 200));
  await open('pruefen', '#check-gaps');
  const link = page.locator('#check-gaps a[href="#/zeitachse/DR/2027-02-01"]');
  await link.evaluate((a) => { a.closest('tr').hidden = false; });
  await link.click();
  await page.locator('#tl-date').waitFor();
  await page.locator('.gap-list tbody tr').first().waitFor();
  const gapRows = await page.locator('.gap-list tbody tr').allInnerTexts();
  check('Prüfen opens the timeline on that day', await page.inputValue('#tl-date') === '2027-02-01' && gapRows.length === 1 && gapRows[0].startsWith('Mo 01.02. 05:00'),
    `${await page.inputValue('#tl-date')}: ${gapRows.join(' | ')}`);
  check('which says that it lies after the month', /Mo 01\.02\. liegt nach dem Monat/.test(await page.locator('#tl-after').innerText()), await page.locator('#tl-after').innerText());
  await page.selectOption('#tl-date', `${month}-31`);
  check('and nothing of it on a day of the month', await page.locator('#tl-after').isHidden());
} catch (e) {
  check('the check ran to its end', false, e.message.split('\n').slice(0, 3).join(' '));
} finally {
  await browser.close();
  server.kill();
}
if (failed) process.exit(1);
console.log('demand for the day after is set, marked, checked and read again');
