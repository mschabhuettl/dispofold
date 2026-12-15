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
