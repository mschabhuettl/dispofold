import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createApi } from '../src/lib/api.js';
import { MAX_FILE, MIN_PASSWORD, backupFileName, duration, passwordHeader, passwordProblem, tableRows, tooLong } from '../src/lib/full-backup.js';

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
  assert.equal(backupFileName(new Date(2027, 0, 5, 7, 3)), 'Dispofold-Sicherung-2027-01-05-0703.dfsicherung');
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
