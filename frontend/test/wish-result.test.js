import { test } from 'node:test';
import assert from 'node:assert/strict';
import { metOfCounted, overviewRows, wishPeople, wishResults } from '../src/lib/wish-result.js';

const w = (date, kind, shiftId = null, personId = 'P') => ({ personId, date, kind, shiftId });
const a = (date, shiftId, pinned = false, personId = 'P') => ({ personId, date, shiftId, pinned });

test('met and unmet per kind, with what the plan has on the day', () => {
  const wishes = [w('2027-01-03', 'OFF'), w('2027-01-04', 'OFF'), w('2027-01-05', 'DUTY'), w('2027-01-06', 'SHIFT', 'F'),
    w('2027-01-07', 'SHIFT', 'F'), w('2027-01-08', 'NOT_SHIFT', 'N'), w('2027-01-09', 'NOT_SHIFT', 'N')];
  const assignments = [a('2027-01-03', null), a('2027-01-04', 'F'), a('2027-01-05', 'S'), a('2027-01-06', 'F'), a('2027-01-07', 'S'),
    a('2027-01-08', 'F'), a('2027-01-09', 'N')];
  const r = wishResults({ wishes, assignments, limit: 10 });
  assert.deepEqual(r.map((x) => x.status), ['met', 'unmet', 'met', 'met', 'unmet', 'met', 'unmet']);
  assert.equal(r[1].planned, 'F');
  assert.equal(r[1].reason, 'other');
});

test('reasons: a fixed duty, an absence, and wishes beyond the limit are not counted', () => {
  const wishes = [w('2027-01-03', 'OFF'), w('2027-01-04', 'DUTY'), w('2027-01-05', 'OFF'), w('2027-01-06', 'OFF')];
  const assignments = [a('2027-01-03', 'F', true), a('2027-01-04', null), a('2027-01-05', 'F'), a('2027-01-06', 'F')];
  const r = wishResults({ wishes, assignments, absences: [{ personId: 'P', date: '2027-01-04', typeCode: 'U' }], limit: 2 });
  assert.deepEqual(r.map((x) => [x.status, x.reason]), [['unmet', 'fixed'], ['unmet', 'absent'], ['uncounted', 'limit'], ['uncounted', 'limit']]);
});

test('fixed duty from the Vorgaben counts as fixed even when the plan is not pinned', () => {
  const r = wishResults({ wishes: [w('2027-01-03', 'OFF')], assignments: [a('2027-01-03', 'F')], fixed: [{ personId: 'P', date: '2027-01-03', shiftId: 'F' }], limit: 5 });
  assert.equal(r[0].reason, 'fixed');
});

test('overview: people with their wish count by name, rows by name and date, filtered by person', () => {
  const names = { P: 'Birke Anna', Q: 'Ahorn Bernd', R: 'Ahorn Bernd' };
  const nameOf = (id) => names[id];
  const wishes = [w('2027-01-09', 'OFF', null, 'P'), w('2027-01-03', 'OFF', null, 'P'), w('2027-01-05', 'DUTY', null, 'R'),
    w('2027-01-04', 'OFF', null, 'Q')];
  assert.deepEqual(wishPeople(wishes, nameOf), [{ id: 'Q', name: 'Ahorn Bernd', count: 1 }, { id: 'R', name: 'Ahorn Bernd', count: 1 },
    { id: 'P', name: 'Birke Anna', count: 2 }]);
  const results = wishResults({ wishes, assignments: [], limit: 1 });
  assert.deepEqual(overviewRows(results, nameOf).map((r) => `${r.wish.personId} ${r.wish.date}`),
    ['Q 2027-01-04', 'R 2027-01-05', 'P 2027-01-03', 'P 2027-01-09']);
  assert.deepEqual(overviewRows(results, nameOf, 'P').map((r) => r.wish.date), ['2027-01-03', '2027-01-09']);
  assert.deepEqual(overviewRows(results, nameOf, 'X'), []);
});

test('overview: met of the counted wishes, those beyond the limit left out', () => {
  const wishes = [w('2027-01-03', 'OFF'), w('2027-01-04', 'OFF'), w('2027-01-05', 'OFF')];
  const r = wishResults({ wishes, assignments: [a('2027-01-04', 'F')], limit: 2 });
  assert.deepEqual(metOfCounted(r), { met: 1, total: 2 });
  assert.deepEqual(metOfCounted([]), { met: 0, total: 0 });
});

test('a shift wish against the person\'s own restriction says so', () => {
  const wishes = [{ personId: 'P1', date: '2027-01-04', kind: 'SHIFT', shiftId: 'N' }, { personId: 'P1', date: '2027-01-05', kind: 'SHIFT', shiftId: 'T' },
    { personId: 'P1', date: '2027-01-06', kind: 'SHIFT', shiftId: 'S' }, { personId: 'P1', date: '2027-01-07', kind: 'OFF' }];
  const restricted = (personId, date, shiftId) => ({ N: 'NEVER', T: 'ON_REQUEST' })[shiftId] ?? null;
  const results = wishResults({ wishes, assignments: [{ personId: 'P1', date: '2027-01-07', shiftId: 'S' }], limit: 10, restricted });
  assert.deepEqual(results.map((r) => r.reason), ['never', 'onRequest', 'other', 'other']);
  // without the test the reason stays the general one
  assert.deepEqual(wishResults({ wishes, assignments: [], limit: 10 }).slice(0, 2).map((r) => r.reason), ['other', 'other']);
});
