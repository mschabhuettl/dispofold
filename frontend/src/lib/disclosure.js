// Native disclosures with a full-width header, optional count and short context.
import { h } from './dom.js';

export function disclosure({ title, count = null, info = '', variant = 'a', id }, ...content) {
  return h(`details.fold-${variant}`, { id },
    h('summary', {}, typeof title === 'string' ? h('span.fold-title', {}, title) : title,
      count != null && h('span.fold-count', {}, String(count)),
      info && h('span.fold-info', {}, info),
      h(`span.${variant === 'a' ? 'fold-chevron' : 'fold-switch'}`, { 'aria-hidden': 'true' }, variant === 'a' ? '▾' : '')),
    h('div.fold-body', {}, content));
}

/**
 * Opens a fold and moves the focus to el in it, for an explicit request (a link that opens the fold, an address). The
 * fold opens with a transition: right after opening, and still at its toggle event, its content cannot take the focus;
 * a frame or two later it can. So tried at once and then on each frame, at most about a second, and only while the
 * focus is still where it was when asked, on the page itself or on a heading, and the user has not clicked or typed
 * since (never taken from where the user went).
 */
export function openAndFocus(fold, el, within = 1000) {
  const from = document.activeElement;
  const end = Date.now() + within;
  let input = false;
  const stop = () => { input = true; };
  const done = () => ['pointerdown', 'keydown'].forEach((type) => document.removeEventListener(type, stop, true));
  ['pointerdown', 'keydown'].forEach((type) => document.addEventListener(type, stop, true));
  fold.open = true;
  const free = () => {
    const at = document.activeElement;
    return !input && (!at || at === from || at === document.body || Boolean(at.matches?.('main, h1, h2')));
  };
  const attempt = () => {
    if (!el.isConnected || !free()) return done();
    el.focus();
    if (document.activeElement !== el && Date.now() < end) requestAnimationFrame(attempt);
    else done();
  };
  attempt();
}

// Older browsers without ::details-content need the native open state while printing.
if (typeof window !== 'undefined') {
  const openedForPrint = new Set();
  window.addEventListener('beforeprint', () => {
    for (const details of document.querySelectorAll('details.fold-a:not([open]), details.fold-b:not([open])')) {
      openedForPrint.add(details);
      details.open = true;
    }
  });
  window.addEventListener('afterprint', () => {
    for (const details of openedForPrint) details.open = false;
    openedForPrint.clear();
  });
}
