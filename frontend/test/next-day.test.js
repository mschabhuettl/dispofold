// Demand for the day after (nextDay, docs/datenformat.md, "Bedarf am Folgetag"): the rule belongs to its start day, its
// window lies on the calendar day after.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createMockApi } from '../dev/mock-api.mjs';
import { messageText } from '../src/lib/codes.js';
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

// ---- the dev server ----

test('the dev server keeps the field as the backend: version 4 only with it, a body without it keeps it', () => {
  const handle = createMockApi({ month: '2027-01' });
  const call = (method, path, body = null) => {
    const out = handle(method, path, new URLSearchParams(), body, 'planner');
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
  call('PUT', `/api/dataset/demand/${key}`, { ...without, min: 2 });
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
