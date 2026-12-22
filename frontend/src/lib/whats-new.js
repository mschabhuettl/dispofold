// What is new after an update: the highlights (highlights.json in the root of the repository) of every version since
// the one this user saw last, once per version, in a dialog that can be switched off. Kept in this browser like the
// other display choices, nothing leaves it: the version the browser started with, per login name the last version seen
// and whether the dialog is off.
import { OLD_KEYS } from './menu-notice.js';
import { isNewer, parseVersion } from './release.js';

const FROM = 'whats-new-from';
const seenKey = (user) => `whats-new-seen:${user}`;
const offKey = (user) => `whats-new-off:${user}`;
/** What a browser that an earlier version used is taken to know. */
const BEFORE = '0.58.0';
/** Written by earlier versions: menu-notice on every start since 0.58.0, the others on a choice after the login. */
const EARLIER = ['menu-notice', 'release-dismissed', ...OLD_KEYS];

/**
 * The first start with this feature in this browser stores where the news begin: after 0.58.0 where an earlier version
 * was in use, else (a fresh installation) after the version running now. Before menuNotice(), which marks the browser.
 */
export function markStart(storage, version) {
  try {
    if (storage.getItem(FROM) !== null) return;
    storage.setItem(FROM, EARLIER.some((key) => storage.getItem(key) !== null) ? BEFORE : version);
  } catch { /* storage blocked: no news */ }
}

/** The versions with highlights the user has not seen, up to the one running now, newest first. */
export function unseen(storage, user, version, highlights) {
  let last = null;
  try { last = storage.getItem(seenKey(user)) ?? storage.getItem(FROM); } catch { /* storage blocked */ }
  if (!parseVersion(last)) return []; // nothing can be remembered: better no news than the same ones on every start
  return Object.keys(highlights).filter((v) => isNewer(v, last) && !isNewer(v, version)).sort((a, b) => (isNewer(a, b) ? -1 : 1));
}

/** Remembers the version running now as seen; an older one than the last seen changes nothing. */
export function markSeen(storage, user, version) {
  try {
    if (isNewer(version, storage.getItem(seenKey(user)))) storage.setItem(seenKey(user), version);
  } catch { /* storage blocked */ }
}

/** Whether the user wants to see the news after an update (yes unless switched off). */
export function shown(storage, user) {
  try { return storage.getItem(offKey(user)) !== '1'; } catch { return true; }
}

export function setShown(storage, user, on) {
  try { storage.setItem(offKey(user), on ? '0' : '1'); } catch { /* storage blocked */ }
}

/** The language of an entry: English in an English browser if there is a text, else German like the interface. */
export const languageOf = (browser, entry) => (/^en\b/i.test(browser ?? '') && entry.en?.length ? 'en' : 'de');
