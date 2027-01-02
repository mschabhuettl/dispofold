// Einstellungen → Für Fachleute, Sicherung (#/fachleute/sicherung): the full backup in one encrypted file. Create one
// (the password twice, at least 12 characters), check one (without a password only whether this program can read it,
// with it what it holds and how long that took) and restore one after its summary and an explicit confirmation. One
// thing at a time: while one runs the buttons wait. Progress is the time running, never a percentage (no step of the
// server is known in advance). Planners only (the route); docs/api.md, "Vollsicherung".
import { ApiError } from '../lib/api.js';
import { DownloadError, downloadSaved, h, keyboardBack, saveBlob } from '../lib/dom.js';
import { MAX_FILE, MIN_PASSWORD, createdText, duration, isPackageCopy, passwordProblem, restoreOutcome, sizeText, tableRows, tooLong } from '../lib/full-backup.js';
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
  const fields = []; // the password fields and the file: they wait too, so a result belongs to what they show
  let running = false;
  // leaving or reloading while one runs asks first (a restore's answer would be lost)
  ctx.isDirty = () => running && t('fullBackup.leaveRunning');
  // a backup of the data as they are was downloaded on this page (needed before a restore on a server): creating is
  // downloading, the file is the answer, so this is set once all of it has arrived and is handed to the browser to save
  // (in the program window once it is saved)
  let savedHere = false;
  // the store package (GET /api/desktop/info, edition store): its data folder and a backup before uninstalling; that
  // Windows deletes the folder only for the package's own copy (not the real folder of variant U nor one given with --data)
  const installed = desktop ? await api.desktopInfo().catch(() => null) : null;
  const store = installed?.edition === 'store';
  const storeText = () => (isPackageCopy(installed) ? t('fullBackup.store', { dir: installed.dataDir })
    : t('fullBackup.store.dir', { dir: installed.dataDir }));

  /** Runs one action with the running time in status; the other buttons wait meanwhile. */
  async function run(status, runningText, action) {
    running = true;
    const back = keyboardBack(buttons.find((b) => b === document.activeElement));
    buttons.forEach((b) => { b.disabled = true; });
    fields.forEach((f) => { f.disabled = true; });
    const started = Date.now();
    const line = h('p.backup-running', { role: 'status' }, runningText(0));
    status.replaceChildren(line);
    const timer = setInterval(() => { line.textContent = runningText(Math.round((Date.now() - started) / 1000)); }, 1000);
    try {
      return await action(started);
    } catch (e) {
      const box = errorBox(e);
      status.replaceChildren(box);
      box.scrollIntoView?.({ block: 'nearest' });
      return undefined;
    } finally {
      clearInterval(timer);
      running = false;
      buttons.forEach((b) => { b.disabled = Boolean(b.dataset.off); });
      fields.forEach((f) => { f.disabled = false; });
      back();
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
      const saved = desktop && ctx.frontEnd === 'window' ? downloadSaved() : null;
      saveBlob(file.blob, file.filename);
      await saved;
      return { ...file, millis: Date.now() - started };
    });
    if (!done) {
      // the passwords not kept beyond the answer
      pw.value = '';
      repeat.value = '';
      return;
    }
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
  fields.push(pw, repeat, file, checkPw);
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
    reset();
    const password = checkPw.value;
    if (tooLong(password)) {
      checkStatus.replaceChildren(h('p.alert.alert-error', { role: 'alert' }, PROBLEMS.long()));
      checkPw.focus();
      return;
    }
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
      h('p', {}, desktop ? t('fullBackup.restore.others.desktop') : t('fullBackup.restore.others.server')),
      // up to the creating (a hash of its own would leave the page: the address is the route)
      needBackup && h('p', { id: 'backup-restore-need' }, h('strong', {}, t('fullBackup.restore.needBackup'), ' ',
        h('a', { href: '#/fachleute/sicherung', onclick: (e) => { e.preventDefault(); pw.scrollIntoView?.({ block: 'center' }); pw.focus(); } },
          t('fullBackup.restore.needBackup.link')))),
      h('label.check', { for: 'backup-restore-confirm' }, confirmBox, ' ', t('fullBackup.restore.confirm', { created })),
      h('div.toolbar', {}, go)), status);

    async function restore() {
      if (!confirmBox.checked) return;
      const { file: f, password } = checked;
      const result = await run(status, (seconds) => t('fullBackup.restore.running', { seconds }), async () => {
        // the file read first: a fault there is one to try again; after sending, no sure answer means look, not retry
        const bytes = new Uint8Array(await f.arrayBuffer());
        return restoreOutcome(() => api.restoreBackup(bytes, password));
      });
      if (!result) return;
      // the password not kept beyond the answer
      checked = null;
      checkPw.value = '';
      // nothing on the page is current any more: only the way to load it anew
      buttons.forEach((b) => { b.dataset.off = '1'; b.disabled = true; });
      fields.forEach((f) => { f.disabled = true; });
      confirmBox.disabled = true;
      const reload = h('button.btn', { type: 'button', id: 'backup-reload', onclick: () => location.reload() }, t('fullBackup.restore.reload'));
      const unknownText = result.unknown !== 'partly' ? t('fullBackup.restore.unknown')
        : desktop ? t('fullBackup.restore.outcomeUnknown.desktop') : t('fullBackup.restore.outcomeUnknown.server');
      const done = result.unknown ? h('div.alert.alert-warn', { id: 'backup-restore-unknown', role: 'alert' },
        h('p', {}, unknownText), h('div.toolbar', {}, reload)) : h('div.alert', { id: 'backup-restored', role: 'status' },
        // the date only when the answer has a readable one (the confirmation is verified and its time)
        h('p', {}, typeof result.created === 'string' && !Number.isNaN(Date.parse(result.created))
          ? t('fullBackup.restore.done', { duration: duration(result.millis), created: createdText(result.created) })
          : t('fullBackup.restore.done.noDate', { duration: duration(result.millis) })),
        result.autoBackup && h('p', {}, desktop ? t('fullBackup.restore.autoBackup', { file: result.autoBackup })
          : t('fullBackup.restore.autoBackup.server', { file: result.autoBackup })),
        h('p', {}, desktop ? t('fullBackup.restore.otherPages.desktop') : t('fullBackup.restore.otherPages.server')),
        h('div.toolbar', {}, reload));
      status.replaceChildren(done);
      // the clicked button is off now: the focus on the next step, the message in the window
      done.scrollIntoView?.({ block: 'nearest' });
      reload.focus({ preventScroll: true });
    }
  }

  root.append(h('div.settings.full-backup', {},
    h('p.muted', {}, t('fullBackup.contents')),
    store ? h('p.alert.alert-warn', { id: 'backup-store' }, storeText()) : null,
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
  // not an answer of the server (the chosen file gone or changed before it was read, a download broken off): what to do
  const text = grant ? t('fullBackup.grant.reason') : e instanceof ApiError || e instanceof DownloadError ? e.message : t('fullBackup.failed');
  const box = h('div.alert.alert-error', { role: 'alert' }, h('p', {}, text));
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
