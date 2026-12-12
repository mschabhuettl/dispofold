// Playwright check of the Eingaben page: one person field at the top for the forms (without a person the forms ask to
// choose one; the lists show everybody or that person). Every "Hinzufügen" and "Entfernen" is saved at once (one PUT,
// no save bar, nothing to ask when leaving after saving; typed and not saved input asks before leaving the page or
// changing the month), the toast offers "Rückgängig", which sends the inverse. Dates are typed
// (native date fields) with an optional end: absences are shown as ranges (one row per range of consecutive days of a
// person and type) and stored per day, a range inside another one splits it; wishes and Vorgaben get one entry per day.
// "Frei" is one form with "gewünscht" (wish OFF) and "sicher" (Vorgabe without a shift). After someone else saved: the
// change is made again on the newer version if its days are as they were, otherwise it is dropped with a message; an
// undo then is no longer possible. Links to the sections, the wish count with the real limit, the shift of a wish only
// for the kinds that need one. Demo data of the dev server (mock API), month 2027-01.
//   npm run build && node scripts/check-inputs.mjs     (Chromium via `npx playwright install chromium`)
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

/** Ranges as the page should show them: consecutive days of one person with one type. */
function ranges(absences) {
  const next = (d) => new Date(Date.parse(`${d}T00:00:00Z`) + 86400000).toISOString().slice(0, 10);
  const sorted = [...absences].sort((a, b) => a.personId.localeCompare(b.personId) || a.date.localeCompare(b.date));
  const out = [];
  for (const a of sorted) {
    const last = out.at(-1);
    if (last && last.personId === a.personId && last.typeCode === a.typeCode && next(last.to) === a.date) last.to = a.date;
    else out.push({ personId: a.personId, typeCode: a.typeCode, from: a.date, to: a.date });
  }
  return out;
}
const day = (n) => `${month}-${String(n).padStart(2, '0')}`;

const browser = await launchBrowser();
try {
  const context = await browser.newContext({ locale: 'de-DE', viewport: { width: 1600, height: 900 } });
  await context.addInitScript((m) => sessionStorage.setItem('month', m), month);
  const page = await context.newPage();
  page.on('pageerror', (e) => check('no page error', false, e.message));
  const dialogs = [];
  let dismiss = false; // answer "Abbrechen" to the next questions
  page.on('dialog', (d) => { dialogs.push(d.message()); return dismiss ? d.dismiss() : d.accept(); });
  const puts = [];
  page.on('request', (r) => { if (r.method() === 'PUT' && r.url().endsWith(`/api/periods/${month}`)) puts.push(r.postDataJSON()); });
  await page.goto(`${base}/login.html`);
  await page.fill('#j_username', 'planung');
  await page.fill('#j_password', 'x');
  await Promise.all([page.waitForURL((u) => !u.pathname.endsWith('login.html')), page.click('button[type=submit]')]);
  const { dataset, period, rules } = await page.evaluate(async (m) => {
    await fetch('/api/import/demo', { method: 'POST' });
    return { dataset: await (await fetch('/api/dataset')).json(), period: await (await fetch(`/api/periods/${m}`)).json(),
      rules: await (await fetch('/api/rules')).json() };
  }, month);
  const name = (p) => `${p.lastName} ${p.firstName}`;
  // a person with wishes and without absences this month
  const person = dataset.people.find((p) => period.wishes.some((w) => w.personId === p.id) && !period.absences.some((a) => a.personId === p.id));
  const other = dataset.people.find((p) => p.id !== person.id);
  const serverPeriod = () => page.evaluate(async (m) => (await fetch(`/api/periods/${m}`)).json(), month);
  /** Someone else saves an entry (replacing that person's entry on that day in the list). */
  const foreign = (list, entry) => page.evaluate(async ([m, list, entry]) => {
    const p = await (await fetch(`/api/periods/${m}`)).json();
    p[list] = [...p[list].filter((e) => !(e.personId === entry.personId && e.date === entry.date)), entry];
    await fetch(`/api/periods/${m}`, { method: 'PUT', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(p) });
  }, [month, list, entry]);
  /** Runs an action of the page; returns the PUTs it sent and the toast it ended with. */
  const act = async (action) => {
    const n = puts.length;
    await page.evaluate(() => { document.getElementById('toast').hidden = true; });
    await action();
    await page.waitForFunction(() => !document.getElementById('toast').hidden);
    await page.waitForTimeout(50);
    return { sent: puts.slice(n), toast: await page.locator('#toast span').textContent() };
  };
  const undo = async () => {
    const n = puts.length;
    await page.locator('#toast .toast-action').click();
    // the toast closes on the click and opens again with the answer, without an action
    await page.waitForFunction(() => !document.getElementById('toast').hidden && !document.querySelector('#toast .toast-action'));
    await page.waitForTimeout(50);
    return { sent: puts.slice(n), toast: await page.locator('#toast span').textContent() };
  };

  await page.goto(`${base}/#/eingaben`);
  await page.locator('#inputs-filter').waitFor();
  const absenceRows = page.locator('[data-table="absences"] tbody tr');
  const cells = (locator) => locator.evaluateAll((trs) => trs.map((tr) => [...tr.children].map((td) => td.textContent)));
  const expected = ranges(period.absences);
  check('one row per range, not per day', await absenceRows.count() === expected.length && expected.length < period.absences.length,
    `${await absenceRows.count()} rows, ${expected.length} ranges, ${period.absences.length} days`);

  // Without a person: the forms ask to choose one; there is no person field in the forms and no save bar.
  const visible = (selector) => page.locator(selector).evaluateAll((els) => els.filter((e) => e.checkVisibility()).length);
  check('without a person the forms ask for one', await visible('.inputs-form') === 0 && await visible('.inputs-choose') === 4
    && (await page.locator('.inputs-choose').first().textContent()) === 'Zuerst oben eine Person wählen, dann hier eingeben.');
  check('no person field in the forms', await page.locator('#abs-person, #wish-person, #fix-person').count() === 0);
  check('no save bar and no Speichern', await page.locator('.save-bar').count() === 0
    && await page.getByRole('button', { name: 'Speichern' }).count() === 0);
  await page.selectOption('#inputs-filter', person.id);
  check('with a person the forms are there', await visible('.inputs-form') === 4 && await visible('.inputs-choose') === 0);
  check('the date fields are limited to the month', await page.getAttribute('#abs-from', 'min') === day(1) && await page.getAttribute('#fix-to', 'max') === day(31)
    && await page.getAttribute('#wish-date', 'type') === 'date');

  // Enter a range: saved at once as one record per day, shown as one row.
  const absences = page.locator('section[aria-labelledby="h-absences"]');
  const enter = (from, to, type) => act(async () => {
    await page.fill('#abs-from', from);
    await page.fill('#abs-to', to);
    await page.selectOption('#abs-type', type);
    await absences.getByRole('button', { name: 'Hinzufügen' }).click();
  });
  let r = await enter(day(10), day(14), 'U');
  check('Hinzufügen saves at once', r.sent.length === 1 && r.toast === 'Hinzugefügt und gespeichert.'
    && await page.locator('#toast .toast-action').textContent() === 'Rückgängig', JSON.stringify(r.toast));
  let mine = r.sent[0].absences.filter((a) => a.personId === person.id);
  check('saved as one record per day', mine.length === 5 && mine.every((a, i) => a.date === day(10 + i) && a.typeCode === 'U'
    && Object.keys(a).sort().join() === 'date,personId,typeCode'), JSON.stringify(mine));
  check('other absences unchanged', r.sent[0].absences.length === period.absences.length + 5);
  const own = async () => (await cells(absenceRows)).filter((row) => row[1] === name(person));
  let rows = await own();
  check('range entered as one row', rows.length === 1 && rows[0][0] === 'So 10.01. bis Do 14.01.' && rows[0][3] === '5', JSON.stringify(rows));

  // Wrong dates are refused and nothing is sent.
  r = await enter(day(14), day(10), 'K');
  check('end before start refused', r.toast === 'Das Ende liegt vor dem Beginn.' && r.sent.length === 0 && (await own()).length === 1, r.toast);
  r = await enter('', '', 'K');
  check('no date refused', r.toast === 'Bitte ein Datum eingeben.' && r.sent.length === 0, r.toast);
  r = await enter(day(30), '2027-02-02', 'K');
  check('days outside the month refused', r.toast === 'Bitte nur Tage im Jänner 2027 eingeben.' && r.sent.length === 0, r.toast);

  // A single day (no end) inside the range splits it; Rückgängig sends the range back.
  r = await enter(day(12), '', 'K');
  rows = await own();
  check('a range inside another splits it', JSON.stringify(rows.map((row) => [row[0], row[2].split(' ')[0], row[3]]))
    === JSON.stringify([['So 10.01. bis Mo 11.01.', 'U', '2'], ['Di 12.01.', 'K', '1'], ['Mi 13.01. bis Do 14.01.', 'U', '2']]), JSON.stringify(rows));
  r = await undo();
  mine = r.sent[0]?.absences.filter((a) => a.personId === person.id) ?? [];
  check('Rückgängig sends the inverse', r.sent.length === 1 && r.toast === 'Rückgängig gemacht' && mine.length === 5 && mine.every((a) => a.typeCode === 'U'),
    `${r.toast} ${JSON.stringify(mine)}`);
  check('after Rückgängig one row again', (await own()).length === 1);

  // The person: absences, wishes and Vorgaben of that person only.
  const personColumn = async (section) => (await cells(page.locator(`section[aria-labelledby="h-${section}"] table tbody tr`))).map((row) => row[1]);
  const shownAbsences = await personColumn('absences');
  const shownWishes = await personColumn('wishes');
  check('absences of the person only', shownAbsences.length === 1 && shownAbsences.every((n) => n === name(person)), shownAbsences.join(' | '));
  check('wishes of the person only', shownWishes.length === period.wishes.filter((w) => w.personId === person.id).length
    && shownWishes.every((n) => n === name(person)), shownWishes.join(' | '));
  check('Vorgaben of the person only', (await personColumn('fixed')).every((n) => n === name(person)));

  // Removing a row removes all its days at once.
  r = await act(() => absences.getByRole('button', { name: `Abwesenheit So 10.01. bis Do 14.01. ${name(person)} entfernen` }).click());
  check('Entfernen saves at once', r.sent.length === 1 && r.toast === 'Entfernt und gespeichert.'
    && !r.sent[0].absences.some((a) => a.personId === person.id) && r.sent[0].absences.length === period.absences.length, r.toast);
  check('removing keeps the other lists', r.sent[0].wishes.length === period.wishes.length && r.sent[0].fixed.length === period.fixed.length);

  // An absence on a duty fixed in the plan: the message says that planning again keeps the duty
  const fixedShift = dataset.shifts.find((s) => person.areaIds.includes(s.areaId)).id;
  await page.route(`**/api/plans/${month}`, async (route) => {
    const s = await (await route.fetch()).json();
    s.plan.assignments = [...s.plan.assignments.filter((a) => !(a.personId === person.id && a.date === day(25))),
      { personId: person.id, date: day(25), shiftId: fixedShift, compRest: false, pinned: true }];
    await route.fulfill({ json: s });
  });
  await page.reload();
  await page.selectOption('#inputs-filter', person.id);
  r = await enter(day(25), '', 'U');
  check('absence on a fixed duty: planning again keeps it', r.sent.length === 1
    && r.toast === 'Hinzugefügt und gespeichert. Am Mo 25.01. ist ein Dienst fixiert: Neu planen ändert ihn nicht, der Konflikt bleibt, bis der Dienst im Dienstplan entfernt ist.', r.toast);
  r = await enter(day(26), '', 'U');
  check('absence without a fixed duty: the plain message', r.toast === 'Hinzugefügt und gespeichert.', r.toast);
  await page.unroute(`**/api/plans/${month}`);
  r = await act(() => absences.getByRole('button', { name: `Abwesenheit Mo 25.01. bis Di 26.01. ${name(person)} entfernen` }).click());
  check('and removed again', !r.sent[0].absences.some((a) => a.personId === person.id), r.toast);

  // Frei: "gewünscht" is a wish OFF per day, "sicher" a Vorgabe without a shift.
  const freeForm = page.locator('section[aria-labelledby="h-free"]');
  const free = (from, to, kind) => act(async () => {
    await page.fill('#free-from', from);
    await page.fill('#free-to', to);
    await page.selectOption('#free-kind', kind);
    await freeForm.getByRole('button', { name: 'Hinzufügen' }).click();
  });
  check('Frei offers gewünscht and sicher', (await page.locator('#free-kind option').allTextContents()).join() === 'gewünscht,sicher');
  r = await free(day(20), day(22), 'wish');
  const offWishes = r.sent[0]?.wishes.filter((w) => w.personId === person.id && w.date >= day(20) && w.date <= day(22)) ?? [];
  check('frei gewünscht: one wish OFF per day', offWishes.length === 3 && offWishes.every((w) => w.kind === 'OFF' && w.shiftId === null), JSON.stringify(offWishes));
  const wishRows = async () => (await cells(page.locator('section[aria-labelledby="h-wishes"] tbody tr'))).filter((row) => row[1] === name(person));
  check('frei gewünscht in the list of wishes', (await wishRows()).filter((row) => row[2] === 'frei gewünscht').length >= 3);
  r = await free(day(25), '', 'fixed');
  const offFixed = r.sent[0]?.fixed.filter((f) => f.personId === person.id && f.date === day(25)) ?? [];
  check('frei sicher: a Vorgabe without a shift', offFixed.length === 1 && offFixed[0].shiftId === null, JSON.stringify(offFixed));
  const fixedRows = async () => (await cells(page.locator('section[aria-labelledby="h-fixed"] tbody tr'))).filter((row) => row[1] === name(person));
  check('frei sicher in the list of Vorgaben', (await fixedRows()).some((row) => row[0] === 'Mo 25.01.' && row[2] === 'frei sicher'), JSON.stringify(await fixedRows()));

  // Wishes: kinds arbeiten / Schicht ... / nicht Schicht ... (no frei here), the shift only for the kinds that need one.
  check('wish kinds', (await page.locator('#wish-kind option').allTextContents()).join() === 'arbeiten,Schicht …,nicht Schicht …',
    (await page.locator('#wish-kind option').allTextContents()).join());
  for (const [kind, needed] of [['DUTY', false], ['SHIFT', true], ['NOT_SHIFT', true]]) {
    await page.selectOption('#wish-kind', kind);
    check(`wish ${kind}: shift ${needed ? 'to choose' : 'disabled'}`, await page.locator('#wish-shift').isEnabled() === needed);
  }
  const areaShifts = dataset.shifts.filter((s) => person.areaIds.includes(s.areaId));
  check('the shifts are those of the person', (await page.locator('#wish-shift option').count()) === areaShifts.length);
  const wishForm = page.locator('section[aria-labelledby="h-wishes"]');
  r = await act(async () => {
    await page.selectOption('#wish-kind', 'SHIFT');
    await page.selectOption('#wish-shift', areaShifts[0].id);
    await page.fill('#wish-date', day(5));
    await page.fill('#wish-to', day(6));
    await wishForm.getByRole('button', { name: 'Hinzufügen' }).click();
  });
  const shiftWishes = r.sent[0]?.wishes.filter((w) => w.personId === person.id && (w.date === day(5) || w.date === day(6))) ?? [];
  check('a wish for a range: one per day', shiftWishes.length === 2 && shiftWishes.every((w) => w.kind === 'SHIFT' && w.shiftId === areaShifts[0].id), JSON.stringify(shiftWishes));
  check('the wish is shown with its shift', (await wishRows()).some((row) => row[0] === 'Di 05.01.' && row[2] === `Schicht ${areaShifts[0].code} ${areaShifts[0].name}`));
  const headings = await page.locator('section[aria-labelledby="h-wishes"] thead th').allTextContents();
  const heading = headings.find((x) => x.startsWith('Wünsche dieser Person'));
  check('wish count heading with the limit', heading === `Wünsche dieser Person (max. ${rules.maxWishesPerPerson})`, headings.join(' | '));

  // Vorgaben for a range: one per day, only shifts to choose (frei is under Frei).
  check('Vorgabe: shifts only', (await page.locator('#fix-shift option').allTextContents()).every((o) => !o.startsWith('frei')));
  r = await act(async () => {
    await page.selectOption('#fix-shift', areaShifts[0].id);
    await page.fill('#fix-date', day(7));
    await page.fill('#fix-to', day(8));
    await page.locator('section[aria-labelledby="h-fixed"]').getByRole('button', { name: 'Hinzufügen' }).click();
  });
  const fixedDays = r.sent[0]?.fixed.filter((f) => f.personId === person.id && (f.date === day(7) || f.date === day(8))) ?? [];
  check('a Vorgabe for a range: one per day', fixedDays.length === 2 && fixedDays.every((f) => f.shiftId === areaShifts[0].id), JSON.stringify(fixedDays));
  const added = await page.locator('tr.row-added').evaluateAll((trs) => trs.map((tr) => {
    const b = tr.getBoundingClientRect();
    return { text: tr.textContent, inView: b.top >= 0 && b.bottom <= window.innerHeight };
  }));
  check('the new rows are marked and in view', added.length === 2 && added.every((a) => a.inView), JSON.stringify(added));
  // an absence on the day of a Vorgabe with a duty: the message says to remove the Vorgabe, not the plan cell
  r = await enter(day(7), '', 'U');
  check('absence on a Vorgabe: remove it under Vorgaben', r.toast === 'Hinzugefügt und gespeichert. Am Do 07.01. gibt eine Vorgabe einen Dienst vor: '
    + 'Neu planen ändert ihn nicht, der Konflikt bleibt, bis die Vorgabe unter „Vorgaben“ entfernt ist.', r.toast);
  r = await undo();
  check('and taken back', r.toast === 'Rückgängig gemacht' && !r.sent[0].absences.some((a) => a.personId === person.id && a.date === day(7)), r.toast);

  // The answer names the plan cell a Vorgabe replaced: its undo sends it back with the plan's fingerprint.
  const replacedCell = { personId: person.id, date: day(9), shiftId: areaShifts[0].id, compRest: false, pinned: false };
  const periodUrl = `**/api/periods/${month}`;
  await page.route(periodUrl, async (route) => {
    if (route.request().method() !== 'PUT') return route.continue();
    const res = await route.fetch();
    return route.fulfill({ response: res, json: { ...(await res.json()), replacedCells: [replacedCell], planHash: 'h1' } });
  });
  await act(async () => {
    await page.fill('#fix-date', day(9));
    await page.fill('#fix-to', '');
    await page.locator('section[aria-labelledby="h-fixed"]').getByRole('button', { name: 'Hinzufügen' }).click();
  });
  await page.unroute(periodUrl);
  r = await undo();
  const undone = r.sent[0];
  check('the undo of a Vorgabe sends back the cell it replaced', JSON.stringify(undone?.restoreCells) === JSON.stringify([replacedCell])
    && undone.restoreHash === 'h1' && !('replacedCells' in undone) && !('planHash' in undone)
    && !undone.fixed.some((f) => f.personId === person.id && f.date === day(9)), JSON.stringify(undone));

  // Someone else saved other days meanwhile: their change is loaded and this one made again on it.
  await foreign('absences', { personId: other.id, date: day(3), typeCode: 'K' });
  r = await enter(day(18), day(19), 'U');
  const last = r.sent.at(-1);
  check('an ordinary save sends nothing to restore', r.sent.every((p) => !('restoreCells' in p || 'restoreHash' in p || 'replacedCells' in p || 'planHash' in p)));
  check('after a conflict the change is made again', r.sent.length === 2 && r.toast.startsWith('Gespeichert. Jemand anderes')
    && last.absences.some((a) => a.personId === other.id && a.date === day(3) && a.typeCode === 'K')
    && last.absences.filter((a) => a.personId === person.id).length === 2, r.toast);
  let now = await serverPeriod();
  check('both changes are on the server', now.absences.some((a) => a.personId === other.id && a.date === day(3))
    && now.absences.filter((a) => a.personId === person.id).length === 2);
  await page.selectOption('#inputs-filter', '');
  check('the other change is shown', (await cells(absenceRows)).some((row) => row[1] === name(other) && row[0].startsWith('So 03.01.')));
  await page.selectOption('#inputs-filter', person.id);

  // Someone else changed the same day meanwhile: nothing is overwritten, the newer version is loaded.
  await foreign('wishes', { personId: person.id, date: day(27), kind: 'DUTY', shiftId: null });
  r = await free(day(27), '', 'wish');
  now = await serverPeriod();
  check('a change of the same day is not made', r.sent.length === 1 && r.toast.startsWith('Nicht gespeichert: jemand anderes hat diese Tage')
    && now.wishes.some((w) => w.personId === person.id && w.date === day(27) && w.kind === 'DUTY'), r.toast);
  check('the newer version is shown', (await wishRows()).some((row) => row[0] === 'Mi 27.01.' && row[2] === 'arbeiten'));

  // Rückgängig after someone else saved: refused, the newer version loaded.
  r = await free(day(29), '', 'fixed');
  await foreign('fixed', { personId: other.id, date: day(2), shiftId: null });
  r = await undo();
  now = await serverPeriod();
  check('Rückgängig after another save is refused', r.toast.startsWith('Rückgängig ist nicht mehr möglich')
    && now.fixed.some((f) => f.personId === person.id && f.date === day(29)) && now.fixed.some((f) => f.personId === other.id && f.date === day(2)), r.toast);

  // Links to the three sections with a list: each brings its heading to the top of the window
  await page.evaluate(() => window.scrollTo(0, 0));
  const jumps = await page.locator('nav.jump-links button').allTextContents();
  check('links to the sections', jumps.join() === 'Abwesenheiten,Wünsche,Vorgaben', jumps.join());
  for (const [label, id] of [['Vorgaben', 'h-fixed'], ['Wünsche', 'h-wishes'], ['Abwesenheiten', 'h-absences']]) {
    await page.locator('nav.jump-links').getByRole('button', { name: label }).click();
    // at the top of the window, or in view with the page scrolled to its end (the last section)
    const { top, end } = await page.locator(`#${id}`).evaluate((e) => ({ top: e.getBoundingClientRect().top,
      end: window.scrollY + window.innerHeight >= document.scrollingElement.scrollHeight - 1 }));
    check(`link ${label} shows its section`, top >= -1 && (top < 60 || (end && top < 700)) && page.url().endsWith('#/eingaben'),
      `${top} ${end} ${page.url()}`);
  }

  // A second click while a change is being saved is ignored: one change, one PUT.
  await page.fill('#abs-from', day(30));
  await page.fill('#abs-to', '');
  const putsBefore = puts.length;
  await act(() => absences.getByRole('button', { name: 'Hinzufügen' }).evaluate((b) => { b.click(); b.click(); }));
  await page.waitForTimeout(300);
  check('a double click saves once', puts.length - putsBefore === 1, String(puts.length - putsBefore));

  // Leaving after changes asks nothing (everything is saved), and the undo of this page ends with it.
  await page.click('#nav a[data-group="people"]');
  await page.waitForURL((u) => u.hash !== '#/eingaben');
  check('leaving asks nothing', dialogs.length === 0, dialogs.join(' | '));
  const before = puts.length;
  await page.locator('#toast .toast-action').click();
  await page.waitForTimeout(500);
  check('no undo after leaving the page', puts.length === before && (await serverPeriod()).absences.some((a) => a.personId === person.id && a.date === day(30)));

  // The day of a Vorgabe links to the person's cell in the Dienstplan (keyboard: Enter on the link).
  await page.goto(`${base}/#/eingaben`);
  const fixLink = page.locator('section[aria-labelledby="h-fixed"] tbody tr a[href^="#/plan/"]').first();
  await fixLink.waitFor();
  const fixTarget = decodeURIComponent((await fixLink.getAttribute('href')).replace('#/plan/', '')).split('/').join('|');
  await fixLink.focus();
  await page.keyboard.press('Enter');
  await page.waitForFunction((key) => document.activeElement?.dataset?.cell === key, fixTarget, { timeout: 10000 }).catch(() => {});
  check('Eingaben: Enter on a day opens the Dienstplan on that cell', await page.evaluate(() => document.activeElement?.dataset?.cell) === fixTarget, fixTarget);

  // A person whose areas have no shift: the Vorgabe form says so and cannot save (it would save a free day).
  const noShift = { ...other, areaIds: ['NONE'] };
  await page.route('**/api/dataset', async (route) => {
    const res = await route.fetch();
    const data = await res.json();
    await route.fulfill({ response: res, json: { ...data, people: data.people.map((p) => (p.id === other.id ? noShift : p)) } });
  });
  await page.reload();
  await page.goto(`${base}/#/eingaben`);
  await page.locator('#inputs-filter').waitFor();
  await page.selectOption('#inputs-filter', other.id);
  const fixForm = page.locator('#fix-shift').locator('xpath=ancestor::div[contains(@class, "inputs-form")]');
  const hint = page.getByText('In den Bereichen dieser Person gibt es keine Schicht, daher keine Vorgabe mit Dienst.');
  check('no shift in the areas: hint and a disabled Vorgabe form', await hint.isVisible()
    && await fixForm.getByRole('button', { name: 'Hinzufügen' }).isDisabled() && await page.locator('#fix-shift').isDisabled());
  // the wish form says why instead of an empty shift choice, and offers only "arbeiten"
  const wishHint = page.getByText('In den Bereichen dieser Person gibt es keine Schicht, daher kein Wunsch nach einer Schicht.');
  const shiftKindDisabled = () => page.locator('#wish-kind option[value="SHIFT"]').evaluate((o) => o.disabled);
  check('no shift in the areas: the wish form says why instead of an empty shift choice', await wishHint.isVisible()
    && !(await page.locator('#wish-shift').isVisible()) && await page.locator('#wish-kind').inputValue() === 'DUTY'
    && await shiftKindDisabled());
  await page.selectOption('#inputs-filter', person.id);
  check('with shifts the Vorgabe form works again', !(await hint.isVisible())
    && await fixForm.getByRole('button', { name: 'Hinzufügen' }).isEnabled());
  check('with shifts the wish form offers them again', !(await wishHint.isVisible())
    && await page.locator('#wish-shift').isVisible() && !(await shiftKindDisabled()));

  await page.unroute('**/api/dataset');
  // Quick entry of wishes: a person found by typing, days as text, free days and a duty wish in one request, one undo.
  await page.reload(); // the page keeps the dataset it read; the route above changed it
  await page.locator('#quick-person').waitFor();
  const quickPerson = dataset.people.find((p) => p.id !== person.id && !period.wishes.some((w) => w.personId === p.id) && shiftsOf(p).length);
  function shiftsOf(p) { return dataset.shifts.filter((s) => p.areaIds.includes(s.areaId)); }
  const quickShift = shiftsOf(quickPerson)[0];
  await page.fill('#quick-person', name(quickPerson));
  await page.fill('#quick-free', '3, 5-6');
  await page.selectOption('#quick-duty', `SHIFT:${quickShift.id}`);
  await page.fill('#quick-duty-days', '20');
  r = await act(() => page.press('#quick-duty-days', 'Enter'));
  const quickWishes = r.sent[0]?.wishes.filter((w) => w.personId === quickPerson.id) ?? [];
  check('quick entry: free days and a shift wish in one request', r.sent.length === 1 && quickWishes.length === 4
    && quickWishes.filter((w) => w.kind === 'OFF').map((w) => w.date).join() === `${day(3)},${day(5)},${day(6)}`
    && quickWishes.some((w) => w.kind === 'SHIFT' && w.date === day(20) && w.shiftId === quickShift.id), JSON.stringify(quickWishes));
  check('quick entry: the form is empty and ready for the next person', await page.inputValue('#quick-person') === ''
    && await page.evaluate(() => document.activeElement.id) === 'quick-person');
  r = await undo();
  check('quick entry: one undo takes all four back', r.sent.length === 1 && r.sent[0].wishes.every((w) => w.personId !== quickPerson.id), r.toast);
  await page.fill('#quick-person', 'zzzzzz');
  await page.fill('#quick-free', '3');
  r = await act(() => page.press('#quick-free', 'Enter')).catch(() => ({ sent: [] }));
  check('quick entry: an unknown person is refused with a message', r.sent.length === 0 && (await page.locator('.quick-form + p[role=alert]').textContent()).includes('Keine Person'));
  await page.fill('#quick-person', name(quickPerson));
  await page.fill('#quick-free', '40');
  await page.press('#quick-free', 'Enter');
  check('quick entry: a day outside the month is refused with the day named', (await page.locator('.quick-form + p[role=alert]').textContent()).includes('„40“'));

  // Typed and not saved (the refused entry above): leaving the page or changing the month asks; "Abbrechen" stays.
  dismiss = true;
  let asked = dialogs.length;
  await page.click('#nav a[data-group="people"]');
  await page.waitForTimeout(300);
  check('unsaved input: leaving the page asks, Abbrechen stays', dialogs.length === asked + 1
    && dialogs.at(-1).startsWith('Es gibt ungespeicherte Änderungen') && page.url().endsWith('#/eingaben')
    && await page.inputValue('#quick-free') === '40', dialogs.join(' | '));
  asked = dialogs.length;
  await page.click('#month-next');
  await page.waitForTimeout(300);
  check('unsaved input: changing the month asks, Abbrechen keeps the month', dialogs.length === asked + 1
    && await page.inputValue('#month') === month && await page.inputValue('#quick-free') === '40');
  // a date typed into an add form counts too
  await page.fill('#quick-person', '');
  await page.fill('#quick-free', '');
  await page.selectOption('#inputs-filter', person.id);
  await page.fill('#wish-date', day(12));
  asked = dialogs.length;
  await page.click('#nav a[data-group="people"]');
  await page.waitForTimeout(300);
  check('unsaved input: a date in an add form asks too', dialogs.length === asked + 1 && page.url().endsWith('#/eingaben'));
  // emptied: leaving asks nothing
  dismiss = false;
  await page.fill('#wish-date', '');
  asked = dialogs.length;
  await page.click('#nav a[data-group="people"]');
  await page.waitForURL((u) => u.hash !== '#/eingaben');
  check('empty forms: leaving asks nothing', dialogs.length === asked, dialogs.slice(asked).join(' | '));

  // Refresh on its own every 30 s (the page clock is run forward): a wish saved by someone else shows without reload,
  // not while the focus is in a field, and what is typed in a form stays.
  await page.clock.install();
  await page.goto(`${base}/#/eingaben`);
  await page.reload();
  await page.locator('#inputs-filter').waitFor();
  await page.selectOption('#inputs-filter', quickPerson.id);
  await page.locator('h1').click(); // the focus out of the person choice
  const ownWishRows = page.locator('section[aria-labelledby="h-wishes"] tbody tr');
  const rowsAfter = async (n) => {
    await page.clock.fastForward(31000);
    for (let i = 0; i < 30 && await ownWishRows.count() !== n; i++) await new Promise((res) => setTimeout(res, 100));
    return ownWishRows.count();
  };
  check('auto refresh: starts without wishes of the person', await ownWishRows.count() === 0);
  await foreign('wishes', { personId: quickPerson.id, date: day(8), kind: 'OFF', shiftId: null });
  check('auto refresh: a wish saved by someone else shows after 30 s', await rowsAfter(1) === 1);
  await page.fill('#quick-free', '9');
  await foreign('wishes', { personId: quickPerson.id, date: day(9), kind: 'OFF', shiftId: null });
  check('auto refresh: waits while the focus is in a field', await rowsAfter(2) === 1);
  await page.locator('h1').click();
  check('auto refresh: shows it after the field is left', await rowsAfter(2) === 2);
  check('auto refresh: typed input stays', await page.inputValue('#quick-free') === '9');
  await page.fill('#quick-free', '');
  // "Ändern" of a wish that someone else changes meanwhile: saving is refused, their change stays
  await ownWishRows.filter({ hasText: '08.01.' }).getByRole('button', { name: 'Ändern' }).click();
  await page.fill('#quick-free', '10');
  await page.locator('h1').click();
  await foreign('wishes', { personId: quickPerson.id, date: day(8), kind: 'DUTY', shiftId: null });
  await page.clock.fastForward(31000);
  for (let i = 0; i < 30 && !(await ownWishRows.filter({ hasText: '08.01.' }).innerText()).includes('arbeiten'); i++) await new Promise((res) => setTimeout(res, 100));
  const putsBeforeEdit = puts.length;
  await page.getByRole('button', { name: 'Wünsche eintragen' }).click();
  await page.waitForTimeout(300);
  const editNote = await page.locator('.quick-form + p').textContent();
  const day8 = (await serverPeriod()).wishes.find((w) => w.personId === quickPerson.id && w.date === day(8));
  check('changing a wish someone else changed meanwhile is refused', puts.length === putsBeforeEdit
    && editNote.startsWith('Nicht gespeichert') && day8?.kind === 'DUTY', `${editNote} ${JSON.stringify(day8)}`);
  await page.fill('#quick-person', '');
  await page.fill('#quick-free', '');
} finally {
  await browser.close();
  server.kill();
}
if (failed) process.exit(1);
console.log('inputs checked');
