// "Wünsche ansehen" on the Dienstplan: all wishes of the month in one list with what the plan did with each and why
// not. Only reading; a row shows its cell in the plan. Wishes are entered under Eingaben.
import { dayLabel, monthLabel } from '../lib/dates.js';
import { h } from '../lib/dom.js';
import { personName } from '../lib/grid-model.js';
import { t } from '../lib/texts.js';
import { metOfCounted, overviewRows, wishPeople, wishResults } from '../lib/wish-result.js';
import { restrictionKindTest } from '../lib/restrictions.js';

/**
 * Opens the dialog. state is the plan state of the page ({ plan, solving, stale }), limit the wishes counted per
 * person, rules for the categories of shifts without one, person the person filter to start with; onJump(personId, date) runs after the dialog closed by "Im Plan
 * zeigen". Returns a function that closes the dialog without a jump (the page is left), with isOpen() and person() for
 * opening it again with a newer state.
 */
export function openWishOverview({ month, dataset, period, state, limit, rules = null, onJump, person = '' }) {
  const people = new Map(dataset.people.map((p) => [p.id, p]));
  const shifts = new Map(dataset.shifts.map((s) => [s.id, s]));
  const nameOf = (id) => (people.has(id) ? personName(people.get(id)) : id);
  const shiftLabel = (id) => `${shifts.get(id)?.code ?? id} ${shifts.get(id)?.name ?? ''}`.trim();
  // results only for a plan that is there and not being planned right now (as on Eingaben)
  const withResults = state.plan.assignments.length > 0 && !state.solving;
  const results = withResults
    ? wishResults({ wishes: period.wishes, assignments: state.plan.assignments, absences: period.absences, fixed: period.fixed, limit,
      restricted: restrictionKindTest(dataset.restrictions, dataset.shifts, rules) })
    : period.wishes.map((wish) => ({ wish, status: null }));
  const wishText = (w) => (w.kind === 'OFF' ? t('inputs.wish.off') : w.kind === 'DUTY' ? t('inputs.wish.duty')
    : w.kind === 'SHIFT' ? t('inputs.wishText.shift', { shift: shiftLabel(w.shiftId) })
      : w.kind === 'NOT_SHIFT' ? t('inputs.wishText.notShift', { shift: shiftLabel(w.shiftId) }) : w.kind);
  const resultCell = (r) => {
    if (r.status === 'met') return h('span.wish-met', {}, t('inputs.result.met'));
    const planned = r.planned ? shiftLabel(r.planned) : t('inputs.result.free');
    const reason = r.reason === 'limit' ? t('inputs.result.limit', { limit }) : r.reason === 'fixed' ? t('inputs.result.fixed')
      : r.reason === 'absent' ? t('inputs.result.absent') : r.reason === 'never' ? t('inputs.result.never')
      : r.reason === 'onRequest' ? t('inputs.result.onRequest') : t('inputs.result.other', { planned });
    return [h('strong.wish-unmet', {}, r.status === 'uncounted' ? t('inputs.result.uncounted') : t('inputs.result.unmet')), h('div.muted', {}, reason)];
  };

  let jumpTo = null;
  const toInputs = h('a', { href: '#/eingaben', onclick: () => dialog.close() }, t('nav.inputs'));
  const summary = h('p', { 'data-wish-summary': '' });
  const list = h('div.wish-overview-list', {});
  const filter = h('select', { id: 'wish-overview-person', onchange: draw },
    h('option', { value: '' }, t('wishOverview.allPeople', { count: period.wishes.length })),
    wishPeople(period.wishes, nameOf).map((p) => h('option', { value: p.id }, t('wishOverview.person', { name: p.name, count: p.count }))));
  const close = h('button.btn.btn-secondary', { type: 'button', onclick: () => dialog.close() }, t('wishOverview.close'));
  const dialog = h('dialog.dialog.wish-overview', { 'aria-labelledby': 'wish-overview-title' },
    h('h2', { id: 'wish-overview-title' }, t('wishOverview.title', { month: monthLabel(month) })),
    h('p.muted', {}, t('wishOverview.intro'), ' ', toInputs, '.'),
    !period.wishes.length ? h('p', {}, t('wishOverview.none'))
      : [!withResults && h('p.alert', {}, state.solving ? t('wishOverview.solving') : t('wishOverview.noPlan')),
        withResults && state.stale && h('p.alert', {}, t('inputs.result.stale')),
        h('div.toolbar', {}, h('div.field', {}, h('label', { for: 'wish-overview-person' }, t('wishOverview.filter')), filter)),
        withResults && summary, list],
    h('div.toolbar', {}, close));

  function draw() {
    const rows = overviewRows(results, nameOf, filter.value);
    const { met, total } = metOfCounted(rows);
    summary.textContent = t('inputs.result.summary', { met, total });
    list.replaceChildren(h('table.data', {},
      h('thead', {}, h('tr', {}, h('th', { scope: 'col' }, t('inputs.person')), h('th', { scope: 'col' }, t('inputs.date')),
        h('th', { scope: 'col' }, t('inputs.col.wish')), withResults && h('th', { scope: 'col' }, t('inputs.result.title')), h('th', {}, ''))),
      h('tbody', {}, rows.map((r) => h('tr', { 'data-wish': `${r.wish.personId}|${r.wish.date}` },
        h('td', {}, nameOf(r.wish.personId)), h('td.day', {}, dayLabel(r.wish.date)), h('td', {}, wishText(r.wish)),
        withResults && h('td', {}, resultCell(r)),
        h('td.row-actions', {}, h('button.btn-link', { type: 'button',
          'aria-label': t('wishOverview.showLabel', { name: nameOf(r.wish.personId), day: dayLabel(r.wish.date) }),
          onclick: () => { jumpTo = r.wish; dialog.close(); } }, t('wishOverview.show'))))))));
  }

  dialog.addEventListener('close', () => {
    dialog.remove();
    if (jumpTo) onJump(jumpTo.personId, jumpTo.date);
  });
  if (filter.querySelector(`option[value="${CSS.escape(person)}"]`)) filter.value = person;
  if (period.wishes.length) draw();
  document.body.append(dialog);
  dialog.showModal();
  (period.wishes.length ? filter : close).focus();
  const closeIt = () => {
    jumpTo = null;
    if (dialog.open) dialog.close();
  };
  closeIt.isOpen = () => dialog.open;
  closeIt.person = () => filter.value;
  return closeIt;
}
