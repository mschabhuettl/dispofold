import { test } from 'node:test';
import assert from 'node:assert/strict';
import { absenceRanges, applyChange, change, daysOf, inverse, stillApplies } from '../src/lib/period-merge.js';

const abs = (personId, date, typeCode = 'U') => ({ personId, date, typeCode });

/** An absence range entered as the page does: one record per day, replacing the person's absences on these days. */
const addRange = (absences, { personId, from, to, typeCode }) => applyChange({ absences }, change({ absences }, 'absences', personId, daysOf(from, to),
  daysOf(from, to).map((date) => abs(personId, date, typeCode)))).absences;

test('a change keeps what it replaces; its inverse restores it', () => {
  const period = { revision: 3, absences: [], wishes: [{ personId: 'P1', date: '2027-01-02', kind: 'DUTY', shiftId: null },
    { personId: 'P2', date: '2027-01-02', kind: 'OFF', shiftId: null }], fixed: [] };
  const off = (date) => ({ personId: 'P1', date, kind: 'OFF', shiftId: null });
  const c = change(period, 'wishes', 'P1', ['2027-01-02', '2027-01-03'], [off('2027-01-02'), off('2027-01-03')]);
  assert.deepEqual(c.before, [period.wishes[0]]);
  const changed = applyChange(period, c);
  assert.equal(changed.revision, 3);
  assert.deepEqual(changed.wishes, [period.wishes[1], off('2027-01-02'), off('2027-01-03')]);
  assert.deepEqual(applyChange(changed, inverse(c)).wishes.sort((x, y) => x.personId.localeCompare(y.personId)), period.wishes);
  // removing: no entries after
  assert.deepEqual(applyChange(period, change(period, 'wishes', 'P2', ['2027-01-02'], [])).wishes, [period.wishes[0]]);
});

test('a change still applies to a newer version only when its days are as they were', () => {
  const period = { absences: [], wishes: [], fixed: [{ personId: 'P1', date: '2027-01-05', shiftId: 'S1' }] };
  const c = change(period, 'fixed', 'P1', ['2027-01-05', '2027-01-06'], []);
  // another person or another day changed meanwhile: still applies
  assert.equal(stillApplies({ ...period, fixed: [...period.fixed, { personId: 'P2', date: '2027-01-05', shiftId: 'S2' },
    { personId: 'P1', date: '2027-01-07', shiftId: 'S2' }] }, c), true);
  // one of its days changed or removed meanwhile: does not
  assert.equal(stillApplies({ ...period, fixed: [{ personId: 'P1', date: '2027-01-05', shiftId: 'S2' }] }, c), false);
  assert.equal(stillApplies({ ...period, fixed: [] }, c), false);
  assert.equal(stillApplies({ ...period, fixed: [...period.fixed, { personId: 'P1', date: '2027-01-06', shiftId: null }] }, c), false);
});

test('the days of a range, both ends included, across a month end', () => {
  assert.deepEqual(daysOf('2027-01-30', '2027-02-02'), ['2027-01-30', '2027-01-31', '2027-02-01', '2027-02-02']);
  assert.deepEqual(daysOf('2027-01-05', '2027-01-05'), ['2027-01-05']);
  assert.deepEqual(daysOf('2027-01-05', '2027-01-04'), []);
});

test('absences as ranges: consecutive days of one person and type, across a month end', () => {
  const list = [abs('P2', '2027-01-03'), abs('P1', '2027-01-05'), abs('P1', '2027-01-04'), abs('P1', '2027-01-06', 'K'),
    abs('P1', '2027-01-08'), abs('P2', '2027-01-31'), abs('P2', '2027-02-01')];
  assert.deepEqual(absenceRanges(list).map((r) => [r.personId, r.typeCode, r.from, r.to, r.entries.length]), [
    ['P1', 'U', '2027-01-04', '2027-01-05', 2], ['P1', 'K', '2027-01-06', '2027-01-06', 1], ['P1', 'U', '2027-01-08', '2027-01-08', 1],
    ['P2', 'U', '2027-01-03', '2027-01-03', 1], ['P2', 'U', '2027-01-31', '2027-02-01', 2]]);
  assert.deepEqual(absenceRanges([]), []);
});

test('a range is stored as one record per day and replaces the absences of the person on these days', () => {
  assert.deepEqual(addRange([], { personId: 'P1', from: '2027-01-30', to: '2027-02-02', typeCode: 'U' }),
    ['2027-01-30', '2027-01-31', '2027-02-01', '2027-02-02'].map((d) => abs('P1', d)));
  assert.deepEqual(addRange([], { personId: 'P1', from: '2027-01-05', to: '2027-01-05', typeCode: 'K' }), [abs('P1', '2027-01-05', 'K')]);
  // a range inside another one splits it; other people stay
  let list = addRange([abs('P2', '2027-01-06')], { personId: 'P1', from: '2027-01-04', to: '2027-01-10', typeCode: 'U' });
  list = addRange(list, { personId: 'P1', from: '2027-01-06', to: '2027-01-07', typeCode: 'K' });
  assert.equal(list.filter((a) => a.personId === 'P1').length, 7);
  assert.deepEqual(absenceRanges(list).map((r) => [r.personId, r.typeCode, r.from, r.to]), [['P1', 'U', '2027-01-04', '2027-01-05'],
    ['P1', 'K', '2027-01-06', '2027-01-07'], ['P1', 'U', '2027-01-08', '2027-01-10'], ['P2', 'U', '2027-01-06', '2027-01-06']]);
  // an end before the start enters nothing
  assert.deepEqual(addRange([abs('P1', '2027-01-04')], { personId: 'P1', from: '2027-01-05', to: '2027-01-04', typeCode: 'U' }), [abs('P1', '2027-01-04')]);
});
