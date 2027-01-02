import { test } from 'node:test';
import assert from 'node:assert/strict';
import { installAndRestart, mayInstall, programStillRuns, quitHasEnded, waitForRestart } from '../src/lib/desktop.js';
import { ApiError } from '../src/lib/api.js';
import { t } from '../src/lib/texts.js';

/** Fake clock and health answers: each poll advances the clock by one second. */
function setup(answers) {
  let clock = 0;
  let reloaded = false;
  const seen = [];
  const fetchImpl = async () => {
    const a = answers.shift() ?? 'up';
    seen.push(a);
    if (a === 'error') throw new Error('refused');
    // 'page': the desktop shell's HTML restart page answers with 200 while the backend is away
    const type = a === 'page' ? 'text/html' : 'application/json';
    return { ok: a === 'up' || a === 'page', headers: new Map([['Content-Type', type]]) };
  };
  const opts = { fetchImpl, intervalMs: 1000, settleMs: 5000, timeoutMs: 20000, reload: () => { reloaded = true; },
    now: () => clock, wait: async (ms) => { clock += ms; } };
  return { opts, seen, reloaded: () => reloaded };
}

test('reloads only after the old instance went down and the new one is ready', async () => {
  const s = setup(['up', 'up', 'error', 'down', 'up']);
  assert.equal(await waitForRestart(s.opts), true);
  assert.equal(s.reloaded(), true);
  assert.deepEqual(s.seen, ['up', 'up', 'error', 'down', 'up']);
});

test('reloads after the settle time when the restart was too quick to be seen', async () => {
  const s = setup([]);
  assert.equal(await waitForRestart(s.opts), true);
  assert.equal(s.seen.length, 5);
});

test('gives up after the timeout', async () => {
  const s = setup(Array(100).fill('down'));
  assert.equal(await waitForRestart(s.opts), false);
  assert.equal(s.reloaded(), false);
});

test('update check: errorCode is rendered, "no update source" is not a fault', async () => {
  const { updateProblem } = await import('../src/lib/codes.js');
  assert.equal(updateProblem({ available: null }), null);
  const none = updateProblem({ errorCode: 'desktop.update.noSource', errorParams: {}, error: 'x' });
  assert.equal(none.fault, false);
  assert.match(none.text, /Keine Update-Quelle/);
  const status = updateProblem({ errorCode: 'desktop.update.sourceStatus', errorParams: { status: 502 }, error: 'x' });
  assert.deepEqual(status, { text: 'Die Update-Quelle antwortet mit Fehler 502.', fault: true });
  assert.deepEqual(updateProblem({ error: 'alter Text' }), { text: 'alter Text', fault: true });
  const { messageText } = await import('../src/lib/codes.js');
  assert.equal(messageText({ code: 'desktop.bundle.notNewer', params: { version: '1.2.0', current: '1.3.0' } }),
    'Version 1.2.0 ist nicht neuer als die installierte Version 1.3.0.');
});

test('the shell restart page does not count as ready', async () => {
  const s = setup(['page', 'page', 'up']);
  assert.equal(await waitForRestart(s.opts), true);
  assert.deepEqual(s.seen, ['page', 'page', 'up']);
});

test('shell mode: browser only when the shell says so, window otherwise', async () => {
  const { frontEndMode } = await import('../src/lib/desktop.js');
  const answer = (status, type, body) => async () => ({ ok: status < 300, status, headers: new Map([['Content-Type', type]]),
    json: async () => body });
  assert.equal(await frontEndMode(answer(200, 'application/json', { frontEnd: 'browser' })), 'browser');
  assert.equal(await frontEndMode(answer(200, 'application/json', { frontEnd: 'window' })), 'window');
  assert.equal(await frontEndMode(answer(404, 'text/plain', null)), 'window');
  assert.equal(await frontEndMode(answer(200, 'text/html', null)), 'window');
  assert.equal(await frontEndMode(async () => { throw new Error('refused'); }), 'window');
});

test('installing an update asks first only while a month is being planned', async () => {
  const api = (months) => ({ months: async () => months });
  const asked = [];
  const ask = (message) => { asked.push(message); return false; };
  assert.equal(await mayInstall(api([{ month: '2027-01', status: 'SOLVED' }]), ask), true);
  assert.equal(asked.length, 0);
  assert.equal(await mayInstall(api([{ month: '2027-01', status: 'SOLVING' }, { month: '2027-02', status: 'STOPPED' }]), ask), false);
  assert.equal(asked.length, 1);
  assert.match(asked[0], /Jänner 2027/);
  assert.doesNotMatch(asked[0], /Februar/);
  assert.equal(await mayInstall(api([{ month: '2027-01', status: 'SOLVING' }]), () => true), true);
  // the months cannot be read: no question, the install goes on as before
  assert.equal(await mayInstall({ months: async () => { throw new Error('down'); } }, ask), true);
});

test('update from a file: the question says that the data are saved first', () => {
  assert.equal(t('settings.file.confirm', { name: 'x-update.zip' }),
    'Update aus „x-update.zip“ einspielen? Dispofold sichert vorher die Daten und startet danach neu.');
});

test('quit: the program is gone when no answer comes or the request was lost on the way (it ends while it answers)', () => {
  assert.equal(quitHasEnded(new ApiError(0, 'x')), true);
  assert.equal(quitHasEnded(new ApiError(502, 'x', 'desktop.requestLost', {})), true);
  // a real refusal is not the end
  assert.equal(quitHasEnded(new ApiError(403, 'x', 'security.desktopForeign', {})), false);
  assert.equal(quitHasEnded(new ApiError(500, 'x')), false);
});

test('quit with a lost answer: the end page only when the program stops answering, else it is still running', async () => {
  const noWait = async () => {};
  const json = { ok: true, status: 200, headers: { get: () => 'application/json' } };
  // answers twice (it is closing down), then nothing: ended
  let n = 0;
  assert.equal(await programStillRuns(async () => { if (n++ >= 2) throw new Error('refused'); return json; }, { wait: noWait }), false);
  // the window's restart answer (503) or a cut answer (502) is no running program either
  assert.equal(await programStillRuns(async () => ({ ok: false, status: 503, headers: { get: () => 'application/json' } }), { wait: noWait }), false);
  // it answers every time within the tries: the request never arrived
  let calls = 0;
  assert.equal(await programStillRuns(async () => { calls++; return json; }, { wait: noWait, tries: 4 }), true);
  assert.equal(calls, 4);
});

test('install: an answer lost on the way goes to the restart page like a real one, any other failure stays on the page', async () => {
  const install = async (action) => {
    const steps = [];
    const failed = await installAndRestart(action, () => steps.push('stop'), () => steps.push('restart')).catch((e) => e);
    return { steps, failed };
  };
  assert.deepEqual(await install(async () => null), { steps: ['stop', 'restart'], failed: undefined });
  assert.deepEqual(await install(async () => { throw new ApiError(502, 'x', 'desktop.requestLost', {}); }),
    { steps: ['stop', 'restart'], failed: undefined });
  const refused = new ApiError(400, 'x', 'desktop.update.sourceUnreachable', {});
  assert.deepEqual(await install(async () => { throw refused; }), { steps: [], failed: refused });
});
