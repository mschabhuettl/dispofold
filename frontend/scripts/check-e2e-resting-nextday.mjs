// Playwright check of resting shifts and of demand on the day after against the real server, as a planner through the
// interface: demand with "Am Folgetag", refused by the form and by the server; a plan that keeps to it; a shift that
// rests, is planned no more and is woken again; a closed month whose figures stay when its shift rests, and the way to
// rest offered where it cannot be removed; the full backup created, checked and restored with both, and the dataset
// export of version 4. Synthetic demo data only.
//   SEED_DEMO=1 BASE_URL=http://localhost:8080 APP_USER=planer APP_PASSWORD=... node scripts/check-e2e-resting-nextday.mjs
// The instance must be fresh (no plan of the month), such as `docker compose up -d --build --wait` with an empty database:
// the script replaces the master data with the demo data (SEED_DEMO=1 confirms that), closes a month and restores a backup.
// In CI the job e2e.
// MOVES: the moves of each planning (default 60000, about a minute). SHOTS=<folder>: a picture of every step.
import { mkdirSync, mkdtempSync, readFileSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { launchBrowser } from './browser.mjs';

const base = process.env.BASE_URL ?? 'http://localhost:8080';
const { APP_USER: user = 'planer', APP_PASSWORD: password = '', MOVES: moves = '60000', SHOTS } = process.env;
if (process.env.SEED_DEMO !== '1') throw new Error('SEED_DEMO=1 is required: the script replaces the master data with demo data');
if (SHOTS) mkdirSync(SHOTS, { recursive: true });
const month = '2027-01';
const BACKUP_PASSWORD = 'ein langer Satz als Passwort';
const work = mkdtempSync(join(process.env.TMPDIR ?? tmpdir(), 'e2e-'));

let failed = false;
const check = (name, ok, detail = '') => {
  console.log(`${ok ? 'ok  ' : 'FAIL'} ${name}${detail ? `: ${detail}` : ''}`);
  if (!ok) failed = true;
};

const browser = await launchBrowser();
let page;
try {
  const context = await browser.newContext({ locale: 'de-DE', viewport: { width: 1360, height: 900 }, reducedMotion: 'reduce' });
  await context.addInitScript((m) => sessionStorage.setItem('month', m), month);
  page = await context.newPage();
  page.setDefaultTimeout(20000);
  page.on('pageerror', (e) => check('no page error', false, e.message));
  // the questions of the page, each answered with OK (scripts/browser.mjs gives them as dialogs)
  const questions = [];
  page.on('dialog', (d) => { questions.push(d.message()); d.accept(); });
  await page.goto(`${base}/login.html`);
  await page.fill('#j_username', user);
  await page.fill('#j_password', password);
  await Promise.all([page.waitForURL((u) => !u.pathname.endsWith('login.html')), page.click('button[type=submit]')]);

  /** What the server holds, for comparing: only read, every change goes through the pages. */
  const get = (path) => page.evaluate(async (p) => {
    const res = await fetch(p);
    if (!res.ok) throw new Error(`${p}: ${res.status} ${await res.text()}`);
    return res.json();
  }, path);
  const planState = () => get(`/api/plans/${month}`);
  /** Opens a page anew, with the data as the server has them. */
  const open = async (hash, ready) => {
    await page.goto(`${base}/#/${hash}`);
    await page.reload();
    await page.locator(ready).first().waitFor();
  };
  const said = (text) => page.waitForFunction((x) => !document.querySelector('#toast')?.hidden && document.querySelector('#toast')?.textContent.includes(x), text);
  const shot = async (name) => { if (SHOTS) await page.screenshot({ path: join(SHOTS, `${name}.png`) }); };
  const headline = () => page.locator('.statusbar .plan-headline').innerText();
  /** "Planen", with the way of planning asked for once the plan has duties; ends when the run has ended. */
  const plan = async (mode) => {
    await open('plan', 'table.roster');
    await page.getByRole('button', { name: 'Planen', exact: true }).click();
    if (mode) {
      await page.locator(`dialog[open] input[name="solve-mode"][value="${mode}"]`).check();
      await page.locator('dialog[open]').getByRole('button', { name: 'Planen', exact: true }).click();
    }
    await page.locator('.statusbar', { hasText: 'Planung läuft' }).waitFor();
    for (const end = Date.now() + 600000; (await planState()).solving;) {
      if (Date.now() > end) throw new Error('planning did not end within 10 minutes');
      await page.waitForTimeout(1000);
    }
    await open('plan', 'table.roster');
    return (await planState()).plan;
  };

  const months = await get('/api/months');
  if (months.some((m) => m.month === month && m.status && m.status !== 'EMPTY')) throw new Error(`${month} has a plan already: the script needs a fresh instance`);
  await open('plan', '#empty-start, table.roster');
  const demo = page.getByRole('button', { name: 'Demodaten zum Ausprobieren laden', exact: true });
  if (await demo.count()) await demo.click();
  await page.locator('.roster-wrap table.roster').waitFor({ timeout: 60000 });
  await open('fachleute/planung', '#move-limit');
  await page.fill('#move-limit', moves);
  await page.locator('#move-limit').dispatchEvent('change');

  // ---- demand on the day after ----
  const first = await get('/api/dataset');
  const index = first.demand.length; // of the new rule
  await open('stammdaten', '[data-table="demand"]');
  const demand = page.locator('[data-table="demand"]');
  const form = demand.locator('tr.edit-row');
  const problems = form.locator('.form-problems');
  const save = () => form.getByRole('button', { name: 'Speichern', exact: true }).click();
  const ruleRow = demand.locator(`tr[data-row="${index}"]`);
  await page.locator('[data-new="demand"]').click();
  await page.selectOption('#f-areaId', 'DR');
  await form.locator('input[name="days"][value="MON"]').check();
  await form.locator('input[name="days"][value="SUN"]').check();
  await page.fill('#f-from', '07:00');
  await page.fill('#f-to', '05:00');
  await page.locator('#f-nextDay').check();
  await page.fill('#f-min', '1');
  await save();
  await problems.locator('.alert').waitFor();
  check('the form refuses a window on the day after that ends before it begins', (await problems.innerText()).includes('„Von“ muss vor „Bis“ liegen'), await problems.innerText());
  await page.fill('#f-from', '05:00');
  await page.fill('#f-to', '07:00');
  // the same window sent past the form, as an older page would: the server refuses it, the form says why
  let answer = null;
  await page.route('**/api/dataset/demand', async (route) => {
    const response = await route.fetch({ postData: { ...route.request().postDataJSON(), from: '07:00:00', to: '05:00:00' } });
    answer = { status: response.status(), body: await response.json() };
    await route.fulfill({ response });
  }, { times: 1 });
  await save();
  await problems.filter({ hasText: 'nicht gespeichert' }).waitFor();
  const refused = await problems.innerText();
  check('the server refuses it too', answer?.status === 400 && answer.body.errors?.[0]?.code === 'import.badNextDayWindow', JSON.stringify(answer));
  check('and the form shows its reason in German', refused.includes(`Bedarfsregel Nr. ${index + 1} in Bereich DR: Am Folgetag muss „Von“ vor „Bis“ liegen`) && !/import\.|masterdata\./.test(refused), refused);
  await shot('1-refused');
  check('nothing was stored', (await get('/api/dataset')).demand.length === index);
  await save();
  await form.waitFor({ state: 'detached' });
  await ruleRow.filter({ hasText: 'Folgetag' }).waitFor();
  const cells = (await ruleRow.locator('td').allInnerTexts()).map((x) => x.replace(/\s+/g, ' ').trim());
  check('the valid one is saved and marked in the table', cells[2] === '05:00 Folgetag' && cells[3] === '07:00' && await ruleRow.locator('.badge').innerText() === 'Folgetag', cells.join(' | '));
  const withRule = await get('/api/dataset');
  check('the dataset is version 4 now', withRule.version === 4 && withRule.demand[index].nextDay === true, `version ${withRule.version}`);
  await shot('2-rule');

  // ---- a plan with it ----
  const planned = await plan();
  const state = await planState();
  check('the month is planned without a violation', planned.status === 'SOLVED' && state.hardViolations === 0 && !(await headline()).includes('Regelverst'), `${await headline()} (${planned.score})`);
  // Tuesday 5 January: the window of Monday on top of the demand of the day itself, which Wednesday has alone; Monday
  // 1 February: only the window of Sunday 31 January, the demand of the day itself is February's
  const segments = await get(`/api/plans/${month}/coverage/DR`);
  const window = (day) => segments.find((s) => s.from <= `${day}T05:00:00` && s.to > `${day}T05:00:00`);
  const needed = (day) => window(day)?.required;
  check('the window counts on the day after, also after the last day of the month', needed('2027-01-05') === needed('2027-01-06') + 1 && needed('2027-02-01') === 1,
    ['2027-01-05', '2027-01-06', '2027-02-01'].map((day) => `${day} 05:00: ${needed(day)}`).join(', '));
  check('and the plan staffs it', ['2027-01-05', '2027-02-01'].every((day) => window(day)?.planned >= needed(day)) && await headline() === 'Plan verwendbar',
    `planned ${['2027-01-05', '2027-02-01'].map((day) => window(day)?.planned).join(', ')}; ${await headline()}`);
  await shot('3-planned');

  // ---- a shift rests ----
  const { shifts } = withRule;
  const used = (assignments, id) => assignments.filter((a) => a.shiftId === id).length;
  // a day shift of an area with others that cover its time
  const shift = shifts.find((s) => s.id === 'DR-M');
  check('the plan uses the shift', used(planned.assignments, shift.id) > 0, `${used(planned.assignments, shift.id)} duties on ${shift.code}`);
  const shiftRow = page.locator(`[data-table="shifts"] tr[data-row="${shift.id}"]`);
  const button = (name) => shiftRow.getByRole('button', { name: `Schicht ${shift.code} ${name}` });
  await open('stammdaten', '[data-table="shifts"]');
  questions.length = 0;
  await button('ruhen lassen').click();
  await said(`Schicht ${shift.code} ruht jetzt.`);
  check('letting it rest asks first', questions.length === 1 && questions[0].startsWith(`Schicht ${shift.code} ruhen lassen?`), questions.join(' | '));
  await shiftRow.locator('.badge').waitFor();
  check('its row says so', await shiftRow.locator('.badge').innerText() === 'ruht');
  const show = page.locator('#show-resting');
  check('"ruhende Schichten zeigen" is there and on', await show.isChecked() && await page.getByText('ruhende Schichten zeigen').isVisible());
  await show.uncheck();
  check('without it the row is hidden', await shiftRow.isHidden());
  await show.check();
  await shot('4-resting');
  await open('plan', '#resting-duties');
  check('the plan names the duties on it', (await page.locator('#resting-duties').innerText()).includes(shift.code), (await page.locator('#resting-duties').innerText()).split('\n')[0]);
  const without = await plan('fresh');
  // what is fixed or given in the inputs stays, as the hint above the plan says
  const { fixed } = await get(`/api/periods/${month}`);
  const kept = without.assignments.filter((a) => a.shiftId === shift.id);
  check('planning anew does not use it', kept.every((a) => a.pinned || fixed.some((f) => f.personId === a.personId && f.date === a.date && f.shiftId === shift.id))
    && without.assignments.some((a) => a.shiftId), `${kept.length} duties on ${shift.code}, given in the inputs or fixed; ${await headline()}`);
  check('and breaks no rule', (await planState()).hardViolations === 0, await headline());
  await open('stammdaten', '[data-table="shifts"]');
  await button('wieder aktivieren').click();
  await said(`Schicht ${shift.code} ist wieder aktiv.`);
  await shiftRow.locator('.badge').waitFor({ state: 'detached' });
  check('it is awake again', !(await get('/api/dataset')).shifts.find((s) => s.id === shift.id).resting);
  const again = await plan('fresh');
  check('and planned again', used(again.assignments, shift.id) > kept.length && (await planState()).hardViolations === 0, `${used(again.assignments, shift.id)} duties on ${shift.code}, ${await headline()}`);

  // ---- the closed month ----
  await open('ausgeben', '#output-print');
  await page.getByRole('button', { name: 'Monat abschließen …', exact: true }).click();
  const dialog = page.locator('dialog.dialog[open]');
  await dialog.waitFor();
  const anyway = dialog.locator('#close-anyway');
  if (await anyway.count()) await anyway.check();
  await dialog.locator('.btn-primary').click();
  await said('abgeschlossen');
  check('the month is closed', (await planState()).plan.status === 'CLOSED');
  /** The figures of the month as the server gives them and as the pages show them. */
  const figures = async () => {
    const seen = {};
    for (const [hash, ready] of [['plan', 'table.roster'], ['pruefen', '#check-verdict'], ['fairness', '.spread svg'], ['funktionen', 'table.functions']]) {
      await open(hash, ready);
      await page.waitForTimeout(500);
      seen[hash] = await page.locator('#main').innerText();
    }
    const { plan: stored, hardViolations } = await planState();
    return { server: { assignments: stored.assignments, score: stored.score, hardViolations, analysis: await get(`/api/plans/${month}/analysis`),
      coverage: await get(`/api/plans/${month}/coverage/DR`) }, seen };
  };
  const before = await figures();
  // removing it is refused with the way out
  await open('stammdaten', '[data-table="shifts"]');
  await button('entfernen').click();
  await said('kommt in abgeschlossenen Monaten vor');
  const instead = page.locator('#toast').getByRole('button', { name: 'Stattdessen ruhen lassen', exact: true });
  check('a shift of a closed month cannot be removed, resting is offered', await instead.isVisible(), await page.locator('#toast').innerText());
  await shot('5-instead');
  await instead.click();
  await said(`Schicht ${shift.code} ruht jetzt.`);
  await shiftRow.locator('.badge').waitFor();
  const after = await figures();
  for (const [name, was] of Object.entries(before.server)) check(`closed month, ${name} as before`, JSON.stringify(after.server[name]) === JSON.stringify(was));
  for (const [name, was] of Object.entries(before.seen)) check(`closed month, the page ${name} as before`, after.seen[name] === was, after.seen[name] === was ? '' : difference(was, after.seen[name]));
  await open('stammdaten', '[data-table="shifts"]');
  await button('entfernen').click();
  await said('kommt in abgeschlossenen Monaten vor');
  check('a resting shift gets no offer to rest', await page.locator('#toast .toast-action').count() === 0);

  // ---- the dataset export and the full backup ----
  await open('fachleute/dateien', '#h-export');
  const [exported] = await Promise.all([page.waitForEvent('download'), page.locator('section[aria-labelledby="h-export"]').getByRole('button', { name: 'Datensatz exportieren', exact: true }).click()]);
  await exported.saveAs(join(work, 'datensatz.json'));
  const file = JSON.parse(readFileSync(join(work, 'datensatz.json'), 'utf8'));
  check('the dataset export is version 4 with both', file.version === 4 && file.demand[index].nextDay === true && file.shifts.find((s) => s.id === shift.id).resting === true
    && file.demand.filter((d) => 'nextDay' in d).length === 1 && file.shifts.filter((s) => 'resting' in s).length === 1, `version ${file.version}`);

  await open('fachleute/sicherung', '#backup-create');
  const makeBackup = async (name) => {
    await page.fill('#backup-password', BACKUP_PASSWORD);
    await page.fill('#backup-password-repeat', BACKUP_PASSWORD);
    const [download] = await Promise.all([page.waitForEvent('download', { timeout: 60000 }), page.click('#backup-create')]);
    await download.saveAs(join(work, name));
    await page.locator('#backup-create-status .alert').waitFor();
    return page.locator('#backup-create-status').innerText();
  };
  const made = await makeBackup('mit.dfsicherung');
  check('the backup is created', !(await page.locator('#backup-create-status .alert-error').count()), made);

  // changed after it: the rule goes, the shift wakes, the month is opened again and planned anew
  await open('stammdaten', '[data-table="demand"]');
  await ruleRow.getByRole('button', { name: /entfernen$/ }).click();
  await ruleRow.waitFor({ state: 'detached' });
  await button('wieder aktivieren').click();
  await said(`Schicht ${shift.code} ist wieder aktiv.`);
  await open('monate', '[data-reopen]');
  await page.locator(`[data-reopen="${month}"]`).click();
  await page.locator(`[data-reopen="${month}"]`).waitFor({ state: 'detached' });
  await plan('fresh');
  const other = await planState();
  check('the month is open with another plan', other.plan.status !== 'CLOSED' && JSON.stringify(other.plan.assignments) !== JSON.stringify(before.server.assignments));
  const changed = await get('/api/dataset');
  check('both are gone afterwards', changed.version === 2 && changed.demand.length === index && !changed.shifts.some((s) => s.resting), `version ${changed.version}`);

  await open('fachleute/sicherung', '#backup-create');
  await makeBackup('vorher.dfsicherung'); // the page asks for one of the data as they are before a restore
  await page.setInputFiles('#backup-file', join(work, 'mit.dfsicherung'));
  await page.fill('#backup-check-password', BACKUP_PASSWORD);
  await page.click('#backup-check');
  await page.locator('#backup-summary').waitFor({ timeout: 60000 });
  await page.check('#backup-restore-confirm');
  await page.click('#backup-restore-run');
  await page.locator('#backup-restored, #backup-restore-unknown, #backup-restore-status .alert-error').first().waitFor({ timeout: 120000 });
  check('the backup is restored', await page.locator('#backup-restored').count() === 1, await page.locator('#backup-restore-status').innerText());
  await shot('6-restored');
  await page.click('#backup-reload');
  await page.locator('#backup-create').waitFor();
  const restored = await get('/api/dataset');
  check('the restored data have the resting shift and the rule', restored.version === 4 && restored.demand[index]?.nextDay === true && restored.shifts.find((s) => s.id === shift.id).resting === true, `version ${restored.version}`);
  await open('stammdaten', '[data-table="shifts"]');
  check('and Stammdaten shows both', await shiftRow.locator('.badge').innerText() === 'ruht' && await ruleRow.locator('.badge').innerText() === 'Folgetag');
  const last = await figures();
  check('the closed month is back as it was', JSON.stringify(last.server) === JSON.stringify(before.server) && (await planState()).plan.status === 'CLOSED');
} catch (e) {
  check('the check ran to its end', false, e.message.split('\n').slice(0, 4).join(' '));
  if (SHOTS && page) await page.screenshot({ path: join(SHOTS, 'failed.png'), fullPage: true }).catch(() => {});
} finally {
  await browser.close();
  rmSync(work, { recursive: true, force: true });
}

/** The first line that differs, for the message. */
function difference(a, b) {
  const [x, y] = [a.split('\n'), b.split('\n')];
  const i = x.findIndex((line, n) => line !== y[n]);
  return `line ${i + 1}: "${x[i]}" was, "${y[i]}" is`;
}
if (failed) process.exit(1);
console.log('resting shifts and demand on the day after hold on the real server');
