// Playwright check of the first start without data (mock API with MOCK_EMPTY=1 and the shipped plugins, all off):
// planners see on the Dienstplan what to do first ("Demodaten zum Ausprobieren laden", "Datensatz laden" to the
// page Übernehmen, a link to Erweiterungen, or the first page of a switched on plugin), no empty grid, "Planen" disabled
// and "noch kein Plan" as status; viewers only the note. The demo button loads the demo data and shows their month,
// where "Planen" works and the status still says that there is no plan yet. Below the buttons a link to "Erste
// Schritte". The menu of planners and viewers, the tabs of Planen and the views of the Dienstplan, and #/ and an
// unknown address show the Dienstplan. The menu notice stays away on first visits and after dismissal; planners and
// viewers with an old saved choice see it with a link to the guide, but never on the login page.
//   npm run build && node scripts/check-start.mjs     (Chromium via `npx playwright install chromium`)
import { spawn } from 'node:child_process';
import { createServer } from 'node:net';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { launchBrowser } from './browser.mjs';
import { TEXTS } from '../src/lib/texts.js';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
// not the month of the demo data: loading them switches the month
const month = '2026-12';
const port = await new Promise((resolve) => {
  const s = createServer().listen(0, () => { const p = s.address().port; s.close(() => resolve(p)); });
});
const server = spawn(process.execPath, [join(root, 'scripts', 'dev-server.mjs'), String(port)],
  { stdio: ['ignore', 'pipe', 'inherit'], env: { ...process.env, MOCK_EMPTY: '1', MOCK_PLUGINS: '1' } });
await new Promise((resolve) => server.stdout.on('data', (d) => { if (String(d).includes('dev server on')) resolve(); }));
const base = `http://localhost:${port}`;

let failed = false;
const check = (name, ok, detail = '') => {
  console.log(`${ok ? 'ok  ' : 'FAIL'} ${name}${detail ? `: ${detail}` : ''}`);
  if (!ok) failed = true;
};

const browser = await launchBrowser();
try {
  const login = async (user, oldMenu = false) => {
    const context = await browser.newContext({ locale: 'de-DE', viewport: { width: 1360, height: 850 } });
    await context.addInitScript((m) => { if (!sessionStorage.getItem('month')) sessionStorage.setItem('month', m); }, month);
    if (oldMenu) await context.addInitScript(() => localStorage.setItem('roster-names', '1'));
    const page = await context.newPage();
    page.on('pageerror', (e) => check('no page error', false, e.message));
    await page.goto(`${base}/login.html`);
    // a choice on the login page stores the theme: no sign of an earlier version (checked after the login)
    if (!oldMenu) await page.click('.theme-toggle');
    await page.fill('#j_username', user);
    await page.fill('#j_password', 'x');
    await Promise.all([page.waitForURL((u) => !u.pathname.endsWith('login.html')), page.click('button[type=submit]')]);
    return page;
  };
  const page = await login('planung');
  await page.goto(`${base}/#/`);
  const start = page.locator('#empty-start');
  await start.waitFor();
  check('first visit, with the theme chosen on the login page: no menu notice', await page.evaluate(() => localStorage.getItem('dispofold-theme')) !== null
    && !await page.locator('#menu-notice').isVisible());
  check('first visit: menu notice marked seen',
    await page.evaluate(() => localStorage.getItem('menu-notice')) === 'seen');
  await page.evaluate(() => localStorage.setItem('roster-names', '1'));
  await page.reload();
  await start.waitFor();
  check('first visit: a later choice does not bring back the notice', !await page.locator('#menu-notice').isVisible());
  check('#/ shows the Dienstplan', (await page.locator('#main h1').innerText()).startsWith('Dienstplan'));
  const menu = await page.locator('#nav a').allTextContents();
  check('planner menu in order', menu.join('|')
    === 'Daten übernehmen|Planen|Ausgeben|Personen|Stammdaten|Einstellungen', menu.join('|'));
  const tabs = await page.locator('.page-tabs a').allTextContents();
  check('Planen tabs in order', tabs.join('|') === 'Dienstplan|Eingaben|Prüfen|Fairness', tabs.join('|'));
  check('Dienstplan tab current', await page.locator('.page-tabs a[aria-current="page"]').innerText() === 'Dienstplan');
  check('the data are empty', (await page.evaluate(async () => (await (await fetch('/api/dataset')).json()).people.length)) === 0);
  const firstSteps = start.getByRole('link', { name: 'Erste Schritte', exact: true });
  check('empty start: first steps link after the buttons', await firstSteps.count() === 1
    && await firstSteps.getAttribute('href') === '#/anleitung/erste-schritte'
    && await firstSteps.evaluate((a) => a.parentElement.matches('p')
      && a.parentElement.previousElementSibling?.matches('.toolbar')));
  check('empty start: demo button', await start.getByRole('button', { name: 'Demodaten zum Ausprobieren laden' }).count() === 1);
  check('empty start: import links to the dataset file of Daten übernehmen',
    await start.getByRole('link', { name: 'Datensatz laden' }).getAttribute('href') === '#/uebernehmen/datei');
  // a shipped plugin with an import source, off: a button that switches it on and leads to its source
  const offSource = (await page.evaluate(async () => (await fetch('/api/extensions')).json())).find((x) => x.importSource && !x.enabled);
  const switchOn = start.locator(`button[data-plugin-on="${offSource?.id}"]`);
  check('empty start: no plugin on, a button for the import from the other program', Boolean(offSource) && await switchOn.count() === 1
    && await start.locator('a[data-plugin]').count() === 0 && await start.locator('a[href="#/erweiterungen"]').count() === 0,
  await start.innerText());
  check('empty start: no grid and no legend', await page.locator('.roster-wrap').count() === 0 && await page.locator('.legend-button').count() === 0);
  check('"Planen" disabled without data', await page.getByRole('button', { name: 'Planen', exact: true }).isDisabled());
  const status = await page.locator('.status-details strong').first().innerText();
  check('status "noch kein Plan" instead of Entwurf', status === 'noch kein Plan', status);
  for (const tab of ['funktionen', 'zeitachse']) {
    await page.goto(`${base}/#/${tab}`);
    const back = page.locator('#main p.alert a[href="#/plan"]');
    await back.first().waitFor({ timeout: 5000 }).catch(() => {});
    check(`${tab} without data: a link to the empty start`, await back.count() === 1);
    const views = page.locator('nav[aria-label="Ansicht"]');
    check(`${tab}: views in order`, (await views.locator('a').allTextContents()).join('|')
      === 'Nach Personen|Funktionen|Zeitachse');
    check(`${tab}: current view`, await views.locator('a[aria-current="page"]').getAttribute('href') === `#/${tab}`);
    check(`${tab}: Dienstplan tab current`,
      await page.locator('.page-tabs a[aria-current="page"]').innerText() === 'Dienstplan');
  }
  await page.goto(`${base}/#/plan`);
  await start.waitFor();
  await start.getByRole('link', { name: 'Datensatz laden' }).click();
  await page.waitForURL((u) => u.hash.startsWith('#/uebernehmen/datei'));
  await page.locator('#dataset-file').waitFor();
  check('"Datensatz laden" opens Daten übernehmen', true);
  await page.goto(`${base}/#/plan`);
  await start.waitFor();
  if (await switchOn.count()) {
    // the same question as under Erweiterungen: the plugin sees all planning data; declined, nothing happens
    const asked = [];
    const answer = (accept) => page.once('dialog', (d) => { asked.push(d.message()); return accept ? d.accept() : d.dismiss(); });
    answer(false);
    await switchOn.click();
    await page.waitForTimeout(300);
    const stillOff = (await page.evaluate(async () => (await fetch('/api/extensions')).json())).find((x) => x.id === offSource.id)?.enabled === false;
    check('the button asks first; declined, the plugin stays off', asked[0]?.includes('sieht alle Planungsdaten') && stillOff && page.url().endsWith('#/plan'), asked.join(' | '));
    answer(true);
    await switchOn.click();
    await page.waitForURL((u) => u.hash === `#/uebernehmen/${offSource.id}`);
    await page.locator('#main h1').waitFor();
    const on = (await page.evaluate(async () => (await fetch('/api/extensions')).json())).find((x) => x.id === offSource.id)?.enabled;
    check('the button switches the plugin on and opens its source', on === true
      && await page.locator('#main h1').innerText() === 'Daten übernehmen', page.url());
    await page.evaluate((id) => fetch(`/api/extensions/${id}`, { method: 'PUT', headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ enabled: false }) }), offSource.id);
  }

  if (offSource) {
    // Daten übernehmen, step Quelle: the plugin that is off is offered and switched on at Weiter, after the same question
    await page.goto(`${base}/#/uebernehmen/quelle`);
    await page.reload();
    await page.locator('#take-over-sources').waitFor();
    const label = await page.locator(`label[for="source-${offSource.id}"]`).innerText();
    check('step Quelle offers the plugin that is off, with a note', label.includes('wird beim Weiter eingeschaltet'), label);
    await page.check(`#source-${offSource.id}`);
    page.once('dialog', (d) => d.accept());
    await page.click('#take-over-next');
    await page.waitForURL((u) => u.hash === `#/uebernehmen/${offSource.id}`);
    // the source of the mock is set up (its settings kept while it was off): its short form, without the step bar
    await page.locator('#take-over-short-take').waitFor();
    const on = (await page.evaluate(async () => (await fetch('/api/extensions')).json())).find((x) => x.id === offSource.id)?.enabled;
    check('Weiter switches it on and opens it, set up: the short form with Übernehmen, no step bar, no error', on === true
      && await page.locator('#take-over-steps').count() === 0 && await page.locator('#take-over-setup').count() === 1
      && await page.locator('#take-over-failed').count() === 0, await page.locator('#main').innerText());
    await page.evaluate((id) => fetch(`/api/extensions/${id}`, { method: 'PUT', headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ enabled: false }) }), offSource.id);
  }

  // a switched on plugin with pages: its first page instead of the link to Erweiterungen
  const plugin = (await page.evaluate(async () => (await fetch('/api/extensions')).json()))[0];
  check('a shipped plugin to switch on', Boolean(plugin?.id));
  await page.evaluate((id) => fetch(`/api/extensions/${id}`, { method: 'PUT', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ enabled: true }) }), plugin.id);
  await page.goto(`${base}/#/plan`);
  await page.reload();
  await start.waitFor();
  const pluginLink = start.locator(`a[data-plugin="${plugin.id}"]`);
  check('plugin on: its import source in the empty start', await pluginLink.count() === 1
    && (await pluginLink.getAttribute('href')) === `#/uebernehmen/${plugin.id}`, await pluginLink.getAttribute('href') ?? '');
  check('plugin on: no link to Erweiterungen', await start.locator('a[href="#/erweiterungen"]').count() === 0);
  await page.evaluate((id) => fetch(`/api/extensions/${id}`, { method: 'PUT', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ enabled: false }) }), plugin.id);

  await page.goto(`${base}/#/unknown-page`);
  await page.waitForURL((u) => u.hash === '#/plan');
  await start.waitFor();
  check('unknown-page: falls back to Dienstplan', page.url().endsWith('#/plan'));

  const returning = await login('planung', true);
  await returning.locator('#empty-start').waitFor();
  // a browser that an earlier version used: what is new comes first (check-whats-new.mjs)
  await returning.locator('dialog.whats-new').getByRole('button', { name: TEXTS['whatsNew.close'], exact: true }).click();
  const notice = returning.locator('#menu-notice');
  const noticeText = [TEXTS['menuNotice.text'], TEXTS['menuNotice.output'], TEXTS['menuNotice.masterdata']].join(' ');
  check('old menu: notice visible with its text', await notice.isVisible()
    && (await notice.textContent()).includes(noticeText));
  if (await notice.isVisible()) {
    check('old menu: notice is a status', await notice.getAttribute('role') === 'status');
    const guide = notice.getByRole('link', { name: TEXTS['menuNotice.guide'], exact: true });
    check('old menu: link to guide start', await guide.getAttribute('href') === '#/anleitung');
    await guide.click();
    await returning.locator('#main .guide').waitFor();
    check('old menu: guide opens and notice stays visible', returning.url().endsWith('#/anleitung')
      && await notice.isVisible());
    await returning.reload();
    await returning.locator('#main .guide').waitFor();
    check('old menu: notice remains until dismissed', await notice.isVisible());
    await notice.getByRole('button', { name: TEXTS['menuNotice.dismiss'], exact: true }).click();
    check('old menu: dismissal hides the notice', !await notice.isVisible());
    check('old menu: dismissal stores the marker',
      await returning.evaluate(() => localStorage.getItem('menu-notice')) === 'seen');
    await returning.reload();
    await returning.locator('#main .guide').waitFor();
    check('old menu: dismissed notice stays hidden after reload', !await notice.isVisible());
  }
  await returning.context().close();

  // viewers: the empty data note and the menu notice, without planning actions
  const viewer = await login('ansicht', true);
  await viewer.goto(`${base}/#/plan`);
  await viewer.locator('.statusbar').first().waitFor();
  const viewerNotice = await viewer.locator('#menu-notice').textContent();
  check('viewer with old menu: notice visible with the readers\' text, no pages they lack', await viewer.locator('#menu-notice').isVisible()
    && viewerNotice.includes(TEXTS['menuNotice.viewer']) && !/Eingaben|Prüfen|Ausgeben|Stammdaten/.test(viewerNotice), viewerNotice);
  await viewer.goto(`${base}/#/einstellungen`);
  await viewer.waitForURL((u) => u.hash === '#/plan');
  await viewer.locator('.statusbar').first().waitFor();
  check('viewer: einstellungen falls back to Dienstplan', viewer.url().endsWith('#/plan'));
  const viewerMenu = await viewer.locator('#nav a').allTextContents();
  check('viewer menu in order', viewerMenu.join('|') === 'Planen|Personen', viewerMenu.join('|'));
  check('viewer Planen tabs', (await viewer.locator('.page-tabs a').allTextContents()).join('|')
    === 'Dienstplan|Fairness');
  const viewerViews = viewer.locator('nav[aria-label="Ansicht"]');
  check('viewer views in order', (await viewerViews.locator('a').allTextContents()).join('|')
    === 'Nach Personen|Funktionen|Zeitachse');
  await viewerViews.getByRole('link', { name: 'Funktionen', exact: true }).click();
  await viewer.locator('nav[aria-label="Ansicht"] a[href="#/funktionen"][aria-current="page"]').waitFor();
  check('viewer: Funktionen current', viewer.url().endsWith('#/funktionen'));
  await viewer.goto(`${base}/#/plan`);
  await viewer.locator('.statusbar').first().waitFor();
  check('viewer: no empty start with actions', await viewer.locator('#empty-start').count() === 0
    && (await viewer.locator('main').innerText()).includes('Noch keine Stammdaten.'));
  await viewer.context().close();

  // the demo data: loaded and their month shown
  await page.reload();
  await start.waitFor();
  await start.getByRole('button', { name: 'Demodaten zum Ausprobieren laden' }).click();
  await page.locator('.roster-wrap table').waitFor();
  const shown = await page.locator('#month').inputValue();
  check('demo data loaded, their month shown', shown !== month && (await page.evaluate(async () => (await (await fetch('/api/dataset')).json()).people.length)) > 0, shown);
  check('no empty start with data', await page.locator('#empty-start').count() === 0);
  check('"Planen" enabled with data', await page.getByRole('button', { name: 'Planen', exact: true }).isEnabled());
  check('still "noch kein Plan" before planning', (await page.locator('.status-details strong').first().innerText()) === 'noch kein Plan');

  // the frame of every page: the content starts at the same left edge, the user's part of the header stays right
  // even without the month picker, and the guide marks its "?" as current (1360 px wide, menu open)
  const frame = async (hash, ready) => {
    await page.goto(`${base}/${hash}`);
    await page.locator(ready).first().waitFor();
    return page.evaluate(() => ({
      left: Math.round(document.querySelector('#main h1, #main .page-tabs').getBoundingClientRect().left),
      userRight: Math.round(document.querySelector('.topbar .user').getBoundingClientRect().right),
      barRight: Math.round(document.querySelector('.topbar').getBoundingClientRect().right),
      picker: !document.querySelector('.month-picker').hidden,
      help: document.getElementById('help-link').getAttribute('aria-current'),
    }));
  };
  const pages = { plan: await frame('#/plan', '.roster-wrap table'), ausgeben: await frame('#/ausgeben', '#output-print'),
    uebernehmen: await frame('#/uebernehmen', '#take-over-source'), anleitung: await frame('#/anleitung', '#main .guide') };
  check('the content starts at the same left edge on every page',
    new Set(Object.values(pages).map((p) => p.left)).size === 1, JSON.stringify(Object.values(pages).map((p) => p.left)));
  check('without the month picker the user, "?", theme and Abmelden stay right',
    ['uebernehmen', 'anleitung'].every((p) => !pages[p].picker && pages[p].barRight - pages[p].userRight < 40),
    JSON.stringify([pages.uebernehmen, pages.anleitung]));
  check('the guide marks the "?" as current, no other page does',
    pages.anleitung.help === 'page' && ['plan', 'ausgeben', 'uebernehmen'].every((p) => pages[p].help === null)
    && await page.locator('#nav a[aria-current]').count() === 0);
} finally {
  await browser.close();
  server.kill();
}
if (failed) process.exit(1);
console.log('empty start checked');
