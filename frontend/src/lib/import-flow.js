// The steps of an import, shared by the Daten page and plugin pages (lib/plugin-api.js): errors with all their
// messages, "master data changed" with keep or replace, the preview of an import keeping the changes made in
// Dispofold (conflicts, notes), and the summary.
import { monthLabel } from './dates.js';
import { ask, guarded, h, keyboardBack, saveBlob } from './dom.js';
import { messageText } from './codes.js';
import { correctionsFold } from './corrections.js';
import { conflictText, noteText, shortNames } from './data-files.js';
import { info } from './info.js';
import { t } from './texts.js';

/**
 * The steps of an import drawn into result. current() is the dataset in Dispofold (short names, null while unknown).
 * Returns { button, errorAlert, list, exportDataset, runImport, previewKeep, showSummary, lock }; lock(on) locks all
 * its buttons while an import runs elsewhere.
 */
export function importSteps(ctx, result, current = () => null) {
  const { api } = ctx;
  const list = (items) => h('ul', {}, items.map((x) => h('li', {}, x)));
  const errorAlert = (e) => h('div.alert.alert-error', { role: 'alert' }, h('strong', {}, e.message),
    e.body?.errors?.length ? list(e.body.errors.map(messageText)) : null,
    e.body?.warnings?.length ? [h('p', {}, h('strong', {}, t('import.warnings', { count: e.body.warnings.length }))),
      list(e.body.warnings.map(messageText))] : null,
    // a source names where to fix it: an address in the program (#/…)
    typeof e.params?.href === 'string' && e.params.href.startsWith('#/') ? h('p', {}, h('a', { href: e.params.href }, t('import.toFix'))) : null);
  const made = new Set();
  let locked = false;
  const busy = (btn, fn) => async () => {
    const back = keyboardBack(btn);
    btn.disabled = true;
    try { await fn(); } finally {
      btn.disabled = Boolean(btn.off) || locked;
      back();
    }
  };
  const button = (label, fn, primary = false, disabled = false) => {
    const b = h(`button.btn.${primary ? 'btn-primary' : 'btn-secondary'}`, { type: 'button', disabled }, label);
    b.addEventListener('click', busy(b, fn));
    made.add(b);
    return b;
  };
  const lock = (on) => {
    locked = on;
    for (const b of made) b.disabled = on || Boolean(b.off);
  };
  const exportDataset = async () => {
    const file = await guarded(() => api.exportDataset());
    if (file) saveBlob(file.blob, file.filename);
  };

  /**
   * Runs an import (load(replace) calls the API). A rejected import lists all its errors ({ code, params }), not
   * only the first. Master data changed in Dispofold since the last import are only replaced after asking; an
   * uploaded dataset or a plugin's import can keep them instead (keepRun).
   */
  const runImport = async (load, replace = false, keepRun = null, ask = true) => {
    try {
      return await load(replace, ask);
    } catch (e) {
      if (e.code === 'import.lossAsk') {
        // what was entered by hand and would be replaced: named, and nothing changed until it is confirmed
        const p = e.params ?? {};
        const n = (k) => p[k] > 0;
        const parts = [
          n('people') && t('import.lossAsk.people', { count: p.people }),
          n('areas') && t('import.lossAsk.areas', { count: p.areas }),
          n('absences') && t('import.lossAsk.absences', { count: p.absences }),
          n('wishes') && t('import.lossAsk.wishes', { count: p.wishes }),
          n('fixed') && t('import.lossAsk.fixed', { count: p.fixed }),
          n('previousDuties') && t('import.lossAsk.previousDuties', { count: p.previousDuties }),
        ].filter(Boolean);
        if (p.months?.length) parts.push(t('import.lossAsk.months', { months: p.months.map(monthLabel).join(', ') }));
        result.replaceChildren(h('div.alert', { id: 'import-loss-ask', role: 'alert' }, h('strong', {}, t('import.lossAsk.title')), ' ',
          t('import.lossAsk.text'), list(parts), h('p', {}, t('import.lossAsk.note')),
          h('div.toolbar', {}, button(t('import.datasetExport'), exportDataset),
            button(t('import.masterChanged.replace'), async () => showSummary(await runImport(load, replace, keepRun, false)), true),
            button(t('common.cancel'), async () => result.replaceChildren()))));
        return undefined;
      }
      if (e.code === 'import.masterChanged') {
        result.replaceChildren(h('div.alert', { role: 'alert' }, h('strong', {}, t('import.masterChanged.title')), ' ', t('import.masterChanged.text'),
          h('div.toolbar', {}, button(t('import.datasetExport'), exportDataset),
            keepRun && button(t('data.import.keepRun'), keepRun, true),
            button(t('import.masterChanged.replace'), async () => showSummary(await runImport(load, true, null, ask)), !keepRun),
            button(t('common.cancel'), async () => result.replaceChildren()))));
        return undefined;
      }
      result.replaceChildren(errorAlert(e));
      return undefined;
    }
  };

  /**
   * Dry run of an import keeping the changes: what is carried over, conflicts and what is lost, then import. A plugin's
   * import source (via) has its own calls and no dataset here.
   */
  const previewKeep = async (data, via = { preview: () => api.importPreview(data), run: (_replace, ask) => api.importDataset(data, false, true, ask) }) => {
    let preview;
    try {
      preview = await via.preview();
    } catch (e) {
      result.replaceChildren(errorAlert(e));
      return;
    }
    const names = shortNames(current(), data);
    result.replaceChildren(h('div.alert', { id: 'import-preview' }, h('strong', {}, t('data.preview.title')),
      h('p', {}, preview.changed ? t('data.preview.kept', { count: preview.kept }) : t('data.preview.none')),
      preview.demandAreas?.length ? h('p', {}, t('data.preview.demandAreas', { areas: preview.demandAreas.join(', ') })) : null,
      preview.conflicts.length ? [h('p', {}, t('data.preview.conflicts')), list(preview.conflicts.map((c) => conflictText(c, names)))] : null,
      preview.notes.length ? [h('p', {}, t('data.preview.notes')), list(preview.notes.map((n) => noteText(n, names)))] : null,
      h('div.toolbar', {},
        button(t('data.preview.import'), async () => showSummary(await runImport(via.run)), true),
        button(t('common.cancel'), async () => result.replaceChildren()))));
  };

  const showSummary = (s) => {
    if (!s) return;
    ctx.invalidateDataset();
    // the first imported month is chosen and the page and this result stay; a page of a month offers the switch
    const first = s.months?.[0];
    const chosen = !first || first === ctx.month || ctx.setMonth(first, { quiet: true }) !== false;

    result.replaceChildren(h('div.alert', {},
      h('strong', {}, t('import.summaryTitle', { source: s.source })), t('import.summary', { people: s.people, areas: s.areas, shifts: s.shifts, months: s.months.join(', ') || '–' }),
      s.kept ? h('p', {}, t('data.import.kept', { count: s.kept })) : null,
      // what the import made of the people's areas, all at once
      s.people ? h('p', {}, h('a', { href: '#/bereiche', id: 'import-check-areas' }, t('import.checkAreas'))) : null,
      s.warnings?.length ? [h('p', {}, h('strong', {}, t('import.warnings', { count: s.warnings.length }))), h('ul', {}, s.warnings.map((w) => h('li', {}, messageText(w))))] : null,
      first && chosen ? h('p', { id: 'import-month' }, t('import.monthChosen', { month: monthLabel(first) }), ' ', h('a.btn.btn-primary', { href: '#/plan' }, t('import.toPlan'))) : null,
      first && !chosen ? h('p', {}, button(t('import.switchMonth', { month: monthLabel(first) }), () => ctx.setMonth(first))) : null));
  };

  return { button, errorAlert, list, exportDataset, runImport, previewKeep, showSummary, lock };
}

/**
 * The core's import of a plugin's request (docs/plugins.md), as on the Daten page: the choice "Änderungen aus
 * Dispofold behalten" and the button; then the preview with conflicts, "Änderungen behalten" or replace when master
 * data were changed, the summary and the errors, in result. request() gives the request, or null while it is
 * incomplete. Without result the outcome shows below the button (a live region); without current the dataset comes
 * from ctx.dataset(). warnFirst() may give a warning to confirm before anything is imported (null: none). Returns the
 * element to place on the page.
 */
export function importFlow(ctx, id, request, { result = null, current, label = t('data.plugin.run'), confirmFirst = true, onDone = null,
  warnFirst = () => null } = {}) {
  const own = result ? null : h('div', { 'aria-live': 'polite' });
  let dataset = current ?? null;
  const steps = importSteps(ctx, result ?? own, () => dataset);
  const { api } = ctx;
  const keep = h('input', { id: `plugin-keep-${id}`, type: 'checkbox', checked: Boolean(dataset?.changedSinceImport) });
  if (current === undefined) {
    let touched = false;
    keep.addEventListener('change', () => { touched = true; });
    ctx.dataset().then((d) => {
      dataset = d;
      if (!touched) keep.checked = Boolean(d?.changedSinceImport);
    }, () => {});
  }
  const via = (req) => ({ preview: () => api.pluginImportPreview(id, req), run: (_replace, ask) => api.pluginImport(id, req, false, true, ask) });
  // done: the summary, then onDone (e.g. a page that offers the next step)
  const summary = (s) => {
    steps.showSummary(s);
    if (s && onDone) onDone(s);
  };
  const run = steps.button(label, async () => {
    const req = request();
    if (!req) return guarded(() => Promise.reject(new Error(t('data.plugin.incomplete'))));
    const warning = warnFirst();
    if (warning && !await ask(warning)) return undefined;
    // the short names of the preview from the data as they are now, also after an import from this box
    if (current === undefined) dataset = await ctx.dataset().catch(() => dataset);
    if (keep.checked) return steps.previewKeep(null, { ...via(req), run: async (replace, ask) => { const s = await via(req).run(replace, ask); if (s && onDone) onDone(s); return s; } });
    if (confirmFirst && !await ask(t('import.dataset.confirm'))) return undefined;
    return summary(await steps.runImport((replace, ask) => api.pluginImport(id, req, replace, false, ask), false, () => steps.previewKeep(null, via(req))));
  }, true);
  run.setAttribute('data-import-run', id);
  const toolbar = h('div.toolbar', {},
    h('label.check-inline', {}, keep, t('data.import.keep')), info(t('help.import.keep'), t('data.import.keep')), run);
  // a preview with its confirmation, or a question, shown before the corrections changed no longer holds
  const element = h('div', {}, correctionsFold(ctx, dataset, steps, () => (result ?? own).replaceChildren()), toolbar, own);
  // a page with two steps enables this one only after the first: element.setEnabled(on)
  element.setEnabled = (on) => {
    run.off = !on;
    run.disabled = !on;
  };
  return element;
}

/**
 * What blocks the planning by a source, shown before its tick ("Trotzdem weiter", "Trotzdem übernehmen"): each text, a
 * link where it gives an address in the program (#/…); the box is hidden without blockers.
 */
export function showBlockers(box, blockers) {
  box.hidden = !blockers.length;
  box.replaceChildren(...(blockers.length ? [h('p', {}, t('takeOver.blockers.title')), h('ul', {}, blockers.map((b) =>
    h('li', {}, typeof b.href === 'string' && b.href.startsWith('#/') ? h('a', { href: b.href }, b.text) : b.text)))] : []));
}

/**
 * The core's step Übernehmen of the guided flow (views/take-over.js): "Änderungen aus Dispofold behalten" with its
 * preview right below, and one button that imports (the button is the confirmation). via: { run(replace, keep),
 * preview(), data } of the source (data: the dataset of a file, for the short names of the preview). Master data
 * changed in Dispofold without keeping them: the question with its buttons, as importSteps asks it. blockers: what
 * blocks the planning (the short form of the flow): the button is off until "Trotzdem übernehmen" next to it is ticked.
 * onDone(summary) after the import; the button stays off then. corrections: the source is an extension, whose import
 * applies a loaded corrections file (the fold to load one). Returns the element to place on the page.
 */
export function takeOverStep(ctx, { via, current = null, blockers = [], onDone = null, corrections = false }) {
  const result = h('div', { id: 'take-over-result', 'aria-live': 'polite' });
  const steps = importSteps(ctx, result, () => current);
  const keep = h('input', { id: 'take-over-keep', type: 'checkbox', checked: Boolean(current?.changedSinceImport) });
  const preview = h('div', { id: 'take-over-preview', 'aria-live': 'polite' });
  const anyway = blockers.length ? h('input', { id: 'take-over-anyway-take', type: 'checkbox' }) : null;
  const shown = blockers.length ? h('div.take-over-blockers', { id: 'take-over-blockers' }) : null;
  if (shown) showBlockers(shown, blockers);
  // the button: off after the import, with blockers until "Trotzdem übernehmen", keeping the changes until the
  // preview of exactly this choice is shown
  let imported = false;
  let previewShown = false;
  let running = 0; // imports on their way: every button that imports and both ticks are locked meanwhile
  const sync = () => {
    run.off = imported || Boolean(anyway && !anyway.checked) || (keep.checked && !previewShown);
    steps.lock(running > 0);
    keep.disabled = running > 0;
    if (anyway) anyway.disabled = running > 0;
  };
  const call = async (fn) => {
    running++;
    sync();
    try {
      return await fn();
    } finally {
      running--;
      sync();
    }
  };
  let asked = 0;
  const showPreview = async () => {
    const mine = ++asked;
    previewShown = false;
    preview.replaceChildren();
    sync();
    if (!keep.checked) return;
    let p;
    try {
      p = await via.preview();
    } catch (e) {
      if (mine === asked) preview.replaceChildren(steps.errorAlert(e));
      return;
    }
    if (mine !== asked || !keep.checked) return;
    const names = shortNames(current, via.data ?? null);
    preview.replaceChildren(h('div.alert', {}, h('p', {}, p.changed ? t('data.preview.kept', { count: p.kept }) : t('data.preview.none')),
      p.demandAreas?.length ? h('p', {}, t('data.preview.demandAreas', { areas: p.demandAreas.join(', ') })) : null,
      p.conflicts.length ? [h('p', {}, t('data.preview.conflicts')), steps.list(p.conflicts.map((c) => conflictText(c, names)))] : null,
      p.notes.length ? [h('p', {}, t('data.preview.notes')), steps.list(p.notes.map((n) => noteText(n, names)))] : null));
    previewShown = true;
    sync();
  };
  keep.addEventListener('change', showPreview);
  anyway?.addEventListener('change', sync);
  // every way that imports (also from the question about changed master data) ends here
  const done = (s) => {
    if (!s) return s;
    imported = true;
    sync();
    if (onDone) onDone(s);
    return s;
  };
  const load = (replace, ask) => call(async () => done(await via.run(replace, false, ask)));
  const keepRun = (_replace, ask) => call(async () => done(await via.run(false, true, ask)));
  const run = steps.button(t('takeOver.run'), async () => {
    const s = keep.checked ? await steps.runImport(keepRun)
      : await steps.runImport(load, false, () => steps.previewKeep(via.data ?? null, { preview: via.preview, run: keepRun }));
    steps.showSummary(s);
  }, true);
  run.id = 'take-over-run';
  showPreview();
  // the corrections changed before the import: a question or preview shown before goes, and the preview is asked
  // again a moment later if the page still stands (a source may lead elsewhere on the same event, its read no longer
  // holding)
  const changed = () => {
    if (imported) return;
    result.replaceChildren();
    preview.replaceChildren();
    previewShown = false;
    sync();
    const at = location.hash;
    setTimeout(() => { if (location.hash === at && !imported) showPreview(); }, 0);
  };
  return h('div', {}, corrections && correctionsFold(ctx, current, steps, changed), shown,
    h('div.toolbar', {}, h('label.check-inline', {}, keep, t('data.import.keep')), info(t('help.import.keep'), t('data.import.keep')), run,
      anyway && h('label.check-inline', {}, anyway, t('takeOver.anywayTake'))),
    preview, result);
}
