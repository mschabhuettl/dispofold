// The page Für Fachleute (views/experts.js) on a few fake DOM nodes: the parts of the extensions first, then Planung
// and Dateien; an unknown part leads to the first; a clash of two extensions leaves the core's parts and says so.
import { test } from 'node:test';
import assert from 'node:assert/strict';

class FakeNode {}
class FakeText extends FakeNode {
  constructor(data) { super(); this.data = data; }
  get textContent() { return this.data; }
}
class FakeElement extends FakeNode {
  constructor(tag) {
    super();
    Object.assign(this, { tagName: tag.toUpperCase(), children: [], attributes: {}, listeners: {}, style: {}, className: '', isConnected: true });
  }
  setAttribute(k, v) { this.attributes[k] = String(v); }
  getAttribute(k) { return this.attributes[k] ?? null; }
  addEventListener(type, fn) { (this.listeners[type] ??= []).push(fn); }
  append(...items) { for (const c of items) this.children.push(c instanceof FakeNode ? c : new FakeText(String(c))); }
  replaceChildren(...items) { this.children = []; this.append(...items); }
  get textContent() { return this.children.map((c) => c.textContent).join(''); }
  all() { return this.children.flatMap((c) => (c instanceof FakeElement ? [c, ...c.all()] : [])); }
}
const replaced = [];
globalThis.Node = FakeNode;
globalThis.document = { createElement: (tag) => new FakeElement(tag), addEventListener() {}, removeEventListener() {}, getElementById: () => null };
globalThis.history = { replaceState: (_s, _t, url) => replaced.push(url) };

const { render } = await import('../src/views/experts.js');

const drawn = [];
const extension = (id) => ({ id, label: 'nav.experts', section: null, plugin: 'x', render: (root, _ctx, params) => { drawn.push([id, params]); } });
const page = async (ctx, params) => {
  const root = new FakeElement('div');
  await render(root, ctx, params);
  return root;
};
const links = (root) => root.all().filter((e) => e.tagName === 'A').map((a) => [a.attributes.href, a.attributes['aria-current'] ?? '']);

test('the parts of the extensions first, then Planung, Dateien and Sicherung; the chosen one drawn with the rest of the address', async () => {
  const root = await page({ expertSections: [extension('einlesen')], expertProblem: null }, ['einlesen', 'demand']);
  assert.deepEqual(links(root), [['#/fachleute/einlesen', 'page'], ['#/fachleute/planung', ''], ['#/fachleute/dateien', ''], ['#/fachleute/sicherung', '']]);
  assert.deepEqual(drawn.at(-1), ['einlesen', ['demand']]);
  // a condition never lands on the page as text (the DOM's append writes null as "null")
  assert.ok(!root.children.some((c) => c instanceof FakeText && /^(null|false|undefined)$/.test(c.data)), root.textContent);
});

test('an unknown or missing part leads to the first', async () => {
  replaced.length = 0;
  await page({ expertSections: [extension('einlesen')] }, ['gibt-es-nicht']);
  await page({ expertSections: [extension('einlesen')] }, []);
  assert.deepEqual(replaced, ['#/fachleute/einlesen', '#/fachleute/einlesen']);
});

test('a clash of two extensions: the core\'s parts stay, the page says why', async () => {
  const root = await page({ expertSections: [], expertProblem: 'Die Erweiterungen „Erste“ und „Zweite“ bringen beide den Teil „einlesen“ mit.' }, ['planung']);
  assert.deepEqual(links(root).map(([href]) => href), ['#/fachleute/planung', '#/fachleute/dateien', '#/fachleute/sicherung']);
  const alert = root.all().find((e) => e.attributes.role === 'alert');
  assert.ok(alert, 'no message on the page');
  assert.equal(alert.textContent, 'Die Erweiterungen „Erste“ und „Zweite“ bringen beide den Teil „einlesen“ mit.');
});
