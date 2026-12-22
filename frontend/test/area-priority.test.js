import { test } from 'node:test';
import assert from 'node:assert/strict';
import { groupsOf, historyOf, move, orderText, placesOf, propose, tidy } from '../src/lib/area-priority.js';

const person = (id, areaIds, dutyHistory, areaPriority) => ({ id, areaIds, dutyHistory, areaPriority });
const months = (m) => ({ shifts: Object.values(m).reduce((all, x) => {
  for (const [s, n] of Object.entries(x)) all[s] = (all[s] ?? 0) + n;
  return all;
}, {}), months: Object.fromEntries(Object.entries(m).map(([k, shifts]) => [k, { shifts }])) });

const DATASET = {
  areas: [{ id: 'AN' }, { id: 'DR' }],
  shifts: [{ id: 'AN-T', areaId: 'AN' }, { id: 'AN-N', areaId: 'AN' }, { id: 'DR-T', areaId: 'DR' }],
  people: [
    person('NEW', ['AN', 'DR'], months({ '2026-12': { 'AN-T': 20, 'DR-T': 1 } })),
    person('OLD', ['AN', 'DR'], months({ '2026-10': { 'AN-T': 2 }, '2026-11': { 'AN-N': 2 }, '2026-12': { 'AN-T': 1, GONE: 9 } })),
    person('OLD2', ['AN'], months({ '2026-10': { 'AN-T': 1 }, '2026-11': { 'AN-N': 3 }, '2026-12': { 'AN-T': 1 } })),
    person('MORE', ['AN'], months({ '2026-10': { 'AN-T': 4 }, '2026-11': { 'AN-N': 3 }, '2026-12': { 'AN-T': 1 } })),
    person('NONE', ['AN'], undefined),
    person('OTHER', ['DR'], months({ '2026-12': { 'AN-T': 30 } })),
  ],
};

test('the proposal: more months with a duty in the area first, then more duties, equal ones as one group', () => {
  assert.deepEqual(propose(DATASET, 'AN'), new Map([['MORE', 1], ['OLD', 2], ['OLD2', 2], ['NEW', 3], ['NONE', null]]));
});

test('the proposal looks at each area on its own, only at its people and at shifts that still exist', () => {
  // OLD has no duty there; OTHER has the area but only duties of another one
  assert.deepEqual(propose(DATASET, 'DR'), new Map([['NEW', 1], ['OLD', null], ['OTHER', null]]));
  assert.deepEqual(historyOf(DATASET, DATASET.people[1], 'AN'), { months: 3, duties: 5 });
});

test('a history without months (older files) counts the duties; without any duty there is no proposal', () => {
  const d = { ...DATASET, people: [person('A', ['AN'], { shifts: { 'AN-T': 2 } }), person('B', ['AN'], { shifts: { 'AN-T': 5 } })] };
  assert.deepEqual(propose(d, 'AN'), new Map([['B', 1], ['A', 2]]));
  assert.equal(propose({ ...DATASET, people: [person('A', ['AN'])] }, 'AN'), null);
});

test('the stored places of an area and back to the groups to save', () => {
  const d = { people: [person('A', ['AN'], null, { AN: 3, DR: 1 }), person('B', ['AN'], null, { AN: 1 }), person('C', ['AN']), person('D', ['DR'], null, { DR: 1 })] };
  assert.deepEqual(placesOf(d, 'AN'), new Map([['A', 3], ['B', 1], ['C', null]]));
  // no gaps between the places; whoever has none is in no group
  assert.deepEqual(groupsOf(placesOf(d, 'AN')), [['B'], ['A']]);
  assert.deepEqual(tidy(placesOf(d, 'AN')), new Map([['A', 2], ['B', 1], ['C', null]]));
});

test('moving a person: out of a group in front of or behind it, alone into the next group, and to and from no place', () => {
  const places = (o) => new Map(Object.entries(o));
  // out of the group
  assert.deepEqual(move(places({ A: 1, B: 1, C: 2 }), 'B', -1), places({ A: 2, B: 1, C: 3 }));
  assert.deepEqual(move(places({ A: 1, B: 1, C: 2 }), 'A', 1), places({ A: 2, B: 1, C: 3 }));
  // alone: joins the neighbours
  assert.deepEqual(move(places({ A: 1, B: 2, C: 3 }), 'C', -1), places({ A: 1, B: 2, C: 2 }));
  assert.deepEqual(move(places({ A: 1, B: 2, C: 3 }), 'A', 1), places({ A: 1, B: 1, C: 2 }));
  // at the ends
  assert.deepEqual(move(places({ A: 1, B: 2 }), 'A', -1), places({ A: 1, B: 2 }));
  assert.deepEqual(move(places({ A: 1, B: 2 }), 'B', 1), places({ A: 1, B: null }));
  assert.deepEqual(move(places({ A: 1, B: null }), 'B', 1), places({ A: 1, B: null }));
  assert.deepEqual(move(places({ A: 1, B: null }), 'B', -1), places({ A: 1, B: 2 }));
});

test('the text of an area in the table: how many groups, those without a place as the last one, and how it counts', () => {
  const area = { id: 'AN' };
  const d = (...places) => ({ people: places.map((n, i) => person(`P${i}`, ['AN'], null, n && { AN: n })) });
  assert.equal(orderText(d(null, null), area), '');
  assert.equal(orderText(d(1, 2, 2), area), '2 Gruppen, bevorzugt');
  assert.equal(orderText(d(1, null), { ...area, priorityMode: 'HARD' }), '2 Gruppen, streng');
  assert.equal(orderText(d(1, 1), area), 'alle gleich');
});
