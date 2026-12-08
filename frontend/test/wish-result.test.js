import { test } from 'node:test';
import assert from 'node:assert/strict';
import { wishResults } from '../src/lib/wish-result.js';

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
