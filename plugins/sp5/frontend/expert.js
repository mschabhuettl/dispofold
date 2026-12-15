// Einstellungen → Für Fachleute → Einlesen (#/fachleute/einlesen): the options of every Einlesen, each change saved at
// once; the step Monat einlesen names them and links here. A blocker that an option changes links to
// #/fachleute/einlesen/<option>: that option focused (opened under "Erweitert" if it stands there).
import { guarded, h, openAndFocus, t } from '../../../frontend/src/lib/plugin-api.js';
import { ID, expertHref, optionFields, problem, stepHref } from './shared.js';

/** The options being saved; the step Monat einlesen waits for them before it reads the settings. */
export let saving = Promise.resolve();

/**
 * Focuses field once the core placed the section (it is drawn before that, when focus() does nothing), with the
 * core's openAndFocus: a fold around it opened, never away from where the user went meanwhile.
 */
function focusOption(fold, field) {
  const end = Date.now() + 2000;
  const placed = () => {
    if (field.isConnected) openAndFocus(fold ?? {}, field);
    else if (Date.now() < end) requestAnimationFrame(placed);
  };
  placed();
}

export async function renderOptions(root, ctx, params = []) {
  const api = ctx.api.plugin(ID);
  const settings = await guarded(() => api.get('einstellungen'));
  if (!settings) return;
  const options = optionFields('sp5', settings.options ?? {});
  const saved = h('span.muted', { id: 'sp5-options-saved', 'aria-live': 'polite' });
  const box = h('div.settings', { id: 'sp5-options' }, ...options.elements);
  const status = h('div', { 'aria-live': 'polite' });
  root.append(h('p', { id: 'sp5-options-intro' }, t('plugin.sp5.options.intro')), h('p.muted', {}, t('plugin.sp5.options.stored'), ' ', saved), box, status,
    h('p', { id: 'sp5-options-next' }, t('plugin.sp5.options.next'), ' ', h('a', { href: stepHref('monat') }, t('plugin.sp5.options.toRun'))));

  // each change saved at once, one after the other, so that leaving right after it (to Monat einlesen) finds it saved
  box.addEventListener('change', () => {
    saved.textContent = '';
    const value = options.value();
    saving = saving.then(async () => {
      // on top of the settings as they are now (folder or mapping may have been saved meanwhile elsewhere)
      const fresh = await api.get('einstellungen').catch((e) => { status.replaceChildren(problem(e)); return null; });
      if (!fresh) return;
      const r = await api.put('einstellungen', { ...fresh, options: value }).then(() => null, (e) => e);
      // the whole form is sent: a refused option is marked at its field until a save goes through
      box.querySelectorAll('[aria-invalid]').forEach((x) => { x.removeAttribute('aria-invalid'); x.removeAttribute('aria-describedby'); });
      box.querySelector('#sp5-options-refused')?.remove();
      status.replaceChildren();
      if (!r) {
        saved.textContent = t('plugin.sp5.options.saved');
        return;
      }
      const key = r.code === 'plugin.sp5.setting' ? r.params?.field : null;
      const input = key && /^[A-Za-z]+$/.test(key) ? box.querySelector(`#sp5-${key}`) : null;
      if (!input) return status.replaceChildren(problem(r));
      input.setAttribute('aria-invalid', 'true');
      input.setAttribute('aria-describedby', 'sp5-options-refused');
      const fold = input.closest('details');
      if (fold) fold.open = true;
      return input.closest('.field').append(h('p.alert.alert-error', { id: 'sp5-options-refused', role: 'alert' }, r.message));
    });
  });

  // the link of a blocker: its option focused, once (a reload of the section leaves the options as they are)
  const key = params[0];
  const field = key && /^[A-Za-z]+$/.test(key) ? box.querySelector(`#sp5-${key}`) : null;
  // left meanwhile (the settings answered late): the address is another page's now; an unknown option leaves it too
  if (!key || !location.hash.startsWith(`${expertHref('einlesen')}/`)) return;
  history.replaceState(null, '', expertHref('einlesen'));
  if (field) focusOption(field.closest('details'), field);
}
