// Self-test page driver (only injected with --selftest). Runs in the app page of the own origin, talks to the
// backend through the same scheme as the interface and reports each step to the window process.
(() => {
  if (window.top !== window || location.pathname.startsWith('/__shell/')) return;
  const MONTH = '2027-01';
  const PASSWORD = 'selftest-passwort-12345';
  const passwordHeader = () => ({ 'Dispofold-Password': btoa(String.fromCharCode(...new TextEncoder().encode(PASSWORD))) });
  const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

  async function report(name, ok, ms, detail, plan) {
    const r = await fetch('/__shell/selftest/report', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ name, ok, ms: Math.round(ms), detail: String(detail ?? ''), plan }),
    });
    // a report the shell did not take would only show as a missing step (#113: 'edition' was missing in 3 runs)
    if (!r.ok) throw new Error(`report of ${name}: ${r.status}`);
  }

  async function step(name, fn) {
    const start = performance.now();
    try {
      const r = (await fn()) || {};
      await report(name, true, performance.now() - start, r.detail, r.plan);
      return true;
    } catch (e) {
      await report(name, false, performance.now() - start, (e && e.message) || e);
      return false;
    }
  }

  async function api(method, path, body, headers = {}) {
    const init = { method, headers: { ...headers } };
    if (body !== undefined) {
      init.headers['Content-Type'] = 'application/json';
      init.body = JSON.stringify(body);
    }
    const r = await fetch(path, init);
    if (!r.ok) {
      // what the page sent, what the shell passed on (it names that on a 428) and the answer
      const sent = Object.keys(init.headers).join(',');
      const passed = r.headers.get('x-dispofold-forwarded');
      const answer = (await r.text().catch(() => '')).slice(0, 200);
      throw new Error(`${method} ${path}: ${r.status} (sent: ${sent}${passed === null ? '' : `; passed on: ${passed}`}) ${answer}`);
    }
    const text = await r.text();
    return text ? JSON.parse(text) : null;
  }

  /** Saves a blob through the download path of the interface (blob URL and a temporary <a download>); the event's detail. */
  async function saveBlob(blob, name) {
    const saved = new Promise((resolve, reject) => {
      const t = setTimeout(() => reject(new Error('no dispofold-download event')), 60000);
      window.addEventListener('dispofold-download', (e) => { clearTimeout(t); resolve(e.detail); }, { once: true });
    });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = name;
    document.body.append(a);
    a.click();
    a.remove();
    const d = await saved;
    URL.revokeObjectURL(url);
    return d;
  }

  function score(s) {
    const m = /(-?\d+)hard\/(-?\d+)medium\/(-?\d+)soft/.exec(s || '');
    if (!m) throw new Error(`no score: ${s}`);
    return { hard: Number(m[1]), medium: Number(m[2]), soft: Number(m[3]) };
  }

  const question = () => document.querySelector('dialog.question[open]');
  async function until(what, check) {
    for (let i = 0; i < 40 && !check(); i++) await sleep(250);
    if (!check()) throw new Error(what);
  }
  async function answer(button) {
    question().querySelector(button).click();
    await until('the question stays open after its answer', () => !question());
  }
  const unchecked = () => document.querySelector('#main input[name="nightDistribution"]:not(:checked)');

  /** Input that is not saved, on Regeln. */
  async function changeRules() {
    location.hash = '#/regeln';
    await until('the page Regeln did not load', unchecked);
    unchecked().click();
  }

  /** Leaves Regeln with OK: the next steps start without unsaved input. */
  async function leaveRules() {
    location.hash = '#/plan';
    await until('leaving the page did not ask', question);
    await answer('.btn-primary');
    await until('the page Regeln stays after OK', () => !unchecked());
  }

  /** The shell sends the request (/__shell/selftest/<request>) while input is not saved: asked, and open after Abbrechen. */
  async function asksBeforeTheEnd(request) {
    await changeRules();
    const sent = await fetch(`/__shell/selftest/${request}`, { method: 'POST' });
    if (!sent.ok || (await sent.json()).sent !== true) throw new Error('no request');
    await until('the page did not ask', question);
    const text = question().querySelector('p').textContent;
    // longer than a page may take to react (close.rs): the window does not close under its question
    await sleep(6000);
    if (!question()) throw new Error('the question did not stay open');
    await answer('.btn-secondary');
    await sleep(1000);
    await api('GET', '/api/me');
    if (!unchecked()) throw new Error('the page is gone after Abbrechen');
    await leaveRules();
    return { detail: `asked: ${text}, still open after Abbrechen` };
  }

  /**
   * The parts of the keyboard a script can see: the focus, the order of the buttons, the key that is held down and the
   * request to close. What Tab, Enter and Escape themselves do is the web view's part; it ignores the keys of a script.
   */
  async function keyboardInTheQuestion() {
    await changeRules();
    location.hash = '#/plan';
    await until('leaving the page did not ask', question);
    const dialog = question();
    const [ok, cancel, ...more] = dialog.querySelectorAll('a[href], button, input, select, textarea, [tabindex]');
    if (!ok?.matches('.btn-primary') || !cancel?.matches('.btn-secondary') || more.length) throw new Error('not OK, then Abbrechen');
    if (document.activeElement !== ok) throw new Error(`the keyboard is not on OK: ${document.activeElement?.outerHTML.slice(0, 200)}`);
    if (ok.tabIndex !== 0 || cancel.tabIndex !== 0 || ok.disabled || cancel.disabled) throw new Error('Tab does not reach both buttons');
    cancel.focus();
    if (document.activeElement !== cancel) throw new Error('Abbrechen does not take the keyboard');
    const taken = (repeat) => !ok.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', repeat, bubbles: true, cancelable: true }));
    if (!taken(true)) throw new Error('a key that is held down answers the question');
    if (taken(false)) throw new Error('Enter is kept from the button');
    // Escape is a request to close; a script can send one only in newer web views
    const asked = typeof dialog.requestClose === 'function';
    if (asked) {
      dialog.requestClose();
      await until('the question stays open after a request to close', () => !question());
    } else await answer('.btn-secondary');
    await sleep(500);
    if (!unchecked()) throw new Error('the page Regeln is gone although nobody answered OK');
    await leaveRules();
    return { detail: `OK has the keyboard, then Abbrechen; a request to close ${asked ? 'counts as Abbrechen' : 'cannot be sent here'}` };
  }

  async function run() {
    // the wait page is served under app paths while the backend starts; it reloads into the app later
    if (document.querySelector('script[src^="/__shell/"]')) return;
    const begin = await (await fetch('/__shell/selftest/begin')).json();
    if (!begin.run) return;
    const ok =
      (await step('open app', async () => {
        for (let i = 0; i < 240 && !document.getElementById('user-name')?.textContent; i++) await sleep(250);
        if (!document.getElementById('user-name')?.textContent) throw new Error('interface did not load');
        const me = await api('GET', '/api/me');
        if (!me.desktop) throw new Error('not the desktop mode');
        return { detail: `role ${me.role}` };
      })) &&
      (await step('update question', async () => {
        // a fresh data folder: the page asks once whether to check for new versions; "Nein" keeps the test offline.
        // A Flatpak or a package with the marker brings its updates itself: never asked, and the Updates page says so.
        const managed = await api('GET', '/api/desktop/update?check=false');
        if (managed.flatpak) {
          await sleep(3000);
          if (document.getElementById('update-consent')) throw new Error('asked in the Flatpak');
          return { detail: 'Flatpak: not asked' };
        }
        if (managed.packageManager != null) {
          await sleep(3000);
          if (document.getElementById('update-consent')) throw new Error('asked in the package');
          return { detail: `package manager: not asked (${managed.packageManager})` };
        }
        if (begin.answered) {
          // the data of an earlier run hold the answer (daten/einstellungen.json): it counts, no second question
          await sleep(3000);
          if (managed.ask || document.getElementById('update-consent')) throw new Error('asked again although the answer is saved');
          if (managed.source) throw new Error(`the saved answer Nein became the source ${managed.source}`);
          return { detail: 'not asked again, the answer Nein is kept' };
        }
        for (let i = 0; i < 40 && !document.getElementById('update-consent'); i++) await sleep(250);
        const no = document.querySelector('#update-consent .btn-secondary');
        if (!no) throw new Error('not asked on the first start');
        no.click();
        let s = null;
        for (let i = 0; i < 40 && (!s || s.ask); i++) {
          await sleep(250);
          s = await api('GET', '/api/desktop/update?check=false');
        }
        if (s.ask || s.source) throw new Error('answer not saved');
        return { detail: begin.existing ? 'no answer in the data: asked once, answered Nein' : 'asked once, answered Nein' };
      })) &&
      (await step('edition', async () => {
        const info = await api('GET', '/api/desktop/info');
        if (!info.edition || !info.dataDir) throw new Error('no edition or data folder');
        return { detail: `${info.edition} ${info.dataDir}` };
      })) &&
      (await step('question', async () => {
        // the page asks before something is lost, here Beenden: confirm() of this window shows nothing and counts as yes
        // the page shows the button once it answers a click, a moment after the name of the user
        for (let i = 0; i < 40 && document.getElementById('quit').hidden; i++) await sleep(250);
        if (document.getElementById('quit').hidden) throw new Error('Beenden never appeared');
        document.getElementById('quit').click();
        const open = () => document.querySelector('dialog.question[open]');
        for (let i = 0; i < 20 && !open(); i++) await sleep(250);
        if (!open()) throw new Error('Beenden did not ask');
        const text = open().querySelector('p').textContent;
        open().querySelector('.btn-secondary').click();
        for (let i = 0; i < 20 && open(); i++) await sleep(250);
        if (open()) throw new Error('the question stays open after Abbrechen');
        await sleep(1000);
        await api('GET', '/api/me');
        if (!document.getElementById('user-name')) throw new Error('the interface is gone after Abbrechen');
        return { detail: `asked: ${text}, still open after Abbrechen` };
      })) &&
      (await step('native functions', async () => {
        // a script of the window library or of a plugin that replaces one of these changes what the page does without a
        // word (confirm() that counted as yes). The known ones, each by what it calls instead:
        const known = {
          // tauri-plugin-dialog replaces both and has no option against it; the page uses neither (ask() in lib/dom.js)
          alert: 'plugin:dialog|message',
          confirm: 'plugin:dialog|message',
          // Tauri on macOS, where the web view has no window.print(); allowed in capabilities/main.json
          ...(begin.os === 'macos' ? { print: 'plugin:webview|print' } : {}),
        };
        const replaced = [];
        for (const name of ['alert', 'confirm', 'prompt', 'open', 'print']) {
          const source = Function.prototype.toString.call(window[name]);
          if (source.includes('[native code]')) continue;
          if (!known[name] || !source.includes(known[name])) throw new Error(`window.${name} is replaced: ${source.slice(0, 200)}`);
          replaced.push(name);
        }
        // zooming with the keyboard: a command of the window library on macOS and Linux, the web view's own on Windows
        const zoom = await window.__TAURI_INTERNALS__.invoke('plugin:webview|set_webview_zoom', { value: 1 }).then(() => true, () => false);
        if (zoom !== (begin.os !== 'windows')) throw new Error(`the page may ${zoom ? '' : 'not '}zoom`);
        // the page may call no command of the window library beyond capabilities/ (this one would only list)
        const allowed = await window.__TAURI_INTERNALS__.invoke('plugin:webview|get_all_webviews').then(() => true, () => false);
        if (allowed) throw new Error('the page may call plugin:webview|get_all_webviews');
        return { detail: `replaced and known: ${replaced.join(', ') || 'none'}; other commands refused` };
      })) &&
      // the X of the window: its own close request
      (await step('window close', () => asksBeforeTheEnd('close'))) &&
      // the request to end the program: on macOS terminate:, which Cmd+Q and "Beenden" in the Dock send as well
      (await step('quit request', () => asksBeforeTheEnd('quit-request'))) &&
      (await step('keyboard in the question', keyboardInTheQuestion)) &&
      // the data of an earlier run (DISPOFOLD_SELFTEST_OPEN_EXISTING): the plan is as that run left it
      (!begin.existing || (await step('data of the older version', async () => {
        const now = await api('GET', `/api/plans/${MONTH}`);
        if (!now.plan) throw new Error(`no plan ${MONTH} in the data`);
        const found = score(now.plan.score);
        const want = begin.existing;
        if (found.hard !== want.hard || found.medium !== want.medium || found.soft !== want.soft) {
          throw new Error(`the plan is not the one of the earlier run: ${JSON.stringify(want)} then ${now.plan.score}`);
        }
        return { detail: `plan ${MONTH} as the earlier run left it: ${now.plan.score}` };
      }))) &&
      (begin.restore || begin.existing || (await step('demo data', async () => {
        const s = await api('POST', '/api/import/demo');
        return { detail: JSON.stringify(s).slice(0, 200) };
      }))) &&
      (begin.restore || (await step('solve', async () => {
        // a run is started on the plan as it is now (the version of the plan, none without one)
        const now = await api('GET', `/api/plans/${MONTH}`);
        await api('POST', `/api/plans/${MONTH}/solve`, { moveLimit: 20000 }, { 'If-Match': now.plan?.updated ?? 'none' });
        let st = null;
        for (let i = 0; i < 1200; i++) {
          await sleep(1000);
          st = await api('GET', `/api/plans/${MONTH}`);
          if (!st.solving && st.plan) break;
        }
        if (!st || st.solving || !st.plan) throw new Error('solve did not finish');
        // after a failed run the plan of existing data is still there, with its old score
        if (st.plan.status !== 'SOLVED') throw new Error(`solve ended with ${st.plan.status}`);
        const plan = score(st.plan.score);
        return { detail: st.plan.score, plan };
      }))) &&
      (begin.restore || (await step('export', async () => {
        const r = await fetch(`/api/plans/${MONTH}/export?format=json`);
        if (!r.ok) throw new Error(`export: ${r.status}`);
        const blob = await r.blob();
        const d = await saveBlob(blob, `dienstplan-${MONTH}.json`);
        return { detail: `${d.name} in ${d.folder}` };
      }))) &&
      // a full backup and its restore on the finished package (#87): the data of the plan come back as they were saved
      (begin.restore || (await step('backup and restore', async () => {
        const header = passwordHeader();
        const before = await api('GET', `/api/plans/${MONTH}`);
        const made = await fetch('/api/backup', {
          method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ password: PASSWORD }),
        });
        if (!made.ok) throw new Error(`backup: ${made.status} ${(await made.text()).slice(0, 200)}`);
        // the name the page saves it under: the time in UTC, marked with the Z
        const named = made.headers.get('content-disposition') ?? '';
        const name = /filename="([^"]*)"/.exec(named)?.[1] ?? '';
        if (!/^Dispofold-Sicherung-\d{4}-\d{2}-\d{2}-\d{4}Z\.dfsicherung$/.test(name)) throw new Error(`backup: file name [${name}] in [${named}]`);
        const file = new Uint8Array(await made.arrayBuffer());
        if (file.length < 1000) throw new Error(`backup: only ${file.length} bytes`);
        // kept for a second run into a fresh data folder (scripts/desktop/selftest-package.sh): handed to the window
        // process, not saved as a download (a Chromium window such as WebView2 refuses a second automatic one)
        const keep = await fetch('/__shell/selftest/keep-backup', { method: 'POST', body: file });
        if (!keep.ok || (await keep.json()).kept !== true) throw new Error('the backup could not be kept for the next run');
        // change the data after the backup: a new run of the solver is a new version of the plan
        await api('POST', `/api/plans/${MONTH}/solve`, { moveLimit: 2000 }, { 'If-Match': before.plan?.updated ?? 'none' });
        let changed = null;
        for (let i = 0; i < 600; i++) {
          await sleep(1000);
          changed = await api('GET', `/api/plans/${MONTH}`);
          if (!changed.solving && changed.plan && changed.plan.updated !== before.plan?.updated) break;
        }
        if (!changed || changed.plan?.updated === before.plan?.updated) throw new Error('the plan did not change after the backup');
        const checked = await fetch('/api/backup/restore', {
          method: 'POST', headers: { 'Content-Type': 'application/octet-stream', ...header }, body: file,
        });
        const answer = await checked.text();
        if (!checked.ok) throw new Error(`restore: ${checked.status} ${answer.slice(0, 200)}`);
        if (JSON.parse(answer).verified !== true) throw new Error(`restore not verified: ${answer.slice(0, 200)}`);
        const after = await api('GET', `/api/plans/${MONTH}`);
        if (after.plan?.updated !== before.plan?.updated || after.plan?.score !== before.plan?.score) {
          throw new Error(`the plan is not the saved one: ${before.plan?.score} then ${after.plan?.score}`);
        }
        return { detail: `${name}, ${file.length} bytes, plan ${after.plan.score} as saved, backup kept` };
      }))) &&
      // the other run (DISPOFOLD_SELFTEST_RESTORE): a fresh data folder takes the backup of the first run, as on a new machine
      (!begin.restore || (await step('restore into a fresh folder', async () => {
        const before = await api('GET', `/api/plans/${MONTH}`);
        if (before.plan?.score) throw new Error(`the data folder is not fresh: a plan is there (${before.plan.score})`);
        const file = await fetch('/__shell/selftest/restore-file');
        if (!file.ok) throw new Error(`restore file: ${file.status}`);
        const bytes = new Uint8Array(await file.arrayBuffer());
        const r = await fetch('/api/backup/restore', {
          method: 'POST', headers: { 'Content-Type': 'application/octet-stream', ...passwordHeader() }, body: bytes,
        });
        const answer = await r.text();
        if (!r.ok) throw new Error(`restore: ${r.status} ${answer.slice(0, 200)}`);
        if (JSON.parse(answer).verified !== true) throw new Error(`restore not verified: ${answer.slice(0, 200)}`);
        const after = await api('GET', `/api/plans/${MONTH}`);
        if (!after.plan) throw new Error('no plan after the restore');
        return { detail: `${bytes.length} bytes, plan ${after.plan.score}`, plan: score(after.plan.score) };
      }))) &&
      (await step('quit', async () => {
        // reported before the request: the program may be gone before the answer arrives; the window process
        // checks the outcome itself (launcher exit 0)
        fetch('/api/desktop/quit', { method: 'POST' }).catch(() => {});
        return { detail: 'requested through the interface API' };
      }));
    if (!ok) await fetch('/__shell/selftest/abort', { method: 'POST' });
  }

  // a failure outside the steps (such as a report that is refused twice) ends the run at once, not at the time-out
  const start = () => run().catch(() => fetch('/__shell/selftest/abort', { method: 'POST' }).catch(() => {}));
  if (document.readyState === 'complete') start();
  else window.addEventListener('load', start, { once: true });
})();
