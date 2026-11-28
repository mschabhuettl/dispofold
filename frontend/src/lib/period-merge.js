// Changes of the Eingaben of a month (saved one at a time, undone, checked after a 409 period.conflict), and absences
// as date ranges. Pure, no DOM. Entries are keyed by person and date (one absence, wish and fixed duty per person and day).
import { addDays } from './dates.js';

const same = (a, b) => JSON.stringify(a) === JSON.stringify(b);

/** The days from..to, both included (none when to is before from). */
export function daysOf(from, to) {
  const days = [];
  for (let d = from; d <= to; d = addDays(d, 1)) days.push(d);
  return days;
}

/**
 * A change of one list ('absences', 'wishes' or 'fixed'): the entries of one person on the given days replaced by
 * `after` (empty: removed). It keeps what it replaces (`before`), so it can be undone (inverse) or checked against a
 * newer version of the month (stillApplies).
 */
export function change(period, list, personId, dates, after) {
  const days = new Set(dates);
  return { list, personId, dates, before: (period[list] ?? []).filter((e) => e.personId === personId && days.has(e.date)), after };
}

export const inverse = (c) => ({ ...c, before: c.after, after: c.before });

/** The period with the change applied; a range inside another one splits it. */
export function applyChange(period, c) {
  const days = new Set(c.dates);
  return { ...period, [c.list]: [...(period[c.list] ?? []).filter((e) => !(e.personId === c.personId && days.has(e.date))), ...c.after] };
}

/** True when nobody changed the days of the change meanwhile: the newer version still has what the change replaces. */
export function stillApplies(period, c) {
  const sorted = (list) => [...list].sort((a, b) => a.date.localeCompare(b.date));
  return same(sorted(change(period, c.list, c.personId, c.dates, []).before), sorted(c.before));
}

/**
 * Absences as date ranges: consecutive days of one person with the same type form one range
 * { personId, typeCode, from, to, entries } (entries: the per-day records), sorted by person and date.
 */
export function absenceRanges(absences) {
  const sorted = [...(absences ?? [])].sort((a, b) => a.personId.localeCompare(b.personId) || a.date.localeCompare(b.date));
  const ranges = [];
  for (const a of sorted) {
    const last = ranges.at(-1);
    if (last && last.personId === a.personId && last.typeCode === a.typeCode && addDays(last.to, 1) === a.date) {
      last.to = a.date;
      last.entries.push(a);
    } else ranges.push({ personId: a.personId, typeCode: a.typeCode, from: a.date, to: a.date, entries: [a] });
  }
  return ranges;
}
