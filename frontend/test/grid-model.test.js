import { test } from 'node:test';
import assert from 'node:assert/strict';
import { buildGrid, cellHref, cellOptions, cellSavedText, protectedMarks, withOnRequestHits } from '../src/lib/grid-model.js';

const dataset = {
  holidays: [{ date: '2026-12-08', name: 'Mariä Empfängnis' }],
  absenceTypes: [{ code: 'U', name: 'Urlaub', color: '#9AB86A' }],
  shifts: [
    { id: 'TV-F', areaId: 'TV', code: 'V1', name: 'Transport früh', start: '07:30', end: '15:30', color: '#F4DCDB' },
    { id: 'DR-N', areaId: 'DR', code: 'R4', name: 'Disposition Nacht', start: '19:00:00', end: '07:00:00', color: '#002D55' },
  ],
  people: [
    { id: 'P2', firstName: 'Bea', lastName: 'Zweite', shortName: 'BZW', weeklyHours: 40, areaIds: ['DR'] },
    { id: 'P1', firstName: 'Anna', lastName: 'Erste', shortName: 'AER', weeklyHours: 30, areaIds: ['TV', 'DR'] },
  ],
};
const period = {
  absences: [{ personId: 'P1', date: '2026-12-03', typeCode: 'U' }],
  fixed: [{ personId: 'P2', date: '2026-12-02', shiftId: 'DR-N' }],
};
const plan = {
  assignments: [
    { personId: 'P1', date: '2026-12-01', shiftId: 'TV-F', compRest: false, pinned: true },
    { personId: 'P1', date: '2026-12-02', shiftId: null, compRest: true, pinned: false },
    { personId: 'P2', date: '2026-12-02', shiftId: 'DR-N', compRest: false, pinned: false },
  ],
};

test('days carry weekend and holiday flags', () => {
  const { days } = buildGrid({ dataset, period, plan, month: '2026-12' });
  assert.equal(days.length, 31);
  assert.equal(days[4].weekend, true); // Sat 5th
  assert.equal(days[7].holiday, 'Mariä Empfängnis');
});

test('cells merge plan, absences and fixed duties', () => {
  const { rows } = buildGrid({ dataset, period, plan, month: '2026-12' });
  const p1 = rows.find((r) => r.person.id === 'P1');
  assert.deepEqual([p1.cells[0].kind, p1.cells[0].code, p1.cells[0].pinned], ['shift', 'V1', true]);
  assert.deepEqual([p1.cells[1].kind, p1.cells[1].code], ['compRest', 'ER']);
  assert.deepEqual([p1.cells[2].kind, p1.cells[2].code, p1.cells[2].color], ['absence', 'U', '#9AB86A']);
  assert.equal(p1.cells[3].kind, 'free');
  assert.equal(p1.hours, 8);
  const p2 = rows.find((r) => r.person.id === 'P2');
  // fixed in the period: pinned even though the plan says otherwise
  assert.deepEqual([p2.cells[1].pinned, p2.cells[1].fixedInPeriod], [true, true]);
  assert.equal(p2.hours, 12);
});

test('rows are filtered by area and search, sorted by first area then name', () => {
  assert.deepEqual(buildGrid({ dataset, period, plan, month: '2026-12', areaId: 'TV' }).rows.map((r) => r.person.id), ['P1']);
  assert.deepEqual(buildGrid({ dataset, period, plan, month: '2026-12', search: 'bzw' }).rows.map((r) => r.person.id), ['P2']);
  assert.deepEqual(buildGrid({ dataset, period: null, plan: null, month: '2026-12' }).rows.map((r) => r.person.id), ['P2', 'P1']);
});

test('cell options are the shifts of the person areas plus free and ER', () => {
  const opts = cellOptions(dataset.people[0], dataset.shifts);
  assert.deepEqual(opts.map((o) => o.code), ['R4', '', 'ER']);
  assert.equal(opts.at(-1).compRest, true);
});

test('a duty on an absence day is shown as a conflict that keeps the duty', () => {
  const conflictPlan = { assignments: [{ personId: 'P1', date: '2026-12-03', shiftId: 'TV-F', compRest: false, pinned: true }] };
  const { rows } = buildGrid({ dataset, period, plan: conflictPlan, month: '2026-12' });
  const cell = rows.find((r) => r.person.id === 'P1').cells[2];
  assert.equal(cell.kind, 'absence');
  assert.equal(cell.conflict, true);
  assert.equal(cell.code, 'U/V1');
  assert.equal(cell.shiftId, 'TV-F');
  assert.equal(cell.pinned, true);
  assert.match(cell.label, /Urlaub, aber Dienst V1/);
  // a plain absence is no conflict
  const plain = buildGrid({ dataset, period, plan, month: '2026-12' }).rows.find((r) => r.person.id === 'P1').cells[2];
  assert.deepEqual([plain.conflict, plain.shiftId], [false, null]);
});

test('a duty into a protected day marks its cell, a duty of the previous month the first of the month', () => {
  const marks = protectedMarks([{ personId: 'P2', date: '2026-12-02' }], [{ personId: 'P1', date: '2026-11-30', shiftId: 'DR-N' }], '2026-12');
  const { rows } = buildGrid({ dataset, period, plan, month: '2026-12', marks });
  const p1 = rows.find((r) => r.person.id === 'P1');
  const p2 = rows.find((r) => r.person.id === 'P2');
  assert.equal(p2.cells[1].intoProtected, 'duty');
  assert.equal(p1.cells[0].intoProtected, 'previous');
  assert.equal(p1.cells[1].intoProtected, null);
  assert.equal(p2.cells[0].intoProtected, null);
  // without marks nothing is marked
  assert.ok(buildGrid({ dataset, period, plan, month: '2026-12' }).rows.every((r) => r.cells.every((c) => c.intoProtected == null)));
});

test('grid cells are read-only for viewers, while solving and in a closed month', async () => {
  const { cellsEditable } = await import('../src/lib/grid-model.js');
  assert.equal(cellsEditable({ canEdit: true }), true);
  assert.equal(cellsEditable({ canEdit: false }), false);
  assert.equal(cellsEditable({ canEdit: true, solving: true }), false);
  assert.equal(cellsEditable({ canEdit: true, closed: true }), false);
});

test('solve options: defaults, seed, move limit and the three modes', async () => {
  const { solveOptions } = await import('../src/views/roster.js');
  // a default solve ("Verbessern") sends nothing, so the server's reproducible defaults (seed, move limit, time cap) apply
  assert.deepEqual(solveOptions({}), {});
  assert.deepEqual(solveOptions({ seed: '', timeLimit: '', moveLimit: '', mode: 'improve' }), {});
  assert.deepEqual(solveOptions({ seed: '7', timeLimit: '60', moveLimit: '50000', mode: 'fresh' }),
    { timeLimitSeconds: 60, seed: 7, moveLimit: 50000, coldStart: true });
  assert.deepEqual(solveOptions({ mode: 'gaps' }), { gapsOnly: true });
  assert.deepEqual(solveOptions({ seed: '0' }), { seed: 0 });
  assert.deepEqual(solveOptions({ moveLimit: '0', timeLimit: '0' }), {});
});

test('viewers see the neutral absence as "abwesend"', async () => {
  const { absenceName } = await import('../src/lib/grid-model.js');
  assert.equal(absenceName('ABW', new Map()), 'abwesend');
  assert.equal(absenceName('U', new Map([['U', { name: 'Urlaub' }]])), 'Urlaub');
  assert.equal(absenceName('X', new Map()), 'X');
});

test('employment period text', async () => {
  const { employmentText } = await import('../src/views/masterdata.js');
  assert.equal(employmentText({ entryDate: '2027-03-01', exitDate: '2027-06-30' }), '01.03.2027 bis 30.06.2027');
  assert.equal(employmentText({ entryDate: '2027-03-01', exitDate: null }), 'ab 01.03.2027');
  assert.equal(employmentText({ exitDate: '2027-06-30' }), 'bis 30.06.2027');
  assert.equal(employmentText({}), '');
});

test('duty cells are marked when the shift is only on request for the person that day', () => {
  const onRequest = (personId, date, shiftId) => personId === 'P1' && date === '2026-12-01' && shiftId === 'TV-F';
  const { rows } = buildGrid({ dataset, period, plan, month: '2026-12', onRequest });
  const p1 = rows.find((r) => r.person.id === 'P1');
  assert.deepEqual([p1.cells[0].onRequest, p1.cells[1].onRequest], [true, false]);
  assert.equal(buildGrid({ dataset, period, plan, month: '2026-12' }).rows[0].cells[0].onRequest, false);
});

test('a duty with a hit of the rule onRequest is marked like one restricted to by hand (a shift almost never worked)', () => {
  const restricted = (personId, date, shiftId) => personId === 'P1' && date === '2026-12-01' && shiftId === 'TV-F';
  const onRequest = withOnRequestHits(restricted, [{ personId: 'P2', date: '2026-12-02', params: { shiftId: 'DR-N' } }]);
  const { rows } = buildGrid({ dataset, period, plan, month: '2026-12', onRequest });
  assert.equal(rows.find((r) => r.person.id === 'P2').cells[1].onRequest, true);
  assert.equal(rows.find((r) => r.person.id === 'P1').cells[0].onRequest, true);
  // without hits only the restrictions
  assert.equal(buildGrid({ dataset, period, plan, month: '2026-12', onRequest: withOnRequestHits(restricted, null) })
    .rows.find((r) => r.person.id === 'P2').cells[1].onRequest, false);
});

test('rules: only tunable soft weights are saved, stored ones (e.g. onRequest) are kept', async () => {
  const { weightsToSave } = await import('../src/views/rules.js');
  const constraints = [{ id: 'rest', level: 'HARD', tunable: false }, { id: 'wishes', level: 'SOFT', tunable: true },
    { id: 'onRequest', level: 'SOFT', tunable: false }];
  assert.deepEqual(weightsToSave(constraints, { rest: 1, wishes: 7, onRequest: 1000 }, { onRequest: 5, old: 3 }),
    { onRequest: 5, old: 3, wishes: 7 });
  assert.deepEqual(weightsToSave(constraints, { wishes: 7, onRequest: 1000 }, null), { wishes: 7 });
});

test('the address of a cell in the Dienstplan: person and day after the page', () => {
  assert.equal(cellHref('P0001', '2027-01-05'), '#/plan/P0001/2027-01-05');
  // ids with characters of an address are encoded (the router decodes them)
  assert.equal(cellHref('A/B 1', '2027-01-05'), '#/plan/A%2FB%201/2027-01-05');
});

test('the message after saving a cell: Fixiert or Fixierung gelöst when only the fixing changed', () => {
  const duty = { shiftId: 'S1', compRest: false, pinned: false };
  assert.equal(cellSavedText(duty, { ...duty, pinned: true }, 'Muster Anna', 'Di 12.01.'), 'Fixiert: Muster Anna, Di 12.01.');
  assert.equal(cellSavedText({ ...duty, pinned: true }, duty, 'Muster Anna', 'Di 12.01.'), 'Fixierung gelöst: Muster Anna, Di 12.01.');
  // a free day fixed as free
  const free = { shiftId: null, compRest: false, pinned: false };
  assert.equal(cellSavedText(free, { ...free, pinned: true }, 'A', 'Mi 13.01.'), 'Fixiert: A, Mi 13.01.');
  // another duty, also when it is fixed with it: changed
  assert.equal(cellSavedText(duty, { shiftId: 'S2', compRest: false, pinned: true }, 'A', 'Mi 13.01.'), 'Geändert und gespeichert: A, Mi 13.01.');
  assert.equal(cellSavedText(duty, { shiftId: null, compRest: true, pinned: false }, 'A', 'Mi 13.01.'), 'Geändert und gespeichert: A, Mi 13.01.');
});

test('rules page: after a conflict only the own changes go onto the newer rules', async () => {
  const { ownChanges } = await import('../src/views/rules.js');
  const loaded = { revision: 3, minDailyRestHours: 11, maxDutyHours: 12, thoroughness: 'NORMAL' };
  const edited = { revision: 3, minDailyRestHours: 11, maxDutyHours: 10, thoroughness: 'NORMAL' };
  // someone else raised the rest meanwhile: it stays, only the own change to the duty length is kept
  assert.deepEqual(ownChanges(loaded, edited), { maxDutyHours: 10 });
  assert.deepEqual(ownChanges({ wishes: 5, rest: 1 }, { wishes: 7, rest: 1 }), { wishes: 7 });
  assert.deepEqual(ownChanges(loaded, { ...loaded, revision: 4 }), {});
});
