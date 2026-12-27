// Playwright check of "Wünsche ansehen" on the Dienstplan: planners only; one list of the wishes of the month by name
// and date with what the plan did with each (erfüllt, nicht erfüllt with the reason: a fixed duty, an absence, the
// plan; nicht gezählt beyond the limit per person), the count of met wishes, a person filter, the link to Eingaben, Back closes it,
// and "Im Plan zeigen" by keyboard: the dialog closes, an area filter hiding the row is cleared and the keyboard is
// on the cell. Without a plan, and during a run until it ends, the list has no results. Wishes, absence, plan and
// limit are set by routes, so the demo data of the dev server (mock API) do not matter. Month 2027-01.
//   npm run build && node scripts/check-wishes.mjs     (Chromium via `npx playwright install chromium`)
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
const day = (n) => `${month}-${String(n).padStart(2, '0')}`;

const browser = await launchBrowser();
try {
  const context = await browser.newContext({ locale: 'de-DE', viewport: { width: 1600, height: 900 } });
  await context.addInitScript((m) => sessionStorage.setItem('month', m), month);
  const login = async (user) => {
    const page = await context.newPage();
    page.on('pageerror', (e) => check('no page error', false, e.message));
    await page.goto(`${base}/login.html`);
    await page.fill('#j_username', user);
    await page.fill('#j_password', 'x');
    await Promise.all([page.waitForURL((u) => !u.pathname.endsWith('login.html')), page.click('button[type=submit]')]);
    return page;
  };
  const page = await login('planung');
  const dataset = await page.evaluate(async (m) => {
    await fetch('/api/import/demo', { method: 'POST' });
    await fetch(`/api/plans/${m}/solve`, { method: 'POST', headers: { 'Content-Type': 'application/json', 'If-Match': 'none' }, body: JSON.stringify({ timeLimitSeconds: 1 }) });
    return (await fetch('/api/dataset')).json();
  }, month);
  await page.waitForFunction(async (m) => !(await (await fetch(`/api/plans/${m}`)).json()).solving, month, { polling: 300, timeout: 20000 });

  // two people of different areas, with shifts of their areas (two for the second person)
  const shiftOf = (p, i = 0) => dataset.shifts.filter((s) => p.areaIds.includes(s.areaId))[i];
  const p1 = dataset.people.find((p) => shiftOf(p));
  const p2 = dataset.people.find((p) => !p.areaIds.some((a) => p1.areaIds.includes(a)) && shiftOf(p, 1));
  const [s1, s2, s3] = [shiftOf(p1), shiftOf(p2), shiftOf(p2, 1)];
  const name = (p) => `${p.lastName} ${p.firstName}`;
  const label = (s) => `${s.code} ${s.name}`;
  const wishes = [
    { personId: p1.id, date: day(3), kind: 'OFF', shiftId: null }, // free in the plan: erfüllt
    { personId: p1.id, date: day(4), kind: 'OFF', shiftId: null }, // a fixed duty
    { personId: p1.id, date: day(5), kind: 'OFF', shiftId: null }, // third of the person: beyond the limit 2
    { personId: p2.id, date: day(6), kind: 'DUTY', shiftId: null }, // absent
    { personId: p2.id, date: day(7), kind: 'SHIFT', shiftId: s2.id }, // another shift in the plan
  ];
  const mine = [{ personId: p1.id, date: day(4), shiftId: s1.id, compRest: false, pinned: true },
    { personId: p1.id, date: day(5), shiftId: s1.id, compRest: false, pinned: false },
    { personId: p2.id, date: day(7), shiftId: s3.id, compRest: false, pinned: false }];
  const ours = (x) => [p1.id, p2.id].includes(x.personId) && x.date >= day(3) && x.date <= day(7);
  let planned = true;
  let solving = false; // the run as the page sees it
  await page.route(`**/api/periods/${month}`, async (route) => {
    if (route.request().method() !== 'GET') return route.continue();
    const p = await (await route.fetch()).json();
    p.wishes = wishes;
    p.absences = [...p.absences.filter((a) => !ours(a)), { personId: p2.id, date: day(6), typeCode: dataset.absenceTypes[0].code }];
    p.fixed = p.fixed.filter((f) => !ours(f));
    return route.fulfill({ json: p });
  });
  await page.route(`**/api/plans/${month}`, async (route) => {
    const s = await (await route.fetch()).json();
    s.plan.assignments = planned ? [...s.plan.assignments.filter((a) => !ours(a)), ...mine] : [];
    s.solving = solving;
    return route.fulfill({ json: s });
  });
  await page.route('**/api/rules', async (route) => route.fulfill({ json: { ...await (await route.fetch()).json(), maxWishesPerPerson: 2 } }));

  await page.goto(`${base}/#/plan`);
  await page.locator('table.roster[role=grid]').waitFor();
  const opener = page.locator('#wish-overview-open');
  check('planners have Wünsche ansehen', await opener.textContent() === 'Wünsche ansehen');
  await opener.click();
  const dialog = page.locator('dialog.wish-overview');
  await dialog.waitFor();
  check('dialog title and the keyboard on the person filter', await dialog.locator('h2').textContent() === 'Wünsche im Jänner 2027'
    && await page.evaluate(() => document.activeElement?.id) === 'wish-overview-person');
  const rows = () => dialog.locator('tbody tr').evaluateAll((trs) => trs.map((tr) => [...tr.children].slice(0, 4).map((td) => td.innerText.replace(/\s+/g, ' ').trim())));
  const expected = [
    [name(p1), 'So 03.01.', 'frei gewünscht', 'erfüllt'],
    [name(p1), 'Mo 04.01.', 'frei gewünscht', 'nicht erfüllt Der Tag ist durch eine Vorgabe festgelegt.'],
    [name(p1), 'Di 05.01.', 'frei gewünscht', 'nicht gezählt Es zählen nur die ersten 2 Wünsche der Person nach Datum.'],
    [name(p2), 'Mi 06.01.', 'arbeiten', 'nicht erfüllt An dem Tag ist die Person abwesend.'],
    [name(p2), 'Do 07.01.', `Schicht ${label(s2)}`, `nicht erfüllt Im Plan: ${label(s3)}. Bedarf oder Regeln gingen vor, etwa weil die Schicht schon voll besetzt war; ein Wunsch gilt nur, so gut es geht.`],
  ];
  if (name(p2).localeCompare(name(p1), 'de') < 0) expected.push(...expected.splice(0, 3));
  check('every wish with its result and reason, by name and date', JSON.stringify(await rows()) === JSON.stringify(expected), JSON.stringify(await rows()));
  const summary = () => dialog.locator('[data-wish-summary]').textContent();
  check('met of the counted wishes', await summary() === 'Im Plan erfüllt: 1 von 4 gezählten Wünschen.', await summary());
  check('the filter offers everybody and the people with wishes', (await dialog.locator('#wish-overview-person option').allTextContents()).join(' | ')
    === ['Alle Personen (5 Wünsche)', ...[[name(p1), 3], [name(p2), 2]].sort((a, b) => a[0].localeCompare(b[0], 'de')).map(([n, c]) => `${n} (${c})`)].join(' | '));
  await dialog.locator('#wish-overview-person').selectOption(p2.id);
  check('filtered by person', JSON.stringify(await rows()) === JSON.stringify(expected.filter((r) => r[0] === name(p2)))
    && await summary() === 'Im Plan erfüllt: 0 von 2 gezählten Wünschen.', await summary());
  check('only reading: no field to enter or change', await dialog.locator('input, textarea').count() === 0
    && await dialog.getByRole('button', { name: /Ändern|Entfernen|Hinzufügen|Speichern/ }).count() === 0);
  await page.keyboard.press('Escape');
  check('Escape closes and the keyboard is back on the button', await dialog.count() === 0
    && await page.evaluate(() => document.activeElement?.id) === 'wish-overview-open');

  // Im Plan zeigen by keyboard, with an area shown that hides the row
  const area = p1.areaIds[0];
  await page.selectOption('#area', area);
  check('the area hides the second person', await page.locator(`[data-cell="${p2.id}|${day(7)}"]`).count() === 0);
  await opener.focus();
  await page.keyboard.press('Enter');
  await dialog.waitFor();
  await dialog.locator('#wish-overview-person').selectOption(p2.id);
  const show = dialog.getByRole('button', { name: `Im Plan zeigen: ${name(p2)}, Do 07.01.` });
  await show.focus();
  await page.keyboard.press('Enter');
  await page.waitForFunction(() => !document.querySelector('dialog.wish-overview'));
  check('Im Plan zeigen: area cleared, the keyboard on the cell', await page.inputValue('#area') === ''
    && await page.evaluate(() => document.activeElement?.dataset?.cell) === `${p2.id}|${day(7)}`,
  `${await page.inputValue('#area')} ${await page.evaluate(() => document.activeElement?.dataset?.cell)}`);
  check('the cleared area is remembered', await page.evaluate(() => sessionStorage.getItem('roster-area')) === '');

  // the link to Eingaben closes the dialog and goes there
  await opener.click();
  await dialog.getByRole('link', { name: 'Eingaben' }).click();
  await page.waitForURL((u) => u.hash === '#/eingaben');
  check('the link to Eingaben closes the list', await dialog.count() === 0);

  // without a plan: the wishes without results and a note
  planned = false;
  await page.goto(`${base}/#/plan`);
  await page.locator('table.roster[role=grid]').waitFor();
  await opener.click();
  await dialog.waitFor();
  check('without a plan: a note, no results', (await dialog.locator('p.alert').textContent()).startsWith('Noch kein Plan')
    && await dialog.locator('[data-wish-summary]').count() === 0 && await dialog.locator('thead th').count() === 4
    && await dialog.locator('tbody tr').count() === 5);
  // leaving the plan (Back) closes the list with the page
  await page.goBack();
  await page.waitForFunction(() => location.hash === '#/eingaben' && document.querySelector('#inputs-filter'));
  check('leaving the plan closes the list', await dialog.count() === 0);

  // opened while a run goes on: no results; when it ends, the list shows them, with the person chosen before
  planned = true;
  solving = true;
  await page.goto(`${base}/#/plan`);
  await page.locator('table.roster[role=grid]').waitFor();
  await opener.click();
  await dialog.waitFor();
  check('during a run: a note, no results', (await dialog.locator('p.alert').textContent()).startsWith('Die Planung läuft')
    && await dialog.locator('[data-wish-summary]').count() === 0);
  await dialog.locator('#wish-overview-person').selectOption(p2.id);
  solving = false;
  await page.locator('dialog.wish-overview [data-wish-summary]').waitFor({ timeout: 15000 }).catch(() => {});
  check('the run ended: the list shows the results for the same person', await dialog.locator('p.alert').count() === 0
    && await dialog.locator('#wish-overview-person').inputValue() === p2.id
    && JSON.stringify(await rows()) === JSON.stringify(expected.filter((r) => r[0] === name(p2))), JSON.stringify(await rows()));
  await page.keyboard.press('Escape');

  // viewers get no wishes and no button
  const viewer = await login('ansicht');
  await viewer.goto(`${base}/#/plan`);
  await viewer.locator('table.roster[role=grid]').waitFor();
  check('viewers have no Wünsche ansehen', await viewer.locator('#wish-overview-open').count() === 0);
} finally {
  await browser.close();
  server.kill();
}
process.exit(failed ? 1 : 0);
