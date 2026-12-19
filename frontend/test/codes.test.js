import { test } from 'node:test';
import assert from 'node:assert/strict';
import { hitText, messageText, shiftCodes } from '../src/lib/codes.js';

test('hit texts name the area when the names are given', () => {
  const hit = { code: 'overstaffing', params: { areaId: 'X', from: '2030-03-01T08:00', to: '2030-03-01T10:00', planned: 3, upper: 2 } };
  assert.match(hitText(hit), /^Bereich X,/);
  assert.match(hitText(hit, new Map([['X', 'Nord']])), /^Bereich Nord,/);
  assert.match(hitText(hit, new Map([['Y', 'Süd']])), /^Bereich X,/);
});

test('a duty in a length the recent months did not have and one they had rarely have their own texts', () => {
  assert.equal(hitText({ code: 'personLengths', params: { shiftId: 'AN-T' } }), 'Dienst AN-T mit einer Länge, die die Person in den letzten Monaten nicht hatte.');
  assert.equal(hitText({ code: 'personLengths', params: { shiftId: 'AN-T', rare: true } }),
    'Dienst AN-T mit einer Länge, die die Person in den letzten Monaten selten hatte (halber Abzug).');
  assert.equal(hitText({ code: 'personLengths', params: { shiftId: 'AN-T', fixed: true } }),
    'Dienst AN-T mit einer Länge außerhalb der üblichen Dienstlänge, die für die Person eingetragen ist.');
});

test('hit texts name the shift by its code when the codes are given', () => {
  const hit = { code: 'neverRestriction', params: { shiftId: 'AN-T' } };
  const codes = shiftCodes({ shifts: [{ id: 'AN-T', code: 'A2' }, { id: 'X-1' }] });
  assert.equal(hitText(hit), 'Dienst AN-T trotz Einschränkung „nie“ für diese Person.');
  assert.equal(hitText(hit, null, codes), 'Dienst A2 trotz Einschränkung „nie“ für diese Person.');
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

test('a solve option out of range is named in the words of the fields, with its bounds', () => {
  assert.equal(messageText({ code: 'request.solveOptionRange', params: { option: 'timeLimitSeconds', min: 1, max: 86400 } }),
    'Ungültiger Planungswert Zeitlimit (s): erlaubt sind 1 bis 86 400.');
  assert.equal(messageText({ code: 'request.solveOptionRange', params: { option: 'seed', min: 0, max: 9007199254740991 } }),
    'Ungültiger Planungswert Startwert (Seed): erlaubt sind 0 bis 9 007 199 254 740 991.');
});

test('a write refused as too large to store reads as a message, not as its code', () => {
  const text = messageText({ code: 'data.tooLarge', params: { table: 'dataset', length: 70000000, maxValue: 67108864 },
    error: 'Die Daten wären zu groß zum Speichern. Es wurde nichts gespeichert.' });
  assert.match(text, /mit .+ Zeichen zu groß zum Speichern \(höchstens .+, Tabelle dataset\)/);
  assert.doesNotMatch(text, /data\.tooLarge|\{/);
});
