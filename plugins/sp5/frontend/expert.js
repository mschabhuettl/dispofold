// Einstellungen → Für Fachleute → Einlesen (#/fachleute/einlesen): the options of every Einlesen, each change saved at
// once; the step Monat einlesen names them and links here. A blocker that an option changes links to
// #/fachleute/einlesen/<option>: that option focused (opened under "Erweitert" if it stands there).
import { guarded, h, openAndFocus, t } from '../../../frontend/src/lib/plugin-api.js';
import { ID, expertHref, optionFields, problem, stepHref } from './shared.js';

/**
 * Opens fold and focuses field in it (the core's openAndFocus: once its content can take the focus, never away from
 * where the user went); once more if the core then focuses the page's heading, as it does when it placed the page,
 * which may come after this section's request answered. Not after the user clicked or typed.
 */
function focusOption(fold, field) {
  const onHeading = (e) => {
    if (e.target?.matches?.('h1[tabindex="-1"], h2[tabindex="-1"]')) openAndFocus(fold, field);
  };
  const stop = () => {
    document.removeEventListener('focusin', onHeading);
    document.removeEventListener('pointerdown', stop, true);
    document.removeEventListener('keydown', stop, true);
  };
  document.addEventListener('focusin', onHeading);
  document.addEventListener('pointerdown', stop, true);
  document.addEventListener('keydown', stop, true);
  setTimeout(stop, 5000);
  openAndFocus(fold, field);
}

export async function renderOptions(root, ctx, params = []) {
  const api = ctx.api.plugin(ID);
  const settings = await guarded(() => api.get('einstellungen'));
  if (!settings) return;
  const options = optionFields('sp5', settings.options ?? {});
  const saved = h('span.muted', { id: 'sp5-options-saved', 'aria-live': 'polite' });
  const box = h('div.settings', { id: 'sp5-options' }, ...options.elements);
  const status = h('div', { 'aria-live': 'polite' });
  root.append(h('p.muted', {}, t('plugin.sp5.options.stored'), ' ', saved), box, status,
    h('p', { id: 'sp5-options-next' }, t('plugin.sp5.options.next'), ' ', h('a', { href: stepHref('monat') }, t('plugin.sp5.options.toRun'))));

  let saving = null;
  box.addEventListener('change', () => {
    clearTimeout(saving);
    saved.textContent = '';
    saving = setTimeout(async () => {
      // on top of the settings as they are now (folder or mapping may have been saved meanwhile elsewhere)
      const fresh = await api.get('einstellungen').catch((e) => { status.replaceChildren(problem(e)); return null; });
      if (!fresh) return;
      const r = await guarded(() => api.put('einstellungen', { ...fresh, options: options.value() }));
      if (r) {
        status.replaceChildren();
        saved.textContent = t('plugin.sp5.options.saved');
      }
    }, 150);
  });

  // the link of a blocker: its option focused, once (a reload of the section leaves the options as they are)
  const key = params[0];
  const field = key && /^[A-Za-z]+$/.test(key) ? box.querySelector(`#sp5-${key}`) : null;
  if (!field) return;
  history.replaceState(null, '', expertHref('einlesen'));
  const fold = field.closest('details');
  if (fold) focusOption(fold, field);
  else field.focus();
}
