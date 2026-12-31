// Playwright check of resting shifts: removing a shift that a closed month uses offers to let it rest; Stammdaten marks
// it, hides it by a switch, and wakes it again, each with a question and with the handling of a change made by someone
// else meanwhile; an open month names its duties on it above the plan and offers it neither in a cell, a swap,
// Eingaben, the gaps on Prüfen nor a new exception of a person; the closed month looks as before; viewers get no hint. Demo data of the dev server (mock API), month 2027-01 closed, 2027-02 open.
//   npm run build && node scripts/check-resting.mjs     (Chromium via `npx playwright install chromium`)
import { spawn } from 'node:child_process';
import { createServer } from 'node:net';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { launchBrowser } from './browser.mjs';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
const closedMonth = '2027-01';
const openMonth = '2027-02';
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
  const login = async (user, month) => {
    const context = await browser.newContext({ locale: 'de-DE', viewport: { width: 1600, height: 1000 } });
    await context.addInitScript((m) => { if (!sessionStorage.getItem('month')) sessionStorage.setItem('month', m); }, month);
    const page = await context.newPage();
    page.setDefaultTimeout(10000);
    page.on('pageerror', (e) => check('no page error', false, e.message));
    await page.goto(`${base}/login.html`);
    await page.fill('#j_username', user);
    await page.fill('#j_password', 'x');
    await Promise.all([page.waitForURL((u) => !u.pathname.endsWith('login.html')), page.click('button[type=submit]')]);
    return page;
  };
  const page = await login('planung', openMonth);
  /** A request as the page sends it: { status, body }. */
  const send = (method, path, body, headers = {}) => page.evaluate(async ([m, p, b, h]) => {
    const res = await fetch(p, { method: m, headers: { 'Content-Type': 'application/json', ...h }, body: b == null ? undefined : JSON.stringify(b) });
    const text = await res.text();
    return { status: res.status, body: text ? JSON.parse(text) : null };
  }, [method, path, body, headers]);
  const get = async (path) => (await send('GET', path)).body;
  const plan = async (month) => {
    await send('POST', `/api/plans/${month}/solve`, { seed: 1, timeLimitSeconds: 1 }, { 'If-Match': 'none' });
    for (const end = Date.now() + 30000; (await get(`/api/plans/${month}`)).solving;) {
      if (Date.now() > end) throw new Error('solve did not end within 30 s');
      await page.waitForTimeout(300);
    }
  };
  /** Opens a page anew, with the data as the server has them. */
  const open = async (hash, ready) => {
    await page.goto(`${base}/#/${hash}`);
    await page.reload();
    await page.locator(ready).first().waitFor();
  };
  const toast = () => page.locator('#toast').innerText();
  const said = (text) => page.waitForFunction((x) => !document.querySelector('#toast')?.hidden && document.querySelector('#toast')?.textContent.includes(x), text);
  // the questions of the page, each answered with OK (scripts/browser.mjs gives them as dialogs)
  const questions = [];
  page.on('dialog', (d) => { questions.push(d.message()); d.accept(); });
  /** The keyboard is on "Wieder aktivieren" of the shift, once the page was read again after the message. */
  const onSwitch = (id) => page.waitForFunction((x) => document.activeElement?.dataset.resting === x && document.activeElement.textContent === 'Wieder aktivieren', id)
    .then(() => true, () => false);
  /** The text of the next question, once it was asked. */
  const answer = async () => {
    for (const end = Date.now() + 10000; !questions.length;) {
      if (Date.now() > end) throw new Error('no question was asked');
      await page.waitForTimeout(50);
    }
    return questions.shift();
  };

  await send('POST', '/api/import/demo');
  await plan(closedMonth);
  await plan(openMonth);
  const dataset = await get('/api/dataset');
  const duties = (await get(`/api/plans/${openMonth}`)).plan.assignments.filter((a) => a.shiftId);
  const closedDuties = (await get(`/api/plans/${closedMonth}`)).plan.assignments;
  // a shift both months use, in an area with other shifts
  const shift = dataset.shifts.find((s) => duties.filter((a) => a.shiftId === s.id).length > 3 && closedDuties.some((a) => a.shiftId === s.id)
    && dataset.shifts.filter((x) => x.areaId === s.areaId).length > 1);
  const own = duties.filter((a) => a.shiftId === shift.id);
  // a wish for it from before it rested, on a day without a duty on it
  const wisher = dataset.people.find((p) => p.areaIds.includes(shift.areaId));
  const period = await get(`/api/periods/${openMonth}`);
  const wish = { personId: wisher.id, date: `${openMonth}-10`, kind: 'SHIFT', shiftId: shift.id };
  await send('PUT', `/api/periods/${openMonth}`, { ...period, wishes: [wish], fixed: [] });
  await send('POST', `/api/plans/${closedMonth}/finalize`);
  const row = page.locator(`[data-table="shifts"] tr[data-row="${shift.id}"]`);
  const stored = async () => { const d = await get('/api/dataset'); return { shift: d.shifts.find((s) => s.id === shift.id), version: d.version, revision: d.revision }; };

  // Removing it: the closed month uses it, so the message offers to let it rest.
  await open('stammdaten', '[data-table="shifts"]');
  check('without a resting shift there is no switch', await page.locator('#show-resting').count() === 0);
  await row.getByRole('button', { name: `Schicht ${shift.code} entfernen` }).click();
  await answer();
  await said('kommt in abgeschlossenen Monaten vor');
  await page.locator('#toast').getByRole('button', { name: 'Stattdessen ruhen lassen' }).click();
  const question = await answer();
  check('letting it rest asks and says what it means', question.startsWith(`Schicht ${shift.code} ruhen lassen?`) && question.includes('offenen Monaten') && question.includes('Abgeschlossene Monate'), question);
  await said(`Schicht ${shift.code} ruht jetzt.`);
  await row.locator('.badge').waitFor();
  let now = await stored();
  check('the shift rests', now.shift?.resting === true && now.version === 3, JSON.stringify(now));
  check('its row says so', (await row.locator('.badge').innerText()) === 'ruht', await row.innerText());
  check('only its row', await page.locator('[data-table="shifts"] tbody .badge').count() === 1);
  check('the keyboard is on the switch back', await onSwitch(shift.id));

  // The switch above the table.
  const show = page.locator('#show-resting');
  check('resting shifts are shown at first', await show.isChecked() && await row.isVisible());
  await show.uncheck();
  check('and hidden by the switch', await row.isHidden() && await page.locator('[data-table="shifts"] tbody tr:visible').count() === dataset.shifts.length - 1);
  await page.fill('#filter-shifts', shift.code);
  check('the filter does not bring it back', await row.isHidden());
  await page.fill('#filter-shifts', '');
  await show.check();
  check('and shown again', await row.isVisible());

  // Refused again, now without the offer.
  await row.getByRole('button', { name: `Schicht ${shift.code} entfernen` }).click();
  await answer();
  await said('kommt in abgeschlossenen Monaten vor');
  check('a resting shift gets no offer to rest', await page.locator('#toast .toast-action').count() === 0, await toast());

  // The form of the shift keeps the state.
  await row.getByRole('button', { name: `Schicht ${shift.code} bearbeiten` }).click();
  await page.fill('#f-name', 'Neuer Name');
  await page.locator('tr.edit-row button[type=submit]').click();
  await page.waitForFunction((id) => document.querySelector(`[data-table="shifts"] tr[data-row="${id}"]`)?.textContent.includes('Neuer Name'), shift.id);
  now = await stored();
  check('editing the shift keeps it resting', now.shift.resting === true && now.shift.name === 'Neuer Name', JSON.stringify(now.shift));

  // The plan of the open month: the hint, the cell, a swap.
  const cellOf = (a) => page.locator(`[data-cell="${a.personId}|${a.date}"]`);
  const menu = () => page.locator('.popover li').allInnerTexts();
  await open('plan', '.roster');
  const hint = page.locator('#resting-duties');
  await hint.waitFor();
  check('its duties are folded in, the plan stays in view', await hint.locator('li').first().isHidden() && (await hint.boundingBox()).height < 120, `${(await hint.boundingBox()).height} px`);
  await hint.getByText(`${own.length} Dienste anzeigen`).click();
  const hintText = await hint.innerText();
  const personName = (id) => { const p = dataset.people.find((x) => x.id === id); return `${p.lastName} ${p.firstName}`; };
  check('the hint names the shift', hintText.includes('ruhenden Schicht') && hintText.includes(`${shift.code} Neuer Name`), hintText.slice(0, 220));
  check('and every person with the days', [...new Set(own.map((a) => a.personId))].every((id) => hintText.includes(personName(id)))
    && (hintText.match(new RegExp(` ${shift.code}(,|$)`, 'gm')) ?? []).length === own.length, `${own.length} duties`);
  const other = duties.find((a) => a.shiftId !== shift.id && dataset.people.find((p) => p.id === a.personId).areaIds.includes(shift.areaId));
  await cellOf(other).click();
  let choices = await menu();
  check('a cell does not offer the shift', choices.length > 2 && !choices.some((x) => x.includes('Neuer Name')), choices.join(' | '));
  await page.getByRole('button', { name: 'Tauschen …' }).click();
  await cellOf(own.find((a) => a.personId !== other.personId)).click();
  await said('ruht');
  check('a swap with a duty on it is refused at once', (await toast()).includes(`${shift.code} ruht`) && await page.locator('dialog[open]').count() === 0, await toast());
  await page.keyboard.press('Escape');
  await cellOf(own[0]).click();
  check('its own duty says that it cannot come back, and offers no swap', (await page.locator('.popover').innerText()).includes('ruht')
    && await page.getByRole('button', { name: 'Tauschen …' }).count() === 0, await page.locator('.popover').innerText());
  await page.locator('.popover li').getByRole('button', { name: 'frei' }).click();
  await said('Geändert und gespeichert');
  check('taking the duty out offers no undo, which would be refused', await page.locator('#toast .toast-action').count() === 0);
  await page.waitForFunction((n) => (document.querySelector('#resting-duties')?.textContent ?? '').length < n, hintText.length);
  check('the hint follows', ((await hint.innerText()).match(new RegExp(` ${shift.code}(,|$)`, 'gm')) ?? []).length === own.length - 1);
  check('no page counts it as a violation', await page.locator('.headline-bad').count() === 0);

  // Funktionen: the same choice in a cell.
  await open('funktionen', '.roster');
  const fn = page.locator(`[data-cell^="${other.shiftId}|"][data-cell$="|${other.date}"]`).first();
  await fn.click();
  choices = await menu();
  check('Funktionen does not offer it either', choices.length > 2 && !choices.some((x) => x.includes('Neuer Name')), choices.join(' | '));

  // Eingaben: neither as a wish nor as a Vorgabe; the wish from before stays.
  await open('eingaben', '#quick-person');
  await page.fill('#quick-person', personName(wisher.id));
  await page.selectOption('#inputs-filter', wisher.id);
  for (const id of ['quick-duty', 'wish-shift', 'fix-shift']) {
    const options = await page.locator(`#${id} option`).allInnerTexts();
    check(`${id} does not offer it`, options.length > 0 && !options.some((x) => x.includes('Neuer Name')), options.join(' | '));
  }
  const wishRow = page.locator('tr', { has: page.getByRole('button', { name: /^Wunsch .*entfernen|entfernen/ }) }).filter({ hasText: 'Neuer Name' });
  check('the wish from before is still there', await wishRow.count() === 1);
  await wishRow.getByRole('button').first().click();
  check('changing it says that the shift rests and asks for another duty', await page.inputValue('#quick-duty') === 'DUTY'
    && (await page.locator('form.quick-form + p').innerText()).includes('ruht'), await page.locator('form.quick-form + p').innerText());
  await wishRow.getByRole('button').last().click();
  await said('ntfernt');
  check('removing it offers no undo, which would be refused', await page.locator('#toast .toast-action').count() === 0, await toast());
  const refused = await send('PUT', `/api/periods/${openMonth}`, { ...await get(`/api/periods/${openMonth}`), wishes: [wish] });
  check('the server refuses the wish anew', refused.status === 400 && refused.body.errors[0].code === 'period.restingShift', JSON.stringify(refused.body));

  // Prüfen: the functions of a gap; a person: no new exception for it.
  await open('pruefen', '#check-data');
  // a gap of its area at a time it would cover
  const gaps = await page.locator('.gap-item').evaluateAll((trs) => trs.map((tr) => tr.children[1].textContent + tr.children[2].textContent));
  const areaName = dataset.areas.find((a) => a.id === shift.areaId).name;
  const at = gaps.findIndex((x) => x.startsWith(`${areaName}${shift.start.slice(0, 5)}`));
  // the help next to the area names the functions; without one that covers the time there is none
  await page.evaluate((i) => { const tr = document.querySelectorAll('.gap-item')[i]; tr.hidden = false; tr.querySelector('.info-btn')?.click(); }, at);
  const functionsText = await page.locator('.info-text').allInnerTexts();
  check('the functions of a gap on Prüfen do not name it', at >= 0 && !functionsText.join().includes(shift.code), `${gaps[at]}: ${functionsText}`);
  // who could take a gap of the area: never on the resting shift
  const areaGaps = (await get(`/api/plans/${openMonth}/analysis`)).gaps.filter((g) => g.areaId === shift.areaId).slice(0, 12);
  const offered = await Promise.all(areaGaps.map((g) => get(`/api/plans/${openMonth}/candidates?areaId=${g.areaId}&from=${g.from}&to=${g.to}`)));
  // the list of the first gap of the area with someone to ask, as the page shows it
  let listed = [];
  const ofArea = gaps.flatMap((x, i) => (x.startsWith(areaName) ? [i] : []));
  for (const i of ofArea.slice(0, 40)) {
    await page.evaluate((n) => { const tr = document.querySelectorAll('.gap-item')[n]; tr.hidden = false; tr.querySelector('.candidate-button').click(); }, i);
    await page.locator('.popover .candidates[data-loaded]').waitFor();
    listed = await page.locator('.popover .candidates .cell-code').allInnerTexts();
    await page.keyboard.press('Escape');
    if (listed.length) break;
  }
  check('nobody is suggested for it', offered.flat().length > 0 && !offered.flat().some((c) => c.shiftId === shift.id) && listed.length > 0 && !listed.includes(shift.code),
    `${offered.flat().length} suggestions, listed ${[...new Set(listed)].join(', ')}`);
  await open(`person/${encodeURIComponent(wisher.id)}`, '#person-form');
  const targets = await page.locator('#f-target option').allInnerTexts();
  check('no new exception for it', targets.length > 4 && !targets.some((x) => x.includes('Neuer Name')), targets.join(' | '));

  // The closed month as before.
  await page.evaluate((m) => sessionStorage.setItem('month', m), closedMonth);
  await open('plan', '.roster');
  const closedDuty = closedDuties.find((a) => a.shiftId === shift.id);
  check('the closed month shows its duties on it', (await cellOf(closedDuty).innerText()).includes(shift.code) && await page.locator('#resting-duties').count() === 0);
  await page.evaluate((m) => sessionStorage.setItem('month', m), openMonth);

  // Waking it: after a change by someone else the message says so, no form opens.
  await open('stammdaten', '[data-table="shifts"]');
  const once = async (code, before = async () => {}, status = 409, more = {}) => {
    await page.route(`**/api/dataset/shifts/${encodeURIComponent(shift.id)}`, async (route) => {
      await before();
      await route.fulfill({ status, json: { code, params: {}, error: code, ...more } });
    }, { times: 1 });
  };
  const wake = () => row.getByRole('button', { name: `Schicht ${shift.code} wieder aktivieren` }).click();
  // longer than the rules allow by now: the server checks it again when it wakes
  await once('masterdata.invalid', undefined, 400, { params: { count: 1 }, errors: [{ code: 'import.shiftTooLong', params: { shiftId: shift.id, hours: 13, maxHours: 12 } }], warnings: [] });
  await wake();
  await answer();
  await said('nicht gespeichert');
  check('a refused waking says why', (await toast()).includes('dauert 13 h, erlaubt sind höchstens 12 h'), await toast());
  const someone = await login('planung', openMonth);
  // the change of someone else comes from another session, around the route
  await once('masterdata.conflict', async () => {
    await someone.evaluate(async ([s, revision]) => fetch(`/api/dataset/shifts/${encodeURIComponent(s.id)}`, { method: 'PUT', headers: { 'Content-Type': 'application/json', 'If-Match': String(revision) }, body: JSON.stringify(s) }),
      [{ ...now.shift, name: 'Von jemand anderem' }, now.revision]);
  });
  await wake();
  await answer();
  await answer();
  await said('inzwischen auch von jemand anderem geändert');
  check('changed by someone else: not done, said, and no form opens', (await stored()).shift.resting === true && await page.locator('tr.edit-row').count() === 0
    && !(await toast()).includes('im Formular') && !(await toast()).includes('entfernt'), await toast());
  // another entry was changed: the same question, then it is done
  await once('masterdata.conflict', async () => someone.evaluate(async () => {
    const d = await (await fetch('/api/dataset')).json();
    await fetch(`/api/dataset/people/${encodeURIComponent(d.people[0].id)}`, { method: 'PUT', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(d.people[0]) });
  }));
  await wake();
  const woken = await answer();
  check('waking asks too', woken.startsWith(`Schicht ${shift.code} wieder aktivieren?`), woken);
  await answer();
  await said(`Schicht ${shift.code} ist wieder aktiv.`);
  await row.locator('.badge').waitFor({ state: 'detached' });
  now = await stored();
  check('it is awake again', !('resting' in now.shift) && now.version === 2 && await row.locator('.badge').count() === 0 && await page.locator('tr.edit-row').count() === 0, JSON.stringify(now));
  await open('plan', '.roster');
  await cellOf(other).click();
  check('and offered again, without a hint', (await menu()).some((x) => x.includes('Von jemand anderem')) && await page.locator('#resting-duties').count() === 0, (await menu()).join(' | '));

  // From its row directly, not while a plan runs; viewers get no hint, it is for planning.
  await open('stammdaten', '[data-table="shifts"]');
  const rest = (s) => page.locator('[data-table="shifts"]').getByRole('button', { name: `Schicht ${s.code} ruhen lassen` }).click();
  await once('plan.solving');
  await rest(shift);
  await answer();
  await said('Gerade läuft eine Planung');
  check('while a plan runs it stays as it is', !('resting' in (await stored()).shift) && await page.locator('tr.edit-row').count() === 0);
  await rest(shift);
  await answer();
  await said(`Schicht ${shift.code} ruht jetzt.`);
  await onSwitch(shift.id);
  // with the resting ones hidden the next one still shows, with the keyboard on its switch
  await page.locator('#show-resting').uncheck();
  const second = dataset.shifts.find((s) => s.areaId !== shift.areaId);
  await rest(second);
  await answer();
  await said(`Schicht ${second.code} ruht jetzt.`);
  check('a shift let rest stays in view', await onSwitch(second.id) && await page.locator(`[data-table="shifts"] tr[data-row="${second.id}"]`).isVisible()
    && await page.locator('#show-resting').isChecked());
  const viewer = await login('ansicht', openMonth);
  await viewer.locator('.roster').first().waitFor();
  check('viewers see the duties without the hint', await viewer.locator('#resting-duties').count() === 0
    && (await viewer.locator(`[data-cell="${own[1].personId}|${own[1].date}"]`).innerText()).includes(shift.code));
} catch (e) {
  check('the check ran to its end', false, e.message.split('\n').slice(0, 3).join(' '));
} finally {
  await browser.close();
  server.kill();
}
if (failed) process.exit(1);
console.log('resting shifts are kept for closed months and offered nowhere else');
