import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createApi } from '../src/lib/api.js';
import { logOut } from '../src/lib/logout.js';

/** What the page does after a logout answered with status and body: whether it leaves, and its messages. */
async function after(t, status, body) {
  const shown = [];
  const live = { set textContent(message) { shown.push(message); } };
  const node = () => ({ append() {}, setAttribute() {}, addEventListener() {}, replaceChildren() {}, style: {}, dataset: {} });
  const saved = globalThis.document;
  globalThis.Node = class {};
  globalThis.document = { createElement: node, createTextNode: node, getElementById: (id) => (id === 'live' ? live : node()) };
  t.after(() => { globalThis.document = saved; });
  let left = 0;
  const api = createApi({ onUnauthorized: () => {}, fetchImpl: async () => ({ status, ok: status < 300,
    headers: new Map([['Content-Type', 'application/json']]), text: async () => body }) });
  await logOut(api, () => { left++; });
  return { left, shown };
}

test('a logout leaves for the login page', async (t) => {
  assert.deepEqual(await after(t, 204, ''), { left: 1, shown: [] });
});

test('a logout that failed stays on the page and says that other sessions may go on', async (t) => {
  const { left, shown } = await after(t, 500, JSON.stringify({ code: 'security.logoutFailed', params: {}, error: 'x' }));
  assert.equal(left, 0);
  assert.equal(shown.length, 1);
  assert.match(shown[0], /Nur dieser Browser ist abgemeldet.*noch einmal abmelden/);
});
