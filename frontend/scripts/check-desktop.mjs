// Playwright check of the desktop window behaviour against the dev server in desktop mode (MOCK_DESKTOP=1):
// restart answers (503 desktop.restarting) show a status and no error, the download event of the shell shows a toast,
// a bad update file shows its German error, installing an update reloads, and quitting shows the closing state.
// Also: in browser mode (GET /__shell/mode) quitting says the tab can be closed; the Docker build never asks the shell.
// The header help and the links in the page intros show the guide built into the program (with its images,
// no request leaves the program): every page with its links to the overview and the neighbouring pages, sections by
// address, the intro of every page leading to its section, and a clear message when the built-in guide is missing.
// Updates: the first start asks once whether to check (nothing is checked before the answer, "Nein" keeps it off,
// "Ja" sets the GitHub source), the notice of a new version with "Jetzt installieren"; in the Docker build the notice
// of the server's check for planners, dismissed per version, never for viewers. The login form and the password page
// of the program window: "Passwort anzeigen", and on the first start the length and the repeat checked while typing.
//   npm run build && node scripts/check-desktop.mjs     (Chromium via `npx playwright install chromium`)
import { spawn } from 'node:child_process';
import { readFileSync, writeFileSync } from 'node:fs';
import { createServer } from 'node:net';
import { tmpdir } from 'node:os';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { launchBrowser } from './browser.mjs';
import { PAGES, SECTIONS, guideHref } from '../src/lib/guide.js';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
const servers = [];

/** Starts the dev server with extra environment on a free port; returns its base URL. */
async function startServer(env) {
  const port = await new Promise((resolve) => {
    const s = createServer().listen(0, () => { const p = s.address().port; s.close(() => resolve(p)); });
  });
  const server = spawn(process.execPath, [join(root, 'scripts', 'dev-server.mjs'), String(port)], {
    stdio: ['ignore', 'pipe', 'inherit'], env: { ...process.env, ...env } });
  servers.push(server);
  await new Promise((resolve) => server.stdout.on('data', (d) => { if (String(d).includes('dev server on')) resolve(); }));
  return `http://localhost:${port}`;
}

const base = await startServer({ MOCK_DESKTOP: '1', MOCK_FRONTEND: 'window',
  MOCK_UPDATE_SOURCE: 'https://updates.example.invalid/dispofold' });

let failed = false;
const check = (name, ok, detail = '') => {
  console.log(`${ok ? 'ok  ' : 'FAIL'} ${name}${detail ? `: ${detail}` : ''}`);
  if (!ok) failed = true;
};

const browser = await launchBrowser();
try {
  const page = await browser.newPage({ locale: 'de-DE' });
  page.on('dialog', (d) => d.accept());
  page.on('pageerror', (e) => check('no page error', false, e.message));
  await page.goto(`${base}/#/stammdaten`);
  await page.locator('h1').waitFor();
  // without a login the planning values of the browser hold until they are reset
  await page.evaluate(() => localStorage.setItem('planning-values', JSON.stringify({ seed: 7 })));
  await page.goto(`${base}/#/plan`);
  await page.reload();
  await page.locator('#planning-values p').waitFor({ timeout: 10000 }).catch(() => {});
  check('without a login the planning values stay over a reload', await page.evaluate(() => localStorage.getItem('planning-values')) === '{"seed":7}'
    && (await page.locator('#planning-values p').innerText().catch(() => '')).startsWith('Eigene Planungswerte aktiv (Startwert 7). Sie gelten bis zum Zurücksetzen.'),
    await page.locator('#planning-values p').innerText().catch(() => 'no line'));
  await page.evaluate(() => localStorage.removeItem('planning-values'));
  await page.goto(`${base}/#/stammdaten`);
  await page.locator('h1').waitFor();

  // 1. backend restart: status shown, requests repeated, no error toast, view loaded again afterwards
  await page.evaluate(() => fetch('/api/dev/restart?ms=3000', { method: 'POST' }));
  await page.goto(`${base}/#/regeln`);
  await page.locator('#restart-status:not([hidden])').waitFor({ timeout: 5000 });
  check('restart status shown', true, await page.locator('#restart-status').textContent());
  await page.locator('#h-goals').waitFor({ timeout: 20000 });
  check('view loaded after the restart', await page.locator('#restart-status').isHidden());
  check('no error toast during the restart', await page.locator('#toast.error:not([hidden])').count() === 0);

  // 2. the shell saved a download
  await page.evaluate(() => window.dispatchEvent(new CustomEvent('dispofold-download',
    { detail: { name: 'dienstplan-2027-01.json', folder: 'Downloads' } })));
  const toast = await page.locator('#toast:not([hidden])').textContent();
  check('download toast', toast === 'Gespeichert: dienstplan-2027-01.json im Ordner Downloads', toast);

  await page.evaluate(() => window.dispatchEvent(new CustomEvent('dispofold-download-failed',
    { detail: { name: 'dienstplan-2027-01.json', folder: 'Downloads' } })));
  const lostFile = await page.locator('#toast.error:not([hidden]) span').innerText({ timeout: 2000 }).catch(() => 'no message');
  check('a failed download: an error that stays', lostFile.startsWith('Nicht gespeichert: dienstplan-2027-01.json'), lostFile);
  await page.locator('#toast .toast-close').click(); // the next check waits for a message of its own

  // 3. update from a file that is not a bundle: German error from the code
  const bad = join(tmpdir(), `dispofold-bad-${process.pid}.zip`);
  writeFileSync(bad, 'not a zip');
  await page.goto(`${base}/#/einstellungen`);
  await page.locator('.settings').waitFor();
  check('Updates: the edition and the data folder', (await page.locator('.settings').innerText()).includes('Ausgabe: installiert')
    && (await page.locator('#data-dir').innerText()) === '/home/lokal/.local/share/dispofold/daten');
  // separate data only with a folder of its own: no promise that other editions keep apart
  const dirLine = await page.locator('#data-dir').locator('xpath=..').innerText();
  check('Updates: other editions have their own data only with another data folder', /nur dann eigene Daten, wenn sie einen anderen Datenordner anzeigt/.test(dirLine)
    && !/haben ihre eigenen Daten/.test(dirLine), dirLine);
  await page.setInputFiles('#update-file', bad);
  await page.getByRole('button', { name: 'Update einspielen' }).click();
  await page.locator('#toast.error:not([hidden])').waitFor();
  check('bad update file', (await page.locator('#toast span').textContent()).includes('kein Update-Paket'));

  // 4. install the offered update: restart page, then reload with the new version
  await page.getByRole('button', { name: 'Jetzt suchen' }).click();
  await page.getByRole('button', { name: 'Update installieren' }).waitFor();
  check('Updates: the offered update says what installing does', /herunter.*sichert.*startet neu.*bleiben erhalten/
    .test(await page.locator('.settings .release-install-what').innerText()));
  await page.getByRole('button', { name: 'Update installieren' }).click();
  await page.getByText('Dispofold startet neu').first().waitFor();
  await page.locator('.settings').waitFor({ timeout: 30000 });
  check('reloaded with the new version', (await page.locator('.settings p').first().textContent()).includes('1.3.0'));

  // the answer to the install is lost on the way (the program restarts while it answers): the restart page all the same
  for (const from of ['the Updates page', 'the notice']) {
    const lostBase = await startServer({ MOCK_DESKTOP: '1', MOCK_FRONTEND: 'window', MOCK_UPDATE_SOURCE: 'https://updates.example.invalid/dispofold' });
    const lost = await browser.newPage({ locale: 'de-DE' });
    lost.on('dialog', (d) => d.accept());
    await lost.route('**/api/desktop/update/install', async (r) => {
      await r.fetch();
      await r.fulfill({ status: 502, contentType: 'application/json', body: '{"code":"desktop.requestLost","params":{}}' });
    });
    await lost.goto(`${lostBase}/#/${from === 'the notice' ? 'plan' : 'einstellungen'}`);
    if (from === 'the notice') {
      await lost.locator('#banner:not([hidden])').getByRole('button', { name: 'Was ist neu?' }).click();
      await lost.locator('dialog.release-dialog').getByRole('button', { name: 'Jetzt installieren' }).click();
    } else {
      await lost.getByRole('button', { name: 'Jetzt suchen' }).click();
      await lost.getByRole('button', { name: 'Update installieren' }).click();
    }
    check(`install from ${from}, answer lost: the restart page`, await lost.getByRole('heading', { name: 'Dispofold startet neu' })
      .waitFor({ timeout: 5000 }).then(() => true, () => false));
    await lost.close();
  }

  // the question before quitting, held open: an element of the page (the program window has no confirm()), the
  // keyboard on OK; Abbrechen, Esc and the browser's Back keep the program, and the keyboard is back on the button
  const held = await (await browser.newContext({ locale: 'de-DE' })).newPage();
  const waiting = [];
  held.on('dialog', (d) => { waiting.push(d); });
  await held.goto(`${base}/#/regeln`);
  await held.locator('#h-goals').waitFor();
  await held.goto(`${base}/#/plan`);
  const asks = held.locator('dialog.question');
  for (const [name, answer] of [['Abbrechen', () => asks.getByRole('button', { name: 'Abbrechen' }).click()],
    ['Esc', () => held.keyboard.press('Escape')], ['Back', () => held.goBack()]]) {
    await held.locator('#quit').focus();
    await held.keyboard.press('Enter');
    await asks.waitFor();
    check(`question before quitting (${name}): its text, the keyboard on OK`, await asks.locator('p').innerText() === 'Dispofold beenden?'
      && await held.evaluate(() => document.activeElement.textContent) === 'OK');
    await answer();
    await asks.waitFor({ state: 'detached' });
    await held.waitForTimeout(200);
    check(`${name}: not quit, the keyboard back on Beenden`, await held.evaluate(() => document.activeElement.id) === 'quit'
      && await held.getByText('Dispofold wird beendet').count() === 0, await held.evaluate(() => document.activeElement.outerHTML.slice(0, 80)));
  }
  check('the browser asked nothing itself', waiting.length === 3 && waiting.every((d) => d.message() === 'Dispofold beenden?'));

  // closing the program window: the shell calls window.__dispofoldClose (desktop-shell/src/close.rs). Nothing to lose: true
  // at once; input not saved or a running backup: the question of leaving the page, one for two clicks on the X
  const closing = () => held.evaluate(() => {
    const may = window.__dispofoldClose();
    if (may === true) return 'closes at once';
    window.closeAnswers = [];
    for (const answer of [may, window.__dispofoldClose()]) answer.then((yes) => window.closeAnswers.push(yes));
    return 'asks';
  });
  const answers = () => held.evaluate(() => window.closeAnswers.join());
  check('closing the window with nothing to lose: no question', await closing() === 'closes at once' && await asks.count() === 0);
  await held.goto(`${base}/#/regeln`);
  await held.locator('input[name="nightDistribution"]:not(:checked)').first().check();
  for (const [name, answer] of [['Abbrechen', 'false,false'], ['OK', 'true,true']]) {
    const asked = await closing();
    const text = await asks.locator('p').innerText();
    check(`closing the window with input not saved (${name}): one question`, asked === 'asks' && await asks.count() === 1
      && text === 'Es gibt ungespeicherte Änderungen. Trotzdem verlassen?', text);
    await asks.getByRole('button', { name }).click();
    await asks.waitFor({ state: 'detached' });
    check(`closing the window, ${name}: the shell is told`, await answers() === answer, await answers());
  }
  await held.evaluate(() => { location.hash = '#/plan'; });
  await asks.getByRole('button', { name: 'OK' }).click();
  let finishBackup;
  await held.route('**/api/backup', (r) => { finishBackup = () => r.abort(); });
  await held.goto(`${base}/#/fachleute/sicherung`);
  await held.fill('#backup-password', 'zwölf Zeichen!');
  await held.fill('#backup-password-repeat', 'zwölf Zeichen!');
  await held.click('#backup-create');
  await held.locator('.backup-running').waitFor();
  check('closing the window while a backup runs asks', await closing() === 'asks', await asks.locator('p').innerText());
  await asks.getByRole('button', { name: 'Abbrechen' }).click();
  finishBackup();
  await held.locator('#backup-create-status .alert-error').waitFor();
  check('closing the window once the backup has ended: no question', await closing() === 'closes at once');

  // 5. quit: closing state, no restart page
  await page.click('#quit');
  await page.getByText('Dispofold wird beendet').waitFor();
  check('quit shows the closing state', await page.getByText('startet neu').count() === 0);

  // 6. browser mode (Linux default): the tab stays open after quitting
  const browserBase = await startServer({ MOCK_DESKTOP: '1', MOCK_FRONTEND: 'browser' });
  const tab = await browser.newPage({ locale: 'de-DE' });
  tab.on('dialog', (d) => d.accept());
  await tab.goto(`${browserBase}/#/plan`);
  await tab.locator('#quit:not([hidden])').waitFor();
  await tab.click('#quit');
  await tab.getByText('Dispofold ist beendet.').waitFor();
  check('browser mode: tab can be closed', await tab.getByText('Dieses Fenster kann geschlossen werden.').count() === 1);

  // 7. Docker build: never asks the shell
  const dockerBase = await startServer({});
  const docker = await browser.newPage({ locale: 'de-DE' });
  const asked = [];
  docker.on('request', (r) => { if (r.url().includes('/__shell/')) asked.push(r.url()); });
  await docker.goto(`${dockerBase}/login.html`);
  await docker.fill('#j_username', 'planung');
  await docker.fill('#j_password', 'x');
  // the login form: "Passwort anzeigen" shows the typed password and hides it again
  await docker.getByLabel('Passwort anzeigen').check();
  const shownType = await docker.locator('#j_password').getAttribute('type');
  await docker.getByLabel('Passwort anzeigen').uncheck();
  check('login: Passwort anzeigen shows and hides the password', shownType === 'text' && await docker.locator('#j_password').getAttribute('type') === 'password');
  await Promise.all([docker.waitForURL((u) => !u.pathname.endsWith('login.html')), docker.click('button[type=submit]')]);
  await docker.locator('#nav a').first().waitFor();
  check('Docker build does not ask /__shell/mode', asked.length === 0, asked.join(', '));
  // a logout the server could not finish: the page stays and says so
  await docker.route('**/api/logout', (r) => r.fulfill({ status: 500, contentType: 'application/json',
    body: JSON.stringify({ code: 'security.logoutFailed', params: {}, error: 'x' }) }));
  await docker.click('#logout');
  await docker.locator('#toast.error:not([hidden])').waitFor({ timeout: 5000 }).catch(() => {});
  await docker.waitForTimeout(500);
  check('a failed logout stays on the page with its message', !docker.url().includes('login.html')
    && (await docker.locator('#toast.error span').innerText().catch(() => '')).startsWith('Nur dieser Browser ist abgemeldet.'), docker.url());
  await docker.unroute('**/api/logout');

  // 8. the guide built into the program, in the window and in browser mode
  for (const mode of ['window', 'browser']) {
    const guideBase = await startServer({ MOCK_DESKTOP: '1', MOCK_FRONTEND: mode });
    const g = await browser.newPage({ locale: 'de-DE', viewport: { width: 1400, height: 900 } });
    g.on('pageerror', (e) => check('no page error', false, e.message));
    const outside = [];
    g.on('request', (r) => { if (new URL(r.url()).hostname !== 'localhost') outside.push(r.url()); });
    const opened = () => g.waitForFunction(() => document.querySelector('#main h1') && !document.querySelector('#main > p.muted'));
    await g.goto(`${guideBase}/#/regeln`);
    await opened();
    const help = g.locator('#help-link');
    check(`${mode}: header help to the built-in guide`, await help.getAttribute('href') === '#/anleitung/einstellungen'
      && await help.getAttribute('target') === null);
    check(`${mode}: no Anleitung menu entry`, await g.locator('#nav a', { hasText: 'Anleitung' }).count() === 0);
    check(`${mode}: settings tabs`, (await g.locator('.page-tabs a').allTextContents()).join('|')
      === 'Regeln|Updates|Erweiterungen|Für Fachleute');
    check(`${mode}: intro links to its page`,
      await g.locator('#main h1 + p.page-intro a').getAttribute('href') === '#/anleitung/einstellungen');
    await help.click();
    await g.waitForFunction(() => location.hash === '#/anleitung/einstellungen'
      && document.querySelector('#main .guide'));
    // the page of the section is drawn already: wait for the overview to replace it
    const sectionPage = await g.$('#main .guide');
    await help.click();
    await g.waitForFunction((old) => location.hash === '#/anleitung' && document.querySelector('#main .guide') && !old.isConnected, sectionPage);
    check(`${mode}: guide title`, await g.locator('#main h1').innerText() === 'Anleitung für die Dienstplanung');
    check(`${mode}: guide leaves the menu unselected`, await g.locator('#nav a[aria-current="page"]').count() === 0);
    const online = g.locator('.guide-online').locator(mode === 'browser' ? 'a' : 'code');
    check(`${mode}: online address ${mode === 'browser' ? 'as a link' : 'to copy'}`,
      (await online.innerText()) === 'https://mschabhuettl.github.io/dispofold/anleitung/');
    // the overview links to every page; each page has its title, the address of the same page on the site and the
    // links to the overview and the neighbouring pages
    const pageLinks = await g.locator('.guide a[href^="#/anleitung/"]').evaluateAll((as) => [...new Set(as.map((a) => a.getAttribute('href')))]);
    check(`${mode}: the overview links to every page`, PAGES.filter(([id]) => id !== 'index').every(([id]) => pageLinks.includes(`#/anleitung/${id}`)), pageLinks.join(' '));
    const overview = PAGES.findIndex(([id]) => id === 'index');
    for (const [i, [id, title]] of PAGES.entries()) {
      await g.goto(`${guideBase}/${guideHref(true, id)}`);
      await g.waitForFunction((t) => document.querySelector('#main h1')?.textContent === t && document.querySelector('#main .guide-pages'), title);
      const nav = await g.locator('#main .guide-pages a').evaluateAll((as) => as.map((a) => a.getAttribute('href')));
      const expected = [id !== 'index' && '#/anleitung', i > 0 && i - 1 !== overview && guideHref(true, PAGES[i - 1][0]),
        i + 1 < PAGES.length && i + 1 !== overview && guideHref(true, PAGES[i + 1][0])].filter(Boolean);
      const address = (await online.innerText()) === guideHref(false, id);
      check(`${mode}: page ${id} with title, site address and page links`, address && JSON.stringify(nav) === JSON.stringify(expected), nav.join(' '));
    }
    // a page with many images: all shown
    await g.goto(`${guideBase}/#/anleitung/plan-bearbeiten`);
    await opened();
    const images = await g.locator('.guide img').evaluateAll(async (imgs) => {
      await Promise.all(imgs.map((i) => (i.complete ? null : new Promise((r) => { i.onload = r; i.onerror = r; }))));
      return imgs.map((i) => i.naturalWidth);
    });
    check(`${mode}: guide images shown`, images.length >= 5 && images.every((w) => w > 0), images.join(' '));
    // "next" from the bottom of a long page shows the next page from its top
    await g.locator('#main .guide-pages a').last().click();
    await g.waitForFunction(() => location.hash === '#/anleitung/auswertungen' && document.querySelector('#main .guide'));
    await g.waitForTimeout(300);
    check(`${mode}: the next page starts at its top`, await g.evaluate(() => window.scrollY) === 0);
    // a link to a section of another page
    await g.goto(`${guideBase}/#/anleitung`);
    await opened();
    await g.locator('.guide a[href="#/anleitung/planen/probleme"]').first().click();
    await g.waitForFunction(() => location.hash === '#/anleitung/planen/probleme' && document.getElementById('probleme'));
    await g.waitForTimeout(300);
    const top = await g.locator('#probleme').evaluate((e) => e.getBoundingClientRect().top);
    check(`${mode}: a link in the guide shows its section`, top > 0 && top < 200, String(top));
    await g.goto(`${guideBase}/#/anleitung/personen/nicht-mehr-aus-dem-quellsystem-%C3%BCbernehmen`);
    await opened();
    await g.waitForTimeout(300);
    const section = await g.locator('[id="nicht-mehr-aus-dem-quellsystem-übernehmen"]').evaluate((e) => e.getBoundingClientRect().top);
    check(`${mode}: section with umlaut by address`, section > 0 && section < 200, String(section));
    await g.goto(`${guideBase}/#/anleitung`);
    await opened();
    const external = await g.locator('.guide a[target="_blank"]').count();
    check(`${mode}: links to the other documents ${mode === 'browser' ? 'open the site' : 'as addresses to copy'}`, mode === 'browser'
      ? external >= 1 : external === 0 && await g.locator('.guide code', { hasText: 'https://mschabhuettl.github.io/dispofold/regeln/' }).count() >= 1);
    // every page of the program: its intro links to a page of the guide, which shows the section
    for (const [path, target] of Object.entries(SECTIONS)) {
      await g.goto(`${guideBase}/#/${path}`);
      await opened();
      const dead = await g.evaluate(() => [...document.querySelectorAll('a[target="_blank"]')].map((a) => a.textContent.trim()));
      const intro = g.locator('#main h1 + p.page-intro a');
      const href = await intro.getAttribute('href');
      await intro.click();
      if (mode === 'window' && dead.length) check(`window: no link to an outside page on ${path}`, false, dead.join(', '));
      const [page, anchor] = target.split('#');
      const landed = await g.waitForFunction(([p, a]) => document.querySelector('#main .guide')
        && (a ? document.getElementById(a) : document.querySelector('#main h1'))
        && location.hash.startsWith(`#/anleitung/${p}`), [page, anchor], { timeout: 10000 }).then(() => true, () => false);
      check(`${mode}: ${path} intro leads to ${target}`, landed && href === guideHref(true, target), href);
    }
    // the window opens no outside page: a link to one would do nothing when clicked
    const dead = await g.evaluate(() => [...document.querySelectorAll('a[target="_blank"]')].map((a) => a.textContent.trim()));
    const source = await g.locator('.sidebar .source-link').first().innerText();
    check(`${mode}: the source code ${mode === 'browser' ? 'as a link' : 'as an address to copy, no link that does nothing'}`, mode === 'browser'
      ? dead.includes('Quellcode (AGPL-3.0)') : dead.length === 0 && source.includes('https://github.com/mschabhuettl/dispofold'), `${source} | ${dead.join(', ')}`);
    check(`${mode}: no request leaves the program`, outside.length === 0, outside.join(', '));
    if (mode === 'window') {
      await g.route('**/anleitung/index.html', (r) => r.fulfill({ status: 404, body: 'not found' }));
      await g.goto(`${guideBase}/#/anleitung`);
      const alert = await g.locator('#main .alert-error').innerText();
      check('missing built-in guide: clear message with the online address',
        alert.includes('fehlt') && alert.includes('https://mschabhuettl.github.io/dispofold/anleitung/'), alert);
    }
    await g.close();
    // a section opened from a page intro before the images were ever loaded (new context, empty cache)
    const fresh = await browser.newContext({ locale: 'de-DE', viewport: { width: 1400, height: 900 } });
    const f = await fresh.newPage();
    await f.goto(`${guideBase}/#/pruefen`);
    await f.waitForFunction(() => document.querySelector('#main h1') && !document.querySelector('#main > p.muted'));
    await f.locator('#main h1 + p.page-intro a').click();
    await f.waitForFunction(() => location.hash === '#/anleitung/planen/probleme' && document.getElementById('probleme'));
    await f.locator('.guide img').evaluateAll((imgs) => Promise.all(imgs.map((i) => (i.complete ? null
      : new Promise((r) => { i.onload = r; i.onerror = r; })))));
    await f.waitForTimeout(300);
    const after = await f.locator('#probleme').evaluate((e) => e.getBoundingClientRect().top);
    check(`${mode}: section from the intro stays in view once the images have loaded`, after > 0 && after < 200, String(after));
    await fresh.close();
  }

  // 9. first start without update settings: asked once, nothing checked before the answer; "Nein" keeps it off
  const checks = (p) => {
    const seen = { checks: 0, saved: [] };
    p.on('request', (r) => {
      if (r.url().includes('/api/desktop/update?check=true')) seen.checks++;
      if (r.url().endsWith('/api/desktop/update/settings')) seen.saved.push(r.postDataJSON());
    });
    return seen;
  };
  const noBase = await startServer({ MOCK_DESKTOP: '1', MOCK_FRONTEND: 'window', MOCK_UPDATE_ASK: '1' });
  const no = await browser.newPage({ locale: 'de-DE' });
  const noSeen = checks(no);
  await no.goto(`${noBase}/#/plan`);
  const question = no.locator('#update-consent');
  await question.waitFor();
  check('first start asks whether to check', (await question.locator('h2').innerText())
    === 'Soll Dispofold automatisch nach neuen Versionen suchen?');
  check('"Ja" is preselected', await no.evaluate(() => document.activeElement?.textContent) === 'Ja');
  await no.keyboard.press('Escape');
  await no.keyboard.press('Escape');
  await no.waitForTimeout(500);
  const escaped = await question.isVisible();
  check('Escape is no answer', noSeen.saved.length === 0 && noSeen.checks === 0, escaped ? 'still open' : 'closed, nothing saved');
  if (!escaped) {
    await no.reload();
    await question.waitFor();
    check('closed without an answer: asked again on the next start', true);
  }
  await question.getByRole('button', { name: 'Nein' }).click();
  await question.waitFor({ state: 'detached' });
  check('"Nein" saves no source', JSON.stringify(noSeen.saved) === '[{"source":"","checkOnStart":true}]', JSON.stringify(noSeen.saved));
  await no.reload();
  await no.locator('#nav a').first().waitFor();
  await no.waitForTimeout(800);
  check('asked only once', await no.locator('#update-consent').count() === 0);
  check('"Nein": no check, no notice', noSeen.checks === 0 && await no.locator('#banner').isHidden(), `${noSeen.checks} checks`);

  // 10. "Ja" (Enter on the preselected answer): the GitHub source with the check on start, then the notice
  const yesBase = await startServer({ MOCK_DESKTOP: '1', MOCK_FRONTEND: 'window', MOCK_UPDATE_ASK: '1' });
  const yes = await browser.newPage({ locale: 'de-DE' });
  yes.on('dialog', (d) => d.accept());
  const yesSeen = checks(yes);
  await yes.goto(`${yesBase}/#/plan`);
  await yes.locator('#update-consent').waitFor();
  check('no check before the answer', yesSeen.checks === 0);
  await yes.keyboard.press('Enter');
  const notice = yes.locator('#banner:not([hidden])');
  await notice.waitFor();
  check('"Ja" saves the GitHub source with the check on start', JSON.stringify(yesSeen.saved)
    === '[{"source":"https://api.github.com/repos/mschabhuettl/dispofold/releases/latest","checkOnStart":true}]', JSON.stringify(yesSeen.saved));
  check('desktop notice', (await notice.locator('span').innerText()) === 'Neue Version 1.3.0 verfügbar');
  await notice.getByRole('button', { name: 'Was ist neu?' }).click();
  const release = yes.locator('dialog.release-dialog');
  check('desktop dialog: title, notes and the page as an address', (await release.locator('h2').innerText()) === 'Dispofold 1.3.0'
    && (await release.locator('.release-notes').innerText()).includes('Wochenenden')
    && (await release.locator('code').innerText()) === 'https://github.com/mschabhuettl/dispofold/releases/tag/v1.3.0'
    && await release.locator('ol').count() === 0);
  check('desktop dialog: what installing does (download, backup, restart, what stays)', /herunter.*sichert.*startet neu.*bleiben erhalten/
    .test(await release.locator('.release-install-what').innerText()));
  // a failed install is told inside the dialog (the toast would sit behind the modal dialog)
  await yes.route('**/api/desktop/update/install', (r) => r.fulfill({ status: 400, contentType: 'application/json',
    body: JSON.stringify({ code: 'desktop.update.sourceUnreachable', params: {}, error: 'Die Update-Quelle ist nicht erreichbar.' }) }));
  await release.getByRole('button', { name: 'Jetzt installieren' }).click();
  const failure = release.getByRole('alert');
  await failure.waitFor({ timeout: 5000 }).catch(() => {});
  check('a failed install is shown in the dialog', await release.isVisible() && await failure.isVisible()
    && (await failure.innerText()).length > 0, await failure.isVisible() ? await failure.innerText() : 'no message in the dialog');
  await yes.unroute('**/api/desktop/update/install');
  await release.getByRole('button', { name: 'Jetzt installieren' }).click();
  await yes.getByText('Dispofold startet neu').first().waitFor();
  await yes.locator('#nav a').first().waitFor({ timeout: 30000 });
  await yes.waitForTimeout(800);
  check('installed from the notice; no notice for the running version', await yes.locator('#banner').isHidden());

  // first start on the Updates page: after "Ja" the form shows the saved source, so "Speichern" keeps the check on
  const formBase = await startServer({ MOCK_DESKTOP: '1', MOCK_FRONTEND: 'window', MOCK_UPDATE_ASK: '1' });
  const form = await browser.newPage({ locale: 'de-DE' });
  const formSeen = checks(form);
  await form.goto(`${formBase}/#/einstellungen`);
  await form.locator('#update-consent').waitFor();
  await form.locator('#update-source').waitFor();
  await form.keyboard.press('Enter');
  await form.locator('#update-consent').waitFor({ state: 'detached' });
  await form.waitForFunction(() => document.getElementById('update-source')?.value.startsWith('https://api.github.com/'), null,
    { timeout: 5000 }).catch(() => {});
  await form.getByRole('button', { name: 'Speichern' }).click();
  await form.waitForTimeout(500);
  check('Updates page behind the question: "Speichern" after "Ja" keeps the GitHub source', formSeen.saved.length === 2
    && formSeen.saved[1].source === 'https://api.github.com/repos/mschabhuettl/dispofold/releases/latest'
    && formSeen.saved[1].checkOnStart === true, JSON.stringify(formSeen.saved));

  // Flatpak: Flatpak brings the updates; no question, no check, the Updates page only names "flatpak update"
  const fpBase = await startServer({ MOCK_DESKTOP: '1', MOCK_FRONTEND: 'window', MOCK_UPDATE_ASK: '1' });
  const fp = await browser.newPage({ locale: 'de-DE' });
  const fpSeen = checks(fp);
  await fp.route(/\/api\/desktop\/update\?/, (r) => r.fulfill({ contentType: 'application/json', body: JSON.stringify({
    current: '1.2.0', source: '', checkOnStart: false, available: null, error: null, errorCode: null, errorParams: null,
    ask: false, releases: null, flatpak: true }) }));
  await fp.goto(`${fpBase}/#/einstellungen`);
  await fp.locator('.settings pre').waitFor();
  await fp.waitForTimeout(800);
  check('Flatpak: no question, no check, no update form; the page names "flatpak update"',
    fpSeen.checks === 0 && await fp.locator('#update-consent').count() === 0
    && await fp.locator('#update-source, #update-file').count() === 0
    && (await fp.locator('.settings pre').innerText()) === 'flatpak update io.github.mschabhuettl.Dispofold',
    `${fpSeen.checks} checks`);

  // Package with the marker (AUR): the package manager brings the updates; as above, with the marker's command
  const pmBase = await startServer({ MOCK_DESKTOP: '1', MOCK_FRONTEND: 'window', MOCK_UPDATE_ASK: '1' });
  const pm = await browser.newPage({ locale: 'de-DE' });
  const pmSeen = checks(pm);
  await pm.route(/\/api\/desktop\/update\?/, (r) => r.fulfill({ contentType: 'application/json', body: JSON.stringify({
    current: '1.2.0', source: '', checkOnStart: false, available: null, error: null, errorCode: null, errorParams: null,
    ask: false, releases: null, flatpak: false, packageManager: 'yay -Syu dispofold-bin' }) }));
  await pm.goto(`${pmBase}/#/einstellungen`);
  await pm.locator('.settings pre').waitFor();
  await pm.waitForTimeout(800);
  check('package manager: no question, no check, no update form; the page names the marker\'s command',
    pmSeen.checks === 0 && await pm.locator('#update-consent').count() === 0
    && await pm.locator('#update-source, #update-file').count() === 0
    && (await pm.locator('.settings pre').innerText()) === 'yay -Syu dispofold-bin'
    && (await pm.locator('.settings').innerText()).includes('Paketverwaltung'),
    `${pmSeen.checks} checks`);

  // 11. Docker build: the notice of the server's check for planners, dismissed per version; viewers never see it
  const serverBase = await startServer({ MOCK_RELEASE: '1.3.0' });
  const login = async (p, user) => {
    await p.goto(`${serverBase}/login.html`);
    await p.fill('#j_username', user);
    await p.fill('#j_password', 'x');
    await Promise.all([p.waitForURL((u) => !u.pathname.endsWith('login.html')), p.click('button[type=submit]')]);
    await p.locator('#nav a').first().waitFor();
  };
  const planner = await (await browser.newContext({ locale: 'de-DE' })).newPage();
  planner.on('pageerror', (e) => check('no page error', false, e.message));
  await login(planner, 'planung');
  const serverNotice = planner.locator('#banner:not([hidden])');
  await serverNotice.waitFor();
  check('server notice for planners', (await serverNotice.locator('span').innerText()) === 'Neue Version 1.3.0 verfügbar');
  await serverNotice.getByRole('button', { name: 'Was ist neu?' }).click();
  const serverDialog = planner.locator('dialog.release-dialog');
  const link = serverDialog.getByRole('link', { name: 'Seite der Version auf GitHub öffnen' });
  check('server dialog: release page link, update steps with the tag, no install button',
    await link.getAttribute('href') === 'https://github.com/mschabhuettl/dispofold/releases/tag/v1.3.0'
    && await link.getAttribute('target') === '_blank'
    && (await serverDialog.locator('ol').innerText()).includes('TAG=1.3.0')
    && await serverDialog.getByRole('button', { name: 'Jetzt installieren' }).count() === 0);
  await serverDialog.getByRole('button', { name: 'Schließen' }).click();
  await planner.getByRole('button', { name: 'Hinweis für diese Version ausblenden' }).click();
  check('dismissed: hidden', await planner.locator('#banner').isHidden());
  await planner.reload();
  await planner.locator('#nav a').first().waitFor();
  await planner.waitForTimeout(800);
  check('dismissed: stays hidden after a reload', await planner.locator('#banner').isHidden());
  // a newer release comes back; its notes are shown as text, never as HTML
  await planner.route('**/api/release', (r) => r.fulfill({ contentType: 'application/json', body: JSON.stringify({ current: '1.2.0',
    available: { version: '1.4.0', title: null, notes: '<img src=x onerror="window.injected=1"> **fett**', url: 'javascript:alert(1)' } }) }));
  await planner.reload();
  await serverNotice.waitFor();
  check('a newer version shows again', (await serverNotice.locator('span').innerText()) === 'Neue Version 1.4.0 verfügbar');
  await serverNotice.getByRole('button', { name: 'Was ist neu?' }).click();
  check('notes as text, no link that is not https', await serverDialog.locator('.release-notes img').count() === 0
    && (await serverDialog.locator('.release-notes').innerText()).startsWith('<img')
    && await serverDialog.locator('a').count() === 0 && (await serverDialog.locator('h2').innerText()) === 'Version 1.4.0'
    && await planner.evaluate(() => window.injected) === undefined);
  // a release the server finds after the page was opened shows on a later page change
  const late = await (await browser.newContext({ locale: 'de-DE' })).newPage();
  await late.clock.install();
  let found = false;
  await late.route('**/api/release', (r) => (found ? r.continue() : r.fulfill({ contentType: 'application/json',
    body: JSON.stringify({ current: '1.2.0', available: null }) })));
  await login(late, 'planung');
  await late.waitForTimeout(500);
  const hiddenFirst = await late.locator('#banner').isHidden();
  found = true;
  await late.clock.fastForward('11:00');
  await late.locator('#nav a[data-group="settings"]').click();
  await late.locator('#banner:not([hidden])').waitFor({ timeout: 5000 }).catch(() => {});
  check('a release found later shows on a later page change', hiddenFirst && await late.locator('#banner').isVisible());
  const viewer = await (await browser.newContext({ locale: 'de-DE' })).newPage();
  const viewerAsked = [];
  viewer.on('request', (r) => { if (r.url().includes('/api/release')) viewerAsked.push(r.url()); });
  await login(viewer, 'ansicht');
  await viewer.waitForTimeout(800);
  check('viewers: no notice, not even asked', await viewer.locator('#banner').isHidden() && viewerAsked.length === 0);

  // 12. the password page of the program window (desktop-shell/pages, /__shell/state answered here): on the first
  // start the length and the repeat are checked while typing, "Passwort anzeigen" shows both fields; unlocking later
  // has the switch but no checks
  for (const firstStart of [true, false]) {
    const shell = await (await browser.newContext({ locale: 'de-DE' })).newPage();
    shell.on('pageerror', (e) => check('password page: no page error', false, e.message));
    await shell.route('**/*', (route) => {
      const name = new URL(route.request().url()).pathname.replace(/^\/__shell\//, '');
      if (name === 'state') return route.fulfill({ json: { phase: 'needPassword', firstStart, error: null } });
      if (!/^[a-z]+(\.(js|css))?$/.test(name)) return route.fulfill({ status: 404, body: '' });
      const file = join(root, '..', 'desktop-shell', 'pages', name.includes('.') ? name : `${name}.html`);
      return route.fulfill({ body: readFileSync(file), contentType: file.endsWith('.js') ? 'text/javascript' : file.endsWith('.css') ? 'text/css' : 'text/html' });
    });
    await shell.goto('http://dispofold.localhost/__shell/unlock');
    await shell.locator('#submit').filter({ hasText: firstStart ? 'Passwort festlegen' : 'Entsperren' }).waitFor();
    if (firstStart) {
      await shell.fill('#password', 'kurz');
      const short = await shell.locator('#check-length').innerText();
      await shell.fill('#password', 'zwölf-zeichen-lang');
      const long = await shell.locator('#check-length').innerText();
      await shell.fill('#repeat', 'zwölf');
      const differs = await shell.locator('#check-repeat').innerText();
      await shell.fill('#repeat', 'zwölf-zeichen-lang');
      const same = await shell.locator('#check-repeat').innerText();
      check('first start: length checked while typing, against the minimum of 12', short === 'Noch zu kurz: 4 von mindestens 12 Zeichen.'
        && long.startsWith('Länge passt'), `${short} / ${long}`);
      check('first start: the repeat checked while typing', differs === 'Wiederholung stimmt noch nicht überein.'
        && same === 'Wiederholung stimmt überein.' && await shell.locator('#check-repeat.ok').count() === 1, `${differs} / ${same}`);
    } else {
      check('unlock: no checks while typing', await shell.locator('#checks').isHidden());
    }
    await shell.getByLabel('Passwort anzeigen').check();
    const types = await shell.locator('#password, #repeat').evaluateAll((els) => els.map((e) => e.type));
    await shell.getByLabel('Passwort anzeigen').uncheck();
    check(`${firstStart ? 'first start' : 'unlock'}: Passwort anzeigen shows the fields and hides them again`, types.every((x) => x === 'text')
      && (await shell.locator('#password, #repeat').evaluateAll((els) => els.map((e) => e.type))).every((x) => x === 'password'));
    await shell.context().close();
  }
} finally {
  await browser.close();
  for (const s of servers) s.kill();
}
if (failed) process.exit(1);
console.log('desktop window behaviour ok');
