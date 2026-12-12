import { test } from 'node:test';
import assert from 'node:assert/strict';
import { editedWishChanged, hasUnsavedInput, refreshWaits, shiftChoices } from '../src/views/inputs.js';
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

test('unsaved input: typed and not saved asks, empty and saved forms do not', () => {
  // nothing typed
  assert.equal(hasUnsavedInput({ 'quick-person': '', 'abs-from': '' }, {}), false);
  assert.equal(hasUnsavedInput({ 'quick-free': '  ' }, {}), false);
  // typed into the quick form or a date of an add form, not saved
  assert.equal(hasUnsavedInput({ 'quick-person': 'Muster', 'abs-from': '' }, {}), true);
  assert.equal(hasUnsavedInput({ 'abs-from': '2027-01-05' }, {}), true);
  // the add form keeps its dates after "Hinzufügen": the saved values do not ask
  assert.equal(hasUnsavedInput({ 'abs-from': '2027-01-05', 'abs-to': '' }, { 'abs-from': '2027-01-05', 'abs-to': '' }), false);
  // changed after saving: asks again
  assert.equal(hasUnsavedInput({ 'abs-from': '2027-01-06' }, { 'abs-from': '2027-01-05' }), true);
  // emptied after saving: nothing to lose
  assert.equal(hasUnsavedInput({ 'abs-from': '' }, { 'abs-from': '2027-01-05' }), false);
});

test('refresh on its own: waits while saving, in a dialog or with the focus in a field (as on the Dienstplan)', () => {
  assert.equal(refreshWaits({}), false);
  assert.equal(refreshWaits({ activeTag: 'BODY' }), false);
  assert.equal(refreshWaits({ activeTag: 'BUTTON' }), false);
  assert.equal(refreshWaits({ saving: true, activeTag: 'BODY' }), true);
  assert.equal(refreshWaits({ dialogOpen: true }), true);
  for (const tag of ['INPUT', 'SELECT', 'TEXTAREA']) assert.equal(refreshWaits({ activeTag: tag }), true, tag);
});

test('changing a wish: refused when someone else changed or removed it meanwhile', () => {
  const wish = { personId: 'P1', date: '2027-01-08', kind: 'OFF', shiftId: null };
  assert.equal(editedWishChanged([wish, { personId: 'P2', date: '2027-01-08', kind: 'DUTY' }], { ...wish }), false);
  assert.equal(editedWishChanged([{ ...wish, shiftId: undefined }], wish), false);
  assert.equal(editedWishChanged([{ ...wish, kind: 'DUTY' }], wish), true);
  assert.equal(editedWishChanged([{ ...wish, kind: 'SHIFT', shiftId: 'S1' }], { ...wish, kind: 'SHIFT', shiftId: 'S2' }), true);
  assert.equal(editedWishChanged([], wish), true);
});
