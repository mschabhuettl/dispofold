import { test } from 'node:test';
import assert from 'node:assert/strict';
import { menuNotice } from '../src/lib/menu-notice.js';
import { languageOf, markSeen, markStart, setShown, shown, unseen } from '../src/lib/whats-new.js';

const memory = (entries = {}) => {
  const m = new Map(Object.entries(entries));
  return { getItem: (k) => (m.has(k) ? m.get(k) : null), setItem: (k, v) => m.set(k, String(v)), keys: () => [...m.keys()] };
};
const entry = (text) => ({ de: [text], en: [text] });
// not in order, and with a version later than the installed one
const highlights = { '0.58.0': entry('a'), '0.60.0': entry('c'), '0.59.0': entry('b'), '0.58.1': entry('a1'), '0.57.0': entry('z'),
  '0.100.0': entry('later') };

/** A start of the program as in main.js; the notice, if any, is closed. */
function start(storage, version, user = 'planung') {
  markStart(storage, version);
  menuNotice(storage); // the start marks the browser as used, as every version since 0.58.0
  const versions = shown(storage, user) ? unseen(storage, user, version, highlights) : [];
  markSeen(storage, user, version);
  return versions;
}

test('an installation in use before this feature: everything after 0.58.0, newest first, once', () => {
  for (const key of ['menu-notice', 'roster-names', 'release-dismissed']) {
    const storage = memory({ [key]: 'x' });
    assert.deepEqual(start(storage, '0.60.0'), ['0.60.0', '0.59.0', '0.58.1'], key);
    assert.deepEqual(start(storage, '0.60.0'), [], key);
  }
});

test('a fresh installation: nothing, also on the next start, then what a later version brings', () => {
  const storage = memory({ 'dispofold-theme': 'dark' }); // stored by the login page before anyone was logged in
  assert.deepEqual(start(storage, '0.59.0'), []);
  assert.deepEqual(start(storage, '0.59.0'), []);
  assert.deepEqual(start(storage, '0.60.0'), ['0.60.0']);
});

test('a chosen design: a sign of earlier use only in the desktop program, which has no login page to choose it on', () => {
  const start057 = (desktop) => {
    const storage = memory({ 'dispofold-theme': 'dark' });
    markStart(storage, '0.60.0', desktop);
    return unseen(storage, 'lokal', '0.60.0', highlights);
  };
  assert.deepEqual(start057(true), ['0.60.0', '0.59.0', '0.58.1']);
  assert.deepEqual(start057(false), []);
});

test('skipped versions: all since the last one seen, by number', () => {
  const storage = memory();
  start(storage, '0.58.0');
  assert.deepEqual(start(storage, '0.100.0'), ['0.100.0', '0.60.0', '0.59.0', '0.58.1']);
});

test('an older version started in between shows nothing and forgets nothing', () => {
  const storage = memory();
  start(storage, '0.60.0');
  assert.deepEqual(start(storage, '0.59.0'), []);
  assert.deepEqual(start(storage, '0.60.0'), []);
});

test('each user has their own last seen version; a second one in a fresh browser gets no backlog', () => {
  const old = memory({ 'menu-notice': 'seen' });
  assert.equal(start(old, '0.60.0', 'anna').length, 3);
  assert.equal(start(old, '0.60.0', 'bert').length, 3);
  assert.deepEqual(start(old, '0.60.0', 'anna'), []);
  const fresh = memory();
  start(fresh, '0.60.0', 'anna');
  assert.deepEqual(start(fresh, '0.60.0', 'bert'), []);
});

test('until the notice is closed it comes back with the next start', () => {
  const storage = memory({ 'menu-notice': 'seen' });
  markStart(storage, '0.60.0');
  assert.equal(unseen(storage, 'planung', '0.60.0', highlights).length, 3);
  markStart(storage, '0.60.0');
  assert.equal(unseen(storage, 'planung', '0.60.0', highlights).length, 3);
});

test('switched off: nothing, and no backlog when it is switched on again', () => {
  const storage = memory({ 'menu-notice': 'seen' });
  assert.equal(shown(storage, 'planung'), true);
  setShown(storage, 'planung', false);
  assert.equal(shown(storage, 'planung'), false);
  assert.equal(shown(storage, 'other'), true);
  assert.deepEqual(start(storage, '0.60.0'), []);
  setShown(storage, 'planung', true);
  assert.equal(shown(storage, 'planung'), true);
  assert.deepEqual(start(storage, '0.60.0'), []);
  assert.deepEqual(start(storage, '0.100.0'), ['0.100.0']);
});

test('blocked or broken storage: nothing is shown and nothing throws', () => {
  const blocked = { getItem: () => { throw new Error('blocked'); }, setItem: () => { throw new Error('blocked'); } };
  assert.deepEqual(start(blocked, '0.60.0'), []);
  assert.doesNotThrow(() => setShown(blocked, 'planung', false));
  assert.deepEqual(start(null, '0.60.0'), []);
  assert.deepEqual(unseen(memory({ 'whats-new-from': 'x' }), 'planung', '0.60.0', highlights), []);
});

test('German, English only in an English browser and only where there is a text', () => {
  assert.equal(languageOf('de-AT', entry('a')), 'de');
  assert.equal(languageOf('en-GB', entry('a')), 'en');
  assert.equal(languageOf('fr', entry('a')), 'de');
  assert.equal(languageOf('en', { de: ['a'] }), 'de');
  assert.equal(languageOf(undefined, entry('a')), 'de');
});
