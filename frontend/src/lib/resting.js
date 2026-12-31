// Resting shifts (docs/datenformat.md, "Ruhende Schichten"): kept for the closed months that use them, which show and
// count them as before; an open month keeps the duties it has on them and offers them nowhere. Pure, no DOM.
import { dayLabel } from './dates.js';
import { personName } from './grid-model.js';

/** The shifts a month can be planned with: all of them for a closed month, else those that do not rest. */
export const plannedShifts = (dataset, closed) => (closed ? dataset.shifts : dataset.shifts.filter((s) => !s.resting));

/** The shift to send to let it rest or wake it: without the field the server would keep the state. */
export const withResting = (shift, resting) => ({ ...shift, resting });

/**
 * The duties of an open month on resting shifts (restingDuties of the plan state) for the hint above the plan:
 * { count, shifts, people } with the name of each shift and one line per person, or null without any. Only duties the plan still has: a
 * cell changed on the page brings a new plan, not a new state.
 */
export function restingLines(state, dataset) {
  const has = new Set(state.plan.assignments.map((a) => `${a.personId}|${a.date}|${a.shiftId}`));
  const duties = (state.restingDuties ?? []).filter((d) => has.has(`${d.personId}|${d.date}|${d.shiftId}`))
    .sort((a, b) => a.date.localeCompare(b.date));
  if (!duties.length) return null;
  const shifts = new Map(dataset.shifts.map((s) => [s.id, s]));
  const people = new Map(dataset.people.map((p) => [p.id, personName(p)]));
  const byPerson = new Map();
  for (const d of duties) {
    if (!byPerson.has(d.personId)) byPerson.set(d.personId, []);
    byPerson.get(d.personId).push(`${dayLabel(d.date)} ${shifts.get(d.shiftId)?.code ?? d.shiftId}`);
  }
  return { count: duties.length, shifts: [...new Set(duties.map((d) => d.shiftId))].map((id) => (shifts.has(id) ? `${shifts.get(id).code} ${shifts.get(id).name}` : id)),
    people: [...byPerson].map(([id, days]) => `${people.get(id) ?? id}: ${days.join(', ')}`).sort((a, b) => a.localeCompare(b, 'de')) };
}
