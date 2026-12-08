// The quick entry of wishes on the Eingaben page: a person found by typing, and several days of the month in one
// field ("3, 5, 12-14"). Pure, no DOM.
import { change } from './period-merge.js';

/** The days of the month named in `text` as dates: numbers and ranges "12-14" separated by commas or spaces. */
export function parseDays(text, dates) {
  const days = new Set();
  for (const token of String(text).split(/[\s,;]+/).filter(Boolean)) {
    const m = /^(\d{1,2})(?:\s*[-–]\s*(\d{1,2}))?$/.exec(token);
    if (!m) return { error: 'syntax', token };
    const from = Number(m[1]);
    const to = m[2] == null ? from : Number(m[2]);
    if (from < 1 || to > dates.length || to < from) return { error: 'range', token };
    for (let d = from; d <= to; d++) days.add(dates[d - 1]);
  }
  return { days: [...days].sort() };
}

/** The person typed (exactly, or the only one starting with or containing it); { error: 'none' | 'many' } otherwise. */
export function findPerson(people, text, label) {
  const q = text.trim().toLocaleLowerCase('de');
  if (!q) return { error: 'none' };
  const exact = people.filter((p) => label(p).toLocaleLowerCase('de') === q);
  if (exact.length === 1) return { person: exact[0] };
  const starts = people.filter((p) => label(p).toLocaleLowerCase('de').startsWith(q));
  const found = starts.length ? starts : people.filter((p) => label(p).toLocaleLowerCase('de').includes(q));
  return found.length === 1 ? { person: found[0] } : { error: found.length ? 'many' : 'none' };
}

/**
 * The changes of the wish list for one person: free days (kind OFF) and days with a duty or shift wish. The two
 * must not share a day (one wish per person and day). Returns { changes } or { error: 'empty' | 'overlap' }.
 */
export function wishChanges(period, personId, freeDays, dutyDays, duty) {
  if (!freeDays.length && !dutyDays.length) return { error: 'empty' };
  if (freeDays.some((d) => dutyDays.includes(d))) return { error: 'overlap' };
  const changes = [];
  if (freeDays.length) changes.push(change(period, 'wishes', personId, freeDays, freeDays.map((date) => ({ personId, date, kind: 'OFF', shiftId: null }))));
  if (dutyDays.length) {
    changes.push(change(period, 'wishes', personId, dutyDays, dutyDays.map((date) => ({ personId, date, kind: duty.kind, shiftId: duty.shiftId }))));
  }
  return { changes };
}
