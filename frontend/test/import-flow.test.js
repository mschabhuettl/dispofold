import { test } from 'node:test';
import assert from 'node:assert/strict';
import { answerQuestions } from './answer-questions.js';

// a few DOM nodes, enough for lib/dom.js h() and the steps of an import
class FakeNode {}
class FakeText extends FakeNode {
  constructor(data) { super(); this.data = data; }
  get textContent() { return this.data; }
  all() { return []; }
}
class FakeElement extends FakeNode {
  constructor(tag) {
    super();
    Object.assign(this, { tagName: tag.toUpperCase(), children: [], attributes: {}, listeners: {}, style: {}, className: '', disabled: false, checked: false });
  }
  setAttribute(k, v) { this.attributes[k] = String(v); }
  getAttribute(k) { return this.attributes[k] ?? null; }
  addEventListener(type, fn) { (this.listeners[type] ??= []).push(fn); }
  append(...items) { for (const c of items) this.children.push(c instanceof FakeNode ? c : new FakeText(String(c))); }
  replaceChildren(...items) { this.children = []; this.append(...items); }
  contains() { return false; }
  get textContent() { return this.children.map((c) => c.textContent).join(''); }
  all() { return this.children.flatMap((c) => (c instanceof FakeElement ? [c, ...c.all()] : [])); }
  button(text) { return this.all().find((e) => e.tagName === 'BUTTON' && e.textContent === text); }
  async click() { await Promise.all((this.listeners.click ?? []).map((f) => f({}))); }
}
globalThis.Node = FakeNode;
globalThis.document = { createElement: (tag) => new FakeElement(tag), addEventListener() {}, removeEventListener() {}, getElementById: () => null };

const { importFlow, importSteps, takeOverStep } = await import('../src/lib/import-flow.js');
const { ApiError } = await import('../src/lib/api.js');

const SUMMARY = { source: 'Quelle', people: 3, areas: 2, shifts: 4, months: ['2027-01'], warnings: [], kept: 0 };

function setup({ changed = false, fail = null } = {}) {
  const calls = [];
  const api = {
    pluginImport: async (id, req, replace, keep = false) => {
      calls.push(['import', id, req, Boolean(replace), keep]);
      if (fail && !replace && !keep) throw fail;
      return { ...SUMMARY, kept: keep ? 1 : 0 };
    },
    pluginImportPreview: async (id, req) => {
      calls.push(['preview', id, req]);
      return { changed: true, kept: 1, conflicts: [{ personId: 'P1', field: 'weeklyHours' }], notes: [], demandAreas: ['AN', 'DR'] };
    },
    exportDataset: async () => null,
    correctionsState: async () => ({ none: false, loaded: null }),
  };
  let invalidated = 0;
  const ctx = { api, month: '2027-01', setMonth() {}, invalidateDataset: () => { invalidated++; },
    dataset: async () => ({ changedSinceImport: changed, people: [{ id: 'P1', shortName: 'ABC' }] }) };
  return { ctx, calls, invalidated: () => invalidated };
}
const tick = () => new Promise((r) => setTimeout(r, 0));

test('a plugin request is imported after a confirmation and shows the summary', async () => {
  const { ctx, calls, invalidated } = setup();
  answerQuestions(() => true);
  const el = importFlow(ctx, 'demo', () => ({ month: '2027-01' }));
  await tick();
  await el.button('Übernehmen').click();
  assert.deepEqual(calls, [['import', 'demo', { month: '2027-01' }, false, false]]);
  assert.match(el.textContent, /Übernahme aus „Quelle“/);
  assert.equal(invalidated(), 1);
});

test('without a request nothing is sent; declined, nothing is imported', async () => {
  const { ctx, calls } = setup();
  answerQuestions(() => false);
  const el = importFlow(ctx, 'demo', () => null);
  await el.button('Übernehmen').click();
  const declined = importFlow(ctx, 'demo', () => ({ month: '2027-01' }));
  await declined.button('Übernehmen').click();
  assert.deepEqual(calls, []);
});

test('a warning first: declined, nothing is imported on either way; accepted, the import goes on', async () => {
  for (const changed of [false, true]) {
    const { ctx, calls } = setup({ changed });
    const asked = [];
    answerQuestions((text) => { asked.push(text); return false; });
    const el = importFlow(ctx, 'demo', () => ({ month: '2027-01' }), { confirmFirst: false, warnFirst: () => 'Achtung' });
    await tick();
    await el.button('Übernehmen').click();
    assert.deepEqual([asked, calls], [['Achtung'], []]);
  }
  const { ctx, calls } = setup();
  answerQuestions(() => true);
  const el = importFlow(ctx, 'demo', () => ({ month: '2027-01' }), { confirmFirst: false, warnFirst: () => 'Achtung' });
  await tick();
  await el.button('Übernehmen').click();
  assert.deepEqual(calls, [['import', 'demo', { month: '2027-01' }, false, false]]);
});

test('with changes in Dispofold the choice to keep them is on and the preview comes first, then the import keeping them', async () => {
  const { ctx, calls } = setup({ changed: true });
  const el = importFlow(ctx, 'demo', () => ({ month: '2027-01' }));
  await tick();
  const keep = el.all().find((e) => e.attributes.id === 'plugin-keep-demo');
  assert.equal(keep.checked, true);
  await el.button('Übernehmen').click();
  assert.match(el.textContent, /ABC \(P1\)/, 'the conflict names the person by short name');
  await el.button('Jetzt übernehmen').click();
  assert.deepEqual(calls.map((c) => [c[0], c[4]]), [['preview', undefined], ['import', true]]);
  assert.match(el.textContent, /1 Änderung/);
});

test('a choice made before the dataset arrives is kept', async () => {
  const { ctx } = setup({ changed: true });
  let resolve;
  ctx.dataset = () => new Promise((r) => { resolve = r; });
  const el = importFlow(ctx, 'demo', () => ({ month: '2027-01' }));
  const keep = el.all().find((e) => e.attributes.id === 'plugin-keep-demo');
  keep.checked = false;
  await Promise.all(keep.listeners.change.map((f) => f({})));
  resolve({ changedSinceImport: true, people: [] });
  await tick();
  assert.equal(keep.checked, false);
});

test('master data changed since the import: keep them or replace them, as on the Daten page', async () => {
  const fail = new ApiError(409, 'geändert', 'import.masterChanged', {});
  const { ctx, calls } = setup({ fail });
  answerQuestions(() => true);
  const el = importFlow(ctx, 'demo', () => ({ month: '2027-01' }));
  await tick();
  await el.button('Übernehmen').click();
  assert.ok(el.button('Änderungen behalten'));
  await el.button('Trotzdem übernehmen').click();
  assert.deepEqual(calls.map((c) => [c[0], c[3], c[4]]), [['import', false, false], ['import', true, false]]);
  assert.match(el.textContent, /Übernahme aus „Quelle“/);
});

test('what was entered by hand and would be replaced is named first; nothing is imported until it is confirmed', async () => {
  const { ctx, calls } = setup();
  const asks = [];
  const loss = new ApiError(409, 'ersetzt', 'import.lossAsk', { people: 2, areas: 0, absences: 3, wishes: 0, fixed: 0, previousDuties: 1, months: ['2027-01'] });
  ctx.api.pluginImport = async (id, req, replace, keep = false, ask = false) => {
    asks.push(ask);
    if (ask) throw loss;
    calls.push(['import', id, req, Boolean(replace), keep]);
    return { ...SUMMARY };
  };
  answerQuestions(() => true);
  const el = importFlow(ctx, 'demo', () => ({ month: '2027-01' }));
  await tick();
  await el.button('Übernehmen').click();
  assert.deepEqual(asks, [true]);
  assert.deepEqual(calls, [], 'nothing imported before the confirmation');
  assert.match(el.textContent, /Personen mit geändertem Namen oder Kürzel: 2/);
  assert.match(el.textContent, /Abwesenheiten: 3/);
  assert.match(el.textContent, /Dienste vom Vortag: 1/);
  assert.doesNotMatch(el.textContent, /Wünsche: /);
  await el.button('Trotzdem übernehmen').click();
  assert.deepEqual(asks, [true, false]);
  assert.deepEqual(calls.map((c) => c[0]), ['import']);
  assert.match(el.textContent, /Übernahme aus „Quelle“/);
});

test('an error shows with all its messages in a shared result region', async () => {
  const fail = new ApiError(400, 'Ungültig', 'import.invalid', {}, { errors: [{ code: 'x.one', error: 'Erster' }, { code: 'x.two', error: 'Zweiter' }] });
  const { ctx } = setup({ fail });
  answerQuestions(() => true);
  const result = document.createElement('div');
  const el = importFlow(ctx, 'demo', () => ({ month: '2027-01' }), { result, current: null });
  await el.button('Übernehmen').click();
  assert.equal(el.tagName, 'DIV');
  assert.match(result.textContent, /Ungültig.*Erster.*Zweiter/);
});

test('an error that names where to fix it (an address in the program) links there; another address is no link', async () => {
  const shown = (params) => {
    const result = document.createElement('div');
    const steps = importSteps(setup().ctx, result);
    return steps.errorAlert(new ApiError(409, 'Neu einlesen', 'plugin.demo.stale', params));
  };
  const link = shown({ href: '#/uebernehmen/demo/monat' }).all().find((e) => e.tagName === 'A');
  assert.equal(link?.getAttribute('href'), '#/uebernehmen/demo/monat');
  assert.equal(link.textContent, 'Zum Schritt, der das behebt');
  assert.equal(shown({ href: 'https://example.org' }).all().some((e) => e.tagName === 'A'), false);
  assert.equal(shown({}).all().some((e) => e.tagName === 'A'), false);
});

// the step Übernehmen of the guided flow: the button is the confirmation
function viaOf(ctx, req = { month: '2027-01' }) {
  return { run: (replace, keep) => ctx.api.pluginImport('demo', req, replace, keep), preview: () => ctx.api.pluginImportPreview('demo', req) };
}

test('step Übernehmen: one click imports, without a second question, and the button stays off afterwards', async () => {
  const { ctx, calls } = setup();
  let asked = 0;
  answerQuestions(() => { asked++; return true; });
  let done = null;
  const el = takeOverStep(ctx, { via: viaOf(ctx), onDone: (s) => { done = s; } });
  const run = el.button('Übernehmen');
  await run.click();
  assert.deepEqual([asked, calls], [0, [['import', 'demo', { month: '2027-01' }, false, false]]]);
  assert.match(el.textContent, /Übernahme aus „Quelle“/);
  assert.equal(done?.people, 3);
  assert.equal(run.disabled, true);
});

test('step Übernehmen keeping the changes: the preview shows below at once, the button imports keeping them', async () => {
  const { ctx, calls } = setup();
  const current = { changedSinceImport: true, people: [{ id: 'P1', shortName: 'ABC' }] };
  const el = takeOverStep(ctx, { via: viaOf(ctx), current });
  await tick();
  assert.match(el.textContent, /ABC \(P1\)/, 'the conflict of the preview names the person');
  assert.match(el.textContent, /Der Bedarf ändert sich in den Bereichen: AN, DR\./, 'the areas whose demand changes');
  await el.button('Übernehmen').click();
  assert.deepEqual(calls.map((c) => [c[0], c[4]]), [['preview', undefined], ['import', true]]);
  assert.match(el.textContent, /1 Änderung/);
});

test('step Übernehmen: master data changed since the import, the question with its buttons stays', async () => {
  const fail = new ApiError(409, 'geändert', 'import.masterChanged', {});
  const { ctx, calls } = setup({ fail });
  const el = takeOverStep(ctx, { via: viaOf(ctx) });
  await el.button('Übernehmen').click();
  assert.ok(el.button('Änderungen behalten'));
  await el.button('Trotzdem übernehmen').click();
  assert.deepEqual(calls.map((c) => [c[0], c[3], c[4]]), [['import', false, false], ['import', true, false]]);
});

test('step Übernehmen in the short form with blockers: the button is off until "Trotzdem übernehmen" is ticked', async () => {
  const { ctx, calls } = setup();
  const el = takeOverStep(ctx, { via: viaOf(ctx), blockers: [{ text: 'Kein Bedarf' }] });
  const run = el.button('Übernehmen');
  const anyway = el.all().find((e) => e.attributes.id === 'take-over-anyway-take');
  assert.equal(run.disabled, true);
  anyway.checked = true;
  await Promise.all(anyway.listeners.change.map((f) => f({})));
  assert.equal(run.disabled, false);
  await run.click();
  assert.equal(calls.length, 1);
  // after the import the tick does not switch the button on again
  anyway.checked = false;
  await Promise.all(anyway.listeners.change.map((f) => f({})));
  anyway.checked = true;
  await Promise.all(anyway.listeners.change.map((f) => f({})));
  assert.equal(run.disabled, true);
});

test('step Übernehmen without blockers has no "Trotzdem übernehmen"', () => {
  const { ctx } = setup();
  const el = takeOverStep(ctx, { via: viaOf(ctx) });
  assert.equal(el.all().find((e) => e.attributes.id === 'take-over-anyway-take'), undefined);
});

test('step Übernehmen keeping the changes: the button waits for the preview and stays off when it fails', async () => {
  const { ctx, calls } = setup();
  let release;
  const via = { ...viaOf(ctx), preview: () => new Promise((r) => { release = r; }) };
  const el = takeOverStep(ctx, { via, current: { changedSinceImport: true, people: [] } });
  const run = el.button('Übernehmen');
  assert.equal(run.disabled, true, 'off while the preview loads');
  release({ changed: false, kept: 0, conflicts: [], notes: [] });
  await tick();
  assert.equal(run.disabled, false);
  const failing = takeOverStep(ctx, { via: { ...viaOf(ctx), preview: async () => { throw new Error('kaputt'); } }, current: { changedSinceImport: true, people: [] } });
  await tick();
  assert.equal(failing.button('Übernehmen').disabled, true);
  assert.deepEqual(calls, []);
});

test('step Übernehmen: an import from the question about changed master data also ends the step', async () => {
  const fail = new ApiError(409, 'geändert', 'import.masterChanged', {});
  const { ctx } = setup({ fail });
  let done = 0;
  const el = takeOverStep(ctx, { via: viaOf(ctx), onDone: () => { done++; } });
  const run = el.button('Übernehmen');
  await run.click();
  await el.button('Trotzdem übernehmen').click();
  assert.equal(done, 1);
  assert.equal(run.disabled, true);
});

test('step Übernehmen: while an import runs, nothing that imports or changes the choice is usable', async () => {
  const { ctx, calls } = setup();
  let release;
  const slow = { ...viaOf(ctx), run: (replace, keep) => { calls.push(['import', replace, keep]); return new Promise((r) => { release = r; }); } };
  const el = takeOverStep(ctx, { via: slow, blockers: [{ text: 'Kein Bedarf' }] });
  const run = el.button('Übernehmen');
  const keep = el.all().find((e) => e.attributes.id === 'take-over-keep');
  const anyway = el.all().find((e) => e.attributes.id === 'take-over-anyway-take');
  anyway.checked = true;
  await Promise.all(anyway.listeners.change.map((f) => f({})));
  const clicked = run.click();
  await tick();
  assert.deepEqual([run.disabled, keep.disabled, anyway.disabled], [true, true, true], 'all locked while the import runs');
  // the choices cannot unlock the button meanwhile
  anyway.checked = false;
  await Promise.all(anyway.listeners.change.map((f) => f({})));
  anyway.checked = true;
  await Promise.all(anyway.listeners.change.map((f) => f({})));
  assert.equal(run.disabled, true);
  release({ people: 3, shifts: 2, months: ['2027-01'], kept: 0 });
  await clicked;
  assert.equal(calls.length, 1);
});

test('step Übernehmen: while "Trotzdem übernehmen" of the question runs, the other buttons are locked', async () => {
  const fail = new ApiError(409, 'geändert', 'import.masterChanged', {});
  const { ctx } = setup({ fail });
  let release = null;
  const via = viaOf(ctx);
  const slow = { ...via, run: (replace, keep) => (replace ? new Promise((r) => { release = r; }) : via.run(replace, keep)) };
  const el = takeOverStep(ctx, { via: slow });
  const run = el.button('Übernehmen');
  await run.click();
  const replace = el.button('Trotzdem übernehmen').click();
  await tick();
  assert.deepEqual([run.disabled, el.button('Änderungen behalten').disabled,
    el.all().find((e) => e.attributes.id === 'take-over-keep').disabled], [true, true, true]);
  release({ people: 3, shifts: 2, months: ['2027-01'], kept: 0 });
  await replace;
});

test('a button made locked and unlocked by its form later is usable again after a failed try', async () => {
  const { ctx } = setup();
  const steps = importSteps(ctx, document.createElement('div'));
  const take = steps.button('Übernehmen', async () => { throw new Error('nein'); }, true, true);
  take.disabled = false;
  await take.click().catch(() => {});
  assert.equal(take.disabled, false);
});

test('a corrections file loaded or removed in the fold: the preview shown is asked again, the question shown before goes', async () => {
  const listeners = {};
  const saved = globalThis.document;
  globalThis.document = { ...saved, addEventListener: (type, fn) => { (listeners[type] ??= []).push(fn); } };
  const connected = Object.getOwnPropertyDescriptor(FakeElement.prototype, 'isConnected');
  Object.defineProperty(FakeElement.prototype, 'isConnected', { configurable: true, get: () => true });
  globalThis.location = { hash: '#/uebernehmen/xx/uebernehmen' };
  try {
    const { ctx, calls } = setup();
    const current = { changedSinceImport: true, people: [] };
    const el = takeOverStep(ctx, { via: viaOf(ctx), current, corrections: true });
    await tick();
    assert.equal(calls.filter((c) => c[0] === 'preview').length, 1);
    await Promise.all((listeners['corrections-changed'] ?? []).map((f) => f()));
    await tick();
    assert.equal(calls.filter((c) => c[0] === 'preview').length, 2, 'the preview follows the corrections now in effect');
    // a source that leads elsewhere on the same event (its read no longer holds): no preview with the old read
    await Promise.all([...(listeners['corrections-changed'] ?? []).map((f) => f()), (async () => { location.hash = '#/uebernehmen/xx/monat'; })()]);
    await tick();
    assert.equal(calls.filter((c) => c[0] === 'preview').length, 2, 'the page was left: nothing asked');
    // the import through a plugin's own page: the preview with its confirmation goes
    const flow = importFlow(ctx, 'xx', () => ({ month: '2027-01' }), { current });
    await flow.button('Übernehmen').click();
    assert.ok(flow.button('Jetzt übernehmen'), 'the preview with its confirmation is shown');
    await Promise.all((listeners['corrections-changed'] ?? []).map((f) => f()));
    await tick();
    assert.equal(flow.button('Jetzt übernehmen'), undefined);
    assert.ok(el.button('Übernehmen'));
  } finally {
    delete globalThis.location;
    globalThis.document = saved;
    if (connected) Object.defineProperty(FakeElement.prototype, 'isConnected', connected);
    else delete FakeElement.prototype.isConnected;
  }
});
