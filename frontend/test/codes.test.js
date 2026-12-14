import { test } from 'node:test';
import assert from 'node:assert/strict';
import { hitText, shiftCodes } from '../src/lib/codes.js';

test('hit texts name the area when the names are given', () => {
  const hit = { code: 'overstaffing', params: { areaId: 'X', from: '2030-03-01T08:00', to: '2030-03-01T10:00', planned: 3, upper: 2 } };
  assert.match(hitText(hit), /^Bereich X,/);
  assert.match(hitText(hit, new Map([['X', 'Nord']])), /^Bereich Nord,/);
  assert.match(hitText(hit, new Map([['Y', 'Süd']])), /^Bereich X,/);
});

test('hit texts name the shift by its code when the codes are given', () => {
  const hit = { code: 'neverRestriction', params: { shiftId: 'AN-T' } };
  const codes = shiftCodes({ shifts: [{ id: 'AN-T', code: 'A2' }, { id: 'X-1' }] });
  assert.equal(hitText(hit), 'Dienst AN-T ist für diese Person gesperrt.');
  assert.equal(hitText(hit, null, codes), 'Dienst A2 ist für diese Person gesperrt.');
  assert.equal(codes.get('X-1'), 'X-1');
  assert.equal(hitText({ code: 'forwardRotation', params: { fromShiftId: 'AN-T', toShiftId: 'X-1' } }, null, codes), 'Rückwärtswechsel von A2 auf X-1.');
  assert.match(hitText({ code: 'dailyRest', params: { restMinutes: 600, previousShiftId: 'AN-T', previousDate: '2027-01-31' } }, null, codes), /nach Dienst A2 am/);
  assert.match(hitText({ code: 'overstaffing', params: { areaId: 'X', from: '2030-03-01T08:00', to: '2030-03-01T10:00', planned: 3, upper: 2 } }, null, codes), /^Bereich X,/);
});

test('hit texts: days of the planning month in the short form of the plan, other days in full', () => {
  const codes = new Map([['AN-T', 'A2'], ['AN-S', 'A3']]);
  const rest = { code: 'dailyRest', params: { restMinutes: 600, previousShiftId: 'AN-T', previousDate: '2027-01-31' } };
  // the previous day in the month: short with the weekday; without the month or outside it: in full
  assert.match(hitText(rest, null, codes, '2027-01'), /nach Dienst A2 am So 31\.01\./);
  assert.match(hitText(rest, null, codes, '2027-02'), /nach Dienst A2 am 31\.01\.2027/);
  assert.match(hitText(rest, null, codes), /am 31\.01\.2027/);
  // date and time: the short day with the time
  const over = { code: 'overstaffing', params: { areaId: 'X', from: '2030-03-01T08:00', to: '2030-03-01T10:00', planned: 3, upper: 2 } };
  const text = hitText(over, null, codes, '2030-03');
  assert.ok(text.includes('Fr 01.03. 08:00') && !text.includes('2030'), text);
});

test('the compensatory rest hit of a viewer names no balance', () => {
  assert.equal(hitText({ code: 'hit.compRestBalance', params: { planned: 3, balance: 2 } }), '3 Ersatzruhetage geplant, offen sind nur 2.');
  assert.equal(hitText({ code: 'hit.compRestBalance', params: { planned: 3 } }), '3 Ersatzruhetage geplant, mehr als offen sind.');
});
