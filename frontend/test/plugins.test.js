import { test } from 'node:test';
import assert from 'node:assert/strict';
import { existsSync, readdirSync, readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import { TEXTS, t } from '../src/lib/texts.js';
import { expertSections, helpPages, register, routes } from '../src/lib/plugins.js';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
const base = join(root, '..', 'plugins');
const ids = readdirSync(base).filter((id) => existsSync(join(base, id, 'plugin.json'))).sort();
const front = (id) => import(pathToFileURL(join(base, id, 'frontend', 'index.js')).href).then((m) => m.default);
const sources = (dir) => (existsSync(dir) ? readdirSync(dir, { recursive: true }).map(String).filter((f) => /\.m?js$/.test(f))
  .map((f) => [f, readFileSync(join(dir, f), 'utf8')]) : []);

test('every plugin front end matches its plugin.json and registers without touching other texts', async () => {
  assert.ok(ids.includes('beispiel'));
  const texts = { ...TEXTS };
  for (const id of ids) {
    const manifest = JSON.parse(readFileSync(join(base, id, 'plugin.json'), 'utf8'));
    assert.equal(manifest.id, id);
    if (!existsSync(join(base, id, 'frontend', 'index.js'))) continue;
    const p = await front(id);
    assert.equal(p.id, id);
    register(p, texts);
    // every text key it uses exists, its help pages are its docs with their titles
    for (const page of p.pages ?? []) for (const key of [page.tab, page.intro]) assert.ok(Object.hasOwn(texts, key), key);
    if (p.importSource) assert.ok(Object.hasOwn(texts, p.importSource.label));
    const docs = existsSync(join(base, id, 'docs')) ? readdirSync(join(base, id, 'docs')).filter((f) => f.endsWith('.md')).sort() : [];
    assert.deepEqual((p.help ?? []).map((x) => `${x.page}.md`).sort(), docs);
    for (const x of p.help ?? []) {
      assert.equal(readFileSync(join(base, id, 'docs', `${x.page}.md`), 'utf8').split('\n', 1)[0], `# ${x.title}`);
    }
  }
});

test('a plugin front end uses only lib/plugin-api.js and its own files, the core never a plugin', () => {
  for (const id of ids) {
    for (const [file, src] of sources(join(base, id, 'frontend'))) {
      for (const [, spec] of src.matchAll(/\bfrom\s+['"]([^'"]+)['"]|\bimport\(\s*['"]([^'"]+)['"]/g)) {
        assert.ok(spec === '../../../frontend/src/lib/plugin-api.js' || spec.startsWith('./'), `plugins/${id}/frontend/${file} imports ${spec}`);
      }
    }
  }
  for (const [file, src] of sources(join(root, 'src'))) {
    assert.doesNotMatch(src, /plugins\/[a-z0-9]+\//, `src/${file} uses a plugin`);
  }
});

test('register checks the optional steps of an import source; a source without them is unchanged', () => {
  const texts = { 'plugin.s1.x': 'X' };
  const render = () => {};
  const step = (id, more = {}) => ({ id, label: 'plugin.s1.x', ready: () => true, render, ...more });
  const source = (more) => ({ label: 'plugin.s1.x', render, ...more });
  register({ id: 's1', importSource: source({}) }, texts);
  register({ id: 's2', importSource: source({ steps: [step('ordner', { setup: true }), step('monat')], request: () => null,
    setUp: () => true, blockers: () => [] }) }, texts);
  assert.throws(() => register({ id: 's3', importSource: source({ steps: [step('a')] }) }, texts), /request/);
  assert.throws(() => register({ id: 's3', importSource: source({ steps: [step('uebernehmen')], request: render }) }, texts), /step id/);
  assert.throws(() => register({ id: 's3', importSource: source({ steps: [step('A b')], request: render }) }, texts), /step id/);
  assert.throws(() => register({ id: 's3', importSource: source({ steps: [step('a'), step('a')], request: render }) }, texts), /twice/);
  assert.throws(() => register({ id: 's3', importSource: source({ steps: [step('a', { ready: null })], request: render }) }, texts), /ready/);
  assert.throws(() => register({ id: 's3', importSource: source({ steps: [step('a')], request: render, blockers: [] }) }, texts), /blockers/);
  assert.throws(() => register({ id: 's3', importSource: source({ steps: [], request: render }) }, texts), /steps/);
  // the texts it names must exist: a wrong key would stop the page Daten übernehmen
  assert.throws(() => register({ id: 's3', importSource: source({ label: 'plugin.s3.weg' }) }, texts), /text plugin.s3.weg/);
  assert.throws(() => register({ id: 's3', importSource: source({ steps: [step('a', { label: 'plugin.s3.weg' })], request: render }) }, texts),
    /text plugin.s3.weg/);
  assert.throws(() => register({ id: 's3', importSource: source({ steps: [step('a', { missing: 'plugin.s3.weg' })], request: render }) }, texts),
    /text plugin.s3.weg/);
  // the core's own source ids
  assert.throws(() => register({ id: 'datei' }, texts), /core/);
  assert.throws(() => register({ id: 'quelle' }, texts), /core/);
});

test('register checks the sections for experts; a plugin without them is unchanged', () => {
  const texts = { 'plugin.e1.x': 'X' };
  const render = () => {};
  const section = (id, more = {}) => ({ id, label: 'plugin.e1.x', render, ...more });
  register({ id: 'e1' }, texts);
  register({ id: 'e2', expert: [section('einlesen', { help: 'hilfe#teil' }), section('zuordnung-2')] }, texts);
  assert.throws(() => register({ id: 'e3', expert: section('a1') }, texts), /expert is no list/);
  assert.throws(() => register({ id: 'e3', expert: [section('A b')] }, texts), /section id/);
  assert.throws(() => register({ id: 'e3', expert: [section('a')] }, texts), /section id/);
  assert.throws(() => register({ id: 'e3', expert: [section('a1'), section('a1')] }, texts), /twice/);
  assert.throws(() => register({ id: 'e3', expert: [section('a1', { render: null })] }, texts), /render/);
  assert.throws(() => register({ id: 'e3', expert: [section('a1', { label: 'plugin.e3.weg' })] }, texts), /text plugin.e3.weg/);
  // without the month picker: month false; anything but true or false is refused
  register({ id: 'e4', expert: [section('ohne-monat', { month: false }), section('mit-monat', { month: true })] }, texts);
  assert.throws(() => register({ id: 'e3', expert: [section('a1', { month: 'nein' })] }, texts), /month/);
  // the core's own sections keep their addresses
  assert.throws(() => register({ id: 'e3', expert: [section('dateien')] }, texts), /section id/);
  assert.throws(() => register({ id: 'e3', expert: [section('planung')] }, texts), /section id/);
  assert.throws(() => register({ id: 'e3', expert: [section('sicherung')] }, texts), /section id/);
});

test('the sections for experts of the switched on plugins, in their order, with the guide section of their help', () => {
  const render = () => {};
  const a = { id: 'aa', expert: [{ id: 'einlesen', label: 'plugin.aa.e', help: 'hilfe#optionen', render }, { id: 'zuordnung', label: 'plugin.aa.z', render }] };
  const b = { id: 'bb', expert: [{ id: 'mehr', label: 'plugin.bb.m', help: 'mehr', month: false, render }] };
  const c = { id: 'cc', pages: [] };
  assert.deepEqual(expertSections([a, b, c], new Set()), []);
  assert.deepEqual(expertSections([a, b, c], new Set(['bb', 'aa', 'cc'])).map((x) => [x.id, x.label, x.section, x.plugin, x.render === render, x.month]), [
    ['einlesen', 'plugin.aa.e', 'plugin-aa-hilfe#optionen', 'aa', true, undefined],
    ['zuordnung', 'plugin.aa.z', null, 'aa', true, undefined],
    ['mehr', 'plugin.bb.m', 'plugin-bb-mehr', 'bb', true, false]]);
  // two plugins with the same section: one address, so refused
  assert.throws(() => expertSections([a, { id: 'dd', expert: [{ id: 'einlesen', label: 'x', render }] }], new Set(['aa', 'dd'])),
    /section einlesen twice/);
});

test('register refuses texts outside the plugin\'s own keys and replacing a core text', () => {
  const texts = { 'nav.plan': 'Plan' };
  assert.throws(() => register({ id: 'x1', texts: { 'nav.plan': 'Weg' } }, texts), /must start with/);
  assert.throws(() => register({ id: 'x1', texts: { 'plugin.x2.a': 'b' } }, texts), /must start with/);
  register({ id: 'x1', texts: { 'plugin.x1.a': 'b' } }, texts);
  assert.throws(() => register({ id: 'x1', texts: { 'plugin.x1.a': 'c' } }, texts), /exists already/);
  assert.throws(() => register({ id: 'X', texts: {} }, texts), /lower-case/);
  assert.throws(() => register({ id: 'x3', pages: [{ path: 'a' }] }, texts), /no render/);
});

test('only switched on plugins get routes and help pages, in their group, for readers only when marked', () => {
  const texts = { ...TEXTS };
  const render = () => {};
  const own = register({ id: 'eigen', texts: { 'plugin.eigen.g': 'Eigen', 'plugin.eigen.a': 'A', 'plugin.eigen.b': 'B' },
    group: { label: 'plugin.eigen.g' }, pages: [{ path: 'a', tab: 'plugin.eigen.a', viewer: true, help: 'hilfe#teil', render },
      { path: 'b', tab: 'plugin.eigen.b', render }], help: [{ page: 'hilfe', title: 'Hilfe' }] }, texts);
  const core = register({ id: 'kern', texts: { 'plugin.kern.a': 'K' }, group: 'settings', pages: [{ path: 'a', tab: 'plugin.kern.a', render }] }, texts);
  const tt = (k) => texts[k];
  const groups = { settings: 'Einstellungen' };
  assert.deepEqual(routes([own, core], new Set(), groups, tt), []);
  const r = routes([own, core], new Set(['eigen', 'kern']), groups, tt);
  assert.deepEqual(r.map((x) => [x.path, x.group, x.viewer, x.section]), [
    ['plugin/eigen/a', 'plugin-eigen', 'plugin-eigen', 'plugin-eigen-hilfe#teil'],
    ['plugin/eigen/b', 'plugin-eigen', undefined, null],
    ['plugin/kern/a', 'settings', undefined, null]]);
  assert.equal(groups['plugin-eigen'], 'Eigen');
  assert.throws(() => routes([{ id: 'zz', group: 'nirgends', pages: [{ path: 'a', tab: 'x', render }] }], new Set(['zz']), groups, tt),
    /unknown menu group/);
  // a group of an earlier version, when the menu has it no more: the group that has its pages now
  const old = { id: 'alt', texts: { 'plugin.alt.a': 'Alt' }, group: 'check', pages: [{ path: 'a', tab: 'plugin.alt.a', viewer: true, render }] };
  assert.deepEqual(routes([old], new Set(['alt']), { plan: 'Planen' }, tt).map((x) => [x.group, x.viewer]), [['plan', 'plan']]);
  // the guide was a menu group of its own; it is the question mark in the header now: its pages go under Einstellungen
  const guide = { ...old, id: 'hilfe', group: 'guide' };
  assert.deepEqual(routes([guide], new Set(['hilfe']), { settings: 'Einstellungen' }, tt).map((x) => x.group), ['settings']);
  assert.deepEqual(routes([old], new Set(['alt']), { check: 'Prüfen', plan: 'Planen' }, tt).map((x) => x.group), ['check']);
  // settings, an import source or help only: no menu group needed, no route
  assert.deepEqual(routes([{ id: 'ohne', help: [{ page: 'h', title: 'H' }] }], new Set(['ohne']), groups, tt), []);
  assert.deepEqual(helpPages([own, core], new Set(['eigen'])), [['plugin-eigen-hilfe', 'Hilfe']]);
  assert.deepEqual(helpPages([own, core], new Set()), []);
  assert.ok(t('extensions.none'));
});
