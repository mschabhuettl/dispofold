// Einstellungen → Für Fachleute → Planung: start value, time limit and move limit for "Planen", for this browser only
// (lib/planning-values.js). A change is saved at once; empty or invalid means the server's default.
import { h, toast } from '../lib/dom.js';
import { info } from '../lib/info.js';
import { browserStorage, readValues, resetValues, saveValues, valid } from '../lib/planning-values.js';
import { t } from '../lib/texts.js';

export function planningSection(storage = browserStorage()) {
  const stored = readValues(storage);
  const input = (id, name, min) => h('input', { id, type: 'number', min, step: 1, value: stored[name], placeholder: t('roster.serverDefault'),
    // what the browser cannot read as a number ("7a") is invalid as well, not empty
    onchange: (e) => save(name, e.target.validity?.badInput ? null : e.target.value.trim()) });
  const fields = { seed: input('seed', 'seed', 0), timeLimit: input('limit', 'timeLimit', 5), moveLimit: input('move-limit', 'moveLimit', 1) };
  // what was stored is shown: an invalid value goes back to empty (the default)
  const show = () => { const v = readValues(storage); for (const [name, el] of Object.entries(fields)) el.value = v[name]; };
  // only the changed value, over what is stored now (another tab may have changed or reset the others)
  function save(name, value) {
    saveValues(storage, { ...readValues(storage), [name]: value ?? '' });
    show();
    if (!storage) toast(t('experts.planning.noStorage'));
    else toast(value === null || (value !== '' && !valid(name, value)) ? t('experts.planning.invalid') : t('experts.planning.saved'));
  }
  const field = (el, label, help) => h('div.field', {}, h('div.with-info', {}, h('label', { for: el.id }, label), info(help, label)), el);
  return h('section.section', { id: 'experts-planning', 'aria-labelledby': 'h-planning' },
    h('h2', { id: 'h-planning' }, t('experts.planning.heading')),
    h('p.muted', {}, t('experts.planning.intro')),
    h('div.toolbar', {},
      field(fields.seed, t('roster.seed'), t('help.solve.seed')),
      field(fields.timeLimit, t('roster.timeLimit'), t('help.solve.timeLimit')),
      field(fields.moveLimit, t('roster.moveLimit'), t('help.solve.moveLimit')),
      h('button.btn.btn-secondary', { type: 'button', id: 'planning-reset', onclick: () => {
        resetValues(storage);
        show();
        toast(t('roster.planningValues.resetDone'));
      } }, t('planning.reset'))));
}
