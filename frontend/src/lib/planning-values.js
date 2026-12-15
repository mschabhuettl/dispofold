// The planning values of this browser: start value, time limit and move limit for "Planen" (Einstellungen → Für
// Fachleute → Planung), in localStorage like the name display of the Dienstplan. They hold in this browser only; what
// is not set, broken or out of range is left to the server's default. The fields' values are strings ('' = default).
import { t } from './texts.js';

export const KEY = 'planning-values';
/** The smallest and largest value of each, as the server takes them (PlanService): whole numbers only. */
const MIN = { seed: 0, timeLimit: 5, moveLimit: 1 };
const MAX = { seed: Number.MAX_SAFE_INTEGER, timeLimit: 86400, moveLimit: Number.MAX_SAFE_INTEGER };
const NONE = { seed: '', timeLimit: '', moveLimit: '' };
/** The server's start value when none is sent (app.solver.seed): not an own value. */
const DEFAULT_SEED = '1';

/** Whether a value counts (else the default): a number, or digits only, whole and within the bounds of its field. */
export function valid(name, v) {
  if (typeof v !== 'number' && !(typeof v === 'string' && /^\s*\d+\s*$/.test(v))) return false;
  const n = Number(v);
  return Number.isSafeInteger(n) && n >= MIN[name] && n <= MAX[name];
}

/** The browser's localStorage, or null when the browser refuses it already on access (site data blocked). */
export function browserStorage() {
  try { return localStorage; } catch { return null; }
}

/** The values stored in this browser, as strings for the fields and the solve request ('' = the server's default). */
export function readValues(storage) {
  let stored = null;
  try { stored = JSON.parse(storage.getItem(KEY) ?? 'null'); } catch { /* broken or no storage: the defaults */ }
  const values = { ...NONE };
  for (const name of Object.keys(MIN)) if (stored && valid(name, stored[name])) values[name] = String(Number(stored[name]));
  return values;
}

/** Stores the valid values; nothing valid left removes the key (the defaults again). False: the browser kept nothing. */
export function saveValues(storage, values) {
  const kept = Object.fromEntries(Object.keys(MIN).filter((name) => valid(name, values[name] ?? '')).map((name) => [name, Number(values[name])]));
  try {
    if (Object.keys(kept).length) storage.setItem(KEY, JSON.stringify(kept));
    else storage.removeItem(KEY);
    return true;
  } catch {
    return false; // no storage or full: the defaults stay
  }
}

/** Back to the server's defaults. */
export function resetValues(storage) {
  try { storage.removeItem(KEY); } catch { /* no storage: nothing stored */ }
}

/** The message after Planen started: with the own values, unless the question before named them already (asked). */
export function startedText(values, asked) {
  const list = planningList(values);
  return list && !asked ? t('roster.startedWith', { list }) : t('roster.started');
}

/** The values that differ from the default, for the line in the Dienstplan ('' when none does). */
export function planningList(values) {
  return [values.seed !== '' && values.seed !== DEFAULT_SEED && t('planning.seed', { n: values.seed }), values.timeLimit !== '' && t('planning.timeLimit', { n: values.timeLimit }),
    values.moveLimit !== '' && t('planning.moveLimit', { n: values.moveLimit })].filter(Boolean).join(', ');
}
