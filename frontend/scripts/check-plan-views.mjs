// Playwright check of the header and status line of "Dienstplan" (#/plan) and "Plan nach Funktion" (#/funktionen):
// Planen and Stopp in one row, Plan fixieren and Fixierungen lösen in the menu Plan, the line of own planning values, the
// Ausgeben page (one-shot printing, exports, closing and reopening under Ausgeben → Monate), the legend popover, the
// coloured headline with one verdict and one number without the raw score; on Prüfen the score in words, the figures
// that are no errors said so and the rule chips with their list; the sticky gap rows, the checklist before closing the
// month with its second confirm and what follows, and what viewers see (no chips). "Planen" with duties asks how (gaps
// only once the plan was exported). For the sick note: "Abwesenheit eintragen" in a cell removes the duty, the gap
// lists who can take it, the toast undoes it, a fixed duty is named before; "Plan fixieren" pins every duty and
// compensatory rest day but no free day, the link to the first conflict or gap scrolls the grid to it, and the list of
// who could take a gap says what a click does and the hours with their meaning. "Tauschen" by keyboard: both cells in
// one step, one undo, Escape, a pick that cannot be swapped, a cell changed meanwhile. A second open page refreshes on
// its own every 30 s while visible, not while a popover is open, the tab is hidden or after 15 minutes without input.
// The timeline (#/zeitachse) stays readable with the style sheets as a browser without color-mix() reads them.
// Demo data of the dev server (mock API).
//   npm run build && node scripts/check-plan-views.mjs     (Chromium via `npx playwright install chromium`)
import { spawn } from 'node:child_process';
import { createServer } from 'node:net';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { launchBrowser } from './browser.mjs';
import { openDuties } from '../src/lib/plan-status.js';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
const month = '2027-01';
const hitsPath = `/api/plans/${month}/hits`;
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

async function login(user) {
  const context = await browser.newContext({ locale: 'de-DE', viewport: { width: 1280, height: 900 } });
  await context.addInitScript((m) => sessionStorage.setItem('month', m), month);
  const page = await context.newPage();
  // the month of this check (2027-01) must not have begun: "Planen" asks with another default once it has
  await page.clock.setFixedTime(new Date('2026-12-15T12:00:00'));
  await page.addInitScript(() => {
    window.printCalls = 0;
    window.print = () => {
      window.printCalls++;
      window.printReady = document.querySelectorAll('.print-only table').length === 2;
    };
  });
  page.on('pageerror', (e) => check(`${user}: no page error`, false, e.message));
  await page.goto(`${base}/login.html`);
  await page.fill('#j_username', user);
  await page.fill('#j_password', 'x');
  await Promise.all([page.waitForURL((u) => !u.pathname.endsWith('login.html')), page.click('button[type=submit]')]);
  return page;
}

async function open(page, view) {
  // the same address again only changes nothing in the page: load it anew, so that it shows what the server has now
  if (page.url() === `${base}/#/${view}`) await page.reload();
  else await page.goto(`${base}/#/${view}`);
  await page.locator('.roster-wrap table').waitFor();
}

const api = (page, path, init) => page.evaluate(async ([p, i]) => {
  const res = await fetch(p, i);
  return res.status === 204 ? null : res.json();
}, [path, init]);

const legendOpen = (page) => page.locator('.legend-popover').count().then((n) => n > 0);

/** Top of an element relative to the visible area of the grid below the day header. */
const belowHeader = (page, selector) => page.evaluate((sel) => {
  const wrap = document.querySelector('.roster-wrap');
  const el = document.querySelector(sel);
  const r = el.getBoundingClientRect();
  const hit = document.elementFromPoint(r.left + Math.min(20, r.width / 2), r.top + r.height / 2);
  return { offset: r.top - (wrap.getBoundingClientRect().top + wrap.clientTop + wrap.querySelector('thead').getBoundingClientRect().height),
    position: getComputedStyle(el).position, onTop: Boolean(hit && el.closest('tr').contains(hit)), scrolled: wrap.scrollTop };
}, selector);

try {
  const page = await login('planung');
  await page.evaluate(async (m) => {
    await fetch('/api/import/demo', { method: 'POST' });
    await fetch(`/api/plans/${m}/solve`, { method: 'POST', headers: { 'Content-Type': 'application/json', 'If-Match': 'none' }, body: '{"seed":1,"timeLimitSeconds":1}' });
  }, month);
  await page.waitForTimeout(1500);
  await open(page, 'plan');

  // header: Planen and Stopp in one row; fixing the whole plan in the menu Plan next to them; the planning values are
  // set under Einstellungen → Für Fachleute → Planung, not here
  const planMenu = page.locator('button[aria-controls="plan-menu"]');
  check('no Erweitert, no solver options, no "Neu beginnen" on the Dienstplan', await page.locator('details.advanced').count() === 0
    && await page.locator('#seed, #limit, #move-limit, #cold-start').count() === 0);
  check('the menu Plan, closed', await planMenu.innerText() === 'Plan ▾' && await planMenu.getAttribute('aria-expanded') === 'false'
    && await page.locator('#plan-menu').isHidden());
  await planMenu.click();
  check('the menu Plan holds Plan fixieren and Fixierungen lösen, the first one focused',
    (await page.locator('#plan-menu button').allTextContents()).join('|') === 'Plan fixieren|Fixierungen lösen'
    && await page.locator('#plan-menu button').first().evaluate((b) => b === document.activeElement));
  await page.keyboard.press('ArrowDown');
  check('the arrow keys move in the menu', await page.locator('#plan-menu button').nth(1).evaluate((b) => b === document.activeElement));
  await page.keyboard.press('Escape');
  check('Escape closes the menu, the focus back on Plan', await page.locator('#plan-menu').isHidden()
    && await planMenu.evaluate((b) => b === document.activeElement) && await planMenu.getAttribute('aria-expanded') === 'false');
  check('no own planning values: no line', await page.locator('#planning-values p').count() === 0);
  const tops = await Promise.all(['Planen', 'Stopp'].map(async (name) => (await page.getByRole('button', { name, exact: true }).boundingBox()).y));
  check('Planen and Stopp in one row', tops[0] === tops[1], tops.join(', '));

  // Output is a page, reached from the plan and the main menu.
  check('planner: Ausgeben link, no output menu or closing button',
    await page.locator('#main a.btn-secondary[href="#/ausgeben"]').count() === 1
    && await page.locator('#output-menu, [aria-controls="output-menu"]').count() === 0
    && await page.getByRole('button', { name: 'Monat abschließen' }).count() === 0);
  await page.locator('#nav a[data-group="output"]').click();
  await page.getByRole('heading', { name: 'Ausgeben Jänner 2027', exact: true }).waitFor();
  check('Ausgeben menu opens the output page', page.url().endsWith('#/ausgeben'));
  check('output shows the month picker and its guide section',
    await page.locator('.month-picker').isVisible()
    && await page.locator('#main h1 + .page-intro a').getAttribute('href') === '#/anleitung/plan-bearbeiten/ausgeben');
  check('output tabs Ausgeben and Monate',
    (await page.locator('.page-tabs a').allTextContents()).join('|') === 'Ausgeben|Monate');
  check('output page has three parts',
    (await page.locator('#main h2').allTextContents()).join('|') === 'Drucken|Export|Monat abschließen');
  const parts = await page.evaluate(() => {
    const box = (el) => el.getBoundingClientRect();
    const sections = [...document.querySelectorAll('#main section')];
    const fieldset = box(sections[0].querySelector('fieldset'));
    return { cards: sections.every((x) => getComputedStyle(x).borderTopStyle === 'solid'),
      fieldset: Math.round(fieldset.width), section: Math.round(box(sections[0]).width),
      gaps: sections.slice(1).map((x, i) => Math.round(box(x).top - box(sections[i]).bottom)),
      printGap: Math.round(box(sections[0]).bottom - box(sections[0].querySelector('button[data-print]')).bottom) };
  });
  check('output parts are cards apart from each other, the view choice as wide as its options', parts.cards
    && parts.fieldset < parts.section / 2 && parts.gaps.every((g) => g >= 12) && parts.printGap >= 8, JSON.stringify(parts));
  check('output actions (planner)', (await page.locator('#main button').allTextContents()).join('|')
    === 'Drucken|Export XLSX|Export CSV|Export JSON|Monat abschließen …');
  check('default print view is Nach Personen',
    await page.getByRole('radio', { name: 'Nach Personen', exact: true }).isChecked());
  await page.getByRole('radio', { name: 'Nach Personen', exact: true }).focus();
  await page.keyboard.press('ArrowRight');
  check('keyboard selects Funktionen', await page.getByRole('radio', { name: 'Funktionen', exact: true }).isChecked());
  await page.keyboard.press('Tab');
  check('Tab reaches Drucken', await page.getByRole('button', { name: 'Drucken', exact: true })
    .evaluate((button) => button === document.activeElement));
  check('Drucken keeps data-print', await page.locator('button[data-print]').textContent() === 'Drucken');
  await page.keyboard.press('Enter');
  await page.waitForFunction(() => location.hash === '#/funktionen' && window.printCalls === 1);
  check('Funktionen printed once after rendering', await page.evaluate(() => window.printReady)
    && await page.evaluate(() => sessionStorage.getItem('print-on-open')) === null);
  await page.selectOption('#fn-names', 'full');
  check('redrawing does not print again', await page.evaluate(() => window.printCalls) === 1);
  await page.reload();
  await page.locator('.roster-wrap table').waitFor();
  check('reloading does not print again', await page.evaluate(() => window.printCalls) === 0);
  // the search of the Dienstplan stays for its print from Ausgeben, as when printing on the Dienstplan itself
  await page.goto(`${base}/#/plan`);
  await page.locator('.roster-wrap table').waitFor();
  const term = (await page.locator('.roster-wrap tbody tr:not(.gap-row):not(.group) th.person a').first().innerText()).trim()
    .split(/\s+/)[0];
  await page.fill('#search', term);
  const rows = page.locator('.roster-wrap tbody tr:not(.gap-row):not(.group)');
  const shownRows = await rows.count();
  await page.locator('#main a[href="#/ausgeben"]').click();
  const filterNote = page.locator('#output-filter');
  await filterNote.waitFor();
  check('Ausgeben says that the Dienstplan prints filtered', (await filterNote.innerText()).includes(`Suche „${term}“`)
    && await filterNote.getByRole('button', { name: 'Filter lösen', exact: true }).isVisible(), await filterNote.innerText());
  await page.getByRole('radio', { name: 'Funktionen', exact: true }).check();
  check('no filter note for the print of Funktionen', await filterNote.isHidden());
  await page.getByRole('radio', { name: 'Nach Personen', exact: true }).check();
  await page.getByRole('button', { name: 'Drucken', exact: true }).click();
  await page.waitForFunction(() => location.hash === '#/plan' && window.printCalls === 1);
  check('Nach Personen prints the roster once', await page.evaluate(() => window.printReady)
    && await page.evaluate(() => sessionStorage.getItem('print-on-open')) === null);
  check('the print from Ausgeben keeps the search of the Dienstplan', await page.locator('#search').inputValue() === term
    && await rows.count() === shownRows, `${term}: ${shownRows}`);
  const printHead = await page.locator('.print-header').textContent();
  check('the header of a filtered print names the filter', printHead.endsWith(`· gefiltert: Suche „${term}“`), printHead);
  await page.locator('#main a[href="#/ausgeben"]').click();
  await filterNote.getByRole('button', { name: 'Filter lösen', exact: true }).click();
  check('Filter lösen: the note is gone', await filterNote.isHidden());
  await page.getByRole('button', { name: 'Drucken', exact: true }).click();
  await page.waitForFunction(() => location.hash === '#/plan' && window.printCalls === 2);
  check('after Filter lösen the print shows all rows', await page.locator('#search').inputValue() === ''
    && await rows.count() > shownRows && !(await page.locator('.print-header').textContent()).includes('gefiltert'));
  // opened while a planning runs: export and closing unlock once it has ended, without opening the page again
  let solvingAnswers = 2;
  await page.route(`**/api/plans/${month}`, async (route) => {
    if (route.request().method() !== 'GET' || solvingAnswers <= 0) return route.continue();
    solvingAnswers--;
    const body = await (await route.fetch()).json();
    return route.fulfill({ json: { ...body, solving: true } });
  });
  await page.goto(`${base}/#/ausgeben`);
  const exportXlsx = page.getByRole('button', { name: 'Export XLSX', exact: true });
  await exportXlsx.waitFor();
  check('output while planning: export locked', await exportXlsx.isDisabled());
  const unlocked = await page.waitForFunction(() => [...document.querySelectorAll('#main button')]
    .filter((b) => /^Export |^Monat abschließen/.test(b.textContent)).every((b) => !b.disabled), null, { timeout: 15000 })
    .then(() => true, () => false);
  check('output after planning: export and closing unlocked', unlocked);
  // a planning started while the page is open locks them again
  solvingAnswers = 1000;
  const relocked = await page.waitForFunction(() => [...document.querySelectorAll('#main button')]
    .filter((b) => /^Export |^Monat abschließen/.test(b.textContent)).every((b) => b.disabled), null, { timeout: 15000 })
    .then(() => true, () => false);
  check('output: a planning started later locks export and closing', relocked);
  await page.unroute(`**/api/plans/${month}`);
  // left while a question is on its way: no more questions afterwards
  await page.goto(`${base}/#/anleitung`);
  await page.locator('#main .guide').waitFor();
  let outputAsked = 0;
  let release;
  const held = new Promise((resolve) => { release = resolve; });
  await page.route(`**/api/plans/${month}`, async (route) => {
    if (route.request().method() !== 'GET') return route.continue();
    outputAsked++;
    if (outputAsked > 1) await held;
    const body = await (await route.fetch()).json();
    return route.fulfill({ json: { ...body, solving: true } });
  });
  await page.goto(`${base}/#/ausgeben`);
  await page.waitForFunction(() => document.querySelector('#main h1')?.textContent.startsWith('Ausgeben'));
  await page.waitForTimeout(2600);
  const inFlight = outputAsked;
  await page.goto(`${base}/#/anleitung`);
  await page.locator('#main .guide').waitFor();
  release();
  await page.waitForTimeout(5000);
  check('output: no more questions after leaving the page', inFlight === 2 && outputAsked === 2, `${inFlight} / ${outputAsked}`);
  await page.unroute(`**/api/plans/${month}`);
  // a month without a planning period: no closing, as on Monate
  await page.route('**/api/months', async (route) => {
    const list = await (await route.fetch()).json();
    return route.fulfill({ json: list.map((m) => (m.month === month ? { ...m, hasPeriod: false } : m)) });
  });
  await page.goto(`${base}/#/ausgeben`);
  await page.getByRole('button', { name: 'Export XLSX', exact: true }).waitFor();
  await page.waitForTimeout(2500);
  check('output: closing locked for a month without a planning period',
    await page.getByRole('button', { name: 'Monat abschließen …', exact: true }).isDisabled());
  await page.unroute('**/api/months');

  // A failed load consumes the print request, so a later visit does not print unexpectedly.
  for (const [view, label] of [['plan', 'Nach Personen'], ['funktionen', 'Funktionen']]) {
    await page.goto(`${base}/#/ausgeben`);
    await page.getByRole('radio', { name: label, exact: true }).check();
    await page.route(`**/api/plans/${month}`, (route) => route.fulfill({ status: 500, json: {} }));
    await page.getByRole('button', { name: 'Drucken', exact: true }).click();
    await page.locator('#main .alert-error').waitFor();
    check(`${view}: failed load consumes the print request`,
      await page.evaluate(() => sessionStorage.getItem('print-on-open')) === null);
    await page.unroute(`**/api/plans/${month}`);
    await page.reload();
    await page.locator('.roster-wrap table').waitFor();
    await page.evaluate(() => new Promise(requestAnimationFrame));
    check(`${view}: retry does not print`, await page.evaluate(() => window.printCalls) === 0);
  }
  await open(page, 'plan');

  // The legend overlays the grid and forgets its open state on reload.
  check('legend initially closed', !(await legendOpen(page)));
  const gridTop = await page.locator('.roster-wrap').evaluate((e) => e.getBoundingClientRect().top);
  await page.locator('.legend-button').focus();
  await page.keyboard.press('Enter');
  check('legend opens without moving the grid', await legendOpen(page)
    && await page.locator('.roster-wrap').evaluate((e) => e.getBoundingClientRect().top) === gridTop);
  check('planner legend: on request and absence types', await page.locator('.legend-popover .cell-code.on-request').count() === 1
    && await page.locator('.legend-popover .cell-code.absence.tinted').count() > 0);
  check('legend uses two columns', (await page.locator('.legend-popover .legend').evaluate((e) => getComputedStyle(e).gridTemplateColumns)).split(' ').length === 2);
  await page.keyboard.press('Escape');
  check('legend Escape restores button focus', !(await legendOpen(page)) && await page.locator('.legend-button').evaluate((b) => document.activeElement === b));
  await page.keyboard.press('Space');
  check('Space opens the legend', await legendOpen(page));
  await page.reload();
  await page.locator('.roster-wrap table').waitFor();
  check('legend closed after reload', !(await legendOpen(page)));

  // headline: one verdict with one number, coloured; no score, no chips and no quality figures on the plan page
  const analysis = await api(page, `/api/plans/${month}/analysis`);
  const state = await api(page, `/api/plans/${month}`);
  const shifts = (await api(page, '/api/dataset')).shifts;
  const headline = page.locator('.plan-headline');
  const text = await headline.textContent();
  const cls = await headline.getAttribute('class');
  if (analysis.hardViolations === 0 && analysis.gaps.length === 0) {
    check('headline usable', text === 'Plan verwendbar' && cls.includes('headline-good'), `${text} (${cls})`);
  } else {
    const open = openDuties(analysis.gaps, shifts);
    check('headline with open duties', analysis.hardViolations === 0 && new RegExp(`^${open} Dienste? offen \\([\\d,\\u202f\\u00a0]+ Stunden unbesetzt\\)$`).test(text)
      && cls.includes('headline-warn'), `${text} (${cls})`);
  }
  const visible = await page.locator('.statusbar').innerText();
  check('no raw score in the status line', !visible.includes(state.plan.score) && !/\d+hard\//.test(visible), visible.replace(/\n/g, ' | '));
  check('no score tooltip on the headline', await headline.getAttribute('title') === null);
  check('no chips, score or quality figures on the plan page', await page.locator('.chips, .chip, .score').count() === 0
    && !/Bewertung|Überbesetzung|Einzelne freie Tage|kein Fehler/.test(visible), visible.replace(/\n/g, ' | '));
  check('the status line points to the figures under Prüfen', await page.locator('.status-details a[href="#/pruefen"]').count() === 1);

  // Prüfen: the score in words (the raw score as its tooltip), the figures that are no errors, the rule chips
  const figures = page.locator('#check-figures');
  const openCheck = async () => {
    await page.goto(`${base}/#/pruefen`);
    await page.reload();
    await page.locator('#check-notes > summary').click();
    await figures.waitFor();
  };
  await openCheck();
  const words = (await figures.locator('.score').textContent()) ?? '';
  const softNumber = Math.abs(Number(/(-?\d+)soft/.exec(state.plan.score)[1])).toLocaleString('de-AT');
  check('score on Prüfen in words', words.startsWith(`Bewertung: Regelverstöße ${analysis.hardViolations}, fehlende Besetzung `)
    && /Qualität: Abzüge vor allem durch .+ \d+ %/.test(words) && !words.includes(softNumber) && !words.includes(state.plan.score), words);
  await figures.locator('.score .info-btn').click();
  const scoreHelp = (await page.locator('body > .info-text').textContent()) ?? '';
  check('the deductions as a number behind the "i"', scoreHelp.includes('Abzüge der Planqualität als Zahl: ')
    && scoreHelp.includes(softNumber), scoreHelp);
  await figures.locator('.score .info-btn').click();
  check('the raw score as tooltip', await figures.locator('.score span[title]').getAttribute('title') === state.plan.score);
  check('quality chips in the notes, without a label of their own', await figures.locator('.chips .chip:not(.chip-hard)').count() > 0
    && await figures.locator('.chips .chips-label').count() === 0);
  // overstaffing (injected into the analysis) is no error: said next to it
  await page.route(`**/api/plans/${month}/analysis`, async (route) => {
    const a = await (await route.fetch()).json();
    await route.fulfill({ json: { ...a, overstaffedHours: 12.5 } });
  });
  await openCheck();
  const overText = await figures.locator('.check-figures').innerText();
  check('overstaffing among the notes, no word Fehler next to it', /Überbesetzung: 12,5 Personenstunden/.test(overText) && !/Fehler/.test(overText), overText);
  await page.unroute(`**/api/plans/${month}/analysis`);
  // "Einzelne freie Tage" and the block days once: as chip when the rule has one (it lists who and when), else as figure
  const singleDays = async (withChip) => {
    await page.route(`**/api/plans/${month}/analysis`, async (route) => {
      const a = await (await route.fetch()).json();
      const others = a.constraints.filter((c) => c.id !== 'isolatedDayOff' && c.id !== 'blockLength');
      a.constraints = withChip ? [...others, { id: 'isolatedDayOff', level: 'SOFT', weight: 1, score: -1000000, matches: 7 },
        { id: 'blockLength', level: 'SOFT', weight: 1, score: -1000000, matches: 9 }] : others;
      a.singleDaysOff = 7;
      a.blockDays = 9;
      await route.fulfill({ json: a });
    });
    await openCheck();
    await page.unroute(`**/api/plans/${month}/analysis`);
    // without the score, which names the rules with the largest share of the deductions
    const line = (await figures.innerText()).replace(await figures.locator('.score').innerText(), '');
    return { count: (line.match(/Einzelne freie Tage/g) ?? []).length, chip: await figures.locator('.chips .chip').filter({ hasText: 'Einzelne freie Tage' }).count(),
      blockFigure: (line.match(/Tage außerhalb der Blocklänge/g) ?? []).length, blockChip: await figures.locator('.chips .chip').filter({ hasText: 'Dienstblöcke' }).count() };
  };
  const withChip = await singleDays(true);
  check('"Einzelne freie Tage" once with its chip', withChip.count === 1 && withChip.chip === 1, JSON.stringify(withChip));
  check('block days once with their chip', withChip.blockFigure === 0 && withChip.blockChip === 1, JSON.stringify(withChip));
  const withoutChip = await singleDays(false);
  check('"Einzelne freie Tage" once without a chip', withoutChip.count === 1 && withoutChip.chip === 0, JSON.stringify(withoutChip));
  check('block days once without a chip', withoutChip.blockFigure === 1 && withoutChip.blockChip === 0, JSON.stringify(withoutChip));
  await openCheck();

  // chips: a click lists person and day
  const chips = figures.locator('.chips .chip');
  check('rule chips', await chips.count() > 0, String(await chips.count()));
  const listRequests = [];
  const countRequest = (r) => {
    const path = new URL(r.url()).pathname;
    if (path === hitsPath || path.startsWith(`/api/plans/${month}/people/`)) listRequests.push(path);
  };
  page.on('request', countRequest);
  await chips.first().click();
  await page.locator('.popover .hit-list li').first().waitFor({ timeout: 10000 }).catch(() => {});
  page.off('request', countRequest);
  const entries = await page.locator('.popover .hit-list li').allInnerTexts();
  check('chip list with person and day', entries.length > 0 && /\S+ \S+/.test(entries[0]), entries.slice(0, 2).join(' | '));
  check('chip list: one request for all hits, none per person', listRequests.length === 1 && listRequests[0] === hitsPath, listRequests.join(' '));
  await page.keyboard.press('Escape');
  check('chip list closes', await page.locator('.popover').count() === 0);
  // a fairness rule is one comparison of everybody: its chip has no count
  const fairness = figures.locator('.chip').filter({ hasText: 'Fairness' });
  check('fairness chip without count', await fairness.count() === 0 || await fairness.first().locator('.chip-count').count() === 0);

  // a rule violation (injected into the analysis): red headline with the count only, hard chip on Prüfen
  await page.route(`**/api/plans/${month}/analysis`, async (route) => {
    const a = await (await route.fetch()).json();
    a.hardViolations = 2;
    a.constraints = [{ id: 'dailyRest', level: 'HARD', weight: 1, score: -2, matches: 2 }, ...a.constraints];
    await route.fulfill({ json: a });
  });
  await open(page, 'plan');
  const bad = await headline.textContent();
  check('headline with violations', bad === '2 Regelverstöße' && (await headline.getAttribute('class')).includes('headline-bad'), bad);
  await openCheck();
  check('hard chip with the rule violations, none among the notes', (await page.locator('#check-problems .chip.chip-hard').textContent()).replace(/\s+/g, ' ') === 'Tägliche Ruhezeit 2'
    && await figures.locator('.chip-hard').count() === 0);
  // the hits fail: a note, and the next click loads them again
  const hitsUrl = (url) => url.pathname === hitsPath;
  await page.route(hitsUrl, (route) => route.fulfill({ status: 500, body: '' }));
  const softChip = figures.locator('.chips .chip:not(.chip-hard)').first();
  await softChip.click();
  await page.locator('.popover .alert-error').waitFor({ timeout: 10000 }).catch(() => {});
  check('failed list: note', await page.locator('.popover .alert-error').count() === 1);
  await page.keyboard.press('Escape');
  await page.unroute(hitsUrl);
  await softChip.click();
  await page.locator('.popover .hit-list li').first().waitFor({ timeout: 10000 }).catch(() => {});
  check('failed list: loaded again', await page.locator('.popover .alert-error').count() === 0
    && await page.locator('.popover .hit-list li').count() > 0);
  await page.keyboard.press('Escape');
  await page.unroute(`**/api/plans/${month}/analysis`);
  // a plan without violations and gaps (injected): green
  await page.route(`**/api/plans/${month}/analysis`, async (route) => {
    const a = await (await route.fetch()).json();
    await route.fulfill({ json: { ...a, hardViolations: 0, gaps: [], uncoveredHours: 0 } });
  });
  await open(page, 'plan');
  check('headline usable', await headline.textContent() === 'Plan verwendbar'
    && (await headline.getAttribute('class')).includes('headline-good'), await headline.textContent());
  await page.unroute(`**/api/plans/${month}/analysis`);
  await page.reload();
  await page.locator('.roster-wrap table').waitFor();

  // "Plan fixieren": every duty and compensatory rest day pinned, free days stay open; "Fixierungen lösen" undoes it
  const fixed = new Set((await api(page, `/api/periods/${month}`)).fixed.map((f) => `${f.personId}|${f.date}`));
  await planMenu.click();
  await page.locator('#plan-menu').getByRole('button', { name: 'Plan fixieren', exact: true }).click();
  check('an item closes the menu', await page.locator('#plan-menu').isHidden());
  await page.locator('#toast').filter({ hasText: 'fixiert' }).waitFor({ timeout: 10000 }).catch(() => {});
  let cellsNow = (await api(page, `/api/plans/${month}`)).plan.assignments;
  check('Plan fixieren pins every duty and compensatory rest day', cellsNow.filter((a) => a.shiftId || a.compRest).every((a) => a.pinned)
    && cellsNow.some((a) => !a.shiftId && !a.compRest && !a.pinned), String(cellsNow.filter((a) => a.pinned).length));
  check('Plan fixieren: every duty in the grid framed', await page.locator('.roster-wrap .cell-shift').count() > 0
    && await page.locator('.roster-wrap .cell-shift:not(.cell-pinned)').count() === 0);
  // Fixierungen lösen asks first: it also empties Rückgängig; cancelled, every pin stays
  let unpinAsked = null;
  page.once('dialog', (d) => { unpinAsked = d.message(); d.dismiss(); });
  await planMenu.click();
  await page.locator('#plan-menu').getByRole('button', { name: 'Fixierungen lösen', exact: true }).click();
  await page.waitForTimeout(300);
  check('Fixierungen lösen asks first; cancelled, the pins stay', unpinAsked?.includes('Rückgängig') && (await api(page, `/api/plans/${month}`)).plan.assignments
    .filter((a) => a.shiftId || a.compRest).every((a) => a.pinned), unpinAsked);
  page.once('dialog', (d) => d.accept());
  await planMenu.click();
  await page.locator('#plan-menu').getByRole('button', { name: 'Fixierungen lösen', exact: true }).click();
  await page.locator('#toast').filter({ hasText: 'gelöst' }).waitFor({ timeout: 10000 }).catch(() => {});
  cellsNow = (await api(page, `/api/plans/${month}`)).plan.assignments;
  check('Fixierungen lösen undoes it', cellsNow.every((a) => !a.pinned || fixed.has(`${a.personId}|${a.date}`)));

  // own planning values of this browser: the line names them whenever one differs from the default, also after a reload,
  // with the way back to the defaults right there; they end with the login (logging out, logging in)
  await page.evaluate(() => localStorage.setItem('planning-values', JSON.stringify({ seed: 7, timeLimit: 60 })));
  await page.reload();
  await page.locator('.roster-wrap table').waitFor();
  const valuesLine = page.locator('#planning-values p');
  check('own planning values: the line names them', await valuesLine.innerText().catch(() => '')
    === 'Eigene Planungswerte aktiv (Startwert 7, Zeitlimit 60 s). Sie gelten bis zum Abmelden bzw. bis zum Zurücksetzen. Ändern Auf Standard zurücksetzen', await valuesLine.innerText().catch(() => 'no line'));
  check('the line leads to Für Fachleute, Planung', await valuesLine.getByRole('link', { name: 'Ändern' }).getAttribute('href') === '#/fachleute/planung');
  check('the line is a warning', await valuesLine.evaluate((p) => p.classList.contains('alert-warn')));
  // start value 1 is the server's default: no own value, no line
  await page.evaluate(() => localStorage.setItem('planning-values', JSON.stringify({ seed: 1 })));
  await page.reload();
  await page.locator('.roster-wrap table').waitFor();
  check('start value 1 is the default: no line', await valuesLine.count() === 0);
  await page.evaluate(() => localStorage.setItem('planning-values', JSON.stringify({ seed: 7, timeLimit: 60 })));
  await page.reload();
  await page.locator('#planning-values p').waitFor();
  const loginAgain = async (user) => {
    await page.fill('#j_username', user);
    await page.fill('#j_password', 'x');
    await Promise.all([page.waitForURL((u) => !u.pathname.endsWith('login.html')), page.click('button[type=submit]')]);
    await open(page, 'plan');
  };
  const stored = () => page.evaluate(() => localStorage.getItem('planning-values'));
  const seenThere = await page.context().newPage();
  await seenThere.goto(`${base}/#/plan`);
  await seenThere.locator('#planning-values p').waitFor();
  await page.click('#logout');
  await page.waitForURL((u) => u.pathname.endsWith('login.html'));
  await seenThere.locator('#planning-values p').waitFor({ state: 'detached', timeout: 5000 }).catch(() => {});
  check('Abmelden ends the planning values, also in another tab', await stored() === null && await seenThere.locator('#planning-values p').count() === 0, await stored());
  await seenThere.close();
  await loginAgain('zweite');
  check('the next planner in the same browser plans with the defaults', await valuesLine.count() === 0);
  // the session ends without Abmelden (it expired): the next login starts with the defaults as well
  await page.evaluate(() => localStorage.setItem('planning-values', JSON.stringify({ seed: 7 })));
  await page.context().clearCookies();
  await page.reload();
  await page.waitForURL((u) => u.pathname.endsWith('login.html'));
  await loginAgain('dritte');
  check('a new login after an expired session: no values of the one before', await stored() === null && await valuesLine.count() === 0, await stored());

  // Two planners: someone else changed a cell this page still shows as it was. The change made here is refused with a
  // message, nothing of theirs is overwritten, and the page shows what the server has.
  {
    const ds2 = await api(page, '/api/dataset');
    const target = cellsNow.find((a) => !a.shiftId && !a.compRest && !a.pinned);
    const theirShift = ds2.shifts.find((x) => ds2.people.find((p) => p.id === target.personId).areaIds.includes(x.areaId)).id;
    await page.evaluate(async ([m, cell, shiftId]) => {
      await fetch(`/api/plans/${m}/cells`, { method: 'PUT', headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ ...cell, shiftId, compRest: false, pinned: true }) });
    }, [month, target, theirShift]);
    await page.locator(`[data-cell="${target.personId}|${target.date}"]`).click();
    await page.locator('.popover li button').first().click();
    await page.locator('#toast').filter({ hasText: 'Jemand anderes hat diese Zelle inzwischen geändert' }).waitFor({ timeout: 10000 }).catch(() => {});
    const mine = (await api(page, `/api/plans/${month}`)).plan.assignments.find((a) => a.personId === target.personId && a.date === target.date);
    check('two planners: the second change to the same cell is refused with a message', mine.shiftId === theirShift && mine.pinned
      && (await page.locator('#toast').innerText()).includes('Nicht gespeichert'), JSON.stringify(mine));
    // the page asks the server after the message: wait for it (up to 10 s of real time)
    await page.locator(`[data-cell="${target.personId}|${target.date}"][title*="fixiert"]`).waitFor({ timeout: 10000 }).catch(() => {});
    check('two planners: the page shows the other change', (await page.locator(`[data-cell="${target.personId}|${target.date}"]`).getAttribute('title')).includes('fixiert'));
    // a cell set by hand can be undone with the toast; when someone else changed it meanwhile the undo is refused
    const other = cellsNow.find((a) => !a.shiftId && !a.compRest && !a.pinned && a !== target && a.personId !== target.personId);
    await page.locator(`[data-cell="${other.personId}|${other.date}"]`).click();
    await page.locator('.popover li button').nth(1).click();
    await page.locator('#toast .toast-action').waitFor({ timeout: 10000 });
    const setTo = (await api(page, `/api/plans/${month}`)).plan.assignments.find((a) => a.personId === other.personId && a.date === other.date);
    check('a cell set by hand offers Rückgängig', Boolean(setTo.shiftId) && (await page.locator('#toast').innerText()).includes('Geändert und gespeichert'), JSON.stringify(setTo));
    await page.locator('#toast .toast-action').click();
    await page.locator('#toast').filter({ hasText: 'Rückgängig gemacht' }).waitFor({ timeout: 10000 });
    const undone = (await api(page, `/api/plans/${month}`)).plan.assignments.find((a) => a.personId === other.personId && a.date === other.date);
    check('Rückgängig puts the cell back as it was', !undone.shiftId && !undone.compRest && !undone.pinned, JSON.stringify(undone));
    // without the mouse: Enter opens the choice, the arrow keys move in it, Enter sets, Ctrl+Z in the grid takes it back
    const otherCell = page.locator(`[data-cell="${other.personId}|${other.date}"]`);
    await otherCell.focus();
    await page.keyboard.press('Enter');
    await page.locator('.popover').waitFor();
    const firstFocused = await page.evaluate(() => document.activeElement.textContent);
    await page.keyboard.press('ArrowDown');
    const arrowFocused = await page.evaluate(() => document.activeElement.textContent);
    const choiceButtons = await page.locator('.popover button').allTextContents();
    check('arrow keys move in the cell choice', choiceButtons.indexOf(arrowFocused) === choiceButtons.indexOf(firstFocused) + 1,
      `${firstFocused} -> ${arrowFocused}`);
    await page.keyboard.press('Enter');
    await page.locator('#toast .toast-action').waitFor({ timeout: 10000 });
    const savedText = await page.locator('#toast').innerText();
    check('the saved message ends with the day, one period', !savedText.includes('..'), savedText);
    const setByKeys = (await api(page, `/api/plans/${month}`)).plan.assignments.find((a) => a.personId === other.personId && a.date === other.date);
    await page.locator(`[data-cell="${other.personId}|${other.date}"]`).focus();
    await page.keyboard.press('Control+z');
    await page.waitForTimeout(500);
    const undoneByKeys = (await api(page, `/api/plans/${month}`)).plan.assignments.find((a) => a.personId === other.personId && a.date === other.date);
    // the choice starts on the cell as it is now (free after the undo), so the arrow may land on Ersatzruhe or a shift
    check('Ctrl+Z in the grid takes the change back', Boolean(setByKeys.shiftId || setByKeys.compRest)
      && !undoneByKeys.shiftId && !undoneByKeys.compRest && !undoneByKeys.pinned,
      `${JSON.stringify(setByKeys)} -> ${JSON.stringify(undoneByKeys)}`);
    // after a change the grid shows the new cell at once, while the figures of the plan still load (slowed down here)
    const analysisPath = `**/api/plans/${month}/analysis`;
    await page.route(analysisPath, async (route) => { await new Promise((r) => setTimeout(r, 3000)); await route.continue().catch(() => {}); });
    await page.locator(`[data-cell="${other.personId}|${other.date}"]`).click();
    await page.locator('.popover li button').nth(1).click();
    await page.waitForFunction(([m, key]) => fetch(`/api/plans/${m}`).then((r) => r.json())
      .then((s) => s.plan.assignments.some((a) => `${a.personId}|${a.date}` === key && a.shiftId)), [month, `${other.personId}|${other.date}`]);
    await page.waitForTimeout(300);
    const shownNow = await page.locator(`[data-cell="${other.personId}|${other.date}"]`).getAttribute('class');
    check('after a change the grid shows the new cell before the figures are loaded', shownNow.includes('cell-shift'), shownNow);
    await page.unroute(analysisPath);
    await page.waitForTimeout(3500);
    // Fixieren and Fixierung lösen say so, with Rückgängig (the cell is pinned or not, whatever the steps above left)
    // (from the page as the server has it)
    await page.reload();
    await page.locator('.roster-wrap table').waitFor();
    const toggles = [];
    for (let i = 0; i < 2; i++) {
      await page.locator(`[data-cell="${other.personId}|${other.date}"]`).click();
      const toggle = page.locator('.popover button', { hasText: /^(Fixieren|Fixierung lösen)$/ });
      const label = await toggle.textContent();
      await toggle.click();
      const said = label === 'Fixieren' ? 'Fixiert: ' : 'Fixierung gelöst: ';
      await page.locator('#toast', { hasText: said }).waitFor({ timeout: 10000 }).catch(() => {});
      await page.locator(`[data-cell="${other.personId}|${other.date}"]:focus`).waitFor({ timeout: 10000 }).catch(() => {});
      toggles.push({ label, text: await page.locator('#toast').innerText(), undo: await page.locator('#toast .toast-action').count() });
    }
    check('Fixieren and Fixierung lösen name what changed, with Rückgängig', toggles.map((x) => x.label).sort().join('|') === 'Fixieren|Fixierung lösen'
      && toggles.every((x) => x.text.startsWith(x.label === 'Fixieren' ? 'Fixiert: ' : 'Fixierung gelöst: ') && x.undo === 1), JSON.stringify(toggles));
    await page.evaluate(async ([m, cells]) => {
      for (const cell of cells) {
        await fetch(`/api/plans/${m}/cells`, { method: 'PUT', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ ...cell, shiftId: null, compRest: false, pinned: false }) });
      }
    }, [month, [target, other]]);
    await page.reload();
    await page.locator('.roster-wrap table').waitFor();
  }

  // "Tauschen" without the mouse: Enter on a duty, Tab to "Tauschen …", Escape ends picking with the focus back on the
  // cell; arrows to a free person of the same area that day, Enter shows what changes, Enter swaps both cells in one
  // step, one Rückgängig takes both back. A pick that cannot be swapped is named; a cell someone else changed meanwhile
  // is refused as for a single cell.
  {
    const ds3 = await api(page, '/api/dataset');
    const period3 = await api(page, `/api/periods/${month}`);
    const cells = (await api(page, `/api/plans/${month}`)).plan.assignments;
    const byKey = new Map(cells.map((a) => [`${a.personId}|${a.date}`, a]));
    const blocked = new Set([...period3.absences, ...period3.fixed].map((x) => `${x.personId}|${x.date}`));
    const visible = new Set(await page.locator('[data-cell]').evaluateAll((els) => els.map((e) => e.dataset.cell)));
    let pair = null;
    for (const a of cells) {
      const area = ds3.shifts.find((s) => s.id === a.shiftId)?.areaId;
      if (!area || a.pinned || blocked.has(`${a.personId}|${a.date}`)) continue;
      const b = ds3.people.find((p) => p.id !== a.personId && p.areaIds.includes(area) && visible.has(`${p.id}|${a.date}`)
        && !blocked.has(`${p.id}|${a.date}`) && !byKey.get(`${p.id}|${a.date}`)?.shiftId && !byKey.get(`${p.id}|${a.date}`)?.compRest
        && !byKey.get(`${p.id}|${a.date}`)?.pinned);
      if (b && visible.has(`${a.personId}|${a.date}`)) { pair = { a, b: b.id, key: `${a.personId}|${a.date}`, other: `${b.id}|${a.date}` }; break; }
    }
    check('swap: a duty and a free person of its area found', Boolean(pair));
    const focused = () => page.evaluate(() => document.activeElement?.dataset?.cell ?? document.activeElement?.textContent);
    const startSwap = async () => {
      await page.locator(`[data-cell="${pair.key}"]`).focus();
      await page.keyboard.press('Enter');
      await page.locator('.popover').waitFor();
      for (let i = 0; i < 40 && await focused() !== 'Tauschen …'; i++) await page.keyboard.press('Tab');
      await page.keyboard.press('Enter');
    };
    await startSwap();
    check('swap: "Tauschen …" is reached with Tab, the bar says what to do', (await page.locator('.swap-bar').innerText()).includes('Jetzt die Zelle der anderen Person wählen')
      && await focused() === pair.key, await focused());
    await page.keyboard.press('Escape');
    check('swap: Escape ends picking, the focus stays on the cell', await page.locator('.swap-bar').innerText() === '' && await focused() === pair.key,
      await page.locator('.swap-bar').innerText());
    // the same person on another day cannot be swapped: said at once, picking goes on
    await startSwap();
    const ownOther = await page.locator(`tr:has([data-cell="${pair.key}"]) [data-cell]`).nth(Number(pair.a.date.slice(8)) === 1 ? 1 : 0);
    await ownOther.click();
    await page.locator('#toast').filter({ hasText: 'zwischen zwei Personen' }).waitFor({ timeout: 5000 }).catch(() => {});
    check('swap: the same person is named as no swap', (await page.locator('#toast').innerText()).includes('zwischen zwei Personen')
      && (await page.locator('.swap-bar').innerText()).length > 0);
    await page.locator(`[data-cell="${pair.key}"]`).focus();
    const rows = await page.evaluate(([x, y]) => [x, y].map((k) => Number(document.querySelector(`[data-cell="${k}"]`).dataset.r)), [pair.key, pair.other]);
    for (let i = 0; i < Math.abs(rows[1] - rows[0]); i++) await page.keyboard.press(rows[1] > rows[0] ? 'ArrowDown' : 'ArrowUp');
    check('swap: arrows reach the other person', await focused() === pair.other, await focused());
    await page.keyboard.press('Enter');
    await page.locator('dialog .swap-preview').waitFor({ timeout: 10000 });
    const preview = await page.locator('dialog').innerText();
    check('swap: the dialog shows both people, their cells and hours', preview.includes('Dienste tauschen') && (preview.match(/Stunden /g) ?? []).length === 2
      && preview.includes('→ frei'), preview.slice(0, 300));
    await page.keyboard.press('Enter');
    await page.locator('#toast').filter({ hasText: 'Getauscht' }).waitFor({ timeout: 10000 });
    const swapped = (await api(page, `/api/plans/${month}`)).plan.assignments;
    const at = (list, k) => list.find((x) => `${x.personId}|${x.date}` === k);
    check('swap: both cells changed in one step, pinned', !at(swapped, pair.key).shiftId && at(swapped, pair.key).pinned
      && at(swapped, pair.other)?.shiftId === pair.a.shiftId && at(swapped, pair.other).pinned, JSON.stringify([at(swapped, pair.key), at(swapped, pair.other)]));
    check('swap: the focus is on the other cell', await focused() === pair.other, await focused());
    await page.locator('#toast .toast-action').click();
    await page.locator('#toast').filter({ hasText: 'Rückgängig gemacht' }).waitFor({ timeout: 10000 });
    const back = (await api(page, `/api/plans/${month}`)).plan.assignments;
    check('swap: one Rückgängig takes both cells back with their pins', at(back, pair.key).shiftId === pair.a.shiftId && !at(back, pair.key).pinned
      && !at(back, pair.other)?.shiftId && !at(back, pair.other)?.pinned, JSON.stringify([at(back, pair.key), at(back, pair.other)]));
    // someone else sets the other cell while the dialog is open: refused, nothing of theirs is overwritten
    await startSwap();
    await page.locator(`[data-cell="${pair.other}"]`).click();
    await page.locator('dialog .swap-preview').waitFor({ timeout: 10000 });
    await page.evaluate(async ([m, personId, date]) => {
      await fetch(`/api/plans/${m}/cells`, { method: 'PUT', headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ personId, date, shiftId: null, compRest: true, pinned: true }) });
    }, [month, pair.b, pair.a.date]);
    await page.locator('dialog .btn-primary').click();
    await page.locator('#toast').filter({ hasText: 'Nicht gespeichert' }).waitFor({ timeout: 10000 }).catch(() => {});
    const theirs = (await api(page, `/api/plans/${month}`)).plan.assignments;
    check('swap: a cell changed meanwhile is refused, theirs stays', at(theirs, pair.other).compRest && at(theirs, pair.key).shiftId === pair.a.shiftId
      && (await page.locator('#toast').innerText()).includes('Nicht gespeichert'), JSON.stringify([at(theirs, pair.key), at(theirs, pair.other)]));
    await page.evaluate(async ([m, personId, date]) => {
      await fetch(`/api/plans/${m}/cells`, { method: 'PUT', headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ personId, date, shiftId: null, compRest: false, pinned: false }) });
    }, [month, pair.b, pair.a.date]);
    await page.reload();
    await page.locator('.roster-wrap table').waitFor();
  }

  // the link to the first gap and to the first conflict: the grid scrolls sideways to that cell, the focus on it
  const ds = await api(page, '/api/dataset');
  const firstArea = ds.areas[0].id;
  const askShift = ds.shifts.find((x) => x.areaId === firstArea).id;
  await page.route(`**/api/plans/${month}/analysis`, async (route) => {
    const a = await (await route.fetch()).json();
    await route.fulfill({ json: { ...a, gaps: [{ areaId: firstArea, from: `${month}-30T08:00`, to: `${month}-30T16:00`, required: 2, planned: 1 }] } });
  });
  // one person who could be asked for that gap
  const asked = cellsNow.find((a) => !a.shiftId && !a.compRest);
  await page.route((u) => u.pathname === `/api/plans/${month}/candidates`, (route) => route.fulfill({ json: [
    { personId: asked.personId, date: `${month}-30`, shiftId: askShift, plannedHours: 108, targetHours: 117.3 }] }));
  await page.reload();
  await page.locator('.roster-wrap table').waitFor();
  const jump = page.locator('.jump-first button');
  check('link to the first gap', await jump.textContent() === 'Zur ersten Lücke springen');
  await jump.click();
  const toGap = await page.evaluate(() => ({ cell: document.activeElement.dataset.cell, left: document.querySelector('.roster-wrap').scrollLeft }));
  check('the link shows the gap', toGap.cell === `gaps|${month}-30` && toGap.left > 0, JSON.stringify(toGap));
  // the list of who could be asked: what a click does, the hours with their meaning
  await page.keyboard.press('Enter');
  await page.locator('.popover .candidates[data-loaded]').waitFor({ timeout: 10000 });
  const hint = await page.locator('.popover .candidates-hint').textContent();
  const hours = await page.locator('.popover .candidates li span.muted').last().textContent();
  check('candidates: what a click does', hint === 'Klick auf einen Namen setzt den Dienst und fixiert ihn.', hint);
  check('candidates: hours with their meaning', hours === 'geplant 108,0 h von Ziel 117,3 h', hours);
  await page.keyboard.press('Escape');
  // a conflict (an absence entered on a planned duty late in the month) comes before the gap
  const late = cellsNow.filter((a) => a.shiftId && a.date >= `${month}-28`).sort((a, b) => a.date.localeCompare(b.date))[0];
  await page.route(`**/api/periods/${month}`, async (route) => {
    const p = await (await route.fetch()).json();
    await route.fulfill({ json: { ...p, absences: [...p.absences.filter((a) => !(a.personId === late.personId && a.date === late.date)),
      { personId: late.personId, date: late.date, typeCode: 'K' }] } });
  });
  await page.reload();
  await page.locator('.roster-wrap table').waitFor();
  check('link to the first conflict', await jump.textContent() === 'Zum ersten Konflikt springen');
  await page.evaluate(() => { document.querySelector('.roster-wrap').scrollLeft = 0; });
  await jump.click();
  const toConflict = await page.evaluate(() => ({ cell: document.activeElement.dataset.cell, left: document.querySelector('.roster-wrap').scrollLeft,
    hard: document.activeElement.classList.contains('cell-hard') }));
  check('the link shows the conflict', toConflict.cell === `${late.personId}|${late.date}` && toConflict.hard && toConflict.left > 0, JSON.stringify(toConflict));
  // the same duty fixed: its choice says why planning again keeps the conflict
  await page.route(`**/api/plans/${month}`, async (route) => {
    const s = await (await route.fetch()).json();
    s.plan.assignments = s.plan.assignments.map((a) => (a.personId === late.personId && a.date === late.date ? { ...a, pinned: true } : a));
    await route.fulfill({ json: s });
  });
  await page.reload();
  await page.locator('.roster-wrap table').waitFor();
  await jump.click();
  await page.keyboard.press('Enter');
  const pinnedConflict = await page.locator('.popover').innerText();
  check('a fixed duty despite an absence: planning again keeps it', pinnedConflict.includes('Der Dienst ist fixiert: Neu planen ändert ihn nicht'), pinnedConflict);
  await page.keyboard.press('Escape');
  await page.unroute(`**/api/plans/${month}`);
  await page.unroute(`**/api/periods/${month}`);
  await page.unroute(`**/api/plans/${month}/analysis`);

  // a duty into a protected day (#54): its cell is marked as a hard violation, so is the first of the month of a
  // person whose duty of the previous month runs into it; the link to the first conflict reaches them, and the
  // entry under Prüfen leads to the cell
  const intoDay = cellsNow.filter((a) => a.shiftId && a.date >= `${month}-10`).sort((a, b) => a.date.localeCompare(b.date))[0];
  // the first of the month empty and not fixed (as after an exit): the mark must not depend on a code in the cell
  const absentFirst = new Set((await api(page, `/api/periods/${month}`)).absences.filter((a) => a.date === `${month}-01`).map((a) => a.personId));
  const prevPerson = cellsNow.find((a) => a.date === `${month}-01` && !a.shiftId && !a.compRest && !a.pinned
    && a.personId !== intoDay.personId && !absentFirst.has(a.personId)).personId;
  let withPrevious = true;
  const protectedHit = { personId: intoDay.personId, constraintId: 'dutyIntoProtectedDay', level: 'HARD', date: intoDay.date, score: -1,
    code: 'hit.dutyIntoProtectedDay', params: { shiftId: intoDay.shiftId, dutyDate: intoDay.date } };
  const protectedHitsPath = (u) => u.pathname === `/api/plans/${month}/hits`;
  const protectedRoutes = async (p) => {
    await p.route(`**/api/plans/${month}/analysis`, async (route) => {
      const a = await (await route.fetch()).json();
      await route.fulfill({ json: { ...a, hardViolations: 1, constraints: [
        { id: 'dutyIntoProtectedDay', level: 'HARD', weight: 1, score: -1, matches: 1 }, ...a.constraints] } });
    });
    await p.route(protectedHitsPath, async (route) => {
      const only = new URL(route.request().url()).searchParams.get('constraint');
      if (only !== 'dutyIntoProtectedDay') return route.continue();
      await route.fulfill({ json: { dutyIntoProtectedDay: [protectedHit] } });
    });
    await p.route(`**/api/plans/${month}`, async (route) => {
      const st = await (await route.fetch()).json();
      await route.fulfill({ json: { ...st, previousIntoProtectedDay: withPrevious ? [{ personId: prevPerson, date: '2026-12-31', shiftId: intoDay.shiftId }] : [] } });
    });
  };
  await protectedRoutes(page);
  await page.reload();
  await page.locator('.roster-wrap table').waitFor();
  const marked = (key) => page.evaluate((k) => {
    const el = document.querySelector(`[data-cell="${CSS.escape(k)}"]`);
    return el && { hard: el.classList.contains('cell-hard'), title: el.title };
  }, key);
  const dutyCell = await marked(`${intoDay.personId}|${intoDay.date}`);
  check('a duty into a protected day: its cell marked hard', dutyCell?.hard && dutyCell.title.includes('geschützten Tag'), JSON.stringify(dutyCell));
  const firstCell = await marked(`${prevPerson}|${month}-01`);
  check('a previous month duty into the first: that cell marked hard', firstCell?.hard && firstCell.title.includes('Vormonat'), JSON.stringify(firstCell));
  check('link to the first conflict with a protected day', await jump.textContent() === 'Zum ersten Konflikt springen');
  await jump.click();
  check('the link reaches the marked first of the month', await page.evaluate(() => document.activeElement.dataset.cell) === `${prevPerson}|${month}-01`);
  const printMarks = page.locator('.print-only table .cell-code.hard');
  check('print: both cells marked, the empty first of the month too', await printMarks.count() === 2, String(await printMarks.count()));
  // the previous month changed meanwhile: a refresh drops the mark of the first
  withPrevious = false;
  await page.evaluate(() => document.dispatchEvent(new Event('visibilitychange')));
  await page.waitForFunction((k) => !document.querySelector(`[data-cell="${CSS.escape(k)}"]`)?.classList.contains('cell-hard'), `${prevPerson}|${month}-01`,
    { timeout: 5000 }).catch(() => {});
  check('a refresh without the previous month duty drops its mark', !(await marked(`${prevPerson}|${month}-01`))?.hard);
  // Prüfen: the rule's entry leads to the cell of the duty
  await page.goto(`${base}/#/pruefen`);
  const protectedChip = page.locator('button.chip', { hasText: 'Geschützter Tag' });
  await protectedChip.click();
  await page.locator('.popover .hit-list li').first().waitFor();
  await page.locator('.popover .hit-list a.cell-link').first().click();
  await page.waitForFunction((k) => document.activeElement?.dataset?.cell === k, `${intoDay.personId}|${intoDay.date}`, { timeout: 10000 }).catch(() => {});
  check('Prüfen: the entry of the rule jumps to the cell', await page.evaluate(() => document.activeElement?.dataset?.cell) === `${intoDay.personId}|${intoDay.date}`,
    await page.evaluate(() => `${location.hash} ${document.activeElement?.dataset?.cell}`));
  await page.unroute(`**/api/plans/${month}/analysis`);
  await page.unroute(protectedHitsPath);
  await page.unroute(`**/api/plans/${month}`);
  await page.goto(`${base}/#/plan`);
  await page.locator('.roster-wrap table').waitFor();

  // the gap row is row 0 of the arrow key grid
  const days = await page.locator('.roster-wrap thead th').count() - 2;
  check('gap row in the arrow key grid', await page.locator('tr.sticky-gaps [data-cell]').count() === days, String(days));
  await page.locator('tr.sticky-gaps [data-cell]').first().focus();
  await page.keyboard.press('ArrowDown');
  check('arrow down from the gap row', await page.evaluate(() => document.activeElement.dataset.r) === '1');

  // gap row: sticky below the day header, still on top after scrolling the grid
  const wrapScroll = (sel, to) => page.evaluate(([s, y]) => { document.querySelector(s).scrollTop = y; }, [sel, to]);
  await wrapScroll('.roster-wrap', 100000);
  await page.waitForTimeout(100);
  const gapRow = await belowHeader(page, 'tr.sticky-gaps th.person');
  check('gap row sticky', gapRow.position === 'sticky' && gapRow.scrolled > 0 && Math.abs(gapRow.offset) < 2 && gapRow.onTop, JSON.stringify(gapRow));

  // a day with many gaps in the first area: twelve short windows of demand on that date only
  const manyGapsDay = `${month}-15`;
  await page.evaluate(async ([m, day]) => {
    const dataset = await (await fetch('/api/dataset')).json();
    const area = dataset.areas[0].id;
    const windows = Array.from({ length: 12 }, (_, i) => ({ areaId: area, date: day, from: `${String(2 * i).padStart(2, '0')}:00`,
      to: `${String(2 * i).padStart(2, '0')}:30`, min: 9 }));
    dataset.demand = [...dataset.demand, ...windows];
    dataset.periods = [await (await fetch(`/api/periods/${m}`)).json()];
    await fetch('/api/import/dataset?replace=true', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ ...dataset, version: 2 }) });
  }, [month, manyGapsDay]);

  // Plan nach Funktion: output link without closing, legend state shared, "offen" row of the area at the top sticks
  await open(page, 'funktionen');
  // the "offen" row stays low on a day with many gaps: a few lines and "+N weitere", every gap in the title
  const manyGaps = await page.evaluate((day) => {
    const row = document.querySelector('.roster-wrap tbody tr.gap-row');
    const cell = row.querySelector(`[data-cell$="|${day}"]`);
    return { height: row.getBoundingClientRect().height, lines: cell.querySelectorAll('.cell-code').length,
      text: cell.textContent, title: cell.title };
  }, manyGapsDay);
  check('"offen" row capped on a day with many gaps', manyGaps.height < 80 && /\+\d+ weitere/.test(manyGaps.text)
    && (manyGaps.title.match(/\d+ · \d\d:\d\d-\d\d:\d\d/g) ?? []).length >= 12, JSON.stringify(manyGaps));
  check('function view links to output, no menu or closing',
    await page.locator('#main a.btn-secondary[href="#/ausgeben"]').count() === 1
    && await page.locator('#output-menu').count() === 0
    && await page.getByRole('button', { name: 'Monat abschließen' }).count() === 0);
  check('function view legend collapsed', !(await legendOpen(page)));
  // the last area after the first with an "offen" row whose middle row can be scrolled to the top of the grid
  const target = await page.evaluate(() => {
    const wrap = document.querySelector('.roster-wrap');
    wrap.style.maxHeight = '250px'; // a small window: the demo data has few areas
    const scrollTo = (body) => wrap.scrollTop + body.rows[Math.floor(body.rows.length / 2)].getBoundingClientRect().top
      - wrap.getBoundingClientRect().top - wrap.clientTop - wrap.querySelector('thead').getBoundingClientRect().height;
    const bodies = [...wrap.querySelectorAll('tbody')];
    const i = bodies.findLastIndex((b, k) => k > 0 && b.querySelector('tr.gap-row') && b.rows.length > 3
      && scrollTo(b) <= wrap.scrollHeight - wrap.clientHeight);
    if (i > 0) wrap.scrollTop = scrollTo(bodies[i]);
    return i;
  });
  check('an area after the first with an "offen" row', target > 0, String(target));
  if (target > 0) {
    await page.waitForTimeout(150);
    const stuck = await page.evaluate(() => [...document.querySelectorAll('.roster-wrap tbody')].map((b, i) => (b.classList.contains('stuck') ? i : -1)).filter((i) => i >= 0));
    check('only the area at the top sticks', stuck.length === 1 && stuck[0] === target, JSON.stringify(stuck));
    const group = await belowHeader(page, '.roster-wrap tbody.stuck tr.group th');
    check('area name below the day header', Math.abs(group.offset) < 2 && group.onTop, JSON.stringify(group));
    const offen = await belowHeader(page, '.roster-wrap tbody.stuck tr.gap-row th.person');
    const groupHeight = await page.locator('.roster-wrap tbody.stuck tr.group').evaluate((r) => r.getBoundingClientRect().height);
    check('"offen" row sticky below the area name', offen.position === 'sticky' && Math.abs(offen.offset - groupHeight) < 2 && offen.onTop,
      JSON.stringify(offen));
  }

  // the real candidates again (the list above was a fixed answer)
  await page.unrouteAll({ behavior: 'ignoreErrors' });
  await open(page, 'plan');
  // a sick note from a cell: the duty leaves the plan at once, the day shows a gap whose list is not empty, the toast
  // undoes it; the type is the sick note's (else the first that is no compensatory rest)
  const ds0 = await api(page, '/api/dataset');
  const sickType = ds0.absenceTypes.find((x) => x.sick) ?? ds0.absenceTypes.find((x) => !x.compensatoryRest);
  const planBefore = (await api(page, `/api/plans/${month}`)).plan.assignments;
  const cellsOf = (list) => new Set(list.map((x) => JSON.stringify(x)));
  const beforeCells = cellsOf(planBefore);
  const periodBefore = await api(page, `/api/periods/${month}`);
  const absentDays = new Set(periodBefore.absences.map((x) => `${x.personId}|${x.date}`));
  const sick = planBefore.find((x) => x.shiftId && !x.pinned && x.date >= `${month}-10` && x.date <= `${month}-20` && !absentDays.has(`${x.personId}|${x.date}`));
  const sickCell = page.locator(`[data-cell="${sick.personId}|${sick.date}"]`);
  await sickCell.click();
  await page.locator('.popover').getByRole('button', { name: 'Abwesenheit eintragen …' }).click();
  await page.locator('dialog.dialog[open]').waitFor();
  check('sick note: the type preset', await page.locator('#absence-type').inputValue() === sickType.code, await page.locator('#absence-type').inputValue());
  const range = await page.locator('#absence-to').evaluate((x) => [x.value, x.min, x.max]);
  check('sick note: from the day, to the month end at most', range[0] === sick.date && range[1] === sick.date && range[2] === `${month}-31`, range.join(' '));
  await page.locator('dialog').getByRole('button', { name: 'Eintragen' }).click();
  await page.locator('#toast .toast-action').waitFor({ timeout: 10000 });
  const toastText = await page.locator('#toast').innerText();
  check('sick note: toast with "Rückgängig"', toastText.includes(`${sickType.name} für `) && toastText.includes('(1 Tag)')
    && await page.locator('#toast .toast-action').textContent() === 'Rückgängig', toastText);
  const planSick = (await api(page, `/api/plans/${month}`)).plan.assignments;
  const sickNow = planSick.find((x) => x.personId === sick.personId && x.date === sick.date);
  check('sick note: the duty left the plan, nothing else changed', !sickNow.shiftId && !sickNow.pinned
    && planSick.filter((x) => x !== sickNow).every((x) => beforeCells.has(JSON.stringify(x))));
  check('sick note: the absence is period data', (await api(page, `/api/periods/${month}`)).absences
    .some((x) => x.personId === sick.personId && x.date === sick.date && x.typeCode === sickType.code));
  check('sick note: the cell shows the absence, no conflict', await sickCell.locator('.cell-code').textContent() === sickType.code
    && !(await sickCell.getAttribute('class')).includes('cell-hard'));
  // the toast stays 10 s: undo first, the gap and its list come with the second sick note
  await page.locator('#toast .toast-action').click();
  await page.locator('#toast').filter({ hasText: 'Rückgängig gemacht' }).waitFor({ timeout: 10000 });
  const planUndone = (await api(page, `/api/plans/${month}`)).plan.assignments;
  check('undo: the duty is back', cellsOf(planUndone).has(JSON.stringify(sick)));
  check('undo: the absence is gone', !(await api(page, `/api/periods/${month}`)).absences.some((x) => x.personId === sick.personId && x.date === sick.date));
  // again, and one click on a name in the list fills the gap
  await sickCell.click();
  await page.locator('.popover').getByRole('button', { name: 'Abwesenheit eintragen …' }).click();
  await page.locator('dialog').getByRole('button', { name: 'Eintragen' }).click();
  await page.locator('#toast .toast-action').waitFor({ timeout: 10000 });
  const sickShift = ds0.shifts.find((x) => x.id === sick.shiftId);
  const gapsNow = (await api(page, `/api/plans/${month}/analysis`)).gaps.filter((g) => g.from.slice(0, 10) === sick.date && g.areaId === sickShift.areaId);
  check('sick note: a gap opened that day', gapsNow.length > 0, JSON.stringify(gapsNow));
  const gapCell = page.locator(`[data-cell="gaps|${sick.date}"]`);
  await gapCell.click();
  await page.locator('.popover .candidates[data-loaded]').first().waitFor({ timeout: 10000 });
  // All lists of this day are requested together; finish loading before testing the separate write.
  await page.waitForFunction(() => [...document.querySelectorAll('.popover .candidates')].every((list) => list.dataset.loaded === 'true'));
  const offered = await page.locator('.popover .candidates li').count();
  check('sick note: the gap lists who can take it', offered > 0, String(offered));
  const taker = await page.locator('.popover .candidates li button').first().getAttribute('aria-label');
  const setResponse = page.waitForResponse((response) => response.url().endsWith(`/api/plans/${month}/cells`) && response.request().method() === 'PUT');
  await page.locator('.popover .candidates li button').first().click();
  check('the candidate duty is saved', (await setResponse).status() === 200);
  await page.locator('#toast').filter({ hasText: 'gesetzt und fixiert' }).waitFor({ timeout: 30000 });
  const gapsFilled = (await api(page, `/api/plans/${month}/analysis`)).gaps.filter((g) => g.from.slice(0, 10) === sick.date && g.areaId === sickShift.areaId);
  check('a click in the list fills the gap', gapsFilled.length < gapsNow.length
    || gapsFilled.reduce((n, g) => n + g.required - g.planned, 0) < gapsNow.reduce((n, g) => n + g.required - g.planned, 0), taker);
  // a fixed duty in the range is named before it is removed
  const pinnedDuty = planUndone.find((x) => x.shiftId && x.date > `${month}-20` && x.date <= `${month}-25` && !absentDays.has(`${x.personId}|${x.date}`));
  await api(page, `/api/plans/${month}/cells`, { method: 'PUT', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ ...pinnedDuty, pinned: true }) });
  await page.reload();
  await page.locator('.roster-wrap table').waitFor();
  let named = null;
  page.once('dialog', (d) => { named = d.message(); d.accept(); });
  await page.locator(`[data-cell="${pinnedDuty.personId}|${pinnedDuty.date}"]`).click();
  await page.locator('.popover').getByRole('button', { name: 'Abwesenheit eintragen …' }).click();
  await page.locator('dialog').getByRole('button', { name: 'Eintragen' }).click();
  await page.locator('#toast .toast-action').waitFor({ timeout: 10000 });
  const pinnedCode = ds0.shifts.find((x) => x.id === pinnedDuty.shiftId).code;
  check('a fixed duty is named before it is removed', named?.startsWith('Fixierte Dienste werden entfernt: ') && named.includes(pinnedCode), named);
  check('the fixed duty left the plan', !(await api(page, `/api/plans/${month}`)).plan.assignments
    .find((x) => x.personId === pinnedDuty.personId && x.date === pinnedDuty.date).shiftId);
  await page.locator('#toast .toast-action').click();
  await page.locator('#toast').filter({ hasText: 'Rückgängig gemacht' }).waitFor({ timeout: 10000 });
  check('undo: the fixed duty is back with its pin', cellsOf((await api(page, `/api/plans/${month}`)).plan.assignments)
    .has(JSON.stringify({ ...pinnedDuty, pinned: true })));

  // "Planen" with duties asks how: "Verbessern" before the plan is out, "Nur Lücken füllen" once it was exported
  const solveDialog = async () => {
    await page.getByRole('button', { name: 'Planen', exact: true }).click();
    await page.locator('dialog.dialog[open]').waitFor();
  };
  await solveDialog();
  const modes = await page.locator('dialog .solve-mode strong').allTextContents();
  check('Planen asks how', modes.join('|') === 'Nur Lücken füllen|Verbessern|Ganz neu planen', modes.join('|'));
  check('before print or export: Verbessern preset', await page.locator('dialog input[value="improve"]').isChecked());
  await page.keyboard.press('Escape');
  check('cancel plans nothing', !(await api(page, `/api/plans/${month}`)).solving);
  await api(page, `/api/plans/${month}/export?format=json`);
  // own planning values set in this login: Planen names them in its question and sends them; a value the server
  // refuses is said with the way to the own values
  await page.evaluate(() => localStorage.setItem('planning-values', JSON.stringify({ seed: 7, timeLimit: 60 })));
  await page.route(`**/api/plans/${month}/solve`, (r) => r.fulfill({ status: 400, contentType: 'application/json',
    body: JSON.stringify({ code: 'request.solveOptionRange', params: { option: 'timeLimitSeconds', min: 1, max: 86400 }, error: 'x' }) }));
  await solveDialog();
  await page.locator('dialog').getByRole('button', { name: 'Planen', exact: true }).click();
  await page.locator('#toast.error').waitFor({ timeout: 5000 }).catch(() => {});
  const refused = await page.locator('#toast').innerText().catch(() => '');
  check('a refused planning value: the message names it and leads to the own values', refused.includes('Ungültiger Planungswert Zeitlimit (s)')
    && refused.includes('Einstellungen → Für Fachleute → Planung'), refused);
  await page.unroute(`**/api/plans/${month}/solve`);
  await solveDialog();
  check('Planen names the own values in its question', (await page.locator('dialog .alert-warn').innerText().catch(() => '')).includes('Startwert 7, Zeitlimit 60 s'),
    await page.locator('dialog').innerText());
  check('after an export: Nur Lücken füllen preset, with the reason', await page.locator('dialog input[value="gaps"]').isChecked()
    && (await page.locator('dialog').innerText()).includes('schon gedruckt oder exportiert'));
  const kept = (await api(page, `/api/plans/${month}`)).plan.assignments;
  const solveBody = page.waitForRequest((r) => r.url().endsWith(`/api/plans/${month}/solve`));
  await page.locator('dialog').getByRole('button', { name: 'Planen', exact: true }).click();
  const sent = JSON.parse((await solveBody).postData() ?? '{}');
  check('Nur Lücken füllen sends gapsOnly', sent.gapsOnly === true);
  check('Planen sends the own planning values', sent.seed === 7 && sent.timeLimitSeconds === 60, JSON.stringify(sent));
  // while it plans the menu Plan says why its actions are off (once the answer to Planen is there: Stopp on)
  await page.waitForFunction(() => [...document.querySelectorAll('button')].some((b) => b.textContent === 'Stopp' && !b.disabled));
  await planMenu.click();
  check('the menu Plan while planning: the reason', (await page.locator('#plan-menu').innerText()).includes('Während der Planung gesperrt'),
    await page.locator('#plan-menu').innerText());
  await page.keyboard.press('Escape');
  await page.getByRole('button', { name: 'Stopp', exact: true }).click();
  await page.locator('#toast').filter({ hasText: 'Planung beendet' }).waitFor({ timeout: 20000 }).catch(() => {});
  const stoppedWord = await page.locator('.status-details strong').first().innerText();
  check('a stopped run: the status says "Entwurf (abgebrochen)"', stoppedWord === 'Entwurf (abgebrochen)', stoppedWord);
  const stoppedReason = await page.locator('.status-details .stop-reason').innerText().catch(() => 'no reason');
  check('a stopped run: next to it the reason "mit „Stopp“ beendet"', stoppedReason === 'mit „Stopp“ beendet', stoppedReason);
  await page.locator('#planning-values').getByRole('button', { name: 'Auf Standard zurücksetzen', exact: true }).click();
  check('Auf Standard zurücksetzen: the line goes, the values are the defaults, the focus on Planen',
    await page.locator('#planning-values p').count() === 0 && await page.evaluate(() => localStorage.getItem('planning-values')) === null
    && await page.getByRole('button', { name: 'Planen', exact: true }).evaluate((b) => b === document.activeElement));
  // the values are set under Einstellungen → Für Fachleute, part Planung: saved at once in this browser, an invalid one
  // falls back to the default; the line in the Dienstplan follows, and Ändern leads back to the fields
  await page.goto(`${base}/#/fachleute/planung`);
  await page.locator('#experts-planning').waitFor();
  check('Für Fachleute: the parts Planung, Dateien and Sicherung, Planung shown', (await page.locator('#main nav.page-views a').allTextContents()).join('|') === 'Planung|Dateien|Sicherung'
    && await page.locator('#main nav.page-views a[aria-current="page"]').innerText() === 'Planung' && await page.locator('#h-anonymize').count() === 0);
  check('Planung: empty fields mean the default', await page.inputValue('#seed') === '' && await page.inputValue('#limit') === ''
    && await page.inputValue('#move-limit') === '' && await page.getAttribute('#seed', 'placeholder') === 'Standard');
  await page.fill('#seed', '7');
  await page.press('#seed', 'Tab');
  await page.fill('#limit', '2');
  await page.press('#limit', 'Tab');
  await page.locator('#toast').filter({ hasText: 'Ungültiger Wert verworfen' }).waitFor({ timeout: 5000 }).catch(() => {});
  check('Planung: an invalid value is said to be dropped, not saved', (await page.locator('#toast').innerText().catch(() => '')).includes('Ungültiger Wert verworfen'));
  check('Planung: a value is saved at once, an invalid one falls back to the default',
    await page.evaluate(() => localStorage.getItem('planning-values')) === '{"seed":7}' && await page.inputValue('#limit') === '',
    await page.evaluate(() => localStorage.getItem('planning-values')));
  await open(page, 'plan');
  check('the line in the Dienstplan follows the values set', (await page.locator('#planning-values p').innerText().catch(() => '')).startsWith('Eigene Planungswerte aktiv (Startwert 7).'));
  await page.locator('#planning-values').getByRole('link', { name: 'Ändern' }).click();
  await page.locator('#experts-planning').waitFor();
  check('Ändern leads to the fields with the value', await page.inputValue('#seed') === '7');
  await page.click('#planning-reset');
  check('Planung: Auf Standard zurücksetzen empties the fields and the values', await page.inputValue('#seed') === ''
    && await page.evaluate(() => localStorage.getItem('planning-values')) === null);
  await page.locator('#main nav.page-views a', { hasText: 'Dateien' }).click();
  await page.locator('#h-anonymize').waitFor();
  check('the part Dateien under its address', page.url().endsWith('#/fachleute/dateien'));
  await open(page, 'plan');
  check('no own planning values: no line again', await page.locator('#planning-values p').count() === 0);
  // set in another tab of this browser: the open Dienstplan names it at once, without a reload
  const otherTab = await page.context().newPage();
  await otherTab.goto(`${base}/#/fachleute/planung`);
  await otherTab.locator('#experts-planning').waitFor();
  await otherTab.fill('#move-limit', '20000');
  await otherTab.press('#move-limit', 'Tab');
  await page.locator('#planning-values p').waitFor({ timeout: 5000 }).catch(() => {});
  check('a value set in another tab: the line appears without a reload', (await page.locator('#planning-values p').innerText().catch(() => '')).startsWith('Eigene Planungswerte aktiv (Schrittzahl 20000).'));
  // drawn again for a change in another tab: the focus on Ändern stays there
  await page.locator('#planning-values').getByRole('link', { name: 'Ändern' }).focus();
  await otherTab.fill('#move-limit', '30000');
  await otherTab.press('#move-limit', 'Tab');
  await page.locator('#planning-values p', { hasText: '30000' }).waitFor({ timeout: 5000 }).catch(() => {});
  const onChange = () => page.evaluate(() => Boolean(document.activeElement?.closest('#planning-values')) && document.activeElement.textContent === 'Ändern');
  check('a change in another tab keeps the focus on Ändern', await onChange(), await page.evaluate(() => document.activeElement?.outerHTML.slice(0, 80)));
  await otherTab.click('#planning-reset');
  await page.locator('#planning-values p').waitFor({ state: 'detached', timeout: 5000 }).catch(() => {});
  check('reset in another tab: the line goes', await page.locator('#planning-values p').count() === 0);
  // Planung open in two tabs: a change saves only its field, the value the other tab set stays
  await page.goto(`${base}/#/fachleute/planung`);
  await page.locator('#experts-planning').waitFor();
  await otherTab.fill('#move-limit', '20000');
  await otherTab.press('#move-limit', 'Tab');
  await page.fill('#seed', '7');
  await page.press('#seed', 'Tab');
  const both = await page.evaluate(() => JSON.parse(localStorage.getItem('planning-values') ?? 'null'));
  check('Planung in an older tab keeps the value set in the other one', both?.seed === 7 && both?.moveLimit === 20000, JSON.stringify(both));
  // what the browser cannot read as a number is invalid as well, not an emptied field
  await page.click('#seed', { clickCount: 3 });
  await page.keyboard.type('7e');
  await page.press('#seed', 'Tab');
  await page.locator('#toast').filter({ hasText: 'Ungültiger Wert verworfen' }).waitFor({ timeout: 5000 }).catch(() => {});
  check('Planung: a value the browser cannot read is said to be dropped, the start value with it, the other value stays',
    (await page.locator('#toast').innerText().catch(() => '')).includes('Ungültiger Wert verworfen') && await stored() === '{"moveLimit":20000}',
    `${await page.locator('#toast').innerText().catch(() => '')} ${await stored()}`);
  await page.click('#planning-reset');
  await otherTab.close();
  const filled = (await api(page, `/api/plans/${month}`)).plan.assignments;
  const keptCells = cellsOf(kept);
  const filledCells = cellsOf(filled);
  check('Nur Lücken füllen keeps every duty, free day and compensatory rest day', kept.every((x) => !(x.shiftId || x.compRest)
    || filledCells.has(JSON.stringify(x))) && filled.every((y) => !y.compRest || keptCells.has(JSON.stringify(y))));

  // viewers: no solver options, no exports, no closing; the legend without planner-only items
  const viewer = await login('ansicht');
  await open(viewer, 'plan');
  await viewer.evaluate(() => localStorage.setItem('planning-values', JSON.stringify({ seed: 7 })));
  await viewer.reload();
  await viewer.locator('.roster-wrap table').waitFor();
  check('viewer: no menu Plan, no planning values line, no Planen', await viewer.locator('button[aria-controls="plan-menu"], #planning-values').count() === 0
    && await viewer.getByRole('button', { name: 'Planen', exact: true }).count() === 0);
  check('viewer: no rule chips and no cell menu', await viewer.locator('.chips, .chip').count() === 0
    && await viewer.locator('.roster-wrap .cell-btn[aria-haspopup]').count() === 0);
  check('viewer: only Drucken, no output link, exports or closing',
    await viewer.locator('button[data-print]').textContent() === 'Drucken'
    && await viewer.locator('a[href="#/ausgeben"], #output-menu').count() === 0
    && await viewer.getByRole('button', { name: /Export|Monat abschließen/ }).count() === 0);
  await viewer.locator('button[data-print]').click();
  check('viewer prints directly', await viewer.evaluate(() => window.printCalls) === 1);
  await viewer.goto(`${base}/#/ausgeben`);
  await viewer.getByRole('heading', { name: 'Dienstplan Jänner 2027', exact: true }).waitFor();
  check('viewer output route shows Dienstplan', viewer.url().endsWith('#/plan')
    && await viewer.locator('.roster-wrap table').count() === 1);
  await viewer.locator('.legend-button').click();
  check('viewer legend: no on-request marker, no absence types, ABW',
    await viewer.locator('.legend-popover .cell-code.on-request').count() === 0
    && await viewer.locator('.legend-popover .cell-code.absence.tinted').count() === 0
    && await viewer.locator('.legend-popover .cell-code.absence').filter({ hasText: 'ABW' }).count() === 1);
  check('viewer print legend: no absence types', await viewer.locator('.print-only .legend .cell-code.absence.tinted').count() === 0);
  await open(viewer, 'funktionen');
  check('viewer function legend: no on-request marker', await viewer.locator('.legend .cell-code.on-request').count() === 0);
  check('viewer functions: only Drucken, no output link, exports or closing',
    await viewer.locator('button[data-print]').textContent() === 'Drucken'
    && await viewer.locator('a[href="#/ausgeben"], #output-menu').count() === 0
    && await viewer.getByRole('button', { name: /Export|Monat abschließen/ }).count() === 0);
  const printedBefore = await viewer.evaluate(() => window.printCalls);
  await viewer.locator('button[data-print]').click();
  check('viewer prints functions directly', await viewer.evaluate(() => window.printCalls) === printedBefore + 1);
  await viewer.context().close();

  // Several planners: a second open page shows on its own (every 30 s while visible) what someone else changed, but not
  // while a cell popover is open there and not while the tab is hidden (the page clock is run forward)
  const other = await login('planung');
  await other.clock.install();
  await other.goto(`${base}/#/plan`);
  await other.reload();
  await other.locator('.roster-wrap table').waitFor();
  const otherCells = (await api(other, `/api/plans/${month}`)).plan.assignments;
  const visibleOther = new Set(await other.locator('[data-cell]').evaluateAll((els) => els.map((e) => e.dataset.cell)));
  const away = new Set((await api(other, `/api/periods/${month}`)).absences.map((x) => `${x.personId}|${x.date}`));
  const freeCells = otherCells.filter((a) => !a.shiftId && !a.compRest && !a.pinned && visibleOther.has(`${a.personId}|${a.date}`)
    && !away.has(`${a.personId}|${a.date}`));
  const setElsewhere = (cell) => api(page, `/api/plans/${month}/cells`, { method: 'PUT', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ personId: cell.personId, date: cell.date, shiftId: null, compRest: true, pinned: true }) });
  const shown = (cell) => other.locator(`[data-cell="${cell.personId}|${cell.date}"]`).getAttribute('title');
  /** The title of the cell after the page clock ran 31 s, waiting up to 10 s of real time for it to say "fixiert". */
  const afterRefresh = async (cell) => {
    await other.clock.fastForward(31000);
    for (let i = 0; i < 100 && !(await shown(cell)).includes('fixiert'); i++) await new Promise((r) => setTimeout(r, 100));
    return shown(cell);
  };
  await setElsewhere(freeCells[0]);
  check('auto refresh: a change of someone else shows after 30 s', (await afterRefresh(freeCells[0])).includes('fixiert'), await shown(freeCells[0]));
  await other.locator(`[data-cell="${freeCells[1].personId}|${freeCells[1].date}"]`).click();
  await other.locator('.popover').waitFor();
  await setElsewhere(freeCells[2]);
  const whilePopover = await afterRefresh(freeCells[2]);
  check('auto refresh: waits while a cell popover is open', await other.locator('.popover').count() === 1 && !whilePopover.includes('fixiert'), whilePopover);
  await other.keyboard.press('Escape');
  check('auto refresh: after the popover closed it shows', (await afterRefresh(freeCells[2])).includes('fixiert'));
  await other.locator('.legend-button').click();
  await setElsewhere(freeCells[3]);
  check('auto refresh: an open legend does not pause updates', (await afterRefresh(freeCells[3])).includes('fixiert'));
  await other.locator('#roster-names').evaluate((select) => select.dispatchEvent(new Event('change')));
  check('table redraw keeps the legend and its keyboard focus', await legendOpen(other)
    && await other.locator('.legend-popover').evaluate((box) => box.contains(document.activeElement)));
  await other.keyboard.press('Escape');
  check('legend Escape after redraw restores the toolbar button', await other.locator('.legend-button').evaluate((button) => document.activeElement === button));
  await other.evaluate(() => {
    Object.defineProperty(document, 'visibilityState', { configurable: true, get: () => 'hidden' });
    document.dispatchEvent(new Event('visibilitychange'));
  });
  // A question asked while the page clock jumps is answered later in real time. Counted after the reset, or still out
  // when the key is pressed (the page then asks only after the next interval), it made the idle checks fail now and
  // then on a busy runner ("0 / 0"); so each count starts with nothing on its way, and the question after the key is
  // awaited for up to one interval of the page clock.
  const stateAsked = [];
  const stateOut = new Set();
  other.on('request', (r) => { if (r.url().endsWith(`/api/plans/${month}`)) { stateAsked.push(r.url()); stateOut.add(r); } });
  for (const event of ['requestfinished', 'requestfailed']) other.on(event, (r) => stateOut.delete(r));
  /** Until every question asked has its answer, at most 10 s of real time. */
  const settled = async () => {
    for (let i = 0; i < 100 && stateOut.size; i++) await new Promise((r) => setTimeout(r, 100));
  };
  /** Whether a question comes after the page clock ran the given time, waiting up to 5 s of real time for it. */
  const askedAfter = async (ms) => {
    await other.clock.fastForward(ms);
    for (let i = 0; i < 50 && !stateAsked.length; i++) await new Promise((r) => setTimeout(r, 100));
    return stateAsked.length > 0;
  };
  await other.clock.fastForward(95000);
  await new Promise((r) => setTimeout(r, 500));
  check('auto refresh: nothing asked while the tab is hidden', stateAsked.length === 0, String(stateAsked.length));
  await other.evaluate(() => {
    Object.defineProperty(document, 'visibilityState', { configurable: true, get: () => 'visible' });
    document.dispatchEvent(new Event('visibilitychange'));
  });
  await new Promise((r) => setTimeout(r, 500));
  check('auto refresh: asked right away when the tab is shown again', stateAsked.length > 0, String(stateAsked.length));
  // 15 minutes without input: no more requests on its own (the login still ends after inactivity); a key resumes
  await other.clock.fastForward(16 * 60 * 1000);
  await settled();
  stateAsked.length = 0;
  await other.clock.fastForward(61000);
  await new Promise((r) => setTimeout(r, 500));
  await settled();
  const idleAsked = stateAsked.length;
  await other.keyboard.press('Shift');
  const idleResumed = await askedAfter(31000);
  check('auto refresh: stops after 15 minutes without input, a key resumes it', idleAsked === 0 && idleResumed, `${idleAsked} / ${stateAsked.length}`);
  // Ausgeben asks the same way: not while hidden, not after 15 minutes without input (the login can then end); its
  // answers come late here, as from a busy server
  await other.route(`**/api/plans/${month}`, async (route) => {
    if (route.request().method() === 'GET') await new Promise((r) => setTimeout(r, 1500));
    await route.continue().catch(() => {});
  });
  await other.goto(`${base}/#/ausgeben`);
  await other.locator('#output-print').waitFor();
  const setVisible = (visible) => other.evaluate((v) => {
    Object.defineProperty(document, 'visibilityState', { configurable: true, get: () => (v ? 'visible' : 'hidden') });
    document.dispatchEvent(new Event('visibilitychange'));
  }, visible);
  await setVisible(false);
  await settled();
  stateAsked.length = 0;
  await other.clock.fastForward(95000);
  await new Promise((r) => setTimeout(r, 500));
  const outputHidden = stateAsked.length;
  await setVisible(true);
  await askedAfter(0);
  check('output: nothing asked while the tab is hidden, asked again when shown', outputHidden === 0 && stateAsked.length > 0,
    `${outputHidden} / ${stateAsked.length}`);
  await other.clock.fastForward(16 * 60 * 1000);
  await settled();
  stateAsked.length = 0;
  await other.clock.fastForward(61000);
  await new Promise((r) => setTimeout(r, 500));
  await settled();
  const outputIdle = stateAsked.length;
  await other.keyboard.press('Shift');
  await askedAfter(11000);
  check('output: stops asking after 15 minutes without input, a key resumes it', outputIdle === 0 && stateAsked.length > 0,
    `${outputIdle} / ${stateAsked.length}`);
  await other.goto(`${base}/#/plan`);
  await other.locator('.roster-wrap table').waitFor();
  for (const cell of [freeCells[0], freeCells[2], freeCells[3]]) {
    await api(page, `/api/plans/${month}/cells`, { method: 'PUT', headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ ...cell, shiftId: null, compRest: false, pinned: false }) });
  }

  // closing the month: checklist; with an open item (plan out of date) only after "Trotzdem abschließen"
  const period = await api(page, `/api/periods/${month}`);
  await api(page, `/api/periods/${month}`, { method: 'PUT', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(period) });
  await open(page, 'plan');
  // "Plan veraltet": the reasons behind a help button next to the badge, by keyboard (Tab, Enter) and as a status
  const staleHelp = page.getByRole('button', { name: 'Hilfe: Plan veraltet: neu planen' });
  await staleHelp.focus();
  await page.keyboard.press('Enter');
  const staleBox = page.locator('body > .info-text[role="status"]');
  await staleBox.waitFor({ timeout: 5000 }).catch(() => {});
  check('Plan veraltet: the reasons are reached by keyboard and read as a status', await staleHelp.getAttribute('aria-expanded') === 'true'
    && (await staleBox.innerText()).includes('nach dieser Planung geändert'), await staleBox.innerText().catch(() => 'no help text'));
  await page.keyboard.press('Escape');
  const closeDialog = async () => {
    await page.goto(`${base}/#/ausgeben`);
    await page.getByRole('button', { name: 'Monat abschließen …', exact: true }).click();
    await page.locator('dialog.dialog[open]').waitFor();
  };
  // a double click opens one dialog; the button stays locked while it is open
  await page.goto(`${base}/#/ausgeben`);
  await page.getByRole('button', { name: 'Monat abschließen …', exact: true }).dblclick();
  await page.locator('dialog.dialog[open]').first().waitFor();
  await page.waitForTimeout(1000);
  check('closing: a double click opens one dialog, the button locked meanwhile', await page.locator('dialog.dialog').count() === 1
    && await page.getByRole('button', { name: 'Monat abschließen …', exact: true }).isDisabled());
  await page.keyboard.press('Escape');
  await page.locator('dialog').waitFor({ state: 'detached' });
  await closeDialog();
  const list = await page.locator('dialog .checklist li').allInnerTexts();
  check('checklist of three items', list.length === 3, list.join(' | '));
  const after = await page.locator('#close-month-after').innerText();
  check('the dialog says what follows: read only, where to reopen',
    after.includes('nur noch lesbar') && after.includes('„Ausgeben → Monate“'), after);
  check('plan out of date is open', await page.locator('dialog .checklist li.open').filter({ hasText: 'Plan veraltet' }).count() === 1);
  const confirmButton = page.locator('dialog').getByRole('button', { name: 'Monat abschließen' });
  check('closing needs the second confirm', await confirmButton.isDisabled());
  await page.locator('#close-anyway').check();
  check('"Trotzdem abschließen" enables closing', await confirmButton.isEnabled());
  await page.keyboard.press('Escape');
  await page.locator('dialog').waitFor({ state: 'detached' });
  check('Escape cancels', await page.locator('dialog').count() === 0
    && (await api(page, `/api/plans/${month}`)).plan.status !== 'CLOSED');
  check('Escape restores closing button focus', await page.getByRole('button', { name: 'Monat abschließen …' })
    .evaluate((button) => button === document.activeElement));
  await closeDialog();
  await page.locator('#close-anyway').check();
  await confirmButton.click();
  await page.locator('#main p a[href="#/monate"]').waitFor();
  check('closed month: explanation and reopening link replace closing',
    (await page.locator('#main').innerText()).includes('Der Monat ist abgeschlossen.')
    && await page.locator('#main p a[href="#/monate"]').textContent() === 'Ausgeben → Monate'
    && await page.getByRole('button', { name: 'Monat abschließen …' }).count() === 0);
  await open(page, 'plan');
  check('month closed', (await api(page, `/api/plans/${month}`)).plan.status === 'CLOSED'
    && (await page.locator('.status-details').innerText()).includes('Status: abgeschlossen'));
  await other.clock.fastForward(31000);
  // the refresh loads the figures of the plan too: up to 10 s of real time, as in afterRefresh
  await other.locator('.status-details').filter({ hasText: 'abgeschlossen' }).waitFor({ timeout: 10000 }).catch(() => {});
  check('auto refresh: the other page shows that the month was closed', (await other.locator('.status-details').innerText()).includes('Status: abgeschlossen'));
  await other.context().close();
  await page.context().close();

  // ---- the timeline without color-mix(), light-dark(), container queries and "overflow: clip", as in Safari 15.4 (macOS
  // 12.3): this browser gets the style sheets with those names unknown to it. It shows the fallbacks, not Safari itself ----
  for (const theme of ['light', 'dark']) {
    const old = await login('planung');
    // from Safari 16.4 on; an error of the page fails the check
    await old.addInitScript(() => { delete Document.prototype.adoptedStyleSheets; });
    await old.route('**/*.css', async (r) => {
      const response = await r.fetch();
      const body = (await response.text()).replace(/color-mix\(|light-dark\(|@container|@property|@starting-style|container-type/g, (x) => x.replace(/[a-z]/, 'no-$&'))
        .replace(/(overflow[\w-]*\s*:\s*)clip/g, '$1no-clip');
      await r.fulfill({ response, body });
    });
    await old.emulateMedia({ colorScheme: theme });
    await old.goto(`${base}/#/zeitachse`);
    await old.reload();
    const duty = old.locator('.timeline-host .b-sch-event', { hasText: /\w/ }).first();
    await duty.waitFor();
    check(`timeline without color-mix, ${theme}: the style sheets are those of an old browser`, await old.evaluate(() => document.documentElement.dataset.theme) === theme
      && await old.evaluate(() => [...document.styleSheets].some((s) => [...s.cssRules].some((r) => r.conditionText?.includes('no-color-mix')))));
    /** The text on its background: the contrast (WCAG), 0 on a background that is no plain colour. */
    const contrast = (locator) => locator.evaluate((el) => {
      const rgb = (c) => c.match(/^rgba?\((\d+), (\d+), (\d+)(?:, ([\d.]+))?\)$/)?.slice(1).map((x) => (x == null ? 1 : Number(x)));
      const light = (c) => c.slice(0, 3).map((x) => x / 255).map((x) => (x <= 0.04045 ? x / 12.92 : ((x + 0.055) / 1.055) ** 2.4)).reduce((sum, x, i) => sum + x * [0.2126, 0.7152, 0.0722][i], 0);
      let box = el;
      while (getComputedStyle(box).backgroundImage === 'none' && rgb(getComputedStyle(box).backgroundColor)?.[3] === 0) box = box.parentElement;
      if (getComputedStyle(box).backgroundImage !== 'none') return 0;
      const [a, b] = [light(rgb(getComputedStyle(el).color)), light(rgb(getComputedStyle(box).backgroundColor))].sort((x, y) => y - x);
      return Math.round(((a + 0.05) / (b + 0.05)) * 10) / 10;
    });
    for (const mode of ['day', 'week']) {
      await old.selectOption('#tl-mode', mode);
      await old.waitForTimeout(500); // drawn anew
      await duty.waitFor();
      const name = old.locator('.timeline-host .b-grid-row', { has: old.locator('.b-grid-cell:not(.b-time-axis-cell)') }).first().locator('.b-grid-cell').first();
      const states = { duty: await contrast(duty), name: await contrast(name) };
      await name.hover();
      await old.waitForTimeout(400); // the colours change over a moment
      states.nameHovered = await contrast(name);
      await duty.hover();
      await old.waitForTimeout(400);
      states.dutyHovered = await contrast(duty);
      await duty.click();
      await old.mouse.move(0, 0);
      await old.waitForTimeout(400);
      states.dutyChosen = await contrast(duty);
      states.nameChosen = await contrast(old.locator('.timeline-host .b-grid-row.b-selected .b-grid-cell').first());
      check(`timeline without color-mix, ${theme}, ${mode}: names and duties readable, also hovered and chosen`, Object.values(states).every((c) => c >= 4.5), JSON.stringify(states));
      check(`timeline without color-mix, ${theme}, ${mode}: a long name stays in its column`, await name.evaluate((el) => getComputedStyle(el).overflowX) === 'hidden');
      if (process.env.SHOTS) await old.screenshot({ path: join(process.env.SHOTS, `zeitachse-alt-${theme}-${mode}.png`) });
    }
    await old.context().close();
  }
} finally {
  await browser.close();
  server.kill();
}
if (failed) process.exit(1);
console.log('plan views ok');
