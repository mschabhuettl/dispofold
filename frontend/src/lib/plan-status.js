// The state of a plan in words: the headline of the Dienstplan, the rules shown as chips on the Prüfen page, the
// checklist before closing a month and the mode "Planen" suggests. Pure, no DOM.
import { parseLocalDateTime, parseTime } from './dates.js';
import { t } from './texts.js';

/** Person hours with at most one decimal: "16", "7,5". */
export const hours = (v) => (v == null ? '–' : Number(v).toLocaleString('de-AT', { maximumFractionDigits: 1 }));

/**
 * Headline of the status line, one verdict with one number: { level, text } with level 'good', 'warn' (open
 * duties, no demand), 'bad' (rule violations, said first), 'solving' (the running time and when the last better plan
 * came) or 'none' (no plan yet, or no analysis to judge it). open is the number of open duties (openDuties), null
 * without an analysis (then only the uncovered person hours of the score may be known); hard null: the violations are
 * not known (no analysis, and the state gives no current count), so nothing can be judged.
 */
export function planHeadline({ solving = false, seconds = 0, improvedSeconds = null, planned = true, hard = 0, open = null, uncoveredHours = null,
  duties = null, areas = 0, areasWithoutDemand = 0 }) {
  if (solving) {
    return { level: 'solving', text: improvedSeconds > 0
      ? t('roster.headline.improving', { seconds, ago: Math.max(0, seconds - improvedSeconds) }) : t('roster.headline.solving', { seconds }) };
  }
  if (!planned) return { level: 'none', text: t('common.noPlan') };
  if (hard == null) return { level: 'none', text: t('roster.headline.unknown') };
  if (hard > 0) return { level: 'bad', text: t('roster.headline.hard', { count: hard }) };
  const warn = (text) => ({ level: 'warn', text });
  // no gap is no reassurance where no area asks for anyone: an empty plan or areas without minimum demand
  if (areas > 0 && areasWithoutDemand >= areas) return warn(duties === 0 ? t('roster.headline.noDemandEmpty') : t('roster.headline.noDemand'));
  if (open > 0) return warn(t('roster.headline.gaps', { count: open, hours: hours(uncoveredHours) }));
  if (open == null && uncoveredHours > 0) return warn(t('roster.headline.uncovered', { hours: hours(uncoveredHours) }));
  if (areasWithoutDemand > 0) return warn(t('roster.headline.someWithoutDemand', { count: areasWithoutDemand }));
  if (duties === 0) return warn(t('roster.headline.empty'));
  // usable only when the analysis says so
  return open === 0 ? { level: 'good', text: t('roster.headline.good') } : { level: 'none', text: t('roster.headline.unknown') };
}

/**
 * The plan's state in the status line of the Dienstplan: "abgeschlossen", "Entwurf (abgebrochen)" for a plan the
 * server keeps as STOPPED (a run stopped or cut off by a restart left its state up to then; planning again ends it),
 * else "Entwurf". Printouts keep printStatus (lib/print.js).
 */
export const planStatusWord = (status) => (status === 'CLOSED' ? t('print.status.closed')
  : status === 'STOPPED' ? t('roster.status.stopped') : t('print.status.draft'));

/**
 * Why a STOPPED plan is one, next to its status word: null for other plans and for plans stored before the server
 * kept the reason (they show as before).
 */
export function stopReasonText({ status, stopReason } = {}) {
  if (status !== 'STOPPED') return null;
  return { STOP: t('roster.stopReason.stop'), RESTART: t('roster.stopReason.restart'), REOPEN: t('roster.stopReason.reopen'),
    PLAN_IMPORT: t('roster.stopReason.import'), BY_HAND: t('roster.stopReason.byHand') }[stopReason] ?? null;
}

/** The message when a planning ends: whether its time limit ended it before its moves (the plan then depends on the machine). */
export const finishedMessage = ({ timeLimitReached = false }) => (timeLimitReached ? t('roster.finishedTimeLimit') : t('roster.finished'));

/** Minutes of a shift { start, end } ("HH:mm"): over midnight into the next day, equal times 24 hours. */
const shiftMinutes = (s) => {
  const m = (((parseTime(s.end) - parseTime(s.start)) % 1440) + 1440) % 1440;
  return m === 0 ? 1440 : m;
};

/**
 * The open duties of a plan, counted from the gaps of its analysis (person hours stay the measure of how much is
 * missing): per area, gaps that follow each other without a break form one stretch, cut from its start into pieces
 * as long as the area's longest shift (12 hours without shifts); each piece counts the most people missing at any
 * time in it. So one duty taken out of a covered plan counts 1, also where its time falls into several gaps with
 * different demand, two people missing at once count 2, and a whole day without anybody counts as many duties as
 * the longest shift needs to cover it.
 * @param {object[]} gaps [{ areaId, from, to, required, planned }] with local date-times as in the analysis
 * @param {object[]} shifts the shifts of the dataset [{ areaId, start, end }]
 */
export function openDuties(gaps = [], shifts = []) {
  const byArea = new Map();
  for (const g of gaps) {
    if (!byArea.has(g.areaId)) byArea.set(g.areaId, []);
    byArea.get(g.areaId).push({ from: parseLocalDateTime(g.from), to: parseLocalDateTime(g.to), missing: g.required - g.planned });
  }
  let count = 0;
  for (const [areaId, list] of byArea) {
    const longest = Math.max(0, ...shifts.filter((s) => s.areaId === areaId).map(shiftMinutes)) || 720;
    list.sort((a, b) => a.from - b.from);
    for (let i = 0; i < list.length;) {
      // one stretch: gaps without a break between them
      let j = i + 1;
      while (j < list.length && list[j].from <= list[j - 1].to) j++;
      const stretch = list.slice(i, j);
      for (let p = stretch[0].from; p < stretch.at(-1).to; p += longest) {
        count += Math.max(0, ...stretch.filter((g) => g.from < p + longest && g.to > p).map((g) => g.missing));
      }
      i = j;
    }
  }
  return count;
}

/**
 * The mode "Planen" suggests for a plan that has duties: 'gaps' ("Nur Lücken füllen") once the plan was printed or
 * exported (issued) or the month has begun (today, 'YYYY-MM-DD', on or after its first day), else 'improve'
 * ("Verbessern"); "Ganz neu planen" is 'fresh'.
 */
/**
 * Whether "Planen" asks how to plan: the plan has duties of people in the data. Duties of people that are gone (the
 * plan of an earlier dataset, e.g. the demo data before a real import) show nowhere and are not asked about.
 */
export const hasDuties = (assignments, people) => {
  const ids = new Set(people.map((p) => p.id));
  return assignments.some((a) => a.shiftId && ids.has(a.personId));
};

export const defaultSolveMode = ({ issued = null, month, today }) => (issued || today >= `${month}-01` ? 'gaps' : 'improve');

/** The deductions of the plan quality (the soft score without its sign), null without a score. */
export function qualityDeductions(score) {
  const soft = /(-?\d+)soft/.exec(String(score ?? ''));
  return soft ? Math.abs(Number(soft[1])) : null;
}

/**
 * The rule of a strict order (areaPriorityFirst) weighs far more than the others by design: it is left out of the
 * shares, or every other quality rule would disappear beside it.
 */
const STRICT_ORDER = 'areaPriorityFirst';

/**
 * The quality rules with the largest share of the deductions, from PlanAnalysis.constraints: at most n of
 * [{ c, share }], share in whole percent of all quality deductions (at least 1), largest first.
 */
export function qualityShares(constraints = [], n = 3) {
  const soft = constraints.filter((c) => c.level === 'SOFT' && c.score < 0 && c.id !== STRICT_ORDER);
  const total = soft.reduce((sum, c) => sum + c.score, 0);
  // a rule under half a percent is no main cause
  return soft.sort((a, b) => a.score - b.score).slice(0, n).map((c) => ({ c, share: Math.round((c.score / total) * 100) }))
    .filter((s) => s.share > 0);
}

/**
 * The score in words: rule violations (their count, not the hard score), missing and surplus staff in person hours,
 * and the plan quality as the rules with the largest share of its deductions (shares from qualityShares, named by
 * label), or the deductions as a number without shares; '–' without a score.
 */
export function scoreWords({ score, hard = 0, uncovered = null, overstaffed = null, shares = [], label = (c) => c.id }) {
  const soft = qualityDeductions(score);
  if (soft == null) return '–';
  const quality = shares.length ? t('roster.scoreQualityShares', { list: shares.map((s) => `${label(s.c)} ${s.share} %`).join(', ') })
    : t('roster.scoreQualityNumber', { soft: soft.toLocaleString('de-AT') });
  return t('roster.scoreWords', { hard: hard ?? 0, uncovered: hours(uncovered ?? 0), overstaffed: hours(overstaffed ?? 0), quality });
}

/** A soft rule gets a chip when it has at least this share of the plan's soft penalty ... */
export const SOFT_SHARE = 0.1;
/** ... and is among the largest this many. */
export const SOFT_CHIPS = 5;

/**
 * Rules to point at below the headline, from PlanAnalysis.constraints: every hard rule with matches (most first),
 * then the soft rules that cause a high share of the soft penalty (SOFT_SHARE of the total, at most SOFT_CHIPS,
 * largest first). Demand (medium) is left out: its gaps are in the headline.
 */
export function problemConstraints(constraints = []) {
  const hard = constraints.filter((c) => c.level === 'HARD' && c.matches > 0).sort((a, b) => b.matches - a.matches);
  const soft = constraints.filter((c) => c.level === 'SOFT' && c.score < 0 && c.matches > 0 && !PERSONLESS.has(c.id) && c.id !== STRICT_ORDER);
  const total = soft.reduce((sum, c) => sum + c.score, 0);
  const high = soft.filter((c) => c.score / total >= SOFT_SHARE).sort((a, b) => a.score - b.score).slice(0, SOFT_CHIPS);
  return [...hard, ...high];
}

/**
 * Quality rules whose matches belong to no person (an area and a day): no chip, whose list shows people's hits; the
 * Prüfen page lists them always (see problems.js).
 */
export const PERSONLESS = new Set(['overMinimum']);

/** The fairness rules compare everybody in one match: their match count says nothing. */
const COMPARISONS = new Set(['fairNights', 'fairWeekends', 'fairHolidays', 'fairUnpopular']);

/** The number on a rule's chip: its matches, null for a fairness comparison. */
export const chipCount = (c) => (COMPARISONS.has(c.id) ? null : c.matches);

/**
 * Checklist before closing a month: rule violations, open duties (openDuties with the dataset's shifts), plan out of
 * date; each { ok, text }. Without an analysis the gaps are unknown and count as open, and so are the violations when
 * the state gives no current count (null).
 */
export function closeChecklist(state, analysis, shifts = []) {
  const hard = analysis?.hardViolations ?? state.hardViolations;
  const gaps = analysis?.gaps ? openDuties(analysis.gaps, shifts) : null;
  const stale = Boolean(state.stale || state.previousMonthChanged || analysis?.previousMonthChanged);
  return [
    { ok: hard === 0, text: hard == null ? t('closeMonth.hardUnknown') : hard ? t('roster.headline.hard', { count: hard }) : t('closeMonth.hardNone') },
    gaps == null ? { ok: false, text: t('closeMonth.noAnalysis') }
      : { ok: gaps === 0, text: gaps ? t('roster.headline.gaps', { count: gaps, hours: hours(analysis.uncoveredHours) }) : t('closeMonth.gapsNone') },
    { ok: !stale, text: stale ? t('closeMonth.stale') : t('closeMonth.current') },
  ];
}

/** How many areas have no minimum demand at all (no demand rule asks for at least one person): nobody is planned there. */
export const areasWithoutDemand = (dataset) => (dataset.areas ?? [])
  .filter((a) => !(dataset.demand ?? []).some((d) => d.areaId === a.id && Number(d.min) > 0)).length;
