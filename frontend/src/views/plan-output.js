// Shared actions for Ausgeben and the plan views: print, export and closing the month with a checklist.
import { addMonths, monthLabel } from '../lib/dates.js';
import { guarded, h, saveBlob, toast } from '../lib/dom.js';
import { closeChecklist } from '../lib/plan-status.js';
import { plannedShifts } from '../lib/resting.js';
import { t } from '../lib/texts.js';

export const EXPORT_FORMATS = ['xlsx', 'csv', 'json'];

/** Downloads the plan of the month in a format (xlsx, csv, json) and saves the file. */
export async function exportPlanFile(api, month, format) {
  const file = await guarded(() => api.exportPlan(month, format));
  if (file) saveBlob(file.blob, file.filename);
}

/** "Drucken": the browser's print dialog with the print layout of the view. */
export function printItem() {
  return h('button.btn.btn-secondary', { type: 'button', title: t('print.buttonHelp'), 'data-print': '',
    onclick: () => window.print() }, t('print.button'));
}

/** Buttons of the plan export (planners only; the server refuses it while a solve runs). */
export function exportItems(api, month, solving) {
  return EXPORT_FORMATS.map((f) => h('button', { type: 'button', disabled: solving, onclick: () => exportPlanFile(api, month, f) },
    t('output.export', { format: f.toUpperCase() })));
}

/**
 * "Monat abschließen": a dialog with the checklist (rule violations, open gaps, plan out of date) from the current
 * plan state and analysis and what closing means (read only, reopened under Ausgeben → Monate). With open items,
 * closing needs the extra tick "Trotzdem abschließen". After closing, the view is drawn again.
 */
export async function closeMonth(ctx) {
  const { api, month } = ctx;
  const state = await guarded(() => api.planState(month));
  if (!state) return;
  const analysis = state.plan.assignments.length ? await api.analysis(month).catch(() => null) : null;
  const dataset = await ctx.dataset();
  if (!(await confirmClose(month, closeChecklist(state, analysis, plannedShifts(dataset, false))))) return;
  const ok = await guarded(() => api.finalize(month, state.plan.updated ?? 'none'));
  if (ok === undefined) return;
  toast(t('import.finalize.done', { month: monthLabel(month) }));
  ctx.setMonth(month); // draw again with the new status
}

/** The modal dialog; resolves true when the month is to be closed. */
function confirmClose(month, items) {
  const pending = items.some((i) => !i.ok);
  const confirmButton = h('button.btn.btn-primary', { type: 'button', disabled: pending }, t('import.finalize'));
  const dialog = h('dialog.dialog', { 'aria-labelledby': 'close-month-title' },
    h('h2', { id: 'close-month-title' }, t('import.finalize.confirm', { month: monthLabel(month) })),
    h('ul.checklist', {}, items.map((i) => h('li', { class: i.ok ? 'ok' : 'open' },
      h('span.mark', { 'aria-hidden': 'true' }, i.ok ? '✓' : '!'),
      h('span.visually-hidden', {}, i.ok ? t('closeMonth.ok') : t('closeMonth.open')), ' ', i.text))),
    // what follows: read only, the figures carried on, where to open it again
    h('p', { id: 'close-month-after' }, t('closeMonth.after', { month: monthLabel(month), next: monthLabel(addMonths(month, 1)) })),
    pending && h('p', {}, t('closeMonth.openItems')),
    pending && h('label.check-inline', {},
      h('input', { type: 'checkbox', id: 'close-anyway', onchange: (e) => { confirmButton.disabled = !e.target.checked; } }),
      ' ', t('closeMonth.anyway')),
    h('div.toolbar', {}, confirmButton,
      h('button.btn.btn-secondary', { type: 'button', autofocus: true, onclick: () => dialog.close() }, t('common.cancel'))));
  return new Promise((resolve) => {
    confirmButton.addEventListener('click', () => dialog.close('yes'));
    dialog.addEventListener('close', () => {
      dialog.remove();
      resolve(dialog.returnValue === 'yes');
    });
    document.body.append(dialog);
    dialog.showModal();
  });
}
