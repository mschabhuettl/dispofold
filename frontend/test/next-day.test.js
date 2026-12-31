// Demand for the day after (nextDay, docs/datenformat.md, "Bedarf am Folgetag"): the rule belongs to its start day, its
// window lies on the calendar day after.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createMockApi } from '../dev/mock-api.mjs';
import { gapLabel } from '../src/lib/candidates.js';
import { messageText } from '../src/lib/codes.js';
import { dataChecks } from '../src/lib/data-checks.js';
import { buildFunctionRows, gapColumn, gapInMonth, gapLine } from '../src/lib/functions-model.js';
import { demandGroups, fromForm, itemLabel, toForm } from '../src/lib/masterdata-edit.js';

const WEEK = ['MON', 'TUE', 'WED', 'THU', 'FRI', 'SAT', 'SUN'];
const morning = { areaId: 'A', days: ['MON'], date: null, from: '05:00', to: '07:00', min: 1, max: 1, nextDay: true };

test('the form writes the field only when ticked, and takes it back with false', () => {
  const { nextDay, ...plain } = morning;
  assert.equal(toForm('demand', morning).nextDay, true);
  assert.equal(toForm('demand', plain).nextDay, false);
  assert.equal('nextDay' in fromForm('demand', toForm('demand', plain), plain), false);
  assert.deepEqual(fromForm('demand', { ...toForm('demand', plain), nextDay: true }, plain), morning);
  assert.deepEqual(fromForm('demand', toForm('demand', morning), morning), morning);
  // without the field the server would keep it
  assert.equal(fromForm('demand', { ...toForm('demand', morning), nextDay: false }, morning).nextDay, false);
});

test('a window on the day after begins and ends there: Von before Bis', () => {
  const form = (from, to, next = true) => () => fromForm('demand', { ...toForm('demand', morning), from, to, nextDay: next }, null);
  for (const [from, to] of [['23:00', '05:00'], ['05:00', '05:00'], ['05:00', '00:00'], ['00:00', '00:00']]) {
    assert.throws(form(from, to), /Am Folgetag.*„Von“ muss vor „Bis“/, `${from}-${to}`);
    assert.doesNotThrow(form(from, to, false));
  }
  assert.doesNotThrow(form('00:00', '23:59'));
  assert.doesNotThrow(form('5:00', '10:00'));
});

test('the rows of a day type: the windows of the day itself first, then those of the day after', () => {
  const rule = (from, more = {}) => ({ areaId: 'A', days: WEEK, from, ...more });
  const demand = [rule('05:00', { nextDay: true }), rule('23:00'), rule('00:00', { nextDay: true }), rule('06:30'),
    { areaId: 'A', date: '2030-03-04', from: '01:00', nextDay: true }, { areaId: 'A', date: '2030-03-04', from: '07:00' }];
  assert.deepEqual(demandGroups(demand, [{ id: 'A' }])[0].rows.map((r) => r.index), [3, 1, 2, 0, 5, 4]);
});

test('questions and buttons tell the rule from one of the day itself', () => {
  assert.equal(itemLabel('demand', morning), 'Bedarfsregel A Mo 05:00-07:00 am Folgetag');
  assert.equal(itemLabel('demand', { ...morning, nextDay: undefined }), 'Bedarfsregel A Mo 05:00-07:00');
});

test('the messages of the server name the rule or the date', () => {
  assert.match(messageText({ code: 'import.badNextDayWindow', params: { areaId: 'A', index: 2 } }), /^Bedarfsregel Nr\. 3 in Bereich A: .*Folgetag.*„Von“ vor „Bis“/);
  assert.match(messageText({ code: 'import.nextDayLate', params: { areaId: 'A', index: 0, minutes: 810, maxMinutes: 720 } }),
    /^Bedarfsregel Nr\. 1 in Bereich A: .*Folgetag endet 13,5 h nach Mitternacht.*höchstens 12,0 h/);
  assert.match(messageText({ code: 'import.nextDayReplacesDay', params: { areaId: 'A', date: '2027-01-06' } }), /^Bereich A: Am 06\.01\.2027 .*nur Bedarf am Folgetag/);
});

// ---- Prüfen. March 2030: the 1st is a Friday, Mondays are the 4th, 11th, 18th and 25th, the 31st is a Sunday. ----

const month = '2030-03';
const person = (id) => ({ id, firstName: id, lastName: 'Test', areaIds: ['A'], familyRules: [] });
const base = (demand) => ({ areas: [{ id: 'A', name: 'Nord' }], holidays: [], people: [person('P1')], restrictions: [], demand,
  shifts: [{ id: 'E', areaId: 'A', code: 'A1', category: 'EARLY', start: '06:00', end: '14:00' }, { id: 'N', areaId: 'A', code: 'A2', category: 'NIGHT', start: '20:00', end: '07:00' }] });
const found = (d, kind, more = {}) => dataChecks(d, { month, ...more }).filter((f) => f.kind === kind);
const away = (...dates) => ({ absences: dates.map((date) => ({ personId: 'P1', date, typeCode: 'U' })) });
const never = (shiftId) => ({ personId: 'P1', shiftId, weekday: 0, kind: 'NEVER' });

test('nobody to plan: the window of the day after is covered by the night of the start day or an early duty after it', () => {
  const d = base([morning]);
  assert.deepEqual(found(d, 'demandNoPeople'), []);
  // the early duty of Monday itself is over long before Tuesday 05:00
  d.restrictions = [never('N')];
  assert.deepEqual(found(d, 'demandNoPeople', away('2030-03-11')), []);
  assert.match(found(d, 'demandNoPeople', away('2030-03-12'))[0].text, /^Bereich Nord, Mo 05:00-07:00 am Folgetag: an 1 Tag .*\(ab 11\.3\.\)/);
  // the night: on the start day, not on the day before it
  d.restrictions = [never('E')];
  assert.deepEqual(found(d, 'demandNoPeople', away('2030-03-10', '2030-03-12')), []);
  assert.match(found(d, 'demandNoPeople', away('2030-03-11'))[0].text, /an 1 Tag .*\(ab 11\.3\.\)/);
});

test('nobody to plan: after the last day of the month only its night counts, the next month has its own plan', () => {
  const d = base([{ ...morning, days: ['SUN'] }]);
  assert.deepEqual(found(d, 'demandNoPeople'), []);
  d.restrictions = [never('N')];
  assert.match(found(d, 'demandNoPeople')[0].text, /an 1 Tag .*\(ab 31\.3\.\)/);
});

test('a window that ends later than the longest duty after midnight, also without a minimum', () => {
  const d = base([{ ...morning, min: 0, from: '05:00', to: '12:00' }, { ...morning, min: 0, from: '05:00', to: '12:30' }, { ...morning, from: '05:00', to: '12:30', nextDay: undefined }]);
  const late = found(d, 'nextDayLate', { rules: { maxDutyHours: 12 } });
  assert.deepEqual(late.map((f) => [f.severity, f.areaId, f.demandIndex]), [['warning', 'A', 0], ['warning', 'A', 1]]);
  assert.match(late[1].text, /^Bereich Nord, Mo 05:00-12:30 am Folgetag: .*höchstens 12 Stunden/);
  // the latest start is 23:59, so a window that ends exactly at the longest duty (12:00 for 12 h) cannot be covered to its end
  assert.deepEqual(found(d, 'nextDayLate', { rules: { maxDutyHours: 12.5 } }).map((f) => f.demandIndex), [1]);
  assert.deepEqual(found(d, 'nextDayLate', { rules: { maxDutyHours: 12.6 } }), []);
  assert.match(found(d, 'nextDayLate', { rules: { maxDutyHours: 11.5 } })[0].text, /höchstens 11,5 Stunden/);
  // whole minutes, as the server counts them: 8.2 * 60 is a little less than 492, rounded 492
  d.demand = [{ ...morning, to: '08:11' }];
  assert.deepEqual(found(d, 'nextDayLate', { rules: { maxDutyHours: 8.2 } }), []);
  d.demand = [{ ...morning, to: '08:12' }];
  assert.equal(found(d, 'nextDayLate', { rules: { maxDutyHours: 8.2 } }).length, 1);
  // a single date outside the month concerns another month
  d.demand = [{ ...morning, days: null, date: '2030-04-02', to: '15:00' }];
  assert.deepEqual(found(d, 'nextDayLate', { rules: { maxDutyHours: 12 } }), []);
});

test('a date with windows on the day after only has no demand of its own', () => {
  const dated = { ...morning, days: null, date: '2030-03-11' };
  const all = { areaId: 'A', days: WEEK, from: '07:00', to: '13:00', min: 1 };
  const d = base([all, dated, { ...dated, from: '03:00', to: '05:00' }]);
  const [f, ...more] = found(d, 'nextDayReplacesDay');
  assert.deepEqual([f.severity, f.areaId, f.demandIndex, more.length], ['warning', 'A', 1, 0]);
  assert.match(f.text, /^Bereich Nord: Am 11\.3\. /);
  // with a window of the day itself, in another area or another month: none
  assert.equal(found(base([all, dated, { ...all, days: null, date: '2030-03-11' }]), 'nextDayReplacesDay').length, 0);
  assert.equal(found(base([all, dated, { ...all, areaId: 'B', days: null, date: '2030-03-11' }]), 'nextDayReplacesDay').length, 1);
  assert.equal(found(base([all, { ...dated, date: '2030-04-11' }]), 'nextDayReplacesDay').length, 0);
});

test('holiday demand on the day after only takes the demand of the weekday away from every holiday', () => {
  const all = { areaId: 'A', days: WEEK, from: '07:00', to: '13:00', min: 1 };
  const holiday = { ...morning, days: ['HOL'] };
  const [f, ...more] = found(base([all, { ...morning, days: [...WEEK, 'HOL'] }]), 'holidayOnlyNextDay');
  assert.deepEqual([f.severity, f.areaId, f.demandIndex, more.length], ['warning', 'A', 1, 0]);
  assert.match(f.text, /^Bereich Nord: .*Feiertage.*Folgetag/);
  assert.equal(found(base([all, holiday]), 'holidayOnlyNextDay').length, 1);
  // a holiday window of the day itself, no holiday demand at all, or no weekday demand to lose
  assert.equal(found(base([all, holiday, { ...all, days: ['HOL'] }]), 'holidayOnlyNextDay').length, 0);
  assert.equal(found(base([all, morning]), 'holidayOnlyNextDay').length, 0);
  assert.equal(found(base([holiday, morning]), 'holidayOnlyNextDay').length, 0);
  assert.equal(found(base([{ ...all, areaId: 'B' }, holiday]), 'holidayOnlyNextDay').length, 0);
});

// ---- Funktionen ----

test('Funktionen: a gap on the first of the next month stands at the last day, whose night can cover it, with its date', () => {
  const gap = (from, to) => ({ areaId: 'A', from: `${from}:00`, to: `${to}:00`, required: 1, planned: 0 });
  const { rows } = buildFunctionRows({ dataset: { ...base([{ ...morning, days: WEEK }]), absenceTypes: [] }, period: {}, plan: { status: 'SOLVED', assignments: [] }, month,
    gaps: [gap('2030-03-05T05:00', '2030-03-05T07:00'), gap('2030-04-01T05:00', '2030-04-01T07:00')] });
  const { cells } = rows.find((r) => r.type === 'gaps');
  assert.deepEqual(cells.flatMap((c, i) => (c.kind === 'gaps' ? [i + 1] : [])), [5, 31]);
  assert.deepEqual(cells[4].gaps.map((g) => gapLine(g)), [{ count: 1, from: '05:00', to: '07:00' }]);
  assert.deepEqual(cells[30].gaps.map((g) => gapLine(g)), [{ count: 1, from: 'Mo 01.04. 05:00', to: '07:00' }]);
  // the same in the Dienstplan, and in the list of who can take it
  const after = gapInMonth(gap('2030-04-01T05:00', '2030-04-01T07:00'), '2030-03-31');
  assert.deepEqual([gapColumn(after, '2030-03-31'), gapLabel(after, 'Bereich A')], ['2030-03-31', 'Bereich A, Mo 01.04. 05:00-07:00: fehlt 1']);
  const within = gap('2030-03-31T19:00', '2030-04-01T07:00');
  assert.deepEqual([gapInMonth(within, '2030-03-31'), gapColumn(within, '2030-03-31')], [within, '2030-03-31']);
});

test('the dev server counts the demand of the last day into the next month, as the backend does', () => {
  const handle = createMockApi({ month: '2027-01' });
  const call = (method, path, body = null) => {
    const { revision } = handle('GET', '/api/dataset', new URLSearchParams(), null, 'planner').body;
    return handle(method, path, new URLSearchParams(), body, 'planner', { 'if-match': String(revision) }).body;
  };
  // 31 January 2027 is a Sunday
  call('POST', '/api/dataset/demand', { ...morning, areaId: 'TS', days: ['SUN'] });
  const last = call('GET', '/api/plans/2027-01/coverage/TS').at(-1);
  assert.deepEqual([last.from, last.to, last.required], ['2027-02-01T05:00:00', '2027-02-01T07:00:00', 1]);
  assert.equal(call('GET', '/api/plans/2027-02/coverage/TS').some((s) => s.from.startsWith('2027-02-01T05')), false);
});

// ---- the dev server ----

test('the dev server keeps the field as the backend: version 4 only with it, a body without it keeps it', () => {
  const handle = createMockApi({ month: '2027-01' });
  const call = (method, path, body = null) => {
    const { revision } = handle('GET', '/api/dataset', new URLSearchParams(), null, 'planner').body;
    const out = handle(method, path, new URLSearchParams(), body, 'planner', { 'if-match': String(revision) });
    assert.ok((out.status ?? 200) < 300, `${method} ${path}: ${JSON.stringify(out.body)}`);
    return out.body;
  };
  const read = () => call('GET', '/api/dataset');
  // Monday 4 January 2027: the window lies on Tuesday
  const required = () => call('GET', '/api/plans/2027-01/coverage/TS').filter((s) => s.required > 0 && s.from.startsWith('2027-01-05')).map((s) => s.from.slice(11, 16));
  const before = read().demand.length;
  assert.deepEqual(required(), ['08:00']);
  const key = Number(call('POST', '/api/dataset/demand', { ...morning, areaId: 'TS' }).key);
  assert.equal(key, before);
  assert.deepEqual([read().version, read().demand[key].nextDay], [4, true]);
  assert.deepEqual(required(), ['05:00', '08:00']);
  const { nextDay, ...without } = read().demand[key];
  call('PUT', `/api/dataset/demand/${key}`, { ...without, min: 2, max: 2 });
  assert.deepEqual([read().demand[key].min, read().demand[key].nextDay], [2, true]);
  // the exported data are read again
  const exported = handle('GET', '/api/data/anonymized', new URLSearchParams('month=2027-01'), null, 'planner').body;
  assert.equal(exported.dataset.version, 4);
  assert.equal(handle('POST', '/api/import/dataset', new URLSearchParams('replace=true'), exported.dataset, 'planner').status ?? 200, 200);
  call('PUT', `/api/dataset/demand/${key}`, { ...without, nextDay: false });
  assert.equal('nextDay' in read().demand[key], false);
  assert.equal(read().version, 2);
  const shift = read().shifts[0];
  call('PUT', `/api/dataset/shifts/${shift.id}`, { ...shift, resting: true });
  assert.equal(read().version, 3);
  call('PUT', `/api/dataset/demand/${key}`, { ...without, nextDay: true });
  assert.equal(read().version, 4);
  call('DELETE', `/api/dataset/demand/${key}`);
  assert.deepEqual([read().version, read().demand.length], [3, before]);
});
