// What is new after an update: the highlights (highlights.json in the root of the repository) of every version since
// the one this user saw last, once per version, in a dialog that can be switched off. Kept in this browser like the
// other display choices, nothing leaves it: the version the browser started with, per login name the last version seen
// and whether the dialog is off.
import { h } from './dom.js';
import { OLD_KEYS } from './menu-notice.js';
import { isNewer, parseVersion } from './release.js';
import { t } from './texts.js';

const FROM = 'whats-new-from';
const seenKey = (user) => `whats-new-seen:${user}`;
const offKey = (user) => `whats-new-off:${user}`;
/** What a browser that an earlier version used is taken to know. */
const BEFORE = '0.58.0';
/** Written by earlier versions: menu-notice on every start since 0.58.0, the others on a choice after the login. */
const EARLIER = ['menu-notice', 'release-dismissed', ...OLD_KEYS];
/** The design: on the server the login page stores it too, before anyone was ever logged in. */
const THEME = 'dispofold-theme';

/**
 * The first start with this feature in this browser stores where the news begin: after 0.58.0 where an earlier version
 * was in use, else (a fresh installation) after the version running now. Before menuNotice(), which marks the browser.
 */
export function markStart(storage, version, desktop = false) {
  try {
    if (storage.getItem(FROM) !== null) return;
    storage.setItem(FROM, [...EARLIER, ...(desktop ? [THEME] : [])].some((key) => storage.getItem(key) !== null) ? BEFORE : version);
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

/** The dialog with the highlights of these versions; closing it, however, marks this version as seen. switchedOff: called
 * after it was closed with the news switched off. */
function whatsNewDialog(storage, user, version, versions, highlights, switchedOff) {
  const off = h('input', { type: 'checkbox', onchange: () => setShown(storage, user, !off.checked) });
  const close = h('button.btn.btn-primary', { type: 'button', onclick: () => dialog.close() }, t('whatsNew.close'));
  const dialog = h('dialog.dialog.whats-new', { 'aria-labelledby': 'whats-new-title' },
    h('h2', { id: 'whats-new-title' }, t('whatsNew.title')),
    versions.length > 1 && h('p.muted', {}, t('whatsNew.several', { count: versions.length })),
    h('div.whats-new-list', { tabindex: '0', role: 'group', 'aria-labelledby': 'whats-new-title' }, versions.map((v) => {
      const lang = languageOf(navigator.language, highlights[v]);
      return [h('h3', {}, t('whatsNew.version', { version: v })), h('ul', { lang }, highlights[v][lang].map((point) => h('li', {}, point)))];
    })),
    h('label.check', {}, off, t('whatsNew.off')),
    h('div.toolbar', {}, close, h('a.btn.btn-secondary', { href: '#/aenderungen', onclick: () => dialog.close() }, t('whatsNew.all'))));
  dialog.addEventListener('close', () => {
    dialog.remove();
    markSeen(storage, user, version);
    if (off.checked) switchedOff();
  });
  document.body.append(dialog);
  dialog.showModal();
  close.focus();
}

/** After the login (planners): shows what is new since the version this user saw last, if anything and if wanted. */
export function showWhatsNew(storage, user, version, highlights, switchedOff) {
  const versions = shown(storage, user) ? unseen(storage, user, version, highlights) : [];
  if (versions.length) whatsNewDialog(storage, user, version, versions, highlights, switchedOff);
  else markSeen(storage, user, version);
}
