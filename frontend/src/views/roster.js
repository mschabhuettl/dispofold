// Dienstplan: people x days of the month, cell editing, absences from a cell, solving with progress polling.
import { demandFigures, scoreFigures } from '../lib/api.js';
import { hitText, shiftCodes } from '../lib/codes.js';
import { tintStyle } from '../lib/colors.js';
import { addMonths, dayLabel, monthDates, monthLabel } from '../lib/dates.js';
import { isDemo, planMoveLimit } from '../lib/demo.js';
import { append, ask, fmt, guarded, h, toast } from '../lib/dom.js';
import { hitEffect } from '../lib/explain.js';
import { NAME_MODES, gapColumn, gapInMonth, personLabel, printParts } from '../lib/functions-model.js';
import { NEUTRAL_ABSENCE, buildGrid, cellRequest, cellSavedText, cellsEditable, personName, protectedMarks, withOnRequestHits } from '../lib/grid-model.js';
import { areasWithoutDemand, defaultSolveMode, finishedMessage, hasDuties, openDuties, planHeadline, planStatusWord, stopReasonText } from '../lib/plan-status.js';
import { info } from '../lib/info.js';
import { menuButton } from '../lib/menu.js';
import { KEY as PLANNING_VALUES, browserStorage, planningList, readValues, resetValues, startedText } from '../lib/planning-values.js';
import { printFilter, printHeader } from '../lib/print.js';
import { plannedShifts, restingLines } from '../lib/resting.js';
import { needsRulesForCategories, onRequestTest } from '../lib/restrictions.js';
import { swapProblem } from '../lib/swap.js';
import { t } from '../lib/texts.js';
import { createUndo } from '../lib/undo.js';
import { gapsWithCandidates } from './candidate-list.js';
import { cellChoice, cellName, createPopover, dayClass, dayHeader, legendBox, lightThemeWhilePrinting, rovingGrid, stickyHeights } from './grid-shared.js';
import { printItem } from './plan-output.js';
import { emptyStart } from './empty-start.js';
import { openWishOverview } from './wish-overview.js';

const POLL_INTERVAL_MS = 2000;
// while the page is visible: the month as the server has it now and then, so that changes of other planners show
const REFRESH_INTERVAL_MS = 30000;
// not after this long without input on the page: the requests would keep the login alive (it ends after inactivity)
const REFRESH_IDLE_MS = 15 * 60 * 1000;
const NAME_LABELS = { short: t('functions.names.short'), full: t('functions.names.full') };

export async function render(root, ctx, params = []) {
  const { api, month, canEdit } = ctx;
  const printOnOpen = sessionStorage.getItem('print-on-open') === 'plan';
  if (printOnOpen) sessionStorage.removeItem('print-on-open');
  const [dataset, initialPeriod, initialState] = await Promise.all([ctx.dataset(), api.period(month), api.planState(month)]);
  let period = initialPeriod;
  let state = initialState;
  let analysis = state.plan.assignments.length && !state.solving ? await analyze().catch(() => null) : null;
  // a month planned before its predecessor is closed: the predecessor's figures count only after its closing
  const earlier = canEdit && !initialState.plan.assignments.length
    ? (await api.months().catch(() => null))?.find((m) => m.month === addMonths(month, -1) && m.status && m.status !== 'EMPTY' && m.status !== 'CLOSED') : null;
  const storedArea = sessionStorage.getItem('roster-area');
  let areaId = dataset.areas.some((a) => a.id === storedArea) ? storedArea : '';
  // the search stays for the session like the area, so a print from Ausgeben shows the same rows
  let search = sessionStorage.getItem('roster-search') ?? '';
  // the header line of the print, with the area and search that hide rows
  const header = (planStatus) => printHeader(title, planStatus, undefined,
    printFilter({ area: dataset.areas.find((a) => a.id === areaId)?.name, search }));
  let timer = null;
  let demoRun = false; // the running planning was started here with the moves of the demo data
  let refreshTimer = null;
  const popover = createPopover('.cell-btn, .gap-btn, .legend-button');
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
  const btnSolve = h('button.btn.btn-primary', { type: 'button', onclick: solve }, t('roster.solve'));
  const btnStop = h('button.btn.btn-secondary', { type: 'button', onclick: stop }, t('roster.stop'));
  const btnUnpin = h('button', { type: 'button', onclick: unpin }, t('roster.unpinAll'));
  const btnPin = h('button', { type: 'button', onclick: pinAll }, t('roster.pinAll'));
  // the menu Plan: its actions, and while they are off the reason
  const planMenu = menuButton(t('roster.planMenu'), 'plan-menu', () => [btnPin, btnUnpin, btnPin.disabled
    && h('p.muted', {}, state.solving ? t('roster.planMenu.solving') : closed() ? t('roster.closedHint') : t('roster.planMenu.noPlan'))]);
  // after the line of the planning values: Planen, or the menu while Planen is off
  // the keyboard goes from Planen to Stopp: a key still held down from Planen must not stop the run
  btnStop.addEventListener('keydown', (e) => { if (e.repeat) e.preventDefault(); });
  const focusPlan = () => (btnSolve.disabled ? planMenu.querySelector('button') : btnSolve).focus();
  // the planning values of this browser (Für Fachleute → Planung): named whenever one differs from the default, with
  // the way back to the defaults right there
  const planningLine = h('div', { id: 'planning-values' });
  const drawPlanningLine = () => {
    const list = planningList(readValues(browserStorage()));
    // drawn again (a change in another tab): the focus on its link or button stays there
    const focused = planningLine.contains(document.activeElement) ? document.activeElement.id : null;
    planningLine.replaceChildren(list ? h('p.alert.alert-warn', { role: 'note' }, t('roster.planningValues.active', { list }), ' ', ctx.desktop ? t('roster.planningValues.untilReset') : t('roster.planningValues.untilLogout'), ' ',
      h('a', { href: '#/fachleute/planung', id: 'planning-values-change' }, t('roster.planningValues.change')), ' ',
      h('button.btn.btn-secondary', { type: 'button', id: 'planning-values-reset', onclick: () => {
        resetValues(browserStorage());
        drawPlanningLine();
        focusPlan();
        toast(t('roster.planningValues.resetDone'));
      } }, t('planning.reset'))) : '');
    if (focused) { const again = document.getElementById(focused); if (again) again.focus(); else focusPlan(); }
  };
  drawPlanningLine();
  // the duties of an open month on resting shifts: a hint, no violation; drawn anew only when they changed
  const restingHint = h('div', {});
  let restingShown = '';
  const drawResting = () => {
    const lines = restingLines(state, dataset);
    if (JSON.stringify(lines) === restingShown) return;
    restingShown = JSON.stringify(lines);
    const open = restingHint.querySelector('details')?.open ?? false;
    restingHint.replaceChildren(lines ? h('div.alert.alert-warn', { role: 'note', id: 'resting-duties' },
      lines.shifts.length > 1 ? t('roster.restingMany', { shifts: lines.shifts.join(', ') }) : t('roster.resting', { shifts: lines.shifts[0] }), ' ', t('roster.restingFresh'),
      h('details', { open }, h('summary', {}, t('roster.restingShow', { count: lines.count })), h('ul', {}, lines.people.map((line) => h('li', {}, line))))) : '');
  };
  // changed in another tab of this browser (Für Fachleute → Planung): the line follows
  const onStorage = (e) => { if (e.key === PLANNING_VALUES || e.key === null) drawPlanningLine(); };
  if (canEdit) addEventListener('storage', onStorage);
  // a link to the first conflict cell, else the first gap of the shown rows: the grid may have to scroll sideways
  const jump = h('div.jump-first', {});
  const sticky = stickyHeights();
  // help buttons of the status line, made once: it is drawn again every few seconds while solving, an open help
  // and the focus on its button stay
  const helps = {};
  const help = (key, label) => (helps[key] ??= info(t(key), label));
  // one level of undo for an absence entered in a cell; any other change of the plan forgets it
  const undo = createUndo({ reload });
  // "Tauschen": the first cell { person, name, date, key } while the second one is picked; the bar says what to do
  let swapFrom = null;
  let swapAsking = false;
  // counts every change of the page's plan state; a refresh that started before one is dropped
  let version = 0;
  const swapBar = h('div.swap-bar', { role: 'status' });
  // closes an open "Wünsche ansehen" without a jump; the dialog hangs on the body and would outlive the page
  let closeWishes = null;

  root.classList.add('roster-view', 'print-view');
  append(root, [
    h('h1', {}, title),
    h('div.toolbar', {},
      h('div.field', {}, h('label', { for: 'area' }, t('roster.area')),
        h('select', { id: 'area', onchange: (e) => { areaId = e.target.value; sessionStorage.setItem('roster-area', areaId); drawTable(); } },
          h('option', { value: '' }, t('roster.allAreas')),
          dataset.areas.map((a) => h('option', { value: a.id, selected: a.id === areaId }, a.name)))),
      h('div.field', {}, h('label', { for: 'search' }, t('roster.search')),
        h('input', { id: 'search', type: 'search', value: search, placeholder: t('roster.searchPlaceholder'),
          oninput: (e) => { search = e.target.value; sessionStorage.setItem('roster-search', search); drawTable(); } })),
      h('div.field', {}, h('label', { for: 'roster-names' }, t('functions.names')),
        h('select', { id: 'roster-names', onchange: (e) => {
          nameMode = e.target.value;
          try { localStorage.setItem('roster-names', nameMode); } catch { /* no storage */ }
          drawTable();
        } }, NAME_MODES.map((m) => h('option', { value: m, selected: m === nameMode }, NAME_LABELS[m])))),
      h('span.spacer', {}),
      dataset.people.length > 0 && legendBox(legend(dataset, canEdit), popover),
      // all wishes of the month with their result, for planners (viewers get no wishes)
      canEdit && h('button.btn.btn-secondary', { type: 'button', id: 'wish-overview-open', onclick: () => openWishes() }, t('roster.wishes')),
      canEdit ? h('a.btn.btn-secondary', { href: '#/ausgeben' }, t('nav.group.output')) : printItem()),
    canEdit && h('div.toolbar.plan-actions', {},
      h('div.btn-row', {}, btnSolve, btnStop),
      // fixing the whole plan or loosening it: plan work, in a menu next to Planen
      h('div.btn-row', {}, planMenu, info(t('help.plan.pinAll'), t('roster.pinAll')))),
    canEdit && [planningLine, restingHint],
    // without data: what to do first (planners), and no empty grid
    !dataset.people.length && (canEdit ? emptyStart(ctx) : h('p.alert', {}, t('common.noMasterdataReadonly'))),
    status,
    dataset.people.length > 0 && [jump, swapBar, table],
    print,
  ]);

  function drawStatus() {
    drawResting();
    const plan = state.plan;
    // while solving there is no analysis: the medium score holds both figures exactly
    const figures = demandFigures(analysis) ?? scoreFigures(plan.score);
    const hard = state.solving ? state.hardViolations : (analysis?.hardViolations ?? state.hardViolations);
    const headline = planHeadline({ solving: state.solving, seconds: Math.round(state.elapsedMillis / 1000),
      improvedSeconds: state.improvedMillis ? Math.round(state.improvedMillis / 1000) : null,
      planned: plan.assignments.length > 0, hard, open: state.solving || !analysis?.gaps ? null : openDuties(analysis.gaps, plannedShifts(dataset, closed())),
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
        h('span', {}, t('roster.statusLabel'), ' ', h('strong', {}, plan.assignments.length || state.solving || closed() ? planStatusWord(plan.status) : t('roster.status.noPlan')),
          help('help.plan.status', t('roster.statusLabel'))),
        stopReasonText(plan) && h('span.stop-reason', {}, stopReasonText(plan)),
        plan.status === 'FAILED' && h('span.badge.badge-hard', {}, t('roster.failed')),
        !state.solving && state.timeLimitReached && h('span.badge.badge-warn', { title: t('roster.timeLimitHelp') }, t('roster.timeLimitReached')),
        state.previousUnknownShifts > 0 && h('span.badge.badge-warn', { title: t('roster.previousUnknownHelp') }, t('roster.previousUnknown', { count: state.previousUnknownShifts })),
        state.previousIntoProtectedDay?.length > 0 && h('span.badge.badge-warn', {
          title: t('roster.previousProtectedHelp', { list: state.previousIntoProtectedDay.map((d) => {
            const p = dataset.people.find((x) => x.id === d.personId);
            return `${p ? personName(p) : d.personId} (${dayLabel(d.date)}, ${d.shiftId})`;
          }).join('; ') }),
        }, t('roster.previousProtected', { count: state.previousIntoProtectedDay.length })),
        canEdit && !state.solving && analysis && h('a', { href: '#/pruefen' }, t('roster.toCheck')),
        canEdit && state.solving && h('span', {}, t('roster.lockedWhileSolving')),
        demoRun && state.solving && h('span', {}, t('roster.demoSolving')),
        closed() && h('span', {}, canEdit ? t('roster.closedHint') : t('common.closedReadonly')),
        // the plan no longer matches its inputs or the previous month: plan again; the reasons behind a help button,
        // reached by keyboard and read by screen readers (kept per text, so an open help survives a redraw)
        staleReasons.length > 0 && [h('span.badge.badge-warn', {}, t('closeMonth.stale')),
          helps[`stale ${staleReasons.join(' ')}`] ??= info(staleReasons.join(' '), t('closeMonth.stale'))]),
    ]);
    if (earlier && !plan.assignments.length) status.append(h('p.muted', {}, t('roster.previousOpen', { previous: monthLabel(earlier.month) })));
    if (focused?.isConnected && document.activeElement !== focused) focused.focus();
    if (canEdit) {
      const at = document.activeElement;
      btnSolve.disabled = state.solving || closed() || !dataset.people.length;
      btnStop.disabled = !state.solving;
      // a button switched off loses the keyboard: Planen gives it to Stopp, Stopp back to Planen
      if (at === btnSolve && btnSolve.disabled) btnStop.focus();
      else if (at === btnStop && btnStop.disabled) btnSolve.focus();
      btnUnpin.disabled = state.solving || closed() || !plan.assignments.length;
      btnPin.disabled = btnUnpin.disabled;
    }
    print.querySelector('.print-header')?.replaceChildren(header(plan.status));
  }

  function drawTable() {
    const active = document.activeElement?.dataset?.cell ?? null;
    if (!legendOpen()) closePopover();
    const marks = protectedMarks(analysis?.protectedHits, state.previousIntoProtectedDay, month);
    const grid = buildGrid({ dataset, period, plan: state.plan, month, areaId: areaId || null, search, marks,
      onRequest: withOnRequestHits(onRequest, canEdit ? analysis?.onRequestHits : null) });
    const gapDays = new Map();
    for (const g of analysis?.gaps ?? []) {
      if (areaId && g.areaId !== areaId) continue;
      const d = gapColumn(g, grid.days.at(-1).date);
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
    if (swapFrom && !editable()) cancelSwap(false);
    const tableEl = h('table.roster', { role: 'grid', 'aria-readonly': editable() ? null : 'true' }, h('caption.visually-hidden', {}, title),
      h('thead', {}, head), h('tbody', {}, body));
    table.replaceChildren(tableEl);
    sticky.watch(tableEl);
    drawJump(grid, gapDays);
    print.replaceChildren(h('p.print-header', {}, header(state.plan.status)), legend(dataset, canEdit),
      ...printParts(grid.days).map((days) => printTable(grid, days, gapDays)));
    // one tab stop: the last used cell, else the first; keep keyboard focus on the same cell after a redraw
    const key = focusKey ?? active;
    focusKey = null;
    nav.restore(key);
  }

  /**
   * The analysis with the hits of duties into a protected day and of duties only by hand, whose cells the grid marks
   * (it has only totals per rule).
   */
  async function analyze() {
    const a = await api.analysis(month);
    const into = a.constraints?.find((c) => c.id === 'dutyIntoProtectedDay');
    a.protectedHits = into?.matches ? (await api.hits(month, 'dutyIntoProtectedDay').catch(() => null))?.dutyIntoProtectedDay ?? [] : [];
    const byHand = a.constraints?.find((c) => c.id === 'onRequest');
    a.onRequestHits = byHand?.matches ? (await api.hits(month, 'onRequest').catch(() => null))?.onRequest ?? [] : [];
    return a;
  }

  /** The link to the first conflict cell of the shown rows, else to the first day with a gap; none without either. */
  function drawJump(grid, gapDays) {
    let key = null;
    for (const row of grid.rows) {
      const i = row.cells.findIndex((c) => c.conflict || c.intoProtected);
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

  /**
   * "Wünsche ansehen": the counted wishes per person and the categories of shifts without one come from the rules,
   * which the page may not have loaded.
   */
  async function openWishes(person = '') {
    const loaded = rules ?? await guarded(() => api.rules());
    const limit = loaded?.maxWishesPerPerson;
    if (limit == null || disposed) return;
    closeWishes = openWishOverview({ month, dataset, period, state, limit, rules: loaded, onJump: showCell, person });
  }

  /** A cell into view with the keyboard on it; an area or search that hides its row is cleared first. */
  function showCell(personId, date) {
    const key = `${personId}|${date}`;
    const find = () => table.querySelector(`[data-cell="${CSS.escape(key)}"]`);
    if (!find() && (areaId || search)) {
      areaId = '';
      search = '';
      sessionStorage.setItem('roster-area', '');
      sessionStorage.setItem('roster-search', '');
      root.querySelector('#area').value = '';
      root.querySelector('#search').value = '';
      drawTable();
    }
    const cell = find();
    if (!cell) return toast(t('roster.wishNoRow'), true);
    cell.scrollIntoView({ block: 'center', inline: 'center' });
    cell.focus({ preventScroll: true });
    return undefined;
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
            cell.pinned && 'pinned', (cell.conflict || cell.intoProtected) && 'strong hard', cell.onRequest && 'on-request'].filter(Boolean).join(' ');
          // a free day that was pinned keeps its frame, as on screen
          return h('td.cell', { class: dayClass(d) },
            cell.code || cell.pinned || cell.intoProtected ? h('span.cell-code', { class: cls || null, style }, cell.code || '·') : '');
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
      onclick: (e) => { if (editable() && count && !swapFrom) openGaps(e.currentTarget, d.date); } }, count ? String(count) : '');
  }

  function cellContent(row, cell, day, r, c) {
    const style = cell.color ? tintStyle(cell.color) : null;
    const info = { name: row.name, day: dayLabel(day.date), label: cell.onRequest ? t('grid.onRequestLabel', { label: cell.label }) : cell.label };
    const base = cell.pinned ? t('roster.cellTitlePinned', info) : t('roster.cellTitle', info);
    const title = cell.intoProtected === 'duty' ? t('roster.cellIntoProtected', { title: base })
      : cell.intoProtected === 'previous' ? t('roster.cellPreviousProtected', { title: base }) : base;
    const inner = h('span.cell-code', { class: style ? 'tinted' : null, style }, cell.code || '·');
    const key = `${row.person.id}|${day.date}`;
    const cls = `cell-btn cell-${cell.kind}${cell.pinned ? ' cell-pinned' : ''}${cell.conflict || cell.intoProtected ? ' cell-hard' : ''}${cell.onRequest ? ' cell-on-request' : ''}${swapFrom?.key === key ? ' cell-swap-source' : ''}`;
    // always focusable for arrow navigation; read-only cells do nothing on Enter or click
    const open = editable();
    return h('button', { type: 'button', class: cls, title, 'aria-label': cellName(title, cell.code), 'aria-haspopup': open ? 'dialog' : null,
      'aria-disabled': open ? null : 'true', tabindex: '-1', 'data-cell': key, 'data-r': String(r), 'data-c': String(c),
      onclick: (e) => {
        if (!editable()) return;
        if (swapFrom) pickSwap(row, day);
        else openPopover(e.currentTarget, row, cell, day);
      } }, inner);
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
        const saved = cellSavedText(expected, left, row.name, dayLabel(day.date));
        // a duty on a resting shift cannot come back: no undo that the server would refuse
        if (left.shiftId !== expected.shiftId && dataset.shifts.some((s) => s.id === expected.shiftId && s.resting)) return toast(saved);
        undo.keep(saved,
          async () => afterSet(await api.setCell(month, { personId: row.person.id, date: day.date, ...expected }, left), key));
      }
    };
    const title = t('roster.cellDialog', { name: row.name, day: dayLabel(day.date) });
    popover.open(anchor, title, cellChoice({ cell, person: row.person, shifts: dataset.shifts, pick,
      onSwap: (cell.kind === 'shift' || cell.kind === 'free') && !cell.fixedInPeriod && (() => startSwap(anchor, row, cell, day)),
      onAbsence: (dataset.absenceTypes ?? []).length > 0 && (() => enterAbsence(anchor, row, day.date)) }));
  }

  /** "Tauschen …" in a cell: this cell is the first one; the next cell picked (click or Enter) is the other one. */
  function startSwap(anchor, row, cell, day) {
    closePopover();
    swapFrom = { person: row.person, name: row.name, date: day.date, key: `${row.person.id}|${day.date}` };
    swapBar.replaceChildren(h('p.alert', {}, t('swap.picking', { name: row.name, day: dayLabel(day.date), label: cell.label }), ' ',
      h('button.btn.btn-secondary.btn-small', { type: 'button', onclick: () => cancelSwap() }, t('swap.cancel'))));
    anchor.classList.add('cell-swap-source');
    anchor.focus();
  }

  /** Ends picking the second cell; with focus, the keyboard goes back to the first cell. */
  function cancelSwap(focus = true) {
    if (!swapFrom) return;
    const key = swapFrom.key;
    swapFrom = null;
    swapBar.replaceChildren();
    for (const el of table.querySelectorAll('.cell-swap-source')) el.classList.remove('cell-swap-source');
    if (focus) table.querySelector(`[data-cell="${CSS.escape(key)}"]`)?.focus();
  }

  // Escape while picking the second cell ends the swap (dialogs and popovers handle their own Escape)
  root.addEventListener('keydown', (e) => {
    if (e.key === 'Escape' && swapFrom) {
      e.preventDefault();
      cancelSwap();
    }
  });
  // Ctrl+Z in the grid takes back the last change, as "Rückgängig" in its message does
  table.addEventListener('keydown', (e) => {
    if (e.key.toLowerCase() === 'z' && (e.ctrlKey || e.metaKey) && !e.shiftKey && !e.altKey && undo.pending()) {
      e.preventDefault();
      undo.run();
    }
  });

  /**
   * The second cell of a swap: what cannot be swapped is said at once; otherwise the dialog shows what changes for
   * both (cells, hours, rule hits that come or go) and "Tauschen" stores it in one step, which one undo takes back.
   */
  async function pickSwap(row, day) {
    const from = swapFrom;
    const key = `${row.person.id}|${day.date}`;
    if (swapAsking) return;
    if (key === from.key) return cancelSwap();
    const full = buildGrid({ dataset, period, plan: state.plan, month });
    const rows = new Map(full.rows.map((x) => [x.person.id, x]));
    const column = new Map(full.days.map((d, i) => [d.date, i]));
    const nameOf = (personId) => rows.get(personId)?.name ?? personId;
    const problem = swapProblem({ person: from.person, date: from.date }, { person: row.person, date: day.date }, {
      cellAt: (personId, date) => rows.get(personId).cells[column.get(date)], name: (p) => nameOf(p.id), day: dayLabel, shifts: dataset.shifts });
    if (problem) return toast(problem, true);
    swapAsking = true;
    try {
      await swap(from, row, day, key, nameOf);
    } finally {
      swapAsking = false;
    }
  }

  /** Preview, dialog and the swap itself, then the undo; a refusal shows the server's reason and its current plan. */
  async function swap(from, row, day, key, nameOf) {
    // what this page shows in both cells: the server refuses when someone else changed one meanwhile
    const seen = (personId, date) => {
      const a = state.plan.assignments.find((x) => x.personId === personId && x.date === date);
      return { shiftId: a?.shiftId ?? null, compRest: Boolean(a?.compRest), pinned: Boolean(a?.pinned) };
    };
    const body = { a: { personId: from.person.id, date: from.date, expected: seen(from.person.id, from.date) },
      b: { personId: row.person.id, date: day.date, expected: seen(row.person.id, day.date) } };
    // on two days the cells that get the other duty change too: also as this page shows them
    if (from.date !== day.date) {
      body.a.expectedOther = seen(from.person.id, day.date);
      body.b.expectedOther = seen(row.person.id, from.date);
    }
    let res;
    try {
      const preview = await api.swapPreview(month, body);
      if (disposed || swapFrom !== from) return;
      if (!await askSwap(preview, nameOf)) return cancelSwap();
      res = await api.swap(month, body);
    } catch (e) {
      cancelSwap(false);
      toast(e.message || String(e), true);
      // someone else changed a cell, started a plan run or closed the month: show what the server has now
      await resync();
      return;
    }
    cancelSwap(false);
    await afterSet(res.plan, key);
    undo.keep(t('swap.saved', { a: from.name, b: row.name }),
      async () => afterSet(await api.swapUndo(month, { before: res.before, after: res.after }), key));
  }

  /** The dialog of a swap: per person the changed cells, the hours against the goal and the rule hits; true: swap. */
  function askSwap(preview, nameOf) {
    const shiftCode = (c) => (c.shiftId ? dataset.shifts.find((s) => s.id === c.shiftId)?.code ?? c.shiftId : c.compRest ? t('grid.compRestCode') : t('grid.free'));
    const hours = (s) => fmt.num(s.plannedHours + s.creditedHours, 1);
    const byLevel = (x, y) => ['HARD', 'MEDIUM', 'SOFT'].indexOf(x.level) - ['HARD', 'MEDIUM', 'SOFT'].indexOf(y.level);
    const hitItem = (x) => h('li', { class: x.level === 'HARD' ? 'text-danger' : null },
      h('strong', {}, hitEffect(x)), x.date ? ` ${dayLabel(x.date)}` : '', ': ', hitText(x, areaName, shiftCodes(dataset), month));
    return modal(t('swap.title'), [h('p.muted', {}, t('swap.intro')), h('div.swap-preview', {}, preview.people.map((p) => [
      h('h3', {}, nameOf(p.personId)),
      h('ul.swap-cells', {}, preview.before.map((b, i) => [b, preview.after[i]]).filter(([b]) => b.personId === p.personId)
        .map(([b, a]) => h('li', {}, t('swap.cell', { day: dayLabel(b.date), from: shiftCode(b), to: shiftCode(a) })))),
      h('p', {}, t('swap.hours', { before: hours(p.before), after: hours(p.after), goal: fmt.num(p.after.goalHours ?? p.after.targetHours, 1) })),
      p.added.length ? [h('p', {}, t('swap.added')), h('ul.swap-hits', {}, [...p.added].sort(byLevel).map(hitItem))] : h('p.muted', {}, t('swap.noAdded')),
      p.removed.length > 0 && [h('p', {}, t('swap.removed')), h('ul.swap-hits', {}, p.removed.map(hitItem))],
    ]))], t('swap.confirm'), () => true);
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
    // made before the question: a plan changed by someone else while it is open is refused by the server
    const request = { personId: row.person.id, from, to, typeCode: choice.typeCode, revision: period.revision, confirm: pinned.size > 0 };
    if (pinned.size && !await ask(t('absence.confirmFixed', { list }))) return anchor.focus();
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
    const [now, fresh] = await Promise.all([api.planState(month).catch(() => null), analyze().catch(() => analysis)]);
    if (disposed) return;
    version++;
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
    version++;
    state = s;
    analysis = state.plan.assignments.length && !state.solving ? await analyze().catch(() => null) : null;
    drawStatus();
    drawTable();
  }

  /** The gaps of a day (in the chosen area), each with the list of who could be asked. */
  function openGaps(anchor, date) {
    const last = monthDates(month).at(-1);
    const gaps = (analysis?.gaps ?? []).filter((g) => (!areaId || g.areaId === areaId) && gapColumn(g, last) === date).map((g) => gapInMonth(g, last));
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
    version++;
    state = { ...state, plan };
    // the cells at once: the grid never shows other cells than the page works with while the figures load
    focusKey = key;
    drawTable();
    analysis = await analyze().catch(() => analysis);
    if (disposed) return;
    drawStatus();
    drawTable();
  }

  function closePopover() {
    popover.close();
  }

  /**
   * The plan as the server has it now (after a refusal, when the page is shown again and every REFRESH_INTERVAL_MS);
   * polls while a run goes on.
   */
  async function resync(gentle = false) {
    const started = version;
    const [next, nextPeriod] = await Promise.all([api.planState(month).catch(() => null), api.period(month).catch(() => null)]);
    if (!next || disposed) return;
    const changed = next.plan.updated !== state.plan.updated || next.plan.status !== state.plan.status || state.solving !== next.solving;
    // a change of the previous month moves the mark on the first of the month (the plan of this month stays)
    const previousChanged = JSON.stringify(next.previousIntoProtectedDay ?? []) !== JSON.stringify(state.previousIntoProtectedDay ?? []);
    const fresh = changed ? await analyze().catch(() => analysis) : analysis;
    // gentle (on its own, not after a refusal): not while the planner is in the middle of something
    // a change made here meanwhile is newer than this answer
    if (disposed || version !== started || (gentle && busy())) return;
    if (nextPeriod) period = nextPeriod;
    version++;
    state = next;
    if (changed) {
      undo.clear();
      analysis = fresh;
    }
    drawStatus();
    if (changed || previousChanged) drawTable();
    if (state.solving && !timer && !polling) timer = setTimeout(poll, POLL_INTERVAL_MS);
  }

  /**
   * Something the planner is in the middle of: an open cell popover or dialog, picking the second cell of a swap, or
   * typing in a field. A refresh then waits, so that nothing is closed or redrawn under the planner's hands.
   */
  const legendOpen = () => root.querySelector('.legend-button')?.getAttribute('aria-expanded') === 'true';
  const busy = () => (popover.isOpen() && !legendOpen()) || swapFrom != null || swapAsking || document.querySelector('dialog[open]') != null
    || ['INPUT', 'TEXTAREA', 'SELECT'].includes(document.activeElement?.tagName);

  /** Every REFRESH_INTERVAL_MS while visible and nothing is being solved (polling covers that) or done meanwhile. */
  function scheduleRefresh() {
    clearTimeout(refreshTimer);
    refreshTimer = disposed || document.visibilityState !== 'visible' ? null : setTimeout(refresh, REFRESH_INTERVAL_MS);
  }

  async function refresh() {
    refreshTimer = null;
    if (!state.solving && !timer && !polling && !busy() && Date.now() - lastInput < REFRESH_IDLE_MS) await resync(true);
    scheduleRefresh();
  }

  let lastInput = Date.now();
  const onInput = () => { lastInput = Date.now(); };
  for (const type of ['keydown', 'pointerdown', 'wheel']) document.addEventListener(type, onInput, { capture: true, passive: true });

  // back in this tab after working elsewhere: someone else may have changed the plan meanwhile; hidden: no refresh
  const onVisible = () => {
    if (document.visibilityState === 'visible' && !state.solving && !busy()) resync(true);
    scheduleRefresh();
  };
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
    version++;
    state = next;
    if (finished) {
      analysis = await analyze().catch(() => null);
      toast(finishedMessage(state));
    }
    drawStatus();
    if (changed || finished) drawTable();
    // a list of wishes opened during the run shows the results now, with the same person
    if (finished && closeWishes?.isOpen?.()) {
      const person = closeWishes.person();
      closeWishes();
      await openWishes(person);
    }
    if (state.solving) timer = setTimeout(poll, POLL_INTERVAL_MS);
  }

  /**
   * "Planen": with duties in the plan, first the question how (default: only the gaps once the plan was printed or
   * exported or the month has begun); without, it plans as it is.
   */
  async function solve() {
    let mode = 'improve';
    // the own values of this browser, named in the question and in the line
    const values = readValues(browserStorage());
    drawPlanningLine();
    const asked = hasDuties(state.plan.assignments, dataset.people);
    if (asked) {
      // the printed or exported mark as stored now
      const now = await guarded(() => api.planState(month));
      if (!now) return;
      const d = new Date();
      const today = `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
      mode = await askSolveMode(defaultSolveMode({ issued: now.issued, month, today }), planningList(values));
      if (!mode) return btnSolve.focus();
    }
    // the demo data plan with the moves of "schnell" (lib/demo.js)
    const moveLimit = planMoveLimit(values.moveLimit, dataset, isDemo(dataset) ? await api.rules().catch(() => null) : null);
    const body = solveOptions({ ...values, moveLimit: String(moveLimit), mode: mode });
    demoRun = moveLimit !== values.moveLimit;
    let res;
    try {
      res = await api.solve(month, body, state.plan.updated ?? 'none');
      toast(startedText(values, asked));
    } catch (e) {
      // refused with own values set: the way to them
      const own = Object.values(values).some((v) => v !== '');
      toast(own && e.status === 400 ? `${e.message} ${t('roster.planningValues.refused')}` : e.message || String(e), true);
      // the plan or a run changed meanwhile: read it again, then the planner decides anew
      if (e.status === 409) await resync();
    }
    if (res) {
      undo.clear();
      version++;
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

  /**
   * A pin change with the version of the plan shown; refused (the plan changed or a run started meanwhile), the page
   * reads the state again the way it does after a refused cell: resync also takes up a run that is on.
   */
  async function pinned(action, message) {
    const plan = await guarded(action, message);
    if (!plan) await resync();
    return plan;
  }

  async function pinAll() {
    const plan = await pinned(() => api.pin(month, state.plan.updated ?? 'none'), t('roster.pinnedAll'));
    if (plan) {
      undo.clear();
      version++;
      state = { ...state, plan };
      drawTable();
    }
  }

  async function unpin() {
    // it also empties Rückgängig: asked first
    const seen = state.plan.updated ?? 'none';
    if (!await ask(t('roster.unpinConfirm'))) return;
    const plan = await pinned(() => api.unpin(month, seen), t('roster.unpinned'));
    if (plan) {
      undo.clear();
      version++;
      state = { ...state, plan };
      drawTable();
    }
  }

  const stopPrintTheme = lightThemeWhilePrinting(() => {
    print.querySelector('.print-header')?.replaceChildren(header(state.plan.status));
    // a printed plan is out: "Planen" then suggests to fill gaps only
    if (canEdit && state.plan.assignments.length) api.markIssued(month).catch(() => {});
  });
  drawTable();
  drawStatus();
  requestAnimationFrame(() => {
    if (!disposed && root.isConnected && printOnOpen) window.print();
  });
  // #/plan/<person>/<day> (cellHref): the cell another page links to
  if (params[0] && params[1]) requestAnimationFrame(() => { if (!disposed) showCell(params[0], params[1]); });
  if (state.solving) timer = setTimeout(poll, POLL_INTERVAL_MS);
  scheduleRefresh();
  return () => {
    disposed = true;
    removeEventListener('storage', onStorage);
    document.removeEventListener('visibilitychange', onVisible);
    for (const type of ['keydown', 'pointerdown', 'wheel']) document.removeEventListener(type, onInput, { capture: true });
    undo.clear();
    swapFrom = null;
    stopPrintTheme();
    sticky.stop();
    clearTimeout(timer);
    timer = null;
    clearTimeout(refreshTimer);
    refreshTimer = null;
    closePopover();
    closeWishes?.();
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

/**
 * The question of "Planen" for a plan with duties: 'gaps', 'improve' or 'fresh', null when cancelled; ownValues: the
 * own planning values of this browser ('' none), named as a warning.
 */
function askSolveMode(preset, ownValues) {
  const modes = [['gaps', t('roster.mode.gaps'), t('roster.mode.gapsHint')], ['improve', t('roster.mode.improve'), t('roster.mode.improveHint')],
    ['fresh', t('roster.mode.fresh'), t('roster.mode.freshHint')]];
  return modal(t('roster.mode.title'), [
    h('div.with-info', {}, h('span.muted', {}, t('roster.mode.question')), info(t('help.solve.mode'), t('roster.mode.title'))),
    h('fieldset.solve-modes', {}, h('legend.visually-hidden', {}, t('roster.mode.title')),
      modes.map(([value, label, hint]) => h('label.solve-mode', {},
        h('input', { type: 'radio', name: 'solve-mode', value, checked: value === preset }),
        h('span', {}, h('strong', {}, label), h('br', {}), h('span.muted', {}, hint))))),
    preset === 'gaps' && h('p.muted', {}, t('roster.mode.gapsWhy')),
    ownValues && h('p.alert.alert-warn', { role: 'note' }, t('roster.mode.ownValues', { list: ownValues }))],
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
  return h('div.legend', { role: 'group', 'aria-label': t('roster.legend') },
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
