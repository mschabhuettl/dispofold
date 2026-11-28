// One level of undo on a page, on the client. No DOM: the message is shown through notify (a toast by default).
import { toast } from './dom.js';
import { t } from './texts.js';

/**
 * Undo of the last change of a page. Before a change the page keeps what the change replaces (the period inputs it
 * changed, for the plan the cells it changed with their pin state and the removed fixed entries); after the change
 * was saved it calls keep(message, revert):
 * - keep(message, revert): shows message with the action "Rückgängig" and keeps revert, replacing the one kept
 *   before (one level only).
 * - revert: async () => any; sends the inverse through the normal API with the revision the change left (never a
 *   newer one read since), so that the server refuses it with 409 when someone changed the data meanwhile.
 * - run(): runs the kept revert once and forgets it. Afterwards notify(t('undo.done')) and resolves true. A 409
 *   (changed meanwhile: the existing conflict path) overwrites nothing: reload() runs, then
 *   notify(t('undo.gone'), { error: true }), and run resolves false; other errors are shown as they are.
 * - clear(): forgets the kept revert, for example after any other change on the page or when the page is left.
 * - pending(): whether a revert is kept.
 *
 * @param {object} options
 * @param {() => Promise<any>|any} [options.reload] loads the page's data again after a refused undo
 * @param {(message: string, opts?: {error?: boolean, action?: {label: string, onclick: () => void}}) => void} [options.notify]
 */
export function createUndo({ reload = () => {}, notify = (message, opts = {}) => toast(message, opts.error, opts.action) } = {}) {
  let kept = null;

  async function run() {
    const revert = kept;
    kept = null;
    if (!revert) return false;
    try {
      await revert();
    } catch (e) {
      if (e?.status === 409) {
        await reload();
        notify(t('undo.gone'), { error: true });
      } else notify(e?.message || String(e), { error: true });
      return false;
    }
    notify(t('undo.done'));
    return true;
  }

  return {
    keep(message, revert) {
      kept = revert;
      notify(message, { action: { label: t('undo.action'), onclick: () => run() } });
    },
    run,
    clear() { kept = null; },
    pending: () => kept != null,
  };
}
