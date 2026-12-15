import { test } from 'node:test';
import assert from 'node:assert/strict';
import { dismissMenuNotice, menuNotice, OLD_KEYS } from '../src/lib/menu-notice.js';

const oldKeys = [
  'nav-collapsed', 'roster-names', 'functions-names',
  'area-matrix-view', 'area-matrix-pick', 'importSource',
];

function storage(entries = {}) {
  const values = new Map(Object.entries(entries));
  return {
    getItem: (key) => values.get(key) ?? null,
    setItem: (key, value) => values.set(key, value),
  };
}

test('exports all keys written by earlier menu versions', () => {
  assert.deepEqual(OLD_KEYS, oldKeys);
});

test('a first visit stores the marker and never shows the notice later', () => {
  const local = storage();
  assert.equal(menuNotice(local), false);
  assert.equal(local.getItem('menu-notice'), 'seen');
  assert.equal(menuNotice(local), false);
  local.setItem('roster-names', '1');
  assert.equal(menuNotice(local), false);
});

for (const key of oldKeys) {
  test(`${key}: show until dismissed, even with an empty stored value`, () => {
    const local = storage({ [key]: '' });
    assert.equal(menuNotice(local), true);
    assert.equal(local.getItem('menu-notice'), null);
    assert.equal(menuNotice(local), true);
    dismissMenuNotice(local);
    assert.equal(local.getItem('menu-notice'), 'seen');
    assert.equal(menuNotice(local), false);
  });
}

test('an existing marker prevents the notice with or without old keys', () => {
  assert.equal(menuNotice(storage({ 'menu-notice': 'seen' })), false);
  assert.equal(menuNotice(storage({ 'menu-notice': 'seen', 'roster-names': '1' })), false);
});

test('unrelated storage keys do not count as earlier use', () => {
  const local = storage({ unrelated: '1' });
  assert.equal(menuNotice(local), false);
  assert.equal(local.getItem('menu-notice'), 'seen');
});

test('blocked storage reads or writes show no notice and do not throw', () => {
  const blocked = () => { throw new Error('Storage blocked'); };
  assert.equal(menuNotice({ getItem: blocked, setItem: blocked }), false);
  assert.equal(menuNotice({ getItem: () => null, setItem: blocked }), false);
  assert.doesNotThrow(() => dismissMenuNotice({ setItem: blocked }));
});

test('a theme chosen on the login page is no sign of an earlier version', () => {
  const local = storage({ 'dispofold-theme': 'dark' });
  assert.equal(menuNotice(local), false);
  assert.equal(local.getItem('menu-notice'), 'seen');
});
