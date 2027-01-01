// Playwright check of Einstellungen → Für Fachleute → Sicherung on the dev server's mock API: create a full backup
// (the password twice, at least 12 characters, the warning about a lost password, the running time and no percentage,
// the file name of the download), check it without and with its password (the summary with its duration), restore it
// after the summary and an explicit confirmation (on a server only after a backup made on the page, in the desktop
// program with the backup of the replaced data), and the error states, each saying what to do (the GRANT to copy).
//   npm run build && node scripts/check-backup.mjs     (Chromium via `npx playwright install chromium`)
// SHOTS=<folder> saves a picture of each state there.
import { spawn } from 'node:child_process';
import { copyFileSync, mkdtempSync, rmSync } from 'node:fs';
import { createServer } from 'node:net';
import { tmpdir } from 'node:os';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { launchBrowser } from './browser.mjs';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
const shots = process.env.SHOTS;
const PASSWORD = 'ein langer Satz als Passwort';
// the downloads under the name the server gives, as a browser saves them (the file field shows that name)
const saved = mkdtempSync(join(tmpdir(), 'check-backup-'));
const keep = async (download) => { const path = join(saved, download.suggestedFilename()); await download.saveAs(path); return path; };
// whether an element is within the window (after a scroll to it)
// In whole pixels, as the browser scrolls: a box scrolled to the edge may end a fraction of a pixel behind it (with a
// short date in its text, such as 1. Juli, at 900.016 of 900).
const inView = (locator) => locator.evaluate((e) => { const r = e.getBoundingClientRect(); return Math.round(r.top) >= 0 && Math.round(r.bottom) <= innerHeight; });
let failed = false;
const check = (name, ok, detail = '') => {
  console.log(`${ok ? 'ok  ' : 'FAIL'} ${name}${ok || !detail ? '' : `: ${detail}`}`);
  if (!ok) failed = true;
};

async function server(env) {
  const port = await new Promise((resolve) => {
    const s = createServer().listen(0, () => { const p = s.address().port; s.close(() => resolve(p)); });
  });
  const child = spawn(process.execPath, [join(root, 'scripts', 'dev-server.mjs'), String(port)], { stdio: ['ignore', 'pipe', 'inherit'],
    env: { ...process.env, ...env } });
  await new Promise((resolve) => child.stdout.on('data', (d) => { if (String(d).includes('dev server on')) resolve(); }));
  return { child, base: `http://localhost:${port}` };
}

const browser = await launchBrowser();
const servers = [];
try {
  // the server: log in as a planner
  const s = await server({});
  servers.push(s.child);
  const context = await browser.newContext({ locale: 'de-DE', acceptDownloads: true, viewport: { width: 1100, height: 900 } });
  const page = await context.newPage();
  page.on('pageerror', (e) => { console.error('page error:', e.message); failed = true; });
  const shot = async (name) => { if (shots) await page.screenshot({ path: join(shots, `sicherung-${name}.png`), fullPage: true }); };
  await page.goto(`${s.base}/login.html`);
  await page.fill('#j_username', 'planung');
  await page.fill('#j_password', 'x');
  await Promise.all([page.waitForURL((u) => !u.pathname.endsWith('login.html')), page.click('button[type=submit]')]);
  await page.evaluate(() => fetch('/api/import/demo', { method: 'POST' }));
  const open = async () => {
    // anew, also from the same address (a change of the hash alone draws nothing)
    await page.goto(`${s.base}/#/fachleute/sicherung`);
    await page.reload();
    await page.waitForSelector('#backup-create');
  };
  const text = (sel) => page.locator(sel).innerText();
  await open();
  check('a part Sicherung under Für Fachleute, without the month picker', (await page.locator('a[href="#/fachleute/sicherung"]').getAttribute('aria-current')) === 'page'
    && await page.locator('.month-picker').isHidden());
  check('the warning that a lost password makes the backup useless', /unbrauchbar/.test(await text('#backup-lost-warning')));
  await shot('1-seite');

  // creating: the password twice, at least 12 characters
  const create = async (pw, repeat = pw) => {
    await page.fill('#backup-password', pw);
    await page.fill('#backup-password-repeat', repeat);
    await page.click('#backup-create');
  };
  await create('');
  check('no password: asked for one', /Bitte ein Passwort/.test(await text('#backup-create-status')));
  await create('elf Zeichen');
  check('11 characters: too short, with the minimum', /hat 11 Zeichen, es braucht mindestens 12/.test(await text('#backup-create-status')));
  await create(PASSWORD, `${PASSWORD}!`);
  check('the repetition differs: said so', /verschieden/.test(await text('#backup-create-status')));
  await shot('2-passwort-verschieden');
  const downloading = page.waitForEvent('download');
  await create(PASSWORD);
  await page.waitForSelector('#backup-create-status .backup-running');
  const runningText = await text('#backup-create-status');
  check('while it runs: its running time, no percentage', /Sicherung wird erstellt … seit \d+ s/.test(runningText) && !runningText.includes('%'), runningText);
  check('while it runs the other buttons and the fields wait', await page.locator('#backup-check').isDisabled()
    && await page.locator('#backup-file').isDisabled() && await page.locator('#backup-check-password').isDisabled() && await page.locator('#backup-password').isDisabled());
  await shot('3-wird-erstellt');
  const download = await downloading;
  const file = await keep(download);
  check('the download is named as the server names it', /^Dispofold-Sicherung-\d{4}-\d{2}-\d{2}-\d{4}Z\.dfsicherung$/.test(download.suggestedFilename()), download.suggestedFilename());
  await page.waitForSelector('#backup-create-status .alert');
  check('done: the duration and the file', /Sicherung erstellt in [\d,]+ s: Dispofold-Sicherung-/.test(await text('#backup-create-status')));
  check('the password fields are empty again', (await page.inputValue('#backup-password')) === '' && (await page.inputValue('#backup-password-repeat')) === '');
  await shot('4-erstellt');

  // checking: without a password only whether it can be read, with a wrong one said so, with the right one the summary
  const checkFile = async (pw) => {
    await page.setInputFiles('#backup-file', file);
    await page.fill('#backup-check-password', pw);
    await page.click('#backup-check');
    await page.waitForSelector('#backup-check-status .alert');
  };
  await page.click('#backup-check');
  check('check without a file: asked for one', /Bitte eine Sicherung wählen/.test(await text('#backup-check-status')));
  await checkFile('');
  check('check without a password: readable, the content needs the password', /kann die Datei lesen/.test(await text('#backup-check-status'))
    && /mit ihrem Passwort prüfen/.test(await text('#backup-restore')));
  await shot('5-pruefen-ohne-passwort');
  await checkFile('falsch');
  check('a wrong password: said so, with what to do', /Passwort der Sicherung ist falsch. Bitte das Passwort eingeben/.test(await text('#backup-check-status')));
  await shot('6-falsches-passwort');
  await checkFile(PASSWORD);
  const summary = await text('#backup-summary');
  check('the summary: in order, its duration, created, program version, rows per table',
    /Geprüft in 1,8 s/.test(summary) && /Erstellt am/.test(summary) && /0\.58\.0/.test(summary) && /Stammdaten/.test(summary) && /Pläne/.test(summary), summary);
  check('restore: what it replaces, a confirmation, the button off until ticked', /ersetzt alle Daten/.test(await text('#backup-restore'))
    && await page.locator('#backup-restore-run').isDisabled() && !(await page.locator('#backup-restore-confirm').isDisabled()));
  await shot('7-zusammenfassung');

  // a server keeps no backup of the replaced data: only after one made on the page
  await open();
  await checkFile(PASSWORD);
  check('server, no backup made on the page: asked for one first, downloaded, confirmation and button off',
    /heruntergeladen/.test(await text('#backup-restore')) && /herunterladen/.test(await text('#backup-restore-need'))
    && await page.locator('#backup-restore-need').isVisible() && await page.locator('#backup-restore-confirm').isDisabled()
    && await page.locator('#backup-restore-run').isDisabled());
  check('the file field shows the name of the backup', (await page.locator('#backup-file').evaluate((e) => e.files[0]?.name ?? '')).endsWith('.dfsicherung'));
  await shot('8-zuerst-sichern');
  const route = page.url();
  await page.click('#backup-restore-need a');
  check('the hint leads up to Sicherung erstellen: the password field, the page stays',
    await page.evaluate(() => document.activeElement?.id) === 'backup-password' && page.url() === route && await inView(page.locator('#backup-password')));
  const again = page.waitForEvent('download');
  await create(PASSWORD);
  await again;
  await page.waitForSelector('#backup-create-status .alert');
  check('after the backup: the confirmation can be ticked', !(await page.locator('#backup-restore-need').count()) && !(await page.locator('#backup-restore-confirm').isDisabled()));
  await page.check('#backup-restore-confirm');
  check('ticked: the button is on', await page.locator('#backup-restore-run').isEnabled());
  await shot('9-bestaetigt');
  await page.click('#backup-restore-run');
  await page.waitForSelector('#backup-restore-status .backup-running');
  check('restoring: its running time, no percentage', /wird wiederhergestellt … seit \d+ s/.test(await text('#backup-restore-status')) && !(await text('#backup-restore-status')).includes('%'));
  await shot('10-wird-wiederhergestellt');
  await page.waitForSelector('#backup-restored');
  check('restored: duration, the way to load anew, everything else off', /Wiederhergestellt in 2,3 s/.test(await text('#backup-restored'))
    && /auch andere Nutzer, sehen den alten Stand, bis sie Dispofold neu laden\. Deshalb allen Bescheid geben: erst neu laden, dann weiterarbeiten\./.test(await text('#backup-restored'))
    && !/nimmt Dispofold nicht mehr an/.test(await text('#backup-restored')) && await page.inputValue('#backup-check-password') === ''
    && await page.locator('#backup-reload').isVisible() && await page.locator('#backup-create').isDisabled() && await page.locator('#backup-check').isDisabled());
  check('restored: the focus on Neu laden, the box in the window', await page.evaluate(() => document.activeElement?.id) === 'backup-reload'
    && await inView(page.locator('#backup-restored')));
  await shot('11-wiederhergestellt');

  // the errors: each says what to do
  const fail = async (code, params, action) => {
    await page.evaluate(({ c, p }) => fetch(`/api/dev/backup-error?code=${c}&params=${encodeURIComponent(JSON.stringify(p))}`, { method: 'POST' }),
      { c: code, p: params });
    await action();
  };
  const grant = 'GRANT CREATE ON DATABASE dienstplanung TO dispofold;';
  await open();
  // a check again that fails: the restore of the earlier one goes
  await checkFile(PASSWORD);
  await fail('backup.busy', {}, () => page.click('#backup-check'));
  await page.waitForSelector('#backup-check-status .alert-error');
  check('a check again that fails: no restore of the earlier check left', await page.locator('#backup-restore-confirm').count() === 0);
  // a password the server could not take in its header: said before anything is sent
  await page.fill('#backup-check-password', 'ä'.repeat(513));
  await page.click('#backup-check');
  check('check, a password over 1024 bytes: said at once', /zu lang/.test(await text('#backup-check-status')));
  // the chosen file gone before it is read: what to do, not the browser's own words
  const gone = join(saved, 'weg.dfsicherung');
  copyFileSync(file, gone);
  await page.setInputFiles('#backup-file', gone);
  rmSync(gone);
  await page.fill('#backup-check-password', PASSWORD);
  await page.click('#backup-check');
  await page.waitForSelector('#backup-check-status .alert-error');
  check('the file gone before it is read: choose it again', /noch einmal wählen/.test(await text('#backup-check-status')), await text('#backup-check-status'));
  await fail('backup.noCreateRight', { grant }, () => checkFile(PASSWORD));
  check('no right to create the schema: the GRANT to copy', (await text('#backup-grant')) === grant && await page.locator('#backup-grant-copy').isVisible());
  await shot('12-fehler-grant');
  for (const [code, params, pattern] of [
    ['backup.busy', {}, /gleich noch einmal versuchen/],
    ['backup.newer', { program: '0.60.0' }, /0\.60\.0\). Bitte zuerst Dispofold aktualisieren/],
    ['backup.unreadable', {}, /andere Kopie/],
    ['backup.uploadTimeout', { seconds: 1024 }, /1\s?024 Sekunden\). Bitte noch einmal versuchen/],
    ['backup.noSpace', { path: '/var/tmp/dispofold' }, /Bitte Platz schaffen/],
    ['backup.noTempDir', { path: '/var/tmp/dispofold' }, /Schreibrechte/],
    ['backup.invalid', {}, /Endung \.dfsicherung wählen/],
  ]) {
    await fail(code, params, () => checkFile(PASSWORD));
    check(`check, ${code}: says what to do`, pattern.test(await text('#backup-check-status')), await text('#backup-check-status'));
    if (code === 'backup.noSpace') await shot('13-fehler-platz');
  }
  for (const [code, params, pattern] of [
    ['backup.valueTooLarge', { table: 'plan', column: 'assignments', length: 70000000, maxValue: 67108864 }, /Betriebsanleitung/],
    ['data.tooLarge', { table: 'dataset', length: 70000000, maxValue: 67108864 }, /in kleineren Teilen/],
  ]) {
    await fail(code, params, () => create(PASSWORD));
    await page.waitForSelector('#backup-create-status .alert-error');
    check(`create, ${code}: says what to do`, pattern.test(await text('#backup-create-status')), await text('#backup-create-status'));
  }
  check('create failed: both password fields empty again',
    await page.inputValue('#backup-password') === '' && await page.inputValue('#backup-password-repeat') === '');
  const third = page.waitForEvent('download');
  await create(PASSWORD);
  await third;
  await page.waitForSelector('#backup-create-status .alert:not(.alert-error)');
  await checkFile(PASSWORD);
  await page.check('#backup-restore-confirm');
  await fail('backup.solving', {}, () => page.click('#backup-restore-run'));
  await page.waitForSelector('#backup-restore-status .alert-error');
  check('restore while a plan is computed: says what to do, the box in the window', /abwarten oder im Dienstplan stoppen/.test(await text('#backup-restore-status'))
    && await inView(page.locator('#backup-restore-status .alert-error')));
  await shot('14-fehler-planung');
  // the connection breaks off while the data are replaced: the outcome is open, so look instead of a second run
  await page.route('**/api/backup/restore', (r) => r.abort());
  await page.click('#backup-restore-run');
  await page.waitForSelector('#backup-restore-unknown');
  check('restore broken off: the outcome open, load anew and look, nothing to start again',
    /Ob das Wiederherstellen fertig wurde, ist offen/.test(await text('#backup-restore-unknown')) && await page.locator('#backup-restore-unknown #backup-reload').isVisible()
    && await page.locator('#backup-restore-run').isDisabled() && await page.locator('#backup-create').isDisabled()
    && await page.evaluate(() => document.activeElement?.id) === 'backup-reload');
  await shot('15-verbindung-abgebrochen');
  await page.unroute('**/api/backup/restore');
  // the server itself does not know whether the change was kept (data.outcomeUnknown): open as well
  await open();
  const fourth = page.waitForEvent('download');
  await create(PASSWORD);
  await fourth;
  await page.waitForSelector('#backup-create-status .alert:not(.alert-error)');
  await checkFile(PASSWORD);
  await page.check('#backup-restore-confirm');
  await page.route('**/api/backup/restore', (r) => r.fulfill({ status: 500, contentType: 'application/json',
    body: JSON.stringify({ code: 'data.outcomeUnknown', params: {}, error: 'unknown' }) }));
  await page.click('#backup-restore-run');
  await page.waitForSelector('#backup-restore-unknown, #backup-restore-status .alert-error');
  const unknownText = await page.locator('#backup-restore-unknown').innerText().catch(() => '');
  check('restore, data.outcomeUnknown: unclear, maybe partly replaced, load anew and look, else the backup downloaded before, no work till then',
    /Ob das Wiederherstellen gespeichert wurde, ist unklar\. Die Daten können schon teilweise ersetzt sein\. Bitte die Seite neu laden und prüfen/.test(unknownText)
    && /die Sicherung der bisherigen Daten einspielen, die vor dem Wiederherstellen auf dieser Seite heruntergeladen wurde/.test(unknownText) && /nicht weiterarbeiten/.test(unknownText) && !/neu starten/.test(unknownText)
    && await page.locator('#backup-restore-run').isDisabled() && await page.locator('#backup-restore-unknown #backup-reload').isVisible(), unknownText);
  await shot('16-ausgang-unklar');
  check('restore answered: the password field empty', await page.inputValue('#backup-check-password') === '');
  await page.unroute('**/api/backup/restore');
  // answers that do not say the data were replaced, after the file was sent: the outcome open as well, nothing to retry
  let restoreCalls = 0;
  const restoreAnswer = async (name, answer, wait = 0) => {
    await open();
    const dl = page.waitForEvent('download');
    await create(PASSWORD);
    await dl;
    await page.waitForSelector('#backup-create-status .alert:not(.alert-error)');
    await checkFile(PASSWORD);
    await page.check('#backup-restore-confirm');
    restoreCalls = 0;
    await page.route('**/api/backup/restore', async (r) => {
      restoreCalls += 1;
      if (wait) await new Promise((x) => { setTimeout(x, wait); });
      await r.fulfill(typeof answer === 'function' ? answer(restoreCalls) : answer);
    });
    await page.click('#backup-restore-run');
    return name;
  };
  const restoreOpen = async (name) => {
    await page.waitForSelector('#backup-restore-unknown, #backup-restored, #backup-restore-status .alert-error');
    const all = await text('#backup-restore');
    check(`restore, ${name}: the outcome open, only Neu laden`, await page.locator('#backup-restore-unknown').count() === 1
      && !/Wiederhergestellt|Invalid Date|noch einmal versuchen|error\./.test(all)
      && await page.locator('#backup-restore-run').isDisabled() && await page.locator('#backup-reload').isVisible(), all);
    await page.unroute('**/api/backup/restore');
  };
  // the offer says before: other windows closed, not every change of an old page refused; the server's own backup depends on it
  await restoreAnswer('cut off', { status: 200, contentType: 'application/json', body: '{"verified":true,"mill' }, 1500);
  const offer = await text('#backup-restore');
  check('restore offer, server: tell everyone first, not every change of a page opened before is refused, the backup of the server depends on its setup',
    /Vorher allen Bescheid geben/.test(offer) && /lehnt Dispofold danach meist ab/.test(offer) && /hängt von seiner Einrichtung ab/.test(offer)
    && /etwa im Dienstplan, bei Korrekturen oder bei Erweiterungen/.test(offer) && /ändern dann die wiederhergestellten Daten/.test(offer)
    && !/legt Dispofold vorher keine Sicherung/.test(offer), offer);
  // a running restore: leaving the page asks first
  let asked = '';
  page.once('dialog', (x) => { asked = `${x.type()}: ${x.message()}`; x.dismiss(); });
  await page.evaluate(() => { location.hash = '#/stammdaten'; });
  await page.waitForTimeout(300);
  check('restore running: leaving the page asks first, in its own words, and stays', /^confirm: /.test(asked) && /Wiederherstellen/.test(asked)
    && !/ungespeicherte Änderungen/.test(asked) && /fachleute\/sicherung/.test(page.url()), `${asked} ${page.url()}`);
  await restoreOpen('a JSON answer cut off');
  await restoreAnswer('x', { status: 200, contentType: 'application/json', body: '{}' });
  await restoreOpen('an answer without the confirmation');
  await restoreAnswer('x', { status: 502, contentType: 'application/json', body: JSON.stringify({ code: 'desktop.unreachable', params: {} }) });
  await restoreOpen('the window without the backend (502 desktop.unreachable)');
  await restoreAnswer('x', { status: 503, contentType: 'text/plain', body: 'Service Unavailable' });
  await restoreOpen('503 without a code');
  // the window answers desktop.restarting also when the request broke off after the upload: never sent again
  await restoreAnswer('x', (n) => (n === 1 ? { status: 503, contentType: 'application/json', body: JSON.stringify({ code: 'desktop.restarting', params: {} }) }
    : { status: 200, contentType: 'application/json', body: JSON.stringify({ verified: true, millis: 900, created: '2027-01-05T10:00:00Z', autoBackup: null }) }));
  await page.waitForSelector('#backup-restore-unknown, #backup-restored', { timeout: 15000 });
  check('restore answered with desktop.restarting: sent once, the outcome open', restoreCalls === 1 && await page.locator('#backup-restore-unknown').count() === 1,
    `${restoreCalls} ${await text('#backup-restore')}`);
  await page.unroute('**/api/backup/restore');
  // a confirmation without a readable date: done, without a date that says nothing
  await restoreAnswer('x', { status: 200, contentType: 'application/json', body: JSON.stringify({ verified: true, millis: 1 }) });
  await page.waitForSelector('#backup-restored, #backup-restore-unknown');
  check('restored, the answer without its date: done, no Invalid Date', /Wiederhergestellt in/.test(await text('#backup-restore'))
    && !/Invalid Date/.test(await text('#backup-restore')), await text('#backup-restore'));
  await page.unroute('**/api/backup/restore');
  // the file gone before the restore reads it: nothing sent, to try again
  await open();
  const fifth = page.waitForEvent('download');
  await create(PASSWORD);
  await fifth;
  await page.waitForSelector('#backup-create-status .alert:not(.alert-error)');
  const goneAgain = join(saved, 'weg-vor-wiederherstellen.dfsicherung');
  copyFileSync(file, goneAgain);
  await page.setInputFiles('#backup-file', goneAgain);
  await page.fill('#backup-check-password', PASSWORD);
  await page.click('#backup-check');
  await page.waitForSelector('#backup-summary');
  await page.check('#backup-restore-confirm');
  rmSync(goneAgain);
  restoreCalls = 0;
  await page.route('**/api/backup/restore', async (r) => { restoreCalls += 1; await r.continue(); });
  await page.click('#backup-restore-run');
  await page.waitForSelector('#backup-restore-status .alert-error, #backup-restore-unknown, #backup-restored');
  check('restore, the file gone before it is read: nothing sent, the message to choose it again, the restore still offered',
    restoreCalls === 0 && /noch einmal wählen/.test(await text('#backup-restore-status')) && await page.locator('#backup-restore-run').isEnabled(),
    `${restoreCalls} ${await text('#backup-restore-status')}`);
  await page.unroute('**/api/backup/restore');
  // a server set up with a folder for its own backup before a restore (dispofold.backup.auto-dir) names that file
  await restoreAnswer('x', { status: 200, contentType: 'application/json',
    body: JSON.stringify({ verified: true, millis: 900, created: '2027-01-05T10:00:00Z', autoBackup: 'Dispofold-Sicherung-2027-01-06-0900-vor-Wiederherstellen.dfsicherung' }) });
  await page.waitForSelector('#backup-restored');
  check('restored on a server with its own backup before: that file in its folder for backups, not the desktop folder',
    /Der Server hat die bisherigen Daten außerdem als Dispofold-Sicherung-2027-01-06-0900-vor-Wiederherstellen\.dfsicherung in seinem Ordner für Sicherungen abgelegt/.test(await text('#backup-restored'))
    && !/daten\/vollsicherungen/.test(await text('#backup-restored')), await text('#backup-restored'));
  await page.unroute('**/api/backup/restore');
  await context.close();

  // the desktop program: the backup of the replaced data, no backup needed first
  const d = await server({ MOCK_DESKTOP: '1' });
  servers.push(d.child);
  const desk = await browser.newContext({ locale: 'de-DE', acceptDownloads: true, viewport: { width: 1100, height: 900 } });
  const dp = await desk.newPage();
  dp.on('pageerror', (e) => { console.error('page error:', e.message); failed = true; });
  await dp.goto(`${d.base}/#/fachleute/sicherung`);
  await dp.waitForSelector('#backup-create');
  check('desktop, not the store package: no note about it', await dp.locator('#backup-store').count() === 0);
  // the store package (edition store): its data folder goes with the package when it is uninstalled
  const storeDir = 'C:\\Users\\lokal\\AppData\\Local\\Packages\\Dispofold_abc123\\LocalCache\\Local\\Dispofold\\daten';
  await dp.route('**/api/desktop/info', (r) => r.fulfill({ contentType: 'application/json', body: JSON.stringify({ edition: 'store', dataDir: storeDir, packageCopy: true }) }));
  await dp.reload();
  await dp.waitForSelector('#backup-store');
  const storeNote = await dp.locator('#backup-store').innerText();
  check('desktop, store package: the data folder, deleted by Windows on uninstalling, a backup before and kept outside it',
    storeNote.includes(storeDir) && /Beim Deinstallieren löscht Windows ihn mit/.test(storeNote) && /außerhalb dieses Ordners/.test(storeNote), storeNote);
  if (shots) await dp.screenshot({ path: join(shots, 'sicherung-19-store-paket.png'), fullPage: true });
  // variant U (the real folder, kept on uninstalling) or a folder of its own: nothing is deleted with the package
  await dp.unroute('**/api/desktop/info');
  await dp.route('**/api/desktop/info', (r) => r.fulfill({ contentType: 'application/json', body: JSON.stringify({ edition: 'store', dataDir: 'C:\\Users\\lokal\\AppData\\Local\\Dispofold\\daten' }) }));
  await dp.reload();
  await dp.waitForSelector('#backup-create');
  await dp.waitForSelector('#backup-store');
  const otherNote = await dp.locator('#backup-store').innerText();
  check('desktop, store package with its data outside the package copy: the folder and a backup before, no word about deleting',
    otherNote.includes('C:\\Users\\lokal\\AppData\\Local\\Dispofold\\daten') && /Vor dem Deinstallieren oder einem Wechsel des Rechners/.test(otherNote)
    && !/löscht/.test(otherNote), otherNote);
  await dp.unroute('**/api/desktop/info');
  await dp.reload();
  await dp.waitForSelector('#backup-create');
  await dp.fill('#backup-password', PASSWORD);
  await dp.fill('#backup-password-repeat', PASSWORD);
  // the program window: done only once the shell says the file is saved, an error when it says it is not
  const shellSays = (type) => dp.evaluate((name) => window.dispatchEvent(new CustomEvent(name,
    { detail: { name: 'Dispofold-Sicherung.dfsicherung', folder: 'Downloads' } })), type);
  await Promise.all([dp.waitForEvent('download'), dp.click('#backup-create')]);
  await dp.waitForTimeout(500);
  check('desktop: not done before the shell has saved the file', await dp.locator('#backup-create-status .alert').count() === 0
    && await dp.locator('.backup-running').count() === 1);
  await shellSays('dispofold-download-failed');
  await dp.waitForSelector('#backup-create-status .alert');
  const lost = await dp.locator('#backup-create-status').innerText();
  check('desktop, the file could not be saved: an error, no word of a backup made', /^Nicht gespeichert: Dispofold-Sicherung\.dfsicherung/.test(lost)
    && !/erstellt/.test(lost) && await dp.locator('#backup-create-status .alert-error').count() === 1, lost);
  check('desktop, the file could not be saved: the message at the bottom as for every download',
    (await dp.locator('#toast.error:not([hidden]) span').innerText().catch(() => '')).startsWith('Nicht gespeichert: Dispofold-Sicherung.dfsicherung'));
  await dp.fill('#backup-password', PASSWORD);
  await dp.fill('#backup-password-repeat', PASSWORD);
  const [dl] = await Promise.all([dp.waitForEvent('download'), dp.click('#backup-create')]);
  const deskFile = await keep(dl);
  await shellSays('dispofold-download');
  await dp.waitForSelector('#backup-create-status .alert:not(.alert-error)');
  await dp.reload();
  await dp.waitForSelector('#backup-create');
  await dp.setInputFiles('#backup-file', deskFile);
  await dp.fill('#backup-check-password', PASSWORD);
  await dp.click('#backup-check');
  await dp.waitForSelector('#backup-summary');
  check('desktop: the replaced data are saved first, the confirmation needs no backup made on the page',
    /daten\/vollsicherungen\)\. Dispofold behält davon die neuesten 5\./.test(await dp.locator('#backup-restore').innerText()) && !(await dp.locator('#backup-restore-confirm').isDisabled()));
  if (shots) await dp.screenshot({ path: join(shots, 'sicherung-17-desktop-zusammenfassung.png'), fullPage: true });
  // an unknown outcome in the desktop program: the backup Dispofold made before is the way back
  await dp.check('#backup-restore-confirm');
  await dp.route('**/api/backup/restore', (r) => r.fulfill({ status: 500, contentType: 'application/json',
    body: JSON.stringify({ code: 'data.outcomeUnknown', params: {}, error: 'unknown' }) }));
  await dp.click('#backup-restore-run');
  await dp.waitForSelector('#backup-restore-unknown');
  check('desktop, data.outcomeUnknown: the backup Dispofold made before the restore', /die Sicherung der bisherigen Daten einspielen, die Dispofold vor dem Wiederherstellen automatisch angelegt hat/.test(await dp.locator('#backup-restore-unknown').innerText()));
  await dp.unroute('**/api/backup/restore');
  await dp.reload();
  await dp.waitForSelector('#backup-create');
  await dp.setInputFiles('#backup-file', deskFile);
  await dp.fill('#backup-check-password', PASSWORD);
  await dp.click('#backup-check');
  await dp.waitForSelector('#backup-summary');
  await dp.check('#backup-restore-confirm');
  await dp.click('#backup-restore-run');
  await dp.waitForSelector('#backup-restored');
  check('desktop, restored: the name of the backup of the replaced data', /-vor-Wiederherstellen\.dfsicherung im Datenordner/.test(await dp.locator('#backup-restored').innerText()));
  check('desktop, restored: other windows loaded anew before working on, no promise about what they save, the password field empty',
    /ebenso jedes andere Fenster mit Dispofold, das noch offen ist, bevor dort weitergearbeitet wird/.test(await dp.locator('#backup-restored').innerText())
    && !/nimmt Dispofold nicht mehr an/.test(await dp.locator('#backup-restored').innerText()) && await dp.inputValue('#backup-check-password') === '');
  if (shots) await dp.screenshot({ path: join(shots, 'sicherung-18-desktop-wiederhergestellt.png'), fullPage: true });
  await desk.close();
} finally {
  await browser.close();
  rmSync(saved, { recursive: true, force: true });
  servers.forEach((c) => c.kill());
}
console.log(failed ? 'FAIL backup page' : 'ok   backup page');
process.exit(failed ? 1 : 0);
