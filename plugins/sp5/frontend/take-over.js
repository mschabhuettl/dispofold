// The plugin's source in the core's guided flow Daten übernehmen (importSource.steps, docs/plugins.md): Ordner and
// Zuordnung are the setup, then Monat einlesen (POST lauf with the stored options; nothing changes in Dispofold) and
// Ergebnis (counts, what to look at, warnings, report and comparison as folds). The core draws the step bar, Weiter,
// "Trotzdem weiter" for the blockers of a run (blockers) and its step Übernehmen with the run (request). Each step is
// drawn anew from the server: settings and the last run live there; folder, mapping, options or corrections changed
// after Einlesen (the server says the run is no longer current) ask to read again first.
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

/**
 * Whether the last run fits: the server says the stored settings, the folder and the corrections still read what it
 * showed (current; null when the folder did not answer in time), and the options shown here are still those it was
 * read with (changed here before the next request). Else Übernehmen waits for a new Einlesen or for the folder.
 */
export const runFits = (run, settings) => runMatches(run, settings) && run.current === true;

// a corrections file loaded or removed in the core's fold Korrekturdatei laden of the step Übernehmen: the run read
// before no longer is what an import would read, so the flow goes back to Monat einlesen, which says to read again
// (current from the server). Loaded elsewhere (Sichern), nothing happens here: the server says it at the next draw.
if (typeof document !== 'undefined') {
  document.addEventListener('corrections-changed', () => {
    if (location.hash === TAKE_OVER || location.hash.startsWith(`${TAKE_OVER}/`)) location.hash = stepHref('monat');
  });
}

/**
 * What blocks the planning after a run, for the core's tick "Trotzdem weiter" (blockerItems): one with an option leads
 * to Monat einlesen with that option opened (its address names it), codes without a rule to Zuordnung.
 */
export function blockersOf(reportData, run) {
  return blockerItems(reportData, run).map((i) => ({ text: i.option ? `${i.text} (${t('plugin.sp5.blocker.option', { option: t(`plugin.sp5.option.${i.option}`) })})` : i.text,
    href: i.option ? `${stepHref('monat')}/${i.option}` : stepHref('zuordnung') }));
}

const api = (ctx) => ctx.api.plugin(ID);
const settingsOf = (ctx) => api(ctx).get('einstellungen');
const lastRun = (ctx) => orNoRun(() => api(ctx).get('lauf'));

/**
 * The codes of the folder against the mapping (POST zuordnung/codes), once per folder and mapping until saved; asked
 * again when the step Ordner is drawn or an Einlesen failed (the folder may be gone meanwhile).
 */
let codesCache = { key: null, promise: null };
const forgetCodes = () => { codesCache = { key: null, promise: null }; };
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
 * The option a blocker's link names (#/uebernehmen/<id>/monat/<option>, the core reads only the step), or null.
 */
const linkedOption = () => {
  const at = `${stepHref('monat')}/`;
  return location.hash.startsWith(at) ? location.hash.slice(at.length) : null;
};

/**
 * Focuses field in fold, opened for it: once its content can take the focus (the fold opens with a transition) and
 * again if the core then focuses the step's heading; scrolled into view once the fold is open. Never away from what
 * the user focused meanwhile, and not after the user clicked or typed.
 */
function focusOption(fold, field) {
  const free = () => {
    const a = document.activeElement;
    return !a || a === document.body || a.id === 'main' || (/^H[12]$/.test(a.tagName) && a.getAttribute('tabindex') === '-1');
  };
  const take = () => {
    if (document.activeElement !== field && free()) field.focus();
  };
  const onHeading = (e) => {
    if (/^H[12]$/.test(e.target?.tagName ?? '') && e.target.getAttribute('tabindex') === '-1') take();
  };
  const stop = () => {
    document.removeEventListener('focusin', onHeading);
    document.removeEventListener('pointerdown', stop, true);
    document.removeEventListener('keydown', stop, true);
  };
  const opened = (e) => {
    if (e.target !== fold) return;
    fold.removeEventListener('transitionend', opened);
    take();
    if (document.activeElement === field) field.scrollIntoView?.({ block: 'nearest' });
  };
  // without a transition (reduced motion, an older engine) there is no transitionend: the content can take the
  // focus a frame or two after the fold opened
  fold.addEventListener('toggle', () => requestAnimationFrame(() => requestAnimationFrame(take)), { once: true });
  fold.addEventListener('transitionend', opened);
  document.addEventListener('focusin', onHeading);
  document.addEventListener('pointerdown', stop, true);
  document.addEventListener('keydown', stop, true);
  setTimeout(stop, 5000);
  fold.open = true;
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
  forgetCodes();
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
    // one saving after the other, each with the folder chosen when it starts: the last choice is the one saved
    let saving = Promise.resolve();
    picker.element.addEventListener('click', () => { chose = true; }, true);
    picker.element.addEventListener('change', () => { chose = true; }, true);
    new MutationObserver(() => {
      clearTimeout(timer);
      timer = setTimeout(() => {
        saving = saving.then(async () => {
          const v = picker.value() ?? { root: '', path: '' };
          if (!chose || (v.root === saved.root && v.path === saved.path)) return;
          const result = await save(ctx, { root: v.root, path: v.path }, t('plugin.sp5.folder.saved'));
          if (!result) return;
          saved = { root: result.root ?? '', path: result.path ?? '' };
          await show(result);
          next();
        });
      }, 300);
    }).observe(picker.element, { subtree: true, childList: true, characterData: true });
    root.append(picker.element, status);
    // the step's tick asked anew with the folder checked just now (the core asked before this draw)
    show(settings).then(() => next());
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
    if (!await save(ctx, { mapping }, text)) return;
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
      // the folder did not answer in time (a share out of reach): neither current nor stale, Übernehmen waits
      if (runMatches(last, current) && last.current === null) {
        return result.replaceChildren(h('p.alert.alert-warn', { id: 'sp5-run-unchecked', role: 'note' }, t('plugin.sp5.run.unchecked'), ' ',
          h('a', { href: stepHref('ordner') }, t('plugin.sp5.toSettings'))));
      }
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
        // whether the run holds with the options now is the server's (back as they were: it holds again)
        if (last) last = await lastRun(ctx).catch(() => last);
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
        forgetCodes();
        result.replaceChildren(problem(e));
        return undefined;
      } finally {
        read.disabled = false;
      }
      // left meanwhile (another page): nothing more here
      if (!root.isConnected) return undefined;
      state();
      next({ go: true });
      return undefined;
    });
    root.append(fields.element, h('p.muted', { id: 'sp5-run-with' }, t('plugin.sp5.run.with')), fold,
      h('div.toolbar', {}, read, h('span.muted', { id: 'sp5-run-note' }, t('plugin.sp5.run.note'))), result);
    state();
    // the link of a blocker that an option changes: its option opened and focused (the address names it, so only
    // that link does this, and only for the option it names)
    const key = linkedOption();
    // in the step's box: the page may not be placed yet
    const field = key && /^[A-Za-z]+$/.test(key) ? root.querySelector(`#sp5-${key}`) : null;
    if (field) {
      // once: Zurück or a reload to this step leaves the options as they are
      history.replaceState(null, '', stepHref('monat'));
      const inner = field.closest('details');
      if (inner && inner !== fold) inner.open = true;
      focusOption(fold, field);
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
  return last && runFits(last, settings) ? last : null;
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
