// Resting shifts (docs/datenformat.md, "Ruhende Schichten"): kept for closed months, offered nowhere in open ones.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { plannedShifts, restingLines, withResting } from '../src/lib/resting.js';
import { buildFunctionRows } from '../src/lib/functions-model.js';
import { cellOptions } from '../src/lib/grid-model.js';
import { conflictDecision, fromForm, toForm } from '../src/lib/masterdata-edit.js';
import { swapProblem } from '../src/lib/swap.js';
import { messageText } from '../src/lib/codes.js';
import { t } from '../src/lib/texts.js';
import { shiftChoices } from '../src/views/inputs.js';

const day = { id: 'S1', areaId: 'A', code: 'T1', name: 'Tag', start: '07:00', end: '19:00' };
const night = { id: 'S2', areaId: 'A', code: 'N1', name: 'Nacht', start: '19:00', end: '07:00', resting: true };
const anna = { id: 'P1', firstName: 'Anna', lastName: 'Erste', areaIds: ['A'] };
const bert = { id: 'P2', firstName: 'Bert', lastName: 'Zweiter', areaIds: ['A'] };
const dataset = { areas: [{ id: 'A', name: 'Bereich A' }], shifts: [day, night], people: [bert, anna], holidays: [], absenceTypes: [], restrictions: [],
  demand: [{ areaId: 'A', days: ['MON', 'TUE', 'WED', 'THU', 'FRI', 'SAT', 'SUN'], from: '00:00', to: '00:00', min: 1 }] };
const ids = (list) => list.map((s) => s.id);

test('an open month plans without the resting shifts, a closed one keeps them', () => {
  assert.deepEqual(ids(plannedShifts(dataset, false)), ['S1']);
  assert.deepEqual(ids(plannedShifts(dataset, true)), ['S1', 'S2']);
});

test('no resting shift in the choices of a cell and of the inputs', () => {
  assert.deepEqual(cellOptions(anna, dataset.shifts).map((o) => o.shiftId), ['S1', null, null]);
  assert.deepEqual(ids(shiftChoices(dataset, anna).shifts), ['S1']);
  assert.equal(shiftChoices({ shifts: [night] }, anna).none, true);
});

test('a duty on a resting shift is not swapped, on either side', () => {
  const cells = { 'P1|2027-01-04': { kind: 'shift', shiftId: 'S2' }, 'P2|2027-01-04': { kind: 'shift', shiftId: 'S1' } };
  const problem = (a, b) => swapProblem({ person: a, date: '2027-01-04' }, { person: b, date: '2027-01-04' }, {
    cellAt: (p, d) => cells[`${p}|${d}`], name: (p) => p.id, day: (d) => d.slice(8), shifts: dataset.shifts });
  assert.equal(problem(anna, bert), t('swap.resting', { code: 'N1' }));
  assert.equal(problem(bert, anna), t('swap.resting', { code: 'N1' }));
});

test('Funktionen: an open month shows a resting shift only with duties, a closed one as before', () => {
  const shown = (status, assignments) => buildFunctionRows({ dataset, period: {}, plan: { status, assignments }, month: '2027-01' })
    .rows.filter((r) => r.type === 'position').map((r) => r.shift.id);
  const duty = { personId: 'P1', date: '2027-01-04', shiftId: 'S2', compRest: false, pinned: false };
  assert.deepEqual(shown('SOLVED', []), ['S1']);
  assert.deepEqual(shown('SOLVED', [duty]), ['S1', 'S2']);
  assert.deepEqual(shown('CLOSED', []), ['S1', 'S2']);
});

test('the duties on resting shifts: one line per person by name, only those the plan still has', () => {
  const duty = (personId, date, shiftId = 'S2') => ({ personId, date, shiftId, compRest: false, pinned: false });
  const state = { plan: { status: 'SOLVED', assignments: [duty('P2', '2027-01-05'), duty('P1', '2027-01-06'), duty('P1', '2027-01-04'), duty('P2', '2027-01-07', 'S1')] },
    restingDuties: [duty('P2', '2027-01-05'), duty('P1', '2027-01-06'), duty('P1', '2027-01-04'), duty('P2', '2027-01-07')] };
  assert.deepEqual(restingLines(state, dataset), { count: 3, shifts: ['N1 Nacht'], people: ['Erste Anna: Mo 04.01. N1, Mi 06.01. N1', 'Zweiter Bert: Di 05.01. N1'] });
  assert.equal(restingLines({ ...state, restingDuties: [] }, dataset), null);
  // an older server does not send them
  assert.equal(restingLines({ plan: state.plan }, dataset), null);
  assert.equal(restingLines({ ...state, plan: { assignments: [] } }, dataset), null);
});

test('resting and waking send the field, the form of the shift keeps it', () => {
  assert.deepEqual(withResting(day, true), { ...day, resting: true });
  // without the field the server keeps the state
  assert.equal(withResting(night, false).resting, false);
  assert.equal(fromForm('shifts', toForm('shifts', night), night).resting, true);
  // set to rest by someone else meanwhile: the shift itself changed
  assert.equal(conflictDecision('shifts', 'S1', day, { shifts: [{ ...day, resting: true }] }).action, 'changed');
});

test('the refusals and the warnings of an import name the shift', () => {
  const at = { shiftId: 'N1', personId: 'P1', date: '2027-01-04' };
  for (const code of ['cell.restingShift', 'planImport.restingShift']) assert.match(messageText({ code, params: at }), /Schicht N1 ruht/);
  assert.match(messageText({ code: 'period.restingShift', params: { ...at, kind: 'wish' } }), /^Wunsch von Person P1 am 04\.01\.2027 .*Schicht N1 ruht/);
  assert.match(messageText({ code: 'period.restingShift', params: { ...at, kind: 'fixed' } }), /^Vorgabe von Person P1/);
  assert.match(messageText({ code: 'import.restingForClosedMonth', params: { shiftId: 'N1' } }), /Schicht N1 .*abgeschlossenen Monat.*ruht/);
  assert.match(messageText({ code: 'import.restingReturned', params: { shiftId: 'N1' } }), /Schicht N1 .*wieder enthalten, ruht aber weiter/);
});
