// A button that opens a short list of actions ("Plan ▾" in the Dienstplan), with the classes .menu and .menu-list.
import { h } from './dom.js';

/**
 * label: the button's text; id: the list's id; items() returns the item buttons and runs at every opening, so the
 * items follow the state (a disabled one stays listed). Arrow keys move between the items; Escape, Tab or a click
 * outside close it; an item closes the list before its action runs.
 */
export function menuButton(label, id, items) {
  const list = h('ul.menu-list', { id, hidden: true });
  const toggle = h('button.btn.btn-secondary', { type: 'button', 'aria-expanded': 'false', 'aria-controls': id,
    onclick: () => (list.hidden ? open() : close()) }, label, h('span', { 'aria-hidden': 'true' }, ' ▾'));
  const box = h('div.menu', {}, toggle, list);
  // a click elsewhere closes it; the page left while it is open: the listener goes with the next click
  const onDocClick = (e) => { if (!box.isConnected || !box.contains(e.target)) close(); };

  function open() {
    list.replaceChildren(...items().flat().filter(Boolean).map((b) => h('li', {}, b)));
    list.hidden = false;
    toggle.setAttribute('aria-expanded', 'true');
    list.querySelector('button:not(:disabled)')?.focus();
    document.addEventListener('click', onDocClick, true);
  }

  function close(focusToggle = false) {
    list.hidden = true;
    toggle.setAttribute('aria-expanded', 'false');
    document.removeEventListener('click', onDocClick, true);
    if (focusToggle) toggle.focus();
  }

  list.addEventListener('click', (e) => { if (e.target.closest('button')) close(true); }, true);
  box.addEventListener('keydown', (e) => {
    if (list.hidden) return;
    if (e.key === 'Escape') {
      e.preventDefault();
      close(true);
    } else if (e.key === 'Tab') {
      close(); // the focus moves on as usual
    } else if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
      e.preventDefault();
      const buttons = [...list.querySelectorAll('button:not(:disabled)')];
      const i = buttons.indexOf(document.activeElement);
      const next = e.key === 'ArrowDown' ? (i + 1) % buttons.length : (i <= 0 ? buttons.length : i) - 1;
      buttons[next]?.focus();
    }
  });
  return box;
}
