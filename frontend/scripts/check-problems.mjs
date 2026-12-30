// Prüfen is a tab of Planen, alongside Dienstplan, Eingaben and Fairness.
// Playwright check of the Prüfen page and the fairness measure. On the demo data with some duties freed, one duty
// too many and some master data changed, planners see a verdict first (what to do first, or nothing to do), the rule
// violations, the open demand right after them, the figures of the plan, then the notes on quality and overstaffing (no
// errors, collapsed, grouped and filtered), all groups open; the open demand by day with who could take it, links to the Zeitachse on the area and day of an entry, and the master data checks
// with what to do and a link (demand nobody can be planned for to its marked row in Stammdaten); viewers have no
// Prüfen (its address shows the Dienstplan) and no problem list from the API. The fairness page: "Fällt auf" in plain
// sentences counted in duties (the same for both roles, the reasons the data give for planners only), the key figures as charts (four for planners, three for viewers:
// no hours against the goal), then all metrics behind a disclosure, with the loads the fairness rules compare and the
// measure in one sentence for planners; the table scrolls in its own box at 1440 px with the name column fixed.
// Demo data of the dev server (mock API).
//   npm run build && node scripts/check-problems.mjs     (Chromium via `npx playwright install chromium`)
import { spawn } from 'node:child_process';
import { createServer } from 'node:net';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { launchBrowser } from './browser.mjs';
import { openDuties } from '../src/lib/plan-status.js';
import { parseLocalDateTime } from '../src/lib/dates.js';
import { windowOverlapsShift } from '../src/lib/functions-model.js';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
const month = '2027-01';
const port = await new Promise((resolve) => {
  const s = createServer().listen(0, () => { const p = s.address().port; s.close(() => resolve(p)); });
});
const server = spawn(process.execPath, [join(root, 'scripts', 'dev-server.mjs'), String(port)], { stdio: ['ignore', 'pipe', 'inherit'] });
await new Promise((resolve) => server.stdout.on('data', (d) => { if (String(d).includes('dev server on')) resolve(); }));
const base = `http://localhost:${port}`;

let failed = false;
/** Waits up to 5 s for a condition of the script itself (a caught request). */
async function expectSoon(cond) {
  for (let i = 0; i < 50 && !cond(); i++) await new Promise((r) => setTimeout(r, 100));
}
const check = (name, ok, detail = '') => {
  console.log(`${ok ? 'ok  ' : 'FAIL'} ${name}${detail ? `: ${detail}` : ''}`);
  if (!ok) failed = true;
};

const browser = await launchBrowser();
try {
  const login = async (user) => {
    const context = await browser.newContext({ locale: 'de-DE', viewport: { width: 1400, height: 1000 }, colorScheme: 'light' });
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
  // Master data: one person without areas, one with a usual distribution summing to 80 %, an area without demand.
  const changed = await page.evaluate(async (m) => {
    await fetch('/api/import/demo', { method: 'POST' });
    const dataset = await (await fetch('/api/dataset')).json();
    const [noArea, badMix] = dataset.people.filter((p) => !p.shiftMix);
    noArea.areaIds = [];
    badMix.shiftMix = { categories: { DAY: 0.5, LATE: 0.3 }, areas: {} };
    const area = dataset.areas.at(-1).id;
    dataset.demand = dataset.demand.filter((d) => d.areaId !== area);
    // an area nobody has, with demand on the last day: nobody can be planned for it
    dataset.areas.push({ id: 'NIEMAND', name: 'Niemand' });
    dataset.demand.push({ areaId: 'NIEMAND', days: [], date: `${m}-31`, from: '07:00', to: '13:00', min: 1, max: null });
    dataset.periods = [await (await fetch(`/api/periods/${m}`)).json()];
    await fetch('/api/import/dataset', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ ...dataset, version: 2 }) });
    await fetch(`/api/plans/${m}/solve`, { method: 'POST', headers: { 'Content-Type': 'application/json', 'If-Match': 'none' }, body: '{"seed":1,"timeLimitSeconds":1}' });
    return { noArea: noArea.id, badMix: badMix.id, area, demandIndex: dataset.demand.length - 1 };
  }, month);
  await page.waitForTimeout(1500);
  // Plan: two duties of an area with a maximum freed (gaps), one more duty there than allowed (overstaffing).
  const lf = await page.evaluate(async (m) => {
    const put = (body) => fetch(`/api/plans/${m}/cells`, { method: 'PUT', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) });
    const plan = (await (await fetch(`/api/plans/${m}`)).json()).plan;
    const dataset = await (await fetch('/api/dataset')).json();
    const lfShifts = new Set(dataset.shifts.filter((s) => s.areaId === 'LF').map((s) => s.id));
    const freed = plan.assignments.filter((a) => lfShifts.has(a.shiftId) && !a.pinned).slice(0, 2);
    for (const a of freed) await put({ ...a, shiftId: null, pinned: true });
    const day = `${m}-20`;
    const busy = new Set(plan.assignments.filter((a) => a.date === day && a.shiftId).map((a) => a.personId));
    const extra = dataset.people.find((p) => p.areaIds.includes('LF') && !busy.has(p.id));
    await put({ personId: extra.id, date: day, shiftId: 'LF-T', compRest: false, pinned: true });
    return { freed: freed.length, extra: extra.id };
  }, month);
  check('demo plan has duties to free', lf.freed === 2);

  await page.goto(`${base}/#/pruefen`);
  await page.locator('#check-data').waitFor();
  if (await page.locator('#main details').count() !== 1) throw new Error('Prüfen must have exactly one disclosure');
  check('Prüfen has the Planen tabs', (await page.locator('.page-tabs a').allTextContents()).join('|')
    === 'Dienstplan|Eingaben|Prüfen|Fairness');

  // Verdict and order: the rule violations, the open demand right after them, the notes on quality collapsed
  const sums = await page.evaluate(async (m) => {
    const a = await (await fetch(`/api/plans/${m}/analysis`)).json();
    return { hard: a.hardViolations, gaps: a.gaps, hours: a.uncoveredHours, shifts: (await (await fetch('/api/dataset')).json()).shifts };
  }, month);
  const open = openDuties(sums.gaps, sums.shifts);
  const verdict = await page.locator('#check-verdict .plan-headline').innerText();
  check('the verdict says what to do first', sums.hard === 0 && open === 0 ? verdict === 'Nichts zu tun: 0 Regelverstöße, 0 offene Dienste'
    : verdict.startsWith('Zuerst: ') && verdict.includes(`${open} offene`) && (sums.hard === 0 || verdict.includes('Regelverstö')), verdict);
  check('on top only what to do: no note on what is no error', await page.locator('#check-verdict p.muted').count() === 0);
  const order = await page.locator('#main section.check-section, #main #check-verdict, #main #check-notes')
    .evaluateAll((els) => els.filter((e) => !e.parentElement.closest('#check-notes')).map((e) => e.id));
  // the rule violations and the open demand only when there are some; then the notes in one fold; the master data last
  const expected = ['check-verdict', sums.hard > 0 && 'check-problems', open > 0 && 'check-gaps', 'check-notes', 'check-data'].filter(Boolean);
  check('order: verdict, rule violations and open demand if any, the notes in one fold, master data', order.join() === expected.join(), order.join());
  check('the open demand is titled Lücken', open === 0 || (await page.locator('#check-gaps h2').innerText()).startsWith('Lücken'));
  check('only the notes collapse', await page.locator('#main details[open]').count() === 0 && await page.locator('#main details').count() === 1);
  const notes = page.locator('#check-notes');
  check('the notes fold is titled Hinweise zur Qualität, with their number', await notes.locator('.fold-title').innerText() === 'Hinweise zur Qualität' && /^\d+$/.test(await notes.locator('.fold-count').innerText()) && (await notes.locator('.fold-info').innerText()).startsWith('am häufigsten: '),
    await notes.locator('> summary').innerText());
  await notes.locator('> summary').focus();
  await page.keyboard.press('Enter');
  check('Enter opens the card', await notes.evaluate((d) => d.open));
  await page.keyboard.press('Space');
  check('Space closes the card', await notes.evaluate((d) => !d.open));
  await page.emulateMedia({ media: 'print' });
  check('closed card content is visible in print', await notes.locator('.fold-body').evaluate((body) => body.getBoundingClientRect().height > 0)
    && await notes.evaluate((d) => getComputedStyle(d, '::details-content').contentVisibility === 'visible'));
  await page.emulateMedia({ media: 'screen' });
  await notes.locator('> summary').click();
  const pageText = await page.locator('#main').innerText();
  check('no "kein Fehler" on the page: Fehler is only for real errors', !/kein(e)? Fehler/i.test(pageText), String(pageText.match(/kein(e)? Fehler/gi)));
  check('the quality chips are labelled Betroffene Regeln', await page.locator('#check-figures .chips[aria-label="Betroffene Regeln"]').count() === 1);
  check('figures, notes and hours accounts inside the fold, no fold in the fold', await notes.locator('#check-figures').count() === 1
    && await notes.locator('#check-quality').count() === 1 && await page.locator('details.check-quality').count() === 0);
  // the three largest first: before the figures, by their entries, largest first, each filters the list
  check('the three largest first in the fold, before the figures', await page.evaluate(() => Boolean(document.querySelector('#check-top')
    ?.compareDocumentPosition(document.querySelector('#check-figures')) & Node.DOCUMENT_POSITION_FOLLOWING)));
  const top = await notes.locator('#check-top li').evaluateAll((li) => li.map((x) => [x.dataset.rule, Number(x.dataset.count)]));
  const byRule = await notes.locator('#check-quality .check-list > li').evaluateAll((li) => li.map((x) => x.dataset.rule));
  const counts = [...byRule.reduce((m, r) => m.set(r, (m.get(r) ?? 0) + 1), new Map())].sort((a, b) => b[1] - a[1]);
  check('the three largest notes first, by their entries', top.length === Math.min(3, counts.length) && top.every(([r, n], i) => n === counts[i][1] && n >= (counts[3]?.[1] ?? 0))
    && top.every(([r, n]) => counts.find((c) => c[0] === r)?.[1] === n), `${JSON.stringify(top)} ${JSON.stringify(counts.slice(0, 4))}`);
  await notes.locator('#check-top li button').first().click();
  const filtered = await notes.locator('#check-quality .check-list > li').evaluateAll((li) => li.map((x) => x.dataset.rule));
  check('a largest note filters the list to its rule', filtered.length === top[0][1] && filtered.every((r) => r === top[0][0])
    && await page.inputValue('#check-filter-rule') === top[0][0], filtered.join());
  await page.selectOption('#check-filter-rule', '*');
  check('no "Strafen" on the page', !/Strafe/.test(await page.locator('#main').innerText()));

  // Problem list (the notes on quality)
  const problems = page.locator('#check-quality');
  const items = problems.locator('.check-list > li');
  check('problem list has entries', (await items.count()) > 0, String(await items.count()));
  check('problem list shows the overstaffing', (await problems.locator('li[data-rule=overstaffing]').count()) > 0);
  check('problem list shows a quality rule', (await problems.locator('li[data-level=SOFT]').count()) > 0);
  check('entries of a person link to the person page', (await problems.locator('li a[href^="#/person/"]').count()) > 0);
  await page.selectOption('#check-group', 'person');
  const headings = await problems.locator('.check-group > .check-subheading').allTextContents();
  check('grouped by person, the overstaffing is under "ohne Person"', headings.some((x) => x.startsWith('ohne Person')), headings.at(-1));
  check('grouped by person, the entries keep their links', (await problems.locator('li a[href^="#/person/"]').count()) > 0
    && (await problems.locator('li[data-rule=overstaffing] a[href^="#/zeitachse/"]').count()) > 0);
  await page.selectOption('#check-filter-rule', 'overstaffing');
  const rules = await problems.locator('.check-list > li').evaluateAll((li) => li.map((x) => x.dataset.rule));
  check('the rule filter keeps only that rule', rules.length > 0 && rules.every((r) => r === 'overstaffing'), rules.join());
  await page.selectOption('#check-filter-rule', '*');
  await page.selectOption('#check-group', 'day');
  const days = await problems.locator('.check-group > .check-subheading').allTextContents();
  check('grouped by day, the whole month first, then the days', days[0].startsWith('ganzer Monat')
    && days.slice(1).length > 0 && days.slice(1).every((x) => /^\S+ \d{2}\.\d{2}\. · \d+$/.test(x)), days.join('|'));
  // an entry of a person on a day links to that cell in the Dienstplan (mouse); the plan opens with the keyboard on it
  // (the demo hits of the mock have no such entry among the notes: one is added)
  const someone = await page.evaluate(async () => (await (await fetch('/api/dataset')).json()).people[0].id);
  await page.route(`**/api/plans/${month}/problems`, async (route) => {
    const res = await route.fetch();
    await route.fulfill({ response: res, json: [...await res.json(), { personId: someone, constraintId: 'blockLength', level: 'SOFT',
      date: `${month}-05`, score: -5, text: 'Einzeldienst.' }] });
  });
  await page.reload();
  await page.locator('#check-notes > summary').click();
  const cellLink = problems.locator(`.check-list > li a[href="#/plan/${someone}/${month}-05"]`).first();
  await cellLink.click();
  const target = `${someone}|${month}-05`;
  // the plan of the month is drawn from the answers of the mock, which take seconds on a busy machine (7 s measured
  // with the machine's two cores shared with six busy loops), so a stall of the runner must not fail the check
  await page.waitForFunction((key) => document.activeElement?.dataset?.cell === key, target, { timeout: 60000 }).catch(() => {});
  check('Prüfen: a day of a person opens the Dienstplan on that cell', page.url().includes('#/plan/')
    && await page.evaluate(() => document.activeElement?.dataset?.cell) === target, target);
  await page.unroute(`**/api/plans/${month}/problems`);
  await page.goBack();
  await page.locator('#check-gaps').waitFor({ timeout: 60000 });

  // Open demand
  const gaps = page.locator('#check-gaps');
  const headline = (await gaps.locator('.check-headline').textContent()) ?? '';
  check('open demand has the headline of the Dienstplan', /^\d+ Dienste? offen \([\d,  ]+ Stunden unbesetzt\)$/.test(headline), headline);
  check('one table row per gap, initially at most 20 visible', await gaps.locator('tbody tr').count() === sums.gaps.length
    && await gaps.locator('tbody tr:visible').count() === Math.min(20, sums.gaps.length));
  const firstGap = [...sums.gaps].sort((a, b) => a.from.localeCompare(b.from) || a.areaId.localeCompare(b.areaId))[0];
  const wholeDay = parseLocalDateTime(firstGap.to) - parseLocalDateTime(firstGap.from) >= 1440;
  const firstCodes = sums.shifts.filter((s) => s.areaId === firstGap.areaId && (wholeDay
    || windowOverlapsShift({ from: firstGap.from.slice(11, 16), to: firstGap.to.slice(11, 16) }, s))).map((s) => s.code);
  await gaps.locator('tbody tr').first().locator('.info-btn').click();
  check('the first gap names exactly its functions', firstCodes.length > 0
    && await page.locator('.info-text').innerText() === `Funktionen: ${firstCodes.join(', ')}`);
  await page.keyboard.press('Escape');
  await gaps.locator('tr.gap-item button', { hasText: 'Wer kann einspringen?' }).first().click();
  await page.locator('.popover .candidates[data-loaded]').first().waitFor();
  check('who could be asked loads on demand', (await page.locator('.popover .candidates[data-loaded]').count()) === 1);
  const askButton = gaps.locator('.candidate-button').first();
  await page.keyboard.press('Escape');
  check('Escape closes candidates and restores focus', await page.locator('.popover').count() === 0
    && await askButton.evaluate((b) => b === document.activeElement) && await askButton.getAttribute('aria-expanded') === 'false');
  await page.keyboard.press('Enter');
  await page.locator('.popover .candidates[data-loaded]').first().waitFor();
  check('candidates float outside the gap table', await gaps.locator('.candidates').count() === 0);
  await page.locator('main h1').click();
  check('outside click closes candidates', await page.locator('.popover').count() === 0);
  await askButton.focus();
  await page.keyboard.press('Space');
  await page.locator('.popover .candidates[data-loaded]').first().waitFor();
  await page.keyboard.press('Escape');
  check('status card has two facts and one gap action', await page.locator('#check-verdict .status-facts > span').count() === 2
    && await page.locator('#check-verdict button').count() === 1 && await page.locator('#check-verdict button').innerText() === 'Zur ersten Lücke');
  const hoursText = `${Number(sums.hours).toLocaleString('de-AT', { maximumFractionDigits: 1 })} Stunden unbesetzt`;
  check('status card and gap headline show the uncovered hours value',
    await page.locator('#check-verdict .status-facts > span').first().innerText() === hoursText && headline.includes(hoursText), hoursText);
  await page.locator('#check-verdict button').click();
  check('gap action focuses the first visible row', await gaps.locator('tbody tr').first().evaluate((r) => document.activeElement === r));
  const gapAnalysisUrl = `**/api/plans/${month}/analysis`;
  for (const [count, uncoveredHours, expectedHours] of [[21, 17, '17'], [3, 17.5, '17,5'], [20, 0, '0']]) {
    await page.route(gapAnalysisUrl, async (route) => {
      const a = await (await route.fetch()).json();
      await route.fulfill({ json: { ...a, gaps: sums.gaps.slice(0, count), uncoveredHours } });
    });
    await page.reload();
    await gaps.locator('tbody tr').first().waitFor();
    const showAll = gaps.getByRole('button', { name: `Alle ${count} Lücken zeigen`, exact: true });
    check(`${count} gaps: initially at most 20 rows, show-all only when needed`, await gaps.locator('tbody tr:visible').count() === Math.min(20, count)
      && await showAll.count() === (count > 20 ? 1 : 0));
    const expected = `${expectedHours} Stunden unbesetzt`;
    check(`${count} gaps: identical hours with their value`, await page.locator('#check-verdict .status-facts > span').first().innerText() === expected
      && (await gaps.locator('.check-headline').innerText()).includes(expected), expected);
    await page.emulateMedia({ media: 'print' });
    check(`${count} gaps: print shows every row without the show-all button`, await gaps.locator('tbody tr:visible').count() === count && !await showAll.isVisible());
    await page.emulateMedia({ media: 'screen' });
    check(`${count} gaps: print does not expand the screen table`, await gaps.locator('tbody tr:visible').count() === Math.min(20, count));
    if (count > 20 && await showAll.count()) {
      await showAll.focus();
      await page.keyboard.press('Enter');
      check('show-all reveals every gap and keeps focus in the table', await gaps.locator('tbody tr:visible').count() === count
        && !await showAll.isVisible() && await gaps.locator('tbody tr').nth(20).evaluate((row) => row === document.activeElement));
      await page.reload();
      await gaps.locator('tbody tr').first().waitFor();
      check('show-all is not remembered after reload', await gaps.locator('tbody tr:visible').count() === 20 && await showAll.isVisible());
    }
    await page.unroute(gapAnalysisUrl);
  }
  // a closed month: nobody can be asked, a duty cannot be set
  await page.evaluate(async (m) => {
    const now = await (await fetch(`/api/plans/${m}`)).json();
    await fetch(`/api/plans/${m}/finalize`, { method: 'POST', headers: { 'If-Match': now.plan?.updated ?? 'none' } });
  }, month);
  await page.reload();
  await page.locator('#check-gaps tr.gap-item').first().waitFor({ state: 'attached' });
  check('closed month: no empty action column', await gaps.locator('thead th').count() === 4);
  check('closed month: no "Wer kann einspringen?"', (await page.locator('#check-gaps tr.gap-item .candidate-button').count()) === 0);
  await page.evaluate((m) => fetch(`/api/plans/${m}/reopen`, { method: 'POST' }), month);

  // Zeitachse links: an overstaffing and a gap open the Zeitachse on their area and day
  const timelineAt = async (link) => {
    const href = await link.getAttribute('href');
    await link.click();
    await page.locator('#tl-date').waitFor();
    return { href, area: await page.locator('#tl-area').inputValue(), date: await page.locator('#tl-date').inputValue(),
      mode: await page.locator('#tl-mode').inputValue() };
  };
  await page.goto(`${base}/#/pruefen`);
  await page.locator('#check-notes > summary').click();
  await page.selectOption('#check-filter-rule', 'overstaffing');
  const over = await timelineAt(page.locator('#check-quality li[data-rule=overstaffing] a', { hasText: 'Zeitachse' }).first());
  check('Zeitachse link of the overstaffing opens its area and day', over.area === 'LF' && over.date === `${month}-20` && over.mode === 'day',
    JSON.stringify(over));
  await page.goto(`${base}/#/pruefen`);
  const gapLink = page.locator('#check-gaps tr.gap-item a[href^="#/zeitachse/"]').first();
  await gapLink.waitFor();
  const [, gapArea, gapDate] = (await gapLink.getAttribute('href')).match(/^#\/zeitachse\/([^/]+)\/(\d{4}-\d{2}-\d{2})$/) ?? [];
  const gapTl = await timelineAt(gapLink);
  check('Zeitachse link of a gap opens its area and day', gapArea && gapTl.area === gapArea && gapTl.date === gapDate, JSON.stringify(gapTl));

  const timelineAsk = page.locator('.gap-list .candidate-button').first();
  await timelineAsk.focus();
  await page.keyboard.press('Space');
  await page.locator('.popover .candidates[data-loaded]').first().waitFor();
  check('Zeitachse: candidates in a popover, no inserted table row', await page.locator('.gap-list .candidates, .candidates-row').count() === 0);
  await page.keyboard.press('Escape');
  check('Zeitachse: Escape restores the gap button', await timelineAsk.evaluate((b) => document.activeElement === b)
    && await page.locator('.popover').count() === 0);
  let releaseCandidates;
  const pendingCandidates = new Promise((resolve) => { releaseCandidates = resolve; });
  await page.route('**/candidates?*', async (route) => { await pendingCandidates; await route.continue(); });
  await timelineAsk.click();
  const oldGapButton = await timelineAsk.elementHandle();
  await page.setViewportSize({ width: 1300, height: 900 });
  await page.waitForFunction((button) => !button.isConnected, oldGapButton);
  check('Zeitachse: resizing closes candidates and focuses the replacement gap button', await page.locator('.popover').count() === 0
    && await timelineAsk.evaluate((b) => document.activeElement === b));
  const lateResponse = page.waitForResponse((response) => response.url().includes('/candidates?'));
  releaseCandidates();
  await (await lateResponse).finished();
  await page.unrouteAll({ behavior: 'wait' });
  await page.evaluate(() => new Promise((resolve) => requestAnimationFrame(resolve)));
  check('Zeitachse: the late candidate response leaves the popover closed and focus on the new button',
    await page.locator('.popover').count() === 0 && await timelineAsk.evaluate((b) => document.activeElement === b));
  await page.keyboard.press('Enter');
  await page.locator('.popover .candidates[data-loaded]').first().waitFor();
  await page.keyboard.press('Escape');
  check('Zeitachse: the replacement button opens candidates and receives focus after Escape',
    await timelineAsk.evaluate((b) => document.activeElement === b) && await page.locator('.popover').count() === 0);
  await timelineAsk.click();
  await page.locator('.popover .candidates[data-loaded]').first().waitFor();
  await page.selectOption('#tl-date', `${month}-02`);
  check('Zeitachse: changing the date closes candidates', await page.locator('.popover').count() === 0);

  // Master data checks
  await page.goto(`${base}/#/pruefen`);
  await page.locator('#check-data').waitFor();
  const data = page.locator('#check-data');
  const kinds = await data.locator('.check-list > li').evaluateAll((li) => li.map((x) => x.dataset.kind));
  for (const kind of ['noArea', 'mixSum', 'areaNoDemand', 'demandNoPeople']) check(`master data check ${kind}`, kinds.includes(kind), kinds.join());
  const noArea = data.locator('li[data-kind=noArea]').first();
  check('a finding says what to do', ((await noArea.textContent()) ?? '').includes('Bereich zuordnen'));
  check('a finding links to the person and to Stammdaten', (await noArea.locator(`a[href="#/person/${changed.noArea}"]`).count()) === 1
    && (await noArea.locator('a[href="#/stammdaten"]').count()) === 1);
  await noArea.locator(`a[href="#/person/${changed.noArea}"]`).click();
  await page.waitForURL((u) => u.hash === `#/person/${changed.noArea}`);
  check('the link opens the person page', true);
  // demand nobody can be planned for links to its row in Stammdaten, which is marked
  await page.goto(`${base}/#/pruefen`);
  const demand = page.locator('#check-data li[data-kind=demandNoPeople]');
  await demand.waitFor();
  const demandText = (await demand.textContent()) ?? '';
  check('demand nobody can be planned for names area, day and time', demandText.includes('Bereich Niemand, 31.1. 07:00-13:00: an 1 Tag kann niemand eingeplant werden'), demandText);
  const demandLink = demand.locator(`a[href="#/stammdaten/bedarf/${changed.demandIndex}"]`);
  check('the finding links to its demand row', (await demandLink.count()) === 1);
  await demandLink.click();
  await page.waitForURL((u) => u.hash === `#/stammdaten/bedarf/${changed.demandIndex}`);
  const row = page.locator('[data-table="demand"] tr.row-target');
  await row.waitFor();
  const rowText = (await row.textContent()) ?? '';
  check('the demand row is marked and in view', (await row.getAttribute('data-row')) === String(changed.demandIndex)
    && rowText.includes('Niemand') && rowText.includes('07:00') && await row.evaluate((tr) => {
      const r = tr.getBoundingClientRect();
      return r.top >= 0 && r.bottom <= innerHeight;
    }), rowText);
  // Bedarf is grouped by area in the order of the areas, with the area as a heading; editing a row works as before
  const areaOrder = await page.evaluate(async () => (await (await fetch('/api/dataset')).json()).areas.map((a) => a.name));
  const areaHeadings = await page.locator('[data-table="demand"] tr.group th').allTextContents();
  check('Bedarf: grouped by area in the order of the areas', areaHeadings.length > 1
    && areaHeadings.join('|') === areaOrder.filter((a) => areaHeadings.includes(a)).join('|'), areaHeadings.join('|'));
  // (the mock keeps master data other than people unchanged: the request is caught and checked instead)
  const fromCell = (await row.locator('td').nth(2).textContent()) ?? '';
  let sent = null;
  await page.route('**/api/dataset/demand/*', async (route) => {
    sent = { url: new URL(route.request().url()).pathname, method: route.request().method(), body: route.request().postDataJSON() };
    await route.fulfill({ status: 204 });
  });
  await row.locator('button[data-kind="demand"]').click();
  const formFrom = await page.locator('[data-table="demand"] tr.edit-row #f-from').inputValue();
  await page.locator('[data-table="demand"] tr.edit-row #f-min').fill('2');
  await page.locator('[data-table="demand"] tr.edit-row #f-max').fill('');
  await page.locator('[data-table="demand"] tr.edit-row button[type="submit"]').click();
  await expectSoon(() => sent != null);
  check('Bedarf: editing a grouped row opens its values and saves it under its own position', formFrom === fromCell.trim()
    && sent?.method === 'PUT' && sent.url === `/api/dataset/demand/${changed.demandIndex}` && sent.body?.min === 2, JSON.stringify({ formFrom, fromCell, sent }));
  await page.locator('tr.edit-row').waitFor({ state: 'detached' }); // saved: until the answer is there, leaving the page asks
  await page.unroute('**/api/dataset/demand/*');

  // The verdict without gaps (injected into the analysis): nothing to do; with rule violations (injected into the
  // analysis and the problem list): those first, listed by rule under "Regelverstöße"
  const analysisUrl = `**/api/plans/${month}/analysis`;
  const problemsUrl = `**/api/plans/${month}/problems`;
  await page.route(analysisUrl, async (route) => {
    const a = await (await route.fetch()).json();
    await route.fulfill({ json: { ...a, hardViolations: 0, gaps: [], uncoveredHours: 0 } });
  });
  await page.goto(`${base}/#/pruefen`);
  await page.locator('#check-data').waitFor();
  const good = await page.locator('#check-verdict .plan-headline').innerText();
  check('verdict without violations and gaps', good === 'Nichts zu tun: 0 Regelverstöße, 0 offene Dienste'
    && (await page.locator('#check-verdict').getAttribute('class')).includes('status-good'), good);
  // out of date (injected into the plan state): plan again first
  const stateUrl = (url) => url.pathname === `/api/plans/${month}`;
  await page.route(stateUrl, async (route) => {
    const s = await (await route.fetch()).json();
    await route.fulfill({ json: { ...s, stale: true } });
  });
  await page.reload();
  await page.locator('#check-data').waitFor();
  const stale = await page.locator('#check-verdict .plan-headline').innerText();
  check('verdict on a plan out of date', stale === 'Zuerst: neu planen (der Plan ist veraltet)', stale);
  await page.unroute(stateUrl);
  await page.unroute(analysisUrl);
  await page.route(analysisUrl, async (route) => {
    const a = await (await route.fetch()).json();
    await route.fulfill({ json: { ...a, hardViolations: 2 } });
  });
  await page.route(problemsUrl, async (route) => {
    const list = await (await route.fetch()).json();
    const hit = list.find((x) => x.personId);
    await route.fulfill({ json: [...list, { ...hit, constraintId: 'dailyRest', level: 'HARD' }, { ...hit, constraintId: 'dailyRest', level: 'HARD', date: `${month}-02` }] });
  });
  await page.reload();
  await page.locator('#check-data').waitFor();
  const bad = await page.locator('#check-verdict .plan-headline').innerText();
  check('verdict with violations: those first, then the gaps', /^Zuerst: 2 Regelverstöße beheben, dann \d+ (offenen Dienst|offene Dienste) besetzen$/.test(bad)
    && (await page.locator('#check-verdict').getAttribute('class')).includes('status-bad'), bad);
  const hardGroups = await page.locator('#check-problems .check-subheading').allInnerTexts();
  check('the rule violations visible by rule', hardGroups.length === 1 && hardGroups[0] === 'Tägliche Ruhezeit · 2'
    && await page.locator('#check-problems .check-list > li').first().isVisible() && await page.locator('#check-problems details').count() === 0, hardGroups.join(' | '));
  check('violations take precedence in the single status action', await page.locator('#check-verdict button').count() === 1
    && await page.locator('#check-verdict button').innerText() === 'Zum ersten Regelverstoß');
  await page.locator('#check-verdict button').click();
  check('violation action focuses the first entry', await page.locator('#check-problems li').first().evaluate((li) => document.activeElement === li));
  check('rule violations: only rule violations', (await page.locator('#check-problems li[data-level]').evaluateAll((li) => li.map((x) => x.dataset.level)))
    .join() === 'HARD,HARD');
  check('the notes on quality keep the rest', await page.locator('#check-quality li[data-level=HARD]').count() === 0
    && await page.locator('#check-quality li[data-level]').count() > 0);
  // a duty despite an absence: when the duty is fixed, the entry says that planning again keeps it
  await page.unroute(problemsUrl);
  const duties = (await (await page.request.get(`${base}/api/plans/${month}`)).json()).plan.assignments.filter((a) => a.shiftId && !a.pinned);
  const [kept, free] = [duties[0], duties.find((a) => a.personId !== duties[0].personId)];
  await page.route(stateUrl, async (route) => {
    const s = await (await route.fetch()).json();
    s.plan.assignments = s.plan.assignments.map((a) => (a === kept || (a.personId === kept.personId && a.date === kept.date) ? { ...a, pinned: true } : a));
    await route.fulfill({ json: s });
  });
  await page.route(problemsUrl, async (route) => {
    const list = await (await route.fetch()).json();
    const hit = (a) => ({ constraintId: 'absence', level: 'HARD', score: -1, personId: a.personId, date: a.date, code: 'absence', params: { typeCode: 'U' } });
    await route.fulfill({ json: [...list, hit(kept), hit(free)] });
  });
  await page.reload();
  await page.locator('#check-data').waitFor();
  const absenceEntries = await page.locator('#check-problems li[data-rule="absence"]').allTextContents(); // in a closed group
  const keptNote = 'Der Dienst ist fixiert: Neu planen ändert ihn nicht';
  check('a fixed duty despite an absence: the entry says planning again keeps it', absenceEntries.length === 2
    && absenceEntries.filter((x) => x.includes(keptNote)).length === 1, absenceEntries.join(' | '));
  await page.unroute(stateUrl);
  await page.unroute(analysisUrl);
  await page.unroute(problemsUrl);

  // Fairness in the rules' own measure
  await page.goto(`${base}/#/fairness`);
  await page.locator('table.data tbody tr').first().waitFor({ state: 'attached' });
  // the same sections in the same order for both roles
  const sections = (p) => p.locator('#main h2').allTextContents();
  const plannerSections = await sections(page);
  check('fairness sections', plannerSections.join('|') === 'Fällt auf|Die wichtigsten Kennzahlen|Alle Kennzahlen', plannerSections.join('|'));
  const charts = async (p) => (await p.locator('#main .spread > div:first-child').allTextContents()).map((x) => x.split(' ')[0]);
  const plannerCharts = await charts(page);
  check('fairness: four key figures as charts', plannerCharts.join('|') === 'Nächte|Wochenenden|Feiertage|Stunden', plannerCharts.join('|'));
  check('all metrics behind a closed disclosure', await page.locator('details#fairness-table').evaluate((d) => !d.open && d.contains(document.querySelector('table.data'))));
  const measure = (await page.locator('.fairness-measure').textContent()) ?? '';
  check('fairness explains the measure', measure.includes('je 30 verfügbare Tage bei 40 Wochenstunden'), measure);
  const heads = await page.locator('table.data thead th').allTextContents();
  check('fairness shows the loads', ['Belastung Nächte', 'Belastung Wochenenden', 'Belastung Feiertage', 'Belastung fair verteilte Dienste']
    .every((x) => heads.some((hd) => hd.startsWith(x))), heads.slice(0, 6).join('|'));
  const standout = page.locator('#fairness-standouts');
  const standoutText = (await standout.innerText()) ?? '';
  // with the reasons the data give, if any
  const sentence = /^.+ hat \d+ (Nächte|Wochenenden im Dienst|Dienste an Feiertagen|fair verteilte Dienste), der Schnitt sind \d+(,\d)?\.( Möglicher Grund: [^.]+\.)?$/;
  const standoutItems = await standout.locator('li').allInnerTexts();
  check('"Fällt auf" in plain sentences counted in duties', standoutText.startsWith('Fällt auf') && standoutItems.length <= 5
    && (standoutItems.length > 0 ? standoutItems.every((x) => sentence.test(x)) && await standout.locator('li a[href^="#/person/"]').count() === standoutItems.length
      : standoutText.includes('Niemand hat deutlich mehr')), standoutText.replace(/\n/g, ' | '));
  // at 1440 px the wide table scrolls in its own box and the name column stays
  await page.setViewportSize({ width: 1440, height: 900 });
  await page.locator('details#fairness-table summary').click();
  const fit = await page.evaluate(() => {
    const wrap = document.querySelector('.fairness-table-wrap');
    const name = wrap.querySelector('tbody th');
    const left = name.getBoundingClientRect().left;
    wrap.scrollLeft = 400;
    const r = { page: document.documentElement.scrollWidth <= innerWidth, wrapRight: wrap.getBoundingClientRect().right <= innerWidth,
      scrolls: wrap.scrollLeft > 0, nameStays: Math.abs(name.getBoundingClientRect().left - left) < 1 };
    wrap.scrollLeft = 0;
    return r;
  });
  check('fairness table not cut off at 1440 px', Object.values(fit).every(Boolean), JSON.stringify(fit));
  await page.setViewportSize({ width: 1400, height: 1000 });
  check('the 40 h toggle is gone', (await page.locator('main input[type=checkbox]').count()) === 0
    && !((await page.locator('main').textContent()) ?? '').includes('normiert'));

  // A month without a plan: one sentence and the way to the Dienstplan, no verdict, no list of days
  await page.goto(`${base}/?unplanned#/pruefen`);
  await page.locator('#check-data').waitFor();
  await page.selectOption('#month', '2027-02');
  await page.locator('main h1', { hasText: 'Prüfen: Februar 2027' }).waitFor();
  await page.locator('#check-data').waitFor();
  check('no plan: the sentence of the other pages', (await page.locator('#check-no-plan').innerText()).startsWith('Für diesen Monat gibt es noch keinen Plan.'),
    await page.locator('#main').innerText());
  check('no plan: a button to the Dienstplan', await page.locator('#check-no-plan a.btn[href="#/plan"]').innerText() === 'Zum Dienstplan');
  check('no plan: no verdict, no gaps, no notes', await page.locator('#check-verdict, #check-gaps, #check-notes, #check-problems').count() === 0);

  // Viewers
  const viewer = await login('ansicht');
  await viewer.goto(`${base}/#/pruefen`);
  await viewer.locator('main h1').first().waitFor();
  await viewer.waitForFunction(() => location.hash === '#/plan');
  check('viewer: the address of Prüfen shows the Dienstplan', viewer.url().endsWith('#/plan'), viewer.url());
  check('viewer: Planen and Personen menu', (await viewer.locator('#nav a').allTextContents()).join('|')
    === 'Planen|Personen');
  check('viewer: Planen tabs without Prüfen', (await viewer.locator('.page-tabs a').allTextContents()).join('|')
    === 'Dienstplan|Fairness');
  const status = await viewer.evaluate(async (m) => (await fetch(`/api/plans/${m}/problems`)).status, month);
  check('viewer: the problem list is planners only', status === 403, String(status));
  await viewer.goto(`${base}/#/fairness`);
  await viewer.locator('table.data tbody tr').first().waitFor({ state: 'attached' });
  const viewerHeads = (await viewer.locator('table.data thead').textContent()) ?? '';
  check('viewer: fairness without loads and without the measure', !viewerHeads.includes('Belastung')
    && (await viewer.locator('.fairness-measure').count()) === 0);
  check('viewer: "Fällt auf" without loads, account or wishes', !/Belastung|Stundenkonto|Wunsch/.test(await viewer.locator('#fairness-standouts').innerText()));
  // the same people and sentences, without the reasons (restrictions, wishes and Vorgaben are planners only)
  const viewerStandouts = await viewer.locator('#fairness-standouts').innerText();
  check('viewer: "Fällt auf" the same as for planners, without reasons', viewerStandouts === standoutText.replace(/ Möglicher Grund: [^.]+\./g, '')
    && !viewerStandouts.includes('Möglicher Grund'), viewerStandouts.replace(/\n/g, ' | '));
  check('viewer: the same sections', (await sections(viewer)).join('|') === plannerSections.join('|'), (await sections(viewer)).join('|'));
  check('viewer: the key figures without hours against the goal', (await charts(viewer)).join('|') === 'Nächte|Wochenenden|Feiertage', (await charts(viewer)).join('|'));
} finally {
  await browser.close();
  server.kill();
}
if (failed) process.exit(1);
console.log('Prüfen and fairness measure checked');
