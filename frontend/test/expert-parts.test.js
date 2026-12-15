// The parts of Für Fachleute from the extensions (lib/expert-parts.js): two extensions with the same part make
// expertSections throw; the start of the program and the page Für Fachleute must not fail with it.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { extensionParts } from '../src/lib/expert-parts.js';

const part = (id) => ({ id, label: 'plugin.x.part', render() {} });

test('the parts of the switched on extensions, in their order', () => {
  const plugins = [{ id: 'a', expert: [part('einlesen')] }, { id: 'b', expert: [part('zuordnung')] }, { id: 'c', expert: [part('aus')] }];
  const { sections, problem } = extensionParts(plugins, new Set(['a', 'b']));
  assert.deepEqual(sections.map((s) => [s.plugin, s.id]), [['a', 'einlesen'], ['b', 'zuordnung']]);
  assert.equal(problem, null);
});

test('two extensions with the same part: none of their parts, no error, the reason kept for the page', () => {
  const plugins = [{ id: 'a', expert: [part('einlesen')] }, { id: 'b', expert: [part('einlesen')] }];
  const { sections, problem } = extensionParts(plugins, new Set(['a', 'b']));
  assert.deepEqual(sections, []);
  assert.match(problem, /\ba\b.*\bb\b.*einlesen/);
});
