// Self-test page driver (only injected with --selftest). Runs in the app page of the own origin, talks to the
// backend through the same scheme as the interface and reports each step to the window process.
(() => {
  if (window.top !== window || location.pathname.startsWith('/__shell/')) return;
  const MONTH = '2027-01';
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

  function score(s) {
    const m = /(-?\d+)hard\/(-?\d+)medium\/(-?\d+)soft/.exec(s || '');
    if (!m) throw new Error(`no score: ${s}`);
    return { hard: Number(m[1]), medium: Number(m[2]), soft: Number(m[3]) };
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
        return { detail: 'asked once, answered Nein' };
      })) &&
      (await step('edition', async () => {
        const info = await api('GET', '/api/desktop/info');
        if (!info.edition || !info.dataDir) throw new Error('no edition or data folder');
        return { detail: `${info.edition} ${info.dataDir}` };
      })) &&
      (await step('demo data', async () => {
        const s = await api('POST', '/api/import/demo');
        return { detail: JSON.stringify(s).slice(0, 200) };
      })) &&
      (await step('solve', async () => {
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
        const plan = score(st.plan.score);
        return { detail: st.plan.score, plan };
      })) &&
      (await step('export', async () => {
        const r = await fetch(`/api/plans/${MONTH}/export?format=json`);
        if (!r.ok) throw new Error(`export: ${r.status}`);
        const blob = await r.blob();
        const saved = new Promise((resolve, reject) => {
          const t = setTimeout(() => reject(new Error('no dispofold-download event')), 60000);
          window.addEventListener('dispofold-download', (e) => { clearTimeout(t); resolve(e.detail); }, { once: true });
        });
        // same path as the interface: blob URL and a temporary <a download>
        const url = URL.createObjectURL(blob);
        const a = document.createElement('a');
        a.href = url;
        a.download = `dienstplan-${MONTH}.json`;
        document.body.append(a);
        a.click();
        a.remove();
        const d = await saved;
        URL.revokeObjectURL(url);
        return { detail: `${d.name} in ${d.folder}` };
      })) &&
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
