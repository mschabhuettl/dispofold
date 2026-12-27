// Playwright check at phone width (390 x 844): the menu is folded into a bar at the top and opens with its button, a
// choice folds it again; no page scrolls sideways, for planners and viewers, on every page, tab and view of the menu, a
// person's page, Ausgeben with its close dialog and the guide; wide tables and the plan scroll inside their own box. In
// a low window (911 x 442, a 1366 x 768 screen at 150 %) a plan cell selection fits without covering the cell, above a
// cell near the bottom, and every button is reached by Tab, after a click and after Enter; the menu button narrows the
// menu to a bar, remembered after a reload. At 1280 x 720 (1920 x 1080 at 150 %) with the menu as a bar the whole month
// fits without scrolling sideways. Demo data of the dev server (mock API), month 2027-01 planned.
//   npm run build && node scripts/check-phone.mjs     (Chromium via `npx playwright install chromium`)
import { spawn } from 'node:child_process';
import { createServer } from 'node:net';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { launchBrowser } from './browser.mjs';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
const month = '2027-01';
const WIDTH = 390;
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
  const login = async (user) => {
    const context = await browser.newContext({ locale: 'de-DE', viewport: { width: WIDTH, height: 844 }, hasTouch: true, isMobile: true });
    await context.addInitScript((m) => sessionStorage.setItem('month', m), month);
    const page = await context.newPage();
    page.on('pageerror', (e) => check(`${user}: no page error`, false, e.message));
    page.on('dialog', (d) => d.dismiss());
    await page.goto(`${base}/login.html`);
    await page.fill('#j_username', user);
    await page.fill('#j_password', 'x');
    await Promise.all([page.waitForURL((u) => !u.pathname.endsWith('login.html')), page.click('button[type=submit]')]);
    return page;
  };
  const open = async (page, hash) => {
    await page.goto(`${base}/#/${hash}`);
    await page.waitForFunction(() => document.querySelector('#main h1') && !document.querySelector('#main > p.muted'));
    await page.waitForTimeout(300); // charts and the timeline are drawn after the page
  };
  /** Width of the page and the elements that reach past the window, unless a box of their own scrolls them. */
  const overflow = (page) => page.evaluate((width) => {
    const out = [];
    for (const el of document.querySelectorAll('body *')) {
      const r = el.getBoundingClientRect();
      if (r.width === 0 || r.right <= width + 1) continue;
      let clipped = false;
      for (let p = el.parentElement; p && p !== document.body; p = p.parentElement) {
        const o = getComputedStyle(p).overflowX;
        if ((o === 'auto' || o === 'scroll' || o === 'hidden') && p.getBoundingClientRect().right <= width + 1) { clipped = true; break; }
      }
      if (!clipped) out.push(`${el.tagName.toLowerCase()}${el.id ? `#${el.id}` : ''}${el.className && typeof el.className === 'string' ? `.${el.className.trim().split(/\s+/).join('.')}` : ''} ${Math.round(r.right)}`);
    }
    return { scroll: document.scrollingElement.scrollWidth, main: document.getElementById('main').getBoundingClientRect().width, out: out.slice(0, 12),
      error: document.querySelector('#main .alert-error')?.textContent ?? '' };
  }, WIDTH);

  const page = await login('planung');
  const personId = await page.evaluate(async (m) => {
    await fetch('/api/import/demo', { method: 'POST' });
    await fetch(`/api/plans/${m}/solve`, { method: 'POST', headers: { 'Content-Type': 'application/json', 'If-Match': 'none' }, body: '{"seed":1,"timeLimitSeconds":1}' });
    return (await (await fetch('/api/dataset')).json()).people[0].id;
  }, month);
  const solving = () => page.evaluate(async (m) => (await (await fetch(`/api/plans/${m}`)).json()).solving, month);
  for (let i = 0; i < 120 && await solving(); i++) await page.waitForTimeout(500);
  check('the plan is finished', !(await solving()));

  // the menu: folded at first, the button opens it, a choice folds it again
  await open(page, 'plan');
  const toggle = page.locator('#nav-toggle');
  check('menu folded, its button shown', await page.locator('#nav').isHidden() && await toggle.isVisible()
    && await toggle.getAttribute('aria-expanded') === 'false');
  await toggle.tap();
  check('the button opens the menu', await page.locator('#nav').isVisible() && await toggle.getAttribute('aria-expanded') === 'true');
  await page.locator('#nav a[data-group="people"]').tap();
  await page.waitForFunction(() => location.hash === '#/person' && document.querySelector('#main h1'));
  check('a choice folds the menu again', await page.locator('#nav').isHidden() && await toggle.getAttribute('aria-expanded') === 'false');

  const viewer = await login('ansicht');
  for (const [who, p] of [['planner', page], ['viewer', viewer]]) {
    await open(p, 'plan');
    const groups = await p.locator('#nav a[href^="#/"]').evaluateAll((as) => as.map((a) => a.getAttribute('href').slice(2)));
    const paths = [];
    for (const g of groups) {
      await open(p, g);
      const tabs = await p.locator('.page-tabs a, nav[aria-label="Ansicht"] a')
        .evaluateAll((as) => as.map((a) => a.getAttribute('href').slice(2)));
      paths.push(...(tabs.length ? tabs : [g]));
    }
    paths.push(`person/${encodeURIComponent(personId)}`, 'anleitung', 'anleitung/plan-bearbeiten');
    for (const path of [...new Set(paths)]) {
      await open(p, path);
      const o = await overflow(p);
      check(`${who} ${path}: no sideways scrolling of the page`, o.scroll <= WIDTH && o.main >= WIDTH - 2 && !o.error, JSON.stringify(o));
    }
  }
  await open(page, 'ausgeben');
  await page.getByRole('button', { name: 'Monat abschließen …', exact: true }).click();
  await page.locator('dialog[open] .checklist').waitFor();
  const closing = await overflow(page);
  check('Ausgeben: close dialog fits the phone', closing.scroll <= WIDTH && closing.out.length === 0,
    JSON.stringify(closing));
  await page.keyboard.press('Escape');
  // The new disclosure headers and popovers remain usable at phone width, including their open content.
  for (const path of ['plan', 'funktionen']) {
    await open(page, path);
    await page.locator('.legend-button').click();
    const o = await overflow(page);
    check(`${path}: open legend fits the phone`, o.scroll <= WIDTH && o.out.length === 0, JSON.stringify(o));
    await page.keyboard.press('Escape');
  }
  // the open menu Plan and the line of own planning values fit the phone
  await page.evaluate(() => localStorage.setItem('planning-values', JSON.stringify({ seed: 7, timeLimit: 60, moveLimit: 20000 })));
  await open(page, 'plan');
  await page.locator('button[aria-controls="plan-menu"]').click();
  const planMenu = await overflow(page);
  // also not past the left edge (a list placed from the right end of its button)
  const lefts = await page.locator('#plan-menu, #planning-values p').evaluateAll((els) => els.map((e) => Math.round(e.getBoundingClientRect().left)));
  check('Dienstplan: the open menu Plan and the planning values line fit the phone', await page.locator('#planning-values p').isVisible()
    && await page.locator('#plan-menu').isVisible() && planMenu.scroll <= WIDTH && planMenu.out.length === 0 && lefts.every((l) => l >= 0),
    JSON.stringify({ ...planMenu, lefts }));
  await page.keyboard.press('Escape');
  await page.evaluate(() => localStorage.removeItem('planning-values'));
  await open(page, 'pruefen');
  await page.locator('#check-notes > summary').click();
  let expanded = await overflow(page);
  check('Prüfen: expanded notes fit the phone', expanded.scroll <= WIDTH && expanded.out.length === 0, JSON.stringify(expanded));
  await page.locator('#check-gaps .candidate-button').first().click();
  await page.locator('.popover .candidates[data-loaded]').first().waitFor();
  expanded = await overflow(page);
  check('Prüfen: candidate popover fits the phone', expanded.scroll <= WIDTH && expanded.out.length === 0, JSON.stringify(expanded));
  await page.keyboard.press('Escape');
  for (const [path, selector] of [['fairness', '#fairness-table'], ['regeln', '#rules-advanced']]) {
    await open(page, path);
    await page.locator(`${selector} > summary`).click();
    expanded = await overflow(page);
    check(`${path}: expanded section fits the phone`, expanded.scroll <= WIDTH && expanded.out.length === 0, JSON.stringify(expanded));
    await page.locator(`${selector} > summary`).click();
    const printed = await page.evaluate((id) => {
      const details = document.querySelector(id);
      window.dispatchEvent(new Event('beforeprint'));
      const opened = details.open;
      window.dispatchEvent(new Event('afterprint'));
      return opened && !details.open;
    }, selector);
    check(`${path}: printing opens and then restores a closed section`, printed);

  }

  await page.setViewportSize({ width: WIDTH, height: 1000 });
  const firstGap = await page.evaluate(async (m) => (await (await fetch(`/api/plans/${m}/analysis`)).json()).gaps[0], month);
  await open(page, `zeitachse/${encodeURIComponent(firstGap.areaId)}/${firstGap.from.slice(0, 10)}`);
  await page.locator('.gap-list .candidate-button').first().click();
  await page.locator('.popover .candidates[data-loaded]').first().waitFor();
  await page.waitForTimeout(100); // allow the size observer to place the loaded list
  const loadedFit = await page.locator('.popover').evaluate((p) => {
    const r = p.getBoundingClientRect();
    return { top: r.top, bottom: r.bottom, right: r.right, fits: r.top >= 0 && r.bottom <= innerHeight + 1 && r.right <= innerWidth - 7 };
  });
  check('Zeitachse: loaded candidates fit the viewport', loadedFit.fits, JSON.stringify(loadedFit));
  await page.keyboard.press('Escape');
  await page.setViewportSize({ width: WIDTH, height: 844 });

  // the plan itself scrolls in its own box
  await open(page, 'plan');
  const wrap = await page.locator('.roster-wrap').evaluate((w) => ({ scroll: w.scrollWidth, width: w.clientWidth }));
  check('the plan scrolls inside its box', wrap.scroll > wrap.width && wrap.width <= WIDTH, JSON.stringify(wrap));

  // a low window: the cell's selection opens where it fits, every button inside the window
  const low = await browser.newContext({ locale: 'de-DE', viewport: { width: 911, height: 442 } });
  await low.addInitScript((m) => sessionStorage.setItem('month', m), month);
  const lp = await low.newPage();
  lp.on('pageerror', (e) => check('low window: no page error', false, e.message));
  await lp.goto(`${base}/login.html`);
  await lp.fill('#j_username', 'planung');
  await lp.fill('#j_password', 'x');
  await Promise.all([lp.waitForURL((u) => !u.pathname.endsWith('login.html')), lp.click('button[type=submit]')]);
  await open(lp, 'plan');
  await lp.locator('.legend-button').click();
  const legendFit = await lp.locator('.legend-popover').evaluate((p) => {
    const r = p.getBoundingClientRect();
    return { top: r.top, bottom: r.bottom, viewport: innerHeight, fits: r.top >= 0 && r.bottom <= innerHeight + 1 };
  });
  check('low window: legend is placed using its final size', legendFit.fits, JSON.stringify(legendFit));
  await lp.keyboard.press('Escape');

  /** The open selection and its cell in window coordinates; the selection scrolls inside itself when it is taller
   * than its maximum height. */
  const fits = (cell) => cell.evaluate((c) => {
    const pop = document.querySelector('.popover');
    if (!pop) return { open: false };
    const r = pop.getBoundingClientRect();
    const a = c.getBoundingClientRect();
    return { open: true, top: Math.round(r.top), bottom: Math.round(r.bottom), height: innerHeight, cellTop: Math.round(a.top),
      cellBottom: Math.round(a.bottom), buttons: pop.querySelectorAll('button').length, inside: r.top >= 0 && r.bottom <= innerHeight + 1,
      title: pop.querySelector('h3')?.textContent };
  });
  /** Tab through all buttons of the selection: each one gets the focus and is then inside the window. */
  const reachable = async (count) => {
    const seen = [];
    for (let i = 0; i < count; i++) {
      seen.push(await lp.evaluate(() => {
        const b = document.activeElement;
        const r = b.getBoundingClientRect();
        return b.closest('.popover') && b.tagName === 'BUTTON' && r.top >= 0 && r.bottom <= innerHeight ? b.textContent : null;
      }));
      await lp.keyboard.press('Tab');
    }
    return seen.every(Boolean) && new Set(seen).size === count;
  };
  for (const [where, block] of [['near the bottom', 'end'], ['near the top', 'start']]) {
    for (const how of ['mouse', 'keyboard']) {
      // a cell with a duty, further down the plan or the first one
      const cell = lp.locator('table.roster .cell-btn.cell-shift').nth(block === 'end' ? 400 : 0);
      await cell.evaluate((c, b) => c.scrollIntoView({ block: b }), block);
      if (how === 'mouse') await cell.click();
      else { await cell.focus(); await lp.keyboard.press('Enter'); }
      await lp.locator('.popover').waitFor({ timeout: 5000 }).catch(() => {});
      const f = await fits(cell);
      // near the bottom it opens above; near the top below, or where neither side has room the page scrolls to it
      const side = block === 'end' ? f.bottom <= f.cellTop : f.bottom <= f.cellTop || f.top >= f.cellBottom;
      const all = f.open && await reachable(f.buttons);
      check(`low window, a cell ${where}, by ${how}: the selection fits the window ${block === 'end' ? 'above the cell' : 'beside the cell'}, every button reachable`,
        f.open && f.inside && f.buttons >= 3 && side && all, JSON.stringify({ ...f, all }));
      await lp.keyboard.press('Escape');
      await lp.locator('.popover').waitFor({ state: 'detached', timeout: 5000 }).catch(() => {});
    }
  }
  // the menu narrows to a bar by its button (keyboard), the plan gets the room, the choice stays after a reload
  const menuState = () => lp.evaluate(() => ({ sidebar: document.querySelector('.sidebar').offsetWidth,
    expanded: document.getElementById('nav-toggle').getAttribute('aria-expanded'), wrap: document.querySelector('.roster-wrap').clientWidth }));
  const before = await menuState();
  await lp.focus('#nav-toggle');
  await lp.keyboard.press('Enter');
  const folded = await menuState();
  check('low window: the menu button narrows the menu to a bar and the plan gets the room', before.sidebar >= 200 && before.expanded === 'true'
    && folded.sidebar <= 60 && folded.expanded === 'false' && folded.wrap > before.wrap + 150, JSON.stringify({ before, folded }));
  await lp.reload();
  await lp.locator('.roster-wrap table').waitFor();
  check('low window: the narrowed menu is remembered', (await menuState()).sidebar <= 60, JSON.stringify(await menuState()));
  await low.close();

  // 1920 x 1080 at 150 % (1280 x 720): with the menu as a bar the whole month fits without scrolling sideways
  const wide = await browser.newContext({ locale: 'de-DE', viewport: { width: 1280, height: 720 } });
  await wide.addInitScript((m) => sessionStorage.setItem('month', m), month);
  const wp = await wide.newPage();
  wp.on('pageerror', (e) => check('1280 x 720: no page error', false, e.message));
  await wp.goto(`${base}/login.html`);
  await wp.fill('#j_username', 'planung');
  await wp.fill('#j_password', 'x');
  await Promise.all([wp.waitForURL((u) => !u.pathname.endsWith('login.html')), wp.click('button[type=submit]')]);
  await open(wp, 'plan');
  await wp.click('#nav-toggle');
  const fit = await wp.locator('.roster-wrap').evaluate((w) => {
    const last = [...w.querySelectorAll('thead th')].at(-2).getBoundingClientRect();
    return { scroll: w.scrollWidth, width: w.clientWidth, lastDayInside: last.right <= w.getBoundingClientRect().right,
      days: w.querySelectorAll('thead th.day, thead th:not(.person)').length - 1, page: document.documentElement.scrollWidth, table: w.querySelector('table').offsetWidth };
  });
  check('1280 x 720: with the menu as a bar the whole month fits without scrolling sideways', fit.scroll <= fit.width && fit.lastDayInside
    && fit.days >= 31 && fit.page <= 1280, JSON.stringify(fit));
  await wp.click('#nav-toggle');
  check('1280 x 720: the menu opens again by its button', await wp.locator('.sidebar').evaluate((s) => s.offsetWidth) >= 200
    && await wp.locator('#nav a').first().isVisible());
  await wide.close();
} finally {
  await browser.close();
  server.kill();
}
if (failed) process.exit(1);
console.log('phone width checked');
