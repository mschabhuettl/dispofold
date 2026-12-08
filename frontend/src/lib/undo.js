// One level of undo on a page, on the client. No DOM: the message is shown through notify (a toast by default).
import { toast } from './dom.js';
import { t } from './texts.js';

/** The codes of an undo refused because the data changed meanwhile. */
const GONE = new Set(['period.conflict', 'absence.undoGone', 'plan.cellConflict']);

/**
 * Undo of the last change of a page. Before a change the page keeps what the change replaces (the period inputs it
 * changed, for the plan the cells it changed with their pin state and the removed fixed entries); after the change
 * was saved it calls keep(message, revert):
 * - keep(message, revert): shows message with the action "Rückgängig" and keeps revert, replacing the one kept
 *   before (one level only).
 * - revert: async () => any; sends the inverse through the normal API with the revision the change left (never a
 *   newer one read since), so that the server refuses it with 409 when someone changed the data meanwhile.
 * - run(): runs the kept revert once and forgets it. Afterwards notify(t('undo.done')) and resolves true. A refusal
 *   because the data changed meanwhile (409 period.conflict, plan.cellConflict or absence.undoGone) overwrites nothing: reload() runs,
 *   then notify(t('undo.gone'), { error: true }), and run resolves false. While the month is being planned (409
 *   plan.solving) nothing changed: the server's message is shown with "Rückgängig" again and the revert stays kept.
 *   Other errors are shown as they are, after reload() (the page shows what the server has).
 * - clear(): forgets the kept revert, for example after any other change on the page or when the page is left.
 * - pending(): whether a revert is kept.
 *
 * @param {object} options
 * @param {() => Promise<any>|any} [options.reload] loads the page's data again after a refused undo
 * @param {(message: string, opts?: {error?: boolean, action?: {label: string, onclick: () => void}}) => void} [options.notify]
 */
export function createUndo({ reload = () => {}, notify = (message, opts = {}) => toast(message, opts.error, opts.action) } = {}) {
  let kept = null;
  let generation = 0; // counts keep() and clear(): a revert forgotten while it ran does not come back
  const action = () => ({ label: t('undo.action'), onclick: () => run() });

  async function run() {
    const revert = kept;
    const started = generation;
    kept = null;
    if (!revert) return false;
    try {
      await revert();
    } catch (e) {
      if (e?.code === 'plan.solving') {
        const still = started === generation;
        if (still) kept = revert;
        notify(e.message, still ? { error: true, action: action() } : { error: true });
        return false;
      }
      await reload();
      notify(GONE.has(e?.code) ? t('undo.gone') : e?.message || String(e), { error: true });
      return false;
    }
    notify(t('undo.done'));
    return true;
  }

  return {
    keep(message, revert) {
      generation++;
      kept = revert;
      notify(message, { action: action() });
    },
    run,
    clear() {
      generation++;
      kept = null;
    },
    pending: () => kept != null,
  };
}
