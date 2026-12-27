// Navigation via Planen and its Eingaben tab.
// Playwright check of "Regeln & Gewichte" and the person page. Rules: three sections (Schwerpunkte der Planung, Gesetz und
// Betriebsvereinbarung, Erweitert collapsed with every weight); the night setting round-trips and warns in HABIT
// when the usual distribution has weight 0; a Wichtigkeit sets the group's weights to 0.5 / 1 / 2 x default, a weight
// set by hand shows "angepasst"; the law fields are locked until "Ändern"; fields the page does not know are saved
// unchanged. The save bar stays in view while scrolling, an edit marks the page unsaved and leaving it asks (dismiss
// stays, accept leaves), weights are number fields with their default and a reset to it, and a rule text takes its
// number from the parameter field. Person: before a plan "Noch kein Plan für <Monat>" without the figures of a plan,
// the hour tile "Ziel y h (Soll z h)" with the reason why they differ; then one hour tile "x h von Ziel y h (Soll z h)"
// (viewers without Ziel) and "Warum dieser Dienst?" in words, without scores.
// Demo data of the dev server (mock API, with the constraint catalogue of the backend). With an output folder as argument, it also saves screenshots of both pages.
//   npm run build && node scripts/check-rules-person.mjs [output folder]     (Chromium via `npx playwright install chromium`)
import { spawn } from 'node:child_process';
import { mkdirSync } from 'node:fs';
import { createServer } from 'node:net';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { launchBrowser } from './browser.mjs';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
const month = '2027-01';
const out = process.argv[2] ?? null;
const port = await new Promise((resolve) => {
  const s = createServer().listen(0, () => { const p = s.address().port; s.close(() => resolve(p)); });
});
const server = spawn(process.execPath, [join(root, 'scripts', 'dev-server.mjs'), String(port)], { stdio: ['ignore', 'pipe', 'inherit'] });
await new Promise((resolve) => server.stdout.on('data', (d) => { if (String(d).includes('dev server on')) resolve(); }));
const base = `http://localhost:${port}`;
if (out) mkdirSync(out, { recursive: true });

/** The quality rules of the backend catalogue (ConstraintCatalog) with their default weights. */
let failed = false;
const check = (name, ok, detail = '') => {
  console.log(`${ok ? 'ok  ' : 'FAIL'} ${name}${detail ? `: ${detail}` : ''}`);
  if (!ok) failed = true;
};

const browser = await launchBrowser();
try {
  const login = async (user) => {
    const context = await browser.newContext({ locale: 'de-DE', viewport: { width: 1600, height: 1000 }, colorScheme: 'light' });
    await context.addInitScript((m) => sessionStorage.setItem('month', m), month);
    const page = await context.newPage();
    page.on('pageerror', (e) => check('no page error', false, e.message));
    await page.goto(`${base}/login.html`);
    await page.fill('#j_username', user);
    await page.fill('#j_password', 'x');
    await Promise.all([page.waitForURL((u) => !u.pathname.endsWith('login.html')), page.click('button[type=submit]')]);
    return page;
  };
  const page = await login('planung');
  const personId = await page.evaluate(async () => {
    await fetch('/api/import/demo', { method: 'POST' });
    return (await (await fetch('/api/dataset')).json()).people[0].id;
  });

  // Person page before the month is planned: no figures of a plan, "Noch kein Plan für <Monat>", Ziel and Soll with
  // the reason why they differ
  await page.goto(`${base}/#/person/${encodeURIComponent(personId)}`);
  await page.locator('#h-hours').waitFor();
  check('before a plan: "Noch kein Plan für Jänner 2027"', (await page.textContent('#person-no-plan'))?.startsWith('Noch kein Plan für Jänner 2027'));
  const unplannedLabels = await page.locator('section[aria-labelledby="h-hours"] .kpi .label').allTextContents();
  check('before a plan: no account after, duties, load, wishes (history only) or "Warum"', await page.locator('#h-load, #h-why, #h-mix').count() === 0
    && !unplannedLabels.some((l) => /^(Stundenkonto danach|Dienste|Wünsche|Wochenschnitt)/.test(l)) && unplannedLabels.some((l) => l.startsWith('Stundenkonto vorher')),
  unplannedLabels.join(' | '));
  const unplannedTile = (await page.locator('.kpi-hours .value').textContent()).trim();
  check('before a plan: the hour tile shows Ziel and Soll only', /^Ziel \d+(,\d)? h \(Soll \d+(,\d)? h\)$/.test(unplannedTile), unplannedTile);
  const reason = (await page.textContent('#person-goal-reason')) ?? '';
  check('the reason next to a Ziel below the Soll', reason.startsWith('Ziel und Soll unterscheiden sich: ') && reason.includes('weil der Bedarf des Monats weniger Stunden braucht'), reason);

  await page.evaluate((m) => fetch(`/api/plans/${m}/solve`, { method: 'POST', headers: { 'Content-Type': 'application/json', 'If-Match': 'none' },
    body: '{"seed":1,"timeLimitSeconds":1}' }), month);
  await page.waitForTimeout(1500);

  const isPut = (r) => r.request().method() === 'PUT' && r.url().endsWith('/api/rules');
  const bar = page.locator('.save-bar');
  const save = () => bar.locator('button.btn-primary').click();
  /** The body of the PUT /api/rules that a save sends, once the page has taken the answer. */
  const putBody = async () => {
    const [response] = await Promise.all([page.waitForResponse(isPut), save()]);
    await page.waitForFunction(() => !document.querySelector('.save-bar').textContent.includes('Nicht gespeichert'));
    return response.request().postDataJSON();
  };
  const importance = (group, label) => page.locator(`.goal[data-group="${group}"] label`).filter({ hasText: new RegExp(`^${label}$`) });
  const checkedLevel = (group) => page.locator(`.goal[data-group="${group}"] .importance input:checked`).getAttribute('value');
  const nightMode = () => page.locator('input[name=nightDistribution]:checked').getAttribute('value');
  const advanced = page.locator('details#rules-advanced');
  /** Opens the rules page, loaded again from the server; with unlock, also the law fields. */
  const openRules = async (unlock = false) => {
    if (page.url().endsWith('#/regeln')) await page.reload();
    else await page.goto(`${base}/#/regeln`);
    await page.locator('#h-goals').waitFor();
    if (unlock) await page.getByRole('button', { name: 'Ändern' }).click();
  };

  // Rules saved by an older version: no night setting, and a field this version does not know.
  await page.evaluate(async () => {
    const { nightDistribution, ...old } = await (await fetch('/api/rules')).json();
    await fetch('/api/rules', { method: 'PUT', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ ...old, futureSetting: 'x' }) });
  });
  await openRules();
  check('three sections', await page.locator('#h-goals').textContent() === 'Schwerpunkte der Planung'
    && await page.locator('#h-law').textContent() === 'Gesetz und Betriebsvereinbarung' && await page.locator('#h-advanced').textContent() === 'Erweitert');
  check('Erweitert is collapsed', !(await advanced.evaluate((d) => d.open)) && !(await page.locator('.rule-row').first().isVisible()));
  check('old rules show the night setting HABIT', await nightMode() === 'HABIT');
  const levels = await Promise.all(['blocks', 'wishes', 'fairness', 'hours', 'family'].map(checkedLevel));
  check('every goal has a Wichtigkeit at normal', levels.every((l) => l === 'normal'), levels.join());
  check('no "angepasst" at default weights', await page.locator('.importance label[data-level="custom"]:visible').count() === 0);
  if (out) await page.screenshot({ path: join(out, 'rules.png') });

  // Law and works agreement: text, fields locked until "Ändern".
  const lawText = page.locator('.law-text');
  check('law values as text', (await lawText.textContent()).includes('täglich mindestens 11 Stunden'), await lawText.textContent());
  check('law fields locked', !(await page.locator('#param-minDailyRestHours').isVisible()) && !(await page.locator('#param-maxWeekHours').isVisible()));
  const change = page.getByRole('button', { name: 'Ändern' });
  check('Ändern is collapsed', await change.getAttribute('aria-expanded') === 'false');
  await change.click();
  check('Ändern unlocks the law fields', await page.locator('#param-minDailyRestHours').isEditable() && await page.locator('#param-averagingWeeks').isVisible()
    && await page.locator('#param-minFreeSundays').isVisible() && !(await lawText.isVisible()));
  check('the first law field has the focus', await page.evaluate(() => document.activeElement?.id) === 'param-minDailyRestHours');
  if (out) {
    await page.locator('#h-law').evaluate((el) => el.scrollIntoView());
    await page.screenshot({ path: join(out, 'rules-law.png') });
  }

  // Erweitert: every tunable weight with its default and reset, the night window, the rule catalogue.
  await advanced.locator('summary').click();
  // Measure only once the entire body fits inside the opened disclosure, including its bottom margin.
  await page.waitForFunction(() => {
    const details = document.querySelector('#rules-advanced');
    const body = details.querySelector('.fold-body');
    const bottom = body.getBoundingClientRect().bottom + parseFloat(getComputedStyle(body).marginBottom);
    return details.open && details.getBoundingClientRect().bottom >= bottom;
  });
  const catalogue = await page.evaluate(async () => (await (await fetch('/api/constraints')).json()));
  const tunable = catalogue.filter((c) => c.tunable).map((c) => c.id);
  const inAdvanced = await advanced.locator('input[id^="w-"]').evaluateAll((els) => els.map((e) => e.id.slice(2)));
  check('Erweitert has every weight', tunable.length > 10 && tunable.every((id) => inAdvanced.includes(id)), inAdvanced.join(' '));
  check('Erweitert has the night window', await advanced.locator('#param-nightStart').isVisible() && await advanced.locator('#param-nightMinHours').isVisible());
  check('Erweitert lists every rule', await advanced.locator('.rule-row').count() === catalogue.length);
  if (out) {
    await page.locator('#h-advanced').evaluate((el) => el.scrollIntoView());
    await page.screenshot({ path: join(out, 'rules-advanced.png') });
  }

  // The save bar stays in view at the bottom and at the top of the page.
  const inView = () => bar.evaluate((el) => { const r = el.getBoundingClientRect(); return r.top >= 0 && r.bottom <= innerHeight && r.height > 0; });
  check('rules page scrolls', await page.evaluate(() => document.scrollingElement.scrollHeight > innerHeight + 200));
  await page.evaluate(() => scrollTo(0, document.scrollingElement.scrollHeight));
  check('save bar in view at the bottom', await inView());
  await page.evaluate(() => scrollTo(0, 0));
  check('save bar in view at the top', await inView());
  check('save bar not marked unsaved at first', (await bar.textContent()).includes('Nicht gespeichert') === false);

  // Weights: number fields with their default and a reset, no sliders.
  check('no weight sliders', await page.locator('input[type=range]').count() === 0);
  const weightRow = page.locator('.rule-row:has(input[id^="w-"])').first();
  const weight = weightRow.locator('input[id^="w-"]');
  const defaultText = await weightRow.locator('.weight .muted').textContent();
  const defaultWeight = defaultText.match(/Standard (\d+)/)?.[1];
  check('weight is a number field', await weight.getAttribute('type') === 'number');
  check('weight shows its default', Boolean(defaultWeight), defaultText);
  await weight.fill(String(Number(defaultWeight) + 7));
  check('an edit marks the page unsaved', (await bar.textContent()).includes('Nicht gespeichert'), await bar.textContent());
  if (out) {
    await weightRow.evaluate((el) => el.scrollIntoView({ block: 'center' }));
    await page.screenshot({ path: join(out, 'rules-weights.png') });
  }
  await weightRow.getByRole('button', { name: /auf Standard .* zurücksetzen/ }).click();
  check('reset restores the default weight', await weight.inputValue() === defaultWeight, await weight.inputValue());

  // A rule text takes its number from the parameter field.
  const restRow = page.locator('.rule-row').filter({ hasText: 'Tägliche Ruhezeit' }).first();
  check('rest rule names the stored hours', (await restRow.textContent()).includes('mindestens 11 Stunden'), await restRow.textContent());
  await page.fill('#param-minDailyRestHours', '9.5');
  check('rest rule follows the field', (await restRow.textContent()).includes('mindestens 9,5 Stunden'), await restRow.textContent());

  // Leaving with unsaved changes asks: dismissing stays on the page, accepting leaves it.
  const dialogs = [];
  page.once('dialog', (d) => { dialogs.push(d.message()); d.dismiss(); });
  await page.click('#nav a[data-group="people"]');
  await page.waitForTimeout(300);
  check('leaving asks', dialogs.length === 1, dialogs.join());
  check('dismiss stays on the rules page', page.url().endsWith('#/regeln') && await page.locator('#h-goals').count() > 0, page.url());
  check('dismiss keeps the edit', await page.inputValue('#param-minDailyRestHours') === '9.5');
  page.once('dialog', (d) => { dialogs.push(d.message()); d.accept(); });
  await page.click('#nav a[data-group="people"]');
  await page.locator('#person-search').waitFor();
  check('accept leaves the rules page', dialogs.length === 2 && page.url().endsWith('#/person'), page.url());
  // the edit was not saved, and a page without edits leaves without asking
  await openRules();
  check('discarded edit not saved', await page.inputValue('#param-minDailyRestHours') === '11');
  page.once('dialog', (d) => { dialogs.push(d.message()); d.accept(); });
  await page.click('#nav a[data-group="plan"]');
  await page.locator('.page-tabs a[href="#/eingaben"]').click();
  await page.waitForURL((u) => u.hash === '#/eingaben');
  check('no question without edits', dialogs.length === 2);

  // Wichtigkeit: weniger / normal / mehr = 0.5 / 1 / 2 x the default weights of the group (fairness: 0.25 / 1 / 4), on save.
  await openRules();
  const defaults = Object.fromEntries(catalogue.map((c) => [c.id, c.defaultWeight]));
  await importance('blocks', 'mehr').click();
  await importance('fairness', 'weniger').click();
  check('Wichtigkeit marks the page unsaved', (await bar.textContent()).includes('Nicht gespeichert'));
  check('Wichtigkeit fills the weight fields', await page.inputValue('#w-blockLength') === String(defaults.blockLength * 2), await page.inputValue('#w-blockLength'));
  const first = await putBody();
  const w = first.weights;
  check('mehr doubles the group weights', w.blockLength === defaults.blockLength * 2 && w.isolatedDayOff === defaults.isolatedDayOff * 2, JSON.stringify(w));
  check('weniger quarters the fairness weights', ['fairNights', 'fairWeekends', 'fairHolidays', 'fairUnpopular'].every((id) => w[id] === Math.round(defaults[id] * 0.25)), JSON.stringify(w));
  check('other weights keep their default', ['targetHours', 'wishes', 'family', 'shiftMix', 'forwardRotation'].every((id) => w[id] === defaults[id]), JSON.stringify(w));
  check('old rules save HABIT', first.nightDistribution === 'HABIT', first.nightDistribution);
  check('unknown fields saved unchanged', first.futureSetting === 'x', JSON.stringify(first).slice(0, 200));
  await openRules();
  check('levels shown after loading', await checkedLevel('blocks') === 'more' && await checkedLevel('fairness') === 'less' && await checkedLevel('hours') === 'normal');
  await importance('fairness', 'mehr').click();
  const more = (await putBody()).weights;
  check('mehr quadruples the fairness weights', ['fairNights', 'fairWeekends', 'fairHolidays', 'fairUnpopular'].every((id) => more[id] === defaults[id] * 4), JSON.stringify(more));
  await openRules();
  check('fairness mehr shown after loading', await checkedLevel('fairness') === 'more');
  await importance('blocks', 'normal').click();
  await importance('fairness', 'normal').click();
  const normal = (await putBody()).weights;
  check('normal restores the defaults', ['blockLength', 'isolatedDayOff', 'fairNights', 'fairUnpopular'].every((id) => normal[id] === defaults[id]), JSON.stringify(normal));

  // A weight set by hand shows "angepasst"; choosing a level overwrites it.
  await advanced.locator('summary').click();
  await page.fill('#w-wishes', String(defaults.wishes + 50));
  const custom = page.locator('.goal[data-group="wishes"] label[data-level="custom"]');
  check('a hand-set weight shows angepasst', await custom.isVisible() && await checkedLevel('wishes') === 'custom');
  if (out) {
    await page.locator('.goal[data-group="wishes"]').evaluate((el) => el.scrollIntoView({ block: 'center' }));
    await page.screenshot({ path: join(out, 'rules-custom.png') });
  }
  check('angepasst is saved as set', (await putBody()).weights.wishes === defaults.wishes + 50);
  await openRules();
  check('angepasst after loading', await checkedLevel('wishes') === 'custom');
  await importance('wishes', 'mehr').click();
  check('a level overwrites the hand-set weight', await page.inputValue('#w-wishes') === String(defaults.wishes * 2) && !(await custom.isVisible()));
  await importance('wishes', 'normal').click();

  // The night setting round-trips; HABIT with weight 0 for the usual distribution warns.
  const warning = page.locator('.goal .alert');
  check('no night warning at first', await warning.count() === 0);
  await advanced.locator('summary').click();
  await page.fill('#w-shiftMix', '0');
  check('weight 0 in HABIT warns', await warning.count() === 1 && (await warning.textContent()).includes('keine Regel für Nachtdienste'));
  if (out) {
    await page.evaluate(() => scrollTo(0, 0));
    await page.screenshot({ path: join(out, 'rules-night-warning.png') });
  }
  await page.getByLabel('Gleichmäßig: Nachtdienste fair auf alle verteilen').check();
  check('no warning in EVEN', await warning.count() === 0);
  check('the months of the night share are hidden in EVEN', !(await page.locator('#param-nightMixMonths').isVisible()));
  const even = await putBody();
  check('the night setting is saved', even.nightDistribution === 'EVEN' && even.weights.shiftMix === 0, even.nightDistribution);
  await openRules();
  check('the night setting is loaded', await nightMode() === 'EVEN');
  await page.getByLabel('Wie bisher: jede Person behält ihren gewohnten Nachtanteil').check();
  check('back to HABIT warns again', await warning.isVisible());
  check('the months of the night share are back in HABIT', await page.locator('#param-nightMixMonths').isVisible());
  await advanced.locator('summary').click();
  await page.locator('.rule-row:has(#w-shiftMix)').getByRole('button', { name: /zurücksetzen/ }).click();
  check('reset of the weight ends the warning', await warning.count() === 0);
  check('HABIT is saved', (await putBody()).nightDistribution === 'HABIT');
  check('a second save from the same page takes the new revision', (await putBody()).nightDistribution === 'HABIT');

  // Someone else saves meanwhile: the save conflicts, the page reads the rules anew and keeps only its own change.
  await openRules();
  await page.getByLabel('Gleichmäßig: Nachtdienste fair auf alle verteilen').check();
  await page.evaluate(async () => {
    const other = await (await fetch('/api/rules')).json();
    await fetch('/api/rules', { method: 'PUT', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ ...other, minDailyRestHours: 12 }) });
  });
  await page.evaluate(() => { document.getElementById('toast').hidden = true; }); // a note of an earlier save
  const [conflicted] = await Promise.all([page.waitForResponse(isPut), save()]);
  await page.locator('#toast', { hasText: 'Jemand anderer hat die Regeln inzwischen gespeichert' }).waitFor();
  check('a save on an older revision conflicts', conflicted.status() === 409);
  check('after the conflict the own change is still there and unsaved', await nightMode() === 'EVEN'
    && (await bar.textContent()).includes('Nicht gespeichert'));
  const merged = await putBody();
  check('saved again: the own change on top of the other one', merged.nightDistribution === 'EVEN' && merged.minDailyRestHours === 12,
    JSON.stringify([merged.nightDistribution, merged.minDailyRestHours]));
  // a change back to the value first read, after a save from the same page, is an own change as well
  await page.getByLabel('Wie bisher: jede Person behält ihren gewohnten Nachtanteil').check();
  await page.evaluate(async () => {
    const other = await (await fetch('/api/rules')).json();
    await fetch('/api/rules', { method: 'PUT', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ ...other, minDailyRestHours: 11 }) });
  });
  await page.evaluate(() => { document.getElementById('toast').hidden = true; }); // a note of an earlier save
  await Promise.all([page.waitForResponse(isPut), save()]);
  await page.locator('#toast', { hasText: 'Jemand anderer hat die Regeln inzwischen gespeichert' }).waitFor();
  check('after a save and a conflict the change back is kept', await nightMode() === 'HABIT', await nightMode());
  check('and saved again', (await putBody()).nightDistribution === 'HABIT');
  // the rules cannot be read anew after a conflict: the form and the own change stay, with a note
  await page.getByLabel('Gleichmäßig: Nachtdienste fair auf alle verteilen').check();
  await page.evaluate(async () => {
    const other = await (await fetch('/api/rules')).json();
    await fetch('/api/rules', { method: 'PUT', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ ...other, minDailyRestHours: 12 }) });
  });
  const failRead = (route) => (route.request().method() === 'GET' ? route.fulfill({ status: 500, contentType: 'application/json',
    body: '{"message":"Serverfehler"}' }) : route.continue());
  await page.route('**/api/rules', failRead);
  await page.evaluate(() => { document.getElementById('toast').hidden = true; }); // a note of an earlier save
  await Promise.all([page.waitForResponse(isPut), save()]);
  await page.locator('#toast', { hasText: 'konnten nicht neu gelesen werden' }).waitFor({ timeout: 5000 }).catch(() => {});
  await page.unroute('**/api/rules', failRead);
  check('a failed read after a conflict keeps the form and the own change', await page.locator('#h-goals').count() === 1
    && await nightMode() === 'EVEN' && (await bar.textContent()).includes('Nicht gespeichert'));
  check('and says so', (await page.locator('#toast').textContent()).includes('konnten nicht neu gelesen werden'),
    await page.locator('#toast').textContent());
  await page.evaluate(() => { document.getElementById('toast').hidden = true; }); // a note of an earlier save
  await Promise.all([page.waitForResponse(isPut), save()]);
  await page.locator('#toast', { hasText: 'Jemand anderer hat die Regeln inzwischen gespeichert' }).waitFor();
  const afterFailure = await putBody();
  check('saved after the failed read: the own change on top of the other one', afterFailure.nightDistribution === 'EVEN'
    && afterFailure.minDailyRestHours === 12, JSON.stringify([afterFailure.nightDistribution, afterFailure.minDailyRestHours]));
  // an edit while the rules are read anew after a conflict is kept as well
  await page.evaluate(async () => {
    const other = await (await fetch('/api/rules')).json();
    await fetch('/api/rules', { method: 'PUT', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ ...other, minDailyRestHours: 11 }) });
  });
  let releaseRead;
  const held = new Promise((resolve) => { releaseRead = resolve; });
  const slowRead = async (route) => { if (route.request().method() === 'GET') await held; await route.continue(); };
  await page.route('**/api/rules', slowRead);
  await page.evaluate(() => { document.getElementById('toast').hidden = true; }); // a note of an earlier save
  await Promise.all([page.waitForResponse(isPut), save()]);
  await page.getByLabel('Wie bisher: jede Person behält ihren gewohnten Nachtanteil').check();
  releaseRead();
  await page.locator('#toast', { hasText: 'Jemand anderer hat die Regeln inzwischen gespeichert' }).waitFor();
  await page.unroute('**/api/rules', slowRead);
  check('an edit while reading anew is kept', await nightMode() === 'HABIT', await nightMode());
  check('and saved', (await putBody()).nightDistribution === 'HABIT');
  await page.evaluate(async () => {
    const now = await (await fetch('/api/rules')).json();
    await fetch('/api/rules', { method: 'PUT', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ ...now, minDailyRestHours: 11, nightDistribution: 'HABIT' }) });
  });
  await openRules();

  // Day and night: free days around nights, night blocks and the months of the usual night share in the goals, the
  // thoroughness under Erweitert; rules saved before them show the defaults and save what is set.
  await openRules();
  const nightsGoal = page.locator('.goal[data-group="nights"]');
  check('the goal Wechsel zwischen Tag und Nacht is shown', (await nightsGoal.textContent()).includes('Wechsel zwischen Tag und Nacht'));
  const fields = { nightRestDays: '2', dayToNightDays: '0', nightBlockMin: '2', nightBlockMax: '4', nightMixMonths: '3' };
  for (const [key, value] of Object.entries(fields)) {
    check(`${key} shows its default`, await page.inputValue(`#param-${key}`) === value, await page.inputValue(`#param-${key}`));
  }
  check('free days after nights at most 4', await page.getAttribute('#param-nightRestDays', 'max') === '4');
  check('the switch rules have a Wichtigkeit', await importance('nights', 'mehr').count() === 1);
  await advanced.locator('summary').click();
  check('Gründlichkeit normal by default', await page.inputValue('#param-thoroughness') === 'NORMAL');
  const thoroughHelp = await page.locator('.field:has(#param-thoroughness) .info, .field:has(#param-thoroughness) button').count();
  check('Gründlichkeit has a help', thoroughHelp > 0);
  const thoroughLevels = await page.locator('#param-thoroughness option').evaluateAll((os) => os.map((o) => `${o.value}=${o.textContent}`));
  check('Gründlichkeit has four levels, sehr gründlich last', thoroughLevels.join() === 'FAST=schnell,NORMAL=normal,THOROUGH=gründlich,VERY_THOROUGH=sehr gründlich', thoroughLevels.join());
  await page.selectOption('#param-thoroughness', 'THOROUGH');
  await page.fill('#param-nightRestDays', '3');
  await page.fill('#param-nightMixMonths', '1');
  await importance('nights', 'mehr').click();
  const nightBody = await putBody();
  check('the night settings are saved', nightBody.thoroughness === 'THOROUGH' && nightBody.nightRestDays === 3 && nightBody.nightMixMonths === 1
    && nightBody.dayToNightDays === 0 && nightBody.nightBlockMax === 4, JSON.stringify(nightBody).slice(0, 300));
  check('mehr doubles the switch weights', nightBody.weights.dayNightSwitch === defaults.dayNightSwitch * 2
    && nightBody.weights.dayNightSwitches === defaults.dayNightSwitches * 2 && nightBody.weights.nightBlock === defaults.nightBlock * 2, JSON.stringify(nightBody.weights));
  const describedRow = page.locator('.rule-row').filter({ hasText: 'Abstand zwischen Tag und Nacht' }).first();
  await openRules();
  await advanced.locator('summary').click();
  check('the rule text names the stored free days', (await describedRow.textContent()).includes('3 freie Tage'), await describedRow.textContent());
  await importance('nights', 'normal').click();
  await page.selectOption('#param-thoroughness', 'NORMAL');
  await page.fill('#param-nightRestDays', '2');
  await page.fill('#param-nightMixMonths', '3');
  await putBody();

  // An edit made while a save is under way stays unsaved.
  await openRules(true);
  await page.route('**/api/rules', async (route) => {
    if (route.request().method() === 'PUT') await new Promise((r) => setTimeout(r, 500));
    await route.continue();
  });
  await page.fill('#param-minDailyRestHours', '12');
  const slowSave = page.waitForResponse(isPut);
  await save();
  await page.fill('#param-minDailyRestHours', '13');
  await slowSave;
  await page.waitForTimeout(100);
  check('an edit during the save stays unsaved', (await bar.textContent()).includes('Nicht gespeichert'));
  await page.unroute('**/api/rules');
  // after saving there is nothing to ask either
  await page.fill('#param-minDailyRestHours', '11');
  await Promise.all([page.waitForResponse(isPut), save()]);
  await page.waitForTimeout(100);
  check('saving clears the note', !(await bar.textContent()).includes('Nicht gespeichert'));
  await page.click('#nav a[data-group="plan"]');
  await page.locator('.page-tabs a[href="#/eingaben"]').click();
  await page.waitForURL((u) => u.hash === '#/eingaben');
  check('no question after saving', dialogs.length === 2, dialogs.join(' | '));

  // The account: balanced by the end of the half-year by default, the minus rest dropped; the fixed share is the other choice
  await openRules();
  check('account balancing by the end of the half-year by default', await page.inputValue('#param-accountBalancing') === 'PERIOD_END'
    && !(await page.isChecked('#param-carryMinusRest')));
  await page.selectOption('#param-accountBalancing', 'MONTHLY_SHARE');
  await page.check('#param-carryMinusRest');
  const [balancingPut] = await Promise.all([page.waitForResponse(isPut), save()]);
  const sent = balancingPut.request().postDataJSON();
  check('the balancing and the minus rest are saved', sent.accountBalancing === 'MONTHLY_SHARE' && sent.carryMinusRest === true, JSON.stringify(sent));
  await page.selectOption('#param-accountBalancing', 'PERIOD_END');
  await page.uncheck('#param-carryMinusRest');
  await Promise.all([page.waitForResponse(isPut), save()]);
  // 24 and 31 December: off by default (law text); under "Ändern" a month, saved as "YYYY-MM"; emptied, off again
  await openRules();
  const lawLines = async () => (await page.locator('.law-text').textContent()) ?? '';
  check('24 and 31 December: off by default in the law text', (await lawLines()).includes('24. und 31. Dezember: wie andere Tage'), await lawLines());
  await page.getByRole('button', { name: 'Ändern' }).click();
  const fromMonth = page.locator('#param-christmasEveNewYearsEveFrom');
  check('24 and 31 December: an empty month field, not required', await fromMonth.count() === 1 && await fromMonth.inputValue() === ''
    && !(await fromMonth.evaluate((x) => x.required)));
  if (await fromMonth.count()) {
    await fromMonth.fill('2027-12');
    const [onPut] = await Promise.all([page.waitForResponse(isPut), save()]);
    check('24 and 31 December: the month is saved', onPut.request().postDataJSON().christmasEveNewYearsEveFrom === '2027-12', JSON.stringify(onPut.request().postDataJSON()));
    await openRules();
    check('24 and 31 December: the law text names the month', (await lawLines()).includes('ab Dezember 2027'), await lawLines());
    await openRules(true);
    await fromMonth.fill('');
    const [offPut] = await Promise.all([page.waitForResponse(isPut), save()]);
    check('24 and 31 December: emptied, saved as off', offPut.request().postDataJSON().christmasEveNewYearsEveFrom == null);
  }

  // the closed balance, the rest and a day without the replaced duty on the person page; the rest on Prüfen
  await page.goto(`${base}/#/person/P0001`);
  await page.locator('#h-why').waitFor();
  const labels = await page.locator('.kpi .label').allTextContents();
  check('the closed balance of the previous half-year and the rest are shown', labels.some((l) => l.startsWith('Abgerechnet Ende Vorhalbjahr'))
    && labels.some((l) => l.startsWith('Rest im Monat')), labels.join(' | '));
  check('a day credited without the replaced duty is named', (await page.textContent('#person-credit-fallback'))?.includes('1 Abwesenheitstag ohne Angabe zum ersetzten Dienst'));
  await page.goto(`${base}/#/pruefen`);
  await page.locator('#check-account').waitFor({ state: 'attached' });
  check('Prüfen lists the account rest with the cap', (await page.textContent('#check-account'))?.includes('6,5 h fehlen, das Ziel ist schon bei der Obergrenze von 184,8 h'),
    await page.textContent('#check-account'));
  // days of an absence crediting an open day off for 24 or 31 December, with none open: a note on Prüfen, no violation
  check('no note on days off without an open amount while there are none', await page.locator('#check-free-days').count() === 0);
  const analysisPath = (u) => u.pathname === `/api/plans/${month}/analysis`;
  await page.route(analysisPath, async (route) => {
    const j = await (await route.fetch()).json();
    // the first person both kinds of days, the second only a day off in the month the day off was earned in
    await route.fulfill({ json: { ...j, people: j.people.map((x, i) => (i === 0 ? { ...x, freeDaysWithoutHours: 2, freeDaysEarnedInMonth: 1 }
      : i === 1 ? { ...x, freeDaysEarnedInMonth: 3 } : x)) } });
  });
  await page.reload();
  await page.locator('#check-account').waitFor({ state: 'attached' });
  const freeNote = (await page.locator('#check-free-days').count()) ? await page.textContent('#check-free-days') : '';
  const freeItems = await page.locator('#check-free-days li').allTextContents();
  check('Prüfen notes days off without an open amount, credited with 0 h', freeNote.includes('2 Abwesenheitstage ohne offenen Ersatztag, gutgeschrieben 0 h')
    && freeNote.includes('Kein Regelverstoß'), freeNote);
  check('Prüfen names the reason for a day off in the month it was earned', freeItems.length === 2
    && freeItems[0].includes('2 Abwesenheitstage ohne offenen Ersatztag') && freeItems[0].includes('1 Abwesenheitstag im selben Monat erworben, ab dem Folgemonat eintragbar')
    && freeItems[1].includes('3 Abwesenheitstage im selben Monat erworben, ab dem Folgemonat eintragbar') && !freeItems[1].includes('ohne offenen'), freeItems.join(' | '));
  check('the account rest and the days off for 24 and 31 December are both notes: in the closed fold, the account first, each a sub-heading',
    await page.locator('#check-notes:not([open]) > .fold-body > #check-account + #check-free-days').count() === 1
    && await page.locator('#main #check-free-days').count() === 1 && await page.locator('#check-free-days > h3, #check-account > h3').count() === 2);
  await page.unroute(analysisPath);

  // the hours of duties on 24 and 31 December: a tile only while the setting applies to the month (the field is there)
  await page.goto(`${base}/#/person/${encodeURIComponent(personId)}`);
  await page.locator('#h-why').waitFor();
  const freeLabel = page.locator('.kpi .label').filter({ hasText: /^Ersatz 24\.\/31\.12\.(?! offen)/ });
  check('no tile for 24 and 31 December while the setting is off', await freeLabel.count() === 0);
  const personPath = (u) => u.pathname === `/api/plans/${month}/people/${encodeURIComponent(personId)}`;
  await page.route(personPath, async (route) => {
    const j = await (await route.fetch()).json();
    await route.fulfill({ json: { ...j, stats: { ...j.stats, freeDayHoursEarned: 12, freeDaysOpenAfter: [{ date: '2026-12-24', hours: 12 }, { date: '2026-12-31', hours: 7.5 }] } } });
  });
  await page.reload();
  await page.locator('#h-why').waitFor();
  const freeValue = (await freeLabel.count()) ? (await freeLabel.locator('xpath=..').locator('.value').textContent()).trim() : '';
  check('the hours of 24 and 31 December as a tile', freeValue === '12,0 h', freeValue);
  const openLabel = page.locator('.kpi .label').filter({ hasText: /^Ersatz 24\.\/31\.12\. offen/ });
  const openValue = (await openLabel.count()) ? (await openLabel.locator('xpath=..').locator('.value').textContent()).trim() : '';
  check('the open days off of 24 and 31 December with their day', openValue === '12 h vom 24.12.2026, 7,5 h vom 31.12.2026', openValue);
  await page.unroute(personPath);

  // Person page: one hour tile, no scores in "Warum dieser Dienst?".
  await page.goto(`${base}/#/person/${encodeURIComponent(personId)}`);
  await page.locator('#h-why').waitFor();
  const tiles = page.locator('.kpi .value').filter({ hasText: /Soll|Ziel/ });
  check('one hour tile with Soll and Ziel', await tiles.count() === 1, String(await tiles.count()));
  const tile = (await tiles.first().textContent()).trim();
  check('hour tile format', /^\d+(,\d)? h \(davon \d+(,\d)? h angerechnet\) von Ziel \d+(,\d)? h \(Soll \d+(,\d)? h\)$/.test(tile), tile);
  // the first figure is what the rule compares with the Ziel: planned plus credited hours
  const stats = await page.evaluate(async ([m, id]) => (await (await fetch(`/api/plans/${m}/people/${encodeURIComponent(id)}`)).json()).stats, [month, personId]);
  const num = (v) => v.toLocaleString('de-AT', { minimumFractionDigits: 1, maximumFractionDigits: 1 });
  check('hour tile: planned plus credited, then credited', tile.startsWith(`${num(stats.plannedHours + stats.creditedHours)} h (davon ${num(stats.creditedHours)} h angerechnet)`),
    `${tile} / ${stats.plannedHours} + ${stats.creditedHours}`);
  check('no separate tile for credited hours', await page.locator('.kpi .label').filter({ hasText: /^Angerechnet/ }).count() === 0);
  check('no tile is labelled Soll or Ziel', await page.locator('.kpi .label').filter({ hasText: /^(Soll|Ziel)/ }).count() === 0);
  const info = page.getByRole('button', { name: 'Was bedeuten Soll und Ziel?' });
  await info.click();
  check('the explanation opens by keyboard or click', await info.getAttribute('aria-expanded') === 'true' && await page.locator('#hours-help').isVisible());
  const why = page.locator('section[aria-labelledby="h-why"]');
  const whyText = await why.textContent();
  check('hits are listed', await why.locator('.hit').count() > 0);
  check('no raw score strings', !/-?\d+hard\//.test(whyText) && !whyText.includes('Summe'), whyText.slice(0, 200));
  const effects = await why.locator('.hit > span:last-child').allTextContents();
  check('hits show words, not numbers', effects.every((x) => /^(Verstoß|Nachteil|Vorteil|)$/.test(x.trim())), effects.join('|'));
  const summaries = await why.locator('h3 .muted').allTextContents();
  check('each day is summed up in words', summaries.length > 0 && summaries.every((x) => /^\((verletzt keine Regel|\d+ Regelverstö)/.test(x)), summaries.slice(0, 3).join('|'));
  if (out) {
    await page.evaluate(() => { document.getElementById('toast').hidden = true; }); // the note of the save above
    await page.screenshot({ path: join(out, 'person-full.png'), fullPage: true });
    await page.locator('#h-hours').evaluate((el) => el.scrollIntoView());
    await page.screenshot({ path: join(out, 'person.png') });
  }
  // a day under "Warum dieser Dienst?" links to the person's cell in the Dienstplan
  const dayLink = why.locator('h3 a[href^="#/plan/"]').first();
  const dayTarget = decodeURIComponent((await dayLink.getAttribute('href')).replace('#/plan/', '')).split('/').join('|');
  await dayLink.click();
  await page.waitForFunction((key) => document.activeElement?.dataset?.cell === key, dayTarget, { timeout: 10000 }).catch(() => {});
  check('person page: a day opens the Dienstplan on that cell', await page.evaluate(() => document.activeElement?.dataset?.cell) === dayTarget, dayTarget);
  await page.goBack();
  await page.locator('#h-why').waitFor();

  // Viewers get no goal: the tile shows only Soll.
  const viewer = await login('ansicht');
  await viewer.goto(`${base}/#/person/${encodeURIComponent(personId)}`);
  await viewer.locator('#h-hours').waitFor();
  const viewerTile = (await viewer.locator('.kpi-hours .value').textContent()).trim();
  check('viewer hour tile without Ziel', /^\d+(,\d)? h \(Soll \d+(,\d)? h\)$/.test(viewerTile), viewerTile);
  // Viewers have no rules page: its address shows the Dienstplan.
  await viewer.goto(`${base}/#/regeln`);
  await viewer.locator('#main h1').waitFor();
  check('viewer without rules page', viewer.url().endsWith('#/plan') && await viewer.locator('#h-goals').count() === 0, viewer.url());
} finally {
  await browser.close();
  server.kill();
}
if (failed) process.exit(1);
console.log('rules and person page checked');
