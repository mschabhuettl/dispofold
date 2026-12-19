import { test } from 'node:test';
import assert from 'node:assert/strict';
import { expectedFromImport, fairnessRows, metricSpreads, monthHours, planHours, nightOutside, nightReasonText, nightStatus, sortRows, spread, standoutReasons, standouts, wishRate } from '../src/lib/fairness.js';

const people = [
  { id: 'P1', firstName: 'A', lastName: 'Alpha', weeklyHours: 40 },
  { id: 'P2', firstName: 'B', lastName: 'Beta', weeklyHours: 20 },
];
const base = { plannedHours: 0, accountAfter: 0, weekendsOff: 0, holidays: 0, unpopular: 0, singleDays: 0,
  compRestBalanceAfter: 0, historyNights: 0, historyWeekends: 0, historyHolidays: 0, historyUnpopular: 0,
  historyWishes: 0, historyWishesMet: 0, weekendsWorked: 0 };
const stats = [
  { ...base, personId: 'P1', nights: 4, wishes: 4, wishesMet: 3, weekendLoad: 1.25 },
  { ...base, personId: 'P2', nights: 3, wishes: 0, wishesMet: 0 },
  { ...base, personId: 'GONE', nights: 9, wishes: 0, wishesMet: 0 },
];

test('wish rate is null without wishes', () => {
  assert.equal(wishRate(0, 0), null);
  assert.equal(wishRate(4, 3), 0.75);
});

test('rows show the counts as they are and the loads the fairness rules compare', () => {
  const rows = fairnessRows(stats, people);
  assert.equal(rows.length, 2); // unknown person dropped
  assert.equal(rows[1].values.nights, 3); // no scaling to 40 h any more: the loads are the comparable figures
  assert.equal(rows[0].values.wishRate, 0.75);
  assert.equal(rows[0].values.weekendLoad, 1.25);
  assert.equal(rows[1].values.weekendLoad, null); // not in that comparison
});

test('spread ignores nulls; the mean of a load is the mean of the people compared', () => {
  assert.deepEqual(spread([1, null, 3]), { min: 1, max: 3, mean: 2, sd: 1, count: 2 });
  assert.equal(spread([]).mean, null);
  const s = metricSpreads(fairnessRows(stats, people));
  assert.equal(s.nights.max, 4);
  assert.equal(s.wishRate.count, 1);
  assert.equal(s.weekendLoad.count, 1);
  assert.equal(s.weekendLoad.mean, 1.25);
});

test('sorting keeps nulls last in both directions', () => {
  const rows = fairnessRows(stats, people);
  assert.deepEqual(sortRows(rows, 'wishRate', true).map((r) => r.person.id), ['P1', 'P2']);
  assert.deepEqual(sortRows(rows, 'wishRate', false).map((r) => r.person.id), ['P1', 'P2']);
  assert.deepEqual(sortRows(rows, 'nights', true).map((r) => r.person.id), ['P2', 'P1']);
  assert.deepEqual(sortRows(rows, 'name', false).map((r) => r.person.id), ['P2', 'P1']);
});

test('viewers do not get the personal metrics (wishes, hours account, compensatory rest)', async () => {
  const { METRICS, metricsFor } = await import('../src/lib/fairness.js');
  assert.equal(metricsFor(true).length, METRICS.length);
  const ids = metricsFor(false).map((m) => m.id);
  for (const id of ['wishRate', 'historyWishRate', 'accountAfter', 'compRestBalanceAfter']) assert.ok(!ids.includes(id), id);
  // the loads are planners only (the night load would tell the usual mix, restrictions or family rules)
  for (const id of ['nightLoad', 'weekendLoad', 'holidayLoad', 'unpopularLoad']) assert.ok(!ids.includes(id), id);
  assert.ok(ids.includes('nights') && ids.includes('plannedHours'));
});

test('the night tile tells whether a person is in the night comparison and why not', () => {
  const mix = { categories: { DAY: 0.9, NIGHT: 0.1 }, areas: {} };
  assert.equal(nightStatus({ nightPool: true, nightLoad: 4.236, nightMean: 3.9 }, null), 'im Nachtausgleich: Belastung 4,2, Mittel 3,9');
  assert.equal(nightStatus({ nightPool: false, nightReason: 'MIX' }, mix), 'folgt gewohnter Verteilung (10 % Nacht)');
  assert.equal(nightStatus({ nightPool: false, nightReason: 'NEVER' }, null), 'nicht im Nachtausgleich (nie Nacht)');
  // never nights wins over the night share of the usual mix: it does not count
  assert.equal(nightStatus({ nightPool: false, nightReason: 'NEVER' }, mix), 'nicht im Nachtausgleich (nie Nacht); der Nachtanteil der gewohnten Verteilung (10 %) zählt nicht');
  assert.equal(nightStatus({ nightPool: false, nightReason: 'NEVER' }, { categories: { DAY: 1 }, areas: {} }), 'nicht im Nachtausgleich (nie Nacht)');
  assert.equal(nightStatus({ nightPool: false, nightReason: null }, null), 'nicht im Nachtausgleich');
  // viewers get none of the figures
  assert.equal(nightStatus({ nightPool: null, nightReason: null }, null), null);
  assert.equal(nightStatus({}, null), null);
});

test('people outside the night comparison are marked with the reason', () => {
  assert.equal(nightOutside({ nightPool: true }), null);
  assert.equal(nightOutside({ nightPool: null }), null);
  assert.equal(nightOutside({ nightPool: false, nightReason: 'MIX' }), 'MIX');
  assert.equal(nightOutside({ nightPool: false, nightReason: 'NEVER' }), 'NEVER');
  assert.equal(nightOutside({ nightPool: false, nightReason: null }), 'OUT');
  assert.equal(nightReasonText('MIX'), 'gewohnte Verteilung');
  assert.equal(nightReasonText('NEVER'), 'nie Nacht');
});

test('the rest of an account correction as text', async () => {
  const { accountRestText } = await import('../src/lib/fairness.js');
  assert.equal(accountRestText({ accountRest: 13.2, accountCap: 184.8 }), '13,2 h fehlen, das Ziel ist schon bei der Obergrenze von 184,8 h');
  assert.equal(accountRestText({ accountRest: -32, accountCap: 184.8 }), '32,0 h Plus bleiben, das Ziel ist schon bei 0 h');
  const { accountRestShort } = await import('../src/lib/fairness.js');
  assert.equal(accountRestShort({ accountRest: 13.2, accountCap: 184.8 }), '13,2 h fehlen (Obergrenze 184,8 h)');
  assert.equal(accountRestShort({ accountRest: -32, accountCap: 184.8 }), '32,0 h Plus bleiben');
});

test('"Fällt auf": duty counts at least twice the mean and three above it, the same for both roles', () => {
  const many = Array.from({ length: 10 }, (_, i) => ({ id: `Q${i}`, firstName: 'X', lastName: `N${i}`, weeklyHours: 40 }));
  // nights: mean 2; weekends: mean 1.3, Q2 has twice that but not three more
  const nights = [11, 5, 1, 0, 1, 0, 1, 0, 1, 0];
  const weekends = [1, 1, 4, 1, 1, 1, 1, 1, 1, 1];
  const stats = many.map((p, i) => ({ personId: p.id, nights: nights[i], weekendsWorked: weekends[i], holidays: 0, unpopular: 0,
    nightLoad: i === 3 ? 99 : 1, accountAfter: i === 4 ? -400 : 0, wishes: 4, wishesMet: i === 5 ? 0 : 4 }));
  const rows = fairnessRows(stats, many);
  const found = standouts(rows);
  // Q1: 5 nights is 2.5 times the mean 2 but only 3 above it: still in; Q2: 4 weekends, mean 1.3, 2.7 above: out
  assert.deepEqual(found.map((x) => [x.person.id, x.metric.id, x.value, x.mean]), [['Q0', 'nights', 11, 2], ['Q1', 'nights', 5, 2]]);
  // loads, account and wishes never stand out: counts only
  assert.ok(found.every((x) => ['nights', 'weekendsWorked', 'holidays', 'unpopular'].includes(x.metric.id)));
  // with the person's stats, which the reasons need (the usual mix)
  assert.ok(found.every((x) => x.stats === rows.find((r) => r.person === x.person).stats));
  assert.equal(standouts(rows, 1).length, 1);
  // at most five by default
  const crowd = Array.from({ length: 40 }, (_, i) => ({ id: `C${i}`, firstName: 'X', lastName: `C${i}`, weeklyHours: 40 }));
  const crowdRows = fairnessRows(crowd.map((p, i) => ({ personId: p.id, nights: i < 8 ? 10 : 0 })), crowd);
  assert.equal(standouts(crowdRows).length, 5);
  // everybody alike: nothing stands out
  assert.deepEqual(standouts(fairnessRows(many.map((p) => ({ personId: p.id, nights: 3 })), many)), []);
});

test('hours against the goal: planned plus credited minus the scaled goal, null without a goal (viewers)', async () => {
  const { metricValue, metricsFor, KEY_METRICS } = await import('../src/lib/fairness.js');
  assert.equal(metricValue({ plannedHours: 150, creditedHours: 8, goalHours: 160, scaledGoalHours: 150 }, 'hoursVsGoal'), 8);
  assert.equal(metricValue({ plannedHours: 150, creditedHours: 8, goalHours: 160, scaledGoalHours: null }, 'hoursVsGoal'), -2);
  assert.equal(metricValue({ plannedHours: 150, creditedHours: null, goalHours: null, scaledGoalHours: null }, 'hoursVsGoal'), null);
  // the key figures: four for planners, viewers without the hours chart
  assert.deepEqual(metricsFor(true).filter((m) => KEY_METRICS.includes(m.id)).map((m) => m.id).sort(), [...KEY_METRICS].sort());
  assert.deepEqual(metricsFor(false).filter((m) => KEY_METRICS.includes(m.id)).map((m) => m.id).sort(), ['holidays', 'nights', 'weekendsWorked']);
});

test('the sentences of "Fällt auf"', async () => {
  const { t } = await import('../src/lib/texts.js');
  assert.equal(t('fairness.standout.nights', { value: '11', mean: '4' }), 'hat 11 Nächte, der Schnitt sind 4.');
  assert.equal(t('fairness.standout.weekendsWorked', { value: '5', mean: '1,3' }), 'hat 5 Wochenenden im Dienst, der Schnitt sind 1,3.');
});

test('Fällt auf: the reasons the data give (Vorgaben, pinned duties, wishes, never-restrictions, usual mix)', async () => {
  const { t } = await import('../src/lib/texts.js');
  const dataset = {
    shifts: [{ id: 'T', areaId: 'A', code: 'T1', category: 'DAY' }, { id: 'S', areaId: 'A', code: 'S1', category: 'LATE' },
      { id: 'N', areaId: 'A', code: 'N1', category: 'NIGHT', unpopular: true }],
    holidays: [{ date: '2027-01-06' }],
    restrictions: [{ personId: 'P1', shiftId: 'T', kind: 'NEVER' }, { personId: 'P1', shiftId: 'S', kind: 'ON_REQUEST' },
      { personId: 'P2', shiftId: null, category: 'NIGHT', kind: 'NEVER', weekday: 2 }],
  };
  const dates = ['2027-01-04', '2027-01-05', '2027-01-06', '2027-01-09', '2027-01-10'];
  const person = { id: 'P1', areaIds: ['A'], shiftMix: { categories: { NIGHT: 0.6 } } };
  const period = { fixed: [{ personId: 'P1', date: '2027-01-04', shiftId: 'N' }, { personId: 'P1', date: '2027-01-05', shiftId: 'T' }],
    wishes: [{ personId: 'P1', date: '2027-01-09', kind: 'SHIFT', shiftId: 'N' }, { personId: 'P1', date: '2027-01-10', kind: 'DUTY' },
      { personId: 'P2', date: '2027-01-09', kind: 'SHIFT', shiftId: 'N' }] };
  const plan = { assignments: [{ personId: 'P1', date: '2027-01-04', shiftId: 'N', pinned: true },
    { personId: 'P1', date: '2027-01-06', shiftId: 'N', pinned: true }, { personId: 'P1', date: '2027-01-10', shiftId: 'N', pinned: false }] };
  const data = { dataset, period, plan, dates };
  // nights: Vorgabe and pinned on two days, one wish for a night, a never-restriction on the day shift, the usual mix
  assert.deepEqual(standoutReasons({ person, metric: { id: 'nights' }, stats: { nightPool: false, nightReason: 'MIX' } }, data), [
    '2 Dienste davon als Vorgabe oder fixiert', '1 Wunsch danach', 'Einschränkung „nie“ für T1', 'folgt gewohnter Verteilung (60 % Nacht)']);
  // weekends: the night wish on a Saturday and the duty wish on a Sunday count, the Vorgaben on weekdays do not
  assert.deepEqual(standoutReasons({ person, metric: { id: 'weekendsWorked' }, stats: {} }, data), ['2 Wünsche danach']);
  // holidays: the pinned night on the holiday
  assert.deepEqual(standoutReasons({ person, metric: { id: 'holidays' }, stats: {} }, data), ['1 Dienst davon als Vorgabe oder fixiert']);
  // a never-restriction on a weekday explains weekends (with the person's wish for a Saturday night)
  assert.deepEqual(standoutReasons({ person: { id: 'P2', areaIds: ['A'] }, metric: { id: 'weekendsWorked' }, stats: {} }, data),
    ['1 Wunsch danach', 'Einschränkungen „nie“ an Werktagen']);
  // nothing in the data: no reason; without inputs and plan (viewers) only what the master data say
  assert.deepEqual(standoutReasons({ person: { id: 'P3', areaIds: ['A'] }, metric: { id: 'nights' }, stats: {} }, data), []);
  assert.deepEqual(standoutReasons({ person, metric: { id: 'unpopular' }, stats: {} }, { dataset, dates }), ['Einschränkung „nie“ für T1']);
  // with the rules a night is what the night window says, as the figure counts it: a late shift into the night is one
  const rules = { nightStart: '22:00', nightEnd: '06:00', nightMinHours: 3 };
  const late = { ...dataset, shifts: [{ id: 'L', areaId: 'A', code: 'L1', category: 'LATE', start: '16:00', end: '02:00' }] };
  const latePeriod = { fixed: [{ personId: 'P1', date: '2027-01-04', shiftId: 'L' }], wishes: [] };
  assert.deepEqual(standoutReasons({ person: { id: 'P1', areaIds: ['A'] }, metric: { id: 'nights' }, stats: {} }, { dataset: late, period: latePeriod, rules, dates }),
    ['1 Dienst davon als Vorgabe oder fixiert']);
  assert.equal(t('fairness.standout.reasons', { list: 'a; b' }), 'Möglicher Grund: a; b.');
});

test('the hours of a month: what is left for duties is the Soll less credited and expected absences', () => {
  const s = { targetHours: 160, creditedHours: 24, expectedAbsenceHours: 16, plannedHours: 120 };
  assert.deepEqual(monthHours(s), { target: 160, credited: 24, expected: 16, available: 120, planned: 120 });
  // without history months nothing is expected; viewers get no credited hours
  assert.deepEqual(monthHours({ targetHours: 160, creditedHours: 24, plannedHours: 0 }),
    { target: 160, credited: 24, expected: null, available: 136, planned: 0 });
  assert.equal(monthHours({ targetHours: 160, plannedHours: 12 }).available, 160);
  // never below 0
  assert.equal(monthHours({ targetHours: 40, creditedHours: 32, expectedAbsenceHours: 16, plannedHours: 0 }).available, 0);
});

test('the absences to expect are approximate while a month of the twelve before has absence hours from the import', () => {
  const entry = (month, source, absenceHours) => ({ personId: 'P1', month, source, absenceHours });
  assert.equal(expectedFromImport([entry('2027-03', 'import', 24)], 'P1', '2027-04'), true);
  assert.equal(expectedFromImport([entry('2026-04', 'import', 24)], 'P1', '2027-04'), true);
  // not counted: more than twelve months before, the month itself or later, closed in Dispofold, without absence hours
  assert.equal(expectedFromImport([entry('2026-03', 'import', 24), entry('2027-04', 'import', 8),
    entry('2027-03', 'plan', 16), entry('2027-02', 'import', undefined)], 'P1', '2027-04'), false);
  assert.equal(expectedFromImport([{ ...entry('2027-03', 'import', 24), personId: 'P2' }], 'P1', '2027-04'), false);
  assert.equal(expectedFromImport(undefined, 'P1', '2027-04'), false);
});

test('the hours of the plan add up the people and keep the demand', () => {
  const people = [{ targetHours: 160, creditedHours: 24, expectedAbsenceHours: 16, plannedHours: 120 },
    { targetHours: 80, creditedHours: 0, plannedHours: 84 }];
  assert.deepEqual(planHours(people, 300), { target: 240, credited: 24, expected: 16, available: 200, planned: 204, demand: 300 });
  assert.equal(planHours([], undefined).demand, null);
});
