// In-memory imitation of the backend REST API (docs/api.md) for frontend development and screenshots.
// The "solver" is a simple greedy fill, good enough to produce plausible plans, gaps and statistics.
import { addDays, dayCode, epochMinutes, formatLocalDateTime, isWeekend, monthDates, parseLocalDateTime, parseTime, shiftHours,
  shiftInterval, weekday } from '../src/lib/dates.js';
import { CONSTRAINTS, DEFAULT_RULES, TEMPLATE, makeDataset } from './mock-data.mjs';
import { foldDataset } from '../src/lib/area-states.js';

export function createMockApi({ dataset: initial = null, month = '2026-12', desktop = false, updateSource = '', askUpdates = false,
  release = '', plugins = [], empty = false, backupTime = '' } = {}) {
  // empty: start without any data, like a new installation (the demo data still load the dataset or the generated one)
  // plugins: [{ manifest, route(method, path, body, role, query) → { status, body } | null }], all off at the start;
  // route.load(request, preview) → an error answer or null: the plugin's import source checks the request (without it:
  // a JSON file in an allowed folder, { root, file })
  const extensions = new Map(plugins.map((p) => [p.manifest.id, { ...p, enabled: false }]));
  // folders plugins may read: one on the "server" while plugins are there, the desktop user's picks
  const roots = plugins.length && !desktop ? ['/srv/dispofold/quellen'] : [];
  const folders = { '': [{ name: '2027', dir: true }], 2027: [{ name: 'daten.json', dir: false }] };
  let dataset = empty ? { format: 'dispofold/dataset', version: 1, source: '', areas: [], shifts: [], demand: [], holidays: [],
    absenceTypes: [], people: [], restrictions: [], history: [], periods: [] }
    : initial ? structuredClone(initial) : makeDataset(month);
  /** A person's restrictions: the exceptions of the folded view and one every-day row per shift of each stated area. */
  const setStates = (view, personId, areaIds, states) => {
    const own = (view.restrictions ?? []).filter((r) => r.personId === personId);
    for (const [areaId, kind] of Object.entries(states ?? {})) {
      if (!kind || !(areaIds ?? []).includes(areaId)) continue;
      for (const s of dataset.shifts.filter((x) => x.areaId === areaId)) {
        if (!own.some((r) => r.shiftId === s.id && !Number(r.weekday ?? 0) && !r.validFrom && !r.validTo && r.kind === kind)) {
          own.push({ personId, shiftId: s.id, category: null, weekday: 0, kind, validFrom: null, validTo: null });
        }
      }
    }
    dataset.restrictions = [...dataset.restrictions.filter((r) => r.personId !== personId), ...own];
  };
  let rules = structuredClone(DEFAULT_RULES);
  let rulesRevision = 0;
  const periods = new Map(dataset.periods.map((p) => [p.month, p]));
  // Daten page: the master data of the last import (baseline) and whether they were changed since (PUT people)
  const masterOf = (d) => structuredClone({ ...d, periods: [] });
  let baseline = masterOf(dataset);
  let applied = null; // the section appliedCorrections of the last import, null without one
  let loadedCorrections = null; // a loaded corrections file waiting for an import through a source: { text, at }
  let changedSinceImport = false;
  const plans = new Map();
  const solving = new Map(); // month -> { started, limitMs }

  const shiftsById = () => new Map(dataset.shifts.map((s) => [s.id, s]));
  /** Like the backend: an open month plans no resting shift, the duties it has on one stay. */
  const rests = (shiftId) => dataset.shifts.some((s) => s.id === shiftId && s.resting);
  /** Like the backend: a newer version only for what an older program would get wrong. */
  const setVersion = () => { dataset.version = dataset.demand.some((x) => x.nextDay) ? 4 : dataset.shifts.some((s) => s.resting) ? 3 : 2; };
  const restingRefused = (status, code, x) => err(status, 'Die Schicht ruht', code, { shiftId: x.shiftId, personId: x.personId, date: x.date });
  const holidaySet = () => new Set(dataset.holidays.map((h) => h.date));
  const emptyPeriod = (m) => ({ month: m, absences: [], wishes: [], fixed: [], previousDuties: [] });
  const emptyPlan = (m) => ({ format: 'dispofold/plan', version: 1, month: m, status: 'EMPTY', score: null, seed: 0,
    updated: new Date().toISOString(), assignments: [] });

  function demandWindows(areaId, date) {
    const hol = holidaySet().has(date);
    const rulesOfArea = dataset.demand.filter((d) => d.areaId === areaId);
    const dated = rulesOfArea.filter((d) => d.date === date);
    let active = dated;
    if (!dated.length) {
      const hasHol = rulesOfArea.some((d) => d.days?.includes('HOL'));
      const type = hol && hasHol ? 'HOL' : dayCode(date);
      active = rulesOfArea.filter((d) => !d.date && d.days?.includes(type));
    }
    return active.map((d) => {
      const day = d.nextDay ? addDays(date, 1) : date;
      const from = epochMinutes(day, parseTime(d.from));
      let to = epochMinutes(day, parseTime(d.to));
      if (to <= from) to += 1440;
      return { from, to, min: d.min, max: d.max ?? null };
    });
  }

  function greedyPlan(m, seed, cold = false) {
    const period = periods.get(m) ?? emptyPeriod(m);
    const dates = monthDates(m);
    const shifts = shiftsById();
    const blocked = new Set(period.absences.map((a) => `${a.personId}|${a.date}`));
    const fixed = new Map(period.fixed.map((f) => [`${f.personId}|${f.date}`, f]));
    const old = new Map((plans.get(m)?.assignments ?? []).filter((a) => a.pinned || (!cold && rests(a.shiftId))).map((a) => [`${a.personId}|${a.date}`, a]));
    const hours = new Map(dataset.people.map((p) => [p.id, 0]));
    const lastEnd = new Map();
    const result = [];
    const taken = new Set();
    let offset = seed % 7;
    for (const date of dates) {
      for (const p of dataset.people) {
        const k = `${p.id}|${date}`;
        const pin = fixed.get(k) ?? old.get(k);
        if (!pin) continue;
        const shiftId = pin.shiftId ?? null;
        result.push({ personId: p.id, date, shiftId, compRest: Boolean(pin.compRest), pinned: pin.pinned ?? true });
        taken.add(k);
        if (shiftId) {
          hours.set(p.id, hours.get(p.id) + shiftHours(shifts.get(shiftId)));
          lastEnd.set(p.id, shiftInterval(date, shifts.get(shiftId)).end);
        }
      }
      for (const [areaId, template] of Object.entries(TEMPLATE)) {
        const need = isWeekend(date) && areaId === 'TV' ? template.slice(0, 1) : template;
        for (const shiftId of need) {
          const sh = shifts.get(shiftId);
          if (!sh || sh.resting) continue;
          const { start, end } = shiftInterval(date, sh);
          const target = (p) => (p.weeklyHours / 5) * dates.length * 5 / 7;
          const candidates = dataset.people
            .filter((p) => p.areaIds.includes(areaId) && !taken.has(`${p.id}|${date}`) && !blocked.has(`${p.id}|${date}`))
            .filter((p) => (lastEnd.get(p.id) ?? -1e9) + rules.minDailyRestHours * 60 <= start)
            .filter((p) => hours.get(p.id) + shiftHours(sh) <= target(p) + 6)
            // like the solver: neither restricted nor only on request (restrictions by shift only in the mock)
            .filter((p) => !dataset.restrictions.some((r) => r.personId === p.id && r.shiftId === shiftId))
            .sort((a, b) => hours.get(a.id) / a.weeklyHours - hours.get(b.id) / b.weeklyHours || ((a.id.charCodeAt(4) + offset) % 5) - ((b.id.charCodeAt(4) + offset) % 5));
          const p = candidates[0];
          if (!p) continue;
          taken.add(`${p.id}|${date}`);
          hours.set(p.id, hours.get(p.id) + shiftHours(sh));
          lastEnd.set(p.id, end);
          result.push({ personId: p.id, date, shiftId, compRest: false, pinned: false });
        }
      }
      offset++;
      for (const p of dataset.people) {
        const k = `${p.id}|${date}`;
        if (taken.has(k)) continue;
        const er = p.compRestBalance > 0 && weekday(date) === 3 && !blocked.has(k);
        result.push({ personId: p.id, date, shiftId: null, compRest: er, pinned: false });
      }
    }
    return result;
  }

  function coverage(m, areaId) {
    const plan = plans.get(m);
    const shifts = shiftsById();
    const dates = monthDates(m);
    // like the backend: the demand of the days of the month, that of the last day also where it lies on the day after
    const windows = dates.flatMap((d) => demandWindows(areaId, d));
    const duties = [...(plan?.assignments ?? []), ...(periods.get(m)?.previousDuties ?? [])]
      .filter((a) => a.shiftId && shifts.get(a.shiftId)?.areaId === areaId)
      .map((a) => shiftInterval(a.date, shifts.get(a.shiftId)));
    const monthStart = epochMinutes(dates[0]);
    const monthEnd = epochMinutes(addDays(dates.at(-1), 1));
    const end = Math.max(monthEnd, ...windows.map((w) => w.to));
    const cuts = new Set([monthStart, monthEnd, end]);
    for (const w of [...windows, ...duties.map((d) => ({ from: d.start, to: d.end }))]) {
      if (w.from > monthStart && w.from < end) cuts.add(w.from);
      if (w.to > monthStart && w.to < end) cuts.add(w.to);
    }
    const sorted = [...cuts].sort((a, b) => a - b);
    const segments = [];
    for (let i = 0; i + 1 < sorted.length; i++) {
      const from = sorted[i];
      const to = sorted[i + 1];
      const active = windows.filter((w) => w.from <= from && w.to >= to);
      const required = active.reduce((s, w) => s + w.min, 0);
      const maxes = active.map((w) => w.max);
      const max = active.length && maxes.every((x) => x != null) ? maxes.reduce((a, b) => a + b, 0) : null;
      const planned = duties.filter((d) => d.start <= from && d.end >= to).length;
      if (required === 0 && (planned === 0 || (from >= monthEnd && !active.length))) continue;
      const last = segments.at(-1);
      if (last && last.to === from && last.required === required && last.max === max && last.planned === planned) last.to = to;
      else segments.push({ areaId, from, to, required, max, planned });
    }
    return segments.map((sg) => ({ ...sg, from: formatLocalDateTime(sg.from) + ':00', to: formatLocalDateTime(sg.to) + ':00' }));
  }

  /**
   * Who could take a duty in a gap: everybody of the area whose day is free, with each shift of the area overlapping
   * the span that is not restricted for the person (onRequest: only on request); regular people first, each fewest
   * hours against the target first. The mock checks no rest rules.
   */
  function candidates(m, areaId, fromText, toText) {
    let from;
    let to;
    try { from = parseLocalDateTime(fromText); to = parseLocalDateTime(toText); } catch { from = NaN; }
    if (!(to > from)) return err(400, 'Zeitraum von bis erwartet', 'candidates.span');
    if (!dataset.areas.some((x) => x.id === areaId)) return err(404, 'Unbekannter Bereich', 'area.unknown', { areaId });
    const busy = new Set((plans.get(m)?.assignments ?? []).filter((x) => x.shiftId || x.pinned || x.compRest).map((x) => `${x.personId}|${x.date}`));
    for (const x of periods.get(m)?.absences ?? []) busy.add(`${x.personId}|${x.date}`);
    const out = [];
    for (const p of dataset.people.filter((x) => x.areaIds.includes(areaId))) {
      const own = dataset.restrictions.filter((r) => r.personId === p.id && r.shiftId);
      let stats = null;
      for (const shift of dataset.shifts.filter((s) => s.areaId === areaId && !s.resting)) {
        for (const date of monthDates(m)) {
          const rule = own.find((r) => r.shiftId === shift.id && (!r.weekday || r.weekday === weekday(date)));
          if (rule?.kind === 'NEVER') continue;
          const iv = shiftInterval(date, shift);
          if (iv.start >= to || iv.end <= from || busy.has(`${p.id}|${date}`)) continue;
          stats ??= personStats(m, p);
          out.push({ personId: p.id, date, shiftId: shift.id, plannedHours: Math.round(stats.plannedHours * 10) / 10,
            targetHours: Math.round(stats.targetHours * 10) / 10, onRequest: rule?.kind === 'ON_REQUEST' });
        }
      }
    }
    return json(out.sort((x, y) => Number(x.onRequest) - Number(y.onRequest) || (x.plannedHours - x.targetHours) - (y.plannedHours - y.targetHours)
      || x.personId.localeCompare(y.personId) || x.shiftId.localeCompare(y.shiftId)));
  }

  /**
   * "Nur Lücken füllen" in the mock: every cell stays, a missing person of a gap gets the first free person of the
   * area (no absence, no duty that day, the shift not restricted) on the first shift of the area that overlaps it.
   */
  function fillGaps(m) {
    const plan = plans.get(m);
    const absent = new Set((periods.get(m)?.absences ?? []).map((x) => `${x.personId}|${x.date}`));
    const byKey = new Map(plan.assignments.map((x) => [`${x.personId}|${x.date}`, x]));
    const last = monthDates(m).at(-1);
    for (const g of analysis(m).gaps) {
      // a gap after the month: only a duty of its last day reaches it
      const date = g.from.slice(0, 10) > last ? last : g.from.slice(0, 10);
      const from = parseLocalDateTime(g.from);
      const to = parseLocalDateTime(g.to);
      const shift = dataset.shifts.find((s) => s.areaId === g.areaId && !s.resting && shiftInterval(date, s).start < to && shiftInterval(date, s).end > from);
      if (!shift) continue;
      for (let i = g.planned; i < g.required; i++) {
        const p = dataset.people.find((x) => x.areaIds.includes(g.areaId) && !absent.has(`${x.id}|${date}`)
          && !(byKey.get(`${x.id}|${date}`)?.shiftId || byKey.get(`${x.id}|${date}`)?.compRest || byKey.get(`${x.id}|${date}`)?.pinned)
          && !dataset.restrictions.some((r) => r.personId === x.id && r.shiftId === shift.id));
        if (!p) break;
        const cell = { personId: p.id, date, shiftId: shift.id, compRest: false, pinned: false };
        plan.assignments = plan.assignments.filter((x) => !(x.personId === p.id && x.date === date)).concat(cell);
        byKey.set(`${p.id}|${date}`, cell);
      }
    }
  }

  function personStats(m, p) {
    const plan = plans.get(m);
    const period = periods.get(m) ?? emptyPeriod(m);
    const shifts = shiftsById();
    const hol = holidaySet();
    const dates = monthDates(m);
    const mine = (plan?.assignments ?? []).filter((a) => a.personId === p.id);
    const duties = mine.filter((a) => a.shiftId);
    const absences = period.absences.filter((a) => a.personId === p.id);
    const wishes = period.wishes.filter((w) => w.personId === p.id);
    const dutyDates = new Set(duties.map((a) => a.date));
    const workdays = dates.filter((d) => weekday(d) <= 5 && !hol.has(d)).length;
    const targetHours = (p.weeklyHours / 5) * workdays;
    const creditedHours = (absences.filter((a) => weekday(a.date) <= 5).length + mine.filter((a) => a.compRest).length) * (p.weeklyHours / 5);
    const plannedHours = duties.reduce((s, a) => s + shiftHours(shifts.get(a.shiftId)), 0);
    const saturdays = dates.filter((d) => weekday(d) === 6);
    const weekendsWorked = saturdays.filter((d) => dutyDates.has(d) || dutyDates.has(addDays(d, 1))).length;
    const met = wishes.filter((w) => (w.kind === 'OFF' ? !dutyDates.has(w.date) : w.kind === 'DUTY' ? dutyDates.has(w.date)
      : w.kind === 'SHIFT' ? duties.some((a) => a.date === w.date && a.shiftId === w.shiftId)
        : !duties.some((a) => a.date === w.date && a.shiftId === w.shiftId))).length;
    const hist = dataset.history.filter((h) => h.personId === p.id);
    const sum = (k) => hist.reduce((s, h) => s + h[k], 0);
    const compRestPlanned = mine.filter((a) => a.compRest).length;
    const compRestEarned = duties.filter((a) => hol.has(a.date) && weekday(a.date) !== 7).length;
    let singleDays = 0;
    for (const a of duties) if (!dutyDates.has(addDays(a.date, -1)) && !dutyDates.has(addDays(a.date, 1))) singleDays++;
    const round = (x) => Math.round(x * 100) / 100;
    const share = (key) => {
      const out = {};
      for (const a of duties) { const k = key(a); out[k] = (out[k] ?? 0) + 1; }
      return Object.fromEntries(Object.entries(out).map(([k, n]) => [k, Math.round((n / duties.length) * 1000) / 1000]));
    };
    return {
      plannedMix: duties.length ? { categories: share((a) => shifts.get(a.shiftId).category), areas: share((a) => shifts.get(a.shiftId).areaId) } : null,
      personId: p.id, targetHours: round(targetHours), creditedHours: round(creditedHours), plannedHours: round(plannedHours),
      // like the backend: plus hours lower the goal, minus hours raise it
      goalHours: round(targetHours - p.hoursAccount * 0.5), scaledGoalHours: round((targetHours - p.hoursAccount * 0.5) * 0.92),
      accountBefore: p.hoursAccount, accountAfter: round(p.hoursAccount + plannedHours + creditedHours - targetHours),
      duties: duties.length, nights: duties.filter((a) => shifts.get(a.shiftId).category === 'NIGHT').length,
      weekendsWorked, weekendsOff: saturdays.length - weekendsWorked,
      holidays: duties.filter((a) => hol.has(a.date)).length, unpopular: duties.filter((a) => shifts.get(a.shiftId).unpopular).length,
      wishes: wishes.length, wishesMet: met, compRestPlanned, compRestEarned,
      compRestBalanceAfter: p.compRestBalance + compRestEarned - compRestPlanned, singleDays,
      historyNights: sum('nights'), historyWeekends: sum('weekendsWorked'), historyHolidays: sum('holidays'),
      historyUnpopular: sum('unpopular'), historyWishes: sum('wishes'), historyWishesMet: sum('wishesMet'),
      ...nightComparison(m, p),
      ...fairnessLoads(m, p),
      // the account at the end of the previous half-year; for the first person a rest that does not fit and a day
      // credited without the replaced duty
      periodBalance: p.hoursAccount,
      ...(p.id === 'P0001' ? { accountRest: 6.5, accountCap: 184.8, creditFallbackDays: 1 } : {}),
    };
  }

  /**
   * Like the backend: weekends, holidays and unpopular duties of this and the history months per 30 available days
   * at 40 h; null when not compared (no available day, or unpopular duties without such a shift in the areas).
   */
  function fairnessLoads(m, p) {
    const shifts = shiftsById();
    const hol = holidaySet();
    const absent = (periods.get(m)?.absences ?? []).filter((a) => a.personId === p.id).length;
    const hist = dataset.history.filter((h) => h.personId === p.id);
    const days = monthDates(m).length - absent + hist.length * 30;
    const duties = (plans.get(m)?.assignments ?? []).filter((a) => a.personId === p.id && shifts.get(a.shiftId));
    const dates = new Set(duties.map((a) => a.date));
    const weekends = monthDates(m).filter((d) => weekday(d) === 6 && (dates.has(d) || dates.has(addDays(d, 1)))).length;
    const load = (count, histKey) => (monthDates(m).length > absent
      ? Math.round(((count + hist.reduce((s, h) => s + h[histKey], 0)) * 30 * 40) / (p.weeklyHours || 40) / days * 100) / 100 : null);
    const unpopular = duties.filter((a) => shifts.get(a.shiftId).unpopular).length;
    const canUnpopular = dataset.shifts.some((s) => s.unpopular && p.areaIds.includes(s.areaId));
    return { weekendLoad: load(weekends, 'weekendsWorked'), holidayLoad: load(duties.filter((a) => hol.has(a.date)).length, 'holidays'),
      unpopularLoad: canUnpopular || unpopular ? load(unpopular, 'unpopular') : null };
  }

  /** Overstaffing above a maximum, a match of no person (like the backend's overstaffing). */
  function overstaffing(m) {
    const out = [];
    for (const area of dataset.areas) {
      for (const sg of coverage(m, area.id)) {
        if (sg.max == null || sg.planned <= sg.max) continue;
        out.push({ personId: null, constraintId: 'overstaffing', level: 'MEDIUM', date: sg.from.slice(0, 10),
          score: -(sg.planned - sg.max) * (parseLocalDateTime(sg.to) - parseLocalDateTime(sg.from)), code: 'hit.overstaffing',
          params: { areaId: area.id, planned: sg.planned, upper: sg.max, from: sg.from.slice(11, 16), to: sg.to.slice(11, 16) } });
      }
    }
    return out;
  }

  /** Like the backend: why a person is outside the night comparison ('NEVER', 'MIX'), null when in it. */
  function nightExclusion(m, p) {
    const dates = monthDates(m);
    const nights = dataset.shifts.filter((x) => x.category === 'NIGHT' && p.areaIds.includes(x.areaId));
    const never = (x) => dataset.restrictions.some((r) => r.personId === p.id && r.kind === 'NEVER' && !r.weekday
      && (!r.validFrom || r.validFrom <= dates[0]) && (!r.validTo || r.validTo >= dates.at(-1))
      && (r.shiftId ? r.shiftId === x.id : r.category === x.category));
    const everyDay = (f) => [1, 2, 3, 4, 5, 6, 7].every((d) => (f.weekdays ?? []).map(Number).includes(d));
    if ((p.familyRules ?? []).some((f) => f.noNights && everyDay(f)) || nights.every(never)) return 'NEVER';
    if ((rules.nightDistribution ?? 'HABIT') === 'HABIT' && Object.keys(p.shiftMix?.categories ?? {}).length) return 'MIX';
    return null;
  }

  /** Night load as the solver compares it: nights of this and the history months per 30 available days at 40 h. */
  function nightComparison(m, p) {
    const shifts = shiftsById();
    const absences = periods.get(m)?.absences ?? [];
    const load = (q) => {
      const hist = dataset.history.filter((h) => h.personId === q.id);
      const nights = (plans.get(m)?.assignments ?? []).filter((a) => a.personId === q.id && shifts.get(a.shiftId)?.category === 'NIGHT').length
        + hist.reduce((s, h) => s + h.nights, 0);
      const days = monthDates(m).length - absences.filter((a) => a.personId === q.id).length + (hist.length * 365.25) / 12;
      return (nights * 30 * 40) / (q.weeklyHours || 40) / days;
    };
    const loads = dataset.people.filter((q) => !nightExclusion(m, q)).map(load);
    const round = (x) => Math.round(x * 100) / 100;
    const reason = nightExclusion(m, p);
    return { nightPool: !reason, nightReason: reason, nightLoad: reason ? null : round(load(p)),
      nightMean: loads.length ? round(loads.reduce((a, b) => a + b, 0) / loads.length) : null };
  }

  function weightOf(id) {
    return rules.weights[id] ?? CONSTRAINTS.find((c) => c.id === id)?.defaultWeight ?? 1;
  }

  function hitsOf(m, p, stats) {
    const plan = plans.get(m);
    const period = periods.get(m) ?? emptyPeriod(m);
    const shifts = shiftsById();
    const hits = [];
    const diff = stats.plannedHours + stats.creditedHours - stats.targetHours;
    if (Math.abs(diff) > 2) {
      hits.push({ constraintId: 'targetHours', level: 'SOFT', date: null, score: -Math.round(Math.abs(diff) * weightOf('targetHours')),
        text: `Geplant und angerechnet ${diff > 0 ? 'über' : 'unter'} Soll um ${Math.abs(diff).toFixed(1)} h.` });
    }
    const label = (id) => { const s = shifts.get(id); return s ? `${s.code} (${s.start}-${s.end})` : id; };
    for (const a of (plan?.assignments ?? []).filter((x) => x.personId === p.id && x.shiftId)) {
      const sh = shifts.get(a.shiftId);
      hits.push({ constraintId: 'demand', level: 'MEDIUM', date: a.date, score: 0,
        text: `${label(a.shiftId)} deckt Bedarf im Bereich ${sh.areaId}.` });
      if (a.pinned) hits.push({ constraintId: 'pinned', level: 'SOFT', date: a.date, score: 0, text: 'Von Hand fixiert.' });
      if (sh.unpopular) hits.push({ constraintId: 'fairUnpopular', level: 'SOFT', date: a.date, score: -weightOf('fairUnpopular'),
        text: `Fair verteilter Dienst, Person hat in den letzten Monaten ${stats.historyUnpopular} gemacht.` });
    }
    for (const w of period.wishes.filter((x) => x.personId === p.id)) {
      const a = plan?.assignments.find((x) => x.personId === p.id && x.date === w.date);
      const working = Boolean(a?.shiftId);
      const ok = w.kind === 'OFF' ? !working : w.kind === 'DUTY' ? working : w.kind === 'SHIFT' ? a?.shiftId === w.shiftId : a?.shiftId !== w.shiftId;
      const id = 'wishes';
      const what = { OFF: 'frei', DUTY: 'Dienst', SHIFT: `Schicht ${label(w.shiftId)}`, NOT_SHIFT: `nicht ${label(w.shiftId)}` }[w.kind];
      hits.push({ constraintId: id, level: 'SOFT', date: w.date, score: ok ? 0 : -weightOf(id),
        text: ok ? `Wunsch „${what}“ erfüllt.` : `Wunsch „${what}“ nicht erfüllt, Bedarf hatte Vorrang.` });
    }
    if (stats.singleDays > 0) hits.push({ constraintId: 'blockLength', level: 'SOFT', date: null, score: -stats.singleDays * weightOf('blockLength'),
      text: `${stats.singleDays} Einzeldienst(e) ohne Nachbardienst.` });
    return hits;
  }

  function analysis(m) {
    const plan = plans.get(m);
    const gaps = [];
    let overstaffedHours = 0;
    const hours = (sg) => (parseLocalDateTime(sg.to) - parseLocalDateTime(sg.from)) / 60; // epoch minutes
    for (const area of dataset.areas) {
      for (const sg of coverage(m, area.id)) {
        if (sg.planned < sg.required) gaps.push({ areaId: area.id, from: sg.from, to: sg.to, required: sg.required, planned: sg.planned });
        overstaffedHours += Math.max(0, sg.planned - (sg.max ?? sg.required)) * hours(sg);
      }
    }
    const people = dataset.people.map((p) => personStats(m, p));
    const constraints = CONSTRAINTS.map((c) => {
      let matches = 0;
      if (c.id === 'demand') matches = gaps.length;
      else if (c.level === 'SOFT') matches = people.reduce((s, st) => s + (c.id === 'wishes' ? st.wishes - st.wishesMet : c.id === 'blockLength' ? st.singleDays : c.id === 'fairUnpopular' ? st.unpopular : 0), 0);
      const w = weightOf(c.id);
      const score = c.id === 'demand' ? -gaps.reduce((s, g) => s + (g.required - g.planned) * (parseLocalDateTime(g.to) - parseLocalDateTime(g.from)), 0) : c.level === 'SOFT' ? -matches * w : 0;
      return { id: c.id, level: c.level, label: c.label, weight: w, score, matches };
    });
    const uncoveredHours = gaps.reduce((sum, g) => sum + (g.required - g.planned) * hours(g), 0);
    return { score: plan?.score ?? null, hardViolations: 0, constraints, gaps, people, uncoveredHours, overstaffedHours,
      singleDaysOff: people.reduce((s, st) => s + st.singleDays, 0), blockDays: people.reduce((s, st) => s + st.singleDays * 2, 0) };
  }

  function scoreFor(m) {
    const a = analysis(m);
    const medium = a.constraints.find((c) => c.id === 'demand').score;
    const soft = a.constraints.filter((c) => c.level === 'SOFT').reduce((s, c) => s + c.score, 0);
    return `0hard/${medium}medium/${soft}soft`;
  }

  function planState(m) {
    const run = solving.get(m);
    const plan = plans.get(m) ?? emptyPlan(m);
    const restingDuties = plan.status === 'CLOSED' ? [] : plan.assignments.filter((a) => rests(a.shiftId));
    if (run) {
      const elapsed = Date.now() - run.started;
      if (elapsed >= run.limitMs) {
        solving.delete(m);
        plan.status = run.stopped ? 'STOPPED' : 'SOLVED';
        plan.stopReason = run.stopped ? 'STOP' : undefined;
        plan.score = scoreFor(m);
      } else {
        return { plan, restingDuties, solving: true, elapsedMillis: elapsed, hardViolations: Math.max(0, 3 - Math.floor(elapsed / 1000)) };
      }
    }
    return { plan, restingDuties, solving: false, elapsedMillis: 0, hardViolations: 0, stale: stale.has(m), issued: issued.get(m) ?? null, timeLimitReached: false };
  }

  function toCsv(m) {
    const plan = plans.get(m);
    const shifts = shiftsById();
    const rows = ['personId;date;shift;compRest;pinned'];
    for (const a of plan?.assignments ?? []) rows.push([a.personId, a.date, a.shiftId ? shifts.get(a.shiftId)?.code : '', a.compRest, a.pinned].join(';'));
    return rows.join('\n');
  }

  // Desktop mode: update state of the program (see docs/api.md, desktop endpoints).
  const releasePage = (v) => `https://github.com/mschabhuettl/dispofold/releases/tag/v${v}`;
  const NEXT = { version: '1.3.0', notes: 'Neue Auswertung der Wochenenden.\nKleinere Korrekturen.', title: 'Dispofold 1.3.0',
    url: releasePage('1.3.0') };
  // no update source by default: the program never goes online (the start check reports noSource, not a fault);
  // ask: no settings saved yet (askUpdates), the page asks once whether to check automatically
  const update = { current: '1.2.0', source: updateSource, checkOnStart: true, available: null,
    errorCode: null, errorParams: null, error: null, ask: askUpdates && !updateSource,
    releases: 'https://api.github.com/repos/mschabhuettl/dispofold/releases/latest' };
  // Server build: what the server's release check found (GET /api/release, planners only)
  const serverRelease = { current: '1.2.0', available: release ? { version: release, title: `Dispofold ${release}`,
    notes: 'Neu\n- Auswertung der Wochenenden in der Fairness-Übersicht\n- Kleinere Korrekturen', url: releasePage(release) } : null };
  const check = () => {
    Object.assign(update, { available: null, errorCode: null, errorParams: null, error: null });
    if (!update.source) Object.assign(update, { errorCode: 'desktop.update.noSource', error: 'Keine Update-Quelle' });
    else if (/^https?:\/\/offline/.test(update.source)) {
      Object.assign(update, { errorCode: 'desktop.update.sourceUnreachable', error: 'Update-Quelle nicht erreichbar' });
    } else update.available = update.current === NEXT.version ? null : NEXT;
  };
  check();
  let downUntil = 0;
  const restart = (version) => {
    update.current = version;
    update.available = null;
    downUntil = Date.now() + 4000; // the program is "restarting" for a few seconds
  };

  const json = (body, status = 200) => ({ status, body });
  // the full backup (docs/api.md, "Vollsicherung"): a mock file holds its password in plain text, the real one is
  // encrypted; each request takes a moment, so that the page shows its running time
  const BACKUP_MAGIC = 'DISPOFOLD-MOCK-SICHERUNG\n';
  let backupError = null;
  const backupStatus = { 'backup.password': 400, 'backup.passwordInvalid': 400, 'backup.invalid': 400, 'backup.unreadable': 400,
    'backup.newer': 400, 'backup.valueTooLarge': 409, 'backup.busy': 409, 'backup.solving': 409, 'backup.uploadTimeout': 400,
    'backup.tooLarge': 413, 'backup.noSpace': 503, 'backup.noTempDir': 503, 'backup.noCreateRight': 503, 'backup.noWriteRight': 503, 'backup.writeFailed': 503, 'backup.rolledBack': 500, 'backup.autoFailed': 500, 'data.tooLarge': 422 };
  // when a backup is made: backupTime if given, for pictures that stay the same
  const backupNow = () => (backupTime ? new Date(backupTime) : new Date());
  // the time in the name of a backup as the server writes it: UTC, marked Z
  const stamp = (d) => `${d.toISOString().slice(0, 16).replace('T', '-').replace(':', '')}Z`;
  function fullBackup(method, what, body, headers) {
    if (method !== 'POST' || (what && what !== 'check' && what !== 'restore')) return err(404, 'Unbekannter Pfad');
    if (backupError) {
      const { code, params } = backupError;
      backupError = null;
      return { ...err(backupStatus[code] ?? 400, code, code, params), delay: 800 };
    }
    if (!what) {
      const password = String(body?.password ?? '');
      if ([...password].length < 12) return err(400, 'Passwort zu kurz', 'backup.passwordShort', { min: 12 });
      if (Buffer.byteLength(password) > 1024) return err(400, 'Passwort zu lang', 'backup.passwordLong', { max: 1024 });
      const now = backupNow();
      const head = { password, created: now.toISOString(), program: '0.58.0', edition: desktop ? 'desktop' : 'server' };
      return { status: 200, raw: Buffer.from(BACKUP_MAGIC + JSON.stringify(head)), type: 'application/octet-stream',
        download: `Dispofold-Sicherung-${stamp(now)}.dfsicherung`, delay: 1500 };
    }
    const text = Buffer.isBuffer(body) ? body.toString('utf8') : '';
    if (!text.startsWith(BACKUP_MAGIC)) return err(400, 'Keine Sicherung', 'backup.invalid');
    let head;
    try { head = JSON.parse(text.slice(BACKUP_MAGIC.length)); } catch { return err(400, 'Beschädigt', 'backup.unreadable'); }
    const given = headers['dispofold-password'];
    if (given == null) {
      return what === 'check' ? { ...json({ format: 'dispofold/backup', version: 1, verified: false }), delay: 300 }
        : err(400, 'Passwort fehlt', 'backup.password');
    }
    if (Buffer.from(given, 'base64').toString('utf8') !== head.password) return { ...err(400, 'Passwort falsch', 'backup.password'), delay: 800 };
    const summary = { format: 'dispofold/backup', version: 1, created: head.created, program: head.program, schema: '10',
      edition: head.edition, verified: true, tables: { dataset: 1, history: dataset.history.length, loaded_corrections: 0,
        period: periods.size, plan: plans.size, plugin_state: 0, rules: 1 }, millis: 1840 };
    if (what === 'check') return { ...json(summary), delay: 1800 };
    return { ...json({ ...summary, millis: 2310,
      autoBackup: desktop ? `Dispofold-Sicherung-${stamp(backupNow())}-vor-Wiederherstellen.dfsicherung` : null }), delay: 2300 };
  }
  // error scheme of docs/api.md: { code, params, error }
  const err = (status, error, code = 'mock.error', params = {}) => ({ status, body: { code, params, error } });
  const TIME = /^([01]\d|2[0-3]):[0-5]\d(:[0-5]\d)?$/;
  const DAY_CODES = ['MON', 'TUE', 'WED', 'THU', 'FRI', 'SAT', 'SUN', 'HOL'];
  /** What the backend's check of a whole dataset (DatasetValidator) finds in its shifts and demand, in its order. */
  function datasetIssues(d) {
    const issues = [];
    const add = (code, params) => issues.push({ code, params });
    const areas = new Set((d.areas ?? []).map((x) => x.id));
    const maxMinutes = Math.round(rules.maxDutyHours * 60);
    if (d.shifts && !d.shifts.length) add('import.noShifts', {});
    (d.shifts ?? []).forEach((s, index) => {
      if (!s.areaId?.trim()) add('import.missingField', { kind: 'shift', field: 'areaId', index });
      else if (!areas.has(s.areaId)) add('import.unknownArea', { kind: 'shift', shiftId: s.id, areaId: s.areaId });
      if (!s.start || !s.end) return add('import.missingTime', { shiftId: s.id });
      const minutes = shiftHours(s) * 60;
      return minutes > maxMinutes && !s.resting && add('import.shiftTooLong', { shiftId: s.id, minutes, maxMinutes });
    });
    (d.demand ?? []).forEach((r, index) => {
      const { areaId } = r;
      if (!areaId?.trim()) add('import.missingField', { kind: 'demand', field: 'areaId', index });
      else if (!areas.has(areaId)) add('import.unknownArea', { kind: 'demand', index, areaId });
      for (const field of ['from', 'to']) if (!r[field]) add('import.missingField', { kind: 'demand', field, index });
      for (const day of r.days ?? []) if (!DAY_CODES.includes(day)) add('import.badDemandDay', { areaId, index, day });
      if ((!r.date && !r.days?.length) || r.min < 0 || (r.max != null && r.max < r.min)) add('import.badDemand', { areaId, index });
      if (r.nextDay && r.from && r.to && parseTime(r.from) >= parseTime(r.to)) add('import.badNextDayWindow', { areaId, index });
    });
    return issues;
  }
  /** The answer to a change that adds findings to the dataset (those there before do not block it), else null. */
  function changeRefused(changed) {
    const before = datasetIssues(dataset).map((x) => JSON.stringify(x));
    const errors = datasetIssues(changed).filter((x) => {
      const i = before.indexOf(JSON.stringify(x));
      if (i >= 0) before.splice(i, 1);
      return i < 0;
    });
    return errors.length ? { status: 400, body: { code: 'masterdata.invalid', params: { count: errors.length },
      error: 'Die Änderung enthält Fehler und wurde nicht gespeichert', errors, warnings: [] } } : null;
  }
  const badFormat = (kind) => err(400, 'Eintrag im falschen Format', 'masterdata.format', { kind });
  const timesReadable = (...times) => times.every((x) => !x || TIME.test(x));
  const dateReadable = (x) => x == null || (!Number.isNaN(Date.parse(x)) && new Date(x).toISOString().startsWith(x));
  const countReadable = (n) => n == null || Number.isInteger(n);
  /** The month being planned: while it runs no shift goes or starts to rest. */
  const busyMonth = () => [...solving.keys()].sort().find((m) => planState(m).solving);
  /** Where the months have a shift: the lists of each month, for removing it (closed months keep theirs). */
  function shiftReferences(id) {
    const closed = [];
    const open = [];
    let count = 0;
    for (const m of [...new Set([...periods.keys(), ...plans.keys()])].sort()) {
      const lists = [...['wishes', 'fixed', 'previousDuties'].map((k) => [periods.get(m), k]), [plans.get(m), 'assignments']];
      const used = lists.filter(([owner, k]) => owner?.[k]?.some((x) => x.shiftId === id));
      if (!used.length) continue;
      if (plans.get(m)?.status === 'CLOSED') { closed.push(m); continue; }
      open.push(m);
      for (const [owner, k] of used) count += owner[k].filter((x) => x.shiftId === id).length;
    }
    count += dataset.restrictions.filter((r) => r.shiftId === id).length;
    return { closed, open, count, drop: () => {
      dataset.restrictions = dataset.restrictions.filter((r) => r.shiftId !== id);
      for (const m of open) {
        for (const [owner, k] of [...['wishes', 'fixed', 'previousDuties'].map((x) => [periods.get(m), x]), [plans.get(m), 'assignments']]) {
          if (owner?.[k]) owner[k] = owner[k].filter((x) => x.shiftId !== id);
        }
      }
    } };
  }
  const revisions = new Map(); // month -> revision of the period
  let masterRevision = 0; // revision of the master data
  /** The first day an excluded person is not planned: after the last closed month, else the first planning month. */
  const exclusionStart = () => {
    const closed = [...plans.values()].filter((p) => p.status === 'CLOSED').map((p) => p.month).sort();
    if (closed.length) return addDays(monthDates(closed.at(-1)).at(-1), 1);
    return `${[...periods.keys()].sort()[0] ?? month}-01`;
  };
  let newPeople = 0; // ids PN1, PN2, ... of people created here
  const stale = new Set(); // months whose inputs changed after planning
  const issued = new Map(); // month -> when its plan was last printed or exported

  /** Viewers get no wishes, restrictions or family rules; absences only as the neutral "ABW". */
  const forViewer = (period) => ({ ...period, wishes: [],
    absences: (period.absences ?? []).map((x) => ({ ...x, typeCode: 'ABW' })) });

  /** Personal figures viewers do not get: wishes 0, hours account and compensatory rest null. */
  const redactStats = (s) => ({ ...s, wishes: 0, wishesMet: 0, historyWishes: 0, historyWishesMet: 0, accountBefore: null, goalHours: null, scaledGoalHours: null,
    accountAfter: null, compRestBalanceAfter: null, compRestEarned: null, chargedHours: null, creditedHours: null,
    nightPool: null, nightReason: null, nightLoad: null, nightMean: null, weekendLoad: null, holidayLoad: null, unpopularLoad: null,
    periodBalance: undefined, accountRest: undefined, accountCap: undefined, creditFallbackDays: undefined });

  // Changes made "in Dispofold" since the last import, person fields only (the backend also has restrictions,
  // removed people and demand), compared like the backend: absent and null are the same.
  const PERSON_FIELDS = ['weeklyHours', 'areaIds', 'hoursAccount', 'compRestBalance', 'familyRules', 'entryDate', 'exitDate', 'shiftMix'];
  const same = (x, y) => JSON.stringify(x ?? null) === JSON.stringify(y ?? null);
  function changes() {
    const before = new Map(baseline.people.map((p) => [p.id, p]));
    const out = [];
    for (const p of dataset.people) {
      const old = before.get(p.id);
      // a person no longer taken over has only the exclusion (see the corrections file below)
      if (old && !p.excludedFrom) for (const field of PERSON_FIELDS) if (!same(old[field], p[field])) out.push({ personId: p.id, field, value: p[field] ?? null });
    }
    const notes = dataset.people.filter((p) => !before.has(p.id)).map((p) => ({ code: 'corrections.personAdded', params: { personId: p.id } }));
    return { changed: out, notes };
  }
  /** The changes applied to a new import; a field the import changed as well is a conflict, Dispofold's value wins. */
  function keepChanges(incoming) {
    const { changed, notes } = changes();
    const merged = structuredClone(incoming);
    const was = new Map(baseline.people.map((p) => [p.id, p]));
    const conflicts = [];
    let kept = 0;
    for (const c of changed) {
      const target = merged.people.find((p) => p.id === c.personId);
      if (!target) {
        notes.push({ code: 'corrections.personMissing', params: { personId: c.personId } });
        continue;
      }
      // a value the new import already has is no conflict
      if (!same(was.get(c.personId)[c.field], target[c.field]) && !same(c.value, target[c.field])) conflicts.push({ personId: c.personId, areaId: null, field: c.field });
      target[c.field] = structuredClone(c.value);
      kept++;
    }
    return { merged, conflicts, kept, notes };
  }
  /** Pseudonymised dataset (all months) and plan: people sorted by id are P001, P002, ...; free texts neutral. */
  function anonymized(m) {
    const ids = dataset.people.map((p) => p.id).sort();
    const byId = new Map(dataset.people.map((p) => [p.id, p]));
    const pseudonym = new Map(ids.map((id, i) => [id, `P${String(i + 1).padStart(3, '0')}`]));
    const swap = (x) => (Array.isArray(x) ? x.map(swap) : x && typeof x === 'object'
      ? Object.fromEntries(Object.entries(x).map(([k, v]) => [k, k === 'personId' ? (pseudonym.get(v) ?? 'P999') : swap(v)])) : x);
    const shared = swap({ ...dataset, periods: [...periods.values()] });
    Object.assign(shared, { source: 'anonymisiert',
      areas: dataset.areas.map((x) => ({ ...x, name: x.id })),
      shifts: dataset.shifts.map((x) => ({ ...x, name: x.code })),
      absenceTypes: dataset.absenceTypes.map((x) => ({ ...x, name: x.code })),
      holidays: dataset.holidays.map((x) => ({ ...x, name: 'Feiertag' })),
      people: ids.map((id) => {
        const p = byId.get(id);
        const q = pseudonym.get(id);
        return { ...p, id: q, firstName: q, lastName: q, shortName: q, externalId: q, areaSources: undefined, familyRules: (p.familyRules ?? []).map((f) => ({ ...f, note: null })) };
      }) });
    const key = ['﻿pseudonym;id;externe_id;nachname;vorname;kuerzel', ...ids.map((id) => {
      const p = byId.get(id);
      return [pseudonym.get(id), id, p.externalId ?? '', p.lastName, p.firstName, p.shortName].join(';');
    })].join('\r\n');
    return { dataset: shared, plan: swap(plans.get(m) ?? emptyPlan(m)), key: `${key}\r\n`, people: ids.length };
  }

  /** True while the mock program "restarts" after an update. */
  handle.restarting = () => Date.now() < downUntil;
  handle.restartFor = (ms) => { downUntil = Date.now() + ms; };
  // dev only: the next request of the full backup fails with this code and params (pictures of the error states)
  handle.backupError = (code, params = {}) => { backupError = code ? { code, params } : null; };
  /** Desktop: the folder dialog of the window picked a folder. */
  handle.pickFolder = () => {
    const id = '/home/lokal/Quellen';
    if (!roots.includes(id)) roots.push(id);
    return { id };
  };

  return handle;

  /**
   * Handles one request. path without query, query as URLSearchParams, body parsed JSON (raw Buffer for uploads) or
   * null, headers as Node gives them (lower case names).
   */
  function handle(method, path, query, body, role, headers = {}) {
    const parts = path.split('/').filter(Boolean).slice(1); // drop 'api'
    const write = method !== 'GET';
    if (write && role !== 'planner') return err(403, 'Nur für Planung');
    const [a, b, c, d] = parts;
    if (a === 'me') return json(desktop ? { username: 'lokal', role, desktop: true }
      : { username: role === 'planner' ? 'planung' : 'ansicht', role, desktop: false });
    if (a === 'desktop') {
      if (!desktop) return err(404, `Unbekannter Pfad ${path}`);
      if (b === 'quit' && method === 'POST') return json(null, 204);
      if (b === 'info' && method === 'GET') return json({ edition: 'installer', dataDir: '/home/lokal/.local/share/dispofold/daten', packageCopy: false });
      if (b === 'update' && !c && method === 'GET') {
        // as the backend: only check=true asks the source
        if (query.get('check') === 'true') {
          check();
          return json({ ...update });
        }
        return json({ ...update, available: null, errorCode: null, errorParams: null, error: null });
      }
      if (b === 'update' && c === 'settings' && method === 'PUT') {
        const source = String(body?.source ?? '').trim();
        if (source && !/^https?:\/\/\S+$/.test(source) && !/^(\/|[A-Za-z]:\\|\\\\)/.test(source)) {
          return err(400, 'Die Update-Quelle muss eine http(s)-Adresse oder ein Ordner sein', 'desktop.update.sourceInvalid');
        }
        update.source = source;
        update.checkOnStart = Boolean(body?.checkOnStart);
        update.ask = false;
        return json(null, 204);
      }
      if (b === 'update' && c === 'install' && method === 'POST') {
        if (!update.available) return err(409, 'Kein Update verfügbar', 'desktop.update.noneAvailable');
        restart(update.available.version);
        return json(null, 202);
      }
      if (b === 'update' && c === 'file' && method === 'POST') {
        // body is the raw upload (Buffer); a real bundle is a ZIP file
        if (!body?.length || body[0] !== 0x50 || body[1] !== 0x4b) return err(400, 'Die Datei ist kein signiertes Dispofold-Update', 'desktop.bundle.notZip');
        restart(NEXT.version);
        return json(null, 202);
      }
    }
    if (a === 'backup') return fullBackup(method, b, body, headers);
    if (a === 'release' && !b && method === 'GET') {
      if (desktop) return err(404, `Unbekannter Pfad ${path}`);
      return role === 'planner' ? json(serverRelease) : err(403, 'Nur für Planung');
    }
    if (a === 'logout') return json(null, 204);
    if (a === 'extensions') {
      const info = (x) => ({ id: x.manifest.id, name: x.manifest.name, version: x.manifest.version, description: x.manifest.description,
        enabled: x.enabled, importSource: Boolean(x.importSource) });
      if (!b && method === 'GET') return json([...extensions.values()].filter((x) => role === 'planner' || x.enabled).map(info));
      const x = extensions.get(b);
      if (!x || method !== 'PUT') return err(404, 'Diese Erweiterung gibt es nicht', 'plugin.unknown');
      x.enabled = Boolean(body?.enabled);
      return json(info(x));
    }
    if (a === 'plugins' || (a === 'import' && b === 'plugin')) {
      const id = a === 'plugins' ? b : c;
      const x = extensions.get(id);
      if (!x?.enabled) return err(404, 'Diese Erweiterung ist nicht eingeschaltet', 'plugin.unknown');
      if (a === 'plugins') return x.route(method, parts.slice(2).join('/'), body, role, query) ?? err(404, `Unbekannter Pfad ${path}`);
      if (role !== 'planner') return err(403, 'Nur für Planung');
      const load = x.route.load ?? ((req) => (!roots.includes(req?.root) || !String(req?.file ?? '').endsWith('.json')
        ? err(404, 'Ordner oder Datei nicht gefunden', 'files.notFound') : null));
      // the plugin "loads" the dataset as it is: the same answers as an upload of it
      if (d === 'preview') return load(body, true) ?? json({ changed: changedSinceImport, kept: changedSinceImport ? 1 : 0, conflicts: [], notes: [] });
      const keep = query.get('keep') === 'true' && changedSinceImport;
      if (changedSinceImport && !keep && query.get('replace') !== 'true') {
        return load(body, true) ?? err(409, 'Die Stammdaten wurden seit dem letzten Import in Dispofold geändert', 'import.masterChanged');
      }
      const refused = load(body, false);
      if (refused) return refused;
      changedSinceImport = false;
      return json({ source: dataset.source, people: dataset.people.length, areas: dataset.areas.length, shifts: dataset.shifts.length,
        months: dataset.periods.map((p) => p.month), warnings: [], kept: keep ? 1 : 0, notes: [] });
    }
    if (a === 'files') {
      if (role !== 'planner') return err(403, 'Nur für Planung');
      if (b === 'roots' && method === 'GET') return json(roots.map((id) => ({ id })));
      const sub = query.get('path') ?? '';
      if (b === 'list' && roots.includes(query.get('root')) && folders[sub]) return json(folders[sub]);
      return err(404, 'Ordner oder Datei nicht gefunden oder nicht freigegeben', 'files.notFound');
    }
    if (a === 'dataset' && !b && method === 'GET') {
      // as the backend: stored as restrictions, read folded (the states of the areas, the rest as exceptions)
      const folded = foldDataset(dataset);
      if (role !== 'planner') {
        return json({ ...folded, revision: masterRevision, periods: [], restrictions: [], changedSinceImport, people: folded.people.map((p) => ({ ...p, familyRules: [], hoursAccount: null,
          compRestBalance: null, shiftMix: null, externalId: null, areaSources: undefined, areaStates: undefined, dutyHistory: undefined, usualLengths: undefined, areaPriority: undefined })), areas: folded.areas.map((x) => ({ ...x, priorityMode: undefined })) });
      }
      return json({ ...folded, revision: masterRevision, periods: [], changedSinceImport });
    }
    if (a === 'dataset' && (b === 'shifts' || b === 'demand') && write) {
      // as the backend, which asks for it with every change: the revision it was read with
      const given = (headers['if-match'] ?? '').replaceAll('"', '');
      const revision = /^\d+$/.test(given) ? Number(given) : null;
      if (revision == null) return err(428, 'Revision der Stammdaten fehlt', 'masterdata.revisionMissing');
      if (revision !== masterRevision) return err(409, 'Die Stammdaten wurden inzwischen geändert, bitte neu laden', 'masterdata.conflict', { revision: masterRevision });
    }
    if (a === 'dataset' && b === 'area-states' && method === 'PUT') {
      if (!Array.isArray(body)) return err(400, 'Bereiche im falschen Format', 'masterdata.format');
      const view = foldDataset(dataset);
      for (const row of body) {
        const p = dataset.people.find((x) => x.id === row.personId);
        if (!p) return err(404, `Person ${row.personId} nicht gefunden`, 'masterdata.unknown');
        const areas = row.areaIds ?? p.areaIds;
        if (p.shiftMix?.areas) {
          for (const gone of p.areaIds.filter((x) => !areas.includes(x))) delete p.shiftMix.areas[gone];
        }
        p.areaIds = [...areas];
        setStates(view, p.id, areas, row.areaStates ?? {});
      }
      changedSinceImport = true;
      return json({ revision: ++masterRevision, key: String(body.length) });
    }
    if (a === 'dataset' && b === 'usual-lengths' && method === 'PUT') {
      if (!Array.isArray(body)) return err(400, 'Übliche Dienstlängen im falschen Format', 'masterdata.format');
      const people = body.map((row) => dataset.people.find((x) => x.id === row.personId));
      const missing = body.find((row, n) => !people[n]);
      if (missing) return err(404, `Person ${missing.personId} nicht gefunden`, 'masterdata.unknown');
      body.forEach((row, n) => {
        if (row.usualLengths?.length) people[n].usualLengths = [...row.usualLengths];
        else delete people[n].usualLengths;
      });
      changedSinceImport = true;
      return json({ revision: ++masterRevision, key: String(body.length) });
    }
    if (a === 'dataset' && b === 'areas' && d === 'priority' && method === 'PUT') {
      const area = dataset.areas.find((x) => x.id === c);
      if (!area) return err(404, `Bereich ${c} nicht gefunden`, 'masterdata.unknown');
      const listed = body.groups.flat();
      const members = dataset.people.filter((p) => p.areaIds.includes(c)).map((p) => p.id);
      if (body.groups.some((g) => !g.length) || new Set(listed).size !== listed.length || listed.some((id) => !members.includes(id))) {
        return err(400, 'Vorrang ungültig', 'masterdata.priority', { area: c });
      }
      for (const p of dataset.people) {
        const place = body.groups.findIndex((g) => g.includes(p.id)) + 1;
        const { [c]: old, ...others } = p.areaPriority ?? {};
        const own = place ? { ...others, [c]: place } : others;
        if (Object.keys(own).length) p.areaPriority = own;
        else delete p.areaPriority;
      }
      if (body.mode === 'HARD') area.priorityMode = 'HARD';
      else delete area.priorityMode;
      changedSinceImport = true;
      return json({ revision: ++masterRevision, key: c, item: area });
    }
    // master data of people as docs/api.md (answers { revision, key, item }); the revision is counted but not checked
    if (a === 'dataset' && b === 'people' && d === 'restrictions' && method === 'PUT') {
      if (!dataset.people.some((p) => p.id === c)) return err(404, `Person ${c} nicht gefunden`, 'masterdata.unknown');
      // the exceptions as sent; the states of the areas stay
      const view = foldDataset(dataset);
      const person = view.people.find((p) => p.id === c);
      setStates({ ...view, restrictions: body.map((r) => ({ ...r, personId: c })) }, c, person.areaIds, person.areaStates ?? {});
      changedSinceImport = true;
      return json({ revision: ++masterRevision, key: c, item: body });
    }
    if (a === 'dataset' && b === 'people' && d === 'excluded' && method === 'PUT') {
      const p = dataset.people.find((x) => x.id === c);
      if (!p) return err(404, `Person ${c} nicht gefunden`, 'masterdata.unknown');
      if (body === true) p.excludedFrom ??= exclusionStart();
      else delete p.excludedFrom;
      changedSinceImport = true;
      return json({ revision: ++masterRevision, key: c, item: p });
    }
    if (a === 'dataset' && b === 'people' && !c && method === 'POST') {
      const item = { ...body, id: `PN${++newPeople}` };
      delete item.areaStates;
      dataset.people.push(item);
      setStates({ restrictions: [] }, item.id, item.areaIds ?? [], body.areaStates ?? {});
      changedSinceImport = true;
      return json({ revision: ++masterRevision, key: item.id, item });
    }
    if (a === 'dataset' && b === 'people' && c && !d && method === 'DELETE') {
      if (!dataset.people.some((p) => p.id === c)) return err(404, `Person ${c} nicht gefunden`, 'masterdata.unknown');
      dataset.people = dataset.people.filter((p) => p.id !== c);
      dataset.restrictions = dataset.restrictions.filter((r) => r.personId !== c);
      changedSinceImport = true;
      return json({ revision: ++masterRevision, key: c });
    }
    if (a === 'dataset' && b === 'people' && c && !d && method === 'PUT') {
      const i = dataset.people.findIndex((p) => p.id === c);
      if (i < 0) return err(404, `Person ${c} nicht gefunden`);
      // excludedFrom is set and cleared only with PUT .../excluded
      const item = { ...body, id: c };
      delete item.excludedFrom;
      if (dataset.people[i].excludedFrom) item.excludedFrom = dataset.people[i].excludedFrom;
      // where the areas come from: only an import writes it
      delete item.areaSources;
      if (dataset.people[i].areaSources) item.areaSources = dataset.people[i].areaSources;
      // the usual lengths: a body without them keeps the old ones
      if (!('usualLengths' in body) && dataset.people[i].usualLengths) item.usualLengths = dataset.people[i].usualLengths;
      // the places in the orders of the areas: the same, without those of areas the person no longer has
      if (!('areaPriority' in body) && dataset.people[i].areaPriority) item.areaPriority = dataset.people[i].areaPriority;
      if (item.areaPriority) item.areaPriority = Object.fromEntries(Object.entries(item.areaPriority).filter(([x]) => item.areaIds.includes(x)));
      // the states of the areas: stored as restrictions; a body without them keeps the old ones
      const view = foldDataset(dataset);
      const states = 'areaStates' in body ? body.areaStates ?? {} : view.people.find((p) => p.id === c).areaStates ?? {};
      delete item.areaStates;
      dataset.people[i] = item;
      setStates(view, c, item.areaIds, states);
      changedSinceImport = true;
      return json({ revision: ++masterRevision, key: c, item: dataset.people[i] });
    }
    if (a === 'dataset' && b === 'shifts' && c && (method === 'PUT' || method === 'DELETE')) {
      const i = dataset.shifts.findIndex((s) => s.id === c);
      if (i < 0) return err(404, 'Unbekannter Eintrag', 'masterdata.unknown', { kind: 'shift', key: c });
      const planning = busyMonth();
      const planningNow = () => err(409, 'Planung läuft', 'plan.solving', { month: planning });
      if (method === 'DELETE') {
        if (planning) return planningNow();
        const refs = shiftReferences(c);
        if (refs.closed.length) {
          return err(409, 'Kommt in abgeschlossenen Monaten vor', 'masterdata.inUseClosed', { kind: 'shift', key: c, months: refs.closed.join(','), ...(rests(c) ? {} : { canRest: true }) });
        }
        if (refs.count && query.get('confirm') !== 'true') {
          return err(409, 'Wird noch verwendet', 'masterdata.inUse', { kind: 'shift', key: c, count: refs.count, months: refs.open.join(',') });
        }
        const refused = changeRefused({ ...dataset, shifts: dataset.shifts.toSpliced(i, 1) });
        if (refused) return refused;
        refs.drop();
        dataset.shifts.splice(i, 1);
        setVersion();
        changedSinceImport = true;
        return json({ revision: ++masterRevision, removed: refs.count });
      }
      if (!body || !timesReadable(body.start, body.end)) return badFormat('shift');
      if (body.id !== c) return err(400, 'Die Id im Pfad und im Body muss gleich sein', 'masterdata.idMismatch', { kind: 'shift', key: c });
      // a body without the field keeps the state; the key is there only when true
      const { resting = rests(c), ...rest } = body;
      if (resting && !rests(c) && planning) return planningNow();
      const item = { ...rest, ...(resting ? { resting } : {}) };
      const refused = changeRefused({ ...dataset, shifts: dataset.shifts.with(i, item) });
      if (refused) return refused;
      const changed = resting !== rests(c);
      dataset.shifts[i] = item;
      setVersion();
      if (changed) for (const p of plans.values()) if (p.status !== 'CLOSED' && p.assignments.length) stale.add(p.month);
      changedSinceImport = true;
      return json({ revision: ++masterRevision, key: c, item });
    }
    if (a === 'dataset' && b === 'demand' && (c ? method === 'PUT' || method === 'DELETE' : method === 'POST')) {
      const i = c ? Number(c) : dataset.demand.length;
      if (c && !dataset.demand[i]) return err(404, 'Unbekannter Eintrag', 'masterdata.unknown', { kind: 'demand', key: c });
      let item;
      if (method === 'DELETE') dataset.demand.splice(i, 1);
      else {
        if (!body || !timesReadable(body.from, body.to) || !dateReadable(body.date) || !countReadable(body.min) || !countReadable(body.max)) return badFormat('demand');
        // a body without the field keeps it; the key is there only when true
        const { nextDay = Boolean(dataset.demand[i]?.nextDay), ...rest } = body;
        item = { ...rest, ...(nextDay ? { nextDay } : {}) };
        const refused = changeRefused({ ...dataset, demand: [...dataset.demand.slice(0, i), item, ...dataset.demand.slice(i + 1)] });
        if (refused) return refused;
        dataset.demand[i] = item;
      }
      setVersion();
      for (const p of plans.values()) if (p.status !== 'CLOSED' && p.assignments.length) stale.add(p.month);
      changedSinceImport = true;
      return json(item ? { revision: ++masterRevision, key: String(i), item } : { revision: ++masterRevision, removed: 0 });
    }
    if (a === 'import') {
      const summary = (source, warnings = [], kept = 0, notes = []) => json({ source, people: dataset.people.length, areas: dataset.areas.length,
        shifts: dataset.shifts.length, months: dataset.periods.map((p) => p.month), warnings, kept, notes });
      // rejected like the real validator: every finding with code and params
      const errors = [];
      if (b !== 'demo') {
        if (body?.format !== 'dispofold/dataset') errors.push({ code: 'import.format', params: {} });
        else if (![2, 3, 4].includes(body.version)) errors.push({ code: 'import.version', params: { version: body.version ?? 0 } });
        if (!body?.people?.length) errors.push({ code: 'import.noPeople', params: {} });
        if (!errors.length) {
          const readable = [...(body.shifts ?? []).flatMap((x) => [x.start, x.end]), ...(body.demand ?? []).flatMap((x) => [x.from, x.to])].every((x) => timesReadable(x));
          errors.push(...(readable ? datasetIssues(body) : [{ code: 'import.format', params: {} }]));
        }
      }
      if (errors.length) {
        return { status: 400, body: { code: 'import.invalid', params: { count: errors.length }, error: 'Datensatz abgelehnt',
          errors, warnings: [] } };
      }
      if (b === 'preview') {
        if (!changedSinceImport) return json({ changed: false, kept: 0, conflicts: [], notes: [] });
        const k = keepChanges(body);
        return json({ changed: true, kept: k.kept, conflicts: k.conflicts, notes: k.notes });
      }
      // like the backend: the demo data only over no data or the demo data
      if (b === 'demo' && dataset.people.length && dataset.source !== 'synthetic') {
        return err(409, 'Die Demodaten ersetzen keine echten Daten', 'import.demoRealData');
      }
      const keep = b === 'dataset' && query.get('keep') === 'true' && changedSinceImport;
      if (changedSinceImport && !keep && query.get('replace') !== 'true') {
        return err(409, 'Die Stammdaten wurden seit dem letzten Import in Dispofold geändert', 'import.masterChanged');
      }
      if (b === 'demo') {
        dataset = initial ? structuredClone(initial) : makeDataset(query.get('month') ?? month, 1);
        for (const p of dataset.periods) periods.set(p.month, p);
        baseline = masterOf(dataset);
        applied = null;
        changedSinceImport = false;
        masterRevision++;
        return summary('synthetic');
      }
      if (b === 'dataset') {
        const { appliedCorrections = null, ...upload } = body;
        // like the backend: people the upload leaves out who are excluded here or listed as excluded stay, excluded
        const listed = new Set(Object.entries(appliedCorrections?.people ?? {}).filter(([, e]) => e.exclude === true).map(([id]) => id));
        const present = new Set(upload.people.map((p) => p.id));
        for (const p of dataset.people) {
          if (!present.has(p.id) && (p.excludedFrom || listed.has(p.id))) upload.people.push({ ...p, excludedFrom: p.excludedFrom ?? exclusionStart() });
        }
        const k = keep ? keepChanges(upload) : null;
        baseline = masterOf(upload);
        applied = appliedCorrections;
        dataset = k ? k.merged : upload;
        changedSinceImport = Boolean(k?.kept);
        masterRevision++;
        for (const p of dataset.periods ?? []) periods.set(p.month, p);
        return summary(body.source ?? 'upload', ['Hochgeladener Datensatz ersetzt die Stammdaten.'], k?.kept ?? 0, k?.notes ?? []);
      }
    }
    if (a === 'data') {
      // like the backend: planners only, also for reading
      if (role !== 'planner') return err(403, 'Nur für Planung', 'security.forbidden');
      if (b === 'corrections' && c) {
        // loading a corrections file, checked like the backend loads it; the summary roughly
        const summary = (text) => {
          let f = null;
          try { f = JSON.parse(text); } catch { /* checked below */ }
          if (!f || typeof f !== 'object' || Array.isArray(f)) return err(400, 'Kein JSON-Objekt', 'corrections.load.unreadable');
          if (f.format !== 'dispofold/corrections') return err(400, 'Unbekanntes Format', 'corrections.load.format');
          if (![1, 2].includes(f.version)) return err(400, 'Version nicht unterstützt', 'corrections.load.version');
          if (!f.people || typeof f.people !== 'object' || Array.isArray(f.people)) return err(400, 'people', 'corrections.load.people');
          const ids = new Set((dataset?.people ?? []).map((p) => p.id));
          const fields = Object.fromEntries([...PERSON_FIELDS, 'restrictions', 'exclude', 'demand'].map((x) => [x, 0]));
          const skipped = [];
          for (const [id, entry] of Object.entries(f.people)) {
            if (ids.size && !ids.has(id)) skipped.push({ code: 'corrections.load.personMissing', params: { personId: id } });
            if (!entry || typeof entry !== 'object') { skipped.push({ code: 'corrections.load.notObject', params: { personId: id } }); continue; }
            for (const k of Object.keys(entry).filter((x) => x !== 'note')) {
              if (k in fields && k !== 'demand') { if (k !== 'exclude' || entry[k] === true) fields[k]++; } else skipped.push({ code: 'corrections.load.unknownField', params: { personId: id } });
            }
          }
          fields.demand = Object.keys(f.version >= 2 ? f.demand ?? {} : {}).length;
          return json({ version: f.version, people: Object.keys(f.people).length, existing: ids.size ? Object.keys(f.people).filter((x) => ids.has(x)).length : null,
            fields, skipped, overridden: 0, replaced: Object.keys(applied?.people ?? {}).length });
        };
        const text = Buffer.isBuffer(body) ? body.toString('utf8') : JSON.stringify(body);
        if (c === 'check' && method === 'POST') return summary(text);
        if (c === 'loaded' && method === 'PUT') {
          const r = summary(text);
          if (r.status === 200 || r.status === undefined) loadedCorrections = { text, at: new Date().toISOString() };
          return r;
        }
        if (c === 'loaded' && method === 'DELETE') { loadedCorrections = null; return { status: 204, body: null }; }
        if (c === 'state') {
          if (loadedCorrections) return json({ loaded: loadedCorrections.at, summary: summary(loadedCorrections.text).body, none: false });
          return json({ loaded: null, summary: null, none: !changedSinceImport && !Object.keys(applied?.people ?? {}).length });
        }
      }
      if (b === 'corrections') {
        const { changed, notes } = changes();
        const people = {};
        // earlier corrections (person fields and exclusions) with the current value, then the changes since
        let count = 0;
        const current = new Map(dataset.people.map((p) => [p.id, p]));
        const before = new Map(baseline.people.map((p) => [p.id, p]));
        // people no longer taken over; exclusions taken back are left out and counted
        for (const p of dataset.people.filter((x) => x.excludedFrom)) { people[p.id] = { exclude: true }; count++; }
        const withdrawn = dataset.people.filter((p) => !p.excludedFrom && before.get(p.id)?.excludedFrom).length;
        for (const [id, entry] of Object.entries(applied?.people ?? {})) {
          if (entry.exclude === true) {
            if (!current.has(id)) { people[id] = { exclude: true }; count++; }
            continue;
          }
          if (!current.has(id) || current.get(id).excludedFrom) continue;
          for (const field of PERSON_FIELDS.filter((f) => f in entry)) { (people[id] ??= {})[field] = current.get(id)[field] ?? null; count++; }
        }
        let earlier = count - dataset.people.filter((p) => p.excludedFrom && !before.get(p.id)?.excludedFrom).length;
        for (const x of changed) {
          if (!(x.field in (people[x.personId] ?? {}))) count++;
          else earlier--;
          (people[x.personId] ??= {})[x.field] = x.value;
        }
        return json({ file: { format: 'dispofold/corrections', version: 2, people, demand: {} }, notes, count, earlier, withdrawn, complete: applied !== null });
      }
      if (b === 'anonymized') {
        const m = query.get('month') ?? '';
        if (!/^\d{4}-(0[1-9]|1[0-2])$/.test(m)) return err(400, 'Monat im Format JJJJ-MM erwartet', 'request.month');
        if (solving.has(m) && planState(m).solving) return err(409, 'Planung läuft', 'plan.solving', { month: m });
        return json(anonymized(m));
      }
    }
    if (a === 'rules') {
      if (method === 'PUT') {
        // as the backend: only on the revision read (the body field; the backend also takes If-Match)
        if ((body?.revision ?? -1) !== rulesRevision) return err(409, 'Regeln wurden geändert', 'rules.conflict', {});
        const { revision: _, ...rest } = body;
        rules = rest;
        rulesRevision += 1;
      }
      return json({ ...rules, revision: rulesRevision });
    }
    if (a === 'constraints') return json(CONSTRAINTS.map((x) => ({ ...x, weight: weightOf(x.id) })));
    if (a === 'months') {
      const all = new Set([...periods.keys(), ...plans.keys()]);
      return json([...all].sort().map((m) => ({ month: m, hasPeriod: periods.has(m), status: planState(m).plan.status, score: plans.get(m)?.score ?? null })));
    }
    if (a === 'periods') {
      const revision = revisions.get(b) ?? 0;
      if (method === 'PUT') {
        if (plans.get(b)?.status === 'CLOSED') return err(409, 'Monat abgeschlossen', 'plan.closed', { month: b });
        if ((body?.revision ?? -1) !== revision) return err(409, 'Eingaben wurden geändert', 'period.conflict', { revision });
        const stored = periods.get(b) ?? emptyPeriod(b);
        const has = (list, x) => (list ?? []).some((y) => y.personId === x.personId && y.date === x.date && y.shiftId === x.shiftId && y.kind === x.kind);
        const errors = [['wish', 'wishes'], ['fixed', 'fixed']].flatMap(([kind, list]) => (body[list] ?? []).filter((x) => rests(x.shiftId) && !has(stored[list], x))
          .map((x) => ({ code: 'period.restingShift', params: { kind, shiftId: x.shiftId, personId: x.personId, date: x.date } })));
        if (errors.length) return { status: 400, body: { code: 'period.invalid', params: { count: errors.length }, error: 'Eingaben ungültig', errors, warnings: [] } };
        const { revision: _, restoreCells: __, restoreHash: ___, ...rest } = body;
        periods.set(b, { ...rest, month: b });
        revisions.set(b, revision + 1);
        if (plans.get(b)?.assignments.length) stale.add(b);
      }
      const period = { ...(periods.get(b) ?? emptyPeriod(b)), revision: revisions.get(b) ?? 0 };
      return json(role === 'planner' ? period : forViewer(period));
    }
    if (a === 'plans') {
      const m = b;
      const busy = solving.has(m) && planState(m).solving;
      if (!c) return json(planState(m));
      const closed = plans.get(m)?.status === 'CLOSED';
      const writes = ['solve', 'cells', 'pin', 'unpin', 'import', 'finalize', 'absence', 'swap'];
      if (closed && writes.includes(c)) return err(409, 'Monat abgeschlossen', 'plan.closed', { month: m });
      if (c === 'reopen') {
        if (closed) plans.get(m).status = 'SOLVED';
        return json(null, 204);
      }
      if (c === 'solve') {
        if (busy) return err(409, 'Planung läuft bereits', 'plan.solving');
        if (body?.gapsOnly && body?.coldStart) return err(400, 'Ungültige Planungsoptionen', 'request.solveOptions');
        stale.delete(m);
        const seed = body?.seed ?? 1;
        if (body?.gapsOnly && plans.get(m)) {
          fillGaps(m);
          plans.set(m, { ...plans.get(m), status: 'SOLVING', seed, updated: new Date().toISOString() });
        } else {
          const plan = { ...emptyPlan(m), status: 'SOLVING', seed, assignments: greedyPlan(m, seed, body?.coldStart), updated: new Date().toISOString() };
          plans.set(m, plan);
        }
        solving.set(m, { started: Date.now(), limitMs: Math.min(8, body?.timeLimitSeconds ?? 8) * 1000 });
        return json(planState(m), 202);
      }
      if (c === 'stop') {
        if (solving.has(m)) Object.assign(solving.get(m), { limitMs: 0, stopped: true });
        return json(planState(m));
      }
      if (c === 'cells') {
        if (busy) return err(409, 'Planung läuft', 'plan.solving');
        const plan = plans.get(m) ?? emptyPlan(m);
        plans.set(m, plan);
        if (body.expected) {
          const now = plan.assignments.find((x) => x.personId === body.personId && x.date === body.date);
          const was = { shiftId: now?.shiftId ?? null, compRest: Boolean(now?.compRest), pinned: Boolean(now?.pinned) };
          if (JSON.stringify(was) !== JSON.stringify(body.expected)) return err(409, 'Die Zelle wurde inzwischen geändert', 'plan.cellConflict', { personId: body.personId, date: body.date, shiftId: String(was.shiftId) });
        }
        if (rests(body.shiftId) && !plan.assignments.some((x) => x.personId === body.personId && x.date === body.date && x.shiftId === body.shiftId)) {
          return restingRefused(409, 'cell.restingShift', body);
        }
        const { expected: _expected, ...cell } = body;
        plan.assignments = plan.assignments.filter((x) => !(x.personId === body.personId && x.date === body.date));
        plan.assignments.push(cell);
        plan.updated = new Date().toISOString();
        plan.score = scoreFor(m);
        return json(plan);
      }
      if (c === 'swap') {
        // like the backend: two people swap duties in one step, a preview of it, its undo
        if (role !== 'planner') return err(403, 'Nur für Planung', 'auth.forbidden');
        if (busy) return err(409, 'Planung läuft', 'plan.solving');
        const plan = plans.get(m) ?? emptyPlan(m);
        plans.set(m, plan);
        const key = (x) => `${x.personId}|${x.date}`;
        const cellOf = (personId, date) => plan.assignments.find((x) => x.personId === personId && x.date === date)
          ?? { personId, date, shiftId: null, compRest: false, pinned: false };
        const put = (cells) => {
          const keys = new Set(cells.map(key));
          plan.assignments = [...plan.assignments.filter((x) => !keys.has(key(x))), ...cells];
        };
        if (d === 'undo') {
          const { before = [], after = [] } = body ?? {};
          if (!before.length || before.length !== after.length) return err(400, 'Rückgängig nicht möglich', 'swap.undoInvalid');
          for (const x of after) {
            const now = cellOf(x.personId, x.date);
            if (Boolean(now.shiftId) !== Boolean(x.shiftId) || (now.shiftId ?? null) !== (x.shiftId ?? null) || Boolean(now.compRest) !== Boolean(x.compRest)
              || Boolean(now.pinned) !== Boolean(x.pinned)) {
              return err(409, 'Die Zelle wurde inzwischen geändert', 'plan.cellConflict', { personId: x.personId, date: x.date, shiftId: String(now.shiftId) });
            }
          }
          put(before);
          plan.updated = new Date().toISOString();
          plan.score = scoreFor(m);
          return json(plan);
        }
        const { a, b } = body ?? {};
        if (!a || !b) return err(400, 'Zelle fehlt', 'request.noCell');
        if (a.personId === b.personId) return err(400, 'Tauschen geht nur zwischen zwei Personen', 'swap.samePerson');
        for (const x of [a, b]) {
          const now = cellOf(x.personId, x.date);
          const was = { shiftId: now.shiftId ?? null, compRest: Boolean(now.compRest), pinned: Boolean(now.pinned) };
          if (x.expected && JSON.stringify(was) !== JSON.stringify(x.expected)) {
            return err(409, 'Die Zelle wurde inzwischen geändert', 'plan.cellConflict', { personId: x.personId, date: x.date, shiftId: String(was.shiftId) });
          }
          if (now.compRest) return err(409, 'Ersatzruhe', 'swap.compRest', { personId: x.personId, date: x.date });
        }
        const ca = cellOf(a.personId, a.date);
        const cb = cellOf(b.personId, b.date);
        const onResting = [ca, cb].find((x) => rests(x.shiftId));
        if (onResting) return restingRefused(409, 'cell.restingShift', onResting);
        let after;
        if (a.date === b.date) {
          if ((ca.shiftId ?? null) === (cb.shiftId ?? null)) return err(400, 'Nichts zu tauschen', 'swap.nothing');
          after = [{ personId: a.personId, date: a.date, shiftId: cb.shiftId ?? null, compRest: false, pinned: true },
            { personId: b.personId, date: b.date, shiftId: ca.shiftId ?? null, compRest: false, pinned: true }];
        } else {
          if (!ca.shiftId || !cb.shiftId) return err(400, 'Zwei Tage brauchen zwei Dienste', 'swap.twoDays');
          for (const [x, date] of [[a, b.date], [b, a.date]]) {
            const now = cellOf(x.personId, date);
            const was = { shiftId: now.shiftId ?? null, compRest: Boolean(now.compRest), pinned: Boolean(now.pinned) };
            if (x.expectedOther && JSON.stringify(was) !== JSON.stringify(x.expectedOther)) {
              return err(409, 'Die Zelle wurde inzwischen geändert', 'plan.cellConflict', { personId: x.personId, date, shiftId: String(was.shiftId) });
            }
          }
          for (const x of [cellOf(a.personId, b.date), cellOf(b.personId, a.date)]) {
            if (x.shiftId || x.compRest) return err(409, 'Nicht frei', 'swap.notFree', { personId: x.personId, date: x.date });
          }
          after = [{ personId: a.personId, date: a.date, shiftId: null, compRest: false, pinned: true },
            { personId: b.personId, date: b.date, shiftId: null, compRest: false, pinned: true },
            { personId: a.personId, date: b.date, shiftId: cb.shiftId, compRest: false, pinned: true },
            { personId: b.personId, date: a.date, shiftId: ca.shiftId, compRest: false, pinned: true }];
        }
        const period = periods.get(m) ?? emptyPeriod(m);
        for (const x of after) {
          if (period.fixed.some((f) => key(f) === key(x))) return err(409, 'Vorgabe', 'swap.fixed', { personId: x.personId, date: x.date });
          if (!x.shiftId) continue;
          if (period.absences.some((f) => key(f) === key(x))) return err(409, 'Abwesend', 'swap.absent', { personId: x.personId, date: x.date });
          const area = dataset.shifts.find((s) => s.id === x.shiftId)?.areaId;
          if (!dataset.people.find((p) => p.id === x.personId)?.areaIds.includes(area)) {
            return err(409, 'Fremder Bereich', 'swap.area', { personId: x.personId, shiftId: x.shiftId });
          }
        }
        const before = after.map((x) => ({ ...cellOf(x.personId, x.date) }));
        if (d === 'preview') {
          const people = [a.personId, b.personId].map((id) => dataset.people.find((p) => p.id === id));
          const explain = () => people.map((p) => { const stats = personStats(m, p); return { stats, hits: hitsOf(m, p, stats) }; });
          const was = explain();
          const kept = plan.assignments;
          put(after);
          const will = explain();
          plan.assignments = kept;
          // like the backend: new or changed penalties, and those gone by rule, text (here: the mock's text) and day
          const same = (x, y) => x.constraintId === y.constraintId && x.date === y.date;
          return json({ before, after, people: people.map((p, i) => ({ personId: p.id, before: was[i].stats, after: will[i].stats,
            added: will[i].hits.filter((x) => x.score < 0 && !was[i].hits.some((y) => JSON.stringify(y) === JSON.stringify(x))),
            removed: was[i].hits.filter((x) => x.score < 0 && !will[i].hits.some((y) => y.score < 0 && same(x, y))) })) });
        }
        put(after);
        plan.updated = new Date().toISOString();
        plan.score = scoreFor(m);
        return json({ plan, before, after });
      }
      if (c === 'absence') {
        if (busy) return err(409, 'Planung läuft', 'plan.solving');
        const period = periods.get(m) ?? emptyPeriod(m);
        if ((body?.revision ?? -1) !== (revisions.get(m) ?? 0)) return err(409, 'Eingaben wurden geändert', 'period.conflict', { revision: revisions.get(m) ?? 0 });
        const { personId, from, to } = body;
        if (!dataset.people.some((p) => p.id === personId)) return err(400, 'Unbekannte Person', 'cell.unknownPerson', { personId });
        if (!from?.startsWith(m) || !to?.startsWith(m)) return err(400, 'Datum liegt nicht im Monat', 'cell.outsideMonth', { date: from, month: m });
        if (to < from) return err(400, 'Das Ende liegt vor dem Beginn', 'absence.range');
        const plan = plans.get(m) ?? emptyPlan(m);
        const inRange = (x) => x.personId === personId && x.date >= from && x.date <= to;
        if (d === 'undo') {
          const now = new Map(plan.assignments.map((x) => [`${x.personId}|${x.date}`, x]));
          if ((body.cells ?? []).some((x) => { const n = now.get(`${x.personId}|${x.date}`); return n && (n.shiftId || n.compRest || n.pinned); })) {
            return err(409, 'Inzwischen geändert, Rückgängig ist nicht mehr möglich', 'absence.undoGone', { month: m });
          }
          periods.set(m, { ...period, absences: [...period.absences.filter((x) => !inRange(x)), ...(body.absences ?? [])], fixed: [...period.fixed, ...(body.fixed ?? [])] });
          revisions.set(m, (revisions.get(m) ?? 0) + 1);
          const back = new Map((body.cells ?? []).map((x) => [`${x.personId}|${x.date}`, x]));
          plan.assignments = plan.assignments.map((x) => back.get(`${x.personId}|${x.date}`) ?? x);
          plan.score = scoreFor(m);
          return json({ revision: revisions.get(m), period: periods.get(m), plan, absences: [], fixed: [], cells: [] });
        }
        if (!dataset.absenceTypes.some((x) => x.code === body.typeCode)) {
          return err(400, 'Unbekannte Abwesenheitsart', 'import.unknownAbsenceType', { personId, typeCode: body.typeCode, date: from });
        }
        const absences = period.absences.filter(inRange);
        const fixed = period.fixed.filter((x) => x.shiftId && inRange(x));
        const cells = plan.assignments.filter((x) => (x.shiftId || x.compRest) && inRange(x));
        const pinned = new Set([...fixed, ...cells.filter((x) => x.pinned)].map((x) => x.date));
        if (pinned.size && !body.confirm) return err(409, 'Fixierte Dienste werden entfernt, bitte bestätigen', 'absence.confirm', { count: pinned.size });
        const shifts = shiftsById();
        const added = monthDates(m).filter((x) => x >= from && x <= to).map((date) => {
          const duty = cells.find((x) => x.date === date && x.shiftId);
          return { personId, date, typeCode: body.typeCode, replacedHours: plan.assignments.length ? (duty ? shiftHours(shifts.get(duty.shiftId)) : 0) : undefined };
        });
        periods.set(m, { ...period, absences: [...period.absences.filter((x) => !inRange(x)), ...added], fixed: period.fixed.filter((x) => !fixed.includes(x)) });
        revisions.set(m, (revisions.get(m) ?? 0) + 1);
        plan.assignments = plan.assignments.map((x) => (cells.includes(x) ? { ...x, shiftId: null, compRest: false, pinned: false } : x));
        plan.score = scoreFor(m);
        return json({ revision: revisions.get(m), period: periods.get(m), plan, absences, fixed, cells });
      }
      if (c === 'issued') {
        if (role !== 'planner') return err(403, 'Nur für Planung', 'auth.forbidden');
        if (plans.has(m)) issued.set(m, new Date().toISOString());
        return json(null, 204);
      }
      if (c === 'pin') {
        if (busy) return err(409, 'Planung läuft', 'plan.solving');
        for (const x of plans.get(m)?.assignments ?? []) if (x.shiftId || x.compRest) x.pinned = true;
        return json(plans.get(m) ?? emptyPlan(m));
      }
      if (c === 'unpin') {
        const fixed = new Set((periods.get(m)?.fixed ?? []).map((f) => `${f.personId}|${f.date}`));
        for (const x of plans.get(m)?.assignments ?? []) if (!fixed.has(`${x.personId}|${x.date}`)) x.pinned = false;
        return json(plans.get(m) ?? emptyPlan(m));
      }
      if (c === 'analysis') {
        const a = analysis(m);
        return json(role === 'planner' ? a : { ...a, people: (a.people ?? []).map(redactStats) });
      }
      if (c === 'people') {
        const p = dataset.people.find((x) => x.id === d);
        if (!p) return err(404, `Person ${d} nicht gefunden`);
        const stats = personStats(m, p);
        if (role !== 'planner') return json({ stats: redactStats(stats), hits: [] });
        return json({ stats, hits: hitsOf(m, p, stats) });
      }
      if (c === 'hits') {
        // like the person explanations: viewers get no hits here
        const groups = {};
        if (role !== 'planner') return json(groups);
        const only = query.get('constraint');
        for (const p of dataset.people) {
          for (const hit of hitsOf(m, p, personStats(m, p))) {
            if (!only || hit.constraintId === only) (groups[hit.constraintId] ??= []).push({ personId: p.id, ...hit });
          }
        }
        return json(groups);
      }
      if (c === 'problems') {
        if (role !== 'planner') return err(403, 'Nur für Planung', 'auth.forbidden');
        const out = [];
        for (const p of dataset.people) {
          for (const hit of hitsOf(m, p, personStats(m, p))) if (hit.score < 0) out.push({ personId: p.id, ...hit });
        }
        return json([...out, ...overstaffing(m)]);
      }
      if (c === 'coverage') return json(coverage(m, d));
      if (c === 'candidates') {
        if (role !== 'planner') return err(403, 'Nur für Planung', 'auth.forbidden');
        return candidates(m, query.get('areaId'), query.get('from'), query.get('to'));
      }
      if (c === 'finalize') {
        if (busy) return err(409, 'Planung läuft', 'plan.solving');
        const plan = plans.get(m) ?? emptyPlan(m);
        plans.set(m, { ...plan, status: 'CLOSED' });
        return json(null, 204);
      }
      if (c === 'import') {
        if (body?.format !== 'dispofold/plan') return err(400, 'Kein Plan (format fehlt oder falsch)');
        const has = new Set((plans.get(m)?.assignments ?? []).map((x) => `${x.personId}|${x.date}|${x.shiftId}`));
        const planted = (body.assignments ?? []).find((x) => rests(x.shiftId) && !has.has(`${x.personId}|${x.date}|${x.shiftId}`));
        if (planted) return restingRefused(400, 'planImport.restingShift', planted);
        plans.set(m, { ...body, month: m });
        return json(plans.get(m));
      }
      if (c === 'export') {
        if (role !== 'planner') return err(403, 'Nur für Planung', 'auth.forbidden');
        if (busy) return err(409, 'Planung läuft', 'plan.solving');
        const format = query.get('format');
        if (plans.has(m)) issued.set(m, new Date().toISOString());
        if (format === 'json') return { status: 200, body: plans.get(m) ?? emptyPlan(m), download: `dienstplan-${m}.json` };
        if (format === 'csv') return { status: 200, raw: toCsv(m), type: 'text/csv; charset=utf-8', download: `dienstplan-${m}.csv` };
        // stand-in bytes: the dev server has no Excel writer, the file only exercises the download path
        return { status: 200, raw: Buffer.from(`PK\u0003\u0004 Testdatei ${m}`), download: `dienstplan-${m}.xlsx`,
          type: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet' };
      }
    }
    return err(404, `Unbekannter Pfad ${path}`);
  };
}
