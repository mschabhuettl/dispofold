// Two windows of one planner on a running server (the real backend, synthetic demo data): the second window changes
// something, then the first one, which still shows the old state, uses an action that works on the stored state.
// Per guarded action one case: Plan fixieren, Fixierungen lösen, Planen, Monat abschließen, Geladene Datei entfernen
// (Korrekturdatei) and the settings of the Einlese-Erweiterung. The stale window must be refused with the German
// text, show the current state afterwards and then act on it.
//   BASE=http://localhost:8080 CHECK_USER=<name> CHECK_PASSWORD=<password> [SHOTS=<folder>] node scripts/check-stale-windows.mjs
import { mkdirSync } from 'node:fs';
import { launchBrowser } from './browser.mjs';

const { BASE, CHECK_USER, CHECK_PASSWORD, SHOTS } = process.env;
if (!BASE || !CHECK_USER || !CHECK_PASSWORD) {
  console.error('BASE, CHECK_USER and CHECK_PASSWORD are needed');
  process.exit(2);
}
if (SHOTS) mkdirSync(SHOTS, { recursive: true });
const month = '2027-01';
let failed = false;
const check = (name, ok, detail = '') => {
  console.log(`${ok ? 'ok  ' : 'FAIL'} ${name}${detail ? `: ${detail}` : ''}`);
  if (!ok) failed = true;
};
const CHANGED_PLAN = 'Der Plan wurde inzwischen geändert';

const browser = await launchBrowser();
let context;
try {
  context = await browser.newContext({ locale: 'de-DE', viewport: { width: 1400, height: 1000 } });
  await context.addInitScript((m) => sessionStorage.setItem('month', m), month);
  const a = await context.newPage();
  const b = await context.newPage();
  for (const p of [a, b]) {
    p.on('pageerror', (e) => check('no page error', false, e.message));
    p.on('dialog', (d) => d.accept()); // the questions of the page, as dialog events (release the pins, remove the file)
  }
  await a.goto(`${BASE}/login.html`);
  await a.fill('#j_username', CHECK_USER);
  await a.fill('#j_password', CHECK_PASSWORD);
  await Promise.all([a.waitForURL((u) => !u.pathname.endsWith('login.html')), a.click('button[type=submit]')]);
  await b.goto(`${BASE}/`);
  const api = (page, method, path, body, headers = {}) => page.evaluate(async ([m, p, bd, h]) => {
    const r = await fetch(p, { method: m, headers: { 'Content-Type': 'application/json', ...h }, body: bd === undefined ? undefined : JSON.stringify(bd) });
    const text = await r.text();
    return { status: r.status, body: text ? JSON.parse(text) : null };
  }, [method, path, body, headers]);
  const shot = (page, name) => (SHOTS ? page.screenshot({ path: `${SHOTS}/${name}.png` }) : null);
  const version = async (page) => (await api(page, 'GET', `/api/plans/${month}`)).body.plan?.updated ?? 'none';
  const waitSolved = async (page) => {
    for (let i = 0; i < 300; i++) {
      const s = (await api(page, 'GET', `/api/plans/${month}`)).body;
      if (!s.solving && s.plan.assignments.length) return s;
      await page.waitForTimeout(500);
    }
    throw new Error('no plan');
  };
  /** The other window sets a cell: the plan of the first one is old now. */
  const otherWindowChanges = async (day) => {
    const s = (await api(b, 'GET', `/api/plans/${month}`)).body;
    const person = s.plan.assignments[0].personId;
    const r = await api(b, 'PUT', `/api/plans/${month}/cells`, { personId: person, date: `${month}-${day}`, shiftId: null, compRest: false, pinned: true });
    if (r.status !== 200) throw new Error(`the other window could not change a cell: ${r.status}`);
  };
  const open = async (page, hash, ready) => {
    // a new document (the address differs by its query): the page reads the switched on extensions once at its start, and a part of an extension
    // that is not known then is replaced by the first part in the address
    await page.goto(`${BASE}/?open=${Date.now()}#/${hash}`);
    await page.waitForSelector(ready).catch(async (e) => {
      throw new Error(`${hash} (${page.url()}) did not show ${ready}: ${(await page.locator('main').innerText().catch(() => '')).slice(0, 160).replace(/\s+/g, ' ')}`);
    });
  };

  // data: the demo plan, solved on the plan as it is
  check('demo data', (await api(a, 'POST', '/api/import/demo')).status === 200);
  const start = await api(a, 'POST', `/api/plans/${month}/solve`, { seed: 1, moveLimit: 3000 }, { 'If-Match': await version(a) });
  check('a run starts with the version of the plan', start.status === 202, String(start.status));
  await waitSolved(a);

  // Plan fixieren and Fixierungen lösen: the first window shows the plan before the change of the second
  for (const [label, button] of [['Plan fixieren', 'pin'], ['Fixierungen lösen', 'unpin']]) {
    await open(a, 'plan', '#main table');
    await a.getByRole('button', { name: 'Plan', exact: true }).click();
    await otherWindowChanges(button === 'pin' ? '03' : '04');
    const refused = a.waitForResponse((r) => r.url().endsWith(`/${button}`) && r.request().method() === 'POST');
    refused.catch(() => {});
    // after the refusal the page reads the plan again: its analysis is the last answer it waits for
    const reread = a.waitForResponse((r) => r.url().endsWith('/analysis') && r.request().method() === 'GET');
    reread.catch(() => {});
    await a.locator('button:visible', { hasText: label }).first().click();
    check(`${label}: the old window is refused`, (await refused).status() === 409);
    await a.getByText(CHANGED_PLAN).first().waitFor({ timeout: 5000 }).then(() => check(`${label}: the German message shows`, true), () => check(`${label}: the German message shows`, false));
    await shot(a, `${button}-refused`);
    // the next action comes when the page has the current version (the answers are drawn right after they arrive)
    await reread;
    await a.waitForTimeout(500);
    await a.getByRole('button', { name: 'Plan', exact: true }).click();
    const again = a.waitForResponse((r) => r.url().endsWith(`/${button}`) && r.request().method() === 'POST');
    again.catch(() => {});
    await a.locator('button:visible', { hasText: label }).first().click();
    const answer = await again;
    check(`${label}: after the reload the same window acts on the current plan`, answer.status() === 200, String(answer.status()));
  }

  // Planen
  await open(a, 'plan', '#main table');
  await otherWindowChanges('05');
  const solveRefused = a.waitForResponse((r) => r.url().endsWith('/solve') && r.request().method() === 'POST');
    solveRefused.catch(() => {});
  await a.getByRole('button', { name: 'Planen', exact: true }).click();
  // a plan with duties asks first how to plan: the preset choice, confirmed with the same word
  await a.locator('input[name="solve-mode"]').first().waitFor({ timeout: 5000 });
  await a.locator('button:visible', { hasText: 'Planen' }).last().click();
  check('Planen: the old window is refused', (await solveRefused).status() === 409);
  await a.getByText(CHANGED_PLAN).first().waitFor({ timeout: 5000 }).then(() => check('Planen: the German message shows', true), () => check('Planen: the German message shows', false));
  await shot(a, 'solve-refused');
  check('Planen: nothing started', !(await api(a, 'GET', `/api/plans/${month}`)).body.solving);

  // Monat abschließen: the window confirms in its dialog after the other one changed the plan
  await open(a, 'ausgeben', '#main');
  const closeButton = a.getByRole('button', { name: 'Monat abschließen' }).first();
  await closeButton.waitFor({ timeout: 10000 });
  await closeButton.click();
  await a.locator('#close-month-title').waitFor();
  await otherWindowChanges('06');
  const closeRefused = a.waitForResponse((r) => r.url().endsWith('/finalize') && r.request().method() === 'POST');
    closeRefused.catch(() => {});
  await a.locator('dialog[open] .btn-primary, [role=dialog] .btn-primary').last().click();
  check('Monat abschließen: the old window is refused', (await closeRefused).status() === 409);
  await a.getByText(CHANGED_PLAN).first().waitFor({ timeout: 5000 }).then(() => check('Monat abschließen: the German message shows', true), () => check('Monat abschließen: the German message shows', false));
  await shot(a, 'finalize-refused');
  check('Monat abschließen: the month stays open', (await api(a, 'GET', `/api/plans/${month}`)).body.plan.status !== 'CLOSED');

  // the loaded corrections file: the first window shows file 1, the second loads another one
  const file = (note) => ({ format: 'dispofold/corrections', version: 2, people: { P0001: { note } } });
  const put = (page, note) => page.evaluate(async (body) => (await fetch('/api/data/corrections/loaded', { method: 'PUT', headers: { 'Content-Type': 'application/json' }, body })).status, JSON.stringify(file(note)));
  check('a corrections file is loaded', (await put(a, 'erste')) === 200);
  await open(a, 'fachleute/dateien', '#corrections-loaded');
  check('the second window loads another file', (await put(b, 'zweite')) === 200);
  const delRefused = a.waitForResponse((r) => r.url().includes('/corrections/loaded') && r.request().method() === 'DELETE');
    delRefused.catch(() => {});
  await a.getByRole('button', { name: 'Geladene Datei entfernen' }).click();
  check('Korrekturdatei entfernen: the old window is refused', (await delRefused).status() === 409);
  await a.getByText('Die geladene Korrekturdatei wurde inzwischen geändert').first().waitFor({ timeout: 5000 })
    .then(() => check('Korrekturdatei entfernen: the German message shows', true), () => check('Korrekturdatei entfernen: the German message shows', false));
  await shot(a, 'corrections-refused');
  check('Korrekturdatei entfernen: the window shows the file that is loaded', await a.locator('#corrections-loaded').isVisible());
  const delOk = a.waitForResponse((r) => r.url().includes('/corrections/loaded') && r.request().method() === 'DELETE');
    delOk.catch(() => {});
  await a.getByRole('button', { name: 'Geladene Datei entfernen' }).click();
  check('Korrekturdatei entfernen: after the reload the same window removes the current file', (await delOk).status() === 204 || (await delOk).status() === 200);

  // the settings of the Einlese-Erweiterung, through its pages in both windows: both open the mapping editor (the
  // copy of the settings it saves on top of), the second saves an option on the options page, the first saves the mapping
  const plugins = await api(a, 'GET', '/api/extensions');
  const id = plugins.status === 200 ? plugins.body.find((x) => x.settings !== false)?.id ?? plugins.body[0]?.id : null;
  if (id) {
    await api(a, 'PUT', `/api/extensions/${id}`, { enabled: true });
    await open(a, 'fachleute/zuordnung', `#${id}-map-save`);
    await open(b, 'fachleute/einlesen', `#${id}-options input[type=number]`);
    const option = b.locator(`#${id}-options input[type=number]`).first();
    const before = await option.inputValue();
    const response = b.waitForResponse((r) => r.url().includes('/einstellungen') && r.request().method() === 'PUT');
    response.catch(() => {});
    await option.fill(String(Number(before) + 1));
    await option.dispatchEvent('change');
    check('Einstellungen der Erweiterung: the second window saves an option', (await response).status() === 200);
    const mapping = JSON.stringify({ areas: [{ id: 'AA', name: 'Anlage', color: '#D7E8F5' }], shifts: [], groups: [] });
    await a.locator(`#${id}-map-experts summary`).click();
    await a.locator(`#${id}-map-json`).fill(mapping);
    const refused = a.waitForResponse((r) => r.url().includes('/einstellungen') && r.request().method() === 'PUT');
    refused.catch(() => {});
    await a.locator(`#${id}-map-save`).click();
    check('Einstellungen der Erweiterung: the old window is refused', (await refused).status() === 409);
    await a.getByText('Die Einstellungen wurden inzwischen geändert').first().waitFor({ timeout: 5000 })
      .then(() => check('Einstellungen der Erweiterung: the German message shows', true), () => check('Einstellungen der Erweiterung: the German message shows', false));
    await shot(a, 'settings-refused');
    // as the message says: the page is loaded again, and the same window then saves on the current settings
    await a.reload();
    await a.waitForSelector(`#${id}-map-save`);
    await a.locator(`#${id}-map-experts summary`).click();
    await a.locator(`#${id}-map-json`).fill(mapping);
    const saved = a.waitForResponse((r) => r.url().includes('/einstellungen') && r.request().method() === 'PUT');
    saved.catch(() => {});
    await a.locator(`#${id}-map-save`).click();
    const again = await saved;
    check('Einstellungen der Erweiterung: after the reload the same window saves', again.status() === 200, String(again.status()) + ' ' + (await again.text()).slice(0, 160));
  } else {
    check('Einstellungen der Erweiterung: an extension is in this build', false, `GET /api/extensions: ${plugins.status}`);
  }
} catch (e) {
  check('the check ran to the end', false, e.message.split('\n')[0]);
  await context?.pages().at(0)?.screenshot({ path: `${SHOTS ?? '.'}/failed.png` }).catch(() => {});
} finally {
  await browser.close();
}
process.exit(failed ? 1 : 0);
