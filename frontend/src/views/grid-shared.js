// Pieces shared by the roster and the function view: day header, popover shell, cell choices, keyboard navigation,
// legend box, sticky rows.
import { tintStyle } from '../lib/colors.js';
import { WEEKDAY_SHORT } from '../lib/dates.js';
import { h } from '../lib/dom.js';
import { cellOptions } from '../lib/grid-model.js';
import { moveCell } from '../lib/grid-nav.js';
import { t } from '../lib/texts.js';

export const dayClass = (d) => [d.weekend && 'weekend', d.holiday && 'holiday'].filter(Boolean).join(' ');

/**
 * The name of a cell for screen readers and voice control: what its tooltip says, with the text shown in it, which a
 * spoken command names.
 */
export const cellName = (title, shown) => (shown ? t('grid.cellName', { title, text: shown }) : title);

/** Column header of a day: weekday, day of month and, on a holiday, its name. */
export function dayHeader(d) {
  return h('th', { scope: 'col', class: dayClass(d), title: d.holiday ?? '' },
    WEEKDAY_SHORT[d.weekday - 1], h('br', {}), String(d.day),
    // holiday also as text, not only as colour
    d.holiday && [h('span.holiday-tag', { 'aria-hidden': 'true' }, t('roster.holidayShort')),
      h('span.visually-hidden', {}, t('roster.holidayName', { name: d.holiday }))]);
}

/**
 * One popover at a time below an anchor: a dialog with a heading, focus kept inside, Escape returns to the anchor.
 * A click outside closes it, except on elements matching keepOpen (they open their own popover).
 */
export function createPopover(keepOpen) {
  let el = null;
  let trigger = null;
  let resize = null;

  function onDocClick(e) {
    if (el && !el.contains(e.target) && !e.target.closest(keepOpen)) close();
  }

  function close() {
    resize?.disconnect();
    resize = null;
    trigger?.setAttribute('aria-expanded', 'false');
    trigger = null;
    el?.remove();
    el = null;
    document.removeEventListener('click', onDocClick, true);
    window.removeEventListener('hashchange', close);
  }

  function open(anchor, title, content, className = '') {
    close();
    trigger = anchor;
    trigger.setAttribute('aria-expanded', 'true');
    el = h('div.popover', { role: 'dialog', 'aria-label': title, tabindex: -1, class: className }, h('h3', {}, title), content,
      h('button.btn-icon.popover-close', { type: 'button', 'aria-label': t('common.close'), onclick: () => { close(); anchor.focus(); } }, '×'));
    const popover = el;
    popover.addEventListener('keydown', (e) => {
      if (e.key === 'Escape') {
        close();
        anchor.focus();
      } else if (e.key === 'Tab' || ((e.key === 'ArrowDown' || e.key === 'ArrowUp') && e.target.tagName === 'BUTTON')) {
        // Tab includes the close button; arrows cycle through the choices.
        const items = [...popover.querySelectorAll('button:not([disabled]), a[href], input:not([disabled]), select:not([disabled]), [tabindex="0"]')]
          .filter((item) => e.key === 'Tab' || !item.classList.contains('popover-close'));
        if (!items.length) return;
        const i = items.indexOf(document.activeElement);
        const back = e.key === 'ArrowUp' || (e.key === 'Tab' && e.shiftKey);
        const next = back ? (i <= 0 ? items.length - 1 : i - 1) : (i + 1) % items.length;
        e.preventDefault();
        items[next].focus();
      }
    });
    document.body.append(popover);
    function position() {
      if (!popover.isConnected) return;
      const r = anchor.getBoundingClientRect();
      const left = Math.min(r.left + window.scrollX, window.scrollX + document.documentElement.clientWidth - popover.offsetWidth - 8);
      popover.style.left = `${Math.max(8, left)}px`;
      // Below the anchor, above it when there is more room; otherwise scroll the popover into view.
      const below = r.bottom + 4 + popover.offsetHeight <= window.innerHeight;
      const above = !below && r.top - 4 - popover.offsetHeight >= 0;
      popover.style.top = `${(above ? r.top - 4 - popover.offsetHeight : r.bottom + 4) + window.scrollY}px`;
      if (!below && !above) popover.scrollIntoView({ block: 'nearest' });
    }
    position();
    // Candidate lists load after opening and can change both dimensions.
    resize = new ResizeObserver(position);
    resize.observe(popover);
    (popover.querySelector('button[aria-current="true"]') ?? popover.querySelector('button'))?.focus();
    document.addEventListener('click', onDocClick, true);
    window.addEventListener('hashchange', close);
    return popover;
  }

  return { open, close, isOpen: () => el != null };
}

/**
 * Content of the cell popover: a conflict offers to remove the duty, an absence only explains, otherwise the shifts of
 * the person's areas, free and compensatory rest, fixing or unfixing and, with onSwap and onAbsence (the Dienstplan),
 * "Tauschen …" and "Abwesenheit eintragen …"; a duty on a resting shift stays or goes, it is not swapped.
 * pick(option, pinned) returns the click handler.
 */
export function cellChoice({ cell, person, shifts, pick, onAbsence = null, onSwap = null }) {
  const current = { shiftId: cell.shiftId, compRest: cell.kind === 'compRest' };
  const resting = shifts.find((s) => s.id === cell.shiftId && s.resting);
  return cell.conflict
    ? [h('p.alert.alert-error', {}, t('roster.conflict', { label: cell.label })),
      h('button.btn.btn-primary.btn-small', { type: 'button', onclick: pick({ shiftId: null, compRest: false }, false) }, t('roster.removeDuty')),
      cell.fixedInPeriod ? h('p.muted', {}, t('roster.conflictFixed')) : cell.pinned && h('p.muted', {}, t('roster.conflictPinned'))]
    : cell.kind === 'absence'
    ? [h('p', {}, t('roster.absence', { label: cell.label })), h('p.muted', {}, t('roster.absenceHint'))]
    : [
      h('ul', {}, cellOptions(person, shifts).map((o) => {
        const isCurrent = o.shiftId === current.shiftId && o.compRest === current.compRest;
        return h('li', {}, h('button', { type: 'button', 'aria-current': isCurrent ? 'true' : 'false', onclick: pick(o, true) },
          h('span.cell-code', o.color ? { class: 'tinted', style: tintStyle(o.color) } : { class: 'outlined' }, o.code || '·'),
          o.label));
      })),
      resting && h('p.muted', {}, t('roster.restingCell', { code: resting.code })),
      cell.fixedInPeriod
        ? h('p.muted', {}, t('roster.fixedFromInputs'))
        : [h('button.btn.btn-secondary.btn-small', { type: 'button', onclick: pick(current, !cell.pinned) }, cell.pinned ? t('roster.unpinCell') : t('roster.pinCell')),
          !cell.pinned && h('p.muted', {}, t('roster.pinHint'))],
      onSwap && !resting && h('button.btn.btn-secondary.btn-small', { type: 'button', onclick: onSwap }, t('swap.open')),
      onAbsence && h('button.btn.btn-secondary.btn-small', { type: 'button', onclick: onAbsence }, t('absence.open')),
    ];
}

/**
 * Keyboard navigation in a grid of [data-cell] elements with data-r and data-c inside tr[data-row]: arrow keys and
 * Home/End/PageUp/PageDown move, one cell is in the tab order (roving tabindex).
 */
export function rovingGrid(container) {
  let rovingKey = null; // the one cell in the tab order
  container.addEventListener('focusin', (e) => {
    const cell = e.target.closest?.('[data-cell]');
    if (!cell || cell.dataset.cell === rovingKey) return;
    for (const c of container.querySelectorAll('[data-cell][tabindex="0"]')) c.tabIndex = -1;
    cell.tabIndex = 0;
    rovingKey = cell.dataset.cell;
  });
  container.addEventListener('keydown', (e) => {
    const cell = e.target.closest?.('[data-cell]');
    if (!cell) return;
    const rows = container.querySelectorAll('tr[data-row]').length;
    const cols = container.querySelector('tr[data-row]')?.querySelectorAll('[data-cell]').length ?? 0;
    const next = moveCell({ row: Number(cell.dataset.r), col: Number(cell.dataset.c) }, e.key,
      { rows, cols, ctrl: e.ctrlKey || e.metaKey });
    if (!next) return;
    e.preventDefault();
    container.querySelector(`[data-r="${next.row}"][data-c="${next.col}"]`)?.focus();
  });
  return {
    /** After a redraw: one tab stop, the last used cell, else the first; keyboard focus on the cell with this key. */
    restore(key) {
      const cells = container.querySelectorAll('[data-cell]');
      const roving = (rovingKey && container.querySelector(`[data-cell="${CSS.escape(rovingKey)}"]`)) || cells[0];
      if (roving) roving.tabIndex = 0;
      if (key) container.querySelector(`[data-cell="${CSS.escape(key)}"]`)?.focus();
    },
  };
}

/** The screen legend is a transient popover shared with the view's other popovers. */
export function legendBox(legend, popover) {
  return h('button.btn.btn-secondary.legend-button', { type: 'button', 'aria-haspopup': 'dialog', 'aria-expanded': 'false', onclick: (e) => {
    if (e.currentTarget.getAttribute('aria-expanded') === 'true') return popover.close();
    popover.open(e.currentTarget, t('roster.legend'), legend, 'legend-popover');
  } }, t('roster.legend'));
}

/**
 * Rows that stick below the day header need its height, and below a group row that one's too: kept as the CSS
 * variables --head-h and --group-h of the table, with --gap-h (the highest gap row) and --person-w (the sticky column)
 * for the room a focused cell keeps from them, also when the layout changes (the view is attached after the first
 * draw, fonts load later). onMeasure runs after each measurement. watch(table) after every redraw, stop() at the end.
 */
export function stickyHeights(onMeasure = () => {}) {
  let table = null;
  const observer = new ResizeObserver(() => {
    if (!table?.isConnected) return;
    table.style.setProperty('--head-h', `${table.tHead.getBoundingClientRect().height}px`);
    const group = table.querySelector('tbody tr.group');
    if (group) table.style.setProperty('--group-h', `${group.getBoundingClientRect().height}px`);
    table.style.setProperty('--gap-h', `${Math.max(0, ...[...table.querySelectorAll('tr.gap-row')].map((r) => r.getBoundingClientRect().height))}px`);
    table.style.setProperty('--person-w', `${table.tHead.querySelector('th.person').getBoundingClientRect().width}px`);
    onMeasure();
  });
  return {
    watch(el) {
      observer.disconnect();
      table = el;
      observer.observe(el.tHead);
    },
    stop: () => observer.disconnect(),
  };
}

/**
 * Prints on white paper: the light theme while the print dialog is open; `refresh` runs before every print (for
 * example the print date of the header line). Returns the function that removes it.
 */
export function lightThemeWhilePrinting(refresh = () => {}) {
  let theme = null;
  const before = () => {
    refresh();
    theme = document.documentElement.dataset.theme;
    document.documentElement.dataset.theme = 'light';
  };
  const after = () => { if (theme) document.documentElement.dataset.theme = theme; };
  window.addEventListener('beforeprint', before);
  window.addEventListener('afterprint', after);
  return () => {
    window.removeEventListener('beforeprint', before);
    window.removeEventListener('afterprint', after);
  };
}
