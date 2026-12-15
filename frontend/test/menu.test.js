// The menu button (lib/menu.js) on a few fake DOM nodes: opening, the items asked anew each time, closing by an item
// before its action, by Escape and by a click outside, and the arrow keys.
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
    Object.assign(this, { tagName: tag.toUpperCase(), children: [], attributes: {}, listeners: {}, className: '', disabled: false, hidden: false, parent: null });
  }
  setAttribute(k, v) { this.attributes[k] = String(v); }
  getAttribute(k) { return this.attributes[k] ?? null; }
  addEventListener(type, fn) { (this.listeners[type] ??= []).push(fn); }
  append(...items) {
    for (const c of items) {
      const node = c instanceof FakeNode ? c : new FakeText(String(c));
      node.parent = this;
      this.children.push(node);
    }
  }
  replaceChildren(...items) { this.children = []; this.append(...items); }
  get textContent() { return this.children.map((c) => c.textContent).join(''); }
  all() { return this.children.flatMap((c) => (c instanceof FakeElement ? [c, ...c.all()] : [])); }
  // only the selectors the menu uses
  querySelectorAll(sel) { return this.all().filter((e) => e.tagName === 'BUTTON' && (sel !== 'button:not(:disabled)' || !e.disabled)); }
  querySelector(sel) { return this.querySelectorAll(sel)[0] ?? null; }
  contains(el) { for (let e = el; e; e = e.parent) if (e === this) return true; return false; }
  closest(sel) { for (let e = this; e; e = e.parent) if (e.tagName === sel.toUpperCase()) return e; return null; }
  focus() { document.activeElement = this; }
  fire(type, event = {}) { for (const f of this.listeners[type] ?? []) f({ target: this, preventDefault() {}, ...event }); }
}
const docListeners = {};
globalThis.Node = FakeNode;
globalThis.document = { createElement: (tag) => new FakeElement(tag), activeElement: null,
  addEventListener: (type, fn) => { docListeners[type] = fn; }, removeEventListener: (type) => { delete docListeners[type]; } };

const { menuButton } = await import('../src/lib/menu.js');
const { h } = await import('../src/lib/dom.js');

/** A menu with two items, the second one off; ran: the actions run, asked: how often the items were made. */
function menu() {
  const ran = [];
  let asked = 0;
  const box = menuButton('Plan', 'plan-menu', () => {
    asked++;
    return [h('button', { type: 'button', onclick: () => ran.push('pin') }, 'Plan fixieren'),
      h('button', { type: 'button', disabled: true, onclick: () => ran.push('unpin') }, 'Fixierungen lösen')];
  });
  const [toggle, list] = box.children;
  return { box, toggle, list, ran, asked: () => asked };
}

test('the button opens the list with the items made now, the first usable one focused', () => {
  const { toggle, list, asked } = menu();
  assert.equal(list.hidden, true);
  assert.equal(toggle.getAttribute('aria-controls'), 'plan-menu');
  toggle.fire('click');
  assert.equal(list.hidden, false);
  assert.equal(toggle.getAttribute('aria-expanded'), 'true');
  assert.equal(asked(), 1);
  assert.deepEqual(list.all().filter((e) => e.tagName === 'BUTTON').map((b) => b.textContent), ['Plan fixieren', 'Fixierungen lösen']);
  assert.equal(document.activeElement.textContent, 'Plan fixieren');
  toggle.fire('click');
  assert.equal(list.hidden, true, 'a second click closes it');
  toggle.fire('click');
  assert.equal(asked(), 2, 'the items are made anew at every opening');
});

test('an item closes the list and gives the focus back to the button before its action', () => {
  const { toggle, list, ran } = menu();
  toggle.fire('click');
  const item = list.querySelector('button:not(:disabled)');
  list.fire('click', { target: item });
  assert.equal(list.hidden, true);
  assert.equal(document.activeElement, toggle);
  item.fire('click');
  assert.deepEqual(ran, ['pin']);
});

test('Escape and a click outside close it; the arrow keys skip a disabled item', () => {
  const { box, toggle, list } = menu();
  toggle.fire('click');
  box.fire('keydown', { key: 'ArrowDown' });
  assert.equal(document.activeElement.textContent, 'Plan fixieren', 'the only usable item stays focused');
  box.fire('keydown', { key: 'Escape' });
  assert.equal(list.hidden, true);
  assert.equal(document.activeElement, toggle);
  toggle.fire('click');
  docListeners.click({ target: new FakeElement('main') });
  assert.equal(list.hidden, true, 'a click outside closes it');
  assert.equal(docListeners.click, undefined, 'and stops listening');
});
