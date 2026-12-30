// The form "Vorrang" of one area on the master data page: its people with their place in a list (buttons one step up
// and down, a field for the place), how the order counts, and the order the history suggests. Nothing is stored
// before saving; it fills the form only. All of it works with the keyboard, a move is said in a live region.
import { groupsOf, historyOf, move, placesOf, propose, tidy } from '../lib/area-priority.js';
import { h } from '../lib/dom.js';
import { personName } from '../lib/grid-model.js';
import { info } from '../lib/info.js';
import { t } from '../lib/texts.js';

const MODES = [['SOFT', t('areaPriority.mode.soft')], ['HARD', t('areaPriority.mode.hard')]];

/**
 * @param kept the mode and places of a form to fill again ({ mode, places }), after someone else saved meanwhile
 * @param onSave gets ({ mode, groups }, kept) of a submitted form
 */
export function priorityForm({ dataset, area, kept = null, buttons, problems, onSave }) {
  const people = dataset.people.filter((p) => (p.areaIds ?? []).includes(area.id)).sort((a, b) => personName(a).localeCompare(personName(b), 'de'));
  let places = tidy(new Map([...placesOf(dataset, area.id)].map(([id, n]) => [id, kept?.places.has(id) ? kept.places.get(id) : n])));
  const mode = kept?.mode ?? area.priorityMode ?? 'SOFT';
  const status = h('p.muted', { 'aria-live': 'polite', 'data-priority-status': '' });
  const body = h('tbody', {});

  const placeText = (id) => (places.get(id) == null ? t('areaPriority.noPlace') : t('areaPriority.place', { place: places.get(id) }));
  /** Draws the list again, the keyboard back on the same control of the same person. */
  function draw(focus = null) {
    const rank = (p) => places.get(p.id) ?? Infinity;
    const sorted = [...people].sort((a, b) => (rank(a) === rank(b) ? 0 : rank(a) - rank(b)));
    body.replaceChildren(...sorted.map((p) => {
      const name = personName(p);
      const had = historyOf(dataset, p, area.id);
      const step = (by, control, label, sign) => h('button.btn.btn-secondary.btn-small', { type: 'button', 'data-control': control, 'aria-label': label,
        onclick: () => change(move(places, p.id, by), p, control) }, sign);
      return h('tr', { 'data-person': p.id },
        h('td', {}, h('input', { type: 'number', name: `place-${p.id}`, min: 1, step: 1, value: places.get(p.id) ?? '', style: { width: '5rem' }, 'data-control': 'place', 'aria-label': t('areaPriority.placeOf', { name }),
          onchange: (e) => {
            // the rows stay where they are and the numbers as typed, so that several can be typed one after the other
            const n = Number(e.target.value);
            places = new Map(places).set(p.id, n >= 1 ? Math.round(n) : null);
            say(p);
          } })),
        h('td', {}, step(-1, 'up', t('areaPriority.up', { name }), '↑'), ' ', step(1, 'down', t('areaPriority.down', { name }), '↓')),
        h('td', {}, name),
        h('td.muted', {}, !had.duties ? t('areaPriority.noHistory') : had.months ? t('areaPriority.history', had) : t('areaPriority.historyDuties', had)));
    }));
    if (focus) body.querySelector(`[data-person="${CSS.escape(focus.id)}"] [data-control="${focus.control}"]`)?.focus();
  }
  function change(next, p, control) {
    places = next;
    draw({ id: p.id, control });
    say(p);
  }
  function say(p) {
    status.textContent = `${personName(p)}: ${placeText(p.id)}`;
  }
  const fill = (next, text) => {
    if (next) places = next;
    draw();
    status.textContent = text;
  };

  const warning = h('p.alert', { id: 'priority-warning', 'data-priority-warning': '', hidden: mode !== 'HARD' }, t('areaPriority.strictWarning'));
  const form = h('form', { 'data-priority-form': area.id, 'aria-label': t('areaPriority.title', { area: area.name }), onsubmit: (e) => {
    e.preventDefault();
    const chosen = form.querySelector('input[name="priority-mode"]:checked').value;
    onSave({ mode: chosen, groups: groupsOf(places) }, { mode: chosen, places });
  } },
  h('p', {}, h('strong', {}, t('areaPriority.title', { area: area.name })), info(t('help.areaPriority'), t('areaPriority.name'))),
  h('p.muted', {}, t('areaPriority.intro')),
  h('fieldset', { style: { border: 0, padding: 0, margin: 0 } }, h('legend', { style: { fontWeight: 600 } }, t('areaPriority.mode')),
    MODES.map(([value, text]) => h('div', {}, h('label', { style: { fontWeight: 400 } }, h('input', { type: 'radio', name: 'priority-mode', value, checked: value === mode,
      'aria-describedby': value === 'HARD' ? warning.id : null, onchange: () => { warning.hidden = value !== 'HARD'; } }), ` ${text}`))), warning),
  h('div.toolbar', {},
    h('button.btn.btn-secondary.btn-small', { type: 'button', 'data-priority-propose': '', onclick: () => {
      const next = propose(dataset, area.id);
      fill(next, next ? t('areaPriority.proposed') : t('areaPriority.noProposal'));
    } }, t('areaPriority.propose')),
    h('button.btn.btn-secondary.btn-small', { type: 'button', 'data-priority-clear': '', onclick: () => fill(new Map(people.map((p) => [p.id, null])), t('areaPriority.cleared')) }, t('areaPriority.clear'))),
  status,
  h('div', { style: { overflowX: 'auto', maxHeight: '60vh' } }, h('table.data', { 'data-priority-list': '' },
    h('thead', {}, h('tr', {}, [t('areaPriority.col.place'), t('areaPriority.col.move'), t('areaPriority.col.person'), t('areaPriority.col.history')].map((label) => h('th', {}, label)))), body)),
  h('div.toolbar', {}, buttons, problems));
  draw();
  return form;
}
