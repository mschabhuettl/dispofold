import assert from 'node:assert/strict';
import test from 'node:test';
import { swapProblem, swapResult } from '../src/lib/swap.js';
import { t } from '../src/lib/texts.js';

const anna = { id: 'P1', areaIds: ['AN'] };
const bert = { id: 'P2', areaIds: ['AN', 'DR'] };
const shifts = [{ id: 'A1', areaId: 'AN', code: 'A1' }, { id: 'R4', areaId: 'DR', code: 'R4' }];
const free = { kind: 'free', shiftId: null, fixedInPeriod: false };
const duty = (shiftId, more = {}) => ({ kind: 'shift', shiftId, fixedInPeriod: false, ...more });

/** swapProblem over a grid { 'P1|2027-01-04': cell }; missing cells are free. */
const problem = (a, b, grid) => swapProblem(a, b, { cellAt: (p, d) => grid[`${p}|${d}`] ?? free,
  name: (p) => p.id, day: (d) => d.slice(8), shifts });

test('same day: the two cells change places; two days: each takes the other duty and is free on the own day', () => {
  assert.deepEqual(swapResult({ personId: 'P1', date: 'd1', shiftId: 'A1' }, { personId: 'P2', date: 'd1', shiftId: null }),
    [{ personId: 'P1', date: 'd1', shiftId: null }, { personId: 'P2', date: 'd1', shiftId: 'A1' }]);
  assert.deepEqual(swapResult({ personId: 'P1', date: 'd1', shiftId: 'A1' }, { personId: 'P2', date: 'd2', shiftId: 'A1' }),
    [{ personId: 'P1', date: 'd1', shiftId: null }, { personId: 'P2', date: 'd2', shiftId: null },
      { personId: 'P1', date: 'd2', shiftId: 'A1' }, { personId: 'P2', date: 'd1', shiftId: 'A1' }]);
});

test('a swap that the server takes has no problem', () => {
  assert.equal(problem({ person: anna, date: '2027-01-04' }, { person: bert, date: '2027-01-04' }, { 'P1|2027-01-04': duty('A1') }), null);
  assert.equal(problem({ person: anna, date: '2027-01-04' }, { person: bert, date: '2027-01-06' },
    { 'P1|2027-01-04': duty('A1'), 'P2|2027-01-06': duty('A1') }), null);
});

test('what cannot be swapped is named with the person and the day', () => {
  const a = { person: anna, date: '2027-01-04' };
  assert.equal(problem(a, { person: anna, date: '2027-01-05' }, {}), t('swap.samePerson'));
  assert.equal(problem(a, { person: bert, date: '2027-01-04' }, {}), t('swap.nothing'));
  assert.equal(problem(a, { person: bert, date: '2027-01-04' }, { 'P1|2027-01-04': duty('A1'), 'P2|2027-01-04': duty('A1') }), t('swap.nothing'));
  assert.equal(problem(a, { person: bert, date: '2027-01-04' }, { 'P1|2027-01-04': { kind: 'compRest', shiftId: null } }),
    t('swap.compRest', { name: 'P1', day: '04' }));
  assert.equal(problem(a, { person: bert, date: '2027-01-06' }, { 'P1|2027-01-04': duty('A1') }), t('swap.twoDays'));
  assert.equal(problem(a, { person: bert, date: '2027-01-06' }, { 'P1|2027-01-04': duty('A1'), 'P2|2027-01-06': duty('A1'), 'P1|2027-01-06': duty('A1') }),
    t('swap.notFree', { name: 'P1', day: '06' }));
  assert.equal(problem(a, { person: bert, date: '2027-01-04' }, { 'P2|2027-01-04': duty('R4') }), t('swap.area', { name: 'P1', code: 'R4' }));
  assert.equal(problem(a, { person: bert, date: '2027-01-04' }, { 'P2|2027-01-04': duty('A1'), 'P1|2027-01-04': { kind: 'absence', shiftId: null } }),
    t('swap.absent', { name: 'P1', day: '04' }));
  assert.equal(problem(a, { person: bert, date: '2027-01-04' }, { 'P1|2027-01-04': duty('A1'), 'P2|2027-01-04': { ...free, fixedInPeriod: true } }),
    t('swap.fixed', { name: 'P2', day: '04' }));
});
