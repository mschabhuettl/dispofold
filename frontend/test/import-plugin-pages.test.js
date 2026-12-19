// The logic of the shipped import plugin's pages (plugins/sp5/frontend/model.js): report groups and filters, the texts
// of the comparison and the editing of the mapping.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { register } from '../src/lib/plugins.js';
import plugin from '../../plugins/sp5/frontend/index.js';
import * as m from '../../plugins/sp5/frontend/model.js';
import { AREA_TABLE, WARNING_KINDS } from '../../plugins/sp5/dev/warnings.mjs';

register(plugin);

test('report rows are grouped by type in page order, each with the columns it fills, unknown ones kept', () => {
  const columns = ['pruefung', 'person', 'bereich', 'schicht', 'dienste_historie', 'grund', 'extra'];
  const rows = [
    { pruefung: 'neu', schicht: 'A1', extra: 'x' },
    { pruefung: 'schicht', person: 'E2', bereich: 'AN', schicht: 'A1', dienste_historie: '3' },
    { pruefung: 'bereich', person: 'E1', bereich: 'AN', dienste_historie: '4', grund: 'unerwartet' },
    { pruefung: 'schicht', person: 'E1', bereich: 'AN', schicht: 'A2', dienste_historie: '' },
  ];
  const groups = m.reportGroups(columns, rows);
  assert.deepEqual(groups.map((g) => [g.type, g.columns, g.rows.length]), [
    ['bereich', ['person', 'bereich', 'dienste_historie', 'grund'], 1],
    ['schicht', ['person', 'bereich', 'schicht', 'dienste_historie'], 2],
    ['neu', ['schicht', 'extra'], 1],
  ]);
  assert.equal(m.typeLabel('korrektur'), 'Korrekturen');
  assert.equal(m.typeLabel('neu'), 'neu');
  assert.match(m.typeHelp('neu'), /nicht kennt/);
  assert.equal(m.columnLabel('spitze_historie_max'), 'Spitze Historie (höchste)');
  assert.equal(m.columnLabel('extra'), 'extra');
});

test('report values in German, filters by type, person and area, a search over raw and German values', () => {
  assert.equal(m.cellText('tagestyp', 'MON'), 'Mo');
  assert.equal(m.cellText('tagestyp', 'HOL'), 'Feiertag');
  assert.equal(m.cellText('einschraenkung', 'zu_kurze_historie'), 'zu kurze Historie');
  assert.equal(m.cellText('status', 'gleich_quelle'), 'gleich wie die Quelle');
  assert.equal(m.cellText('status', 'neu'), 'neu');
  assert.equal(m.cellText('feld', 'demand:AN'), 'Bedarf AN');
  assert.equal(m.cellText('feld', 'weeklyHours'), 'Wochenstunden');
  const row = { pruefung: 'korrektur', person: 'E1', feld: 'demand:DR', status: 'ungueltig' };
  assert.deepEqual(m.rowAreas(row), ['DR']);
  assert.deepEqual(m.rowAreas({ bereiche: 'AN DR', bereich: 'TV' }), ['TV', 'AN', 'DR']);
  assert.ok(m.rowMatches(row, { type: 'korrektur', person: 'E1', area: 'DR' }));
  assert.ok(!m.rowMatches(row, { area: 'AN' }));
  assert.ok(!m.rowMatches(row, { person: 'E2' }));
  assert.ok(m.rowMatches(row, { terms: ['ungültig', 'e1'] }), 'German status');
  assert.ok(m.rowMatches(row, { terms: ['ungueltig'] }), 'raw status');
  assert.ok(m.rowMatches(row, { terms: ['korrekturen'] }), 'the type name');
  assert.ok(!m.rowMatches(row, { terms: ['ungültig', 'e2'] }));
  assert.deepEqual(['SUN', 'HOL', 'MON', 'FRI'].map((d) => m.sortValue('tagestyp', d)), [6, 7, 0, 4]);
  assert.equal(m.sortValue('status', 'ungueltig'), 'ungültig');
  assert.equal(m.sortValue('dienste_historie', '12'), '12');
  assert.equal(m.sortValue('person', ''), '');
  assert.equal(m.warningKind('Schicht ohne Bereich ignoriert: X'), 'Schicht');
  assert.equal(m.warningKind('  Bedarf: x'), 'Bedarf');
  assert.ok(m.NOTICE_STATUSES.has('person_fehlt') && m.NOTICE_STATUSES.has('ungueltig') && !m.NOTICE_STATUSES.has('angewendet'));
});

test('the warnings of a run: to check or information about the run, one example of each kind; unknown ones to check', () => {
  for (const [group, warning] of WARNING_KINDS) assert.equal(m.warningGroup(warning), group, warning);
  const { check, info } = m.splitWarnings(WARNING_KINDS.map(([, w]) => w));
  assert.equal(check.length, WARNING_KINDS.filter(([g]) => g === 'check').length);
  assert.equal(info.length, WARNING_KINDS.filter(([g]) => g === 'info').length);
  assert.deepEqual(m.splitWarnings(undefined), { check: [], info: [] });
});

test('the counts per area of the information as one table, a line that does not fit stays a line', () => {
  const lines = AREA_TABLE.lines;
  const table = m.areaTable(lines);
  assert.deepEqual(table.columns.map((c) => c.label), AREA_TABLE.labels);
  assert.deepEqual(table.rows.map((r) => table.columns.map((c) => r[c.key] ?? '')), [
    ['AN', '12', '3', '5', '9', '', '', '', ''],
    ['DR', '0', '1', '', '', 'Mo 1-2/2', '174', '0', '0'],
  ]);
  assert.equal(table.months, '12');
  assert.deepEqual(table.lines, lines.slice(4));
  // only the columns of the kinds there are
  assert.deepEqual(m.areaTable(lines.slice(2, 3)).columns.map((c) => c.key), ['area', 'few', 'pairs']);
  assert.deepEqual(m.areaTable(lines.slice(5)), { columns: [], rows: [], months: null, lines: lines.slice(5) });
});

test('comparison: natural id order, differences, field values, restrictions', () => {
  assert.deepEqual(m.byId([{ id: 'E10' }, { id: 'E9' }, { id: 'E100' }, { id: 'E9', name: 'A' }]).map((x) => x.id + (x.name ?? '')),
    ['E9A', 'E9', 'E10', 'E100']);
  assert.equal(m.difference(3, 5), '+2');
  assert.equal(m.difference(12, 5), '−7');
  assert.equal(m.difference(4, 4), '0');
  assert.equal(m.fieldValue('exitDate', null), 'offen');
  assert.equal(m.fieldValue('exitDate', '2027-06-30'), '30.06.2027');
  assert.equal(m.fieldValue('weeklyHours', 38.5), '38,5');
  assert.equal(m.fieldValue('areaIds', ['AN', 'DR'], (id) => ({ AN: 'Annahme' })[id] ?? id), 'Annahme, DR');
  assert.equal(m.fieldValue('areaIds', []), 'offen');
  assert.equal(m.fieldValue('shiftMix', { categories: { EARLY: 0.6, LATE: 0.4 }, areas: {} }), 'Früh 60 %, Spät 40 %');
  assert.equal(m.fieldValue('shiftMix', { categories: {}, areas: {} }), 'offen');
  assert.equal(m.fieldValue('x', true), 'ja');
  assert.equal(m.fieldName('weeklyHours'), 'Wochenstunden');
  assert.equal(m.fieldName('excludedFrom'), 'Nicht mehr übernommen ab');
  assert.equal(m.fieldName('neuesFeld'), 'neuesFeld');
  assert.equal(m.sectionName('previousDuties'), 'Dienste davor');
  assert.equal(m.sectionName('neu'), 'neu');
  const r = { personId: 'E1', shiftId: 'S12', category: null, weekday: 1, kind: 'ON_REQUEST', validFrom: '2027-01-01', validTo: '2027-03-31' };
  const shifts = new Map([['S12', { id: 'S12', code: 'A1', name: 'Annahme früh' }]]);
  assert.deepEqual(m.restrictionLines({ field: 'restrictions', added: [r], removed: [{ ...r, shiftId: null, category: 'NIGHT', weekday: 0, kind: 'NEVER', validFrom: null, validTo: null }] }, shifts),
    ['+ nur von Hand: A1 Annahme früh, Mo, 01.01.2027 bis 31.03.2027', '− nie: alle Nacht-Schichten, jeden Tag']);
  assert.deepEqual(m.restrictionLines({ field: 'restrictions', added: [{ ...r, validFrom: null, validTo: null }], removed: [] }), ['+ nur von Hand: S12, Mo']);
});

test('demand labels and staffing, an empty max being the minimum', () => {
  assert.equal(m.daysLabel(['MON', 'TUE', 'WED', 'THU', 'FRI']), 'Mo–Fr');
  assert.equal(m.daysLabel(['SAT', 'SUN', 'HOL']), 'Sa, So, Feiertag');
  assert.equal(m.daysLabel(['MON', 'WED', 'THU', 'FRI', 'SUN']), 'Mo, Mi–Fr, So');
  assert.equal(m.demandLabel({ areaId: 'AN', days: ['MON', 'TUE', 'WED', 'THU', 'FRI'], date: null, from: '07:00', to: '19:00' }), 'AN Mo–Fr 07:00–19:00');
  assert.equal(m.demandLabel({ areaId: 'DR', days: null, date: '2027-01-06', from: '00:00:00', to: '06:00' }), 'DR 06.01.2027 00:00–06:00');
  assert.equal(m.demandValues([{ min: 1, max: 2 }]), '1–2');
  assert.equal(m.demandValues([{ min: 2, max: null }]), '2');
  assert.equal(m.demandValues([{ min: 2, max: 2 }, { min: 0, max: 1 }]), '2–2, 0–1');
  assert.equal(m.demandValues([]), '–');
});

test('mapping editor: new entries, moving, optional keys, areas of a group in area order, the file', () => {
  const mapping = { areas: [{ id: 'AN', name: 'A', color: '#E8E8E8' }], extra: 1 };
  m.sectionList(mapping, 'shifts').push(m.newEntry('shifts'));
  m.sectionList(mapping, 'ignoreShifts').push(m.newEntry('ignoreShifts'));
  assert.deepEqual(Object.keys(mapping), ['areas', 'extra', 'shifts', 'ignoreShifts']);
  assert.deepEqual(mapping.shifts, [{ match: '', areaId: '' }]);
  assert.deepEqual(m.newEntry('areas'), { id: '', name: '', color: '#E8E8E8' });
  assert.deepEqual(mapping.ignoreShifts, ['']);
  const list = ['a', 'b', 'c'];
  assert.equal(m.moveEntry(list, 2, -1), 1);
  assert.deepEqual(list, ['a', 'c', 'b']);
  assert.equal(m.moveEntry(list, 0, -1), 0);
  assert.equal(m.moveEntry(list, 2, 1), 2);
  assert.deepEqual(list, ['a', 'c', 'b']);
  const rule = { match: 'A*', areaId: 'AN', category: 'EARLY', note: 1 };
  m.setOptional(rule, 'category', '');
  m.setOptional(rule, 'unpopular', false);
  assert.deepEqual(rule, { match: 'A*', areaId: 'AN', note: 1, unpopular: false });
  const group = { match: 'G', areaIds: ['XX', 'DR'] };
  m.toggleArea(group, 'AN', true, ['AN', 'DR']);
  assert.deepEqual(group.areaIds, ['AN', 'DR', 'XX']);
  m.toggleArea(group, 'DR', false, ['AN', 'DR']);
  assert.deepEqual(group.areaIds, ['AN', 'XX']);
  assert.equal(m.mappingJson({ b: 1, a: [2] }), '{\n  "b": 1,\n  "a": [\n    2\n  ]\n}\n');
});

test('codes of the folder: result texts, the hits of each rule and pattern, codes without a rule', () => {
  const codes = {
    shifts: [{ code: 'A1', result: { kind: 'rule', index: 0, areaId: 'AN', category: 'EARLY' } }, { code: 'A2', result: { kind: 'rule', index: 0, areaId: 'AN', category: null } },
      { code: 'X1', result: { kind: 'ignored', index: 1 } }, { code: 'T1', result: { kind: 'none' } }],
    groups: [{ name: 'G1', result: { kind: 'rule', index: 1, areaIds: ['AN', 'DR'] } }, { name: 'G2', result: { kind: 'excluded', index: 0 } },
      { name: 'G3', result: { kind: 'ignored', index: 0 } }, { name: 'G4', result: { kind: 'none' } }],
    absenceTypes: [{ code: 'ER', result: { kind: 'compensatoryRest', index: 0 } }, { code: 'UR', result: { kind: 'none' } },
      { code: 'K', result: { kind: 'none' }, sick: 1 }],
  };
  assert.equal(m.resultText('shifts', codes.shifts[0].result), 'Regel 1 → AN, Früh');
  assert.equal(m.resultText('shifts', codes.shifts[1].result), 'Regel 1 → AN');
  assert.equal(m.resultText('shifts', codes.shifts[2].result), 'ignoriert (Ignorierte Schichten, Muster 2)');
  assert.equal(m.resultText('shifts', codes.shifts[3].result), 'keine Regel');
  assert.equal(m.resultText('groups', codes.groups[0].result), 'Regel 2 → AN, DR');
  assert.equal(m.resultText('groups', { kind: 'inherited', from: '1', fromName: 'Team Annahme', result: { kind: 'rule', index: 0, areaIds: ['AN'] } }),
    'wie die übergeordnete Gruppe Team Annahme: Regel 1 → AN');
  assert.equal(m.resultText('groups', codes.groups[1].result), 'ausgeschlossen (Ausgeschlossene Gruppen, Muster 1)');
  assert.equal(m.resultText('groups', codes.groups[2].result), 'ignoriert (Ignorierte Gruppen, Muster 1)');
  assert.equal(m.resultText('absenceTypes', codes.absenceTypes[0].result), 'Ersatzruhe (Muster 1)');
  assert.equal(m.resultText('absenceTypes', codes.absenceTypes[1].result), 'übernommen');
  const hits = m.hitsBySection(codes);
  assert.deepEqual(hits.shifts.get(0), ['A1', 'A2']);
  assert.deepEqual(hits.ignoreShifts.get(1), ['X1']);
  assert.equal(hits.ignoreShifts.get(0), undefined);
  assert.deepEqual(hits.groups.get(1), ['G1']);
  assert.deepEqual(hits.excludeGroups.get(0), ['G2']);
  assert.deepEqual(hits.ignoreGroups.get(0), ['G3']);
  assert.deepEqual(hits.compensatoryRestAbsences.get(0), ['ER']);
  assert.equal(hits.ignoreAbsences.size, 0);
  assert.deepEqual([...hits.sickAbsences], [[1, ['K']]]);
  assert.deepEqual(m.unmatched(codes), { shifts: ['T1'], groups: ['G4'] });
  assert.deepEqual(m.unmatched(null), { shifts: [], groups: [] });
  // a warning names a person or an area as a whole word
  assert.equal(m.names('Bereich AN: 3 ohne den Bereich', 'AN'), true);
  assert.equal(m.names('Bereich ANX: 3', 'AN'), false);
  assert.equal(m.names('Korrektur E1002 weeklyHours übersprungen', 'E1002'), true);
  assert.equal(m.names('Korrektur E10020 weeklyHours', 'E1002'), false);
  assert.equal(m.names('irgendwas', ''), true);
  // a hidden shift without a rule: dropped by the import when it has no duties, so not counted
  assert.deepEqual(m.unmatched({ shifts: [{ code: 'H1', hidden: true, result: { kind: 'none' } }], groups: [] }), { shifts: [], groups: [] });
});

test('a taken proposal adds its entry and the new area it needs, once', () => {
  const areas = [{ id: 'TA', name: 'Team Annahme', color: '#B45309' }, { id: 'TD', name: 'Team Disposition', color: '#15803D' }];
  const mapping = { areas: [{ id: 'AN', name: 'Annahme', color: '#000000' }], shifts: [], groups: [] };
  assert.deepEqual(m.takeProposal(mapping, 'shifts', { kind: 'rule', match: 'A1', areaId: 'TA', newAreas: [areas[0]] }), ['TA']);
  assert.deepEqual(m.takeProposal(mapping, 'groups', { kind: 'rule', match: 'Team Annahme', areaIds: ['TA'], newAreas: [areas[0]] }), []);
  // a choice brings only the chosen new area
  assert.deepEqual(m.takeProposal(mapping, 'shifts', { kind: 'choice', match: 'M1', choices: [{ areaId: 'TA' }, { areaId: 'TD' }], newAreas: areas }, 'TD'), ['TD']);
  m.takeProposal(mapping, 'shifts', { kind: 'ignored', match: 'X[*]' });
  m.takeProposal(mapping, 'groups', { kind: 'ignored', match: 'Gesamt' });
  m.takeProposal(mapping, 'compensatoryRest', { match: 'ER' });
  m.takeProposal(mapping, 'areas', areas[0]);
  assert.deepEqual(mapping, {
    areas: [{ id: 'AN', name: 'Annahme', color: '#000000' }, areas[0], areas[1]],
    shifts: [{ match: 'A1', areaId: 'TA' }, { match: 'M1', areaId: 'TD' }],
    groups: [{ match: 'Team Annahme', areaIds: ['TA'] }],
    ignoreShifts: ['X[*]'], ignoreGroups: ['Gesamt'], compensatoryRestAbsences: ['ER'],
  });
  // an existing area is used as it is
  const own = { areas: [{ id: 'AN', name: 'Annahme', color: '#000000' }], shifts: [], groups: [] };
  assert.deepEqual(m.takeProposal(own, 'shifts', { kind: 'rule', match: 'A2', areaId: 'AN', newAreas: [] }), []);
  assert.equal(own.areas.length, 1);
});

test('taking every proposal at once gives the mapping of "Alle annehmen" in each section, choices left', () => {
  const TA = { id: 'TA', name: 'Team Annahme', color: '#B45309' };
  const TD = { id: 'TD', name: 'Team Disposition', color: '#15803D' };
  const proposals = () => ({
    areas: [{ ...TA, group: 'Team Annahme' }, { ...TD, group: 'Team Disposition' }],
    shifts: [{ kind: 'rule', match: 'A1', areaId: 'TA', newAreas: [TA] }, { kind: 'choice', match: 'M1', choices: [{ areaId: 'TA' }, { areaId: 'TD' }], newAreas: [TA, TD] },
      { kind: 'ignored', match: 'X[*]' }, { kind: 'rule', match: 'D1', areaId: 'TD', newAreas: [TD] }],
    groups: [{ kind: 'rule', match: 'Team Annahme', areaIds: ['TA'], newAreas: [TA] }, { kind: 'ignored', match: 'Gesamt' }],
    compensatoryRest: [{ match: 'ER' }],
  });
  // today's way: per section "Alle annehmen" (no choices), an area taken with a rule leaves the area proposals
  const byHand = { areas: [], shifts: [], groups: [] };
  const list = proposals();
  for (const section of m.PROPOSAL_SECTIONS) {
    for (const p of [...list[section]].filter((x) => x.kind !== 'choice')) {
      const added = m.takeProposal(byHand, section, p);
      if (section !== 'areas') list.areas = list.areas.filter((a) => !added.includes(a.id));
    }
  }
  const once = { areas: [], shifts: [], groups: [] };
  const r = m.takeEvery(once, proposals());
  assert.deepEqual(once, byHand);
  assert.equal(r.count, 8);
  assert.deepEqual(r.areas, ['TA', 'TD']);
  assert.deepEqual(r.left.shifts.map((p) => p.match), ['M1']);
  assert.equal(m.proposalCount(r.left), 1);
});

test('the titles and the count of proposals', () => {
  assert.equal(m.proposalTitle('shifts', { code: 'A1', name: 'Früh', kind: 'rule', areaId: 'TA' }), 'A1 Früh → TA');
  assert.equal(m.proposalTitle('shifts', { code: 'M1', name: 'Mitte', kind: 'choice', choices: [{ areaId: 'TA' }, { areaId: 'TD' }] }), 'M1 Mitte: TA, TD zur Wahl');
  assert.equal(m.proposalTitle('groups', { name: 'Gesamt', kind: 'ignored' }), 'Gesamt: ignorieren');
  assert.equal(m.proposalTitle('areas', { id: 'TA', name: 'Team Annahme', group: 'Team Annahme' }), 'Bereich TA Team Annahme (aus der Gruppe Team Annahme)');
  assert.equal(m.proposalTitle('compensatoryRest', { code: 'ER', name: 'Ersatzruhe' }), 'ER Ersatzruhe: als Ersatzruhe');
  assert.equal(m.proposalCount({ areas: [1], shifts: [1, 2], groups: [], compensatoryRest: [3] }), 4);
  assert.equal(m.proposalCount(null), 0);
});

test('in the guided flow: what blocks the planning after a run, each with the place that fixes it, and when a run fits', async () => {
  const { blockersOf, runFits, source } = await import('../../plugins/sp5/frontend/take-over.js');
  const report = {
    columns: ['pruefung', 'person', 'schicht', 'status'],
    rows: [{ pruefung: 'nicht_zugeordnet', schicht: 'X1' }, { pruefung: 'korrektur', person: 'E1', status: 'ungueltig' }],
    warnings: [],
    newAreas: [{ areaId: 'DR', name: 'Disposition', days: ['MO'], months: 3, taken: false }],
    areasWithoutDemand: [{ areaId: 'AN', name: 'Annahme', duties: 0 }, { areaId: 'DR', name: 'Disposition', duties: 12 }],
  };
  const run = { id: 'r1', counts: { areas: 3, areasWithoutDemand: 2, newAreasWithoutDemand: 1 }, request: { options: { demand: 'history', historyMonths: 12 } } };
  // the notices are no blockers; areas without demand lead to the step Ergebnis (its note names the ways), new
  // areas to their option under Für Fachleute → Einlesen, codes without a rule to the step Zuordnung
  assert.deepEqual(m.blockerItems(report, run).map((i) => i.kind), ['noDemand', 'newAreas', 'unmapped']);
  const blockers = blockersOf(report, run);
  const step = (id) => `#/uebernehmen/${plugin.id}/${id}`;
  const option = (key) => `#/fachleute/einlesen/${key}`;
  assert.deepEqual(blockers.map((b) => b.href), [step('ergebnis'), option('newAreaDemand'), step('zuordnung')]);
  // the areas by name (the open new area only as new); the option is no longer the way in the blocker
  assert.equal(blockers[0].text, 'Für 1 Bereich gibt es keinen Mindestbedarf, dort würde niemand eingeteilt: Annahme');
  assert.match(blockers[1].text, /Option „Bedarf neuer Bereiche aus den letzten Monaten“/);
  assert.doesNotMatch(blockers[2].text, /Option/);
  assert.deepEqual(blockersOf({ columns: [], rows: [], warnings: [] }, { counts: { areas: 2 } }), []);
  // a run fits while the server says it is current and the options shown are those it was read with
  const settings = { options: { demand: 'history', historyMonths: 12 } };
  assert.equal(runFits({ ...run, current: true }, settings), true);
  assert.equal(runFits({ ...run, current: true }, { options: { demand: 'history', historyMonths: 6 } }), false);
  assert.equal(runFits({ ...run, current: false }, settings), false);
  assert.equal(runFits({ ...run, current: null }, settings), false, 'the folder did not answer in time');
  assert.equal(runFits(run, settings), false);
  // the steps up to Ergebnis, Ordner and Zuordnung as the setup
  assert.deepEqual(source.steps.map((s) => [s.id, Boolean(s.setup)]), [['ordner', true], ['zuordnung', true], ['monat', false], ['ergebnis', false]]);
});

test('what to look at first after a run: the blockers first, each with the option that changes it, then the rest', () => {
  const report = {
    columns: ['pruefung', 'person', 'schicht', 'status'],
    rows: [{ pruefung: 'nicht_zugeordnet', schicht: 'X1' }, { pruefung: 'korrektur', person: 'E1', status: 'ungueltig' }],
    warnings: ['w1', 'w2'],
    newAreas: [{ areaId: 'DR', name: 'Disposition', days: ['MO'], months: 3, taken: false }, { areaId: 'NW', name: 'Nord', days: ['SA'], months: 2, taken: true }],
    areasWithoutDemand: [{ areaId: 'AN', name: 'Annahme', duties: 0 }, { areaId: 'DR', name: 'Disposition', duties: 12 }],
  };
  const run = { counts: { areas: 3, areasWithoutDemand: 2, newAreasWithoutDemand: 1 }, request: { options: { demand: 'history', historyMonths: 12 } } };
  assert.deepEqual(m.firstItems(report, run).map((i) => [i.kind, i.option ?? null]),
    [['noDemand', 'demand'], ['newAreas', 'newAreaDemand'], ['unmapped', null], ['notices', null], ['newAreasTaken', null]]);
  assert.deepEqual(m.firstItems({ columns: [], rows: [], warnings: [] }, { counts: { areas: 2 } }), []);
});

test('areas without minimum demand: named from the run, the reason by the source of the demand, the option as the last hint', () => {
  const report = {
    columns: [], rows: [], warnings: [],
    newAreas: [{ areaId: 'DR', name: 'Disposition', days: ['MON'], months: 3, taken: false }],
    areasWithoutDemand: [{ areaId: 'AN', name: 'Annahme', duties: 4 }, { areaId: 'DR', name: 'Disposition', duties: 12 },
      { areaId: 'LK', name: 'LK, LK-F', duties: 0 }],
  };
  const run = { counts: { areas: 4, areasWithoutDemand: 3, newAreasWithoutDemand: 1 }, request: { options: { demand: 'history', historyMonths: 12 } } };
  const item = m.firstItems(report, run)[0];
  // an open new area is named as new only; names with a comma stay apart
  assert.deepEqual(item.areas, ['Annahme', 'LK, LK-F']);
  assert.equal(item.text, 'Für 2 Bereiche gibt es keinen Mindestbedarf, dort würde niemand eingeteilt: Annahme; LK, LK-F');
  // a taken new area has a minimum and is not in the list; all areas without any: one sentence for all
  const all = { ...report, newAreas: [], areasWithoutDemand: report.areasWithoutDemand.concat({ areaId: 'NW', name: 'Nord', duties: 3 }) };
  assert.equal(m.firstItems(all, run)[0].text, 'Für keinen Bereich gibt es einen Mindestbedarf, niemand würde eingeteilt');
  // (then the note of the result puts the option first)
  assert.equal(m.firstItems(all, run)[0].all, true);
  assert.equal(item.all, false);
  // why: the median of the counted duties of the history (the demand of the folder: in the browser check of the plugin),
  // not "nobody was there": duties on shifts not taken over are not counted
  assert.equal(m.noDemandWhy(run.request.options), 'Der Mindestbedarf kommt aus der Historie (12 Monate): In den gezählten '
    + 'Diensten war dort zu jeder Uhrzeit an mehr als der Hälfte der gleichen Tage (etwa aller Montage) niemand eingeteilt. '
    + 'Gezählt werden nur Dienste auf übernommenen Schichten.');
  assert.match(m.noDemandWhy({ demand: 'history', historyMonths: 1 }), /\(1 Monat\)/);
  // an area whose demand comes from Dispofold's corrections: named as such
  assert.deepEqual(item.corrected, []);
  const corrected = { ...report, rows: [{ pruefung: 'korrektur', feld: 'demand:AN', status: 'angewendet' }] };
  assert.deepEqual(m.firstItems(corrected, run)[0].corrected, ['Annahme']);
  // a correction of the demand skipped as invalid: the demand still comes from the source
  const skipped = { ...report, rows: [{ pruefung: 'korrektur', feld: 'demand:AN', status: 'ungueltig' }] };
  assert.deepEqual(m.firstItems(skipped, run)[0].corrected, []);
  // the report's list: every area without a minimum (new ones too) with its duties in the history, by name
  assert.deepEqual(m.noDemandRows(report), [['Annahme', 4], ['Disposition', 12], ['LK, LK-F', 0]]);
  assert.deepEqual(m.noDemandRows({ columns: [], rows: [], warnings: [] }), []);
  // without a history read there are no duties to count
  assert.deepEqual(m.noDemandRows({ areasWithoutDemand: [{ areaId: 'AN', name: 'Annahme', duties: null }] }), [['Annahme', '–']]);
});

test('months of the history without duties in the folder: counted and named for the note on areas without demand', () => {
  assert.equal(m.emptyHistoryOf({}), null);
  assert.equal(m.emptyHistoryOf({ emptyHistory: [] }), null);
  const empty = m.emptyHistoryOf({ emptyHistory: ['2025-11', '2025-12'] });
  // (the sentence itself: in the browser check of the result)
  assert.deepEqual(empty, { count: 2, months: 'November 2025, Dezember 2025' });
});

test('the month to read: the month of the folder proposed only where clear, a past, planned or premature month said with what it means', async () => {
  const { startMonths } = await import('../../plugins/sp5/frontend/take-over.js');
  // the months of the last run first, then the month after the last planned one of the folder, then the month after
  // the last closed one
  assert.deepEqual(startMonths({ request: { month: '2026-03', to: null } }, [], '2027-01', '2027-03'), { month: '2026-03', to: '' });
  assert.deepEqual(startMonths(null, [{ month: '2026-12', status: 'CLOSED' }], '2027-01', '2027-03'), { month: '2027-03', to: '', proposed: true });
  assert.deepEqual(startMonths(null, [{ month: '2026-12', status: 'CLOSED' }], '2027-05', null), { month: '2027-01', to: '' });
  // not on or before a month closed in Dispofold: then the month after the last closed one
  assert.deepEqual(startMonths(null, [{ month: '2027-01', status: 'CLOSED' }], '2027-01', '2027-01', '2026-12'), { month: '2027-02', to: '' });
  assert.deepEqual(startMonths(null, [{ month: '2027-02', status: 'CLOSED' }], '2027-01', '2027-01', '2026-12'), { month: '2027-03', to: '' });
  // only from the month before today's to 12 months after it: a folder not planned since June 2024, or a stray date
  // in 2206, would put the wanted month out of the list
  assert.deepEqual(startMonths(null, [], '2026-12', '2024-07', '2026-12'), { month: '2026-12', to: '' });
  assert.deepEqual(startMonths(null, [], '2026-12', '2207-01', '2026-12'), { month: '2026-12', to: '' });
  assert.deepEqual(startMonths(null, [], '2026-12', '2026-11', '2026-12'), { month: '2026-11', to: '', proposed: true });
  assert.deepEqual(startMonths(null, [], '2026-12', '2027-12', '2026-12'), { month: '2027-12', to: '', proposed: true });
  assert.deepEqual(startMonths(null, [], '2026-12', '2026-10', '2026-12'), { month: '2026-12', to: '' });
  // the folder as GET monate gives it: planned through December, January begun with 100 duties
  const folder = { months: { '2026-11': 800, '2026-12': 812, '2027-01': 100 }, planned: ['2026-11', '2026-12'], median: 806, nextOpen: '2027-01' };
  const today = '2026-12';
  assert.equal(m.monthNote('2027-01', folder, today), null, 'the month after the last planned one: nothing to say');
  // a later month: its month before is not planned yet while an earlier one is
  assert.equal(m.monthNote('2027-02', folder, today), 'Der Monat davor, Jänner 2027, hat im Ordner erst 100 Dienste und ist '
    + 'dort wohl noch nicht ganz geplant: Die Historie endet mit ihm, ihm fehlen Dienste vom Tag davor, und Bedarf und neue '
    + 'Bereiche aus der Historie rechnen mit dem fast leeren Monat. Der Monat nach dem letzten im Ordner geplanten ist Jänner 2027.');
  assert.match(m.monthNote('2027-03', folder, today), /^Der Monat davor, Februar 2027, hat im Ordner erst 0 Dienste/);
  // planned, not past: planned anew; past: the areas of later get no demand
  assert.equal(m.monthNote('2026-12', folder, today), 'Dezember 2026 hat im Ordner schon 812 Dienste. Einlesen plant ihn in '
    + 'Dispofold neu; die Historie endet mit dem Monat davor. Der Monat nach dem letzten im Ordner geplanten ist Jänner 2027.');
  assert.equal(m.monthNote('2026-03', folder, today), 'März 2026 liegt in der Vergangenheit. Einlesen plant diesen '
    + 'Monat in Dispofold: Die Historie endet mit dem Monat davor, und Bereiche, die es damals noch nicht gab, haben keinen Bedarf. '
    + 'Der Monat nach dem letzten im Ordner geplanten ist Jänner 2027.');
  assert.match(m.monthNote('2026-11', folder, today), /^November 2026 liegt in der Vergangenheit und hat im Ordner schon 800 Dienste\./);
  // planned or closed in Dispofold: what a second import does to it
  assert.equal(m.monthNote('2027-01', folder, today, [{ month: '2027-01', status: 'SOLVED' }]), 'Jänner 2027 ist in Dispofold schon '
    + 'geplant. Ein zweites Übernehmen ersetzt seine Vorgaben (Abwesenheiten, Wünsche, feste Dienste, Vortag); Handänderungen '
    + 'daran gehen verloren. Der Plan bleibt, verliert nur die Zellen von Personen und Schichten, die es nicht mehr gibt, und '
    + 'wird neu bewertet.');
  assert.match(m.monthNote('2027-01', folder, today, [{ month: '2027-01', status: 'CLOSED' }]), /^Jänner 2027 ist in Dispofold abgeschlossen: /);
  assert.equal(m.monthNote('2027-01', folder, today, [{ month: '2027-01', status: 'EMPTY' }]), null);
  // without the folder's months: only the past counts, and no next month is named
  assert.equal(m.monthNote('2026-03', null, today), 'März 2026 liegt in der Vergangenheit. Einlesen plant diesen '
    + 'Monat in Dispofold: Die Historie endet mit dem Monat davor, und Bereiche, die es damals noch nicht gab, haben keinen Bedarf.');
  assert.equal(m.monthNote('2027-02', null, today), null);
  // the duties per month: the 6 months up to today and each later month with duties, with the threshold; a month below
  // it only as its count against the median, never as partly planned
  assert.deepEqual(m.folderList(folder, today), {
    title: 'Dienste je Monat im Ordner. Als geplant zählt ein Monat ab der Hälfte des Medians der letzten 12 Monate mit '
      + 'Diensten bis heute (Median 806, also ab 403 Diensten):',
    items: ['Juli 2026: keine Dienste', 'August 2026: keine Dienste', 'September 2026: keine Dienste', 'Oktober 2026: keine Dienste',
      'November 2026: 800 Dienste, geplant', 'Dezember 2026: 812 Dienste, geplant', 'Jänner 2027: 100 Dienste, weniger als die Hälfte von 806'] });
  assert.equal(m.folderList({ months: {}, planned: [], median: 0, nextOpen: null }, today), null);
  assert.equal(m.folderList(null, today), null);
});
test('a month before the first planning month not planned in the folder: named with the month to choose', () => {
  assert.equal(m.previousMonthText({ previousMonth: null }), null);
  assert.equal(m.previousMonthText({}), null);
  const run = { previousMonth: { month: '2027-02', duties: 100, median: 812, suggested: '2027-01' } };
  const text = 'Der Monat davor (Februar 2027) hat im Ordner nur 100 Dienste, ein Monat dort im Median 812: Er ist wohl noch nicht '
    + 'ganz geplant. Dann fehlen die Dienste vom Tag davor, und Bedarf und neue Bereiche aus der Historie rechnen mit dem fast '
    + 'leeren Monat.';
  assert.equal(m.previousMonthText(run), `${text} Üblich ist, als ersten Planungsmonat den Monat nach dem letzten im Ordner `
    + 'geplanten zu wählen: Jänner 2027.');
  // that month planned or closed in Dispofold already: not recommended
  assert.equal(m.previousMonthText(run, [{ month: '2027-01', status: 'SOLVED' }]), text);
  assert.equal(m.previousMonthText(run, [{ month: '2027-01', status: 'CLOSED' }]), text);
  assert.equal(m.previousMonthText(run, [{ month: '2027-01', status: 'EMPTY' }, { month: '2026-12', status: 'CLOSED' }]),
    `${text} Üblich ist, als ersten Planungsmonat den Monat nach dem letzten im Ordner geplanten zu wählen: Jänner 2027.`);
  assert.match(m.previousMonthText({ previousMonth: { month: '2027-01', duties: 1, median: 50, suggested: '2027-01' } }), /nur 1 Dienst,/);
});

test('codes without a rule in words, by kind, as the result and the mapping page name them', () => {
  assert.equal(m.unmatchedText({ shifts: ['T1'], groups: ['Projekt'] }), '1 Schicht, 1 Gruppe');
  assert.equal(m.unmatchedText({ shifts: ['T1', 'T2'], groups: [] }), '2 Schichten');
  assert.equal(m.unmatchedText({ shifts: [], groups: ['A', 'B'] }), '2 Gruppen');
});
