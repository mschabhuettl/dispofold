// The planning values of this browser: start value, time limit and move limit for "Planen" (Einstellungen → Für
// Fachleute → Planung), in localStorage like the name display of the Dienstplan. They hold in this browser only; what
// is not set, broken or out of range is left to the server's default. The fields' values are strings ('' = default).
import { t } from './texts.js';

export const KEY = 'planning-values';
/** The smallest value of each, as the fields allowed it: whole numbers only. */
const MIN = { seed: 0, timeLimit: 5, moveLimit: 1 };
const NONE = { seed: '', timeLimit: '', moveLimit: '' };

/** Whether a value counts (else the default): a whole number from the smallest one of its field. */
export const valid = (name, v) => v !== '' && v !== null && Number.isInteger(Number(v)) && Number(v) >= MIN[name];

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

/** Stores the valid values; nothing valid left removes the key (the defaults again). */
export function saveValues(storage, values) {
  const kept = Object.fromEntries(Object.keys(MIN).filter((name) => valid(name, values[name] ?? '')).map((name) => [name, Number(values[name])]));
  try {
    if (Object.keys(kept).length) storage.setItem(KEY, JSON.stringify(kept));
    else storage.removeItem(KEY);
  } catch { /* no storage: the defaults stay */ }
}

/** Back to the server's defaults. */
export function resetValues(storage) {
  try { storage.removeItem(KEY); } catch { /* no storage: nothing stored */ }
}

/** The values set, for the line in the Dienstplan ('' when none is set). */
export function planningList(values) {
  return [values.seed !== '' && t('planning.seed', { n: values.seed }), values.timeLimit !== '' && t('planning.timeLimit', { n: values.timeLimit }),
    values.moveLimit !== '' && t('planning.moveLimit', { n: values.moveLimit })].filter(Boolean).join(', ');
}
