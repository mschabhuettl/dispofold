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

test('undo: a conflict (409 period.conflict or absence.undoGone) overwrites nothing, reloads and says the undo is no longer possible', async () => {
  const { undo, shown, reloads } = setup();
  undo.keep('x', async () => { throw new ApiError(409, 'geändert', 'period.conflict'); });
  assert.equal(await undo.run(), false);
  assert.equal(reloads(), 1);
  assert.deepEqual(shown.at(-1), { message: 'Rückgängig ist nicht mehr möglich: inzwischen wurde etwas geändert. Die Seite zeigt jetzt den aktuellen Stand.', error: true });
  undo.keep('x', async () => { throw new ApiError(409, 'geändert', 'absence.undoGone'); });
  assert.equal(await undo.run(), false);
  assert.equal(reloads(), 2);
  assert.equal(shown.at(-1).message, 'Rückgängig ist nicht mehr möglich: inzwischen wurde etwas geändert. Die Seite zeigt jetzt den aktuellen Stand.');
  // other errors as they are, after a reload (the server may have refused only part of it); another 409 is no "gone"
  undo.keep('y', async () => { throw new ApiError(400, 'Ungültig'); });
  assert.equal(await undo.run(), false);
  assert.equal(reloads(), 3);
  assert.deepEqual(shown.at(-1), { message: 'Ungültig', error: true });
  undo.keep('z', async () => { throw new ApiError(409, 'Abgeschlossen', 'plan.closed'); });
  assert.equal(await undo.run(), false);
  assert.deepEqual(shown.at(-1), { message: 'Abgeschlossen', error: true });
  assert.equal(undo.pending(), false);
});

test('undo: while the month is being planned the undo stays, with the server\'s message and "Rückgängig" again', async () => {
  const { undo, shown, reloads } = setup();
  let solving = true;
  let calls = 0;
  undo.keep('x', async () => {
    calls++;
    if (solving) throw new ApiError(409, 'Für diesen Monat läuft gerade eine Planung', 'plan.solving');
  });
  assert.equal(await undo.run(), false);
  assert.equal(reloads(), 0);
  assert.equal(undo.pending(), true);
  assert.equal(shown.at(-1).message, 'Für diesen Monat läuft gerade eine Planung');
  assert.equal(shown.at(-1).error, true);
  assert.equal(shown.at(-1).action.label, 'Rückgängig');
  solving = false;
  shown.at(-1).action.onclick();
  await new Promise((r) => setTimeout(r, 0));
  assert.equal(calls, 2);
  assert.equal(shown.at(-1).message, 'Rückgängig gemacht');
  assert.equal(undo.pending(), false);

  // the page was left (clear) while the undo was on its way: it does not come back
  let refuse;
  undo.keep('y', () => new Promise((_, reject) => { refuse = reject; }));
  const running = undo.run();
  undo.clear();
  refuse(new ApiError(409, 'Für diesen Monat läuft gerade eine Planung', 'plan.solving'));
  assert.equal(await running, false);
  assert.equal(undo.pending(), false);
  assert.deepEqual(shown.at(-1), { message: 'Für diesen Monat läuft gerade eine Planung', error: true });
});

test('a toast with an action stays longer than a plain one', () => {
  assert.equal(toastDuration(false, { label: 'Rückgängig', onclick() {} }), 10000);
  assert.equal(toastDuration(true, { label: 'Rückgängig', onclick() {} }), null);
});
