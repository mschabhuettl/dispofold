// The first screen without data (Dienstplan, planners): load the demo data to try the program out, import a dataset,
// or open the pages of a switched on plugin (an import from another program), or switch on a plugin with an import
// source and open it; without any, where plugins are switched on.
import { ask, guarded, h, toast } from '../lib/dom.js';
import { guideHref } from '../lib/guide.js';
import { importSteps } from '../lib/import-flow.js';
import { pagePath } from '../lib/plugins.js';
import { t } from '../lib/texts.js';

/** The empty state with its actions; after the demo data are loaded the view shows their month. */
export function emptyStart(ctx) {
  const result = h('div', { 'aria-live': 'polite' });
  const { button, runImport } = importSteps(ctx, result);
  // a switched on plugin: its import source (Daten → Übernehmen), else its first page
  const withPages = ctx.plugins.filter((p) => p.importSource || p.pages?.length);
  const pluginLink = (p) => (p.importSource ? { href: `#/uebernehmen/${p.id}`, label: t(p.importSource.label) }
    : { href: `#/${pagePath(p.id, p.pages[0].path)}`, label: t(typeof p.group === 'object' && p.group ? p.group.label : p.pages[0].tab) });
  return h('section.empty-start', { id: 'empty-start', 'aria-labelledby': 'h-empty-start' },
    h('h2', { id: 'h-empty-start' }, t('start.empty.title')),
    h('p', {}, t('start.empty.text')),
    h('div.toolbar', {},
      button(t('start.empty.demo'), async () => {
        const s = await runImport((replace) => ctx.api.importDemo(replace));
        if (!s) return;
        ctx.invalidateDataset();
        toast(t('start.empty.loaded'));
        ctx.setMonth(!s.months?.length || s.months.includes(ctx.month) ? ctx.month : s.months[0]);
      }, true),
      h('a.btn.btn-secondary', { href: '#/uebernehmen/datei' }, t('start.empty.import')),
      withPages.map((p) => h('a.btn.btn-secondary', { href: pluginLink(p).href, 'data-plugin': p.id }, pluginLink(p).label)),
      ctx.importSourcesOff.map((p) => h('button.btn.btn-secondary', { type: 'button', 'data-plugin-on': p.id, onclick: async () => {
        // the question of Erweiterungen: a plugin sees all planning data
        if (!await ask(t('extensions.confirmOn', { name: t(p.importSource.label) }))) return;
        if (!await guarded(() => ctx.api.setExtension(p.id, true))) return;
        // the program anew, with the plugin's pages, at its source (no hash change: the route is not there before)
        history.replaceState(null, '', `#/uebernehmen/${p.id}`);
        location.reload();
      } }, t('start.empty.pluginOn', { name: t(p.importSource.label) })))),
    h('p', {}, h('a', { href: guideHref(true, 'erste-schritte') }, t('start.empty.firstSteps'))),
    !withPages.length && !ctx.importSourcesOff.length && h('p.muted', {}, t('start.empty.plugins'), ' ', h('a', { href: '#/erweiterungen' }, t('start.empty.pluginsLink'))),
    result);
}
