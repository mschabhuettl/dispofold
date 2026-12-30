import { test } from 'node:test';
import assert from 'node:assert/strict';
import { ApiError, createApi, demandFigures, errorMessage, scoreFigures } from '../src/lib/api.js';

function fakeFetch(status, body, calls = []) {
  return async (path, init) => {
    calls.push({ path, init });
    return { status, ok: status >= 200 && status < 300, text: async () => (body == null ? '' : typeof body === 'string' ? body : JSON.stringify(body)) };
  };
}

test('successful JSON response and request shape', async () => {
  const calls = [];
  const api = createApi({ fetchImpl: fakeFetch(202, { solving: true }, calls) });
  assert.deepEqual(await api.solve('2026-12', { seed: 42 }), { solving: true });
  assert.equal(calls[0].path, '/api/plans/2026-12/solve');
  assert.equal(calls[0].init.method, 'POST');
  assert.equal(calls[0].init.body, '{"seed":42}');
  assert.equal(calls[0].init.headers['Content-Type'], 'application/json');
});

test('empty body yields null', async () => {
  const api = createApi({ fetchImpl: fakeFetch(204, null) });
  assert.equal(await api.stop('2026-12'), null);
});

test('401 calls the handler and throws', async () => {
  let redirected = false;
  const api = createApi({ fetchImpl: fakeFetch(401, null), onUnauthorized: () => { redirected = true; } });
  await assert.rejects(api.me(), (e) => e instanceof ApiError && e.status === 401);
  assert.equal(redirected, true);
});

test('the login page instead of JSON counts as 401 (no reliance on redirect info)', async () => {
  let redirected = false;
  const headers = new Map([['Content-Type', 'text/html; charset=utf-8']]);
  const fetchImpl = async () => ({ status: 200, ok: true, headers, text: async () => '<html>' });
  const api = createApi({ fetchImpl, onUnauthorized: () => { redirected = true; } });
  await assert.rejects(api.months(), (e) => e.status === 401);
  assert.equal(redirected, true);
});

test('409 and server error texts become German messages', async () => {
  const api = createApi({ fetchImpl: fakeFetch(409, { error: 'Für 2026-12 gibt es keinen Plan' }) });
  await assert.rejects(api.setCell('2026-12', {}), (e) => e.status === 409 && e.message === 'Für 2026-12 gibt es keinen Plan');
  assert.match(errorMessage(409, null), /Konflikt/);
  assert.equal(errorMessage(500, { error: 'Server meldet Fehler' }), 'Server meldet Fehler');
  assert.equal(errorMessage(500, '<html>'), 'Serverfehler (500)');
  assert.equal(errorMessage(403, null), 'Keine Berechtigung für diese Aktion');
});

test('network failure', async () => {
  const api = createApi({ fetchImpl: async () => { throw new TypeError('failed'); } });
  await assert.rejects(api.months(), (e) => e.status === 0 && /nicht erreichbar/.test(e.message));
});


test('update file is sent as raw bytes', async () => {
  const calls = [];
  const api = createApi({ fetchImpl: fakeFetch(202, null, calls) });
  const file = new Blob([new Uint8Array([0x50, 0x4b, 3, 4])]);
  await api.desktopUploadUpdate(file);
  assert.equal(calls[0].path, '/api/desktop/update/file');
  assert.equal(calls[0].init.headers['Content-Type'], 'application/octet-stream');
  // never a Blob, File or FormData as request body (crashes the desktop window)
  assert.ok(calls[0].init.body instanceof Uint8Array);
  assert.ok(!(calls[0].init.body instanceof Blob));
  assert.deepEqual([...calls[0].init.body], [0x50, 0x4b, 3, 4]);
});

test('JSON uploads are strings, every request path is relative', async () => {
  const calls = [];
  const api = createApi({ fetchImpl: fakeFetch(200, {}, calls) });
  await api.importDataset({ format: 'dispofold/dataset' });
  await api.importPlan('2027-01', { month: '2027-01' });
  for (const c of calls) {
    assert.equal(typeof c.init.body, 'string');
    assert.match(c.path, /^\/api\//);
  }
});

test('export is fetched as a blob with the file name from the server', async () => {
  const calls = [];
  const fetchImpl = async (path, init) => {
    calls.push({ path, init });
    return { status: 200, ok: true, headers: new Map([['Content-Disposition', 'attachment; filename="dienstplan-2027-01.csv"']]),
      blob: async () => new Blob(['a;b']) };
  };
  const { blob, filename } = await createApi({ fetchImpl }).exportPlan('2027-01', 'csv');
  assert.equal(calls[0].path, '/api/plans/2027-01/export?format=csv');
  assert.equal(filename, 'dienstplan-2027-01.csv');
  assert.equal(await blob.text(), 'a;b');
});

test('a plugin route offers files to a GET and to a POST', async () => {
  const calls = [];
  const fetchImpl = async (path, init) => {
    calls.push({ path, method: init.method, body: init.body });
    return { status: 200, ok: true, headers: new Map([['Content-Disposition', 'attachment; filename="bericht.csv"']]), blob: async () => new Blob(['a']) };
  };
  const plugin = createApi({ fetchImpl }).plugin('demo');
  assert.equal((await plugin.file('lauf/bericht.csv', 'x.csv')).filename, 'bericht.csv');
  await plugin.download('ergebnis', { month: '2027-01' }, 'x.zip');
  assert.deepEqual(calls, [{ path: '/api/plugins/demo/lauf/bericht.csv', method: 'GET', body: undefined },
    { path: '/api/plugins/demo/ergebnis', method: 'POST', body: '{"month":"2027-01"}' }]);
});

test('a blocked export shows the coded error, without a name it falls back to month and format', async () => {
  const blocked = createApi({ fetchImpl: fakeFetch(409, { code: 'plan.solving', params: {}, error: 'x' }) });
  await assert.rejects(blocked.exportPlan('2027-01', 'xlsx'), (e) => e.code === 'plan.solving' && e.status === 409);
  const fetchImpl = async () => ({ status: 200, ok: true, headers: new Map(), blob: async () => new Blob(['x']) });
  assert.equal((await createApi({ fetchImpl }).exportPlan('2027-01', 'xlsx')).filename, 'dienstplan-2027-01.xlsx');
});

test('master data changes send the revision as If-Match, also revision 0', async () => {
  const calls = [];
  const api = createApi({ fetchImpl: fakeFetch(200, { revision: 1, key: 'PN1', item: {} }, calls) });
  await api.createMaster('people', { firstName: 'Neu' }, 0);
  await api.updateMaster('areas', 'A/B', { id: 'A/B' }, 7);
  await api.deleteMaster('holidays', 2, 8);
  await api.deleteMaster('shifts', 'SN1', 9, true);
  await api.saveRestrictions('P1', [], 10);
  assert.deepEqual(calls.map((c) => [c.init.method, c.path, c.init.headers['If-Match']]), [
    ['POST', '/api/dataset/people', '0'],
    ['PUT', '/api/dataset/areas/A%2FB', '7'],
    ['DELETE', '/api/dataset/holidays/2', '8'],
    ['DELETE', '/api/dataset/shifts/SN1?confirm=true', '9'],
    ['PUT', '/api/dataset/people/P1/restrictions', '10'],
  ]);
  assert.equal(calls[4].init.body, '[]');
  // reads carry no revision
  await api.dataset();
  assert.equal('If-Match' in calls[5].init.headers, false);
});

test('imports replace changed master data only when asked, the dataset export is a download', async () => {
  const calls = [];
  const api = createApi({ fetchImpl: fakeFetch(200, {}, calls) });
  await api.importDataset({ format: 'dispofold/dataset' });
  await api.importDataset({ format: 'dispofold/dataset' }, true);
  await api.importDemo();
  await api.importDemo(true);
  assert.deepEqual(calls.map((c) => c.path), ['/api/import/dataset', '/api/import/dataset?replace=true', '/api/import/demo', '/api/import/demo?replace=true']);
  const fetchImpl = async (path) => ({ status: 200, ok: true, path, headers: new Map(), blob: async () => new Blob(['{}']) });
  assert.equal((await createApi({ fetchImpl }).exportDataset()).filename, 'dispofold-datensatz.json');
  const changed = createApi({ fetchImpl: fakeFetch(409, { code: 'import.masterChanged', params: {} }) });
  await assert.rejects(changed.importDemo(), (e) => e.code === 'import.masterChanged');
});

test('saveBlob clicks a temporary download link and revokes the object URL', async () => {
  const { saveBlob } = await import('../src/lib/dom.js');
  const log = [];
  const a = { style: {}, click: () => log.push(`click ${a.href} ${a.download}`), remove: () => log.push('remove') };
  const doc = { createElement: (tag) => (log.push(`create ${tag}`), a), body: { append: () => log.push('append') } };
  const urls = { createObjectURL: () => 'blob:1', revokeObjectURL: (u) => log.push(`revoke ${u}`) };
  saveBlob(new Blob(['x']), 'plan.json', { doc, urls, later: (f) => f() });
  assert.deepEqual(log, ['create a', 'append', 'click blob:1 plan.json', 'remove', 'revoke blob:1']);
});

test('in the program window a download counts only once the shell has said that the file is saved', async () => {
  const { DownloadError, downloadSaved } = await import('../src/lib/dom.js');
  const event = (type, detail) => Object.assign(new Event(type), { detail });
  const target = new EventTarget();
  const saved = downloadSaved({ target });
  target.dispatchEvent(event('dispofold-download', { name: 'a.dfsicherung', folder: 'Downloads' }));
  await saved;
  const failed = downloadSaved({ target });
  target.dispatchEvent(event('dispofold-download-failed', { name: 'a.dfsicherung', folder: 'Downloads' }));
  await assert.rejects(failed, (e) => e instanceof DownloadError && e.message.startsWith('Nicht gespeichert: a.dfsicherung'));
  // a download the window blocks causes no event at all
  await assert.rejects(downloadSaved({ target, wait: 5 }), (e) => e instanceof DownloadError && /unklar/.test(e.message));
});

test('a short plain text error reason is shown, an HTML page is not', async () => {
  const api = createApi({ fetchImpl: fakeFetch(400, 'Das Paket ist nicht signiert.') });
  await assert.rejects(api.desktopInstall(), (e) => e.status === 400 && e.message === 'Das Paket ist nicht signiert.');
  assert.equal(errorMessage(400, '<html><body>Bad</body></html>'), errorMessage(400, null));
});

test('error toasts stay until closed, success toasts fade', async () => {
  const { toastDuration } = await import('../src/lib/dom.js');
  assert.equal(toastDuration(true), null);
  assert.equal(toastDuration(false), 4000);
});

test('coded errors keep code and params', async () => {
  const api = createApi({ fetchImpl: fakeFetch(409, { code: 'period.conflict', params: { revision: 4 }, error: 'Konflikt' }) });
  await assert.rejects(api.savePeriod('2027-01', {}), (e) => e.code === 'period.conflict' && e.params.revision === 4);
});

test('503 desktop.restarting is repeated with backoff until the backend answers, without an error', async () => {
  const answers = [
    { status: 503, body: { code: 'desktop.restarting', params: {}, error: 'Dispofold startet neu.' } },
    { status: 503, body: { code: 'desktop.restarting', params: {}, error: 'Dispofold startet neu.' } },
    { status: 200, body: [{ month: '2027-01' }] },
  ];
  const calls = [];
  const fetchImpl = async (path) => {
    const a = answers.shift();
    calls.push(path);
    return { status: a.status, ok: a.status < 300, text: async () => JSON.stringify(a.body) };
  };
  const events = [];
  const waits = [];
  const api = createApi({ fetchImpl, onRestarting: (on) => events.push(on), wait: async (ms) => { waits.push(ms); } });
  assert.deepEqual(await api.months(), [{ month: '2027-01' }]);
  assert.equal(calls.length, 3);
  assert.deepEqual(waits, [500, 1000]);
  assert.deepEqual(events, [true, false]);
});

test('another 503 stays an error', async () => {
  const api = createApi({ fetchImpl: fakeFetch(503, { code: 'plan.unavailable', params: {}, error: 'x' }), wait: async () => {} });
  await assert.rejects(api.months(), (e) => e.status === 503 && e.code === 'plan.unavailable');
});

test('restart backoff is capped at 5 s', async () => {
  const { restartDelay } = await import('../src/lib/api.js');
  assert.deepEqual([0, 1, 2, 3, 4, 10].map(restartDelay), [500, 1000, 2000, 4000, 5000, 5000]);
});

test('a coded 403 shows the permission text', async () => {
  const api = createApi({ fetchImpl: fakeFetch(403, { code: 'security.forbidden', params: {}, error: 'x' }) });
  await assert.rejects(api.exportPlan('2027-01', 'csv'), (e) => e.status === 403 && e.message === 'Dafür fehlt die Berechtigung.');
});

test('candidates of a gap: area and local date-times as URL-encoded query parameters', async () => {
  const calls = [];
  const list = [{ personId: 'P1', date: '2027-01-03', shiftId: 'X-T', plannedHours: 120, targetHours: 160 }];
  const api = createApi({ fetchImpl: fakeFetch(200, list, calls) });
  assert.deepEqual(await api.candidates('2027-01', { areaId: 'A&B', from: '2027-01-03T07:00', to: '2027-01-03T19:00', required: 2, planned: 1 }), list);
  assert.equal(calls[0].path, '/api/plans/2027-01/candidates?areaId=A%26B&from=2027-01-03T07%3A00&to=2027-01-03T19%3A00');
  assert.equal(calls[0].init.method, 'GET');
});

test('demandFigures reads the person hours from an analysis and is empty without one', () => {
  assert.deepEqual(demandFigures({ uncoveredHours: 1.5, overstaffedHours: 0 }), { uncovered: 1.5, overstaffed: 0 });
  assert.equal(demandFigures(null), null);
  assert.equal(demandFigures({ gaps: [] }), null);
});

test('uncovered and overstaffed hours from the medium score', () => {
  assert.deepEqual(scoreFigures('0hard/-120000000030medium/-5soft'), { uncovered: 2, overstaffed: 0.5 });
  assert.deepEqual(scoreFigures('0hard/-960medium/-17382081soft'), { uncovered: 0, overstaffed: 16 });
  assert.deepEqual(scoreFigures('0hard/0medium/-5soft'), { uncovered: 0, overstaffed: 0 });
  assert.equal(scoreFigures(null), null);
});

test('pin and unpin send the version of the plan shown as If-Match', async () => {
  const calls = [];
  const api = createApi({ fetchImpl: fakeFetch(200, {}, calls) });
  await api.pin('2026-12', '2026-12-01T10:00:00.123456Z');
  await api.unpin('2026-12', 'none');
  assert.deepEqual(calls.map((c) => [c.init.method, c.path, c.init.headers['If-Match']]), [
    ['POST', '/api/plans/2026-12/pin', '2026-12-01T10:00:00.123456Z'],
    ['POST', '/api/plans/2026-12/unpin', 'none'],
  ]);
});

test('planning and closing carry the version of the plan shown', async () => {
  const calls = [];
  const api = createApi({ fetchImpl: fakeFetch(200, [], calls) });
  await api.solve('2026-12', { seed: 1 }, '2026-12-01T10:00:00Z');
  await api.finalize('2026-12', 'none');
  assert.equal(calls[0].init.headers['If-Match'], '2026-12-01T10:00:00Z');
  assert.equal(calls[1].init.headers['If-Match'], 'none');
});
