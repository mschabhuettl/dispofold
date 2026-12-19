// Fairness statistics over PersonStats. Pure, no DOM.
import { addMonths, isWeekend } from './dates.js';
import { restrictionAppliesOn, shiftCategory } from './restrictions.js';
import { nightShareIgnored, sharePercent } from './shift-mix.js';
import { t } from './texts.js';

/**
 * Metrics shown in the fairness overview. The loads come first: they are what the fairness rules compare (duties of
 * this and the history months per 30 available days of a 40 h person). The counts follow as they are.
 */
export const METRICS = [
  { id: 'nightLoad', label: t('fairness.metric.nightLoad'), digits: 2, personal: true },
  { id: 'weekendLoad', label: t('fairness.metric.weekendLoad'), digits: 2, personal: true },
  { id: 'holidayLoad', label: t('fairness.metric.holidayLoad'), digits: 2, personal: true },
  { id: 'unpopularLoad', label: t('fairness.metric.unpopularLoad'), digits: 2, personal: true },
  { id: 'plannedHours', label: t('fairness.metric.plannedHours'), digits: 1 },
  { id: 'hoursVsGoal', label: t('fairness.metric.hoursVsGoal'), digits: 1, personal: true },
  { id: 'accountAfter', label: t('fairness.metric.accountAfter'), digits: 1, personal: true },
  { id: 'periodBalance', label: t('fairness.metric.periodBalance'), digits: 1, personal: true },
  { id: 'nights', label: t('fairness.metric.nights') },
  { id: 'weekendsWorked', label: t('fairness.metric.weekendsWorked') },
  { id: 'weekendsOff', label: t('fairness.metric.weekendsOff') },
  { id: 'holidays', label: t('fairness.metric.holidays') },
  { id: 'unpopular', label: t('fairness.metric.unpopular') },
  { id: 'singleDays', label: t('fairness.metric.singleDays') },
  { id: 'wishRate', label: t('fairness.metric.wishRate'), percent: true, personal: true },
  { id: 'compRestBalanceAfter', label: t('fairness.metric.compRestBalanceAfter'), personal: true },
  { id: 'historyNights', label: t('fairness.metric.historyNights') },
  { id: 'historyWeekends', label: t('fairness.metric.historyWeekends') },
  { id: 'historyHolidays', label: t('fairness.metric.historyHolidays') },
  { id: 'historyUnpopular', label: t('fairness.metric.historyUnpopular') },
  { id: 'historyWishRate', label: t('fairness.metric.historyWishRate'), percent: true, personal: true },
];

/**
 * The key figures shown as charts above the table. Stunden gegen Ziel is planners only (viewers get neither credited
 * hours nor the goal), so viewers see three charts.
 */
export const KEY_METRICS = ['nights', 'weekendsWorked', 'holidays', 'hoursVsGoal'];

/**
 * Metrics a role may see: wishes, hours account, compensatory rest and the loads (the night load would tell the usual
 * mix, restrictions or family rules) are planners only (viewers get null or 0).
 */
export function metricsFor(canEdit) {
  return canEdit ? METRICS : METRICS.filter((m) => !m.personal);
}

/**
 * The part of an account correction a month cannot take (PersonStats.accountRest, accountCap) as text: hours
 * missing at the cap, or plus hours left at a goal of 0.
 */
export function accountRestText(s) {
  const p = restParams(s);
  return s.accountRest > 0 ? t('check.account.minus', p) : t('check.account.plus', p);
}

/** The same, short, for the tile on the person page. */
export function accountRestShort(s) {
  const p = restParams(s);
  return s.accountRest > 0 ? t('person.kpi.accountRest.minus', p) : t('person.kpi.accountRest.plus', p);
}

function restParams(s) {
  const num = (v) => Number(v).toLocaleString('de-AT', { minimumFractionDigits: 1, maximumFractionDigits: 1 });
  return { rest: num(Math.abs(s.accountRest)), cap: num(s.accountCap) };
}

/** Share of met wishes, or null when no wishes were made. */
export function wishRate(made, met) {
  return made > 0 ? met / made : null;
}

/** Value of a metric for one PersonStats; a load is null when the person is not in that comparison. */
export function metricValue(stats, id) {
  if (id === 'wishRate') return wishRate(stats.wishes, stats.wishesMet);
  if (id === 'historyWishRate') return wishRate(stats.historyWishes, stats.historyWishesMet);
  if (id === 'hoursVsGoal') {
    // planned plus credited hours against the goal, as on the person page; null without a goal (viewers)
    const goal = stats.scaledGoalHours ?? stats.goalHours;
    return goal == null ? null : stats.plannedHours + (stats.creditedHours ?? 0) - goal;
  }
  return stats[id] ?? null;
}

/**
 * The hours of a person's month: Soll, credited (absences and compensatory rest), the absences still to expect
 * (null when the history does not say), what is left for duties (Soll less both, at least 0) and planned.
 */
export function monthHours(stats) {
  const credited = stats.creditedHours ?? 0;
  const expected = stats.expectedAbsenceHours ?? null;
  const available = Math.max(0, stats.targetHours - credited - (expected ?? 0));
  return { target: stats.targetHours, credited, expected, available, planned: stats.plannedHours };
}

/** The history months whose absence hours give the absences to expect (as the server counts them). */
const EXPECTED_ABSENCE_MONTHS = 12;

/**
 * Whether the absences to expect of a person come at least in part from imported history months: the import credits
 * them as a day of an absence is credited now (weekly hours / 5 on workdays, no time spans), so the number is approximate.
 */
export function expectedFromImport(history, personId, month) {
  const from = addMonths(month, -EXPECTED_ABSENCE_MONTHS);
  return (history ?? []).some((e) => e.personId === personId && e.source === 'import' && e.absenceHours != null
    && e.month >= from && e.month < month);
}

/** The month's hours of all people added up, with the person hours of the minimum demand (null when unknown). */
export function planHours(people, demandHours) {
  const sum = { target: 0, credited: 0, expected: 0, available: 0, planned: 0, demand: demandHours ?? null };
  for (const p of people) {
    const m = monthHours(p);
    sum.target += m.target;
    sum.credited += m.credited;
    sum.expected += m.expected ?? 0;
    sum.available += m.available;
    sum.planned += m.planned;
  }
  return sum;
}

/** min, max, mean, standard deviation and count of the non-null values. */
export function spread(values) {
  const xs = values.filter((v) => v != null && Number.isFinite(v));
  if (xs.length === 0) return { min: null, max: null, mean: null, sd: null, count: 0 };
  const mean = xs.reduce((a, b) => a + b, 0) / xs.length;
  const sd = Math.sqrt(xs.reduce((a, b) => a + (b - mean) ** 2, 0) / xs.length);
  return { min: Math.min(...xs), max: Math.max(...xs), mean, sd, count: xs.length };
}

/**
 * Rows for the fairness table: one per person with stats, joined with the dataset person.
 * @returns {{person: object, stats: object, values: Object<string, number|null>}[]}
 */
export function fairnessRows(statsList, people) {
  const byId = new Map(people.map((p) => [p.id, p]));
  return statsList
    .filter((s) => byId.has(s.personId))
    .map((stats) => {
      const person = byId.get(stats.personId);
      const values = {};
      for (const m of METRICS) values[m.id] = metricValue(stats, m.id);
      return { person, stats, values };
    });
}

/** Spread of each metric over the rows. */
export function metricSpreads(rows) {
  return Object.fromEntries(METRICS.map((m) => [m.id, spread(rows.map((r) => r.values[m.id]))]));
}

/** The duty counts "Fällt auf" looks at; both roles get them. */
export const STANDOUT_METRICS = ['nights', 'weekendsWorked', 'holidays', 'unpopular'];

/**
 * "Fällt auf": the people with at least STANDOUT_FACTOR times the mean of everybody and at least STANDOUT_MORE duties
 * more, the farthest above the mean (by ratio) first, at most limit. Each { person, metric, value, mean }.
 */
export const STANDOUT_FACTOR = 2;
export const STANDOUT_MORE = 3;

export function standouts(rows, limit = 5) {
  const metrics = new Map(METRICS.map((m) => [m.id, m]));
  const out = [];
  for (const id of STANDOUT_METRICS) {
    const { mean, count } = spread(rows.map((r) => r.values[id]));
    if (!count) continue;
    for (const r of rows) {
      const v = r.values[id];
      if (v == null || v < STANDOUT_FACTOR * mean || v - mean < STANDOUT_MORE) continue;
      out.push({ person: r.person, stats: r.stats, metric: metrics.get(id), value: v, mean });
    }
  }
  return out.sort((a, b) => b.value / b.mean - a.value / a.mean).slice(0, limit);
}

/**
 * Plain reasons in the data why a standout { person, metric, stats } has many duties of its kind, each a short text:
 * duties fixed as Vorgabe or pinned in the plan and wishes on such days or shifts, never-restrictions of the person
 * on other shifts (nights, fair distributed duties) or on weekdays (weekends), and for nights the usual mix that
 * decides them. Empty when the data give none. period and plan may be null (no inputs, no plan); without rules a
 * night is a shift of the category night.
 */
export function standoutReasons({ person, metric, stats }, { dataset, period = null, plan = null, rules = null, dates = [] }) {
  const shifts = new Map(dataset.shifts.map((s) => [s.id, s]));
  const holidays = new Set((dataset.holidays ?? []).map((x) => x.date));
  // a night as the figure counts it: by the night window of the rules whatever the category (RosterBuilder.option)
  const night = (s) => shiftCategory(rules ? { ...s, category: null } : s, rules) === 'NIGHT';
  const kind = { nights: night, unpopular: (s) => Boolean(s.unpopular) }[metric.id];
  const onDay = { weekendsWorked: isWeekend, holidays: (d) => holidays.has(d) }[metric.id];
  const counts = (date, shiftId) => (shiftId != null && shifts.has(shiftId) ? (kind ? kind(shifts.get(shiftId)) : onDay(date)) : false);
  const own = (list) => (list ?? []).filter((x) => x.personId === person.id);
  const reasons = [];
  const fixedDays = new Set(own(period?.fixed).filter((f) => counts(f.date, f.shiftId)).map((f) => f.date));
  for (const a of own(plan?.assignments)) if (a.pinned && counts(a.date, a.shiftId)) fixedDays.add(a.date);
  if (fixedDays.size) reasons.push(t('fairness.reason.fixed', { count: fixedDays.size }));
  const wished = own(period?.wishes).filter((w) => (w.kind === 'SHIFT' && counts(w.date, w.shiftId)) || (w.kind === 'DUTY' && onDay?.(w.date)));
  if (wished.length) reasons.push(t('fairness.reason.wishes', { count: wished.length }));
  const never = own(dataset.restrictions).filter((r) => r.kind === 'NEVER' && dates.some((d) => restrictionAppliesOn(r, d)));
  if (kind) {
    // the shifts of the person's areas a never-restriction takes away that are not of the standout's kind
    const blocked = dataset.shifts.filter((s) => person.areaIds.includes(s.areaId) && !kind(s)
      && never.some((r) => r.shiftId === s.id || (r.category && r.category === shiftCategory(s, rules))));
    if (blocked.length) reasons.push(t('fairness.reason.never', { codes: blocked.map((s) => s.code).join(', ') }));
  } else if (metric.id === 'weekendsWorked' && never.some((r) => r.weekday >= 1 && r.weekday <= 5)) {
    reasons.push(t('fairness.reason.neverWeekdays'));
  }
  if (metric.id === 'nights' && nightOutside(stats) === 'MIX') {
    reasons.push(t('person.kpi.nightsMix', { percent: sharePercent(person.shiftMix?.categories?.NIGHT ?? 0) }));
  }
  return reasons;
}

/** Sorts rows by a metric id or 'name'; null values always last. */
export function sortRows(rows, key, ascending = true) {
  const dir = ascending ? 1 : -1;
  const value = (r) => (key === 'name' ? `${r.person.lastName} ${r.person.firstName}` : r.values[key]);
  return [...rows].sort((a, b) => {
    const va = value(a);
    const vb = value(b);
    if (va == null && vb == null) return 0;
    if (va == null) return 1;
    if (vb == null) return -1;
    return (typeof va === 'string' ? va.localeCompare(vb, 'de') : va - vb) * dir;
  });
}

const decimal = (v) => Number(v).toLocaleString('de-AT', { minimumFractionDigits: 1, maximumFractionDigits: 1 });

/**
 * Why a person is outside the night comparison: 'MIX' (the usual mix decides the nights), 'NEVER' (never nights) or
 * 'OUT' (not compared, e.g. no available day); null when inside or when the figures are not given (viewers).
 */
export function nightOutside(stats) {
  if (stats?.nightPool !== false) return null;
  return stats.nightReason === 'MIX' || stats.nightReason === 'NEVER' ? stats.nightReason : 'OUT';
}

/** Short reason for the fairness table. */
export function nightReasonText(reason) {
  return { MIX: t('fairness.night.mix'), NEVER: t('fairness.night.never'), OUT: t('fairness.night.out') }[reason];
}

/** Line of the person's night tile; null when the figures are not given (viewers). usual: the person's stored mix. */
export function nightStatus(stats, usual) {
  if (stats?.nightPool == null) return null;
  if (stats.nightPool) return t('person.kpi.nightsPool', { load: decimal(stats.nightLoad), mean: decimal(stats.nightMean) });
  const reason = nightOutside(stats);
  if (reason === 'MIX') return t('person.kpi.nightsMix', { percent: sharePercent(usual?.categories?.NIGHT ?? 0) });
  if (nightShareIgnored(stats, usual)) return t('mix.never.tile', { percent: sharePercent(usual.categories.NIGHT) });
  return reason === 'NEVER' ? t('person.kpi.nightsNever') : t('person.kpi.nightsOut');
}
