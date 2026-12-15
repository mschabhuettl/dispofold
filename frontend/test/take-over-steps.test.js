// The step model of Daten übernehmen (lib/take-over-steps.js) with made-up sources.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { blockerKey, flowSteps, isDone, pickSource, reachable, stepHref } from '../src/lib/take-over-steps.js';

const withSteps = { id: 'alt', steps: [{ id: 'ordner', setup: true }, { id: 'monat' }, { id: 'ergebnis' }] };
const single = { id: 'eins' };
const file = { id: 'datei', steps: [{ id: 'laden' }, { id: 'ergebnis' }] };

test('before the choice only the source step; then the steps of the source and the core\'s Übernehmen', () => {
  assert.deepEqual(flowSteps(null, { choice: true }).map((s) => s.id), ['quelle']);
  assert.deepEqual(flowSteps(withSteps, { choice: true }).map((s) => s.id), ['quelle', 'ordner', 'monat', 'ergebnis', 'uebernehmen']);
  assert.deepEqual(flowSteps(file).map((s) => s.id), ['laden', 'ergebnis', 'uebernehmen']);
  assert.equal(flowSteps(withSteps).at(-1).core, true);
});

test('a source without steps is one step without an id', () => {
  assert.deepEqual(flowSteps(single, { choice: true }).map((s) => s.id), ['quelle', null]);
  assert.deepEqual(flowSteps(single).map((s) => s.id), [null]);
});

test('the address names source and step; else the source chosen last, the only one, or the choice', () => {
  const sources = [withSteps, single, file];
  assert.deepEqual(pickSource(sources, ['alt', 'monat']), { source: withSteps, step: 'monat' });
  assert.deepEqual(pickSource(sources, ['eins']), { source: single, step: null });
  assert.deepEqual(pickSource(sources, [], 'datei'), { source: file, step: null });
  assert.deepEqual(pickSource(sources, []), { source: null, step: 'quelle' });
  assert.deepEqual(pickSource(sources, ['weg'], 'eins'), { source: single, step: null });
  assert.deepEqual(pickSource([file], []), { source: file, step: null });
  // the choice itself, with the source chosen last marked
  assert.deepEqual(pickSource(sources, ['quelle'], 'alt'), { source: withSteps, step: 'quelle' });
  assert.deepEqual(pickSource(sources, ['quelle']), { source: null, step: 'quelle' });
});

test('a step after one not done opens that one instead', () => {
  const steps = flowSteps(withSteps, { choice: true });
  // quelle (core, always passed), ordner done, monat not done
  const done = [true, true, false, false, false];
  assert.deepEqual(reachable(steps, done, 'ergebnis'), { index: 2, redirected: true });
  assert.deepEqual(reachable(steps, done, 'uebernehmen'), { index: 2, redirected: true });
  assert.deepEqual(reachable(steps, done, 'ordner'), { index: 1, redirected: false });
  assert.deepEqual(reachable(steps, done, 'quelle'), { index: 0, redirected: false });
  assert.deepEqual(reachable(steps, done, null), { index: 2, redirected: false });
  assert.deepEqual(reachable(steps, done, 'gibtsnicht'), { index: 2, redirected: true });
});

test('all steps of the source done: Übernehmen is open, and the first open step without a name', () => {
  const steps = flowSteps(file);
  assert.deepEqual(reachable(steps, [true, true, false], 'uebernehmen'), { index: 2, redirected: false });
  assert.deepEqual(reachable(steps, [true, true, false], null), { index: 2, redirected: false });
  assert.deepEqual(reachable(steps, [false, false, false], null), { index: 0, redirected: false });
});

test('a step with blockers is done only when exactly these were passed over', () => {
  const blockers = [{ text: 'Kein Bedarf' }, { text: '1 Code ohne Regel' }];
  assert.equal(isDone(true), true);
  assert.equal(isDone(false), false);
  assert.equal(isDone(true, blockers), false);
  assert.equal(isDone(true, blockers, blockerKey(blockers)), true);
  assert.equal(isDone(true, blockers, blockerKey(blockers.slice(1))), false);
  assert.equal(isDone(false, blockers, blockerKey(blockers)), false);
  assert.equal(blockerKey([{ text: 'a', href: '#/x' }]), blockerKey([{ text: 'a' }]));
});

test('addresses of steps', () => {
  assert.equal(stepHref('datei', 'laden'), '#/uebernehmen/datei/laden');
  assert.equal(stepHref('eins'), '#/uebernehmen/eins');
});
