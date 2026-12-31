// Swapping duties between two people in the plan grid ("Tauschen"): which cells change and why two picked cells
// cannot be swapped. The server decides (POST /api/plans/{month}/swap); this only names the reason with names and
// days before asking it. Pure, no DOM.
import { t } from './texts.js';

/**
 * The cells a swap sets, like the server: on one day the two cells change places; on two days each person takes the
 * other's duty and is free on the own day. a and b: { personId, date, shiftId }. Returns [{ personId, date, shiftId }].
 */
export function swapResult(a, b) {
  if (a.date === b.date) {
    return [{ personId: a.personId, date: a.date, shiftId: b.shiftId ?? null }, { personId: b.personId, date: b.date, shiftId: a.shiftId ?? null }];
  }
  return [{ personId: a.personId, date: a.date, shiftId: null }, { personId: b.personId, date: b.date, shiftId: null },
    { personId: a.personId, date: b.date, shiftId: b.shiftId }, { personId: b.personId, date: a.date, shiftId: a.shiftId }];
}

/**
 * Why the picked cells a and b ({ person, date }) cannot be swapped, as a text, or null when they can.
 * cellAt(personId, date) gives the grid cell (see buildCell: kind, shiftId, fixedInPeriod); name(person) and day(date)
 * the words for the text; shifts the shift types (for their area and code).
 */
export function swapProblem(a, b, { cellAt, name, day, shifts }) {
  if (a.person.id === b.person.id) return t('swap.samePerson');
  const ca = cellAt(a.person.id, a.date);
  const cb = cellAt(b.person.id, b.date);
  for (const [x, c] of [[a, ca], [b, cb]]) {
    if (c.kind === 'compRest') return t('swap.compRest', { name: name(x.person), day: day(x.date) });
  }
  const resting = [ca, cb].map((c) => shifts.find((s) => s.id === c.shiftId)).find((s) => s?.resting);
  if (resting) return t('swap.resting', { code: resting.code });
  if (a.date === b.date) {
    if ((ca.shiftId ?? null) === (cb.shiftId ?? null)) return t('swap.nothing');
  } else {
    if (!ca.shiftId || !cb.shiftId) return t('swap.twoDays');
    for (const [x, date] of [[a, b.date], [b, a.date]]) {
      const c = cellAt(x.person.id, date);
      if (c.shiftId || c.kind === 'compRest') return t('swap.notFree', { name: name(x.person), day: day(date) });
    }
  }
  const people = new Map([[a.person.id, a.person], [b.person.id, b.person]]);
  for (const n of swapResult({ personId: a.person.id, date: a.date, shiftId: ca.shiftId }, { personId: b.person.id, date: b.date, shiftId: cb.shiftId })) {
    const person = people.get(n.personId);
    const c = cellAt(n.personId, n.date);
    if (c.fixedInPeriod) return t('swap.fixed', { name: name(person), day: day(n.date) });
    if (!n.shiftId) continue;
    if (c.kind === 'absence') return t('swap.absent', { name: name(person), day: day(n.date) });
    const shift = shifts.find((s) => s.id === n.shiftId);
    if (!person.areaIds.includes(shift?.areaId)) return t('swap.area', { name: name(person), code: shift?.code ?? n.shiftId });
  }
  return null;
}
