import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { lookbehinds, withoutLookbehind } from '../scripts/bryntum-source.mjs';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
const source = readFileSync(join(root, 'node_modules/@bryntum/core-community/lib/Core/helper/StringHelper.js'), 'utf8');

test('the library source is bundled without a lookbehind, which Safari before 16.4 cannot read', () => {
  assert.equal(lookbehinds(source).length, 1);
  assert.deepEqual(lookbehinds(withoutLookbehind(source)), []);
  assert.throws(() => withoutLookbehind('other code'), /StringHelper/);
});

test('the changed expression strips the same comments', () => {
  const pattern = (code) => new Function(`return ${code.match(/jsCommentRe = (\/.*\/g),\n/)[1]}`)();
  const [before, after] = [pattern(source), pattern(withoutLookbehind(source))];
  const parts = ['a', ':', '/', '//', '/*', '*/', ' ', '\n', '<b>', 'http://x'];
  let texts = [''];
  for (let i = 0; i < 5; i += 1) texts = texts.concat(texts.slice(-(parts.length ** i)).flatMap((x) => parts.map((p) => x + p)));
  assert.ok(texts.length > 100000, String(texts.length));
  for (const text of texts) assert.equal(text.replace(after, '$1'), text.replace(before, ''), JSON.stringify(text));
});
