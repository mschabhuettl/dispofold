// The parts of Für Fachleute from the switched on extensions (views/experts.js), once at the start: two extensions
// with the same part would make expertSections throw; then only these two lose their parts, the others and the
// core's parts stay, the page names them, and the program starts as usual.
import { expertSections } from './plugins.js';
import { t } from './texts.js';

/**
 * { sections: expertSections of the extensions without a clash, problem: null or the German message naming the
 * clashing extensions (names: id → name, from /api/extensions) and their part }.
 */
export function extensionParts(plugins, enabled, names = {}) {
  const on = plugins.filter((p) => enabled.has(p.id));
  const owner = new Map();
  const clashes = [];
  for (const p of on) {
    for (const { id } of p.expert ?? []) {
      if (!owner.has(id)) owner.set(id, p.id);
      else if (owner.get(id) !== p.id) clashes.push({ a: owner.get(id), b: p.id, part: id });
    }
  }
  const out = new Set(clashes.flatMap((c) => [c.a, c.b]));
  const problem = clashes.map((c) => t('experts.conflict', { a: names[c.a] ?? c.a, b: names[c.b] ?? c.b, part: c.part })).join(' ');
  return { sections: expertSections(on.filter((p) => !out.has(p.id)), enabled), problem: problem || null };
}
