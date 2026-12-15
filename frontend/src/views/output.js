// Print, export and close the selected month.
import { monthLabel } from '../lib/dates.js';
import { h } from '../lib/dom.js';
import { t } from '../lib/texts.js';
import { closeMonth, exportItems } from './plan-output.js';

export async function render(container, ctx) {
  const { api, month } = ctx;
  const state = await api.planState(month);
  let view = 'plan';
  const exports = exportItems(api, month, state.solving);
  for (const button of exports) button.classList.add('btn', 'btn-secondary');
  const closeButton = h('button.btn.btn-secondary', { type: 'button', disabled: state.solving,
    onclick: () => closeMonth(ctx) }, t('months.close'));
  // opened while a planning runs: asked again until it has ended, then export and closing unlock
  let timer = null;
  const poll = async () => {
    const now = await api.planState(month).catch(() => null);
    if (now && !now.solving) {
      for (const button of [...exports, closeButton]) button.disabled = false;
    } else {
      timer = setTimeout(poll, 2000);
    }
  };
  if (state.solving) timer = setTimeout(poll, 2000);
  container.append(
    h('h1', {}, t('output.title', { month: monthLabel(month) })),
    h('section', { 'aria-labelledby': 'output-print' },
      h('h2', { id: 'output-print' }, t('print.button')),
      h('fieldset', {}, h('legend', {}, t('output.view')),
        [['plan', 'nav.tab.people'], ['funktionen', 'nav.tab.functions']].map(([path, label]) =>
          h('label.check-inline', {}, h('input', { type: 'radio', name: 'print-view', value: path,
            checked: path === view, onchange: () => { view = path; } }), ' ', t(label)))),
      h('button.btn.btn-secondary', { type: 'button', 'data-print': '', title: t('print.buttonHelp'), onclick: () => {
        sessionStorage.setItem('print-on-open', view);
        location.hash = `#/${view}`;
      } }, t('print.button'))),
    h('section', { 'aria-labelledby': 'output-export' },
      h('h2', { id: 'output-export' }, t('output.exports')),
      h('div.toolbar', {}, exports)),
    h('section', { 'aria-labelledby': 'output-close' },
      h('h2', { id: 'output-close' }, t('import.finalize')),
      state.plan.status === 'CLOSED'
        ? h('p', {}, t('output.closed'), ' ', h('a', { href: '#/monate' }, t('output.months')), '.')
        : closeButton));
  return () => clearTimeout(timer);
}
