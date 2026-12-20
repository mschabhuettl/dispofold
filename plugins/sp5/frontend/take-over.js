// The plugin's source in the core's guided flow Daten übernehmen (importSource.steps, docs/plugins.md): Ordner and
// Zuordnung are the setup, then Monat einlesen (POST lauf with the stored options; nothing changes in Dispofold) and
// Ergebnis (counts, what to look at, warnings, report and comparison as folds). The core draws the step bar, Weiter,
// "Trotzdem weiter" for the blockers of a run (blockers) and its step Übernehmen with the run (request). Each step is
// drawn anew from the server: settings and the last run live there; folder, mapping, options or corrections changed
// after Einlesen (the server says the run is no longer current) ask to read again first.
import { addMonths, disclosure, folderPicker, guarded, h, info, monthLabel, t } from '../../../frontend/src/lib/plugin-api.js';
import * as compare from './compare.js';
import { blockerItems, demandMinimumRows, dispofoldPlanned, emptyHistoryOf, firstItems, folderList, isObject, monthNote, nearToday, noDemandWhy, previousMonthText, proposalCount, sectionList, splitWarnings, takeEvery,
  unmatched, unmatchedText } from './model.js';
import * as report from './report.js';
import { saving } from './expert.js';
import { ID, TAKE_OVER, expertHref, monthFields, optionsText, orNoRun, problem, stepHref } from './shared.js';

const COUNTS = ['people', 'areas', 'shifts'];
/** The other counts of a run: at the top of its report. */
const MORE_COUNTS = ['duties', 'demandRules', 'reportRows', 'corrections'];

/**
 * The first month to offer: the months of the last run; else the month after the last one closed in Dispofold, said as
 * proposed when the folder's next open month (nextOpen) is that very month, near today and not planned in Dispofold
 * already (clear only then); else the current month.
 */
export function startMonths(last, months, current, nextOpen = null, today = current) {
  if (last?.request?.month) return { month: last.request.month, to: last.request.to ?? '' };
  const closed = (months ?? []).filter((m) => m.status === 'CLOSED').map((m) => m.month).sort();
  if (!closed.length) return { month: current, to: '' };
  const after = addMonths(closed.at(-1), 1);
  return nextOpen === after && nearToday(after, today) && !dispofoldPlanned(months).includes(after)
    ? { month: after, to: '', proposed: true } : { month: after, to: '' };
}

/** Whether a run was made with these options; else Übernehmen waits for a new Einlesen. */
export function runMatches(run, settings) {
  const same = (a, b) => JSON.stringify(a ?? null) === JSON.stringify(b ?? null);
  const options = run?.request?.options ?? {};
  return Boolean(run) && Object.keys(settings.options ?? {}).every((k) => same(options[k], settings.options[k]));
}

/**
 * Whether the last run fits: the server says the stored settings, the folder and the corrections still read what it
 * showed (current; null when the folder did not answer in time), and the stored options are still those it was read
 * with. Else Übernehmen waits for a new Einlesen or for the folder.
 */
export const runFits = (run, settings) => runMatches(run, settings) && run.current === true;

// a corrections file loaded or removed in the core's fold Korrekturdatei laden of the step Übernehmen: the run read
// before no longer is what an import would read, so the flow goes back to Monat einlesen, which says to read again
// (current from the server). Loaded elsewhere (Für Fachleute), nothing happens here: the server says it at the next draw.
if (typeof document !== 'undefined') {
  document.addEventListener('corrections-changed', () => {
    if (location.hash === TAKE_OVER || location.hash.startsWith(`${TAKE_OVER}/`)) location.hash = stepHref('monat');
  });
}

/**
 * What blocks the planning after a run, for the core's tick "Trotzdem weiter" (blockerItems): areas without minimum
 * demand lead to the step Ergebnis, whose note names the ways; a new area to Einstellungen → Für Fachleute → Einlesen
 * with its option focused (its address names it), codes without a rule to Zuordnung.
 */
export function blockersOf(reportData, run) {
  return blockerItems(reportData, run).map((i) => {
    if (i.kind === 'noDemand') return { text: i.text, href: stepHref('ergebnis') };
    return { text: i.option ? `${i.text} (${t('plugin.sp5.blocker.option', { option: t(`plugin.sp5.option.${i.option}`) })})` : i.text,
      href: i.option ? `${expertHref('einlesen')}/${i.option}` : stepHref('zuordnung') };
  });
}

/** A text with a link in the place of its {link}. */
const linked = (key, href, label, params = {}) => {
  const [before, after] = t(key, { ...params, link: '{link}' }).split('{link}');
  return [before, h('a', { href }, label), after];
};

/**
 * The areas without minimum demand of a run (its item noDemand): named, why, and the ways: leave it and plan by hand,
 * enter a demand after Übernehmen (it stays as a correction), take the area out of the mapping; the option that
 * changes the demand of all areas last.
 */
function noDemandNote(item, run) {
  const option = (key) => linked(key, `${expertHref('einlesen')}/${item.option}`, `„${t(`plugin.sp5.option.${item.option}`)}“`);
  const options = run.request?.options ?? {};
  const empty = options.demand !== 'sp5' ? emptyHistoryOf(run) : null;
  const head = [h('p', {}, h('strong', {}, item.text)), h('p', {}, noDemandWhy(options)),
    empty ? h('p', { id: 'sp5-no-demand-empty' }, linked('plugin.sp5.noDemand.emptyHistory', `${expertHref('einlesen')}/historyMonths`,
      t('plugin.sp5.noDemand.emptyHistoryLink'), empty)) : '',
    item.corrected?.length ? h('p', { id: 'sp5-no-demand-corrected' }, t('plugin.sp5.noDemand.why.corrected', { areas: item.corrected.join('; ') })) : ''];
  // no area has any: the option, which changes the demand of all areas, is the way; the others in short
  if (item.all) {
    return h('div.alert', { id: 'sp5-no-demand', role: 'note', tabindex: '-1' }, ...head,
      h('p', { id: 'sp5-no-demand-option' }, option('plugin.sp5.noDemand.optionFirst')),
      h('p', {}, t('plugin.sp5.noDemand.otherwise')),
      h('ul', {}, h('li', {}, linked('plugin.sp5.noDemand.checkAll', expertHref('zuordnung'), t('plugin.sp5.noDemand.checkLink'))),
        h('li', {}, linked('plugin.sp5.noDemand.demandAll', '#/stammdaten', t('plugin.sp5.noDemand.demandLink')))));
  }
  return h('div.alert', { id: 'sp5-no-demand', role: 'note', tabindex: '-1' }, ...head,
    h('p', {}, t('plugin.sp5.noDemand.ways')),
    h('ul', {}, h('li', {}, linked('plugin.sp5.noDemand.check', expertHref('zuordnung'), t('plugin.sp5.noDemand.checkLink'))),
      h('li', {}, t('plugin.sp5.noDemand.manual')),
      h('li', {}, linked('plugin.sp5.noDemand.demand', '#/stammdaten', t('plugin.sp5.noDemand.demandLink'))),
      h('li', {}, linked('plugin.sp5.noDemand.mapping', expertHref('zuordnung'), t('plugin.sp5.noDemand.mappingLink')))),
    h('p', {}, option('plugin.sp5.noDemand.option')));
}

const focusNote = (note) => {
  note.scrollIntoView({ block: 'start' });
  note.focus({ preventScroll: true });
};

// the blocker of areas without minimum demand links to the step Ergebnis and lands on its note: shown already (the
// step Ergebnis or the short form, whose address stays), the note is focused at once; else once the step has drawn it
// (within a few seconds of the click). A click with a modifier key is left to the browser.
let toNote = 0;
if (typeof document !== 'undefined') {
  document.addEventListener('click', (e) => {
    const link = e.target instanceof Element ? e.target.closest('a') : null;
    if (!link || link.getAttribute('href') !== stepHref('ergebnis') || !link.closest('#take-over-blockers')) return;
    if (e.button !== 0 || e.ctrlKey || e.metaKey || e.shiftKey || e.altKey) return;
    const note = document.getElementById('sp5-no-demand');
    if (!note) {
      toNote = Date.now();
      return;
    }
    e.preventDefault();
    focusNote(note);
  });
}

const api = (ctx) => ctx.api.plugin(ID);
// after an option still being saved under Einstellungen → Für Fachleute → Einlesen (else a step or Übernehmen judged the last run by
// the options before it)
const settingsOf = (ctx) => saving.then(() => api(ctx).get('einstellungen'));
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
    h('p.muted', {}, t('plugin.sp5.mapping.details'), ' ', h('a', { href: expertHref('zuordnung') }, t('plugin.sp5.mapping.editor'))));

  const show = async () => {
    const settings = await settingsOf(ctx).catch((e) => { status.replaceChildren(problem(e)); return null; });
    if (!settings) return;
    if (!settings.mapping) return status.replaceChildren(h('p.muted', {}, t('plugin.sp5.source.noMapping')));
    const c = await codesOf(ctx, settings).catch(() => null);
    const u = c ? unmatched(c) : { shifts: [], groups: [] };
    const open = u.shifts.length + u.groups.length;
    return status.replaceChildren(h('p.alert', { id: 'sp5-mapping-saved' }, '✓ ', t('plugin.sp5.source.mapping')),
      open ? h('p', { id: 'sp5-mapping-open' }, t('plugin.sp5.mapping.open', { what: unmatchedText(u) }), ' ',
        h('a', { href: expertHref('zuordnung') }, t('plugin.sp5.mapping.openList'))) : null);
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
const folderMonths = (ctx) => api(ctx).get('monate');

function renderMonth(root, ctx, next) {
  const result = h('div', { id: 'sp5-run-state', 'aria-live': 'polite' });
  const latest = drawn(root);
  Promise.all([settingsOf(ctx), lastRun(ctx), ctx.api.months().catch(() => [])]).then(async ([settings, last, months]) => {
    if (!latest()) return;
    const current = settings;
    const today = new Date();
    const thisMonth = `${today.getFullYear()}-${String(today.getMonth() + 1).padStart(2, '0')}`;
    // the fields at once; the folder's duties per month (asked at every draw, they change while a month is planned)
    // follow: the month in the fields said as proposed while it was not chosen yet and the folder agrees, a past,
    // planned or premature month said
    let folder = null;
    let touched = false;
    const list = h('div', { id: 'sp5-month-folder', hidden: true });
    const note = h('p.alert.alert-warn', { id: 'sp5-month-note', role: 'note', 'aria-live': 'polite', hidden: true });
    const showNote = () => {
      const text = fields.month.value ? monthNote(fields.month.value, folder, thisMonth, months) : null;
      note.hidden = !text;
      note.textContent = text ?? '';
    };
    const fields = monthFields(ctx, 'sp5-run', startMonths(last, months, ctx.month, null, thisMonth));
    fields.month.addEventListener('change', () => { touched = true; list.querySelector('#sp5-month-proposed')?.remove(); showNote(); });
    fields.to.addEventListener('change', () => { touched = true; });
    showNote();
    if (settings.root) {
      // (the page may not be in the document yet when the answer comes: the core attaches it once all steps drew)
      folderMonths(ctx).then((answer) => {
        if (!latest()) return;
        folder = answer;
        const shown = folderList(folder, thisMonth);
        // (the month proposed is the one the fields start with: only said, never put in)
        const start = startMonths(last, months, ctx.month, folder?.nextOpen, thisMonth);
        const proposed = start.proposed && !touched && start.month === fields.month.value;
        list.hidden = !shown;
        list.replaceChildren(...(shown ? [h('p.muted', {}, shown.title), h('ul', { id: 'sp5-month-list' }, shown.items.map((x) => h('li', {}, x))),
          proposed ? h('p.muted', { id: 'sp5-month-proposed' }, t('plugin.sp5.month.proposed', { month: monthLabel(start.month) })) : ''] : []));
        showNote();
      }, () => {});
    }
    const state = () => {
      if (!last) return result.replaceChildren();
      // the folder did not answer in time (a share out of reach): neither current nor stale, Übernehmen waits
      if (runMatches(last, current) && last.current === null) {
        return result.replaceChildren(h('p.alert.alert-warn', { id: 'sp5-run-unchecked', role: 'note' }, t('plugin.sp5.run.unchecked'), ' ',
          h('a', { href: stepHref('ordner') }, t('plugin.sp5.toSettings'))));
      }
      if (!runFits(last, current)) return result.replaceChildren(h('p.alert.alert-warn', { id: 'sp5-run-stale', role: 'note' }, t('plugin.sp5.run.stale')));
      return result.replaceChildren(h('p', { id: 'sp5-run-last', 'data-run': last.id }, t('plugin.sp5.run.done', { time: timeOf(last) }), ' ',
        t('plugin.sp5.run.months', { months: last.months.map(monthLabel).join(', ') })));
    };
    // a run made below on the same page (the short form: the fold of the minimum in Ergebnis) is named here too
    const onRan = (e) => {
      if (!root.isConnected || !latest()) return document.removeEventListener(RAN, onRan);
      last = e.detail;
      return state();
    };
    document.addEventListener(RAN, onRan);
    const read = h('button.btn.btn-primary', { id: 'sp5-run', type: 'button' }, t('plugin.sp5.run.start'));
    read.addEventListener('click', async () => {
      const body = fields.value();
      if (!body) return result.replaceChildren(h('p.alert.alert-error', { role: 'alert' }, t('plugin.sp5.run.noMonth')));
      read.disabled = true;
      result.replaceChildren(h('p.muted', {}, t('plugin.sp5.run.reading')));
      try {
        // the stored options: the run names them; the areas whose demand comes from the folder again stay chosen
        // (Ergebnis → Mindestbesetzung aus der Historie changes them)
        const fromSource = last?.request?.demandFromSource;
        last = await api(ctx).post('lauf', { ...body, ...(fromSource ? { demandFromSource: fromSource } : {}) });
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
    // the options are set under Einstellungen → Für Fachleute → Einlesen; here only which ones, in words
    root.append(fields.element, list, note, h('p.muted', { id: 'sp5-run-with' }, t('plugin.sp5.run.with'), ' ',
      h('a', { id: 'sp5-run-options-link', href: expertHref('einlesen') }, t('plugin.sp5.run.optionsLink'))),
    disclosure({ title: t('plugin.sp5.options'), id: 'sp5-options-box' },
      h('p.muted', { id: 'sp5-options-now' }, t('plugin.sp5.run.options', { options: optionsText(current.options ?? {}) }))),
    h('div.toolbar', {}, read, h('span.muted', { id: 'sp5-run-note' }, t('plugin.sp5.run.note'))), result);
    state();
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

/**
 * The minimum of the demand from the history per area both ways (per segment, per post) with where it falls to 0, and
 * the areas whose demand was changed in Dispofold: kept at the take-over unless chosen here, which reads again with
 * those areas (demandFromSource, the core's import names them too).
 */
let toDemand = false;
/** The event of a run made in Ergebnis, for Monat einlesen on the same page. */
const RAN = 'sp5-ran';
function demandFold(reportData, r, ctx, root, next) {
  const changed = reportData.demandChanged ?? [];
  const chosen = changed.filter((a) => a.fromSource);
  const col = (key) => h('th', { scope: 'col' }, t(key));
  const boxes = changed.map((a) => h('label', {}, h('input', { type: 'checkbox', 'data-area': a.areaId, checked: a.fromSource }), ' ', a.name));
  const replace = h('button.btn', { id: 'sp5-demand-replace', type: 'button' }, t('plugin.sp5.demand.replace'));
  const state = h('div', { 'aria-live': 'polite' });
  replace.addEventListener('click', async () => {
    const areas = boxes.map((b) => b.querySelector('input')).filter((x) => x.checked).map((x) => x.dataset.area);
    replace.disabled = true;
    state.replaceChildren(h('p.muted', {}, t('plugin.sp5.run.reading')));
    try {
      const run = await api(ctx).post('lauf', { month: r.request.month, to: r.request.to, ...(areas.length ? { demandFromSource: areas } : {}) });
      document.dispatchEvent(new CustomEvent(RAN, { detail: run }));
    } catch (e) {
      state.replaceChildren(problem(e));
      replace.disabled = false;
      return;
    }
    if (!root.isConnected) return;
    // only what this step drew (the heading above is the core's), then back to this fold
    root.querySelector('#sp5-run-summary')?.remove();
    toDemand = true;
    renderResult(root, ctx, next);
    next?.();
  });
  const history = r.request.options?.demand === 'history';
  return lazy('sp5-details-demand', t('plugin.sp5.details.demand'), (box) => box.append(
    h('p.muted', {}, history ? t('plugin.sp5.demand.help', { how: t(`plugin.sp5.option.demandMin.${r.request.options?.demandMin ?? 'whole'}`) })
      : t('plugin.sp5.demand.notHistory')),
    history && r.request.options?.demandMin === 'segment' ? h('p', { id: 'sp5-demand-segment' }, t('plugin.sp5.demand.segmentNow'), ' ',
      h('a', { href: expertHref('einlesen') }, t('plugin.sp5.run.optionsLink'))) : '',
    h('table.data', { id: 'sp5-demand-minimum' },
      h('thead', {}, h('tr', {}, col('plugin.sp5.demand.area'), col('plugin.sp5.option.demandMin.segment'), col('plugin.sp5.option.demandMin.whole'),
        col('plugin.sp5.demand.zero'))),
      h('tbody', {}, demandMinimumRows(reportData).map(([name, segment, post, zero]) => h('tr', {}, h('td', {}, name), h('td.num', {}, String(segment)),
        h('td.num', {}, String(post)), h('td', {}, zero))))),
    h('p.muted', {}, t('plugin.sp5.demand.zero.help')),
    changed.length ? h('div', { id: 'sp5-demand-changed' }, h('p', {}, t('plugin.sp5.demand.changed')), h('div', {}, ...boxes),
      chosen.length ? h('p', { id: 'sp5-demand-chosen' }, t('plugin.sp5.demand.chosen', { areas: chosen.map((a) => a.name).join(', ') })) : '',
      h('div.toolbar', {}, replace), state) : ''));
}

// --- Ergebnis ---
function renderResult(root, ctx, next) {
  const latest = drawn(root);
  Promise.all([settingsOf(ctx), lastRun(ctx), ctx.api.months().catch(() => [])]).then(async ([settings, r, knownMonths]) => {
    if (!latest()) return undefined;
    if (!r) return root.append(h('p.muted', {}, t('plugin.sp5.take.first')));
    const reportData = await orNoRun(() => api(ctx).get('lauf/bericht')).catch(() => null);
    // the count of Zu prüfen: only the warnings to check
    const warned = splitWarnings(reportData?.warnings).check.length;
    const c = settings.mapping ? await codesOf(ctx, settings).catch(() => null) : null;
    const u = c ? unmatched(c) : { shifts: [], groups: [] };
    const open = u.shifts.length + u.groups.length;
    // a closed month of the run: the import would be refused if it changed it; the way on before trying
    const shut = r.months.filter((m) => (knownMonths ?? []).some((x) => x.month === m && x.status === 'CLOSED'));
    if (!latest()) return undefined;
    const noDemand = reportData ? firstItems(reportData, r).find((i) => i.kind === 'noDemand') : null;
    const now = new Date();
    const before = previousMonthText(r, knownMonths, `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}`);
    root.append(h('div', { id: 'sp5-run-summary' },
      // the month before not planned in the folder yet: first, it explains what follows
      before ? h('div.alert', { id: 'sp5-previous-month', role: 'note' }, h('p', {}, before),
        h('p', {}, h('a', { href: stepHref('monat') }, t('plugin.sp5.previousMonth.toMonth')))) : '',
      reportData ? report.verdict(reportData, r) : '',
      noDemand ? noDemandNote(noDemand, r) : '',
      h('p', {}, h('strong', {}, t('plugin.sp5.run.done', { time: timeOf(r) })), ' ', t('plugin.sp5.run.months', { months: r.months.map(monthLabel).join(', ') })),
      h('div.kpis', {}, COUNTS.map((k) => h('div.kpi', { 'data-count': k }, h('div.label', {}, t(`plugin.sp5.count.${k}`)),
        h('div.value', {}, String(r.counts?.[k] ?? '–'))))),
      r.corrections && r.counts?.corrections ? h('p', { id: 'sp5-run-corrections' }, t('plugin.sp5.run.corrections.applied', { count: r.counts.corrections })) : '',
      shut.length ? h('div.alert', { id: 'sp5-import-closed', role: 'note' }, h('p', {}, t('plugin.sp5.import.closed', { months: shut.map(monthLabel).join(', ') })),
        h('p', {}, h('a', { href: '#/monate' }, t('plugin.sp5.import.toMonths')))) : '',
      reportData ? lazy('sp5-details-warnings', t('plugin.sp5.details.warnings'), (box) => report.renderWarnings(box, reportData), warned) : '',
      reportData ? lazy('sp5-details-info', t('plugin.sp5.details.info'), (box) => report.renderInfo(box, reportData)) : '',
      reportData?.demandMinimum?.length || reportData?.demandChanged?.length ? demandFold(reportData, r, ctx, root, next) : '',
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
        h('p', {}, h('a', { href: expertHref('zuordnung') }, t('plugin.sp5.mapping.editor')))) : ''));
    if (toDemand) root.querySelector('#sp5-details-demand summary')?.focus();
    toDemand = false;
    const note = root.querySelector('#sp5-no-demand');
    if (Date.now() - toNote < 5000 && note) focusNote(note);
    toNote = 0;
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
