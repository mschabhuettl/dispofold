// The one place of the timeline's library that Safari before 16.4 (macOS 12.3 to 13.2) cannot read: a regular
// expression with a lookbehind. As a literal it is a syntax error, so the whole timeline would not load there. build.mjs
// bundles the source with an equal expression instead (used only to find HTML in a text outside of comments).
import { readFileSync } from 'node:fs';

/** The file of the library, as a path ends. */
export const SOURCE = /core-community[\\/]lib[\\/]Core[\\/]helper[\\/]StringHelper\.js$/;

// a "//" after a ":" (an address) is no comment: its ":/" is kept and read past, which leaves "/…" to the rest
const REPLACED = [
  [String.raw`jsCommentRe = /(?<!:)\/\/.*|\/\*[\s\S]*?\*\//g`, String.raw`jsCommentRe = /(:\/(?=\/))|\/\/.*|\/\*[\s\S]*?\*\//g`],
  ["text.replace(jsCommentRe, '')", "text.replace(jsCommentRe, '$1')"],
];

/** The source without the lookbehind; throws when a new version of the library has other code there. */
export function withoutLookbehind(source) {
  for (const [from, to] of REPLACED) {
    if (source.split(from).length !== 2) throw new Error(`StringHelper.js of the timeline changed, no longer once in it: ${from}`);
    source = source.replace(from, () => to);
  }
  return source;
}

/** esbuild plugin. */
export const oldSafari = { name: 'old-safari', setup(b) { b.onLoad({ filter: SOURCE }, ({ path }) => ({ contents: withoutLookbehind(readFileSync(path, 'utf8')) })); } };

/** Regular expressions of a built script with a lookbehind. */
export const lookbehinds = (script) => script.match(/.{0,40}\(\?<[=!].{0,40}/g) ?? [];
