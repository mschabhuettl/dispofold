// The mock server of the checks (scripts/dev-server.mjs): a client that goes away while it still sends its request
// (a page reloaded while a request is on its way, more likely on a busy machine) must not end the server, or every
// later request of the check fails with ECONNRESET.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { spawn } from 'node:child_process';
import { connect, createServer } from 'node:net';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const script = join(dirname(fileURLToPath(import.meta.url)), '..', 'scripts', 'dev-server.mjs');

test('a request cut off while it is sent leaves the mock server running', async () => {
  const port = await new Promise((resolve) => {
    const s = createServer().listen(0, () => { const p = s.address().port; s.close(() => resolve(p)); });
  });
  const server = spawn(process.execPath, [script, String(port)], { stdio: ['ignore', 'pipe', 'pipe'] });
  try {
    await new Promise((resolve) => server.stdout.on('data', (d) => { if (String(d).includes('dev server on')) resolve(); }));
    // a body announced but not all sent, then the connection is gone
    await new Promise((resolve) => {
      const socket = connect(port, 'localhost', () => {
        socket.write('PUT /api/plans/2027-01/cells HTTP/1.1\r\nHost: localhost\r\nContent-Type: application/json\r\nContent-Length: 100\r\n\r\n{"pers');
        setTimeout(() => { socket.destroy(); resolve(); }, 100);
      });
    });
    await new Promise((r) => setTimeout(r, 300));
    const res = await fetch(`http://localhost:${port}/q/health/ready`);
    assert.equal(res.status, 200);
  } finally {
    server.kill();
  }
});
