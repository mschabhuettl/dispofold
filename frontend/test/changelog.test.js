import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { renderChangelog } from '../scripts/changelog.mjs';
import { builtInPage } from '../src/views/guide.js';

const pages = ['daten', 'planen', 'plugin-beispiel-start'];
const html = (markdown) => renderChangelog(markdown, pages);

test('HTML in the text is shown as text, never as markup', () => {
  const out = html('# T\n\n<script>alert(1)</script>\n\nEin <img src=x onerror=alert(1)> und `<version>` & [<b>x</b>](docs/api.md)\n');
  assert.ok(!/<(script|img|b|version)\b/i.test(out), out);
  assert.ok(out.includes('&lt;script&gt;') && out.includes('<code>&lt;version&gt;</code>'), out);
});

test('links: the guide inside the program, other documents on the site, the rest in the repository', () => {
  const href = (target) => /href="([^"]*)"/.exec(html(`[x](${target})`))?.[1];
  assert.equal(href('docs/anleitung/daten.md#übernehmen'), '#/anleitung/daten/übernehmen');
  assert.equal(href('docs/anleitung/planen.md'), '#/anleitung/planen');
  assert.equal(href('plugins/beispiel/docs/start.md#a'), '#/anleitung/plugin-beispiel-start/a');
  assert.equal(href('docs/betrieb.md#update'), 'https://mschabhuettl.github.io/dispofold/betrieb/#update');
  assert.equal(href('CONTRIBUTING.md'), 'https://github.com/mschabhuettl/dispofold/blob/main/CONTRIBUTING.md');
  assert.equal(href('https://example.invalid/a?b=1&c=2'), 'https://example.invalid/a?b=1&amp;c=2');
  assert.match(html('[x](docs/api.md)'), /target="_blank" rel="noopener"/);
  assert.doesNotMatch(html('[x](docs/anleitung/daten.md)'), /target=/);
});

test('any other link and an image fail the build', () => {
  for (const target of ['javascript:alert(1)', 'data:text/html,x', '//example.invalid', '../x.md']) {
    assert.throws(() => html(`[x](${target})`), /CHANGELOG\.md links to/, target);
  }
  assert.throws(() => html('![x](docs/x.png)'), /CHANGELOG\.md shows/);
});

test('the change log of the repository: every version, with its headings', () => {
  const markdown = readFileSync(new URL('../../CHANGELOG.md', import.meta.url), 'utf8');
  const out = html(markdown);
  const versions = [...markdown.matchAll(/^## (.+)$/gm)].map((m) => m[1]);
  assert.ok(versions.length > 50);
  assert.deepEqual([...out.matchAll(/<h2>(.+?)<\/h2>/g)].map((m) => m[1]), versions);
  assert.ok(out.startsWith('<h1>Änderungen</h1>'));
});

test('the page asks for its file anew, so that after an update no older list comes from the cache of the browser', async (t) => {
  const asked = [];
  t.mock.method(globalThis, 'fetch', async (url, options) => { asked.push([url, options.cache]); return { ok: false }; });
  assert.equal(await builtInPage('aenderungen.html'), null);
  assert.deepEqual(asked, [['aenderungen.html', 'no-cache']]);
});
