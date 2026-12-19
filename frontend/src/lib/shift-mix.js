// Usual shift mix of a person (docs/datenformat.md): shares per category and per area, between 0 and 1, each
// group summing to 1. Form values are percentages as text. Pure, no DOM.
import { addMonths } from './dates.js';
import { t } from './texts.js';

export const MIX_CATEGORIES = ['EARLY', 'DAY', 'LATE', 'NIGHT'];
const CATEGORY = { EARLY: t('masterdata.category.early'), DAY: t('masterdata.category.day'), LATE: t('masterdata.category.late'), NIGHT: t('masterdata.category.night') };
const TOLERANCE = 0.01;

const pct = (share) => String(Math.round(share * 1000) / 10).replace('.', ',');

/** Form values of a mix: percentages as text per category and per area id ('' for none); null gives empty inputs. */
export function mixToForm(mix, areaIds = []) {
  const form = (map, keys) => Object.fromEntries(keys.map((k) => [k, map?.[k] == null ? '' : pct(map[k])]));
  return { categories: form(mix?.categories, MIX_CATEGORIES), areas: form(mix?.areas, [...new Set([...areaIds, ...Object.keys(mix?.areas ?? {})])]) };
}

/** One group: percentages as text to shares (3 decimals); no filled input gives null. */
function group(values, keys, name, nameOf) {
  const shares = {};
  for (const k of keys) {
    const s = String(values?.[k] ?? '').trim().replace(',', '.');
    if (!s) continue;
    const n = Number(s);
    if (!Number.isFinite(n) || n < 0 || n > 100) throw new Error(t('masterdata.form.mixRange', { field: nameOf(k) }));
    shares[k] = Math.round(n * 10) / 1000;
  }
  const keysSet = Object.keys(shares);
  if (!keysSet.length) return null;
  const sum = keysSet.reduce((s, k) => s + shares[k], 0);
  if (Math.abs(sum - 1) > TOLERANCE) throw new Error(t('masterdata.form.mixSum', { group: name, sum: pct(sum) }));
  return shares;
}

/** The mix from form values: only the person's areas count; nothing filled gives null. Throws with a German message. */
export function mixFromForm(values, areaIds, areaName = (id) => id) {
  const categories = group(values?.categories, MIX_CATEGORIES, t('masterdata.shiftMix.categories'), (k) => CATEGORY[k]);
  const areas = group(values?.areas, areaIds, t('masterdata.shiftMix.areas'), areaName);
  return categories || areas ? { categories: categories ?? {}, areas: areas ?? {} } : null;
}

/** "Tag 90 %, Nacht 10 %" (categories, then areas); empty without a mix. */
export function mixText(mix, areaName = (id) => id) {
  const part = (map, name) => Object.entries(map ?? {}).filter(([, v]) => v > 0)
    .map(([k, v]) => t('masterdata.shiftMix.part', { name: name(k), percent: pct(v) }));
  return [...part(mix?.categories, (k) => CATEGORY[k] ?? k), ...part(mix?.areas, areaName)].join(', ');
}

/**
 * Rows for the person view: planned against usual share, per category and area that appears in either.
 * Each row: { group: 'categories' | 'areas', key, name, planned, usual, effective } with shares or null (effective: the
 * shares that apply, from effectiveMix).
 */
export function mixRows(planned, usual, areaName = (id) => id, effective = null) {
  const rows = [];
  const add = (g, keys, name) => {
    for (const k of keys) {
      if (planned?.[g]?.[k] == null && usual?.[g]?.[k] == null) continue;
      rows.push({ group: g, key: k, name: name(k), planned: planned?.[g]?.[k] ?? null, usual: usual?.[g]?.[k] ?? null,
        effective: effective?.[g]?.[k] ?? null });
    }
  };
  add('categories', MIX_CATEGORIES, (k) => CATEGORY[k]);
  add('areas', [...new Set([...Object.keys(usual?.areas ?? {}), ...Object.keys(planned?.areas ?? {})])].sort(), areaName);
  return rows;
}

/** A share as "90 %" (empty for null). */
export const sharePercent = (share) => (share == null ? '' : t('masterdata.shiftMix.percent', { percent: pct(share) }));

/** How a usual mix affects the nights under the rules' night distribution (missing: HABIT, rules saved before it). */
export const nightNote = (nightDistribution) => (nightDistribution === 'EVEN' ? t('masterdata.shiftMix.nightNoteEven') : t('masterdata.shiftMix.nightNote'));

/**
 * The person never does nights (stats.nightReason 'NEVER', planners only) and the usual mix has a night share: in both
 * night distributions that share does not count, the other shares apply to the duties that are not nights.
 */
export const nightShareIgnored = (stats, usual) => stats?.nightReason === 'NEVER' && (usual?.categories?.NIGHT ?? 0) > 0;

/** The night note of the person's mix section: the never-nights note where it applies, else the one of the mode. */
export const mixNightNote = (nightDistribution, stats, usual) => (nightShareIgnored(stats, usual) ? t('mix.never.note') : nightNote(nightDistribution));

/**
 * The usual mix the rules apply, as the solver (RosterBuilder.nights): in EVEN, and for a person who never does nights
 * (never), a category mix with a night share (also 0) loses it and the other category shares are scaled to sum to 1
 * (none left: no category shares); the area shares stay. null when the stored mix applies as entered.
 */
export function effectiveMix(usual, nightDistribution, never) {
  const categories = usual?.categories ?? {};
  if (!(nightDistribution === 'EVEN' || never) || categories.NIGHT == null) return null;
  const rest = Object.entries(categories).filter(([k]) => k !== 'NIGHT');
  const sum = rest.reduce((a, [, v]) => a + v, 0);
  return { categories: sum > 0 ? Object.fromEntries(rest.map(([k, v]) => [k, v / sum])) : {}, areas: usual.areas ?? {} };
}

/** Lengths of fewer hours than these bounds: the classes of the rule personLengths (backend DutyHistory). */
const LENGTH_BOUNDS = [8, 10, 12];
const lengthClass = (hours) => LENGTH_BOUNDS.filter((b) => hours >= b).length;
/**
 * Fewer duties in the history give no usual shifts and lengths, only the lengths above the longest worked are unusual
 * (backend DutyHistory.MIN_DUTIES); without any duty nothing is unusual (RosterBuilder#unusual).
 */
const MIN_HISTORY_DUTIES = 10;

/** Months of the habits when the rules have none (backend Rules.DEFAULT_HABIT_MONTHS). */
export const DEFAULT_HABIT_MONTHS = 4;
/** Share of the duties that makes a length usual when the rules have none (backend Rules.DEFAULT_USUAL_LENGTH_PERCENT). */
export const DEFAULT_USUAL_LENGTH_PERCENT = 25;

/** The length classes by their lower bound in hours (backend DutyHistory#LENGTH_BOUNDS, Person#usualLengths). */
export const USUAL_LENGTHS = [0, 8, 10, 12];

/**
 * The part of a duty history { shifts, hours, months: { "2026-09": { shifts, hours } } } the rules of usual shifts and
 * lengths use for a month (backend DutyHistory#recent): the months from `count` months before it to the month before
 * it, as { history: { shifts, hours }, from, to } with the first and last such month. All duties, with from and to
 * null, without months (data written before them); all duties, with from and to null and short true, when the whole
 * history has fewer than the minimum of duties (it decides whether the history tells, backend RosterBuilder#unusual);
 * all duties, with from and to the first and last month of the history and older true, when those months hold no duty.
 */
export function recentHistory(dutyHistory, month, count) {
  const whole = Object.values(dutyHistory?.hours ?? {}).reduce((sum, n) => sum + (n > 0 ? n : 0), 0);
  if (whole < MIN_HISTORY_DUTIES) return { history: dutyHistory ?? {}, from: null, to: null, older: false, short: true };
  if (!dutyHistory?.months) return { history: dutyHistory, from: null, to: null, older: false };
  const from = addMonths(month, -count);
  const to = addMonths(month, -1);
  const shifts = {};
  const hours = {};
  for (const [key, m] of Object.entries(dutyHistory.months)) {
    if (key < from || key > to) continue;
    for (const [id, n] of Object.entries(m?.shifts ?? {})) shifts[id] = (shifts[id] ?? 0) + n;
    for (const [length, n] of Object.entries(m?.hours ?? {})) hours[length] = (hours[length] ?? 0) + n;
  }
  if (Object.values(hours).some((n) => n > 0)) return { history: { shifts, hours }, from, to, older: false };
  const keys = Object.keys(dutyHistory.months).sort();
  return { history: dutyHistory, from: keys[0] ?? null, to: keys.at(-1) ?? null, older: true };
}

/**
 * What the rules of usual shifts and lengths make of a person's duty history { hours: { "10.0": n } }: intro, the
 * sentence above the table, and unusual, the length classes that cost (null without any duty). Short says whether the
 * whole history has fewer than the minimum of duties; by default this history's own count decides. Percent: the share of
 * the duties a length class needs to be usual (backend DutyHistory#lengthClasses; not for a short history).
 */
export function habitNotes(dutyHistory, short, percent = DEFAULT_USUAL_LENGTH_PERCENT, usualLengths = null) {
  const byHours = Object.entries(dutyHistory?.hours ?? {}).filter(([, n]) => n > 0);
  const total = byHours.reduce((sum, [, n]) => sum + n, 0);
  const names = [t('people.habit.class0'), t('people.habit.class1'), t('people.habit.class2'), t('people.habit.class3')];
  // set for the person (backend Person#usualLengths): only these are usual, every other class is new, the history does not count
  const fixed = usualLengths?.length ? t('people.habit.fixed', { usual: names.filter((_, i) => usualLengths.includes(USUAL_LENGTHS[i])).join(', '),
    classes: names.filter((_, i) => !usualLengths.includes(USUAL_LENGTHS[i])).join(', ') || t('people.habit.none') }) : null;
  if (total === 0) return { intro: t('people.habit.noDuties'), unusual: fixed };
  const byClass = new Map();
  for (const [hours, n] of byHours) byClass.set(lengthClass(Number(hours)), (byClass.get(lengthClass(Number(hours))) ?? 0) + n);
  const longest = Math.max(-1, ...byClass.keys());
  const usual = (i) => byClass.has(i) && 100 * byClass.get(i) >= percent * total;
  const few = short ?? total < MIN_HISTORY_DUTIES;
  // not worked in these months (the whole weight) and worked under the share (half of it, backend Staff#lengthCost)
  const classes = names.filter((_, i) => (few ? i > longest : !byClass.has(i))).join(', ') || t('people.habit.none');
  const rare = few ? '' : names.filter((_, i) => byClass.has(i) && !usual(i)).join(', ');
  return {
    intro: few ? t('people.habit.tooFew', { duties: total, min: MIN_HISTORY_DUTIES }) : t('people.habit.intro', { duties: total }),
    unusual: fixed ?? (few ? t('people.habit.longer', { classes })
      : [t('people.habit.unusual', { classes }), rare && t('people.habit.rare', { classes: rare, percent })].filter(Boolean).join(' ')),
  };
}
