// Dienstplan: people x days of the month, cell editing, absences from a cell, solving with progress polling.
import { demandFigures, scoreFigures } from '../lib/api.js';
import { tintStyle } from '../lib/colors.js';
import { addMonths, dayLabel, monthDates, monthLabel } from '../lib/dates.js';
import { append, fmt, guarded, h, toast } from '../lib/dom.js';
import { NAME_MODES, personLabel, printParts } from '../lib/functions-model.js';
import { NEUTRAL_ABSENCE, buildGrid, cellRequest, cellsEditable } from '../lib/grid-model.js';
import { areasWithoutDemand, defaultSolveMode, finishedMessage, openDuties, planHeadline } from '../lib/plan-status.js';
import { info } from '../lib/info.js';
import { printHeader, printStatus } from '../lib/print.js';
import { needsRulesForCategories, onRequestTest } from '../lib/restrictions.js';
import { t } from '../lib/texts.js';
import { createUndo } from '../lib/undo.js';
import { gapsWithCandidates } from './candidate-list.js';
import { cellChoice, createPopover, dayClass, dayHeader, legendBox, lightThemeWhilePrinting, rovingGrid, stickyHeights } from './grid-shared.js';
import { closeMonth, exportItems, outputMenu, printItem } from './plan-output.js';
import { emptyStart } from './empty-start.js';

const POLL_INTERVAL_MS = 2000;
const NAME_LABELS = { short: t('functions.names.short'), full: t('functions.names.full') };

export async function render(root, ctx) {
  const { api, month, canEdit } = ctx;
  const [dataset, initialPeriod, initialState] = await Promise.all([ctx.dataset(), api.period(month), api.planState(month)]);
  let period = initialPeriod;
  let state = initialState;
  let analysis = state.plan.assignments.length && !state.solving ? await api.analysis(month).catch(() => null) : null;
  // a month planned before its predecessor is closed: the predecessor's figures count only after its closing
  const earlier = canEdit && !initialState.plan.assignments.length
    ? (await api.months().catch(() => null))?.find((m) => m.month === addMonths(month, -1) && m.status && m.status !== 'EMPTY' && m.status !== 'CLOSED') : null;
  const storedArea = sessionStorage.getItem('roster-area');
  let areaId = dataset.areas.some((a) => a.id === storedArea) ? storedArea : '';
  let search = '';
  let timer = null;
  const popover = createPopover('.cell-btn, .gap-btn');
  let disposed = false;
  let polling = false;
  let pollFailures = 0;
  let focusKey = null;
  /** Cells can be changed: planner role and no solve running (the solver owns the plan meanwhile). */
  const closed = () => state.plan.status === 'CLOSED';
  const editable = () => cellsEditable({ canEdit, solving: state.solving, closed: closed() });

  const areaName = new Map(dataset.areas.map((a) => [a.id, a.name]));
  const rules = needsRulesForCategories(dataset) ? await api.rules().catch(() => null) : null;
  const onRequest = onRequestTest(dataset.restrictions, dataset.shifts, rules);
  const status = h('div.statusbar', {});
  const table = h('div.roster-wrap', {});
  const print = h('div.print-only', {});
  const title = t('roster.title', { month: monthLabel(month) });
  // per viewer: "Nachname Vorname" (as before) or the short name in the first column, on screen and in print
  let nameMode = 'full';
  try { nameMode = NAME_MODES.includes(localStorage.getItem('roster-names')) ? localStorage.getItem('roster-names') : 'full'; } catch { /* no storage */ }
  const nav = rovingGrid(table);
  // empty fields leave seed, time and move limit to the server's reproducible defaults
  const seedInput = h('input', { id: 'seed', type: 'number', min: 0, placeholder: t('roster.serverDefault') });
  const limitInput = h('input', { id: 'limit', type: 'number', min: 5, placeholder: t('roster.serverDefault') });
  const moveLimitInput = h('input', { id: 'move-limit', type: 'number', min: 1, placeholder: t('roster.serverDefault') });
  const btnSolve = h('button.btn.btn-primary', { type: 'button', onclick: solve }, t('roster.solve'));
  const btnStop = h('button.btn.btn-secondary', { type: 'button', onclick: stop }, t('roster.stop'));
  const btnUnpin = h('button.btn.btn-secondary', { type: 'button', onclick: unpin }, t('roster.unpinAll'));
  const btnPin = h('button.btn.btn-secondary', { type: 'button', onclick: pinAll }, t('roster.pinAll'));
  // a link to the first conflict cell, else the first gap of the shown rows: the grid may have to scroll sideways
  const jump = h('div.jump-first', {});
  const sticky = stickyHeights();
  // help buttons of the status line, made once: it is drawn again every few seconds while solving, an open help
  // and the focus on its button stay
  const helps = {};
  const help = (key, label) => (helps[key] ??= info(t(key), label));
  // one level of undo for an absence entered in a cell; any other change of the plan forgets it
  const undo = createUndo({ reload });

  root.classList.add('roster-view', 'print-view');
  append(root, [
    h('h1', {}, title),
    h('div.toolbar', {},
      h('div.field', {}, h('label', { for: 'area' }, t('roster.area')),
        h('select', { id: 'area', onchange: (e) => { areaId = e.target.value; sessionStorage.setItem('roster-area', areaId); drawTable(); } },
          h('option', { value: '' }, t('roster.allAreas')),
          dataset.areas.map((a) => h('option', { value: a.id, selected: a.id === areaId }, a.name)))),
      h('div.field', {}, h('label', { for: 'search' }, t('roster.search')),
        h('input', { id: 'search', type: 'search', placeholder: t('roster.searchPlaceholder'), oninput: (e) => { search = e.target.value; drawTable(); } })),
      h('div.field', {}, h('label', { for: 'roster-names' }, t('functions.names')),
        h('select', { id: 'roster-names', onchange: (e) => {
          nameMode = e.target.value;
          try { localStorage.setItem('roster-names', nameMode); } catch { /* no storage */ }
          drawTable();
        } }, NAME_MODES.map((m) => h('option', { value: m, selected: m === nameMode }, NAME_LABELS[m])))),
      h('span.spacer', {}),
      outputMenu(() => [printItem(), canEdit && exportItems(api, month, state.solving),
        // planners close the month here as well as under Daten → Monate
        canEdit && !closed() && h('button', { type: 'button', disabled: state.solving, onclick: () => closeMonth(ctx) }, t('import.finalize'))])),
    canEdit && h('div.toolbar.plan-actions', {},
      h('div.btn-row', {}, btnSolve, btnStop),
      // solver options and fixing the whole plan: rarely needed, collapsed
      h('details.advanced', {}, h('summary', {}, t('roster.advanced')),
        h('div.advanced-body', {},
          h('div.field', {}, h('div.with-info', {}, h('label', { for: 'seed' }, t('roster.seed')), info(t('help.solve.seed'), t('roster.seed'))), seedInput),
          h('div.field', {}, h('div.with-info', {}, h('label', { for: 'limit' }, t('roster.timeLimit')), info(t('help.solve.timeLimit'), t('roster.timeLimit'))), limitInput),
          h('div.field', {}, h('div.with-info', {}, h('label', { for: 'move-limit' }, t('roster.moveLimit')), info(t('help.solve.moveLimit'), t('roster.moveLimit'))), moveLimitInput),
          h('div.btn-row', {}, btnPin, btnUnpin, info(t('help.plan.pinAll'), t('roster.pinAll')))))),
    // without data: what to do first (planners), and no empty grid
    !dataset.people.length && (canEdit ? emptyStart(ctx) : h('p.alert', {}, t('common.noMasterdataReadonly'))),
    status,
    dataset.people.length > 0 && [jump, legendBox(legend(dataset, canEdit)), table],
    print,
  ]);

  function drawStatus() {
    const plan = state.plan;
    // while solving there is no analysis: the medium score holds both figures exactly
    const figures = demandFigures(analysis) ?? scoreFigures(plan.score);
    const hard = state.solving ? state.hardViolations : (analysis?.hardViolations ?? state.hardViolations);
    const headline = planHeadline({ solving: state.solving, seconds: Math.round(state.elapsedMillis / 1000),
      improvedSeconds: state.improvedMillis ? Math.round(state.improvedMillis / 1000) : null,
      planned: plan.assignments.length > 0, hard, open: state.solving || !analysis?.gaps ? null : openDuties(analysis.gaps, dataset.shifts),
      uncoveredHours: figures?.uncovered ?? null, duties: plan.assignments.filter((a) => a.shiftId).length,
      areas: dataset.areas.length, areasWithoutDemand: areasWithoutDemand(dataset) });
    const staleReasons = [state.stale && t('roster.staleHelp'),
      (state.previousMonthChanged || analysis?.previousMonthChanged) && t('roster.previousChangedHelp')].filter(Boolean);
    status.className = `statusbar status-${headline.level}`;
    const focused = status.contains(document.activeElement) ? document.activeElement : null;
    status.replaceChildren();
    append(status, [
      h('div.with-info', {}, h('p.plan-headline', { class: `headline-${headline.level}` }, headline.text),
        help('help.plan.headline', t('help.plan.headlineLabel'))),
      // the figures of the plan's quality (no errors) are on the Prüfen page
      h('div.status-details', {},
        h('span', {}, t('roster.statusLabel'), ' ', h('strong', {}, plan.assignments.length || state.solving || closed() ? printStatus(plan.status) : t('roster.status.noPlan')),
          help('help.plan.status', t('roster.statusLabel'))),
        plan.status === 'FAILED' && h('span.badge.badge-hard', {}, t('roster.failed')),
        !state.solving && state.timeLimitReached && h('span.badge.badge-warn', { title: t('roster.timeLimitHelp') }, t('roster.timeLimitReached')),
        canEdit && !state.solving && analysis && h('a', { href: '#/pruefen' }, t('roster.toCheck')),
        canEdit && state.solving && h('span', {}, t('roster.lockedWhileSolving')),
        closed() && h('span', {}, canEdit ? t('roster.closedHint') : t('common.closedReadonly')),
        // the plan no longer matches its inputs or the previous month: plan again (the reasons as tooltip)
        staleReasons.length > 0 && h('span.badge.badge-warn', { title: staleReasons.join(' ') }, t('closeMonth.stale'))),
    ]);
    if (earlier && !plan.assignments.length) status.append(h('p.muted', {}, t('roster.previousOpen', { previous: monthLabel(earlier.month) })));
    if (focused?.isConnected && document.activeElement !== focused) focused.focus();
    if (canEdit) {
      btnSolve.disabled = state.solving || closed() || !dataset.people.length;
      btnStop.disabled = !state.solving;
      btnUnpin.disabled = state.solving || closed() || !plan.assignments.length;
      btnPin.disabled = btnUnpin.disabled;
    }
    print.querySelector('.print-header')?.replaceChildren(printHeader(title, plan.status));
  }

  function drawTable() {
    const active = document.activeElement?.dataset?.cell ?? null;
    closePopover();
    const grid = buildGrid({ dataset, period, plan: state.plan, month, areaId: areaId || null, search, onRequest });
    const gapDays = new Map();
    for (const g of analysis?.gaps ?? []) {
      if (areaId && g.areaId !== areaId) continue;
      const d = g.from.slice(0, 10);
      gapDays.set(d, (gapDays.get(d) ?? 0) + 1);
    }
    const head = h('tr', {},
      h('th.person', { scope: 'col' }, t('roster.person')),
      grid.days.map(dayHeader),
      h('th', { scope: 'col' }, t('roster.hoursShort')));
    // the gap row first: it sticks below the day header while the grid scrolls
    const body = [h('tr.gap-row.sticky-gaps', { 'data-row': '0' },
      h('th.person', { scope: 'row' }, t('roster.gapsRow')),
      grid.days.map((d, i) => h('td.cell', { class: dayClass(d) }, gapCell(d, gapDays.get(d.date), i))),
      h('td.sum', {}, ''))];
    let group = null;
    let rowIndex = 1;
    for (const row of grid.rows) {
      const first = row.person.areaIds[0];
      if (!areaId && first !== group) {
        group = first;
        body.push(h('tr.group', {}, h('th', { colspan: grid.days.length + 2, scope: 'colgroup' }, areaName.get(first) ?? first)));
      }
      const r = rowIndex++;
      body.push(h('tr', { 'data-row': String(r) },
        h('th.person', { scope: 'row' },
          h('a', { href: `#/person/${encodeURIComponent(row.person.id)}` }, personLabel(row.person, row.name, nameMode)),
          ' ', h('span.meta', {}, personMeta(row.person))),
        row.cells.map((c, i) => h('td.cell', { class: dayClass(grid.days[i]) }, cellContent(row, c, grid.days[i], r, i))),
        h('td.sum', {}, fmt.num(row.hours, 1))));
    }
    const tableEl = h('table.roster', { role: 'grid', 'aria-readonly': editable() ? null : 'true' }, h('caption.visually-hidden', {}, title),
      h('thead', {}, head), h('tbody', {}, body));
    table.replaceChildren(tableEl);
    sticky.watch(tableEl);
    drawJump(grid, gapDays);
    print.replaceChildren(h('p.print-header', {}, printHeader(title, state.plan.status)), legend(dataset, canEdit),
      ...printParts(grid.days).map((days) => printTable(grid, days, gapDays)));
    // one tab stop: the last used cell, else the first; keep keyboard focus on the same cell after a redraw
    const key = focusKey ?? active;
    focusKey = null;
    nav.restore(key);
  }

  /** The link to the first conflict cell of the shown rows, else to the first day with a gap; none without either. */
  function drawJump(grid, gapDays) {
    let key = null;
    for (const row of grid.rows) {
      const i = row.cells.findIndex((c) => c.conflict);
      if (i >= 0 && (!key || grid.days[i].date < key.split('|')[1])) key = `${row.person.id}|${grid.days[i].date}`;
    }
    const gapDay = !key && grid.days.find((d) => gapDays.get(d.date));
    if (gapDay) key = `gaps|${gapDay.date}`;
    jump.replaceChildren();
    if (!key) return;
    jump.append(h('button.btn-link', { type: 'button', onclick: () => {
      const cell = table.querySelector(`[data-cell="${CSS.escape(key)}"]`);
      cell?.scrollIntoView({ block: 'center', inline: 'center' });
      cell?.focus({ preventScroll: true });
    } }, gapDay ? t('roster.jumpGap') : t('roster.jumpConflict')));
  }

  /** Meta text after the name: with the full name the short name, then the weekly hours. */
  function personMeta(p) {
    const short = nameMode === 'full' ? (p.shortName ?? '') : '';
    return `${short}${short ? ' · ' : ''}${fmt.num(p.weeklyHours)} h`;
  }

  /** Plain table of some days for print (no buttons): the same rows, groups and gap counts as on screen. */
  function printTable(grid, days, gapDays) {
    const from = grid.days.indexOf(days[0]);
    const body = [];
    let group = null;
    for (const row of grid.rows) {
      const first = row.person.areaIds[0];
      if (!areaId && first !== group) {
        group = first;
        body.push(h('tr.group', {}, h('th', { colspan: days.length + 2, scope: 'colgroup' }, areaName.get(first) ?? first)));
      }
      body.push(h('tr', {},
        h('th.person', { scope: 'row' }, personLabel(row.person, row.name, nameMode), ' ', h('span.meta', {}, personMeta(row.person))),
        days.map((d, i) => {
          const cell = row.cells[from + i];
          const style = cell.color ? tintStyle(cell.color) : null;
          const cls = [style && 'tinted', cell.kind === 'absence' && 'absence strong', cell.kind === 'compRest' && 'comp-rest',
            cell.pinned && 'pinned', cell.conflict && 'strong hard', cell.onRequest && 'on-request'].filter(Boolean).join(' ');
          // a free day that was pinned keeps its frame, as on screen
          return h('td.cell', { class: dayClass(d) },
            cell.code || cell.pinned ? h('span.cell-code', { class: cls || null, style }, cell.code || '·') : '');
        }),
        h('td.sum', {}, fmt.num(row.hours, 1))));
    }
    body.push(h('tr', {}, h('th.person', { scope: 'row' }, t('roster.gapsRow')),
      days.map((d) => h('td.cell', { class: dayClass(d) }, gapDays.get(d.date) ? h('strong.text-danger', {}, String(gapDays.get(d.date))) : '')),
      h('td.sum', {}, '')));
    return h('table.roster.plan-print', {},
      h('caption', {}, `${title}, ${t('functions.printPart', { from: days[0].day, to: days.at(-1).day })}`),
      h('thead', {}, h('tr', {}, h('th.person', { scope: 'col' }, t('roster.person')), days.map(dayHeader), h('th', { scope: 'col' }, t('roster.hoursShort')))),
      h('tbody', {}, body));
  }

  /** Gap count of a day, row 0 of the arrow key grid; planners open the day's gaps with who could be asked. */
  function gapCell(d, count, c) {
    const open = editable() && count > 0;
    const label = open ? t('roster.gapButton', { count, day: dayLabel(d.date) }) : t('roster.gapDay', { count: count ?? 0, day: dayLabel(d.date) });
    // always focusable for arrow navigation; read-only cells do nothing on Enter or click
    return h('button', { type: 'button', class: count ? 'cell-btn gap-btn' : 'cell-btn', title: count ? t('roster.gapCount', { count }) : null,
      'aria-label': label, 'aria-haspopup': open ? 'dialog' : null, 'aria-disabled': open ? null : 'true', tabindex: '-1',
      'data-cell': `gaps|${d.date}`, 'data-r': '0', 'data-c': String(c),
      onclick: (e) => { if (editable() && count) openGaps(e.currentTarget, d.date); } }, count ? String(count) : '');
  }

  function cellContent(row, cell, day, r, c) {
    const style = cell.color ? tintStyle(cell.color) : null;
    const info = { name: row.name, day: dayLabel(day.date), label: cell.onRequest ? t('grid.onRequestLabel', { label: cell.label }) : cell.label };
    const title = cell.pinned ? t('roster.cellTitlePinned', info) : t('roster.cellTitle', info);
    const inner = h('span.cell-code', { class: style ? 'tinted' : null, style }, cell.code || '·');
    const cls = `cell-btn cell-${cell.kind}${cell.pinned ? ' cell-pinned' : ''}${cell.conflict ? ' cell-hard' : ''}${cell.onRequest ? ' cell-on-request' : ''}`;
    // always focusable for arrow navigation; read-only cells do nothing on Enter or click
    const open = editable();
    return h('button', { type: 'button', class: cls, title, 'aria-label': title, 'aria-haspopup': open ? 'dialog' : null,
      'aria-disabled': open ? null : 'true', tabindex: '-1', 'data-cell': `${row.person.id}|${day.date}`, 'data-r': String(r), 'data-c': String(c),
      onclick: (e) => { if (editable()) openPopover(e.currentTarget, row, cell, day); } }, inner);
  }

  function openPopover(anchor, row, cell, day) {
    const pick = (opt, pinned) => async () => {
      if (cell.kind === 'absence' && !cell.conflict) return;
      if (!editable()) return closePopover();
      // what this page shows in the cell: the server refuses the change when someone else changed it meanwhile
      const stored = state.plan.assignments.find((a) => a.personId === row.person.id && a.date === day.date);
      const expected = cell.conflict ? undefined : { shiftId: stored?.shiftId ?? null, compRest: Boolean(stored?.compRest), pinned: Boolean(stored?.pinned) };
      let res;
      try {
        res = await api.setCell(month, cellRequest(row.person.id, day.date, opt, pinned), expected);
      } catch (e) {
        toast(e.message || String(e), true);
        // someone else changed the cell, started a plan run or closed the month: show what the server has now
        if (['plan.cellConflict', 'plan.solving', 'plan.closed'].includes(e.code)) await resync();
        return;
      }
      const key = `${row.person.id}|${day.date}`;
      await afterSet(res, key);
      // one level of undo: back to the cell as it was, while the cell is still as this change left it
      if (expected) {
        const now = cellRequest(row.person.id, day.date, opt, pinned);
        const left = { shiftId: now.shiftId ?? null, compRest: Boolean(now.compRest), pinned: Boolean(now.pinned) };
        undo.keep(t('roster.cellSaved', { name: row.name, day: dayLabel(day.date) }),
          async () => afterSet(await api.setCell(month, { personId: row.person.id, date: day.date, ...expected }, left), key));
      }
    };
    const title = t('roster.cellDialog', { name: row.name, day: dayLabel(day.date) });
    popover.open(anchor, title, cellChoice({ cell, person: row.person, shifts: dataset.shifts, pick,
      onAbsence: (dataset.absenceTypes ?? []).length > 0 && (() => enterAbsence(anchor, row, day.date)) }));
  }

  /**
   * "Abwesenheit eintragen": the person and the first day from the cell, the last day (up to the month end) and the
   * type asked in a dialog. Fixed duties and fixed entries in the range are named and confirmed first. The
   * absence goes into the period and the person's duties on those days become gaps, in one request; the toast
   * offers to undo it.
   */
  async function enterAbsence(anchor, row, from) {
    closePopover();
    const choice = await askAbsence(row.name, from, monthDates(month).at(-1), dataset.absenceTypes);
    if (!choice || !editable()) return anchor.focus();
    const to = choice.to < from ? from : choice.to;
    const inRange = (x) => x.personId === row.person.id && x.date >= from && x.date <= to;
    const code = (shiftId) => dataset.shifts.find((s) => s.id === shiftId)?.code ?? shiftId;
    const pinned = new Map();
    for (const f of period.fixed ?? []) if (f.shiftId && inRange(f)) pinned.set(f.date, code(f.shiftId));
    for (const a of state.plan.assignments) {
      if (a.pinned && (a.shiftId || a.compRest) && inRange(a)) pinned.set(a.date, a.compRest ? t('grid.compRestCode') : code(a.shiftId));
    }
    const list = [...pinned].sort().map(([date, c]) => `${dayLabel(date)} ${c}`).join(', ');
    if (pinned.size && !confirm(t('absence.confirmFixed', { list }))) return anchor.focus();
    const request = { personId: row.person.id, from, to, typeCode: choice.typeCode, revision: period.revision, confirm: pinned.size > 0 };
    let res;
    try {
      res = await api.enterAbsence(month, request);
    } catch (e) {
      // the server stores all of it or nothing; the page shows what it has
      toast(e.message || String(e), true);
      await reload();
      return;
    }
    await applyChange(res, `${row.person.id}|${from}`);
    const type = dataset.absenceTypes.find((x) => x.code === choice.typeCode);
    undo.keep(t('absence.saved', { name: row.name, type: type?.name ?? choice.typeCode, count: monthDates(month).filter((d) => d >= from && d <= to).length }),
      async () => applyChange(await api.undoAbsence(month, { personId: row.person.id, from, to, revision: res.revision,
        absences: res.absences, fixed: res.fixed, cells: res.cells, planHash: res.planHash }), `${row.person.id}|${from}`));
  }

  /** After an absence or its undo: the new period, plan, state (the plan may be out of date now) and analysis. */
  async function applyChange(res, key) {
    if (disposed) return;
    period = { ...res.period, revision: res.revision };
    const [now, fresh] = await Promise.all([api.planState(month).catch(() => null), api.analysis(month).catch(() => analysis)]);
    if (disposed) return;
    state = now ?? { ...state, plan: res.plan };
    analysis = fresh;
    focusKey = key;
    drawStatus();
    drawTable();
  }

  /** Everything again from the server, after a refused change. */
  async function reload() {
    const [p, s] = await Promise.all([api.period(month), api.planState(month)]).catch(() => [period, state]);
    if (disposed) return;
    period = p;
    state = s;
    analysis = state.plan.assignments.length && !state.solving ? await api.analysis(month).catch(() => null) : null;
    drawStatus();
    drawTable();
  }

  /** The gaps of a day (in the chosen area), each with the list of who could be asked. */
  function openGaps(anchor, date) {
    const gaps = (analysis?.gaps ?? []).filter((g) => (!areaId || g.areaId === areaId) && g.from.slice(0, 10) === date);
    const el = popover.open(anchor, t('roster.gapDialog', { day: dayLabel(date) }), gapsWithCandidates({ api, month, gaps, dataset,
      onSet: (plan, req) => afterSet(plan, `${req.personId}|${req.date}`) }));
    // the names load later: focus the dialog so that Escape works meanwhile
    el.tabIndex = -1;
    el.focus();
  }

  /** A cell was set: new plan and analysis, keyboard focus on that cell. */
  async function afterSet(plan, key) {
    if (disposed) return;
    undo.clear();
    state = { ...state, plan };
    analysis = await api.analysis(month).catch(() => analysis);
    focusKey = key;
    drawStatus();
    drawTable();
  }

  function closePopover() {
    popover.close();
  }

  /** The plan as the server has it now (after a refusal or when the page is shown again); polls while a run goes on. */
  async function resync() {
    const [next, nextPeriod] = await Promise.all([api.planState(month).catch(() => null), api.period(month).catch(() => null)]);
    if (!next || disposed) return;
    if (nextPeriod) period = nextPeriod;
    const wasSolving = state.solving;
    const changed = next.plan.updated !== state.plan.updated || next.plan.status !== state.plan.status || wasSolving !== next.solving;
    state = next;
    if (changed) {
      undo.clear();
      analysis = await api.analysis(month).catch(() => analysis);
    }
    drawStatus();
    if (changed) drawTable();
    if (state.solving && !timer && !polling) timer = setTimeout(poll, POLL_INTERVAL_MS);
  }

  // back in this tab after working elsewhere: someone else may have changed the plan meanwhile
  const onVisible = () => { if (document.visibilityState === 'visible' && !state.solving) resync(); };
  document.addEventListener('visibilitychange', onVisible);

  async function poll() {
    timer = null;
    if (polling || disposed) return;
    polling = true;
    let next;
    try {
      next = await api.planState(month);
      pollFailures = 0;
    } catch (e) {
      // keep polling through short outages, slower each time
      pollFailures++;
      if (pollFailures === 3) toast(t('roster.pollFailed', { message: e.message }), true);
    } finally {
      polling = false;
    }
    if (disposed) return;
    if (!next) {
      timer = setTimeout(poll, POLL_INTERVAL_MS * Math.min(pollFailures + 1, 5));
      return;
    }
    const finished = state.solving && !next.solving;
    const changed = next.plan.updated !== state.plan.updated || next.plan.status !== state.plan.status
      || next.plan.score !== state.plan.score;
    state = next;
    if (finished) {
      analysis = await api.analysis(month).catch(() => null);
      toast(finishedMessage(state));
    }
    drawStatus();
    if (changed || finished) drawTable();
    if (state.solving) timer = setTimeout(poll, POLL_INTERVAL_MS);
  }

  /**
   * "Planen": with duties in the plan, first the question how (default: only the gaps once the plan was printed or
   * exported or the month has begun); without, it plans as it is.
   */
  async function solve() {
    let mode = 'improve';
    if (state.plan.assignments.some((a) => a.shiftId)) {
      // the printed or exported mark as stored now
      const now = await guarded(() => api.planState(month));
      if (!now) return;
      const d = new Date();
      const today = `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
      mode = await askSolveMode(defaultSolveMode({ issued: now.issued, month, today }));
      if (!mode) return btnSolve.focus();
    }
    const body = solveOptions({ seed: seedInput.value, timeLimit: limitInput.value, moveLimit: moveLimitInput.value, mode: mode });
    const res = await guarded(() => api.solve(month, body), t('roster.started'));
    if (res) {
      undo.clear();
      state = res;
      analysis = null;
      drawStatus();
      drawTable();
      clearTimeout(timer);
      timer = setTimeout(poll, POLL_INTERVAL_MS);
    }
  }

  async function stop() {
    await guarded(() => api.stop(month), t('roster.stopping'));
    clearTimeout(timer);
    timer = setTimeout(poll, 0);
  }

  async function pinAll() {
    const plan = await guarded(() => api.pin(month), t('roster.pinnedAll'));
    if (plan) {
      undo.clear();
      state = { ...state, plan };
      drawTable();
    }
  }

  async function unpin() {
    const plan = await guarded(() => api.unpin(month), t('roster.unpinned'));
    if (plan) {
      undo.clear();
      state = { ...state, plan };
      drawTable();
    }
  }

  const stopPrintTheme = lightThemeWhilePrinting(() => {
    print.querySelector('.print-header')?.replaceChildren(printHeader(title, state.plan.status));
    // a printed plan is out: "Planen" then suggests to fill gaps only
    if (canEdit && state.plan.assignments.length) api.markIssued(month).catch(() => {});
  });
  drawTable();
  drawStatus();
  if (state.solving) timer = setTimeout(poll, POLL_INTERVAL_MS);
  return () => {
    disposed = true;
    document.removeEventListener('visibilitychange', onVisible);
    undo.clear();
    stopPrintTheme();
    sticky.stop();
    clearTimeout(timer);
    timer = null;
    closePopover();
  };
}

/**
 * Request body for POST .../solve from the form values and the mode ('improve': from the stored plan, 'gaps': only
 * fill the gaps, 'fresh': start again with the pins only); empty fields are left to the server's defaults.
 */
export function solveOptions({ seed = '', timeLimit = '', moveLimit = '', mode = 'improve' }) {
  const body = {};
  if (timeLimit !== '' && Number(timeLimit) > 0) body.timeLimitSeconds = Number(timeLimit);
  if (seed !== '') body.seed = Number(seed);
  if (moveLimit !== '' && Number(moveLimit) > 0) body.moveLimit = Number(moveLimit);
  if (mode === 'fresh') body.coldStart = true;
  if (mode === 'gaps') body.gapsOnly = true;
  return body;
}

/** A modal dialog; resolves with the button's value or null when it was closed otherwise. */
function modal(title, content, confirmLabel, value) {
  const go = h('button.btn.btn-primary', { type: 'button' }, confirmLabel);
  const dialog = h('dialog.dialog', { 'aria-labelledby': 'modal-title' }, h('h2', { id: 'modal-title' }, title), content,
    h('div.toolbar', {}, go, h('button.btn.btn-secondary', { type: 'button', onclick: () => dialog.close() }, t('common.cancel'))));
  return new Promise((resolve) => {
    let result = null;
    go.addEventListener('click', () => { result = value(dialog); dialog.close(); });
    dialog.addEventListener('close', () => {
      dialog.remove();
      resolve(result);
    });
    document.body.append(dialog);
    dialog.showModal();
  });
}

/** The question of "Planen" for a plan with duties: 'gaps', 'improve' or 'fresh', null when cancelled. */
function askSolveMode(preset) {
  const modes = [['gaps', t('roster.mode.gaps'), t('roster.mode.gapsHint')], ['improve', t('roster.mode.improve'), t('roster.mode.improveHint')],
    ['fresh', t('roster.mode.fresh'), t('roster.mode.freshHint')]];
  return modal(t('roster.mode.title'), [
    h('div.with-info', {}, h('span.muted', {}, t('roster.mode.question')), info(t('help.solve.mode'), t('roster.mode.title'))),
    h('fieldset.solve-modes', {}, h('legend.visually-hidden', {}, t('roster.mode.title')),
      modes.map(([value, label, hint]) => h('label.solve-mode', {},
        h('input', { type: 'radio', name: 'solve-mode', value, checked: value === preset }),
        h('span', {}, h('strong', {}, label), h('br', {}), h('span.muted', {}, hint))))),
    preset === 'gaps' && h('p.muted', {}, t('roster.mode.gapsWhy'))],
  t('roster.solve'), (dialog) => dialog.querySelector('input[name="solve-mode"]:checked')?.value ?? null);
}

/**
 * The dialog of "Abwesenheit eintragen": the last day (from the first to the month end) and the type, by default
 * the type marked as sick note, else the first that is no compensatory rest. Resolves { to, typeCode } or null.
 */
function askAbsence(name, from, monthEnd, types) {
  const preset = types.find((x) => x.sick) ?? types.find((x) => !x.compensatoryRest) ?? types[0];
  const to = h('input', { id: 'absence-to', type: 'date', min: from, max: monthEnd, value: from, required: true });
  const type = h('select', { id: 'absence-type' }, types.map((x) => h('option', { value: x.code, selected: x === preset }, `${x.code} · ${x.name ?? x.code}`)));
  return modal(t('absence.title', { name }), [
    h('p', {}, t('absence.from', { day: dayLabel(from) })),
    h('div.field', {}, h('label', { for: 'absence-to' }, t('absence.to')), to),
    h('div.field', {}, h('label', { for: 'absence-type' }, t('absence.type')), type),
    h('p.muted', {}, t('absence.hint'))],
  t('absence.save'), () => ({ to: !to.value ? from : to.value > monthEnd ? monthEnd : to.value, typeCode: type.value }));
}

function legend(dataset, canEdit) {
  return h('div.legend', { 'aria-label': t('roster.legend') },
    h('span', {}, h('span.swatch.weekend', {}), t('roster.legend.weekend')),
    h('span', {}, h('span.swatch.holiday', {}), t('roster.legend.holiday')),
    h('span', {}, h('span.cell-code.pinned', {}, 'A1'), ' ', t('roster.legend.pinned')),
    h('span', {}, h('span.cell-code.comp-rest', {}, t('grid.compRestCode')), ' ', t('grid.compRest')),
    h('span', {}, h('span.cell-code.strong.hard', {}, 'K/A1'), ' ', t('roster.legend.conflict')),
    canEdit && h('span', {}, h('span.cell-code.on-request', {}, 'A1'), ' ', t('roster.legend.onRequest')),
    !canEdit && h('span', {}, h('span.cell-code.strong.absence.outlined', {}, NEUTRAL_ABSENCE), ` ${t('grid.absent')}`),
    // viewers see every absence as "ABW": the absence types only for planners
    canEdit && (dataset.absenceTypes ?? []).filter((type) => !type.compensatoryRest).map((type) =>
      h('span', {}, h('span.cell-code.strong.absence.tinted', { style: tintStyle(type.color) }, type.code), ` ${type.name}`)));
}
