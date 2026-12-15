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

test('two extensions with the same part: only theirs are left out, the others stay, the page names both in German', () => {
  const plugins = [{ id: 'a', expert: [part('einlesen'), part('nur-a')] }, { id: 'b', expert: [part('einlesen')] },
    { id: 'c', expert: [part('zuordnung')] }];
  const { sections, problem } = extensionParts(plugins, new Set(['a', 'b', 'c']), { a: 'Erste', b: 'Zweite' });
  assert.deepEqual(sections.map((s) => [s.plugin, s.id]), [['c', 'zuordnung']]);
  assert.equal(problem, 'Die Erweiterungen „Erste“ und „Zweite“ bringen beide den Teil „einlesen“ mit. Ihre Teile fehlen hier, bis eine von beiden unter Einstellungen → Erweiterungen ausgeschaltet ist.');
});

test('a switched off extension does not clash', () => {
  const plugins = [{ id: 'a', expert: [part('einlesen')] }, { id: 'b', expert: [part('einlesen')] }];
  const { sections, problem } = extensionParts(plugins, new Set(['a']));
  assert.deepEqual(sections.map((s) => s.plugin), ['a']);
  assert.equal(problem, null);
});
