// Playwright check of what is new after an update (mock API): the dialog with the highlights of every version since
// the last one seen, newest first, once per version and user; not on a fresh installation, not for viewers; switched
// off in the dialog and on again under Einstellungen > Updates, without a backlog; English in an English browser; in the
// desktop program after the question about the update check. The page Alle Änderungen: from the dialog, the menu and
// the settings, every version, for viewers too, without a request to the outside.
//   npm run build && node scripts/check-whats-new.mjs     (Chromium via `npx playwright install chromium`)
import { spawn } from 'node:child_process';
import { readFileSync } from 'node:fs';
import { createServer } from 'node:net';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { launchBrowser } from './browser.mjs';
import { isNewer } from '../src/lib/release.js';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
const read = (file) => readFileSync(join(root, file), 'utf8');
const { version } = JSON.parse(read('package.json'));
const highlights = JSON.parse(read('../highlights.json'));
/** The versions after a given one up to the one built, newest first. */
const after = (last) => Object.keys(highlights).filter((v) => isNewer(v, last) && !isNewer(v, version))
  .sort((a, b) => (isNewer(a, b) ? -1 : 1));
const changes = [...read('../CHANGELOG.md').matchAll(/^## (.+)$/gm)].map((m) => m[1]);

const servers = [];
async function start(env) {
  const port = await new Promise((resolve) => {
    const s = createServer().listen(0, () => { const p = s.address().port; s.close(() => resolve(p)); });
  });
  const server = spawn(process.execPath, [join(root, 'scripts', 'dev-server.mjs'), String(port)],
    { stdio: ['ignore', 'pipe', 'inherit'], env: { ...process.env, ...env } });
  servers.push(server);
  await new Promise((resolve) => server.stdout.on('data', (d) => { if (String(d).includes('dev server on')) resolve(); }));
  return `http://localhost:${port}`;
}

let failed = false;
const check = (name, ok, detail = '') => {
  console.log(`${ok ? 'ok  ' : 'FAIL'} ${name}${detail ? `: ${detail}` : ''}`);
  if (!ok) failed = true;
};

const browser = await launchBrowser();
const outside = [];
/** A new browser with the stored values of an earlier use, if any (set once, before the first page). */
async function session(base, { stored = {}, locale = 'de-DE' } = {}) {
  const context = await browser.newContext({ locale, viewport: { width: 1360, height: 850 },
    storageState: { cookies: [], origins: [{ origin: base, localStorage: Object.entries(stored).map(([name, value]) => ({ name, value })) }] } });
  const page = await context.newPage();
  page.on('pageerror', (e) => check('no page error', false, e.message));
  page.on('request', (r) => { if (new URL(r.url()).hostname !== 'localhost') outside.push(r.url()); });
  return page;
}
async function login(base, user, options) {
  const page = await session(base, options);
  await page.goto(`${base}/login.html`);
  await page.fill('#j_username', user);
  await page.fill('#j_password', 'x');
  await Promise.all([page.waitForURL((u) => !u.pathname.endsWith('login.html')), page.click('button[type=submit]')]);
  return page;
}
const drawn = (page) => page.waitForFunction(() => document.querySelector('#main h1') && !document.querySelector('#main > p.muted'));
const dialogOf = (page) => page.locator('dialog.whats-new');
/** Whether the dialog opens within the time a page needs to draw. */
const opens = async (page) => {
  await drawn(page);
  await page.waitForTimeout(400);
  return dialogOf(page).isVisible();
};
/** Closes the dialog and waits until it is gone (the browser tells the page a moment after the click). */
const close = async (page, how = (d) => d.getByRole('button', { name: 'Schließen' }).click()) => {
  await how(dialogOf(page));
  await dialogOf(page).waitFor({ state: 'detached' });
};
const titles = (page) => dialogOf(page).locator('h3').allTextContents();
const stored = (page, key) => page.evaluate((k) => localStorage.getItem(k), key);
const again = async (page, from) => {
  if (from) await page.evaluate((v) => localStorage.setItem('whats-new-seen:planung', v), from);
  await page.reload();
  return opens(page);
};
const used = { 'menu-notice': 'seen' }; // as every version since 0.58.0 leaves a browser

try {
  const base = await start({});
  const expected = after('0.58.0');
  check('there is something to show', expected.length > 1, expected.join(' '));

  // an installation in use before: all versions after 0.58.0, newest first
  const page = await login(base, 'planung', { stored: used });
  check('in use before: the dialog opens', await opens(page));
  check('versions newest first', (await titles(page)).join('|') === expected.map((v) => `Version ${v}`).join('|'), (await titles(page)).join('|'));
  check('says how many versions there are', (await dialogOf(page).innerText()).includes(`Neues aus ${expected.length} Versionen`));
  check('the German points, all of them', JSON.stringify(await dialogOf(page).locator('li').allTextContents())
    === JSON.stringify(expected.flatMap((v) => highlights[v].de)));
  await close(page, () => page.keyboard.press('Escape'));
  check('closed: seen up to this version', await stored(page, 'whats-new-seen:planung') === version);
  check('not again', !await again(page));

  // from one version to the next: only that one; the link to all changes
  const previous = expected[1];
  check('one version later: only the new one', await again(page, previous) && (await titles(page)).length === 1);
  await dialogOf(page).getByRole('link', { name: 'Alle Änderungen' }).click();
  await page.waitForFunction(() => location.hash === '#/aenderungen' && document.querySelector('#main h1')?.textContent === 'Änderungen');
  check('the link closes the dialog', await dialogOf(page).count() === 0);
  const headings = await page.locator('#main .guide h2').allTextContents();
  check('all changes: every version', JSON.stringify(headings) === JSON.stringify(changes), `${headings.length} of ${changes.length}`);
  check('its links to the documents open the site', await page.locator('#main .guide a[target="_blank"]').count() > 5);
  await page.locator('#main .guide a[href^="#/anleitung/"]').first().click();
  await page.waitForFunction(() => location.hash.startsWith('#/anleitung/') && document.querySelector('#main .guide-pages'));
  check('its links into the guide open there', true);

  // off in the dialog: no dialog, the seen version moves on; on again in the settings: no backlog
  await again(page, previous);
  await dialogOf(page).getByLabel('Nach Updates nicht mehr anzeigen').check();
  await close(page);
  check('switched off: no dialog', !await again(page, previous));
  check('switched off: the seen version moves on', await stored(page, 'whats-new-seen:planung') === version);
  await page.goto(`${base}/#/einstellungen`);
  await drawn(page);
  const setting = page.getByRole('checkbox', { name: 'Nach einem Update zeigen, was neu ist' });
  check('settings of the server build: off', !await setting.isChecked());
  check('settings of the server build: the version', (await page.locator('#main').innerText()).includes(`Installierte Version: ${version}`));
  await setting.check();
  // the dialog over the settings: the switch behind it follows
  await again(page, previous);
  await dialogOf(page).getByLabel('Nach Updates nicht mehr anzeigen').check();
  await close(page);
  await drawn(page);
  check('switched off over the settings: the switch there is off', !await setting.isChecked());
  await setting.check();
  check('switched on again: no backlog', !await again(page));
  check('switched on again: shown after the next update', await again(page, previous));
  await close(page);
  check('settings: link to all changes', await page.locator('#main a[href="#/aenderungen"]').count() === 1);

  await page.context().close();

  const english = await login(base, 'planung', { stored: used, locale: 'en-GB' });
  check('English browser: the English points', await opens(english)
    && await dialogOf(english).locator('li').first().textContent() === highlights[expected[0]].en[0]
    && await dialogOf(english).locator('ul').first().getAttribute('lang') === 'en');
  await english.context().close();

  // viewers: no dialog, but all changes from the menu
  const viewer = await login(base, 'ansicht', { stored: used });
  check('viewer: no dialog', !await opens(viewer));
  await viewer.locator('.sidebar a[href="#/aenderungen"]').click();
  await viewer.waitForFunction(() => document.querySelector('#main h1')?.textContent === 'Änderungen');
  check('viewer: all changes from the menu', await viewer.locator('#main .guide h2').count() === changes.length);
  await viewer.context().close();

  // a fresh installation: nothing, the version is noted
  const fresh = await login(await start({ MOCK_EMPTY: '1' }), 'planung');
  check('fresh installation: no dialog', !await opens(fresh));
  check('fresh installation: this version counts as seen', await stored(fresh, 'whats-new-seen:planung') === version);
  check('fresh installation: not on the next start either', !await again(fresh));
  await fresh.context().close();

  // the desktop program: first the question about the update check, then the news
  const desktopBase = await start({ MOCK_DESKTOP: '1', MOCK_FRONTEND: 'window', MOCK_UPDATE_ASK: '1' });
  const desk = await session(desktopBase, { stored: used });
  await desk.goto(`${desktopBase}/#/einstellungen`);
  const question = desk.locator('#update-consent');
  await question.waitFor();
  check('desktop: the question first', !await opens(desk));
  await question.getByRole('button', { name: 'Nein' }).click();
  await dialogOf(desk).waitFor({ timeout: 5000 }).catch(() => {});
  check('desktop: then the news', await dialogOf(desk).isVisible());
  await close(desk, () => desk.keyboard.press('Escape'));
  check('desktop: the switch is in the settings, on', await desk.getByRole('checkbox', { name: 'Nach einem Update zeigen, was neu ist' }).isChecked());
  await desk.locator('.sidebar a[href="#/aenderungen"]').click();
  await desk.waitForFunction(() => document.querySelector('#main h1')?.textContent === 'Änderungen');
  check('desktop window: outside addresses as text', await desk.locator('#main .guide a[target="_blank"]').count() === 0
    && await desk.locator('#main .guide code', { hasText: 'https://mschabhuettl.github.io/dispofold/' }).count() > 5);
  await desk.reload();
  check('desktop: not again', !await opens(desk));
  await desk.context().close();

  check('no request to the outside', outside.length === 0, outside.join(' '));
} finally {
  await browser.close();
  for (const s of servers) s.kill();
}
if (failed) process.exit(1);
console.log('what is new checked');
