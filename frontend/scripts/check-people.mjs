// Playwright check of the Personen pages: the list searches by name, short name and area name and links to the page
// of each person; planners edit everything about a person in the one form there (master data, usual mix,
// per area its state (planbar, nur von Hand, nie, nicht dabei) with its exceptions folded below it, a whole area
// entered shift by shift reading as its state), create and remove a person; the matrix of all people and areas
// (click, keyboard, several at once, filter, save, read only for viewers), its header row and name column stuck while
// scrolling (also dark and at 390 px), the same with areas as rows, and one area with its people per state; the switch "Aus dem Quellsystem nicht mehr
// übernehmen" (also for an exclusion the source applied) greys the person out in the list and is in the corrections
// file until taken back; the order of an area's people (Stammdaten, Vorrang) with the keyboard, from the history and per area; something typed into the form of a person or of Stammdaten and not saved, or ticked in the list, asks before the page is left, another form opened or the window closed, and stays when removing a person or setting lengths is refused because someone else saved; a question of a page is not asked once the page is left; viewers get no form, no switch, no "Person anlegen" and no personal data from the server. Demo data of the dev server (mock API), month 2027-01 planned.
//   npm run build && node scripts/check-people.mjs     (Chromium via `npx playwright install chromium`)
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
  const login = async (user, viewport = { width: 1600, height: 1000 }) => {
    const context = await browser.newContext({ locale: 'de-DE', viewport });
    await context.addInitScript((m) => sessionStorage.setItem('month', m), month);
    const page = await context.newPage();
    page.on('pageerror', (e) => check('no page error', false, e.message));
    page.on('dialog', (d) => d.accept());
    await page.goto(`${base}/login.html`);
    await page.fill('#j_username', user);
    await page.fill('#j_password', 'x');
    await Promise.all([page.waitForURL((u) => !u.pathname.endsWith('login.html')), page.click('button[type=submit]')]);
    return page;
  };
  const getDataset = (page) => page.evaluate(async () => (await fetch('/api/dataset')).json());
  const personName = (p) => `${p.lastName} ${p.firstName}`;

  const page = await login('planung');
  await page.evaluate(async (m) => {
    await fetch('/api/import/demo', { method: 'POST' });
    await fetch(`/api/plans/${m}/solve`, { method: 'POST', headers: { 'Content-Type': 'application/json', 'If-Match': 'none' }, body: '{"seed":1,"timeLimitSeconds":1}' });
  }, month);
  // waitForFunction does not await an async predicate: poll from here until the solve has ended
  for (const end = Date.now() + 60000; await page.evaluate(async (m) => (await (await fetch(`/api/plans/${m}`)).json()).solving, month);) {
    if (Date.now() > end) throw new Error('solve did not end within 60 s');
    await page.waitForTimeout(500);
  }
  const dataset = await getDataset(page);

  const shiftsOf = (areaId) => dataset.shifts.filter((s) => s.areaId === areaId);
  // a person without restrictions in two areas with at least two shifts each
  const person = dataset.people.find((p) => !dataset.restrictions.some((r) => r.personId === p.id)
    && p.areaIds.filter((a) => shiftsOf(a).length >= 2).length >= 2);
  const [area1, area2] = person.areaIds.filter((a) => shiftsOf(a).length >= 2);
  const areaName = (id) => dataset.areas.find((a) => a.id === id).name;

  // The list: every person, searchable by short name, area name and name.
  await page.goto(`${base}/#/person`);
  await page.locator('#person-search').waitFor();
  const rows = page.locator('[data-table="people"] tbody tr');
  // the cells without the one to choose the person (planners only)
  const visible = () => rows.evaluateAll((trs) => trs.filter((tr) => !tr.hidden).map((tr) => [...tr.children]
    .filter((td) => !td.querySelector('input[data-select-person]')).map((td) => td.textContent)));
  check('list shows every person', (await visible()).length === dataset.people.length, String((await visible()).length));
  check('planners may create a person', await page.getByRole('link', { name: 'Person anlegen' }).count() === 1);
  await page.fill('#person-search', person.shortName.toLowerCase());
  let shown = await visible();
  check('search by short name', shown.some((r) => r[0] === personName(person)) && shown.every((r) => r.join(' ').toLowerCase().includes(person.shortName.toLowerCase())),
    shown.map((r) => r[0]).join(' | '));
  await page.fill('#person-search', areaName(area2));
  shown = await visible();
  check('search by area name', shown.length === dataset.people.filter((p) => p.areaIds.includes(area2)).length && shown.every((r) => r[2].includes(areaName(area2))),
    String(shown.length));
  await page.fill('#person-search', `${person.firstName} ${person.lastName}`);
  shown = await visible();
  check('search by name (both parts)', shown.length >= 1 && shown.every((r) => r[0].includes(person.firstName) && r[0].includes(person.lastName)), shown.map((r) => r[0]).join(' | '));
  await page.fill('#person-search', 'zzzzqq');
  check('no match is said', (await visible()).length === 0 && await page.getByText('Keine Person gefunden.').isVisible());

  // The usual lengths of several people in one change: those shown by the search, then back to the history.
  await page.fill('#person-search', areaName(area2));
  await page.check('#people-select-all');
  const chosenIds = await rows.evaluateAll((trs) => trs.filter((tr) => !tr.hidden).map((tr) => tr.querySelector('input[data-select-person]').dataset.selectPerson));
  check('choosing all chooses those shown', chosenIds.length > 1 && (await page.locator('#people-chosen').innerText()) === `${chosenIds.length} gewählt`,
    await page.locator('#people-chosen').innerText());
  await page.check('input[data-bulk-usual="12"]');
  await page.click('#people-usual-set');
  await page.locator(`td[data-usual="${chosenIds[0]}"]`, { hasText: '12 h und mehr' }).waitFor();
  let stored = await getDataset(page);
  check('the usual length is set for those chosen and no one else', stored.people.every((p) => (chosenIds.includes(p.id)
    ? JSON.stringify(p.usualLengths) === '[12]' : !p.usualLengths)), JSON.stringify(stored.people.map((p) => p.usualLengths ?? null)));
  check('the list shows it', (await page.locator(`td[data-usual="${chosenIds[0]}"]`).innerText()) === '12 h und mehr');
  await page.fill('#person-search', areaName(area2));
  await page.check('#people-select-all');
  await page.click('#people-usual-clear');
  await page.waitForFunction((id) => document.querySelector(`td[data-usual="${id}"]`)?.textContent === '', chosenIds[0]);
  stored = await getDataset(page);
  check('back to the history', stored.people.every((p) => !p.usualLengths), JSON.stringify(stored.people.map((p) => p.usualLengths ?? null)));

  // Open the page of the person from the list.
  await page.fill('#person-search', person.shortName);
  await page.getByRole('link', { name: personName(person), exact: true }).click();
  await page.locator('#person-form').waitFor();
  check('the link opens the page of the person', page.url().endsWith(`#/person/${encodeURIComponent(person.id)}`)
    && (await page.locator('#main h1').innerText()) === personName(person), page.url());
  check('figures and explanation stay on the page', await page.locator('#h-hours').count() === 1 && await page.locator('#h-why').count() === 1);

  // Edit through the one form: weekly hours, mix, "nie" for area1, exceptions for a shift of area2 on two weekdays.
  const form = page.locator('#person-form');
  await page.fill('#f-weeklyHours', '30.5');
  await form.locator('input[data-mix-cat="DAY"]').fill('80');
  await form.locator('input[data-mix-cat="NIGHT"]').fill('20');
  const state1 = form.locator(`#f-area-${area1}`);
  const state2 = form.locator(`#f-area-${area2}`);
  check('each area has a state, labelled with its name', (await form.locator(`label[for="f-area-${area1}"]`).innerText()) === `${areaName(area1)} (${area1})`
    && await state1.inputValue() === 'PLAN', await state1.inputValue());
  check('the states in plain words', (await state1.locator('option').allInnerTexts()).join('|') === 'nicht dabei|planbar|nur von Hand|nie');
  await state1.selectOption('NEVER');
  const shift2 = shiftsOf(area2)[0];
  for (const day of ['1', '2']) {
    await form.locator('#f-target').selectOption(`shift:${shift2.id}`);
    await form.locator('#f-weekday').selectOption(day);
    await form.locator('#f-kind').selectOption('ON_REQUEST');
    await form.getByRole('button', { name: 'Einschränkung hinzufügen' }).click();
  }
  const lines2 = await form.locator(`[data-area="${area2}"] ul.area-exceptions li`).allInnerTexts();
  check('the exceptions of an area below it, one line per shift with the weekdays folded in',
    lines2.length === 1 && lines2[0].startsWith(`${shift2.code} ${shift2.name}: nur von Hand (Mo, Di)`), lines2.join(' / '));
  const requests = [];
  const listen = (r) => { if (r.method() !== 'GET' && r.url().includes('/api/dataset/')) requests.push(r); };
  page.on('request', listen);
  await form.getByRole('button', { name: 'Speichern' }).click();
  await page.waitForFunction(() => document.querySelector('#toast')?.textContent === 'Gespeichert');
  await page.locator('#person-form').waitFor();
  page.off('request', listen);
  const paths = requests.map((r) => `${r.method()} ${new URL(r.url()).pathname}`);
  const personPath = `/api/dataset/people/${encodeURIComponent(person.id)}`;
  check('one form saves the person, then the exceptions', paths.join(',') === `PUT ${personPath},PUT ${personPath}/restrictions`, paths.join(','));
  const sent = requests[0]?.postDataJSON();
  check('master data, mix and the states sent', sent?.weeklyHours === 30.5 && JSON.stringify(sent?.shiftMix?.categories) === '{"DAY":0.8,"NIGHT":0.2}'
    && JSON.stringify(sent?.areaStates) === JSON.stringify({ [area1]: 'NEVER' }), JSON.stringify([sent?.weeklyHours, sent?.shiftMix, sent?.areaStates]));
  check('only the exceptions sent as restrictions', (requests[1]?.postDataJSON() ?? []).length === 2);
  let saved = await getDataset(page);
  const mine = (d) => d.people.find((p) => p.id === person.id);
  check('saved on the server: the state, the exceptions apart', mine(saved).weeklyHours === 30.5 && mine(saved).areaStates?.[area1] === 'NEVER'
    && saved.restrictions.filter((r) => r.personId === person.id).length === 2, JSON.stringify([mine(saved).areaStates, saved.restrictions.filter((r) => r.personId === person.id)]));
  check('form shows the saved state', await form.locator(`#f-area-${area1}`).inputValue() === 'NEVER' && await page.inputValue('#f-weeklyHours') === '30.5');

  // Every shift of area2 "nur von Hand" on every day, entered as exceptions: read back as the state of the area.
  for (const s of shiftsOf(area2)) {
    await form.locator('#f-target').selectOption(`shift:${s.id}`);
    await form.locator('#f-weekday').selectOption('0');
    await form.locator('#f-kind').selectOption('ON_REQUEST');
    await form.getByRole('button', { name: 'Einschränkung hinzufügen' }).click();
  }
  await page.evaluate(() => { const x = document.querySelector('#toast'); if (x) x.textContent = ''; }); // the toast of the save before
  await form.getByRole('button', { name: 'Speichern' }).click();
  await page.waitForFunction(() => document.querySelector('#toast')?.textContent === 'Gespeichert');
  // the page draws itself anew after the save
  await page.waitForFunction((id) => document.querySelector(`#f-area-${id}`)?.value === 'ON_REQUEST', area2, { timeout: 5000 }).catch(() => {});
  check('a whole area entered shift by shift reads as its state', await page.locator(`#f-area-${area2}`).inputValue() === 'ON_REQUEST',
    await page.locator(`#f-area-${area2}`).inputValue());
  // planbar again for both: the states and their rows go, the weekday exceptions stay
  await page.waitForTimeout(300);
  await page.locator(`#f-area-${area1}`).selectOption('PLAN');
  await page.locator(`#f-area-${area2}`).selectOption('PLAN');
  await page.evaluate(() => { const x = document.querySelector('#toast'); if (x) x.textContent = ''; }); // the toast of the save before
  await page.locator('#person-form').getByRole('button', { name: 'Speichern' }).click();
  await page.waitForFunction(() => document.querySelector('#toast')?.textContent === 'Gespeichert');
  await page.waitForTimeout(300);
  saved = await getDataset(page);
  check('planbar again: no state, the weekday exceptions stay', !Object.keys(mine(saved).areaStates ?? {}).length
    && saved.restrictions.filter((r) => r.personId === person.id).length === 2, JSON.stringify(saved.restrictions.filter((r) => r.personId === person.id)));

  // "Aus dem Quellsystem nicht mehr übernehmen": saved at once; the list greys the person out, the corrections file
  // excludes them; switched off, the file no longer does.
  const other = dataset.people.find((p) => p.id !== person.id);
  const otherPage = `${base}/#/person/${encodeURIComponent(other.id)}`;
  const corrections = () => page.evaluate(async () => (await fetch('/api/data/corrections')).json());
  const toastShown = (text) => page.waitForFunction((x) => document.querySelector('#toast:not([hidden])')?.textContent === x, text);
  await page.goto(otherPage);
  await page.locator('#f-excluded').waitFor();
  check('switch off for a person taken over', !(await page.isChecked('#f-excluded'))
    && (await page.locator('label', { has: page.locator('#f-excluded') }).innerText()).includes('Aus dem Quellsystem nicht mehr übernehmen'));
  const switched = [];
  const onSwitch = (r) => { if (r.method() === 'PUT' && r.url().endsWith('/excluded')) switched.push(r.postData()); };
  page.on('request', onSwitch);
  await page.locator('#f-excluded').click();
  await toastShown('Wird nicht mehr übernommen');
  await page.locator('#f-excluded').waitFor();
  let excluded = (await getDataset(page)).people.find((p) => p.id === other.id);
  check('switch on: saved at once, from the first day of a month', switched.join() === 'true' && /^\d{4}-\d{2}-01$/.test(excluded.excludedFrom ?? ''),
    `${switched.join()} ${excluded.excludedFrom}`);
  check('switch shows on, the page says so', await page.isChecked('#f-excluded')
    && await page.getByText('Wird nicht mehr aus dem Quellsystem übernommen').isVisible());
  check('corrections file excludes the person', JSON.stringify((await corrections()).file.people[other.id]) === '{"exclude":true}');
  await page.goto(`${base}/#/person`);
  await page.locator('#person-search').waitFor();
  const greyed = page.locator('[data-table="people"] tbody tr[data-excluded="true"]');
  check('list greys the person out with a note', await greyed.count() === 1 && (await greyed.getAttribute('class')).includes('muted')
    && (await greyed.innerText()).includes(`${personName(other)} nicht mehr übernommen`), await greyed.count());
  check('list counts the person apart', await page.getByText(`${dataset.people.length} Personen, davon 1 nicht mehr aus dem Quellsystem übernommen`).isVisible());
  await page.goto(otherPage);
  await page.locator('#f-excluded').waitFor();
  await page.locator('#f-excluded').click();
  await toastShown('Wird wieder übernommen');
  excluded = (await getDataset(page)).people.find((p) => p.id === other.id);
  check('switch off: taken back', switched.join() === 'true,false' && !('excludedFrom' in excluded) && !(await page.isChecked('#f-excluded')));
  check('corrections file no longer excludes the person', !((await corrections()).file.people[other.id]));
  // an exclusion the source applied (the import leaves the person out and lists it): shown on, taken back the same way
  const third = dataset.people.find((p) => p.id !== person.id && p.id !== other.id);
  await page.evaluate(async (id) => {
    const d = await (await fetch('/api/dataset')).json();
    const upload = { ...d, people: d.people.filter((p) => p.id !== id), restrictions: d.restrictions.filter((r) => r.personId !== id),
      appliedCorrections: { format: 'dispofold/corrections', version: 2, people: { [id]: { exclude: true } }, demand: {} } };
    await fetch('/api/import/dataset?replace=true', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(upload) });
  }, third.id);
  await page.goto(`${base}/#/person/${encodeURIComponent(third.id)}`);
  await page.locator('#f-excluded').waitFor();
  check('an applied exclusion shows as on', await page.isChecked('#f-excluded'));
  await page.locator('#toast').waitFor({ state: 'hidden' }); // the same message of the person before
  await page.locator('#f-excluded').click();
  await toastShown('Wird wieder übernommen');
  const after = await corrections();
  check('an applied exclusion is taken back', !after.file.people[third.id] && after.withdrawn === 1, JSON.stringify([after.file.people[third.id], after.withdrawn]));
  page.off('request', onSwitch);

  // The usual shifts of a person with duties per month (as an import writes them): the four months before the month
  // count, a 12-hour shift eight months before does not.
  const [usual, old] = shiftsOf(area1).map((s) => s.id);
  const monthly = { shifts: { [usual]: 30, [old]: 12 }, hours: { 8: 30, 12: 12 }, months: {
    '2026-05': { shifts: { [old]: 12 }, hours: { 12: 12 } }, '2026-12': { shifts: { [usual]: 30 }, hours: { 8: 30 } } } };
  await page.evaluate(async ([id, history]) => {
    const d = await (await fetch('/api/dataset')).json();
    const upload = { ...d, people: d.people.map((p) => (p.id === id ? { ...p, dutyHistory: history } : p)) };
    await fetch('/api/import/dataset?replace=true', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(upload) });
  }, [person.id, monthly]);
  await page.goto(`${base}/#/person/${encodeURIComponent(person.id)}`);
  await page.locator('#person-habit-months').waitFor();
  const habitMonths = await page.locator('#person-habit-months').innerText();
  check('the person page names the months of the habits', habitMonths === 'Gezählt sind die letzten 4 Monate vor Jänner 2027: September 2026 bis Dezember 2026.', habitMonths);
  const habitRows = await page.locator('#person-habit tbody tr').allInnerTexts();
  const code = (id) => dataset.shifts.find((s) => s.id === id).code;
  check('only the shifts of those months count', habitRows.length === 1 && habitRows[0].startsWith(code(usual)) && !habitRows.some((r) => r.startsWith(code(old))),
    JSON.stringify(habitRows));

  // Create a person with the one form, then remove it.
  await page.goto(`${base}/#/person`);
  await page.getByRole('link', { name: 'Person anlegen' }).click();
  await page.locator('#person-form').waitFor();
  check('new person page', page.url().endsWith('#/person/neu') && await page.getByRole('button', { name: 'Person entfernen' }).count() === 0);
  await page.fill('#f-firstName', 'Testa');
  await page.fill('#f-lastName', 'Neuperson');
  await page.fill('#f-weeklyHours', '20');
  await page.locator(`#f-area-${area1}`).selectOption('ON_REQUEST');
  await page.locator('#person-form').getByRole('button', { name: 'Speichern' }).click();
  await page.waitForFunction(() => document.querySelector('#main h1')?.textContent === 'Neuperson Testa');
  const created = await getDataset(page);
  const newPerson = created.people.find((p) => p.lastName === 'Neuperson');
  check('new person saved with the state of its area', newPerson && page.url().endsWith(`#/person/${newPerson.id}`)
    && newPerson.areaStates?.[area1] === 'ON_REQUEST' && JSON.stringify(newPerson.areaIds) === JSON.stringify([area1]), page.url());
  await page.getByRole('button', { name: 'Person entfernen' }).click();
  await page.waitForURL((u) => u.hash === '#/person');
  check('person removed', !(await getDataset(page)).people.some((p) => p.lastName === 'Neuperson'));

  // Viewers: the list and the figures, no form, no personal data from the server.
  const viewer = await login('ansicht');
  await viewer.goto(`${base}/#/person`);
  await viewer.locator('#person-search').waitFor();
  check('viewer: list without Person anlegen', await viewer.getByRole('link', { name: 'Person anlegen' }).count() === 0
    && await viewer.locator('[data-table="people"] tbody tr').count() === dataset.people.length);
  await viewer.goto(`${base}/#/person/${encodeURIComponent(person.id)}`);
  await viewer.locator('#h-hours').waitFor();
  check('viewer: no edit form', await viewer.locator('#person-form').count() === 0 && await viewer.getByRole('button', { name: 'Bearbeiten' }).count() === 0
    && await viewer.getByRole('button', { name: 'Person entfernen' }).count() === 0);
  check('viewer: no hours account tile', !(await viewer.locator('#main').innerText()).includes('Stundenkonto'));
  check('viewer: no switch for the source', await viewer.locator('#f-excluded').count() === 0 && await viewer.locator('#h-source').count() === 0);
  const seen = await getDataset(viewer);
  check('viewer: no restrictions, family rules, balances, mix, external id, area sources, area states or duty history', seen.restrictions.length === 0
    && seen.people.every((p) => !p.familyRules.length && p.hoursAccount == null && p.compRestBalance == null && p.shiftMix == null && p.externalId == null
      && p.areaSources == null && p.areaStates == null && p.dutyHistory == null));
  // next to each ticked area: where it comes from and whether it is on request; an import gives two people areaSources
  // (only an import writes them): the second area of the first a reserve all on request, that of the second set by hand
  // and partly on request
  const current = await getDataset(page);
  const [one, two] = current.people.filter((p) => p.excludedFrom == null).slice(0, 2);
  const [a1, a2] = current.areas.map((a) => a.id);
  const shiftsIn = (a) => current.shifts.filter((sh) => sh.areaId === a).map((sh) => sh.id);
  const people = current.people.map((p) => (p.id === one.id ? { ...p, areaIds: [a1, a2], areaSources: { [a1]: 'Gruppe Team Annahme; Historie: 14 Dienste', [a2]: 'Gruppe Alle' } }
    : p.id === two.id ? { ...p, areaIds: [a1, a2], areaSources: { [a1]: 'Historie: 22 Dienste' } } : p));
  const withRequest = [...current.restrictions.filter((r) => r.personId !== one.id && r.personId !== two.id),
    ...shiftsIn(a2).map((shiftId) => ({ personId: one.id, shiftId, weekday: 0, kind: 'ON_REQUEST' })),
    { personId: two.id, shiftId: shiftsIn(a2)[0], weekday: 0, kind: 'ON_REQUEST' },
    // a category exception (every shift of one kind on Wednesdays): it marks the areas with a shift of that kind
    { personId: one.id, category: current.shifts.find((sh) => sh.areaId === a1).category, weekday: 3, kind: 'NEVER' }];
  const imported = await page.evaluate(async (body) => (await fetch('/api/import/dataset?replace=true', { method: 'POST', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body) })).status, { ...current, version: 2, people, restrictions: withRequest });
  check('a dataset with area sources is imported', imported === 200, String(imported));
  const areaInfo = async (id) => {
    await page.goto(`${base}/#/person/${encodeURIComponent(id)}`);
    await page.locator('#person-form').waitFor();
    return page.$$eval('#person-areas [data-area]', (rows) => Object.fromEntries(rows.map((r) => [r.dataset.area,
      [r.querySelector('select').value, r.querySelector('[data-area-source]').textContent, [...r.querySelectorAll('li')].map((li) => li.firstChild.textContent.trim())]])));
  };
  const reserve = await areaInfo(one.id);
  check('an area from a group and the history; a reserve area as its state', JSON.stringify(reserve[a1]) === JSON.stringify(['PLAN', 'Herkunft: Gruppe Team Annahme; Historie: 14 Dienste', []])
    && JSON.stringify(reserve[a2]) === JSON.stringify(['ON_REQUEST', 'Herkunft: Gruppe Alle', []]), JSON.stringify(reserve));
  if (process.env.SHOTS) {
    await page.locator('#person-areas').screenshot({ path: join(process.env.SHOTS, 'person-bereiche.png') });
    await page.emulateMedia({ colorScheme: 'dark' });
    await page.locator('#person-areas').screenshot({ path: join(process.env.SHOTS, 'person-bereiche-dunkel.png') });
    await page.emulateMedia({ colorScheme: 'light' });
  }
  const byHand = await areaInfo(two.id);
  const firstShift = current.shifts.find((sh) => sh.id === shiftsIn(a2)[0]);
  check('an area set by hand, planbar, with one shift as an exception', byHand[a1][1] === 'Herkunft: Historie: 22 Dienste' && byHand[a2][0] === 'PLAN'
    && byHand[a2][1] === 'Herkunft: von Hand' && byHand[a2][2].join() === `${firstShift.code} ${firstShift.name}: nur von Hand`, JSON.stringify(byHand));

  // ---- the matrix of all people and areas ----
  await page.goto(`${base}/#/bereiche`);
  await page.locator('table.area-matrix').waitFor();
  const cells = await page.locator('table.area-matrix button[data-person]').count();
  check('one cell per person and area', cells === current.people.length * current.areas.length, String(cells));
  const cellOf = (pid, aid) => page.locator(`table.area-matrix button[data-person="${pid}"][data-area="${aid}"]`);
  check('a cell shows its state as a sign and a word', (await cellOf(one.id, a2).innerText()).includes('nur von Hand')
    && (await cellOf(one.id, a1).innerText()).includes('planbar'), await cellOf(one.id, a2).innerText());
  check('a mark for exceptions', await cellOf(two.id, a2).locator('sup').count() === 1);
  check('… also for an exception of a category the area has a shift of', await cellOf(one.id, a1).locator('sup').count() === 1);
  await cellOf(two.id, a2).focus();
  check('the source and the exceptions of the focused cell below the table', (await page.textContent('#area-matrix-status')).includes('Herkunft: von Hand')
    && (await page.textContent('#area-matrix-status')).includes('Einschränkungen:'), await page.textContent('#area-matrix-status'));
  await cellOf(one.id, a1).click();
  check('a click cycles planbar → nur von Hand', (await cellOf(one.id, a1).innerText()).includes('nur von Hand') && await page.isVisible('#area-matrix-dirty'));
  await page.keyboard.press('Space');
  check('the space key cycles on → nie', (await cellOf(one.id, a1).innerText()).includes('nie'));
  await page.keyboard.press('ArrowRight');
  check('the arrow keys move between cells', (await page.evaluate(() => document.activeElement?.dataset.area)) === a2);
  // several at once: the column a1 for the people found by name
  await page.fill('#area-matrix-name', two.lastName);
  check('the name filter', (await page.textContent('#area-matrix-count')).startsWith('1 von'), await page.textContent('#area-matrix-count'));
  await page.fill('#area-matrix-name', '');
  await page.locator(`th[data-col-area="${a1}"] input`).check();
  await page.locator(`tr[data-person-row="${one.id}"] th input`).check();
  await page.locator(`tr[data-person-row="${two.id}"] th input`).check();
  await page.selectOption('#area-matrix-bulk-state', 'ON_REQUEST');
  check('the bulk button says how many cells', (await page.textContent('#area-matrix-bulk')) === '2 Zellen setzen', await page.textContent('#area-matrix-bulk'));
  await page.click('#area-matrix-bulk');
  if (process.env.SHOTS) {
    await page.locator('#main').screenshot({ path: join(process.env.SHOTS, 'bereiche-matrix.png') });
    await page.emulateMedia({ colorScheme: 'dark' });
    await page.locator('#main').screenshot({ path: join(process.env.SHOTS, 'bereiche-matrix-dunkel.png') });
    await page.emulateMedia({ colorScheme: 'light' });
  }
  await page.click('#area-matrix-save');
  await page.waitForFunction(() => document.querySelector('#toast')?.textContent.includes('gespeichert'));
  const afterMatrix = await getDataset(page);
  const stateIn = (d, pid, aid) => d.people.find((p) => p.id === pid).areaStates?.[aid];
  check('the matrix saves like the person page', stateIn(afterMatrix, one.id, a1) === 'ON_REQUEST' && stateIn(afterMatrix, two.id, a1) === 'ON_REQUEST'
    && stateIn(afterMatrix, one.id, a2) === 'ON_REQUEST', JSON.stringify(afterMatrix.people.filter((p) => [one.id, two.id].includes(p.id)).map((p) => p.areaStates)));
  // with the area filter: the bulk change and the arrow keys stay inside the shown column
  await page.locator('table.area-matrix').waitFor();
  await page.selectOption('#area-matrix-area', a2);
  await cellOf(one.id, a2).focus();
  await page.keyboard.press('ArrowRight');
  check('the arrow keys do not leave the shown column', (await page.evaluate(() => document.activeElement?.dataset.area)) === a2);
  const beforeA1 = await cellOf(two.id, a1).innerText();
  await page.check('#area-matrix-all-rows');
  await page.selectOption('#area-matrix-bulk-state', 'NEVER');
  await page.click('#area-matrix-bulk');
  check('the bulk change only sets the shown column', (await cellOf(two.id, a2).innerText()).includes('nie')
    && (await cellOf(two.id, a1).innerText()) === beforeA1, await cellOf(two.id, a1).innerText());
  await page.goto(`${base}/#/person`); // leaving asks about the unsaved changes; the dialog is accepted
  const matrixViewer = await login('ansicht');
  await matrixViewer.goto(`${base}/#/bereiche`);
  await matrixViewer.locator('table.area-matrix').waitFor();
  check('viewers see the matrix read only', await matrixViewer.locator('table.area-matrix button').count() === 0
    && await matrixViewer.locator('#area-matrix-save').count() === 0 && (await matrixViewer.locator('table.area-matrix td').first().innerText()).trim().length > 0);
  // only whether a person is in an area: "nur von Hand" and "nie" are restrictions
  const viewerCells = await matrixViewer.$$eval('table.area-matrix td', (tds) => tds.map((td) => td.innerText.replace(/^\S+\s*/, '').trim()));
  check('viewers see in the matrix only dabei or nicht dabei', viewerCells.length > 0 && viewerCells.some((c) => c === 'dabei')
    && viewerCells.every((c) => c === 'dabei' || c === 'nicht dabei'), [...new Set(viewerCells)].join('|'));

  // ---- sticky header row and name column: scrolled to the far end, both stay at the edge of the table and on top ----
  const stuck = (pg) => pg.evaluate(() => {
    const wrap = document.querySelector('.area-matrix-wrap');
    wrap.scrollIntoView({ block: 'nearest' }); // the whole frame in the window, for elementFromPoint
    wrap.scrollTop = wrap.scrollHeight;
    wrap.scrollLeft = wrap.scrollWidth;
    const w = wrap.getBoundingClientRect();
    const shown = (el) => !el.hidden && !el.closest('[hidden]');
    const headCell = [...document.querySelectorAll('table.area-matrix thead th')].filter(shown).at(-1);
    const nameCell = [...document.querySelectorAll('table.area-matrix tbody th')].filter(shown).at(-1);
    const corner = document.querySelector('table.area-matrix thead th');
    const on = (el) => { const r = el.getBoundingClientRect(); return document.elementFromPoint(r.left + 3, r.top + r.height / 2)?.closest('th') === el; };
    return { down: wrap.scrollTop, across: wrap.scrollLeft, head: headCell.getBoundingClientRect().top - w.top, name: nameCell.getBoundingClientRect().left - w.left,
      visible: on(headCell) && on(nameCell) && on(corner), backgrounds: [headCell, nameCell, corner].map((el) => getComputedStyle(el).backgroundColor) };
  });
  const atEdge = (x) => x >= 0 && x <= 2;
  const opaque = (s) => s.backgrounds.every((b) => b !== 'rgba(0, 0, 0, 0)' && b !== 'transparent');
  await page.goto(`${base}/#/bereiche`);
  await page.locator('table.area-matrix').waitFor();
  let pinned = await stuck(page);
  check('scrolled down, the header row stays at the top and on top of the rows', pinned.down > 0 && atEdge(pinned.head) && pinned.visible && opaque(pinned),
    JSON.stringify(pinned));
  // the focused cell is never hidden under the sticky header row or name column
  const inSight = (pg) => pg.evaluate(() => {
    const r = document.activeElement.getBoundingClientRect();
    return document.elementFromPoint(r.left + r.width / 2, r.top + r.height / 2)?.closest('button') === document.activeElement;
  });
  await page.locator('table.area-matrix tbody tr:last-child button').first().focus();
  for (let k = 0; k < 25; k += 1) await page.keyboard.press('ArrowUp');
  check('arrow up: the focused cell comes out from under the header row', await inSight(page));
  // a cell changed in a shown row keeps its row shown and in the bulk change, even if it no longer fits the filter
  await page.selectOption('#area-matrix-area', a1);
  const firstRow = page.locator('tr[data-person-row]:not([hidden])').first();
  const firstId = await firstRow.getAttribute('data-person-row');
  const firstText = await cellOf(firstId, a1).innerText();
  for (let k = 0; k < 4 && !(await cellOf(firstId, a1).innerText()).includes('nicht dabei'); k += 1) await cellOf(firstId, a1).click();
  await firstRow.locator('th input').check();
  check('a cell set to nicht dabei under the area filter: the row stays and counts in the bulk change', await firstRow.isVisible()
    && (await page.textContent('#area-matrix-bulk')) === '1 Zelle setzen', await page.textContent('#area-matrix-bulk'));
  // back as it was: round the cycle, untick, no filter
  for (let k = 0; k < 4 && (await cellOf(firstId, a1).innerText()) !== firstText; k += 1) await cellOf(firstId, a1).click();
  await firstRow.locator('th input').uncheck();
  await page.selectOption('#area-matrix-area', '');
  check('round the cycle, nothing is changed', !(await page.isVisible('#area-matrix-dirty')));

  // ---- swapped: areas as rows, people as columns; the same editing, the view remembered ----
  await page.selectOption('#area-matrix-view', 'areas');
  await page.locator('tr[data-area-row]').first().waitFor();
  check('after a change of the view the focus stays on the switch', await page.evaluate(() => document.activeElement?.id) === 'area-matrix-view');
  await page.reload();
  await page.locator('table.area-matrix').waitFor();
  check('the swapped view is remembered: one row per area, one column per person', await page.locator('tr[data-area-row]').count() === current.areas.length
    && await page.locator('th[data-col-person]').count() === current.people.length && await page.inputValue('#area-matrix-view') === 'areas');
  pinned = await stuck(page);
  check('swapped, scrolled sideways, the area column stays at the left', pinned.across > 0 && atEdge(pinned.name) && pinned.visible && opaque(pinned), JSON.stringify(pinned));
  await page.evaluate(() => { const w = document.querySelector('.area-matrix-wrap'); w.scrollLeft = 0; w.scrollTop = 0; });
  await cellOf(one.id, a2).click();
  check('swapped: a click cycles nur von Hand → nie', (await cellOf(one.id, a2).innerText()).includes('nie') && await page.isVisible('#area-matrix-dirty'),
    await cellOf(one.id, a2).innerText());
  await page.keyboard.press('Space');
  check('swapped: the space key cycles on → nicht dabei', (await cellOf(one.id, a2).innerText()).includes('nicht dabei'));
  const focused = () => page.evaluate(() => [document.activeElement?.dataset.person, document.activeElement?.dataset.area]);
  await page.keyboard.press('ArrowUp');
  const up = await focused();
  await page.keyboard.press('ArrowRight');
  const right = await focused();
  check('swapped: up goes to the area above, right to the next person', up[0] === one.id && up[1] === a1 && right[0] !== one.id && right[1] === a1,
    JSON.stringify([up, right]));
  await page.fill('#area-matrix-name', two.lastName);
  check('swapped: the name filter narrows the columns', await page.locator('th[data-col-person]:not([hidden])').count() === 1
    && await page.locator(`th[data-col-person="${two.id}"]:not([hidden])`).count() === 1);
  await page.locator(`tr[data-area-row="${a1}"] th input`).check();
  await page.selectOption('#area-matrix-bulk-state', 'NEVER');
  check('swapped: a ticked area row sets its shown people', (await page.textContent('#area-matrix-bulk')) === '1 Zelle setzen', await page.textContent('#area-matrix-bulk'));
  await page.click('#area-matrix-bulk');
  await page.fill('#area-matrix-name', '');
  // a change of the view keeps the unsaved changes
  await page.selectOption('#area-matrix-view', 'people');
  await page.locator('tr[data-person-row]').first().waitFor();
  check('a change of the view keeps the unsaved changes', (await cellOf(one.id, a2).innerText()).includes('nicht dabei')
    && (await cellOf(two.id, a1).innerText()).includes('nie') && (await page.textContent('#area-matrix-dirty')) === '2 Personen geändert, nicht gespeichert',
    await page.textContent('#area-matrix-dirty'));
  await page.selectOption('#area-matrix-view', 'areas');
  await page.locator('tr[data-area-row]').first().waitFor();
  await page.evaluate(() => { const x = document.querySelector('#toast'); if (x) x.textContent = ''; });
  await page.click('#area-matrix-save');
  await page.waitForFunction(() => document.querySelector('#toast')?.textContent.includes('gespeichert'));
  const afterSwap = await getDataset(page);
  const inSwap = (pid) => afterSwap.people.find((p) => p.id === pid);
  check('swapped: saved like the matrix', !inSwap(one.id).areaIds.includes(a2) && stateIn(afterSwap, two.id, a1) === 'NEVER',
    JSON.stringify([inSwap(one.id).areaIds, inSwap(two.id).areaStates]));
  await page.locator('tr[data-area-row]').first().waitFor();
  check('after saving, the swapped view stays', await page.locator('tr[data-area-row]').count() === current.areas.length);
  // with the state filter: a person whose only planbar cell is clicked keeps its column, the arrow key goes to the next one
  await page.selectOption('#area-matrix-state', 'PLAN');
  const [lone, next] = await page.evaluate(() => {
    const cols = [...document.querySelectorAll('th[data-col-person]:not([hidden])')].map((th) => th.dataset.colPerson);
    const only = cols.slice(0, -1).find((id) => document.querySelectorAll(`button.state-PLAN[data-person="${id}"]`).length === 1);
    return [only, cols[cols.indexOf(only) + 1]];
  });
  const loneCell = page.locator(`button.state-PLAN[data-person="${lone}"]`);
  const loneArea = await loneCell.getAttribute('data-area');
  await loneCell.click();
  await page.keyboard.press('ArrowRight');
  check('swapped, state filter: after a click the arrow key goes to the next shown person', (await focused())[0] === next, JSON.stringify([lone, next, await focused()]));
  for (let k = 0; k < 3; k += 1) await cellOf(lone, loneArea).click(); // round the cycle, back to planbar
  await page.selectOption('#area-matrix-state', '');
  check('swapped: round the cycle, nothing is changed', !(await page.isVisible('#area-matrix-dirty')));

  // ---- one area: its people in four groups with their counts; a click cycles the state as in the matrix ----
  await page.selectOption('#area-matrix-view', 'area');
  await page.locator('#area-matrix-pick').waitFor();
  await page.selectOption('#area-matrix-pick', a1);
  const stateOf = (p, aid) => (!p.areaIds.includes(aid) ? 'OUT' : p.areaStates?.[aid] ?? 'PLAN');
  const groupsOf = () => page.$$eval('.area-group', (gs) => gs.map((g) => [g.dataset.state, g.querySelector('h2').textContent, g.querySelectorAll('[data-person]').length]));
  const expected = (d) => ['PLAN', 'ON_REQUEST', 'NEVER', 'OUT'].map((s) => [s, d.people.filter((p) => stateOf(p, a1) === s).length]);
  let groups = await groupsOf();
  const words = { PLAN: 'planbar', ON_REQUEST: 'nur von Hand', NEVER: 'nie', OUT: 'nicht dabei' };
  check('one area: four groups with the right counts', JSON.stringify(groups) === JSON.stringify(expected(afterSwap).map(([s, n]) => [s, `${words[s]}: ${n}`, n])),
    JSON.stringify(groups));
  const mover = afterSwap.people.find((p) => stateOf(p, a1) === 'PLAN');
  const member = (pid) => page.locator(`.area-group button[data-person="${pid}"]`);
  await member(mover.id).click();
  groups = await groupsOf();
  check('one area: a click moves the person to nur von Hand, the focus stays on it',
    await page.locator(`.area-group[data-state="ON_REQUEST"] button[data-person="${mover.id}"]`).count() === 1
    && (await focused())[0] === mover.id && groups[0][2] === expected(afterSwap)[0][1] - 1 && await page.isVisible('#area-matrix-dirty'), JSON.stringify(groups));
  await page.keyboard.press('Space');
  check('one area: the space key cycles on → nie', await page.locator(`.area-group[data-state="NEVER"] button[data-person="${mover.id}"]`).count() === 1
    && (await focused())[0] === mover.id);
  await page.evaluate(() => { const x = document.querySelector('#toast'); if (x) x.textContent = ''; });
  await page.click('#area-matrix-save');
  await page.waitForFunction(() => document.querySelector('#toast')?.textContent.includes('gespeichert'));
  const afterArea = await getDataset(page);
  check('one area: saved like the matrix', stateIn(afterArea, mover.id, a1) === 'NEVER', JSON.stringify(afterArea.people.find((p) => p.id === mover.id).areaStates));
  await page.locator('#area-matrix-pick').waitFor();
  check('after saving, the same area is shown with the new counts', await page.inputValue('#area-matrix-pick') === a1
    && JSON.stringify((await groupsOf()).map((g) => [g[0], g[2]])) === JSON.stringify(expected(afterArea)));

  // ---- viewers: read only in every view ----
  await matrixViewer.selectOption('#area-matrix-view', 'areas');
  await matrixViewer.locator('tr[data-area-row]').first().waitFor();
  check('viewers: the swapped view read only', await matrixViewer.locator('table.area-matrix button, table.area-matrix input').count() === 0
    && await matrixViewer.locator('#area-matrix-save').count() === 0);
  const rowTops = await matrixViewer.$$eval('tr[data-area-row]:first-child > *', (cells) => new Set(cells.map((c) => Math.round(c.getBoundingClientRect().top))).size);
  check('viewers: the cells of a row side by side', rowTops === 1, String(rowTops));
  await matrixViewer.selectOption('#area-matrix-view', 'area');
  await matrixViewer.locator('.area-group').first().waitFor();
  const viewerGroups = () => matrixViewer.$$eval('.area-group', (gs) => gs.map((g) => g.querySelector('h2').textContent).join('|'));
  const groupsBefore = await viewerGroups();
  await matrixViewer.locator('.area-group span[data-person]').first().click();
  check('viewers: one area read only, a click changes nothing', await matrixViewer.locator('.area-groups button').count() === 0
    && await matrixViewer.locator('#area-matrix-save').count() === 0 && await matrixViewer.locator('.area-group span[data-person]').count() === current.people.length
    && await viewerGroups() === groupsBefore);

  // ---- dark: the sticky cells have the dark background, the text stays readable ----
  await page.selectOption('#area-matrix-view', 'people');
  await page.locator('tr[data-person-row]').first().waitFor();
  await page.emulateMedia({ colorScheme: 'dark' });
  await page.waitForFunction(() => document.documentElement.dataset.theme === 'dark');
  const dark =await page.evaluate(() => {
    const cell = document.querySelector('table.area-matrix tbody th');
    return [document.documentElement.dataset.theme, getComputedStyle(cell).backgroundColor, getComputedStyle(cell.querySelector('a')).color];
  });
  pinned = await stuck(page);
  check('dark: the sticky cells are opaque and dark, the names light', dark[0] === 'dark' && dark[1] === 'rgb(22, 33, 41)' && dark[2] !== dark[1]
    && opaque(pinned) && pinned.visible, JSON.stringify([dark, pinned.backgrounds]));
  await page.emulateMedia({ colorScheme: 'light' });

  // ---- 390 px: no sideways scroll of the page, the matrix scrolls inside its frame with its header and names stuck ----
  const phone = await login('planung', { width: 390, height: 800 });
  const pageWidth = () => phone.evaluate(() => document.documentElement.scrollWidth);
  for (const v of ['people', 'areas', 'area']) {
    await phone.goto(`${base}/#/bereiche`);
    await phone.locator('#area-matrix-view').waitFor();
    if (await phone.inputValue('#area-matrix-view') !== v) {
      await phone.selectOption('#area-matrix-view', v);
      await phone.locator(v === 'area' ? '.area-group' : 'table.area-matrix tbody tr').first().waitFor();
    }
    check(`390 px, view ${v}: no sideways scroll of the page`, await pageWidth() <= 390, String(await pageWidth()));
    if (v === 'people') {
      pinned = await stuck(phone);
      check('390 px: the matrix scrolls inside, the header row and the name column stay', pinned.down > 0 && pinned.across > 0 && atEdge(pinned.head)
        && atEdge(pinned.name) && pinned.visible, JSON.stringify(pinned));
      await phone.locator('table.area-matrix tbody tr:last-child button').last().focus();
      for (let k = 0; k < 4; k += 1) await phone.keyboard.press('ArrowLeft');
      check('390 px, arrow left: the focused cell comes out from under the name column', await inSight(phone));
    }
  }

  // ---- Stammdaten → Bereiche → Vorrang: the order of an area's people, with the keyboard, from the history, per area ----
  await page.goto(`${base}/#/stammdaten`);
  await page.locator(`[data-priority="${a1}"]`).click();
  const orderForm = page.locator(`[data-priority-form="${a1}"]`);
  await orderForm.waitFor();
  const members = (await getDataset(page)).people.filter((p) => p.areaIds.includes(a1));
  const listed = () => orderForm.locator('tr[data-person]').evaluateAll((trs) => trs.map((tr) => [tr.dataset.person, tr.querySelector('input').value]));
  check('Vorrang: everybody of the area, nobody with a place, bevorzugt chosen', (await listed()).length === members.length && (await listed()).every(([, n]) => n === '')
    && await orderForm.locator('input[value="SOFT"]').isChecked(), String((await listed()).length));
  const [front, middle, joining] = (await listed()).map(([id]) => id);
  const control = (id, name) => orderForm.locator(`tr[data-person="${id}"] [data-control="${name}"]`);
  for (const id of [front, middle, joining]) {
    await control(id, 'up').focus();
    await page.keyboard.press('Enter');
  }
  check('Vorrang: up with the keyboard gives places, the focus stays on the person', JSON.stringify((await listed()).slice(0, 3)) === JSON.stringify([[front, '1'], [middle, '2'], [joining, '3']])
    && await control(joining, 'up').evaluate((b) => b === document.activeElement), JSON.stringify((await listed()).slice(0, 4)));
  await page.keyboard.press('Enter');
  check('Vorrang: up again joins the group before, and it is said', (await listed()).filter(([, n]) => n === '2').length === 2
    && (await orderForm.locator('[data-priority-status]').innerText()).endsWith('Platz 2'), await orderForm.locator('[data-priority-status]').innerText());
  await control(joining, 'place').fill('1');
  await control(joining, 'place').press('Tab');
  check('Vorrang: a place typed in', JSON.stringify((await listed()).filter(([, n]) => n === '1').map(([id]) => id).sort()) === JSON.stringify([front, joining].sort()));
  const warning = orderForm.locator('[data-priority-warning]');
  check('Vorrang: no warning with bevorzugt', !await warning.isVisible());
  await orderForm.locator('input[value="HARD"]').check();
  check('Vorrang: streng says what it costs, and can be saved', (await warning.innerText()).startsWith('Achtung') && await orderForm.locator('button[type=submit]').isEnabled()
    && await orderForm.locator('input[value="HARD"]').getAttribute('aria-describedby') === await warning.getAttribute('id'));
  await orderForm.locator('button[type=submit]').click();
  await orderForm.waitFor({ state: 'detached' });
  const ordered = await getDataset(page);
  const placeOf = (d, id, area) => d.people.find((p) => p.id === id).areaPriority?.[area];
  check('Vorrang: saved for this area only, streng', placeOf(ordered, front, a1) === 1 && placeOf(ordered, joining, a1) === 1 && placeOf(ordered, middle, a1) === 2
    && ordered.people.every((p) => Object.keys(p.areaPriority ?? {}).every((x) => x === a1)) && ordered.areas.find((x) => x.id === a1).priorityMode === 'HARD');
  check('Vorrang: the table says it, the focus is back on the button', (await page.locator('[data-table="areas"] tr', { has: page.locator(`[data-priority="${a1}"]`) }).innerText()).includes('3 Gruppen, streng')
    && await page.locator(`[data-priority="${a1}"]`).evaluate((b) => b === document.activeElement));
  // the proposal fills the form only
  await page.locator(`[data-priority="${a1}"]`).click();
  await orderForm.locator('[data-priority-propose]').click();
  const proposed = await listed();
  const placed = proposed.filter(([, n]) => n);
  check('Vorrang: the proposal gives places from the history, sorted, nothing stored yet', placed.length > 0 && placed[0][1] === '1'
    && placed.every(([, n], i) => i === 0 || Number(n) >= Number(placed[i - 1][1])) && placeOf(await getDataset(page), middle, a1) === 2, JSON.stringify(proposed.slice(0, 3)));
  // several places typed one after the other: the rows stay, Tab goes on to the arrows of the same person
  await orderForm.locator('[data-priority-clear]').click();
  const typed = (await listed()).slice(0, 3).map(([id]) => id);
  for (const [i, id] of typed.entries()) {
    await control(id, 'place').fill(String(3 - i));
    await control(id, 'place').press('Tab');
    check(`Vorrang: Tab after typing place ${3 - i} goes on`, await control(id, 'up').evaluate((b) => b === document.activeElement));
  }
  await orderForm.locator('button[type=submit]').click();
  await orderForm.waitFor({ state: 'detached' });
  const typedOrder = await getDataset(page);
  check('Vorrang: places typed one after the other are saved as typed', JSON.stringify(typed.map((id) => placeOf(typedOrder, id, a1))) === '[3,2,1]', JSON.stringify(typed.map((id) => placeOf(typedOrder, id, a1))));
  await page.locator(`[data-priority="${a1}"]`).click();
  await orderForm.locator('[data-priority-clear]').click();
  await orderForm.locator('button[type=submit]').click();
  await orderForm.waitFor({ state: 'detached' });
  check('Vorrang: all places cleared', (await getDataset(page)).people.every((p) => !p.areaPriority));
  // viewers have no page Stammdaten; the server does not send them the order
  await page.evaluate(async ([area, id]) => {
    await fetch(`/api/dataset/areas/${area}/priority`, { method: 'PUT', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ mode: 'HARD', groups: [[id]] }) });
  }, [a1, front]);
  const forViewer = await getDataset(matrixViewer);
  check('Vorrang: viewers do not get it', placeOf(await getDataset(page), front, a1) === 1 && !JSON.stringify(forViewer).includes('riority'));
  await phone.goto(`${base}/#/stammdaten`);
  await phone.locator(`[data-priority="${a1}"]`).click();
  await phone.locator('[data-priority-list]').waitFor();
  check('390 px, Vorrang: no sideways scroll of the page', await pageWidth() <= 390, String(await pageWidth()));

  // ---- typed and not saved: the form of a person and the forms of Stammdaten ask before the page is left or closed ----
  const typing = await login('planung');
  typing.removeAllListeners('dialog');
  let yes = false;
  let asked = [];
  const answer = (d) => { asked.push(d.message()); return yes ? d.accept() : d.dismiss(); };
  typing.on('dialog', answer);
  const UNSAVED = 'Es gibt ungespeicherte Änderungen. Trotzdem verlassen?';
  /** Clicks the menu entry (or runs go) and answers; the questions asked and the address after it. */
  const leave = async (ok, go = () => typing.click('#nav a[data-group="output"]')) => {
    yes = ok;
    asked = [];
    await go();
    await typing.waitForTimeout(400);
    return { asked: asked.join('|'), hash: new URL(typing.url()).hash };
  };
  /** What the shell of the program window asks before it closes (docs/desktop.md); Abbrechen. */
  const closing = async () => {
    yes = false;
    asked = [];
    return [await typing.evaluate(async () => window.__dispofoldClose()), asked.join('|')].join(' ');
  };
  const stays = (r, hash) => r.asked === UNSAVED && r.hash === hash;
  const leaves = (r) => r.asked === '' && r.hash === '#/ausgeben';
  const openPerson = async (id) => {
    await typing.evaluate((hash) => { location.hash = hash; }, `#/person/${encodeURIComponent(id)}`);
    await typing.locator('#person-form').waitFor();
  };
  /** Runs go and leaves the question it causes open (returned, to be answered later); further ones are answered as before. */
  const hold = async (go) => {
    typing.removeAllListeners('dialog');
    const held = new Promise((resolve) => { typing.once('dialog', resolve); });
    await go();
    const question = await held;
    typing.on('dialog', answer);
    return question;
  };
  const openQuestions = () => typing.locator('dialog.question[open]').count();
  const toOutput = () => typing.evaluate(() => { location.hash = '#/ausgeben'; }); // an open question covers the menu
  /** OK to the open question in the moment the address changes: the page change is heard before the question has closed. */
  const okWhileLeaving = async () => {
    yes = true;
    asked = [];
    await typing.evaluate(() => {
      document.querySelector('dialog.question .btn-primary').click();
      history.pushState(null, '', '#/regeln');
      window.dispatchEvent(new HashChangeEvent('hashchange'));
    });
    await typing.waitForTimeout(500);
    return { asked: asked.join('|'), hash: new URL(typing.url()).hash };
  };
  /** Holds back the next answer to the requests; ready: once the request is there, returns what answers it. */
  const holdAnswer = async (requests, answerWith = (r) => r.continue()) => {
    let release;
    await typing.route(requests, (r) => { release = () => answerWith(r); }, { times: 1 });
    return { ready: async () => {
      for (const end = Date.now() + 10000; !release && Date.now() < end;) await typing.waitForTimeout(50);
      return release;
    } };
  };
  const refused = (code, params = {}) => (r) => r.fulfill({ status: 409, contentType: 'application/json', body: JSON.stringify({ code, params, error: code }) });
  const personButton = (name) => typing.locator('#person-form').getByRole('button', { name, exact: true });
  const own = `#/person/${encodeURIComponent(two.id)}`;
  await openPerson(two.id);
  check('person: a form just opened does not ask', await closing() === 'true ' && leaves(await leave(false)));
  await openPerson(two.id);
  const short = await typing.inputValue('#f-shortName');
  await typing.fill('#f-shortName', 'TIPP');
  let left = await leave(false, () => typing.goBack());
  check('person: typed, then Back: asked', stays(left, own) && await typing.inputValue('#f-shortName') === 'TIPP', JSON.stringify(left));
  left = await leave(false);
  check('person: typed, then another page: asked, Abbrechen stays with the input', stays(left, own) && await typing.inputValue('#f-shortName') === 'TIPP', JSON.stringify(left));
  check('person: typed, then the window closed: asked, Abbrechen keeps it', await closing() === `false ${UNSAVED}`);
  left = await leave(false, () => typing.click('#month-next'));
  check('person: typed, then another month: asked, the month stays', stays(left, own) && await typing.inputValue('#month') === month, JSON.stringify(left));
  await typing.fill('#f-shortName', short);
  check('person: typed back to the saved value: not asked', await closing() === 'true ');
  await typing.fill('#f-shortName', 'TIPP');
  await personButton('Abbrechen').click();
  check('person: Abbrechen in the form clears it', await typing.inputValue('#f-shortName') === short && await closing() === 'true ');
  await typing.fill('#f-shortName', 'TIPP');
  yes = false;
  asked = [];
  await typing.locator('#f-excluded').click();
  await typing.waitForFunction(() => !document.querySelector('#f-excluded').checked);
  check('person: typed, then the exclusion switch: asked first, the input stays', asked.join('|') === UNSAVED
    && await typing.inputValue('#f-shortName') === 'TIPP' && !(await typing.isChecked('#f-excluded')), asked.join('|'));
  await personButton('Abbrechen').click();
  await typing.locator('#person-areas li button').first().click();
  check('person: an exception removed asks', await closing() === `false ${UNSAVED}`);
  await personButton('Abbrechen').click();
  await personButton('Familienregel hinzufügen').click();
  check('person: a family rule added asks', await closing() === `false ${UNSAVED}`);
  await personButton('Abbrechen').click();
  await typing.fill('#f-shortName', 'TIPP');
  left = await leave(true);
  check('person: OK leaves, nothing saved', left.asked === UNSAVED && left.hash === '#/ausgeben'
    && (await getDataset(typing)).people.find((p) => p.id === two.id).shortName === two.shortName, JSON.stringify(left));
  await openPerson(two.id);
  await typing.fill('#f-shortName', 'NEU1');
  await personButton('Speichern').click();
  await typing.waitForFunction(() => [...document.querySelectorAll('#main p.muted')].some((p) => p.textContent.includes('NEU1')));
  await typing.locator('#person-form').waitFor();
  check('person: saved, not asked', await closing() === 'true ' && leaves(await leave(false)));

  // changed by someone else meanwhile: the own values come back into the form and still ask (the dev server does not
  // compare revisions, so the next save is refused here)
  const conflict = (kind) => typing.route(`**/api/dataset/${kind}/*`, (r) => r.fulfill({ status: 409, contentType: 'application/json',
    body: JSON.stringify({ code: 'masterdata.conflict', params: {}, error: 'conflict' }) }), { times: 1 });
  await openPerson(two.id);
  await typing.fill('#f-shortName', 'NEU2');
  const elsewhere = await getDataset(page);
  const changed = elsewhere.people.find((p) => p.id === two.id);
  const put = await page.evaluate(async ([id, body, revision]) => (await fetch(`/api/dataset/people/${encodeURIComponent(id)}`, { method: 'PUT',
    headers: { 'Content-Type': 'application/json', 'If-Match': String(revision) }, body: JSON.stringify(body) })).status, [two.id, { ...changed, firstName: 'Andersname' }, elsewhere.revision]);
  yes = true;
  await conflict('people');
  await personButton('Speichern').click();
  await typing.locator('#person-form .alert-error').waitFor();
  check('person: own values back in the form after a conflict still ask', put === 200 && await typing.inputValue('#f-shortName') === 'NEU2'
    && await closing() === `false ${UNSAVED}`, String(put));
  await leave(true);
  // Back while the program asks about the conflict: the own values are given up only with OK to the unsaved changes
  await openPerson(two.id);
  await typing.fill('#f-shortName', 'NEU3');
  await conflict('people');
  let conflictQuestion = await hold(() => personButton('Speichern').click());
  left = await leave(false, () => typing.goBack());
  check('person: Back while a conflict is asked about, Abbrechen: the input and the question stay', stays(left, own)
    && await typing.inputValue('#f-shortName') === 'NEU3' && await openQuestions() === 1, `${JSON.stringify(left)} ${await typing.inputValue('#f-shortName')} ${await openQuestions()}`);
  await conflictQuestion.accept();
  await typing.waitForTimeout(1000);
  check('person: then OK to the conflict saves the own values', (await getDataset(typing)).people.find((p) => p.id === two.id).shortName === 'NEU3');
  await openPerson(two.id);
  await typing.fill('#f-shortName', 'NEU4');
  await conflict('people');
  await hold(() => personButton('Speichern').click());
  left = await leave(true, toOutput);
  check('person: another page while a conflict is asked about, OK: left, no question stays, nothing saved', left.asked === UNSAVED && left.hash === '#/ausgeben'
    && await openQuestions() === 0 && (await getDataset(typing)).people.find((p) => p.id === two.id).shortName === 'NEU3', `${JSON.stringify(left)} ${await openQuestions()}`);

  // removing refused because someone else changed the person: what is typed stays on the version it was typed on, so
  // that saving it is refused too and asks about the other change
  const renamed = async (firstName) => {
    const now = await getDataset(page);
    await page.evaluate(async ([id, body, revision]) => fetch(`/api/dataset/people/${encodeURIComponent(id)}`, { method: 'PUT',
      headers: { 'Content-Type': 'application/json', 'If-Match': String(revision) }, body: JSON.stringify(body) }), [two.id, { ...now.people.find((p) => p.id === two.id), firstName }, now.revision]);
  };
  await openPerson(two.id);
  await typing.fill('#f-shortName', 'NEU5');
  const readOn = (await getDataset(typing)).revision;
  await renamed('Andersname 2');
  yes = true;
  await conflict('people');
  await personButton('Person entfernen').click();
  await typing.locator('#toast', { hasText: 'nicht entfernt' }).waitFor();
  check('person: removing refused after a conflict with something typed: the message names the way to the newer version',
    /„Abbrechen“ im Formular/.test(await typing.textContent('#toast')), await typing.textContent('#toast'));
  check('person: removing refused after a conflict: the input stays and still asks', await typing.inputValue('#f-shortName') === 'NEU5'
    && await closing() === `false ${UNSAVED}`, await typing.inputValue('#f-shortName'));
  let sentOn;
  await typing.route('**/api/dataset/people/*', (r) => { sentOn = r.request().headers()['if-match']; return refused('masterdata.conflict')(r); }, { times: 1 });
  await typing.fill('#f-shortName', 'NEU5');
  yes = true;
  asked = [];
  await personButton('Speichern').click();
  await typing.locator('#person-form .alert-error').waitFor({ timeout: 5000 }).catch(() => {});
  const kept = (await getDataset(typing)).people.find((p) => p.id === two.id);
  check('person: saving it then goes out on the version it was typed on and asks about the other change', readOn !== (await getDataset(typing)).revision
    && sentOn === String(readOn) && asked.length === 1 && asked[0].includes('von jemand anderem geändert') && await typing.inputValue('#f-shortName') === 'NEU5'
    && kept.firstName === 'Andersname 2' && kept.shortName === 'NEU3', `${readOn} ${sentOn} ${asked.join('|')} ${kept.firstName} ${kept.shortName}`);
  await personButton('Abbrechen').click();
  await typing.fill('#f-shortName', 'NEU6');
  await renamed('Andersname 3');
  yes = true;
  await conflict('people');
  await personButton('Person entfernen').click();
  await typing.locator('#toast', { hasText: 'nicht entfernt' }).waitFor();
  await typing.waitForTimeout(300);
  await personButton('Abbrechen').click();
  check('person: Abbrechen in the form then shows the newer version', await typing.inputValue('#f-firstName') === 'Andersname 3'
    && await typing.inputValue('#f-shortName') === 'NEU3' && await closing() === 'true ', await typing.inputValue('#f-firstName'));

  await typing.evaluate(() => { location.hash = '#/person/neu'; });
  await typing.locator('#person-form').waitFor();
  check('new person: the empty form does not ask', await closing() === 'true ' && leaves(await leave(false)));
  await typing.evaluate(() => { location.hash = '#/person/neu'; });
  await typing.locator('#person-form').waitFor();
  await typing.fill('#f-lastName', 'Tippfehler');
  check('new person: typed asks', stays(await leave(false), '#/person/neu') && await typing.inputValue('#f-lastName') === 'Tippfehler');
  left = await leave(false, () => personButton('Abbrechen').click());
  check('new person: Abbrechen in the form goes back to the list without a question', left.asked === '' && left.hash === '#/person', JSON.stringify(left));
  await typing.evaluate(() => { location.hash = '#/person/neu'; });
  await typing.locator('#person-form').waitFor();
  await typing.fill('#f-firstName', 'Testa');
  await typing.fill('#f-lastName', 'Neuperson');
  await typing.fill('#f-weeklyHours', '20');
  await typing.locator(`#f-area-${a1}`).selectOption('PLAN');
  await personButton('Speichern').click();
  await typing.waitForFunction(() => document.querySelector('#main h1')?.textContent === 'Neuperson Testa');
  await typing.locator('#person-form').waitFor();
  const newAddress = new URL(typing.url()).hash;
  await typing.fill('#f-shortName', 'TIPP');
  left = await leave(false);
  check('new person, saved and typed again: Abbrechen keeps the address of the person', newAddress !== '#/person/neu' && stays(left, newAddress), JSON.stringify(left));
  yes = true;
  await personButton('Person entfernen').click();
  await typing.waitForURL((u) => u.hash === '#/person');
  check('person removed with something typed: only the question about removing', !asked.slice(1).includes(UNSAVED), asked.join('|'));

  // the list: people and lengths ticked and not set yet
  const listPage = '#/person';
  const openList = async () => {
    await typing.evaluate(() => { location.hash = '#/person'; });
    await typing.locator('#person-search').waitFor();
  };
  const oneBox = typing.locator(`input[data-select-person="${two.id}"]`);
  await openList();
  await typing.fill('#person-search', two.lastName);
  check('people list: just opened and searched does not ask', await closing() === 'true ' && leaves(await leave(false)));
  await openList();
  await oneBox.check();
  left = await leave(false);
  check('people list: a person ticked, then another page: asked, Abbrechen keeps the tick', stays(left, listPage) && await oneBox.isChecked(), JSON.stringify(left));
  await typing.fill('#person-search', 'zzzzqq');
  check('people list: a ticked person the search hides still asks', await closing() === `false ${UNSAVED}`);
  await typing.fill('#person-search', '');
  await oneBox.uncheck();
  check('people list: unticked again does not ask', await closing() === 'true ');
  await typing.check('input[data-bulk-usual="12"]');
  check('people list: a length ticked, then the window closed: asked', await closing() === `false ${UNSAVED}`);
  left = await leave(false, () => typing.click('#month-next'));
  check('people list: a length ticked, then another month: asked, the month stays', stays(left, listPage) && await typing.inputValue('#month') === month, JSON.stringify(left));
  await oneBox.check();
  await typing.click('#people-usual-set');
  await typing.locator(`td[data-usual="${two.id}"]`, { hasText: '12 h und mehr' }).waitFor();
  check('people list: set, not asked', await closing() === 'true ');
  await oneBox.check();
  await typing.click('#people-usual-clear');
  await typing.waitForFunction((id) => document.querySelector(`td[data-usual="${id}"]`)?.textContent === '', two.id);
  check('people list: back to the history, not asked', await closing() === 'true ');
  let timesSent = 0;
  await typing.route('**/api/dataset/usual-lengths', async (r) => {
    timesSent += 1;
    await new Promise((go) => { setTimeout(go, 300); });
    return r.continue();
  });
  await oneBox.check();
  await typing.evaluate(() => {
    const button = document.getElementById('people-usual-clear');
    button.click();
    button.click();
  });
  await typing.waitForTimeout(1000);
  await typing.unroute('**/api/dataset/usual-lengths');
  check('people list: two clicks before the answer send the change once', timesSent === 1 && await closing() === 'true ', String(timesSent));
  await oneBox.check();
  left = await leave(true);
  check('people list: OK leaves', left.asked === UNSAVED && left.hash === '#/ausgeben', JSON.stringify(left));

  // set while someone else saved: the newer list with the ticks as they were, also of a person the search hides
  const ticks = () => typing.evaluate(() => [...document.querySelectorAll('[data-select-person]:checked')].map((b) => b.dataset.selectPerson)
    .concat([...document.querySelectorAll('[data-bulk-usual]:checked')].map((b) => b.dataset.bulkUsual)).sort().join());
  const tickAndSet = async () => {
    await openList();
    await typing.locator(`input[data-select-person="${front}"]`).check();
    await oneBox.check();
    await typing.check('input[data-bulk-usual="12"]');
    await typing.fill('#person-search', two.lastName);
    await typing.route('**/api/dataset/usual-lengths', refused('masterdata.conflict'), { times: 1 });
    await typing.evaluate(() => { document.getElementById('toast').hidden = true; });
    await typing.click('#people-usual-set');
    await typing.locator('#toast.error').waitFor();
    await typing.waitForTimeout(300);
  };
  await renamed('Andersname 4');
  await tickAndSet();
  const wanted = [front, two.id, '12'].sort().join();
  check('people list: a conflict keeps the ticks, the search and the question', await ticks() === wanted && await typing.inputValue('#person-search') === two.lastName
    && await typing.textContent('#people-chosen') === (await typing.locator('[data-table="people"] tbody tr:visible input:checked').count()) + ' gewählt'
    && await closing() === `false ${UNSAVED}`, `${await ticks()} / ${await typing.textContent('#people-chosen')}`);
  check('people list: the message says that the choice stays', /Auswahl/.test(await typing.textContent('#toast')), await typing.textContent('#toast'));
  await leave(true);
  // a second click while the newer version is still being read
  await openList();
  await oneBox.check();
  await typing.check('input[data-bulk-usual="12"]');
  let refusedTimes = 0;
  await typing.route('**/api/dataset/usual-lengths', (r) => { refusedTimes += 1; return refused('masterdata.conflict')(r); });
  let slowReads = 0;
  await typing.route('**/api/dataset', async (r) => {
    slowReads += 1;
    await new Promise((go) => { setTimeout(go, 800); });
    return r.continue();
  });
  await typing.click('#people-usual-set');
  for (const end = Date.now() + 10000; !slowReads && Date.now() < end;) await typing.waitForTimeout(50);
  await typing.evaluate(() => document.getElementById('people-usual-set').click());
  await typing.waitForTimeout(2500);
  await typing.unroute('**/api/dataset/usual-lengths');
  await typing.unroute('**/api/dataset');
  const lists = await typing.evaluate(() => ['#main h1', '#main [data-table="people"]', '#main #person-search'].map((x) => document.querySelectorAll(x).length).join());
  check('people list: a second click while the newer version is read after a conflict: one list, sent once', refusedTimes === 1 && lists === '1,1,1',
    `sent ${refusedTimes}, titles, tables, searches ${lists}`);
  await oneBox.first().check();
  await typing.locator('#people-usual-set').first().click();
  await typing.locator(`td[data-usual="${two.id}"]`, { hasText: '12 h und mehr' }).first().waitFor();
  check('people list: set after the conflict', await closing() === 'true ');
  await leave(true);
  await typing.route('**/api/dataset', async (r) => { // the second reading, after the conflict
    await typing.route('**/api/dataset', refused('broken'), { times: 1 });
    return r.continue();
  }, { times: 1 });
  await tickAndSet();
  check('people list: a conflict and the newer version unreadable: the ticks stay', await ticks() === wanted && await closing() === `false ${UNSAVED}`, await ticks());
  const sentAgain = typing.waitForRequest('**/api/dataset/usual-lengths', { timeout: 5000 }).then(() => true, () => false);
  await typing.click('#people-usual-set');
  check('people list: and a further click sends the change again', await sentAgain);
  await typing.waitForTimeout(500);
  await leave(true);

  // a new person whose answer comes after the page was left: the address stays that of the page now shown
  await typing.evaluate(() => { location.hash = '#/person/neu'; });
  await typing.locator('#person-form').waitFor();
  await typing.fill('#f-firstName', 'Testa');
  await typing.fill('#f-lastName', 'Spaetperson');
  await typing.fill('#f-weeklyHours', '20');
  await typing.locator(`#f-area-${a1}`).selectOption('PLAN');
  let answerCreate;
  await typing.route('**/api/dataset/people', (r) => { answerCreate = () => r.continue(); }, { times: 1 });
  await personButton('Speichern').click();
  for (const end = Date.now() + 10000; !answerCreate && Date.now() < end;) await typing.waitForTimeout(50);
  left = await leave(true);
  await answerCreate();
  await typing.waitForTimeout(500);
  const late = (await getDataset(typing)).people.find((p) => p.lastName === 'Spaetperson');
  check('new person: saved after the page was left, the address stays', left.hash === '#/ausgeben' && Boolean(late)
    && new URL(typing.url()).hash === '#/ausgeben', typing.url());
  // removed, and the answer comes after the page was left: the page now shown stays, with its address
  await openPerson(late.id);
  const removal = await holdAnswer('**/api/dataset/people/*');
  yes = true;
  await personButton('Person entfernen').click();
  const answerRemoval = await removal.ready();
  left = await leave(true, toOutput);
  await answerRemoval();
  await typing.waitForTimeout(500);
  check('person: removed after the page was left: the address stays, nothing asked', left.hash === '#/ausgeben' && asked.length === 0
    && new URL(typing.url()).hash === '#/ausgeben' && await typing.locator('[data-table="people"]').count() === 0
    && !(await getDataset(typing)).people.some((p) => p.id === late.id), `${typing.url()} ${asked.join('|')}`);

  // the answer comes while leaving is asked about: OK goes where the user wanted, Abbrechen stays with the saved person
  for (const ok of [true, false]) {
    await leave(true);
    await typing.evaluate(() => { location.hash = '#/person/neu'; });
    await typing.locator('#person-form').waitFor();
    await typing.fill('#f-firstName', 'Testa');
    await typing.fill('#f-lastName', `Zwischenperson ${ok}`);
    await typing.fill('#f-weeklyHours', '20');
    await typing.locator(`#f-area-${a1}`).selectOption('PLAN');
    const create = await holdAnswer('**/api/dataset/people');
    await personButton('Speichern').click();
    const answerNow = await create.ready();
    const unsaved = await hold(() => typing.goBack());
    await answerNow();
    await typing.waitForFunction((name) => document.querySelector('#main h1')?.textContent.startsWith(name), `Zwischenperson ${ok}`);
    await (ok ? unsaved.accept() : unsaved.dismiss());
    await typing.waitForTimeout(500);
    const added = (await getDataset(typing)).people.find((p) => p.lastName === `Zwischenperson ${ok}`);
    const address = new URL(typing.url()).hash;
    const title = await typing.textContent('#main h1');
    check(`new person: saved while leaving is asked about, ${ok ? 'OK goes to the page wanted' : 'Abbrechen shows the person under its address'}`, unsaved.message() === UNSAVED
      && (ok ? address === '#/ausgeben' && !title.includes('Zwischenperson') : address === `#/person/${encodeURIComponent(added.id)}` && title.includes('Zwischenperson')), `${address} ${title}`);
    await openPerson(added.id);
    if (!ok) {
      // removing with something typed while someone else saved something else: OK removes on the newer version
      await typing.fill('#f-shortName', 'TIPP');
      await renamed('Andersname 5');
      await conflict('people');
      const really = await hold(() => personButton('Person entfernen').click());
      yes = false;
      asked = [];
      await really.accept();
      await typing.waitForTimeout(500);
      check('person: Abbrechen to the question after a conflict removes nothing and keeps the input', asked.length === 1 && await typing.inputValue('#f-shortName') === 'TIPP'
        && (await getDataset(typing)).people.some((p) => p.id === added.id), asked.join('|'));
      await conflict('people');
    }
    yes = true;
    asked = [];
    await personButton('Person entfernen').click();
    await typing.waitForURL((u) => u.hash === '#/person');
    if (!ok) check('person: the question after a conflict says what happens to the removal and to the input', /OK: trotzdem entfernen/.test(asked[1]) && /Angaben bleiben im Formular/.test(asked[1]), asked[1]);
    check(`person: removed${ok ? '' : ' after a conflict about something else'}`, asked.length === (ok ? 1 : 2) && !(await getDataset(typing)).people.some((p) => p.id === added.id), asked.join('|'));
  }

  // a question of the page is not asked once the page is left, and nothing is done
  await openPerson(two.id);
  await typing.fill('#f-shortName', 'TIPP');
  await hold(() => typing.locator('#f-excluded').click());
  left = await okWhileLeaving();
  check('person: OK to the unsaved changes while the page is left: the switch asks and changes nothing', left.asked === '' && left.hash === '#/regeln'
    && await openQuestions() === 0 && !(await getDataset(typing)).people.find((p) => p.id === two.id).excludedFrom, JSON.stringify(left));
  await openPerson(two.id);
  let inUse = await holdAnswer('**/api/dataset/people/*', refused('masterdata.inUse', { count: 3, months: '' }));
  yes = true;
  await personButton('Person entfernen').click();
  let answerInUse = await inUse.ready();
  left = await leave(true, toOutput);
  await answerInUse();
  await typing.waitForTimeout(500);
  check('person: removing refused as in use after the page was left: no question over the new page, a message', asked.length === 0 && left.hash === '#/ausgeben'
    && (await typing.locator('#toast.error').textContent()).includes('3-mal verwendet') && (await getDataset(typing)).people.some((p) => p.id === two.id), asked.join('|'));

  await openPerson(two.id);
  const conflictLate = await holdAnswer('**/api/dataset/people/*', refused('masterdata.conflict'));
  yes = true;
  await personButton('Person entfernen').click();
  const answerConflict = await conflictLate.ready();
  await typing.evaluate(() => { document.getElementById('toast').hidden = true; });
  left = await leave(true, toOutput);
  await answerConflict();
  await typing.waitForTimeout(500);
  check('person: removing refused by a conflict after the page was left: no question over the new page, a message', asked.length === 0 && left.hash === '#/ausgeben'
    && await typing.locator('#toast').isVisible() && (await typing.locator('#toast').textContent()).includes('verworfen'), asked.join('|'));

  // a page of a person that answers late does not take the question from the page opened meanwhile
  let answerLate;
  const lateRoute = (r) => { answerLate = () => r.continue(); };
  await typing.route(`**/api/plans/${month}`, lateRoute, { times: 1 });
  await typing.evaluate((hash) => { location.hash = hash; }, own);
  for (const end = Date.now() + 10000; !answerLate && Date.now() < end;) await typing.waitForTimeout(50);
  await typing.evaluate(() => { location.hash = '#/regeln'; });
  await typing.locator('input[name="nightDistribution"]:not(:checked)').first().check();
  await answerLate();
  await typing.waitForTimeout(500);
  check('a page that loads late does not take the question from Regeln', await closing() === `false ${UNSAVED}`);
  await leave(true);

  const openMasterdata = async () => {
    await typing.evaluate(() => { location.hash = '#/stammdaten'; });
    await typing.locator('[data-new="areas"]').waitFor();
  };
  const masterForm = typing.locator('tr.edit-row form');
  const masterButton = (name) => masterForm.getByRole('button', { name, exact: true });
  const editArea = () => typing.locator(`[data-kind="areas"][data-key="${a1}"]`).click();
  await openMasterdata();
  for (const kind of ['areas', 'absenceTypes', 'shifts', 'demand', 'holidays']) {
    await typing.click(`[data-new="${kind}"]`);
    check(`Stammdaten, ${kind}: an empty new form does not ask`, await masterForm.count() === 1 && await closing() === 'true ');
    await typing.locator(`[data-table="${kind}"] [data-kind="${kind}"]`).first().click();
    check(`Stammdaten, ${kind}: a form just opened does not ask`, await masterForm.count() === 1 && await closing() === 'true ');
  }
  await editArea();
  await typing.fill('#f-name', 'Tippbereich');
  left = await leave(false);
  check('Stammdaten: typed, then another page: asked, Abbrechen stays with the input', stays(left, '#/stammdaten') && await typing.inputValue('#f-name') === 'Tippbereich', JSON.stringify(left));
  check('Stammdaten: typed, then the window closed: asked', await closing() === `false ${UNSAVED}`);
  await masterButton('Abbrechen').click();
  check('Stammdaten: Abbrechen in the form clears it', await masterForm.count() === 0 && await closing() === 'true ');
  await editArea();
  await typing.fill('#f-name', 'Tippbereich');
  left = await leave(true);
  check('Stammdaten: OK leaves, nothing saved', left.asked === UNSAVED && left.hash === '#/ausgeben'
    && !(await getDataset(typing)).areas.some((a) => a.name === 'Tippbereich'), JSON.stringify(left));
  // another form or "Entfernen" of another row would take the form away: asked first, a form without input is not
  await openMasterdata();
  const otherArea = `[data-kind="areas"]:not([data-key="${a1}"])`;
  const otherForms = [['Bearbeiten in another row', () => typing.locator(otherArea).first().click()],
    ['Neu in another table', () => typing.click('[data-new="holidays"]')], ['Vorrang', () => typing.click(`[data-priority="${a1}"]`)]];
  for (const [name, open] of otherForms) {
    await editArea();
    left = await leave(false, open);
    check(`Stammdaten: nothing typed, then ${name}: not asked, opened`, left.asked === '' && await masterForm.count() === 1
      && await masterForm.locator(`#f-id[value="${a1}"]`).count() === 0, left.asked);
    await masterButton('Abbrechen').click();
    await editArea();
    await typing.fill('#f-name', 'Tippbereich');
    left = await leave(false, open);
    check(`Stammdaten: typed, then ${name}: asked, Abbrechen keeps the input`, stays(left, '#/stammdaten') && await masterForm.locator('#f-name').count() === 1
      && await typing.inputValue('#f-name') === 'Tippbereich', JSON.stringify(left));
    left = await leave(true, open);
    check(`Stammdaten: typed, then ${name}: OK opens it`, left.asked === UNSAVED && await masterForm.count() === 1
      && await masterForm.locator(`#f-id[value="${a1}"]`).count() === 0 && await closing() === 'true ', left.asked);
    await masterButton('Abbrechen').click();
  }
  let removedHolidays = 0; // the dev server removes no holidays: answered here
  await typing.route('**/api/dataset/holidays/*', (r) => { removedHolidays += 1; return r.fulfill({ json: { revision: 1 } }); });
  const removeHoliday = () => typing.locator('[data-table="holidays"] tbody tr').first().getByRole('button', { name: /entfernen$/ }).click();
  await editArea();
  await typing.fill('#f-name', 'Tippbereich');
  left = await leave(false, removeHoliday);
  check('Stammdaten: typed, then Entfernen in another row: asked about the input first, Abbrechen removes nothing', stays(left, '#/stammdaten')
    && removedHolidays === 0 && await typing.inputValue('#f-name') === 'Tippbereich', JSON.stringify(left));
  left = await leave(true, removeHoliday);
  check('Stammdaten: typed, then Entfernen in another row: OK twice removes it', left.asked.startsWith(`${UNSAVED}|`) && left.asked.endsWith(' entfernen?')
    && removedHolidays === 1 && await masterForm.count() === 0, left.asked);
  left = await leave(false, removeHoliday);
  check('Stammdaten: nothing typed, then Entfernen: only the question about removing', /^[^|]+ entfernen\?$/.test(left.asked) && removedHolidays === 1, left.asked);
  // Back while the unsaved changes are asked about is Abbrechen: nothing left, nothing removed
  await editArea();
  await typing.fill('#f-name', 'Tippbereich');
  await hold(removeHoliday);
  left = await leave(true, () => typing.goBack());
  check('Stammdaten: Entfernen, then Back while the unsaved changes are asked about: stays, nothing removed', left.asked === '' && left.hash === '#/stammdaten'
    && await openQuestions() === 0 && removedHolidays === 1 && await typing.inputValue('#f-name') === 'Tippbereich', JSON.stringify(left));
  await hold(removeHoliday);
  left = await okWhileLeaving();
  check('Stammdaten: OK to the unsaved changes while the page is left: Entfernen neither asks nor removes', left.asked === '' && left.hash === '#/regeln'
    && await openQuestions() === 0 && removedHolidays === 1, `${JSON.stringify(left)} ${removedHolidays}`);
  await openMasterdata();
  inUse = await holdAnswer('**/api/dataset/holidays/*', refused('masterdata.inUse', { count: 3, months: '' }));
  yes = true;
  await removeHoliday();
  answerInUse = await inUse.ready();
  left = await leave(true, toOutput);
  await answerInUse();
  await typing.waitForTimeout(500);
  check('Stammdaten: removing refused as in use after the page was left: no question over the new page, a message', asked.length === 0 && left.hash === '#/ausgeben'
    && (await typing.locator('#toast.error').textContent()).includes('3-mal verwendet') && removedHolidays === 1, `${asked.join('|')} ${removedHolidays}`);
  // saving (the dev server takes no areas: answered here), first refused because someone else saved meanwhile; while the
  // program asks about that, the own values are in no form, and closing the window still asks
  let savedArea;
  await typing.route('**/api/dataset/areas/*', (r) => { savedArea = r.request().postDataJSON(); return r.fulfill({ json: { revision: 1, key: a1, item: savedArea } }); });
  await conflict('areas');
  await openMasterdata();
  await editArea();
  await typing.fill('#f-name', 'Neuer Name');
  const question = await hold(() => masterButton('Speichern').click());
  check('Stammdaten: closing the window while a conflict is asked about asks', question.message() !== UNSAVED && await closing() === `false ${UNSAVED}`, question.message());
  await question.accept();
  for (const end = Date.now() + 10000; !savedArea && Date.now() < end;) await typing.waitForTimeout(50);
  await masterForm.waitFor({ state: 'detached' });
  check('Stammdaten: saved, not asked', savedArea?.name === 'Neuer Name' && await closing() === 'true ', JSON.stringify(savedArea));
  savedArea = undefined;
  await leave(false);
  await openMasterdata();
  await editArea();
  await typing.fill('#f-name', 'Name danach');
  await conflict('areas');
  conflictQuestion = await hold(() => masterButton('Speichern').click());
  left = await leave(false, () => typing.goBack());
  check('Stammdaten: Back while a conflict is asked about, Abbrechen: the question stays', stays(left, '#/stammdaten') && await openQuestions() === 1, `${JSON.stringify(left)} ${await openQuestions()}`);
  await conflictQuestion.accept();
  await typing.waitForTimeout(1000);
  check('Stammdaten: then OK to the conflict saves the own values', savedArea?.name === 'Name danach' && await masterForm.count() === 0, JSON.stringify(savedArea));
  savedArea = undefined;
  await editArea();
  await typing.fill('#f-name', 'Name verworfen');
  await conflict('areas');
  await hold(() => masterButton('Speichern').click());
  left = await leave(true, toOutput);
  check('Stammdaten: another page while a conflict is asked about, OK: left, no question stays, nothing saved', left.asked === UNSAVED && left.hash === '#/ausgeben'
    && await openQuestions() === 0 && !savedArea, `${JSON.stringify(left)} ${await openQuestions()}`);
  // the newer version cannot be read after a conflict: the own values are in the form again
  await openMasterdata();
  await editArea();
  await typing.fill('#f-name', 'Name behalten');
  await conflict('areas');
  await typing.route('**/api/dataset', (r) => r.fulfill({ status: 500, contentType: 'application/json', body: JSON.stringify({ error: 'unreadable' }) }), { times: 1 });
  await masterButton('Speichern').click();
  await typing.waitForTimeout(1000);
  check('Stammdaten: a conflict and the newer version unreadable: the input stays', await masterForm.count() === 1
    && await typing.inputValue('#f-name') === 'Name behalten' && await closing() === `false ${UNSAVED}`, String(await masterForm.count()));
  if (await masterForm.count()) await masterButton('Abbrechen').click();
  // the newer version cannot be drawn after a conflict (an entry without a date): the page does not ask for ever
  await editArea();
  const areaName1 = await typing.inputValue('#f-name');
  await typing.fill('#f-name', 'Name egal');
  await conflict('areas');
  const broken = { ...await getDataset(typing), holidays: [{ date: null, name: 'ohne Datum' }] };
  await typing.route('**/api/dataset', (r) => r.fulfill({ json: broken }), { times: 1 });
  typing.removeAllListeners('pageerror');
  const drawError = typing.waitForEvent('pageerror');
  await masterButton('Speichern').click();
  await drawError;
  typing.on('pageerror', (e) => check('no page error', false, e.message));
  if (await masterForm.count()) await typing.fill('#f-name', areaName1);
  check('Stammdaten: a conflict and the newer version not drawable: input taken back is not asked about', await closing() === 'true ');
  await leave(true);
  await openMasterdata();
  // Vorrang: places moved with the buttons, no field typed in
  await typing.click(`[data-priority="${a1}"]`);
  check('Vorrang: a form just opened does not ask', await masterForm.count() === 1 && await closing() === 'true ');
  await masterForm.locator('[data-control="up"]').last().click();
  check('Vorrang: a person moved asks', await closing() === `false ${UNSAVED}`);
  // refused because someone else saved meanwhile, while the newer version is read
  let answerDataset;
  await typing.route(`**/api/dataset/areas/${a1}/priority`, (r) => r.fulfill({ status: 409, contentType: 'application/json',
    body: JSON.stringify({ code: 'masterdata.conflict', params: {}, error: 'conflict' }) }), { times: 1 });
  await typing.route('**/api/dataset', (r) => { answerDataset = () => r.continue(); }, { times: 1 });
  const places = () => masterForm.locator('[data-control="place"]').evaluateAll((all) => all.map((i) => i.value).join());
  const before = await places();
  await masterButton('Speichern').click();
  for (const end = Date.now() + 10000; !answerDataset && Date.now() < end;) await typing.waitForTimeout(50);
  check('Vorrang: closing the window while the newer version is read after a conflict asks', await closing() === `false ${UNSAVED}`);
  await answerDataset();
  await masterForm.locator('.alert-error').waitFor();
  check('Vorrang: the own places are in the form on the newer version and still ask', await places() === before && await closing() === `false ${UNSAVED}`, before);
  await masterButton('Speichern').click();
  await masterForm.waitFor({ state: 'detached' });
  check('Vorrang: saved, not asked', await closing() === 'true ');
} finally {
  await browser.close();
  server.kill();
}
if (failed) process.exit(1);
console.log('people pages checked');
