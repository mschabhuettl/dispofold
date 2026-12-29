// The full backup in one encrypted file (docs/api.md, "Vollsicherung"): the rules for the password of a new backup,
// the password header of a check or restore, and what the page says about a result.
import { ApiError } from './api.js';

/** As the server: at least 12 characters (code points) for a new backup; a check or restore asks for no minimum. */
export const MIN_PASSWORD = 12;
const MAX_PASSWORD_BYTES = 1024;
/** The largest backup the server takes (1 GiB). */
export const MAX_FILE = 1024 ** 3;

const utf8 = (s) => new TextEncoder().encode(s);

/** Longer than the server takes (1024 bytes in UTF-8): for a new backup and in the header of a check or restore. */
export const tooLong = (password) => utf8(password).length > MAX_PASSWORD_BYTES;

/** What is wrong with the password of a new backup and its repetition: 'empty', 'short', 'long', 'mismatch' or null. */
export function passwordProblem(password, repeat) {
  if (!password) return 'empty';
  if ([...password].length < MIN_PASSWORD) return 'short';
  if (tooLong(password)) return 'long';
  return password === repeat ? null : 'mismatch';
}

/** The header Dispofold-Password: Base64 of the UTF-8 bytes, as typed. */
export function passwordHeader(password) {
  let binary = '';
  for (const b of utf8(password)) binary += String.fromCharCode(b);
  return btoa(binary);
}

/** A duration in words: tenths below 10 s, whole seconds below a minute, then minutes and seconds. */
export function duration(millis) {
  const seconds = millis / 1000;
  if (seconds < 10) return `${seconds.toFixed(1).replace('.', ',')} s`;
  if (seconds < 60) return `${Math.round(seconds)} s`;
  const whole = Math.round(seconds);
  return `${Math.floor(whole / 60)} min ${whole % 60} s`;
}

const two = (n) => String(n).padStart(2, '0');
/** The file name of a new backup when the server names none: as the server's, at the time given. */
export const backupFileName = (at = new Date()) =>
  `Dispofold-Sicherung-${at.getFullYear()}-${two(at.getMonth() + 1)}-${two(at.getDate())}-${two(at.getHours())}${two(at.getMinutes())}.dfsicherung`;

/** The rows per table of a checked backup as [table, rows], by table name. */
export const tableRows = (result) => Object.entries(result?.tables ?? {}).sort(([a], [b]) => a.localeCompare(b));

/** When a backup was made (its UTC time), in local time in words. */
export const createdText = (created) =>
  new Date(created).toLocaleString('de-AT', { dateStyle: 'long', timeStyle: 'short' });

/** The size of a file in words: KB below a megabyte, else MB with one decimal. */
export function sizeText(bytes) {
  if (bytes < 1024 * 1024) return `${Math.max(1, Math.round(bytes / 1024))} KB`;
  return `${(bytes / 1024 / 1024).toFixed(1).replace('.', ',')} MB`;
}

/**
 * The outcome of a restore, sent by call (the file read before, so a fault reading it stays one to try again): the
 * answer only if it confirms the restore (verified, with its time). Anything else after sending says nothing sure:
 * { unknown: 'partly' } if Dispofold itself does not know (data.outcomeUnknown, the data may be replaced in part),
 * { unknown: 'lost' } for an answer cut off or without the confirmation, a body that could not be read, no connection,
 * the window without the backend (desktop.unreachable, desktop.restarting, desktop.requestLost) or a server error without a code. A coded refusal before
 * anything changed is thrown, to show and to try again.
 */
export async function restoreOutcome(call) {
  let answer;
  try {
    answer = await call();
  } catch (e) {
    if (!(e instanceof ApiError)) return { unknown: 'lost' };
    if (e.code === 'data.outcomeUnknown') return { unknown: 'partly' };
    if (e.code === 'desktop.unreachable' || e.code === 'desktop.restarting' || e.code === 'desktop.requestLost' || (!e.code && (e.status === 0 || e.status >= 500))) return { unknown: 'lost' };
    throw e;
  }
  const confirmed = answer && typeof answer === 'object' && answer.verified === true && Number.isFinite(answer.millis);
  return confirmed ? answer : { unknown: 'lost' };
}

/** The data folder is the store package's own copy (Windows deletes it with the package), as GET /api/desktop/info
 * names it only when that copy exists; not the real folder of variant U nor a folder given with --data. */
export const isPackageCopy = (dataDir) => /\\Packages\\[^\\]+\\LocalCache\\Local\\/i.test(dataDir ?? '');
