// The order of an area's people ("Vorrang", Person.areaPriority and Area.priorityMode of docs/datenformat.md) as the
// master data page edits it: places from 1, the same place is one group, null is no place (planned last). Pure.
import { t } from './texts.js';

/** personId -> place (or null) of everybody with the area. */
export function placesOf(dataset, areaId) {
  return new Map((dataset.people ?? []).filter((p) => (p.areaIds ?? []).includes(areaId)).map((p) => [p.id, p.areaPriority?.[areaId] ?? null]));
}

/** The places without gaps between them. */
export function tidy(places) {
  const used = [...new Set([...places.values()].filter((n) => n != null))].sort((a, b) => a - b);
  return new Map([...places].map(([id, n]) => [id, n == null ? null : used.indexOf(n) + 1]));
}

/** The groups to save, the first planned first; whoever has no place is in none. */
export function groupsOf(places) {
  const groups = [];
  for (const [id, n] of tidy(places)) if (n != null) (groups[n - 1] ??= []).push(id);
  return groups;
}

/**
 * One step up (-1) or down (1): out of a group it gets a place of its own before or behind the group, alone it joins
 * the group next to it; down from the last place is no place, up from no place the last one of its own.
 */
export function move(places, id, step) {
  const now = tidy(places);
  const own = now.get(id);
  const last = Math.max(0, ...[...now.values()].filter((n) => n != null));
  let place;
  if (own == null) place = step < 0 ? last + 1 : null;
  else if ([...now.values()].filter((n) => n === own).length > 1) place = own + step / 2;
  else if (step > 0 && own === last) place = null;
  else place = Math.max(1, own + step);
  return tidy(now.set(id, place));
}

/** What the history says of a person in an area: months with a duty on one of its shifts, and how many duties. */
export function historyOf(dataset, person, areaId) {
  const shifts = new Set((dataset.shifts ?? []).filter((s) => s.areaId === areaId).map((s) => s.id));
  const duties = (part) => Object.entries(part?.shifts ?? {}).reduce((sum, [id, n]) => sum + (shifts.has(id) ? n : 0), 0);
  return { months: Object.values(person.dutyHistory?.months ?? {}).filter((m) => duties(m) > 0).length, duties: duties(person.dutyHistory) };
}

/**
 * The order the history suggests: who had duties in the area in more months comes first, then who had more duties
 * there, equal ones are one group, people without a duty there get no place. null when nobody had one.
 */
export function propose(dataset, areaId) {
  const had = [...placesOf(dataset, areaId).keys()].map((id) => ({ id, ...historyOf(dataset, dataset.people.find((p) => p.id === id), areaId) }))
    .sort((a, b) => b.months - a.months || b.duties - a.duties);
  if (!had.some((x) => x.duties > 0)) return null;
  let place = 0;
  return new Map(had.map((x, i) => {
    if (x.duties > 0 && (i === 0 || x.months !== had[i - 1].months || x.duties !== had[i - 1].duties)) place++;
    return [x.id, x.duties > 0 ? place : null];
  }));
}

/** "3 Gruppen, streng" for the table of the areas; empty without an order. */
export function orderText(dataset, area) {
  const places = [...placesOf(dataset, area.id).values()];
  if (places.every((n) => n == null)) return '';
  const groups = new Set(places).size;
  return groups === 1 ? t('areaPriority.allEqual')
    : t('areaPriority.summary', { count: groups, mode: area.priorityMode === 'HARD' ? t('areaPriority.mode.hard.short') : t('areaPriority.mode.soft.short') });
}
