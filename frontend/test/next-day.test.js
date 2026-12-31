// Demand for the day after (nextDay, docs/datenformat.md, "Bedarf am Folgetag"): the rule belongs to its start day, its
// window lies on the calendar day after.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createMockApi } from '../dev/mock-api.mjs';

const morning = { areaId: 'A', days: ['MON'], date: null, from: '05:00', to: '07:00', min: 1, max: 1, nextDay: true };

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
