import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { forgetLoginTarget } from '../src/lib/login-target.js';

test('the login page forgets the address the server remembered for after the login', () => {
  // the server remembers the request that met an ended session (in the server stack always an API call, such as an
  // open tab during an update) and would show its answer after the login instead of the program
  const doc = { cookie: '' };
  forgetLoginTarget(doc);
  const [pair, ...attributes] = doc.cookie.split(';').map((s) => s.trim());
  assert.equal(pair, 'quarkus-redirect-location=');
  // deleted exactly where the server set it: path /, for this host only
  assert.ok(attributes.includes('Max-Age=0'), doc.cookie);
  assert.ok(attributes.includes('Path=/'), doc.cookie);
  assert.ok(!attributes.some((a) => a.toLowerCase().startsWith('domain=')), doc.cookie);
});

test('the login page does so when it opens', () => {
  const src = readFileSync(join(import.meta.dirname, '..', 'src', 'login.js'), 'utf8');
  assert.match(src, /^forgetLoginTarget\(\);$/m);
});
