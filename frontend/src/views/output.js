// Print, export and close the selected month.
import { monthLabel } from '../lib/dates.js';
import { h, toast } from '../lib/dom.js';
import { printFilter } from '../lib/print.js';
import { t } from '../lib/texts.js';
import { closeMonth, exportItems } from './plan-output.js';

const POLL_INTERVAL_MS = 2000;
const REFRESH_INTERVAL_MS = 10000;
const IDLE_MS = 15 * 60 * 1000;

export async function render(container, ctx) {
  const { api, month } = ctx;
  const state = await api.planState(month);
  // a month without a planning period cannot be closed, as on Monate (a month missing from the list has none)
  const months = await api.months().catch(() => null);
  const hasPeriod = months ? Boolean(months.find((m) => m.month === month)?.hasPeriod) : true;
  const dataset = await ctx.dataset();
  let view = 'plan';
  // the area and search of the Dienstplan stay for its print: said here, with a way to drop them
  const filterNote = h('p', { id: 'output-filter' });
  const drawFilter = () => {
    const area = dataset.areas.find((a) => a.id === sessionStorage.getItem('roster-area'))?.name;
    const filter = view === 'plan' ? printFilter({ area, search: sessionStorage.getItem('roster-search') ?? '' }) : '';
    filterNote.hidden = !filter;
    filterNote.replaceChildren(...(filter ? [t('output.filtered', { filter }), ' ',
      h('button.btn.btn-secondary.btn-small', { type: 'button', onclick: () => {
        sessionStorage.setItem('roster-area', '');
        sessionStorage.setItem('roster-search', '');
        drawFilter();
      } }, t('output.filterClear'))] : []));
  };
  drawFilter();
  let solving = state.solving;
  let closing = false; // the closing dialog is loading or open: a second click opens no second one
  const exports = exportItems(api, month, solving);
  for (const button of exports) button.classList.add('btn', 'btn-secondary');
  const closeButton = h('button.btn.btn-secondary', { type: 'button', onclick: async () => {
    if (closing) return;
    closing = true;
    sync();
    try {
      await closeMonth(ctx);
    } finally {
      closing = false;
      sync();
      // the dialog gave the focus back to the button while it was locked
      if (closeButton.isConnected && document.activeElement === document.body) closeButton.focus();
    }
  } }, t('months.close'));
  function sync() {
    for (const button of exports) button.disabled = solving;
    closeButton.disabled = solving || closing || !hasPeriod;
  }
  sync();
  // asked again and again whether a planning runs: export and closing lock while one does, also one started later;
  // as on the Dienstplan not while the tab is hidden and not after 15 minutes without input (the login can then end),
  // again at once when shown or on input; a failed answer is asked again later, slower each time
  let timer = null;
  let asking = false;
  let left = false;
  let failures = 0;
  let lastInput = Date.now();
  const schedule = () => {
    clearTimeout(timer);
    timer = null;
    if (left || asking || document.visibilityState !== 'visible' || Date.now() - lastInput >= IDLE_MS) return;
    timer = setTimeout(poll, (solving ? POLL_INTERVAL_MS : REFRESH_INTERVAL_MS) * Math.min(failures + 1, 5));
  };
  const poll = async () => {
    timer = null;
    asking = true;
    let now = null;
    try {
      now = await api.planState(month);
      failures = 0;
    } catch (e) {
      failures++;
      if (failures === 3 && !left) toast(t('roster.pollFailed', { message: e.message }), true);
    }
    asking = false;
    if (left) return;
    if (now) {
      solving = now.solving;
      sync();
    }
    schedule();
  };
  // back after a pause (shown again, or input after the idle time): ask at once
  const resume = () => {
    if (!timer && !asking && !left && document.visibilityState === 'visible') poll();
  };
  const onVisible = () => (document.visibilityState === 'visible' ? resume() : schedule());
  const onInput = () => {
    lastInput = Date.now();
    resume();
  };
  document.addEventListener('visibilitychange', onVisible);
  for (const type of ['keydown', 'pointerdown', 'wheel']) document.addEventListener(type, onInput, { capture: true, passive: true });
  schedule();
  container.append(
    h('h1', {}, t('output.title', { month: monthLabel(month) })),
    h('section.output-part', { 'aria-labelledby': 'output-print' },
      h('h2', { id: 'output-print' }, t('print.button')),
      h('fieldset', {}, h('legend', {}, t('output.view')),
        [['plan', 'nav.tab.people'], ['funktionen', 'nav.tab.functions']].map(([path, label]) =>
          h('label.check-inline', {}, h('input', { type: 'radio', name: 'print-view', value: path,
            checked: path === view, onchange: () => { view = path; drawFilter(); } }), ' ', t(label)))),
      filterNote,
      h('button.btn.btn-secondary', { type: 'button', 'data-print': '', title: t('print.buttonHelp'), onclick: () => {
        sessionStorage.setItem('print-on-open', view);
        location.hash = `#/${view}`;
      } }, t('print.button'))),
    h('section.output-part', { 'aria-labelledby': 'output-export' },
      h('h2', { id: 'output-export' }, t('output.exports')),
      h('div.toolbar', {}, exports)),
    h('section.output-part', { 'aria-labelledby': 'output-close' },
      h('h2', { id: 'output-close' }, t('import.finalize')),
      state.plan.status === 'CLOSED'
        ? h('p', {}, t('output.closed'), ' ', h('a', { href: '#/monate' }, t('output.months')), '.')
        : closeButton));
  return () => {
    left = true;
    clearTimeout(timer);
    document.removeEventListener('visibilitychange', onVisible);
    for (const type of ['keydown', 'pointerdown', 'wheel']) document.removeEventListener(type, onInput, { capture: true });
  };
}
