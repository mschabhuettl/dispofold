// Browser check of the plugin's pages on the dev server with dev/mock.mjs (run by frontend/scripts/check-plugin-pages.mjs):
// the source in the guided flow Daten übernehmen (old addresses lead there, the card under Erweiterungen only links to
// it, the result as files under Für Fachleute): set up, the short form; from the start, the steps Ordner (a folder chosen is
// saved and checked), Zuordnung (proposals taken, mapping.json loaded or refused, codes without a rule as a note),
// Monat einlesen (the stored options saved at once, a bad one refused, on to Ergebnis by itself) and Ergebnis (counts,
// what to look at, the folds, the blockers with "Trotzdem weiter" and their way to the step that fixes them), a
// bookmark to a later step, an option changed after Einlesen; Übernehmen (keeping changes, the first month chosen, a
// closed month with the way to Monate), the report and the comparison as folds of the result, the mapping editor (an
// invalid rule, a rule that matches nothing, moving and removing rows with the keyboard, saving, JSON in and out for
// experts, unknown keys, leaving with unsaved changes), the assistant (one click gives the mapping of "Alle annehmen"
// in every section), readers without the menu Daten übernehmen, and the light and dark theme.
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { MAPPING } from './mock.mjs';

const MONTH = '2027-01';
const P = '#/plugin/sp5';
const T = '#/uebernehmen/sp5';
let loads = 0;

export default async function run({ base, browser, check, shots }) {
  // time: a fixed date of the page's clock (for what depends on today)
  const session = async (user, time = null) => {
    const context = await browser.newContext({ locale: 'de-DE', acceptDownloads: true, viewport: { width: 1400, height: 1000 } });
    await context.addInitScript((m) => sessionStorage.setItem('month', m), MONTH);
    const page = await context.newPage();
    if (time) await page.clock.setFixedTime(new Date(time));
    page.on('pageerror', (e) => check('no page error', false, e.message));
    page.on('dialog', (d) => d.accept());
    await page.goto(`${base}/login.html`);
    await page.fill('#j_username', user);
    await page.fill('#j_password', 'x');
    await Promise.all([page.waitForURL((u) => !u.pathname.endsWith('login.html')), page.click('button[type=submit]')]);
    return page;
  };
  const api = (page, method, path, body, headers = {}) => page.evaluate(async ([m, p, b, x]) => {
    // a save of the settings carries the revision of the stored ones (the checks put copies back on purpose)
    if (m === 'PUT' && p.endsWith('/einstellungen') && b && typeof b === 'object') {
      const now = await (await fetch(p)).json().catch(() => null);
      if (now?.revision) b = { ...b, revision: now.revision };
    }
    const r = await fetch(p, { method: m, headers: { 'Content-Type': 'application/json', ...x }, body: b === undefined ? undefined : JSON.stringify(b) });
    return { status: r.status, body: await r.json().catch(() => null) };
  }, [method, path, body, headers]);
  const open = async (page, hash, ready) => {
    // a fresh load each time (a new query): a change of the hash alone would not draw the page anew
    await page.goto(`${base}/?load=${++loads}${hash}`);
    await page.waitForSelector(ready).catch(async (e) => {
      throw new Error(`${hash}: ${ready} not shown; the page: ${await page.locator('#main').innerText().catch(() => '?')} ${page.url()}\n${e.message}`);
    });
    await page.waitForTimeout(200);
    const stray = /\b(null|undefined|NaN)\b|\[object /.exec(await page.locator('#main').innerText());
    check(`${hash}: no stray value on the page`, !stray, stray?.[0]);
  };
  const text = (page, sel) => page.locator(sel).first().innerText().catch(() => null);
  const download = async (page, click) => {
    const [d] = await Promise.all([page.waitForEvent('download', { timeout: 10000 }), click()]);
    return { name: d.suggestedFilename(), text: readFileSync(await d.path(), 'utf8') };
  };
  const shot = async (page, name) => { if (shots) await page.screenshot({ path: join(shots, `${name}.png`), fullPage: true }); };
  const shotOf = async (page, selector, name) => { if (shots) await page.locator(selector).screenshot({ path: join(shots, `${name}.png`) }); };

  const page = await session('planung');
  await api(page, 'PUT', '/api/extensions/sp5', { enabled: true });
  // set up (folder and mapping stored): the short form, Monat einlesen and Ergebnis below each other, then Übernehmen
  await open(page, T, '#sp5-run');
  const menu = await page.$$eval('#nav a', (as) => as.map((a) => a.textContent));
  check('no own menu group: the source is under Daten übernehmen', menu.includes('Daten übernehmen') && !menu.includes('Schichtplaner 5'), menu.join(', '));
  const tabs = await page.$$eval('.page-tabs a', (as) => as.map((a) => a.textContent));
  check('Daten übernehmen: one page, no tabs (the editor of the mapping is under Für Fachleute)', tabs.length === 0, tabs.join('|'));
  check('intro with help link', (await page.locator('.page-intro a').count()) === 1);
  check('set up: the short form, the setup in one line with "ändern" to the step Ordner', (await text(page, '#take-over-setup'))?.includes('Ordner ✓ Zuordnung ✓')
    && (await page.getAttribute('#take-over-setup a', 'href')) === `${T}/ordner` && await page.locator('#take-over-steps').count() === 0, await text(page, '#take-over-setup'));
  // the pages of earlier versions lead here
  for (const path of ['uebersicht', 'bericht', 'lauf-vergleich']) {
    await open(page, `${P}/${path}`, '#sp5-run');
    check(`the old page ${path} leads to Daten übernehmen`, page.url().endsWith(T), page.url());
  }
  await open(page, '#/import', '#sp5-run');
  check('the old Daten page leads to Daten übernehmen, the source chosen last', page.url().endsWith('#/uebernehmen'), page.url());
  await open(page, `${P}/zuordnung`, '#sp5-mapping-load');
  check('the old page Zuordnung leads to the step Zuordnung', page.url().endsWith(`${T}/zuordnung`), page.url());
  // Für Fachleute: the plugin's sections Einlesen and Zuordnung, before the core's
  await open(page, '#/fachleute/zuordnung', '#sp5-map-editor');
  check('Zuordnung under Für Fachleute: the editor at its address', page.url().endsWith('#/fachleute/zuordnung'), page.url());
  check('Zuordnung and Einlesen belong to no month: no month picker', await page.locator('.month-picker').isHidden());
  await open(page, '#/fachleute/einlesen', '#sp5-options');
  check('Einlesen under Für Fachleute: the options, with the way back to Monat einlesen', page.url().endsWith('#/fachleute/einlesen')
    && (await page.getAttribute('#sp5-options-next a', 'href')) === `${T}/monat`, page.url());
  // the card under Erweiterungen: on/off and a link, no fields
  await open(page, '#/erweiterungen', '#sp5-set-up');
  check('the card under Erweiterungen: a button "Einrichten" into the flow', await page.locator('#sp5-set-up.btn').count() === 1
    && (await text(page, '#sp5-set-up')) === 'Einrichten');
  check('the card under Erweiterungen only links into the flow', (await page.getAttribute('#sp5-set-up', 'href')) === T
    && (await page.locator('.extension-settings input, .extension-settings select, .extension-settings textarea').count()) === 0);
  // Für Fachleute: the result as files, for experts
  await open(page, '#/fachleute/dateien', '#backup-experts');
  check('the result as files is under Für Fachleute → Von Erweiterungen', !(await page.$eval('#backup-experts', (d) => d.open)) && (await page.locator('#backup-experts #sp5-result').count()) === 1);
  await page.click('#backup-experts summary');
  const zip = await download(page, () => page.click('#sp5-result'));
  check('"Ergebnis speichern" downloads the ZIP', zip.name === 'dispofold-sp5-ergebnis-2027-01.zip', zip.name);

  // ---- before the first run (short form) ----
  await open(page, T, '#sp5-run');
  check('the months as names of the program', (await page.$eval('#sp5-run-month', (x) => x.selectedOptions[0]?.textContent)) === 'Jänner 2027'
    && (await page.$eval('#sp5-run-to', (x) => x.selectedOptions[0]?.textContent)) === 'nur der erste Planungsmonat');
  check('the month fields are named Erster and Letzter Planungsmonat', (await text(page, 'label[for="sp5-run-month"]')) === 'Erster Planungsmonat'
    && (await text(page, 'label[for="sp5-run-to"]'))?.startsWith('Letzter Planungsmonat'));
  check('Einlesen says it changes nothing', (await text(page, '#sp5-run-note')) === 'ändert noch nichts in Dispofold');
  await page.waitForSelector('#take-over-missing');
  check('no Übernehmen without Einlesen: the short form says what is missing', (await text(page, '#take-over-missing')) === 'Zuerst mit den gespeicherten Optionen einlesen.'
    && await page.locator('#take-over-run').count() === 0, await text(page, '#take-over-missing'));

  // ---- the steps from the start: no folder, no mapping ----
  await api(page, 'PUT', '/api/plugins/sp5/einstellungen', { root: '', path: '', mapping: null });
  const bar = () => page.$$eval('#take-over-steps li', (lis) => lis.map((li) => li.textContent).join('|'));
  await open(page, `${T}/monat`, '#take-over-steps');
  check('a bookmark to a later step: the first open step, with a sentence', page.url().endsWith(`${T}/ordner`)
    && (await text(page, '#take-over-first'))?.includes('Ordner'), page.url());
  check('not set up: the steps of the source after Quelle', (await bar()) === '1 Quelle ✓|2 Ordner|3 Zuordnung|4 Monat einlesen|5 Ergebnis|6 Übernehmen', await bar());
  check('Ordner: Weiter is off and says why', await page.isDisabled('#take-over-next')
    && (await text(page, '#take-over-missing')) === 'Zuerst einen lesbaren Ordner von Schichtplaner 5 wählen.', await text(page, '#take-over-missing'));
  await page.waitForSelector('#sp5-folder-status p');
  check('no folder chosen yet: said so, nothing saved by showing the picker', (await text(page, '#sp5-folder-status'))?.includes('noch kein Ordner')
    && (await api(page, 'GET', '/api/plugins/sp5/einstellungen')).body.root === '');
  await page.click('.folder-list button:text("2027/")');
  await page.waitForSelector('#sp5-folder-found');
  check('a folder chosen is saved at once and checked: the people found', (await text(page, '#sp5-folder-found')) === '✓ Ordner /srv/dispofold/quellen/2027: 150 Personen gefunden'
    && (await api(page, 'GET', '/api/plugins/sp5/einstellungen')).body.path === '2027', await text(page, '#sp5-folder-found'));
  // two choices, the first one's saving slow: the folder chosen last is the one saved and shown
  let held = 0;
  await page.route('**/api/plugins/sp5/einstellungen', async (route) => {
    if (route.request().method() === 'PUT' && held++ === 0) await new Promise((r) => setTimeout(r, 1500));
    await route.continue();
  });
  await page.click('.folder-list button:text("Eine Ebene höher")');
  await page.waitForTimeout(600);
  await page.click('.folder-list button:text("2027/")');
  await page.waitForTimeout(2500);
  await page.unroute('**/api/plugins/sp5/einstellungen');
  check('two folders chosen one after the other, the first saving slowly: the last one saved and shown', held === 2
    && (await api(page, 'GET', '/api/plugins/sp5/einstellungen')).body.path === '2027'
    && (await text(page, '#sp5-folder-found'))?.includes('/2027:'), `${held} ${(await api(page, 'GET', '/api/plugins/sp5/einstellungen')).body.path} ${await text(page, '#sp5-folder-status')}`);
  await page.waitForFunction(() => !document.querySelector('#take-over-next')?.disabled);
  check('a readable folder: Weiter', await page.isEnabled('#take-over-next'));
  await shot(page, 'sp5-schritt-ordner');
  await page.click('#take-over-next');
  await page.waitForSelector('#sp5-mapping-status p');
  check('Zuordnung: the next step at its address, the folder done', page.url().endsWith(`${T}/zuordnung`) && (await bar()).startsWith('1 Quelle ✓|2 Ordner ✓|3 Zuordnung|'), await bar());
  check('Zuordnung: no mapping yet, Weiter off with its reason', (await text(page, '#sp5-mapping-status'))?.includes('noch keine') && await page.isDisabled('#take-over-next')
    && (await text(page, '#take-over-missing')) === 'Zuerst eine mapping.json laden oder die Vorschläge annehmen.');
  check('the mapping in detail: a link to Einstellungen → Für Fachleute → Zuordnung', await page.locator('#take-over-source a[href="#/fachleute/zuordnung"]').count() > 0);
  // the mock proposes areas for an empty mapping only in its folder with shift name families
  const settingsNow = async () => (await api(page, 'GET', '/api/plugins/sp5/einstellungen')).body;
  await api(page, 'PUT', '/api/plugins/sp5/einstellungen', { ...await settingsNow(), path: 'familien' });
  await page.reload();
  await page.waitForSelector('#sp5-mapping-status p');
  await page.click('#sp5-mapping-accept');
  await page.waitForSelector('#sp5-mapping-saved');
  check('"Vorschläge annehmen": all of them taken and saved at once, the areas they brought listed', (await text(page, '#sp5-mapping-accepted'))?.includes('angenommen und gespeichert')
    && Boolean((await settingsNow()).mapping) && await page.locator('#sp5-mapping-areas li').count() > 0, await text(page, '#sp5-mapping-done'));
  await page.waitForFunction(() => !document.querySelector('#take-over-next')?.disabled);
  check('a saved mapping: Weiter', await page.isEnabled('#take-over-next'));
  await api(page, 'PUT', '/api/plugins/sp5/einstellungen', { ...await settingsNow(), path: '2027' });
  await page.reload();
  await page.waitForSelector('#sp5-mapping-saved');
  // mapping.json: a refused file saves nothing and lists why; a good one replaces the mapping after the question
  const proposed = JSON.stringify((await api(page, 'GET', '/api/plugins/sp5/einstellungen')).body.mapping);
  await page.setInputFiles('#sp5-mapping-file', { name: 'mapping.json', mimeType: 'application/json', buffer: Buffer.from(JSON.stringify({ ...MAPPING, areas: [] })) });
  await page.waitForSelector('#sp5-mapping-done .alert-error');
  check('a refused mapping.json: not saved, its problems listed', (await text(page, '#sp5-mapping-done'))?.includes('nicht gespeichert')
    && JSON.stringify((await api(page, 'GET', '/api/plugins/sp5/einstellungen')).body.mapping) === proposed, await text(page, '#sp5-mapping-done'));
  await page.setInputFiles('#sp5-mapping-file', { name: 'mapping.json', mimeType: 'application/json', buffer: Buffer.from(JSON.stringify(MAPPING)) });
  await page.waitForFunction((m) => document.querySelector('#sp5-mapping-open')?.textContent.includes(m), '1 Schicht, 1 Gruppe ohne Regel');
  check('a loaded mapping.json is saved at once', JSON.stringify((await api(page, 'GET', '/api/plugins/sp5/einstellungen')).body.mapping) === JSON.stringify(MAPPING));
  check('codes without a rule: a note with their number and the way to the list, Weiter stays on', (await text(page, '#sp5-mapping-open'))?.startsWith('1 Schicht, 1 Gruppe ohne Regel')
    && (await page.getAttribute('#sp5-mapping-open a', 'href')) === '#/fachleute/zuordnung' && await page.isEnabled('#take-over-next'), await text(page, '#sp5-mapping-open'));
  await shot(page, 'sp5-schritt-zuordnung');
  await page.click('#take-over-next');
  await page.waitForSelector('#sp5-run');
  check('Monat einlesen: Weiter off until read', page.url().endsWith(`${T}/monat`) && await page.isDisabled('#take-over-next')
    && (await text(page, '#take-over-missing')) === 'Zuerst mit den gespeicherten Optionen einlesen.');
  check('the options in words in a closed fold, no fields in the step', !(await page.$eval('#sp5-options-box', (d) => d.open))
    && (await page.textContent('#sp5-options-now'))?.includes('Monate Historie: 12') && await page.locator('#sp5-historyMonths').count() === 0);
  check('no options per run and no "Als Standard speichern"', (await page.locator('#sp5-run-historyMonths, #sp5-run-default').count()) === 0);
  check('the way to change them: Einstellungen → Für Fachleute → Einlesen', (await page.getAttribute('#sp5-run-options-link', 'href')) === '#/fachleute/einlesen');
  await page.click('#sp5-run-options-link');
  await page.waitForSelector('#sp5-options');
  check('the options under Einstellungen → Für Fachleute → Einlesen, as stored', (await page.inputValue('#sp5-historyMonths')) === '12');
  check('the areas of a person from history with the groups as a reserve, recommended', (await page.inputValue('#sp5-areaSource')) === 'reserve'
    && (await page.textContent('#sp5-areaSource option[value="reserve"]'))?.includes('(empfohlen)') && (await page.inputValue('#sp5-historyAreaDuties')) === '3');
  check('the minimum of the demand per post of duties for new settings, the old way per segment to choose, in plain words',
    (await page.inputValue('#sp5-demandMin')) === 'whole'
    && (await page.textContent('#sp5-demandMin option[value="whole"]')) === 'je Dienstplatz (neu)'
    && (await page.textContent('#sp5-demandMin option[value="segment"]')) === 'je Abschnitt (alt)'
    && (await page.locator('#sp5-advanced #sp5-demandMin').count()) === 0, await page.inputValue('#sp5-demandMin'));
  await page.selectOption('#sp5-demandMin', 'segment');
  await page.waitForFunction(() => document.querySelector('#sp5-options-saved')?.textContent === 'gespeichert');
  check('… the old way chosen and saved', (await api(page, 'GET', '/api/plugins/sp5/einstellungen')).body.options.demandMin === 'segment');
  await page.selectOption('#sp5-demandMin', 'whole');
  await page.waitForFunction(async () => (await (await fetch('/api/plugins/sp5/einstellungen')).json()).options.demandMin === 'whole');
  check('the options a beginner never needs are collapsed under Erweitert, shifts from history empty', !(await page.$eval('#sp5-advanced', (d) => d.open))
    && (await page.locator('#sp5-advanced #sp5-recentMonths').count()) === 1 && (await page.inputValue('#sp5-shiftsFromHistory')) === '');
  await page.click('#sp5-advanced summary');
  await shotOf(page, '#sp5-options', 'sp5-lauf-optionen');
  await page.click('#sp5-advanced summary');
  await page.fill('#sp5-historyMonths', '30');
  await page.locator('#sp5-historyMonths').dispatchEvent('change');
  await page.waitForSelector('#sp5-options-refused');
  check('a bad option is refused with its name, at its field', (await text(page, '#sp5-options-refused'))?.includes('ungültig: Monate Historie (0 bis 24)')
    && await page.getAttribute('#sp5-historyMonths', 'aria-invalid') === 'true'
    && await page.getAttribute('#sp5-historyMonths', 'aria-describedby') === 'sp5-options-refused', await text(page, '#sp5-options-refused'));
  await page.fill('#sp5-historyMonths', '6');
  await page.locator('#sp5-historyMonths').dispatchEvent('change');
  await page.waitForFunction(() => document.querySelector('#sp5-options-saved')?.textContent === 'gespeichert');
  check('… corrected and saved: the mark gone', await page.locator('#sp5-options-refused, #sp5-options [aria-invalid]').count() === 0);
  const saved = await api(page, 'GET', '/api/plugins/sp5/einstellungen');
  check('a changed option is saved at once, the rest of the settings kept', saved.body.options.historyMonths === 6 && saved.body.root === '/srv/dispofold/quellen'
    && saved.body.mapping?.areas?.length === 2);
  await page.click('#sp5-options-next a');
  await page.waitForSelector('#sp5-run');
  check('back in Monat einlesen, the changed option named', page.url().endsWith(`${T}/monat`) && (await page.textContent('#sp5-options-now'))?.includes('Monate Historie: 6'));
  check('… and the minimum of the demand named in words', (await page.textContent('#sp5-options-now'))?.includes('Mindestbesetzung aus der Historie: je Dienstplatz (neu)'));

  // ---- Einlesen, started with the keyboard: on to Ergebnis by itself ----
  await page.focus('#sp5-run');
  await page.keyboard.press('Enter');
  await page.waitForSelector('#sp5-run-summary');
  check('after Einlesen the step Ergebnis by itself', page.url().endsWith(`${T}/ergebnis`), page.url());
  check('three tiles: people, areas, shifts; the warnings only as their fold', (await page.$$eval('#sp5-run-summary [data-count]', (els) => els.map((e) => e.dataset.count))).join(',')
    === 'people,areas,shifts' && (await text(page, '[data-count="people"] .value')) === '150'
    && (await text(page, '#sp5-details-warnings .fold-title')) === 'Zu prüfen' && /^\d+$/.test(await text(page, '#sp5-details-warnings .fold-count')));
  check('the run names its months and the corrections, once', (await text(page, '#sp5-run-summary'))?.includes('Jänner 2027')
    && (await text(page, '#sp5-run-corrections')) === 'Die Korrekturdatei wurde angewendet: 5 Korrekturen.'
    && !(await text(page, '#sp5-run-summary'))?.includes('noch keine'), await text(page, '#sp5-run-summary'));
  check('the run names the options it used', (await page.textContent('#sp5-run-options'))?.includes('Monate Historie: 6'), await page.textContent('#sp5-run-options'));
  check('the options of the run in a closed fold', await page.locator('#sp5-run-options-box #sp5-run-options').count() === 1
    && !(await page.$eval('#sp5-run-options-box', (d) => d.open)));
  const lauf = await api(page, 'GET', '/api/plugins/sp5/lauf');
  check('the run used the stored options', lauf.body.request.options.historyMonths === 6, JSON.stringify(lauf.body.request));
  const firstKinds = () => page.$$eval('#sp5-report-verdict li[data-kind]', (els) => els.map((e) => e.dataset.kind).join(','));
  check('the result in plain words on top: what to look at, the blockers left to the flow', (await page.textContent('#sp5-run-summary #sp5-report-verdict'))?.startsWith('Zuerst ansehen:')
    && (await firstKinds()) === 'ignored,notices' && (await text(page, '#sp5-report-verdict li[data-kind="notices"]'))?.includes('2 Zeilen mit rotem Hinweis')
    && (await text(page, '#sp5-report-verdict li[data-kind="ignored"]'))?.includes('X1 (6 Dienste, 7 %)')
    && (await page.getAttribute('#sp5-report-verdict li[data-kind="ignored"] a', 'href'))?.endsWith('/zuordnung'), await text(page, '#sp5-report-verdict'));
  const folds = await page.$$eval('#sp5-run-summary > details', (els) => els.map((e) => e.id).join(','));
  check('the folds of the result: Zu prüfen, Auskunft zum Lauf, Mindestbesetzung, Bericht, Vergleich, the options, the codes without a rule', folds
    === 'sp5-details-warnings,sp5-details-info,sp5-details-demand,sp5-details-report,sp5-details-compare,sp5-run-options-box,sp5-details-mapping', folds);
  check('the folds of the core', await page.locator('#sp5-run-summary > details.fold-a').count() === 7);
  check('Zu prüfen with the count of what is to check only, named on top', (await text(page, '#sp5-details-warnings .fold-count')) === '3'
    && (await page.textContent('#sp5-report-verdict'))?.includes('Danach die 3 Meldungen unter „Zu prüfen“ darunter.'), await page.textContent('#sp5-report-verdict'));
  check('the information about the run: closed, without a count, without the word Warnung', (await text(page, '#sp5-details-info .fold-title')) === 'Auskunft zum Lauf'
    && await page.locator('#sp5-details-info .fold-count').count() === 0 && !(await page.$eval('#sp5-details-info', (d) => d.open))
    && !/Warnung/.test(await page.textContent('#sp5-details-info summary')));
  // ---- the minimum of the demand from the history both ways; demand changed by hand stays unless chosen ----
  check('the minimum of the demand: a closed fold', (await text(page, '#sp5-details-demand .fold-title')) === 'Mindestbesetzung aus der Historie'
    && !(await page.$eval('#sp5-details-demand', (d) => d.open)), await text(page, '#sp5-details-demand summary'));
  await page.click('#sp5-details-demand summary');
  await page.waitForSelector('#sp5-demand-minimum tbody tr');
  const minimum = await page.$$eval('#sp5-demand-minimum tbody tr', (rows) => rows.map((r) => [...r.cells].map((c) => c.textContent.trim()).join('|')));
  check('… per area in person hours per segment and per post, and where a minimum falls to 0 (to check)', minimum.length === 2
    && /^Annahme\|90\|72\|Sa\S* 19:00–21:00$/.test(minimum[0]) && minimum[1] === 'Disposition|25|25|', minimum.join(' ; '));
  check('… the columns say it', (await page.$$eval('#sp5-demand-minimum thead th', (els) => els.map((e) => e.textContent).join('|')))
    === 'Bereich|je Abschnitt (alt)|je Dienstplatz (neu)|auf 0 gefallen (zu prüfen)');
  check('… the hand-changed demand of Annahme named, kept unless chosen', (await text(page, '#sp5-demand-changed'))?.includes('Annahme')
    && !(await page.isChecked('#sp5-demand-changed input[data-area="AN"]')), await text(page, '#sp5-demand-changed'));
  await page.check('#sp5-demand-changed input[data-area="AN"]');
  await page.click('#sp5-demand-replace');
  // drawn anew: the fold closed again, focused, the heading of the step kept
  await page.waitForSelector('#sp5-details-demand:not([open])');
  check('… drawn anew below the heading of the step, back at the fold', (await text(page, '#take-over-source > h2')) === 'Ergebnis'
    && await page.evaluate(() => document.activeElement === document.querySelector('#sp5-details-demand summary')));
  await page.click('#sp5-details-demand summary');
  await page.waitForSelector('#sp5-demand-changed input[data-area="AN"]');
  check('chosen and read again: the run takes the demand of Annahme from the folder, said so', await page.isChecked('#sp5-demand-changed input[data-area="AN"]')
    && (await text(page, '#sp5-demand-chosen'))?.includes('Annahme'), await text(page, '#sp5-demand-changed'));
  check('… the core takes it over with the list', JSON.stringify((await api(page, 'GET', '/api/plugins/sp5/lauf')).body.request.demandFromSource) === '["AN"]');
  check('the codes without a rule, named by kind as in the step Zuordnung', (await text(page, '#sp5-details-mapping .fold-title')) === 'Zuordnung: 1 Schicht, 1 Gruppe ohne Regel',
    await text(page, '#sp5-details-mapping summary'));
  await page.click('#sp5-details-mapping summary');
  // the visible text, once the fold's opening (a transition) shows it
  await page.waitForFunction(() => document.querySelector('#sp5-unmatched')?.innerText.includes('T1'));
  const unmatchedList = await text(page, '#sp5-unmatched');
  check('… T1 and the group Projekt', unmatchedList?.includes('T1') && unmatchedList.includes('Gruppe Projekt'), unmatchedList);
  // the blocker of the run: listed at the tick, with the way to Zuordnung; Weiter only with "Trotzdem weiter"
  await page.waitForSelector('#take-over-blockers li');
  check('a shift with duties without a rule blocks: listed with the way to the step Zuordnung', (await text(page, '#take-over-blockers li'))?.startsWith('1 Schicht mit Diensten ohne Regel')
    && (await page.getAttribute('#take-over-blockers li a', 'href')) === `${T}/zuordnung`, await text(page, '#take-over-blockers'));
  check('with a blocker Weiter is off until "Trotzdem weiter"', await page.isDisabled('#take-over-next')
    && (await text(page, '#take-over-missing')) === 'Weiter erst ohne Blocker oder mit „Trotzdem weiter“.' && await page.isVisible('#take-over-anyway'));
  await shot(page, 'sp5-uebersicht');
  await page.check('#take-over-anyway');
  await page.waitForFunction(() => !document.querySelector('#take-over-next')?.disabled);
  await page.click('#take-over-next');
  await page.waitForSelector('#take-over-run');
  check('Übernehmen: the blocker passed over named once more, and what it changes', page.url().endsWith(`${T}/uebernehmen`)
    && (await text(page, '#take-over-skipped'))?.includes('1 Schicht mit Diensten ohne Regel') && (await text(page, '#take-over-what'))?.length > 0, await text(page, '#take-over-skipped'));
  // a corrections file loaded in the core's fold of this step (it sends corrections-changed): back to Monat einlesen
  // (whether the run still holds is the server's: its fingerprint covers the corrections, Sp5RunTest; the mock has none)
  await page.click('#corrections-fold > summary');
  await page.setInputFiles('#corrections-file', { name: 'korrekturen.json', mimeType: 'application/json',
    buffer: Buffer.from('{"format": "dispofold/corrections", "version": 2, "people": {"E999999": {"exclude": true}}}') });
  await page.locator('#corrections-fold').getByRole('button', { name: 'Korrekturdatei laden', exact: true }).click();
  await page.locator('#corrections-confirm').getByRole('button', { name: 'Laden', exact: true }).click();
  await page.waitForFunction((x) => location.hash === x, `${T}/monat`);
  await page.waitForSelector('#sp5-run');
  check('a corrections file loaded in the step Übernehmen after Einlesen: back to Monat einlesen', page.url().endsWith(`${T}/monat`), page.url());
  await page.evaluate(async () => {
    const s = await (await fetch('/api/data/corrections/state')).json();
    await fetch('/api/data/corrections/loaded', { method: 'DELETE', headers: { 'If-Match': s.loaded ?? 'none' } });
  });
  // folder or mapping changed after Einlesen (the tab Zuordnung, another session): the run is no longer current
  const readWith = (await api(page, 'GET', '/api/plugins/sp5/einstellungen')).body;
  for (const [what, change] of [['the mapping', { mapping: { ...readWith.mapping, ignoreShifts: [...(readWith.mapping.ignoreShifts ?? []), 'Z9'] } }],
    ['the folder', { path: 'familien' }]]) {
    await api(page, 'PUT', '/api/plugins/sp5/einstellungen', { ...readWith, ...change });
    await open(page, `${T}/ergebnis`, '#sp5-run');
    await page.waitForSelector('#sp5-run-stale');
    check(`${what} changed after Einlesen: back to Monat einlesen, read again first, Weiter off`, page.url().endsWith(`${T}/monat`)
      && await page.isDisabled('#take-over-next') && (await text(page, '#sp5-run-stale'))?.includes('neu einlesen'), page.url());
    await api(page, 'PUT', '/api/plugins/sp5/einstellungen', readWith);
  }
  // the folder not answering in time (a share out of reach): neither current nor stale, the way to the step Ordner
  await api(page, 'PUT', '/api/plugins/sp5/einstellungen', { ...readWith, path: 'langsam' });
  await open(page, `${T}/ergebnis`, '#sp5-run');
  await page.waitForSelector('#sp5-run-unchecked');
  check('the folder not answering after Einlesen: back to Monat einlesen, said so with the way to Ordner, Weiter off', page.url().endsWith(`${T}/monat`)
    && await page.isDisabled('#take-over-next') && await page.locator('#sp5-run-stale').count() === 0
    && (await page.getAttribute('#sp5-run-unchecked a', 'href')) === `${T}/ordner`, await text(page, '#sp5-run-unchecked'));
  await open(page, T, '#take-over-short-take');
  check('… and the short form has no Übernehmen', await page.locator('#take-over-run').count() === 0 || await page.isDisabled('#take-over-run'));
  await api(page, 'PUT', '/api/plugins/sp5/einstellungen', readWith);
  // the folder gone since it was checked: Einlesen says so, with the way to the step Ordner
  await api(page, 'PUT', '/api/plugins/sp5/einstellungen', { ...readWith, path: 'weg' });
  await open(page, `${T}/monat`, '#sp5-run');
  await page.click('#sp5-run');
  await page.waitForSelector('#sp5-run-state .alert-error');
  check('the folder gone at Einlesen: the error with the way to the step Ordner', (await page.getAttribute('#sp5-run-state .alert-error a', 'href')) === `${T}/ordner`,
    await text(page, '#sp5-run-state'));
  await api(page, 'PUT', '/api/plugins/sp5/einstellungen', readWith);
  await open(page, `${T}/monat`, '#sp5-run');
  await page.click('#sp5-run');
  await page.waitForFunction((x) => location.hash === x, `${T}/ergebnis`);
  await page.waitForSelector('#sp5-run-summary');
  check('read again: the new run fits, Weiter with "Trotzdem weiter"', await page.isVisible('#take-over-anyway'));
  // the areas chosen for the demand from the folder were for that run only: a new Einlesen starts without them
  check('read again after a choice: the new run takes no demand from the folder', !('demandFromSource' in (await api(page, 'GET', '/api/plugins/sp5/lauf')).body.request),
    JSON.stringify((await api(page, 'GET', '/api/plugins/sp5/lauf')).body.request.demandFromSource));
  await page.click('#sp5-details-demand summary');
  await page.waitForSelector('#sp5-demand-changed input[data-area="AN"]');
  check('… and Annahme is not ticked', !(await page.isChecked('#sp5-demand-changed input[data-area="AN"]'))
    && await page.locator('#sp5-demand-chosen').count() === 0, await text(page, '#sp5-demand-changed'));
  await page.click('#sp5-details-demand summary');
  // an option changed after Einlesen: Monat einlesen asks to read again; back as it was, the run fits again
  await open(page, '#/fachleute/einlesen', '#sp5-options');
  await page.fill('#sp5-historyMonths', '7');
  await page.locator('#sp5-historyMonths').dispatchEvent('change');
  await page.waitForFunction(() => document.querySelector('#sp5-options-saved')?.textContent === 'gespeichert');
  await open(page, `${T}/monat`, '#sp5-run');
  await page.waitForSelector('#sp5-run-stale');
  await page.waitForFunction(() => document.querySelector('#take-over-next')?.disabled);
  check('an option changed after Einlesen: read again first, Weiter off', await page.isDisabled('#take-over-next'));
  await open(page, `${T}/ergebnis`, '#take-over-steps');
  check('… and the steps after it lead back to Monat einlesen', page.url().endsWith(`${T}/monat`), page.url());
  await open(page, '#/fachleute/einlesen', '#sp5-options');
  await page.fill('#sp5-historyMonths', '6');
  await page.locator('#sp5-historyMonths').dispatchEvent('change');
  await page.waitForFunction(() => document.querySelector('#sp5-options-saved')?.textContent === 'gespeichert');
  await open(page, `${T}/monat`, '#sp5-run');
  await page.waitForFunction(() => !document.querySelector('#take-over-next')?.disabled);
  check('the option as it was: the run fits again, the note gone', await page.locator('#sp5-run-stale').count() === 0 && (await text(page, '#sp5-run-last'))?.startsWith('Eingelesen am'));
  await open(page, T, '#sp5-run-summary');
  check('set up again: the short form with the run, the option used next time too', (await page.textContent('#sp5-options-now'))?.includes('Monate Historie: 6')
    && await page.locator('#take-over-setup').count() === 1);
  // read again from the fold of the minimum in the short form: Monat einlesen above names the new run
  const runBefore = (await api(page, 'GET', '/api/plugins/sp5/lauf')).body.id;
  await page.click('#sp5-details-demand summary');
  await page.waitForSelector('#sp5-demand-replace');
  await page.click('#sp5-demand-replace');
  await page.waitForSelector('#sp5-details-demand:not([open])');
  const runAfter = (await api(page, 'GET', '/api/plugins/sp5/lauf')).body.id;
  check('read again from the fold in the short form: Monat einlesen above names the new run', runAfter !== runBefore
    && await page.getAttribute('[data-step="monat"] #sp5-run-last', 'data-run') === runAfter, `${runBefore} ${runAfter}`);
  // an option changed and Daten übernehmen opened at once, its save still on the way (slow here): the run is judged by
  // the saved option, not offered for Übernehmen with the old one (the server refuses it too, Sp5RunTest)
  const slowSave = async (route) => {
    if (route.request().method() === 'PUT') await new Promise((done) => { setTimeout(done, 1500); });
    await route.continue();
  };
  await page.route('**/api/plugins/sp5/einstellungen', slowSave);
  await open(page, '#/fachleute/einlesen', '#sp5-options');
  await page.fill('#sp5-historyMonths', '7');
  await page.locator('#sp5-historyMonths').dispatchEvent('change');
  await page.evaluate((x) => { location.hash = x; }, T);
  // the short form decides once the steps answered: what is missing, or Übernehmen
  await page.waitForSelector('#take-over-missing, #take-over-run');
  check('an option still being saved when Daten übernehmen opens: read again first, no Übernehmen with the old one',
    await page.locator('#take-over-run').count() === 0 && await page.locator('#sp5-run-stale').count() === 1, await text(page, '#main'));
  await page.unroute('**/api/plugins/sp5/einstellungen', slowSave);
  await api(page, 'PUT', '/api/plugins/sp5/einstellungen', { ...(await api(page, 'GET', '/api/plugins/sp5/einstellungen')).body,
    options: { ...(await api(page, 'GET', '/api/plugins/sp5/einstellungen')).body.options, historyMonths: 6 } });

  // ---- Vergleich before any import ----
  await page.click('#sp5-details-compare summary');
  await page.waitForSelector('#sp5-no-baseline');
  check('Vergleich: nothing imported yet, the upload is offered', (await text(page, '#sp5-no-baseline'))?.includes('Noch nichts übernommen'));

  // ---- Übernehmen in the short form, then the first month of the run is chosen ----
  // another month chosen in the picker, then the page without a reload (a reload would choose January again)
  await open(page, '#/plan', '#month');
  await page.selectOption('#month', '2027-03');
  await page.waitForFunction(() => sessionStorage.getItem('month') === '2027-03');
  await page.evaluate((x) => { location.hash = x; }, T);
  await page.waitForSelector('#take-over-run');
  check('keep changes is off without changes', !(await page.isChecked('#take-over-keep')));
  check('the short form with a blocker: Übernehmen off until "Trotzdem übernehmen"', await page.isDisabled('#take-over-run')
    && (await text(page, '#take-over-blockers li'))?.startsWith('1 Schicht mit Diensten ohne Regel'));
  await page.waitForSelector('.corrections-hint .alert');
  check('without any corrections the step says so, with the way to load a file', (await text(page, '.corrections-hint'))?.includes('keine Korrekturen')
    && (await page.getAttribute('.corrections-hint a', 'href')) === '#/fachleute/dateien/korrekturen');
  await page.check('#take-over-anyway-take');
  await page.click('#take-over-run');
  await page.waitForSelector('#import-check-areas');
  const done = await text(page, '#take-over-result');
  check('Übernehmen without a question, the summary with "Bereiche prüfen"', done?.includes('Übernahme aus') && (await page.getAttribute('#import-check-areas', 'href')) === '#/bereiche', done);
  check('the first month of the run is chosen, the result stays', (await page.evaluate(() => sessionStorage.getItem('month'))) === MONTH
    && (await text(page, '#import-month'))?.includes('Jänner 2027') && await page.isVisible('#import-check-areas'), await text(page, '#import-month'));
  check('after Übernehmen: a button "Zum Dienstplan"', await page.locator('#import-month a.btn[href="#/plan"]').count() === 1
    && (await text(page, '#import-month a.btn')) === 'Zum Dienstplan');
  const p1 = (await api(page, 'GET', '/api/dataset')).body.people[0];
  await api(page, 'PUT', `/api/dataset/people/${p1.id}`, { ...p1, weeklyHours: 30 });
  // the answer about the corrections waited for, so that "no note" is the drawn answer, not one not come yet
  const correctionsState = page.waitForResponse((r) => r.url().endsWith('/api/data/corrections/state'));
  await open(page, T, '#take-over-run');
  const changedState = await (await correctionsState).json();
  await page.waitForFunction(() => document.querySelector('#take-over-keep')?.checked);
  check('keep changes is on after a change in Dispofold', true);
  await page.waitForSelector('#take-over-preview .alert');
  check('the preview right below; with a change in Dispofold no note about missing corrections', changedState.none === false
    && (await text(page, '#take-over-preview'))?.length > 0 && await page.locator('.corrections-hint .alert').count() === 0, JSON.stringify(changedState));
  await page.check('#take-over-anyway-take');
  await page.click('#take-over-run');
  await page.waitForFunction(() => document.querySelector('#take-over-result')?.textContent.includes('aus Dispofold übernommen'));
  check('the import keeps the changes', true);
  // a closed month of the run: the note with the next step, on Ausgeben → Monate
  const planNow = await api(page, 'GET', `/api/plans/${MONTH}`);
  await api(page, 'POST', `/api/plans/${MONTH}/finalize`, undefined, { 'If-Match': planNow.body?.plan?.updated ?? 'none' });
  await open(page, T, '#sp5-run-summary');
  await page.waitForSelector('#sp5-import-closed');
  check('a closed month of the run: the note says the next step', (await text(page, '#sp5-import-closed'))?.includes('Abgeschlossen: Jänner 2027')
    && (await page.getAttribute('#sp5-import-closed a', 'href')) === '#/monate', await text(page, '#sp5-import-closed'));
  await page.click('#sp5-import-closed a');
  await page.waitForSelector('#months-table');
  check('Monate: the month closed, with "Monat wieder öffnen"', (await text(page, `#months-table tr[data-month="${MONTH}"]`))?.includes('abgeschlossen')
    && (await page.locator(`[data-reopen="${MONTH}"]`).count()) === 1);
  await page.click(`[data-reopen="${MONTH}"]`);
  await page.waitForSelector(`[data-close="${MONTH}"]`);
  check('opened again on Monate', (await text(page, `#months-table tr[data-month="${MONTH}"]`))?.includes('offen'));
  await open(page, T, '#sp5-run-summary');
  await page.waitForTimeout(300);
  check('an open month: no note', (await page.locator('#sp5-import-closed').count()) === 0);

  // ---- areas without minimum demand (stored options): a blocker naming them, the note of the result with the reason and the
  // ways, the option last; the report lists them with their duties ----
  const stored0 = (await api(page, 'GET', '/api/plugins/sp5/einstellungen')).body;
  const blockerList = () => text(page, '#take-over-blockers');
  // (each run differs from the one before in the options it names: the wait is for the new one)
  for (const [options, expected, named, why, rows] of [
    [{ demand: 'sp5' }, 'Für keinen Bereich gibt es einen Mindestbedarf, niemand würde eingeteilt', 'Bedarf: aus Schichtplaner 5', 'aus Schichtplaner 5', 'Annahme 160|Disposition 9'],
    [{ historyMonths: 1 }, 'Für 1 Bereich gibt es keinen Mindestbedarf, dort würde niemand eingeteilt: Disposition', 'Monate Historie: 1;',
      'Der Mindestbedarf kommt aus der Historie (1 Monat): In den gezählten Diensten war dort zu jeder Uhrzeit an mehr als der Hälfte der gleichen Tage', 'Disposition 9'],
    [{ historyMonths: 15 }, 'Für 1 Bereich gibt es keinen Mindestbedarf, dort würde niemand eingeteilt: Disposition', 'Monate Historie: 15;',
      'Der Mindestbedarf kommt aus der Historie (15 Monate):', 'Disposition 9'],
    [{}, null, 'Monate Historie: 6;']]) {
    await api(page, 'PUT', '/api/plugins/sp5/einstellungen', { ...stored0, options: { ...stored0.options, ...options } });
    await open(page, T, '#sp5-run');
    await page.click('#sp5-run');
    await page.waitForFunction((o) => document.querySelector('#sp5-run-options')?.textContent.includes(o), named);
    await page.waitForSelector('#take-over-blockers li');
    const listed = await blockerList();
    check(`the minimum demand as a blocker at Übernehmen, the areas by name, no option: ${JSON.stringify(options)}`, expected
      ? listed?.includes(expected) && !listed.includes('Option') && !(await text(page, '#sp5-report-verdict'))?.includes('Mindestbedarf')
        && (await page.getAttribute('#take-over-blockers li:has-text("Mindestbedarf") a', 'href')) === `${T}/ergebnis`
      : !listed?.includes('Mindestbedarf'), listed);
    check(`never "in Ordnung" with a blocker: ${JSON.stringify(options)}`, !(await text(page, '#sp5-report-verdict'))?.includes('in Ordnung'));
    if (expected) {
      // in the short form, the note of the result on the same page: the blocker's link focuses it
      await page.click('#take-over-blockers li:has-text("Mindestbedarf") a');
      await page.waitForFunction(() => document.activeElement?.id === 'sp5-no-demand', null, { timeout: 5000 }).catch(() => {});
      // the address stays the short form's (a reload shows the same page); a click with Ctrl is left to the browser
      check(`the blocker's link in the short form focuses the note, the address kept: ${JSON.stringify(options)}`,
        await page.evaluate(() => document.activeElement?.id) === 'sp5-no-demand' && page.url().endsWith(T), page.url());
      const leftAlone = await page.evaluate(() => {
        let prevented = null;
        window.addEventListener('click', (e) => { prevented = e.defaultPrevented; e.preventDefault(); }, { once: true });
        document.querySelector('#take-over-blockers li a[href$="/ergebnis"]')
          .dispatchEvent(new MouseEvent('click', { bubbles: true, cancelable: true, ctrlKey: true }));
        return prevented === false;
      });
      check(`the blocker's link with Ctrl: left to the browser: ${JSON.stringify(options)}`, leftAlone);
    }
    if (options.historyMonths === 1) {
      // (the mock's run with one month of history has nothing to check)
      check('nothing to check: the count 0', (await text(page, '#sp5-details-warnings .fold-count')) === '0');
      await page.click('#sp5-details-warnings summary');
      await page.waitForSelector('#sp5-nothing-to-check');
      check('nothing to check: a clear sentence', (await text(page, '#sp5-nothing-to-check'))?.startsWith('Nichts zu prüfen:')
        && await page.locator('#sp5-warnings').count() === 0, await text(page, '#sp5-details-warnings'));
    }
    const note = await text(page, '#sp5-no-demand');
    // months of the history without duties in the folder (the mock's folder has duties from October 2026): named with the way
    const empty = options.historyMonths === 15 ? await text(page, '#sp5-no-demand-empty') : null;
    check(`the months of the history without duties in the folder named only where there are any: ${JSON.stringify(options)}`, options.historyMonths === 15
      ? empty === 'Die Historie enthält 12 Monate ohne Dienste im Ordner (Oktober 2025, November 2025, Dezember 2025, Jänner 2026, Februar 2026, '
        + 'März 2026, April 2026, Mai 2026, Juni 2026, Juli 2026, August 2026, September 2026). Jeder solche Monat zählt mit Tagen, an denen niemand eingeteilt war; ein Monat, der nur über Zyklen geplant ist, zählt mit deren Diensten. '
        + 'Dann „Monate Historie“ kürzen oder einen späteren ersten Planungsmonat wählen.'
        && (await page.getAttribute('#sp5-no-demand-empty a', 'href')) === '#/fachleute/einlesen/historyMonths'
      : await page.locator('#sp5-no-demand-empty').count() === 0, empty);
    // no area with a minimum: the option first, the other ways in short; else four ways (the mapping first), the option last
    const all = expected?.startsWith('Für keinen Bereich');
    check(`the note of the result: the areas, why, the ways with their links, the option in its place: ${JSON.stringify(options)}`, expected
      ? note?.includes(expected) && note.includes(why) && (all
        ? await page.locator('#sp5-no-demand li').count() === 2
          && await page.locator('#sp5-no-demand-option a[href="#/fachleute/einlesen/demand"]').count() === 1
          && await page.locator('#sp5-no-demand li a[href="#/stammdaten"]').count() === 1
          && await page.locator('#sp5-no-demand li a[href="#/fachleute/zuordnung"]').count() === 1
        : await page.locator('#sp5-no-demand li').count() === 4
          && (await text(page, '#sp5-no-demand li:first-child'))?.startsWith('Zuerst die Zuordnung prüfen')
          && await page.locator('#sp5-no-demand li a[href="#/stammdaten"]').count() === 1
          && await page.locator('#sp5-no-demand li a[href="#/fachleute/zuordnung"]').count() === 2
          && await page.locator('#sp5-no-demand > p:last-child a[href="#/fachleute/einlesen/demand"]').count() === 1
          && /aller Bereiche, nicht nur dieser/.test(await text(page, '#sp5-no-demand > p:last-child')))
      : await page.locator('#sp5-no-demand').count() === 0, note);
    if (expected) {
      await page.click('#sp5-details-report summary');
      await page.waitForSelector('#sp5-report-no-demand tbody tr');
      const listedRows = await page.$$eval('#sp5-report-no-demand tbody tr', (trs) => trs.map((tr) => [...tr.cells].map((c) => c.textContent).join(' ')));
      check(`the report: the areas without minimum demand with their duties in the history: ${JSON.stringify(options)}`, listedRows.join('|') === rows, listedRows.join('|'));
    }
    if (shots && options.demand) await page.locator('#take-over-short-take').screenshot({ path: join(shots, 'sp5-mindestbedarf.png') });
    if (expected && options.demand) {
      await page.click('#sp5-no-demand a[href="#/fachleute/einlesen/demand"]');
      await page.waitForFunction(() => document.activeElement?.id === 'sp5-demand');
      check('the option\'s link opens Einstellungen → Für Fachleute → Einlesen with its option focused, the address then names the section alone',
        page.url().endsWith('#/fachleute/einlesen'), page.url());
      // a click on the page's heading right after: the focus stays there (main, its focusable parent), not the option
      await page.click('#main h1');
      await page.waitForTimeout(600);
      check('… and leaves the focus where the user clicked', ['BODY', 'MAIN', 'H1'].includes(await page.evaluate(() => document.activeElement?.tagName)),
        await page.evaluate(() => document.activeElement?.outerHTML.slice(0, 80)));
      // the section by any other way: nothing focused there
      await open(page, '#/fachleute/einlesen', '#sp5-options');
      await page.waitForTimeout(600);
      check('Einlesen not by the link of a blocker: nothing focused there', ['BODY', 'MAIN', 'H1'].includes(await page.evaluate(() => document.activeElement?.tagName)),
        await page.evaluate(() => document.activeElement?.outerHTML.slice(0, 80)));
      // an option under "Erweitert": the fold opened, the option focused
      await open(page, '#/fachleute/einlesen/recentMonths', '#sp5-options');
      await page.waitForFunction(() => document.activeElement?.id === 'sp5-recentMonths');
      check('an option under "Erweitert" in the address: the fold opened, the option focused', await page.evaluate(() => document.querySelector('#sp5-advanced').open)
        && page.url().endsWith('#/fachleute/einlesen'), page.url());
      // an unknown option: left out of the address, nothing focused
      await open(page, '#/fachleute/einlesen/gibtsnicht', '#sp5-options');
      await page.waitForFunction(() => location.hash === '#/fachleute/einlesen');
      check('an unknown option in the address: left out of it, nothing focused', ['BODY', 'MAIN', 'H1'].includes(await page.evaluate(() => document.activeElement?.tagName)));
    }
  }
  // ---- the month to read: the folder's duties per month with the threshold, a month below it only as its count; a
  // past, planned or premature month said with what it means ----
  {
    const dated = await session('planung', '2026-12-15T12:00:00');
    const logs = [];
    dated.on('console', (m) => logs.push(`${m.type()}: ${m.text()}`));
    await open(dated, T, '#sp5-run');
    await dated.waitForSelector('#sp5-month-folder:not([hidden])').catch(async (e) => {
      const box = await dated.locator('[data-step="monat"], #main').first().innerHTML().catch(() => '?');
      const months = await api(dated, 'GET', '/api/plugins/sp5/monate').catch((x) => x.message);
      throw new Error(`the folder's months not shown: ${box.slice(0, 3000)}\nmonate: ${JSON.stringify(months).slice(0, 500)}\nconsole: ${logs.join(' / ')}\n${e.message}`);
    });
    check('Monat einlesen lists the duties per month of the folder with the threshold, never "teilweise"', (await text(dated, '#sp5-month-folder p'))
      === 'Dienste je Monat im Ordner. Als geplant zählt ein Monat ab der Hälfte des Medians der letzten 12 Monate mit Diensten bis heute (Median 795, also ab 398 Diensten):'
      && (await dated.$$eval('#sp5-month-list li', (li) => li.map((x) => x.textContent))).join(' / ') === 'Juli 2026: keine Dienste / August 2026: keine Dienste / '
        + 'September 2026: keine Dienste / Oktober 2026: 790 Dienste, geplant / November 2026: 800 Dienste, geplant / Dezember 2026: 812 Dienste, geplant / '
        + 'Jänner 2027: 6 Dienste, weniger als die Hälfte von 795'
      && !(await text(dated, '#sp5-month-folder'))?.includes('teilweise'), await text(dated, '#sp5-month-folder'));
    const note = () => text(dated, '#sp5-month-note');
    await dated.selectOption('#sp5-run-month', '2026-12');
    await dated.waitForSelector('#sp5-month-note:not([hidden])');
    // (January 2027, the month after the last planned one in the folder, has a plan in Dispofold since the import above:
    // not named as the month to choose)
    check('a month already planned in the folder: said, with what reading it again means, no month planned in Dispofold named',
      (await note()) === 'Dezember 2026 hat im Ordner schon 812 Dienste. Einlesen plant ihn in Dispofold neu; die Historie endet mit dem Monat davor.',
      await note());
    await dated.selectOption('#sp5-run-month', '2026-03');
    check('a past month: said, not forbidden', (await note())?.startsWith('März 2026 liegt in der Vergangenheit.')
      && !(await dated.isDisabled('#sp5-run')), await note());
    await dated.selectOption('#sp5-run-month', '2027-02');
    check('a month after one not planned yet: said, no month planned in Dispofold named', (await note())?.startsWith('Der Monat davor, Jänner 2027, hat im Ordner erst 6 Dienste')
      && !(await note()).includes('Der Monat nach'), await note());
    // January 2027 has a plan in Dispofold since the import above: what a second import does to it
    await dated.selectOption('#sp5-run-month', MONTH);
    check('a month planned in Dispofold: what a second import does', (await note()) === 'Jänner 2027 ist in Dispofold schon geplant. Ein zweites '
      + 'Übernehmen ersetzt seine Eingaben (Abwesenheiten, Wünsche, Vorgaben, Vormonatsdienste); von Hand eingetragene gehen verloren, auch mit '
      + '„Änderungen aus Dispofold behalten“. Der Plan bleibt und wird neu bewertet; Zellen, deren Vorgabe wegfällt, sind nicht mehr fixiert, und '
      + 'Zellen von Personen und Schichten, die es nicht mehr gibt, fallen weg.', await note());
    check('the note is announced when it changes', (await dated.getAttribute('#sp5-month-note', 'aria-live')) === 'polite');
    await dated.context().close();
    // no run yet (answered so for this page only): the month after the last one closed in Dispofold, said as proposed
    // when the folder's next open month is the same; a month closed long ago starts the field there, and the months
    // from the month before today's to 12 months after it stay choosable
    const fresh = await session('planung', '2026-12-15T12:00:00');
    let closed = '2026-12';
    await fresh.route('**/api/plugins/sp5/lauf', (r) => r.fulfill({ status: 404, contentType: 'application/json',
      body: JSON.stringify({ code: 'plugin.sp5.noRun', message: 'Noch kein Lauf' }) }));
    await fresh.route('**/api/months', (r) => r.fulfill({ json: [{ month: closed, hasPeriod: true, status: 'CLOSED', score: null }] }));
    await open(fresh, T, '#sp5-run-month');
    await fresh.waitForSelector('#sp5-month-proposed').catch(() => {});
    check('no run yet: the month after the last closed one proposed where the folder agrees', await fresh.inputValue('#sp5-run-month') === '2027-01'
      && (await text(fresh, '#sp5-month-proposed')) === 'Vorbelegt ist Jänner 2027, der Monat nach dem letzten in Dispofold abgeschlossenen und dem '
        + 'letzten im Ordner geplanten.', await text(fresh, '#sp5-month-folder'));
    closed = '2024-06';
    await open(fresh, T, '#sp5-run-month');
    await fresh.waitForSelector('#sp5-month-folder:not([hidden])');
    const offered = await fresh.$$eval('#sp5-run-month option', (o) => o.map((x) => x.value));
    check('a month closed long ago: the field starts after it, today\'s months still choosable, nothing proposed',
      await fresh.inputValue('#sp5-run-month') === '2024-07' && offered.includes('2025-07') && offered.includes('2026-11') && offered.includes('2027-12')
        && await fresh.locator('#sp5-month-proposed').count() === 0, offered.join(' '));
    await fresh.context().close();
  }

  // ---- a month before the first planning month not planned in the folder: named in the result, with the month to choose ----
  await open(page, T, '#sp5-run');
  await page.selectOption('#sp5-run-month', '2027-03');
  await page.click('#sp5-run');
  await page.waitForSelector('#sp5-previous-month');
  const previous = await text(page, '#sp5-previous-month');
  // (January 2027 has a plan in Dispofold since the import above, closed and opened again: not the month to choose)
  const january = (await api(page, 'GET', '/api/months')).body.find((x) => x.month === MONTH);
  check('the month before not planned in the folder: said with the way to Monat einlesen, no month planned in Dispofold recommended',
    previous?.startsWith('Der Monat davor (Februar 2027) hat im Ordner nur 0 Dienste, ein Monat dort im Median 800')
      && previous.includes('mit dem fast leeren Monat.') && !previous.includes('zu wählen') && january?.status === 'SOLVED'
      && (await page.getAttribute('#sp5-previous-month a', 'href')) === `${T}/monat`, `${previous} (${JSON.stringify(january)})`);
  check('the month before not planned: the verdict never "in Ordnung"', !(await text(page, '#sp5-report-verdict'))?.includes('in Ordnung'),
    await text(page, '#sp5-report-verdict'));
  await page.selectOption('#sp5-run-month', MONTH);
  await page.click('#sp5-run');
  await page.waitForFunction(() => document.querySelector('#sp5-run-summary') && !document.querySelector('#sp5-previous-month'));
  check('the month after the last planned one: nothing said', await page.locator('#sp5-previous-month').count() === 0);

  // a new area (a minimum only in the last months): a blocker with its option; with the option, taken and only named on top
  for (const [options, expected, named, blocks] of [
    [{ historyMonths: 18, newAreaDemand: false }, '1 neuer Bereich mit Diensten erst seit 3 Monaten der Historie: Disposition (Mo, Di, Mi, Do, Fr)', 'Monate Historie: 18;', true],
    [{ historyMonths: 18, newAreaDemand: true }, 'Bedarf aus den Diensten seit 3 Monaten für 1 neuen Bereich: Disposition', 'Bedarf neuer Bereiche aus den letzten Monaten: ja', false]]) {
    await api(page, 'PUT', '/api/plugins/sp5/einstellungen', { ...stored0, options: { ...stored0.options, ...options } });
    if (options.newAreaDemand) {
      await open(page, '#/fachleute/einlesen', '#sp5-options');
      check('the option of new areas as a checkbox, stored', await page.isChecked('#sp5-newAreaDemand'));
    }
    await open(page, T, '#sp5-run');
    await page.click('#sp5-run');
    await page.waitForFunction((o) => document.querySelector('#sp5-run-options')?.textContent.includes(o), named);
    await page.waitForSelector('#take-over-blockers li');
    const listed = await blockerList();
    const verdict = await text(page, '#sp5-report-verdict');
    if (blocks) {
      check('an open new area: a blocker with its option, not on top', listed?.includes(expected) && listed.includes('Option „Bedarf neuer Bereiche aus den letzten Monaten“')
        && !verdict?.includes('neuer Bereich'), listed);
      await page.click(`#take-over-blockers li:has-text("neuer Bereich") a`);
      await page.waitForFunction(() => document.activeElement?.id === 'sp5-newAreaDemand');
      check('its link opens the option of new areas', page.url().endsWith('#/fachleute/einlesen'), page.url());
      await open(page, T, '#sp5-run-summary');
    } else {
      check('a taken new area is no blocker, named on top', verdict?.includes(expected) && !listed?.includes('neuer Bereich'), verdict);
    }
    await page.click('#sp5-details-report summary');
    await page.waitForSelector('#sp5-new-areas li[data-area="DR"]');
    check(`the new area in the report: ${JSON.stringify(options)}`, (await text(page, '#sp5-new-areas li[data-area="DR"]'))
      ?.includes(options.newAreaDemand ? 'Bedarf aus den Diensten seit 3 Monaten' : 'der Bedarf kommt aus der ganzen Historie'));
  }
  await api(page, 'PUT', '/api/plugins/sp5/einstellungen', stored0);
  // ---- Bericht, in the result ----
  await open(page, T, '#sp5-run-summary');
  await page.click('#sp5-details-report summary');
  await page.waitForSelector('#sp5-report-count');
  const types = await page.$$eval('#main section[data-type]', (s) => s.map((x) => x.dataset.type));
  check('one section per row type, unknown ones too', types.join(',') === 'bedarf,bereich,schicht,person,nicht_zugeordnet,ignoriert,verworfen,wochenstunden,korrektur,ausgeblendet,nicht_mehr,sonderfall', types.join(','));
  const korrHeads = await page.$$eval('#sp5-type-korrektur th', (ths) => ths.map((th) => [th.textContent.replace(/[▲▼]/g, '').trim(), th.querySelector('button')?.title]));
  check('a type shows only its columns, in German with the raw name as title', korrHeads.map((x) => x[0]).join('|') === 'Person|Feld|Status|Grund|Wert aus dem Export|Wert der Korrektur'
    && korrHeads[0][1] === 'person', JSON.stringify(korrHeads));
  check('the unknown type shows its filled columns', (await page.$$eval('#sp5-type-sonderfall th', (ths) => ths.map((th) => th.textContent.trim()))).join('|') === 'Schicht|Grund');
  check('invalid corrections and missing people are highlighted', (await page.locator('#sp5-type-korrektur .badge-hard').count()) === 2);
  check('a person in Dispofold links to the person page', (await page.locator('#sp5-type-bereich a[href="#/person/P0001"]').count()) === 1
    && (await page.locator('#sp5-type-bereich a[href="#/person/E1001"]').count()) === 0);
  check('day types in German', (await page.$$eval('#sp5-type-bedarf tbody tr td:nth-child(2)', (tds) => tds.map((x) => x.textContent))).join(',') === 'Mo,Sa,Feiertag');
  check('the explanation of a type', (await text(page, '#sp5-type-wochenstunden p.muted'))?.includes('HRSWEEK weicht'));
  check('the count of all rows', (await text(page, '#sp5-report-count')) === '26 Zeilen.', await text(page, '#sp5-report-count'));
  check('the other counts of the run at the top of the report', (await text(page, '#sp5-run-counts'))?.includes('Zeilen der Korrekturdatei: 5')
    && (await text(page, '#sp5-run-counts'))?.includes('Berichtszeilen: 26'), await text(page, '#sp5-run-counts'));
  check('no warnings in the report: they have their own fold', await page.locator('#sp5-details-report #sp5-warnings').count() === 0);
  await page.click('#sp5-details-warnings summary');
  await page.waitForSelector('#sp5-warnings li'); // (the fold fills when it opens)
  check('Zu prüfen: what someone has to act on or decide', (await page.$$eval('#sp5-warnings li', (lis) => lis.map((li) => li.textContent.slice(0, 21)).join('|')))
    === 'Gruppe ohne Zuordnung|Mitarbeiter E1002 hat|2 Mitarbeiter ohne Be', await text(page, '#sp5-warnings'));
  await page.click('#sp5-details-info summary');
  await page.waitForSelector('#sp5-info-areas tbody tr');
  const areaRows = () => page.$$eval('#sp5-info-areas tbody tr', (trs) => trs.map((tr) => [...tr.cells].map((c) => c.textContent).join('|')).join(' / '));
  check('the counts per area as one table', (await areaRows()) === 'Annahme (AN)|12|3|5|9|Mo 3-4/4, Sa 2-2/2|900|4|0 / Disposition (DR)|0|1||||||', await areaRows());
  check('the months of the table named', (await text(page, '#sp5-info-areas-caption'))?.includes('(12 Monate)'), await text(page, '#sp5-info-areas-caption'));
  check('the other lines below it, in today\'s words', (await page.$$eval('#sp5-info li', (lis) => lis.map((li) => li.textContent).join('|')))
    .endsWith("7 Einschränkungen 'nur von Hand' ergänzt") && (await page.locator('#sp5-info li').count()) === 5
    && (await text(page, '#sp5-info'))?.includes('(wie die Meldung '), await text(page, '#sp5-info'));
  check('no word Warnung in the information', !/Warnung/.test(await page.textContent('#sp5-details-info')));
  // sorting: the bedarf rows by duties, by mouse, then the other way with the keyboard
  const duties = () => page.$$eval('#sp5-type-bedarf tbody tr td:nth-child(3)', (tds) => tds.map((x) => x.textContent).join(','));
  await page.click('#sp5-type-bedarf th button:text("Dienste (Historie)")');
  check('sorting by a header, numbers as numbers', (await duties()) === '9,40,120', await duties());
  await page.keyboard.press('Enter');
  check('the header keeps the focus and sorts the other way with the keyboard', (await duties()) === '120,40,9'
    && (await page.evaluate(() => document.activeElement?.closest('th')?.getAttribute('aria-sort'))) === 'descending', await duties());
  const dayTypes = () => page.$$eval('#sp5-type-bedarf tbody tr td:nth-child(2)', (tds) => tds.map((x) => x.textContent).join(','));
  await page.click('#sp5-type-bedarf th button:text("Tagestyp")');
  await page.click('#sp5-type-bedarf th button:text("Tagestyp")');
  check('day types sort in week order, not by their codes', (await dayTypes()) === 'Feiertag,Sa,Mo', await dayTypes());
  // search over all columns, several words, also German values
  await page.fill('#sp5-report-search', 'ungültig');
  check('the search finds German values', (await page.locator('#main section[data-type]:not([hidden])').count()) === 1
    && (await page.locator('#sp5-type-korrektur tbody tr').count()) === 1);
  await page.fill('#sp5-report-search', 'a1 p0001');
  const shown = await page.$$eval('#main section[data-type]:not([hidden])', (s) => s.map((x) => x.dataset.type).join(','));
  check('several words must all match', shown === 'schicht' && (await page.locator('#sp5-type-schicht tbody tr').count()) === 1, shown);
  await page.fill('#sp5-info-search', 'früh');
  check('the search of the information', (await page.locator('#sp5-info li').count()) === 1 && (await text(page, '#sp5-info')) === 'Keine Treffer.');
  await page.fill('#sp5-info-search', '');
  await page.fill('#sp5-report-search', '');
  await page.selectOption('#sp5-report-type', 'korrektur');
  check('the filter by row type', (await page.locator('#main section[data-type]:not([hidden])').count()) === 1);
  await page.selectOption('#sp5-report-type', '');
  await page.selectOption('#sp5-report-person', 'P0002');
  check('the filter by person', (await page.locator('#main section[data-type]:not([hidden]) tbody tr').count()) === 5, String(await page.locator('#main section[data-type]:not([hidden]) tbody tr').count()));
  await page.selectOption('#sp5-report-person', '');
  await page.selectOption('#sp5-report-area', 'DR');
  check('the filter by area', (await text(page, '#sp5-report-count')) === '6 von 26 Zeilen.', await text(page, '#sp5-report-count'));
  await page.selectOption('#sp5-report-area', '');
  await page.selectOption('#sp5-info-area', 'DR');
  check('the area filter: the row of the area, the lines naming it', (await areaRows()) === 'Disposition (DR)|0|1||||||' && (await text(page, '#sp5-info')) === 'Keine Treffer.',
    `${await areaRows()} ${await text(page, '#sp5-info')}`);
  await page.selectOption('#sp5-info-area', 'AN');
  check('the area filter: AN', (await areaRows()).startsWith('Annahme (AN)|') && !(await areaRows()).includes('(DR)|'), await areaRows());
  await page.selectOption('#sp5-info-area', '');
  await page.selectOption('#sp5-info-kind', 'Bedarf');
  check('the lines by kind', (await page.locator('#sp5-info li').count()) === 1 && (await areaRows()).includes('(DR)|'));
  await page.selectOption('#sp5-info-kind', '');
  const csv = await download(page, () => page.click('#sp5-report-csv'));
  check('"Bericht als CSV" downloads the report', csv.name === 'dispofold-sp5-bericht-2027-01.csv' && csv.text.startsWith('pruefung;person'), csv.name);
  await shot(page, 'sp5-bericht');

  // ---- Zuordnung ----
  await open(page, '#/fachleute/zuordnung', '#sp5-codes-summary');
  check('the mapping is valid, and the codes of the folder without a rule are named there too (as in the result)',
    (await text(page, '#sp5-map-problems'))?.startsWith('Keine Fehler in der Zuordnung.') && /Ohne Regel und nicht ignoriert: \d+ (Schicht|Gruppe)/.test(await text(page, '#sp5-map-problems') ?? ''),
  await text(page, '#sp5-map-problems'));
  check('the codes without a rule', (await text(page, '#sp5-codes-summary'))?.includes('Schichten T1') && (await text(page, '#sp5-codes-summary'))?.includes('Gruppen Projekt'));
  check('what a rule matches', (await text(page, '[data-hits="shifts:0"]')) === 'A1, A2' && (await text(page, '[data-hits="ignoreShifts:0"]')) === 'X1'
    && (await text(page, '[data-hits="ignoreShifts:1"]')) === 'trifft keine bekannte Schicht');
  check('the folder tables with the result of each code', (await text(page, '#sp5-codes table'))?.includes('Regel 2 → DR, Tag')
    && (await page.locator('#sp5-codes .badge-warn', { hasText: 'keine Regel' }).count()) === 2, `${await text(page, '#sp5-codes table')} ${await page.locator('#sp5-codes .badge-warn').count()}`);
  check('nothing unsaved yet', await page.isHidden('#sp5-map-dirty'));
  // a rule that matches nothing, then an invalid one
  await page.click('button:text("Schichtregel hinzufügen")');
  check('a new rule gets the focus', (await page.evaluate(() => document.activeElement?.dataset.key)) === 'shifts.3.match');
  await page.keyboard.type('ZZ*');
  await page.selectOption('[data-key="shifts.3.areaId"]', 'AN');
  await page.waitForFunction(() => document.querySelector('[data-hits="shifts:3"]')?.textContent === 'trifft nichts');
  check('a rule that matches nothing says so', true);
  check('unsaved changes are marked', await page.isVisible('#sp5-map-dirty'));
  await page.fill('[data-key="shifts.2.match"]', 're:(');
  await page.waitForFunction(() => document.querySelector('#sp5-map-problems')?.textContent.includes('regulärer Ausdruck'));
  check('an invalid rule shows the message in plain words', (await text(page, '#sp5-map-problems'))?.includes('Schichtregel 3: Das Muster „re:(“ ist kein gültiger regulärer Ausdruck')
    && /^1 Fehler:/.test(await text(page, '#sp5-map-problems') ?? ''), await text(page, '#sp5-map-problems'));
  await page.click('#sp5-map-save');
  await page.waitForSelector('#toast:not([hidden])');
  check('the server refuses to save an invalid mapping', (await text(page, '#toast'))?.includes('regulärer Ausdruck'), await text(page, '#toast'));
  await page.fill('[data-key="shifts.2.match"]', 're:^N[0-9]$');
  // keyboard: move the last rule up, then remove it
  await page.focus('[data-key="shifts.3.up"]');
  await page.keyboard.press('Enter');
  check('moved up with the keyboard, the focus follows', (await page.evaluate(() => document.activeElement?.dataset.key)) === 'shifts.2.up'
    && (await page.inputValue('[data-key="shifts.2.match"]')) === 'ZZ*', await page.evaluate(() => document.activeElement?.dataset.key));
  check('the up button names its row', (await page.getAttribute('[data-key="shifts.2.up"]', 'aria-label')) === 'Schichtregel 3 nach oben');
  await page.keyboard.press('Tab');
  await page.keyboard.press('Tab');
  check('Tab reaches the remove button', (await page.evaluate(() => document.activeElement?.dataset.key)) === 'shifts.2.remove');
  await page.keyboard.press('Enter');
  check('removed with the keyboard', (await page.locator('[data-section="shifts"] tbody tr').count()) === 3
    && (await page.inputValue('[data-key="shifts.2.match"]')) === 're:^N[0-9]$');
  // a group gets an area by its checkbox, in area order
  await page.check('[data-key="groups.1.area.AN"]');
  await page.click('#sp5-map-save');
  await page.waitForFunction(() => document.querySelector('#toast')?.textContent.includes('Zuordnung gespeichert'));
  const stored = (await api(page, 'GET', '/api/plugins/sp5/einstellungen')).body;
  check('saved: the mapping, the other settings unchanged', JSON.stringify(stored.mapping.groups[1].areaIds) === '["AN","DR"]'
    && stored.mapping.shifts.length === 3 && stored.options.historyMonths === 6 && stored.root === '/srv/dispofold/quellen', JSON.stringify(stored.mapping.groups));
  check('saved: no longer marked', await page.isHidden('#sp5-map-dirty'));
  // JSON: download, unknown keys and an entry that is no object through the JSON view, upload
  check('mapping.json in and out only for experts, collapsed', !(await page.$eval('#sp5-map-experts', (d) => d.open)) && await page.isHidden('#sp5-map-download'));
  await page.click('#sp5-map-experts summary');
  const json = await download(page, () => page.click('#sp5-map-download'));
  check('mapping.json with two spaces and a final newline', json.name === 'mapping.json' && json.text.endsWith('}\n') && json.text.includes('\n  "areas": ['));
  await page.fill('#sp5-map-json', JSON.stringify({ ...MAPPING, areas: [...MAPPING.areas, 7], extra: { a: 1 } }));
  await page.click('#sp5-map-apply');
  await page.waitForSelector('#sp5-map-unknown');
  check('unknown keys are shown with the note', (await text(page, '#sp5-map-unknown'))?.includes('extra') && (await text(page, '[data-section="areas"]'))?.includes('ungültig'));
  await page.focus('[data-key="areas.2.remove"]');
  await page.keyboard.press('Enter');
  check('an entry that is no object can be removed', !(await text(page, '[data-section="areas"]'))?.includes('ungültig'));
  await page.fill('#sp5-map-json', JSON.stringify({ ...MAPPING, areas: [] }));
  await page.click('#sp5-map-apply');
  await page.waitForFunction(() => document.querySelector('#sp5-map-problems')?.textContent.includes('Bereich'));
  check('no area: said in plain words', (await text(page, '#sp5-map-problems'))?.includes('Es ist noch kein Bereich eingetragen.')
    && !(await text(page, '#sp5-map-problems'))?.includes("'areas'"), await text(page, '#sp5-map-problems'));
  await page.fill('#sp5-map-json', '{ kaputt');
  await page.click('#sp5-map-apply');
  await page.waitForSelector('#toast:not([hidden])');
  check('invalid JSON is refused', (await text(page, '#toast'))?.includes('kein gültiges JSON'));
  // mapping.json: loaded at the top, next to saving; loading saves at once after the same check, a refused file saves nothing
  const storedMapping = async () => JSON.stringify((await api(page, 'GET', '/api/plugins/sp5/einstellungen')).body.mapping);
  const top = page.locator('#sp5-map-top');
  check('mapping.json laden is at the top, next to saving, not under JSON', await top.locator('#sp5-map-file').count() === 1
    && await top.locator('#sp5-map-save').count() === 1 && await page.locator('#sp5-map-experts #sp5-map-file').count() === 0);
  check('no way on to Einlesen while the editor has unsaved changes', await page.locator('#sp5-map-next').isHidden());
  const mappingBefore = await storedMapping();
  const editorBefore = await page.inputValue('#sp5-map-json');
  await page.setInputFiles('#sp5-map-file', { name: 'mapping.json', mimeType: 'application/json', buffer: Buffer.from(JSON.stringify({ ...MAPPING, areas: [], extra: 1 })) });
  await page.waitForSelector('#sp5-map-load-problems .alert-error');
  check('a loaded file the check refuses: nothing saved, every problem shown and kept', await storedMapping() === mappingBefore
    && (await page.locator('#sp5-map-load-problems li').count()) > 1 && (await text(page, '#sp5-map-load-problems'))?.includes('kein Bereich')
    && (await text(page, '#sp5-map-load-problems'))?.includes('„extra“'),
  await text(page, '#sp5-map-load-problems'));
  check('a refused file leaves the editor as it was', await page.inputValue('#sp5-map-json') === editorBefore);
  await page.setInputFiles('#sp5-map-file', { name: 'mapping.json', mimeType: 'application/json', buffer: Buffer.from('{ kaputt') });
  await page.waitForFunction(() => document.querySelector('#toast')?.textContent.includes('kein gültiges JSON'));
  check('a file that is no JSON: nothing saved', await storedMapping() === mappingBefore);
  await page.setInputFiles('#sp5-map-file', { name: 'mapping.json', mimeType: 'application/json', buffer: Buffer.from(JSON.stringify({ ...MAPPING, ignoreShifts: ['T*'] })) });
  await page.waitForFunction(() => document.querySelector('[data-key="ignoreShifts.0.pattern"]')?.value === 'T*');
  await page.waitForFunction(() => document.querySelector('#toast')?.textContent.includes('Zuordnung gespeichert'));
  check('an uploaded file replaces the editor after the confirmation', (await page.locator('[data-section="ignoreShifts"] tbody tr').count()) === 1);
  check('loading saves at once', JSON.parse(await storedMapping()).ignoreShifts?.[0] === 'T*' && await page.isHidden('#sp5-map-dirty'));
  check('saved: the problems of the refused file are gone', await page.locator('#sp5-map-load-problems .alert').count() === 0);
  check('after saving: "Weiter: Monat einlesen" to Übernehmen', await page.isVisible('#sp5-map-next') && (await text(page, '#sp5-map-next')) === 'Weiter: Monat einlesen'
    && (await page.getAttribute('#sp5-map-next', 'href')) === T);
  // two files in a row, the check of the first one slower: the second one stays, in the editor and saved
  let slowed = false;
  await page.route('**/api/plugins/sp5/zuordnung/pruefen', async (route) => {
    if (!slowed) { slowed = true; await new Promise((r) => { setTimeout(r, 1500); }); }
    await route.continue();
  });
  const laterSaved = page.waitForResponse((r) => r.url().endsWith('/api/plugins/sp5/einstellungen') && r.request().method() === 'PUT');
  await page.setInputFiles('#sp5-map-file', { name: 'a.json', mimeType: 'application/json', buffer: Buffer.from(JSON.stringify({ ...MAPPING, ignoreShifts: ['A*'] })) });
  await page.setInputFiles('#sp5-map-file', { name: 'b.json', mimeType: 'application/json', buffer: Buffer.from(JSON.stringify({ ...MAPPING, ignoreShifts: ['B*'] })) });
  await laterSaved;
  await page.waitForTimeout(2500);
  await page.unroute('**/api/plugins/sp5/zuordnung/pruefen');
  check('two files in a row: the later one stays, whatever check answers last',
    JSON.stringify((await api(page, 'GET', '/api/plugins/sp5/einstellungen')).body.mapping.ignoreShifts) === '["B*"]'
    && await page.inputValue('[data-key="ignoreShifts.0.pattern"]') === 'B*', await page.inputValue('[data-key="ignoreShifts.0.pattern"]'));
  // the newer edit is saved: the editor changed after unapplied JSON, then JSON typed after the editor
  await page.fill('#sp5-map-json', JSON.stringify({ ...MAPPING, ignoreShifts: ['J*'] }));
  await page.fill('[data-key="ignoreShifts.0.pattern"]', 'U*');
  // (the toast of the loaded file may still show: the wait is for this save)
  const editSaved = page.waitForResponse((r) => r.url().endsWith('/api/plugins/sp5/einstellungen') && r.request().method() === 'PUT');
  await page.click('#sp5-map-save');
  await editSaved;
  check('an editor change after unapplied JSON is what is saved', JSON.stringify((await api(page, 'GET', '/api/plugins/sp5/einstellungen')).body.mapping.ignoreShifts) === '["U*"]');
  check('the JSON view shows what was saved', (await page.inputValue('#sp5-map-json')).includes('"U*"'));
  await page.fill('[data-key="ignoreShifts.0.pattern"]', 'W*');
  await page.fill('#sp5-map-json', JSON.stringify({ ...MAPPING, ignoreShifts: ['J*'] }));
  const put = page.waitForResponse((r) => r.url().endsWith('/api/plugins/sp5/einstellungen') && r.request().method() === 'PUT');
  await page.click('#sp5-map-save');
  await put;
  await page.waitForFunction(() => document.querySelector('[data-key="ignoreShifts.0.pattern"]')?.value === 'J*');
  check('JSON typed after an editor change is what is saved', JSON.stringify((await api(page, 'GET', '/api/plugins/sp5/einstellungen')).body.mapping.ignoreShifts) === '["J*"]');
  await page.fill('[data-key="ignoreShifts.0.pattern"]', 'T*');
  await shot(page, 'sp5-zuordnung');
  // leaving with unsaved changes asks: declined, the page stays
  page.removeAllListeners('dialog');
  let asked = '';
  page.once('dialog', (d) => { asked = d.message(); d.dismiss(); });
  await page.click('#nav a[data-group="data"]');
  await page.waitForTimeout(300);
  check('leaving with unsaved changes asks', asked.includes('ungespeicherte Änderungen') && page.url().includes('zuordnung'), asked);
  page.on('dialog', (d) => d.accept());
  await page.click('#nav a[data-group="data"]');
  await page.waitForSelector('#sp5-run-summary');
  await page.click('#sp5-details-compare summary');
  await page.waitForSelector('#sp5-cmp-against');

  // ---- Vergleich ----
  const compare = async () => page.waitForSelector('#sp5-cmp-against');
  check('compared with the import, with corrections', (await text(page, '#sp5-cmp-against'))?.includes('letzten Übernahme') && (await text(page, '#sp5-cmp-against'))?.includes('mit Korrekturen'));
  const fieldRows = () => page.$$eval('[data-section="fields"] tbody tr', (trs) => trs.map((tr) => [...tr.cells].map((c) => c.textContent).join('|')));
  const withCorr = await fieldRows();
  check('changed fields with German labels and readable values', withCorr.some((r) => r.includes('Wochenstunden|40|38,5'))
    && withCorr.some((r) => r.includes('Austritt|offen|30.06.2027')) && withCorr.some((r) => r.includes('Gewohnte Verteilung|Früh 50 %, Spät 50 %')), withCorr.join(' / '));
  check('natural id order of new people', (await page.$$eval('[data-section="added"] tbody tr td:first-child', (tds) => tds.map((x) => x.textContent))).join(',') === 'E9,E10,E100');
  check('a removed person in Dispofold links to the person', (await page.locator('[data-section="removed"] a[href="#/person/P0150"]').count()) === 1);
  check('no note on a removed person still taken over', !(await text(page, '[data-section="removed"] tbody'))?.includes('ausgeschlossen'));
  await api(page, 'PUT', '/api/dataset/people/P0150/excluded', true);
  await open(page, T, '#sp5-run-summary');
  await page.click('#sp5-details-compare summary');
  await page.waitForSelector('[data-section="removed"] tbody');
  check('a removed person excluded in Dispofold: the import keeps her', (await text(page, '[data-section="removed"] tbody'))?.includes('in Dispofold ausgeschlossen'),
    await text(page, '[data-section="removed"] tbody'));
  check('restrictions as text', (await text(page, '[data-section="restrictions"] tbody'))?.includes('+ nur von Hand: A1 Annahme früh 06:30, Mo, 01.01.2027 bis 31.03.2027'),
    await text(page, '[data-section="restrictions"] tbody'));
  check('demand with label and staffing', (await text(page, '[data-section="demand"] tbody'))?.includes('AN Mo–Fr 07:00–19:00\t1–2\t2'), await text(page, '[data-section="demand"] tbody'));
  check('a demand window on the day after is named so', (await text(page, '[data-section="demand"] tbody'))?.includes('DR Mo 05:00–07:00 am Folgetag\t–\t0–1'), await text(page, '[data-section="demand"] tbody'));
  check('changed counts highlighted with the difference', (await page.locator('[data-section="counts"] .badge-warn', { hasText: '+1' }).count()) >= 1
    && (await page.locator('[data-section="counts"] strong', { hasText: 'Personen' }).count()) === 1);
  check('duties per month and area, unknown shifts named', (await text(page, '[data-section="duties"] tbody'))?.includes('unbekannte Schicht'));
  await page.uncheck('#sp5-cmp-corrections');
  await page.waitForFunction(() => document.querySelector('#sp5-cmp-against')?.textContent.includes('ohne Korrekturen'));
  check('without corrections the difference they make shows', !(await fieldRows()).some((r) => r.includes('Wochenstunden')));
  await page.check('#sp5-cmp-corrections');
  await page.setInputFiles('#sp5-cmp-file', { name: 'alt.json', mimeType: 'application/json', buffer: Buffer.from(JSON.stringify({ format: 'dispofold/dataset', version: 1 })) });
  await page.waitForFunction(() => document.querySelector('#sp5-cmp-against')?.textContent.includes('der Datei'));
  check('compared with an uploaded dataset', await page.isChecked('#sp5-cmp-against-file'));
  await page.setInputFiles('#sp5-cmp-file', { name: 'x.json', mimeType: 'application/json', buffer: Buffer.from('{"foo":1}') });
  await page.waitForSelector('#sp5-compare .alert-error');
  check('a file that is no dataset is refused', (await text(page, '#sp5-compare .alert-error'))?.includes('kein Datensatz'));
  await page.check('#sp5-cmp-import');
  await compare();
  await shot(page, 'sp5-vergleich');

  // ---- light and dark: only the core's colours ----
  const colours = () => page.evaluate(() => {
    const css = getComputedStyle(document.documentElement);
    const rgb = (v) => { const d = document.createElement('div'); d.style.color = v; document.body.append(d); const c = getComputedStyle(d).color; d.remove(); return c; };
    return { theme: document.documentElement.dataset.theme, body: getComputedStyle(document.body).backgroundColor, bg: rgb(css.getPropertyValue('--bg')),
      th: getComputedStyle(document.querySelector('#main table.data th')).backgroundColor, surface2: rgb(css.getPropertyValue('--surface-2')),
      text: getComputedStyle(document.querySelector('#main h1')).color, textVar: rgb(css.getPropertyValue('--text')),
      styled: [...document.querySelectorAll('#main [style]')].filter((e) => e.style.length && !e.closest('table.data') && e.style.overflowX !== 'auto')
        .map((e) => `${e.tagName}.${e.className}[${e.getAttribute('style')}]`) };
  });
  const light = await colours();
  await page.emulateMedia({ colorScheme: 'dark' });
  await page.waitForFunction(() => document.documentElement.dataset.theme === 'dark');
  const dark = await colours();
  for (const [name, c] of [['light', light], ['dark', dark]]) {
    check(`${name} theme: page, table header and text use the core's colours`, c.body === c.bg && c.th === c.surface2 && c.text === c.textVar, JSON.stringify(c));
  }
  check('the themes differ', light.body !== dark.body);
  check('the pages bring no inline styles', !light.styled.length, light.styled.join(', '));
  await open(page, '#/fachleute/zuordnung', '#sp5-codes-summary');
  await shot(page, 'sp5-zuordnung-dunkel');

  // ---- proposals: listed with their reasons in both themes, taken and discarded with the keyboard, reset ----
  await page.click('#sp5-propose');
  await page.waitForSelector('#sp5-proposals-summary');
  check('the proposals with their reasons', (await page.locator('#sp5-proposals li').count()) === 2
    && (await text(page, '[data-proposal="shift:T1"]'))?.includes('Kein Bereich erreicht 80 %')
    && (await text(page, '[data-proposal="group:Projekt"]'))?.includes('keine Dienste'), await text(page, '#sp5-proposals'));
  await page.locator('#sp5-proposals').scrollIntoViewIfNeeded();
  await shot(page, 'sp5-vorschlaege-dunkel');
  await page.emulateMedia({ colorScheme: 'light' });
  await shot(page, 'sp5-vorschlaege');
  const saved0 = (await api(page, 'GET', '/api/plugins/sp5/einstellungen')).body.mapping;
  await page.focus('[data-proposal="group:Projekt"] button[aria-label="Projekt: ignorieren verwerfen"]');
  await page.keyboard.press('Enter');
  await page.waitForFunction(() => !document.querySelector('[data-proposal="group:Projekt"]'));
  check('a discarded proposal leaves the list, the reset counts it', (await text(page, '#sp5-propose-reset')) === 'Verworfene zurücksetzen (1)'
    && JSON.stringify((await api(page, 'GET', '/api/plugins/sp5/einstellungen')).body.proposals.discarded) === '["group:Projekt"]');
  check('the focus moves on to the next proposal', (await page.evaluate(() => document.activeElement?.closest('[data-proposal]')?.dataset.proposal)) === 'shift:T1');
  await page.focus('[data-proposal="shift:T1"] button:text("Annehmen: DR")');
  await page.keyboard.press('Enter');
  await page.waitForSelector('#sp5-proposals-none');
  const rules = await page.$$eval('[data-section="shifts"] [data-key$=".match"]', (xs) => xs.map((x) => x.value));
  check('a choice is taken with the chosen area into the editor', rules.at(-1) === 'T1'
    && (await page.inputValue(`[data-key="shifts.${rules.length - 1}.areaId"]`)) === 'DR' && await page.isVisible('#sp5-map-dirty'), rules.join(','));
  check('nothing is saved before "Zuordnung speichern"', JSON.stringify((await api(page, 'GET', '/api/plugins/sp5/einstellungen')).body.mapping) === JSON.stringify(saved0));
  await page.click('#sp5-propose-reset');
  await page.waitForSelector('[data-proposal="group:Projekt"]');
  check('the reset brings the discarded proposal back, the taken code has a rule now', (await page.locator('#sp5-proposals li').count()) === 1
    && await page.isHidden('#sp5-propose-reset'));
  await page.click('[data-take-all="groups"]');
  await page.waitForSelector('#sp5-proposals-none');
  await page.click('#sp5-map-save');
  await page.waitForFunction(() => document.querySelector('#toast')?.textContent.includes('Zuordnung gespeichert'));
  const after = (await api(page, 'GET', '/api/plugins/sp5/einstellungen')).body.mapping;
  check('saved with the taken proposals', after.shifts.at(-1).match === 'T1' && after.shifts.at(-1).areaId === 'DR' && after.ignoreGroups.includes('Projekt'),
    JSON.stringify(after));
  // the settings of the proposals are checked by the server
  await page.click('summary:text("Einstellungen der Vorschläge")');
  await page.fill('#sp5-propose-share', '0');
  await page.click('#sp5-propose-save');
  await page.waitForFunction(() => document.querySelector('#toast')?.textContent.includes('ungültig'));
  check('a share of 0 is refused, named as on the page', (await text(page, '#toast'))?.includes('Anteil für eine Schicht'), await text(page, '#toast'));
  await page.fill('#sp5-propose-share', '70');
  await page.click('#sp5-propose-save');
  await page.waitForFunction(() => document.querySelector('#toast')?.textContent.includes('Einstellungen der Vorschläge gespeichert'));
  check('the settings of the proposals are saved, the mapping stays', (await api(page, 'GET', '/api/plugins/sp5/einstellungen')).body.proposals.share === 70
    && (await api(page, 'GET', '/api/plugins/sp5/einstellungen')).body.mapping.ignoreGroups.includes('Projekt'));

  // ---- a page that explains itself, the areas from the shift names ----
  await open(page, '#/fachleute/zuordnung', '#sp5-codes-summary');
  const jumps = await page.$$eval('nav.jump-links [data-jump]', (bs) => bs.map((b) => b.textContent));
  check('jump links to the sections of the long page', jumps.join('|') === 'Vorschläge aus dem Ordner|Bereiche|Schichtregeln|Gruppen|Ignorierte Schichten|Ignorierte Gruppen|Ausgeschlossene Gruppen|Gruppen der Freiwilligen|Ersatzruhe|Ignorierte Abwesenheiten|Krankmeldung|Im Ordner',
    jumps.join('|'));
  await page.click('nav.jump-links [data-jump="h-sp5-map-groups"]');
  check('a jump link moves the focus to its section', (await page.evaluate(() => document.activeElement?.id)) === 'h-sp5-map-groups');
  if (shots) await page.screenshot({ path: join(shots, 'sp5-zuordnung-sprung.png') });
  // the section starts with its one sentence of intro (under the core's heading Für Fachleute and its parts)
  const lead = await page.evaluate(() => {
    const p = document.querySelector('#sp5-map-top')?.previousElementSibling;
    return { ok: Boolean(p?.matches('p.muted') && !p.previousElementSibling), html: p?.outerHTML };
  });
  check('one sentence of intro, then the actions right under it, before the jump links', await page.locator('#sp5-map-intro').count() === 0
    && lead.ok && await page.evaluate(() => Boolean(document.querySelector('#sp5-map-top').compareDocumentPosition(document.querySelector('nav.jump-links'))
      & Node.DOCUMENT_POSITION_FOLLOWING)), lead.html);
  const intros = await page.$$eval('[data-intro]', (ps) => Object.fromEntries(ps.map((x) => [x.dataset.intro, x.textContent])));
  check('each section says what it is for', intros.areas?.startsWith('Arbeitsplätze, die getrennt besetzt werden')
    && intros.shifts?.startsWith('Zu welchem Bereich gehört dieser Code?') && intros.groups?.includes('Sammelgruppen')
    && intros.compensatoryRestAbsences?.includes('Ersatzruhe'), JSON.stringify(intros));
  check('how to read a reason and what to do when unsure, in a closed fold', (await page.textContent('#sp5-propose-reading'))?.includes('14 von 15 Mitgliedern')
    && (await page.textContent('#sp5-propose-reading'))?.includes('Im Zweifel') && await page.locator('details#sp5-propose-reading-box:not([open]) #sp5-propose-reading').count() === 1);
  await page.click('#sp5-propose');
  await page.waitForSelector('#sp5-basis');
  check('the proposals come from the groups here, recommended, with the reason', await page.isChecked('#sp5-basis-groups')
    && (await text(page, 'label[for="sp5-basis-groups"]'))?.includes('(empfohlen)') && (await text(page, '#sp5-basis-reason'))?.includes('Hier passen die Gruppen'));
  await page.check('#sp5-basis-families');
  await page.waitForSelector('[data-proposal="shift:families:NW *"]');
  check('from the shift names: an area per family, a pattern rule with the codes it covers',
    (await text(page, '[data-proposal="area:families:LK, LK-F, LK-S"]'))?.includes('Bereich LK LK, LK-F, LK-S (aus den Schichtnamen LK, LK-F, LK-S)')
    && (await text(page, '[data-proposal="shift:families:NW *"]'))?.includes('NW * → NW')
    && (await text(page, '[data-proposal="shift:families:NW *"]'))?.includes('Deckt heute NW 7-19 (54 Dienste), NW 19-7 (40 Dienste)')
    && (await text(page, '[data-proposal="group:families:Tagdienst"]'))?.includes('Sammelgruppe'), await text(page, '#sp5-proposals'));
  check('the chosen basis keeps its focus', await page.waitForFunction(() => document.activeElement?.id === 'sp5-basis-families', null, { timeout: 3000 })
    .then(() => true, () => false));
  await page.click('[data-proposal="shift:families:NW *"] button:text("Annehmen")');
  await page.waitForFunction(() => !document.querySelector('[data-proposal="shift:families:NW *"]'));
  const familyRules = await page.$$eval('[data-section="shifts"] [data-key$=".match"]', (xs) => xs.map((x) => x.value));
  check('a family rule is taken with its new area', familyRules.at(-1) === 'NW *'
    && (await page.$$eval('[data-section="areas"] [data-key$=".id"]', (xs) => xs.map((x) => x.value))).includes('NW')
    && !(await page.locator('[data-proposal="area:families:NW"]').count()), familyRules.join(','));
  await page.click('#sp5-propose');
  await page.waitForSelector('#sp5-proposals-summary');
  check('asked again, the chosen basis stays and the taken rule is not proposed again', await page.isChecked('#sp5-basis-families')
    && !(await page.locator('[data-proposal="shift:families:NW *"]').count()));
  // the pictures of the guide: a folder whose groups are coarse, from an empty mapping
  const before = (await api(page, 'GET', '/api/plugins/sp5/einstellungen')).body;
  await api(page, 'PUT', '/api/plugins/sp5/einstellungen', { ...before, path: 'familien', mapping: null });
  await open(page, '#/fachleute/zuordnung', '#sp5-codes-summary');
  if (shots) await page.screenshot({ path: join(shots, 'sp5-zuordnung-erklaert.png') }); // the top of the page, as it opens
  await page.click('#sp5-propose');
  await page.waitForSelector('[data-proposal="shift:families:NW *"]');
  check('a code without a time range and without demand is proposed to be ignored, with its reason',
    (await text(page, '[data-proposal="shift:AUSB"]'))?.includes('Kein Zeitraum im Code, kein Bedarf in Schichtplaner 5, 40 Dienste'));
  await shotOf(page, '[data-proposal="shift:AUSB"]', 'sp5-ohne-zeitraum');
  check('the setting of that rule is on', await page.isChecked('#sp5-propose-ignoreUntimed'));
  check('a folder with coarse groups recommends the shift names', await page.isChecked('#sp5-basis-families')
    && (await text(page, 'label[for="sp5-basis-families"]'))?.includes('(empfohlen)') && (await text(page, '#sp5-basis-reason'))?.includes('Hier passen die Schichtnamen'));
  await shotOf(page, 'section[aria-labelledby="h-sp5-propose"]', 'sp5-zuordnung-familien');
  await page.emulateMedia({ colorScheme: 'dark' });
  await shotOf(page, 'section[aria-labelledby="h-sp5-propose"]', 'sp5-zuordnung-familien-dunkel');
  await page.emulateMedia({ colorScheme: 'light' });
  // ---- the assistant: the proposals for a check, one click takes and saves them as "Alle annehmen" in every section does ----
  await api(page, 'PUT', '/api/plugins/sp5/einstellungen', { ...before, path: 'familien', mapping: null });
  await open(page, '#/fachleute/zuordnung', '#sp5-assistant-take');
  check('the assistant on top: the number of proposals and the areas they bring', (await text(page, '#sp5-assistant-count'))?.match(/^\d+ Vorschläge/)
    && (await page.locator('#sp5-assistant-areas li').count()) > 0
    && (await page.evaluate(() => document.querySelector('#sp5-assistant').compareDocumentPosition(document.querySelector('#sp5-map-editor')) === Node.DOCUMENT_POSITION_FOLLOWING)),
  await text(page, '#sp5-assistant'));
  if (shots) await page.locator('#sp5-assistant').screenshot({ path: join(shots, 'sp5-assistent.png') });
  await page.click('#sp5-assistant-take');
  await page.waitForSelector('#sp5-assistant-done');
  check('the focus on what was done', (await page.evaluate(() => document.activeElement?.id)) === 'sp5-assistant-done');
  const oneClick = (await api(page, 'GET', '/api/plugins/sp5/einstellungen')).body.mapping;
  check('one click: taken and saved, nothing left unsaved', oneClick?.areas?.length > 0 && await page.isHidden('#sp5-map-dirty'), await text(page, '#sp5-assistant-done'));
  await api(page, 'PUT', '/api/plugins/sp5/einstellungen', { ...before, path: 'familien', mapping: null });
  await open(page, '#/fachleute/zuordnung', '#sp5-codes-summary');
  await page.click('#sp5-propose');
  await page.waitForSelector('#sp5-proposals-summary');
  for (const section of ['areas', 'shifts', 'groups', 'compensatoryRest']) {
    if (await page.locator(`[data-take-all="${section}"]`).count()) await page.click(`[data-take-all="${section}"]`);
  }
  await page.click('#sp5-map-save');
  await page.waitForFunction(() => document.querySelector('#toast')?.textContent.includes('Zuordnung gespeichert'));
  const byHand = (await api(page, 'GET', '/api/plugins/sp5/einstellungen')).body.mapping;
  check('one click gives the mapping of "Alle annehmen" in every section', JSON.stringify(oneClick) === JSON.stringify(byHand),
    `${JSON.stringify(oneClick)} / ${JSON.stringify(byHand)}`);
  await api(page, 'PUT', '/api/plugins/sp5/einstellungen', before);

  // ---- readers ----
  const reader = await session('ansicht');
  for (const old of [`${P}/uebersicht`, T, `${P}/zuordnung`, '#/fachleute/zuordnung', '#/fachleute/einlesen']) {
    await reader.goto(`${base}/${old}`);
    await reader.waitForFunction(() => document.querySelector('#main h1'));
    const readerMenu = await reader.$$eval('#nav a', (as) => as.map((a) => a.textContent));
    check(`readers see neither Daten übernehmen nor the pages: ${old}`, !readerMenu.includes('Daten übernehmen') && !reader.url().includes('plugin/sp5') && !reader.url().includes('uebernehmen')
      && !reader.url().includes('fachleute'),
      `${readerMenu.join(', ')} ${reader.url()}`);
  }
  check('readers get 403 from the routes', (await api(reader, 'GET', '/api/plugins/sp5/lauf')).status === 403);
}
