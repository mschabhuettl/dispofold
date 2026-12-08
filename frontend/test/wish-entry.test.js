import { test } from 'node:test';
import assert from 'node:assert/strict';
import { findPerson, parseDays, wishChanges } from '../src/lib/wish-entry.js';
import { monthDates } from '../src/lib/dates.js';

const dates = monthDates('2027-01');
const people = [{ id: 'A', n: 'Bauer Anna' }, { id: 'B', n: 'Bauer Bernd' }, { id: 'C', n: 'Huber Clara' }];
const label = (p) => p.n;

test('days: numbers and ranges, sorted and without duplicates', () => {
  assert.deepEqual(parseDays('5, 3 12-14,3', dates).days, ['2027-01-03', '2027-01-05', '2027-01-12', '2027-01-13', '2027-01-14']);
  assert.deepEqual(parseDays('', dates).days, []);
});

test('days: bad text and days outside the month are refused with the token', () => {
  assert.deepEqual(parseDays('5, x', dates), { error: 'syntax', token: 'x' });
  assert.deepEqual(parseDays('30-32', dates), { error: 'range', token: '30-32' });
  assert.deepEqual(parseDays('0', dates), { error: 'range', token: '0' });
  assert.deepEqual(parseDays('9-7', dates), { error: 'range', token: '9-7' });
});

test('person: exact, unique prefix, unique part, otherwise none or many', () => {
  assert.equal(findPerson(people, 'bauer anna', label).person.id, 'A');
  assert.equal(findPerson(people, 'Hub', label).person.id, 'C');
  assert.equal(findPerson(people, 'clara', label).person.id, 'C');
  assert.equal(findPerson(people, 'Bauer', label).error, 'many');
  assert.equal(findPerson(people, 'zzz', label).error, 'none');
  assert.equal(findPerson(people, ' ', label).error, 'none');
});

test('changes: free days and duty days of one person, never on the same day', () => {
  const period = { wishes: [{ personId: 'A', date: '2027-01-05', kind: 'DUTY', shiftId: null }] };
  const { changes } = wishChanges(period, 'A', ['2027-01-05', '2027-01-06'], ['2027-01-20'], { kind: 'SHIFT', shiftId: 'F' });
  assert.equal(changes.length, 2);
  assert.equal(changes[0].before.length, 1);
  assert.deepEqual(changes[1].after, [{ personId: 'A', date: '2027-01-20', kind: 'SHIFT', shiftId: 'F' }]);
  assert.equal(wishChanges(period, 'A', ['2027-01-05'], ['2027-01-05'], { kind: 'DUTY', shiftId: null }).error, 'overlap');
  assert.equal(wishChanges(period, 'A', [], [], { kind: 'DUTY', shiftId: null }).error, 'empty');
});
