import { test } from 'node:test';
import assert from 'node:assert/strict';
import { shiftChoices } from '../src/views/inputs.js';
import { t } from '../src/lib/texts.js';

const dataset = { shifts: [{ id: 'S1', areaId: 'A' }, { id: 'S2', areaId: 'B' }] };

test('wish form: a person without shifts gets only "arbeiten" and the reason instead of an empty shift choice', () => {
  const none = shiftChoices(dataset, { id: 'P1', areaIds: ['C'] });
  assert.deepEqual(none.shifts, []);
  assert.equal(none.none, true);
  assert.deepEqual(none.wishKinds, ['DUTY']);
  assert.equal(none.wishNote, t('inputs.wishNoShifts'));
  assert.match(none.wishNote, /keine Schicht.*Stammdaten/);

  const some = shiftChoices(dataset, { id: 'P2', areaIds: ['B'] });
  assert.deepEqual(some.shifts.map((s) => s.id), ['S2']);
  assert.equal(some.none, false);
  assert.deepEqual(some.wishKinds, ['DUTY', 'SHIFT', 'NOT_SHIFT']);
  assert.equal(some.wishNote, null);

  // nobody chosen yet: the forms are hidden, no reason shown
  assert.equal(shiftChoices(dataset, undefined).none, false);
});
