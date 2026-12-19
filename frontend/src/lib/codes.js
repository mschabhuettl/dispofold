// Texts for codes sent by the server (docs/api.md, "Fehlercodes"): errors, import messages, constraints and hits.
import { dayLabel } from './dates.js';
import { codeText, formatParams, t } from './texts.js';

/** The solve options (request.solveOptionRange, param "option"): the labels of their fields. */
const SOLVE_OPTION = { seed: 'roster.seed', timeLimitSeconds: 'roster.timeLimit', moveLimit: 'roster.moveLimit' };

/** Entry kinds named in import messages (param "kind"). */
const KIND = {
  area: t('kind.area'), areas: t('kind.areas'), shift: t('kind.shift'), shifts: t('kind.shifts'),
  person: t('kind.person'), people: t('kind.people'), absenceType: t('kind.absenceType'), absenceTypes: t('kind.absenceTypes'),
  absence: t('kind.absence'), absences: t('kind.absences'), wish: t('kind.wish'), wishes: t('kind.wishes'),
  holiday: t('kind.holiday'), holidays: t('kind.holidays'), demand: t('kind.demand'), history: t('kind.history'),
  fixed: t('kind.fixed'), previousDuty: t('kind.previousDuty'), previousDuties: t('kind.previousDuties'),
  restriction: t('kind.restriction'), restrictions: t('kind.restrictions'), period: t('kind.period'),
  periods: t('kind.periods'), familyRule: t('kind.familyRule'),
};

const CATEGORY = { EARLY: t('masterdata.category.early'), DAY: t('masterdata.category.day'),
  LATE: t('masterdata.category.late'), NIGHT: t('masterdata.category.night') };

/** Durations as decimal hours with one decimal, like the figures on the cards ("130,7"). */
const hours = (minutes) => (minutes / 60).toLocaleString('de-AT', { minimumFractionDigits: 1, maximumFractionDigits: 1 });

/**
 * Params as the texts use them: kinds and categories in German, durations in minutes also as decimal hours
 * ('restMinutes' gives 'restHours', 'minutes' gives 'hours'), loads in thousandths as decimals, a 0-based 'index'
 * also as 'number' counting from 1. Clock times (from, to) stay HH:MM.
 */
export function displayParams(params) {
  const out = { ...(params ?? {}) };
  for (const [k, v] of Object.entries(params ?? {})) {
    if (k === 'kind') out.kind = KIND[v] ?? v;
    else if (k === 'category') out.category = CATEGORY[v] ?? v;
    else if (k === 'option' && SOLVE_OPTION[v]) out.option = t(SOLVE_OPTION[v]);
    else if (k === 'minutes' && typeof v === 'number') out.hours = hours(v);
    else if (/Minutes$/.test(k) && typeof v === 'number') out[k.replace(/Minutes$/, 'Hours')] = hours(v);
    else if ((k === 'load' || k === 'mean') && typeof v === 'number') out[k] = v / 1000;
    else if (k === 'index' && typeof v === 'number') out.number = v + 1;
    else if (k === 'months' && typeof v === 'string') out.months = v.split(',').map((m) => formatParams({ m: m.trim() }).m).filter(Boolean).join(', ');
  }
  return out;
}

/** Error or import message { code, params, error? } (a plain string from an older server passes through). */
export function messageText(m) {
  if (m == null) return '';
  if (typeof m === 'string') return m;
  return m.code ? codeText(`error.${m.code}`, displayParams(m.params), m.error ?? m.text) : (m.error ?? m.text ?? '');
}

/**
 * Result of an update check (GET /api/desktop/update): text of errorCode/errorParams, and whether it is a fault.
 * Having no update source is a setting, not a fault: the program then never goes online.
 */
export function updateProblem(info) {
  if (!info?.errorCode && !info?.error) return null;
  const text = info.errorCode ? codeText(`error.${info.errorCode}`, displayParams(info.errorParams), info.error) : info.error;
  return { text, fault: info.errorCode !== 'desktop.update.noSource' };
}

export function constraintLabel(c) {
  return codeText(`constraint.${c.id}.label`, {}, c.label ?? c.id);
}

/** Description of a constraint; its numbers (rest hours, block lengths, ...) come from the rule parameters. */
export function constraintDescription(c, rules = {}) {
  return codeText(`constraint.${c.id}.description`, rules, c.description ?? '');
}

/** The code of each shift by its id, for {@link hitText}: the plan shows codes, not ids. */
export function shiftCodes(dataset) {
  return new Map(dataset.shifts.map((s) => [s.id, s.code ?? s.id]));
}

/** Date and date-time values of params within the month as the plan writes the day, with the time after it. */
function shortDays(params, month) {
  const out = { ...(params ?? {}) };
  for (const [k, v] of Object.entries(out)) {
    const m = typeof v === 'string' ? /^((\d{4}-\d{2})-\d{2})(?:T(\d{2}:\d{2})(?::\d{2})?)?$/.exec(v) : null;
    if (m?.[2] === month) out[k] = m[3] ? `${dayLabel(m[1])} ${m[3]}` : dayLabel(m[1]);
  }
  return out;
}

/**
 * Explanation of one constraint hit; the code may come with or without the 'hit.' prefix. Days of the planning month
 * (YYYY-MM, when given) in the short form of the plan ("Di 12.01."), other days in full.
 */
export function hitText(hit, areaNames = null, shiftCodes = null, month = null) {
  if (!hit.code) return hit.text ?? '';
  // the area by its name and the shift by its code where the caller knows them
  let params = areaNames?.has(hit.params?.areaId) ? { ...hit.params, areaId: areaNames.get(hit.params.areaId) } : hit.params;
  for (const name of ['shiftId', 'previousShiftId', 'fromShiftId', 'toShiftId']) {
    if (shiftCodes?.has(params?.[name])) params = { ...params, [name]: shiftCodes.get(params[name]) };
  }
  if (month) params = shortDays(params, month);
  let key = hit.code.startsWith('hit.') ? hit.code : `hit.${hit.code}`;
  // the scaled goal is only named when it differs from the goal
  if (key === 'hit.targetHours' && params?.scaledMinutes != null && params.scaledMinutes !== params.targetMinutes) key = 'hit.targetHoursScaled';
  // a length the recent months had rarely costs half of one they did not have
  if (key === 'hit.personLengths' && params?.rare) key = 'hit.personLengthsRare';
  // the usual lengths are set for the person: the history does not count
  if (key === 'hit.personLengths' && params?.fixed) key = 'hit.personLengthsFixed';
  return codeText(key, displayParams(params), hit.text);
}
