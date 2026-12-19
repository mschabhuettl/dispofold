import { test } from 'node:test';
import assert from 'node:assert/strict';
import { effectiveMix, habitNotes, mixFromForm, mixNightNote, mixRows, mixText, mixToForm, nightNote, nightShareIgnored, recentHistory, sharePercent } from '../src/lib/shift-mix.js';
import { fromForm, toForm } from '../src/lib/masterdata-edit.js';

const empty = { categories: {}, areas: {} };

test('form values of a mix are percentages as text', () => {
  const form = mixToForm({ categories: { DAY: 0.9, NIGHT: 0.1 }, areas: { AN: 0.675, DR: 0.325 } }, ['AN', 'DR']);
  assert.deepEqual(form.categories, { EARLY: '', DAY: '90', LATE: '', NIGHT: '10' });
  assert.deepEqual(form.areas, { AN: '67,5', DR: '32,5' });
  assert.deepEqual(mixToForm(null, ['AN']), { categories: { EARLY: '', DAY: '', LATE: '', NIGHT: '' }, areas: { AN: '' } });
});

test('a mix is read back as shares with three decimals; nothing filled is null', () => {
  const form = mixToForm({ categories: { DAY: 0.9, NIGHT: 0.1 }, areas: { AN: 0.675, DR: 0.325 } }, ['AN', 'DR']);
  assert.deepEqual(mixFromForm(form, ['AN', 'DR']), { categories: { DAY: 0.9, NIGHT: 0.1 }, areas: { AN: 0.675, DR: 0.325 } });
  assert.equal(mixFromForm(mixToForm(null, ['AN']), ['AN']), null);
  assert.deepEqual(mixFromForm({ categories: { EARLY: '33,3', DAY: '33,3', LATE: '33,4' } }, []), { categories: { EARLY: 0.333, DAY: 0.333, LATE: 0.334 }, areas: {} });
  assert.deepEqual(mixFromForm({ categories: { DAY: '100' } }, []), { categories: { DAY: 1 }, areas: {} });
});

test('invalid mixes throw German messages', () => {
  assert.throws(() => mixFromForm({ categories: { DAY: '80', NIGHT: '10' } }, []), /Schichtarten.*90 %.*100 %/);
  assert.throws(() => mixFromForm({ categories: { DAY: '110' } }, []), /„Tag“.*0 und 100/);
  assert.throws(() => mixFromForm({ categories: { DAY: '-5', NIGHT: '105' } }, []), /0 und 100/);
  assert.throws(() => mixFromForm({ categories: { DAY: 'viel' } }, []), /0 und 100/);
  assert.throws(() => mixFromForm({ areas: { AN: '50' } }, ['AN', 'DR']), /Bereiche/);
});

test('only the ticked areas count', () => {
  assert.deepEqual(mixFromForm({ areas: { AN: '100', DR: '40' } }, ['AN']), { categories: {}, areas: { AN: 1 } });
});

test('the person form carries the mix and clearing sets null', () => {
  const person = { id: 'P1', firstName: 'A', lastName: 'B', weeklyHours: 40, areaIds: ['AN', 'DR'], hoursAccount: 0, compRestBalance: 0,
    familyRules: [], shiftMix: { categories: { DAY: 0.9, NIGHT: 0.1 }, areas: {} } };
  const values = toForm('people', person);
  assert.deepEqual(fromForm('people', values, person).shiftMix, { categories: { DAY: 0.9, NIGHT: 0.1 }, areas: {} });
  assert.equal(fromForm('people', { ...values, shiftMix: mixToForm(null, ['AN']) }, person).shiftMix, null);
  const plain = { ...person };
  delete plain.shiftMix;
  assert.equal('shiftMix' in fromForm('people', toForm('people', plain), plain), false);
});

test('texts and rows', () => {
  assert.equal(mixText({ categories: { DAY: 0.9, NIGHT: 0.1 }, areas: {} }), 'Tag 90 %, Nacht 10 %');
  assert.equal(mixText({ categories: { DAY: 1 }, areas: { AN: 0.675, DR: 0.325 } }, (id) => id), 'Tag 100 %, AN 67,5 %, DR 32,5 %');
  assert.equal(mixText(null), '');
  assert.equal(mixText(empty), '');
  assert.equal(sharePercent(0.1), '10 %');
  assert.equal(sharePercent(null), '');
  assert.deepEqual(mixRows({ categories: { DAY: 0.8, LATE: 0.2 }, areas: { AN: 1 } }, { categories: { DAY: 0.9, NIGHT: 0.1 }, areas: {} }, (id) => `B ${id}`),
    [{ group: 'categories', key: 'DAY', name: 'Tag', planned: 0.8, usual: 0.9, effective: null },
      { group: 'categories', key: 'LATE', name: 'Spät', planned: 0.2, usual: null, effective: null },
      { group: 'categories', key: 'NIGHT', name: 'Nacht', planned: null, usual: 0.1, effective: null },
      { group: 'areas', key: 'AN', name: 'B AN', planned: 1, usual: null, effective: null }]);
  // with the shares that apply: the night row has none
  assert.deepEqual(mixRows(null, { categories: { DAY: 0.9, NIGHT: 0.1 }, areas: {} }, undefined, { categories: { DAY: 1 }, areas: {} }).map((r) => [r.key, r.effective]),
    [['DAY', 1], ['NIGHT', null]]);
  assert.deepEqual(mixRows(null, null), []);
});

test('the note on nights follows the night distribution; rules saved before it mean HABIT', () => {
  assert.match(nightNote('HABIT'), /nicht im Nachtausgleich/);
  assert.equal(nightNote(undefined), nightNote('HABIT'));
  assert.equal(nightNote(null), nightNote('HABIT'));
  assert.match(nightNote('EVEN'), /Nachtanteil wird nicht beachtet/);
});

test('never nights: the night share of the usual mix does not count, in both night distributions', () => {
  const mix = { categories: { DAY: 0.9, NIGHT: 0.1 }, areas: {} };
  const never = { nightPool: false, nightReason: 'NEVER' };
  assert.equal(nightShareIgnored(never, mix), true);
  // without a night share, out of the pool for the mix, in the pool, or for viewers (no reason): nothing to say
  assert.equal(nightShareIgnored(never, { categories: { DAY: 1 }, areas: {} }), false);
  assert.equal(nightShareIgnored(never, null), false);
  assert.equal(nightShareIgnored({ nightPool: false, nightReason: 'MIX' }, mix), false);
  assert.equal(nightShareIgnored({ nightPool: true, nightReason: null }, mix), false);
  assert.equal(nightShareIgnored({ nightPool: null, nightReason: null }, mix), false);
  for (const mode of ['HABIT', 'EVEN', undefined]) {
    assert.equal(mixNightNote(mode, never, mix), 'Die Person macht keine Nachtdienste: Der Nachtanteil der gewohnten Verteilung zählt nicht. Die übrigen Anteile je Schichtart gelten für die Dienste außer Nächten.');
    assert.equal(mixNightNote(mode, { nightPool: false, nightReason: 'MIX' }, mix), nightNote(mode));
    assert.equal(mixNightNote(mode, { nightPool: null, nightReason: null }, mix), nightNote(mode));
  }
});

test('the shares that apply: without the night share, scaled to 100 %, in EVEN and for never nights (as the solver)', () => {
  const mix = { categories: { EARLY: 0.3, DAY: 0.5, NIGHT: 0.2 }, areas: { AN: 1 } };
  const round = (m) => Object.fromEntries(Object.entries(m.categories).map(([k, v]) => [k, Math.round(v * 1000) / 1000]));
  for (const [mode, never] of [['EVEN', false], ['HABIT', true], [undefined, true], ['EVEN', true]]) {
    const e = effectiveMix(mix, mode, never);
    assert.deepEqual(round(e), { EARLY: 0.375, DAY: 0.625 }, `${mode} ${never}`);
    assert.deepEqual(e.areas, { AN: 1 });
  }
  assert.equal(mixText({ categories: effectiveMix(mix, 'EVEN', false).categories }), 'Früh 37,5 %, Tag 62,5 %');
  // HABIT without never nights, no night share, no mix: the stored mix applies as entered
  assert.equal(effectiveMix(mix, 'HABIT', false), null);
  assert.equal(effectiveMix(mix, undefined, false), null);
  assert.equal(effectiveMix({ categories: { DAY: 1 }, areas: {} }, 'EVEN', true), null);
  assert.equal(effectiveMix(null, 'EVEN', true), null);
  // a night share of 0 is left out too; only nights leaves no category shares
  assert.deepEqual(effectiveMix({ categories: { DAY: 1, NIGHT: 0 }, areas: {} }, 'EVEN', false).categories, { DAY: 1 });
  assert.deepEqual(effectiveMix({ categories: { NIGHT: 1 }, areas: {} }, 'HABIT', true).categories, {});
});

test('habit: without a duty in the history nothing is unusual, under 10 only longer lengths, else what was never worked', () => {
  for (const history of [{ hours: {} }, { hours: { '10.0': 0 } }, {}]) {
    const notes = habitNotes(history);
    assert.equal(notes.intro, 'Keine Dienste in den Monaten der Historie: Die Planung zählt für diese Person keine Schicht und keine Dienstlänge als ungewohnt.');
    assert.equal(notes.unusual, null);
  }
  const few = habitNotes({ hours: { '10.0': 4 } });
  assert.match(few.intro, /^Nur 4 Dienste .* weniger als 10:/);
  assert.equal(few.unusual, 'Länger als alle Dienste der Historie und damit ungewohnt: 12 h und mehr.');
  const many = habitNotes({ hours: { '8.0': 6, '12.0': 6 } });
  assert.match(many.intro, /^12 Dienste/);
  assert.equal(many.unusual, 'In diesen Monaten nicht gearbeitet und damit ungewohnt: unter 8 h, 10 bis unter 12 h.');
});

test('habit: usual lengths set for the person replace the history for the lengths, with or without one', () => {
  const twelve = 'Übliche Dienstlänge fest eingetragen: 12 h und mehr. Jede andere Länge kostet voll: unter 8 h, 8 bis unter 10 h, 10 bis unter 12 h. Für die Längen zählt die Historie nicht, für die Schichten weiter.';
  assert.equal(habitNotes({ hours: { '10.0': 30, '12.0': 2 } }, false, 25, [12]).unusual, twelve);
  assert.equal(habitNotes({ hours: { '10.0': 4 } }, true, 25, [12]).unusual, twelve);
  assert.equal(habitNotes(undefined, true, 25, [12]).unusual, twelve);
  assert.match(habitNotes({}, false, 25, [0, 8, 10, 12]).unusual, /kostet voll: keine Längenklasse\./);
  // empty: from the history as before
  assert.equal(habitNotes({ hours: { '8.0': 6, '12.0': 6 } }, undefined, 25, []).unusual,
    'In diesen Monaten nicht gearbeitet und damit ungewohnt: unter 8 h, 10 bis unter 12 h.');
});

test('habit: a length is usual only with the share of the duties, a short history and a share of 0 as before', () => {
  // two 12-hour duties among 30 of 10 hours (6 %): 12 hours stay unusual with the default share of 25 %
  const tenWithTwelves = { hours: { '10.0': 30, '12.0': 2 } };
  // the lengths not worked cost the whole weight, the rare ones half of it
  assert.equal(habitNotes(tenWithTwelves).unusual,
    'In diesen Monaten nicht gearbeitet und damit ungewohnt: unter 8 h, 8 bis unter 10 h. In weniger als 25 % der Dienste gearbeitet und damit selten, ein Dienst darin kostet halb so viel: 12 h und mehr.');
  // exactly the share is enough
  assert.match(habitNotes({ hours: { '10.0': 30, '12.0': 10 } }).unusual, /: unter 8 h, 8 bis unter 10 h\.$/);
  // a share of 0: one duty makes a length usual
  assert.equal(habitNotes(tenWithTwelves, false, 0).unusual, 'In diesen Monaten nicht gearbeitet und damit ungewohnt: unter 8 h, 8 bis unter 10 h.');
  // fewer than ten duties: only longer lengths, whatever the share
  assert.equal(habitNotes({ hours: { '10.0': 8, '12.0': 1 } }).unusual, 'Länger als alle Dienste der Historie und damit ungewohnt: keine Längenklasse.');
});

test('habit: the months before the month count, without months all, without a duty in them all', () => {
  const months = { '2026-05': { shifts: { L: 10 }, hours: { 12: 10 } }, '2026-10': { shifts: { S: 6 }, hours: { 10: 6 } },
    '2026-12': { shifts: { S: 5 }, hours: { 10: 5 } }, '2027-01': { shifts: { L: 9 }, hours: { 12: 9 } } };
  const history = { shifts: { L: 19, S: 11 }, hours: { 10: 11, 12: 19 }, months };
  // four months before January 2027: September to December; the 12-hour duties of May and January do not count
  assert.deepEqual(recentHistory(history, '2027-01', 4), { history: { shifts: { S: 11 }, hours: { 10: 11 } }, from: '2026-09', to: '2026-12', older: false });
  assert.deepEqual(recentHistory(history, '2027-01', 12).history, { shifts: { L: 10, S: 11 }, hours: { 10: 11, 12: 10 } });
  assert.equal(recentHistory(history, '2027-01', 1).from, '2026-12');
  // no duty in those months: all of them
  assert.deepEqual(recentHistory(history, '2026-09', 3), { history, from: '2026-05', to: '2027-01', older: true });
  // without months (written before them): everything
  const old = { shifts: { L: 19 }, hours: { 12: 19 } };
  assert.deepEqual(recentHistory(old, '2027-01', 4), { history: old, from: null, to: null, older: false });
  // fewer than ten duties in the whole history: all of it, short
  const entry = { shifts: { S: 6 }, hours: { 10: 6 }, months: { '2026-03': { shifts: { S: 6 }, hours: { 10: 6 } } } };
  assert.deepEqual(recentHistory(entry, '2027-01', 4), { history: entry, from: null, to: null, older: false, short: true });
  // ten or more in the whole history but fewer in the months: those months, with the full rules
  const notes = habitNotes(recentHistory(history, '2027-01', 1).history, false);
  assert.match(notes.intro, /^5 Dienste in diesen Monaten/);
  assert.equal(habitNotes(entry, true).unusual, 'Länger als alle Dienste der Historie und damit ungewohnt: 12 h und mehr.');
});
