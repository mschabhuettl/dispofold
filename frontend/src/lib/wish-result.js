// What the plan did with the wishes of a month: met or not, and what stands in the way. Pure, no DOM.
// The solver counts the first `limit` wishes of a person by date; later ones are not counted at all.

/**
 * One result per wish: { wish, status: 'met' | 'unmet' | 'uncounted', reason, planned }.
 * reason (for 'unmet' and 'uncounted'): 'limit' | 'fixed' | 'absent' | 'never' | 'onRequest' | 'other'; planned is
 * the shift id in the plan (null: free). restricted (personId, date, shiftId) => 'NEVER' | 'ON_REQUEST' | null tells a
 * shift wish the person's own restriction keeps the planning from (restrictions.js, restrictionKindTest).
 */
export function wishResults({ wishes, assignments, absences = [], fixed = [], limit, restricted = null }) {
  const planned = new Map((assignments ?? []).map((a) => [`${a.personId}|${a.date}`, a]));
  const absent = new Set(absences.map((a) => `${a.personId}|${a.date}`));
  const fixedDay = new Set(fixed.filter((f) => f.shiftId).map((f) => `${f.personId}|${f.date}`));
  const counted = new Set();
  const byPerson = new Map();
  for (const w of wishes) byPerson.set(w.personId, [...(byPerson.get(w.personId) ?? []), w]);
  for (const list of byPerson.values()) for (const w of [...list].sort((a, b) => a.date.localeCompare(b.date)).slice(0, limit)) counted.add(w);
  return wishes.map((wish) => {
    const key = `${wish.personId}|${wish.date}`;
    const a = planned.get(key);
    const shift = a?.shiftId ?? null;
    const met = wish.kind === 'OFF' ? !shift : wish.kind === 'DUTY' ? Boolean(shift)
      : wish.kind === 'SHIFT' ? shift === wish.shiftId : shift !== wish.shiftId;
    if (!counted.has(wish)) return { wish, status: 'uncounted', reason: 'limit', planned: shift };
    if (met) return { wish, status: 'met', reason: null, planned: shift };
    const kind = wish.kind === 'SHIFT' ? restricted?.(wish.personId, wish.date, wish.shiftId) : null;
    const reason = a?.pinned || fixedDay.has(key) ? 'fixed' : absent.has(key) ? 'absent'
      : kind === 'NEVER' ? 'never' : kind === 'ON_REQUEST' ? 'onRequest' : 'other';
    return { wish, status: 'unmet', reason, planned: shift };
  });
}

/** The people with wishes, by name, for the person filter of the wish overview: [{ id, name, count }]. */
export function wishPeople(wishes, nameOf) {
  const counts = new Map();
  for (const w of wishes) counts.set(w.personId, (counts.get(w.personId) ?? 0) + 1);
  return [...counts].map(([id, count]) => ({ id, name: nameOf(id), count })).sort((a, b) => a.name.localeCompare(b.name, 'de') || a.id.localeCompare(b.id));
}

/** The rows of the wish overview: by name, then date; with a person id only that person's. */
export function overviewRows(results, nameOf, personId = '') {
  return results.filter((r) => !personId || r.wish.personId === personId)
    .sort((a, b) => nameOf(a.wish.personId).localeCompare(nameOf(b.wish.personId), 'de') || a.wish.personId.localeCompare(b.wish.personId)
      || a.wish.date.localeCompare(b.wish.date));
}

/** Met of the counted wishes among these results: { met, total }. */
export function metOfCounted(results) {
  const counted = results.filter((r) => r.status === 'met' || r.status === 'unmet');
  return { met: counted.filter((r) => r.status === 'met').length, total: counted.length };
}
