// Plugins built into this program (docs/plugins.md). scripts/build.mjs bundles each plugin's front end
// (plugins/<id>/frontend/index.js, default export, see below) into the module 'dispofold:plugins'; main.js registers
// them here. Only the ones the server lists as switched on (GET /api/extensions) get pages, menu entries and help.
//
// A plugin's front end:
// { id, texts: { 'plugin.<id>.…': '…', 'error.plugin.<id>.…': '…' },
//   group: { id, label } (own menu entry; label a text key) or the id of a core group ('data', 'settings', ...),
//   pages: [{ path, tab, intro, help, viewer, after, render(root, ctx, params) }] (text keys; help: '<page>' or
//     '<page>#<anchor>' of its help pages; viewer: readers see the page too; after: the path of the page of its
//     group it follows, e.g. 'uebernehmen'),
//   moved: { '<old page path>': '<address>' } (pages that moved: an old bookmark #/plugin/<id>/<old> leads there),
//   settings: { render(root, ctx) } (Einstellungen → Erweiterungen, while switched on),
//   importSource: { label, render(root, ctx) } (Daten übernehmen, a source to choose; one step of the flow): render
//     returns () => request | null, and the core adds its step "Übernehmen" (the request goes to its import source);
//     or it returns nothing and draws its steps itself (with importFlow of lib/plugin-api.js). Optional, instead of
//     one step: steps: [{ id, label, missing, setup, ready(ctx), render(root, ctx, next) }] (its steps up to the
//     result, each an address #/uebernehmen/<id>/<step>; the core draws the step bar, Zurück and Weiter, and adds its
//     step Übernehmen), request(ctx) (the request of that step), setUp(ctx) (set up: the short form) and
//     blockers(ctx) ([{ text, href }]: "Trotzdem weiter"); ready, request, setUp and blockers may return a promise,
//   backup: { label, render(root, ctx) } (Einstellungen → Für Fachleute → Dateien, in a fold "Von Erweiterungen"),
//   expert: [{ id, label, help, month, render(root, ctx, params) }] (sections under Einstellungen → Für Fachleute, before
//     the core's, each an address #/fachleute/<id>; params: the parts after it; label a text key, help as for pages;
//     month: false without the month picker),
//   help: [{ page, title }] (plugins/<id>/docs/<page>.md, in the guide as plugin-<id>-<page>) }
import { CORE_EXPERT } from './expert-sections.js';
import { OLD_GROUPS } from './nav.js';
import { CORE_SOURCES, CORE_STEPS, STEP_ID } from './take-over-steps.js';
import { TEXTS } from './texts.js';

const ID = /^[a-z][a-z0-9]{1,30}$/;
const SECTION_ID = /^[a-z][a-z0-9-]{1,30}$/;

/**
 * Checks the optional steps of an import source (docs/plugins.md); a source without them is one step as before. The
 * texts it names (label, the label and missing of each step) must exist: a wrong key would stop the page.
 */
function checkSteps(id, source, texts) {
  const known = (key, what) => {
    if (typeof key !== 'string' || !Object.hasOwn(texts, key)) throw new Error(`plugin ${id}: ${what} is no text ${key}`);
  };
  known(source.label, 'importSource.label');
  for (const key of ['setUp', 'blockers']) {
    if (key in source && typeof source[key] !== 'function') throw new Error(`plugin ${id}: importSource.${key} is not a function`);
  }
  if (!('steps' in source)) return;
  if (!Array.isArray(source.steps) || !source.steps.length) throw new Error(`plugin ${id}: importSource.steps is no list of steps`);
  if (typeof source.request !== 'function') throw new Error(`plugin ${id}: importSource with steps has no request`);
  const seen = new Set();
  for (const step of source.steps) {
    if (!STEP_ID.test(step?.id ?? '') || CORE_STEPS.includes(step.id)) throw new Error(`plugin ${id}: step id ${step?.id}`);
    if (seen.has(step.id)) throw new Error(`plugin ${id}: step ${step.id} twice`);
    seen.add(step.id);
    for (const fn of ['ready', 'render']) {
      if (typeof step[fn] !== 'function') throw new Error(`plugin ${id}: step ${step.id} has no ${fn}`);
    }
    known(step.label, `step ${step.id} label`);
    if ('missing' in step) known(step.missing, `step ${step.id} missing`);
  }
}

/** Checks a plugin's sections for experts (docs/plugins.md): own addresses, not those of the core, and existing texts. */
function checkExpert(id, expert, texts) {
  if (!Array.isArray(expert)) throw new Error(`plugin ${id}: expert is no list of sections`);
  const seen = new Set();
  for (const section of expert) {
    if (!SECTION_ID.test(section?.id ?? '') || CORE_EXPERT.includes(section.id)) throw new Error(`plugin ${id}: section id ${section?.id}`);
    if (seen.has(section.id)) throw new Error(`plugin ${id}: section ${section.id} twice`);
    seen.add(section.id);
    if (typeof section.render !== 'function') throw new Error(`plugin ${id}: section ${section.id} has no render`);
    if ('month' in section && typeof section.month !== 'boolean') throw new Error(`plugin ${id}: section ${section.id} month is no true or false`);
    if (typeof section.label !== 'string' || !Object.hasOwn(texts, section.label)) {
      throw new Error(`plugin ${id}: section ${section.id} label is no text ${section.label}`);
    }
  }
}

/** Checks a plugin's front end and adds its texts; a plugin can neither replace a core text nor another plugin's. */
export function register(plugin, texts = TEXTS) {
  if (!ID.test(plugin?.id ?? '')) throw new Error(`plugin id ${plugin?.id} is not lower-case letters and digits`);
  if (CORE_SOURCES.includes(plugin.id)) throw new Error(`plugin id ${plugin.id} is a source of the core`);
  const prefixes = [`plugin.${plugin.id}.`, `error.plugin.${plugin.id}.`];
  for (const [key, value] of Object.entries(plugin.texts ?? {})) {
    if (!prefixes.some((p) => key.startsWith(p))) throw new Error(`plugin ${plugin.id}: text ${key} must start with ${prefixes.join(' or ')}`);
    if (Object.hasOwn(texts, key)) throw new Error(`plugin ${plugin.id}: text ${key} exists already`);
    if (typeof value !== 'string') throw new Error(`plugin ${plugin.id}: text ${key} is not a string`);
    texts[key] = value;
  }
  for (const page of plugin.pages ?? []) {
    if (!/^[a-z0-9-]+$/.test(page.path ?? '')) throw new Error(`plugin ${plugin.id}: page path ${page.path}`);
    if (typeof page.render !== 'function') throw new Error(`plugin ${plugin.id}: page ${page.path} has no render`);
  }
  if (plugin.importSource) checkSteps(plugin.id, plugin.importSource, texts);
  if ('expert' in plugin) checkExpert(plugin.id, plugin.expert, texts);
  return plugin;
}

/** Address of a plugin page: #/plugin/<id>/<path>. */
export const pagePath = (id, path) => `plugin/${id}/${path}`;

/** Id of a plugin help page in the guide, and so its file name (anleitung/plugin-<id>-<page>). */
export const helpPage = (id, page) => `plugin-${id}-${page}`;

/** The guide section of a plugin page's help ('<page>' or '<page>#<anchor>'). */
export function helpSection(plugin, help) {
  if (!help) return null;
  const [page, anchor] = help.split('#');
  return `${helpPage(plugin.id, page)}${anchor ? `#${anchor}` : ''}`;
}

/**
 * The routes of the switched on plugins for main.js: { path, group, label, tab, intro, section, view, viewer }.
 * groups: the labels of the menu groups by id, extended by the plugins' own groups.
 */
export function routes(plugins, enabled, groups, t) {
  const out = [];
  for (const p of plugins.filter((x) => enabled.has(x.id))) {
    if (!p.pages?.length) continue; // settings, an import source or help only: no menu entry
    const own = typeof p.group === 'object' && p.group;
    // a core group of an earlier version (lib/nav.js) counts as the group that has its pages now
    const group = own ? `plugin-${p.id}` : Object.hasOwn(groups, p.group) ? p.group : OLD_GROUPS[p.group] ?? p.group;
    if (!group || !(own || Object.hasOwn(groups, group))) throw new Error(`plugin ${p.id}: unknown menu group ${p.group}`);
    if (own) groups[group] = t(own.label);
    for (const page of p.pages ?? []) {
      const label = t(page.tab);
      out.push({ path: pagePath(p.id, page.path), group, label, tab: label, view: { render: page.render }, after: page.after,
        intro: page.intro ? t(page.intro) : '', section: helpSection(p, page.help), viewer: page.viewer ? group : undefined });
    }
  }
  return out;
}

/**
 * The sections for experts of the switched on plugins, in their order, for Einstellungen → Für Fachleute:
 * [{ id, label (text key), help, section (of the guide, or null), render, plugin (its id) }]. Two plugins with the
 * same section are refused: it would be one address.
 */
export function expertSections(plugins, enabled) {
  const out = [];
  for (const p of plugins.filter((x) => enabled.has(x.id))) {
    for (const x of p.expert ?? []) {
      const other = out.find((o) => o.id === x.id);
      if (other) throw new Error(`plugins ${other.plugin} and ${p.id}: section ${x.id} twice`);
      out.push({ id: x.id, label: x.label, help: x.help, section: helpSection(p, x.help), month: x.month, render: x.render, plugin: p.id });
    }
  }
  return out;
}

/** The help pages of the switched on plugins as [id, title], after the core pages of the guide. */
export function helpPages(plugins, enabled) {
  return plugins.filter((p) => enabled.has(p.id)).flatMap((p) => (p.help ?? []).map((x) => [helpPage(p.id, x.page), x.title]));
}
