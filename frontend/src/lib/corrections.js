// The corrections file loaded into Dispofold for the next import from an extension: its summary, the loading (on the
// page Für Fachleute, Dateien and in a fold of the step Übernehmen) and the note before such an import when there are no corrections.
import { disclosure, openAndFocus } from './disclosure.js';
import { ask, guarded, h, toast } from './dom.js';
import { fieldLabel, noteText, shortNames } from './data-files.js';
import { t } from './texts.js';

/** The summary of a corrections file to load ({ version, people, existing, fields, skipped, overridden, replaced }). */
export function correctionsSummary(s, names) {
  const fields = Object.entries(s.fields).filter(([, n]) => n > 0);
  const note = (n) => noteText(n.params?.personId === '' ? { ...n, params: { ...n.params, personId: t('data.corrections.unknownId') } } : n, names);
  return h('div.corrections-summary', {},
    h('h3', {}, t('data.corrections.summary.title')),
    h('p', {}, t('data.corrections.summary.people', { version: s.version, people: s.people }), ' ',
      s.existing == null ? t('data.corrections.summary.noData') : t('data.corrections.summary.existing', { existing: s.existing })),
    fields.length ? [h('p', {}, t('data.corrections.summary.fields')), h('ul', {}, fields.map(([f, n]) => h('li', { 'data-field': f },
      `${f === 'exclude' ? t('data.corrections.summary.exclude') : f === 'demand' ? t('data.corrections.summary.demand') : fieldLabel(f)}: ${n}`)))]
      : h('p', {}, t('data.corrections.summary.noFields')),
    s.skipped.length ? [h('p', {}, t('data.corrections.summary.skipped')), h('ul.corrections-skipped', {}, s.skipped.map((n) => h('li', {}, note(n))))] : null,
    s.overridden ? h('p', {}, t('data.corrections.summary.overridden', { count: s.overridden })) : null,
    s.replaced ? h('p', {}, t('data.corrections.summary.replaced', { count: s.replaced })) : null,
    h('p.muted', {}, t('data.corrections.summary.later')));
}

/** When the file was loaded, for the texts; null when the server gave no valid time. */
const loadedDate = (loaded) => {
  const date = typeof loaded === 'string' ? new Date(loaded) : null;
  return date && !Number.isNaN(date.getTime()) ? date.toLocaleString('de-DE') : null;
};

/** Loading a corrections file: pick, see its summary, confirm; the loaded one with remove (heading: its own h3). */
export function loadCorrections(ctx, current, { button, errorAlert }, { heading = true } = {}) {
  const { api } = ctx;
  const input = h('input', { id: 'corrections-file', type: 'file', accept: '.json,application/json' });
  const out = h('div', { 'aria-live': 'polite' });
  const names = shortNames(current);
  const loadedBox = h('div', {});
  const showLoaded = async () => {
    const s = await api.correctionsState().catch(() => null);
    // not readable now (the server is away): the box stays as it was
    if (!s) return s;
    loadedBox.replaceChildren(s?.loaded ? h('div.alert', { id: 'corrections-loaded' },
      h('p', {}, loadedDate(s.loaded) ? t('data.corrections.loaded', { date: loadedDate(s.loaded) }) : t('data.corrections.loadedUndated')),
      correctionsSummary(s.summary, names),
      h('div.toolbar', {}, button(t('data.corrections.remove'), async () => {
        if (!await ask(t('data.corrections.removeConfirm'))) return;
        if (await guarded(() => api.removeCorrections(s.loaded)) === undefined) {
          // refused (another file is loaded now, or none): the box shows what is there, the preview and the title follow
          if (await showLoaded()) document.dispatchEvent(new Event('corrections-changed'));
          return;
        }
        toast(t('data.corrections.removed'));
        document.dispatchEvent(new Event('corrections-changed'));
        out.replaceChildren();
        await showLoaded();
      }))) : '');
    return s;
  };
  showLoaded();
  const box = h('div', {},
    heading && h('h3', {}, t('data.corrections.load')),
    h('p.muted', {}, t('data.corrections.loadIntro')),
    h('div.toolbar', {}, h('div.field', {}, h('label', { for: 'corrections-file' }, t('data.corrections.loadLabel')), input),
      button(t('data.corrections.load'), async () => {
        const file = input.files[0];
        if (!file) return guarded(() => Promise.reject(new Error(t('import.pickFile'))));
        // the bytes as they are: checked and read on the server as the export program reads the file
        const bytes = new Uint8Array(await file.arrayBuffer());
        let summary;
        try {
          summary = await api.checkCorrections(bytes);
        } catch (e) {
          out.replaceChildren(errorAlert(e));
          return undefined;
        }
        const waiting = Boolean((await api.correctionsState().catch(() => null))?.loaded);
        out.replaceChildren(h('div.alert', { id: 'corrections-confirm' }, correctionsSummary(summary, names),
          h('div.toolbar', {},
            button(waiting ? t('data.corrections.confirmReplace') : t('data.corrections.confirm'), async () => {
              try {
                await api.loadCorrections(bytes);
              } catch (e) {
                out.replaceChildren(errorAlert(e));
                return;
              }
              out.replaceChildren(h('div.alert', {}, h('p', {}, t('data.corrections.loadedDone'))));
              input.value = '';
              await showLoaded();
              document.dispatchEvent(new Event('corrections-changed'));
            }, true),
            h('button.btn.btn-secondary', { type: 'button', onclick: () => out.replaceChildren() }, t('data.corrections.cancel')))));
        return undefined;
      })),
    out, loadedBox);
  box.fileInput = input;
  return box;
}

/**
 * Before an import from an extension: a note when there are no corrections at all (nothing loaded, nothing changed or
 * applied), and the fold Korrekturdatei laden, closed, naming a loaded file that waits. The note's link opens the fold
 * (its address leads to Für Fachleute, Dateien where the fold is not). Filled once the state is known and again when a file
 * is loaded or removed; then changed() too (a preview or question shown before no longer holds).
 */
export function correctionsFold(ctx, current, helpers, changed = () => {}) {
  const state = h('span', {});
  const loader = loadCorrections(ctx, current, helpers, { heading: false });
  const fold = disclosure({ title: t('data.corrections.load'), info: state, id: 'corrections-fold' }, loader);
  const note = h('div.corrections-hint', {});
  const open = (e) => {
    e.preventDefault();
    openAndFocus(fold, loader.fileInput);
  };
  const fill = () => ctx.api.correctionsState?.().then((s) => {
    if (s?.loaded) state.replaceChildren(loadedDate(s.loaded) ? t('data.corrections.foldLoaded', { date: loadedDate(s.loaded) }) : t('data.corrections.foldLoadedUndated'));
    else state.replaceChildren();
    if (!s?.none) return note.replaceChildren();
    return note.replaceChildren(h('div.alert', { role: 'note' }, h('p', {}, t('data.corrections.hint'), ' ',
      h('a', { href: '#/fachleute/dateien/korrekturen', onclick: open }, t('data.corrections.hintLink')))));
  }, () => {});
  fill();
  // loaded or removed: drawn again while the fold is on the page
  const again = () => {
    if (!fold.isConnected) return document.removeEventListener('corrections-changed', again);
    changed();
    return fill();
  };
  document.addEventListener('corrections-changed', again);
  return h('div', {}, note, fold);
}
