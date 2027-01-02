// Tiny DOM helpers. h('tag.class', {attrs, onclick}, ...children); children may be strings, nodes, arrays or null.
import { t } from './texts.js';

export function h(tag, attrs, ...children) {
  const [name, ...classes] = tag.split('.');
  const el = document.createElement(name);
  if (classes.length) el.className = classes.join(' ');
  for (const [k, v] of Object.entries(attrs ?? {})) {
    if (v == null || v === false) continue;
    if (k.startsWith('on')) el.addEventListener(k.slice(2), v);
    else if (k === 'class') el.className = [el.className, v].filter(Boolean).join(' ');
    else if (k === 'style' && typeof v === 'object') Object.assign(el.style, v);
    else if (k in el && k !== 'list' && typeof v !== 'string') el[k] = v;
    else el.setAttribute(k, v === true ? '' : v);
  }
  append(el, children);
  return el;
}

export function append(el, children) {
  for (const c of children.flat(Infinity)) {
    if (c == null || c === false) continue;
    el.append(c instanceof Node ? c : String(c));
  }
  return el;
}

const SVG_NS = 'http://www.w3.org/2000/svg';
export function svg(tag, attrs, ...children) {
  const el = document.createElementNS(SVG_NS, tag);
  for (const [k, v] of Object.entries(attrs ?? {})) if (v != null) el.setAttribute(k, v);
  return append(el, children);
}

let toastTimer;
/**
 * How long a toast stays: success messages fade after 4 s, one with an action (such as "Rückgängig") after 10 s,
 * errors stay until the user closes them. None goes while the keyboard is on its button.
 */
export const toastDuration = (error, action = null) => (error ? null : action ? 10000 : 4000);

/**
 * The toast leaves its place at the lower edge for the upper one while it would lie over what has the keyboard
 * (main.js calls this whenever that may have changed; a click leaves no keyboard on a button).
 */
export function clearOfKeyboard() {
  const el = document.getElementById('toast');
  const at = document.activeElement;
  if (!el || el.hidden || !at || el.contains(at)) return;
  const covers = () => {
    const [a, b] = [el.getBoundingClientRect(), at.getBoundingClientRect()];
    return a.left < b.right && b.left < a.right && a.top < b.bottom && b.top < a.bottom;
  };
  el.classList.remove('toast-top');
  if (!at.matches(':focus-visible') || !covers()) return;
  el.classList.add('toast-top');
  if (covers()) el.classList.remove('toast-top'); // larger than the way between the two places
}

/** A message at the bottom; action { label, onclick } adds a button that closes the message and runs onclick. */
export function toast(message, error = false, action = null) {
  const el = document.getElementById('toast');
  if (!el) return; // the page was replaced (desktop end or restart page)
  const close = () => {
    const keyboard = el.querySelector(':focus-visible');
    el.hidden = true;
    if (keyboard) document.getElementById('main').focus({ preventScroll: true }); // its button is gone: on at the page
  };
  el.replaceChildren();
  append(el, [h('span', {}, message),
    action && h('button.toast-action', { type: 'button', onclick: () => { close(); action.onclick(); } }, action.label),
    error && h('button.toast-close', { type: 'button', 'aria-label': t('common.closeMessage'), title: t('common.closeMessage'), onclick: close }, '×')]);
  el.className = error ? 'toast error' : 'toast';
  el.hidden = false;
  clearOfKeyboard();
  // announce through a live region that is always present
  const live = document.getElementById('live');
  if (live) live.textContent = message;
  clearTimeout(toastTimer);
  const ms = toastDuration(error, action);
  // not while the keyboard is on its button, which would leave the keyboard nowhere
  const fade = () => { if (el.contains(document.activeElement)) toastTimer = setTimeout(fade, 1000); else close(); };
  if (ms) toastTimer = setTimeout(fade, ms);
}

export const fmt = {
  num: (v, digits = 0) => (v == null ? '–' : Number(v).toLocaleString('de-AT', { minimumFractionDigits: digits, maximumFractionDigits: digits })),
  pct: (v) => (v == null ? '–' : `${Math.round(v * 100)} %`),
};

/**
 * A button is switched off while its action runs, and a switched off button loses the keyboard. Called before, this
 * returns what gives it back afterwards, once the button is on again and unless something else has the keyboard by then.
 */
export function keyboardBack(button) {
  const had = button && document.activeElement === button;
  return () => { if (had && !button.disabled && document.activeElement === document.body) button.focus(); };
}

/** Runs an async action, shows errors as toast. Returns the result or undefined on error. */
export async function guarded(action, successMessage) {
  try {
    const r = await action();
    if (successMessage) toast(successMessage);
    return r;
  } catch (e) {
    toast(e.message || String(e), true);
    return undefined;
  }
}

/**
 * A question with OK and Abbrechen; resolves true for OK. Always this instead of confirm(): in the program window
 * confirm() asks nothing and counts as yes (the window's dialog plugin makes it a promise; WebKit on macOS has no
 * dialog of its own there either). A page change while it is open (the browser's Back) counts as Abbrechen; with
 * mayLeave only once the page is really left, so that staying on it does not answer the question (ctx.ask in main.js:
 * for a question after an answer of the server or after ctx.mayLeave, when the page may be left already).
 */
export function ask(question, mayLeave = () => true) {
  const before = document.activeElement;
  const dialog = h('dialog.dialog.question', { role: 'alertdialog', 'aria-label': question },
    h('p', { id: 'question-text' }, question),
    h('div.toolbar', {},
      h('button.btn.btn-primary', { type: 'button', onclick: () => dialog.close('yes') }, t('common.ok')),
      h('button.btn.btn-secondary', { type: 'button', onclick: () => dialog.close() }, t('common.cancel'))));
  // a key still held down from the click that asked (Enter on a button repeats) must not answer OK
  dialog.addEventListener('keydown', (e) => { if (e.repeat) e.preventDefault(); });
  const left = async () => { if (await mayLeave()) dialog.close(); };
  return new Promise((resolve) => {
    dialog.addEventListener('close', () => {
      window.removeEventListener('hashchange', left);
      dialog.remove();
      resolve(dialog.returnValue === 'yes');
      // the button that asked may be locked until its action ends, and then cannot take the keyboard back at once
      setTimeout(() => { if (document.activeElement === document.body) before?.focus(); });
    });
    window.addEventListener('hashchange', left);
    document.body.append(dialog);
    dialog.showModal(); // the keyboard is on OK, its first button
  });
}

/**
 * Offers a downloaded Blob as a file: object URL, temporary <a download> click, then revoke.
 * Works in browsers and in the desktop window, where links to export URLs on the custom scheme fail.
 */
export function saveBlob(blob, filename, { doc = globalThis.document, urls = globalThis.URL, later = (f) => setTimeout(f, 1000) } = {}) {
  const url = urls.createObjectURL(blob);
  const a = doc.createElement('a');
  a.href = url;
  a.download = filename;
  a.style.display = 'none';
  doc.body.append(a);
  a.click();
  a.remove();
  later(() => urls.revokeObjectURL(url));
}

/** The program window did not save a file. */
export class DownloadError extends Error {}
export const downloadFailedText = ({ name, folder } = {}) => t('desktop.download.failed', { name: name ?? '', folder: folder ?? '' });

/**
 * Only in the program window, called right before saveBlob: resolves once the shell says that the file is saved, throws
 * a DownloadError when saving failed or the shell says nothing (a download the window blocks causes no event).
 */
export function downloadSaved({ target = globalThis.window, wait = 60000 } = {}) {
  return new Promise((resolve, reject) => {
    const heard = new AbortController();
    const on = (type, fn) => target.addEventListener(type, (e) => { heard.abort(); clearTimeout(timer); fn(e.detail ?? {}); }, { signal: heard.signal });
    const timer = setTimeout(() => { heard.abort(); reject(new DownloadError(t('desktop.download.unknown'))); }, wait);
    on('dispofold-download', resolve);
    on('dispofold-download-failed', (detail) => reject(new DownloadError(downloadFailedText(detail))));
  });
}
