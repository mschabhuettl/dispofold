import { test } from 'node:test';
import assert from 'node:assert/strict';
import { messageText } from '../src/lib/codes.js';
import { conflictDecision, demandGroups, demandToText, familyText, fromForm, inUseQuestion, itemLabel, keyOf, number, restrictionFromForm, restrictionText, shownWholeDay, time, toForm } from '../src/lib/masterdata-edit.js';

const person = { id: 'P1', firstName: 'Anna', lastName: 'Beispiel', shortName: 'ABE', weeklyHours: 40, areaIds: ['AN'], hoursAccount: 2.5,
  compRestBalance: 1, familyRules: [{ weekdays: [2, 4], latestEnd: '18:00:00', earliestStart: null, noNights: true, note: 'Kind' }],
  externalId: '18', entryDate: '2026-12-14', exitDate: null };

test('numbers and times from inputs', () => {
  assert.equal(number('38,5', 'x'), 38.5);
  assert.equal(number(' 0 ', 'x'), 0);
  assert.throws(() => number('', 'Wochenstunden'), /Wochenstunden/);
  assert.throws(() => number('abc', 'x'));
  assert.equal(time('6:30', 'x'), '06:30');
  assert.equal(time('19:00:00', 'x'), '19:00');
  assert.equal(time('', 'x'), null);
  assert.throws(() => time('25:00', 'Beginn'), /Beginn/);
  assert.throws(() => time('12.30', 'x'));
});

test('a person round-trips through the form; empty inputs become null', () => {
  const values = toForm('people', person);
  assert.equal(values.familyRules[0].latestEnd, '18:00');
  assert.deepEqual(values.familyRules[0].weekdays, ['2', '4']);
  const back = fromForm('people', values, person);
  assert.deepEqual(back, { ...person, familyRules: [{ ...person.familyRules[0], latestEnd: '18:00' }] });
  const changed = fromForm('people', { ...values, shortName: ' ', externalId: '', exitDate: '2027-06-30', weeklyHours: '30' }, person);
  assert.equal(changed.shortName, null);
  assert.equal(changed.externalId, null);
  assert.equal(changed.exitDate, '2027-06-30');
  assert.equal(changed.weeklyHours, 30);
  assert.throws(() => fromForm('people', { ...values, exitDate: '2026-01-01' }, person), /Austritt/);
  assert.throws(() => fromForm('people', { ...values, lastName: '' }, person), /Nachname/);
  assert.throws(() => fromForm('people', { ...values, familyRules: [{ weekdays: [], noNights: true }] }, person), /Wochentag/);
  // the usual lengths: sorted, absent while never set, an empty set clears them
  assert.equal('usualLengths' in fromForm('people', { ...values, usualLengths: [] }, person), false);
  assert.deepEqual(fromForm('people', { ...values, usualLengths: [12, 10] }, person).usualLengths, [10, 12]);
  const withUsual = { ...person, usualLengths: [12] };
  assert.deepEqual(toForm('people', withUsual).usualLengths, [12]);
  assert.deepEqual(fromForm('people', { ...toForm('people', withUsual), usualLengths: [] }, withUsual).usualLengths, []);
  // the usual distribution names an area by its name
  const mixValues = { ...values, areaIds: ['AN'], shiftMix: { categories: {}, areas: { AN: '120' } } };
  assert.throws(() => fromForm('people', mixValues, person, (id) => ({ AN: 'Notrufannahme' })[id]), (e) => e.message.includes('„Notrufannahme“') && !e.message.includes('„AN“'));
});

test('new people and shifts are sent without id, areas and absence types with their code', () => {
  const p = fromForm('people', { ...toForm('people', null), firstName: 'Neu', lastName: 'Person', weeklyHours: '20' });
  assert.equal('id' in p, false);
  assert.equal(p.hoursAccount, 0);
  assert.deepEqual(p.familyRules, []);
  const s = fromForm('shifts', { ...toForm('shifts', null), areaId: 'AN', code: 'F1', name: 'Früh', start: '06:30', end: '14:30' });
  assert.deepEqual(s, { areaId: 'AN', code: 'F1', name: 'Früh', start: '06:30', end: '14:30', category: null, color: null, unpopular: false });
  assert.deepEqual(fromForm('areas', { id: 'AN', name: 'Notrufannahme', color: '#0F766E' }), { id: 'AN', name: 'Notrufannahme', color: '#0F766E' });
  assert.deepEqual(fromForm('absenceTypes', { code: 'U', name: 'Urlaub', reducesTarget: true, chargesAccount: false, compensatoryRest: false, color: '' }),
    { code: 'U', name: 'Urlaub', reducesTarget: true, chargesAccount: false, compensatoryRest: false, sick: false, wholeDay: null, credit: null, color: null });
  // the whole calendar day: shown with its default (every type but the sick note's), stored only where it differs
  assert.equal(toForm('absenceTypes', { code: 'U', reducesTarget: true }).wholeDay, true);
  assert.equal(toForm('absenceTypes', { code: 'U' }).wholeDay, false);
  assert.equal(toForm('absenceTypes', { code: 'ER', reducesTarget: true, compensatoryRest: true }).wholeDay, true);
  assert.equal(toForm('absenceTypes', { code: 'K', reducesTarget: true, sick: true }).wholeDay, false);
  assert.equal(toForm('absenceTypes', { code: 'K', sick: true, wholeDay: true }).wholeDay, true);
  assert.equal(fromForm('absenceTypes', { code: 'U', name: 'Urlaub', reducesTarget: true, wholeDay: true }, { code: 'U', wholeDay: false }).wholeDay, null);
  assert.equal(fromForm('absenceTypes', { code: 'U', name: 'Urlaub', reducesTarget: true, wholeDay: false }).wholeDay, false);
  assert.equal(fromForm('absenceTypes', { code: 'ER', name: 'Ersatzruhe', reducesTarget: true, compensatoryRest: true, wholeDay: false }).wholeDay, false);
  // a stored no for compensatory rest is shown as no and stays when opened and saved unchanged
  const storedNo = { code: 'ER', name: 'Ersatzruhe', reducesTarget: true, compensatoryRest: true, color: '#8FD3C7', wholeDay: false };
  assert.equal(toForm('absenceTypes', storedNo).wholeDay, false);
  assert.equal(fromForm('absenceTypes', toForm('absenceTypes', storedNo), storedNo).wholeDay, false);
  assert.equal(fromForm('absenceTypes', { code: 'ER', name: 'Ersatzruhe', reducesTarget: true, compensatoryRest: true, wholeDay: true }).wholeDay, null);
  assert.equal(fromForm('absenceTypes', { code: 'K', name: 'Krank', sick: true, wholeDay: true }).wholeDay, true);
  // the sick note's type: set and cleared again on the stored type
  assert.equal(fromForm('absenceTypes', { code: 'K', name: 'Krank', sick: true }).sick, true);
  assert.equal(fromForm('absenceTypes', { code: 'K', name: 'Krank', sick: false }, { code: 'K', sick: true }).sick, false);
  // the credit of the replaced duty; switching back clears it on the stored type
  assert.equal(fromForm('absenceTypes', { code: 'K', name: 'Krank', reducesTarget: true, credit: 'PLANNED_DUTY' }).credit, 'PLANNED_DUTY');
  assert.equal(fromForm('absenceTypes', { code: 'K', name: 'Krank', reducesTarget: true, credit: 'WEEKLY_HOURS' },
    { code: 'K', credit: 'PLANNED_DUTY' }).credit, null);
  // a day off for 24 or 31 December: kept on save
  assert.equal(fromForm('absenceTypes', { code: 'EX', name: 'Ersatz', reducesTarget: true, credit: 'FREE_DAY_HOURS' }, { code: 'EX', credit: 'FREE_DAY_HOURS' }).credit, 'FREE_DAY_HOURS');
  const dayOff = { code: 'EX', name: 'Ersatz', reducesTarget: true, credit: 'FREE_DAY_HOURS' };
  assert.equal(fromForm('absenceTypes', toForm('absenceTypes', dayOff), dayOff).credit, 'FREE_DAY_HOURS'); // opened and saved unchanged
  const existing = { id: 'SN1', areaId: 'AN', code: 'F1', name: 'Früh', start: '06:30:00', end: '14:30:00', category: 'EARLY', color: '#fff', unpopular: false };
  assert.equal(fromForm('shifts', toForm('shifts', existing), existing).id, 'SN1');
});

test('demand: days or a date, max optional', () => {
  const base = { areaId: 'AN', from: '07:00', to: '19:00', min: '2', max: '' };
  assert.deepEqual(fromForm('demand', { ...base, mode: 'days', days: ['SUN', 'MON', 'HOL'], date: '2026-12-24' }),
    { areaId: 'AN', days: ['MON', 'SUN', 'HOL'], date: null, from: '07:00', to: '19:00', min: 2, max: null });
  assert.deepEqual(fromForm('demand', { ...base, mode: 'date', days: ['MON'], date: '2026-12-24', max: '3' }),
    { areaId: 'AN', days: null, date: '2026-12-24', from: '07:00', to: '19:00', min: 2, max: 3 });
  assert.throws(() => fromForm('demand', { ...base, mode: 'days', days: [] }), /Tag/);
  assert.throws(() => fromForm('demand', { ...base, mode: 'date', date: '' }), /Datum/);
  assert.throws(() => fromForm('demand', { ...base, mode: 'days', days: ['MON'], max: '1' }), /Höchst/);
  const rule = { areaId: 'TV', days: null, date: '2026-12-24', from: '07:00', to: '19:00', min: 1, max: null };
  assert.deepEqual(fromForm('demand', toForm('demand', rule), rule), rule);
  assert.equal(toForm('demand', rule).mode, 'date');
});

test('restrictions: exactly one of shift and category', () => {
  assert.deepEqual(restrictionFromForm('P1', { target: 'shift:AN-F', weekday: '0', kind: 'NEVER', validFrom: '', validTo: '' }),
    { personId: 'P1', shiftId: 'AN-F', category: null, weekday: 0, kind: 'NEVER', validFrom: null, validTo: null });
  assert.deepEqual(restrictionFromForm('P2', { target: 'category:NIGHT', weekday: '6', kind: 'ON_REQUEST', validFrom: '2026-12-14', validTo: '2027-03-31' }),
    { personId: 'P2', shiftId: null, category: 'NIGHT', weekday: 6, kind: 'ON_REQUEST', validFrom: '2026-12-14', validTo: '2027-03-31' });
  // an id with a colon stays whole
  assert.equal(restrictionFromForm('P1', { target: 'shift:A:B', weekday: '1' }).shiftId, 'A:B');
  assert.throws(() => restrictionFromForm('P1', { target: '', weekday: '0' }));
  assert.throws(() => restrictionFromForm('P1', { target: 'shift:X', validFrom: '2027-02-01', validTo: '2027-01-01' }), /Gültig/);
});

test('restriction and family rule texts', () => {
  const shifts = new Map([['AN-F', { code: 'F1', name: 'Früh' }]]);
  assert.equal(restrictionText({ shiftId: 'AN-F', category: null, weekday: 0, kind: 'NEVER', validFrom: null, validTo: null }, shifts), 'nie: F1 Früh, jeden Tag');
  assert.equal(restrictionText({ shiftId: null, category: 'NIGHT', weekday: 1, kind: 'ON_REQUEST', validFrom: '2026-12-14', validTo: null }, shifts),
    'nur von Hand: alle Nacht-Schichten, Mo, ab 14.12.2026');
  assert.equal(restrictionText({ shiftId: 'GONE', weekday: 7, kind: 'NEVER', validTo: '2027-01-31' }, shifts), 'nie: GONE, So, bis 31.01.2027');
  assert.equal(familyText(person.familyRules[0]), 'Di/Do: Ende bis 18:00, keine Nacht (Kind)');
});

test('keys, labels and the in-use question', () => {
  assert.equal(keyOf('people', person, 3), 'P1');
  assert.equal(keyOf('absenceTypes', { code: 'U' }, 0), 'U');
  assert.equal(keyOf('holidays', { date: '2026-12-25' }, 4), 4);
  assert.equal(itemLabel('holidays', { date: '2026-12-25', name: 'Christtag' }), 'Feiertag 25.12.2026');
  assert.equal(itemLabel('people', person), 'Person Anna Beispiel');
  assert.equal(itemLabel('demand', { areaId: 'AN', days: ['MON', 'HOL'], date: null, from: '07:00:00', to: '19:00' }), 'Bedarfsregel AN Mo, Feiertag 07:00-19:00');
  assert.equal(inUseQuestion('shifts', { code: 'N1' }, { kind: 'shifts', key: 'SN3', count: 4, months: '2027-01,2027-02' }),
    'Schicht N1 wird noch 4-mal verwendet (in Jänner 2027, Februar 2027). Mit allen Verweisen entfernen?');
  assert.equal(messageText({ code: 'masterdata.inUseClosed', params: { kind: 'people', key: 'P1', months: '2026-11,2026-12' } }),
    'Der Eintrag kommt in abgeschlossenen Monaten vor (November 2026, Dezember 2026) und kann nicht entfernt werden.');
  assert.equal(inUseQuestion('areas', { id: 'AN' }, { count: 1, months: '' }), 'Bereich AN wird noch 1-mal verwendet. Mit allen Verweisen entfernen?');
});

test('conflict: retry when the object is unchanged on the server, else let the user check', () => {
  const area = { id: 'AN', name: 'Notrufannahme', color: '#0F766E' };
  const fresh = { areas: [{ id: 'TV', name: 'Transport', color: null }, area], people: [person], restrictions: [] };
  assert.deepEqual(conflictDecision('areas', 'AN', area, fresh), { action: 'retry', key: 'AN' });
  assert.deepEqual(conflictDecision('areas', 'AN', { ...area, name: 'alt' }, fresh), { action: 'changed', key: 'AN' });
  assert.deepEqual(conflictDecision('areas', 'XX', { id: 'XX' }, fresh), { action: 'gone' });
  assert.deepEqual(conflictDecision('areas', null, null, fresh), { action: 'retry', key: null });
  assert.deepEqual(conflictDecision('people', 'P1', person, fresh), { action: 'retry', key: 'P1' });
  assert.deepEqual(conflictDecision('absenceTypes', 'U', { code: 'U' }, { absenceTypes: [{ code: 'U' }] }), { action: 'retry', key: 'U' });
});

test('conflict: holidays and demand are found again after the positions moved', () => {
  const xmas = { date: '2026-12-25', name: 'Christtag' };
  const stephen = { date: '2026-12-26', name: 'Stefanitag' };
  // read as [xmas, stephen]; someone inserted a holiday in front meanwhile
  const fresh = { holidays: [{ date: '2026-12-08', name: 'Mariä Empfängnis' }, xmas, stephen] };
  assert.deepEqual(conflictDecision('holidays', 1, stephen, fresh), { action: 'retry', key: 2 });
  assert.deepEqual(conflictDecision('holidays', 0, xmas, fresh), { action: 'retry', key: 1 });
  assert.deepEqual(conflictDecision('holidays', 1, xmas, fresh), { action: 'retry', key: 1 });
  // changed or removed: never write to whatever stands at the old position now
  assert.deepEqual(conflictDecision('holidays', 1, { ...stephen, name: 'alt' }, fresh), { action: 'gone' });
  assert.deepEqual(conflictDecision('demand', 0, { areaId: 'AN', min: 1 }, { demand: [] }), { action: 'gone' });
});

test('conflict: restrictions compare the list of the person', () => {
  const r = { personId: 'P1', shiftId: 'N1', category: null, weekday: 0, kind: 'NEVER', validFrom: null, validTo: null };
  const other = { ...r, personId: 'P2' };
  const fresh = { people: [person, { id: 'P2' }], restrictions: [other, r] };
  assert.deepEqual(conflictDecision('restrictions', 'P1', [r], fresh), { action: 'retry', key: 'P1' });
  assert.deepEqual(conflictDecision('restrictions', 'P1', [], fresh), { action: 'changed', key: 'P1' });
  assert.deepEqual(conflictDecision('restrictions', 'P9', [], fresh), { action: 'gone' });
});

test('Bedarf: grouped by area in the order of the areas, by weekday type and start time, each row with its index', () => {
  const ALL = ['MON', 'TUE', 'WED', 'THU', 'FRI', 'SAT', 'SUN', 'HOL'];
  const demand = [
    { areaId: 'LF', days: ALL, from: '19:00' }, // 0
    { areaId: 'TS', days: ['MON', 'TUE', 'WED', 'THU', 'FRI'], from: '08:00' }, // 1
    { areaId: 'AN', date: '2027-01-06', from: '07:00' }, // 2
    { areaId: 'AN', days: ['SAT', 'SUN', 'HOL'], from: '07:30' }, // 3
    { areaId: 'AN', days: ['MON', 'TUE', 'WED', 'THU', 'FRI'], from: '07:30' }, // 4
    { areaId: 'AN', days: ALL, from: '19:00' }, // 5
    { areaId: 'AN', days: ALL, from: '06:30' }, // 6
    { areaId: 'AN', days: ['HOL'], from: '07:00' }, // 7
    { areaId: 'XX', days: ALL, from: '07:00' }, // 8: an area not in the list comes last
    { areaId: 'LF', days: ALL, from: '07:00' }, // 9
  ];
  const groups = demandGroups(demand, [{ id: 'AN' }, { id: 'LF' }, { id: 'TS' }]);
  assert.deepEqual(groups.map((g) => g.areaId), ['AN', 'LF', 'TS', 'XX']);
  // every day before weekdays only, then weekends, holidays, single dates; within a type by start time
  assert.deepEqual(groups[0].rows.map((r) => r.index), [6, 5, 4, 3, 7, 2]);
  assert.deepEqual(groups[1].rows.map((r) => r.index), [9, 0]);
  assert.equal(groups[0].rows[0].item, demand[6]);
  assert.deepEqual(demandGroups([], []), []);
});

test('the table shows the whole day protection with the default of the backend', () => {
  assert.equal(shownWholeDay({ code: 'U', reducesTarget: true }), true);
  assert.equal(shownWholeDay({ code: 'ER', reducesTarget: true, compensatoryRest: true }), true);
  assert.equal(shownWholeDay({ code: 'EXT', reducesTarget: false }), false);
  assert.equal(shownWholeDay({ code: 'K', reducesTarget: true, sick: true }), false);
  assert.equal(shownWholeDay({ code: 'ER', reducesTarget: true, compensatoryRest: true, wholeDay: false }), false);
});

test('the flag volunteer is a checkbox: written only when set, or when the person had it', () => {
  const values = toForm('people', person);
  assert.equal(values.volunteer, false);
  assert.equal('volunteer' in fromForm('people', values, person), false);
  assert.equal(fromForm('people', { ...values, volunteer: true }, person).volunteer, true);
  const flagged = { ...person, volunteer: true };
  assert.equal(toForm('people', flagged).volunteer, true);
  assert.equal(fromForm('people', { ...toForm('people', flagged), volunteer: false }, flagged).volunteer, false);
});

test('a demand rule with the same start and end shows as round the clock, any other with its end', () => {
  assert.equal(demandToText({ from: '05:20:00', to: '05:20:00' }), 'rund um die Uhr (ab 05:20)');
  assert.equal(demandToText({ from: '05:20', to: '05:20' }), 'rund um die Uhr (ab 05:20)');
  assert.equal(demandToText({ from: '07:00', to: '19:00' }), '19:00');
  assert.equal(demandToText({ from: '19:00:00', to: '07:00:00' }), '07:00');
});
