// Playwright part of check-update-path.sh. Arguments: work folder, phase (create | reopen), state file.
import { createRequire } from 'node:module';
import { existsSync, readFileSync, writeFileSync } from 'node:fs';
import { createHash, randomBytes } from 'node:crypto';

import { questionsAsDialogs } from '../../frontend/scripts/browser.mjs';

const require = createRequire(new URL('../../frontend/package.json', import.meta.url));
const { chromium } = require('playwright');
const [work, phase, stateFile] = process.argv.slice(2);
const MONTH = '2027-01';
let failed = 0;
const check = (ok, what) => { console.log(`${ok ? 'PASS' : 'FAIL'}  ${what}`); if (!ok) failed++; };
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const sha = (text) => createHash('sha256').update(text).digest('hex');

let launchPath = null;
for (let i = 0; i < 240 && !launchPath; i++) {
  if (existsSync(`${work}/launch-path`)) launchPath = readFileSync(`${work}/launch-path`, 'utf8').trim();
  else await sleep(250);
}
if (!launchPath) { console.log('FAIL  no launch file within 60 s'); process.exit(1); }

const browser = await chromium.launch();
try {
  const ctx = await questionsAsDialogs(await browser.newContext({ acceptDownloads: true }));
  const page = await ctx.newPage();
  page.on('dialog', (d) => d.accept());
  await page.goto(`file://${launchPath}`);
  await page.waitForURL(/\/__shell\/unlock$/, { timeout: 120000 });
  const first = phase === 'create';
  const saved = first ? null : JSON.parse(readFileSync(stateFile, 'utf8'));
  const password = first ? randomBytes(18).toString('base64') : saved.password;
  await page.fill('#password', password);
  if (await page.isVisible('#repeat')) await page.fill('#repeat', password);
  await page.click('#submit');
  await page.waitForFunction(() => document.getElementById('user-name')?.textContent, null, { timeout: 180000 });
  check(true, `unlocked with the password of the ${first ? 'new' : 'earlier'} data folder, interface loaded`);
  if (first) {
    await page.locator('#update-consent').getByRole('button', { name: 'Nein' }).click({ timeout: 30000 });
    await page.locator('#update-consent').waitFor({ state: 'detached' });
  }
  const json = (path, init) => page.evaluate(async ([p, i]) => {
    const r = await fetch(p, i ?? undefined);
    const text = await r.text();
    return { status: r.status, text };
  }, [path, init ?? null]);
  const version = JSON.parse((await json('/api/desktop/update?check=false')).text ?? '{}');
  console.log(`      program version ${version.current ?? '?'}`);
  const solve = async (limit) => {
    const now = JSON.parse((await json(`/api/plans/${MONTH}`)).text);
    const r = await json(`/api/plans/${MONTH}/solve`, {
      method: 'POST', headers: { 'Content-Type': 'application/json', 'If-Match': now.plan?.updated ?? 'none' }, body: JSON.stringify({ moveLimit: limit }),
    });
    check(r.status === 202 || r.status === 200, `solve started (${r.status})`);
    let st = null;
    for (let i = 0; i < 600; i++) {
      await sleep(1000);
      st = JSON.parse((await json(`/api/plans/${MONTH}`)).text);
      if (!st.solving && st.plan && st.plan.updated !== now.plan?.updated) break;
    }
    return st;
  };
  const snapshot = async () => {
    const plan = JSON.parse((await json(`/api/plans/${MONTH}`)).text);
    const exported = (await json(`/api/plans/${MONTH}/export?format=json`)).text;
    // without the revision and the flag: a restore sets them anew, the data themselves must stay
    const { revision, changedSinceImport, ...content } = JSON.parse((await json('/api/dataset')).text);
    const dataset = JSON.stringify(content);
    return { updated: plan.plan?.updated, score: plan.plan?.score, exportSha: sha(exported), datasetSha: sha(dataset) };
  };

  if (first) {
    check((await json('/api/import/demo', { method: 'POST' })).status === 200, 'demo data loaded');
    const st = await solve(20000);
    check(!!st?.plan && /hard/.test(st.plan.score), `plan finished: ${st?.plan?.score}`);
    const snap = await snapshot();
    writeFileSync(stateFile, JSON.stringify({ password, ...snap, version: version.current }));
    check(true, `state saved: ${snap.score}`);
  } else {
    const snap = await snapshot();
    check(snap.updated === saved.updated && snap.score === saved.score, `the plan is as the older version ${saved.version} left it: ${snap.score}`);
    check(snap.exportSha === saved.exportSha, 'the export of the plan is byte for byte the same');
    check(snap.datasetSha === saved.datasetSha, 'the master data are the same');
    // work in it: plan again, a new version of the plan
    const st = await solve(3000);
    check(!!st?.plan && st.plan.updated !== saved.updated, `planning again works: ${st?.plan?.score}`);
    // a full backup, a change, the restore: the plan is the one of the backup
    const PASSWORD = 'update-pfad-passwort-123';
    const made = await page.evaluate(async (pw) => {
      const r = await fetch('/api/backup', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ password: pw }) });
      const buf = new Uint8Array(await r.arrayBuffer());
      let bin = ''; for (const b of buf) bin += String.fromCharCode(b);
      return { status: r.status, size: buf.length, b64: btoa(bin) };
    }, PASSWORD);
    check(made.status === 200 && made.size > 1000, `full backup made (${made.size} bytes)`);
    const afterBackup = await snapshot();
    const again = await solve(6000);
    check(again.plan.updated !== afterBackup.updated, 'a change after the backup');
    const restored = await page.evaluate(async ([pw, b64]) => {
      const bin = atob(b64); const buf = new Uint8Array(bin.length); for (let i = 0; i < bin.length; i++) buf[i] = bin.charCodeAt(i);
      const r = await fetch('/api/backup/restore', {
        method: 'POST', headers: { 'Content-Type': 'application/octet-stream', 'Dispofold-Password': btoa(unescape(encodeURIComponent(pw))) }, body: buf,
      });
      return { status: r.status, text: await r.text() };
    }, [PASSWORD, made.b64]);
    check(restored.status === 200 && JSON.parse(restored.text).verified === true, `restored (${restored.status})`);
    const back = await snapshot();
    check(back.updated === afterBackup.updated && back.score === afterBackup.score, `after the restore the plan is the one of the backup: ${back.score}`);
    check(back.datasetSha === afterBackup.datasetSha, 'after the restore the master data are those of the backup');
    check(back.exportSha === afterBackup.exportSha, 'after the restore the export of the plan is byte for byte the one before the backup');
  }
  await page.click('#quit');
  await page.waitForFunction(() => !document.getElementById('user-name')?.isConnected || document.body.innerText.includes('beendet'),
    null, { timeout: 60000 }).catch(() => {});
  check(true, 'quit clicked in the interface');
} catch (e) {
  check(false, `browser run: ${e.message}`);
} finally {
  await browser.close();
}
process.exit(failed ? 1 : 0);
