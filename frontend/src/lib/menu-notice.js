// The one-time notice that the menu was reordered (main.js): only in a browser that an earlier version used, known by
// a key that version stored on a choice after the login; a first visit stores the marker at once and never gets it.
// The theme is no such key: the login page stores it too (theme.js), before anyone was ever logged in.
/** The keys earlier versions wrote on a choice after the login (main.js, roster.js, functions.js, area-matrix.js, take-over.js). */
export const OLD_KEYS = [
  'nav-collapsed', 'roster-names', 'functions-names',
  'area-matrix-view', 'area-matrix-pick', 'importSource',
];

const MARKER = 'menu-notice';

/** True when the notice is to be shown; a browser without an old key gets the marker instead. */
export function menuNotice(storage) {
  try {
    if (storage.getItem(MARKER) === 'seen') return false;
    if (OLD_KEYS.some((key) => storage.getItem(key) !== null)) return true;
    storage.setItem(MARKER, 'seen');
  } catch { /* storage blocked: no notice */ }
  return false;
}

/** "Ausblenden": the notice never comes back in this browser. */
export function dismissMenuNotice(storage) {
  try { storage.setItem(MARKER, 'seen'); } catch { /* storage blocked */ }
}
