import { test } from 'node:test';
import assert from 'node:assert/strict';
import { formState } from '../src/lib/form-state.js';

const form = (...fields) => ({ querySelectorAll: () => fields.map((f) => ({ type: 'text', name: '', ...f })) });

test('form state: the same after typing and undoing, different while something is entered', () => {
  const read = form({ value: 'Ahorn' }, { type: 'checkbox', value: 'on', checked: false });
  assert.equal(formState(form({ value: 'Ahorn' }, { type: 'checkbox', value: 'on', checked: false })), formState(read));
  assert.notEqual(formState(form({ value: 'Ahorn2' }, { type: 'checkbox', value: 'on', checked: false })), formState(read));
  assert.notEqual(formState(form({ value: 'Ahorn' }, { type: 'checkbox', value: 'on', checked: true })), formState(read));
});

test('form state: values of two fields swapped, a line added or a box of a group differ', () => {
  assert.notEqual(formState(form({ value: '1' }, { value: '2' })), formState(form({ value: '2' }, { value: '1' })));
  assert.notEqual(formState(form({ value: '1' }, { value: '' })), formState(form({ value: '1' })));
  const days = (...on) => form(...[0, 1, 2].map((i) => ({ type: 'checkbox', name: 'days', value: String(i), checked: on.includes(i) })));
  assert.notEqual(formState(days(0)), formState(days(1)));
});

test('form state: named fields count by name, not by the order of their rows', () => {
  const [a, b] = [{ name: 'place-P1', value: '1' }, { name: 'place-P2', value: '2' }];
  assert.equal(formState(form(a, b)), formState(form(b, a)));
  assert.notEqual(formState(form(a, b)), formState(form({ ...b, value: '1' }, { ...a, value: '2' })));
});

test('form state: what the form shows without a field counts too', () => {
  const f = form({ value: 'Ahorn' });
  assert.notEqual(formState(f, [{ shiftId: 'S1' }]), formState(f, []));
  assert.equal(formState(f, [{ shiftId: 'S1' }]), formState(f, [{ shiftId: 'S1' }]));
});
