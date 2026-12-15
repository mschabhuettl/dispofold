// The plugin's source in the core's guided flow Daten übernehmen (importSource.steps, docs/plugins.md): Ordner and
// Zuordnung are the setup, then Monat einlesen (POST lauf with the stored options; nothing changes in Dispofold) and
// Ergebnis (counts, what to look at, warnings, report and comparison as folds). The core draws the step bar, Weiter,
// "Trotzdem weiter" for the blockers of a run (blockers) and its step Übernehmen with the run (request). Each step is
// drawn anew from the server: settings and the last run live there; a folder or an option changed after Einlesen
// asks to read again first.
import { addMonths, disclosure, folderPicker, guarded, h, info, monthLabel, t } from '../../../frontend/src/lib/plugin-api.js';
import * as compare from './compare.js';
import { blockerItems, isObject, proposalCount, sectionList, takeEvery, unmatched, unmatchedText } from './model.js';
import * as report from './report.js';
import { ID, TAKE_OVER, monthFields, optionFields, optionsText, orNoRun, pageHref, problem, stepHref } from './shared.js';

const COUNTS = ['people', 'areas', 'shifts'];
/** The other counts of a run: at the top of its report. */
const MORE_COUNTS = ['duties', 'demandRules', 'reportRows', 'corrections'];

/** The first month to offer: the months of the last run; without one the month after the last closed one. */
export function startMonths(last, months, current) {
  if (last?.request?.month) return { month: last.request.month, to: last.request.to ?? '' };
  const closed = (months ?? []).filter((m) => m.status === 'CLOSED').map((m) => m.month).sort();
  return { month: closed.length ? addMonths(closed.at(-1), 1) : current, to: '' };
}

/** Whether a run was made with these options; else Übernehmen waits for a new Einlesen. */
export function runMatches(run, settings) {
  const same = (a, b) => JSON.stringify(a ?? null) === JSON.stringify(b ?? null);
  const options = run?.request?.options ?? {};
  return Boolean(run) && Object.keys(settings.options ?? {}).every((k) => same(options[k], settings.options[k]));
}

/** The run that was the last one when the folder was saved on this page or the corrections changed: dropped. */
let dropped = null;
/** The last run that fitted, as the flow saw it last. */
let fitted = null;

/** Whether the last run fits the stored settings: same options, not dropped since (folder or corrections changed). */
export const runFits = (run, settings, before = dropped) => runMatches(run, settings) && run.id !== before;

// a corrections file loaded or removed (the core's fold in Übernehmen, or Sichern): the import would refuse the run
// read before (its corrections differ), so it is dropped as after a changed folder; on Daten übernehmen the flow goes
// back to Monat einlesen, where it says to read again
if (typeof document !== 'undefined') {
  document.addEventListener('corrections-changed', () => {
    if (fitted == null) return;
    dropped = fitted;
    fitted = null;
    if (location.hash === TAKE_OVER || location.hash.startsWith(`${TAKE_OVER}/`)) location.hash = stepHref('monat');
  });
}

/**
 * What blocks the planning after a run, for the core's tick "Trotzdem weiter" (blockerItems): one with an option leads
 * to Monat einlesen, where its option is opened, codes without a rule to Zuordnung.
 */
export function blockersOf(reportData, run) {
  return blockerItems(reportData, run).map((i) => ({ text: i.option ? `${i.text} (${t('plugin.sp5.blocker.option', { option: t(`plugin.sp5.option.${i.option}`) })})` : i.text,
    href: stepHref(i.option ? 'monat' : 'zuordnung') }));
}

const api = (ctx) => ctx.api.plugin(ID);
const settingsOf = (ctx) => api(ctx).get('einstellungen');
const lastRun = (ctx) => orNoRun(() => api(ctx).get('lauf'));

/** The codes of the folder against the mapping (POST zuordnung/codes), once per folder and mapping until saved. */
let codesCache = { key: null, promise: null };
function codesOf(ctx, settings) {
  const key = JSON.stringify([settings.root, settings.path, settings.mapping ?? {}]);
  if (codesCache.key !== key) codesCache = { key, promise: api(ctx).post('zuordnung/codes', settings.mapping ?? {}) };
  codesCache.promise.catch(() => { if (codesCache.key === key) codesCache = { key: null, promise: null }; });
  return codesCache.promise;
}

/** Whether a folder is saved and readable. */
async function readable(ctx, settings) {
  if (!settings.root) return false;
  try { await codesOf(ctx, settings); return true; } catch { return false; }
}

/** Saved on top of the settings as they are now (the mapping may have been saved meanwhile on Zuordnung). */
async function save(ctx, change, done) {
  const fresh = await guarded(() => settingsOf(ctx));
  if (!fresh) return null;
  return guarded(() => api(ctx).put('einstellungen', { ...fresh, ...change }), done);
}

/**
 * Focuses el in a fold just opened: its content takes the focus only once the fold's opening (a transition) let it,
 * so tried again for a moment; and again when the core focuses the step's heading after it placed the page, which
 * may come after this step's requests answered.
 */
function focusPlaced(el) {
  const take = (tries = 40) => {
    el.scrollIntoView?.({ block: 'center' });
    el.focus();
    if (document.activeElement !== el && tries > 0) setTimeout(() => take(tries - 1), 50);
  };
  const onHeading = (e) => {
    if (/^H[12]$/.test(e.target?.tagName ?? '') && e.target.getAttribute('tabindex') === '-1') take();
  };
  take();
  document.addEventListener('focusin', onHeading);
  setTimeout(() => document.removeEventListener('focusin', onHeading), 5000);
}

/**
 * A draw into root (a step's box): whether it is still the latest. The short form draws a box again at each next(); a
 * draw whose requests answer after a later one started adds nothing.
 */
function drawn(root) {
  const n = String(Number(root.dataset.sp5Draw ?? 0) + 1);
  root.dataset.sp5Draw = n;
  return () => root.dataset.sp5Draw === n;
}

// --- Ordner ---
function renderFolder(root, ctx, next) {
  const status = h('div', { id: 'sp5-folder-status', 'aria-live': 'polite' });
  root.append(h('div.with-info', {}, h('strong', {}, t('plugin.sp5.folder')), info(t('plugin.sp5.folder.help'), t('plugin.sp5.folder'))));
  settingsOf(ctx).then((settings) => {
    let saved = { root: settings.root ?? '', path: settings.path ?? '' };
    const picker = folderPicker(ctx, { id: 'sp5-folder', start: saved });
    const show = async (s) => {
      if (!s.root) return status.replaceChildren(h('p.muted', {}, t('plugin.sp5.source.noFolder')));
      const folder = [s.root, s.path].filter(Boolean).join('/');
      try {
        const c = await codesOf(ctx, s);
        return status.replaceChildren(h('p.alert', { id: 'sp5-folder-found' }, '✓ ', t('plugin.sp5.source.found', { folder, count: c.people ?? 0 })));
      } catch (e) {
        return status.replaceChildren(problem(e));
      }
    };
    // the folder chosen is the folder saved: the picker has no event of its own, its line of the folder chosen
    // changes with each choice; only after a choice here (not the first folder it shows by itself)
    let chose = false;
    let timer = null;
    picker.element.addEventListener('click', () => { chose = true; }, true);
    picker.element.addEventListener('change', () => { chose = true; }, true);
    new MutationObserver(() => {
      clearTimeout(timer);
      timer = setTimeout(async () => {
        const v = picker.value() ?? { root: '', path: '' };
        if (!chose || (v.root === saved.root && v.path === saved.path)) return;
        const before = await lastRun(ctx).catch(() => null);
        const result = await save(ctx, { root: v.root, path: v.path }, t('plugin.sp5.folder.saved'));
        if (!result) return;
        saved = { root: result.root ?? '', path: result.path ?? '' };
        if (before) dropped = before.id;
        await show(result);
        next();
      }, 300);
    }).observe(picker.element, { subtree: true, childList: true, characterData: true });
    root.append(picker.element, status);
    show(settings);
  }, (e) => root.append(problem(e)));
}

// --- Zuordnung ---
function renderMapping(root, ctx, next) {
  const status = h('div', { id: 'sp5-mapping-status', 'aria-live': 'polite' });
  const done = h('div', { id: 'sp5-mapping-done', 'aria-live': 'polite' });
  const file = h('input', { id: 'sp5-mapping-file', type: 'file', accept: '.json,application/json', hidden: true });
  const load = h('button.btn.btn-secondary', { id: 'sp5-mapping-load', type: 'button', onclick: () => file.click() }, t('plugin.sp5.map.file'));
  const accept = h('button.btn.btn-secondary', { id: 'sp5-mapping-accept', type: 'button' }, t('plugin.sp5.mapping.accept'));
  root.append(h('div.toolbar', {}, load, file, accept), done, status,
    h('p.muted', {}, t('plugin.sp5.mapping.details'), ' ', h('a', { href: pageHref('zuordnung') }, t('plugin.sp5.mapping.editor'))));

  const show = async () => {
    const settings = await settingsOf(ctx).catch((e) => { status.replaceChildren(problem(e)); return null; });
    if (!settings) return;
    if (!settings.mapping) return status.replaceChildren(h('p.muted', {}, t('plugin.sp5.source.noMapping')));
    const c = await codesOf(ctx, settings).catch(() => null);
    const u = c ? unmatched(c) : { shifts: [], groups: [] };
    const open = u.shifts.length + u.groups.length;
    return status.replaceChildren(h('p.alert', { id: 'sp5-mapping-saved' }, '✓ ', t('plugin.sp5.source.mapping')),
      open ? h('p', { id: 'sp5-mapping-open' }, t('plugin.sp5.mapping.open', { what: unmatchedText(u) }), ' ',
        h('a', { href: pageHref('zuordnung') }, t('plugin.sp5.mapping.openList'))) : null);
  };
  const stored = async (mapping, text) => {
    // the server refuses a run made with another mapping: dropped as after a changed folder
    const before = await lastRun(ctx).catch(() => null);
    if (!await save(ctx, { mapping }, text)) return;
    if (before) dropped = before.id;
    await show();
    next();
  };

  file.addEventListener('change', async () => {
    const chosen = file.files[0];
    if (!chosen) return;
    let value;
    try { value = JSON.parse(await chosen.text()); } catch { value = undefined; }
    file.value = '';
    if (value === null || typeof value !== 'object' || Array.isArray(value)) {
      done.replaceChildren(h('p.alert.alert-error', { role: 'alert' }, t('plugin.sp5.mapping.invalidJson')));
      return;
    }
    const settings = await guarded(() => settingsOf(ctx));
    if (!settings || (settings.mapping && !confirm(t('plugin.sp5.map.replaceConfirm')))) return;
    // the check of saving first (the server checks again when saving): a refused file keeps the list of its problems
    const found = await guarded(() => api(ctx).post('zuordnung/pruefen', value));
    if (!found) return;
    const errors = found.errors ?? [];
    if (errors.length) {
      done.replaceChildren(h('div.alert.alert-error', { role: 'alert' }, h('strong', {}, t('plugin.sp5.map.loadRefused', { count: errors.length })),
        h('ul', {}, errors.map((e) => h('li', {}, e)))));
      return;
    }
    done.replaceChildren();
    await stored(value, t('plugin.sp5.map.saved'));
  });

  // all proposals for what the mapping does not meet yet, taken and saved with one click (choices are left out)
  accept.addEventListener('click', async () => {
    accept.disabled = true;
    try {
      const settings = await guarded(() => settingsOf(ctx));
      if (!settings) return;
      const mapping = structuredClone(settings.mapping ?? {});
      const found = await guarded(() => api(ctx).post('zuordnung/vorschlaege', mapping));
      if (!found) return;
      if (!proposalCount(found)) {
        done.replaceChildren(h('p.alert', { id: 'sp5-mapping-accepted' }, t('plugin.sp5.propose.none')));
        return;
      }
      const taken = takeEvery(mapping, found);
      const left = proposalCount(taken.left);
      // the areas the proposals brought, for a short look
      const brought = sectionList(mapping, 'areas').filter((x) => isObject(x) && taken.areas.includes(x.id));
      done.replaceChildren(h('p.alert', { id: 'sp5-mapping-accepted' }, t('plugin.sp5.assistant.done', { count: taken.count }),
        left ? ` ${t('plugin.sp5.mapping.left', { count: left })}` : ''),
      ...(brought.length ? [h('p', {}, t('plugin.sp5.mapping.areas')),
        h('ul', { id: 'sp5-mapping-areas' }, brought.map((x) => h('li', {}, `${x.id} ${x.name ?? ''}`.trim())))] : []));
      await stored(mapping, t('plugin.sp5.assistant.saved', { count: taken.count }));
    } finally {
      accept.disabled = false;
    }
  });
  show();
}

// --- Monat einlesen ---
function renderMonth(root, ctx, next) {
  const result = h('div', { id: 'sp5-run-state', 'aria-live': 'polite' });
  const latest = drawn(root);
  Promise.all([settingsOf(ctx), lastRun(ctx), ctx.api.months().catch(() => [])]).then(async ([settings, last, months]) => {
    if (!latest()) return;
    let current = settings;
    const fields = monthFields(ctx, 'sp5-run', startMonths(last, months, ctx.month));
    const options = optionFields('sp5', settings.options ?? {});
    const saved = h('span.muted', { id: 'sp5-options-saved', 'aria-live': 'polite' });
    const optionsBox = h('div.settings', { id: 'sp5-options' }, ...options.elements);
    const fold = disclosure({ title: t('plugin.sp5.options'), info: saved, id: 'sp5-options-box' },
      h('p.muted', {}, t('plugin.sp5.options.stored')), optionsBox);
    const state = () => {
      if (!last) return result.replaceChildren();
      if (!runFits(last, current)) return result.replaceChildren(h('p.alert.alert-warn', { id: 'sp5-run-stale', role: 'note' }, t('plugin.sp5.run.stale')));
      return result.replaceChildren(h('p', { id: 'sp5-run-last' }, t('plugin.sp5.run.done', { time: timeOf(last) }), ' ',
        t('plugin.sp5.run.months', { months: last.months.map(monthLabel).join(', ') })));
    };
    let saving = null;
    optionsBox.addEventListener('change', () => {
      clearTimeout(saving);
      saving = setTimeout(async () => {
        const r = await save(ctx, { options: options.value() });
        if (!r) return;
        current = r;
        saved.textContent = t('plugin.sp5.options.saved');
        state();
        next();
      }, 150);
    });
    const read = h('button.btn.btn-primary', { id: 'sp5-run', type: 'button' }, t('plugin.sp5.run.start'));
    read.addEventListener('click', async () => {
      const body = fields.value();
      if (!body) return result.replaceChildren(h('p.alert.alert-error', { role: 'alert' }, t('plugin.sp5.run.noMonth')));
      read.disabled = true;
      result.replaceChildren(h('p.muted', {}, t('plugin.sp5.run.reading')));
      try {
        // the stored options: the run names them
        last = await api(ctx).post('lauf', body);
      } catch (e) {
        result.replaceChildren(problem(e));
        return undefined;
      } finally {
        read.disabled = false;
      }
      state();
      next({ go: true });
      return undefined;
    });
    root.append(fields.element, h('p.muted', { id: 'sp5-run-with' }, t('plugin.sp5.run.with')), fold,
      h('div.toolbar', {}, read, h('span.muted', { id: 'sp5-run-note' }, t('plugin.sp5.run.note'))), result);
    state();
    // a blocker of the run that an option changes: the options opened at it
    if (last && runFits(last, current)) {
      const data = await orNoRun(() => api(ctx).get('lauf/bericht')).catch(() => null);
      const key = data && blockerItems(data, last).find((i) => i.option)?.option;
      // in the step's box: the page may not be placed yet
      const field = key && root.querySelector(`#sp5-${key}`);
      if (field) {
        fold.open = true;
        const inner = field.closest('details');
        if (inner && inner !== fold) inner.open = true;
        focusPlaced(field);
      }
    }
  }, (e) => root.append(problem(e)));
}

const timeOf = (run) => new Date(run.ranAt).toLocaleString('de-AT', { dateStyle: 'medium', timeStyle: 'short' });

/** A fold of the result that fills itself when first opened. */
function lazy(id, title, fill, count = null) {
  const box = h('div', {});
  const d = disclosure({ title, count, id }, box);
  d.addEventListener('toggle', () => { if (d.open && !box.childElementCount) fill(box); });
  return d;
}

// --- Ergebnis ---
function renderResult(root, ctx) {
  const latest = drawn(root);
  Promise.all([settingsOf(ctx), lastRun(ctx), ctx.api.months().catch(() => [])]).then(async ([settings, r, knownMonths]) => {
    if (!latest()) return undefined;
    if (!r) return root.append(h('p.muted', {}, t('plugin.sp5.take.first')));
    const reportData = await orNoRun(() => api(ctx).get('lauf/bericht')).catch(() => null);
    const warned = reportData?.warnings?.length ?? r.counts?.warnings ?? 0;
    const c = settings.mapping ? await codesOf(ctx, settings).catch(() => null) : null;
    const u = c ? unmatched(c) : { shifts: [], groups: [] };
    const open = u.shifts.length + u.groups.length;
    // a closed month of the run: the import would be refused if it changed it; the way on before trying
    const shut = r.months.filter((m) => (knownMonths ?? []).some((x) => x.month === m && x.status === 'CLOSED'));
    if (!latest()) return undefined;
    root.append(h('div', { id: 'sp5-run-summary' },
      reportData ? report.verdict(reportData, r) : '',
      h('p', {}, h('strong', {}, t('plugin.sp5.run.done', { time: timeOf(r) })), ' ', t('plugin.sp5.run.months', { months: r.months.map(monthLabel).join(', ') })),
      h('div.kpis', {}, COUNTS.map((k) => h('div.kpi', { 'data-count': k }, h('div.label', {}, t(`plugin.sp5.count.${k}`)),
        h('div.value', {}, String(r.counts?.[k] ?? '–'))))),
      r.corrections && r.counts?.corrections ? h('p', { id: 'sp5-run-corrections' }, t('plugin.sp5.run.corrections.applied', { count: r.counts.corrections })) : '',
      shut.length ? h('div.alert', { id: 'sp5-import-closed', role: 'note' }, h('p', {}, t('plugin.sp5.import.closed', { months: shut.map(monthLabel).join(', ') })),
        h('p', {}, h('a', { href: '#/monate' }, t('plugin.sp5.import.toMonths')))) : '',
      reportData ? lazy('sp5-details-warnings', t('plugin.sp5.details.warnings'), (box) => report.renderWarnings(box, reportData), warned) : '',
      lazy('sp5-details-report', t('plugin.sp5.details.report'), (box) => {
        box.append(h('p.muted', { id: 'sp5-run-counts' }, MORE_COUNTS.map((k) => `${t(`plugin.sp5.count.${k}`)}: ${r.counts?.[k] ?? '–'}`).join('; ')));
        return report.render(box, ctx);
      }),
      lazy('sp5-details-compare', t('plugin.sp5.details.compare'), (box) => compare.render(box, ctx)),
      disclosure({ title: t('plugin.sp5.run.optionsTitle'), id: 'sp5-run-options-box' },
        h('p.muted', { id: 'sp5-run-options' }, t('plugin.sp5.run.options', { options: optionsText(r.request.options ?? {}) }))),
      // shifts or groups of the folder without a rule: named, with the way to the mapping
      open ? disclosure({ title: t('plugin.sp5.run.toMapping', { what: unmatchedText(u) }), id: 'sp5-details-mapping' },
        h('ul', { id: 'sp5-unmatched' }, u.shifts.map((code) => h('li', {}, t('plugin.sp5.details.shift', { code }))),
          u.groups.map((name) => h('li', {}, t('plugin.sp5.details.group', { name })))),
        h('p', {}, h('a', { href: pageHref('zuordnung') }, t('plugin.sp5.mapping.editor')))) : ''));
    return undefined;
  }, (e) => root.append(problem(e)));
}

/** The last run if it fits the settings, else null. */
async function fittingRun(ctx) {
  const [settings, last] = await Promise.all([settingsOf(ctx), lastRun(ctx)]);
  const fits = last && runFits(last, settings);
  if (fits) fitted = last.id;
  return fits ? last : null;
}

/** The plugin's importSource: its steps up to Ergebnis, the run for the core's Übernehmen, setup and blockers. */
export const source = {
  label: 'plugin.sp5.source.label',
  steps: [
    { id: 'ordner', label: 'plugin.sp5.step.ordner', missing: 'plugin.sp5.step.ordner.missing', setup: true,
      ready: async (ctx) => readable(ctx, await settingsOf(ctx)), render: renderFolder },
    { id: 'zuordnung', label: 'plugin.sp5.step.zuordnung', missing: 'plugin.sp5.step.zuordnung.missing', setup: true,
      ready: async (ctx) => Boolean((await settingsOf(ctx)).mapping), render: renderMapping },
    { id: 'monat', label: 'plugin.sp5.step.monat', missing: 'plugin.sp5.step.monat.missing',
      ready: async (ctx) => Boolean(await fittingRun(ctx)), render: renderMonth },
    { id: 'ergebnis', label: 'plugin.sp5.step.ergebnis', missing: 'plugin.sp5.step.monat.missing',
      ready: async (ctx) => Boolean(await fittingRun(ctx)), render: renderResult },
  ],
  async request(ctx) {
    const last = await fittingRun(ctx);
    return last ? { ...last.request, run: last.id } : null;
  },
  async setUp(ctx) {
    const settings = await settingsOf(ctx);
    return Boolean(settings.mapping) && readable(ctx, settings);
  },
  async blockers(ctx) {
    const last = await fittingRun(ctx);
    if (!last) return [];
    const data = await orNoRun(() => api(ctx).get('lauf/bericht'));
    return data ? blockersOf(data, last) : [];
  },
};
