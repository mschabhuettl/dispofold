import { test } from 'node:test';
import assert from 'node:assert/strict';
import { dataChecks, neverNightShifts, plannableShifts } from '../src/lib/data-checks.js';

const month = '2030-03';
const person = (id, areaIds, extra = {}) => ({ id, firstName: id, lastName: 'Test', areaIds, familyRules: [], shiftMix: null, ...extra });
const base = () => ({
  areas: [{ id: 'X', name: 'Bereich X' }, { id: 'Y', name: 'Bereich Y' }, { id: 'Z', name: 'Bereich Z' }],
  shifts: [
    { id: 'X-D', areaId: 'X', code: 'X1', category: 'DAY' },
    { id: 'X-N', areaId: 'X', code: 'X2', category: 'NIGHT' },
    { id: 'Y-D', areaId: 'Y', code: 'Y1', category: 'DAY' },
  ],
  demand: [{ areaId: 'X', min: 1 }, { areaId: 'Y', min: 1 }, { areaId: 'Z', min: 0 }],
  people: [person('OK', ['X'])],
  restrictions: [],
});
const kinds = (findings, id) => findings.filter((f) => f.personId === id).map((f) => f.kind);

test('a clean dataset has no finding but the area without demand', () => {
  const findings = dataChecks(base(), { month });
  assert.deepEqual(findings.map((f) => [f.kind, f.areaId]), [['areaNoDemand', 'Z']]);
  assert.match(findings[0].text, /Bereich Z/);
  assert.ok(findings[0].todo.length > 0);
  assert.equal(findings[0].link, 'masterdata');
});

test('people without areas, without shifts in their areas, or with every shift excluded', () => {
  const d = base();
  d.people.push(person('NONE', []), person('EMPTY', ['Z']), person('NEVER', ['X']), person('PART', ['X']), person('WEEK', ['Y']));
  d.restrictions.push(
    { personId: 'NEVER', shiftId: 'X-D', weekday: 0, kind: 'NEVER' },
    { personId: 'NEVER', category: 'NIGHT', weekday: 0, kind: 'NEVER' },
    // only from the middle of the month: the shift is plannable before
    { personId: 'PART', shiftId: 'X-D', weekday: 0, kind: 'NEVER', validFrom: '2030-03-15' },
    { personId: 'PART', shiftId: 'X-N', weekday: 0, kind: 'NEVER' },
    // all seven weekdays one by one count as every day; on request is no exclusion
    ...[1, 2, 3, 4, 5, 6, 7].map((weekday) => ({ personId: 'WEEK', shiftId: 'Y-D', weekday, kind: 'NEVER' })),
    { personId: 'OK', shiftId: 'X-D', weekday: 0, kind: 'ON_REQUEST' });
  const findings = dataChecks(d, { month });
  assert.deepEqual(kinds(findings, 'NONE'), ['noArea']);
  assert.deepEqual(kinds(findings, 'EMPTY'), ['noShift']);
  assert.deepEqual(kinds(findings, 'NEVER'), ['allNever']);
  assert.deepEqual(kinds(findings, 'PART'), []);
  assert.deepEqual(kinds(findings, 'WEEK'), ['allNever']);
  assert.deepEqual(kinds(findings, 'OK'), []);
  assert.deepEqual(plannableShifts(d, d.people.find((p) => p.id === 'PART'), month).map((s) => s.id), ['X-D']);
});

test('people not employed in the month are not checked', () => {
  const d = base();
  d.people.push(person('GONE', [], { exitDate: '2030-02-28' }), person('LATER', [], { entryDate: '2030-04-01' }),
    person('EXCLUDED', [], { excludedFrom: '2030-03-01' }));
  assert.deepEqual(dataChecks(d, { month }).filter((f) => f.personId), []);
  // excluded only from the next month on: checked in this one
  d.people.push(person('NEXT', [], { excludedFrom: '2030-04-01' }));
  assert.deepEqual(dataChecks(d, { month }).filter((f) => f.personId).map((f) => f.personId), ['NEXT']);
});

test('usual distributions that do not fit', () => {
  const d = base();
  d.people.push(
    person('SUM', ['X'], { shiftMix: { categories: { DAY: 0.5, NIGHT: 0.3 }, areas: {} } }),
    person('AREA', ['X'], { shiftMix: { categories: {}, areas: { X: 0.5, Y: 0.5 } } }),
    person('CAT', ['Y'], { shiftMix: { categories: { DAY: 0.8, LATE: 0.2 }, areas: {} } }),
    person('FINE', ['X'], { shiftMix: { categories: { DAY: 0.9, NIGHT: 0.1 }, areas: { X: 1 } } }));
  const findings = dataChecks(d, { month });
  assert.deepEqual(kinds(findings, 'SUM'), ['mixSum']);
  assert.match(findings.find((f) => f.personId === 'SUM').text, /80 % statt 100 %/);
  assert.deepEqual(kinds(findings, 'AREA'), ['mixArea']);
  assert.match(findings.find((f) => f.personId === 'AREA').text, /Bereich Y/);
  assert.deepEqual(kinds(findings, 'CAT'), ['mixCategory']);
  assert.deepEqual(kinds(findings, 'FINE'), []);
});

test('the night note: in HABIT shares without nights mean no nights, in EVEN a night share does not count', () => {
  const d = base();
  d.people.push(
    person('DAYS', ['X'], { shiftMix: { categories: { DAY: 1 }, areas: {} } }),
    person('NIGHTS', ['X'], { shiftMix: { categories: { DAY: 0.8, NIGHT: 0.2 }, areas: {} } }),
    // never nights anyway: no note
    person('FAMILY', ['X'], { shiftMix: { categories: { DAY: 1 }, areas: {} },
      familyRules: [{ weekdays: [1, 2, 3, 4, 5, 6, 7], noNights: true }] }),
    // no night shift in the area: no note
    person('DAYAREA', ['Y'], { shiftMix: { categories: { DAY: 1 }, areas: {} } }),
    // never nights with a night share: the share does not count in either mode
    person('NEVERFAM', ['X'], { shiftMix: { categories: { DAY: 0.9, NIGHT: 0.1 }, areas: {} },
      familyRules: [{ weekdays: [1, 2, 3, 4, 5, 6, 7], noNights: true }] }));
  const habit = dataChecks(d, { month, rules: { nightDistribution: 'HABIT' } });
  assert.deepEqual(kinds(habit, 'DAYS'), ['noNights']);
  assert.equal(habit.find((f) => f.personId === 'DAYS').severity, 'info');
  assert.deepEqual(kinds(habit, 'NIGHTS'), []);
  assert.deepEqual(kinds(habit, 'FAMILY'), []);
  assert.deepEqual(kinds(habit, 'DAYAREA'), []);
  assert.deepEqual(kinds(habit, 'NEVERFAM'), ['nightNever']);
  const even = dataChecks(d, { month, rules: { nightDistribution: 'EVEN' } });
  assert.deepEqual(kinds(even, 'DAYS'), []);
  assert.deepEqual(kinds(even, 'NIGHTS'), ['nightIgnored']);
  assert.equal(even.find((f) => f.personId === 'NIGHTS').link, 'rules');
  assert.deepEqual(kinds(even, 'NEVERFAM'), ['nightNever']);
});

test('shifts without a category count with the category derived from their times', () => {
  const rules = { nightStart: '22:00', nightEnd: '06:00', nightMinHours: 2, nightDistribution: 'HABIT' };
  const d = base();
  d.shifts = [{ id: 'X-D', areaId: 'X', code: 'X1', category: null, start: '08:00', end: '16:00' },
    { id: 'X-N', areaId: 'X', code: 'X2', category: null, start: '20:00', end: '08:00' }];
  d.people = [person('DAY', ['X'], { shiftMix: { categories: { DAY: 1 }, areas: {} } }),
    person('NONIGHT', ['X'], { shiftMix: { categories: { DAY: 1 }, areas: {} } }),
    person('NEVERSHARE', ['X'], { shiftMix: { categories: { DAY: 0.7, NIGHT: 0.3 }, areas: {} } })];
  d.restrictions = [{ personId: 'NONIGHT', shiftId: null, category: 'NIGHT', weekday: 0, kind: 'NEVER' },
    { personId: 'NEVERSHARE', shiftId: null, category: 'NIGHT', weekday: 0, kind: 'NEVER' }];
  const findings = dataChecks(d, { month, rules });
  assert.deepEqual(kinds(findings, 'DAY'), ['noNights']);
  assert.deepEqual(kinds(findings, 'NONIGHT'), []);
  assert.deepEqual(kinds(findings, 'NEVERSHARE'), ['nightNever']);
  assert.deepEqual(kinds(dataChecks(d, { month, rules: { ...rules, nightDistribution: 'EVEN' } }), 'NEVERSHARE'), ['nightNever']);
  assert.deepEqual(plannableShifts(d, d.people[1], month, rules).map((s) => s.id), ['X-D']);
  // seven weekday restrictions: no nights either, but the solver keeps the night share (only weekday 0 counts there)
  d.restrictions = [1, 2, 3, 4, 5, 6, 7].map((weekday) => ({ personId: 'NEVERSHARE', shiftId: null, category: 'NIGHT', weekday, kind: 'NEVER' }));
  assert.deepEqual(kinds(dataChecks(d, { month, rules }), 'NEVERSHARE'), []);
});

test('never nights as the solver: a family rule on every day or NEVER for every day of the week on each night shift', () => {
  const d = base();
  const allDays = [1, 2, 3, 4, 5, 6, 7];
  d.people.push(person('FAM', ['X'], { familyRules: [{ weekdays: allDays, noNights: true }] }),
    person('FAMPART', ['X'], { familyRules: [{ weekdays: [1, 2, 3, 4, 5], noNights: true }] }),
    person('CAT', ['X']), person('SHIFT', ['X']), person('WEEK', ['X']), person('DAYONLY', ['Y']));
  d.restrictions.push({ personId: 'CAT', category: 'NIGHT', weekday: 0, kind: 'NEVER' },
    { personId: 'SHIFT', shiftId: 'X-N', weekday: 0, kind: 'NEVER' },
    // seven weekdays one by one are not "every day" for the solver
    ...allDays.map((weekday) => ({ personId: 'WEEK', shiftId: 'X-N', weekday, kind: 'NEVER' })));
  const never = Object.fromEntries(d.people.map((p) => [p.id, neverNightShifts(d, p, month)]));
  assert.deepEqual(never, { OK: false, FAM: true, FAMPART: false, CAT: true, SHIFT: true, WEEK: false, DAYONLY: true });
});

// Demand nobody can be planned for. March 2030: the 1st is a Friday, Mondays are the 4th, 11th, 18th and 25th.
const demandBase = () => ({
  areas: [{ id: 'A', name: 'Nord' }],
  shifts: [{ id: 'A-E', areaId: 'A', code: 'A1', category: 'EARLY', start: '06:00', end: '14:00' },
    { id: 'A-N', areaId: 'A', code: 'A2', category: 'NIGHT', start: '20:00', end: '04:00' }],
  demand: [{ areaId: 'A', days: ['MON'], from: '07:00', to: '13:00', min: 1 }],
  holidays: [],
  people: [person('P1', ['A']), person('P2', ['A'])],
  restrictions: [],
});
const demandFindings = (d, absences = []) => dataChecks(d, { month, absences }).filter((f) => f.kind === 'demandNoPeople');

test('demand nobody can be planned for: nobody in the area', () => {
  const d = demandBase();
  d.people = [person('P1', ['B'])];
  const [f, ...rest] = demandFindings(d);
  assert.equal(rest.length, 0);
  assert.equal(f.severity, 'warning');
  assert.equal(f.demandIndex, 0);
  assert.equal(f.areaId, 'A');
  assert.equal(f.text, 'Bereich Nord, Mo 07:00-13:00: an 4 Tagen kann niemand eingeplant werden (ab 4.3.).');
  assert.ok(f.todo.length > 0);
});

test('demand nobody can be planned for: everybody excluded, not employed or absent on the dates', () => {
  const d = demandBase();
  d.people = [person('P1', ['A'], { excludedFrom: '2030-03-18' }), person('P2', ['A'], { exitDate: '2030-03-10' })];
  assert.match(demandFindings(d)[0].text, /an 2 Tagen .* \(ab 18\.3\.\)/);
  d.people = [person('P1', ['A']), person('P2', ['A'])];
  const absences = ['P1', 'P2'].map((personId) => ({ personId, date: '2030-03-11', typeCode: 'U' }));
  assert.match(demandFindings(d, absences)[0].text, /an 1 Tag .* \(ab 11\.3\.\)/);
  // only one of them absent: the other can be planned
  assert.deepEqual(demandFindings(d, absences.slice(0, 1)), []);
});

test('demand nobody can be planned for: a holiday inside both people\'s vacation is free, unless switched off', () => {
  const d = demandBase();
  d.demand = [{ areaId: 'A', days: ['HOL'], from: '07:00', to: '13:00', min: 1 }];
  d.holidays = [{ date: '2030-03-13' }]; // a Wednesday
  d.absenceTypes = [{ code: 'U', reducesTarget: true }, { code: 'X', reducesTarget: false }];
  const vacation = (type) => ['P1', 'P2'].flatMap((personId) => ['2030-03-12', '2030-03-14']
    .map((date) => ({ personId, date, typeCode: type })));
  assert.match(demandFindings(d, vacation('U'))[0].text, /an 1 Tag .* \(ab 13\.3\.\)/);
  // an absence that does not lower the target leaves the day plannable
  assert.deepEqual(demandFindings(d, vacation('X')), []);
  assert.deepEqual(dataChecks(d, { month, absences: vacation('U'), rules: { freeInsideAbsence: false } })
    .filter((f) => f.kind === 'demandNoPeople'), []);
  // a holiday Monday with vacation Tuesday to Friday of the same week
  d.holidays = [{ date: '2030-03-11' }];
  const rest = ['P1', 'P2'].flatMap((personId) => ['2030-03-12', '2030-03-13', '2030-03-14', '2030-03-15']
    .map((date) => ({ personId, date, typeCode: 'U' })));
  assert.match(demandFindings(d, rest)[0].text, /an 1 Tag .* \(ab 11\.3\.\)/);
  assert.deepEqual(demandFindings(d, rest.filter((a) => a.date !== '2030-03-15')), []);
});

test('demand nobody can be planned for: NEVER for every shift of the time, by shift or by category', () => {
  const d = demandBase();
  d.restrictions = [{ personId: 'P1', shiftId: 'A-E', weekday: 0, kind: 'NEVER' },
    { personId: 'P2', category: 'EARLY', weekday: 1, kind: 'NEVER' }];
  assert.equal(demandFindings(d).length, 1);
  // only on another weekday: P2 can be planned on Mondays
  d.restrictions[1].weekday = 2;
  assert.deepEqual(demandFindings(d), []);
  // only on request is no exclusion
  d.restrictions[1] = { personId: 'P2', shiftId: 'A-E', weekday: 0, kind: 'ON_REQUEST' };
  assert.deepEqual(demandFindings(d), []);
});

test('demand nobody can be planned for: only shifts overlapping the time count', () => {
  const d = demandBase();
  // the night shift does not overlap 07:00-13:00, the early shift does
  d.restrictions = [{ personId: 'P1', shiftId: 'A-E', weekday: 0, kind: 'NEVER' }, { personId: 'P2', shiftId: 'A-E', weekday: 0, kind: 'NEVER' }];
  assert.equal(demandFindings(d).length, 1);
  d.restrictions = [{ personId: 'P1', shiftId: 'A-N', weekday: 0, kind: 'NEVER' }, { personId: 'P2', shiftId: 'A-N', weekday: 0, kind: 'NEVER' }];
  assert.deepEqual(demandFindings(d), []);
});

test('demand nobody can be planned for: one person available, min 0, no shift of the time', () => {
  const d = demandBase();
  d.people.push(person('B1', ['B']));
  assert.deepEqual(demandFindings(d), []);
  d.people = [];
  d.demand[0].min = 0;
  assert.deepEqual(demandFindings(d), []);
  // a window no shift of the area overlaps: nobody can be planned either
  const e = demandBase();
  e.demand[0] = { areaId: 'A', days: ['MON'], from: '15:00', to: '19:00', min: 1 };
  assert.equal(demandFindings(e).length, 1);
});

test('demand nobody can be planned for: holidays and dated rules as the solver picks the rules of an area', () => {
  const d = demandBase();
  d.holidays = [{ date: '2030-03-11', name: 'Feiertag' }];
  // a HOL rule applies on the holiday only and replaces the Monday rule there
  d.demand.push({ areaId: 'A', days: ['HOL'], from: '07:00', to: '13:00', min: 1 });
  d.restrictions = [{ personId: 'P1', shiftId: 'A-E', weekday: 0, kind: 'NEVER', validFrom: '2030-03-11', validTo: '2030-03-11' },
    { personId: 'P2', shiftId: 'A-E', weekday: 0, kind: 'NEVER', validFrom: '2030-03-11', validTo: '2030-03-11' }];
  const findings = demandFindings(d);
  assert.deepEqual(findings.map((f) => f.demandIndex), [1]);
  assert.equal(findings[0].text, 'Bereich Nord, Feiertag 07:00-13:00: an 1 Tag kann niemand eingeplant werden (ab 11.3.).');
  // without a HOL rule of the area the Monday rule applies on the holiday
  d.demand.pop();
  assert.deepEqual(demandFindings(d).map((f) => f.demandIndex), [0]);
  // a rule for the date replaces the others of the area on that date
  d.demand.push({ areaId: 'A', date: '2030-03-11', from: '07:00', to: '13:00', min: 0 });
  assert.deepEqual(demandFindings(d), []);
  d.demand[1].min = 2;
  assert.equal(demandFindings(d)[0].text, 'Bereich Nord, 11.3. 07:00-13:00: an 1 Tag kann niemand eingeplant werden (ab 11.3.).');
});

test('demand nobody can be planned for: a night shift into the morning counts on the day it starts', () => {
  const d = demandBase();
  d.shifts = [{ id: 'N', areaId: 'A', code: 'N', name: 'Nacht', start: '20:00', end: '04:00', category: 'NIGHT' }];
  d.demand = [{ areaId: 'A', days: ['MON'], date: null, from: '00:00', to: '04:00', min: 1, max: null }];
  d.people = [person('P1', ['A'])];
  // Monday 11.3. 00:00-04:00 is covered only by the night shift starting on Sunday 10.3.
  assert.match(demandFindings(d, [{ personId: 'P1', date: '2030-03-10', typeCode: 'U' }])[0].text, /an 1 Tag .* \(ab 11\.3\.\)/);
  assert.deepEqual(demandFindings(d, [{ personId: 'P1', date: '2030-03-11', typeCode: 'U' }]), []);
  d.restrictions = [{ personId: 'P1', shiftId: 'N', weekday: 7, kind: 'NEVER' }];
  assert.equal(demandFindings(d).length, 1);
});

test('little duty for the Soll: history hours against weekly hours times weeks, only with a history long enough', () => {
  const d = base();
  const entry = (personId, m, hours, extra = {}) => ({ personId, month: m, source: 'import', hours, ...extra });
  // 40 weekly hours: about 177 hours in a month of 31 days, 160 in one of 28; 25 % of that is little duty
  d.people.push(person('LOW', ['X'], { weeklyHours: 40 }), person('FULL', ['X'], { weeklyHours: 40 }),
    person('SHORT', ['X'], { weeklyHours: 40 }), person('AWAY', ['X'], { weeklyHours: 40 }));
  d.history = [
    entry('LOW', '2029-12', 44), entry('LOW', '2030-01', 44), entry('LOW', '2030-02', 40),
    entry('FULL', '2029-12', 170), entry('FULL', '2030-01', 175), entry('FULL', '2030-02', 160),
    // two months are too few to tell
    entry('SHORT', '2030-01', 10), entry('SHORT', '2030-02', 10),
    // hours credited by absences count as worked: a long holiday is not little duty
    entry('AWAY', '2029-12', 20, { absenceHours: 150 }), entry('AWAY', '2030-01', 170), entry('AWAY', '2030-02', 30, { absenceHours: 130 }),
  ];
  const findings = dataChecks(d, { month });
  assert.deepEqual(kinds(findings, 'LOW'), ['lowDuty']);
  assert.deepEqual(kinds(findings, 'FULL'), []);
  assert.deepEqual(kinds(findings, 'SHORT'), []);
  assert.deepEqual(kinds(findings, 'AWAY'), []);
  const low = findings.find((f) => f.personId === 'LOW');
  assert.equal(low.severity, 'info');
  assert.equal(low.text, 'Test LOW: wenig Dienst im Verhältnis zum Soll, 25 % der Wochenstunden in den 3 Monaten der Historie.');
  assert.match(low.todo, /nur von Hand/);
  // the threshold is a rule: at 20 % the same person is no finding; the weekly hours of the month win over today's
  assert.deepEqual(kinds(dataChecks(d, { month, rules: { lowDutyPercent: 20 } }), 'LOW'), []);
  d.history = d.history.map((e) => (e.personId === 'LOW' ? { ...e, weeklyHours: 10 } : e));
  assert.deepEqual(kinds(dataChecks(d, { month }), 'LOW'), []);
});
