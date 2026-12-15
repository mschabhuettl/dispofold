// Einstellungen → Für Fachleute, Dateien (#/fachleute/dateien): dataset export (a dataset back is taken over under
// Daten übernehmen), plan export and import, corrections file, pseudonymised export, the demo data, and what plugins
// offer for experts (backup slots). For planners also the part Planung (#/fachleute/planung, views/expert-planning.js):
// the planning values of this browser.
import { monthLabel } from '../lib/dates.js';
import { isDemo } from '../lib/demo.js';
import { guarded, h, saveBlob, toast } from '../lib/dom.js';
import { loadCorrections } from '../lib/corrections.js';
import { CORRECTIONS_FILE, anonymizedFiles, correctionsBlob, noteText, shortNames } from '../lib/data-files.js';
import { importSteps } from '../lib/import-flow.js';
import { info } from '../lib/info.js';
import { t } from '../lib/texts.js';
import { EXPORT_FORMATS, exportPlanFile } from './plan-output.js';
import { readJson } from './take-over.js';
import { planningSection } from './expert-planning.js';

export async function render(root, ctx, params = []) {
  const { api, month, canEdit } = ctx;
  // the parts Dateien and Planung (planners only); Dateien also under #/fachleute and an unknown part
  const part = params[0] === 'planung' && canEdit ? 'planung' : 'dateien';
  if (params[0] !== part) history.replaceState(null, '', `#/fachleute/${part}`);
  const parts = canEdit && h('nav.page-views', { 'aria-label': t('experts.parts') },
    h('a', { href: '#/fachleute/dateien', 'aria-current': part === 'dateien' ? 'page' : null }, t('experts.part.files')),
    h('a', { href: '#/fachleute/planung', 'aria-current': part === 'planung' ? 'page' : null }, t('experts.part.planning')));
  if (part === 'planung') {
    root.append(h('h1', {}, t('nav.experts')), parts, planningSection());
    return;
  }
  const result = h('div', { 'aria-live': 'polite' });
  const state = await api.planState(month).catch(() => null);
  const solving = Boolean(state?.solving);
  const current = canEdit ? await ctx.dataset().catch(() => null) : null;

  const { button, errorAlert, list, exportDataset, runImport, showSummary } = importSteps(ctx, result, () => current);

  const planFile = h('input', { id: 'plan-file', type: 'file', accept: '.json,application/json' });
  let corrections = null; // loading a corrections file (planners)
  root.append(h('h1', {}, t('nav.experts')), parts, result);

  // exports are for planners only (viewers get 403) and blocked while a solve runs
  if (canEdit) {
    const correctionsResult = h('div', { 'aria-live': 'polite' });
    corrections = loadCorrections(ctx, current, { button, errorAlert, list });
    const anonymizeResult = h('div', { 'aria-live': 'polite' });
    root.append(h('section.section', { 'aria-labelledby': 'h-export' }, h('h2', { id: 'h-export' }, t('data.export.heading')),
      h('p.muted', {}, t('data.export.intro')),
      h('p.alert', { id: 'backup-not-full' }, t('data.export.notFull'), ' ', ctx.me?.desktop ? t('data.export.full.desktop') : t('data.export.full.server')),
      h('div.toolbar', {}, button(t('import.datasetExport'), exportDataset), info(t('help.import.datasetExport'), t('import.datasetExport'))),
      h('p.muted', {}, t('import.datasetExport.help')),
      h('h3', {}, t('import.export.heading', { month: monthLabel(month) }), info(t('help.import.planExport'), t('import.export.heading', { month: monthLabel(month) }))),
      solving && h('p.muted', {}, t('import.export.solving')),
      h('div.toolbar', {}, EXPORT_FORMATS.map((f) => (solving
        ? h('button.btn.btn-secondary', { type: 'button', disabled: true }, f.toUpperCase())
        : button(f.toUpperCase(), () => exportPlanFile(api, month, f)))))));

    // a dataset file back (a backup) is taken over under Daten übernehmen; the demo data only over no data or the demo
    // data: over real data they would drop the plans and inputs of the open months (the server refuses it too)
    const demoAllowed = !current?.people?.length || isDemo(current);
    root.append(h('section.section', { 'aria-labelledby': 'h-import' }, h('h2', { id: 'h-import' }, t('data.import.heading'), info(t('help.import.dataset'), t('data.import.heading'))),
      h('p.muted', {}, t('backup.import.intro')),
      h('div.toolbar', {}, h('a.btn.btn-secondary', { href: '#/uebernehmen/datei' }, t('backup.import.link')),
        demoAllowed && [button(t('import.demo'), async () => {
          if (!confirm(t('import.demo.confirm'))) return;
          showSummary(await runImport((replace) => api.importDemo(replace)));
        }), info(t('help.import.demo'), t('import.demo'))])));

    root.append(h('section.section', { 'aria-labelledby': 'h-corrections' }, h('h2', { id: 'h-corrections' }, t('data.corrections.heading'), info(t('help.import.corrections'), t('data.corrections.heading'))),
      h('p.muted', {}, t('data.corrections.intro')),
      h('div.toolbar', {}, button(t('data.corrections.export'), async () => {
        let r;
        try {
          r = await api.correctionsFile();
        } catch (e) {
          correctionsResult.replaceChildren(errorAlert(e));
          return;
        }
        // without entries, but with changes since the import (an exclusion taken back, a value set back), the file may
        // have to replace one saved in between; not when it holds only the changes since the import
        const empty = !r.count && (r.withdrawn || (r.complete && current?.changedSinceImport));
        if (r.count || empty) saveBlob(correctionsBlob(r.file), CORRECTIONS_FILE);
        const names = shortNames(current);
        correctionsResult.replaceChildren(h('div.alert', {},
          h('p', {}, r.count ? t('data.corrections.done', { count: r.count }) : empty ? t('data.corrections.empty') : t('data.corrections.none')),
          r.count && r.complete ? h('p', {}, t('data.corrections.split', { earlier: r.earlier, changed: r.count - r.earlier })) : null,
          r.withdrawn ? h('p', {}, t('data.corrections.withdrawn', { count: r.withdrawn })) : null,
          r.complete ? null : h('p', {}, t('data.corrections.sinceImport')),
          r.notes.length ? [h('p', {}, t('data.corrections.notes')), list(r.notes.map((n) => noteText(n, names)))] : null));
      })),
      correctionsResult,
      corrections));

    root.append(h('section.section', { 'aria-labelledby': 'h-anonymize' }, h('h2', { id: 'h-anonymize' }, t('data.anonymize.heading'), info(t('help.import.anonymize'), t('data.anonymize.heading'))),
      h('p.muted', {}, t('data.anonymize.intro', { month: monthLabel(month) })),
      h('div.toolbar', {}, solving ? h('button.btn.btn-secondary', { type: 'button', disabled: true }, t('data.anonymize.run'))
        : button(t('data.anonymize.run'), async () => {
          let r;
          try {
            r = await api.anonymized(month);
          } catch (e) {
            anonymizeResult.replaceChildren(errorAlert(e));
            return;
          }
          const files = anonymizedFiles(r, month);
          const save = (f) => async () => saveBlob(f.blob, f.name);
          anonymizeResult.replaceChildren(h('div.alert', {},
            h('p', {}, t('data.anonymize.ready', { count: r.people })),
            h('div.toolbar', {}, button(t('data.anonymize.dataset'), save(files.dataset), true),
              button(t('data.anonymize.plan'), save(files.plan), true)),
            h('p', {}, h('strong', {}, t('data.anonymize.keyWarning'))),
            h('div.toolbar', {}, button(t('data.anonymize.key'), save(files.key)))));
        })),
      anonymizeResult));
  }

  if (canEdit) {
    root.append(
      h('section.section', { 'aria-labelledby': 'h-plan-import' }, h('h2', { id: 'h-plan-import' }, t('import.plan.import'), info(t('help.import.planImport'), t('import.plan.import'))),
        h('p.muted', {}, t('import.plan.help')),
        h('div.toolbar', {}, h('div.field', {}, h('label', { for: 'plan-file' }, t('import.plan.label')), planFile),
          button(t('import.plan.import'), async () => {
            const plan = await guarded(() => readJson(planFile));
            if (!plan) return;
            if (plan.month !== month) {
              toast(t('import.plan.mismatch', { found: plan.month ?? t('import.plan.unknownMonth'), month }), true);
              return;
            }
            if (confirm(t('import.plan.confirm', { month: monthLabel(month) }))) await guarded(() => api.importPlan(month, plan), t('import.plan.done'));
          }))));
    // what plugins offer here: for experts, collapsed
    const slots = ctx.plugins.filter((p) => p.backup);
    if (slots.length) {
      root.append(h('section.section', { 'aria-labelledby': 'h-experts' },
        h('details.advanced', { id: 'backup-experts' }, h('summary', { id: 'h-experts' }, t('backup.experts')),
          slots.map((p) => {
            const box = h('div', { 'data-backup': p.id });
            p.backup.render(box, ctx);
            return h('div', {}, h('h3', {}, t(p.backup.label)), box);
          }))));
    }
  }
  // from a link to the corrections file (e.g. the note before an import): there, once; the address goes back to the
  // page, so that drawing it again leaves the focus where it is. Not when another page was opened while this one loaded.
  if (params[1] === 'korrekturen' && corrections && location.hash === '#/fachleute/dateien/korrekturen') {
    history.replaceState(null, '', '#/fachleute/dateien');
    const target = corrections.fileInput;
    setTimeout(() => { target.scrollIntoView({ block: 'center' }); target.focus(); }, 0);
  }
}
