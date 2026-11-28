import { test } from 'node:test';
import assert from 'node:assert/strict';
import { ApiError } from '../src/lib/api.js';
import { toastDuration } from '../src/lib/dom.js';
import { createUndo } from '../src/lib/undo.js';

function setup() {
  const shown = [];
  let reloads = 0;
  const undo = createUndo({ notify: (message, opts = {}) => shown.push({ message, ...opts }), reload: () => { reloads++; } });
  return { undo, shown, reloads: () => reloads };
}

test('undo: keep shows the message with "Rückgängig", run sends the inverse once', async () => {
  const { undo, shown } = setup();
  let calls = 0;
  undo.keep('Abwesenheit eingetragen', async () => { calls++; });
  assert.equal(shown[0].message, 'Abwesenheit eingetragen');
  assert.equal(shown[0].action.label, 'Rückgängig');
  assert.equal(undo.pending(), true);
  shown[0].action.onclick();
  await new Promise((r) => setTimeout(r, 0));
  assert.equal(calls, 1);
  assert.equal(shown.at(-1).message, 'Rückgängig gemacht');
  assert.equal(undo.pending(), false);
  // once only
  assert.equal(await undo.run(), false);
  assert.equal(calls, 1);
});

test('undo: one level, the newer change replaces the kept one; clear forgets it', async () => {
  const { undo } = setup();
  const done = [];
  undo.keep('a', async () => done.push('a'));
  undo.keep('b', async () => done.push('b'));
  assert.equal(await undo.run(), true);
  assert.deepEqual(done, ['b']);
  undo.keep('c', async () => done.push('c'));
  undo.clear();
  assert.equal(await undo.run(), false);
  assert.deepEqual(done, ['b']);
});

test('undo: a conflict (409) overwrites nothing, reloads and says the undo is no longer possible', async () => {
  const { undo, shown, reloads } = setup();
  undo.keep('x', async () => { throw new ApiError(409, 'geändert', 'period.conflict'); });
  assert.equal(await undo.run(), false);
  assert.equal(reloads(), 1);
  assert.deepEqual(shown.at(-1), { message: 'Rückgängig ist nicht mehr möglich: inzwischen wurde etwas geändert. Die Seite zeigt jetzt den aktuellen Stand.', error: true });
  // other errors as they are, without a reload
  undo.keep('y', async () => { throw new ApiError(400, 'Ungültig'); });
  assert.equal(await undo.run(), false);
  assert.equal(reloads(), 1);
  assert.deepEqual(shown.at(-1), { message: 'Ungültig', error: true });
});

test('a toast with an action stays longer than a plain one', () => {
  assert.equal(toastDuration(false, { label: 'Rückgängig', onclick() {} }), 10000);
  assert.equal(toastDuration(true, { label: 'Rückgängig', onclick() {} }), null);
});
