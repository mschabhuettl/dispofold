// The planning values of this browser (lib/planning-values.js): start value, time limit and move limit for "Planen",
// kept under one key; what is not set, broken or out of range is left to the server's default.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { KEY, browserStorage, planningList, readValues, resetValues, saveValues } from '../src/lib/planning-values.js';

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
