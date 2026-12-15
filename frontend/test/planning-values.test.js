// The planning values of this browser (lib/planning-values.js): start value, time limit and move limit for "Planen",
// kept under one key; what is not set, broken or out of range is left to the server's default.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { KEY, browserStorage, planningList, readValues, resetValues, saveValues, startedText } from '../src/lib/planning-values.js';

const storage = (init = {}) => {
  const data = { ...init };
  return { getItem: (k) => (k in data ? data[k] : null), setItem: (k, v) => { data[k] = String(v); }, removeItem: (k) => { delete data[k]; }, data };
};

test('nothing stored: every value is the default', () => {
  assert.deepEqual(readValues(storage()), { seed: '', timeLimit: '', moveLimit: '' });
});

test('stored values are read back as the fields give them', () => {
  const s = storage();
  saveValues(s, { seed: '7', timeLimit: '60', moveLimit: '' });
  assert.deepEqual(JSON.parse(s.data[KEY]), { seed: 7, timeLimit: 60 });
  assert.deepEqual(readValues(s), { seed: '7', timeLimit: '60', moveLimit: '' });
});

test('broken or out of range values count as not set; nothing left removes the key', () => {
  assert.deepEqual(readValues(storage({ [KEY]: '{kaputt' })), { seed: '', timeLimit: '', moveLimit: '' });
  assert.deepEqual(readValues(storage({ [KEY]: JSON.stringify({ seed: -1, timeLimit: 2, moveLimit: 1.5 }) })), { seed: '', timeLimit: '', moveLimit: '' });
  assert.deepEqual(readValues(storage({ [KEY]: JSON.stringify({ seed: 0, timeLimit: 5, moveLimit: 1 }) })), { seed: '0', timeLimit: '5', moveLimit: '1' });
  const s = storage({ [KEY]: JSON.stringify({ seed: 3 }) });
  saveValues(s, { seed: 'x', timeLimit: '', moveLimit: '0' });
  assert.equal(s.data[KEY], undefined);
  const r = storage({ [KEY]: JSON.stringify({ seed: 3 }) });
  resetValues(r);
  assert.equal(r.data[KEY], undefined);
});

test('no storage (blocked): defaults, and saving does not throw', () => {
  const blocked = { getItem: () => { throw new Error('blocked'); }, setItem: () => { throw new Error('blocked'); }, removeItem: () => { throw new Error('blocked'); } };
  assert.deepEqual(readValues(blocked), { seed: '', timeLimit: '', moveLimit: '' });
  assert.doesNotThrow(() => saveValues(blocked, { seed: '1' }));
  assert.doesNotThrow(() => resetValues(blocked));
});

test('the list for the line in the Dienstplan names the values set, in a fixed order', () => {
  assert.equal(planningList({ seed: '', timeLimit: '', moveLimit: '' }), '');
  assert.equal(planningList({ seed: '7', timeLimit: '60', moveLimit: '' }), 'Startwert 7, Zeitlimit 60 s');
  assert.equal(planningList({ seed: '', timeLimit: '', moveLimit: '20000' }), 'Schrittzahl 20000');
});

test('the browser refuses its storage already on access (sites data blocked): no storage, the defaults, nothing throws', () => {
  Object.defineProperty(globalThis, 'localStorage', { configurable: true, get() { throw new Error('SecurityError'); } });
  try {
    const storage = browserStorage();
    assert.equal(storage, null);
    assert.deepEqual(readValues(storage), { seed: '', timeLimit: '', moveLimit: '' });
    assert.doesNotThrow(() => saveValues(storage, { seed: '1' }));
    assert.doesNotThrow(() => resetValues(storage));
  } finally {
    delete globalThis.localStorage;
  }
});

test('only whole numbers in digits and within the bounds the server takes count', () => {
  const read = (v) => readValues(storage({ [KEY]: JSON.stringify(v) }));
  // too big for the server (time limit over a day) or for exact numbers in the browser
  assert.deepEqual(read({ seed: 1e21, timeLimit: 86401, moveLimit: 2 ** 53 }), { seed: '', timeLimit: '', moveLimit: '' });
  assert.deepEqual(read({ seed: 2 ** 53 - 1, timeLimit: 86400, moveLimit: 2 ** 53 - 1 }),
    { seed: String(2 ** 53 - 1), timeLimit: '86400', moveLimit: String(2 ** 53 - 1) });
  // what only looks like a number
  assert.deepEqual(read({ seed: true, timeLimit: [5], moveLimit: ' ' }), { seed: '', timeLimit: '', moveLimit: '' });
  const s = storage();
  saveValues(s, { seed: '1e3', timeLimit: '60.0', moveLimit: ' 20000 ' });
  assert.deepEqual(JSON.parse(s.data[KEY]), { moveLimit: 20000 });
});

test('saving says whether the browser kept it', () => {
  const blocked = { getItem: () => null, setItem: () => { throw new Error('quota'); }, removeItem: () => { throw new Error('quota'); } };
  assert.equal(saveValues(storage(), { seed: '7' }), true);
  assert.equal(saveValues(storage({ [KEY]: '{"seed":7}' }), { seed: '' }), true);
  assert.equal(saveValues(blocked, { seed: '7' }), false);
  assert.equal(saveValues(null, { seed: '7' }), false);
});

test('the line names only values that differ from the default: start value 1 is the default', () => {
  assert.equal(planningList({ seed: '1', timeLimit: '', moveLimit: '' }), '');
  assert.equal(planningList({ seed: '1', timeLimit: '60', moveLimit: '' }), 'Zeitlimit 60 s');
});

test('the start message names the own values when no question named them before', () => {
  const own = { seed: '7', timeLimit: '', moveLimit: '' };
  assert.equal(startedText(own, false), 'Planung gestartet, mit eigenen Planungswerten: Startwert 7');
  assert.equal(startedText(own, true), 'Planung gestartet');
  assert.equal(startedText({ seed: '1', timeLimit: '', moveLimit: '' }, false), 'Planung gestartet');
});
