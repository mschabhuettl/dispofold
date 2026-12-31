// The page Daten übernehmen (views/take-over.js) with a made-up plugin source in steps, on a few fake DOM nodes.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { answerQuestions } from './answer-questions.js';

class FakeNode {}
class FakeText extends FakeNode {
  constructor(data) { super(); this.data = data; }
  get textContent() { return this.data; }
  all() { return []; }
}
class FakeElement extends FakeNode {
  constructor(tag) {
    super();
    Object.assign(this, { tagName: tag.toUpperCase(), children: [], attributes: {}, listeners: {}, style: {}, className: '', disabled: false, checked: false,
      isConnected: true });
  }
  setAttribute(k, v) { this.attributes[k] = String(v); }
  getAttribute(k) { return this.attributes[k] ?? null; }
  addEventListener(type, fn) { (this.listeners[type] ??= []).push(fn); }
  append(...items) { for (const c of items) this.children.push(c instanceof FakeNode ? c : new FakeText(String(c))); }
  replaceChildren(...items) { this.children = []; this.append(...items); }
  get textContent() { return this.children.map((c) => c.textContent).join(''); }
  set textContent(v) { this.children = [new FakeText(String(v))]; }
  all() { return this.children.flatMap((c) => (c instanceof FakeElement ? [c, ...c.all()] : [])); }
  byId(id) { return this.all().find((e) => (e.attributes.id ?? e.id) === id); }
  async fire(type, event = {}) { await Promise.all((this.listeners[type] ?? []).map((f) => f(event))); }
  focus() { globalThis.focused = this; document.activeElement = this; }
}
globalThis.Node = FakeNode;
globalThis.document = { createElement: (tag) => new FakeElement(tag), addEventListener() {}, removeEventListener() {}, getElementById: () => null };
let reloads = 0;
globalThis.location = { hash: '', reload: () => { reloads++; } };
const replaced = [];
globalThis.history = { replaceState: (_s, _t, url) => replaced.push(url) };
const store = new Map();
globalThis.localStorage = { getItem: (k) => store.get(k) ?? null, setItem: (k, v) => store.set(k, v) };

const { register } = await import('../src/lib/plugins.js');
const { render } = await import('../src/views/take-over.js');
const tick = () => new Promise((r) => setTimeout(r, 0));

/** A made-up plugin whose import source has two steps, a request and blockers. */
function plugin(id, { monthReady = true, blockers = [], setUp } = {}) {
  const drawn = [];
  const texts = { [`plugin.${id}.label`]: 'Altes Programm', [`plugin.${id}.ordner`]: 'Ordner', [`plugin.${id}.monat`]: 'Monat einlesen',
    [`plugin.${id}.missing`]: 'Zuerst den Monat einlesen.' };
  const p = register({ id, texts, importSource: {
    label: `plugin.${id}.label`,
    render() { drawn.push('single'); },
    steps: [
      { id: 'ordner', label: `plugin.${id}.ordner`, setup: true, ready: async () => true, render: (root) => { drawn.push('ordner'); root.append('Ordnerwahl'); } },
      { id: 'monat', label: `plugin.${id}.monat`, missing: `plugin.${id}.missing`, ready: async () => monthReady,
        render: (_root, _ctx, next) => { drawn.push('monat'); drawn.next = next; } },
    ],
    request: async () => ({ month: '2027-01' }),
    blockers: async () => (typeof blockers === 'function' ? blockers() : blockers),
    ...(setUp === undefined ? {} : { setUp: () => setUp }),
  } });
  return { p, drawn };
}

function ctxOf(plugins) {
  const calls = [];
  return { calls, ctx: { plugins, month: '2027-01', setMonth() {}, invalidateDataset() {}, dataset: async () => null,
    api: { pluginImport: async (...a) => { calls.push(a); return { source: 'x', people: 1, areas: 1, shifts: 1, months: [], warnings: [] }; },
      pluginImportPreview: async () => ({ changed: false, kept: 0, conflicts: [], notes: [] }),
      correctionsState: async () => ({ none: false, loaded: null }) } } };
}

const page = async (ctx, params) => {
  const root = document.createElement('div');
  await render(root, ctx, params);
  await tick();
  return root;
};
const barOf = (root) => root.byId('take-over-steps').children.map((li) => li.textContent);
/** Text a native append makes of null, false or a list (h() leaves them out, Element.append does not). */
const stray = (root) => /null|false|\[object|,\[/.test(root.textContent);

test('before the choice the step bar shows only the source', async () => {
  const { p } = plugin('aa');
  const root = await page(ctxOf([p]).ctx, ['quelle']);
  assert.deepEqual(barOf(root), ['1 Quelle']);
  assert.equal(root.byId('take-over-next').disabled, true);
  assert.equal(root.byId('take-over-missing').textContent, 'Zuerst eine Quelle wählen.');
  // chosen: the steps of that source, and Weiter on
  const radio = root.byId('source-aa');
  radio.checked = true;
  await radio.fire('change');
  assert.deepEqual(barOf(root), ['1 Quelle', '2 Ordner', '3 Monat einlesen', '4 Übernehmen']);
  assert.equal(root.byId('take-over-next').disabled, false);
});

test('a step not ready: Weiter off with the sentence of the source; a later step opens that one', async () => {
  const { p, drawn } = plugin('bb', { monthReady: false });
  const { ctx } = ctxOf([p]);
  replaced.length = 0;
  const root = await page(ctx, ['bb', 'uebernehmen']);
  assert.deepEqual(replaced, ['#/uebernehmen/bb/monat']);
  assert.ok(root.byId('take-over-first').textContent.includes('Monat einlesen'));
  assert.equal(root.byId('take-over-next').disabled, true);
  assert.equal(root.byId('take-over-missing').textContent, 'Zuerst den Monat einlesen.');
  assert.deepEqual([...drawn], ['monat']);
});

test('blockers: Weiter after the last step only with "Trotzdem weiter"; Übernehmen names them once more', async () => {
  const { p } = plugin('cc', { blockers: [{ text: 'Kein Mindestbedarf' }, { text: '1 Code ohne Regel' }] });
  const { ctx, calls } = ctxOf([p]);
  replaced.length = 0;
  const blocked = await page(ctx, ['cc', 'uebernehmen']);
  assert.deepEqual(replaced, ['#/uebernehmen/cc/monat'], 'not passed over: Übernehmen is not open yet');
  assert.equal(blocked.byId('take-over-next').disabled, true);
  assert.ok(blocked.byId('take-over-missing').textContent.includes('Trotzdem weiter'));
  const anyway = blocked.byId('take-over-anyway');
  anyway.checked = true;
  await anyway.fire('change');
  await tick();
  assert.equal(blocked.byId('take-over-next').disabled, false);
  replaced.length = 0;
  const take = await page(ctx, ['cc', 'uebernehmen']);
  assert.deepEqual(replaced, []);
  assert.equal(take.byId('take-over-skipped').textContent, 'Übergangen: Kein Mindestbedarf; 1 Code ohne Regel.');
  // the request of the source goes to the core's import
  await take.all().find((e) => e.tagName === 'BUTTON' && e.textContent === 'Übernehmen').fire('click');
  assert.deepEqual(calls[0].slice(0, 2), ['cc', { month: '2027-01' }]);
});

test('without blockers there is no "Trotzdem weiter" and no line of passed blockers', async () => {
  const { p } = plugin('dd');
  const { ctx } = ctxOf([p]);
  const last = await page(ctx, ['dd', 'monat']);
  assert.equal(last.all().find((e) => e.children.includes(last.byId('take-over-anyway'))).hidden, true, 'no tick without blockers');
  assert.equal(stray(last), false, last.textContent);
  assert.equal(last.byId('take-over-next').disabled, false);
  const take = await page(ctx, ['dd', 'uebernehmen']);
  assert.equal(take.byId('take-over-skipped'), undefined);
  assert.equal(stray(take), false, take.textContent);
});

test('set up: the short form with the setup in one line, the other steps and Übernehmen below', async () => {
  const { p, drawn } = plugin('ee', { setUp: true });
  const { ctx } = ctxOf([p]);
  const root = await page(ctx, ['ee']);
  assert.equal(root.byId('take-over-steps'), undefined, 'no step bar');
  assert.equal(stray(root), false, root.textContent);
  const line = root.byId('take-over-setup');
  assert.ok(line.textContent.startsWith('Einrichtung: Ordner ✓'), line.textContent);
  assert.equal(line.all().find((e) => e.tagName === 'A').attributes.href, '#/uebernehmen/ee/ordner');
  assert.deepEqual([...drawn], ['monat'], 'only the steps after the setup');
  const run = root.all().find((e) => e.tagName === 'BUTTON' && e.textContent === 'Übernehmen');
  assert.equal(run.disabled, false);
  assert.equal(root.byId('take-over-anyway-take'), undefined);
  // a step named: the flow, not the short form
  assert.ok((await page(ctx, ['ee', 'ordner'])).byId('take-over-steps'));
});

test('short form with blockers: "Trotzdem übernehmen" next to the button; a step not ready: no Übernehmen yet', async () => {
  const { p } = plugin('ff', { setUp: true, blockers: [{ text: 'Kein Mindestbedarf' }] });
  const root = await page(ctxOf([p]).ctx, ['ff']);
  assert.equal(root.all().find((e) => e.tagName === 'BUTTON' && e.textContent === 'Übernehmen').disabled, true);
  assert.ok(root.byId('take-over-anyway-take'));
  const { p: q } = plugin('gg', { setUp: true, monthReady: false });
  const open = await page(ctxOf([q]).ctx, ['gg']);
  assert.equal(open.all().find((e) => e.tagName === 'BUTTON' && e.textContent === 'Übernehmen'), undefined);
  assert.equal(open.byId('take-over-missing').textContent, 'Zuerst den Monat einlesen.');
});

test('not set up: the flow at its first open step', async () => {
  const { p } = plugin('hh', { setUp: false, monthReady: false });
  const root = await page(ctxOf([p]).ctx, ['hh']);
  assert.ok(root.byId('take-over-steps'));
  assert.equal(root.all().find((e) => e.attributes['aria-current'] === 'step').textContent, '3 Monat einlesen');
});

test('a plugin with an import source that is off: offered in step 1, switched on at Weiter after the question', async () => {
  const { p } = plugin('ii');
  const { ctx } = ctxOf([]);
  const switched = [];
  ctx.importSourcesOff = [p];
  ctx.api.setExtension = async (id, on) => { switched.push([id, on]); return {}; };
  const root = await page(ctx, ['quelle']);
  const radio = root.byId('source-ii');
  assert.ok(root.byId('take-over-sources').textContent.includes('Altes Programm (eine Erweiterung, wird beim Weiter eingeschaltet)'));
  radio.checked = true;
  await radio.fire('change');
  assert.equal(root.byId('take-over-steps').all().filter((e) => e.tagName === 'A').length, 0, 'no step of a plugin still off is a link');
  answerQuestions(() => false);
  await root.byId('take-over-next').fire('click');
  assert.deepEqual([switched, reloads], [[], 0]);
  answerQuestions(() => true);
  replaced.length = 0;
  await root.byId('take-over-next').fire('click');
  assert.deepEqual([switched, replaced, reloads], [[['ii', true]], ['#/uebernehmen/ii'], 1]);
});

test('opened without a step: the address names the step shown, so the browser\'s Zurück leads back to it', async () => {
  const { p } = plugin('jj', { monthReady: false });
  replaced.length = 0;
  await page(ctxOf([p]).ctx, ['jj']);
  assert.deepEqual(replaced, ['#/uebernehmen/jj/monat']);
});

test('blockers that cannot be read block too; blockers read again when the last step says it is done anew', async () => {
  const { p } = plugin('kk', { blockers: () => { throw new Error('Server weg'); } });
  const root = await page(ctxOf([p]).ctx, ['kk', 'monat']);
  assert.equal(root.byId('take-over-next').disabled, true);
  const labelOf = (r) => r.all().find((e) => e.children.includes(r.byId('take-over-anyway')));
  assert.equal(labelOf(root).hidden, false);
  let list = [];
  const { p: q, drawn } = plugin('ll', { blockers: () => list });
  const changing = await page(ctxOf([q]).ctx, ['ll', 'monat']);
  assert.equal(changing.byId('take-over-next').disabled, false);
  list = [{ text: 'Kein Mindestbedarf' }];
  await drawn.next();
  assert.equal(changing.byId('take-over-next').disabled, true);
  assert.equal(labelOf(changing).hidden, false);
});

test('a source that fails does not stop the page: its error, and the way back to the step Quelle', async () => {
  // a text key that is not there (past the check at registration), shown in step 1 among the others
  const { p: broken } = plugin('nn');
  broken.importSource.steps[0].label = 'plugin.nn.weg';
  const { p: fine } = plugin('oo');
  const choice = await page(ctxOf([broken, fine]).ctx, ['quelle']);
  assert.ok(choice.byId('source-oo'), 'the other sources stay');
  assert.equal(choice.byId('source-nn').disabled, true);
  const named = await page(ctxOf([broken, fine]).ctx, ['nn']);
  assert.match(named.byId('take-over-failed').textContent, /plugin\.nn\.weg/);
  assert.equal(named.byId('take-over-failed').all().find((e) => e.tagName === 'A').attributes.href, '#/uebernehmen/quelle');
  // a request that throws: the step Übernehmen says so
  const { p: req } = plugin('pp');
  req.importSource.request = async () => { throw new Error('Ordner weg'); };
  const take = await page(ctxOf([req]).ctx, ['pp', 'uebernehmen']);
  assert.match(take.byId('take-over-failed').textContent, /Ordner weg/);
  // a step that cannot draw itself
  const { p: draw } = plugin('qq');
  draw.importSource.steps[1].render = () => { throw new Error('kaputt'); };
  const step = await page(ctxOf([draw]).ctx, ['qq', 'monat']);
  assert.match(step.byId('take-over-failed').textContent, /kaputt/);
  assert.equal(step.byId('take-over-next'), undefined, 'no Weiter past a step that failed');
});

const dataset = (people) => ({ format: 'dispofold/dataset', version: 2, people: Array.from({ length: people }, (_, i) => ({ id: `P${i}` })),
  areas: [], shifts: [], periods: [{ month: '2027-01' }] });
const fileOf = (name, d, wait = null) => ({ name, text: async () => { if (wait) await wait; return JSON.stringify(d); } });
/** Chooses files in the step Datei laden: the input fires change for each. */
async function choose(root, ...files) {
  const input = root.byId('dataset-file');
  const fired = files.map((f) => { input.files = [f]; return input.fire('change'); });
  return Promise.all(fired);
}
const until = async (ok) => { for (let i = 0; i < 50 && !ok(); i++) await tick(); };

test('a file loaded is named in the steps Ergebnis and Übernehmen, and dropped when the page is left', async () => {
  const { ctx } = ctxOf([]);
  location.hash = '#/uebernehmen/datei/laden';
  const load = document.createElement('div');
  await render(load, ctx, ['datei', 'laden']);
  await choose(load, fileOf('januar.json', dataset(3)));
  const result = await page(ctx, ['datei', 'ergebnis']);
  assert.match(result.byId('dataset-result').textContent, /januar\.json/);
  const take = document.createElement('div');
  location.hash = '#/uebernehmen/datei/uebernehmen';
  const leave = await render(take, ctx, ['datei', 'uebernehmen']);
  assert.match(take.byId('take-over-what').textContent, /januar\.json/);
  // a step of the flow keeps it; another page drops it
  location.hash = '#/uebernehmen/datei/ergebnis';
  leave();
  assert.ok((await page(ctx, ['datei', 'ergebnis'])).byId('dataset-result'));
  location.hash = '#/plan';
  leave();
  replaced.length = 0;
  location.hash = '#/uebernehmen/datei/uebernehmen';
  const back = await page(ctx, ['datei', 'uebernehmen']);
  assert.equal(back.byId('dataset-file') !== undefined, true, 'back at Datei laden, nothing loaded');
});

test('a second file chosen before the first is read: the second one counts, with its own name', async () => {
  const { ctx } = ctxOf([]);
  location.hash = '#/plan';
  (await render(document.createElement('div'), ctx, ['datei', 'laden']))?.();
  location.hash = '#/uebernehmen/datei/laden';
  const load = document.createElement('div');
  await render(load, ctx, ['datei', 'laden']);
  let release;
  const slow = new Promise((r) => { release = r; });
  const both = choose(load, fileOf('erste.json', dataset(1), slow), fileOf('zweite.json', dataset(2)));
  await until(() => /zweite/.test(load.byId('dataset-read').textContent));
  release();
  await both;
  await tick();
  assert.match(load.byId('dataset-read').textContent, /zweite\.json mit 2 Personen/);
  assert.match((await page(ctx, ['datei', 'ergebnis'])).byId('dataset-result').textContent, /2 Personen.*zweite\.json|zweite\.json.*2 Personen/);
});

test('short form: a step that cannot draw itself leaves no Übernehmen', async () => {
  const { p } = plugin('rr', { setUp: true });
  p.importSource.steps[1].render = () => { throw new Error('kaputt'); };
  const root = await page(ctxOf([p]).ctx, ['rr']);
  assert.match(root.byId('take-over-failed').textContent, /kaputt/);
  assert.equal(root.all().find((e) => e.tagName === 'BUTTON' && e.textContent === 'Übernehmen'), undefined);
});

test('the blockers are shown before their tick: texts, a link where they give one, also in the short form', async () => {
  const list = [{ text: 'Kein Mindestbedarf', href: '#/stammdaten' }, { text: 'Prüfung fehlgeschlagen', href: 'javascript:alert(1)' }];
  const { p } = plugin('ss', { blockers: list });
  const last = await page(ctxOf([p]).ctx, ['ss', 'monat']);
  const shown = last.byId('take-over-blockers');
  assert.ok(shown && !shown.hidden, 'the list is there');
  assert.match(shown.textContent, /Kein Mindestbedarf.*Prüfung fehlgeschlagen/);
  const links = shown.all().filter((e) => e.tagName === 'A');
  assert.deepEqual(links.map((a) => a.attributes.href), ['#/stammdaten'], 'only an address inside the program is a link');
  const nav = last.byId('take-over-nav').all();
  assert.ok(nav.indexOf(shown) < nav.indexOf(last.byId('take-over-anyway')), 'before the tick');
  const { p: q } = plugin('tt', { setUp: true, blockers: list });
  const short = await page(ctxOf([q]).ctx, ['tt']);
  assert.match(short.byId('take-over-blockers').textContent, /Kein Mindestbedarf/);
  const { p: none } = plugin('uu');
  const clear = await page(ctxOf([none]).ctx, ['uu', 'monat']);
  assert.ok(!clear.byId('take-over-blockers') || clear.byId('take-over-blockers').hidden);
});

/** ready() answering from a list: a promise to hold an answer back, or a value. */
function answers(p, list) {
  p.importSource.steps[1].ready = () => (list.length > 1 ? list.shift() : list[0]);
}

test('two next() one after the other: the later answer counts, also when the earlier one comes last', async () => {
  const runButton = (root) => root.all().find((e) => e.tagName === 'BUTTON' && e.textContent === 'Übernehmen');
  // the short form
  const { p, drawn } = plugin('vv', { setUp: true });
  let release;
  const held = new Promise((r) => { release = r; });
  answers(p, [true, held, true]);
  const root = await page(ctxOf([p]).ctx, ['vv']);
  const first = drawn.next();
  const second = drawn.next();
  await second;
  release(false);
  await first;
  await tick();
  assert.ok(runButton(root), 'Übernehmen from the later answer');
  // a step of the flow
  const { p: q, drawn: steps } = plugin('ww');
  let free;
  const later = new Promise((r) => { free = r; });
  answers(q, [true, true, later, true]);
  const flow = await page(ctxOf([q]).ctx, ['ww', 'monat']);
  const a = steps.next();
  const b = steps.next();
  await b;
  free(false);
  await a;
  await tick();
  assert.equal(flow.byId('take-over-next').disabled, false);
});

test('a step done after its page was left (an Einlesen still running) does not lead back into the flow', async () => {
  const { p, drawn } = plugin('xy');
  const root = await page(ctxOf([p]).ctx, ['xy', 'monat']);
  location.hash = '#/plan';
  for (const e of root.all()) e.isConnected = false;
  await drawn.next({ go: true });
  await tick();
  assert.equal(location.hash, '#/plan');
  // on the page: on to the next step
  const again = await page(ctxOf([p]).ctx, ['xy', 'monat']);
  assert.ok(again);
  await drawn.next({ go: true });
  await tick();
  assert.equal(location.hash, '#/uebernehmen/xy/uebernehmen');
});

test('opened without an address and nothing remembered: the address names the step Quelle, so Zurück from a source leads back to it', async () => {
  const { p } = plugin('xx');
  store.clear();
  replaced.length = 0;
  location.hash = '#/uebernehmen';
  const root = await page(ctxOf([p]).ctx, []);
  assert.ok(root.byId('take-over-sources'));
  assert.deepEqual(replaced, ['#/uebernehmen/quelle']);
});

test('Weiter names its reason for screen readers, the reason is read when it changes, and the focus moves to a new step', async () => {
  const { p } = plugin('yy', { monthReady: false });
  const { ctx } = ctxOf([p]);
  location.hash = '#/plan';
  globalThis.focused = null;
  const first = document.createElement('div');
  const leave = await render(first, ctx, ['yy', 'ordner']);
  assert.equal(globalThis.focused, null, 'coming from another page: the focus stays');
  location.hash = '#/uebernehmen/yy/monat';
  leave();
  const root = await page(ctx, ['yy', 'monat']);
  const weiter = root.byId('take-over-next');
  assert.equal(weiter.attributes['aria-describedby'], 'take-over-missing');
  assert.equal(root.byId('take-over-missing').attributes['aria-live'], 'polite');
  assert.equal(globalThis.focused?.tagName, 'H2', 'the heading of the new step has the focus');
  assert.equal(globalThis.focused.textContent, 'Monat einlesen');
});

test('the dataset file: a refused file opens nothing; a good one goes through Ergebnis to the import and is then dropped', async () => {
  const { ctx } = ctxOf([]);
  const imported = [];
  ctx.api.importDataset = async (data, replace, keep) => { imported.push([data.people.length, replace, keep]); return { source: 'x', people: 4, areas: 0, shifts: 0, months: [], warnings: [] }; };
  location.hash = '#/plan';
  (await render(document.createElement('div'), ctx, ['datei', 'laden']))();
  location.hash = '#/uebernehmen/datei/laden';
  const load = document.createElement('div');
  await render(load, ctx, ['datei', 'laden']);
  await choose(load, fileOf('plan.json', { ...dataset(1), format: 'dispofold/plan' }));
  assert.match(load.byId('dataset-read').textContent, /kein Datensatz/);
  assert.equal(load.byId('take-over-next').disabled, true);
  replaced.length = 0;
  await page(ctx, ['datei', 'ergebnis']);
  assert.deepEqual(replaced, ['#/uebernehmen/datei/laden'], 'nothing loaded: back at Datei laden');
  await choose(load, fileOf('gut.json', dataset(4)));
  await until(() => !load.byId('take-over-next').disabled);
  const result = await page(ctx, ['datei', 'ergebnis']);
  assert.match(result.byId('dataset-result').textContent, /4 Personen/);
  const take = await page(ctx, ['datei', 'uebernehmen']);
  await take.all().find((e) => e.tagName === 'BUTTON' && e.textContent === 'Übernehmen').fire('click');
  assert.deepEqual(imported, [[4, false, false]]);
  replaced.length = 0;
  await page(ctx, ['datei', 'ergebnis']);
  assert.deepEqual(replaced, ['#/uebernehmen/datei/laden'], 'imported: the file is gone');
});

test('a source of one step that gives its request: the core\'s Übernehmen below it is the confirmation, as for the file', async () => {
  const id = 'zz';
  const p = register({ id, texts: { [`plugin.${id}.label`]: 'Eine Seite' }, importSource: {
    label: `plugin.${id}.label`, render: () => () => ({ month: '2027-01' }) } });
  const { ctx, calls } = ctxOf([p]);
  let asked = 0;
  answerQuestions(() => { asked++; return true; });
  const root = await page(ctx, [id]);
  const run = root.all().find((e) => e.tagName === 'BUTTON' && e.attributes['data-import-run'] === id);
  await run.fire('click');
  await tick();
  assert.deepEqual([asked, calls.length], [0, 1]);
});

test('a tick while new blockers are asked for does not drop that question: Weiter waits for it', async () => {
  let release;
  const answers2 = [[{ text: 'A' }], new Promise((r) => { release = r; })];
  const { p, drawn } = plugin('ab', { blockers: () => (answers2.length > 1 ? answers2.shift() : answers2[0]) });
  const root = await page(ctxOf([p]).ctx, ['ab', 'monat']);
  const asking = drawn.next();
  await tick();
  const anyway = root.byId('take-over-anyway');
  anyway.checked = true;
  await anyway.fire('change');
  assert.equal(root.byId('take-over-next').disabled, true, 'off while the blockers are asked for');
  release([{ text: 'A' }, { text: 'B' }]);
  await asking;
  await tick();
  assert.equal(root.byId('take-over-next').disabled, true, 'the new blocker B is not passed over');
  assert.match(root.byId('take-over-blockers').textContent, /B/);
});

test('a step drawn later: its heading takes the focus once the page is drawn, not before', async () => {
  const { p } = plugin('ac');
  p.importSource.steps[1].render = async (root) => { await new Promise((r) => setTimeout(r, 30)); root.append('Monat'); };
  const { ctx } = ctxOf([p]);
  location.hash = '#/uebernehmen/ac/ordner';
  (await render(document.createElement('div'), ctx, ['ac', 'ordner']))();
  location.hash = '#/uebernehmen/ac/monat';
  globalThis.focused = null;
  const pending = render(document.createElement('div'), ctx, ['ac', 'monat']);
  await new Promise((r) => setTimeout(r, 10));
  assert.equal(globalThis.focused, null, 'not while the step still draws');
  await pending;
  await tick();
  assert.equal(globalThis.focused?.tagName, 'H2');
});

/** The api with the state of the corrections: none at all, or a file loaded and waiting. */
const withCorrections = (ctx, state) => Object.assign(ctx.api, { correctionsState: async () => state });

test('the step Übernehmen of a plugin source has the fold Korrekturdatei laden; the note opens it instead of leaving the page', async () => {
  const { p } = plugin('ce');
  const { ctx } = ctxOf([p]);
  withCorrections(ctx, { none: true, loaded: null });
  const take = await page(ctx, ['ce', 'uebernehmen']);
  const fold = take.byId('corrections-fold');
  assert.equal(fold?.tagName, 'DETAILS');
  assert.ok(!fold.open, 'closed until asked for');
  assert.match(fold.textContent, /Korrekturdatei laden/);
  assert.ok(fold.byId('corrections-file'), 'the file is picked in the fold');
  const link = take.all().find((e) => e.tagName === 'A' && e.textContent === 'Korrekturdatei laden');
  assert.ok(link, 'the note before the import is there');
  let prevented = false;
  globalThis.focused = null;
  await link.fire('click', { preventDefault: () => { prevented = true; } });
  assert.deepEqual([prevented, fold.open, globalThis.focused === fold.byId('corrections-file')], [true, true, true]);
});

test('the fold names a loaded file that waits for the import', async () => {
  const { p } = plugin('cf');
  const { ctx } = ctxOf([p]);
  withCorrections(ctx, { none: false, loaded: '2027-01-03T10:00:00Z', summary: { version: 2, people: 1, existing: 1, fields: {}, skipped: [], overridden: 0, replaced: 0 } });
  const take = await page(ctx, ['cf', 'uebernehmen']);
  await tick();
  assert.match(take.byId('corrections-fold').textContent, /geladen/);
});

test('a loaded file without a valid date: the fold says it waits, without "Invalid Date"', async () => {
  const { p } = plugin('ch');
  const { ctx } = ctxOf([p]);
  for (const loaded of ['kein Datum', true]) {
    withCorrections(ctx, { none: false, loaded, summary: { version: 2, people: 1, existing: 1, fields: {}, skipped: [], overridden: 0, replaced: 0 } });
    const take = await page(ctx, ['ch', 'uebernehmen']);
    await tick();
    const text = take.byId('corrections-fold').textContent;
    assert.match(text, /geladen, wartet auf die Übernahme/);
    assert.doesNotMatch(text, /Invalid Date/);
  }
});

test('a dataset with a resting shift (version 3) or demand for the day after (version 4) is read, version 5 is refused', async () => {
  for (const [version, read] of [[2, true], [3, true], [4, true], [5, false]]) {
    const { ctx } = ctxOf([]);
    const load = await page(ctx, ['datei', 'laden']);
    await choose(load, fileOf(`v${version}.json`, { ...dataset(1), version }));
    await until(() => new RegExp(`v${version}\\.json|Version ${version}`).test(load.textContent));
    assert.equal(load.byId('take-over-next').disabled, !read, `version ${version}`);
  }
});

test('a source of one step has the fold below its form too; the dataset file has neither fold nor note', async () => {
  const id = 'cg';
  const p = register({ id, texts: { [`plugin.${id}.label`]: 'Eine Seite' }, importSource: {
    label: `plugin.${id}.label`, render: () => () => ({ month: '2027-01' }) } });
  const { ctx } = ctxOf([p]);
  withCorrections(ctx, { none: true, loaded: null });
  const one = await page(ctx, [id]);
  assert.ok(one.byId('corrections-fold'));
  // a loaded corrections file acts on an import from an extension only
  const load = await page(ctx, ['datei', 'laden']);
  await choose(load, fileOf('gut.json', dataset(2)));
  await until(() => !load.byId('take-over-next').disabled);
  const take = await page(ctx, ['datei', 'uebernehmen']);
  assert.ok(take.byId('take-over-run'));
  assert.equal(take.byId('corrections-fold'), undefined);
  assert.equal(take.all().find((e) => e.tagName === 'A' && e.textContent === 'Korrekturdatei laden'), undefined);
});
