// Einstellungen → Für Fachleute (#/fachleute/<part>/...): the parts of the switched on extensions, in the order of the
// extensions, then the core's Planung, Dateien and Sicherung (lib/expert-sections.js). Links to the parts on top, below only the
// chosen one, drawn with the rest of the address; an unknown part leads to the first.
import { h } from '../lib/dom.js';
import { CORE_EXPERT } from '../lib/expert-sections.js';
import { SECTIONS } from '../lib/guide.js';
import { t } from '../lib/texts.js';
import { render as files } from './backup.js';
import { planningSection } from './expert-planning.js';
import { render as fullBackup } from './full-backup.js';

// month: whether the month picker counts for the part (Dateien exports a month, Planung and Sicherung hold for all)
const CORE = {
  planung: { label: () => t('experts.part.planning'), intro: () => t('help.page.fachleute.planung'), month: false,
    render: (root) => { root.append(planningSection()); } },
  dateien: { label: () => t('experts.part.files'), intro: () => t('help.page.fachleute'), month: true, render: files },
  sicherung: { label: () => t('experts.part.backup'), intro: () => t('help.page.fachleute.sicherung'), month: false, render: fullBackup },
};

/**
 * The parts in their order: { id, label, section (of the guide), intro, month, render(root, ctx, params) }. First the
 * extensions' parts, ctx.expertSections as main.js gets them once at the start (lib/plugins.js, expertSections:
 * { id, label (a text key), section, month, render }), with the month picker unless the part says month: false.
 */
export function expertParts(ctx) {
  return [...(ctx.expertSections ?? []).map((s) => ({ id: s.id, label: t(s.label), section: s.section,
    intro: t('help.page.fachleute.extension'), month: s.month !== false, render: s.render })),
  ...CORE_EXPERT.map((id) => ({ id, label: CORE[id].label(), section: SECTIONS[`fachleute/${id}`], intro: CORE[id].intro(),
    month: CORE[id].month, render: CORE[id].render }))];
}

/** The part an address shows: the one named, else the first. */
export const expertPart = (ctx, params = []) => {
  const parts = expertParts(ctx);
  return parts.find((p) => p.id === params[0]) ?? parts[0];
};

export async function render(root, ctx, params = []) {
  const parts = expertParts(ctx);
  const part = expertPart(ctx, params);
  if (params[0] !== part.id) history.replaceState(null, '', `#/fachleute/${part.id}`);
  const body = h('div', {});
  root.append(h('h1', {}, t('nav.experts')),
    // two extensions with the same part: theirs are left out (lib/expert-parts.js), said here
    ctx.expertProblem ? h('p.alert.alert-error', { role: 'alert' }, ctx.expertProblem) : '',
    h('nav.page-views', { 'aria-label': t('experts.parts') }, parts.map((p) =>
      h('a', { href: `#/fachleute/${p.id}`, 'aria-current': p.id === part.id ? 'page' : null }, p.label))),
    body);
  return part.render(body, ctx, params[0] === part.id ? params.slice(1) : []);
}
