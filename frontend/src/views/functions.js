// Plan nach Funktion: functions (a shift of an area) x days of the month, one row per position, a row of gaps per area.
import { tintStyle } from '../lib/colors.js';
import { dayLabel, monthLabel } from '../lib/dates.js';
import { append, guarded, h } from '../lib/dom.js';
import { NAME_MODES, buildFunctionRows, gapLine, personLabel, printParts } from '../lib/functions-model.js';
import { cellRequest, cellsEditable } from '../lib/grid-model.js';
import { printHeader } from '../lib/print.js';
import { needsRulesForCategories, onRequestTest } from '../lib/restrictions.js';
import { t } from '../lib/texts.js';
import { gapsWithCandidates } from './candidate-list.js';
import { cellChoice, cellName, createPopover, dayClass, dayHeader, legendBox, lightThemeWhilePrinting, rovingGrid, stickyHeights } from './grid-shared.js';
import { printItem } from './plan-output.js';

const NAME_LABELS = { short: t('functions.names.short'), full: t('functions.names.full') };
/** Lines of gaps a cell of the "offen" row shows on screen; more are summarised (print shows them all). */
const GAP_LINES = 3;

export async function render(root, ctx) {
  const { api, month, canEdit } = ctx;
  const printOnOpen = sessionStorage.getItem('print-on-open') === 'funktionen';
  if (printOnOpen) sessionStorage.removeItem('print-on-open');
  const [dataset, period, initialState] = await Promise.all([ctx.dataset(), api.period(month), api.planState(month)]);
  let state = initialState;
  let analysis = state.plan.assignments.length && !state.solving ? await api.analysis(month).catch(() => null) : null;
  let focusKey = null;
  let disposed = false;
  const popover = createPopover('.cell-btn, .legend-button');
  /** Same as the roster: planners, no solve running, month not closed. */
  const editable = () => cellsEditable({ canEdit, solving: state.solving, closed: state.plan.status === 'CLOSED' });
  const rules = needsRulesForCategories(dataset) ? await api.rules().catch(() => null) : null;
  const onRequest = onRequestTest(dataset.restrictions, dataset.shifts, rules);
  const title = t('functions.title', { month: monthLabel(month) });
  const table = h('div.roster-wrap', {});
  const nav = rovingGrid(table);
  const print = h('div.print-only', {});
  // per viewer: short names or full names in the cells
  let nameMode = 'short';
  try { nameMode = NAME_MODES.includes(localStorage.getItem('functions-names')) ? localStorage.getItem('functions-names') : 'short'; } catch { /* no storage */ }
  const nameSelect = h('select', { id: 'fn-names', onchange: (e) => {
    nameMode = e.target.value;
    try { localStorage.setItem('functions-names', nameMode); } catch { /* no storage */ }
    draw();
  } }, NAME_MODES.map((m) => h('option', { value: m, selected: m === nameMode }, NAME_LABELS[m])));

  root.classList.add('function-view', 'print-view');
  append(root, [
    h('h1', {}, title),
    !dataset.people.length && h('p.alert', {}, canEdit ? [t('common.noMasterdata'), ' ', h('a', { href: '#/plan' }, t('common.toEmptyStart'))] : t('common.noMasterdataReadonly')),
    dataset.people.length > 0 && !state.plan.assignments.length && h('p.alert', {}, t('common.noPlan')),
    state.solving && h('p.alert', {}, t('roster.lockedWhileSolving')),
    state.plan.status === 'CLOSED' && h('p.alert', {}, canEdit ? t('roster.closedHint') : t('common.closedReadonly')),
    h('div.toolbar', {}, h('div.field', {}, h('label', { for: 'fn-names' }, t('functions.names')), nameSelect), h('span.spacer', {}),
      legendBox(legend(canEdit), popover),
      canEdit ? h('a.btn.btn-secondary', { href: '#/ausgeben' }, t('nav.group.output')) : printItem()),
    table,
    print,
  ]);

  /**
   * On screen each area is a row group with its "offen" row right below the area name; the area at the top of the
   * grid keeps both under the day header (class stuck). Only that one: sticky rows of earlier areas would stay
   * stuck too, and a taller "offen" row would show below a shorter one.
   */
  function stickArea() {
    const el = table.querySelector('table');
    if (!el) return;
    const line = table.getBoundingClientRect().top + table.clientTop + el.tHead.getBoundingClientRect().height + 1;
    const bodies = [...el.tBodies];
    const current = bodies.findLast((b) => b.getBoundingClientRect().top <= line) ?? bodies[0];
    for (const b of bodies) b.classList.toggle('stuck', b === current);
  }
  const sticky = stickyHeights(stickArea);
  table.addEventListener('scroll', stickArea, { passive: true });

  function draw() {
    const active = document.activeElement?.dataset?.cell ?? null;
    popover.close();
    const model = buildFunctionRows({ dataset, period, plan: state.plan, month, gaps: analysis?.gaps ?? [], onRequest });
    // print keeps the model's order (the "offen" row last in its area); the screen moves it up to the area name
    const areas = [];
    for (const row of model.rows) {
      if (row.type === 'group') areas.push([row]);
      else if (row.type === 'gaps') areas.at(-1).splice(1, 0, row);
      else areas.at(-1).push(row);
    }
    let r = 0;
    const bodies = areas.map((rows) => h('tbody', {}, rows.map((row) => (row.type === 'group'
      ? h('tr.group', {}, h('th', { colspan: model.days.length + 1, scope: 'colgroup' }, row.area.name))
      : row.type === 'gaps' ? gapRow(row, r++, model.days) : positionRow(row, r++, model.days)))));
    const tableEl = h('table.roster.functions', { class: nameMode === 'full' ? 'full-names' : null, role: 'grid', 'aria-readonly': editable() ? null : 'true' },
      h('caption.visually-hidden', {}, title),
      h('thead', {}, h('tr', {}, h('th.person', { scope: 'col' }, t('functions.function')), model.days.map(dayHeader))),
      bodies);
    table.replaceChildren(tableEl);
    sticky.watch(tableEl);
    stickArea();
    const key = focusKey ?? active;
    focusKey = null;
    nav.restore(key);
    print.replaceChildren(h('p.print-header', {}, printHeader(title, state.plan.status)), legend(canEdit),
      ...printParts(model.days).map((days) => printTable(model, days)));
  }

  function rowHeader(row) {
    const s = row.shift;
    return h('th.person', { scope: 'row' },
      h('span.cell-code', s.color ? { class: 'tinted', style: tintStyle(s.color) } : { class: 'outlined' }, s.code), ' ', s.name,
      ' ', h('span.meta', {}, t('functions.position', { n: row.index + 1 })));
  }

  function gapRowHeader() {
    return h('th.person.gap-row', { scope: 'row' }, t('functions.gapsRow'));
  }

  /** The gaps of an area, one cell per day: each gap of the day on its own line. */
  function gapLines(c) {
    return c.gaps.map((g) => h('span.cell-code', {}, t('functions.gapLine', gapLine(g))));
  }

  /** On screen at most GAP_LINES lines, the rest summarised: the sticky row stays low (the title names every gap). */
  function shortGapLines(c) {
    if (c.gaps.length <= GAP_LINES) return gapLines(c);
    return [...gapLines(c).slice(0, GAP_LINES - 1), h('span.cell-code', {}, t('functions.gapMore', { count: c.gaps.length - GAP_LINES + 1 }))];
  }

  function gapRow(row, r, days) {
    return h('tr.gap-row', { 'data-row': String(r) }, gapRowHeader(),
      row.cells.map((c, i) => h('td.cell', { class: dayClass(days[i]) }, gapButton(row, c, days[i], r, i))));
  }

  function gapButton(row, c, day, r, col) {
    const open = editable() && c.kind === 'gaps';
    const info = { area: row.area.name, day: dayLabel(day.date) };
    const label = c.kind === 'gaps'
      ? t('functions.gapTitle', { ...info, gaps: c.gaps.map((g) => t('functions.gapLine', gapLine(g))).join(', ') })
      : t('functions.gapsEmptyTitle', info);
    // always focusable for arrow navigation; read-only cells do nothing on Enter or click
    return h('button', { type: 'button', class: `cell-btn${c.kind === 'gaps' ? ' gap-marker' : ' cell-free'}`, title: label, 'aria-label': label,
      'aria-haspopup': open ? 'dialog' : null, 'aria-disabled': open ? null : 'true', tabindex: '-1',
      'data-cell': `gaps|${row.area.id}|${day.date}`, 'data-r': String(r), 'data-c': String(col),
      onclick: (e) => { if (open && editable()) openGap(e.currentTarget, row.area, c, day); } },
    // the spaces keep the lines apart where they are read or spoken as one text
    c.kind === 'gaps' ? shortGapLines(c).flatMap((line) => [line, ' ']) : '');
  }

  function positionRow(row, r, days) {
    return h('tr', { 'data-row': String(r) }, rowHeader(row),
      row.cells.map((c, i) => h('td.cell', { class: dayClass(days[i]) }, cellButton(row, c, days[i], r, i))));
  }

  function cellButton(row, c, day, r, col) {
    const open = editable() && c.kind === 'person';
    const shift = row.shift;
    let label;
    let cls = 'cell-btn';
    let inner = '';
    let shown = ''; // the short name in the cell, when it shows that
    if (c.kind === 'person') {
      const cell = c.cell;
      const info = { name: c.name, day: dayLabel(day.date), label: cell.onRequest ? t('grid.onRequestLabel', { label: cell.label }) : cell.label };
      label = cell.pinned ? t('roster.cellTitlePinned', info) : t('roster.cellTitle', info);
      cls += `${cell.pinned ? ' cell-pinned' : ''}${cell.conflict ? ' cell-hard' : ''}${cell.onRequest ? ' cell-on-request' : ''}`;
      inner = h('span.cell-code', shift.color ? { class: 'tinted', style: tintStyle(shift.color) } : {}, personLabel(c.person, c.name, nameMode));
      if (inner.textContent !== c.name) shown = inner.textContent;
    } else {
      label = t('functions.emptyTitle', { shift: shift.name, day: dayLabel(day.date) });
      cls += ' cell-free';
    }
    // always focusable for arrow navigation; read-only cells do nothing on Enter or click
    return h('button', { type: 'button', class: cls, title: label, 'aria-label': cellName(label, shown), 'aria-haspopup': open ? 'dialog' : null,
      'aria-disabled': open ? null : 'true', tabindex: '-1', 'data-cell': `${shift.id}|${row.index}|${day.date}`,
      'data-r': String(r), 'data-c': String(col),
      onclick: (e) => {
        if (editable() && c.kind === 'person') openCell(e.currentTarget, c, day);
      } }, inner);
  }

  /** The same choice as in the roster for the person's cell. */
  function openCell(anchor, c, day) {
    const { cell, person } = c;
    const pick = (opt, pinned) => async () => {
      if (cell.kind === 'absence' && !cell.conflict) return;
      if (!editable()) return popover.close();
      const res = await guarded(() => api.setCell(month, cellRequest(person.id, day.date, opt, pinned)));
      if (res) await afterSet(res, anchor.dataset.cell);
    };
    popover.open(anchor, t('roster.cellDialog', { name: c.name, day: dayLabel(day.date) }),
      cellChoice({ cell, person, shifts: dataset.shifts, pick }));
  }

  /** The gaps of a day, each with who could be asked. */
  function openGap(anchor, area, c, day) {
    const el = popover.open(anchor, t('functions.gapDialog', { area: area.name, day: dayLabel(day.date) }),
      gapsWithCandidates({ api, month, gaps: c.gaps, dataset, onSet: (plan) => afterSet(plan, anchor.dataset.cell) }));
    // the names load later: focus the dialog so that Escape works meanwhile
    el.tabIndex = -1;
    el.focus();
  }

  /** A duty was set: new plan and analysis, keyboard focus back on the position that was clicked. */
  async function afterSet(plan, key) {
    if (disposed) return;
    state = { ...state, plan };
    analysis = await api.analysis(month).catch(() => analysis);
    focusKey = key;
    draw();
  }

  /** Plain table of some days for print (no buttons). */
  function printTable(model, days) {
    const from = model.days.indexOf(days[0]);
    const text = (c) => (c.kind === 'person'
      ? h('span.cell-code', { class: [c.cell.pinned && 'pinned', c.cell.conflict && 'hard', c.cell.onRequest && 'on-request'].filter(Boolean).join(' ') },
        personLabel(c.person, c.name, nameMode))
      : c.kind === 'gaps' ? gapLines(c) : '');
    return h('table.roster.functions-print', {},
      h('caption', {}, `${title}, ${t('functions.printPart', { from: days[0].day, to: days.at(-1).day })}`),
      h('thead', {}, h('tr', {}, h('th.person', { scope: 'col' }, t('functions.function')), days.map(dayHeader))),
      h('tbody', {}, model.rows.map((row) => (row.type === 'group'
        ? h('tr.group', {}, h('th', { colspan: days.length + 1, scope: 'colgroup' }, row.area.name))
        : h(row.type === 'gaps' ? 'tr.gap-row' : 'tr', {}, row.type === 'gaps' ? gapRowHeader() : rowHeader(row), days.map((d, i) => {
          const c = row.cells[from + i];
          return h('td.cell', { class: `${dayClass(d)}${c.kind === 'gaps' ? ' gap-marker' : ''}` }, text(c));
        }))))));
  }

  const stopPrintTheme = lightThemeWhilePrinting(() => {
    print.querySelector('.print-header')?.replaceChildren(printHeader(title, state.plan.status));
    // a printed plan is out: "Planen" then suggests to fill gaps only
    if (canEdit && state.plan.assignments.length) api.markIssued(month).catch(() => {});
  });
  draw();
  requestAnimationFrame(() => {
    if (!disposed && root.isConnected && printOnOpen) window.print();
  });
  return () => {
    disposed = true;
    popover.close();
    stopPrintTheme();
    sticky.stop();
  };
}

function legend(canEdit) {
  return h('div.legend', { role: 'group', 'aria-label': t('roster.legend') },
    h('span', {}, h('span.swatch.weekend', {}), t('roster.legend.weekend')),
    h('span', {}, h('span.swatch.holiday', {}), t('roster.legend.holiday')),
    h('span', {}, h('span.cell-code.pinned', {}, 'ABC'), ' ', t('roster.legend.pinned')),
    h('span', {}, h('span.cell-code.strong.hard', {}, 'ABC'), ' ', t('roster.legend.conflict')),
    canEdit && h('span', {}, h('span.cell-code.on-request', {}, 'ABC'), ' ', t('roster.legend.onRequest')),
    h('span.gap-marker', {}, h('span.cell-code', {}, t('functions.gapLine', { count: 1, from: '07:00', to: '19:00' })), ' ', t('functions.legend.missing')));
}
