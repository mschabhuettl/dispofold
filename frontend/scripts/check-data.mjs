// Playwright check of Daten übernehmen and Ausgeben (mock API): planner and viewer menus, the Ausgeben and Monate
// tabs, old addresses, Einstellungen
// opening on its first tab, whichever was used last; Daten übernehmen with a dataset file in the steps Datei laden, Ergebnis and Übernehmen
// (each an address, Weiter off until the step is done, loading changes nothing, one click imports) and the month of the data chosen after it; Monate closing and opening a month; Sichern moved to Für Fachleute, Dateien, its old addresses, the demo data there; Dateien: sections with intros, corrections file of the corrections in effect
// (earlier ones and the changes made in Dispofold), loading a corrections file with its summary, import keeping those changes (preview with conflicts, also from
// the "master data changed" warning), pseudonymised export with a separate key, and viewers refused.
//   npm run build && node scripts/check-data.mjs     (Chromium via `npx playwright install chromium`)
import { spawn } from 'node:child_process';
import { readFileSync } from 'node:fs';
import { createServer } from 'node:net';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { launchBrowser } from './browser.mjs';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
const month = '2027-01';
const fixture = JSON.parse(readFileSync(join(root, '..', 'tests', 'fixtures', 'synthetic', 'demo-dataset-2027-01.synthetic.json'), 'utf8'));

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
    const context = await browser.newContext({ locale: 'de-DE', acceptDownloads: true, viewport: { width: 1400, height: 1000 } });
    await context.addInitScript((m) => sessionStorage.setItem('month', m), month);
    const page = await context.newPage();
    page.on('pageerror', (e) => check('no page error', false, e.message));
    page.on('dialog', (d) => d.accept());
    await page.goto(`${base}/login.html`);
    await page.fill('#j_username', user);
    await page.fill('#j_password', 'x');
    await Promise.all([page.waitForURL((u) => !u.pathname.endsWith('login.html')), page.click('button[type=submit]')]);
    return page;
  };
  const open = async (page) => {
    // reloaded: the same address again would not draw the page anew
    await page.goto(`${base}/#/fachleute/dateien`);
    await page.reload();
    await page.waitForSelector('#h-anonymize');
  };
  const download = async (page, click) => {
    const [d] = await Promise.all([page.waitForEvent('download', { timeout: 10000 }), click()]);
    return { name: d.suggestedFilename(), text: readFileSync(await d.path(), 'utf8') };
  };
  const api = (page, method, path, body) => page.evaluate(async ([m, p, b]) => {
    const r = await fetch(p, { method: m, headers: { 'Content-Type': 'application/json' }, body: b === undefined ? undefined : JSON.stringify(b) });
    return { status: r.status, body: await r.json().catch(() => null) };
  }, [method, path, body]);

  const page = await login('planung');
  await api(page, 'POST', '/api/import/demo');
  const main = page.locator('#main');

  // ---- the menu groups and their tabs ----
  const go = async (hash, ready = '#main h1') => {
    await page.goto(`${base}/?n=${Math.random()}${hash}`);
    await page.waitForSelector(ready);
  };
  await go('#/plan');
  const menu = await page.$$eval('#nav a', (as) => as.map((a) => a.textContent));
  check('the menu of planners', menu.join('|')
    === 'Daten übernehmen|Planen|Ausgeben|Personen|Stammdaten|Einstellungen', menu.join('|'));
  const tabsOf = async (hash) => {
    await go(hash);
    return (await page.$$eval('.page-tabs a', (as) => as.map((a) => a.textContent))).join('|');
  };
  for (const [hash, expected] of [
    ['#/plan', 'Dienstplan|Eingaben|Prüfen|Fairness'], ['#/pruefen', 'Dienstplan|Eingaben|Prüfen|Fairness'],
    ['#/person', 'Liste|Bereiche'], ['#/uebernehmen', ''],
    ['#/ausgeben', 'Ausgeben|Monate'], ['#/monate', 'Ausgeben|Monate'],
    ['#/stammdaten', ''], ['#/regeln', 'Regeln|Updates|Erweiterungen|Für Fachleute'], ['#/fachleute', 'Regeln|Updates|Erweiterungen|Für Fachleute'],
  ]) {
    const tabs = await tabsOf(hash);
    check(`the tabs of ${hash}`, tabs === expected, tabs);
  }
  // old addresses lead to the new pages
  await go('#/import', '#main h1');
  check('the old Daten page leads to Daten übernehmen, at the step shown', page.url().endsWith('#/uebernehmen/datei/laden') && (await page.locator('#main h1').innerText()) === 'Daten übernehmen', page.url());
  // Sichern moved to Einstellungen → Für Fachleute → Dateien; its old addresses lead there, also to the corrections file
  await go('#/sichern', '#h-anonymize');
  check('the old Sichern page leads to Für Fachleute, Dateien', page.url().endsWith('#/fachleute/dateien'), page.url());
  // without a part or with an unknown one: the first part (without extensions Planung) under its address
  for (const hash of ['#/fachleute', '#/fachleute/gibt-es-nicht']) {
    await go(hash, '#experts-planning');
    check(`${hash} opens the first part under its address`, page.url().endsWith('#/fachleute/planung')
      && await page.locator('#main nav.page-views a[aria-current="page"]').innerText() === 'Planung', page.url());
  }
  await go('#/fachleute/dateien', '#h-anonymize');
  check('the part Dateien: the guide help leads to its section', (await page.getAttribute('#help-link', 'href')).endsWith('/daten/dateien'));
  // each part has its own title and intro; the month only where it counts (Dateien exports a month, Planung not)
  const partPage = async () => ({ title: await page.title(), intro: await page.locator('#main h1 + p.page-intro').innerText(),
    month: await page.locator('.month-picker').isVisible() });
  const files = await partPage();
  check('the part Dateien: its title, intro and the month', files.title.startsWith('Für Fachleute: Dateien') && files.intro.startsWith('Dateien für Sicherung')
    && files.month, JSON.stringify(files));
  await go('#/fachleute/planung', '#experts-planning');
  check('the part Planung: the guide help leads to the planning values', (await page.getAttribute('#help-link', 'href')).endsWith('/planen/eigene-planungswerte'),
    await page.getAttribute('#help-link', 'href'));
  const planning = await partPage();
  check('the part Planung: its title, intro and no month', planning.title.startsWith('Für Fachleute: Planung') && planning.intro.startsWith('Startwert, Zeitlimit und Schrittzahl')
    && !planning.month, JSON.stringify(planning));
  // the menu entry and the bare address lead to the same part
  await go('#/stammdaten', '#main h1');
  await page.locator('#nav a[data-group="settings"]').click();
  await page.locator('.page-tabs a', { hasText: 'Für Fachleute' }).click();
  await page.locator('#experts-planning').waitFor({ timeout: 10000 }).catch(() => {});
  check('the tab Für Fachleute leads to the first part, like the bare address', page.url().endsWith('#/fachleute/planung'), page.url());
  await go('#/sichern/korrekturen', '#corrections-file');
  await page.waitForFunction(() => document.activeElement?.id === 'corrections-file');
  check('the old address of the corrections file leads to it on Dateien, once: the address is the page again', page.url().endsWith('#/fachleute/dateien'), page.url());
  // a page opened while the one of the corrections file still loads keeps its own address
  const slowDataset = async (route) => { await new Promise((r) => setTimeout(r, 1500)); await route.continue(); };
  await page.route('**/api/dataset', slowDataset);
  const late = page.waitForResponse((r) => r.url().endsWith('/api/dataset'));
  await page.evaluate(() => { location.hash = '#/fachleute/dateien/korrekturen'; });
  await page.evaluate(() => { location.hash = '#/regeln'; });
  await late;
  await page.unroute('**/api/dataset', slowDataset);
  await page.waitForFunction(() => document.querySelector('#main h1')?.textContent === 'Regeln');
  await page.evaluate(() => new Promise((r) => requestAnimationFrame(() => setTimeout(r, 0))));
  check('a page opened while the corrections file loads keeps its address', page.url().endsWith('#/regeln'), page.url());
  await go('#/fachleute/dateien', '#h-anonymize');
  check('Dateien: a dataset file back is taken over under Daten übernehmen', await page.locator('#main a[href="#/uebernehmen/datei"]').count() === 1
    && await page.locator('#dataset-file').count() === 0);
  let demoAsked = '';
  page.once('dialog', (d) => { demoAsked = d.message(); });
  await main.getByRole('button', { name: 'Demodaten laden (Jänner 2027)', exact: true }).click();
  await main.getByText('Übernahme aus').waitFor();
  check('Dateien: the demo data, after the question that names what they replace', demoAsked.includes('ersetzen alle Stammdaten')
    && demoAsked.includes('Pläne') && demoAsked.includes('erfundene') && !demoAsked.includes('synthetische'), demoAsked);
  // over real data (another source) there is no demo button, and the server refuses the demo import: it would drop the
  // plans and inputs of the open months
  check('real data imported', (await api(page, 'POST', '/api/import/dataset?replace=true', { ...fixture, source: 'Beispielquelle' })).status === 200);
  await go('#/fachleute/dateien', '#h-anonymize');
  check('Dateien over real data: no demo button', await main.getByRole('button', { name: 'Demodaten laden (Jänner 2027)', exact: true }).count() === 0
    && await page.locator('#main a[href="#/uebernehmen/datei"]').count() === 1);
  const demoRefused = await api(page, 'POST', '/api/import/demo?replace=true');
  check('the demo import over real data is refused', demoRefused.status === 409 && demoRefused.body?.code === 'import.demoRealData', JSON.stringify(demoRefused));
  check('the real data stay', (await api(page, 'GET', '/api/dataset')).body.source === 'Beispielquelle');
  check('back to the demo data', (await api(page, 'POST', '/api/import/dataset?replace=true', fixture)).status === 200
    && (await api(page, 'POST', '/api/import/demo?replace=true')).status === 200);
  // Einstellungen always opens on its first tab, not on the one used last, also after a new start and from another tab
  await go('#/erweiterungen');
  check('Einstellungen leads to its first tab while another one is open', (await page.getAttribute('#nav a[data-group="settings"]', 'href')) === '#/regeln');
  await go('#/plan');
  check('Einstellungen opens on its first tab, not on the one used last', (await page.getAttribute('#nav a[data-group="settings"]', 'href')) === '#/regeln');
  await page.click('#nav a[data-group="settings"]');
  await page.waitForFunction(() => location.hash === '#/regeln');
  check('… and goes there', true);

  // ---- Daten übernehmen: a dataset file in the steps Datei laden, Ergebnis and Übernehmen ----
  await go('#/uebernehmen', '#dataset-file');
  const bar = () => page.$$eval('#take-over-steps li', (ls) => ls.map((l) => l.textContent));
  check('without plugins the source is the file, no choice to make: three steps', await page.locator('#take-over-sources').count() === 0
    && (await bar()).join('|') === '1 Datei laden|2 Ergebnis|3 Übernehmen', (await bar()).join('|'));
  check('the demo data are no source', await main.getByRole('button', { name: /Demodaten/ }).count() === 0);
  check('Weiter is off until a file is loaded, with a sentence what is missing', await page.isDisabled('#take-over-next')
    && (await page.locator('#take-over-missing').innerText()) === 'Zuerst eine Datensatz-Datei wählen.');
  check('the month picker is hidden on the page', await page.isHidden('.month-picker'));
  check('opened without a step, the address names the step shown', page.url().endsWith('#/uebernehmen/datei/laden'), page.url());
  await page.click('#nav a[data-group="data"]');
  await page.waitForFunction(() => location.hash === '#/uebernehmen/datei/laden' && document.querySelector('#dataset-file'));
  check('the menu entry on the page itself opens it again at the step shown', true);
  await go('#/uebernehmen/datei/uebernehmen', '#dataset-file');
  check('a later step by address opens the first open one, with a sentence', page.url().endsWith('#/uebernehmen/datei/laden')
    && (await page.locator('#take-over-first').innerText()).includes('Datei laden'), page.url());
  const other = structuredClone(fixture);
  other.people = other.people.slice(0, 40);
  const otherFile = { name: 'datensatz.json', mimeType: 'application/json', buffer: Buffer.from(JSON.stringify(other)) };
  await page.setInputFiles('#dataset-file', { name: 'plan.json', mimeType: 'application/json', buffer: Buffer.from(JSON.stringify({ ...fixture, format: 'dispofold/plan' })) });
  await page.locator('#dataset-read .alert-error').waitFor();
  check('a file of another format is refused when loaded, Weiter stays off', (await page.locator('#dataset-read .alert-error').innerText()).includes('kein Datensatz von Dispofold')
    && await page.isDisabled('#take-over-next'));
  await page.setInputFiles('#dataset-file', otherFile);
  await page.waitForSelector('#dataset-read-result');
  check('loading shows what came and changes nothing; Weiter is on', (await page.locator('#dataset-read-result').innerText()).includes('40 Personen')
    && (await api(page, 'GET', '/api/dataset')).body.people.length === fixture.people.length && await page.isEnabled('#take-over-next'));
  check('Weiter names its reason for screen readers, read when it changes', await page.getAttribute('#take-over-next', 'aria-describedby') === 'take-over-missing'
    && await page.getAttribute('#take-over-missing', 'aria-live') === 'polite');
  // a file loaded, then one that is refused: Weiter off again, the first file dropped
  await page.setInputFiles('#dataset-file', { name: 'plan.json', mimeType: 'application/json', buffer: Buffer.from(JSON.stringify({ ...fixture, format: 'dispofold/plan' })) });
  await page.locator('#dataset-read .alert-error').waitFor();
  check('a refused file after a loaded one: Weiter off, the loaded file dropped', await page.isDisabled('#take-over-next')
    && await page.locator('#dataset-read-result').count() === 0);
  await page.evaluate(() => { location.hash = '#/uebernehmen/datei/ergebnis'; });
  await page.waitForFunction(() => location.hash === '#/uebernehmen/datei/laden' && document.querySelector('#dataset-file'));
  check('the dropped file opens no later step', page.url().endsWith('#/uebernehmen/datei/laden'), page.url());
  await page.setInputFiles('#dataset-file', otherFile);
  await page.waitForSelector('#dataset-read-result');
  await page.click('#take-over-next');
  await page.waitForSelector('#dataset-result');
  check('Weiter: the step Ergebnis under its address', page.url().endsWith('#/uebernehmen/datei/ergebnis')
    && (await page.locator('#dataset-result').innerText()).includes('40 Personen'), page.url());
  check('a done step has a check mark and stays a link', (await page.locator('#take-over-steps li[data-step="laden"] a').innerText()) === '1 Datei laden ✓');
  await page.click('#take-over-next');
  await page.waitForSelector('#take-over-run');
  await page.waitForFunction(() => document.activeElement?.tagName === 'H2');
  check('after Weiter the heading of the new step has the focus', await page.evaluate(() => document.activeElement.textContent) === 'Übernehmen');
  check('Übernehmen names the file and says what it changes', (await page.locator('#take-over-what').innerText()).startsWith('Datei datensatz.json: 40 Personen, ')
    && (await page.locator('#take-over-what').innerText()).includes('Jänner 2027; ersetzt die Daten aus'), await page.locator('#take-over-what').innerText());
  await page.goBack();
  await page.waitForSelector('#dataset-result');
  check('the browser\'s Zurück leads to the step before', page.url().endsWith('#/uebernehmen/datei/ergebnis'), page.url());
  await page.click('#take-over-nav a');
  await page.waitForSelector('#dataset-read-result');
  check('Zurück of the page leads to the step before, the file is still loaded', page.url().endsWith('#/uebernehmen/datei/laden'), page.url());
  // another month chosen in the picker, then the page without a reload (a reload would choose January again)
  const inApril = async (hash, ready) => {
    await go('#/plan', '#month');
    await page.selectOption('#month', '2027-04');
    await page.waitForFunction(() => sessionStorage.getItem('month') === '2027-04');
    await page.evaluate((x) => { location.hash = x; }, hash);
    await page.waitForSelector(ready);
  };
  await inApril('#/uebernehmen', '#dataset-file');
  await page.setInputFiles('#dataset-file', otherFile);
  await page.waitForSelector('#dataset-read-result');
  await page.click('#take-over-next');
  await page.waitForSelector('#dataset-result');
  await page.click('#take-over-next');
  await page.waitForSelector('#take-over-run');
  let asked = 0;
  page.on('dialog', () => { asked++; });
  await page.click('#take-over-run');
  await page.waitForSelector('#import-check-areas');
  check('Übernehmen imports at once, without a second question, offers "Bereiche prüfen"', (await api(page, 'GET', '/api/dataset')).body.people.length === 40 && asked === 0, `${asked} questions`);
  check('the first month of the data is chosen, the result stays', (await page.evaluate(() => sessionStorage.getItem('month'))) === month
    && (await page.locator('#import-month').innerText()).includes('Jänner 2027'));
  check('Zum Dienstplan after it', await page.locator('#import-month a[href="#/plan"]').count() === 1);
  check('the button does not import twice', await page.isDisabled('#take-over-run'));
  await page.click('#take-over-steps li[data-step="ergebnis"] a');
  await page.waitForSelector('#dataset-file');
  check('after the import the file is gone: the flow starts again at Datei laden', page.url().endsWith('#/uebernehmen/datei/laden'), page.url());
  // on Für Fachleute, Dateien (a page of a month) the demo data do not switch to their month under the result: the switch is offered
  await inApril('#/fachleute/dateien', '#h-anonymize');
  await main.getByRole('button', { name: 'Demodaten laden (Jänner 2027)', exact: true }).click();
  await page.waitForSelector('#import-check-areas');
  const offer = main.getByRole('button', { name: 'Zu Jänner 2027 wechseln' });
  check('Dateien: the result stays, the switch to the month is offered', await offer.count() === 1 && (await page.evaluate(() => sessionStorage.getItem('month'))) === '2027-04',
    await page.evaluate(() => sessionStorage.getItem('month')));
  await offer.click();
  await page.waitForFunction((m) => sessionStorage.getItem('month') === m, month);
  await api(page, 'POST', '/api/import/demo?replace=true');

  // ---- Monate: open and closed months, closed and opened again here ----
  await go('#/monate', '#months-table');
  check('Monate lists the month, open', (await page.locator(`#months-table tr[data-month="${month}"]`).innerText()).includes('offen'));
  await page.click(`[data-close="${month}"]`);
  await page.waitForSelector('dialog[open]');
  if (await page.locator('#close-anyway').count()) await page.check('#close-anyway');
  await page.locator('dialog[open] button.btn-primary').click();
  await page.waitForSelector(`[data-reopen="${month}"]`);
  check('closed on Monate', (await page.locator(`#months-table tr[data-month="${month}"]`).innerText()).includes('abgeschlossen'));
  await page.click(`[data-reopen="${month}"]`);
  await page.waitForSelector(`[data-close="${month}"]`);
  check('opened again on Monate', (await page.locator(`#months-table tr[data-month="${month}"]`).innerText()).includes('offen'));

  // ---- Für Fachleute, Dateien: sections, each with a short intro ----
  await open(page);
  const headings = await main.locator('h2').allInnerTexts();
  check('sections Import, Export, Korrekturdatei, Pseudonymisieren', ['Import', 'Export', 'Korrekturdatei', 'Pseudonymisieren'].every((x) => headings.includes(x)), headings.join(' | '));
  for (const id of ['h-import', 'h-export', 'h-corrections', 'h-anonymize']) {
    check(`intro in ${id}`, await page.locator(`section[aria-labelledby=${id}] > p.muted`).count() >= 1);
  }
  // the exports are no full backup: what is missing, and the way to the full one (Für Fachleute, Sicherung)
  const notFull = await page.locator('section[aria-labelledby=h-export] #backup-not-full').innerText();
  check('export says it is no full backup and what is missing', /Keine vollständige Sicherung.*keine Pläne.*keine Regeln/.test(notFull)
    && notFull.includes('Vollsicherung') && await page.locator('#backup-not-full a[href="#/fachleute/sicherung"]').count() === 1, notFull);

  // a dataset file back is taken over under Daten übernehmen: a file to its step Übernehmen
  const toTake = async (data) => {
    await go('#/uebernehmen/datei/laden', '#dataset-file');
    await page.setInputFiles('#dataset-file', { name: 'datensatz.json', mimeType: 'application/json', buffer: Buffer.from(JSON.stringify(data)) });
    await page.waitForSelector('#dataset-read-result');
    await page.click('#take-over-next');
    await page.waitForSelector('#dataset-result');
    await page.click('#take-over-next');
    await page.waitForSelector('#take-over-run');
  };
  await toTake(fixture);
  check('keep option off without changes', !(await page.locator('#take-over-keep').isChecked()));
  // a file of another format version: refused when loaded already, with its version and what to do
  await go('#/uebernehmen/datei/laden', '#dataset-file');
  await page.setInputFiles('#dataset-file', { name: 'alt.json', mimeType: 'application/json', buffer: Buffer.from(JSON.stringify({ ...fixture, version: 1 })) });
  await page.locator('#dataset-read .alert-error').waitFor();
  const versionText = await page.locator('#dataset-read .alert-error').innerText();
  check('another format version is refused when loaded', /anderen Version von Dispofold \(Datensatzformat 1\).*zuerst Dispofold aktualisieren/.test(versionText)
    && await page.isDisabled('#take-over-next'), versionText);
  await open(page);

  // loading a corrections file: refused with its reason, else a summary to confirm, the file sent as it is
  const pick = (text) => page.setInputFiles('#corrections-file', { name: 'korrekturen.json', mimeType: 'application/json', buffer: Buffer.from(text) });
  await pick('{"format": "other", "version": 2, "people": {}}');
  await main.getByRole('button', { name: 'Korrekturdatei laden', exact: true }).click();
  await main.getByText('keine Korrekturdatei (erwartet wird').waitFor();
  check('a file of another format is refused with the reason', true);
  const loadText = `{"format": "dispofold/corrections", "version": 2, "people": {"${fixture.people[0].id}": {"weeklyHours": 30.0, "note": "Jänner"}, "E999999": {"exclude": true}}}`;
  await pick(loadText);
  await main.getByRole('button', { name: 'Korrekturdatei laden', exact: true }).click();
  await page.locator('#corrections-confirm').waitFor();
  const confirmText = await page.locator('#corrections-confirm').innerText();
  check('summary before loading', confirmText.includes('2 Personen in der Datei') && confirmText.includes('Davon in den aktuellen Daten: 1')
    && confirmText.includes('Wochenstunden: 1') && confirmText.includes('nicht in den aktuellen Daten'), confirmText.replace(/\s+/g, ' '));
  check('nothing loaded before confirming', (await api(page, 'GET', '/api/data/corrections/state')).body.loaded === null);
  const sent = page.waitForRequest((r) => r.url().endsWith('/api/data/corrections/loaded') && r.method() === 'PUT');
  await page.locator('#corrections-confirm').getByRole('button', { name: 'Laden', exact: true }).click();
  check('the file is sent byte for byte', (await sent).postDataBuffer()?.toString('utf8') === loadText);
  await page.locator('#corrections-loaded').waitFor();
  check('the loaded file waits for the import', (await page.locator('#corrections-loaded').innerText()).includes('wartet auf die nächste Übernahme'));
  await pick(loadText);
  await main.getByRole('button', { name: 'Korrekturdatei laden', exact: true }).click();
  await page.locator('#corrections-confirm').waitFor();
  check('loading again asks to replace', await page.locator('#corrections-confirm').getByRole('button', { name: 'Laden und die geladene Datei ersetzen' }).count() === 1);
  await page.locator('#corrections-confirm').getByRole('button', { name: 'Abbrechen' }).click();
  await main.getByRole('button', { name: 'Geladene Datei entfernen' }).click();
  await page.locator('#corrections-loaded').waitFor({ state: 'detached' });
  check('removed', (await api(page, 'GET', '/api/data/corrections/state')).body.loaded === null);

  // no changes: no file
  await main.getByRole('button', { name: 'Änderungen als Korrekturdatei exportieren' }).click();
  await page.getByText('keine Änderung für die Korrekturdatei').waitFor();
  check('no corrections file without changes', true);

  // a change "in Dispofold": the corrections file has it
  const p1 = fixture.people[0];
  await api(page, 'PUT', `/api/dataset/people/${p1.id}`, { ...p1, weeklyHours: 30 });
  await open(page);
  const corrections = await download(page, () => main.getByRole('button', { name: 'Änderungen als Korrekturdatei exportieren' }).click());
  const file = JSON.parse(corrections.text);
  check('corrections file name', corrections.name === 'korrekturen.json', corrections.name);
  check('corrections file content', file.format === 'dispofold/corrections' && file.version === 2 && file.people[p1.id]?.weeklyHours === 30,
    JSON.stringify(file.people));
  check('corrections file without names', !corrections.text.includes(p1.lastName) && !corrections.text.includes(p1.firstName));
  check('import without the applied corrections: the note says only the changes since', await main.getByText('nennt die schon angewendeten Korrekturen nicht').count() === 1);

  // import keeping the change: preview with the conflict, then import
  const upload = structuredClone(fixture);
  upload.people[0].weeklyHours = 35;
  upload.people[1].weeklyHours = 20;
  await toTake(upload);
  check('keep option on after a change', await page.locator('#take-over-keep').isChecked());
  const preview = page.locator('#take-over-preview .alert');
  await preview.waitFor();
  const previewText = await preview.innerText();
  check('preview names the conflict by short name and field', previewText.includes(`${p1.shortName} (${p1.id}): Wochenstunden`), previewText.split('\n').find((l) => l.includes(p1.id)));
  check('preview counts the kept change', previewText.includes('Übernommen aus Dispofold: 1 Änderung'));
  const unchanged = await api(page, 'GET', '/api/dataset');
  check('preview writes nothing', unchanged.body.people[1].weeklyHours === fixture.people[1].weeklyHours && unchanged.body.people[0].weeklyHours === 30);
  await page.click('#take-over-run');
  await main.getByText('1 Änderung aus Dispofold übernommen').waitFor();
  const after = (await api(page, 'GET', '/api/dataset')).body;
  check('Dispofold value wins, the rest from the import', after.people[0].weeklyHours === 30 && after.people[1].weeklyHours === 20 && after.changedSinceImport === true,
    `${after.people[0].weeklyHours} ${after.people[1].weeklyHours} ${after.changedSinceImport}`);

  // without the option: the warning about changed master data offers to keep them
  await toTake(upload);
  await page.locator('#take-over-keep').uncheck();
  await page.click('#take-over-run');
  await main.getByText('Stammdaten wurden geändert.').waitFor();
  await main.getByRole('button', { name: 'Änderungen behalten' }).click();
  const offered = page.locator('#import-preview');
  await offered.waitFor();
  check('warning leads to the preview', (await offered.innerText()).includes('Übernommen aus Dispofold'));
  await offered.getByRole('button', { name: 'Abbrechen' }).click();
  await open(page);

  // pseudonymised export: dataset and plan to share, the key separately
  await main.getByRole('button', { name: 'Pseudonymisierte Kopie erstellen' }).click();
  await main.getByText('pseudonymisiert. Datensatz und Plan').waitFor();
  const shared = await download(page, () => main.getByRole('button', { name: 'Datensatz speichern' }).click());
  const plan = await download(page, () => main.getByRole('button', { name: 'Plan speichern' }).click());
  const key = await download(page, () => main.getByRole('button', { name: 'Schlüssel speichern' }).click());
  check('anonymised file names', shared.name === 'dispofold-datensatz-anonym.json' && plan.name === `dienstplan-${month}-anonym.json` && key.name === 'schluessel.csv',
    `${shared.name} ${plan.name} ${key.name}`);
  const anon = JSON.parse(shared.text);
  check('people pseudonymised', anon.people[0].id === 'P001' && anon.people.every((p) => p.lastName === p.id), anon.people[0].id);
  check('no names or ids in the shared files', !fixture.people.some((p) => shared.text.includes(`"${p.lastName}"`) || shared.text.includes(`"${p.id}"`) || plan.text.includes(`"${p.id}"`)));
  check('key separate, with the names', key.text.replace(/^﻿/, '').startsWith('pseudonym;id;externe_id;nachname;vorname;kuerzel') && key.text.includes(p1.lastName)
    && !shared.text.includes('pseudonym;id'));

  // an import that lists its applied corrections: they stay in the file, counted apart from the new changes
  const listed = structuredClone(fixture);
  listed.people[1].weeklyHours = 25;
  listed.appliedCorrections = { format: 'dispofold/corrections', version: 2, people: { [fixture.people[1].id]: { weeklyHours: 25 } }, demand: {} };
  check('import with the applied corrections', (await api(page, 'POST', '/api/import/dataset?replace=true', listed)).status === 200);
  await api(page, 'PUT', `/api/dataset/people/${p1.id}`, { ...p1, weeklyHours: 31 });
  await open(page);
  const complete = await download(page, () => main.getByRole('button', { name: 'Änderungen als Korrekturdatei exportieren' }).click());
  const all = JSON.parse(complete.text);
  check('earlier and new corrections in the file', all.people[fixture.people[1].id]?.weeklyHours === 25 && all.people[p1.id]?.weeklyHours === 31, JSON.stringify(all.people));
  check('counted apart', await main.getByText('Aus früheren Korrekturen: 1, seit der letzten Übernahme geändert: 1.').count() === 1);
  check('no note with the applied corrections', await main.getByText('nennt die schon angewendeten Korrekturen nicht').count() === 0);

  // a person excluded and taken back again since the import: nothing left, but a file without entries that replaces
  // one saved in between
  const none = structuredClone(fixture);
  none.appliedCorrections = { format: 'dispofold/corrections', version: 2, people: {}, demand: {} };
  check('import with no applied corrections', (await api(page, 'POST', '/api/import/dataset?replace=true', none)).status === 200);
  const p2 = fixture.people[2];
  await api(page, 'PUT', `/api/dataset/people/${p2.id}/excluded`, true);
  await open(page);
  const excluding = JSON.parse((await download(page, () => main.getByRole('button', { name: 'Änderungen als Korrekturdatei exportieren' }).click())).text);
  check('exclusion in the file', JSON.stringify(excluding.people) === JSON.stringify({ [p2.id]: { exclude: true } }), JSON.stringify(excluding.people));
  await api(page, 'PUT', `/api/dataset/people/${p2.id}/excluded`, false);
  await open(page);
  const empty = JSON.parse((await download(page, () => main.getByRole('button', { name: 'Änderungen als Korrekturdatei exportieren' }).click())).text);
  check('taken back: a file without entries replaces it', Object.keys(empty.people).length === 0
    && await main.getByText('Korrekturdatei ohne Einträge gespeichert').count() === 1, JSON.stringify(empty.people));

  // Viewers: refused by the server; hidden pages show the Dienstplan.
  const viewer = await login('ansicht');
  const viewerMenu = await viewer.$$eval('#nav a', (as) => as.map((a) => a.textContent));
  check('the menu of viewers', viewerMenu.join('|') === 'Planen|Personen', viewerMenu.join('|'));
  for (const hash of ['#/uebernehmen', '#/ausgeben', '#/monate', '#/sichern', '#/fachleute', '#/import']) {
    await viewer.goto(`${base}/?v=${Math.random()}${hash}`);
    await viewer.waitForSelector('#main h1');
    check(`viewers: ${hash} leads to the first page`, viewer.url().endsWith('#/plan'), viewer.url());
  }
  const refused = await Promise.all([api(viewer, 'GET', '/api/data/corrections'), api(viewer, 'GET', `/api/data/anonymized?month=${month}`),
    api(viewer, 'POST', '/api/import/preview', upload), api(viewer, 'POST', '/api/import/dataset?keep=true', upload)]);
  check('viewer refused', refused.every((r) => r.status === 403), refused.map((r) => r.status).join(' '));
} finally {
  await browser.close();
  server.kill();
}
if (failed) process.exit(1);
console.log('Daten checked');
