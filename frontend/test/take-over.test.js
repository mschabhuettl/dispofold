// The page Daten übernehmen (views/take-over.js) with a made-up plugin source in steps, on a few fake DOM nodes.
import { test } from 'node:test';
import assert from 'node:assert/strict';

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
  get textContent() { return this.children.map((c) => c.textContent).join(''); }
  set textContent(v) { this.children = [new FakeText(String(v))]; }
  all() { return this.children.flatMap((c) => (c instanceof FakeElement ? [c, ...c.all()] : [])); }
  byId(id) { return this.all().find((e) => (e.attributes.id ?? e.id) === id); }
  async fire(type) { await Promise.all((this.listeners[type] ?? []).map((f) => f({}))); }
}
globalThis.Node = FakeNode;
globalThis.document = { createElement: (tag) => new FakeElement(tag), addEventListener() {}, removeEventListener() {}, getElementById: () => null };
globalThis.location = { hash: '' };
const replaced = [];
globalThis.history = { replaceState: (_s, _t, url) => replaced.push(url) };
const store = new Map();
globalThis.localStorage = { getItem: (k) => store.get(k) ?? null, setItem: (k, v) => store.set(k, v) };

const { register } = await import('../src/lib/plugins.js');
const { render } = await import('../src/views/take-over.js');
const tick = () => new Promise((r) => setTimeout(r, 0));

/** A made-up plugin whose import source has two steps, a request and blockers. */
function plugin(id, { monthReady = true, blockers = [] } = {}) {
  const drawn = [];
  const texts = { [`plugin.${id}.label`]: 'Altes Programm', [`plugin.${id}.ordner`]: 'Ordner', [`plugin.${id}.monat`]: 'Monat einlesen',
    [`plugin.${id}.missing`]: 'Zuerst den Monat einlesen.' };
  const p = register({ id, texts, importSource: {
    label: `plugin.${id}.label`,
    render() { drawn.push('single'); },
    steps: [
      { id: 'ordner', label: `plugin.${id}.ordner`, setup: true, ready: async () => true, render: (root) => { drawn.push('ordner'); root.append('Ordnerwahl'); } },
      { id: 'monat', label: `plugin.${id}.monat`, missing: `plugin.${id}.missing`, ready: async () => monthReady, render: () => { drawn.push('monat'); } },
    ],
    request: async () => ({ month: '2027-01' }),
    blockers: async () => blockers,
  } });
  return { p, drawn };
}

function ctxOf(plugins) {
  const calls = [];
  return { calls, ctx: { plugins, month: '2027-01', setMonth() {}, invalidateDataset() {}, dataset: async () => null,
    api: { pluginImport: async (...a) => { calls.push(a); return { source: 'x', people: 1, areas: 1, shifts: 1, months: [], warnings: [] }; },
      pluginImportPreview: async () => ({ changed: false, kept: 0, conflicts: [], notes: [] }) } } };
}

const page = async (ctx, params) => {
  const root = document.createElement('div');
  await render(root, ctx, params);
  await tick();
  return root;
};
const barOf = (root) => root.byId('take-over-steps').children.map((li) => li.textContent);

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
  assert.deepEqual(drawn, ['monat']);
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
  assert.equal(last.byId('take-over-anyway'), undefined);
  assert.equal(last.byId('take-over-next').disabled, false);
  const take = await page(ctx, ['dd', 'uebernehmen']);
  assert.equal(take.byId('take-over-skipped'), undefined);
});
