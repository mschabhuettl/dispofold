import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync, readdirSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { ask } from '../src/lib/dom.js';

const root = join(dirname(fileURLToPath(import.meta.url)), '..', '..');

class FakeElement {
  constructor(tag) { Object.assign(this, { tag, children: [], attributes: {}, listeners: {}, returnValue: '', open: false }); }
  setAttribute(k, v) { this.attributes[k] = v; }
  addEventListener(type, fn) { (this.listeners[type] ??= []).push(fn); }
  append(...items) { this.children.push(...items); }
  all() { return this.children.flatMap((c) => (c instanceof FakeElement ? [c, ...c.all()] : [])); }
  text() { return this.children.map((c) => (c instanceof FakeElement ? c.text() : c)).join(''); }
  press(label) { this.all().find((e) => e.tag === 'button' && e.text() === label).listeners.click[0]({}); }
  focus() { document.activeElement = this; }
  showModal() { this.open = true; }
  close(value) {
    if (!this.open) return;
    this.open = false;
    if (value !== undefined) this.returnValue = value;
    for (const fn of this.listeners.close) fn({});
  }
  remove() { document.body.children = document.body.children.filter((c) => c !== this); }
}

const tick = () => new Promise((r) => setTimeout(r));

function page(t) {
  const saved = { document: globalThis.document, window: globalThis.window, Node: globalThis.Node };
  const listeners = new Set();
  globalThis.Node = FakeElement;
  globalThis.document = { createElement: (tag) => new FakeElement(tag), body: new FakeElement('body') };
  document.activeElement = document.body;
  globalThis.window = { addEventListener: (type, fn) => listeners.add(fn), removeEventListener: (type, fn) => listeners.delete(fn) };
  t.after(() => Object.assign(globalThis, saved));
  return { dialog: () => document.body.children[0], listeners };
}

test('a question resolves true for OK and false for Abbrechen and Esc, and leaves nothing behind', async (t) => {
  const { dialog, listeners } = page(t);
  for (const [answer, expected] of [[(d) => d.press('OK'), true], [(d) => d.press('Abbrechen'), false], [(d) => d.close(), false]]) {
    const button = new FakeElement('button');
    button.focus();
    const asked = ask('Person entfernen?');
    document.activeElement = document.body; // the button is locked while it asks
    assert.equal(dialog().open, true);
    assert.equal(dialog().children[0].text(), 'Person entfernen?');
    answer(dialog());
    assert.equal(await asked, expected);
    assert.equal(document.body.children.length, 0);
    assert.equal(listeners.size, 0);
    await tick();
    assert.equal(document.activeElement, button, 'the keyboard is back on the button');
  }
});

test('a key held down from the click that asked does not answer the question', async (t) => {
  const { dialog } = page(t);
  const asked = ask('Beenden?');
  let stopped = false;
  dialog().listeners.keydown[0]({ repeat: true, preventDefault: () => { stopped = true; } });
  assert.equal(stopped, true);
  let fresh = false;
  dialog().listeners.keydown[0]({ repeat: false, preventDefault: () => { fresh = true; } });
  assert.equal(fresh, false, 'the first press still works');
  dialog().close();
  await asked;
});

test('a page change while the question is open counts as Abbrechen', async (t) => {
  const { listeners } = page(t);
  const asked = ask('Person entfernen?');
  for (const fn of [...listeners]) fn({});
  assert.equal(await asked, false);
  await tick();
});

test('a question that may stay open closes on a page change only when the page is really left', async (t) => {
  const { dialog, listeners } = page(t);
  let leaves = false;
  const asked = ask('Übernehmen?', async () => leaves);
  for (const fn of [...listeners]) fn({});
  await tick();
  assert.equal(dialog()?.open, true, 'still asked: the page stays');
  leaves = true;
  for (const fn of [...listeners]) fn({});
  assert.equal(await asked, false);
  assert.equal(document.body.children.length, 0);
  assert.equal(listeners.size, 0);
  await tick();
});

test('the pages and the plugins never use confirm, alert or prompt: the program window does not show them', () => {
  const folders = ['frontend/src', ...readdirSync(join(root, 'plugins')).map((p) => `plugins/${p}/frontend`)];
  const files = folders.flatMap((f) => readdirSync(join(root, f), { recursive: true }).filter((n) => n.endsWith('.js')).map((n) => join(f, n)));
  assert.ok(files.length > 50, `${files.length} files`);
  const used = files.flatMap((f) => readFileSync(join(root, f), 'utf8').split('\n')
    .flatMap((line, i) => (/(^|[^\w.])(window\.|globalThis\.)?(confirm|alert|prompt)\(/.test(line) && !/^\s*(\/\/|\*|\/\*)/.test(line) ? [`${f}:${i + 1}`] : [])));
  assert.deepEqual(used, []);
});
