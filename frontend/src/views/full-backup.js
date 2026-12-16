// Einstellungen → Für Fachleute, Sicherung (#/fachleute/sicherung): the full backup in one encrypted file. Create one
// (the password twice, at least 12 characters), check one (without a password only whether this program can read it,
// with it what it holds and how long that took) and restore one after its summary and an explicit confirmation. One
// thing at a time: while one runs the buttons wait. Progress is the time running, never a percentage (no step of the
// server is known in advance). Planners only (the route); docs/api.md, "Vollsicherung".
import { h, saveBlob } from '../lib/dom.js';
import { MAX_FILE, MIN_PASSWORD, createdText, duration, passwordProblem, sizeText, tableRows } from '../lib/full-backup.js';
import { t } from '../lib/texts.js';

// the tables of a backup (docs/datenformat.md, "Vollsicherung") in words; an unknown one by its name
const TABLES = { dataset: () => t('fullBackup.table.dataset'), history: () => t('fullBackup.table.history'),
  loaded_corrections: () => t('fullBackup.table.loaded_corrections'), period: () => t('fullBackup.table.period'),
  plan: () => t('fullBackup.table.plan'), plugin_state: () => t('fullBackup.table.plugin_state'), rules: () => t('fullBackup.table.rules') };
const tableLabel = (name) => (Object.hasOwn(TABLES, name) ? TABLES[name]() : name);
const PROBLEMS = { empty: () => t('fullBackup.password.empty'), short: (p) => t('fullBackup.password.short', p),
  long: () => t('fullBackup.password.long'), mismatch: () => t('fullBackup.password.mismatch') };

export async function render(root, ctx) {
  const { api } = ctx;
  const desktop = Boolean(ctx.me?.desktop);
  const buttons = [];
  let running = false;
  // a backup of the data as they are was downloaded on this page (needed before a restore on a server): creating is
  // downloading, the file is the answer, so this is set once all of it has arrived and is handed to the browser to save
  let savedHere = false;

  /** Runs one action with the running time in status; the other buttons wait meanwhile. */
  async function run(status, runningText, action) {
    running = true;
    buttons.forEach((b) => { b.disabled = true; });
    const started = Date.now();
    const line = h('p.backup-running', { role: 'status' }, runningText(0));
    status.replaceChildren(line);
    const timer = setInterval(() => { line.textContent = runningText(Math.round((Date.now() - started) / 1000)); }, 1000);
    try {
      return await action(started);
    } catch (e) {
      status.replaceChildren(errorBox(e));
      return undefined;
    } finally {
      clearInterval(timer);
      running = false;
      buttons.forEach((b) => { b.disabled = Boolean(b.dataset.off); });
    }
  }
  const button = (label, onclick, primary = false, id = null) => {
    const b = h(primary ? 'button.btn' : 'button.btn.btn-secondary', { type: 'button', id, onclick: () => { if (!running) onclick(); } }, label);
    buttons.push(b);
    return b;
  };
  const off = (b, yes) => {
    if (yes) b.dataset.off = '1';
    else delete b.dataset.off;
    b.disabled = yes || running;
  };

  // creating
  const pw = h('input', { id: 'backup-password', type: 'password', autocomplete: 'new-password' });
  const repeat = h('input', { id: 'backup-password-repeat', type: 'password', autocomplete: 'new-password' });
  const createStatus = h('div', { id: 'backup-create-status', 'aria-live': 'polite' });
  const createButton = button(t('fullBackup.create.run'), create, true, 'backup-create');
  async function create() {
    const problem = passwordProblem(pw.value, repeat.value);
    if (problem) {
      createStatus.replaceChildren(h('p.alert.alert-error', { role: 'alert' },
        PROBLEMS[problem]({ count: [...pw.value].length, min: MIN_PASSWORD })));
      (problem === 'mismatch' ? repeat : pw).focus();
      return;
    }
    const done = await run(createStatus, (seconds) => t('fullBackup.create.running', { seconds }), async (started) => {
      const file = await api.createBackup(pw.value);
      saveBlob(file.blob, file.filename);
      return { ...file, millis: Date.now() - started };
    });
    if (!done) return;
    savedHere = true;
    pw.value = '';
    repeat.value = '';
    createStatus.replaceChildren(h('div.alert', { role: 'status' },
      h('p', {}, t('fullBackup.create.done', { duration: duration(done.millis), file: done.filename, size: sizeText(done.blob.size ?? 0) }))));
    refreshRestore();
  }

  // checking and restoring
  const file = h('input', { id: 'backup-file', type: 'file', accept: '.dfsicherung' });
  const checkPw = h('input', { id: 'backup-check-password', type: 'password', autocomplete: 'off' });
  const checkStatus = h('div', { id: 'backup-check-status', 'aria-live': 'polite' });
  const restoreBox = h('div', { id: 'backup-restore' });
  let checked = null; // { file, password, result } of the last check with its password
  const reset = () => {
    checked = null;
    checkStatus.replaceChildren();
    restoreBox.replaceChildren();
  };
  file.addEventListener('change', reset);
  checkPw.addEventListener('input', reset);
  const chosen = () => {
    const f = file.files?.[0];
    if (!f) {
      checkStatus.replaceChildren(h('p.alert.alert-error', { role: 'alert' }, t('fullBackup.pickFile')));
      return null;
    }
    if (f.size > MAX_FILE) {
      checkStatus.replaceChildren(h('p.alert.alert-error', { role: 'alert' }, t('fullBackup.fileTooLarge')));
      return null;
    }
    return f;
  };
  const checkButton = button(t('fullBackup.check.run'), check, false, 'backup-check');
  async function check() {
    const f = chosen();
    if (!f) return;
    const password = checkPw.value;
    const result = await run(checkStatus, (seconds) => t('fullBackup.check.running', { seconds }),
      async () => api.checkBackup(new Uint8Array(await f.arrayBuffer()), password));
    if (!result) return;
    if (!result.verified) {
      checkStatus.replaceChildren(h('div.alert', { role: 'status' }, h('p', {}, t('fullBackup.readable', { version: result.version }))));
      restoreBox.replaceChildren(h('p.muted', {}, t('fullBackup.restore.needPassword')));
      return;
    }
    checked = { file: f, password, result };
    checkStatus.replaceChildren(summary(result));
    refreshRestore();
  }

  function summary(result) {
    return h('div.alert', { id: 'backup-summary', role: 'status' },
      h('p', {}, t('fullBackup.verified', { duration: duration(result.millis ?? 0) })),
      h('dl.backup-facts', {},
        h('dt', {}, t('fullBackup.summary.created')), h('dd', {}, createdText(result.created)),
        h('dt', {}, t('fullBackup.summary.program')), h('dd', {}, result.program),
        h('dt', {}, t('fullBackup.summary.edition')), h('dd', {}, result.edition === 'desktop' ? t('fullBackup.edition.desktop') : t('fullBackup.edition.server'))),
      h('table.data.backup-tables', {},
        h('thead', {}, h('tr', {}, h('th', { scope: 'col' }, t('fullBackup.summary.table')), h('th.num', { scope: 'col' }, t('fullBackup.summary.rows')))),
        h('tbody', {}, tableRows(result).map(([name, rows]) =>
          h('tr', {}, h('td', {}, tableLabel(name)), h('td.num', {}, Number(rows).toLocaleString('de-AT')))))));
  }

  /** The restore under a checked backup: what it does, the backup before it, the confirmation. */
  function refreshRestore() {
    if (!checked) return;
    const created = createdText(checked.result.created);
    const confirmBox = h('input', { id: 'backup-restore-confirm', type: 'checkbox' });
    const needBackup = !desktop && !savedHere;
    const go = button(t('fullBackup.restore.run'), restore, true, 'backup-restore-run');
    off(go, true);
    confirmBox.addEventListener('change', () => off(go, !confirmBox.checked || needBackup));
    confirmBox.disabled = needBackup;
    const status = h('div', { id: 'backup-restore-status', 'aria-live': 'polite' });
    restoreBox.replaceChildren(h('div.alert.alert-warn', {},
      h('h3', {}, t('fullBackup.restore.heading')),
      h('p', {}, t('fullBackup.restore.warning')),
      h('p', {}, desktop ? t('fullBackup.restore.auto.desktop') : t('fullBackup.restore.auto.server')),
      needBackup && h('p', { id: 'backup-restore-need' }, h('strong', {}, t('fullBackup.restore.needBackup'))),
      h('label.check', { for: 'backup-restore-confirm' }, confirmBox, ' ', t('fullBackup.restore.confirm', { created })),
      h('div.toolbar', {}, go)), status);

    async function restore() {
      if (!confirmBox.checked) return;
      const { file: f, password } = checked;
      const result = await run(status, (seconds) => t('fullBackup.restore.running', { seconds }),
        async () => api.restoreBackup(new Uint8Array(await f.arrayBuffer()), password));
      if (!result) return;
      // nothing on the page is current any more: only the way to load it anew
      buttons.forEach((b) => { b.dataset.off = '1'; b.disabled = true; });
      confirmBox.disabled = true;
      const done = h('div.alert', { id: 'backup-restored', role: 'status' },
        h('p', {}, t('fullBackup.restore.done', { duration: duration(result.millis ?? 0), created: createdText(result.created) })),
        result.autoBackup && h('p', {}, t('fullBackup.restore.autoBackup', { file: result.autoBackup })),
        h('p', {}, desktop ? t('fullBackup.restore.otherPages.desktop') : t('fullBackup.restore.otherPages.server')),
        h('div.toolbar', {}, h('button.btn', { type: 'button', id: 'backup-reload', onclick: () => location.reload() }, t('fullBackup.restore.reload'))));
      status.replaceChildren(done);
      done.scrollIntoView?.({ block: 'nearest' });
    }
  }

  root.append(h('div.settings.full-backup', {},
    h('p.muted', {}, t('fullBackup.contents')),
    h('section.section', { 'aria-labelledby': 'h-backup-create' },
      h('h2', { id: 'h-backup-create' }, t('fullBackup.create.heading')),
      h('p.muted', {}, t('fullBackup.create.intro')),
      h('p.alert.alert-warn', { id: 'backup-lost-warning' }, t('fullBackup.lostWarning')),
      h('div.field', {}, h('label', { for: 'backup-password' }, t('fullBackup.password')), pw,
        h('span.muted', {}, t('fullBackup.password.help', { min: MIN_PASSWORD }))),
      h('div.field', {}, h('label', { for: 'backup-password-repeat' }, t('fullBackup.repeat')), repeat),
      h('div.toolbar', {}, createButton), createStatus),
    h('section.section', { 'aria-labelledby': 'h-backup-check' },
      h('h2', { id: 'h-backup-check' }, t('fullBackup.check.heading')),
      h('p.muted', {}, t('fullBackup.check.intro')),
      h('div.field', {}, h('label', { for: 'backup-file' }, t('fullBackup.file')), file),
      h('div.field', {}, h('label', { for: 'backup-check-password' }, t('fullBackup.checkPassword')), checkPw,
        h('span.muted', {}, t('fullBackup.checkPassword.help'))),
      h('div.toolbar', {}, checkButton), checkStatus, restoreBox)));
}

/** An error of the server as a message that says what to do; the GRANT a database administrator needs to copy. */
function errorBox(e) {
  const grant = e.code === 'backup.noCreateRight' ? e.params?.grant : null;
  // the GRANT below, to copy, instead of inside the sentence
  const box = h('div.alert.alert-error', { role: 'alert' }, h('p', {}, grant ? t('fullBackup.grant.reason') : e.message || String(e)));
  if (grant) {
    const code = h('pre.backup-grant', { id: 'backup-grant' }, grant);
    const copy = h('button.btn.btn-secondary', { type: 'button', id: 'backup-grant-copy', onclick: async () => {
      try {
        await navigator.clipboard.writeText(grant);
        copy.textContent = t('fullBackup.grant.copied');
      } catch {
        // without the clipboard (an insecure origin, a refused permission): the text stays selectable
        getSelection()?.selectAllChildren(code);
      }
    } }, t('fullBackup.grant.copy'));
    box.append(h('p', {}, t('fullBackup.grant.intro')), code, h('div.toolbar', {}, copy));
  }
  return box;
}
