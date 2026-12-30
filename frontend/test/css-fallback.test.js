// The program runs from Safari 15.4 on (macOS 12.3). What of CSS came later needs something plain for the browsers
// without it, or a colour or a layout is simply missing there. A plain declaration before it is enough only for an
// ordinary property without var(): the browser skips a value it cannot read. A custom property and a value with var()
// are taken as they are and fail only when used, so nothing before them helps: those belong into an @supports block.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync, readdirSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = join(dirname(fileURLToPath(import.meta.url)), '..', '..');

/**
 * Values later than Safari 15.4: color-mix() 16.2, light-dark() 17.5, units of containers and "overflow: clip" 16.0,
 * shape() 18.4, if() 27.3, calc-size() in none yet. Properties it does not know are left out: it skips those one by one.
 */
const LATER = /(?:^|[^\w-])(color-mix|light-dark|calc-size|if|shape)\(|\d(?:cqw|cqh|cqi|cqb|cqmin|cqmax)\b|^clip$/;
/** Blocks it skips as a whole: @container 16.0, @property and widths compared with < or > 16.4, the others later. */
const LATER_AT = /^@(container|property|starting-style|scope|position-try|view-transition)\b|^@media[^{]*[<>]/;

/** The rules of a style sheet in order: { at: conditions around it, selector, declarations: [[property, value]] }. */
function rules(css) {
  const out = [];
  const stack = [];
  let text = '';
  const declare = () => {
    const [, property, value] = text.trim().match(/^([\w-]+)\s*:\s*([\s\S]*)$/) ?? [];
    if (property) stack.at(-1)?.declarations.push([property, value.replace(/"[^"]*"|'[^']*'/g, '""').replace(/\s+/g, ' ').trim()]);
    text = '';
  };
  for (const c of css.replace(/\/\*[\s\S]*?\*\//g, '').matchAll(/"[^"]*"|'[^']*'|[\s\S]/g)) {
    if (c[0] === '{') {
      const rule = { nested: stack.some((r) => !r.selector.startsWith('@')), at: stack.map((r) => r.selector).filter((s) => s.startsWith('@')), selector: text.replace(/\s+/g, ' ').trim(), declarations: [] };
      out.push(rule);
      stack.push(rule);
      text = '';
    } else if (c[0] === '}') {
      declare();
      stack.pop();
    } else if (c[0] === ';') declare();
    else text += c[0];
  }
  return out;
}

/** What a style sheet uses without something plain for the browsers that cannot read it. */
function withoutFallback(css) {
  const found = [];
  const all = rules(css);
  all.forEach((rule, i) => {
    const later = rule.at.find((a) => LATER_AT.test(a));
    if (/^@(property|scope|position-try|view-transition)\b/.test(rule.selector)) found.push(rule.selector);
    if (rule.nested) found.push(`nested in a rule: ${rule.selector}`); // 16.5, complete from 17.2 on
    if (rule.at.some((a) => a.startsWith('@supports') && !/^@supports not\b/.test(a))) return;
    if (later) {
      // the layout without the block: the same selector sets each of its properties before
      const before = all.slice(0, i).filter((r) => !r.at.length && r.selector === rule.selector).flatMap((r) => r.declarations.map(([p]) => p));
      for (const [property] of rule.declarations) if (!before.includes(property)) found.push(`${later} ${rule.selector} { ${property} }`);
    }
    rule.declarations.forEach(([property, value], n) => {
      if (!LATER.test(value)) return;
      const plain = !property.startsWith('--') && !value.includes('var(')
        && rule.declarations.slice(0, n).some(([p, v]) => p === property && !LATER.test(v));
      if (!plain) found.push(`${rule.selector} { ${property}: ${value} }`);
    });
  });
  return found;
}

test('the check of the style sheets finds what has no fallback', () => {
  const ok = ['a { color: red; color: color-mix(in srgb, red, blue); }', '@supports (color: color-mix(in srgb, red, blue)) { a { --x: color-mix(in srgb, red, blue); } }',
    'a { display: block; } @container (min-width: 10em) { a { display: flex; } }', 'a { overflow: hidden; overflow: clip; }', 'a::after { content: "color-mix("; } /* color-mix( */',
    '@supports not (color: color-mix(in srgb, red, blue)) { a { color: red; } }'];
  for (const css of ok) assert.deepEqual(withoutFallback(css), [], css);
  const missing = ['a { color: color-mix(in srgb, red, blue); }', 'a { color: color-mix(in srgb, red, blue); color: red; }', 'a { color: red; } b { color: color-mix(in srgb, red, blue); }',
    // a plain value before these does not help: they are read as valid and fail when used
    'a { --x: red; --x: color-mix(in srgb, red, blue); }', 'a { color: red; color: color-mix(in srgb, var(--x), blue); }',
    '@container (min-width: 10em) { a { display: flex; } }', 'a { color: red; } @container (min-width: 10em) { a { display: flex; } }', 'a { overflow: clip; }',
    '@media print { a { width: 10cqw; } }', '@property --x { syntax: "*"; }',
    'a { b { color: red; } }', '@media (width < 10em) { a { color: red; } }'];
  for (const css of missing) assert.equal(withoutFallback(css).length, 1, css);
});

test('the own style sheets have a fallback for everything later than Safari 15.4', () => {
  const files = readdirSync(join(root, 'frontend/public'), { recursive: true }).filter((f) => f.endsWith('.css'));
  assert.ok(files.includes(join('css', 'app.css')), files.join());
  for (const f of files) {
    const css = readFileSync(join(root, 'frontend/public', f), 'utf8');
    assert.ok(rules(css).length > 5, f);
    assert.deepEqual(withoutFallback(css), [], f);
  }
});

test('the scripts set no such styles: there the browser drops the value without a fallback', () => {
  const folders = ['frontend/src', 'frontend/public', ...readdirSync(join(root, 'plugins')).map((p) => `plugins/${p}/frontend`)];
  const files = folders.flatMap((d) => readdirSync(join(root, d), { recursive: true }).filter((f) => /\.(js|html|svg)$/.test(f)).map((f) => join(d, f)));
  assert.ok(files.length > 50, String(files.length));
  assert.deepEqual(files.filter((f) => /color-mix\(|light-dark\(|@container|containerType|container-type|\dcq[whib]\b/.test(readFileSync(join(root, f), 'utf8'))), []);
});
