// openAndFocus (lib/disclosure.js): a fold opens with a transition, its content takes the focus only a frame or two
// later; tried on each frame for a while, and never taken from where the user went meanwhile.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { openAndFocus } from '../src/lib/disclosure.js';

/** A document whose element el can take the focus from the given frame on; frames run when flushed. */
function setup({ from = 2 } = {}) {
  const frames = [];
  let frame = 0;
  const body = { tagName: 'BODY', matches: () => false };
  const listeners = {};
  globalThis.document = { body, activeElement: body,
    addEventListener: (type, fn) => { listeners[type] = fn; }, removeEventListener: (type) => { delete listeners[type]; },
    fire: (type) => listeners[type]?.() };
  globalThis.requestAnimationFrame = (fn) => frames.push(fn);
  const el = { tagName: 'INPUT', isConnected: true, matches: () => false, focus() { if (frame >= from) document.activeElement = el; } };
  const fold = { open: false };
  const flush = (n) => { for (let i = 0; i < n && frames.length; i++) { frame++; frames.shift()(); } };
  return { el, fold, flush, frames };
}

test('openAndFocus opens the fold and focuses the element once it can take the focus', () => {
  const { el, fold, flush } = setup({ from: 2 });
  openAndFocus(fold, el);
  assert.equal(fold.open, true);
  assert.notEqual(document.activeElement, el, 'not yet right after opening');
  flush(5);
  assert.equal(document.activeElement, el);
});

test('openAndFocus keeps the focus where the user went meanwhile', () => {
  const { el, fold, flush } = setup({ from: 2 });
  openAndFocus(fold, el);
  const other = { tagName: 'BUTTON', matches: () => false };
  document.activeElement = other;
  flush(5);
  assert.equal(document.activeElement, other);
});

test('openAndFocus gives up after a while', () => {
  const { el, fold, flush, frames } = setup({ from: Infinity });
  const now = Date.now;
  let t = 0;
  Date.now = () => t;
  try {
    openAndFocus(fold, el);
    for (let i = 0; i < 200 && frames.length; i++) { t += 16; flush(1); }
    assert.equal(frames.length, 0, 'no more tries after about a second');
    assert.ok(t <= 1100, `stopped at ${t} ms`);
  } finally {
    Date.now = now;
  }
});

test('openAndFocus stops after the user clicked or typed, also when the focus went back to the page', () => {
  for (const type of ['pointerdown', 'keydown']) {
    const { el, fold, flush, frames } = setup({ from: 2 });
    openAndFocus(fold, el);
    document.fire(type);
    flush(5);
    assert.equal(document.activeElement, document.body, type);
    assert.equal(frames.length, 0, `${type}: no more tries`);
  }
});
