// Printing the plan views: the header line of a printout. Pure, no DOM.
import { t } from './texts.js';

/** "Entwurf" for every plan that is not closed, "abgeschlossen" for a closed month. */
export function printStatus(planStatus) {
  return planStatus === 'CLOSED' ? t('print.status.closed') : t('print.status.draft');
}

/** The filter of a print of the Dienstplan ("Bereich <area>, Suche „<term>“"); empty without a filter. */
export function printFilter({ area = '', search = '' }) {
  return [area && t('print.filter.area', { name: area }), search.trim() && t('print.filter.search', { term: search.trim() })]
    .filter(Boolean).join(', ');
}

/** Header line of a printout: title (with the month), plan status, the print date (dd.mm.yyyy) and a filter if any. */
export function printHeader(title, planStatus, now = new Date(), filter = '') {
  const date = `${String(now.getDate()).padStart(2, '0')}.${String(now.getMonth() + 1).padStart(2, '0')}.${now.getFullYear()}`;
  const line = t('print.header', { title, status: printStatus(planStatus), date });
  return filter ? `${line} · ${t('print.filtered', { filter })}` : line;
}
