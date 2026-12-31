// The dev server refuses changes of demand and shifts with the answers of the backend (status, code and params as
// DatasetResource gives them), so that the pages meet the same refusals in development and in the browser checks.
import test from 'node:test';
import assert from 'node:assert/strict';
import { createMockApi } from '../dev/mock-api.mjs';

const month = '2027-01';

/** A dev server and a caller that sends the revision as the pages do (rev: another one, null for none). */
function server() {
  const handle = createMockApi({ month });
  const call = (method, path, body = null, { rev, query = '' } = {}) => {
    const revision = rev === undefined ? handle('GET', '/api/dataset', new URLSearchParams(), null, 'planner').body.revision : rev;
    const out = handle(method, path, new URLSearchParams(query), body, 'planner', revision == null ? {} : { 'if-match': String(revision) });
    return { status: out.status ?? 200, body: out.body };
  };
  const read = () => call('GET', '/api/dataset').body;
  return { call, read };
}
const code = (r) => [r.status, r.body.code, r.body.params];
/** Refused by the check of the whole dataset: the findings, in the order of the backend. */
const findings = (r) => { assert.deepEqual(code(r), [400, 'masterdata.invalid', { count: r.body.errors.length }]); return r.body.errors; };
const rule = { areaId: 'DR', days: ['MON'], date: null, from: '05:00', to: '07:00', min: 1, max: null, nextDay: true };

test('demand on the day after: from has to lie before to, 00:00 as the end is refused too', () => {
  const { call, read } = server();
  const index = read().demand.length;
  for (const [from, to] of [['07:00', '05:00'], ['05:00', '05:00'], ['05:00', '00:00']]) {
    assert.deepEqual(findings(call('POST', '/api/dataset/demand', { ...rule, from, to })), [{ code: 'import.badNextDayWindow', params: { areaId: 'DR', index } }], `${from}-${to}`);
  }
  assert.equal(read().demand.length, index, 'nothing was stored');
  // the same window without the mark runs over midnight and is fine; marking it later is refused
  const { key } = call('POST', '/api/dataset/demand', { ...rule, from: '22:00', to: '05:00', nextDay: false }).body;
  assert.deepEqual(findings(call('PUT', `/api/dataset/demand/${key}`, { ...rule, from: '22:00', to: '05:00' })), [{ code: 'import.badNextDayWindow', params: { areaId: 'DR', index } }]);
  assert.equal('nextDay' in read().demand[index], false);
});

test('demand: area, times, days and staffing are checked as by the backend', () => {
  const { call, read } = server();
  const index = read().demand.length;
  const refused = (change) => findings(call('POST', '/api/dataset/demand', { ...rule, ...change }));
  const bad = { code: 'import.badDemand', params: { areaId: 'DR', index } };
  assert.deepEqual(refused({ areaId: 'XX' }), [{ code: 'import.unknownArea', params: { kind: 'demand', index, areaId: 'XX' } }]);
  assert.deepEqual(refused({ areaId: null }), [{ code: 'import.missingField', params: { kind: 'demand', field: 'areaId', index } }]);
  assert.deepEqual(refused({ from: null }), [{ code: 'import.missingField', params: { kind: 'demand', field: 'from', index } }]);
  assert.deepEqual(refused({ min: -1 }), [bad]);
  assert.deepEqual(refused({ min: 3, max: 2 }), [bad]);
  assert.deepEqual(refused({ days: [] }), [bad]);
  assert.deepEqual(refused({ days: ['XYZ'] }), [{ code: 'import.badDemandDay', params: { areaId: 'DR', index, day: 'XYZ' } }]);
  assert.deepEqual(refused({ from: '07:00', to: '05:00', min: -1 }), [bad, { code: 'import.badNextDayWindow', params: { areaId: 'DR', index } }]);
  // not readable at all: no finding, but the wrong format
  for (const change of [{ from: '25:00' }, { to: '24:00' }, { min: 'x' }]) {
    assert.deepEqual(code(call('POST', '/api/dataset/demand', { ...rule, ...change })), [400, 'masterdata.format', { kind: 'demand' }]);
  }
  assert.deepEqual(code(call('PUT', '/api/dataset/demand/999', rule)), [404, 'masterdata.unknown', { kind: 'demand', key: '999' }]);
  assert.equal(read().demand.length, index);
});

test('a change of demand and shifts needs the revision it was made on', () => {
  const { call, read } = server();
  const before = read();
  assert.deepEqual(code(call('POST', '/api/dataset/demand', rule, { rev: null })), [428, 'masterdata.revisionMissing', {}]);
  assert.equal(call('POST', '/api/dataset/demand', rule, { rev: before.revision }).status, 200);
  const now = before.revision + 1;
  const shift = before.shifts[0];
  assert.deepEqual(code(call('PUT', `/api/dataset/shifts/${shift.id}`, { ...shift, resting: true }, { rev: before.revision })), [409, 'masterdata.conflict', { revision: now }]);
  assert.equal(read().shifts[0].resting, undefined);
  // an import is a new state as well
  assert.equal(call('POST', '/api/import/demo', null, { query: 'replace=true' }).status, 200);
  assert.equal(read().revision, now + 1);
});

test('a shift: its length counts only while it does not rest, and waking it checks it again', () => {
  const { call, read } = server();
  const shift = read().shifts[0];
  const path = `/api/dataset/shifts/${shift.id}`;
  const long = { ...shift, start: '06:00', end: '22:00' };
  const tooLong = [{ code: 'import.shiftTooLong', params: { shiftId: shift.id, minutes: 960, maxMinutes: 720 } }];
  assert.deepEqual(findings(call('PUT', path, long)), tooLong);
  assert.equal(call('PUT', path, { ...long, resting: true }).status, 200);
  assert.deepEqual(findings(call('PUT', path, { ...long, resting: false })), tooLong);
  assert.equal(read().shifts[0].resting, true);
  assert.deepEqual(findings(call('PUT', path, { ...shift, areaId: 'XX' })), [{ code: 'import.unknownArea', params: { kind: 'shift', shiftId: shift.id, areaId: 'XX' } }]);
  assert.deepEqual(code(call('PUT', path, { ...shift, id: 'ZZ' })), [400, 'masterdata.idMismatch', { kind: 'shift', key: shift.id }]);
});

test('the demo data loaded again are those of the start', () => {
  const { call, read } = server();
  const before = structuredClone(read().shifts);
  call('PUT', `/api/dataset/shifts/${before[0].id}`, { ...before[0], name: 'Geändert' });
  call('POST', '/api/import/demo', null, { query: 'replace=true' });
  assert.deepEqual(read().shifts, before);
});

test('removing a shift: refused for a closed month with the way out, asked for an open one', (t) => {
  t.mock.timers.enable({ apis: ['Date'], now: Date.parse('2027-01-10T08:00:00Z') });
  const { call, read } = server();
  call('POST', `/api/plans/${month}/solve`, { seed: 1, timeLimitSeconds: 1 });
  const busy = [409, 'plan.solving', { month }];
  const { shifts } = read();
  assert.deepEqual(code(call('DELETE', `/api/dataset/shifts/${shifts[0].id}`)), busy);
  assert.deepEqual(code(call('PUT', `/api/dataset/shifts/${shifts[0].id}`, { ...shifts[0], resting: true })), busy);
  t.mock.timers.tick(5000);
  const cells = call('GET', `/api/plans/${month}`).body.plan.assignments;
  const used = shifts.find((s) => cells.some((a) => a.shiftId === s.id));
  const path = `/api/dataset/shifts/${used.id}`;
  const open = call('DELETE', path);
  assert.deepEqual([open.status, open.body.code, open.body.params.kind, open.body.params.months], [409, 'masterdata.inUse', 'shift', month]);
  assert.ok(open.body.params.count >= cells.filter((a) => a.shiftId === used.id).length);
  call('POST', `/api/plans/${month}/finalize`);
  const closed = { kind: 'shift', key: used.id, months: month };
  assert.deepEqual(code(call('DELETE', path, null, { query: 'confirm=true' })), [409, 'masterdata.inUseClosed', { ...closed, canRest: true }]);
  call('PUT', path, { ...used, resting: true });
  assert.deepEqual(code(call('DELETE', path)), [409, 'masterdata.inUseClosed', closed]);
  call('POST', `/api/plans/${month}/reopen`);
  const gone = call('DELETE', path, null, { query: 'confirm=true' });
  assert.deepEqual([gone.status, gone.body.removed], [200, open.body.params.count]);
  assert.equal(read().shifts.some((s) => s.id === used.id), false);
  assert.equal(call('GET', `/api/plans/${month}`).body.plan.assignments.some((a) => a.shiftId === used.id), false);
});

test('what cannot be read is refused, the last shift stays, and the revision may come in quotes', () => {
  const { call, read } = server();
  const { shifts, revision } = read();
  assert.deepEqual(code(call('POST', '/api/dataset/demand')), [400, 'masterdata.format', { kind: 'demand' }]);
  for (const date of ['2027-13-01', '2027-02-30']) {
    assert.deepEqual(code(call('POST', '/api/dataset/demand', { ...rule, days: [], date })), [400, 'masterdata.format', { kind: 'demand' }], date);
  }
  // an empty time is none, not an unreadable one
  assert.deepEqual(findings(call('POST', '/api/dataset/demand', { ...rule, from: '' })), [{ code: 'import.missingField', params: { kind: 'demand', field: 'from', index: read().demand.length } }]);
  assert.deepEqual(findings(call('PUT', `/api/dataset/shifts/${shifts[0].id}`, { ...shifts[0], start: '' })), [{ code: 'import.missingTime', params: { shiftId: shifts[0].id } }]);
  assert.deepEqual(code(call('PUT', `/api/dataset/shifts/${shifts[0].id}`)), [400, 'masterdata.format', { kind: 'shift' }]);
  assert.equal(call('PUT', `/api/dataset/shifts/${shifts[0].id}`, shifts[0], { rev: `"${revision}"` }).status, 200);
  for (const s of shifts.slice(1)) assert.equal(call('DELETE', `/api/dataset/shifts/${s.id}`, null, { query: 'confirm=true' }).status, 200, s.id);
  assert.deepEqual(findings(call('DELETE', `/api/dataset/shifts/${shifts[0].id}`, null, { query: 'confirm=true' })), [{ code: 'import.noShifts', params: {} }]);
  assert.equal(read().shifts.length, 1);
});

test('"Nur Lücken füllen" covers a gap after the month with duties of its last day only', (t) => {
  t.mock.timers.enable({ apis: ['Date'], now: Date.parse('2027-01-10T08:00:00Z') });
  const { call } = server();
  // 31 January 2027 is a Sunday
  call('POST', '/api/dataset/demand', { ...rule, days: ['SUN'], min: 9 });
  const late = () => call('GET', `/api/plans/${month}/analysis`).body.gaps.filter((g) => g.from >= '2027-02-01' && g.areaId === 'DR');
  call('POST', `/api/plans/${month}/solve`, { seed: 1, timeLimitSeconds: 1 });
  t.mock.timers.tick(5000);
  const [before] = late();
  assert.ok(before.required > before.planned);
  call('POST', `/api/plans/${month}/solve`, { seed: 1, timeLimitSeconds: 1, gapsOnly: true });
  t.mock.timers.tick(5000);
  const { assignments } = call('GET', `/api/plans/${month}`).body.plan;
  assert.deepEqual(assignments.filter((a) => !a.date.startsWith(month)), []);
  assert.ok((late()[0]?.planned ?? before.required) > before.planned);
});
