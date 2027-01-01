import { test } from 'node:test';
import assert from 'node:assert/strict';
import { ApiError, createApi } from '../src/lib/api.js';
import { MAX_FILE, MIN_PASSWORD, backupFileName, duration, isPackageCopy, passwordHeader, passwordProblem, restoreOutcome, tableRows, tooLong } from '../src/lib/full-backup.js';

test('a new backup\'s password: at least 12 characters (code points), at most 1024 bytes in UTF-8, typed twice alike', () => {
  assert.equal(MIN_PASSWORD, 12);
  assert.equal(passwordProblem('', ''), 'empty');
  assert.equal(passwordProblem('elf zeichen', 'elf zeichen'), 'short');
  // characters, not UTF-16 units: eleven emoji are still too short, twelve are enough
  assert.equal(passwordProblem('😀'.repeat(11), '😀'.repeat(11)), 'short');
  assert.equal(passwordProblem('😀'.repeat(12), '😀'.repeat(12)), null);
  assert.equal(passwordProblem('ä'.repeat(513), 'ä'.repeat(513)), 'long');
  assert.equal(passwordProblem('zwölf Zeichen', 'zwölf zeichen'), 'mismatch');
  assert.equal(passwordProblem('zwölf Zeichen', 'zwölf Zeichen'), null);
});

test('the password of a check or restore: no minimum, but the same 1024 bytes at most (a longer header the server refuses)', () => {
  assert.equal(tooLong(''), false);
  assert.equal(tooLong('ä'.repeat(512)), false);
  assert.equal(tooLong('ä'.repeat(513)), true);
});

test('the password travels as Base64 of its UTF-8 bytes, as typed (no normalisation)', () => {
  assert.equal(passwordHeader('abc'), 'YWJj');
  assert.equal(passwordHeader('ä'), 'w6Q=');
  assert.equal(passwordHeader('ä'), 'YcyI');
  assert.equal(passwordHeader('😀'), '8J+YgA==');
});

test('durations in words without a percentage, file name and limit', () => {
  assert.equal(duration(400), '0,4 s');
  assert.equal(duration(12400), '12 s');
  assert.equal(duration(125000), '2 min 5 s');
  assert.equal(MAX_FILE, 1024 ** 3);
  assert.equal(backupFileName(new Date('2027-01-05T07:03:00Z')), 'Dispofold-Sicherung-2027-01-05-0703Z.dfsicherung');
});

test('the rows per table of a checked backup, by table name', () => {
  assert.deepEqual(tableRows({ tables: { plan: 3, area: 2, person: 40 } }), [['area', 2], ['person', 40], ['plan', 3]]);
  assert.deepEqual(tableRows({}), []);
});

test('create, check and restore: the password in the body when creating, in the header when checking and restoring', async () => {
  const calls = [];
  const fetchImpl = async (path, init) => {
    calls.push({ path, init });
    return path === '/api/backup'
      ? { status: 200, ok: true, headers: { get: (n) => (n === 'Content-Disposition' ? 'attachment; filename="Dispofold-Sicherung-2027-01-05-0703.dfsicherung"' : 'application/octet-stream') }, blob: async () => 'B' }
      : { status: 200, ok: true, headers: { get: () => 'application/json' }, text: async () => '{"verified":false}' };
  };
  const api = createApi({ fetchImpl });
  const file = await api.createBackup('zwölf Zeichen!');
  assert.equal(file.filename, 'Dispofold-Sicherung-2027-01-05-0703.dfsicherung');
  assert.equal(calls[0].init.method, 'POST');
  assert.equal(calls[0].init.body, '{"password":"zwölf Zeichen!"}');
  const bytes = new Uint8Array([1, 2, 3]);
  assert.deepEqual(await api.checkBackup(bytes, ''), { verified: false });
  assert.equal(calls[1].path, '/api/backup/check');
  assert.equal(calls[1].init.body, bytes);
  assert.equal(calls[1].init.headers['Content-Type'], 'application/octet-stream');
  assert.equal('Dispofold-Password' in calls[1].init.headers, false);
  await api.checkBackup(bytes, 'ä');
  assert.equal(calls[2].init.headers['Dispofold-Password'], 'w6Q=');
  await api.restoreBackup(bytes, 'kurz');
  assert.equal(calls[3].path, '/api/backup/restore');
  assert.equal(calls[3].init.headers['Dispofold-Password'], 'a3Vyeg==');
});

test('restore: only a valid confirmation counts as done; an answer that says nothing sure is an open outcome', async () => {
  const done = { verified: true, millis: 1200, created: '2027-01-05T10:00:00Z', autoBackup: null };
  assert.deepEqual(await restoreOutcome(async () => done), done);
  // a JSON answer cut off (request gives the text), an empty or other body: nothing confirmed
  for (const answer of ['{"verified":true,"mill', null, {}, { verified: true }, { verified: false, millis: 3 }]) {
    assert.deepEqual(await restoreOutcome(async () => answer), { unknown: 'lost' }, JSON.stringify(answer));
  }
  // after sending: the body not readable (a TypeError), no connection, the shell without the backend, 5xx without a code
  for (const e of [new TypeError('network error'), new ApiError(0, 'x'), new ApiError(502, 'x', 'desktop.unreachable', {}),
    new ApiError(500, 'x'), new ApiError(502, 'x'), new ApiError(503, 'x'), new ApiError(504, 'x')]) {
    assert.deepEqual(await restoreOutcome(async () => { throw e; }), { unknown: 'lost' }, `${e.status} ${e.code}`);
  }
  assert.deepEqual(await restoreOutcome(async () => { throw new ApiError(500, 'x', 'data.outcomeUnknown', {}); }), { unknown: 'partly' });
  // a request lost after the connection was made (the window says so itself, not as a restart): open, not refused
  assert.deepEqual(await restoreOutcome(async () => { throw new ApiError(502, 'x', 'desktop.requestLost', {}); }), { unknown: 'lost' });
  // desktop.restarting can also come after the upload (the window lost the backend meanwhile): open, not refused
  assert.deepEqual(await restoreOutcome(async () => { throw new ApiError(503, 'x', 'desktop.restarting', {}); }), { unknown: 'lost' });
  // a refusal before anything changed stays an error to show (and to try again)
  for (const e of [new ApiError(409, 'x', 'backup.busy', {}), new ApiError(409, 'x', 'backup.solving', {}),
    new ApiError(503, 'x', 'backup.noSpace', { path: '/x' }), new ApiError(400, 'x', 'backup.uploadTimeout', {}), new ApiError(401, 'x')]) {
    await assert.rejects(restoreOutcome(async () => { throw e; }), (x) => x === e);
  }
});

test('store package: the hint only where the backend says the data folder is the package copy', () => {
  // the backend decides (GET /api/desktop/info, packageCopy), not the look of the path
  assert.equal(isPackageCopy({ edition: 'store', dataDir: 'C:\\x\\Dispofold\\daten', packageCopy: true }), true);
  assert.equal(isPackageCopy({ edition: 'store', dataDir: 'C:\\Users\\lokal\\AppData\\Local\\Packages\\X\\LocalCache\\Local\\Dispofold', packageCopy: false }), false);
  assert.equal(isPackageCopy({ edition: 'store', dataDir: 'D:\\Daten\\Dispofold' }), false);
  assert.equal(isPackageCopy(null), false);
});

test('restore: never sent again by itself; desktop.restarting after it is an open outcome, sent once', async () => {
  const calls = [];
  const answers = [{ status: 503, body: { code: 'desktop.restarting', params: {} } }, { status: 200, body: { verified: true, millis: 5, created: '2027-01-05T10:00:00Z' } }];
  const fetchImpl = async (path) => {
    calls.push(path);
    const a = answers.shift();
    return { status: a.status, ok: a.status < 300, headers: { get: () => 'application/json' }, text: async () => JSON.stringify(a.body) };
  };
  const api = createApi({ fetchImpl, wait: async () => {} });
  assert.deepEqual(await restoreOutcome(() => api.restoreBackup(new Uint8Array([1]), 'zwölf Zeichen!')), { unknown: 'lost' });
  assert.deepEqual(calls, ['/api/backup/restore']);
});
